package com.kitehybrid.platform.order.application;

import com.kitehybrid.platform.broker.domain.read.BrokerOrder;
import com.kitehybrid.platform.broker.domain.read.TradingReadTypes.OrderStatus;
import com.kitehybrid.platform.order.application.OrderMutationStore.Attempt;
import com.kitehybrid.platform.order.application.OrderMutationStore.Status;
import com.kitehybrid.platform.order.domain.OrderRecord;
import com.kitehybrid.platform.order.domain.OrderState;
import com.kitehybrid.platform.order.domain.command.CancelOrder;
import com.kitehybrid.platform.order.domain.command.ModifyOrder;
import com.kitehybrid.platform.order.domain.command.OrderCommand;
import com.kitehybrid.platform.order.domain.command.OrderCommandValidationException;
import com.kitehybrid.platform.order.domain.command.OrderProduct;
import com.kitehybrid.platform.order.domain.command.OrderType;
import com.kitehybrid.platform.order.domain.command.OrderValidity;
import com.kitehybrid.platform.order.domain.command.OrderVariety;
import com.kitehybrid.platform.order.domain.command.PlaceOrder;
import com.kitehybrid.platform.shared.domain.Identifiers.OrderId;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** Java-owned, explicitly composed mutation workflow. Dispatch acknowledgement is not an order update. */
public final class OrderMutationService {
    @FunctionalInterface
    public interface Risk {
        /** Obtain current approval for this exact command from the Java risk authority. */
        Optional<Approval> approve(OrderRecord order, OrderCommand command);
    }

    public record Approval(UUID id, OrderCommand command, long orderVersion, BrokerOrder observedOrder,
                           Instant observedAt, Instant expiresAt, long maxRemainingUnits,
                           BigDecimal maxRemainingNotional) {
        public Approval {
            Objects.requireNonNull(id);
            Objects.requireNonNull(command);
            Objects.requireNonNull(observedOrder);
            Objects.requireNonNull(observedAt);
            Objects.requireNonNull(expiresAt);
            Objects.requireNonNull(maxRemainingNotional);
            if (!observedAt.isBefore(expiresAt) || orderVersion < 0 || maxRemainingUnits < 0
                    || maxRemainingNotional.signum() < 0)
                throw new IllegalArgumentException("Invalid mutation risk approval");
        }
    }

    public enum DispatchResult { ACKNOWLEDGED, REJECTED }

    @FunctionalInterface
    public interface Dispatcher {
        /** Invoke the fence immediately before the one transport attempt. Reject only on a definitive reply. */
        DispatchResult send(OrderRecord order, OrderCommand command, Runnable beforeDispatch);
    }

    private final OrderRepository orders;
    private final OrderMutationStore attempts;
    private final OrderCommandValidator validator;
    private final Risk risk;
    private final Dispatcher dispatcher;
    private final BooleanSupplier halted;
    private final Clock clock;
    private final Duration maxEvidenceAge;

    public OrderMutationService(OrderRepository orders, OrderMutationStore attempts, OrderCommandValidator validator,
                                Risk risk, Dispatcher dispatcher, BooleanSupplier halted, Clock clock,
                                Duration maxEvidenceAge) {
        this.orders = Objects.requireNonNull(orders);
        this.attempts = Objects.requireNonNull(attempts);
        this.validator = Objects.requireNonNull(validator);
        this.risk = Objects.requireNonNull(risk);
        this.dispatcher = Objects.requireNonNull(dispatcher);
        this.halted = Objects.requireNonNull(halted);
        this.clock = Objects.requireNonNull(clock);
        this.maxEvidenceAge = Objects.requireNonNull(maxEvidenceAge);
        if (maxEvidenceAge.isNegative() || maxEvidenceAge.isZero())
            throw new IllegalArgumentException("Positive mutation evidence age required");
    }

    public Attempt modify(ModifyOrder command) { return execute(command, command.orderId(), Optional.empty()); }
    public Attempt cancel(CancelOrder command) { return execute(command, command.orderId(), Optional.empty()); }

    public Attempt modify(ModifyOrder command, Consumer<OrderRecord> candidateFence) {
        return execute(command, command.orderId(), Optional.of(candidateFence));
    }

    public Attempt cancel(CancelOrder command, Consumer<OrderRecord> candidateFence) {
        return execute(command, command.orderId(), Optional.of(candidateFence));
    }

    private Attempt execute(OrderCommand command, OrderId id, Optional<Consumer<OrderRecord>> candidateFence) {
        var replay = attempts.find(command.idempotencyKey());
        if (replay.isPresent()) {
            var existing = requireMatching(replay.orElseThrow(), command);
            candidateFence.ifPresent(fence -> fence.accept(requireOrder(id)));
            return existing;
        }

        var current = requireOrder(id);
        candidateFence.ifPresent(fence -> fence.accept(current));
        var approval = requireApproval(current, command);
        candidateFence.ifPresent(fence -> fence.accept(current));
        var proposed = new Attempt(command, id, current.version(), current.brokerOrderId().orElseThrow(),
                approval.id(), clock.instant().truncatedTo(ChronoUnit.MICROS), Status.PENDING);
        Runnable recheck = () -> {
            if (orders.find(id).filter(current::equals).isEmpty()) throw denied("ORDER_VERSION_CHANGED");
            if (!approval.id().equals(requireApproval(current, command).id()))
                throw denied("ORDER_MUTATION_APPROVAL_CHANGED");
            candidateFence.ifPresent(fence -> fence.accept(current));
        };
        var claim = attempts.claim(current, proposed, recheck);
        var attempt = requireMatching(claim.attempt(), command);
        if (!claim.dispatch()) return attempt;
        if (!proposed.equals(attempt)) throw denied("ORDER_MUTATION_CLAIM_MISMATCH");

        try {
            recheck.run();
        } catch (OrderCommandValidationException rejected) {
            return close(attempt, Status.RISK_DENIED);
        }
        var fenced = new AtomicBoolean();
        DispatchResult result;
        try {
            result = dispatcher.send(current, command, () -> {
                recheck.run();
                if (!fenced.compareAndSet(false, true)) throw denied("ORDER_MUTATION_DISPATCH_ALREADY_FENCED");
            });
        } catch (RuntimeException uncertain) {
            // A claimed operation may have reached transport. Only explicit reconciliation can resolve it.
            return attempt;
        }
        if (fenced.get() && result == DispatchResult.REJECTED) return close(attempt, Status.BROKER_REJECTED);
        return attempt;
    }

