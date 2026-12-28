package com.kitehybrid.platform.orb.application;

import com.kitehybrid.platform.broker.domain.read.BrokerOrder;
import com.kitehybrid.platform.broker.domain.read.BrokerPosition;
import com.kitehybrid.platform.broker.domain.read.BrokerPositions;
import com.kitehybrid.platform.broker.domain.read.BrokerTrade;
import com.kitehybrid.platform.broker.domain.read.TradingReadTypes;
import com.kitehybrid.platform.instrument.domain.Instrument;
import com.kitehybrid.platform.instrument.domain.InstrumentSnapshot;
import com.kitehybrid.platform.marketdata.domain.Tick;
import com.kitehybrid.platform.orb.application.NiftyOrbAccountCapture.Capture;
import com.kitehybrid.platform.orb.application.NiftyOrbAccountCapture.Entitlement;
import com.kitehybrid.platform.orb.application.NiftyOrbRuntime.Dispatch;
import com.kitehybrid.platform.orb.application.NiftyOrbSession.Fill;
import com.kitehybrid.platform.orb.application.NiftyOrbSession.Leg;
import com.kitehybrid.platform.orb.application.NiftyOrbSession.Order;
import com.kitehybrid.platform.orb.application.NiftyOrbSession.Status;
import com.kitehybrid.platform.orb.domain.NiftyOrbContractSelector;
import com.kitehybrid.platform.orb.domain.NiftyOrbEntryRisk.Scope;
import com.kitehybrid.platform.order.domain.command.OrderProduct;
import com.kitehybrid.platform.order.domain.command.OrderSide;
import com.kitehybrid.platform.order.domain.command.OrderType;
import com.kitehybrid.platform.order.domain.command.OrderValidity;
import com.kitehybrid.platform.order.domain.command.OrderVariety;
import com.kitehybrid.platform.shared.domain.Identifiers.OrderId;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import static com.kitehybrid.platform.orb.application.NiftyOrbRuntime.dispatchDenied;
import static com.kitehybrid.platform.orb.domain.NiftyOrbStrategy.OPEN;
import static com.kitehybrid.platform.orb.domain.NiftyOrbStrategy.date;
import static com.kitehybrid.platform.orb.domain.NiftyOrbStrategy.time;

/** Dedicated PAPER execution backed by the same account journal as its guarded workflow. */
public final class NiftyOrbPaperExecution implements NiftyOrbRuntime.GuardedPaperBroker {
    private static final String ORDER_PREFIX = "orb-paper-order-";
    private static final String FILL_PREFIX = "orb-paper-fill-";
    private static final LocalTime MARKET_CLOSE = LocalTime.of(15, 30);

    private final NiftyOrbSessionStore sessions;
    private final Clock clock;
    private final String accountId;
    private final Duration quoteMaxAge;

    public NiftyOrbPaperExecution(NiftyOrbSessionStore sessions, Clock clock, String paperAccountId,
                                  Duration quoteMaxAge) {
        this.sessions = Objects.requireNonNull(sessions);
        this.clock = Objects.requireNonNull(clock);
        this.accountId = Objects.requireNonNull(paperAccountId);
        this.quoteMaxAge = Objects.requireNonNull(quoteMaxAge);
        if (accountId.isBlank() || accountId.length() > 128 || !accountId.equals(accountId.strip())
                || accountId.chars().anyMatch(Character::isISOControl) || quoteMaxAge.isZero() || quoteMaxAge.isNegative()) {
            throw new IllegalArgumentException("Invalid ORB PAPER execution scope");
        }
    }

    @Override public void place(Dispatch dispatch) {
        transition(dispatch, false);
    }

    @Override public void cancel(Dispatch dispatch) {
        transition(dispatch, true);
    }

    private void transition(Dispatch dispatch, boolean cancellation) {
        var state = dispatch.claimed();
        var order = dispatch.order();
        var leg = state.orders().entrySet().stream().filter(item -> item.getValue().equals(order))
                .findFirst().orElseThrow(NiftyOrbRuntime::dispatchDenied).getKey();
        dispatch.finalCheck(() -> () -> {
            var now = clock.instant();
            if (!matchesScope(state.scope(), now) || !tradingTime(now) || !localBook(state) || state.closed()
                    || (cancellation != (dispatch.cancellation() != null))) throw dispatchDenied();
            if (cancellation) {
                if (!state.cancelClaims().contains(leg) || !order.id().equals(dispatch.cancellation().orderId())
                        || order.status() != Status.WORKING) throw dispatchDenied();
            } else if (order.status() != Status.AWAITING_ACK || state.cancelClaims().contains(leg)) {
                throw dispatchDenied();
            }
        }).run();
        dispatch.requireValidated();
        var updated = new Order(order.id(), order.command(), order.claimedAt(), order.correlationId(),
                Optional.of(orderId(order)), cancellation ? Status.CANCELLED : Status.WORKING, order.fills());
        if (!append(state, leg, updated)) throw dispatchDenied();
    }

