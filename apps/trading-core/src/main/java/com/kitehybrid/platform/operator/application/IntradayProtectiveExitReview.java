package com.kitehybrid.platform.operator.application;

import com.kitehybrid.platform.broker.domain.read.BrokerOrder;
import com.kitehybrid.platform.broker.domain.read.BrokerPositions;
import com.kitehybrid.platform.broker.domain.read.BrokerTrade;
import com.kitehybrid.platform.broker.domain.read.TradingReadTypes;
import com.kitehybrid.platform.historical.domain.TradingCalendar;
import com.kitehybrid.platform.instrument.domain.Instrument;
import com.kitehybrid.platform.instrument.domain.InstrumentType;
import com.kitehybrid.platform.marketdata.domain.Tick;
import com.kitehybrid.platform.operator.application.CandidateOrderLifecycle.Candidate;
import com.kitehybrid.platform.order.domain.OrderRecord;
import com.kitehybrid.platform.order.domain.OrderState;
import com.kitehybrid.platform.order.domain.command.OrderSide;
import com.kitehybrid.platform.shared.application.ExecutionSession;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** Read-only review of a protective exit for one reviewed NSE intraday long. It issues no order or approval. */
public final class IntradayProtectiveExitReview {
    private static final BigDecimal STOP = new BigDecimal("0.98");
    private static final BigDecimal TARGET = new BigDecimal("1.02");

    public enum Status {
        UNVERIFIED, HOLD, STOP_LOSS, TARGET, SQUARE_OFF_REQUIRED, SQUARE_OFF_TARGET_MISSED,
        SESSION_CLOSED_WITH_EXPOSURE
    }

    public record Decision(Status status, long reviewedUnits) {}

    /** Explicit square-off deadlines within one approved dated exchange session. */
    public record Window(LocalDate date, String calendarFingerprint, Instant squareOffAt, Instant targetAt) {
        public Window {
            Objects.requireNonNull(date);
            Objects.requireNonNull(calendarFingerprint);
            Objects.requireNonNull(squareOffAt);
            Objects.requireNonNull(targetAt);
        }
    }

    public record Observation(UUID accountId, UUID sessionId, Instant observedAt, BrokerPositions positions,
                              List<BrokerOrder> orders, List<BrokerTrade> trades, Optional<Tick> mark) {
        public Observation {
            Objects.requireNonNull(accountId);
            Objects.requireNonNull(sessionId);
            Objects.requireNonNull(observedAt);
            Objects.requireNonNull(positions);
            orders = List.copyOf(orders);
            trades = List.copyOf(trades);
            Objects.requireNonNull(mark);
        }
    }

    private record EntryFills(long units, BigDecimal notional, Instant lastFillAt) {}

    private final ExecutionSession session;
    private final Clock clock;
    private final Duration maxAge;

    public IntradayProtectiveExitReview(ExecutionSession session, Clock clock, Duration maxAge) {
        this.session = Objects.requireNonNull(session);
        this.clock = Objects.requireNonNull(clock);
        this.maxAge = Objects.requireNonNull(maxAge);
        if (maxAge.isZero() || maxAge.isNegative()) throw new IllegalArgumentException("Positive evidence age required");
    }

    public Decision assess(Candidate reviewed, OrderRecord reconciled, Instrument instrument,
                           TradingCalendar calendar, Window window, Observation observed) {
        try {
            var now = clock.instant();
            var zone = TradingCalendar.NSE_ZONE;
            var day = calendar.day(window.date());
            if (!window.calendarFingerprint().equals(calendar.fingerprint()) || day.sessions().size() != 1
                    || !window.date().equals(now.atZone(zone).toLocalDate())
                    || !reviewed.accountId().equals(observed.accountId()) || !reviewed.sessionId().equals(observed.sessionId())
                    || !session.executionIdentity().equals(Optional.of(reviewed.sessionId()))
                    || !fresh(observed.observedAt(), now)) return unverified();
            var trading = day.sessions().getFirst();
            var open = window.date().atTime(trading.open()).atZone(zone).toInstant();
            var close = window.date().atTime(trading.close()).atZone(zone).toInstant();
            if (now.isBefore(open) || !open.isBefore(window.squareOffAt())
                    || !window.squareOffAt().isBefore(window.targetAt()) || !window.targetAt().isBefore(close)
                    || !reviewed.orderId().equals(reconciled.id()) || !reviewed.initialTerms().equals(reconciled.command())
                    || !instrument.id().equals(reconciled.command().instrumentId()) || instrument.type() != InstrumentType.CASH
                    || !instrument.exchange().equals("NSE") || reconciled.command().side() != OrderSide.BUY
                    || reconciled.createdAt().isBefore(open) || reconciled.updatedAt().isAfter(observed.observedAt()))
                return unverified();

            var broker = settledEntry(reconciled, observed);
            if (broker == null) return unverified();
            var fills = entryFills(broker, observed, close);
            if (fills == null || !ownsOnlyReconciledUnits(instrument, observed.positions(), fills.units())) return unverified();

            var status = review(now, close, window, instrument, observed.mark(), fills);
            if (!session.executionIdentity().equals(Optional.of(reviewed.sessionId()))) return unverified();
            return status == Status.UNVERIFIED ? unverified() : new Decision(status, fills.units());
        } catch (RuntimeException unavailable) {
            return unverified();
        }
    }

