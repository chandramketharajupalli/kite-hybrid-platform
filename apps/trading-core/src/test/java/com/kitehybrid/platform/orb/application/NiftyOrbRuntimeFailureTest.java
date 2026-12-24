package com.kitehybrid.platform.orb.application;

import com.kitehybrid.platform.historical.domain.TradingCalendar;
import com.kitehybrid.platform.instrument.domain.BrokerInstrumentId;
import com.kitehybrid.platform.instrument.domain.Instrument;
import com.kitehybrid.platform.instrument.domain.InstrumentSnapshot;
import com.kitehybrid.platform.instrument.domain.InstrumentType;
import com.kitehybrid.platform.marketdata.domain.Tick;
import com.kitehybrid.platform.orb.domain.NiftyOrbEntryRisk.Limits;
import com.kitehybrid.platform.orb.domain.NiftyOrbEntryRisk.Scope;
import com.kitehybrid.platform.orb.domain.NiftyOrbStrategy;
import com.kitehybrid.platform.orb.domain.NiftyOrbStrategy.Bar;
import com.kitehybrid.platform.order.domain.command.CancelOrder;
import com.kitehybrid.platform.order.domain.command.OrderSide;
import com.kitehybrid.platform.order.domain.command.OrderType;
import com.kitehybrid.platform.order.domain.command.PlaceOrder;
import com.kitehybrid.platform.shared.domain.Identifiers.OrderId;
import com.kitehybrid.platform.shared.application.RuntimeTradingHalt;
import com.kitehybrid.platform.shared.domain.BrokerCorrelationId;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Semaphore;
import java.util.function.Supplier;