    /** A quote may advance a local working order. An empty quote reads the durable book under an existing claim. */
    public Optional<Capture> capture(Scope scope, InstrumentSnapshot master, Optional<Tick> validatedQuote,
                                     Entitlement entitlement) {
        if (validatedQuote == null || scope == null || !accountId.equals(scope.accountId())) return Optional.empty();
        try {
            if (validatedQuote.isEmpty()) return captureOwned(scope, master, validatedQuote, entitlement);
            return sessions.tryWithAccount(accountId, () -> captureOwned(scope, master, validatedQuote, entitlement))
                    .flatMap(value -> value);
        } catch (RuntimeException unavailable) {
            return Optional.empty();
        }
    }

    private Optional<Capture> captureOwned(Scope scope, InstrumentSnapshot master, Optional<Tick> quote,
                                           Entitlement entitlement) {
        var now = clock.instant();
        if (!matchesScope(scope, now) || master == null || master.version() < 1 || master.refreshedAt().isAfter(now)
                || !scope.tradingDay().equals(date(master.refreshedAt())) || entitlement == null
                || !scope.equals(entitlement.scope()) || entitlement.observedAt() == null
                || entitlement.observedAt().isAfter(now) || !scope.tradingDay().equals(date(entitlement.observedAt()))) {
            return Optional.empty();
        }
        var state = sessions.find(accountId).orElse(null);
        if (state != null && !localBook(state)) return Optional.empty();
        if (state != null && state.scope().tradingDay().isBefore(scope.tradingDay()) && state.closed()
                && state.confirmsFlat()) state = null;
        if (state != null && (!scope.equals(state.scope())
                || !state.contract().equals(master.byId().get(state.contract().id())))) return Optional.empty();

        var original = state;
        if (quote.isPresent()) {
            var tick = quote.orElseThrow();
            var contract = master.byId().get(tick.instrumentId());
            if (!validQuote(contract, tick, now, master.refreshedAt())
                    || state != null && !state.contract().equals(contract)) return Optional.empty();
            if (state != null && !state.closed()) state = match(state, tick);
        }
        var capture = project(scope, state, entitlement, now);
        if (state != original && !sessions.compareAndSet(accountId, original.version(), state)) return Optional.empty();
        return Optional.of(capture);
    }

    private NiftyOrbSession match(NiftyOrbSession state, Tick tick) {
        for (var item : state.orders().entrySet()) {
            var leg = item.getKey();
            var order = item.getValue();
            if (order.status() != Status.WORKING || state.cancelClaims().contains(leg)) continue;
            var at = tick.exchangeTimestamp().orElseThrow();
            // An observation can spend its displayed depth only once and must follow the order's claim.
            if (!at.isAfter(order.claimedAt()) || order.fills().stream().anyMatch(fill -> !at.isAfter(fill.executedAt()))) {
                return state;
            }
            var command = order.command();
            var depth = tick.depth().orElseThrow();
            boolean buy = command.side() == OrderSide.BUY;
            var level = buy ? depth.asks().getFirst() : depth.bids().getFirst();
            int limitComparison = level.price().compareTo(command.limitPrice().orElseThrow());
            if ((buy ? limitComparison > 0 : limitComparison < 0)
                    || command.triggerPrice().filter(trigger -> tick.lastPrice().compareTo(trigger) > 0).isPresent()) {
                return state;
            }
            long remaining = command.quantity() - order.filled();
            long units = Math.min(remaining, level.quantity());
            units -= units % state.contract().lotSize();
            if (units == 0) return state;
            var fills = new ArrayList<>(order.fills());
            fills.add(new Fill(fillId(order, at), units, level.price(), at));
            var filled = new Order(order.id(), command, order.claimedAt(), order.correlationId(), order.brokerId(),
                    units == remaining ? Status.FILLED : Status.WORKING, fills);
            var next = replace(state, leg, filled);
            if (!localBook(next)) throw dispatchDenied();
            return next;
        }
        return state;
    }

    private boolean append(NiftyOrbSession state, Leg leg, Order order) {
        var next = replace(state, leg, order);
        return localBook(next) && sessions.compareAndSet(accountId, state.version(), next);
    }

