package com.kitehybrid.platform.orb.application;

import com.kitehybrid.platform.marketdata.domain.Tick;
import com.kitehybrid.platform.orb.domain.NiftyOrbStrategy;
import com.kitehybrid.platform.shared.domain.Identifiers.InstrumentId;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Assembles one completed bar from scoped index observations and continuous feed evidence. */
public final class NiftyOrbIndexFeed {
    private static final Duration BAR_DURATION = Duration.ofMinutes(5);

    /** The feed owner attests that the subscription stayed healthy with no observed loss. */
    public record Coverage(InstrumentId instrumentId, Instant fromInclusive, Instant observedThrough,
                           boolean continuouslyHealthy) {
        public Coverage {
            Objects.requireNonNull(instrumentId);
            Objects.requireNonNull(fromInclusive);
            Objects.requireNonNull(observedThrough);
        }
    }

    private final InstrumentId indexId;
    private final Clock clock;
    private final Duration maximumObservationLag;
    private final Duration maximumObservationGap;

    public NiftyOrbIndexFeed(InstrumentId indexId, Clock clock, Duration maximumObservationLag,
                             Duration maximumObservationGap) {
        this.indexId = Objects.requireNonNull(indexId);
        this.clock = Objects.requireNonNull(clock);
        this.maximumObservationLag = requireBound(maximumObservationLag);
        this.maximumObservationGap = requireBound(maximumObservationGap);
    }

    /** Ticks must cover the exact half-open interval, in arrival order, from the covered subscription. */
    public Optional<NiftyOrbStrategy.Bar> completedBar(Instant start, List<Tick> ticks, Coverage coverage) {
        Objects.requireNonNull(start);
        Instant now = clock.instant();
        Instant end = start.plus(BAR_DURATION);
        if (start.getNano() != 0 || start.getEpochSecond() % BAR_DURATION.toSeconds() != 0
                || end.isAfter(now) || !covered(start, end, now, coverage)
                || ticks == null || ticks.isEmpty()) {
            return Optional.empty();
        }

        Instant previousObservation = start;
        Instant previousReceipt = start;
        BigDecimal high = null;
        BigDecimal low = null;
        BigDecimal close = null;
        for (Tick tick : ticks) {
            if (tick == null || !indexId.equals(tick.instrumentId()) || tick.lastPrice().signum() <= 0) {
                return Optional.empty();
            }
            Instant observedAt = tick.exchangeTimestamp().orElse(null);
            Instant receivedAt = tick.receivedAt();
            if (observedAt == null || observedAt.isBefore(previousObservation) || !observedAt.isBefore(end)
                    || receivedAt.isBefore(previousReceipt) || receivedAt.isBefore(observedAt)
                    || receivedAt.isAfter(coverage.observedThrough())
                    || exceeds(previousObservation, observedAt, maximumObservationGap)
                    || exceeds(observedAt, receivedAt, maximumObservationLag)) {
                return Optional.empty();
            }
            BigDecimal price = tick.lastPrice();
            high = high == null ? price : high.max(price);
            low = low == null ? price : low.min(price);
            close = price;
            previousObservation = observedAt;
            previousReceipt = receivedAt;
        }
        if (exceeds(previousObservation, end, maximumObservationGap)) {
            return Optional.empty();
        }
        return Optional.of(new NiftyOrbStrategy.Bar(indexId, start, end, high, low, close, true));
    }

    private boolean covered(Instant start, Instant end, Instant now, Coverage coverage) {
        return coverage != null && coverage.continuouslyHealthy() && indexId.equals(coverage.instrumentId())
                && !coverage.fromInclusive().isAfter(start) && !coverage.observedThrough().isBefore(end)
                && !coverage.observedThrough().isAfter(now);
    }

    private static boolean exceeds(Instant from, Instant through, Duration maximum) {
        return Duration.between(from, through).compareTo(maximum) > 0;
    }

    private static Duration requireBound(Duration maximum) {
        Objects.requireNonNull(maximum);
        if (maximum.isZero() || maximum.isNegative() || maximum.compareTo(BAR_DURATION) >= 0) {
            throw new IllegalArgumentException("Observation bound must be shorter than the bar and positive");
        }
        return maximum;
    }
}
