package com.kitehybrid.platform.orb.application;

import com.kitehybrid.platform.instrument.domain.BrokerInstrumentId;
import com.kitehybrid.platform.instrument.domain.Instrument;
import com.kitehybrid.platform.instrument.domain.InstrumentSnapshot;
import com.kitehybrid.platform.instrument.domain.InstrumentType;
import com.kitehybrid.platform.marketdata.application.AcceptedMarketDataObserver.Observation;
import com.kitehybrid.platform.marketdata.application.PublicationPermit;
import com.kitehybrid.platform.marketdata.domain.StreamMode;
import com.kitehybrid.platform.marketdata.domain.Tick;
import com.kitehybrid.platform.orb.domain.NiftyOrbEntryRisk.Scope;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;

class NiftyOrbMarketCaptureTest {
    private static final LocalDate DAY = LocalDate.of(2026, 12, 28);
    private static final Instant OPEN = Instant.parse("2026-12-28T03:45:00Z");
    private static final Instant SIGNAL_END = OPEN.plusSeconds(1_200);
    private static final Scope SCOPE = new Scope("paper", new UUID(0, 1), DAY);
    private static final Scope OTHER_SESSION = new Scope("paper", new UUID(0, 2), DAY);
    private static final Instrument INDEX = Instrument.create(new BrokerInstrumentId("ZERODHA", "256265"),
            "NIFTY 50", "NSE", "INDICES", InstrumentType.INDEX, Optional.empty(), Optional.empty(), BigDecimal.ZERO, 0);
    private static final Instrument CALL = contract(301, "CE", InstrumentType.CALL_OPTION);
    private static final Instrument PUT = contract(302, "PE", InstrumentType.PUT_OPTION);
    private static final InstrumentSnapshot MASTER = master(1);

    private final MovingClock clock = new MovingClock();
    private final NiftyOrbMarketCapture capture = new NiftyOrbMarketCapture(clock, Duration.ofSeconds(65),
            Duration.ofSeconds(5));
    private final NiftyOrbFullFeed feed = new NiftyOrbFullFeed(clock, Duration.ofSeconds(2),
            Duration.ofSeconds(65), Duration.ofSeconds(5), Duration.ofSeconds(5));
    private final PublicationPermit indexSubscription = new PublicationPermit();
    private final PublicationPermit optionSubscription = new PublicationPermit();
    private final PublicationPermit continuity = new PublicationPermit();
    private final AtomicBoolean sourceCurrent = new AtomicBoolean(true);

    @Test
    void completedRangeRequiresAcceptedFullIndexObservationThroughSignalBoundary() {
        assertThat(capture.bind(SCOPE, MASTER, 7)).isTrue();
        feedBars(0, 4, OPEN.minusSeconds(2), indexSubscription, continuity);
        clock.now = SIGNAL_END.plusSeconds(1);
        assertThat(feed.entryBars(SCOPE, MASTER, capture.indexCapture(SCOPE, MASTER).orElseThrow())).isEmpty();
        publishIndex(SIGNAL_END, OPEN.minusSeconds(2), indexSubscription, continuity);
        var evidence = capture.indexCapture(SCOPE, MASTER).orElseThrow();
        var bars = feed.entryBars(SCOPE, MASTER, evidence).orElseThrow();
        assertThat(bars.opening()).extracting(bar -> bar.start()).containsExactly(
                OPEN, OPEN.plusSeconds(300), OPEN.plusSeconds(600));
        assertThat(bars.signal().end()).isEqualTo(SIGNAL_END);
        assertThat(bars.signal().close()).isEqualByComparingTo("25007");
        assertThat(capture.bind(SCOPE, MASTER, 7)).isTrue();
        assertThat(capture.indexCapture(SCOPE, MASTER)).isPresent();
    }

    @Test
    void retiredStreamRevokesAnIssuedCaptureAndReconnectSupportsFreshExitBarOnly() {
        capture.bind(SCOPE, MASTER, 7);
        feedBars(0, 4, OPEN, indexSubscription, continuity);
        publishIndex(SIGNAL_END, OPEN, indexSubscription, continuity);
        var prior = capture.indexCapture(SCOPE, MASTER).orElseThrow();
        assertThat(feed.entryBars(SCOPE, MASTER, prior)).isPresent();

        continuity.revoke();
        assertThat(capture.indexCapture(SCOPE, MASTER)).isEmpty();
        assertThat(feed.current(SCOPE, MASTER, prior)).isFalse();
        var reconnected = new PublicationPermit();
        var replacement = new PublicationPermit();
        feedBars(5, 6, OPEN.plusSeconds(1_500), replacement, reconnected);
        publishIndex(OPEN.plusSeconds(1_800), OPEN.plusSeconds(1_500), replacement, reconnected);
        var resumed = capture.indexCapture(SCOPE, MASTER).orElseThrow();
        assertThat(feed.latestBar(SCOPE, MASTER, resumed)).isPresent();
        assertThat(feed.entryBars(SCOPE, MASTER, resumed)).isEmpty();
        assertThat(feed.current(SCOPE, MASTER, prior)).isFalse();
    }

