package com.kitehybrid.platform.orb.application;

import com.kitehybrid.platform.historical.domain.TradingCalendar;
import com.kitehybrid.platform.instrument.domain.BrokerInstrumentId;
import com.kitehybrid.platform.instrument.domain.Instrument;
import com.kitehybrid.platform.instrument.domain.InstrumentSnapshot;
import com.kitehybrid.platform.instrument.domain.InstrumentType;
import com.kitehybrid.platform.marketdata.domain.Tick;
import com.kitehybrid.platform.orb.application.NiftyOrbIndexFeed;
import com.kitehybrid.platform.orb.application.NiftyOrbRuntime;
import com.kitehybrid.platform.orb.application.NiftyOrbSession;
import com.kitehybrid.platform.orb.application.NiftyOrbSessionStore;
import com.kitehybrid.platform.orb.domain.NiftyOrbEntryRisk.EligibleFunds;
import com.kitehybrid.platform.orb.domain.NiftyOrbEntryRisk.EvidenceWindow;
import com.kitehybrid.platform.orb.domain.NiftyOrbEntryRisk.Funding;
import com.kitehybrid.platform.orb.domain.NiftyOrbEntryRisk.FundingRequest;
import com.kitehybrid.platform.orb.domain.NiftyOrbEntryRisk.Limits;
import com.kitehybrid.platform.orb.domain.NiftyOrbEntryRisk.MarginAndChargeSample;
import com.kitehybrid.platform.orb.domain.NiftyOrbEntryRisk.ReviewedChargeBound;
import com.kitehybrid.platform.orb.domain.NiftyOrbEntryRisk.Scope;
import com.kitehybrid.platform.orb.domain.NiftyOrbStrategy;
import com.kitehybrid.platform.orb.domain.NiftyOrbStrategy.Bar;
import com.kitehybrid.platform.order.application.OrderExecutionException;
import com.kitehybrid.platform.order.domain.command.*;
import com.kitehybrid.platform.shared.application.RuntimeTradingHalt;
import com.kitehybrid.platform.shared.domain.BrokerCorrelationId;
import com.kitehybrid.platform.shared.domain.Identifiers.OrderId;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Semaphore;
import java.util.function.Supplier;

import static com.kitehybrid.platform.orb.application.NiftyOrbRuntime.*;
import static com.kitehybrid.platform.orb.application.NiftyOrbSession.*;
import static com.kitehybrid.platform.orb.domain.NiftyOrbStrategy.at;
import static org.junit.jupiter.api.Assertions.*;

class NiftyOrbRuntimeTest {
    static final LocalDate DAY = LocalDate.of(2026, 12, 28);
    static final Scope SCOPE = new Scope("mock-account", new UUID(0, 1), DAY);
    static final Instrument INDEX = Instrument.create(new BrokerInstrumentId("ZERODHA", "256265"),
            "NIFTY 50", "NSE", "INDICES", InstrumentType.INDEX, Optional.empty(), Optional.empty(), bd("0"), 0);
    static final Instrument CALL = option(InstrumentType.CALL_OPTION, "CE", "301");
    static final Instrument PUT = option(InstrumentType.PUT_OPTION, "PE", "302");
    static final Limits LIMITS = new Limits(Duration.ofSeconds(4), Duration.ofSeconds(5), bd("2"),
            bd("10000"), bd("12000"));

    @Test
    void aFundingReviewForADifferentJournalVersionCannotClaimEntry() {
        var fixture = new Fixture(true);
        var simulator = new NiftyOrbPaperExecution(fixture.store, fixture.clock, SCOPE.accountId(), Duration.ofSeconds(5));
        var runtime = new NiftyOrbRuntime(fixture.strategy, fixture.store, simulator, fixture.fundingProvider,
                fixture.clock, fixture.settings, fixture.halt);
        var outcome = runtime.enter(SCOPE, fixture.calendar, fixture.master,
                fixture.opening().stream().map(fixture::capture).toList(), fixture.capture(fixture.bar("09:35", "24993", true)),
                fixture.quote(PUT, "98", "100"), fixture.review(0, Map.of()), LIMITS, () -> false,
                (contract, order, funding) -> true, OptionalLong.of(1));
        assertEquals(Outcome.CLAIM_LOST, outcome);
        assertTrue(fixture.store.find(SCOPE.accountId()).isEmpty());
    }

