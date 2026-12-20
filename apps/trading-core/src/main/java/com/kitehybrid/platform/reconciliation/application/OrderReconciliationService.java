package com.kitehybrid.platform.reconciliation.application;

import com.kitehybrid.platform.broker.application.read.BrokerOrdersProvider;
import com.kitehybrid.platform.broker.application.read.BrokerTradesProvider;
import com.kitehybrid.platform.broker.domain.read.*;
import com.kitehybrid.platform.order.application.OrderRepository;
import com.kitehybrid.platform.order.domain.*;
import com.kitehybrid.platform.order.domain.command.*;
import com.kitehybrid.platform.reconciliation.domain.*;
import com.kitehybrid.platform.shared.domain.Identifiers.OrderId;
import io.micrometer.core.instrument.MeterRegistry;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.function.Consumer;

/** Read-only broker reconciliation. This class has no execution gateway dependency by design. */
public final class OrderReconciliationService {
    private enum EvidenceMode { LEGACY, OPERATOR, SCOPED_RECOVERY }
    private static final Duration PLACEMENT_OBSERVATION_MAX_AGE = Duration.ofSeconds(10);
    private final OrderRepository orders;
    private final BrokerOrdersProvider brokerOrders;
    private final BrokerTradesProvider brokerTrades;
    private final ReconciliationStore store;
    private final Clock clock;
    private final MeterRegistry metrics;

    public OrderReconciliationService(OrderRepository orders, BrokerOrdersProvider brokerOrders,
                                      BrokerTradesProvider brokerTrades, ReconciliationStore store,
                                      Clock clock, MeterRegistry metrics) {
        this.orders = Objects.requireNonNull(orders); this.brokerOrders = Objects.requireNonNull(brokerOrders);
        this.brokerTrades = Objects.requireNonNull(brokerTrades); this.store = Objects.requireNonNull(store);
        this.clock = Objects.requireNonNull(clock); this.metrics = Objects.requireNonNull(metrics);
    }

    public ReconciliationDecision reconcile(OrderId orderId) {
        return reconcile(orderId, ignored -> {}, EvidenceMode.LEGACY);
    }

    /** The trusted console requires complete fill evidence for regular intraday LIMIT orders. */
    public ReconciliationDecision reconcileForOperator(OrderId orderId) {
        return reconcile(orderId, ignored -> {}, EvidenceMode.OPERATOR);
    }

    /** Candidate recovery requires bounded, coherent broker order and fill evidence. */
    public ReconciliationDecision reconcile(OrderId orderId, Consumer<OrderRecord> candidateFence) {
        return reconcile(orderId, candidateFence, EvidenceMode.SCOPED_RECOVERY);
    }

