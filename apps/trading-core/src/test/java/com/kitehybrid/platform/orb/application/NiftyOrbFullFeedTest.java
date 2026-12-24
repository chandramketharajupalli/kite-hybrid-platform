package com.kitehybrid.platform.orb.application;

import com.kitehybrid.platform.instrument.domain.BrokerInstrumentId;
import com.kitehybrid.platform.instrument.domain.Instrument;
import com.kitehybrid.platform.instrument.domain.InstrumentSnapshot;
import com.kitehybrid.platform.instrument.domain.InstrumentType;
import com.kitehybrid.platform.marketdata.domain.StreamMode;
import com.kitehybrid.platform.marketdata.domain.Tick;
import com.kitehybrid.platform.orb.domain.NiftyOrbEntryRisk.Scope;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

class NiftyOrbFullFeedTest {
    private static final LocalDate DAY = LocalDate.of(2026, 12, 28);
    private static final Instant OPEN = Instant.parse("2026-12-28T03:45:00Z");
    private static final Instant SIGNAL_END = OPEN.plus(Duration.ofMinutes(20));
    private static final Instant NOW = SIGNAL_END.plusSeconds(1);
    private static final Scope SCOPE = new Scope("paper", new UUID(0, 1), DAY);
    private static final Scope OTHER_SCOPE = new Scope("paper", new UUID(0, 2), DAY);
    private static final Instrument INDEX = Instrument.create(new BrokerInstrumentId("ZERODHA", "256265"),
            "NIFTY 50", "NSE", "INDICES", InstrumentType.INDEX, Optional.empty(), Optional.empty(), BigDecimal.ZERO, 0);
    private static final Instrument CALL = Instrument.create(new BrokerInstrumentId("ZERODHA", "301"),
            "NIFTY26D3025000CE", "NFO", "OPTIONS", InstrumentType.CALL_OPTION,
            Optional.of(DAY.plusDays(2)), Optional.of(BigDecimal.valueOf(25000)), new BigDecimal("0.05"), 65);
    private static final InstrumentSnapshot MASTER = InstrumentSnapshot.validated(List.of(INDEX, CALL), 1, OPEN.minusSeconds(10));

    @Test
    void assemblesOpeningRangeAndLatestSignalFromOneScopedFullCapture() {
        var capture = indexCapture(SCOPE, 1, StreamMode.FULL, coverage(OPEN, SIGNAL_END, true), bars());
        var actual = feed(NOW).entryBars(SCOPE, MASTER, capture).orElseThrow();
        assertThat(actual.opening()).extracting(bar -> bar.start()).containsExactly(
                OPEN, OPEN.plusSeconds(300), OPEN.plusSeconds(600));
        assertThat(actual.signal().end()).isEqualTo(SIGNAL_END);
        assertThat(actual.signal().close()).isEqualByComparingTo("25007");
        assertThat(feed(NOW).current(SCOPE, MASTER, capture)).isTrue();
    }

    @Test
    void rejectsDisconnectedPartialWrongScopeAndOtherModeCaptures() {
        var healthy = coverage(OPEN, SIGNAL_END, true);
        for (var capture : List.of(
                indexCapture(OTHER_SCOPE, 1, StreamMode.FULL, healthy, bars()),
                indexCapture(SCOPE, 2, StreamMode.FULL, healthy, bars()),
                indexCapture(SCOPE, 1, StreamMode.QUOTE, healthy, bars()),
                indexCapture(SCOPE, 1, StreamMode.FULL, coverage(OPEN, SIGNAL_END, false), bars()),
                indexCapture(SCOPE, 1, StreamMode.FULL, coverage(OPEN.plusSeconds(1), SIGNAL_END, true), bars()),
                indexCapture(SCOPE, 1, StreamMode.FULL, coverage(OPEN, SIGNAL_END.minusSeconds(1), true), bars()),
                indexCapture(SCOPE, 1, StreamMode.FULL, coverage(OPEN, NOW.plusSeconds(1), true), bars()))) {
            assertThat(feed(NOW).entryBars(SCOPE, MASTER, capture)).isEmpty();
        }
        assertThat(feed(NOW).entryBars(SCOPE, MASTER, null)).isEmpty();
    }

