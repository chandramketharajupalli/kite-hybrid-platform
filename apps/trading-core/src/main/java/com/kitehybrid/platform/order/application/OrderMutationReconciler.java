package com.kitehybrid.platform.order.application;

import com.kitehybrid.platform.broker.domain.read.BrokerOrder;
import com.kitehybrid.platform.broker.domain.read.BrokerTrade;
import com.kitehybrid.platform.broker.domain.read.TradingReadTypes;
import com.kitehybrid.platform.order.application.OrderMutationStore.Attempt;
import com.kitehybrid.platform.order.application.OrderMutationStore.Status;
import com.kitehybrid.platform.order.domain.OrderRecord;
import com.kitehybrid.platform.order.domain.OrderState;
import com.kitehybrid.platform.order.domain.command.CancelOrder;
import com.kitehybrid.platform.order.domain.command.ModifyOrder;
import com.kitehybrid.platform.order.domain.command.OrderProduct;
import com.kitehybrid.platform.order.domain.command.OrderSide;
import com.kitehybrid.platform.order.domain.command.OrderType;
import com.kitehybrid.platform.order.domain.command.OrderValidity;
import com.kitehybrid.platform.order.domain.command.OrderVariety;
import com.kitehybrid.platform.order.domain.command.PlaceOrder;
import com.kitehybrid.platform.reconciliation.domain.ReconciliationDecision;
import com.kitehybrid.platform.reconciliation.domain.ReconciliationOutcome;
import com.kitehybrid.platform.reconciliation.domain.ReconciliationReason;
import com.kitehybrid.platform.shared.domain.Identifiers.OrderId;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;

/** Resolves an existing mutation from broker observations. It cannot send or repeat a mutation. */
public final class OrderMutationReconciler {
    public record Observation(BrokerOrder order, List<BrokerTrade> trades, Instant observedAt) {
        public Observation {
            Objects.requireNonNull(order);
            trades = List.copyOf(trades);
            Objects.requireNonNull(observedAt);
        }
    }

    private record Resolution(PlaceOrder terms, OrderState state, Status status) {}

    private static final String STALE = "ORDER_MUTATION_RECONCILIATION_STALE";
    private final OrderRepository orders;
    private final OrderMutationStore store;
    private final Clock clock;
    private final Duration maxObservationAge;

    public OrderMutationReconciler(OrderRepository orders, OrderMutationStore store, Clock clock,
                                   Duration maxObservationAge) {
        this.orders = Objects.requireNonNull(orders);
        this.store = Objects.requireNonNull(store);
        this.clock = Objects.requireNonNull(clock);
        this.maxObservationAge = Objects.requireNonNull(maxObservationAge);
        if (maxObservationAge.isZero() || maxObservationAge.isNegative())
            throw new IllegalArgumentException("ORDER_MUTATION_OBSERVATION_AGE");
    }

    public Attempt reconcile(String key, Observation evidence) {
        return reconcileInScope(Optional.empty(), key, evidence, ignored -> {});
    }

    public Attempt reconcile(OrderId expectedId, String key, Observation evidence, Consumer<OrderRecord> candidateFence) {
        return reconcileInScope(Optional.of(expectedId), key, evidence, Objects.requireNonNull(candidateFence));
    }