    private ReconciliationDecision reconcile(OrderId orderId, Consumer<OrderRecord> candidateFence,
                                              EvidenceMode mode) {
        Objects.requireNonNull(candidateFence);
        var local = orders.find(Objects.requireNonNull(orderId)).orElseThrow(
                () -> new IllegalArgumentException("Unknown platform order"));
        boolean requireScopedEvidence = mode == EvidenceMode.SCOPED_RECOVERY;
        boolean guardPlacementEvidence = requireScopedEvidence
                || (mode == EvidenceMode.OPERATOR && requiresCompleteFillEvidence(local.command()));
        candidateFence.accept(local);
        var startedAt = clock.instant();
        var orderReceivedAt = startedAt;
        List<BrokerOrder> observedOrders;
        List<BrokerTrade> observedTrades;
        try {
            observedOrders = List.copyOf(Objects.requireNonNull(brokerOrders.orders()));
            if (guardPlacementEvidence) orderReceivedAt = clock.instant();
            observedTrades = List.copyOf(Objects.requireNonNull(brokerTrades.trades()));
        } catch (RuntimeException ex) {
            candidateFence.accept(local);
            metrics.counter("reconciliation.failures", "reason", ReconciliationReason.READ_FAILED.name()).increment();
            return record(local, local, ReconciliationOutcome.BROKER_STATE_UNAVAILABLE,
                    ReconciliationReason.READ_FAILED, startedAt, List.of());
        }
        candidateFence.accept(local);
        var observedAt = guardPlacementEvidence ? clock.instant() : startedAt;
        if (guardPlacementEvidence && (orderReceivedAt.isBefore(startedAt) || observedAt.isBefore(orderReceivedAt)
                || observedAt.isBefore(local.updatedAt()) || !fresh(startedAt, observedAt))) {
            return conflict(local, ReconciliationReason.ORDER_OBSERVATION_TIME_INVALID, observedAt);
        }
        final var persistedBrokerId = local.brokerOrderId().orElse(null);
        var brokerId = persistedBrokerId;
        var matches = persistedBrokerId != null
                ? observedOrders.stream().filter(o -> persistedBrokerId.equals(o.brokerOrderId())).toList()
                : local.brokerCorrelationId().map(correlation -> observedOrders.stream()
                        .filter(o -> o.correlationId().map(correlation::equals).orElse(false)).toList()).orElse(List.of());
        if (brokerId == null && local.brokerCorrelationId().isEmpty()) {
            return record(local, local, ReconciliationOutcome.AMBIGUOUS,
                    ReconciliationReason.AMBIGUOUS_CORRELATION, observedAt, List.of());
        }
        if (matches.isEmpty()) {
            return record(local, local, ReconciliationOutcome.BROKER_ORDER_MISSING,
                    ReconciliationReason.BROKER_ORDER_MISSING, observedAt, List.of());
        }
        if (matches.size() != 1 || !identityMatches(local, matches.getFirst())) {
            return record(local, local, ReconciliationOutcome.CONFLICT,
                    ReconciliationReason.ORDER_IDENTITY_CONFLICT, observedAt, List.of());
        }
        var broker = matches.getFirst();
        var brokerUpdatedAt = broker.exchangeUpdatedAt().orElse(null);
        if (guardPlacementEvidence) {
            if (local.brokerCorrelationId().isPresent() && broker.correlationId().isPresent()
                    && !local.brokerCorrelationId().equals(broker.correlationId()))
                return conflict(local, ReconciliationReason.ORDER_IDENTITY_CONFLICT, observedAt);
            boolean requireRecentUpdate = requireScopedEvidence || persistedBrokerId == null;
            if (!currentOrderEvidence(local, broker, brokerUpdatedAt, orderReceivedAt, observedAt, requireRecentUpdate))
                return conflict(local, ReconciliationReason.ORDER_OBSERVATION_TIME_INVALID, observedAt);
            switch (broker.status()) {
                case MODIFY_VALIDATION_PENDING, MODIFY_PENDING, TRIGGER_PENDING, UNKNOWN -> {
                    return record(local, local, ReconciliationOutcome.AMBIGUOUS,
                            ReconciliationReason.UNKNOWN_BROKER_STATUS, observedAt, List.of());
                }
                default -> { }
            }
            if (!coherentOrderQuantity(broker))
                return conflict(local, ReconciliationReason.ORDER_QUANTITY_CONFLICT, observedAt);
        }
        brokerId = matches.getFirst().brokerOrderId();
        final var matchedBrokerId = brokerId;
        var fills = observedTrades.stream().filter(t -> matchedBrokerId.equals(t.brokerOrderId())).toList();
        var uniqueFills = new LinkedHashMap<String, BrokerTrade>();
        long fillQuantity = 0;
        for (var fill : fills) {
            var previous = uniqueFills.putIfAbsent(fill.brokerTradeId(), fill);
            if (!fill.instrumentId().equals(local.command().instrumentId())
                    || fill.side() != side(local.command().side()) || fill.product() != product(local.command().product())
                    || (previous != null && !previous.equals(fill))) {
                return conflict(local, ReconciliationReason.ORDER_IDENTITY_CONFLICT, observedAt);
            }
            if (guardPlacementEvidence) {
                if (broker.exchangeOrderId().isPresent() && fill.exchangeOrderId().isPresent()
                        && !broker.exchangeOrderId().equals(fill.exchangeOrderId()))
                    return conflict(local, ReconciliationReason.ORDER_IDENTITY_CONFLICT, observedAt);
                if (!within(fill.filledAt(), broker.orderedAt(), brokerUpdatedAt)
                        || fill.exchangeTimestamp().filter(at -> !within(at, broker.orderedAt(), brokerUpdatedAt)).isPresent())
                    return conflict(local, ReconciliationReason.FILL_OBSERVATION_TIME_INVALID, observedAt);
                if (!validFillPrice(local.command(), fill.price()))
                    return conflict(local, ReconciliationReason.FILL_PRICE_CONFLICT, observedAt);
            }
            if (previous == null) {
                // Subtraction avoids overflow even when upstream quantities approach Long.MAX_VALUE.
                long expectedQuantity = guardPlacementEvidence ? broker.filledQuantity() : local.command().quantity();
                if (fill.quantity() > expectedQuantity - fillQuantity)
                    return conflict(local, ReconciliationReason.INVALID_FILL_QUANTITY, observedAt);
                fillQuantity += fill.quantity();
            }
        }
        if (guardPlacementEvidence) {
            if (fillQuantity != broker.filledQuantity())
                return conflict(local, ReconciliationReason.INVALID_FILL_QUANTITY, observedAt);
            fills = List.copyOf(uniqueFills.values());
        }
        var target = targetState(local, broker, fillQuantity, guardPlacementEvidence);
        if (target.isEmpty()) {
            return record(local, local, ReconciliationOutcome.AMBIGUOUS,
                    ReconciliationReason.UNKNOWN_BROKER_STATUS, observedAt, fills);
        }
        var next = local;
        var outcome = ReconciliationOutcome.IN_SYNC;
        var reason = ReconciliationReason.MATCHED;
        if (target.get() != local.state()) {
            try { next = local.brokerOrderId().isEmpty()
                    ? local.reconcileTo(target.get(), matchedBrokerId, observedAt)
                    : local.transitionTo(target.get(), observedAt); }
            catch (IllegalStateException ex) {
                return record(local, local, ReconciliationOutcome.CONFLICT,
                        ReconciliationReason.VERSION_CONFLICT, observedAt, fills);
            }
            outcome = outcomeFor(target.get(), broker.status(), fillQuantity);
            reason = outcome == ReconciliationOutcome.ADVANCED ? ReconciliationReason.STATE_ADVANCED
                    : outcome == ReconciliationOutcome.BROKER_REJECTED ? ReconciliationReason.BROKER_REJECTED
                    : outcome == ReconciliationOutcome.BROKER_CANCELLED ? ReconciliationReason.BROKER_CANCELLED
                    : ReconciliationReason.FILLS_OBSERVED;
        }
        if (local.brokerOrderId().isEmpty() && next == local) {
            try { next = local.reconcileTo(local.state(), matchedBrokerId, observedAt); }
            catch (IllegalStateException ex) { return record(local, local, ReconciliationOutcome.CONFLICT,
                    ReconciliationReason.VERSION_CONFLICT, observedAt, fills); }
            outcome = ReconciliationOutcome.ADVANCED;
            reason = ReconciliationReason.CORRELATION_RECOVERED;
        } else if (local.brokerOrderId().isEmpty()) {
            reason = guardPlacementEvidence && local.state() == OrderState.SUBMITTING && next.state() == OrderState.SUBMITTED
                    ? ReconciliationReason.VERIFIED_CORRELATION_RECOVERED : ReconciliationReason.CORRELATION_RECOVERED;
        }
        return record(local, next, outcome, reason, observedAt, fills);
    }

