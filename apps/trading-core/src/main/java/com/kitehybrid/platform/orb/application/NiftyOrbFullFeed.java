package com.kitehybrid.platform.orb.application;

import com.kitehybrid.platform.instrument.domain.ExchangeSymbol;
import com.kitehybrid.platform.instrument.domain.Instrument;
import com.kitehybrid.platform.instrument.domain.InstrumentSnapshot;
import com.kitehybrid.platform.instrument.domain.InstrumentType;
import com.kitehybrid.platform.marketdata.domain.StreamMode;
import com.kitehybrid.platform.marketdata.domain.Tick;
import com.kitehybrid.platform.orb.domain.NiftyOrbContractSelector;
import com.kitehybrid.platform.orb.domain.NiftyOrbEntryRisk.Scope;
import com.kitehybrid.platform.orb.domain.NiftyOrbStrategy.Bar;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.stream.Collectors;

import static com.kitehybrid.platform.orb.domain.NiftyOrbStrategy.OPEN;
import static com.kitehybrid.platform.orb.domain.NiftyOrbStrategy.RANGE_END;
import static com.kitehybrid.platform.orb.domain.NiftyOrbStrategy.at;
import static com.kitehybrid.platform.orb.domain.NiftyOrbStrategy.date;

/** Validates scoped FULL-mode evidence supplied to the PAPER workflow. */
public final class NiftyOrbFullFeed {
    private static final Duration BAR_LENGTH = Duration.ofMinutes(5);
    private static final ExchangeSymbol NIFTY = new ExchangeSymbol("NSE", "NIFTY 50");

    /**
     * One continuous, healthy subscription on one reference generation.
     * The capture producer must invalidate coverage across a disconnect, mode change or observed loss.
     */
    public record IndexCapture(Scope scope, long masterVersion, StreamMode mode, Instant capturedAt,
                               NiftyOrbIndexFeed.Coverage coverage, Map<Instant, List<Tick>> bars,
                               BooleanSupplier sourceCurrent) {
        public IndexCapture {
            Objects.requireNonNull(sourceCurrent);
            bars = Map.copyOf(bars).entrySet().stream().collect(Collectors.toUnmodifiableMap(
                    Map.Entry::getKey, entry -> List.copyOf(entry.getValue())));
        }

        public IndexCapture(Scope scope, long masterVersion, StreamMode mode, Instant capturedAt,
                            NiftyOrbIndexFeed.Coverage coverage, Map<Instant, List<Tick>> bars) {
            this(scope, masterVersion, mode, capturedAt, coverage, bars, () -> true);
        }
    }

    public record OptionCapture(Scope scope, long masterVersion, StreamMode mode, Tick tick,
                                BooleanSupplier sourceCurrent) {
        public OptionCapture {
            Objects.requireNonNull(sourceCurrent);
        }

        public OptionCapture(Scope scope, long masterVersion, StreamMode mode, Tick tick) {
            this(scope, masterVersion, mode, tick, () -> true);
        }
    }

    public record EntryBars(List<Bar> opening, Bar signal) {
        public EntryBars {
            opening = List.copyOf(opening);
            Objects.requireNonNull(signal);
        }
    }

    private final Clock clock;
    private final Duration maximumObservationLag;
    private final Duration maximumObservationGap;
    private final Duration maximumCaptureAge;
    private final Duration maximumQuoteAge;

    public NiftyOrbFullFeed(Clock clock, Duration maximumObservationLag, Duration maximumObservationGap,
                            Duration maximumCaptureAge, Duration maximumQuoteAge) {
        this.clock = Objects.requireNonNull(clock);
        this.maximumObservationLag = withinBar(maximumObservationLag);
        this.maximumObservationGap = withinBar(maximumObservationGap);
        this.maximumCaptureAge = withinBar(maximumCaptureAge);
        this.maximumQuoteAge = withinBar(maximumQuoteAge);
    }

    public Optional<EntryBars> entryBars(Scope scope, InstrumentSnapshot master, IndexCapture capture) {
        Instant now = clock.instant();
        var index = coveredIndex(scope, master, capture, now);
        if (index.isEmpty()) return Optional.empty();
        Instant rangeEnd = at(scope.tradingDay(), RANGE_END);
        Instant signalStart = completedEnd(now).minus(BAR_LENGTH);
        if (signalStart.isBefore(rangeEnd)) return Optional.empty();

        var feed = indexFeed(index.orElseThrow());
        var opening = new ArrayList<Bar>();
        for (Instant start = at(scope.tradingDay(), OPEN); start.isBefore(rangeEnd); start = start.plus(BAR_LENGTH)) {
            var bar = completed(feed, capture, start);
            if (bar.isEmpty()) return Optional.empty();
            opening.add(bar.orElseThrow());
        }
        return completed(feed, capture, signalStart).map(signal -> new EntryBars(opening, signal));
    }