    @Test
    void callTargetCancelsTheStopBeforeExactSellAndSurvivesNextSessionRestart() {
        var f = new Fixture(true);
        assertEquals(Outcome.ENTRY_CLAIMED, f.enter(CALL, "25007", () -> false));
        assertEquals(Outcome.HELD, f.enter(CALL, "25007", () -> false));
        assertEquals(1, f.broker.placements.size());
        Order buy = f.order(Leg.ENTRY);
        assertEquals(OrderType.LIMIT, buy.command().orderType());
        assertEquals(65, buy.command().quantity());
        f.tick("09:35:03");
        var bought = reported("entry", Status.FILLED, fill("b", 65, "100", f.now()));
        var buyReview = f.review(65, Map.of(buy.id(), bought));
        assertEquals(Outcome.STOP_CLAIMED, f.advance(buyReview, CALL, "98", "100"));
        Order stop = f.order(Leg.STOP);
        assertEquals(OrderType.STOP_LIMIT, stop.command().orderType());
        assertEquals(0, bd("80").compareTo(stop.command().triggerPrice().orElseThrow()));
        assertEquals(0, bd("79.95").compareTo(stop.command().limitPrice().orElseThrow()));
        assertEquals(65, stop.command().quantity());

        f.tick("09:40:00");
        var stopWorking = f.review(65, Map.of(buy.id(), bought, stop.id(), reported("stop", Status.WORKING)));
        assertEquals(Outcome.CANCEL_CLAIMED, f.advance(stopWorking, CALL, "130", "131"));
        assertEquals(Outcome.RECONCILIATION_REQUIRED, f.advance(stopWorking, CALL, "130", "131"));
        assertEquals(2, f.broker.placements.size());
        assertEquals(1, f.broker.cancellations.size());
        f.tick("09:40:01");
        var stopCancelled = reported("stop", Status.CANCELLED);
        assertEquals(Outcome.EXIT_CLAIMED, f.advance(f.review(65, Map.of(buy.id(), bought, stop.id(), stopCancelled)),
                CALL, "130", "131"));
        Order sell = f.order(Leg.EXIT);
        assertEquals(OrderSide.SELL, sell.command().side());
        assertEquals(65, sell.command().quantity());
        f.tick("09:40:02");
        var done = f.review(0, Map.of(buy.id(), bought, stop.id(), stopCancelled, sell.id(),
                reported("exit", Status.FILLED, fill("e", 65, "130", f.now()))));
        assertEquals(Outcome.FLAT, f.advance(done, CALL, "130", "131"));
        assertEquals(Outcome.FLAT, f.advance(done, CALL, "130", "131"));
        assertEquals(3, f.broker.placements.size());

        var next = new Scope(SCOPE.accountId(), new UUID(0, 2), DAY.plusDays(1));
        f.clock.now = at(next.tradingDay(), LocalTime.of(9, 15));
        assertTrue(f.newRuntime().nextSessionReady(next, new Review(next, f.now(), 0, true, false, Map.of()), false));
        assertFalse(f.newRuntime().nextSessionReady(next, new Review(next, f.now(), 1, true, false, Map.of()), false));
    }

    @Test
    void putEodCancelsStopChecksFlatAndEscalatesAnUnfilledExitWithoutResending() {
        var f = new Fixture(true);
        assertEquals(Outcome.ENTRY_CLAIMED, f.enter(PUT, "24993", () -> false));
        Order buy = f.order(Leg.ENTRY);
        f.tick("09:35:02");
        var bought = reported("entry", Status.FILLED, fill("b", 65, "99", f.now()));
        assertEquals(Outcome.STOP_CLAIMED, f.advance(f.review(65, Map.of(buy.id(), bought)), PUT, "98", "100"));
        Order stop = f.order(Leg.STOP);

        f.tick("15:05:00");
        assertEquals(Outcome.CANCEL_CLAIMED, f.advance(f.review(65,
                Map.of(buy.id(), bought, stop.id(), reported("stop", Status.WORKING))), PUT, "98", "100"));
        assertEquals(Optional.of(ExitReason.EOD), f.state().exitReason());
        f.tick("15:05:01");
        var stopCancelled = reported("stop", Status.CANCELLED);
        assertEquals(Outcome.EXIT_CLAIMED,
                f.advance(f.review(65, Map.of(buy.id(), bought, stop.id(), stopCancelled)), PUT, "98", "100"));
        Order sell = f.order(Leg.EXIT);
        f.tick("15:15:00");
        var working = Map.of(buy.id(), bought, stop.id(), stopCancelled, sell.id(), reported("sell", Status.WORKING));
        assertEquals(Outcome.FLAT_TARGET_MISSED, f.advance(f.review(65, working), PUT, "98", "100"));
        f.tick("15:20:00");
        assertEquals(Outcome.ESCALATION_REQUIRED, f.advance(f.review(65, working), PUT, "98", "100"));
        assertEquals(3, f.broker.placements.size());
        assertEquals(1, f.broker.cancellations.size());
        f.tick("15:20:01");
        var flat = f.review(0, Map.of(buy.id(), bought, stop.id(), stopCancelled, sell.id(),
                reported("sell", Status.FILLED, fill("sell-fill", 65, "98", f.now()))));
        assertEquals(Outcome.FLAT, f.advance(flat, PUT, "98", "100"));
    }