    private ReconciliationDecision conflict(OrderRecord local, ReconciliationReason reason, Instant observedAt) {
        return record(local, local, ReconciliationOutcome.CONFLICT, reason, observedAt, List.of());
    }

    private static boolean currentOrderEvidence(OrderRecord local, BrokerOrder broker, Instant updatedAt,
                                                 Instant receivedAt, Instant observedAt, boolean requireRecentUpdate) {
        // A current read may report an older exchange update for an established broker ID.
        if (updatedAt == null || (requireRecentUpdate && !fresh(updatedAt, observedAt))
                || !within(updatedAt, broker.orderedAt(), receivedAt)) return false;

        var checkpoint = local.brokerOrderId().isEmpty() ? local.updatedAt() : local.createdAt();
        // A whole-second broker timestamp can only establish ordering at that precision.
        return atOrAfterCheckpoint(broker.orderedAt(), checkpoint) && atOrAfterCheckpoint(updatedAt, checkpoint)
                && broker.exchangeTimestamp().filter(at -> !within(at, broker.orderedAt(), updatedAt)).isEmpty();
    }

    private static boolean atOrAfterCheckpoint(Instant at, Instant checkpoint) {
        return !at.isBefore(at.getNano() == 0 ? checkpoint.truncatedTo(ChronoUnit.SECONDS) : checkpoint);
    }

