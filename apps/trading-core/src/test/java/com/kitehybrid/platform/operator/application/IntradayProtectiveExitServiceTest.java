package com.kitehybrid.platform.operator.application;

import com.kitehybrid.platform.broker.domain.read.BrokerOrder;
import com.kitehybrid.platform.broker.domain.read.BrokerPosition;
import com.kitehybrid.platform.broker.domain.read.BrokerPositions;
import com.kitehybrid.platform.broker.domain.read.BrokerTrade;
import com.kitehybrid.platform.broker.domain.read.TradingReadTypes;
import com.kitehybrid.platform.historical.domain.TradingCalendar;
import com.kitehybrid.platform.instrument.domain.BrokerInstrumentId;
import com.kitehybrid.platform.instrument.domain.Instrument;
import com.kitehybrid.platform.instrument.domain.InstrumentType;
import com.kitehybrid.platform.marketdata.domain.Tick;
import com.kitehybrid.platform.operator.application.CandidateOrderLifecycle.AccountApproval;
import com.kitehybrid.platform.operator.application.CandidateOrderLifecycle.AccountApprovals;
import com.kitehybrid.platform.operator.application.CandidateOrderLifecycle.AccountRequest;
import com.kitehybrid.platform.operator.application.CandidateOrderLifecycle.Candidate;
import com.kitehybrid.platform.operator.application.GuardedAccountEodReadiness.CloseScope;
import com.kitehybrid.platform.operator.application.GuardedAccountEodReadiness.EntryBasis;
import com.kitehybrid.platform.operator.application.GuardedProtectiveExitLifecycle.EodReadiness;
import com.kitehybrid.platform.operator.application.IntradayProtectiveExitReview.Observation;
import com.kitehybrid.platform.operator.application.IntradayProtectiveExitReview.Status;
import com.kitehybrid.platform.operator.application.IntradayProtectiveExitReview.Window;
import com.kitehybrid.platform.operator.application.IntradayProtectiveExitService.Approval;
import com.kitehybrid.platform.operator.application.IntradayProtectiveExitService.Outcome;
import com.kitehybrid.platform.operator.application.IntradayProtectiveExitService.PositionKey;
import com.kitehybrid.platform.operator.application.IntradayProtectiveExitService.Reduction;
import com.kitehybrid.platform.operator.application.IntradayProtectiveExitService.Scope;
import com.kitehybrid.platform.operator.application.IntradayProtectiveExitService.SellTerms;
import com.kitehybrid.platform.operator.application.IntradayProtectiveExitService.Snapshot;
import com.kitehybrid.platform.operator.application.JavaOwnedEodRosterSource.AccountEvidence;
import com.kitehybrid.platform.operator.application.JavaOwnedEodRosterSource.Position;
import com.kitehybrid.platform.operator.application.ProtectiveExitStore.Attempt;
import com.kitehybrid.platform.operator.application.ProtectiveExitStore.ConfirmedFills;
import com.kitehybrid.platform.operator.application.ProtectiveExitStore.Fill;
import com.kitehybrid.platform.operator.application.ProtectiveExitStore.Reconciliation;
import com.kitehybrid.platform.order.application.OrderRepository;
import com.kitehybrid.platform.order.domain.OrderRecord;
import com.kitehybrid.platform.order.domain.OrderState;
import com.kitehybrid.platform.order.domain.command.OrderProduct;
import com.kitehybrid.platform.order.domain.command.OrderSide;
import com.kitehybrid.platform.order.domain.command.OrderType;
import com.kitehybrid.platform.order.domain.command.OrderValidity;
import com.kitehybrid.platform.order.domain.command.OrderVariety;
import com.kitehybrid.platform.order.domain.command.PlaceOrder;
import com.kitehybrid.platform.shared.application.ExecutionSession;
import com.kitehybrid.platform.shared.application.RuntimeTradingHalt;
import com.kitehybrid.platform.shared.domain.BrokerCorrelationId;
import com.kitehybrid.platform.shared.domain.Identifiers.InstrumentId;
import com.kitehybrid.platform.shared.domain.Identifiers.OrderId;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class IntradayProtectiveExitServiceTest {
    private static final UUID ACCOUNT = UUID.fromString("d72a7839-0135-44f3-81c6-a0f13f628830");
    private static final UUID SESSION = UUID.fromString("58181934-f147-4c43-b6c8-c74cb42e03d4");
    private static final OrderId ENTRY_ID = new OrderId(UUID.fromString("92291e65-290e-41e2-bcb9-b328c56b7f41"));
    private static final String BROKER_ENTRY = "mock-protective-entry";
    private static final String BROKER_EXIT = "mock-protective-exit";
    private static final BrokerCorrelationId CORRELATION = new BrokerCorrelationId("fixturecorrelation02");
    private static final LocalDate DATE = LocalDate.of(2026, 12, 18);
    private static final Instant ENTRY_AT = at(10, 0);
    private static final Instant FILL_AT = ENTRY_AT.plusSeconds(2);
    private static final BigDecimal BASIS = new BigDecimal("100");
    private static final BigDecimal LIMIT_PRICE = new BigDecimal("110");
    private static final BigDecimal EXIT_PRICE = new BigDecimal("98");
    private static final Instrument INSTRUMENT = Instrument.create(new BrokerInstrumentId("fixture", "infy-fixture"),
            "INFY", "NSE", "CASH", InstrumentType.CASH, Optional.empty(), Optional.empty(), new BigDecimal("0.05"), 1);
    private static final TradingCalendar CALENDAR = new TradingCalendar("protective-exit-fixture", "mock NSE schedule",
            Map.of(DATE, new TradingCalendar.Day(TradingCalendar.Status.EXPECTED_SESSION,
                    List.of(new TradingCalendar.Session(LocalTime.of(9, 15), LocalTime.of(15, 30))))));
    private static final Scope SCOPE = scopeFor(INSTRUMENT, ENTRY_ID, "protective-exit-fixture");
    private static final PositionKey POSITION = new PositionKey(ACCOUNT, INSTRUMENT.id(), DATE);

    @ParameterizedTest
    @CsvSource({"10, 15, 98, STOP_LOSS", "10, 15, 102, TARGET", "15, 10, , SQUARE_OFF_REQUIRED"})
    void dispatchesOnlyTheOwnedUnitsOfTheCancelledPartialEntry(int hour, int minute, String mark, Status status) {
        var fixture = new Fixture();
        fixture.observe(at(hour, minute), mark, 3);
        var expected = new Reduction(POSITION, ENTRY_ID, 5, SESSION, 3, status, SCOPE.window());

        assertEquals(Outcome.DISPATCHED, fixture.service().execute(SCOPE));
        assertEquals(List.of(expected), fixture.sends);
        assertEquals(OrderSide.SELL, expected.side());
        assertEquals(1, fixture.claims.committed.size());
        assertEquals(expected, fixture.claims.attempts.get(POSITION).reduction());
        assertTrue(fixture.claims.attempts.get(POSITION).confirmed().isEmpty());
    }

    @Test
    void replayAcrossDifferentTriggersAndServiceInstancesSharesOneClaim() {
        var fixture = new Fixture();
        assertEquals(Outcome.DISPATCHED, fixture.service().execute(SCOPE));

        fixture.observe(at(10, 16), "102", 3);
        assertEquals(Outcome.ALREADY_CLAIMED, fixture.service().execute(SCOPE));
        fixture.observe(at(15, 10), null, 3);
        assertEquals(Outcome.ALREADY_CLAIMED, fixture.service().execute(SCOPE));

        assertEquals(1, fixture.claims.committed.size());
        assertEquals(1, fixture.sends.size());
        assertEquals(1, fixture.claims.attempts.size());
    }

    @Test
    void concurrentRequestsCommitOneClaimAndSendOnce() throws Exception {
        var fixture = new Fixture();
        assertOneWinnerAcrossConcurrentRequests(fixture, fixture::service);
        assertEquals(1, fixture.claims.committed.size());
        assertEquals(1, fixture.sends.size());
        assertEquals(1, fixture.claims.attempts.size());
    }

    @Test
    void bindsTheExactApprovedSellBeforeSendingAndDoesNotCreateOrSendOnReplay() {
        var fixture = new Fixture();
        fixture.approveSellAt(EXIT_PRICE);
        assertEquals(Outcome.DISPATCHED, fixture.guardedService().execute(SCOPE));
        var persisted = fixture.claims.guarded.get(POSITION);
        var order = persisted.exitOrder();
        var terms = order.command();

        assertEquals(5, persisted.link().entry().command().quantity());
        assertEquals(3, terms.quantity());
        assertEquals(OrderSide.SELL, terms.side());
        assertEquals(INSTRUMENT.id(), terms.instrumentId());
        assertEquals(OrderType.LIMIT, terms.orderType());
        assertEquals(Optional.of(EXIT_PRICE.stripTrailingZeros()), terms.limitPrice());
        assertEquals(OrderProduct.INTRADAY, terms.product());
        assertEquals(OrderValidity.DAY, terms.validity());
        assertEquals(OrderVariety.REGULAR, terms.variety());
        assertEquals(OrderState.SUBMITTING, order.state());
        assertEquals(0, order.version());
        assertTrue(order.brokerOrderId().isEmpty());
        assertEquals("protective-exit:" + persisted.attempt().correlation().value(), terms.idempotencyKey());
        assertEquals(List.of(order), fixture.guardedSends);

        fixture.observe(at(10, 16), "102", 3);
        assertEquals(Outcome.ALREADY_CLAIMED, fixture.guardedService().execute(SCOPE));
        assertEquals(persisted, fixture.claims.guarded.get(POSITION));
        assertEquals(1, fixture.claims.orderCreates);
        assertEquals(List.of(order), fixture.guardedSends);
    }

    @Test
    void concurrentGuardedRequestsBindOneCanonicalOrderAndSendOnce() throws Exception {
        var fixture = new Fixture();
        fixture.approveSellAt(EXIT_PRICE);
        assertOneWinnerAcrossConcurrentRequests(fixture, fixture::guardedService);
        assertEquals(1, fixture.claims.committed.size());
        assertEquals(1, fixture.claims.orderCreates);
        assertEquals(List.of(fixture.claims.guarded.get(POSITION).exitOrder()), fixture.guardedSends);
    }

    @Test
    void changedApprovalAfterBindingDeniesSendAndRetainsTheOriginalOrder() {
        var fixture = new Fixture();
        fixture.approveSellAt(EXIT_PRICE);
        fixture.claims.afterIntent = () -> fixture.approveSellAt(new BigDecimal("98.05"));

        assertEquals(Outcome.DENIED, fixture.guardedService().execute(SCOPE));
        assertEquals(Optional.of(EXIT_PRICE.stripTrailingZeros()),
                fixture.claims.guarded.get(POSITION).exitOrder().command().limitPrice());
        fixture.approveSellAt(EXIT_PRICE);
        assertEquals(Outcome.ALREADY_CLAIMED, fixture.guardedService().execute(SCOPE));
        assertEquals(1, fixture.claims.orderCreates);
        assertTrue(fixture.guardedSends.isEmpty());
    }

    @Test
    void haltAndResumeAfterBindingCannotSendTheCommittedOrder() {
        var fixture = new Fixture();
        fixture.approveSellAt(EXIT_PRICE);
        fixture.claims.afterIntent = () -> {
            fixture.halt.halt();
            assertTrue(fixture.halt.resume(fixture.halt.epoch()));
        };

        assertEquals(Outcome.DENIED, fixture.guardedService().execute(SCOPE));
        assertEquals(Outcome.ALREADY_CLAIMED, fixture.guardedService().execute(SCOPE));
        assertEquals(1, fixture.claims.orderCreates);
        assertTrue(fixture.guardedSends.isEmpty());
    }

    @Test
    void failedGuardedCommitSendsNothingAndReplayCannotCreateAnOrder() {
        var fixture = new Fixture();
        fixture.approveSellAt(EXIT_PRICE);
        fixture.claims.rejectGuardedCommit = true;
        assertEquals(Outcome.DENIED, fixture.guardedService().execute(SCOPE));
        fixture.claims.rejectGuardedCommit = false;
        assertEquals(Outcome.ALREADY_CLAIMED, fixture.guardedService().execute(SCOPE));
        assertEquals(1, fixture.claims.committed.size());
        assertTrue(fixture.claims.guarded.isEmpty());
        assertEquals(0, fixture.claims.orderCreates);
        assertTrue(fixture.guardedSends.isEmpty());
    }

    @Test
    void sellTermsMustBeExplicitAndTickAlignedBeforeClaiming() {
        var fixture = new Fixture();
        assertEquals(Outcome.DENIED, fixture.guardedService().execute(SCOPE));
        fixture.approveSellAt(new BigDecimal("98.01"));
        assertEquals(Outcome.DENIED, fixture.guardedService().execute(SCOPE));
        assertTrue(fixture.claims.committed.isEmpty());
        assertTrue(fixture.guardedSends.isEmpty());
    }

    @Test
    void ambiguousGuardedSendIsDiscoveredAndReconciledAfterRestartWithoutResend() {
        var fixture = new Fixture();
        fixture.approveSellAt(EXIT_PRICE);
        fixture.uncertainDispatch = true;
        assertEquals(Outcome.DISPATCH_UNCERTAIN, fixture.guardedService().execute(SCOPE));
        var original = fixture.guardedSends.getFirst();
        assertEquals(original, fixture.guardedLifecycle().read(DATE).orElseThrow().exitOrder());

        fixture.now = fixture.now.plusSeconds(1);
        var fill = exitTrade("guarded-exit-trade", 3, fixture.now);
        var observation = fixture.exitObservation(3, List.of(fill, fill));
        assertEquals(Reconciliation.APPLIED, fixture.guardedLifecycle().reconcile(DATE, observation));
        assertEquals(Reconciliation.REPLAY, fixture.guardedLifecycle().reconcile(DATE, observation));
        var settled = fixture.guardedLifecycle().read(DATE).orElseThrow();
        assertEquals(original.id(), settled.exitOrder().id());
        assertEquals(OrderState.FILLED, settled.exitOrder().state());
        assertEquals(0, settled.remainingUnits());
        assertEquals(1, fixture.claims.fillWrites);
        assertEquals(1, fixture.claims.orderCreates);
        assertEquals(Outcome.ALREADY_CLAIMED, fixture.guardedService().execute(SCOPE));
        assertEquals(List.of(original), fixture.guardedSends);
    }

    @Test
    void eodReadinessHoldsOnPartialSquareOffAndClearsOnlyAfterTheFinalReconciledFill() {
        var fixture = new Fixture();
        fixture.observe(at(15, 10), null, 3);
        fixture.approveSellAt(EXIT_PRICE);
        fixture.uncertainDispatch = true;
        assertEquals(Outcome.DISPATCH_UNCERTAIN, fixture.guardedService().execute(SCOPE));
        var original = fixture.guardedSends.getFirst();
        var lifecycle = fixture.guardedLifecycle();

        fixture.now = at(15, 12);
        var first = exitTrade("eod-protective-first", 1, fixture.now);
        var partial = fixture.exitObservation(1, List.of(first, first));
        assertEquals(Reconciliation.APPLIED, lifecycle.reconcile(DATE, partial));
        assertEquals(2, lifecycle.read(DATE).orElseThrow().remainingUnits());
        assertEquals(EodReadiness.BEFORE_CLOSE, lifecycle.eodReadiness(DATE, CALENDAR));

        fixture.now = at(15, 29);
        var finalFill = exitTrade("eod-protective-final", 2, fixture.now);
        var filledOrder = fixture.exitOrder(INSTRUMENT.id(), TradingReadTypes.Side.SELL, 3, 3,
                original.brokerCorrelationId().orElseThrow());
        fixture.now = at(15, 30).plusSeconds(1);
        var complete = fixture.exitObservation(filledOrder, List.of(finalFill, first, finalFill));
        assertEquals(EodReadiness.EXPOSURE_REMAINS, lifecycle.eodReadiness(DATE, CALENDAR));
        assertEquals(Outcome.ALREADY_CLAIMED, fixture.guardedService().execute(SCOPE));

        assertEquals(Reconciliation.APPLIED, lifecycle.reconcile(DATE, complete));
        var flat = lifecycle.read(DATE).orElseThrow();
        assertEquals(original.id(), flat.exitOrder().id());
        assertEquals(OrderState.FILLED, flat.exitOrder().state());
        assertEquals(0, flat.remainingUnits());
        assertEquals(EodReadiness.FLAT_RECONCILED, lifecycle.eodReadiness(DATE, CALENDAR));
        var entryVersion = flat.link().entry().version();
        assertEquals(EodReadiness.FLAT_RECONCILED, lifecycle.eodReadiness(DATE, CALENDAR, entryVersion, 3));
        assertEquals(EodReadiness.UNVERIFIED, lifecycle.eodReadiness(DATE, CALENDAR, entryVersion, 4));
        assertEquals(EodReadiness.UNVERIFIED, lifecycle.eodReadiness(DATE, CALENDAR, entryVersion + 1, 3));

        var replay = fixture.guardedLifecycle();
        assertEquals(Reconciliation.REPLAY, replay.reconcile(DATE, complete));
        assertEquals(EodReadiness.FLAT_RECONCILED, replay.eodReadiness(DATE, CALENDAR));
        assertEquals(Outcome.ALREADY_CLAIMED, fixture.guardedService().execute(SCOPE));
        assertEquals(flat, replay.read(DATE).orElseThrow());
        assertEquals(1, fixture.claims.orderCreates);
        assertEquals(2, fixture.claims.fillWrites);
        assertEquals(List.of(original), fixture.guardedSends);
    }

    @Test
    void accountCloseHoldsUntilBothGuardedPositionsAreFlatAndReplayNeverResends() {
        var secondInstrument = Instrument.create(new BrokerInstrumentId("fixture", "tcs-fixture"),
                "TCS", "NSE", "CASH", InstrumentType.CASH, Optional.empty(), Optional.empty(), new BigDecimal("0.05"), 1);
        var secondScope = scopeFor(secondInstrument,
                new OrderId(UUID.fromString("faf75802-0371-43d4-a142-80160eabb3d3")), "protective-exit-fixture-second");
        var claims = new MockStore();
        var first = new Fixture(SCOPE, BROKER_ENTRY, BROKER_EXIT, CORRELATION, claims);
        var second = new Fixture(secondScope, "mock-second-entry", "mock-second-exit",
                new BrokerCorrelationId("fixturecorrelation03"), claims);
        for (var fixture : List.of(first, second)) {
            fixture.observe(at(15, 10), null, 3);
            fixture.approveSellAt(EXIT_PRICE);
            assertEquals(Outcome.DISPATCHED, fixture.guardedService().execute(fixture.scope));
        }
        var firstSell = first.guardedSends.getFirst();
        var secondSell = second.guardedSends.getFirst();
        var firstLifecycle = first.guardedLifecycle();
        var secondLifecycle = second.guardedLifecycle();

        first.now = at(15, 12);
        var firstFill = exitTrade("account-first", 3, first.now);
        var firstComplete = first.exitObservation(3, List.of(firstFill));
        assertEquals(Reconciliation.APPLIED, firstLifecycle.reconcile(DATE, firstComplete));

        second.now = at(15, 13);
        var partialFill = exitTrade(secondInstrument.id(), second.brokerExit, "account-partial", 1, second.now);
        assertEquals(Reconciliation.APPLIED,
                secondLifecycle.reconcile(DATE, second.exitObservation(1, List.of(partialFill))));
        second.now = at(15, 29);
        var lastFill = exitTrade(secondInstrument.id(), second.brokerExit, "account-final", 2, second.now);
        var completedSell = second.exitOrder(secondInstrument.id(), TradingReadTypes.Side.SELL, 3, 3,
                secondSell.brokerCorrelationId().orElseThrow());

        var close = at(15, 30);
        first.now = close.plusSeconds(1);
        second.now = first.now;
        var closeScope = new CloseScope(ACCOUNT, SESSION, DATE);
        var firstEntry = first.snapshot.reconciled();
        var secondEntry = second.snapshot.reconciled();
        var orders = mock(OrderRepository.class);
        when(orders.find(firstEntry.id())).thenReturn(Optional.of(firstEntry));
        when(orders.find(secondEntry.id())).thenReturn(Optional.of(secondEntry));
        var accountEvidence = new AccountEvidence(closeScope, CALENDAR.fingerprint(), close,
                Set.of(firstEntry.id(), secondEntry.id()), List.of(
                        new Position(first.position, SCOPE.entry(), new EntryBasis(firstEntry.version(), 3)),
                        new Position(second.position, secondScope.entry(), new EntryBasis(secondEntry.version(), 3))));
        var rosters = new JavaOwnedEodRosterSource(requested -> {
            assertEquals(closeScope, requested);
            return Optional.of(accountEvidence);
        }, orders, first.session, CALENDAR, first.clock);
        var readiness = new GuardedAccountEodReadiness(first.clock, rosters);
        assertEquals(0, firstLifecycle.read(DATE).orElseThrow().remainingUnits());
        assertEquals(2, secondLifecycle.read(DATE).orElseThrow().remainingUnits());
        assertEquals(EodReadiness.EXPOSURE_REMAINS,
                readiness.assess(closeScope, CALENDAR, List.of(firstLifecycle, secondLifecycle)));

        var secondComplete = second.exitObservation(completedSell, List.of(partialFill, lastFill));
        assertEquals(Reconciliation.APPLIED, secondLifecycle.reconcile(DATE, secondComplete));
        assertEquals(EodReadiness.FLAT_RECONCILED,
                readiness.assess(closeScope, CALENDAR, List.of(firstLifecycle, secondLifecycle)));
        var firstFlat = firstLifecycle.read(DATE).orElseThrow();
        var secondFlat = secondLifecycle.read(DATE).orElseThrow();
        assertEquals(firstSell.id(), firstFlat.exitOrder().id());
        assertEquals(secondSell.id(), secondFlat.exitOrder().id());
        assertEquals(0, secondFlat.remainingUnits());
        assertEquals(3, claims.fillWrites);
        assertEquals(2, claims.orderCreates);

        var firstReplay = first.guardedLifecycle();
        var secondReplay = second.guardedLifecycle();
        assertEquals(Reconciliation.REPLAY, firstReplay.reconcile(DATE,
                first.exitObservation(firstComplete.order(), firstComplete.trades())));
        assertEquals(Reconciliation.REPLAY, secondReplay.reconcile(DATE, secondComplete));
        assertEquals(Outcome.ALREADY_CLAIMED, first.guardedService().execute(SCOPE));
        assertEquals(Outcome.ALREADY_CLAIMED, second.guardedService().execute(secondScope));
        assertEquals(EodReadiness.FLAT_RECONCILED,
                readiness.assess(closeScope, CALENDAR, List.of(firstReplay, secondReplay)));
        assertEquals(firstFlat, firstReplay.read(DATE).orElseThrow());
        assertEquals(secondFlat, secondReplay.read(DATE).orElseThrow());
        assertEquals(3, claims.fillWrites);
        assertEquals(2, claims.orderCreates);
        assertEquals(List.of(firstSell), first.guardedSends);
        assertEquals(List.of(secondSell), second.guardedSends);
    }

    @Test
    void ownershipChangeAfterClaimBlocksDispatchAndReplay() {
        var fixture = new Fixture();
        fixture.claims.afterClaim = () -> fixture.observe(fixture.now, "98", 2);

        assertEquals(Outcome.DENIED, fixture.service().execute(SCOPE));
        fixture.observe(fixture.now, "98", 3);
        assertEquals(Outcome.ALREADY_CLAIMED, fixture.service().execute(SCOPE));
        assertEquals(1, fixture.claims.committed.size());
        assertTrue(fixture.sends.isEmpty());
    }

    @Test
    void otherwiseFreshButOlderEvidenceAfterClaimBlocksDispatchAndReplay() {
        var fixture = new Fixture();
        fixture.claims.afterClaim = () -> {
            var now = fixture.now;
            fixture.observe(now.minusSeconds(1), "98", 3);
            fixture.now = now;
        };

        assertEquals(Outcome.DENIED, fixture.service().execute(SCOPE));
        assertEquals(Outcome.ALREADY_CLAIMED, fixture.service().execute(SCOPE));
        assertTrue(fixture.sends.isEmpty());
    }

    @Test
    void uncertainDispatchReconcilesOneFillAndDoesNotResend() {
        var fixture = new Fixture();
        fixture.uncertainDispatch = true;

        assertEquals(Outcome.DISPATCH_UNCERTAIN, fixture.service().execute(SCOPE));
        assertTrue(fixture.claims.attempts.get(POSITION).confirmed().isEmpty());
        assertEquals(Outcome.ALREADY_CLAIMED, fixture.service().execute(SCOPE));
        fixture.now = fixture.now.plusSeconds(1);
        var fill = exitTrade("exit-trade-1", 3, fixture.now);
        var observation = fixture.exitObservation(3, List.of(fill, fill));
        assertEquals(Reconciliation.APPLIED, fixture.reconciler().reconcile(POSITION, observation));
        assertEquals(Reconciliation.REPLAY, fixture.reconciler().reconcile(POSITION, observation));
        assertEquals(Outcome.ALREADY_CLAIMED, fixture.service().execute(SCOPE));
        assertEquals(1, fixture.claims.committed.size());
        assertEquals(1, fixture.sends.size());
        assertEquals(1, fixture.claims.fillWrites);
        assertEquals(List.of(new Fill("exit-trade-1", 3, EXIT_PRICE, fixture.now)),
                fixture.claims.attempts.get(POSITION).confirmed().orElseThrow().fills());
    }

    @Test
    void partialThenCompleteReconciliationAppendsOnlyNewFillsAcrossInstances() {
        var fixture = new Fixture();
        assertEquals(Outcome.DISPATCHED, fixture.service().execute(SCOPE));
        fixture.now = fixture.now.plusSeconds(1);
        var first = exitTrade("exit-trade-1", 1, fixture.now);
        var partial = fixture.exitObservation(1, List.of(first, first));
        assertEquals(Reconciliation.APPLIED, fixture.reconciler().reconcile(POSITION, partial));
        assertEquals(Reconciliation.REPLAY, fixture.reconciler().reconcile(POSITION, partial));
        assertEquals(1, fixture.claims.fillWrites);

        fixture.now = fixture.now.plusSeconds(1);
        var second = exitTrade("exit-trade-2", 2, fixture.now);
        var replacement = fixture.exitObservation(3, List.of(exitTrade("replacement", 3, fixture.now)));
        assertEquals(Reconciliation.IGNORED, fixture.reconciler().reconcile(POSITION, replacement));
        assertEquals(1, fixture.claims.fillWrites);
        var complete = fixture.exitObservation(3, List.of(second, first, second));
        assertEquals(Reconciliation.APPLIED, fixture.reconciler().reconcile(POSITION, complete));
        assertEquals(Reconciliation.REPLAY, fixture.reconciler().reconcile(POSITION, complete));
        assertEquals(Reconciliation.IGNORED, fixture.reconciler().reconcile(POSITION, partial));
        assertEquals(Outcome.ALREADY_CLAIMED, fixture.service().execute(SCOPE));
        var attempt = fixture.claims.attempts.get(POSITION);
        assertEquals(3, attempt.reduction().quantity());
        var confirmed = attempt.confirmed().orElseThrow();
        assertEquals(BROKER_EXIT, confirmed.brokerOrderId());
        assertEquals(List.of(
                new Fill(first.brokerTradeId(), 1, EXIT_PRICE, first.filledAt()),
                new Fill(second.brokerTradeId(), 2, EXIT_PRICE, second.filledAt())), confirmed.fills());
        assertEquals(1, fixture.claims.committed.size());
        assertEquals(1, fixture.claims.attempts.size());
        assertEquals(1, fixture.sends.size());
        assertEquals(2, fixture.claims.fillWrites);
    }

    @Test
    void rejectsOutOfScopeOrdersAndConflictingOrIncompleteFills() {
        var fixture = new Fixture();
        assertEquals(Outcome.DISPATCHED, fixture.service().execute(SCOPE));
        fixture.now = fixture.now.plusSeconds(1);
        var fill = exitTrade("exit-trade-1", 3, fixture.now);
        var valid = fixture.exitObservation(3, List.of(fill));
        var attempt = fixture.claims.attempts.get(POSITION);
        var wrongCorrelation = fixture.exitOrder(INSTRUMENT.id(), TradingReadTypes.Side.SELL, 3, 3, CORRELATION);
        var wrongInstrument = fixture.exitOrder(new InstrumentId(UUID.randomUUID()), TradingReadTypes.Side.SELL,
                3, 3, attempt.correlation());
        var wrongSide = fixture.exitOrder(INSTRUMENT.id(), TradingReadTypes.Side.BUY, 3, 3, attempt.correlation());
        var wrongQuantity = fixture.exitOrder(INSTRUMENT.id(), TradingReadTypes.Side.SELL, 4, 3, attempt.correlation());
        var invalid = List.of(
                new ProtectiveExitReconciler.Observation(UUID.randomUUID(), SESSION, fixture.now, valid.order(), List.of(fill)),
                new ProtectiveExitReconciler.Observation(ACCOUNT, UUID.randomUUID(), fixture.now, valid.order(), List.of(fill)),
                fixture.exitObservation(wrongCorrelation, List.of(fill)),
                fixture.exitObservation(wrongInstrument, List.of(fill)),
                fixture.exitObservation(wrongSide, List.of(fill)),
                fixture.exitObservation(wrongQuantity, List.of(fill)),
                fixture.exitObservation(valid.order(), List.of(fill, exitTrade("exit-trade-1", 2, fixture.now))),
                fixture.exitObservation(valid.order(), List.of(exitTrade("exit-trade-1", 2, fixture.now))),
                fixture.exitObservation(valid.order(), List.of(exitTrade("exit-trade-1", 4, fixture.now))));
        for (var observation : invalid) {
            assertEquals(Reconciliation.IGNORED, fixture.reconciler().reconcile(POSITION, observation), observation.toString());
        }
        assertTrue(fixture.claims.attempts.get(POSITION).confirmed().isEmpty());
        assertEquals(0, fixture.claims.fillWrites);
        assertEquals(Reconciliation.APPLIED, fixture.reconciler().reconcile(POSITION, valid));
        assertEquals(Outcome.ALREADY_CLAIMED, fixture.service().execute(SCOPE));
        assertEquals(1, fixture.sends.size());
        assertEquals(1, fixture.claims.fillWrites);
    }

    @Test
    void rejectsStaleOrFutureEvidenceAndWithdrawnSessionBeforeReconciliation() {
        var fixture = new Fixture();
        assertEquals(Outcome.DISPATCHED, fixture.service().execute(SCOPE));
        fixture.now = fixture.now.plusSeconds(1);
        var fill = exitTrade("exit-trade-1", 3, fixture.now);
        var valid = fixture.exitObservation(3, List.of(fill));
        var future = new ProtectiveExitReconciler.Observation(ACCOUNT, SESSION, fixture.now.plusSeconds(1),
                valid.order(), List.of(fill));
        assertEquals(Reconciliation.IGNORED, fixture.reconciler().reconcile(POSITION, future));

        fixture.now = fixture.now.plusSeconds(10);
        assertEquals(Reconciliation.IGNORED, fixture.reconciler().reconcile(POSITION, valid));
        fixture.now = valid.observedAt();
        when(fixture.session.executionIdentity()).thenReturn(Optional.empty());
        assertEquals(Reconciliation.IGNORED, fixture.reconciler().reconcile(POSITION, valid));
        assertEquals(0, fixture.claims.fillWrites);

        when(fixture.session.executionIdentity()).thenReturn(Optional.of(SESSION));
        assertEquals(Reconciliation.APPLIED, fixture.reconciler().reconcile(POSITION, valid));
        assertEquals(1, fixture.sends.size());
        assertEquals(1, fixture.claims.fillWrites);
    }

    @Test
    void ownershipChangesAfterCommittingTheDispatchIntentBlockSending() {
        var fixture = new Fixture();
        fixture.claims.afterIntent = () -> fixture.observe(fixture.now, "98", 2);

        assertEquals(Outcome.DENIED, fixture.service().execute(SCOPE));
        assertEquals(Outcome.ALREADY_CLAIMED, fixture.service().execute(SCOPE));
        assertEquals(1, fixture.claims.committed.size());
        assertEquals(1, fixture.claims.attempts.size());
        assertTrue(fixture.sends.isEmpty());
    }

    @Test
    void requiresAnUnexpiredApprovalForTheExactSessionQuantityAndWindow() {
        var fixture = new Fixture();
        fixture.approval = reduction -> Optional.empty();
        assertEquals(Outcome.DENIED, fixture.service().execute(SCOPE));
        fixture.approval = reduction -> fixture.approve(new Reduction(reduction.position(), reduction.entryOrderId(),
                reduction.entryVersion(), UUID.randomUUID(), reduction.quantity(), reduction.trigger(), reduction.window()));
        assertEquals(Outcome.DENIED, fixture.service().execute(SCOPE));
        fixture.approval = reduction -> fixture.approve(new Reduction(reduction.position(), reduction.entryOrderId(),
                reduction.entryVersion(), reduction.sessionId(), 4, reduction.trigger(), reduction.window()));
        assertEquals(Outcome.DENIED, fixture.service().execute(SCOPE));
        var differentWindow = new Window(DATE, CALENDAR.fingerprint(), at(15, 11), at(15, 15));
        fixture.approval = reduction -> fixture.approve(new Reduction(reduction.position(), reduction.entryOrderId(),
                reduction.entryVersion(), reduction.sessionId(), reduction.quantity(), reduction.trigger(), differentWindow));
        assertEquals(Outcome.DENIED, fixture.service().execute(SCOPE));
        fixture.approval = reduction -> Optional.of(new Approval(reduction, fixture.now.minusSeconds(1), fixture.now));
        assertEquals(Outcome.DENIED, fixture.service().execute(SCOPE));

        assertTrue(fixture.claims.committed.isEmpty());
        assertTrue(fixture.sends.isEmpty());
    }

    @Test
    void approvalWithdrawalAfterClaimBlocksDispatchAndReplay() {
        var fixture = new Fixture();
        fixture.claims.afterClaim = () -> fixture.approval = reduction -> Optional.empty();

        assertEquals(Outcome.DENIED, fixture.service().execute(SCOPE));
        fixture.approval = fixture::approve;
        assertEquals(Outcome.ALREADY_CLAIMED, fixture.service().execute(SCOPE));
        assertTrue(fixture.sends.isEmpty());
    }

    @Test
    void haltBeforeReviewAndHaltResumeDuringClaimBothBlockDispatch() {
        var fixture = new Fixture();
        fixture.halt.halt();
        assertEquals(Outcome.DENIED, fixture.service().execute(SCOPE));
        assertTrue(fixture.claims.committed.isEmpty());

        assertTrue(fixture.halt.resume(fixture.halt.epoch()));
        fixture.claims.afterClaim = () -> {
            fixture.halt.halt();
            assertTrue(fixture.halt.resume(fixture.halt.epoch()));
        };
        assertEquals(Outcome.DENIED, fixture.service().execute(SCOPE));
        assertEquals(Outcome.ALREADY_CLAIMED, fixture.service().execute(SCOPE));
        assertTrue(fixture.sends.isEmpty());
    }

    @ParameterizedTest
    @CsvSource({"10, 15, 100, NO_ACTION", "15, 15, , SQUARE_OFF_TARGET_MISSED",
            "15, 30, , SESSION_CLOSED_WITH_EXPOSURE"})
    void reportsHoldsAndOverdueSquareOffWithoutSending(int hour, int minute, String mark, Outcome expected) {
        var fixture = new Fixture();
        fixture.observe(at(hour, minute), mark, 3);

        assertEquals(expected, fixture.service().execute(SCOPE));
        assertTrue(fixture.claims.committed.isEmpty());
        assertTrue(fixture.sends.isEmpty());
    }

    private static void assertOneWinnerAcrossConcurrentRequests(Fixture fixture,
            Supplier<IntradayProtectiveExitService> service) throws Exception {
        var bothAtClaim = new CountDownLatch(2);
        fixture.claims.beforeClaim = () -> {
            bothAtClaim.countDown();
            try {
                assertTrue(bothAtClaim.await(5, TimeUnit.SECONDS));
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new AssertionError(interrupted);
            }
        };
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> service.get().execute(SCOPE));
            var second = executor.submit(() -> service.get().execute(SCOPE));
            var outcomes = List.of(first.get(8, TimeUnit.SECONDS), second.get(8, TimeUnit.SECONDS));
            assertTrue(outcomes.contains(Outcome.DISPATCHED));
            assertTrue(outcomes.contains(Outcome.ALREADY_CLAIMED));
        }
    }

    private static final class Fixture {
        private final Scope scope;
        private final String brokerEntry;
        private final String brokerExit;
        private final BrokerCorrelationId entryCorrelation;
        private final PositionKey position;
        private volatile Instant now;
        private volatile Snapshot snapshot;
        private volatile Function<Reduction, Optional<Approval>> approval = this::approve;
        private final RuntimeTradingHalt halt = new RuntimeTradingHalt(() -> false);
        private final MockStore claims;
        private final List<Reduction> sends = new CopyOnWriteArrayList<>();
        private final List<OrderRecord> guardedSends = new CopyOnWriteArrayList<>();
        private final IntradayProtectiveExitReview review;
        private final Clock clock = mock(Clock.class);
        private final ExecutionSession session = mock(ExecutionSession.class);
        private boolean uncertainDispatch;

        private Fixture() {
            this(SCOPE, BROKER_ENTRY, BROKER_EXIT, CORRELATION, new MockStore());
        }

        private Fixture(Scope scope, String brokerEntry, String brokerExit,
                        BrokerCorrelationId entryCorrelation, MockStore claims) {
            this.scope = scope;
            this.brokerEntry = brokerEntry;
            this.brokerExit = brokerExit;
            this.entryCorrelation = entryCorrelation;
            this.claims = claims;
            position = new PositionKey(scope.entry().accountId(), scope.instrument().id(), scope.window().date());
            observe(at(10, 15), "98", 3);
            when(clock.instant()).thenAnswer(invocation -> now);
            when(session.executionIdentity()).thenReturn(Optional.of(SESSION));
            review = new IntradayProtectiveExitReview(session, clock, Duration.ofSeconds(10));
            assertTrue(halt.resume(halt.epoch()));
        }

        private IntradayProtectiveExitService service() {
            return new IntradayProtectiveExitService(review, clock, halt, scope -> Optional.of(snapshot),
                    reduction -> approval.apply(reduction), claims, (reduction, correlation) -> {
                        var attempt = claims.attempts.get(reduction.position());
                        assertEquals(reduction, attempt.reduction());
                        assertEquals(correlation, attempt.correlation());
                        sends.add(reduction);
                        if (uncertainDispatch) throw new IllegalStateException("Mock acknowledgement lost");
                    });
        }

        private IntradayProtectiveExitService guardedService() {
            return IntradayProtectiveExitService.forGuardedOrders(review, clock, halt, scope -> Optional.of(snapshot),
                    reduction -> approval.apply(reduction), claims, (reduction, order) -> {
                        var persisted = claims.guarded.get(reduction.position());
                        assertEquals(reduction, persisted.attempt().reduction());
                        assertEquals(order, persisted.exitOrder());
                        assertEquals(order.brokerCorrelationId(), Optional.of(persisted.attempt().correlation()));
                        assertEquals(Optional.of(order.id()), claims.boundExitOrder(reduction.position(),
                                reduction.entryOrderId(), reduction.entryVersion(), reduction.sessionId()));
                        guardedSends.add(order);
                        if (uncertainDispatch) throw new IllegalStateException("Mock acknowledgement lost");
                    });
        }

        private GuardedProtectiveExitLifecycle guardedLifecycle() {
            var orders = mock(OrderRepository.class);
            when(orders.find(scope.entry().orderId())).thenReturn(Optional.of(snapshot.reconciled()));
            var approvals = mock(AccountApprovals.class);
            when(approvals.approve(any())).thenAnswer(invocation -> Optional.of(new AccountApproval(
                    invocation.<AccountRequest>getArgument(0), now, now.plusSeconds(2))));
            return new GuardedProtectiveExitLifecycle(scope.entry(), orders, session, approvals, claims,
                    clock, Duration.ofSeconds(10));
        }

        private ProtectiveExitReconciler reconciler() {
            return new ProtectiveExitReconciler(claims, session, clock, Duration.ofSeconds(10));
        }

        private ProtectiveExitReconciler.Observation exitObservation(long filled, List<BrokerTrade> trades) {
            var attempt = claims.attempt(position);
            return exitObservation(exitOrder(scope.instrument().id(), TradingReadTypes.Side.SELL,
                    attempt.reduction().quantity(), filled, attempt.correlation()), trades);
        }

        private ProtectiveExitReconciler.Observation exitObservation(BrokerOrder order, List<BrokerTrade> trades) {
            return new ProtectiveExitReconciler.Observation(ACCOUNT, SESSION, now, order, trades);
        }

        private BrokerOrder exitOrder(InstrumentId instrumentId, TradingReadTypes.Side side,
                                      long quantity, long filled, BrokerCorrelationId correlation) {
            var status = quantity == filled ? TradingReadTypes.OrderStatus.FILLED : TradingReadTypes.OrderStatus.PARTIALLY_FILLED;
            return new BrokerOrder(brokerExit, Optional.empty(), Optional.empty(), instrumentId,
                    side, TradingReadTypes.OrderType.LIMIT, TradingReadTypes.Product.INTRADAY, TradingReadTypes.Validity.DAY,
                    TradingReadTypes.Variety.REGULAR, status, quantity, filled, quantity - filled, 0, 0,
                    EXIT_PRICE, BigDecimal.ZERO, EXIT_PRICE, claims.attempt(position).startedAt(),
                    Optional.empty(), Optional.of(correlation), Optional.of(now));
        }

        private Optional<Approval> approve(Reduction reduction) {
            return Optional.of(new Approval(reduction, now, now.plusSeconds(2)));
        }

        private void approveSellAt(BigDecimal price) {
            approval = reduction -> Optional.of(new Approval(reduction, now, now.plusSeconds(2),
                    Optional.of(new SellTerms(OrderType.LIMIT, Optional.of(price)))));
        }

        private void observe(Instant observationAt, String mark, long positionUnits) {
            now = observationAt;
            var instrument = scope.instrument().id();
            var local = new OrderRecord(scope.entry().orderId(), scope.entry().initialTerms(), OrderState.CANCELLED,
                    Optional.of(brokerEntry), Optional.of(entryCorrelation), Optional.empty(), ENTRY_AT, FILL_AT, 5);
            var broker = new BrokerOrder(brokerEntry, Optional.empty(), Optional.empty(), instrument,
                    TradingReadTypes.Side.BUY, TradingReadTypes.OrderType.LIMIT, TradingReadTypes.Product.INTRADAY,
                    TradingReadTypes.Validity.DAY, TradingReadTypes.Variety.REGULAR, TradingReadTypes.OrderStatus.CANCELLED,
                    5, 3, 0, 2, 0, LIMIT_PRICE, BigDecimal.ZERO, BASIS, ENTRY_AT,
                    Optional.empty(), Optional.of(entryCorrelation), Optional.of(FILL_AT));
            var trade = new BrokerTrade("mock-protective-fill", brokerEntry, Optional.empty(), instrument,
                    TradingReadTypes.Side.BUY, TradingReadTypes.Product.INTRADAY, 3, BASIS, FILL_AT, Optional.empty());
            var tick = Optional.ofNullable(mark).map(price -> new Tick(instrument, new BigDecimal(price), observationAt,
                    Optional.of(observationAt), Optional.empty(), Optional.empty()));
            snapshot = new Snapshot(local, new Observation(ACCOUNT, SESSION, observationAt, position(instrument, positionUnits),
                    List.of(broker), List.of(trade, trade), tick));
        }
    }

    private static final class MockStore implements GuardedProtectiveExitStore {
        private final Map<PositionKey, Reduction> committed = new ConcurrentHashMap<>();
        private final Map<PositionKey, Attempt> attempts = new ConcurrentHashMap<>();
        private final Map<PositionKey, GuardedProtectiveExitStore.Snapshot> guarded = new ConcurrentHashMap<>();
        private Runnable beforeClaim = () -> {};
        private Runnable afterClaim = () -> {};
        private Runnable afterIntent = () -> {};
        private int fillWrites;
        private int orderCreates;
        private boolean rejectGuardedCommit;

        private Attempt attempt(PositionKey position) {
            var guardedSnapshot = guarded.get(position);
            return guardedSnapshot == null ? attempts.get(position) : guardedSnapshot.attempt();
        }

        @Override
        public boolean isClaimed(PositionKey position) {
            return committed.containsKey(position);
        }

        @Override
        public boolean tryClaim(Reduction reduction) {
            beforeClaim.run();
            if (committed.putIfAbsent(reduction.position(), reduction) != null) return false;
            afterClaim.run();
            return true;
        }

        @Override
        public boolean beginDispatch(Reduction reduction, BrokerCorrelationId correlation, Instant startedAt) {
            if (!reduction.equals(committed.get(reduction.position()))) return false;
            var attempt = new Attempt(reduction, correlation, startedAt, Optional.empty());
            if (attempts.putIfAbsent(reduction.position(), attempt) != null) return false;
            afterIntent.run();
            return true;
        }

        @Override
        public synchronized boolean beginGuardedDispatch(Reduction reduction, OrderRecord entry, OrderRecord exitOrder) {
            var position = reduction.position();
            if (!reduction.equals(committed.get(position)) || guarded.containsKey(position)) return false;
            if (rejectGuardedCommit) throw new IllegalStateException("Mock transaction rolled back");
            var link = new Link(position, entry, reduction.sessionId(), exitOrder.id());
            var attempt = new Attempt(reduction, exitOrder.brokerCorrelationId().orElseThrow(),
                    exitOrder.createdAt(), Optional.empty());
            guarded.put(position, new GuardedProtectiveExitStore.Snapshot(link, attempt, exitOrder));
            orderCreates++;
            afterIntent.run();
            return true;
        }

        @Override
        public Optional<OrderId> boundExitOrder(PositionKey position, OrderId entryOrderId, long entryVersion, UUID sessionId) {
            return Optional.ofNullable(guarded.get(position)).map(GuardedProtectiveExitStore.Snapshot::link)
                    .filter(link -> link.entry().id().equals(entryOrderId) && link.entry().version() == entryVersion
                            && link.sessionId().equals(sessionId)).map(Link::exitOrderId);
        }

        @Override
        public Optional<GuardedProtectiveExitStore.Snapshot> readGuarded(Link link) {
            return Optional.ofNullable(guarded.get(link.position())).filter(found -> found.link().equals(link));
        }

        @Override
        public synchronized Reconciliation reconcileGuarded(Link link,
                Function<GuardedProtectiveExitStore.Snapshot, Optional<ConfirmedFills>> inspect) {
            var previous = readGuarded(link);
            if (previous.isEmpty()) return Reconciliation.IGNORED;
            var snapshot = previous.orElseThrow();
            var next = inspect.apply(snapshot);
            if (next.isEmpty()) return Reconciliation.IGNORED;
            if (next.equals(snapshot.attempt().confirmed())) return Reconciliation.REPLAY;
            var accepted = next.orElseThrow();
            var updated = snapshot.advance(accepted);
            var attempt = snapshot.attempt();
            fillWrites += accepted.fills().size() - attempt.confirmed().map(value -> value.fills().size()).orElse(0);
            guarded.put(link.position(), new GuardedProtectiveExitStore.Snapshot(link,
                    new Attempt(attempt.reduction(), attempt.correlation(), attempt.startedAt(), next), updated));
            return Reconciliation.APPLIED;
        }

        @Override
        public synchronized Reconciliation reconcile(PositionKey position, Function<Attempt, Optional<ConfirmedFills>> inspect) {
            var attempt = attempts.get(position);
            if (attempt == null) return Reconciliation.IGNORED;
            var next = inspect.apply(attempt);
            if (next.isEmpty()) return Reconciliation.IGNORED;
            if (next.equals(attempt.confirmed())) return Reconciliation.REPLAY;
            fillWrites += next.orElseThrow().fills().size() - attempt.confirmed().map(value -> value.fills().size()).orElse(0);
            attempts.put(position, new Attempt(attempt.reduction(), attempt.correlation(), attempt.startedAt(), next));
            return Reconciliation.APPLIED;
        }
    }

    private static BrokerTrade exitTrade(String tradeId, long units, Instant filledAt) {
        return exitTrade(INSTRUMENT.id(), BROKER_EXIT, tradeId, units, filledAt);
    }

    private static BrokerTrade exitTrade(InstrumentId instrument, String brokerExit, String tradeId, long units,
                                        Instant filledAt) {
        return new BrokerTrade(tradeId, brokerExit, Optional.empty(), instrument, TradingReadTypes.Side.SELL,
                TradingReadTypes.Product.INTRADAY, units, EXIT_PRICE, filledAt, Optional.empty());
    }

    private static BrokerPositions position(InstrumentId instrument, long quantity) {
        var buys = new BrokerPosition.SideTotals(quantity, BASIS, BASIS.multiply(BigDecimal.valueOf(quantity)));
        var sells = new BrokerPosition.SideTotals(0, BigDecimal.ZERO, BigDecimal.ZERO);
        var net = new BrokerPosition(instrument, TradingReadTypes.Product.INTRADAY, quantity, 0, BigDecimal.ONE,
                BASIS, BigDecimal.ZERO, new BigDecimal("98"), BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                BigDecimal.ZERO, BigDecimal.ZERO, buys, sells, buys, sells);
        return new BrokerPositions(List.of(net), List.of());
    }

    private static Scope scopeFor(Instrument instrument, OrderId entry, String key) {
        return new Scope(new Candidate(ACCOUNT, SESSION, entry,
                new PlaceOrder(key, instrument.id(), OrderSide.BUY, 5, OrderType.LIMIT,
                        OrderProduct.INTRADAY, OrderValidity.DAY, Optional.of(LIMIT_PRICE), Optional.empty(), 0,
                        OrderVariety.REGULAR)), instrument, CALENDAR, new Window(DATE, CALENDAR.fingerprint(), at(15, 10), at(15, 15)));
    }

    private static Instant at(int hour, int minute) {
        return DATE.atTime(hour, minute).atZone(TradingCalendar.NSE_ZONE).toInstant();
    }
}
