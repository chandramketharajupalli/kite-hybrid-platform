package com.kitehybrid.platform.marketdata.application;

import com.kitehybrid.platform.marketdata.domain.StreamMode;
import com.kitehybrid.platform.marketdata.domain.Tick;

import java.time.Instant;
import java.util.Objects;
import java.util.function.BooleanSupplier;

/** Passive local consumer of accepted ticks. An implementation must not block, perform I/O or trade. */
@FunctionalInterface
public interface AcceptedMarketDataObserver {
    void onAccepted(Observation observation);

    public record Observation(Tick tick, StreamMode mode, long masterVersion, long sessionGeneration,
                              Instant continuousSince, PublicationPermit subscription,
                              PublicationPermit continuity, BooleanSupplier scopeCurrent) {
        public Observation {
            Objects.requireNonNull(tick);
            Objects.requireNonNull(mode);
            Objects.requireNonNull(continuousSince);
            Objects.requireNonNull(subscription);
            Objects.requireNonNull(continuity);
            Objects.requireNonNull(scopeCurrent);
        }

        public boolean current() {
            return continuity.valid() && subscription.valid() && scopeCurrent.getAsBoolean();
        }
    }
}