    private static boolean fresh(Instant at, Instant now) {
        return !at.isAfter(now) && Duration.between(at, now).compareTo(PLACEMENT_OBSERVATION_MAX_AGE) < 0;
    }

    private static boolean within(Instant time, Instant from, Instant to) {
        return !time.isBefore(from) && !time.isAfter(to);
    }

    private static boolean coherentOrderQuantity(BrokerOrder order) {
        long remaining = order.quantity() - order.filledQuantity();
        return switch (order.status()) {
            case OPEN, OPEN_PENDING, RECEIVED, VALIDATION_PENDING -> order.filledQuantity() == 0
                    && order.pendingQuantity() == remaining && order.cancelledQuantity() == 0;
            case PARTIALLY_FILLED -> order.filledQuantity() > 0 && remaining > 0
                    && order.pendingQuantity() == remaining && order.cancelledQuantity() == 0;
            case FILLED -> remaining == 0 && order.pendingQuantity() == 0 && order.cancelledQuantity() == 0;
            case CANCEL_PENDING -> remaining > 0 && order.pendingQuantity() == remaining && order.cancelledQuantity() == 0;
            case CANCELLED -> remaining > 0 && order.pendingQuantity() == 0 && order.cancelledQuantity() == remaining;
            case REJECTED -> order.filledQuantity() == 0 && order.pendingQuantity() == 0
                    && (order.cancelledQuantity() == 0 || order.cancelledQuantity() == remaining);
            default -> false;
        };
    }

    private static boolean validFillPrice(PlaceOrder order, BigDecimal price) {
        if (price.signum() <= 0) return false;
        return order.limitPrice().map(limit -> order.side() == OrderSide.BUY
                ? price.compareTo(limit) <= 0 : price.compareTo(limit) >= 0).orElse(true);
    }

    private static boolean requiresCompleteFillEvidence(PlaceOrder order) {
        return order.product() == OrderProduct.INTRADAY && order.orderType() == OrderType.LIMIT
                && order.validity() == OrderValidity.DAY && order.variety() == OrderVariety.REGULAR;
    }

    private ReconciliationDecision record(OrderRecord before, OrderRecord after, ReconciliationOutcome outcome,
                                          ReconciliationReason reason, Instant observedAt, List<BrokerTrade> fills) {
        var decision = new ReconciliationDecision(UUID.randomUUID(), before.id(), before.state(),
                Optional.of(after.state()), outcome, reason, observedAt, before.version());
        if (!store.apply(before, after, decision, fills)) {
            metrics.counter("reconciliation.conflicts", "reason", ReconciliationReason.VERSION_CONFLICT.name()).increment();
            return new ReconciliationDecision(decision.reconciliationId(), decision.orderId(), decision.stateBefore(),
                    Optional.of(before.state()), ReconciliationOutcome.CONFLICT, ReconciliationReason.VERSION_CONFLICT,
                    observedAt, before.version());
        }
        metrics.counter("reconciliation.runs", "outcome", outcome.name()).increment();
        metrics.counter("reconciliation.orders", "outcome", outcome.name()).increment();
        if (outcome == ReconciliationOutcome.ADVANCED || outcome == ReconciliationOutcome.FILLED
                || outcome == ReconciliationOutcome.PARTIALLY_FILLED || outcome == ReconciliationOutcome.BROKER_REJECTED
                || outcome == ReconciliationOutcome.BROKER_CANCELLED)
            metrics.counter("reconciliation.advanced", "outcome", outcome.name()).increment();
        if (outcome == ReconciliationOutcome.AMBIGUOUS) metrics.counter("reconciliation.ambiguous").increment();
        if (outcome == ReconciliationOutcome.CONFLICT) metrics.counter("reconciliation.conflicts").increment();
        if (outcome == ReconciliationOutcome.BROKER_STATE_UNAVAILABLE)
            metrics.counter("reconciliation.failures", "reason", reason.name()).increment();
        return decision;
    }