    private static NiftyOrbSession replace(NiftyOrbSession state, Leg leg, Order order) {
        var orders = new EnumMap<>(state.orders());
        orders.put(leg, order);
        return new NiftyOrbSession(Math.incrementExact(state.version()), state.scope(), state.range(), state.contract(),
                state.entryTimeout(), orders, state.cancelClaims(), state.exitReason(), state.lastReview(), state.closed());
    }

    private boolean localBook(NiftyOrbSession state) {
        if (!accountId.equals(state.scope().accountId()) || state.scope().sessionId() == null
                || !NiftyOrbContractSelector.isNiftyOption(state.contract()) || !state.distinctEvidenceIds()) return false;
        long owned = state.ownedUnits();
        if (owned < 0 || state.closed() && !state.confirmsFlat()) return false;
        var ids = new HashSet<OrderId>();
        int outstanding = 0;
        for (var item : state.orders().entrySet()) {
            var leg = item.getKey();
            var order = item.getValue();
            var command = order.command();
            boolean buy = leg == Leg.ENTRY;
            boolean stop = leg == Leg.STOP;
            var contract = state.contract();
            if (!ids.add(order.id()) || !contract.id().equals(command.instrumentId())
                    || !state.scope().tradingDay().equals(date(order.claimedAt())) || !tradingTime(order.claimedAt())
                    || command.side() != (buy ? OrderSide.BUY : OrderSide.SELL)
                    || command.orderType() != (stop ? OrderType.STOP_LIMIT : OrderType.LIMIT)
                    || command.product() != OrderProduct.INTRADAY || command.validity() != OrderValidity.DAY
                    || command.variety() != OrderVariety.REGULAR || command.disclosedQuantity() != 0
                    || command.quantity() % contract.lotSize() != 0
                    || command.limitPrice().filter(p -> validPrice(p, contract)).isEmpty()
                    || stop != command.triggerPrice().isPresent()
                    || command.triggerPrice().filter(p -> !validPrice(p, contract)
                            || p.compareTo(command.limitPrice().orElseThrow()) < 0).isPresent()) return false;
            long filled = order.filled();
            if (filled > command.quantity()) return false;
            if (!order.status().terminal()) {
                outstanding++;
                if (!buy && command.quantity() - filled != owned) return false;
            }
            if (order.status() == Status.AWAITING_ACK || order.rejectedWithoutBrokerId()) {
                if (filled != 0 || order.brokerId().isPresent()) return false;
            } else if (order.brokerId().filter(orderId(order)::equals).isEmpty()
                    || (order.status() == Status.FILLED) != (filled == command.quantity()) || order.status() == Status.REJECTED) {
                return false;
            }
            var previous = order.claimedAt();
            for (var fill : order.fills()) {
                var at = fill.executedAt();
                int againstLimit = fill.price().compareTo(command.limitPrice().orElseThrow());
                if (!at.isAfter(previous) || !state.scope().tradingDay().equals(date(at)) || !tradingTime(at)
                        || !fillId(order, at).equals(fill.tradeId()) || fill.units() % contract.lotSize() != 0
                        || !validPrice(fill.price(), contract) || (buy ? againstLimit > 0 : againstLimit < 0)) return false;
                previous = at;
            }
        }
        return outstanding <= 1;
    }

    private boolean validQuote(Instrument contract, Tick tick, Instant now, Instant masterAt) {
        var at = tick.exchangeTimestamp().orElse(null);
        var depth = tick.depth().orElse(null);
        if (!NiftyOrbContractSelector.isNiftyOption(contract) || at == null || depth == null
                || depth.bids().isEmpty() || depth.asks().isEmpty() || at.isAfter(tick.receivedAt())
                || tick.receivedAt().isAfter(now) || tick.receivedAt().isBefore(masterAt)
                || Duration.between(at, now).compareTo(quoteMaxAge) > 0
                || !date(at).equals(date(now)) || !tradingTime(at) || !tradingTime(now)
                || !validPrice(tick.lastPrice(), contract)) return false;
        var bid = depth.bids().getFirst();
        var ask = depth.asks().getFirst();
        return validPrice(bid.price(), contract) && validPrice(ask.price(), contract)
                && bid.price().compareTo(ask.price()) <= 0;
    }

    private boolean matchesScope(Scope scope, Instant now) {
        return accountId.equals(scope.accountId()) && scope.sessionId() != null && date(now).equals(scope.tradingDay());
    }

    private static boolean tradingTime(Instant at) {
        var t = time(at);
        return !t.isBefore(OPEN) && t.isBefore(MARKET_CLOSE);
    }

