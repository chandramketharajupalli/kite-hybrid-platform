package com.kitehybrid.platform.operator.application;

import com.kitehybrid.platform.operator.application.IntradayProtectiveExitService.PositionKey;
import com.kitehybrid.platform.operator.application.IntradayProtectiveExitService.Reduction;
import com.kitehybrid.platform.order.domain.OrderRecord;
import com.kitehybrid.platform.order.domain.OrderState;
import com.kitehybrid.platform.order.domain.command.OrderProduct;
import com.kitehybrid.platform.order.domain.command.OrderSide;
import com.kitehybrid.platform.order.domain.command.OrderType;
import com.kitehybrid.platform.order.domain.command.OrderValidity;
import com.kitehybrid.platform.order.domain.command.OrderVariety;
import com.kitehybrid.platform.shared.domain.BrokerCorrelationId;
import com.kitehybrid.platform.shared.domain.Identifiers.OrderId;
import java.math.BigDecimal;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;

/** One committed checkpoint for the guarded exit order and its owned position. */
public interface GuardedProtectiveExitStore extends ProtectiveExitStore {
    static String orderKey(BrokerCorrelationId correlation) {
        return "protective-exit:" + correlation.value();
    }

    record Link(PositionKey position, OrderRecord entry, UUID sessionId, OrderId exitOrderId) {
        public Link {
            Objects.requireNonNull(position);
            Objects.requireNonNull(entry);
            Objects.requireNonNull(sessionId);
            Objects.requireNonNull(exitOrderId);
            if (entry.id().equals(exitOrderId) || !position.instrumentId().equals(entry.command().instrumentId())
                    || entry.command().side() != OrderSide.BUY || entry.command().product() != OrderProduct.INTRADAY
                    || (entry.state() != OrderState.FILLED && entry.state() != OrderState.CANCELLED)
                    || entry.brokerOrderId().isEmpty()) {
                throw new IllegalArgumentException("Protective exit link requires its settled BUY entry");
            }
        }
    }

    record Snapshot(Link link, Attempt attempt, OrderRecord exitOrder) {
        public Snapshot {
            Objects.requireNonNull(link);
            var reduction = Objects.requireNonNull(attempt).reduction();
            var terms = Objects.requireNonNull(exitOrder).command();
            var entry = link.entry();
            if (!reduction.position().equals(link.position()) || !reduction.entryOrderId().equals(entry.id())
                    || reduction.entryVersion() != entry.version() || !reduction.sessionId().equals(link.sessionId())
                    || reduction.quantity() > entry.command().quantity()
                    || (entry.state() == OrderState.FILLED && reduction.quantity() != entry.command().quantity())
                    || !exitOrder.id().equals(link.exitOrderId()) || !terms.instrumentId().equals(link.position().instrumentId())
                    || terms.side() != OrderSide.SELL || terms.quantity() != reduction.quantity()
                    || terms.product() != OrderProduct.INTRADAY || terms.validity() != OrderValidity.DAY
                    || terms.variety() != OrderVariety.REGULAR || terms.disclosedQuantity() != 0
                    || terms.triggerPrice().isPresent() || !validPrice(terms.orderType(), terms.limitPrice())
                    || !exitOrder.brokerCorrelationId().equals(Optional.of(attempt.correlation()))
                    || exitOrder.failureCategory().isPresent() || exitOrder.createdAt().isAfter(attempt.startedAt())
                    || attempt.startedAt().isBefore(entry.updatedAt())) {
                throw new IllegalArgumentException("Protective claim does not match guarded order");
            }
            var confirmed = attempt.confirmed();
            var remaining = remaining(attempt, confirmed);
            var expectedState = confirmed.isEmpty() ? OrderState.SUBMITTING
                    : (remaining == 0 ? OrderState.FILLED : OrderState.PARTIALLY_FILLED);
            if (exitOrder.state() != expectedState
                    || !exitOrder.brokerOrderId().equals(confirmed.map(ConfirmedFills::brokerOrderId))
                    || (confirmed.isPresent() && !exitOrder.updatedAt().equals(confirmed.orElseThrow().exchangeUpdatedAt()))
                    || (confirmed.isEmpty() && exitOrder.updatedAt().isAfter(attempt.startedAt()))
                    || exitOrder.brokerOrderId().equals(entry.brokerOrderId())) {
                throw new IllegalArgumentException("Guarded order and protective fills disagree");
            }
        }

        /** Open units of this reviewed position, from the same committed fills as the order state. */
        public long remainingUnits() {
            return remaining(attempt, attempt.confirmed());
        }

        public OrderRecord advance(ConfirmedFills next) {
            Objects.requireNonNull(next);
            long remaining = remaining(attempt, Optional.of(next));
            if (remaining >= remainingUnits() || next.exchangeUpdatedAt().isBefore(exitOrder.updatedAt())
                    || link.entry().brokerOrderId().equals(Optional.of(next.brokerOrderId()))
                    || exitOrder.brokerOrderId().filter(id -> !id.equals(next.brokerOrderId())).isPresent()
                    || attempt.confirmed().filter(previous -> !next.fills().containsAll(previous.fills())).isPresent()) {
                throw new IllegalArgumentException("Protective fills do not advance the guarded sell");
            }
            return exitOrder.reconcileTo(remaining == 0 ? OrderState.FILLED : OrderState.PARTIALLY_FILLED,
                    next.brokerOrderId(), next.exchangeUpdatedAt());
        }

        private static boolean validPrice(OrderType type, Optional<BigDecimal> price) {
            return switch (type) {
                case MARKET -> price.isEmpty();
                case LIMIT -> price.filter(value -> value.signum() > 0).isPresent();
                default -> false;
            };
        }

        private static long remaining(Attempt attempt, Optional<ConfirmedFills> confirmed) {
            long remaining = attempt.reduction().quantity();
            if (confirmed.isEmpty()) return remaining;
            var fills = confirmed.orElseThrow();
            for (var fill : fills.fills()) {
                if (fill.quantity() > remaining || fill.filledAt().isBefore(attempt.startedAt())
                        || fill.filledAt().isAfter(fills.exchangeUpdatedAt())) {
                    throw new IllegalArgumentException("Protective fills exceed the reviewed position or time window");
                }
                remaining -= fill.quantity();
            }
            return remaining;
        }
    }

    /** Apply newly accepted fills and advance the exact linked order in the same transaction. */
    Reconciliation reconcileGuarded(Link link, Function<Snapshot, Optional<ConfirmedFills>> inspect);

    /** Commit the exact canonical SELL and its claim correlation before either is usable for dispatch. */
    boolean beginGuardedDispatch(Reduction reduction, OrderRecord entry, OrderRecord exitOrder);

    /** Find the canonical SELL from the durable correlation and exact approved entry scope. */
    Optional<OrderId> boundExitOrder(PositionKey position, OrderId entryOrderId, long entryVersion, UUID sessionId);

    /** Read the exit and reviewed position from one coherent committed checkpoint. */
    Optional<Snapshot> readGuarded(Link link);
}
