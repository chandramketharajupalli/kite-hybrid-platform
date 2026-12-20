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
import com.kitehybrid.platform.operator.application.CandidateOrderLifecycle.Candidate;
import com.kitehybrid.platform.operator.application.IntradayProtectiveExitReview.Observation;
import com.kitehybrid.platform.operator.application.IntradayProtectiveExitReview.Status;
import com.kitehybrid.platform.operator.application.IntradayProtectiveExitReview.Window;
import com.kitehybrid.platform.operator.application.IntradayProtectiveExitService.Approval;
import com.kitehybrid.platform.operator.application.IntradayProtectiveExitService.Claims;
import com.kitehybrid.platform.operator.application.IntradayProtectiveExitService.Outcome;
import com.kitehybrid.platform.operator.application.IntradayProtectiveExitService.PositionKey;
import com.kitehybrid.platform.operator.application.IntradayProtectiveExitService.Reduction;
import com.kitehybrid.platform.operator.application.IntradayProtectiveExitService.Scope;
import com.kitehybrid.platform.operator.application.IntradayProtectiveExitService.Snapshot;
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
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class IntradayProtectiveExitServiceTest {
    private static final UUID ACCOUNT = UUID.fromString("d72a7839-0135-44f3-81c6-a0f13f628830");
    private static final UUID SESSION = UUID.fromString("58181934-f147-4c43-b6c8-c74cb42e03d4");
    private static final OrderId ENTRY_ID = new OrderId(UUID.fromString("92291e65-290e-41e2-bcb9-b328c56b7f41"));
    private static final String BROKER_ENTRY = "mock-protective-entry";
    private static final BrokerCorrelationId CORRELATION = new BrokerCorrelationId("fixturecorrelation02");
    private static final LocalDate DATE = LocalDate.of(2026, 12, 18);
    private static final Instant ENTRY_AT = at(10, 0);
    private static final Instant FILL_AT = ENTRY_AT.plusSeconds(2);
    private static final BigDecimal BASIS = new BigDecimal("100");
    private static final BigDecimal LIMIT_PRICE = new BigDecimal("110");
    private static final Instrument INSTRUMENT = Instrument.create(new BrokerInstrumentId("fixture", "infy-fixture"),
            "INFY", "NSE", "CASH", InstrumentType.CASH, Optional.empty(), Optional.empty(), new BigDecimal("0.05"), 1);
    private static final TradingCalendar CALENDAR = new TradingCalendar("protective-exit-fixture", "mock NSE schedule",
            Map.of(DATE, new TradingCalendar.Day(TradingCalendar.Status.EXPECTED_SESSION,
                    List.of(new TradingCalendar.Session(LocalTime.of(9, 15), LocalTime.of(15, 30))))));
    private static final Scope SCOPE = new Scope(new Candidate(ACCOUNT, SESSION, ENTRY_ID,
            new PlaceOrder("protective-exit-fixture", INSTRUMENT.id(), OrderSide.BUY, 5, OrderType.LIMIT,
                    OrderProduct.INTRADAY, OrderValidity.DAY, Optional.of(LIMIT_PRICE), Optional.empty(), 0,
                    OrderVariety.REGULAR)), INSTRUMENT, CALENDAR, new Window(DATE, CALENDAR.fingerprint(), at(15, 10), at(15, 15)));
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
    }

    @Test
    void concurrentRequestsCommitOneClaimAndSendOnce() throws Exception {
        var fixture = new Fixture();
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
            var first = executor.submit(() -> fixture.service().execute(SCOPE));
            var second = executor.submit(() -> fixture.service().execute(SCOPE));
            var outcomes = List.of(first.get(8, TimeUnit.SECONDS), second.get(8, TimeUnit.SECONDS));
            assertTrue(outcomes.contains(Outcome.DISPATCHED));
            assertTrue(outcomes.contains(Outcome.ALREADY_CLAIMED));
        }
        assertEquals(1, fixture.claims.committed.size());
        assertEquals(1, fixture.sends.size());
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
    void uncertainDispatchRetainsClaimAndDoesNotResend() {
        var fixture = new Fixture();
        fixture.uncertainDispatch = true;

        assertEquals(Outcome.DISPATCH_UNCERTAIN, fixture.service().execute(SCOPE));
        assertEquals(Outcome.ALREADY_CLAIMED, fixture.service().execute(SCOPE));
        assertEquals(1, fixture.claims.committed.size());
        assertEquals(1, fixture.sends.size());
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

    private static final class Fixture {
        private volatile Instant now;
        private volatile Snapshot snapshot;
        private volatile Function<Reduction, Optional<Approval>> approval = this::approve;
        private final RuntimeTradingHalt halt = new RuntimeTradingHalt(() -> false);
        private final MockClaims claims = new MockClaims();
        private final List<Reduction> sends = new CopyOnWriteArrayList<>();
        private final IntradayProtectiveExitReview review;
        private final Clock clock = mock(Clock.class);
        private boolean uncertainDispatch;

        private Fixture() {
            observe(at(10, 15), "98", 3);
            when(clock.instant()).thenAnswer(invocation -> now);
            var session = mock(ExecutionSession.class);
            when(session.executionIdentity()).thenReturn(Optional.of(SESSION));
            review = new IntradayProtectiveExitReview(session, clock, Duration.ofSeconds(10));
            assertTrue(halt.resume(halt.epoch()));
        }

        private IntradayProtectiveExitService service() {
            return new IntradayProtectiveExitService(review, clock, halt, scope -> Optional.of(snapshot),
                    reduction -> approval.apply(reduction), claims, reduction -> {
                        sends.add(reduction);
                        if (uncertainDispatch) throw new IllegalStateException("Mock acknowledgement lost");
                    });
        }

        private Optional<Approval> approve(Reduction reduction) {
            return Optional.of(new Approval(reduction, now, now.plusSeconds(2)));
        }

        private void observe(Instant observationAt, String mark, long positionUnits) {
            now = observationAt;
            var local = new OrderRecord(ENTRY_ID, SCOPE.entry().initialTerms(), OrderState.CANCELLED,
                    Optional.of(BROKER_ENTRY), Optional.of(CORRELATION), Optional.empty(), ENTRY_AT, FILL_AT, 5);
            var broker = new BrokerOrder(BROKER_ENTRY, Optional.empty(), Optional.empty(), INSTRUMENT.id(),
                    TradingReadTypes.Side.BUY, TradingReadTypes.OrderType.LIMIT, TradingReadTypes.Product.INTRADAY,
                    TradingReadTypes.Validity.DAY, TradingReadTypes.Variety.REGULAR, TradingReadTypes.OrderStatus.CANCELLED,
                    5, 3, 0, 2, 0, LIMIT_PRICE, BigDecimal.ZERO, BASIS, ENTRY_AT,
                    Optional.empty(), Optional.of(CORRELATION), Optional.of(FILL_AT));
            var trade = new BrokerTrade("mock-protective-fill", BROKER_ENTRY, Optional.empty(), INSTRUMENT.id(),
                    TradingReadTypes.Side.BUY, TradingReadTypes.Product.INTRADAY, 3, BASIS, FILL_AT, Optional.empty());
            var tick = Optional.ofNullable(mark).map(price -> new Tick(INSTRUMENT.id(), new BigDecimal(price), observationAt,
                    Optional.of(observationAt), Optional.empty(), Optional.empty()));
            snapshot = new Snapshot(local, new Observation(ACCOUNT, SESSION, observationAt, position(positionUnits),
                    List.of(broker), List.of(trade, trade), tick));
        }
    }

    private static final class MockClaims implements Claims {
        private final Map<PositionKey, Reduction> committed = new ConcurrentHashMap<>();
        private Runnable beforeClaim = () -> {};
        private Runnable afterClaim = () -> {};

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
    }

    private static BrokerPositions position(long quantity) {
        var buys = new BrokerPosition.SideTotals(quantity, BASIS, BASIS.multiply(BigDecimal.valueOf(quantity)));
        var sells = new BrokerPosition.SideTotals(0, BigDecimal.ZERO, BigDecimal.ZERO);
        var net = new BrokerPosition(INSTRUMENT.id(), TradingReadTypes.Product.INTRADAY, quantity, 0, BigDecimal.ONE,
                BASIS, BigDecimal.ZERO, new BigDecimal("98"), BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                BigDecimal.ZERO, BigDecimal.ZERO, buys, sells, buys, sells);
        return new BrokerPositions(List.of(net), List.of());
    }

    private static Instant at(int hour, int minute) {
        return DATE.atTime(hour, minute).atZone(TradingCalendar.NSE_ZONE).toInstant();
    }
}
