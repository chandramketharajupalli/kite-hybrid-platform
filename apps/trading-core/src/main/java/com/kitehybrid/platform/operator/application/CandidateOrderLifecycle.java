package com.kitehybrid.platform.operator.application;

import com.kitehybrid.platform.order.application.OrderMutationReconciler;
import com.kitehybrid.platform.order.application.OrderMutationService;
import com.kitehybrid.platform.order.application.OrderMutationStore.Attempt;
import com.kitehybrid.platform.order.application.OrderRepository;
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
import com.kitehybrid.platform.reconciliation.application.OrderReconciliationService;
import com.kitehybrid.platform.reconciliation.domain.ReconciliationDecision;
import com.kitehybrid.platform.shared.application.ExecutionSession;
import com.kitehybrid.platform.shared.domain.Identifiers.OrderId;
import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** Explicit in-process composition for one Java-reviewed intraday LIMIT candidate. */
public final class CandidateOrderLifecycle {
    public enum Operation { PLACE, MODIFY, CANCEL, RECONCILE_PLACEMENT, RECONCILE_MUTATION }

    public record Candidate(UUID accountId, UUID sessionId, OrderId orderId, PlaceOrder initialTerms) {
        public Candidate {
            Objects.requireNonNull(accountId);
            Objects.requireNonNull(sessionId);
            Objects.requireNonNull(orderId);
            Objects.requireNonNull(initialTerms);
            if (initialTerms.orderType() != OrderType.LIMIT || initialTerms.product() != OrderProduct.INTRADAY
                    || initialTerms.validity() != OrderValidity.DAY || initialTerms.variety() != OrderVariety.REGULAR
                    || initialTerms.limitPrice().filter(price -> price.signum() > 0).isEmpty()
                    || initialTerms.triggerPrice().isPresent()) throw denied("CANDIDATE_TERMS_UNSUPPORTED");
        }
    }

    /** Exact candidate, order version and requested operation requiring account approval. */
    public record AccountRequest(Candidate candidate, OrderRecord order, Operation operation,
                                 Optional<OrderCommand> command) {
        public AccountRequest {
            Objects.requireNonNull(candidate);
            Objects.requireNonNull(order);
            Objects.requireNonNull(operation);
            Objects.requireNonNull(command);
        }
    }

    public record AccountApproval(AccountRequest request, Instant observedAt, Instant expiresAt) {
        public AccountApproval {
            Objects.requireNonNull(request);
            Objects.requireNonNull(observedAt);
            Objects.requireNonNull(expiresAt);
            if (!observedAt.isBefore(expiresAt)) throw new IllegalArgumentException("Invalid account approval interval");
        }
    }

    @FunctionalInterface
    public interface AccountApprovals {
        /** Read a current Java-owned approval from a local source, including revocation. */
        Optional<AccountApproval> approve(AccountRequest request);
    }

    private final Candidate candidate;
    private final OrderRepository orders;
    private final ExecutionSession session;
    private final AccountApprovals approvals;
    private final OperatorExecutionService placement;
    private final OrderReconciliationService placementReconciliation;
    private final OrderMutationService mutations;
    private final OrderMutationReconciler mutationReconciliation;
    private final Clock clock;

    public CandidateOrderLifecycle(Candidate candidate, OrderRepository orders, ExecutionSession session,
                                   AccountApprovals approvals, OperatorExecutionService placement,
                                   OrderReconciliationService placementReconciliation, OrderMutationService mutations,
                                   OrderMutationReconciler mutationReconciliation, Clock clock) {
        this.candidate = Objects.requireNonNull(candidate);
        this.orders = Objects.requireNonNull(orders);
        this.session = Objects.requireNonNull(session);
        this.approvals = Objects.requireNonNull(approvals);
        this.placement = Objects.requireNonNull(placement);
        this.placementReconciliation = Objects.requireNonNull(placementReconciliation);
        this.mutations = Objects.requireNonNull(mutations);
        this.mutationReconciliation = Objects.requireNonNull(mutationReconciliation);
        this.clock = Objects.requireNonNull(clock);
    }