    @Test
    void missingTickSpanAndLateBindingCannotManufactureOpeningContinuity() {
        capture.bind(SCOPE, MASTER, 7);
        feedBars(0, 1, OPEN, indexSubscription, continuity);
        feedBars(2, 4, OPEN, indexSubscription, continuity);
        publishIndex(SIGNAL_END, OPEN, indexSubscription, continuity);
        var afterGap = capture.indexCapture(SCOPE, MASTER).orElseThrow();
        assertThat(feed.latestBar(SCOPE, MASTER, afterGap)).isPresent();
        assertThat(feed.entryBars(SCOPE, MASTER, afterGap)).isEmpty();

        assertThat(capture.bind(OTHER_SESSION, MASTER, 7)).isTrue();
        assertThat(feed.current(SCOPE, MASTER, afterGap)).isFalse();
        assertThat(capture.indexCapture(OTHER_SESSION, MASTER)).isEmpty();
        publishIndex(SIGNAL_END.plusSeconds(2), OPEN, indexSubscription, continuity);
        assertThat(feed.entryBars(OTHER_SESSION, MASTER,
                capture.indexCapture(OTHER_SESSION, MASTER).orElseThrow())).isEmpty();
    }

    @Test
    void exactScopeMasterModeAndSourceSessionFencePriorEvidence() {
        capture.bind(SCOPE, MASTER, 7);
        feedBars(0, 4, OPEN, indexSubscription, continuity);
        publishIndex(SIGNAL_END, OPEN, indexSubscription, continuity);
        var valid = capture.indexCapture(SCOPE, MASTER).orElseThrow();
        assertThat(capture.indexCapture(OTHER_SESSION, MASTER)).isEmpty();
        assertThat(capture.indexCapture(SCOPE, master(2))).isEmpty();
        sourceCurrent.set(false);
        assertThat(capture.indexCapture(SCOPE, MASTER)).isEmpty();
        assertThat(feed.current(SCOPE, MASTER, valid)).isFalse();

        sourceCurrent.set(true);
        var tick = indexTick(SIGNAL_END);
        capture.onAccepted(observation(tick, StreamMode.QUOTE, 1, 7, OPEN, indexSubscription, continuity));
        assertThat(capture.indexCapture(SCOPE, MASTER)).isEmpty();
        assertThat(feed.current(SCOPE, MASTER, valid)).isFalse();
        publishIndex(SIGNAL_END.plusSeconds(2), OPEN, indexSubscription, continuity);
        assertThat(capture.indexCapture(SCOPE, MASTER)).isPresent();
        capture.onAccepted(observation(indexTick(SIGNAL_END.plusSeconds(2)), StreamMode.FULL, 1, 8, OPEN,
                indexSubscription, continuity));
        assertThat(capture.indexCapture(SCOPE, MASTER)).isEmpty();
        publishIndex(SIGNAL_END.plusSeconds(4), OPEN, indexSubscription, continuity);
        assertThat(capture.indexCapture(SCOPE, MASTER)).isPresent();
        capture.onAccepted(observation(indexTick(SIGNAL_END.plusSeconds(4)), StreamMode.FULL, 2, 7, OPEN,
                indexSubscription, continuity));
        assertThat(capture.indexCapture(SCOPE, MASTER)).isEmpty();
    }

