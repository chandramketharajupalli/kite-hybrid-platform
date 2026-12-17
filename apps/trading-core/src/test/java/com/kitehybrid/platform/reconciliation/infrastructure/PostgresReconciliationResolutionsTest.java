package com.kitehybrid.platform.reconciliation.infrastructure;

import com.kitehybrid.platform.shared.domain.Identifiers.OrderId;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.transaction.TransactionException;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class PostgresReconciliationResolutionsTest {
    private static final OrderId ORDER = new OrderId(UUID.randomUUID());
    private static final UUID ADVERSE = UUID.randomUUID();
    private static final UUID RECOVERY = UUID.randomUUID();
    private static final long RECOVERED_VERSION = 5;
    private static final String LOCK = "SELECT order_id FROM trading.orders WHERE order_id=? FOR UPDATE";
    private static final String RECEIPT_KEY = "receipt.recovery_decision_id=?";
    private static final String INSERT = "INSERT INTO trading.reconciliation_resolutions";
    private static final String APPEND_ONLY = "ON CONFLICT (adverse_decision_id) DO NOTHING";

    @Test
    void eligibleRecoveryInsertsOneReceiptUnderTheOrderLockAndCommits() throws SQLException {
        var fixture = new Fixture();
        fixture.receipt(false);
        fixture.insert(ORDER, ADVERSE, RECOVERY, RECOVERED_VERSION, 1);

        assertTrue(fixture.resolutions.resolve(ORDER, RECOVERED_VERSION, ADVERSE, RECOVERY));

        var writes = inOrder(fixture.connection, fixture.jdbc);
        writes.verify(fixture.connection).setAutoCommit(false);
        writes.verify(fixture.jdbc).query(eq(LOCK), ArgumentMatchers.<RowMapper<UUID>>any(), eq(ORDER.value()));
        var receipt = ArgumentCaptor.forClass(String.class);
        writes.verify(fixture.jdbc).queryForObject(receipt.capture(), eq(Boolean.class), eq(ADVERSE), eq(RECOVERY),
                eq(ORDER.value()), eq(RECOVERED_VERSION));
        var insert = ArgumentCaptor.forClass(String.class);
        writes.verify(fixture.jdbc).update(insert.capture(), eq(RECOVERY), eq(ADVERSE), eq(ORDER.value()),
                eq(RECOVERED_VERSION));
        writes.verify(fixture.connection).commit();
        verify(fixture.connection, never()).rollback();
        assertRecoveryEvidence(receipt.getValue());
        assertRecoveryEvidence(insert.getValue());
        assertSqlContains(receipt.getValue(),
                "WHERE adverse.reconciliation_id = ?",
                RECEIPT_KEY + " AND receipt.order_id=? AND receipt.recovered_order_version=?",
                "receipt.adverse_decision_id = adverse.reconciliation_id",
                "receipt.order_id = adverse.order_id",
                "receipt.recovered_order_version - 1 = recovered.local_version",
                "receipt.recorded_at >= recovered.observed_at",
                "o.version >= receipt.recovered_order_version",
                "(o.version > receipt.recovered_order_version OR o.state = recovered.state_after)",
                "o.broker_order_id = receipt.broker_order_id");
        assertSqlContains(insert.getValue(),
                INSERT,
                "WHERE adverse.reconciliation_id = ? AND o.order_id = ? AND o.version = ?",
                "recovered.local_version = o.version - 1",
                "o.state = recovered.state_after AND o.broker_order_id IS NOT NULL",
                "recovered.observed_at <= clock_timestamp()",
                "SELECT adverse.reconciliation_id, recovered.reconciliation_id, o.order_id, o.version, o.broker_order_id",
                APPEND_ONLY);
    }

    @Test
    void exactReceiptRetryCommitsWithoutWritingAnotherResolution() throws SQLException {
        var fixture = new Fixture();
        fixture.receipt(true);

        assertTrue(fixture.resolutions.resolve(ORDER, RECOVERED_VERSION, ADVERSE, RECOVERY));

        var reads = inOrder(fixture.jdbc, fixture.connection);
        reads.verify(fixture.jdbc).query(eq(LOCK), ArgumentMatchers.<RowMapper<UUID>>any(), eq(ORDER.value()));
        reads.verify(fixture.jdbc).queryForObject(contains(RECEIPT_KEY), eq(Boolean.class), eq(ADVERSE), eq(RECOVERY),
                eq(ORDER.value()), eq(RECOVERED_VERSION));
        reads.verify(fixture.connection).commit();
        verify(fixture.jdbc, never()).update(anyString(), any(Object[].class));
    }

    @Test
    void failedCommitCannotAcknowledgeTheResolution() throws SQLException {
        var fixture = new Fixture();
        fixture.receipt(false);
        fixture.insert(ORDER, ADVERSE, RECOVERY, RECOVERED_VERSION, 1);
        doThrow(new SQLException("mock commit failure")).when(fixture.connection).commit();

        assertThrows(TransactionException.class,
                () -> fixture.resolutions.resolve(ORDER, RECOVERED_VERSION, ADVERSE, RECOVERY));

        var writes = inOrder(fixture.jdbc, fixture.connection);
        writes.verify(fixture.jdbc).update(contains(INSERT), eq(RECOVERY), eq(ADVERSE), eq(ORDER.value()),
                eq(RECOVERED_VERSION));
        writes.verify(fixture.connection).commit();
        writes.verify(fixture.connection).rollback();
    }

    @Test
    void nonpositiveVersionAndIdenticalAuditsAreRejectedBeforeOpeningATransaction() throws SQLException {
        var fixture = new Fixture();

        assertFalse(fixture.resolutions.resolve(ORDER, 0, ADVERSE, RECOVERY));
        assertFalse(fixture.resolutions.resolve(ORDER, RECOVERED_VERSION, ADVERSE, ADVERSE));

        verifyNoInteractions(fixture.dataSource, fixture.connection);
    }

    private enum LockMismatch { MISSING, FOREIGN, MULTIPLE }

    @ParameterizedTest
    @EnumSource(LockMismatch.class)
    void missingOrWrongLockedOrderStopsBeforeReceiptReadOrWrite(LockMismatch mismatch) throws SQLException {
        var fixture = new Fixture();
        var rows = switch (mismatch) {
            case MISSING -> List.<UUID>of();
            case FOREIGN -> List.of(UUID.randomUUID());
            case MULTIPLE -> List.of(ORDER.value(), ORDER.value());
        };
        doReturn(rows).when(fixture.jdbc).query(eq(LOCK), ArgumentMatchers.<RowMapper<UUID>>any(), eq(ORDER.value()));

        assertFalse(fixture.resolutions.resolve(ORDER, RECOVERED_VERSION, ADVERSE, RECOVERY));

        verify(fixture.jdbc, never()).queryForObject(anyString(), eq(Boolean.class), any(Object[].class));
        verify(fixture.jdbc, never()).update(anyString(), any(Object[].class));
    }

    private enum ChangedBinding { ADVERSE_DECISION, RECOVERY_DECISION, OLDER_VERSION, NEWER_VERSION }

    @ParameterizedTest
    @EnumSource(ChangedBinding.class)
    void changedAuditOrVersionCannotAdoptOrOverwriteAReceipt(ChangedBinding change) throws SQLException {
        var fixture = new Fixture();
        fixture.receipt(true);
        var adverse = change == ChangedBinding.ADVERSE_DECISION ? UUID.randomUUID() : ADVERSE;
        var recovery = change == ChangedBinding.RECOVERY_DECISION ? UUID.randomUUID() : RECOVERY;
        var version = switch (change) {
            case OLDER_VERSION -> RECOVERED_VERSION - 1;
            case NEWER_VERSION -> RECOVERED_VERSION + 1;
            default -> RECOVERED_VERSION;
        };
        fixture.receipt(ORDER, adverse, recovery, version, false);
        fixture.insert(ORDER, adverse, recovery, version, 0);

        assertFalse(fixture.resolutions.resolve(ORDER, version, adverse, recovery));
        assertTrue(fixture.resolutions.resolve(ORDER, RECOVERED_VERSION, ADVERSE, RECOVERY));

        verify(fixture.jdbc).queryForObject(contains(RECEIPT_KEY), eq(Boolean.class), eq(adverse), eq(recovery),
                eq(ORDER.value()), eq(version));
        var insert = ArgumentCaptor.forClass(String.class);
        verify(fixture.jdbc).update(insert.capture(), eq(recovery), eq(adverse), eq(ORDER.value()), eq(version));
        verify(fixture.jdbc).update(anyString(), any(Object[].class));
        assertSqlContains(insert.getValue(), INSERT, APPEND_ONLY);
    }

    @Test
    void exactAuditIdsCannotReuseTheReceiptAcrossTwoExistingOrders() throws SQLException {
        var fixture = new Fixture();
        fixture.receipt(true);
        var other = new OrderId(UUID.randomUUID());
        doReturn(List.of(other.value())).when(fixture.jdbc)
                .query(eq(LOCK), ArgumentMatchers.<RowMapper<UUID>>any(), eq(other.value()));
        fixture.receipt(other, ADVERSE, RECOVERY, RECOVERED_VERSION, false);
        fixture.insert(other, ADVERSE, RECOVERY, RECOVERED_VERSION, 0);

        assertFalse(fixture.resolutions.resolve(other, RECOVERED_VERSION, ADVERSE, RECOVERY));
        assertTrue(fixture.resolutions.resolve(ORDER, RECOVERED_VERSION, ADVERSE, RECOVERY));

        verify(fixture.jdbc).queryForObject(contains(RECEIPT_KEY), eq(Boolean.class), eq(ADVERSE), eq(RECOVERY),
                eq(other.value()), eq(RECOVERED_VERSION));
        verify(fixture.jdbc).update(contains(INSERT), eq(RECOVERY), eq(ADVERSE), eq(other.value()), eq(RECOVERED_VERSION));
        verify(fixture.jdbc).update(anyString(), any(Object[].class));
    }

    private static void assertRecoveryEvidence(String sql) {
        assertSqlContains(sql,
                "adverse.outcome IN ('AMBIGUOUS','CONFLICT','BROKER_ORDER_MISSING','BROKER_STATE_UNAVAILABLE')",
                "adverse.state_before = 'SUBMITTING' AND adverse.state_after = 'SUBMITTING'",
                "recovered.outcome = 'ADVANCED' AND recovered.reason = 'VERIFIED_CORRELATION_RECOVERED'",
                "recovered.state_before = 'SUBMITTING' AND recovered.state_after = 'SUBMITTED'",
                "recovered.order_id = adverse.order_id AND recovered.local_version = adverse.local_version",
                "recovered.observed_at >= adverse.observed_at");
    }

    private static void assertSqlContains(String sql, String... fragments) {
        var statement = sql.replaceAll("\\s+", " ").trim();
        for (var fragment : fragments) assertTrue(statement.contains(fragment), () -> "Missing SQL guard " + fragment);
    }

    private static final class Fixture {
        private final DataSource dataSource = mock(DataSource.class);
        private final Connection connection = mock(Connection.class);
        private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
        private final PostgresReconciliationResolutions resolutions;

        Fixture() throws SQLException {
            when(jdbc.getDataSource()).thenReturn(dataSource);
            when(dataSource.getConnection()).thenReturn(connection);
            when(connection.getAutoCommit()).thenReturn(true);
            when(jdbc.query(eq(LOCK), ArgumentMatchers.<RowMapper<UUID>>any(), eq(ORDER.value()))).thenAnswer(call -> {
                var row = mock(ResultSet.class);
                when(row.getObject("order_id", UUID.class)).thenReturn(ORDER.value());
                return List.of(call.<RowMapper<UUID>>getArgument(1).mapRow(row, 0));
            });
            resolutions = new PostgresReconciliationResolutions(jdbc);
        }

        void receipt(boolean exists) {
            receipt(ORDER, ADVERSE, RECOVERY, RECOVERED_VERSION, exists);
        }

        void receipt(OrderId order, UUID adverse, UUID recovery, long version, boolean exists) {
            when(jdbc.queryForObject(contains(RECEIPT_KEY), eq(Boolean.class), eq(adverse), eq(recovery),
                    eq(order.value()), eq(version))).thenReturn(exists);
        }

        void insert(OrderId order, UUID adverse, UUID recovery, long version, int rows) {
            when(jdbc.update(contains(INSERT), eq(recovery), eq(adverse), eq(order.value()), eq(version))).thenReturn(rows);
        }
    }
}
