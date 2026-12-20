package com.kitehybrid.platform.operator.application;

import com.kitehybrid.platform.broker.domain.read.BrokerOrder;
import com.kitehybrid.platform.broker.domain.read.BrokerTrade;
import com.kitehybrid.platform.broker.domain.read.TradingReadTypes.OrderStatus;
import com.kitehybrid.platform.broker.domain.read.TradingReadTypes.OrderType;
import com.kitehybrid.platform.broker.domain.read.TradingReadTypes.Product;
import com.kitehybrid.platform.broker.domain.read.TradingReadTypes.Side;
import com.kitehybrid.platform.broker.domain.read.TradingReadTypes.Validity;
import com.kitehybrid.platform.broker.domain.read.TradingReadTypes.Variety;
import com.kitehybrid.platform.historical.domain.TradingCalendar;
import com.kitehybrid.platform.operator.application.IntradayProtectiveExitService.PositionKey;
import com.kitehybrid.platform.operator.application.ProtectiveExitStore.Attempt;
import com.kitehybrid.platform.operator.application.ProtectiveExitStore.ConfirmedFills;
import com.kitehybrid.platform.operator.application.ProtectiveExitStore.Fill;
import com.kitehybrid.platform.operator.application.ProtectiveExitStore.Reconciliation;
import com.kitehybrid.platform.shared.application.ExecutionSession;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** Reconcile trusted cumulative sell evidence to a committed protective dispatch intent. */
public final class ProtectiveExitReconciler {
    /** Java-owned evidence source supplies all cumulative trades for this order. */
    public record Observation(UUID accountId, UUID sessionId, Instant observedAt, BrokerOrder order,
                              List<BrokerTrade> trades) {
        public Observation {
            Objects.requireNonNull(accountId);
            Objects.requireNonNull(sessionId);
            Objects.requireNonNull(observedAt);
            Objects.requireNonNull(order);
            trades = List.copyOf(trades);
        }
    }

    private final ProtectiveExitStore store;
    private final ExecutionSession session;
    private final Clock clock;
    private final Duration maxAge;

    public ProtectiveExitReconciler(ProtectiveExitStore store, ExecutionSession session, Clock clock,
                                    Duration maxAge) {
        this.store = Objects.requireNonNull(store);
        this.session = Objects.requireNonNull(session);
        this.clock = Objects.requireNonNull(clock);
        this.maxAge = Objects.requireNonNull(maxAge);
        if (maxAge.isZero() || maxAge.isNegative()) throw new IllegalArgumentException("Positive evidence age required");
    }

    public Reconciliation reconcile(PositionKey position, Observation observation) {
        Objects.requireNonNull(position);
        Objects.requireNonNull(observation);
        if (!position.accountId().equals(observation.accountId())) return Reconciliation.IGNORED;
        return store.reconcile(position, attempt -> inspect(position, attempt, observation));
    }

    Optional<ConfirmedFills> inspect(PositionKey position, Attempt attempt, Observation observation) {
        var reduction = attempt.reduction();
        var order = observation.order();
        var updatedAt = order.exchangeUpdatedAt().orElse(null);
        if (!position.accountId().equals(observation.accountId()) || !reduction.position().equals(position)
                || !reduction.sessionId().equals(observation.sessionId())
                || !current(observation) || updatedAt == null || updatedAt.isBefore(order.orderedAt())
                || updatedAt.isAfter(observation.observedAt()) || order.orderedAt().isBefore(attempt.startedAt())
                || !order.orderedAt().atZone(TradingCalendar.NSE_ZONE).toLocalDate().equals(position.tradingDate())
                || !order.correlationId().equals(Optional.of(attempt.correlation()))
                || !order.instrumentId().equals(position.instrumentId()) || !validOrder(order, reduction.quantity())) {
            return Optional.empty();
        }

        var fills = new HashMap<String, BrokerTrade>();
        long units = 0;
        for (var trade : observation.trades()) {
            if (!validTrade(order, trade, updatedAt, position)) return Optional.empty();
            var previous = fills.putIfAbsent(trade.brokerTradeId(), trade);
            if (previous != null) {
                if (!previous.equals(trade)) return Optional.empty();
                continue;
            }
            if (trade.quantity() > order.filledQuantity() - units) return Optional.empty();
            units += trade.quantity();
        }
        if (units != order.filledQuantity() || !current(observation)) return Optional.empty();
        var confirmed = new ConfirmedFills(order.brokerOrderId(), updatedAt, fills.values().stream()
                .map(trade -> new Fill(trade.brokerTradeId(), trade.quantity(), trade.price(), trade.filledAt()))
                .toList());
        if (attempt.confirmed().isEmpty()) return Optional.of(confirmed);

        var prior = attempt.confirmed().orElseThrow();
        if (!confirmed.brokerOrderId().equals(prior.brokerOrderId())
                || confirmed.exchangeUpdatedAt().isBefore(prior.exchangeUpdatedAt())
                || !confirmed.fills().containsAll(prior.fills())) return Optional.empty();
        if (confirmed.fills().equals(prior.fills())) return Optional.of(prior);
        return confirmed.exchangeUpdatedAt().isAfter(prior.exchangeUpdatedAt())
                ? Optional.of(confirmed) : Optional.empty();
    }

    private boolean current(Observation observation) {
        var now = clock.instant();
        return !observation.observedAt().isAfter(now)
                && Duration.between(observation.observedAt(), now).compareTo(maxAge) < 0
                && session.executionIdentity().equals(Optional.of(observation.sessionId()));
    }

    private static boolean validOrder(BrokerOrder order, long quantity) {
        return order.quantity() == quantity && order.side() == Side.SELL && order.product() == Product.INTRADAY
                && order.variety() == Variety.REGULAR && order.validity() == Validity.DAY
                && order.parentOrderId().isEmpty() && order.cancelledQuantity() == 0 && order.disclosedQuantity() == 0
                && order.triggerPrice().signum() == 0
                && (order.orderType() == OrderType.MARKET
                    || (order.orderType() == OrderType.LIMIT && order.price().signum() > 0))
                && (order.status() == OrderStatus.PARTIALLY_FILLED || order.status() == OrderStatus.FILLED)
                && order.pendingQuantity() == quantity - order.filledQuantity();
    }

    private static boolean validTrade(BrokerOrder order, BrokerTrade trade, Instant updatedAt, PositionKey position) {
        return trade.brokerOrderId().equals(order.brokerOrderId()) && trade.instrumentId().equals(order.instrumentId())
                && trade.side() == order.side() && trade.product() == order.product()
                && (order.exchangeOrderId().isEmpty() || trade.exchangeOrderId().isEmpty()
                    || order.exchangeOrderId().equals(trade.exchangeOrderId()))
                && trade.price().signum() > 0
                && (order.orderType() != OrderType.LIMIT || trade.price().compareTo(order.price()) >= 0)
                && !trade.filledAt().isBefore(order.orderedAt()) && !trade.filledAt().isAfter(updatedAt)
                && trade.filledAt().atZone(TradingCalendar.NSE_ZONE).toLocalDate().equals(position.tradingDate());
    }
}