    private static BrokerOrder settledEntry(OrderRecord local, Observation observed) {
        var state = local.state();
        if ((state != OrderState.FILLED && state != OrderState.CANCELLED) || local.brokerOrderId().isEmpty()
                || local.brokerCorrelationId().isEmpty()) return null;
        if (observed.orders().stream().anyMatch(order -> switch (order.status()) {
            case FILLED, CANCELLED, REJECTED -> false;
            default -> true;
        })) return null;
        var matches = observed.orders().stream()
                .filter(order -> order.brokerOrderId().equals(local.brokerOrderId().orElseThrow())).toList();
        if (matches.size() != 1) return null;
        var broker = matches.getFirst();
        var command = local.command();
        var expectedStatus = state == OrderState.FILLED ? TradingReadTypes.OrderStatus.FILLED : TradingReadTypes.OrderStatus.CANCELLED;
        if (broker.status() != expectedStatus || broker.filledQuantity() == 0 || broker.pendingQuantity() != 0
                || broker.cancelledQuantity() != broker.quantity() - broker.filledQuantity()
                || !broker.instrumentId().equals(command.instrumentId()) || broker.quantity() != command.quantity()
                || broker.side() != TradingReadTypes.Side.BUY || broker.product() != TradingReadTypes.Product.INTRADAY
                || broker.orderType() != TradingReadTypes.OrderType.LIMIT || broker.variety() != TradingReadTypes.Variety.REGULAR
                || broker.validity() != TradingReadTypes.Validity.DAY || !broker.correlationId().equals(local.brokerCorrelationId())
                || broker.price().compareTo(command.limitPrice().orElseThrow()) != 0 || broker.triggerPrice().signum() != 0
                || broker.disclosedQuantity() != command.disclosedQuantity()
                || broker.orderedAt().isBefore(local.createdAt()) || broker.exchangeUpdatedAt()
                        .filter(at -> !at.isBefore(broker.orderedAt()) && !at.isAfter(observed.observedAt())).isEmpty())
            return null;
        return broker;
    }

    private static EntryFills entryFills(BrokerOrder broker, Observation observed, Instant close) {
        var unique = new HashMap<String, BrokerTrade>();
        var notional = BigDecimal.ZERO;
        long units = 0;
        var lastFill = broker.orderedAt();
        var updated = broker.exchangeUpdatedAt().orElseThrow();
        for (var trade : observed.trades()) {
            if (!trade.brokerOrderId().equals(broker.brokerOrderId())) {
                if (trade.instrumentId().equals(broker.instrumentId()) && trade.product() == broker.product()) return null;
                continue;
            }
            if (!trade.instrumentId().equals(broker.instrumentId()) || trade.product() != broker.product()
                    || trade.side() != broker.side() || trade.price().signum() <= 0 || trade.price().compareTo(broker.price()) > 0
                    || trade.filledAt().isBefore(broker.orderedAt()) || trade.filledAt().isAfter(updated)
                    || !trade.filledAt().isBefore(close)
                    || (broker.exchangeOrderId().isPresent() && trade.exchangeOrderId().isPresent()
                        && !broker.exchangeOrderId().equals(trade.exchangeOrderId()))) return null;
            var previous = unique.putIfAbsent(trade.brokerTradeId(), trade);
            if (previous != null) {
                if (!previous.equals(trade)) return null;
                continue;
            }
            if (trade.quantity() > broker.filledQuantity() - units) return null;
            units += trade.quantity();
            notional = notional.add(trade.price().multiply(BigDecimal.valueOf(trade.quantity())));
            if (trade.filledAt().isAfter(lastFill)) lastFill = trade.filledAt();
        }
        return units == broker.filledQuantity() ? new EntryFills(units, notional, lastFill) : null;
    }

    private static boolean ownsOnlyReconciledUnits(Instrument instrument, BrokerPositions positions, long fills) {
        var matches = positions.net().stream().filter(row -> row.instrumentId().equals(instrument.id())
                && row.product() == TradingReadTypes.Product.INTRADAY).toList();
        return matches.size() == 1 && matches.getFirst().quantity() == fills && fills % instrument.lotSize() == 0
                && matches.getFirst().overnightQuantity() == 0
                && matches.getFirst().multiplier().compareTo(BigDecimal.ONE) == 0;
    }

    private Status review(Instant now, Instant close, Window window, Instrument instrument,
                          Optional<Tick> mark, EntryFills fills) {
        if (!now.isBefore(close)) return Status.SESSION_CLOSED_WITH_EXPOSURE;
        if (!now.isBefore(window.targetAt())) return Status.SQUARE_OFF_TARGET_MISSED;
        if (!now.isBefore(window.squareOffAt())) return Status.SQUARE_OFF_REQUIRED;
        var tick = mark.orElse(null);
        if (tick == null || !instrument.id().equals(tick.instrumentId()) || tick.lastPrice().signum() <= 0
                || !fresh(tick.receivedAt(), now) || tick.receivedAt().isBefore(fills.lastFillAt())
                || tick.exchangeTimestamp().filter(at -> fresh(at, now) && !at.isBefore(fills.lastFillAt())
                        && !at.isAfter(tick.receivedAt())).isEmpty()) return Status.UNVERIFIED;
        var marked = tick.lastPrice().multiply(BigDecimal.valueOf(fills.units()));
        if (marked.compareTo(fills.notional().multiply(STOP)) <= 0) return Status.STOP_LOSS;
        if (marked.compareTo(fills.notional().multiply(TARGET)) >= 0) return Status.TARGET;
        return Status.HOLD;
    }

    private boolean fresh(Instant at, Instant now) {
        return !at.isAfter(now) && Duration.between(at, now).compareTo(maxAge) < 0;
    }

    private static Decision unverified() { return new Decision(Status.UNVERIFIED, 0); }
}
