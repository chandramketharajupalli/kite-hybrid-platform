package com.kitehybrid.platform.operator.application;

import com.kitehybrid.platform.operator.application.IntradayProtectiveExitService.PositionKey;
import com.kitehybrid.platform.operator.application.IntradayProtectiveExitService.Reduction;
import com.kitehybrid.platform.shared.domain.BrokerCorrelationId;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;

/** Durable position claim and its correlated, cumulative exit fills. */
public interface ProtectiveExitStore {
    enum Reconciliation { IGNORED, REPLAY, APPLIED }

    record Fill(String tradeId, long quantity, BigDecimal price, Instant filledAt) {
        public Fill {
            if (Objects.requireNonNull(tradeId).isBlank() || quantity < 1
                    || Objects.requireNonNull(price).signum() <= 0) {
                throw new IllegalArgumentException("Invalid protective exit fill");
            }
            price = price.stripTrailingZeros();
            filledAt = Objects.requireNonNull(filledAt).truncatedTo(ChronoUnit.MICROS);
        }
    }

    record ConfirmedFills(String brokerOrderId, Instant exchangeUpdatedAt, List<Fill> fills) {
        public ConfirmedFills {
            if (Objects.requireNonNull(brokerOrderId).isBlank()) {
                throw new IllegalArgumentException("Invalid protective exit order identity");
            }
            exchangeUpdatedAt = Objects.requireNonNull(exchangeUpdatedAt).truncatedTo(ChronoUnit.MICROS);
            fills = fills.stream().sorted(Comparator.comparing(Fill::tradeId)).toList();
            if (fills.isEmpty() || fills.stream().map(Fill::tradeId).distinct().count() != fills.size()) {
                throw new IllegalArgumentException("Unique protective exit fills required");
            }
        }
    }

    record Attempt(Reduction reduction, BrokerCorrelationId correlation, Instant startedAt,
                   Optional<ConfirmedFills> confirmed) {
        public Attempt {
            Objects.requireNonNull(reduction);
            Objects.requireNonNull(correlation);
            startedAt = Objects.requireNonNull(startedAt).truncatedTo(ChronoUnit.MICROS);
            Objects.requireNonNull(confirmed);
        }
    }

    boolean isClaimed(PositionKey position);

    /** Atomically commit the first claim for the position and retain it upon denial or ambiguity. */
    boolean tryClaim(Reduction reduction);

    /** Commit exactly one dispatch intent with the immutable claim and unique correlation before sending. */
    boolean beginDispatch(Reduction reduction, BrokerCorrelationId correlation, Instant startedAt);

    /** Inspect the locked dispatch intent and commit the broker binding and added fills together. */
    Reconciliation reconcile(PositionKey position, Function<Attempt, Optional<ConfirmedFills>> inspect);
}
