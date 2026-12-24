package com.kitehybrid.platform.orb.application;

import com.kitehybrid.platform.broker.domain.read.BrokerOrder;
import com.kitehybrid.platform.broker.domain.read.BrokerPosition;
import com.kitehybrid.platform.broker.domain.read.BrokerPositions;
import com.kitehybrid.platform.broker.domain.read.BrokerTrade;
import com.kitehybrid.platform.broker.domain.read.TradingReadTypes;
import com.kitehybrid.platform.instrument.domain.InstrumentSnapshot;
import com.kitehybrid.platform.orb.domain.NiftyOrbEntryRisk.Scope;
import com.kitehybrid.platform.orb.domain.NiftyOrbStrategy;
import com.kitehybrid.platform.order.domain.command.OrderProduct;
import com.kitehybrid.platform.order.domain.command.OrderSide;
import com.kitehybrid.platform.order.domain.command.OrderType;
import com.kitehybrid.platform.order.domain.command.OrderValidity;
import com.kitehybrid.platform.order.domain.command.OrderVariety;
import com.kitehybrid.platform.shared.domain.BrokerCorrelationId;
import com.kitehybrid.platform.shared.domain.Identifiers.InstrumentId;
import com.kitehybrid.platform.shared.domain.Identifiers.OrderId;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import static com.kitehybrid.platform.orb.application.NiftyOrbSession.Status;

/** Produces an ORB review from completed, authenticated broker reads without making network calls. */
public final class NiftyOrbBrokerReview {
    /** The capture owner must bind the same verified account and session around every unfiltered read. */
    public record Capture(Scope scopeAtStart, Scope scopeAtEnd, boolean complete, Instant startedAt,
                          Instant ordersReceivedAt, Instant tradesReceivedAt, Instant positionsReceivedAt,
                          List<BrokerOrder> orders, List<BrokerTrade> trades, BrokerPositions positions) {
        public Capture {
            Objects.requireNonNull(positions);
            orders = List.copyOf(orders);
            trades = List.copyOf(trades);
        }
    }

    private final Clock clock;
    private final Duration maximumCaptureAge;

    public NiftyOrbBrokerReview(Clock clock, Duration maximumCaptureAge) {
        this.clock = Objects.requireNonNull(clock);
        this.maximumCaptureAge = Objects.requireNonNull(maximumCaptureAge);
        if (maximumCaptureAge.isNegative() || maximumCaptureAge.isZero()) {
            throw new IllegalArgumentException("Capture age must be positive");
        }
    }

