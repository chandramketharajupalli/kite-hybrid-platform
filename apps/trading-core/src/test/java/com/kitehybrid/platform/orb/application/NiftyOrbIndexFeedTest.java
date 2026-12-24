package com.kitehybrid.platform.orb.application;

import com.kitehybrid.platform.marketdata.domain.Tick;
import com.kitehybrid.platform.shared.domain.Identifiers.InstrumentId;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class NiftyOrbIndexFeedTest {
    private static final InstrumentId NIFTY = new InstrumentId(UUID.fromString("072eb8c6-e4ab-4663-8d55-c5232e5a9896"));
    private static final InstrumentId OTHER = new InstrumentId(UUID.fromString("24556a15-2751-4bcb-a896-320a0905b88a"));
    private static final Instant START = Instant.parse("2026-12-28T03:45:00Z");
    private static final Instant END = START.plusSeconds(300);
    private static final Instant NOW = END.plusSeconds(1);
    private static final NiftyOrbIndexFeed.Coverage HEALTHY =
            new NiftyOrbIndexFeed.Coverage(NIFTY, START, END, true);

    @Test
    void derivesCompletedBarFromObservedLastPricesInsteadOfSessionOhlc() {
        var bar = feed(NOW).completedBar(START, observations(), HEALTHY).orElseThrow();

        assertThat(bar.instrumentId()).isEqualTo(NIFTY);
        assertThat(bar.start()).isEqualTo(START);
        assertThat(bar.end()).isEqualTo(END);
        assertThat(bar.high()).isEqualByComparingTo("25908");
        assertThat(bar.low()).isEqualByComparingTo("25897");
        assertThat(bar.close()).isEqualByComparingTo("25906");
        assertThat(bar.complete()).isTrue();
    }

    @Test
    void rejectsMissingUnhealthyPartialWrongScopeAndFutureCoverage() {
        var ticks = observations();
        var feed = feed(NOW);

        assertThat(feed.completedBar(START, ticks, null)).isEmpty();
        for (var coverage : List.of(
                new NiftyOrbIndexFeed.Coverage(NIFTY, START, END, false),
                new NiftyOrbIndexFeed.Coverage(NIFTY, START.plusSeconds(1), END, true),
                new NiftyOrbIndexFeed.Coverage(NIFTY, START, END.minusSeconds(1), true),
                new NiftyOrbIndexFeed.Coverage(OTHER, START, END, true),
                new NiftyOrbIndexFeed.Coverage(NIFTY, START, NOW.plusSeconds(1), true))) {
            assertThat(feed.completedBar(START, ticks, coverage)).isEmpty();
        }
        assertThat(feed(END.minusSeconds(1)).completedBar(START, ticks, HEALTHY)).isEmpty();
        assertThat(feed.completedBar(START.plusSeconds(1), ticks, HEALTHY)).isEmpty();
    }

    @Test
    void rejectsObservationGapsAtEitherEdgeAndInsideTheBar() {
        var ticks = observations();
        var feed = feed(NOW);

        assertThat(feed.completedBar(START, ticks.subList(1, ticks.size()), HEALTHY)).isEmpty();
        assertThat(feed.completedBar(START, ticks.subList(0, ticks.size() - 1), HEALTHY)).isEmpty();
        var gapped = new ArrayList<>(ticks);
        gapped.remove(2);
        assertThat(feed.completedBar(START, gapped, HEALTHY)).isEmpty();
        assertThat(feed.completedBar(START, List.of(), HEALTHY)).isEmpty();
    }

    @Test
    void rejectsWrongIndexAndAbsentDelayedReorderedOrOutOfWindowObservations() {
        var feed = feed(NOW);
        for (var invalid : List.of(
                tick(OTHER, 125, 126, "25897"),
                new Tick(NIFTY, new BigDecimal("25897"), START.plusSeconds(126)),
                tick(NIFTY, 125, 136, "25897"),
                tick(NIFTY, 125, 124, "25897"),
                tick(NIFTY, 74, 76, "25897"),
                tick(NIFTY, 300, 300, "25897"),
                tick(NIFTY, 125, 126, "0"))) {
            var ticks = new ArrayList<>(observations());
            ticks.set(2, invalid);
            assertThat(feed.completedBar(START, ticks, HEALTHY)).isEmpty();
        }
    }

    private static NiftyOrbIndexFeed feed(Instant now) {
        return new NiftyOrbIndexFeed(NIFTY, Clock.fixed(now, ZoneOffset.UTC),
                Duration.ofSeconds(5), Duration.ofSeconds(60));
    }

    private static List<Tick> observations() {
        return List.of(tick(NIFTY, 25, 26, "25900"), tick(NIFTY, 75, 76, "25908"),
                tick(NIFTY, 125, 126, "25897"), tick(NIFTY, 175, 176, "25903"),
                tick(NIFTY, 225, 226, "25904"), tick(NIFTY, 275, 276, "25906"));
    }

    private static Tick tick(InstrumentId id, long observedSeconds, long receivedSeconds, String price) {
        var sessionOhlc = new Tick.Ohlc(new BigDecimal("25000"), new BigDecimal("27000"),
                new BigDecimal("24000"), new BigDecimal("25500"));
        var quote = new Tick.Quote(java.util.OptionalLong.empty(), java.util.OptionalLong.empty(), sessionOhlc);
        return new Tick(id, new BigDecimal(price), START.plusSeconds(receivedSeconds),
                Optional.of(START.plusSeconds(observedSeconds)), Optional.of(quote), Optional.empty());
    }
}
