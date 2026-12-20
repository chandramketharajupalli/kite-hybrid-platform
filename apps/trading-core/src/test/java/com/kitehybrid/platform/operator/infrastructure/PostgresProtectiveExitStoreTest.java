package com.kitehybrid.platform.operator.infrastructure;

import com.kitehybrid.platform.operator.application.GuardedProtectiveExitStore.Link;
import com.kitehybrid.platform.operator.application.IntradayProtectiveExitReview.Status;
import com.kitehybrid.platform.operator.application.IntradayProtectiveExitReview.Window;
import com.kitehybrid.platform.operator.application.IntradayProtectiveExitService.PositionKey;
import com.kitehybrid.platform.operator.application.IntradayProtectiveExitService.Reduction;
import com.kitehybrid.platform.operator.application.ProtectiveExitStore.Attempt;
import com.kitehybrid.platform.operator.application.ProtectiveExitStore.ConfirmedFills;
import com.kitehybrid.platform.operator.application.ProtectiveExitStore.Fill;
import com.kitehybrid.platform.operator.application.ProtectiveExitStore.Reconciliation;
import com.kitehybrid.platform.order.domain.OrderRecord;
import com.kitehybrid.platform.order.domain.OrderState;
import com.kitehybrid.platform.order.domain.command.OrderProduct;
import com.kitehybrid.platform.order.domain.command.OrderSide;
import com.kitehybrid.platform.order.domain.command.OrderType;
import com.kitehybrid.platform.order.domain.command.OrderValidity;
import com.kitehybrid.platform.order.domain.command.OrderVariety;
import com.kitehybrid.platform.order.domain.command.PlaceOrder;
import com.kitehybrid.platform.shared.domain.BrokerCorrelationId;
import com.kitehybrid.platform.shared.domain.Identifiers.InstrumentId;
import com.kitehybrid.platform.shared.domain.Identifiers.OrderId;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class PostgresProtectiveExitStoreTest {
    private static final UUID ACCOUNT = new UUID(0, 1);
    private static final InstrumentId INSTRUMENT = new InstrumentId(new UUID(0, 2));
    private static final OrderId ENTRY = new OrderId(new UUID(0, 3));
    private static final UUID SESSION = new UUID(0, 4);
    private static final LocalDate DATE = LocalDate.parse("2026-12-18");
    private static final PositionKey POSITION = new PositionKey(ACCOUNT, INSTRUMENT, DATE);
    private static final Instant STARTED = Instant.parse("2026-12-18T09:40:00.123456Z");
    private static final Instant UPDATED = STARTED.plusSeconds(3);
    private static final Window WINDOW = new Window(DATE, "a".repeat(64), STARTED, STARTED.plusSeconds(300));
    private static final Reduction OWNED = new Reduction(POSITION, ENTRY, 7, SESSION, 3,
            Status.SQUARE_OFF_REQUIRED, WINDOW);
    private static final BrokerCorrelationId CORRELATION = new BrokerCorrelationId("0123456789abcdef0123");
    private static final String EXIT_ORDER = "mock-exit-order";
    private static final Fill FIRST = new Fill("mock-trade-1", 1, new BigDecimal("100.25"), STARTED.plusSeconds(1));
    private static final Fill SECOND = new Fill("mock-trade-2", 2, new BigDecimal("100.5"), STARTED.plusSeconds(2));
    private static final ConfirmedFills CONFIRMED = new ConfirmedFills(EXIT_ORDER, UPDATED, List.of(FIRST, SECOND));
    private static final String INSERT_CLAIM = "INSERT INTO trading.protective_exit_claims";
    private static final String BEGIN = "UPDATE trading.protective_exit_claims SET correlation=";
    private static final String INSERT_FILL = "INSERT INTO trading.protective_exit_fills";
    private static final String CONFIRM = "UPDATE trading.protective_exit_claims SET broker_order_id=";
    private static final String LOCK_ENTRY = "SELECT trading.lock_protective_entry(?,?,?,?)";
    private static final String LOCK_SELL = "SELECT trading.lock_protective_sell(?,?,?,?)";
    private static final String CREATE_SELL = "SELECT trading.create_protective_sell(?,?,?,?,?,CAST(? AS numeric),?)";
    private static final String ADVANCE_SELL = "SELECT trading.advance_protective_sell(?,?,?,?,?)";
    private static final OrderId EXIT = new OrderId(new UUID(0, 5));
    private static final OrderRecord GUARDED_ENTRY = new OrderRecord(ENTRY, command("mock-protective-entry", OrderSide.BUY),
            OrderState.FILLED, Optional.of("mock-entry-order"), Optional.of(new BrokerCorrelationId("0123456789abcdef0124")),
            Optional.empty(), STARTED.minusSeconds(3), STARTED.minusSeconds(1), OWNED.entryVersion());
    private static final OrderRecord GUARDED_EXIT = new OrderRecord(EXIT, command("mock-protective-exit", OrderSide.SELL),
            OrderState.SUBMITTING, Optional.empty(), Optional.of(CORRELATION), Optional.empty(), STARTED, STARTED, 3);
    private static final String BOUND_ORDER_KEY = "protective-exit:" + CORRELATION.value();
    private static final OrderRecord NEW_GUARDED_EXIT = new OrderRecord(EXIT, command(BOUND_ORDER_KEY, OrderSide.SELL),
            OrderState.SUBMITTING, Optional.empty(), Optional.of(CORRELATION), Optional.empty(), STARTED, STARTED, 0);
    private static final Link GUARDED_LINK = new Link(POSITION, GUARDED_ENTRY, SESSION, EXIT);
    private static final ConfirmedFills PARTIAL = new ConfirmedFills(EXIT_ORDER, FIRST.filledAt(), List.of(FIRST));

    @Test
    void positionUniquenessKeepsTheFirstClaimAcrossRestartsAndChangedTerms() throws Exception {
        var db = new Fixture();
        when(db.jdbc.update(contains(INSERT_CLAIM), any(Object[].class))).thenReturn(1, 0, 0);
        var alternate = new Reduction(POSITION, ENTRY, 8, new UUID(0, 5), 4, Status.TARGET, WINDOW);

        assertTrue(db.store().tryClaim(OWNED));
        assertFalse(db.store().tryClaim(OWNED));
        assertFalse(db.store().tryClaim(alternate));

        var statements = ArgumentCaptor.forClass(String.class);
        var parameters = ArgumentCaptor.forClass(Object[].class);
        var ordered = inOrder(db.connection, db.jdbc);
        ordered.verify(db.connection).setAutoCommit(false);
        ordered.verify(db.jdbc).update(statements.capture(), parameters.capture());
        ordered.verify(db.connection).commit();
        var sql = flatten(statements.getValue());
        assertTrue(sql.contains("FOR SHARE OF entry ON CONFLICT DO NOTHING"));
        assertTrue(sql.contains("entry.order_id=? AND entry.instrument_id=? AND entry.version=?"));
        assertEquals(List.of(ACCOUNT, DATE, SESSION, 3L, Status.SQUARE_OFF_REQUIRED.name(), WINDOW.calendarFingerprint(),
                WINDOW.squareOffAt().getEpochSecond(), WINDOW.squareOffAt().getNano(),
                WINDOW.targetAt().getEpochSecond(), WINDOW.targetAt().getNano(),
                ENTRY.value(), INSTRUMENT.value(), 7L, 3L), List.of(parameters.getValue()));
        verify(db.jdbc, times(3)).update(contains(INSERT_CLAIM), any(Object[].class));
    }

    @Test
    void beginningAnAttemptCommitsTheExactOwnedReductionAndCannotRepeat() throws Exception {
        var db = new Fixture();
        when(db.jdbc.update(contains(BEGIN), any(Object[].class))).thenReturn(1, 0);

        assertTrue(db.store().beginDispatch(OWNED, CORRELATION, STARTED));
        assertFalse(db.store().beginDispatch(OWNED, CORRELATION, STARTED));

        var query = ArgumentCaptor.forClass(String.class);
        var parameters = ArgumentCaptor.forClass(Object[].class);
        verify(db.jdbc, times(2)).update(query.capture(), parameters.capture());
        var sql = flatten(query.getValue());
        for (var field : List.of("account_id", "instrument_id", "trading_date", "entry_order_id",
                "entry_version", "session_id", "owned_quantity", "exit_trigger", "calendar_fingerprint",
                "square_off_second", "square_off_nano", "target_second", "target_nano")) {
            assertTrue(sql.substring(sql.indexOf("WHERE")).contains(field), field);
        }
        assertTrue(sql.contains("correlation IS NULL"));
        assertTrue(List.of(parameters.getValue()).containsAll(List.of(
                ACCOUNT, INSTRUMENT.value(), DATE, ENTRY.value(), 7L, SESSION, 3L, CORRELATION.value())));
        verify(db.connection, times(2)).commit();
    }

    @Test
    void commitFailureWhileBeginningAnAttemptCannotReturnADispatchPermit() throws Exception {
        var db = new Fixture();
        when(db.jdbc.update(contains(BEGIN), any(Object[].class))).thenReturn(1);
        doThrow(new SQLException("mock commit outcome uncertain")).when(db.connection).commit();

        assertThrows(TransactionException.class, () -> db.store().beginDispatch(OWNED, CORRELATION, STARTED));

        var ordered = inOrder(db.connection, db.jdbc);
        ordered.verify(db.jdbc).update(contains(BEGIN), any(Object[].class));
        ordered.verify(db.connection).commit();
        ordered.verify(db.connection).close();
    }

    @Test
    void ambientTransactionCannotGrantADispatchPermit() throws Exception {
        var db = new Fixture();
        var store = db.store();
        var outer = new TransactionTemplate(new DataSourceTransactionManager(db.dataSource));

        outer.executeWithoutResult(status -> assertThrows(IllegalStateException.class,
                () -> store.beginDispatch(OWNED, CORRELATION, STARTED)));

        verify(db.jdbc, never()).update(anyString(), any(Object[].class));
    }

    @Test
    void guardedIntentOrderAndIdempotencyCommitTogetherOnlyOnce() throws Exception {
        var db = new Fixture();
        db.prepareGuardedCreation(1, 0);

        assertTrue(db.guardedStore().beginGuardedDispatch(OWNED, GUARDED_ENTRY, NEW_GUARDED_EXIT));

        var boundIntent = ArgumentCaptor.forClass(Object[].class);
        var fingerprint = ArgumentCaptor.forClass(String.class);
        var ordered = inOrder(db.connection, db.jdbc);
        ordered.verify(db.connection).setAutoCommit(false);
        ordered.verify(db.jdbc).queryForObject(LOCK_ENTRY, UUID.class,
                ENTRY.value(), INSTRUMENT.value(), OWNED.entryVersion(), OWNED.quantity());
        ordered.verify(db.jdbc).update(contains(BEGIN), boundIntent.capture());
        ordered.verify(db.jdbc).query(eq("SELECT * FROM trading.orders WHERE order_id=?"),
                ArgumentMatchers.<RowMapper<OrderRecord>>any(), eq(ENTRY.value()));
        ordered.verify(db.jdbc).queryForObject(eq(CREATE_SELL), eq(UUID.class), eq(ACCOUNT),
                eq(INSTRUMENT.value()), eq(DATE), eq(EXIT.value()), eq(OrderType.LIMIT.name()),
                eq(NEW_GUARDED_EXIT.command().limitPrice().orElseThrow()), fingerprint.capture());
        ordered.verify(db.jdbc).query(contains("JOIN trading.order_idempotency"), ArgumentMatchers.<RowMapper<OrderRecord>>any(),
                eq(BOUND_ORDER_KEY));
        ordered.verify(db.connection).commit();
        assertTrue(List.of(boundIntent.getValue()).containsAll(List.of(
                ACCOUNT, INSTRUMENT.value(), DATE, ENTRY.value(), OWNED.entryVersion(), SESSION, 3L, CORRELATION.value())));
        assertTrue(fingerprint.getValue().matches("[0-9a-f]{64}"));
        db.verifyNoDirectCoreWrites();

        clearInvocations(db.jdbc, db.connection);
        assertFalse(db.guardedStore().beginGuardedDispatch(OWNED, GUARDED_ENTRY, NEW_GUARDED_EXIT));
        verify(db.jdbc).update(contains(BEGIN), any(Object[].class));
        db.verifyNoCreate();
        db.verifyNoDirectCoreWrites();
        verify(db.jdbc, never()).query(contains("JOIN trading.order_idempotency"), ArgumentMatchers.<RowMapper<OrderRecord>>any(),
                eq(BOUND_ORDER_KEY));
    }

    @Test
    void guardedOrderKeyCollisionRollsBackTheDispatchIntent() throws Exception {
        var db = new Fixture();
        db.prepareGuardedCreation(1);
        when(db.jdbc.queryForObject(eq(CREATE_SELL), eq(UUID.class), any(Object[].class))).thenReturn(null);

        assertThrows(IllegalStateException.class,
                () -> db.guardedStore().beginGuardedDispatch(OWNED, GUARDED_ENTRY, NEW_GUARDED_EXIT));

        var ordered = inOrder(db.jdbc, db.connection);
        ordered.verify(db.jdbc).update(contains(BEGIN), any(Object[].class));
        ordered.verify(db.jdbc).queryForObject(eq(CREATE_SELL), eq(UUID.class), any(Object[].class));
        ordered.verify(db.connection).rollback();
        db.verifyNoDirectCoreWrites();
        verify(db.connection, never()).commit();
    }

    @Test
    void missingAuthoritativeEntryRollsBackGuardedIntentBeforeCreatingTheSell() throws Exception {
        var db = new Fixture();
        db.prepareGuardedCreation(1);
        when(db.jdbc.query(eq("SELECT * FROM trading.orders WHERE order_id=?"),
                ArgumentMatchers.<RowMapper<OrderRecord>>any(), eq(ENTRY.value()))).thenReturn(List.of());

        assertFalse(db.guardedStore().beginGuardedDispatch(OWNED, GUARDED_ENTRY, NEW_GUARDED_EXIT));

        var ordered = inOrder(db.jdbc, db.connection);
        ordered.verify(db.jdbc).update(contains(BEGIN), any(Object[].class));
        ordered.verify(db.jdbc).query(eq("SELECT * FROM trading.orders WHERE order_id=?"),
                ArgumentMatchers.<RowMapper<OrderRecord>>any(), eq(ENTRY.value()));
        ordered.verify(db.connection).rollback();
        db.verifyNoCreate();
        db.verifyNoDirectCoreWrites();
        verify(db.connection, never()).commit();
    }

    @Test
    void guardedCommitFailureDoesNotReturnADispatchPermit() throws Exception {
        var db = new Fixture();
        db.prepareGuardedCreation(1);
        doThrow(new SQLException("mock commit outcome uncertain")).when(db.connection).commit();

        assertThrows(TransactionException.class,
                () -> db.guardedStore().beginGuardedDispatch(OWNED, GUARDED_ENTRY, NEW_GUARDED_EXIT));

        var ordered = inOrder(db.jdbc, db.connection);
        ordered.verify(db.jdbc).update(contains(BEGIN), any(Object[].class));
        ordered.verify(db.jdbc).queryForObject(eq(CREATE_SELL), eq(UUID.class), any(Object[].class));
        ordered.verify(db.connection).commit();
        ordered.verify(db.connection).close();
    }

    @Test
    void guardedAndStandaloneDispatchEntryPointsRemainSeparate() throws Exception {
        var db = new Fixture();

        assertFalse(db.guardedStore().beginDispatch(OWNED, CORRELATION, STARTED));
        assertFalse(db.store().beginGuardedDispatch(OWNED, GUARDED_ENTRY, NEW_GUARDED_EXIT));
        assertEquals(Optional.empty(), db.store().boundExitOrder(POSITION, ENTRY, OWNED.entryVersion(), SESSION));

        verify(db.jdbc, never()).update(anyString(), any(Object[].class));
        verifyNoInteractions(db.connection);
    }

    @Test
    void guardedClaimRequiresAnExactScopedEntryLockBeforeInsert() throws Exception {
        var db = new Fixture();
        when(db.jdbc.queryForObject(LOCK_ENTRY, UUID.class, ENTRY.value(), INSTRUMENT.value(),
                OWNED.entryVersion(), OWNED.quantity())).thenReturn(EXIT.value(), ENTRY.value());
        when(db.jdbc.update(contains(INSERT_CLAIM), any(Object[].class))).thenReturn(1);

        assertFalse(db.guardedStore().tryClaim(OWNED));
        verify(db.jdbc, never()).update(contains(INSERT_CLAIM), any(Object[].class));
        clearInvocations(db.jdbc, db.connection);

        assertTrue(db.guardedStore().tryClaim(OWNED));
        var query = ArgumentCaptor.forClass(String.class);
        var ordered = inOrder(db.jdbc, db.connection);
        ordered.verify(db.jdbc).queryForObject(LOCK_ENTRY, UUID.class,
                ENTRY.value(), INSTRUMENT.value(), OWNED.entryVersion(), OWNED.quantity());
        ordered.verify(db.jdbc).update(query.capture(), any(Object[].class));
        ordered.verify(db.connection).commit();
        assertTrue(flatten(query.getValue()).contains(INSERT_CLAIM));
        assertFalse(flatten(query.getValue()).contains("FOR SHARE"));
        db.verifyNoDirectCoreWrites();
    }

    @Test
    void recoveryResolvesOnlyTheBoundCanonicalSellInTheExactScope() throws Exception {
        var db = new Fixture();
        var row = mock(ResultSet.class);
        when(row.getObject("order_id", UUID.class)).thenReturn(EXIT.value());
        when(db.jdbc.query(contains("JOIN trading.orders"), ArgumentMatchers.<RowMapper<OrderId>>any(),
                eq(ACCOUNT), eq(INSTRUMENT.value()), eq(DATE), eq(ENTRY.value()), eq(OWNED.entryVersion()), eq(SESSION)))
                .thenAnswer(call -> List.of(call.<RowMapper<OrderId>>getArgument(1).mapRow(row, 0)));

        assertEquals(Optional.of(EXIT), db.guardedStore().boundExitOrder(POSITION, ENTRY, OWNED.entryVersion(), SESSION));

        var statement = ArgumentCaptor.forClass(String.class);
        verify(db.jdbc).query(statement.capture(), ArgumentMatchers.<RowMapper<OrderId>>any(),
                eq(ACCOUNT), eq(INSTRUMENT.value()), eq(DATE), eq(ENTRY.value()), eq(OWNED.entryVersion()), eq(SESSION));
        var sql = flatten(statement.getValue());
        for (var condition : List.of("c.account_id=?", "c.instrument_id=?", "c.trading_date=?", "c.entry_order_id=?",
                "c.entry_version=?", "c.session_id=?", "o.broker_correlation_id=c.correlation",
                "o.instrument_id=c.instrument_id", "o.quantity=c.owned_quantity", "o.side='SELL'",
                "o.product='INTRADAY'", "o.validity='DAY'", "o.variety='REGULAR'", "o.created_at=c.started_at",
                "o.idempotency_key='protective-exit:' || c.correlation",
                "i.order_id=o.order_id AND i.idempotency_key=o.idempotency_key")) {
            assertTrue(sql.contains(condition), condition);
        }
        assertEquals(Optional.empty(),
                db.guardedStore().boundExitOrder(POSITION, ENTRY, OWNED.entryVersion(), new UUID(0, 6)));
        verify(db.jdbc, never()).update(anyString(), any(Object[].class));
    }

    @Test
    void aClaimWithoutACommittedAttemptDoesNotInspectOrPersistFills() throws Exception {
        var db = new Fixture();
        db.installClaim(false, Optional.empty());
        var inspect = mock(Runnable.class);

        assertEquals(Reconciliation.IGNORED, db.store().reconcile(POSITION, attempt -> {
            inspect.run();
            return Optional.of(CONFIRMED);
        }));

        verifyNoInteractions(inspect);
        verify(db.jdbc, never()).update(anyString(), any(Object[].class));
    }

    @Test
    void reconciliationBindsTheExactAttemptAndCommitsFillsWithTheReceipt() throws Exception {
        var db = new Fixture();
        db.installClaim(true, Optional.empty());
        when(db.jdbc.update(contains(INSERT_FILL), any(Object[].class))).thenReturn(1);
        when(db.jdbc.update(contains(CONFIRM), any(Object[].class))).thenReturn(1);
        var inspect = mock(Runnable.class);

        assertEquals(Reconciliation.APPLIED, db.store().reconcile(POSITION, attempt -> {
            assertEquals(new Attempt(OWNED, CORRELATION, STARTED, Optional.empty()), attempt);
            inspect.run();
            return Optional.of(CONFIRMED);
        }));

        var ordered = inOrder(db.connection, db.jdbc, inspect);
        ordered.verify(db.connection).setAutoCommit(false);
        ordered.verify(db.jdbc).query(contains("FOR UPDATE"), ArgumentMatchers.<RowMapper<Object>>any(),
                eq(ACCOUNT), eq(INSTRUMENT.value()), eq(DATE));
        ordered.verify(inspect).run();
        ordered.verify(db.jdbc).update(contains(CONFIRM), any(Object[].class));
        var fills = ArgumentCaptor.forClass(Object[].class);
        ordered.verify(db.jdbc, times(2)).update(contains(INSERT_FILL), fills.capture());
        ordered.verify(db.connection).commit();
        assertTrue(List.of(fills.getAllValues().getFirst()).containsAll(List.of(FIRST.tradeId(), FIRST.quantity(), FIRST.price())));
        assertTrue(List.of(fills.getAllValues().getLast()).containsAll(List.of(SECOND.tradeId(), SECOND.quantity(), SECOND.price())));
    }

    @Test
    void exactFillReplayAfterRestartAndConflictingEvidenceCauseNoWrites() throws Exception {
        var db = new Fixture();
        db.installClaim(true, Optional.of(CONFIRMED));
        var contradictory = new ConfirmedFills(EXIT_ORDER, UPDATED, List.of(FIRST,
                new Fill(SECOND.tradeId(), SECOND.quantity(), new BigDecimal("99"), SECOND.filledAt())));
        var laterStore = db.store();

        assertEquals(Reconciliation.REPLAY, laterStore.reconcile(POSITION, attempt -> {
            assertEquals(Optional.of(CONFIRMED), attempt.confirmed());
            return Optional.of(CONFIRMED);
        }));
        assertEquals(Reconciliation.IGNORED, laterStore.reconcile(POSITION, attempt -> Optional.of(contradictory)));
        verify(db.jdbc, never()).update(anyString(), any(Object[].class));
    }

    @Test
    void cumulativeEvidenceAddsOnlyThePreviouslyUnseenFill() throws Exception {
        var db = new Fixture();
        var prior = new ConfirmedFills(EXIT_ORDER, FIRST.filledAt(), List.of(FIRST));
        db.installClaim(true, Optional.of(prior));
        when(db.jdbc.update(contains(INSERT_FILL), any(Object[].class))).thenReturn(1);
        when(db.jdbc.update(contains(CONFIRM), any(Object[].class))).thenReturn(1);

        assertEquals(Reconciliation.APPLIED, db.store().reconcile(POSITION, attempt -> {
            assertEquals(Optional.of(prior), attempt.confirmed());
            return Optional.of(CONFIRMED);
        }));

        var fill = ArgumentCaptor.forClass(Object[].class);
        verify(db.jdbc).update(contains(INSERT_FILL), fill.capture());
        assertTrue(List.of(fill.getValue()).contains(SECOND.tradeId()));
        assertFalse(List.of(fill.getValue()).contains(FIRST.tradeId()));
        verify(db.connection).commit();
    }

    @Test
    void cumulativeFillAboveOwnedQuantityCannotWriteTheBindingOrFills() throws Exception {
        var db = new Fixture();
        db.installClaim(true, Optional.empty());
        var excessive = new ConfirmedFills(EXIT_ORDER, UPDATED, List.of(FIRST,
                new Fill(SECOND.tradeId(), OWNED.quantity(), SECOND.price(), SECOND.filledAt())));

        assertEquals(Reconciliation.IGNORED, db.store().reconcile(POSITION, attempt -> Optional.of(excessive)));

        verify(db.jdbc, never()).update(anyString(), any(Object[].class));
    }

    @Test
    void failedFillInsertRollsBackTheBindingAndEarlierFillWrites() throws Exception {
        var db = new Fixture();
        db.installClaim(true, Optional.empty());
        when(db.jdbc.update(contains(CONFIRM), any(Object[].class))).thenReturn(1);
        when(db.jdbc.update(contains(INSERT_FILL), any(Object[].class))).thenReturn(1, 0);

        assertThrows(IllegalStateException.class,
                () -> db.store().reconcile(POSITION, attempt -> Optional.of(CONFIRMED)));

        var ordered = inOrder(db.connection, db.jdbc);
        ordered.verify(db.jdbc).update(contains(CONFIRM), any(Object[].class));
        ordered.verify(db.jdbc, times(2)).update(contains(INSERT_FILL), any(Object[].class));
        ordered.verify(db.connection).rollback();
        verify(db.connection, never()).commit();
    }

    @Test
    void guardedPartialAndFullFillsAdvanceTheCanonicalExitAndReduceOnlyTheScopedPortfolio() throws Exception {
        var db = new Fixture();
        var guarded = db.guardedStore();
        db.installClaim(true, Optional.empty());
        db.installOrders(GUARDED_ENTRY, GUARDED_EXIT);
        db.allowGuardedWrites();
        var partialOrder = GUARDED_EXIT.reconcileTo(OrderState.PARTIALLY_FILLED, EXIT_ORDER, FIRST.filledAt());
        db.prepareGuardedAdvance(GUARDED_EXIT, partialOrder);

        assertEquals(Reconciliation.APPLIED, guarded.reconcileGuarded(GUARDED_LINK, before -> {
            assertEquals(3L, before.remainingUnits());
            assertEquals(GUARDED_EXIT, before.exitOrder());
            return Optional.of(PARTIAL);
        }));

        var ordered = inOrder(db.connection, db.jdbc);
        ordered.verify(db.connection).setAutoCommit(false);
        ordered.verify(db.jdbc).query(contains("FROM trading.protective_exit_claims WHERE account_id=? AND instrument_id=? AND trading_date=? FOR UPDATE"),
                ArgumentMatchers.<RowMapper<Object>>any(),
                eq(ACCOUNT), eq(INSTRUMENT.value()), eq(DATE));
        ordered.verify(db.jdbc).queryForObject(LOCK_ENTRY, UUID.class,
                ENTRY.value(), INSTRUMENT.value(), OWNED.entryVersion(), OWNED.quantity());
        ordered.verify(db.jdbc).queryForObject(LOCK_SELL, UUID.class, EXIT.value(), ACCOUNT, INSTRUMENT.value(), DATE);
        ordered.verify(db.jdbc).update(contains(CONFIRM), any(Object[].class));
        ordered.verify(db.jdbc).update(contains(INSERT_FILL), any(Object[].class));
        ordered.verify(db.jdbc).queryForObject(ADVANCE_SELL, Boolean.class,
                ACCOUNT, INSTRUMENT.value(), DATE, EXIT.value(), GUARDED_EXIT.version());
        ordered.verify(db.jdbc).query(eq("SELECT * FROM trading.orders WHERE order_id=?"),
                ArgumentMatchers.<RowMapper<OrderRecord>>any(), eq(EXIT.value()));
        ordered.verify(db.connection).commit();
        db.verifyNoDirectCoreWrites();

        db.installClaim(true, Optional.of(PARTIAL));
        db.installOrders(GUARDED_ENTRY, partialOrder);
        assertEquals(Reconciliation.REPLAY, guarded.reconcileGuarded(GUARDED_LINK, before -> Optional.of(PARTIAL)));
        verify(db.jdbc, never()).update(anyString(), any(Object[].class));
        db.verifyNoAdvance();
        clearInvocations(db.jdbc, db.connection);

        var finalOrder = partialOrder.reconcileTo(OrderState.FILLED, EXIT_ORDER, UPDATED);
        db.prepareGuardedAdvance(partialOrder, finalOrder);
        assertEquals(Reconciliation.APPLIED, guarded.reconcileGuarded(GUARDED_LINK, before -> {
            assertEquals(2L, before.remainingUnits());
            assertEquals(partialOrder, before.exitOrder());
            return Optional.of(CONFIRMED);
        }));
        var additionalFill = ArgumentCaptor.forClass(Object[].class);
        verify(db.jdbc).update(contains(INSERT_FILL), additionalFill.capture());
        assertEquals(List.of(ACCOUNT, INSTRUMENT.value(), DATE, SECOND.tradeId(), SECOND.quantity(), SECOND.price(),
                Timestamp.from(SECOND.filledAt())), List.of(additionalFill.getValue()));
        verify(db.jdbc).queryForObject(ADVANCE_SELL, Boolean.class,
                ACCOUNT, INSTRUMENT.value(), DATE, EXIT.value(), partialOrder.version());
        db.verifyNoDirectCoreWrites();

        db.installClaim(true, Optional.of(CONFIRMED));
        db.installOrders(GUARDED_ENTRY, finalOrder);
        var flat = guarded.readGuarded(GUARDED_LINK).orElseThrow();
        assertEquals(0L, flat.remainingUnits());
        assertEquals(finalOrder, flat.exitOrder());
        assertEquals(GUARDED_ENTRY, flat.link().entry());
        verify(db.connection).setReadOnly(true);
        verify(db.connection).setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
        verify(db.jdbc, never()).update(anyString(), any(Object[].class));
    }

    @Test
    void guardedOrderCompareAndSetFailureRollsBackClaimAndFillWrites() throws Exception {
        var db = new Fixture();
        db.installClaim(true, Optional.empty());
        db.installOrders(GUARDED_ENTRY, GUARDED_EXIT);
        db.allowGuardedWrites();
        when(db.jdbc.queryForObject(ADVANCE_SELL, Boolean.class, ACCOUNT, INSTRUMENT.value(), DATE, EXIT.value(),
                GUARDED_EXIT.version())).thenReturn(false);

        assertThrows(IllegalStateException.class,
                () -> db.guardedStore().reconcileGuarded(GUARDED_LINK, before -> Optional.of(PARTIAL)));

        var ordered = inOrder(db.jdbc, db.connection);
        ordered.verify(db.jdbc).update(contains(CONFIRM), any(Object[].class));
        ordered.verify(db.jdbc).update(contains(INSERT_FILL), any(Object[].class));
        ordered.verify(db.jdbc).queryForObject(ADVANCE_SELL, Boolean.class, ACCOUNT, INSTRUMENT.value(), DATE,
                EXIT.value(), GUARDED_EXIT.version());
        ordered.verify(db.connection).rollback();
        verify(db.connection, never()).commit();
        db.verifyNoDirectCoreWrites();
    }

    @Test
    void guardedReplayAndDisabledAdaptersNeverWrite() throws Exception {
        var db = new Fixture();
        var filled = GUARDED_EXIT.reconcileTo(OrderState.FILLED, EXIT_ORDER, UPDATED);
        db.installClaim(true, Optional.of(CONFIRMED));
        db.installOrders(GUARDED_ENTRY, filled);
        var unavailable = mock(Runnable.class);

        assertEquals(Reconciliation.REPLAY, db.guardedStore().reconcileGuarded(GUARDED_LINK, before -> {
            assertEquals(0L, before.remainingUnits());
            return Optional.of(CONFIRMED);
        }));
        assertEquals(Reconciliation.IGNORED, db.store().reconcileGuarded(GUARDED_LINK, before -> {
            unavailable.run();
            return Optional.of(CONFIRMED);
        }));
        assertEquals(Reconciliation.IGNORED, db.guardedStore().reconcile(POSITION, before -> {
            unavailable.run();
            return Optional.of(CONFIRMED);
        }));
        assertEquals(Optional.empty(), db.store().readGuarded(GUARDED_LINK));
        verifyNoInteractions(unavailable);
        verify(db.jdbc, never()).update(anyString(), any(Object[].class));
        db.verifyNoAdvance();
    }

    @Test
    void mismatchedCanonicalOrderAfterAStandaloneFillIsNeverAdvanced() throws Exception {
        var db = new Fixture();
        db.installClaim(true, Optional.of(PARTIAL));
        db.installOrders(GUARDED_ENTRY, GUARDED_EXIT);
        var inspect = mock(Runnable.class);
        var guarded = db.guardedStore();

        assertEquals(Reconciliation.IGNORED, guarded.reconcileGuarded(GUARDED_LINK, before -> {
            inspect.run();
            return Optional.of(CONFIRMED);
        }));
        assertEquals(Optional.empty(), guarded.readGuarded(GUARDED_LINK));
        verifyNoInteractions(inspect);
        verify(db.jdbc, never()).update(anyString(), any(Object[].class));
    }

    private static PlaceOrder command(String key, OrderSide side) {
        return new PlaceOrder(key, INSTRUMENT, side, OWNED.quantity(), OrderType.LIMIT, OrderProduct.INTRADAY,
                OrderValidity.DAY, Optional.of(BigDecimal.valueOf(100)), Optional.empty(), 0, OrderVariety.REGULAR);
    }

    private static String flatten(String sql) {
        return sql.replaceAll("\\s+", " ").strip();
    }

    private static final class Fixture {
        private final DataSource dataSource = mock(DataSource.class);
        private final Connection connection = mock(Connection.class);
        private final JdbcTemplate jdbc = mock(JdbcTemplate.class);

        private Fixture() throws SQLException {
            when(jdbc.getDataSource()).thenReturn(dataSource);
            when(dataSource.getConnection()).thenReturn(connection);
            when(connection.getAutoCommit()).thenReturn(true);
        }

        private PostgresProtectiveExitStore store() {
            return new PostgresProtectiveExitStore(jdbc);
        }

        private PostgresProtectiveExitStore guardedStore() {
            return PostgresProtectiveExitStore.forGuardedOrders(jdbc);
        }

        private void installOrders(OrderRecord entry, OrderRecord exit) {
            when(jdbc.queryForObject(LOCK_ENTRY, UUID.class, entry.id().value(), INSTRUMENT.value(), entry.version(),
                    OWNED.quantity())).thenReturn(entry.id().value());
            when(jdbc.queryForObject(LOCK_SELL, UUID.class, exit.id().value(), ACCOUNT, INSTRUMENT.value(), DATE))
                    .thenReturn(exit.id().value());
            when(jdbc.query(eq("SELECT * FROM trading.orders WHERE order_id=?"), ArgumentMatchers.<RowMapper<OrderRecord>>any(),
                    eq(entry.id().value()))).thenReturn(List.of(entry));
            when(jdbc.query(eq("SELECT * FROM trading.orders WHERE order_id=?"), ArgumentMatchers.<RowMapper<OrderRecord>>any(),
                    eq(exit.id().value()))).thenReturn(List.of(exit));
        }

        private void allowGuardedWrites() {
            for (var operation : List.of(CONFIRM, INSERT_FILL)) {
                when(jdbc.update(contains(operation), any(Object[].class))).thenAnswer(invocation -> {
                    assertTrue(TransactionSynchronizationManager.isActualTransactionActive());
                    assertTrue(TransactionSynchronizationManager.hasResource(dataSource));
                    return 1;
                });
            }
        }

        private void prepareGuardedAdvance(OrderRecord before, OrderRecord after) {
            when(jdbc.queryForObject(ADVANCE_SELL, Boolean.class, ACCOUNT, INSTRUMENT.value(), DATE,
                    before.id().value(), before.version())).thenAnswer(invocation -> {
                        assertTrue(TransactionSynchronizationManager.isActualTransactionActive());
                        assertTrue(TransactionSynchronizationManager.hasResource(dataSource));
                        return true;
                    });
            when(jdbc.query(eq("SELECT * FROM trading.orders WHERE order_id=?"), ArgumentMatchers.<RowMapper<OrderRecord>>any(),
                    eq(before.id().value()))).thenReturn(List.of(before), List.of(after));
        }

        private void prepareGuardedCreation(int first, Integer... later) {
            installOrders(GUARDED_ENTRY, NEW_GUARDED_EXIT);
            var intentResults = new ArrayList<Integer>();
            intentResults.add(first);
            intentResults.addAll(List.of(later));
            when(jdbc.update(contains(BEGIN), any(Object[].class))).thenAnswer(invocation -> {
                assertTrue(TransactionSynchronizationManager.isActualTransactionActive());
                assertTrue(TransactionSynchronizationManager.hasResource(dataSource));
                return intentResults.isEmpty() ? 0 : intentResults.removeFirst();
            });
            when(jdbc.queryForObject(eq(CREATE_SELL), eq(UUID.class), eq(ACCOUNT), eq(INSTRUMENT.value()),
                    eq(DATE), eq(EXIT.value()), eq(OrderType.LIMIT.name()), eq(NEW_GUARDED_EXIT.command().limitPrice().orElseThrow()),
                    anyString())).thenAnswer(invocation -> {
                    assertTrue(TransactionSynchronizationManager.isActualTransactionActive());
                    assertTrue(TransactionSynchronizationManager.hasResource(dataSource));
                    return EXIT.value();
                });
            when(jdbc.query(contains("JOIN trading.order_idempotency"), ArgumentMatchers.<RowMapper<OrderRecord>>any(),
                    eq(BOUND_ORDER_KEY))).thenReturn(List.of(NEW_GUARDED_EXIT));
        }

        private void verifyNoCreate() {
            verify(jdbc, never()).queryForObject(eq(CREATE_SELL), eq(UUID.class), any(Object[].class));
        }

        private void verifyNoAdvance() {
            verify(jdbc, never()).queryForObject(eq(ADVANCE_SELL), eq(Boolean.class), any(Object[].class));
        }

        private void verifyNoDirectCoreWrites() {
            verify(jdbc, never()).update(contains("INSERT INTO trading.orders"), any(Object[].class));
            verify(jdbc, never()).update(contains("UPDATE trading.orders"), any(Object[].class));
            verify(jdbc, never()).update(contains("INSERT INTO trading.order_idempotency"), any(Object[].class));
        }

        private void installClaim(boolean begun, Optional<ConfirmedFills> confirmed) throws SQLException {
            var row = mock(ResultSet.class);
            when(row.getObject("account_id", UUID.class)).thenReturn(ACCOUNT);
            when(row.getObject("instrument_id", UUID.class)).thenReturn(INSTRUMENT.value());
            when(row.getObject("trading_date", LocalDate.class)).thenReturn(DATE);
            when(row.getObject("entry_order_id", UUID.class)).thenReturn(ENTRY.value());
            when(row.getLong("entry_version")).thenReturn(OWNED.entryVersion());
            when(row.getObject("session_id", UUID.class)).thenReturn(SESSION);
            when(row.getLong("owned_quantity")).thenReturn(OWNED.quantity());
            when(row.getString("exit_trigger")).thenReturn(OWNED.trigger().name());
            when(row.getString("calendar_fingerprint")).thenReturn(WINDOW.calendarFingerprint());
            when(row.getLong("square_off_second")).thenReturn(WINDOW.squareOffAt().getEpochSecond());
            when(row.getInt("square_off_nano")).thenReturn(WINDOW.squareOffAt().getNano());
            when(row.getLong("target_second")).thenReturn(WINDOW.targetAt().getEpochSecond());
            when(row.getInt("target_nano")).thenReturn(WINDOW.targetAt().getNano());
            if (begun) {
                when(row.getString("correlation")).thenReturn(CORRELATION.value());
                when(row.getTimestamp("started_at")).thenReturn(Timestamp.from(STARTED));
            }
            if (confirmed.isPresent()) {
                when(row.getString("broker_order_id")).thenReturn(confirmed.get().brokerOrderId());
                when(row.getTimestamp("exchange_updated_at")).thenReturn(Timestamp.from(confirmed.get().exchangeUpdatedAt()));
            }
            when(jdbc.query(contains("FROM trading.protective_exit_claims"), ArgumentMatchers.<RowMapper<Object>>any(),
                    eq(ACCOUNT), eq(INSTRUMENT.value()), eq(DATE))).thenAnswer(invocation ->
                            List.of(invocation.<RowMapper<Object>>getArgument(1).mapRow(row, 0)));
            if (confirmed.isPresent()) {
                var rows = new ArrayList<ResultSet>();
                for (var fill : confirmed.get().fills()) rows.add(fillRow(fill));
                when(jdbc.query(contains("FROM trading.protective_exit_fills"),
                        ArgumentMatchers.<RowMapper<Fill>>any(), any(Object[].class))).thenAnswer(invocation -> {
                            var mapper = invocation.<RowMapper<Fill>>getArgument(1);
                            var fills = new ArrayList<Fill>();
                            for (int index = 0; index < rows.size(); index++) {
                                fills.add(mapper.mapRow(rows.get(index), index));
                            }
                            return fills;
                        });
            }
            clearInvocations(jdbc, connection);
        }

        private static ResultSet fillRow(Fill fill) throws SQLException {
            var row = mock(ResultSet.class);
            when(row.getString("broker_trade_id")).thenReturn(fill.tradeId());
            when(row.getLong("quantity")).thenReturn(fill.quantity());
            when(row.getBigDecimal("price")).thenReturn(fill.price());
            when(row.getTimestamp("filled_at")).thenReturn(Timestamp.from(fill.filledAt()));
            return row;
        }
    }
}