    public Optional<NiftyOrbRuntime.Review> map(Scope scope, Optional<NiftyOrbSession> current,
                                               InstrumentSnapshot master, Capture capture) {
        if (!validCapture(scope, capture) || master == null || master.version() < 1
                || master.refreshedAt().isAfter(capture.startedAt())
                || !scope.tradingDay().equals(NiftyOrbStrategy.date(master.refreshedAt()))) {
            return Optional.empty();
        }
        var session = current.orElse(null);
        if (session != null && session.scope().accountId().equals(scope.accountId()) && session.closed()
                && session.confirmsFlat() && session.scope().tradingDay().isBefore(scope.tradingDay())) {
            session = null;
        }
        InstrumentId selected = session == null ? null : session.contract().id();
        if (session != null && (!scope.equals(session.scope())
                || !session.contract().equals(master.byId().get(selected)))) return Optional.empty();

        var claimed = new HashMap<BrokerCorrelationId, NiftyOrbSession.Leg>();
        int expectedReports = 0;
        if (session != null) {
            for (var item : session.orders().entrySet()) {
                var order = item.getValue();
                if (!order.command().instrumentId().equals(selected)
                        || claimed.putIfAbsent(order.correlationId(), item.getKey()) != null) return Optional.empty();
                if (!order.rejectedWithoutBrokerId()) expectedReports++;
            }
        }

        var derivativeOrders = new ArrayList<BrokerOrder>();
        var brokerIds = new HashSet<String>();
        var derivativeIds = new HashSet<String>();
        for (var order : capture.orders()) {
            var instrument = master.byId().get(order.instrumentId());
            if (instrument == null || !brokerIds.add(order.brokerOrderId())) return Optional.empty();
            if ("NFO".equals(instrument.exchange())) {
                derivativeIds.add(order.brokerOrderId());
                derivativeOrders.add(order);
            }
        }
        var derivativeTrades = new HashMap<String, BrokerTrade>();
        for (var trade : capture.trades()) {
            var instrument = master.byId().get(trade.instrumentId());
            if (instrument == null) return Optional.empty();
            // Check trades on an NFO order even when a contradictory row declares a cash instrument.
            if (!"NFO".equals(instrument.exchange()) && !derivativeIds.contains(trade.brokerOrderId())) continue;
            var prior = derivativeTrades.putIfAbsent(trade.brokerTradeId(), trade);
            if (prior != null && !prior.equals(trade)) return Optional.empty();
        }
        var tradesByOrder = new HashMap<String, List<BrokerTrade>>();
        for (var trade : derivativeTrades.values()) {
            tradesByOrder.computeIfAbsent(trade.brokerOrderId(), id -> new ArrayList<>()).add(trade);
        }

        var reports = new HashMap<OrderId, NiftyOrbRuntime.ReportedOrder>();
        var linkedBrokerIds = new HashSet<String>();
        long bought = 0;
        long sold = 0;
        for (BrokerOrder order : derivativeOrders) {
            var leg = order.correlationId().map(claimed::get).orElse(null);
            if (leg == null) continue;
            var expected = Objects.requireNonNull(session).orders().get(leg);
            // A tagged broker order contradicts a definitive refusal of that placement.
            if (expected.rejectedWithoutBrokerId()) return Optional.empty();
            Status status = verifiedStatus(expected, order, capture.ordersReceivedAt());
            if (status == null || !linkedBrokerIds.add(order.brokerOrderId())
                    || order.status() == TradingReadTypes.OrderStatus.CANCEL_PENDING
                    && !session.cancelClaims().contains(leg)) return Optional.empty();
            var fills = new ArrayList<NiftyOrbSession.Fill>();
            long units = 0;
            for (var trade : tradesByOrder.getOrDefault(order.brokerOrderId(), List.of())) {
                if (!validTrade(order, trade, session, capture.tradesReceivedAt())
                        || trade.quantity() > order.filledQuantity() - units) return Optional.empty();
                units += trade.quantity();
                fills.add(new NiftyOrbSession.Fill(trade.brokerTradeId(), trade.quantity(), trade.price(), trade.filledAt()));
            }
            if (units != order.filledQuantity()) return Optional.empty();
            fills.sort(Comparator.comparing(NiftyOrbSession.Fill::executedAt).thenComparing(NiftyOrbSession.Fill::tradeId));
            if (reports.putIfAbsent(expected.id(), new NiftyOrbRuntime.ReportedOrder(order.brokerOrderId(), status,
                    fills)) != null) return Optional.empty();
            if (order.side() == TradingReadTypes.Side.BUY) bought = Math.addExact(bought, units);
            else sold = Math.addExact(sold, units);
        }
        if (reports.size() != expectedReports || sold > bought) return Optional.empty();
        long owned = bought - sold;
        var net = positions(capture.positions().net(), master, selected, bought, sold, owned);
        var day = positions(capture.positions().day(), master, selected, bought, sold, owned);
        if (net.isEmpty() || day.isEmpty()) return Optional.empty();
        boolean otherExposure = net.orElseThrow() || day.orElseThrow() || derivativeOrders.size() != reports.size()
                || !linkedBrokerIds.containsAll(tradesByOrder.keySet());
        return Optional.of(new NiftyOrbRuntime.Review(scope, capture.positionsReceivedAt(), owned, true,
                otherExposure, reports));
    }

    private boolean validCapture(Scope scope, Capture capture) {
        if (scope == null || capture == null || !capture.complete() || !scope.equals(capture.scopeAtStart())
                || !scope.equals(capture.scopeAtEnd())) return false;
        Instant now = clock.instant();
        return within(capture.ordersReceivedAt(), capture.startedAt(), capture.tradesReceivedAt())
                && within(capture.positionsReceivedAt(), capture.tradesReceivedAt(), now)
                && Duration.between(capture.startedAt(), now).compareTo(maximumCaptureAge) <= 0
                && scope.tradingDay().equals(NiftyOrbStrategy.date(capture.startedAt()))
                && scope.tradingDay().equals(NiftyOrbStrategy.date(now));
    }