    private Attempt reconcileInScope(Optional<OrderId> expectedId, String key, Observation evidence,
                                     Consumer<OrderRecord> candidateFence) {
        var attempt = store.find(key).orElseThrow(() -> new IllegalArgumentException("ORDER_MUTATION_NOT_FOUND"));
        if (expectedId.filter(id -> !id.equals(attempt.orderId())).isPresent()) {
            throw new IllegalArgumentException("ORDER_MUTATION_ORDER_MISMATCH");
        }
        if (attempt.status() != Status.PENDING || evidence == null || !fresh(attempt, evidence)) {
            if (expectedId.isPresent()) candidateFence.accept(orders.find(attempt.orderId())
                    .orElseThrow(() -> new IllegalArgumentException("ORDER_MUTATION_NOT_FOUND")));
            return attempt;
        }

        var before = orders.find(attempt.orderId()).orElse(null);
        var broker = evidence.order();
        if (before == null || !before.id().equals(attempt.orderId()) || before.version() != attempt.orderVersion()
                || before.version() == Long.MAX_VALUE
                || before.brokerOrderId().filter(attempt.brokerOrderId()::equals).isEmpty()
                || evidence.observedAt().isBefore(before.updatedAt())
                || !before.brokerCorrelationId().equals(broker.correlationId())) return attempt;

        var resolution = resolve(attempt, before.command(), broker);
        if (resolution == null || !canReconcile(before.state(), resolution.state())) return attempt;
        var fills = confirmedFills(evidence);
        if (fills.isEmpty()) return attempt;

        var after = new OrderRecord(before.id(), resolution.terms(), resolution.state(), before.brokerOrderId(),
                before.brokerCorrelationId(), before.failureCategory(), before.createdAt(), evidence.observedAt(),
                before.version() + 1);
        var decision = decision(before, after.state(), evidence.observedAt());
        candidateFence.accept(before);
        if (!store.reconcile(attempt, before, after, resolution.status(), decision, fills.orElseThrow()))
            throw new IllegalStateException(STALE);
        return store.find(key).filter(saved -> saved.equals(new Attempt(attempt.command(), attempt.orderId(),
                attempt.orderVersion(), attempt.brokerOrderId(), attempt.approvalId(), attempt.claimedAt(),
                resolution.status()))).orElseThrow(() -> new IllegalStateException(STALE));
    }

    private boolean fresh(Attempt attempt, Observation evidence) {
        var now = clock.instant();
        return evidence.order().brokerOrderId().equals(attempt.brokerOrderId())
                && !evidence.observedAt().isAfter(now)
                && Duration.between(evidence.observedAt(), now).compareTo(maxObservationAge) < 0
                && evidence.order().exchangeUpdatedAt().filter(updated -> updated.isAfter(attempt.claimedAt())
                        && !updated.isBefore(evidence.order().orderedAt()) && !updated.isAfter(evidence.observedAt()))
                        .isPresent();
    }

    private static Resolution resolve(Attempt attempt, PlaceOrder original, BrokerOrder broker) {
        if (!supportedTerms(original)) return null;
        long unfilled = broker.quantity() - broker.filledQuantity();
        var state = switch (broker.status()) {
            case OPEN, PARTIALLY_FILLED -> broker.pendingQuantity() == unfilled && broker.cancelledQuantity() == 0
                    ? (broker.status() == TradingReadTypes.OrderStatus.OPEN ? OrderState.OPEN : OrderState.PARTIALLY_FILLED)
                    : null;
            case FILLED -> broker.pendingQuantity() == 0 && broker.cancelledQuantity() == 0
                    ? OrderState.FILLED : null;
            case CANCELLED -> unfilled > 0 && broker.pendingQuantity() == 0 && broker.cancelledQuantity() == unfilled
                    ? OrderState.CANCELLED : null;
            default -> null;
        };
        if (state == null) return null;
        boolean originalMatches = matchesTerms(original, broker);
        if (attempt.command() instanceof CancelOrder) {
            if (!originalMatches || !state.terminal()) return null;
            return new Resolution(original, state, state == OrderState.CANCELLED ? Status.APPLIED : Status.SUPERSEDED);
        }
        if (attempt.command() instanceof ModifyOrder modify) {
            var replacement = OrderMutationService.replacement(original, modify);
            if (!originalMatches && matchesTerms(replacement, broker))
                return new Resolution(replacement, state, Status.APPLIED);
            if (originalMatches && state.terminal()) return new Resolution(original, state, Status.SUPERSEDED);
        }
        return null;
    }