    /** Submit the exact persisted, separately armed candidate, or return its committed placement state. */
    public OrderRecord place() {
        var order = current();
        var command = Optional.<OrderCommand>of(candidate.initialTerms());
        authorize(order, Operation.PLACE, command);
        return switch (order.state()) {
            case RISK_APPROVED -> {
                if (!order.command().equals(candidate.initialTerms())) throw denied("CANDIDATE_TERMS_CHANGED");
                yield placement.execute(candidate.orderId(), approved -> {
                    requireSameOrder(order, approved);
                    authorize(approved, Operation.PLACE, command);
                });
            }
            case SUBMITTING, SUBMITTED, ACKNOWLEDGED, OPEN, PARTIALLY_FILLED, FILLED, CANCEL_PENDING, CANCELLED, FAILED -> order;
            case REJECTED -> {
                if (order.brokerOrderId().isEmpty()) throw denied("CANDIDATE_PLACEMENT_NOT_APPROVED");
                yield order;
            }
            default -> throw denied("CANDIDATE_PLACEMENT_NOT_APPROVED");
        };
    }

    public ReconciliationDecision reconcilePlacement() {
        requireSession();
        return placementReconciliation.reconcile(candidate.orderId(), order -> {
            if (order.state() != OrderState.SUBMITTING && order.state() != OrderState.SUBMITTED
                    && order.state() != OrderState.ACKNOWLEDGED) throw denied("CANDIDATE_PLACEMENT_NOT_PENDING");
            authorize(order, Operation.RECONCILE_PLACEMENT, Optional.empty());
        });
    }

    public Attempt modify(ModifyOrder command) {
        requireCandidate(command.orderId());
        var request = Optional.<OrderCommand>of(command);
        var before = current();
        authorize(before, Operation.MODIFY, request);
        return mutations.modify(command, order -> {
            requireSameOrder(before, order);
            authorize(order, Operation.MODIFY, request);
        });
    }

    public Attempt cancel(CancelOrder command) {
        requireCandidate(command.orderId());
        var request = Optional.<OrderCommand>of(command);
        var before = current();
        authorize(before, Operation.CANCEL, request);
        return mutations.cancel(command, order -> {
            requireSameOrder(before, order);
            authorize(order, Operation.CANCEL, request);
        });
    }

    public Attempt reconcileMutation(String key, OrderMutationReconciler.Observation evidence) {
        authorize(current(), Operation.RECONCILE_MUTATION, Optional.empty());
        return mutationReconciliation.reconcile(candidate.orderId(), key, evidence,
                order -> authorize(order, Operation.RECONCILE_MUTATION, Optional.empty()));
    }

    private OrderRecord current() {
        requireSession();
        return orders.find(candidate.orderId()).orElseThrow(() -> denied("CANDIDATE_ORDER_NOT_FOUND"));
    }

    private void authorize(OrderRecord order, Operation operation, Optional<OrderCommand> command) {
        requireCandidate(order.id());
        var initial = candidate.initialTerms();
        var stored = order.command();
        if (!stored.idempotencyKey().equals(initial.idempotencyKey()) || !stored.instrumentId().equals(initial.instrumentId())
                || stored.side() != initial.side() || stored.product() != initial.product()
                || stored.orderType() != initial.orderType() || stored.validity() != initial.validity()
                || stored.variety() != initial.variety()) throw denied("CANDIDATE_SCOPE_CHANGED");
        requireSession();

        var request = new AccountRequest(candidate, order, operation, command);
        AccountApproval approval;
        try {
            approval = approvals.approve(request).orElseThrow();
        } catch (RuntimeException unavailable) {
            throw denied("CANDIDATE_ACCOUNT_APPROVAL_UNAVAILABLE");
        }
        var now = clock.instant();
        if (!approval.request().equals(request) || approval.observedAt().isBefore(order.updatedAt())
                || approval.observedAt().isAfter(now) || !now.isBefore(approval.expiresAt()))
            throw denied("CANDIDATE_ACCOUNT_APPROVAL_INVALID");
        requireSession();
    }

    private void requireCandidate(OrderId orderId) {
        if (!candidate.orderId().equals(orderId)) throw denied("CANDIDATE_ORDER_MISMATCH");
    }

    private static void requireSameOrder(OrderRecord expected, OrderRecord current) {
        if (!expected.equals(current)) throw denied("CANDIDATE_ORDER_VERSION_CHANGED");
    }

    private void requireSession() {
        try {
            if (session.executionIdentity().filter(candidate.sessionId()::equals).isPresent()) return;
        } catch (RuntimeException unavailable) {
            throw denied("CANDIDATE_SESSION_UNAVAILABLE");
        }
        throw denied("CANDIDATE_SESSION_CHANGED");
    }

    private static OrderCommandValidationException denied(String reason) {
        return new OrderCommandValidationException(reason);
    }
}