    private static Optional<OrderState> targetState(OrderRecord local, BrokerOrder broker, long fillQuantity,
                                                     boolean guardPlacementEvidence) {
        if (fillQuantity == local.command().quantity() || broker.status() == TradingReadTypes.OrderStatus.FILLED)
            return Optional.of(OrderState.FILLED);
        if (broker.status() == TradingReadTypes.OrderStatus.CANCELLED)
            return Optional.of(OrderState.CANCELLED);
        if (guardPlacementEvidence && broker.status() == TradingReadTypes.OrderStatus.CANCEL_PENDING)
            return Optional.of(OrderState.CANCEL_PENDING);
        if (fillQuantity > 0 || broker.status() == TradingReadTypes.OrderStatus.PARTIALLY_FILLED)
            return Optional.of(OrderState.PARTIALLY_FILLED);
        return switch (broker.status()) {
            case REJECTED -> Optional.of(OrderState.REJECTED);
            case CANCELLED -> Optional.of(OrderState.CANCELLED);
            case OPEN ->
                    Optional.of(local.state() == OrderState.SUBMITTING ? OrderState.SUBMITTED : OrderState.OPEN);
            case OPEN_PENDING, RECEIVED, VALIDATION_PENDING -> Optional.of(local.state() == OrderState.SUBMITTING
                    ? OrderState.SUBMITTED : guardPlacementEvidence ? local.state() : OrderState.OPEN);
            case CANCEL_PENDING -> Optional.of(OrderState.CANCEL_PENDING);
            default -> Optional.empty();
        };
    }

    private static ReconciliationOutcome outcomeFor(OrderState target, TradingReadTypes.OrderStatus status, long fills) {
        if (status == TradingReadTypes.OrderStatus.REJECTED) return ReconciliationOutcome.BROKER_REJECTED;
        if (status == TradingReadTypes.OrderStatus.CANCELLED) return ReconciliationOutcome.BROKER_CANCELLED;
        if (target == OrderState.FILLED) return ReconciliationOutcome.FILLED;
        if (target == OrderState.PARTIALLY_FILLED || fills > 0) return ReconciliationOutcome.PARTIALLY_FILLED;
        return ReconciliationOutcome.ADVANCED;
    }

    private static boolean identityMatches(OrderRecord local, BrokerOrder broker) {
        var c = local.command();
        return broker.instrumentId().equals(c.instrumentId())
                && broker.side() == side(c.side()) && broker.quantity() == c.quantity()
                && broker.orderType() == orderType(c.orderType()) && broker.product() == product(c.product())
                && broker.validity() == validity(c.validity())
                && broker.variety() == TradingReadTypes.Variety.REGULAR
                && broker.disclosedQuantity() == c.disclosedQuantity()
                && broker.triggerPrice().compareTo(c.triggerPrice().orElse(BigDecimal.ZERO)) == 0
                && (c.limitPrice().isEmpty() || broker.price().compareTo(c.limitPrice().get()) == 0);
    }
    private static TradingReadTypes.Side side(OrderSide s) { return s == OrderSide.BUY ? TradingReadTypes.Side.BUY : TradingReadTypes.Side.SELL; }
    private static TradingReadTypes.OrderType orderType(OrderType t) { return switch (t) { case MARKET -> TradingReadTypes.OrderType.MARKET; case LIMIT -> TradingReadTypes.OrderType.LIMIT; case STOP_LIMIT -> TradingReadTypes.OrderType.STOP_LIMIT; case STOP_MARKET -> TradingReadTypes.OrderType.STOP_MARKET; }; }
    private static TradingReadTypes.Product product(OrderProduct p) { return switch (p) {
        case DELIVERY -> TradingReadTypes.Product.DELIVERY;
        case INTRADAY -> TradingReadTypes.Product.INTRADAY;
        default -> TradingReadTypes.Product.UNKNOWN;
    }; }
    private static TradingReadTypes.Validity validity(OrderValidity v) { return v == OrderValidity.DAY ? TradingReadTypes.Validity.DAY : TradingReadTypes.Validity.UNKNOWN; }
}