    private static boolean canReconcile(OrderState current, OrderState confirmed) {
        if (current != OrderState.OPEN && current != OrderState.PARTIALLY_FILLED) return false;
        try {
            current.transitionTo(confirmed);
            return true;
        } catch (IllegalStateException incompatible) {
            return false;
        }
    }

    static boolean matchesTerms(PlaceOrder terms, BrokerOrder broker) {
        return supportedTerms(terms) && terms.instrumentId().equals(broker.instrumentId())
                && broker.side() == (terms.side() == OrderSide.BUY ? TradingReadTypes.Side.BUY : TradingReadTypes.Side.SELL)
                && broker.orderType() == TradingReadTypes.OrderType.LIMIT
                && broker.product() == TradingReadTypes.Product.INTRADAY
                && broker.validity() == TradingReadTypes.Validity.DAY && broker.variety() == TradingReadTypes.Variety.REGULAR
                && terms.quantity() == broker.quantity() && terms.disclosedQuantity() == broker.disclosedQuantity()
                && terms.limitPrice().orElseThrow().compareTo(broker.price()) == 0 && broker.triggerPrice().signum() == 0;
    }

    private static boolean supportedTerms(PlaceOrder terms) {
        return terms.orderType() == OrderType.LIMIT && terms.product() == OrderProduct.INTRADAY
                && terms.validity() == OrderValidity.DAY && terms.variety() == OrderVariety.REGULAR
                && terms.triggerPrice().isEmpty() && terms.limitPrice().filter(price -> price.signum() > 0).isPresent();
    }

    private static Optional<List<BrokerTrade>> confirmedFills(Observation evidence) {
        var broker = evidence.order();
        var checkpoint = broker.exchangeUpdatedAt().orElseThrow();
        var unique = new LinkedHashMap<String, BrokerTrade>();
        long quantity = 0;
        for (var fill : evidence.trades()) {
            if (!fill.brokerOrderId().equals(broker.brokerOrderId()) || !fill.instrumentId().equals(broker.instrumentId())
                    || fill.side() != broker.side() || fill.product() != broker.product()
                    || fill.filledAt().isBefore(broker.orderedAt()) || fill.filledAt().isAfter(checkpoint)
                    || fill.exchangeTimestamp().filter(at -> at.isBefore(broker.orderedAt()) || at.isAfter(checkpoint))
                            .isPresent()
                    || (fill.exchangeOrderId().isPresent() && broker.exchangeOrderId().isPresent()
                        && !fill.exchangeOrderId().equals(broker.exchangeOrderId()))) return Optional.empty();
            var previous = unique.putIfAbsent(fill.brokerTradeId(), fill);
            if (previous != null && !previous.equals(fill)) return Optional.empty();
            if (previous == null) {
                if (fill.quantity() > broker.filledQuantity() - quantity) return Optional.empty();
                quantity += fill.quantity();
            }
        }
        return quantity == broker.filledQuantity() ? Optional.of(List.copyOf(unique.values())) : Optional.empty();
    }

    private static ReconciliationDecision decision(OrderRecord before, OrderState after, Instant observedAt) {
        var outcome = switch (after) {
            case CANCELLED -> ReconciliationOutcome.BROKER_CANCELLED;
            case FILLED -> ReconciliationOutcome.FILLED;
            case PARTIALLY_FILLED -> ReconciliationOutcome.PARTIALLY_FILLED;
            default -> ReconciliationOutcome.ADVANCED;
        };
        var reason = switch (after) {
            case CANCELLED -> ReconciliationReason.BROKER_CANCELLED;
            case FILLED, PARTIALLY_FILLED -> ReconciliationReason.FILLS_OBSERVED;
            default -> ReconciliationReason.STATE_ADVANCED;
        };
        return new ReconciliationDecision(UUID.randomUUID(), before.id(), before.state(), Optional.of(after),
                outcome, reason, observedAt, before.version());
    }
}