    @Test
    void staysOffByDefaultAndRechecksHaltAfterFundingAndBeforeSend() {
        var off = new Fixture(false);
        assertEquals(Outcome.HELD, off.enter(CALL, "25007", () -> false));
        assertEquals(0, off.fundingSource.captures);
        var on = new Fixture(true);
        assertEquals(Outcome.HELD, on.enter(CALL, "25007", () -> on.fundingSource.captures > 0));
        assertTrue(on.store.find(SCOPE.accountId()).isEmpty());
        assertEquals(Outcome.RECONCILIATION_REQUIRED,
                on.enter(CALL, "25007", () -> on.store.find(SCOPE.accountId()).isPresent()));
        assertEquals(Outcome.HELD, on.enter(CALL, "25007", () -> false));
        assertTrue(on.broker.placements.isEmpty());
    }

    @Test
    void haltAndResumeDuringFundingInvalidateTheOriginalEpoch() {
        var f = new Fixture(true);
        f.fundingSource.afterCapture = () -> {
            assertTrue(f.halt.halt());
            assertTrue(f.halt.resume(f.halt.epoch()));
        };
        assertEquals(Outcome.HELD, f.enter(CALL, "25007", () -> false));
        assertTrue(f.store.find(SCOPE.accountId()).isEmpty());
        assertTrue(f.broker.placements.isEmpty());
    }

    @Test
    void partialEntryCancelsItsRemainderWithoutRoundingAResidualSellUp() {
        var f = new Fixture(true);
        assertEquals(Outcome.ENTRY_CLAIMED, f.enter(CALL, "25007", () -> false));
        Order buy = f.order(Leg.ENTRY);
        f.tick("09:35:01");
        var partial = fill("partial", 20, "99", f.now());
        var working = f.review(20, Map.of(buy.id(), reported("entry", Status.WORKING, partial)));
        assertEquals(Outcome.CANCEL_CLAIMED, f.advance(working, CALL, "98", "100"));
        assertEquals(Outcome.RECONCILIATION_REQUIRED, f.advance(working, CALL, "98", "100"));
        f.tick("09:35:02");
        var cancelled = Map.of(buy.id(), reported("entry", Status.CANCELLED, partial));
        assertEquals(Outcome.RECONCILIATION_REQUIRED, f.advance(f.review(20, cancelled), CALL, "98", "100"));
        f.tick("15:20:00");
        assertEquals(Outcome.ESCALATION_REQUIRED, f.advance(f.review(20, cancelled), CALL, "98", "100"));
        assertEquals(20, f.state().ownedUnits());
        assertEquals(1, f.broker.placements.size());
        assertEquals(1, f.broker.cancellations.size());
    }

    @Test
    void activeStopOwnsTheSellWithoutAnExtraExitWhenTheMarketCrossesTheTrigger() {
        var f = new Fixture(true);
        assertEquals(Outcome.ENTRY_CLAIMED, f.enter(PUT, "24993", () -> false));
        Order buy = f.order(Leg.ENTRY);
        f.tick("09:35:01");
        var bought = reported("entry", Status.FILLED, fill("b", 65, "100", f.now()));
        assertEquals(Outcome.STOP_CLAIMED, f.advance(f.review(65, Map.of(buy.id(), bought)), PUT, "98", "100"));
        Order stop = f.order(Leg.STOP);
        f.tick("09:36:00");
        var working = f.review(65, Map.of(buy.id(), bought, stop.id(), reported("stop", Status.WORKING)));
        assertEquals(Outcome.HELD, f.advance(working, PUT, "79.95", "80.05"));
        assertEquals(2, f.broker.placements.size());
        assertTrue(f.broker.cancellations.isEmpty());
        f.tick("09:36:01");
        var closed = f.review(0, Map.of(buy.id(), bought, stop.id(),
                reported("stop", Status.FILLED, fill("s", 65, "79.95", f.now()))));
        assertEquals(Outcome.FLAT, f.advance(closed, PUT, "79.95", "80.05"));
        assertEquals(2, f.broker.placements.size());
    }