    public Optional<Bar> latestBar(Scope scope, InstrumentSnapshot master, IndexCapture capture) {
        Instant now = clock.instant();
        return coveredIndex(scope, master, capture, now).flatMap(
                index -> completed(indexFeed(index), capture, completedEnd(now).minus(BAR_LENGTH)));
    }

    public boolean current(Scope scope, InstrumentSnapshot master, IndexCapture capture) {
        return latestBar(scope, master, capture).isPresent();
    }

    public Optional<Tick> optionQuote(Scope scope, InstrumentSnapshot master, Instrument option, OptionCapture capture) {
        Instant now = clock.instant();
        if (capture == null || capture.mode() != StreamMode.FULL || !sourceCurrent(capture.sourceCurrent())
                || !validScope(scope, capture.scope(), master, capture.masterVersion(), now)
                || !NiftyOrbContractSelector.isNiftyOption(option) || !option.equals(master.byId().get(option.id()))) {
            return Optional.empty();
        }
        Tick tick = capture.tick();
        if (tick == null || !option.id().equals(tick.instrumentId()) || tick.lastPrice().signum() <= 0
                || !fresh(tick.receivedAt(), now, maximumQuoteAge)
                || tick.exchangeTimestamp().filter(observed -> !observed.isBefore(master.refreshedAt())
                        && !observed.isAfter(tick.receivedAt()) && fresh(observed, now, maximumQuoteAge)
                        && date(observed).equals(scope.tradingDay())).isEmpty()) return Optional.empty();
        return tick.depth().filter(depth -> !depth.bids().isEmpty() && !depth.asks().isEmpty()).map(depth -> tick);
    }

    private Optional<Instrument> coveredIndex(Scope scope, InstrumentSnapshot master, IndexCapture capture, Instant now) {
        if (capture == null || capture.mode() != StreamMode.FULL || !sourceCurrent(capture.sourceCurrent())
                || !validScope(scope, capture.scope(), master, capture.masterVersion(), now)) return Optional.empty();
        var index = master.byExchangeAndSymbol().get(NIFTY);
        var coverage = capture.coverage();
        Instant end = completedEnd(now);
        if (index == null || index.type() != InstrumentType.INDEX || !"ZERODHA".equals(index.brokerId().broker())
                || coverage == null || !coverage.continuouslyHealthy() || !index.id().equals(coverage.instrumentId())
                || !fresh(capture.capturedAt(), now, maximumCaptureAge) || !fresh(end, now, maximumCaptureAge)
                || !fresh(coverage.observedThrough(), now, maximumCaptureAge)
                || coverage.observedThrough().isBefore(end) || coverage.observedThrough().isAfter(capture.capturedAt())
                || coverage.fromInclusive().isBefore(master.refreshedAt())
                || end.minus(BAR_LENGTH).isBefore(at(scope.tradingDay(), OPEN))) return Optional.empty();
        return Optional.of(index);
    }

    private NiftyOrbIndexFeed indexFeed(Instrument index) {
        return new NiftyOrbIndexFeed(index.id(), clock, maximumObservationLag, maximumObservationGap);
    }

    private static Optional<Bar> completed(NiftyOrbIndexFeed feed, IndexCapture capture, Instant start) {
        return feed.completedBar(start, capture.bars().get(start), capture.coverage());
    }

    private static boolean validScope(Scope expected, Scope actual, InstrumentSnapshot master, long version, Instant now) {
        return expected != null && expected.equals(actual) && expected.accountId() != null
                && !expected.accountId().isBlank() && expected.sessionId() != null
                && date(now).equals(expected.tradingDay()) && master != null && version > 0
                && version == master.version() && date(master.refreshedAt()).equals(expected.tradingDay())
                && !master.refreshedAt().isAfter(now);
    }

    private static boolean sourceCurrent(BooleanSupplier source) {
        try {
            return source.getAsBoolean();
        } catch (RuntimeException unavailable) {
            return false;
        }
    }

    private static Instant completedEnd(Instant now) {
        long step = BAR_LENGTH.toSeconds();
        return Instant.ofEpochSecond(Math.floorDiv(now.getEpochSecond(), step) * step);
    }

    private static boolean fresh(Instant observed, Instant now, Duration maximumAge) {
        return observed != null && !observed.isAfter(now) && Duration.between(observed, now).compareTo(maximumAge) <= 0;
    }

    private static Duration withinBar(Duration duration) {
        Objects.requireNonNull(duration);
        if (duration.isZero() || duration.isNegative() || duration.compareTo(BAR_LENGTH) >= 0) {
            throw new IllegalArgumentException("ORB evidence bounds must be positive and shorter than five minutes");
        }
        return duration;
    }
}