import static com.kitehybrid.platform.orb.application.NiftyOrbRuntime.Outcome.*;
import static com.kitehybrid.platform.orb.application.NiftyOrbSession.ExitReason.EOD;
import static com.kitehybrid.platform.orb.application.NiftyOrbSession.Leg.ENTRY;
import static com.kitehybrid.platform.orb.application.NiftyOrbSession.Leg.EXIT;
import static com.kitehybrid.platform.orb.application.NiftyOrbSession.Leg.STOP;
import static com.kitehybrid.platform.orb.application.NiftyOrbSession.Status.CANCELLED;
import static com.kitehybrid.platform.orb.application.NiftyOrbSession.Status.FILLED;
import static com.kitehybrid.platform.orb.application.NiftyOrbSession.Status.WORKING;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class NiftyOrbRuntimeFailureTest {
    private static final LocalDate DAY = LocalDate.parse("2026-12-21");
    private static final LocalDate EXPIRY = LocalDate.parse("2026-12-29");
    private static final Instant ENTRY_TIME = NiftyOrbStrategy.at(DAY, LocalTime.of(9, 35));
    private static final Scope SCOPE = new Scope("mock-account", UUID.fromString("3bc9bf46-456c-4b6e-9ca8-0777fc90a160"), DAY);
    private static final int LOT = 65;
    private static final Instrument INDEX = Instrument.create(new BrokerInstrumentId("ZERODHA", "256265"),
            "NIFTY 50", "NSE", "INDICES", InstrumentType.INDEX, Optional.empty(), Optional.empty(),
            amount("0"), 0);
    private static final Instrument OPTION = Instrument.create(new BrokerInstrumentId("ZERODHA", "1001"),
            "NIFTY26DEC26000CE", "NFO", "OPTIONS", InstrumentType.CALL_OPTION, Optional.of(EXPIRY),
            Optional.of(amount("26000")), amount("0.05"), LOT);

    @Test
    void ambiguityPersistsOneEntryAndRestartReconcilesWithoutResending() {
        var fixture = new Fixture();
        fixture.broker.ambiguousEntry = true;
        assertThat(fixture.enter(fixture.runtime)).isEqualTo(RECONCILIATION_REQUIRED);
        var claimed = fixture.sessions.state.orders().get(ENTRY);
        assertThat(claimed.brokerId()).isEmpty();

        var restarted = fixture.restart();
        assertThat(fixture.enter(restarted)).isEqualTo(HELD);
        assertThat(fixture.advance(restarted, fixture.review(0, true, Map.of()), "99.95"))
                .isEqualTo(RECONCILIATION_REQUIRED);

        fixture.now = fixture.now.plusSeconds(1);
        var recovered = fixture.review(0, true,
                Map.of(claimed.id(), new NiftyOrbRuntime.ReportedOrder("entry-1", WORKING, List.of())));
        assertThat(fixture.advance(restarted, recovered, "99.95")).isEqualTo(HELD);
        var recoveredState = fixture.sessions.state;
        assertThat(recoveredState.orders().get(ENTRY).id()).isEqualTo(claimed.id());
        assertThat(recoveredState.orders().get(ENTRY).brokerId()).contains("entry-1");
        assertThat(fixture.advance(restarted, recovered, "99.95")).isEqualTo(HELD);
        assertThat(fixture.sessions.state).isEqualTo(recoveredState);
        assertThat(fixture.fundingSource.captures).isEqualTo(1);
        assertThat(fixture.broker.placements).containsExactly(claimed.command());
        assertThat(fixture.broker.cancellations).isEmpty();
    }

    @Test
    void protectiveFillDuringAmbiguousCancellationClosesWithExactlyOneSell() {
        var fixture = new Fixture();
        assertThat(fixture.enter(fixture.runtime)).isEqualTo(ENTRY_CLAIMED);
        var entry = fixture.sessions.state.orders().get(ENTRY);
        fixture.now = fixture.now.plusSeconds(1);
        var entryEvidence = new NiftyOrbRuntime.ReportedOrder("entry-1", FILLED,
                List.of(new NiftyOrbSession.Fill("trade-buy", LOT, amount("100"), fixture.now)));
        assertThat(fixture.advance(fixture.runtime, fixture.review(LOT, true, Map.of(entry.id(), entryEvidence)),
                "99.95")).isEqualTo(STOP_CLAIMED);
        var stop = fixture.sessions.state.orders().get(STOP);
        assertThat(stop.command().side()).isEqualTo(OrderSide.SELL);
        assertThat(stop.command().orderType()).isEqualTo(OrderType.STOP_LIMIT);
        assertThat(stop.command().quantity()).isEqualTo(LOT);
        assertThat(stop.command().triggerPrice().orElseThrow()).isEqualByComparingTo("80");

        fixture.now = fixture.now.plusSeconds(1);
        fixture.broker.ambiguousCancel = true;
        var stillWorking = fixture.review(LOT, true, Map.of(entry.id(), entryEvidence,
                stop.id(), new NiftyOrbRuntime.ReportedOrder("stop-1", WORKING, List.of())));
        assertThat(fixture.advance(fixture.runtime, stillWorking, "130")).isEqualTo(RECONCILIATION_REQUIRED);
        assertThat(fixture.sessions.state.cancelClaims()).containsExactly(STOP);
        var restarted = fixture.restart();
        assertThat(fixture.advance(restarted, stillWorking, "130")).isEqualTo(RECONCILIATION_REQUIRED);
        assertThat(fixture.broker.cancellations).hasSize(1);

        fixture.now = fixture.now.plusSeconds(1);
        var stopFill = new NiftyOrbSession.Fill("trade-stop", LOT, amount("79.95"), fixture.now);
        var settled = fixture.review(0, true, Map.of(entry.id(), entryEvidence,
                stop.id(), new NiftyOrbRuntime.ReportedOrder("stop-1", FILLED, List.of(stopFill))));
        assertThat(fixture.advance(restarted, settled, "79.95")).isEqualTo(FLAT);
        var closed = fixture.sessions.state;
        assertThat(closed.ownedUnits()).isZero();
        assertThat(closed.orders().get(STOP).fills()).containsExactly(stopFill);
        assertThat(fixture.advance(restarted, settled, "79.95")).isEqualTo(FLAT);
        assertThat(fixture.enter(restarted)).isEqualTo(HELD);
        assertThat(fixture.sessions.state).isEqualTo(closed);
        assertThat(fixture.broker.placements).containsExactly(entry.command(), stop.command());
        assertThat(fixture.broker.cancellations).hasSize(1);
    }

    @Test
    void eodWaitsForAmbiguousStopCancellationThenSellsTheFullLotOnce() {
        var fixture = new Fixture();
        assertThat(fixture.enter(fixture.runtime)).isEqualTo(ENTRY_CLAIMED);
        var entry = fixture.sessions.state.orders().get(ENTRY);
        fixture.now = fixture.now.plusSeconds(1);
        var entryEvidence = new NiftyOrbRuntime.ReportedOrder("entry-1", FILLED,
                List.of(new NiftyOrbSession.Fill("trade-buy", LOT, amount("100"), fixture.now)));
        assertThat(fixture.advance(fixture.runtime, fixture.review(LOT, true, Map.of(entry.id(), entryEvidence)),
                "99.95")).isEqualTo(STOP_CLAIMED);
        var stop = fixture.sessions.state.orders().get(STOP);

        fixture.now = NiftyOrbStrategy.at(DAY, LocalTime.of(15, 5));
        fixture.broker.ambiguousCancel = true;
        var stopWorking = fixture.review(LOT, true, Map.of(entry.id(), entryEvidence,
                stop.id(), new NiftyOrbRuntime.ReportedOrder("stop-1", WORKING, List.of())));
        assertThat(fixture.advance(fixture.runtime, stopWorking, "99.95")).isEqualTo(RECONCILIATION_REQUIRED);
        var cancelClaimed = fixture.sessions.state;
        assertThat(cancelClaimed.cancelClaims()).containsExactly(STOP);
        assertThat(cancelClaimed.exitReason()).contains(EOD);

        var restarted = fixture.restart();
        assertThat(fixture.advance(restarted, stopWorking, "99.95")).isEqualTo(RECONCILIATION_REQUIRED);
        assertThat(fixture.sessions.state).isEqualTo(cancelClaimed);
        assertThat(fixture.broker.cancellations).hasSize(1);
        assertThat(fixture.broker.placements).containsExactly(entry.command(), stop.command());

        fixture.now = fixture.now.plusSeconds(1);
        var stopCancelled = new NiftyOrbRuntime.ReportedOrder("stop-1", CANCELLED, List.of());
        var confirmedCancel = fixture.review(LOT, true, Map.of(entry.id(), entryEvidence, stop.id(), stopCancelled));
        assertThat(fixture.advance(restarted, confirmedCancel, "99.95")).isEqualTo(EXIT_CLAIMED);
        var exitClaimed = fixture.sessions.state;
        var exit = exitClaimed.orders().get(EXIT);
        assertThat(exit.command().side()).isEqualTo(OrderSide.SELL);
        assertThat(exit.command().orderType()).isEqualTo(OrderType.LIMIT);
        assertThat(exit.command().quantity()).isEqualTo(LOT);
        assertThat(fixture.advance(restarted, confirmedCancel, "99.95")).isEqualTo(RECONCILIATION_REQUIRED);
        assertThat(fixture.sessions.state).isEqualTo(exitClaimed);

        fixture.now = fixture.now.plusSeconds(1);
        var exitFill = new NiftyOrbSession.Fill("trade-exit", LOT, amount("99.95"), fixture.now);
        var settled = fixture.review(0, true, Map.of(entry.id(), entryEvidence, stop.id(), stopCancelled,
                exit.id(), new NiftyOrbRuntime.ReportedOrder("exit-1", FILLED, List.of(exitFill))));
        assertThat(fixture.advance(restarted, settled, "99.95")).isEqualTo(FLAT);
        var closed = fixture.sessions.state;
        assertThat(closed.closed()).isTrue();
        assertThat(closed.ownedUnits()).isZero();
        assertThat(closed.orders().get(EXIT).fills()).containsExactly(exitFill);
        assertThat(fixture.advance(fixture.restart(), settled, "99.95")).isEqualTo(FLAT);
        assertThat(fixture.sessions.state).isEqualTo(closed);
        assertThat(fixture.broker.placements).containsExactly(entry.command(), stop.command(), exit.command());
        assertThat(fixture.broker.cancellations).hasSize(1);
    }

    @Test
    void incompleteOrContradictoryEvidenceBlocksChangesAndEscalatesAtCutoff() {
        var fixture = new Fixture();
        assertThat(fixture.enter(fixture.runtime)).isEqualTo(ENTRY_CLAIMED);
        var claimed = fixture.sessions.state;
        var entry = claimed.orders().get(ENTRY);
        fixture.now = NiftyOrbStrategy.at(DAY, LocalTime.of(15, 20));
        var working = Map.of(entry.id(), new NiftyOrbRuntime.ReportedOrder("entry-1", WORKING, List.of()));
        for (var review : List.of(fixture.review(0, false, working), fixture.review(0, true, Map.of()),
                fixture.review(LOT, true, working),
                new NiftyOrbRuntime.Review(SCOPE, fixture.now.plusSeconds(1), 0, true, false, working),
                new NiftyOrbRuntime.Review(SCOPE, fixture.now.minusSeconds(15), 0, true, false, working))) {
            assertThat(fixture.advance(fixture.runtime, review, "99.95")).isEqualTo(ESCALATION_REQUIRED);
        }
        assertThat(fixture.sessions.state).isEqualTo(claimed);
        assertThat(fixture.broker.placements).containsExactly(entry.command());
        assertThat(fixture.broker.cancellations).isEmpty();
    }

    private static final class Fixture {
        private Instant now = ENTRY_TIME;
        private final Clock clock = mock(Clock.class);
        private final RuntimeTradingHalt halt = new RuntimeTradingHalt(() -> false);
        private final MemorySessions sessions = new MemorySessions();
        private final MockBroker broker = new MockBroker();
        private final NiftyOrbRuntimeTest.SyntheticFundingSource fundingSource =
                new NiftyOrbRuntimeTest.SyntheticFundingSource(clock, Duration.ofSeconds(1), amount("7000"));
        private final NiftyOrbFundingProvider fundingProvider = new NiftyOrbFundingProvider(clock, fundingSource);
        private final NiftyOrbStrategy strategy = new NiftyOrbStrategy(INDEX, Duration.ofSeconds(5), amount("30"));
        private final NiftyOrbRuntime.Settings settings = new NiftyOrbRuntime.Settings(true, Duration.ofSeconds(30),
                Duration.ofSeconds(5), Duration.ofSeconds(5), amount("0.15"), amount("0.20"), amount("0.30"), 1);
        private final NiftyOrbRuntime runtime;

        private Fixture() {
            when(clock.instant()).thenAnswer(invocation -> now);
            assertThat(halt.resume(halt.epoch())).isTrue();
            runtime = restart();
        }

        private NiftyOrbRuntime restart() {
            return new NiftyOrbRuntime(strategy, sessions, broker, fundingProvider, clock, settings, halt);
        }

        private NiftyOrbRuntime.Outcome enter(NiftyOrbRuntime target) {
            var opening = List.of(bar(9, 15, "26000"), bar(9, 20, "26001"), bar(9, 25, "26002"));
            var master = InstrumentSnapshot.validated(List.of(OPTION), 1, ENTRY_TIME.minusSeconds(1));
            var limits = new Limits(Duration.ofSeconds(5), Duration.ofSeconds(5), amount("0.15"),
                    amount("6600"), amount("6700"));
            return target.enter(SCOPE, calendar(), master, opening, bar(9, 30, "26012"),
                    quote("99.95"), review(0, true, Map.of()), limits, () -> false,
                    (contract, order, funding) -> true);
        }

        private NiftyOrbRuntime.Outcome advance(NiftyOrbRuntime target, NiftyOrbRuntime.Review review, String bid) {
            return target.advance(SCOPE, review, Optional.empty(), Optional.of(quote(bid)), false,
                    Optional.of((position, requestedAt) ->
                            Optional.of(review(review.ownedUnits(), review.complete(), review.orders()))));
        }

        private NiftyOrbRuntime.Review review(long units, boolean complete,
                                               Map<OrderId, NiftyOrbRuntime.ReportedOrder> orders) {
            return new NiftyOrbRuntime.Review(SCOPE, now, units, complete, false, orders);
        }

        private Tick quote(String bid) {
            BigDecimal ask = amount(bid).add(amount("0.05"));
            return new Tick(OPTION.id(), ask, now, Optional.of(now), Optional.empty(), Optional.of(new Tick.Depth(
                    List.of(new Tick.Level(amount(bid), LOT, 1)), List.of(new Tick.Level(ask, LOT, 1)))));
        }
    }

    private static final class MemorySessions implements NiftyOrbSessionStore {
        private NiftyOrbSession state;
        private final Semaphore owner = new Semaphore(1);

        @Override
        public <T> Optional<T> tryWithAccount(String accountId, Supplier<T> action) {
            assertThat(accountId).isEqualTo(SCOPE.accountId());
            if (!owner.tryAcquire()) return Optional.empty();
            try {
                return Optional.of(action.get());
            } finally {
                owner.release();
            }
        }

        @Override
        public Optional<NiftyOrbSession> find(String accountId) {
            return Optional.ofNullable(state).filter(saved -> saved.scope().accountId().equals(accountId));
        }

        @Override
        public boolean compareAndSet(String accountId, long expectedVersion, NiftyOrbSession next) {
            assertThat(next.scope().accountId()).isEqualTo(accountId);
            if (find(accountId).map(NiftyOrbSession::version).orElse(0L) != expectedVersion) return false;
            assertThat(next.version()).isEqualTo(expectedVersion + 1);
            state = next;
            return true;
        }
    }

    private static final class MockBroker implements NiftyOrbRuntime.PaperBroker {
        private final List<PlaceOrder> placements = new ArrayList<>();
        private final List<CancelOrder> cancellations = new ArrayList<>();
        private boolean ambiguousEntry;
        private boolean ambiguousCancel;

        @Override
        public void place(Scope scope, OrderId orderId, BrokerCorrelationId correlation,
                          Instrument contract, PlaceOrder order) {
            placements.add(order);
            if (ambiguousEntry && order.side() == OrderSide.BUY) throw new IllegalStateException("mock timeout");
        }

        @Override
        public void cancel(Scope scope, String brokerId, CancelOrder command) {
            cancellations.add(command);
            if (ambiguousCancel) throw new IllegalStateException("mock timeout");
        }
    }

    private static TradingCalendar calendar() {
        var sessions = new HashMap<LocalDate, TradingCalendar.Day>();
        var open = new TradingCalendar.Day(TradingCalendar.Status.EXPECTED_SESSION,
                List.of(new TradingCalendar.Session(LocalTime.of(9, 15), LocalTime.of(15, 30))));
        var closed = new TradingCalendar.Day(TradingCalendar.Status.NON_TRADING_DAY, List.of());
        for (LocalDate day = DAY; !day.isAfter(EXPIRY); day = day.plusDays(1)) {
            sessions.put(day, day.getDayOfWeek().getValue() <= 5 ? open : closed);
        }
        return new TradingCalendar("mock-v1", "synthetic fixture", sessions);
    }

    private static Bar bar(int hour, int minute, String close) {
        Instant start = NiftyOrbStrategy.at(DAY, LocalTime.of(hour, minute));
        var closing = amount(close);
        return new Bar(INDEX.id(), start, start.plusSeconds(300), amount("26005").max(closing),
                amount("25995"), closing, true);
    }

    private static BigDecimal amount(String text) { return new BigDecimal(text); }
}
