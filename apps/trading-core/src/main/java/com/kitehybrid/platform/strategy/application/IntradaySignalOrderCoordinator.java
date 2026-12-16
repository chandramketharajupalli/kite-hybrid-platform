package com.kitehybrid.platform.strategy.application;

import com.kitehybrid.platform.order.application.OrderApplicationService;
import com.kitehybrid.platform.order.domain.Signal;
import com.kitehybrid.platform.order.domain.command.OrderProduct;
import com.kitehybrid.platform.order.domain.command.OrderSide;
import com.kitehybrid.platform.order.domain.command.OrderType;
import com.kitehybrid.platform.order.domain.command.OrderValidity;
import com.kitehybrid.platform.order.domain.command.OrderVariety;
import com.kitehybrid.platform.order.domain.command.PlaceOrder;
import com.kitehybrid.platform.risk.application.RiskService;
import com.kitehybrid.platform.risk.domain.RiskDecision;
import com.kitehybrid.platform.shared.domain.Identifiers.InstrumentId;
import com.kitehybrid.platform.shared.domain.Identifiers.OrderId;
import com.kitehybrid.platform.strategy.domain.StrategyDefinition;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.BooleanSupplier;

/**
 * Pre-execution application boundary for an explicitly versioned intraday signal.
 * A future ingress must bind the signal's strategy version outside the v1 wire payload and
 * persist the immutable signal and qualification linkage. Order idempotency covers order terms.
 */
public final class IntradaySignalOrderCoordinator {
    /** Supplies Java-owned qualification and proposed order bounds for the exact requested scope. */
    @FunctionalInterface
    public interface EligibilityLookup {
        Optional<Eligibility> find(StrategyDefinition strategy, InstrumentId instrumentId);
    }

    public record Eligibility(StrategyDefinition strategy, InstrumentId instrumentId, Set<OrderSide> allowedSides,
                              int maxQuantity, BigDecimal maxNotional, BigDecimal limitPrice) {
        public Eligibility {
            Objects.requireNonNull(strategy);
            Objects.requireNonNull(instrumentId);
            allowedSides = Set.copyOf(allowedSides);
            if (allowedSides.isEmpty() || maxQuantity <= 0)
                throw new IllegalArgumentException("Invalid intraday quantity or sides");
            maxNotional = positiveMoney(maxNotional);
            limitPrice = positiveMoney(limitPrice);
        }
    }

    /** The risk decision is absent if the halt or signal age gate closes after order placement. */
    public record Proposal(OrderId orderId, Optional<RiskDecision> riskDecision) {
        public Proposal {
            Objects.requireNonNull(orderId);
            Objects.requireNonNull(riskDecision);
        }
    }

    private final EligibilityLookup eligibility;
    private final OrderApplicationService orders;
    private final RiskService risk;
    private final Clock clock;
    private final Duration maxSignalAge;
    private final BooleanSupplier halted;

    public IntradaySignalOrderCoordinator(EligibilityLookup eligibility, OrderApplicationService orders,
                                         RiskService risk, Clock clock, Duration maxSignalAge,
                                         BooleanSupplier halted) {
        this.eligibility = Objects.requireNonNull(eligibility);
        this.orders = Objects.requireNonNull(orders);
        this.risk = Objects.requireNonNull(risk);
        this.clock = Objects.requireNonNull(clock);
        this.maxSignalAge = Objects.requireNonNull(maxSignalAge);
        this.halted = Objects.requireNonNull(halted);
        if (maxSignalAge.isZero() || maxSignalAge.isNegative())
            throw new IllegalArgumentException("Positive maximum signal age required");
    }

    public Proposal propose(Signal signal) {
        Objects.requireNonNull(signal);
        requireCurrent(signal);
        if (signal.side() == Signal.Side.HOLD || signal.referencePrice().signum() <= 0)
            throw new IllegalArgumentException("INTRADAY_SIGNAL_NOT_ACTIONABLE");
        if (signal.strategyVersion().equalsIgnoreCase("legacy-v1"))
            throw new IllegalArgumentException("INTRADAY_SIGNAL_VERSION_REQUIRED");

        var strategy = new StrategyDefinition(signal.strategyId(), signal.strategyVersion());
        var profile = eligibility.find(strategy, signal.instrumentId())
                .orElseThrow(() -> new IllegalStateException("INTRADAY_SIGNAL_UNQUALIFIED"));
        if (!profile.strategy().equals(strategy) || !profile.instrumentId().equals(signal.instrumentId()))
            throw new IllegalStateException("INTRADAY_QUALIFICATION_SCOPE_MISMATCH");

        var side = signal.side() == Signal.Side.BUY ? OrderSide.BUY : OrderSide.SELL;
        var notional = profile.limitPrice().multiply(BigDecimal.valueOf(signal.quantity()));
        if (!profile.allowedSides().contains(side) || signal.quantity() > profile.maxQuantity()
                || notional.compareTo(profile.maxNotional()) > 0)
            throw new IllegalArgumentException("INTRADAY_ORDER_OUTSIDE_BOUNDS");

        // Use the immutable signal ID even if order terms or lookup results change on replay.
        var command = new PlaceOrder("intraday-signal:" + signal.id().value(), signal.instrumentId(), side,
                signal.quantity(), OrderType.LIMIT, OrderProduct.INTRADAY, OrderValidity.DAY,
                Optional.of(profile.limitPrice()), Optional.empty(), 0, OrderVariety.REGULAR);
        requireCurrent(signal);
        var order = orders.place(command);
        if (!command.equals(order.command()))
            throw new IllegalStateException("INTRADAY_ORDER_TERMS_MISMATCH");

        if (halted.getAsBoolean() || !fresh(signal)) return new Proposal(order.id(), Optional.empty());
        var decision = risk.evaluate(order.id());
        if (!order.id().equals(decision.orderId()))
            throw new IllegalStateException("INTRADAY_RISK_ORDER_MISMATCH");
        return new Proposal(order.id(), Optional.of(decision));
    }

    private void requireCurrent(Signal signal) {
        if (halted.getAsBoolean()) throw new IllegalStateException("EMERGENCY_STOP");
        if (!fresh(signal)) throw new IllegalArgumentException("INTRADAY_SIGNAL_TIME_INVALID");
    }

    private boolean fresh(Signal signal) {
        var age = Duration.between(signal.timestamp(), clock.instant());
        return !age.isNegative() && age.compareTo(maxSignalAge) <= 0;
    }

    private static BigDecimal positiveMoney(BigDecimal value) {
        var amount = Objects.requireNonNull(value).stripTrailingZeros();
        // The order's monetary columns use NUMERIC(36,18).
        if (amount.signum() <= 0 || (long) amount.precision() - amount.scale() > 18 || amount.scale() > 18)
            throw new IllegalArgumentException("Invalid intraday monetary bound");
        return amount;
    }
}