    @Test
    void strictOpeningGridThresholdAndFreshCompletedBreakout() {
        var f = new Fixture(true);
        var opening = f.opening();
        var range = f.strategy.openingRange(f.calendar, DAY, opening, f.now()).orElseThrow();
        assertTrue(f.strategy.openingRange(f.calendar, DAY, opening.subList(0, 2), f.now()).isEmpty());
        assertTrue(f.strategy.openingRange(f.calendar, DAY,
                List.of(opening.getFirst(), opening.getFirst(), opening.getLast()), f.now()).isEmpty());
        assertTrue(f.strategy.breakout(range, f.bar("09:35", "25006", true), f.now()).isEmpty());
        assertTrue(f.strategy.breakout(range, f.bar("09:35", "25007", false), f.now()).isEmpty());
        assertTrue(f.strategy.breakout(range, f.bar("09:40", "25007", true), f.now()).isEmpty());
        assertTrue(f.strategy.breakout(range, f.bar("09:35", "25100", true), f.now()).isEmpty());
        assertEquals(InstrumentType.CALL_OPTION, f.strategy.breakout(range, f.bar("09:35", "25007", true),
                f.now()).orElseThrow().type());
        assertTrue(f.strategy.backInside(range, f.bar("09:35", "25000", true), f.now()));
        f.tick("09:35:05");
        assertTrue(f.strategy.breakout(range, f.bar("09:35", "25007", true), f.now()).isEmpty());
        f.tick("11:30:00");
        assertTrue(f.strategy.breakout(range, f.bar("11:30", "25007", true), f.now()).isPresent());
        f.tick("11:30:01");
        assertTrue(f.strategy.breakout(range, f.bar("11:30", "25007", true), f.now()).isEmpty());
    }

    @Test
    void configuredBreakoutBufferAppliesToBothRights() {
        var f = new Fixture(true);
        var custom = new NiftyOrbStrategy(INDEX, Duration.ofSeconds(4), bd("20"), bd("8"));
        var range = custom.openingRange(f.calendar, DAY, f.opening(), f.now()).orElseThrow();
        assertTrue(custom.breakout(range, f.bar("09:35", "25009", true), f.now()).isEmpty());
        assertTrue(custom.breakout(range, f.bar("09:35", "24991", true), f.now()).isEmpty());
        assertEquals(InstrumentType.CALL_OPTION, custom.breakout(range, f.bar("09:35", "25010", true),
                f.now()).orElseThrow().type());
        assertEquals(InstrumentType.PUT_OPTION, custom.breakout(range, f.bar("09:35", "24990", true),
                f.now()).orElseThrow().type());
    }

    static class Fixture {
        final LocalDate tradingDay;
        final MutableClock clock = new MutableClock();
        final RuntimeTradingHalt halt = new RuntimeTradingHalt(() -> false);
        final Store store;
        final Broker broker = new Broker();
        final SyntheticFundingSource fundingSource = new SyntheticFundingSource(clock, Duration.ofSeconds(8), bd("10000"));
        final NiftyOrbFundingProvider fundingProvider = new NiftyOrbFundingProvider(clock, fundingSource);
        final TradingCalendar calendar;
        final InstrumentSnapshot master;
        final NiftyOrbStrategy strategy = new NiftyOrbStrategy(INDEX, Duration.ofSeconds(4), bd("20"));
        final Settings settings;
        final NiftyOrbRuntime runtime;

        Fixture(boolean enabled) {
            this(enabled, DAY, new Store(), List.of(CALL, PUT));
        }

