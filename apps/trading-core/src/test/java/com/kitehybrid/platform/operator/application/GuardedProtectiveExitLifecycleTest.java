package com.kitehybrid.platform.operator.application;

import com.kitehybrid.platform.broker.domain.read.BrokerOrder;
import com.kitehybrid.platform.broker.domain.read.BrokerTrade;
import com.kitehybrid.platform.broker.domain.read.TradingReadTypes;
import com.kitehybrid.platform.historical.domain.TradingCalendar;
import com.kitehybrid.platform.operator.application.CandidateOrderLifecycle.AccountApproval;
import com.kitehybrid.platform.operator.application.CandidateOrderLifecycle.AccountApprovals;
import com.kitehybrid.platform.operator.application.CandidateOrderLifecycle.AccountRequest;
import com.kitehybrid.platform.operator.application.CandidateOrderLifecycle.Candidate;
import com.kitehybrid.platform.operator.application.CandidateOrderLifecycle.Operation;
import com.kitehybrid.platform.operator.application.GuardedProtectiveExitLifecycle.EodReadiness;
import com.kitehybrid.platform.operator.application.GuardedProtectiveExitStore.Link;
import com.kitehybrid.platform.operator.application.GuardedProtectiveExitStore.Snapshot;
import com.kitehybrid.platform.operator.application.IntradayProtectiveExitReview.Status;
import com.kitehybrid.platform.operator.application.IntradayProtectiveExitReview.Window;
import com.kitehybrid.platform.operator.application.IntradayProtectiveExitService.PositionKey;
import com.kitehybrid.platform.operator.application.IntradayProtectiveExitService.Reduction;
import com.kitehybrid.platform.operator.application.ProtectiveExitReconciler.Observation;
import com.kitehybrid.platform.operator.application.ProtectiveExitStore.Attempt;
import com.kitehybrid.platform.operator.application.ProtectiveExitStore.ConfirmedFills;
import com.kitehybrid.platform.operator.application.ProtectiveExitStore.Reconciliation;
import com.kitehybrid.platform.order.application.OrderRepository;
import com.kitehybrid.platform.order.domain.OrderRecord;
import com.kitehybrid.platform.order.domain.OrderState;
import com.kitehybrid.platform.order.domain.command.OrderCommandValidationException;
import com.kitehybrid.platform.order.domain.command.OrderProduct;
import com.kitehybrid.platform.order.domain.command.OrderSide;
import com.kitehybrid.platform.order.domain.command.OrderType;
import com.kitehybrid.platform.order.domain.command.OrderValidity;
import com.kitehybrid.platform.order.domain.command.OrderVariety;
import com.kitehybrid.platform.order.domain.command.PlaceOrder;
import com.kitehybrid.platform.shared.application.ExecutionSession;
import com.kitehybrid.platform.shared.domain.BrokerCorrelationId;
import com.kitehybrid.platform.shared.domain.Identifiers.InstrumentId;
import com.kitehybrid.platform.shared.domain.Identifiers.OrderId;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.only;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class GuardedProtectiveExitLifecycleTest {
    private static final UUID ACCOUNT = UUID.fromString("d72a7839-0135-44f3-81c6-a0f13f628830");
    private static final UUID SESSION = UUID.fromString("58181934-f147-4c43-b6c8-c74cb42e03d4");
    private static final InstrumentId INSTRUMENT = new InstrumentId(UUID.fromString("db21a395-0894-48fe-a08e-20cc32fc1e25"));
    private static final OrderId ENTRY_ID = new OrderId(UUID.fromString("92291e65-290e-41e2-bcb9-b328c56b7f41"));
    private static final OrderId EXIT_ID = new OrderId(UUID.fromString("98cafdbd-ec97-469f-a2a5-975677ecfe8e"));
    private static final BrokerCorrelationId ENTRY_CORRELATION = new BrokerCorrelationId("fixturecorrelation01");
    private static final BrokerCorrelationId EXIT_CORRELATION = new BrokerCorrelationId("fixturecorrelation02");
    private static final String BROKER_BUY = "mock-protective-entry";
    private static final String BROKER_SELL = "mock-protective-exit";
    private static final LocalDate DATE = LocalDate.of(2026, 12, 18);
    private static final TradingCalendar CALENDAR = new TradingCalendar("eod-fixture", "mock NSE schedule",
            Map.of(DATE, new TradingCalendar.Day(TradingCalendar.Status.EXPECTED_SESSION,
                    List.of(new TradingCalendar.Session(LocalTime.of(9, 15), LocalTime.of(15, 30))))));
    private static final Instant CLOSE = Instant.parse("2026-12-18T10:00:00Z");
    private static final Instant STARTED_AT = Instant.parse("2026-12-18T04:45:00Z");
    private static final Instant FIRST_AT = STARTED_AT.plusSeconds(1);
    private static final Instant SECOND_AT = STARTED_AT.plusSeconds(2);
    private static final Instant NOW = STARTED_AT.plusSeconds(3);
    private static final BigDecimal SELL_LIMIT = new BigDecimal("98.00");
    private static final PositionKey POSITION = new PositionKey(ACCOUNT, INSTRUMENT, DATE);
    private static final Window WINDOW = new Window(DATE, CALENDAR.fingerprint(),
            Instant.parse("2026-12-18T09:40:00Z"), Instant.parse("2026-12-18T09:45:00Z"));
    private static final PlaceOrder BUY_TERMS = terms("guarded-entry", OrderSide.BUY, 5, new BigDecimal("100"));
    private static final PlaceOrder SELL_TERMS = terms("guarded-exit", OrderSide.SELL, 3, SELL_LIMIT);
    private static final OrderRecord BUY = new OrderRecord(ENTRY_ID, BUY_TERMS, OrderState.CANCELLED,
            Optional.of(BROKER_BUY), Optional.of(ENTRY_CORRELATION), Optional.empty(),
            STARTED_AT.minusSeconds(20), STARTED_AT.minusSeconds(10), 5);
    private static final OrderRecord SUBMITTING_SELL = new OrderRecord(EXIT_ID, SELL_TERMS, OrderState.SUBMITTING,
            Optional.empty(), Optional.of(EXIT_CORRELATION), Optional.empty(), STARTED_AT, STARTED_AT, 2);
    private static final Candidate CANDIDATE = new Candidate(ACCOUNT, SESSION, ENTRY_ID, BUY_TERMS);

    @Test
    void exactPartialThenFullFillAdvanceTheSameSellAndFlattenOnlyTheClaimedPosition() {
        var fixture = new Fixture();
        var lifecycle = fixture.lifecycle();
        var first = trade("mock-trade-1", 1, FIRST_AT);
        var second = trade("mock-trade-2", 2, SECOND_AT);
        var partial = observed(1, FIRST_AT, new BigDecimal("98"), List.of(first, first));
        var full = observed(3, SECOND_AT, new BigDecimal("98"), List.of(second, first, second));

        var pending = lifecycle.read(DATE).orElseThrow();
        assertEquals(3, pending.remainingUnits());
        assertEquals(SUBMITTING_SELL, pending.exitOrder());
        assertEquals(0, fixture.fillWrites);
        assertEquals(0, fixture.orderWrites);

        assertEquals(Reconciliation.APPLIED, lifecycle.reconcile(DATE, partial));
        var reduced = lifecycle.read(DATE).orElseThrow();
        assertEquals(2, reduced.remainingUnits());
        assertOrder(reduced.exitOrder(), OrderState.PARTIALLY_FILLED, 3, FIRST_AT);
        assertEquals(1, fixture.fillWrites);
        assertEquals(1, fixture.orderWrites);

        assertEquals(Reconciliation.REPLAY, fixture.lifecycle().reconcile(DATE, partial));
        assertEquals(reduced, lifecycle.read(DATE).orElseThrow());
        assertEquals(1, fixture.fillWrites);
        assertEquals(1, fixture.orderWrites);

        assertEquals(Reconciliation.APPLIED, fixture.lifecycle().reconcile(DATE, full));
        var flat = lifecycle.read(DATE).orElseThrow();
        assertEquals(0, flat.remainingUnits());
        assertOrder(flat.exitOrder(), OrderState.FILLED, 4, SECOND_AT);
        assertEquals(BUY, flat.link().entry());
        assertEquals(POSITION, flat.link().position());
        assertEquals(List.of("mock-trade-1", "mock-trade-2"), flat.attempt().confirmed().orElseThrow().fills().stream()
                .map(ProtectiveExitStore.Fill::tradeId).toList());
        assertEquals(2, fixture.fillWrites);
        assertEquals(2, fixture.orderWrites);

        assertEquals(Reconciliation.REPLAY, fixture.lifecycle().reconcile(DATE, full));
        assertEquals(Reconciliation.IGNORED, lifecycle.reconcile(DATE, partial));
        assertEquals(flat, lifecycle.read(DATE).orElseThrow());
        assertEquals(2, fixture.fillWrites);
        assertEquals(2, fixture.orderWrites);
        verify(fixture.orders, atLeastOnce()).find(ENTRY_ID);
        verifyNoMoreInteractions(fixture.orders);
    }

    @Test
    void rejectsAlternativeBrokerTermsAndOutOfScopeEvidenceWithoutChangingEitherProjection() {
        var fixture = new Fixture();
        var lifecycle = fixture.lifecycle();
        var first = trade("mock-trade-1", 1, FIRST_AT);
        var exact = observed(1, FIRST_AT, SELL_LIMIT, List.of(first));
        var changedLimit = observed(1, FIRST_AT, new BigDecimal("97"), List.of(first));

        assertEquals(Reconciliation.IGNORED, lifecycle.reconcile(DATE, changedLimit));
        assertEquals(Reconciliation.IGNORED, lifecycle.reconcile(DATE, new Observation(
                UUID.randomUUID(), SESSION, NOW, exact.order(), exact.trades())));
        assertEquals(Reconciliation.IGNORED, lifecycle.reconcile(DATE, new Observation(
                ACCOUNT, UUID.randomUUID(), NOW, exact.order(), exact.trades())));
        assertEquals(Reconciliation.IGNORED, lifecycle.reconcile(DATE.plusDays(1), exact));
        assertTrue(lifecycle.read(DATE.plusDays(1)).isEmpty());
        assertEquals(3, lifecycle.read(DATE).orElseThrow().remainingUnits());
        assertEquals(SUBMITTING_SELL, lifecycle.read(DATE).orElseThrow().exitOrder());
        assertEquals(0, fixture.fillWrites);
        assertEquals(0, fixture.orderWrites);
    }

    @Test
    void aMissingCanonicalSellOrClaimNeverProducesAFlatProjection() {
        var fixture = new Fixture();
        var lifecycle = fixture.lifecycle();
        var partial = observed(1, FIRST_AT, SELL_LIMIT, List.of(trade("mock-trade-1", 1, FIRST_AT)));
        fixture.exit = null;
        assertEquals(Reconciliation.IGNORED, lifecycle.reconcile(DATE, partial));
        assertTrue(lifecycle.read(DATE).isEmpty());

        fixture.exit = SUBMITTING_SELL;
        fixture.attempt = null;
        assertEquals(Reconciliation.IGNORED, lifecycle.reconcile(DATE, partial));
        assertTrue(lifecycle.read(DATE).isEmpty());
        assertEquals(0, fixture.fillWrites);
        assertEquals(0, fixture.orderWrites);
    }

    @Test
    void eodReadinessRequiresTheBoundCalendarAndAnAuthorizedCommittedPosition() {
        var fixture = new Fixture(CLOSE);
        var lifecycle = fixture.lifecycle();
        var revisedCalendar = new TradingCalendar("revised", CALENDAR.source(), CALENDAR.days());

        assertEquals(EodReadiness.EXPOSURE_REMAINS, lifecycle.eodReadiness(DATE, CALENDAR));
        assertEquals(EodReadiness.UNVERIFIED, lifecycle.eodReadiness(DATE, revisedCalendar));
        assertEquals(EodReadiness.UNVERIFIED, lifecycle.eodReadiness(DATE.plusDays(1), CALENDAR));
        fixture.exit = null;
        assertEquals(EodReadiness.UNVERIFIED, lifecycle.eodReadiness(DATE, CALENDAR));
        fixture.exit = SUBMITTING_SELL;
        doAnswer(call -> Optional.empty()).when(fixture.approvals).approve(any());
        assertEquals(EodReadiness.UNVERIFIED, lifecycle.eodReadiness(DATE, CALENDAR));
        assertEquals(0, fixture.fillWrites);
        assertEquals(0, fixture.orderWrites);
    }

    @Test
    void aReconciledFillOutsideTheApprovedTradingWindowCannotClearEodReadiness() {
        var observedAt = CLOSE.plusSeconds(1);
        var fixture = new Fixture(observedAt);
        var lifecycle = fixture.lifecycle();
        var full = observed(3, CLOSE, SELL_LIMIT, List.of(trade("mock-at-close", 3, CLOSE)));

        assertEquals(Reconciliation.APPLIED, lifecycle.reconcile(DATE,
                new Observation(ACCOUNT, SESSION, observedAt, full.order(), full.trades())));
        assertEquals(0, lifecycle.read(DATE).orElseThrow().remainingUnits());
        assertEquals(EodReadiness.UNVERIFIED, lifecycle.eodReadiness(DATE, CALENDAR));
        assertEquals(1, fixture.fillWrites);
        assertEquals(1, fixture.orderWrites);
    }

    @Test
    void readApprovalCannotAuthorizeAReconciliationWrite() {
        var fixture = new Fixture();
        var lifecycle = fixture.lifecycle();
        doAnswer(call -> {
            AccountRequest request = call.getArgument(0);
            return request.operation() == Operation.READ_PROTECTIVE_EXIT ? approved(request) : Optional.empty();
        }).when(fixture.approvals).approve(any());
        var partial = observed(1, FIRST_AT, SELL_LIMIT, List.of(trade("mock-trade-1", 1, FIRST_AT)));

        assertEquals(3, lifecycle.read(DATE).orElseThrow().remainingUnits());
        assertThrows(OrderCommandValidationException.class, () -> lifecycle.reconcile(DATE, partial));
        verify(fixture.store, only()).readGuarded(any());
        assertEquals(0, fixture.fillWrites);
        assertEquals(0, fixture.orderWrites);
    }

    @Test
    void entryApprovalCannotReplaceApprovalForTheExactSellTerms() {
        var fixture = new Fixture();
        doAnswer(call -> {
            AccountRequest request = call.getArgument(0);
            return request.command().isEmpty() ? approved(request) : Optional.empty();
        }).when(fixture.approvals).approve(any());
        var partial = observed(1, FIRST_AT, SELL_LIMIT, List.of(trade("mock-trade-1", 1, FIRST_AT)));

        assertThrows(OrderCommandValidationException.class, () -> fixture.lifecycle().reconcile(DATE, partial));
        assertEquals(SUBMITTING_SELL, fixture.exit);
        assertTrue(fixture.attempt.confirmed().isEmpty());
        assertEquals(0, fixture.fillWrites);
        assertEquals(0, fixture.orderWrites);
    }

    @Test
    void replacedSessionDeniesBothReadAndReconciliationBeforeAccessingTheStore() {
        var fixture = new Fixture();
        when(fixture.session.executionIdentity()).thenReturn(Optional.of(UUID.randomUUID()));
        var lifecycle = fixture.lifecycle();
        var partial = observed(1, FIRST_AT, SELL_LIMIT, List.of(trade("mock-trade-1", 1, FIRST_AT)));

        assertThrows(OrderCommandValidationException.class, () -> lifecycle.read(DATE));
        assertThrows(OrderCommandValidationException.class, () -> lifecycle.reconcile(DATE, partial));
        verifyNoInteractions(fixture.store);
    }

    private static void assertOrder(OrderRecord exit, OrderState state, long version, Instant updatedAt) {
        assertEquals(EXIT_ID, exit.id());
        assertEquals(SELL_TERMS, exit.command());
        assertEquals(state, exit.state());
        assertEquals(version, exit.version());
        assertEquals(updatedAt, exit.updatedAt());
        assertEquals(Optional.of(BROKER_SELL), exit.brokerOrderId());
        assertEquals(Optional.of(EXIT_CORRELATION), exit.brokerCorrelationId());
    }

    private static PlaceOrder terms(String key, OrderSide side, long quantity, BigDecimal price) {
        return new PlaceOrder(key, INSTRUMENT, side, quantity, OrderType.LIMIT, OrderProduct.INTRADAY,
                OrderValidity.DAY, Optional.of(price), Optional.empty(), 0, OrderVariety.REGULAR);
    }

    private static BrokerTrade trade(String id, long quantity, Instant filledAt) {
        return new BrokerTrade(id, BROKER_SELL, Optional.empty(), INSTRUMENT, TradingReadTypes.Side.SELL,
                TradingReadTypes.Product.INTRADAY, quantity, SELL_LIMIT, filledAt, Optional.empty());
    }

    private static Observation observed(long filled, Instant updatedAt, BigDecimal limit, List<BrokerTrade> trades) {
        var order = new BrokerOrder(BROKER_SELL, Optional.empty(), Optional.empty(), INSTRUMENT,
                TradingReadTypes.Side.SELL, TradingReadTypes.OrderType.LIMIT, TradingReadTypes.Product.INTRADAY,
                TradingReadTypes.Validity.DAY, TradingReadTypes.Variety.REGULAR,
                filled == 3 ? TradingReadTypes.OrderStatus.FILLED : TradingReadTypes.OrderStatus.PARTIALLY_FILLED,
                3, filled, 3 - filled, 0, 0, limit, BigDecimal.ZERO, SELL_LIMIT, STARTED_AT,
                Optional.empty(), Optional.of(EXIT_CORRELATION), Optional.of(updatedAt));
        return new Observation(ACCOUNT, SESSION, NOW, order, trades);
    }

    private static Optional<AccountApproval> approved(AccountRequest request) {
        return approved(request, NOW);
    }

    private static Optional<AccountApproval> approved(AccountRequest request, Instant now) {
        return Optional.of(new AccountApproval(request, now.minusSeconds(1), now.plusSeconds(10)));
    }

    private static final class Fixture {
        private final GuardedProtectiveExitStore store = mock(GuardedProtectiveExitStore.class);
        private final OrderRepository orders = mock(OrderRepository.class);
        private final ExecutionSession session = mock(ExecutionSession.class);
        private final AccountApprovals approvals = mock(AccountApprovals.class);
        private final Clock clock;
        private Attempt attempt = new Attempt(new Reduction(POSITION, ENTRY_ID, BUY.version(), SESSION, 3,
                Status.STOP_LOSS, WINDOW), EXIT_CORRELATION, STARTED_AT, Optional.empty());
        private OrderRecord exit = SUBMITTING_SELL;
        private int fillWrites;
        private int orderWrites;

        private Fixture() {
            this(NOW);
        }

        private Fixture(Instant now) {
            clock = Clock.fixed(now, ZoneOffset.UTC);
            when(orders.find(ENTRY_ID)).thenReturn(Optional.of(BUY));
            when(session.executionIdentity()).thenReturn(Optional.of(SESSION));
            when(approvals.approve(any())).thenAnswer(call -> approved(call.getArgument(0), now));
            when(store.readGuarded(any())).thenAnswer(call -> read(call.getArgument(0)));
            when(store.reconcileGuarded(any(), any())).thenAnswer(call -> reconcile(call.getArgument(0), call.getArgument(1)));
        }

        private GuardedProtectiveExitLifecycle lifecycle() {
            return new GuardedProtectiveExitLifecycle(CANDIDATE, EXIT_ID, orders, session, approvals, store,
                    clock, Duration.ofSeconds(15));
        }

        private Optional<Snapshot> read(Link link) {
            if (attempt == null || exit == null || !POSITION.equals(link.position())) return Optional.empty();
            return Optional.of(new Snapshot(link, attempt, exit));
        }

        private Reconciliation reconcile(Link link, Function<Snapshot, Optional<ConfirmedFills>> inspect) {
            var snapshot = read(link);
            var next = snapshot.flatMap(inspect);
            if (next.isEmpty()) return Reconciliation.IGNORED;
            if (attempt.confirmed().equals(next)) return Reconciliation.REPLAY;
            var replacement = snapshot.orElseThrow().advance(next.orElseThrow());
            fillWrites += next.orElseThrow().fills().size() - attempt.confirmed().map(p -> p.fills().size()).orElse(0);
            orderWrites++;
            exit = replacement;
            attempt = new Attempt(attempt.reduction(), attempt.correlation(), attempt.startedAt(), next);
            return Reconciliation.APPLIED;
        }
    }
}