    private static Status verifiedStatus(NiftyOrbSession.Order expected, BrokerOrder broker, Instant receivedAt) {
        var command = expected.command();
        if (expected.brokerId().filter(id -> !id.equals(broker.brokerOrderId())).isPresent()
                || (command.orderType() != OrderType.LIMIT && command.orderType() != OrderType.STOP_LIMIT)
                || command.product() != OrderProduct.INTRADAY || command.validity() != OrderValidity.DAY
                || command.variety() != OrderVariety.REGULAR || command.limitPrice().isEmpty()
                || !command.instrumentId().equals(broker.instrumentId()) || broker.parentOrderId().isPresent()
                || broker.side() != (command.side() == OrderSide.BUY ? TradingReadTypes.Side.BUY : TradingReadTypes.Side.SELL)
                || broker.orderType() != (command.orderType() == OrderType.LIMIT
                        ? TradingReadTypes.OrderType.LIMIT : TradingReadTypes.OrderType.STOP_LIMIT)
                || broker.product() != TradingReadTypes.Product.INTRADAY
                || broker.validity() != TradingReadTypes.Validity.DAY || broker.variety() != TradingReadTypes.Variety.REGULAR
                || broker.quantity() != command.quantity() || broker.disclosedQuantity() != command.disclosedQuantity()
                || broker.price().compareTo(command.limitPrice().orElseThrow()) != 0
                || broker.triggerPrice().compareTo(command.triggerPrice().orElse(BigDecimal.ZERO)) != 0
                || !expected.matchesBrokerTime(broker.orderedAt()) || broker.orderedAt().isAfter(receivedAt)) return null;
        Instant updated = broker.exchangeUpdatedAt().orElse(null);
        if (updated == null && broker.status() != TradingReadTypes.OrderStatus.TRIGGER_PENDING
                && broker.status() != TradingReadTypes.OrderStatus.REJECTED) return null;
        if (updated != null && !within(updated, broker.orderedAt(), receivedAt)) return null;
        if (broker.exchangeTimestamp().filter(at -> !within(at, broker.orderedAt(), updated)).isPresent()) return null;
        long remaining = broker.quantity() - broker.filledQuantity();
        boolean pending = remaining > 0 && broker.pendingQuantity() == remaining && broker.cancelledQuantity() == 0;
        return switch (broker.status()) {
            case OPEN, PARTIALLY_FILLED, CANCEL_PENDING -> pending ? Status.WORKING : null;
            case TRIGGER_PENDING -> pending && broker.filledQuantity() == 0 && command.orderType() == OrderType.STOP_LIMIT
                    ? Status.WORKING : null;
            case FILLED -> remaining == 0 && broker.pendingQuantity() == 0 && broker.cancelledQuantity() == 0
                    ? Status.FILLED : null;
            case CANCELLED -> remaining > 0 && broker.pendingQuantity() == 0 && broker.cancelledQuantity() == remaining
                    ? Status.CANCELLED : null;
            case REJECTED -> broker.filledQuantity() == 0 && broker.pendingQuantity() == 0
                    && (broker.cancelledQuantity() == 0 || broker.cancelledQuantity() == remaining) ? Status.REJECTED : null;
            default -> null;
        };
    }

    private static boolean validTrade(BrokerOrder order, BrokerTrade trade, NiftyOrbSession session, Instant receivedAt) {
        Instant updated = order.exchangeUpdatedAt().orElse(null);
        return trade.instrumentId().equals(order.instrumentId()) && trade.side() == order.side()
                && trade.product() == order.product() && trade.exchangeOrderId().equals(order.exchangeOrderId())
                && within(trade.filledAt(), order.orderedAt(), updated)
                && within(trade.filledAt(), order.orderedAt(), receivedAt)
                && trade.exchangeTimestamp().filter(at -> !within(at, order.orderedAt(), updated)).isEmpty()
                && trade.price().signum() > 0 && trade.price().remainder(session.contract().tickSize()).signum() == 0
                && (trade.side() == TradingReadTypes.Side.BUY ? trade.price().compareTo(order.price()) <= 0
                        : trade.price().compareTo(order.price()) >= 0);
    }

    private static Optional<Boolean> positions(List<BrokerPosition> positions, InstrumentSnapshot master,
                                               InstrumentId selected, long bought, long sold, long owned) {
        boolean matched = false;
        boolean other = false;
        for (BrokerPosition position : positions) {
            var instrument = master.byId().get(position.instrumentId());
            if (instrument == null) return Optional.empty();
            if (!"NFO".equals(instrument.exchange())) continue;
            if (!position.instrumentId().equals(selected) || position.product() != TradingReadTypes.Product.INTRADAY) {
                other = true;
                continue;
            }
            if (matched || position.overnightQuantity() != 0 || position.quantity() != owned
                    || position.dayBuy().quantity() != bought || position.daySell().quantity() != sold) {
                return Optional.empty();
            }
            matched = true;
        }
        return matched || bought == 0 && sold == 0 ? Optional.of(other) : Optional.empty();
    }

    private static boolean within(Instant at, Instant from, Instant until) {
        return at != null && from != null && until != null && !at.isBefore(from) && !at.isAfter(until);
    }
}