    @Test
    void openingGapsOrAReconnectedSubscriptionBlockEntryWhileFreshLatestBarCanSupportExit() {
        var missingOpening = new HashMap<>(bars());
        missingOpening.remove(OPEN.plusSeconds(300));
        var wholeSession = indexCapture(SCOPE, 1, StreamMode.FULL, coverage(OPEN, SIGNAL_END, true), missingOpening);
        assertThat(feed(NOW).entryBars(SCOPE, MASTER, wholeSession)).isEmpty();
        Instant signalStart = SIGNAL_END.minusSeconds(300);
        var resumed = indexCapture(SCOPE, 1, StreamMode.FULL, coverage(signalStart, SIGNAL_END, true),
                Map.of(signalStart, bars().get(signalStart)));
        assertThat(feed(NOW).entryBars(SCOPE, MASTER, resumed)).isEmpty();
        assertThat(feed(NOW).latestBar(SCOPE, MASTER, resumed)).isPresent();
    }

    @Test
    void aRecentCaptureCannotMakeOldCompletedBarsCurrent() {
        Instant later = NOW.plusSeconds(10);
        var stale = new NiftyOrbFullFeed.IndexCapture(SCOPE, 1, StreamMode.FULL, later,
                coverage(OPEN, later, true), bars());
        assertThat(feed(later).current(SCOPE, MASTER, stale)).isFalse();
        assertThat(feed(later).entryBars(SCOPE, MASTER, stale)).isEmpty();
    }

    @Test
    void optionQuoteRequiresExactFreshFullModeDepth() {
        var bid = new Tick.Level(new BigDecimal("99"), 65, 1);
        var ask = new Tick.Level(new BigDecimal("100"), 65, 1);
        var depth = new Tick.Depth(List.of(bid), List.of(ask));
        var tick = quote(NOW, SIGNAL_END, depth);
        assertThat(feed(NOW).optionQuote(SCOPE, MASTER, CALL, optionCapture(SCOPE, 1, StreamMode.FULL, tick)))
                .contains(tick);

        for (var capture : List.of(
                optionCapture(OTHER_SCOPE, 1, StreamMode.FULL, tick),
                optionCapture(SCOPE, 2, StreamMode.FULL, tick),
                optionCapture(SCOPE, 1, StreamMode.LTP, tick),
                optionCapture(SCOPE, 1, StreamMode.FULL, quote(NOW, NOW.minusSeconds(6), depth)),
                optionCapture(SCOPE, 1, StreamMode.FULL, quote(NOW, NOW.plusSeconds(1), depth)),
                optionCapture(SCOPE, 1, StreamMode.FULL, quote(NOW, NOW, new Tick.Depth(List.of(), List.of(ask)))),
                optionCapture(SCOPE, 1, StreamMode.FULL, new Tick(CALL.id(), BigDecimal.ONE, NOW)))) {
            assertThat(feed(NOW).optionQuote(SCOPE, MASTER, CALL, capture)).isEmpty();
        }
    }

    private static NiftyOrbFullFeed feed(Instant now) {
        return new NiftyOrbFullFeed(Clock.fixed(now, ZoneOffset.UTC), Duration.ofSeconds(2),
                Duration.ofSeconds(65), Duration.ofSeconds(5), Duration.ofSeconds(5));
    }

    private static NiftyOrbFullFeed.IndexCapture indexCapture(Scope scope, long version, StreamMode mode,
                                                              NiftyOrbIndexFeed.Coverage coverage,
                                                              Map<Instant, List<Tick>> bars) {
        return new NiftyOrbFullFeed.IndexCapture(scope, version, mode, NOW, coverage, bars);
    }

    private static NiftyOrbFullFeed.OptionCapture optionCapture(Scope scope, long version, StreamMode mode, Tick tick) {
        return new NiftyOrbFullFeed.OptionCapture(scope, version, mode, tick);
    }

    private static NiftyOrbIndexFeed.Coverage coverage(Instant from, Instant through, boolean healthy) {
        return new NiftyOrbIndexFeed.Coverage(INDEX.id(), from, through, healthy);
    }

    private static Tick quote(Instant received, Instant exchangeTime, Tick.Depth depth) {
        return new Tick(CALL.id(), BigDecimal.valueOf(100), received, Optional.of(exchangeTime),
                Optional.empty(), Optional.of(depth));
    }

    private static Map<Instant, List<Tick>> bars() {
        var observations = new HashMap<Instant, List<Tick>>();
        for (int i = 0; i < 4; i++) {
            var start = OPEN.plusSeconds(300L * i);
            var price = BigDecimal.valueOf(i < 3 ? 25000 : 25007);
            observations.put(start, IntStream.range(0, 5).mapToObj(offset -> {
                Instant at = start.plusSeconds(60L * offset + 20);
                return new Tick(INDEX.id(), price, at.plusSeconds(1), Optional.of(at), Optional.empty(), Optional.empty());
            }).toList());
        }
        return observations;
    }
}
