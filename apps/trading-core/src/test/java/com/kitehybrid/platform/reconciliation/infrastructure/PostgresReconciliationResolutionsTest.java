package com.kitehybrid.platform.reconciliation.infrastructure;

import com.kitehybrid.platform.reconciliation.infrastructure.PostgresReconciliationResolutionProvisioner.Scope;
import com.kitehybrid.platform.shared.domain.Identifiers.OrderId;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.TransactionException;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class PostgresReconciliationResolutionsTest {
    private static final Scope SCOPE = new Scope("v23_db", 55437, "db_owner", "db_reader", "db_writer");
    private static final OrderId ORDER = new OrderId(UUID.randomUUID());
    private static final UUID ADVERSE = UUID.randomUUID();
    private static final UUID RECOVERY = UUID.randomUUID();
    private static final long VERSION = 5;
    private static final String RESOLVE = "SELECT trading.resolve_reconciliation_audit(?::uuid, ?::bigint, ?::uuid, ?::uuid)";

    @Test
    void bindsExactArgumentsToTheProvisionedWriterRoutineOnEveryReplay() throws SQLException {
        var fixture = new Fixture(true);
        fixture.answer(ORDER, VERSION, ADVERSE, RECOVERY, true);

        assertTrue(fixture.resolutions.resolve(ORDER, VERSION, ADVERSE, RECOVERY));
        assertTrue(fixture.resolutions.resolve(ORDER, VERSION, ADVERSE, RECOVERY));

        var writes = inOrder(fixture.connection, fixture.jdbc);
        for (int replay = 0; replay < 2; replay++) {
            writes.verify(fixture.connection).setAutoCommit(false);
            writes.verify(fixture.jdbc).execute(org.mockito.ArgumentMatchers.<ConnectionCallback<Boolean>>any());
            writes.verify(fixture.jdbc).queryForObject(RESOLVE, Boolean.class, ORDER.value(), VERSION, ADVERSE, RECOVERY);
            writes.verify(fixture.connection).commit();
        }
        verify(fixture.jdbc, never()).update(anyString(), any(Object[].class));
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(booleans = false)
    void wrongTargetOrUnprovisionedWriterDoesNotCallTheRoutine(Boolean verified) throws SQLException {
        var fixture = new Fixture(verified);

        assertFalse(fixture.resolutions.resolve(ORDER, VERSION, ADVERSE, RECOVERY));

        verify(fixture.jdbc, never()).queryForObject(anyString(), eq(Boolean.class), any(Object[].class));
    }

    @Test
    void otherOrdersVersionsAndAuditBindingsCannotReuseTheExactReceipt() throws SQLException {
        var fixture = new Fixture(true);
        var otherOrder = new OrderId(UUID.randomUUID());
        var otherAudit = UUID.randomUUID();
        fixture.answer(otherOrder, VERSION, ADVERSE, RECOVERY, false);
        fixture.answer(ORDER, VERSION + 1, ADVERSE, RECOVERY, false);
        fixture.answer(ORDER, VERSION, ADVERSE, otherAudit, null);
        fixture.answer(ORDER, VERSION, ADVERSE, RECOVERY, true);

        assertFalse(fixture.resolutions.resolve(otherOrder, VERSION, ADVERSE, RECOVERY));
        assertFalse(fixture.resolutions.resolve(ORDER, VERSION + 1, ADVERSE, RECOVERY));
        assertFalse(fixture.resolutions.resolve(ORDER, VERSION, ADVERSE, otherAudit));
        assertTrue(fixture.resolutions.resolve(ORDER, VERSION, ADVERSE, RECOVERY));

        verify(fixture.jdbc).queryForObject(RESOLVE, Boolean.class, otherOrder.value(), VERSION, ADVERSE, RECOVERY);
        verify(fixture.jdbc).queryForObject(RESOLVE, Boolean.class, ORDER.value(), VERSION + 1, ADVERSE, RECOVERY);
        verify(fixture.jdbc).queryForObject(RESOLVE, Boolean.class, ORDER.value(), VERSION, ADVERSE, otherAudit);
        verify(fixture.jdbc).queryForObject(RESOLVE, Boolean.class, ORDER.value(), VERSION, ADVERSE, RECOVERY);
        verify(fixture.connection, times(4)).commit();
    }

    @Test
    void failedCommitCannotAcknowledgeTheResolution() throws SQLException {
        var fixture = new Fixture(true);
        fixture.answer(ORDER, VERSION, ADVERSE, RECOVERY, true);
        doThrow(new SQLException("mock commit failure")).when(fixture.connection).commit();

        assertThrows(TransactionException.class, () -> fixture.resolutions.resolve(ORDER, VERSION, ADVERSE, RECOVERY));

        var writes = inOrder(fixture.jdbc, fixture.connection);
        writes.verify(fixture.jdbc).queryForObject(RESOLVE, Boolean.class, ORDER.value(), VERSION, ADVERSE, RECOVERY);
        writes.verify(fixture.connection).commit();
        writes.verify(fixture.connection).rollback();
    }

    @Test
    void rejectsNonpositiveVersionAndIdenticalAuditsBeforeAnyConnection() throws SQLException {
        var fixture = new Fixture(true);

        assertFalse(fixture.resolutions.resolve(ORDER, 0, ADVERSE, RECOVERY));
        assertFalse(fixture.resolutions.resolve(ORDER, VERSION, ADVERSE, ADVERSE));

        verifyNoInteractions(fixture.dataSource, fixture.connection);
    }

    private static final class Fixture {
        private final DataSource dataSource = mock(DataSource.class);
        private final Connection connection = mock(Connection.class);
        private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
        private final PostgresReconciliationResolutions resolutions;

        Fixture(Boolean writerMatches) throws SQLException {
            when(jdbc.getDataSource()).thenReturn(dataSource);
            when(dataSource.getConnection()).thenReturn(connection);
            when(connection.getAutoCommit()).thenReturn(true);
            when(jdbc.execute(org.mockito.ArgumentMatchers.<ConnectionCallback<Boolean>>any())).thenReturn(writerMatches);
            resolutions = new PostgresReconciliationResolutions(jdbc, SCOPE);
        }

        void answer(OrderId order, long version, UUID adverse, UUID recovery, Boolean result) {
            when(jdbc.queryForObject(RESOLVE, Boolean.class, order.value(), version, adverse, recovery)).thenReturn(result);
        }
    }
}