        Fixture(boolean enabled, LocalDate tradingDay, Store store, List<Instrument> options) {
            this.tradingDay = tradingDay;
            this.store = store;
            calendar = new TradingCalendar("mock", "synthetic regular NSE session",
                    Map.of(tradingDay, regular(), tradingDay.plusDays(1), regular(), tradingDay.plusDays(2), regular()));
            var instruments = new ArrayList<>(options);
            instruments.add(INDEX);
            master = InstrumentSnapshot.validated(instruments, 1, at(tradingDay, LocalTime.of(8, 0)));
            tick("09:35:00");
            assertTrue(halt.resume(halt.epoch()));
            settings = enabled ? new Settings(true, Duration.ofSeconds(30), Duration.ofSeconds(4),
                    Duration.ofSeconds(4), bd("2"), bd("0.20"), bd("0.30"), 1) : Settings.disabled();
            runtime = newRuntime();
        }
        NiftyOrbRuntime newRuntime() {
            return new NiftyOrbRuntime(strategy, store, broker, fundingProvider, clock, settings, halt);
        }
        void tick(String time) { clock.now = at(tradingDay, LocalTime.parse(time)); }
        Instant now() { return clock.instant(); }
        NiftyOrbSession state() { return store.find(SCOPE.accountId()).orElseThrow(); }
        Order order(Leg leg) { return state().orders().get(leg); }
        Review review(long units, Map<OrderId, ReportedOrder> evidence) {
            return new Review(SCOPE, now(), units, true, false, evidence);
        }
        Bar bar(String end, String price, boolean complete) {
            Instant close = at(tradingDay, LocalTime.parse(end));
            var value = bd(price);
            return new Bar(INDEX.id(), close.minusSeconds(300), close, value.add(BigDecimal.ONE),
                    value.subtract(BigDecimal.ONE), value, complete);
        }
        List<Bar> opening() {
            return List.of(bar("09:20", "25000", true), bar("09:25", "25000", true), bar("09:30", "25000", true));
        }
        Outcome enter(Instrument option, String price, java.util.function.BooleanSupplier halt) {
            return runtime.enter(SCOPE, calendar, master, opening().stream().map(this::capture).toList(),
                    capture(bar("09:35", price, true)),
                    quote(option, "98", "100"), review(0, Map.of()), LIMITS, halt, (contract, order, funding) -> true);
        }
        Bar capture(Bar fixture) {
            var feed = new NiftyOrbIndexFeed(INDEX.id(), clock, Duration.ofSeconds(1), Duration.ofSeconds(35));
            return feed.completedBar(fixture.start(), syntheticTicks(fixture),
                    new NiftyOrbIndexFeed.Coverage(INDEX.id(), fixture.start(), fixture.end(), true)).orElseThrow();
        }
        List<Tick> syntheticTicks(Bar fixture) {
            var ticks = new ArrayList<Tick>();
            for (int second = 0; second < 300; second += 30) {
                Instant timestamp = fixture.start().plusSeconds(second);
                BigDecimal price = switch (second) {
                    case 0 -> fixture.low();
                    case 30 -> fixture.high();
                    default -> fixture.close();
                };
                ticks.add(new Tick(INDEX.id(), price, timestamp, Optional.of(timestamp), Optional.empty(), Optional.empty()));
            }
            return ticks;
        }
        Tick quote(Instrument option, String bid, String ask) {
            return new Tick(option.id(), bd(bid), now(), Optional.of(now()), Optional.empty(),
                    Optional.of(new Tick.Depth(List.of(new Tick.Level(bd(bid), 65, 1)),
                            List.of(new Tick.Level(bd(ask), 65, 1)))));
        }
        Outcome advance(Review capture, Instrument option, String bid, String ask) {
            return runtime.advance(SCOPE, capture, Optional.empty(), Optional.of(quote(option, bid, ask)), false,
                    Optional.of((position, requestedAt) -> Optional.of(review(capture.ownedUnits(), capture.orders()))));
        }
        final class Broker implements PaperBroker {
            final List<PlaceOrder> placements = new ArrayList<>();
            final List<CancelOrder> cancellations = new ArrayList<>();
            boolean loseAck;
            boolean loseCancelAck;
            OrderType rejectedOrderType;
            @Override public void place(Scope scope, OrderId id, BrokerCorrelationId correlation,
                                        Instrument contract, PlaceOrder order) {
                var claim = state().orders().values().stream().filter(value -> value.id().equals(id))
                        .findFirst().orElseThrow();
                assertEquals(claim.command(), order);
                assertEquals(claim.correlationId(), correlation);
                placements.add(order);
                if (rejectedOrderType == order.orderType()) {
                    throw new OrderExecutionException(OrderExecutionException.Category.BROKER_REJECTED);
                }
                if (loseAck) throw new IllegalStateException("synthetic lost acknowledgement");
            }
            @Override public void cancel(Scope scope, String brokerId, CancelOrder cancel) {
                assertTrue(state().cancelClaims().stream().anyMatch(leg -> order(leg).id().equals(cancel.orderId())));
                cancellations.add(cancel);
                if (loseCancelAck) throw new IllegalStateException("synthetic lost cancel acknowledgement");
            }
        }
    }

