package com.kitehybrid.platform.order.infrastructure;

import com.kitehybrid.platform.broker.domain.read.BrokerTrade;
import com.kitehybrid.platform.broker.domain.read.TradingReadTypes.Product;
import com.kitehybrid.platform.broker.domain.read.TradingReadTypes.Side;
import com.kitehybrid.platform.order.application.OrderMutationStore.Attempt;
import com.kitehybrid.platform.order.application.OrderMutationStore.Status;
import com.kitehybrid.platform.order.domain.OrderRecord;
import com.kitehybrid.platform.order.domain.OrderState;
import com.kitehybrid.platform.order.domain.command.ModifyOrder;
import com.kitehybrid.platform.order.domain.command.OrderCommandValidationException;
import com.kitehybrid.platform.order.domain.command.OrderProduct;
import com.kitehybrid.platform.order.domain.command.OrderSide;
import com.kitehybrid.platform.order.domain.command.OrderType;
import com.kitehybrid.platform.order.domain.command.OrderValidity;
import com.kitehybrid.platform.order.domain.command.OrderVariety;
import com.kitehybrid.platform.order.domain.command.PlaceOrder;
import com.kitehybrid.platform.reconciliation.domain.ReconciliationDecision;
import com.kitehybrid.platform.reconciliation.domain.ReconciliationOutcome;
import com.kitehybrid.platform.reconciliation.domain.ReconciliationReason;
import com.kitehybrid.platform.shared.domain.Identifiers.InstrumentId;
import com.kitehybrid.platform.shared.domain.Identifiers.OrderId;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.transaction.TransactionException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class PostgresOrderMutationStoreTest {
    private static final Instant NOW = Instant.parse("2026-12-17T04:10:00Z");
    private static final Instant OBSERVED = NOW.plusSeconds(1);
    private static final String KEY = "modify:sealed-mock";
    private static final String BROKER_ID = "mock-broker-order";
    private static final UUID APPROVAL = UUID.fromString("a00d0000-0000-4000-8000-000000000001");
    private static final OrderId ORDER = new OrderId(UUID.fromString("a00d0000-0000-4000-8000-000000000002"));
    private static final InstrumentId INSTRUMENT = new InstrumentId(UUID.fromString("a00d0000-0000-4000-8000-000000000003"));
    private static final BigDecimal ORIGINAL_LIMIT = new BigDecimal("100");
    private static final BigDecimal MODIFIED_LIMIT = new BigDecimal("101");
    private static final OrderRecord OPEN = new OrderRecord(ORDER, place(5, ORIGINAL_LIMIT), OrderState.OPEN,
            Optional.of(BROKER_ID), Optional.empty(), NOW.minusSeconds(10), NOW.minusSeconds(1), 7);
    private static final Attempt PROPOSED = attempt(4, APPROVAL);
    private static final OrderRecord MODIFIED = new OrderRecord(ORDER, place(4, MODIFIED_LIMIT), OrderState.PARTIALLY_FILLED,
            Optional.of(BROKER_ID), Optional.empty(), OPEN.createdAt(), OBSERVED, 8);
    private static final ReconciliationDecision DECISION = new ReconciliationDecision(
            UUID.fromString("a00d0000-0000-4000-8000-000000000004"), ORDER, OPEN.state(), Optional.of(MODIFIED.state()),
            ReconciliationOutcome.PARTIALLY_FILLED, ReconciliationReason.FILLS_OBSERVED, OBSERVED, OPEN.version());
    private static final BrokerTrade FILL = new BrokerTrade("mock-trade", BROKER_ID, Optional.empty(), INSTRUMENT,
            Side.BUY, Product.INTRADAY, 1, ORIGINAL_LIMIT, OBSERVED, Optional.empty());
    private static final String LOCK_ORDER = "SELECT order_id FROM trading.orders WHERE order_id=? FOR UPDATE";
    private static final String READ_ORDER = "SELECT * FROM trading.orders WHERE order_id=?";
    private static final String INSERT_KEY = "INSERT INTO trading.order_idempotency";
    private static final String INSERT_MUTATION = "INSERT INTO trading.order_mutations";
    private static final String INSERT_DECISION = "INSERT INTO trading.reconciliation_decisions";
    private static final String INSERT_TRADE = "INSERT INTO trading.reconciliation_trades";
    private static final String UPDATE_LIFECYCLE = "UPDATE trading.orders SET state=";
    private static final String UPDATE_TERMS = "UPDATE trading.orders SET order_type=";
    private static final String CLOSE_MUTATION = "UPDATE trading.order_mutations";

    @Test void grantDispatchAfterTheExclusiveClaimCommits() throws Exception {
        var fixture = new Fixture();
        var recheck = mock(Runnable.class);

        var claim = fixture.store.claim(OPEN, PROPOSED, recheck);

        assertTrue(claim.dispatch());
        assertEquals(PROPOSED, claim.attempt());
        var ordered = inOrder(fixture.connection, fixture.jdbc, recheck);
        ordered.verify(fixture.connection).setAutoCommit(false);
        ordered.verify(fixture.jdbc).query(eq(LOCK_ORDER), ArgumentMatchers.<RowMapper<UUID>>any(), eq(ORDER.value()));
        ordered.verify(fixture.jdbc).update(contains(INSERT_KEY), any(Object[].class));
        ordered.verify(fixture.jdbc).update(contains(INSERT_MUTATION), any(Object[].class));
        ordered.verify(recheck).run();
        ordered.verify(fixture.connection).commit();
        verify(fixture.connection, never()).rollback();
    }

    @Test void uncertainCommitCannotGrantDispatch() throws Exception {
        var fixture = new Fixture();
        doThrow(new SQLException("mock commit failure")).when(fixture.connection).commit();

        assertThrows(TransactionException.class, () -> fixture.store.claim(OPEN, PROPOSED, () -> {}));

        var ordered = inOrder(fixture.connection, fixture.jdbc);
        ordered.verify(fixture.jdbc).update(contains(INSERT_MUTATION), any(Object[].class));
        ordered.verify(fixture.connection).commit();
        ordered.verify(fixture.connection).close();
    }

    @Test void sameCommandReplaysTheOriginalApprovalWithoutClaimingAnotherDispatch() throws Exception {
        var fixture = new Fixture();
        fixture.hasSavedClaim();
        var recheck = mock(Runnable.class);
        var laterApproval = attempt(4, UUID.fromString("a00d0000-0000-4000-8000-000000000005"));

        var replay = fixture.store.claim(OPEN, laterApproval, recheck);

        assertFalse(replay.dispatch());
        assertEquals(PROPOSED, replay.attempt());
        verifyNoInteractions(recheck);
        verify(fixture.jdbc, never()).update(anyString(), any(Object[].class));
    }

    @Test void sameKeyWithChangedTermsRollsBackTheConflictingClaim() throws Exception {
        var fixture = new Fixture();
        fixture.hasSavedClaim();
        var recheck = mock(Runnable.class);

        var rejected = assertThrows(OrderCommandValidationException.class,
                () -> fixture.store.claim(OPEN, attempt(3, APPROVAL), recheck));

        assertEquals("IDEMPOTENCY_CONFLICT", rejected.getMessage());
        verifyNoInteractions(recheck);
        fixture.verifyRejectedClaim();
    }

    @Test void outstandingMutationRollsBackTheNewClaim() throws Exception {
        var fixture = new Fixture();
        when(fixture.jdbc.queryForObject(contains("trading.order_mutations"), eq(Boolean.class), eq(ORDER.value())))
                .thenReturn(true);

        var rejected = assertThrows(OrderCommandValidationException.class,
                () -> fixture.store.claim(OPEN, PROPOSED, () -> {}));

        assertEquals("ORDER_MUTATION_PENDING", rejected.getMessage());
        fixture.verifyRejectedClaim();
    }

    @Test void staleOrderRevisionRollsBackTheNewClaim() throws Exception {
        var fixture = new Fixture();
        when(fixture.orderRow.getLong("version")).thenReturn(OPEN.version() + 1);

        var rejected = assertThrows(OrderCommandValidationException.class,
                () -> fixture.store.claim(OPEN, PROPOSED, () -> {}));

        assertEquals("ORDER_VERSION_CHANGED", rejected.getMessage());
        fixture.verifyRejectedClaim();
    }

    @Test void missingLockedRowPreventsAnUnlockedReadFromAdmittingTheClaim() throws Exception {
        var fixture = new Fixture();
        doReturn(List.of()).when(fixture.jdbc).query(eq(LOCK_ORDER), ArgumentMatchers.<RowMapper<UUID>>any(), eq(ORDER.value()));

        var rejected = assertThrows(OrderCommandValidationException.class,
                () -> fixture.store.claim(OPEN, PROPOSED, () -> {}));

        assertEquals("ORDER_VERSION_CHANGED", rejected.getMessage());
        verify(fixture.jdbc, never()).query(eq(READ_ORDER), ArgumentMatchers.<RowMapper<OrderRecord>>any(), eq(ORDER.value()));
        fixture.verifyRejectedClaim();
    }

    @Test void failedMutationInsertRollsBackTheIdempotencyKey() throws Exception {
        var fixture = new Fixture();
        doReturn(0).when(fixture.jdbc).update(contains(INSERT_MUTATION), any(Object[].class));

        var rejected = assertThrows(IllegalStateException.class,
                () -> fixture.store.claim(OPEN, PROPOSED, () -> {}));

        assertEquals("ORDER_MUTATION_CLAIM_WRITE_FAILED", rejected.getMessage());
        var ordered = inOrder(fixture.jdbc, fixture.connection);
        ordered.verify(fixture.jdbc).update(contains(INSERT_KEY), any(Object[].class));
        ordered.verify(fixture.jdbc).update(contains(INSERT_MUTATION), any(Object[].class));
        ordered.verify(fixture.connection).rollback();
        verify(fixture.connection, never()).commit();
    }

    @Test void lostPrecommitApprovalRollsBackTheClaimWrites() throws Exception {
        var fixture = new Fixture();
        Runnable recheck = () -> {
            if (fixture.mutationInserted) throw new OrderCommandValidationException("mock approval expired");
        };

        var rejected = assertThrows(OrderCommandValidationException.class,
                () -> fixture.store.claim(OPEN, PROPOSED, recheck));

        assertEquals("mock approval expired", rejected.getMessage());
        var ordered = inOrder(fixture.jdbc, fixture.connection);
        ordered.verify(fixture.jdbc).update(contains(INSERT_KEY), any(Object[].class));
        ordered.verify(fixture.jdbc).update(contains(INSERT_MUTATION), any(Object[].class));
        ordered.verify(fixture.connection).rollback();
        verify(fixture.connection, never()).commit();
    }

    @Test void reconcileCommitsFillAuditLifecycleTermsAndMutationTogether() throws Exception {
        var fixture = new Fixture();
        fixture.hasSavedClaim();
        fixture.acceptReconciliation(1);

        assertTrue(fixture.store.reconcile(PROPOSED, OPEN, MODIFIED, Status.APPLIED, DECISION, List.of(FILL)));

        var ordered = inOrder(fixture.jdbc, fixture.connection);
        ordered.verify(fixture.jdbc).update(contains(INSERT_DECISION), any(Object[].class));
        ordered.verify(fixture.jdbc).update(contains(INSERT_TRADE), any(Object[].class));
        ordered.verify(fixture.jdbc).update(contains(UPDATE_LIFECYCLE), any(Object[].class));
        ordered.verify(fixture.jdbc).update(contains(UPDATE_TERMS), any(Object[].class));
        ordered.verify(fixture.jdbc).update(contains(CLOSE_MUTATION), eq(Status.APPLIED.name()),
                eq(Timestamp.from(OBSERVED)), eq(DECISION.reconciliationId()), eq(KEY), eq(ORDER.value()),
                eq(OPEN.version()), eq(BROKER_ID), eq(APPROVAL), eq(Timestamp.from(NOW)), eq(KEY),
                eq(ORDER.value()), eq(fixture.savedFingerprint));
        ordered.verify(fixture.connection).commit();
        verify(fixture.connection, never()).rollback();
    }

    @Test void reconcileRollsBackFillAuditAndOrderWritesWhenTheMutationCannotClose() throws Exception {
        var fixture = new Fixture();
        fixture.hasSavedClaim();
        fixture.acceptReconciliation(0);

        assertFalse(fixture.store.reconcile(PROPOSED, OPEN, MODIFIED, Status.APPLIED, DECISION, List.of(FILL)));

        var ordered = inOrder(fixture.jdbc, fixture.connection);
        ordered.verify(fixture.jdbc).update(contains(INSERT_TRADE), any(Object[].class));
        ordered.verify(fixture.jdbc).update(contains(UPDATE_TERMS), any(Object[].class));
        ordered.verify(fixture.jdbc).update(contains(CLOSE_MUTATION), any(Object[].class));
        ordered.verify(fixture.connection).rollback();
        verify(fixture.connection, never()).commit();
    }

    private static PlaceOrder place(long quantity, BigDecimal limit) {
        return new PlaceOrder("place:sealed-mock", INSTRUMENT, OrderSide.BUY, quantity, OrderType.LIMIT,
                OrderProduct.INTRADAY, OrderValidity.DAY, Optional.of(limit), Optional.empty(), 0, OrderVariety.REGULAR);
    }

    private static Attempt attempt(long quantity, UUID approval) {
        var command = new ModifyOrder(KEY, ORDER, OrderType.LIMIT, quantity, Optional.of(MODIFIED_LIMIT),
                Optional.empty(), 0, OrderValidity.DAY);
        return new Attempt(command, ORDER, OPEN.version(), BROKER_ID, approval, NOW, Status.PENDING);
    }

    private static final class Fixture {
        private final DataSource dataSource = mock(DataSource.class);
        private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
        private final Connection connection = mock(Connection.class);
        private final ResultSet orderRow = mock(ResultSet.class);
        private final PostgresOrderMutationStore store;
        private boolean mutationInserted;
        private String savedFingerprint;

        private Fixture() throws Exception {
            when(jdbc.getDataSource()).thenReturn(dataSource);
            when(dataSource.getConnection()).thenReturn(connection);
            when(connection.getAutoCommit()).thenReturn(true);
            store = new PostgresOrderMutationStore(jdbc);
            bindOrderRow();

            when(jdbc.queryForObject(contains("trading.order_mutations"), eq(Boolean.class), eq(ORDER.value())))
                    .thenReturn(false);
            when(jdbc.update(contains(INSERT_KEY), any(Object[].class))).thenReturn(1);
            when(jdbc.update(contains(INSERT_MUTATION), any(Object[].class))).thenAnswer(call -> {
                mutationInserted = true;
                return 1;
            });
        }

        private void bindOrderRow() throws Exception {
            when(orderRow.getObject("instrument_id", UUID.class)).thenReturn(INSTRUMENT.value());
            when(orderRow.getObject("order_id", UUID.class)).thenReturn(ORDER.value());
            when(orderRow.getString("idempotency_key")).thenReturn(OPEN.command().idempotencyKey());
            when(orderRow.getString("side")).thenReturn(OPEN.command().side().name());
            when(orderRow.getLong("quantity")).thenReturn(OPEN.command().quantity());
            when(orderRow.getString("order_type")).thenReturn(OPEN.command().orderType().name());
            when(orderRow.getString("product")).thenReturn(OPEN.command().product().name());
            when(orderRow.getString("validity")).thenReturn(OPEN.command().validity().name());
            when(orderRow.getBigDecimal("limit_price")).thenReturn(ORIGINAL_LIMIT);
            when(orderRow.getString("variety")).thenReturn(OPEN.command().variety().name());
            when(orderRow.getString("state")).thenReturn(OPEN.state().name());
            when(orderRow.getString("broker_order_id")).thenReturn(BROKER_ID);
            when(orderRow.getTimestamp("created_at")).thenReturn(Timestamp.from(OPEN.createdAt()));
            when(orderRow.getTimestamp("updated_at")).thenReturn(Timestamp.from(OPEN.updatedAt()));
            when(orderRow.getLong("version")).thenReturn(OPEN.version());
            when(jdbc.query(eq(LOCK_ORDER), ArgumentMatchers.<RowMapper<UUID>>any(), eq(ORDER.value())))
                    .thenAnswer(call -> List.of(call.<RowMapper<UUID>>getArgument(1).mapRow(orderRow, 0)));
            when(jdbc.query(eq(READ_ORDER), ArgumentMatchers.<RowMapper<OrderRecord>>any(), eq(ORDER.value())))
                    .thenAnswer(call -> List.of(call.<RowMapper<OrderRecord>>getArgument(1).mapRow(orderRow, 0)));
        }

        private void hasSavedClaim() throws Exception {
            assertTrue(store.claim(OPEN, PROPOSED, () -> {}).dispatch());
            var fingerprint = ArgumentCaptor.forClass(String.class);
            verify(jdbc).update(contains(INSERT_KEY), eq(KEY), fingerprint.capture(), eq(ORDER.value()));
            savedFingerprint = fingerprint.getValue();
            var row = mock(ResultSet.class);
            when(row.getString("idempotency_key")).thenReturn(KEY);
            when(row.getString("command_kind")).thenReturn("MODIFY");
            when(row.getObject("order_id", UUID.class)).thenReturn(ORDER.value());
            when(row.getLong("order_version")).thenReturn(OPEN.version());
            when(row.getString("broker_order_id")).thenReturn(BROKER_ID);
            when(row.getObject("approval_id", UUID.class)).thenReturn(APPROVAL);
            when(row.getTimestamp("claimed_at")).thenReturn(Timestamp.from(NOW));
            when(row.getString("status")).thenReturn(Status.PENDING.name());
            var command = (ModifyOrder) PROPOSED.command();
            when(row.getString("order_type")).thenReturn(command.orderType().name());
            when(row.getLong("quantity")).thenReturn(command.quantity());
            when(row.getBigDecimal("limit_price")).thenReturn(MODIFIED_LIMIT.setScale(2));
            when(row.getLong("disclosed_quantity")).thenReturn(command.disclosedQuantity());
            when(row.getString("validity")).thenReturn(command.validity().name());
            when(row.getString("command_fingerprint")).thenReturn(savedFingerprint);
            when(jdbc.query(contains("trading.order_mutations m"), ArgumentMatchers.<RowMapper<Attempt>>any(), eq(KEY)))
                    .thenAnswer(call -> List.of(call.<RowMapper<Attempt>>getArgument(1).mapRow(row, 0)));
            clearInvocations(jdbc, connection);
        }

        private void verifyRejectedClaim() throws Exception {
            verify(jdbc, never()).update(anyString(), any(Object[].class));
            verify(connection).rollback();
            verify(connection, never()).commit();
        }

        private void acceptReconciliation(int closedRows) {
            when(jdbc.queryForObject(eq("SELECT version FROM trading.orders WHERE order_id=?"), eq(Long.class),
                    eq(ORDER.value()))).thenReturn(OPEN.version());
            for (var sql : List.of(INSERT_DECISION, INSERT_TRADE, UPDATE_LIFECYCLE, UPDATE_TERMS)) {
                when(jdbc.update(contains(sql), any(Object[].class))).thenReturn(1);
            }
            when(jdbc.update(contains(CLOSE_MUTATION), any(Object[].class))).thenReturn(closedRows);
        }
    }
}