    private static boolean validPrice(BigDecimal price, Instrument contract) {
        return price.signum() > 0 && price.remainder(contract.tickSize()).signum() == 0;
    }

    private static String orderId(Order order) {
        return ORDER_PREFIX + order.id().value();
    }

    private static String fillId(Order order, Instant at) {
        return FILL_PREFIX + order.id().value() + "-" + at.getEpochSecond() + "-" + at.getNano();
    }

    private static Capture project(Scope scope, NiftyOrbSession state, Entitlement entitlement, Instant now) {
        var orders = new ArrayList<BrokerOrder>();
        var trades = new ArrayList<BrokerTrade>();
        List<BrokerPosition> positions = List.of();
        if (state != null) {
            long bought = 0;
            long sold = 0;
            BigDecimal buyValue = BigDecimal.ZERO;
            BigDecimal sellValue = BigDecimal.ZERO;
            for (var order : state.orders().values()) {
                // An unacknowledged claim is missing evidence. Its prior legs remain observable for the post-claim guard.
                if (order.brokerId().isEmpty()) continue;
                orders.add(brokerOrder(order, now));
                var command = order.command();
                var side = side(order);
                for (var fill : order.fills()) {
                    trades.add(new BrokerTrade(fill.tradeId(), orderId(order), Optional.empty(), command.instrumentId(),
                            side, TradingReadTypes.Product.INTRADAY, fill.units(), fill.price(), fill.executedAt(),
                            Optional.empty()));
                }
                if (side == TradingReadTypes.Side.BUY) {
                    bought = Math.addExact(bought, order.filled());
                    buyValue = buyValue.add(order.filledValue());
                } else {
                    sold = Math.addExact(sold, order.filled());
                    sellValue = sellValue.add(order.filledValue());
                }
            }
            if (bought != 0 || sold != 0) {
                var buy = new BrokerPosition.SideTotals(bought, average(buyValue, bought), buyValue);
                var sell = new BrokerPosition.SideTotals(sold, average(sellValue, sold), sellValue);
                var zero = BigDecimal.ZERO;
                positions = List.of(new BrokerPosition(state.contract().id(), TradingReadTypes.Product.INTRADAY,
                        Math.subtractExact(bought, sold), 0, BigDecimal.ONE, buy.price(), zero, zero, zero,
                        zero, zero, zero, zero, buy, sell, buy, sell));
            }
        }
        return new Capture(new NiftyOrbBrokerReview.Capture(scope, scope, true, now, now, now, now,
                orders, trades, new BrokerPositions(positions, positions)), entitlement);
    }

    private static BrokerOrder brokerOrder(Order order, Instant now) {
        var command = order.command();
        long units = order.filled();
        long remaining = command.quantity() - units;
        boolean stop = command.orderType() == OrderType.STOP_LIMIT;
        var status = switch (order.status()) {
            case WORKING -> units > 0 ? TradingReadTypes.OrderStatus.PARTIALLY_FILLED
                    : stop ? TradingReadTypes.OrderStatus.TRIGGER_PENDING : TradingReadTypes.OrderStatus.OPEN;
            case FILLED -> TradingReadTypes.OrderStatus.FILLED;
            case CANCELLED -> TradingReadTypes.OrderStatus.CANCELLED;
            default -> throw dispatchDenied();
        };
        // The immutable claim and fills carry execution times. The capture time bounds this book status.
        return new BrokerOrder(orderId(order), Optional.empty(), Optional.empty(), command.instrumentId(), side(order),
                stop ? TradingReadTypes.OrderType.STOP_LIMIT : TradingReadTypes.OrderType.LIMIT,
                TradingReadTypes.Product.INTRADAY, TradingReadTypes.Validity.DAY, TradingReadTypes.Variety.REGULAR,
                status, command.quantity(), units, order.status() == Status.WORKING ? remaining : 0,
                order.status() == Status.CANCELLED ? remaining : 0, 0, command.limitPrice().orElseThrow(),
                command.triggerPrice().orElse(BigDecimal.ZERO), average(order.filledValue(), units), order.claimedAt(),
                Optional.empty(), Optional.of(order.correlationId()), Optional.of(now));
    }

    private static TradingReadTypes.Side side(Order order) {
        return order.command().side() == OrderSide.BUY ? TradingReadTypes.Side.BUY : TradingReadTypes.Side.SELL;
    }

    private static BigDecimal average(BigDecimal value, long units) {
        return units == 0 ? BigDecimal.ZERO : value.divide(BigDecimal.valueOf(units), 8, RoundingMode.HALF_EVEN);
    }
}