    static final class SyntheticFundingSource implements NiftyOrbFundingProvider.Source {
        private final Clock clock;
        private final Duration lifetime;
        private final BigDecimal available;
        private FundingRequest request;
        private NiftyOrbFundingProvider.Approval approval;
        private long revision;
        private boolean chargeBoundReviewed = true;
        Duration chargeBoundLifetime;
        int captures;
        Runnable afterCapture = () -> {};

        SyntheticFundingSource(Clock clock, Duration lifetime, BigDecimal available) {
            this.clock = clock;
            this.lifetime = lifetime;
            this.available = available;
            chargeBoundLifetime = lifetime;
        }

        @Override public synchronized Optional<NiftyOrbFundingProvider.Approval> current(FundingRequest requested) {
            if (request == null) {
                request = requested;
                publish();
                afterCapture.run();
            }
            return request.equals(requested) ? Optional.ofNullable(approval) : Optional.empty();
        }

        synchronized void setChargeBoundReviewed(boolean reviewed) {
            chargeBoundReviewed = reviewed;
            if (request != null) publish();
        }

        synchronized void withdraw() { approval = null; }

        private void publish() {
            Instant observedAt = clock.instant();
            var window = new EvidenceWindow(request, observedAt, observedAt.plus(lifetime));
            var boundWindow = new EvidenceWindow(request, observedAt, observedAt.plus(chargeBoundLifetime));
            var funding = fundingEvidence(window, boundWindow, available, chargeBoundReviewed);
            approval = new NiftyOrbFundingProvider.Approval(++revision, funding);
            captures++;
        }
    }

    static Funding fundingEvidence(EvidenceWindow window, EvidenceWindow boundWindow, BigDecimal available,
                                   boolean chargeBoundReviewed) {
        var entry = window.request().order();
        var premium = entry.limitPrice().orElseThrow().multiply(BigDecimal.valueOf(entry.quantity()));
        return new Funding(
                new EligibleFunds(window, true, true, true, true, true, available, available, BigDecimal.ZERO),
                new MarginAndChargeSample(window, premium, bd("15"), bd("15"), bd("25")),
                new ReviewedChargeBound(boundWindow, chargeBoundReviewed, bd("20"), bd("30")));
    }

    static final class Store implements NiftyOrbSessionStore {
        private NiftyOrbSession latest;
        private final Map<String, Semaphore> accountOwners = new ConcurrentHashMap<>();
        Runnable afterAppend = () -> {};
        @Override public <T> Optional<T> tryWithAccount(String accountId, Supplier<T> action) {
            var ownership = accountOwners.computeIfAbsent(accountId, ignored -> new Semaphore(1));
            if (!ownership.tryAcquire()) return Optional.empty();
            try {
                return Optional.of(action.get());
            } finally {
                ownership.release();
            }
        }
        @Override public synchronized Optional<NiftyOrbSession> find(String accountId) {
            return Optional.ofNullable(latest).filter(value -> value.scope().accountId().equals(accountId));
        }
        @Override public synchronized boolean compareAndSet(String accountId, long version, NiftyOrbSession next) {
            if (find(accountId).map(NiftyOrbSession::version).orElse(0L) != version) return false;
            assertEquals(version + 1, next.version());
            latest = next;
            afterAppend.run();
            return true;
        }
    }

    static final class MutableClock extends Clock {
        Instant now;
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { throw new UnsupportedOperationException(); }
        @Override public Instant instant() { return now; }
    }

    static TradingCalendar.Day regular() {
        return new TradingCalendar.Day(TradingCalendar.Status.EXPECTED_SESSION,
                List.of(new TradingCalendar.Session(LocalTime.of(9, 15), LocalTime.of(15, 30))));
    }
    static Instrument option(InstrumentType right, String suffix, String token) {
        return Instrument.create(new BrokerInstrumentId("ZERODHA", token), "NIFTY26D3025000" + suffix,
                "NFO", "OPTIONS", right, Optional.of(DAY.plusDays(2)), Optional.of(bd("25000")), bd("0.05"), 65);
    }
    static BigDecimal bd(String amount) { return new BigDecimal(amount); }
    static Fill fill(String trade, long units, String price, Instant at) { return new Fill(trade, units, bd(price), at); }
    static ReportedOrder reported(String id, Status status, Fill... fills) {
        return new ReportedOrder(id, status, List.of(fills));
    }
}
