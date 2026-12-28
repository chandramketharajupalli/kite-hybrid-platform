package com.kitehybrid.platform.orb.application;

import com.kitehybrid.platform.instrument.domain.ExchangeSymbol;
import com.kitehybrid.platform.instrument.domain.Instrument;
import com.kitehybrid.platform.instrument.domain.InstrumentSnapshot;
import com.kitehybrid.platform.instrument.domain.InstrumentType;
import com.kitehybrid.platform.marketdata.application.AcceptedMarketDataObserver;
import com.kitehybrid.platform.marketdata.application.PublicationPermit;
import com.kitehybrid.platform.marketdata.domain.StreamMode;
import com.kitehybrid.platform.marketdata.domain.Tick;
import com.kitehybrid.platform.orb.application.NiftyOrbFullFeed.IndexCapture;
import com.kitehybrid.platform.orb.application.NiftyOrbFullFeed.OptionCapture;
import com.kitehybrid.platform.orb.domain.NiftyOrbContractSelector;
import com.kitehybrid.platform.orb.domain.NiftyOrbEntryRisk.Scope;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

import static com.kitehybrid.platform.orb.domain.NiftyOrbStrategy.OPEN;
import static com.kitehybrid.platform.orb.domain.NiftyOrbStrategy.RANGE_END;
import static com.kitehybrid.platform.orb.domain.NiftyOrbStrategy.at;
import static com.kitehybrid.platform.orb.domain.NiftyOrbStrategy.date;

/** Retains one PAPER scope's bounded index bars and one explicitly selected contract's FULL quote. */
public final class NiftyOrbMarketCapture implements AcceptedMarketDataObserver {
    private static final ExchangeSymbol NIFTY = new ExchangeSymbol("NSE", "NIFTY 50");
    private static final long BAR_SECONDS = Duration.ofMinutes(5).toSeconds();
    private static final int MAX_TICKS_PER_BAR = 4_096;

    private final Clock clock;
    private final Duration maximumIndexGap;
    private final Duration maximumQuoteAge;
    private final Map<Instant, List<Tick>> indexBars = new HashMap<>();
    private Binding binding;
    private Observation indexLast;
    private Instant indexFrom;
    private PublicationPermit indexSegment = new PublicationPermit();
    private Instrument option;
    private Instant optionSelectedAt;
    private Observation optionLast;
    private PublicationPermit optionSelection = new PublicationPermit();

    public NiftyOrbMarketCapture(Clock clock, Duration maximumIndexGap, Duration maximumQuoteAge) {
        this.clock = Objects.requireNonNull(clock);
        this.maximumIndexGap = withinBar(maximumIndexGap);
        this.maximumQuoteAge = withinBar(maximumQuoteAge);
    }

    /** Bind before the opening range to the Java-reviewed scope and source session generation. */
    public synchronized boolean bind(Scope scope, InstrumentSnapshot master, long sourceSessionGeneration) {
        Instant now = clock.instant();
        if (matches(scope, master, now) && binding.sourceGeneration() == sourceSessionGeneration) return true;
        binding = null;
        clearIndex();
        clearOption();
        if (scope == null || scope.accountId() == null || scope.accountId().isBlank() || scope.sessionId() == null
                || !date(now).equals(scope.tradingDay()) || master == null || master.version() <= 0
                || master.refreshedAt().isAfter(now) || !date(master.refreshedAt()).equals(scope.tradingDay())
                || sourceSessionGeneration <= 0) return false;
        Instrument index = master.byExchangeAndSymbol().get(NIFTY);
        if (index == null || index.type() != InstrumentType.INDEX || !"ZERODHA".equals(index.brokerId().broker())) {
            return false;
        }
        binding = new Binding(scope, master, sourceSessionGeneration, index, now,
                at(scope.tradingDay(), OPEN), at(scope.tradingDay(), RANGE_END));
        return true;
    }

    /** Select only the contract whose accepted FULL quote is needed for this scope. */
    public synchronized boolean selectOption(Scope scope, InstrumentSnapshot master, Instrument contract) {
        Instant now = clock.instant();
        if (!matches(scope, master, now)) return false;
        if (option != null && option.equals(contract)) return true;
        clearOption();
        if (!NiftyOrbContractSelector.isNiftyOption(contract) || !contract.equals(master.byId().get(contract.id()))) {
            return false;
        }
        option = contract;
        optionSelectedAt = now;
        return true;
    }

    @Override
    public synchronized void onAccepted(Observation observation) {
        if (binding == null || !observation.current()) return;
        Tick tick = observation.tick();
        boolean indexTick = binding.index().id().equals(tick.instrumentId());
        boolean optionTick = option != null && option.id().equals(tick.instrumentId());
        if (!indexTick && !optionTick) return;

        Instant now = clock.instant();
        Instant observed = tick.exchangeTimestamp().orElse(null);
        if (observation.mode() != StreamMode.FULL || observation.masterVersion() != binding.master().version()
                || observation.sessionGeneration() != binding.sourceGeneration() || observed == null
                || !date(now).equals(binding.scope().tradingDay()) || tick.lastPrice().signum() <= 0
                || observed.isAfter(tick.receivedAt()) || tick.receivedAt().isAfter(now)
                || observation.continuousSince().isAfter(observed)) {
            if (indexTick) invalidateIndexAt(now);
            else clearQuote();
            return;
        }
        if (indexTick) retainIndex(observation, observed);
        else retainOption(observation, observed, now);
    }