    @Test
    void requiresARecentAcceptedFullQuoteForTheExactSelectedOption() {
        capture.bind(SCOPE, MASTER, 7);
        clock.now = SIGNAL_END;
        var call = quote(CALL, clock.now);
        capture.onAccepted(call);
        assertThat(capture.selectOption(SCOPE, MASTER, CALL)).isTrue();
        assertThat(capture.optionCapture(SCOPE, MASTER, CALL)).isEmpty();
        capture.onAccepted(quote(PUT, clock.now));
        assertThat(capture.optionCapture(SCOPE, MASTER, CALL)).isEmpty();
        capture.onAccepted(call);
        var accepted = capture.optionCapture(SCOPE, MASTER, CALL).orElseThrow();
        assertThat(feed.optionQuote(SCOPE, MASTER, CALL, accepted)).isPresent();
        assertThat(capture.selectOption(SCOPE, MASTER, CALL)).isTrue();
        assertThat(capture.optionCapture(OTHER_SESSION, MASTER, CALL)).isEmpty();

        assertThat(capture.selectOption(SCOPE, MASTER, PUT)).isTrue();
        assertThat(feed.optionQuote(SCOPE, MASTER, CALL, accepted)).isEmpty();
        assertThat(capture.optionCapture(SCOPE, MASTER, PUT)).isEmpty();
        capture.onAccepted(quote(PUT, clock.now));
        var put = capture.optionCapture(SCOPE, MASTER, PUT).orElseThrow();
        optionSubscription.revoke();
        assertThat(feed.optionQuote(SCOPE, MASTER, PUT, put)).isEmpty();
    }

    @Test
    void expiredOptionAndIndexWindowsStayHeldAndRetainedBucketsAreBounded() {
        capture.bind(SCOPE, MASTER, 7);
        feedBars(0, 25, OPEN, indexSubscription, continuity);
        Instant end = OPEN.plusSeconds(7_500);
        publishIndex(end, OPEN, indexSubscription, continuity);
        var bars = capture.indexCapture(SCOPE, MASTER).orElseThrow().bars();
        assertThat(bars.keySet()).containsExactlyInAnyOrder(OPEN, OPEN.plusSeconds(300), OPEN.plusSeconds(600),
                end.minusSeconds(300), end);

        capture.selectOption(SCOPE, MASTER, CALL);
        capture.onAccepted(quote(CALL, clock.now));
        var issued = capture.optionCapture(SCOPE, MASTER, CALL).orElseThrow();
        clock.now = clock.now.plusSeconds(6);
        assertThat(capture.optionCapture(SCOPE, MASTER, CALL)).isEmpty();
        assertThat(feed.optionQuote(SCOPE, MASTER, CALL, issued)).isEmpty();
        clock.now = clock.now.plusSeconds(65);
        assertThat(capture.indexCapture(SCOPE, MASTER)).isEmpty();
    }

    private void feedBars(int first, int end, Instant from, PublicationPermit subscription, PublicationPermit health) {
        for (int i = first; i < end; i++) {
            var start = OPEN.plusSeconds(300L * i);
            for (int j = 0; j < 5; j++) publishIndex(start.plusSeconds(20 + 60L * j), from, subscription, health);
        }
    }

    private void publishIndex(Instant observed, Instant from, PublicationPermit subscription, PublicationPermit health) {
        clock.now = observed.plusSeconds(1);
        capture.onAccepted(observation(indexTick(observed), StreamMode.FULL, 1, 7, from, subscription, health));
    }

    private Tick indexTick(Instant observed) {
        var price = BigDecimal.valueOf(observed.isBefore(OPEN.plusSeconds(900)) ? 25000 : 25007);
        return new Tick(INDEX.id(), price, clock.now, Optional.of(observed), Optional.empty(), Optional.empty());
    }

    private Observation quote(Instrument contract, Instant at) {
        var depth = new Tick.Depth(List.of(new Tick.Level(new BigDecimal("99"), 65, 1)),
                List.of(new Tick.Level(new BigDecimal("100"), 65, 1)));
        var tick = new Tick(contract.id(), new BigDecimal("100"), at, Optional.of(at), Optional.empty(), Optional.of(depth));
        return observation(tick, StreamMode.FULL, 1, 7, OPEN, optionSubscription, continuity);
    }

    private Observation observation(Tick tick, StreamMode mode, long version, long session, Instant from,
                                    PublicationPermit subscription, PublicationPermit health) {
        return new Observation(tick, mode, version, session, from, subscription, health, sourceCurrent::get);
    }

    private static Instrument contract(long token, String suffix, InstrumentType type) {
        return Instrument.create(new BrokerInstrumentId("ZERODHA", Long.toString(token)),
                "NIFTY26D3025000" + suffix, "NFO", "OPTIONS", type, Optional.of(DAY.plusDays(2)),
                Optional.of(BigDecimal.valueOf(25000)), new BigDecimal("0.05"), 65);
    }

    private static InstrumentSnapshot master(long version) {
        return InstrumentSnapshot.validated(List.of(INDEX, CALL, PUT), version, OPEN.minusSeconds(10));
    }

    private static final class MovingClock extends Clock {
        private Instant now = OPEN.minusSeconds(5);
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return Clock.fixed(now, zone); }
        @Override public Instant instant() { return now; }
    }
}