    private Attempt close(Attempt attempt, Status terminal) {
        if (!attempts.closeWithoutChange(attempt, terminal, clock.instant()))
            throw denied("ORDER_MUTATION_RESOLUTION_CONFLICT");
        return attempts.find(attempt.key()).filter(saved -> saved.status() == terminal)
                .map(saved -> requireMatching(saved, attempt.command()))
                .orElseThrow(() -> denied("ORDER_MUTATION_RESOLUTION_CONFLICT"));
    }

    private Approval requireApproval(OrderRecord current, OrderCommand command) {
        requireClearHalt();
        var terms = current.command();
        if ((current.state() != OrderState.OPEN && current.state() != OrderState.PARTIALLY_FILLED)
                || current.version() == Long.MAX_VALUE || current.brokerOrderId().isEmpty()
                || terms.orderType() != OrderType.LIMIT
                || terms.product() != OrderProduct.INTRADAY || terms.validity() != OrderValidity.DAY
                || terms.variety() != OrderVariety.REGULAR) throw denied("ORDER_MUTATION_STATE_OR_SCOPE");
        var approved = findApproval(current, command);
        var now = clock.instant();
        var snapshot = approved.observedOrder();
        if (!approved.command().equals(command) || approved.orderVersion() != current.version()
                || approved.observedAt().isBefore(current.updatedAt()) || approved.observedAt().isAfter(now)
                || Duration.between(approved.observedAt(), now).compareTo(maxEvidenceAge) > 0
                || !now.isBefore(approved.expiresAt())
                || snapshot.orderedAt().isAfter(approved.observedAt())
                || snapshot.exchangeUpdatedAt().filter(timestamp -> timestamp.isAfter(approved.observedAt())).isPresent()
                || !snapshot.brokerOrderId().equals(current.brokerOrderId().orElseThrow())
                || !current.brokerCorrelationId().equals(snapshot.correlationId())
                || !OrderMutationReconciler.matchesTerms(terms, snapshot)
                || snapshot.cancelledQuantity() != 0 || snapshot.pendingQuantity() == 0
                || snapshot.pendingQuantity() != snapshot.quantity() - snapshot.filledQuantity()
                || snapshot.status() != (current.state() == OrderState.OPEN ? OrderStatus.OPEN : OrderStatus.PARTIALLY_FILLED)) {
            throw denied("ORDER_MUTATION_RISK_NOT_CURRENT");
        }
        switch (command) {
            case ModifyOrder modify -> validateModification(current, modify, approved);
            case CancelOrder cancel -> validator.validate(cancel, current);
            default -> throw denied("ORDER_MUTATION_COMMAND_UNSUPPORTED");
        }
        requireClearHalt();
        return approved;
    }

    private Approval findApproval(OrderRecord current, OrderCommand command) {
        try {
            return risk.approve(current, command).orElseThrow();
        } catch (RuntimeException unavailable) {
            throw denied("ORDER_MUTATION_RISK_UNAVAILABLE");
        }
    }

    private void validateModification(OrderRecord current, ModifyOrder modify, Approval approval) {
        validator.validate(modify, current);
        var requested = replacement(current.command(), modify);
        long remaining = requested.quantity() - approval.observedOrder().filledQuantity();
        var price = requested.limitPrice().orElse(BigDecimal.ZERO);
        if (requested.orderType() != OrderType.LIMIT || requested.validity() != OrderValidity.DAY
                || requested.equals(current.command()) || remaining <= 0 || remaining > approval.maxRemainingUnits()
                || price.signum() <= 0
                || price.multiply(BigDecimal.valueOf(remaining)).compareTo(approval.maxRemainingNotional()) > 0)
            throw denied("ORDER_MODIFICATION_RISK_LIMIT");
    }

    private void requireClearHalt() {
        try {
            if (!halted.getAsBoolean()) return;
        } catch (RuntimeException unavailable) {
            throw denied("ORDER_MUTATION_HALT_UNAVAILABLE");
        }
        throw denied("EMERGENCY_STOP");
    }

    static PlaceOrder replacement(PlaceOrder original, ModifyOrder modify) {
        return new PlaceOrder(original.idempotencyKey(), original.instrumentId(), original.side(), modify.quantity(),
                modify.orderType(), original.product(), modify.validity(), modify.limitPrice(), modify.triggerPrice(),
                modify.disclosedQuantity(), original.variety());
    }

    private static Attempt requireMatching(Attempt saved, OrderCommand command) {
        if (!saved.command().equals(command)) throw denied("IDEMPOTENCY_CONFLICT");
        return saved;
    }

    private OrderRecord requireOrder(OrderId id) {
        return orders.find(id).orElseThrow(() -> denied("ORDER_NOT_FOUND"));
    }

    private static OrderCommandValidationException denied(String reason) {
        return new OrderCommandValidationException(reason);
    }
}