    public synchronized Optional<IndexCapture> indexCapture(Scope scope, InstrumentSnapshot master) {
        Instant now = clock.instant();
        if (!matches(scope, master, now) || indexLast == null || !indexLast.current()) return Optional.empty();
        Instant through = indexLast.tick().exchangeTimestamp().orElseThrow();
        if (!fresh(through, now, maximumIndexGap)) return Optional.empty();
        var segment = indexSegment;
        var last = indexLast;
        var coverage = new NiftyOrbIndexFeed.Coverage(binding.index().id(), indexFrom, through, true);
        return Optional.of(new IndexCapture(scope, master.version(), StreamMode.FULL, now, coverage, indexBars,
                () -> segment.valid() && last.current()));
    }

    public synchronized Optional<OptionCapture> optionCapture(Scope scope, InstrumentSnapshot master,
                                                               Instrument contract) {
        Instant now = clock.instant();
        if (!matches(scope, master, now) || option == null || !option.equals(contract)
                || optionLast == null || !optionLast.current()
                || !fresh(optionLast.tick().exchangeTimestamp().orElseThrow(), now, maximumQuoteAge)) {
            return Optional.empty();
        }
        var selected = optionSelection;
        var last = optionLast;
        return Optional.of(new OptionCapture(scope, master.version(), StreamMode.FULL, last.tick(),
                () -> selected.valid() && last.current()));
    }

    private void retainIndex(Observation observation, Instant observed) {
        if (observed.isBefore(binding.open()) || observed.isBefore(binding.boundAt())) return;
        if (indexLast != null) {
            Instant previous = indexLast.tick().exchangeTimestamp().orElseThrow();
            if (observed.isBefore(previous) || observation.tick().receivedAt().isBefore(indexLast.tick().receivedAt())) {
                invalidateIndexAt(previous);
                return;
            }
            boolean sameStream = sameStream(indexLast, observation);
            if (!sameStream || !fresh(previous, observed, maximumIndexGap)) {
                clearIndex();
                if (sameStream) indexFrom = observed;
            }
        }
        if (indexLast == null) {
            Instant sourceFrom = latest(binding.open(), latest(binding.boundAt(), observation.continuousSince()));
            indexFrom = indexFrom == null ? sourceFrom : latest(indexFrom, sourceFrom);
            if (observed.isBefore(indexFrom)) return;
            if (!fresh(indexFrom, observed, maximumIndexGap)) indexFrom = observed;
        }
        Instant bucket = Instant.ofEpochSecond(Math.floorDiv(observed.getEpochSecond(), BAR_SECONDS) * BAR_SECONDS);
        Instant previousBucket = bucket.minusSeconds(BAR_SECONDS);
        indexBars.keySet().removeIf(start -> !start.isBefore(binding.rangeEnd()) && start.isBefore(previousBucket));
        var ticks = indexBars.computeIfAbsent(bucket, ignored -> new ArrayList<>());
        if (ticks.size() >= MAX_TICKS_PER_BAR) {
            invalidateIndexAt(observed);
            return;
        }
        ticks.add(observation.tick());
        indexLast = observation;
    }

    private void retainOption(Observation observation, Instant observed, Instant now) {
        Tick tick = observation.tick();
        if (tick.receivedAt().isBefore(optionSelectedAt) || !fresh(observed, now, maximumQuoteAge)
                || tick.depth().filter(depth -> !depth.bids().isEmpty() && !depth.asks().isEmpty()).isEmpty()) {
            clearQuote();
            return;
        }
        if (optionLast != null) {
            Tick previous = optionLast.tick();
            if (observed.isBefore(previous.exchangeTimestamp().orElseThrow())
                    || tick.receivedAt().isBefore(previous.receivedAt())) {
                clearQuote();
                return;
            }
            if (!sameStream(optionLast, observation)) clearQuote();
        }
        optionLast = observation;
    }

    private boolean matches(Scope scope, InstrumentSnapshot master, Instant now) {
        return binding != null && binding.scope().equals(scope) && binding.master() == master
                && date(now).equals(scope.tradingDay());
    }

    private void clearIndex() {
        indexSegment.revoke();
        indexSegment = new PublicationPermit();
        indexLast = null;
        indexFrom = null;
        indexBars.clear();
    }

    private void invalidateIndexAt(Instant after) {
        clearIndex();
        indexFrom = after;
    }

    private void clearQuote() {
        optionSelection.revoke();
        optionSelection = new PublicationPermit();
        optionLast = null;
    }

    private void clearOption() {
        clearQuote();
        option = null;
        optionSelectedAt = null;
    }

    private static boolean sameStream(Observation left, Observation right) {
        return left.subscription() == right.subscription() && left.continuity() == right.continuity()
                && left.continuousSince().equals(right.continuousSince());
    }

    private static Instant latest(Instant left, Instant right) {
        return left.isAfter(right) ? left : right;
    }

    private static boolean fresh(Instant earlier, Instant now, Duration maximum) {
        return !earlier.isAfter(now) && Duration.between(earlier, now).compareTo(maximum) <= 0;
    }

    private static Duration withinBar(Duration bound) {
        Objects.requireNonNull(bound);
        if (bound.isNegative() || bound.isZero() || bound.compareTo(Duration.ofSeconds(BAR_SECONDS)) >= 0) {
            throw new IllegalArgumentException("Capture duration must be positive and shorter than one bar");
        }
        return bound;
    }

    private record Binding(Scope scope, InstrumentSnapshot master, long sourceGeneration, Instrument index,
                           Instant boundAt, Instant open, Instant rangeEnd) {}
}
