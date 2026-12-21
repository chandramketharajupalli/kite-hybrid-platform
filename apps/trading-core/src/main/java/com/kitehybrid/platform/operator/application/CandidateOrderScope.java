package com.kitehybrid.platform.operator.application;

import com.kitehybrid.platform.operator.application.CandidateOrderLifecycle.AccountApproval;
import com.kitehybrid.platform.operator.application.CandidateOrderLifecycle.AccountApprovals;
import com.kitehybrid.platform.operator.application.CandidateOrderLifecycle.AccountRequest;
import com.kitehybrid.platform.operator.application.CandidateOrderLifecycle.Candidate;
import com.kitehybrid.platform.operator.application.CandidateOrderLifecycle.Operation;
import com.kitehybrid.platform.order.application.OrderMutationService;
import com.kitehybrid.platform.order.application.OrderMutationStore.Attempt;
import com.kitehybrid.platform.order.application.OrderRepository;
import com.kitehybrid.platform.order.domain.OrderRecord;
import com.kitehybrid.platform.order.domain.command.CancelOrder;
import com.kitehybrid.platform.order.domain.command.ModifyOrder;
import com.kitehybrid.platform.order.domain.command.OrderCommand;
import com.kitehybrid.platform.order.domain.command.OrderCommandValidationException;
import com.kitehybrid.platform.shared.application.ExecutionSession;
import com.kitehybrid.platform.shared.domain.Identifiers.OrderId;
import java.time.Clock;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;

/** Shared account, session and exact-order checks for a candidate's Java commands. */
final class CandidateOrderScope {
    private final Candidate candidate;
    private final OrderRepository orders;
    private final ExecutionSession session;
    private final AccountApprovals approvals;
    private final Clock clock;

    CandidateOrderScope(Candidate candidate, OrderRepository orders, ExecutionSession session,
                        AccountApprovals approvals, Clock clock) {
        this.candidate = Objects.requireNonNull(candidate);
        this.orders = Objects.requireNonNull(orders);
        this.session = Objects.requireNonNull(session);
        this.approvals = Objects.requireNonNull(approvals);
        this.clock = Objects.requireNonNull(clock);
    }

    Attempt modify(OrderMutationService mutations, ModifyOrder command) {
        return modify(mutations, command, () -> {});
    }

    Attempt modify(OrderMutationService mutations, ModifyOrder command, Runnable requireReview) {
        requireCandidate(command.orderId());
        var request = Optional.<OrderCommand>of(command);
        var before = current();
        Consumer<OrderRecord> fence = order -> {
            requireSameOrder(before, order);
            authorize(order, Operation.MODIFY, request);
            requireReview.run();
        };
        fence.accept(before);
        return mutations.modify(command, fence);
    }

    Attempt cancel(OrderMutationService mutations, CancelOrder command) {
        requireCandidate(command.orderId());
        var request = Optional.<OrderCommand>of(command);
        var before = current();
        authorize(before, Operation.CANCEL, request);
        return mutations.cancel(command, order -> {
            requireSameOrder(before, order);
            authorize(order, Operation.CANCEL, request);
        });
    }

    OrderRecord current() {
        requireSession();
        return orders.find(candidate.orderId()).orElseThrow(() -> denied("CANDIDATE_ORDER_NOT_FOUND"));
    }

    void authorize(OrderRecord order, Operation operation, Optional<OrderCommand> command) {
        requireCandidate(order.id());
        if (!matchesCandidateTerms(candidate, order)) throw denied("CANDIDATE_SCOPE_CHANGED");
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

    static boolean matchesCandidateTerms(Candidate candidate, OrderRecord order) {
        var initial = candidate.initialTerms();
        var stored = order.command();
        return order.id().equals(candidate.orderId()) && stored.idempotencyKey().equals(initial.idempotencyKey())
                && stored.instrumentId().equals(initial.instrumentId()) && stored.side() == initial.side()
                && stored.product() == initial.product() && stored.orderType() == initial.orderType()
                && stored.validity() == initial.validity() && stored.variety() == initial.variety();
    }

    void requireSession() {
        try {
            if (session.executionIdentity().filter(candidate.sessionId()::equals).isPresent()) return;
        } catch (RuntimeException unavailable) {
            throw denied("CANDIDATE_SESSION_UNAVAILABLE");
        }
        throw denied("CANDIDATE_SESSION_CHANGED");
    }

    static void requireSameOrder(OrderRecord expected, OrderRecord current) {
        if (!expected.equals(current)) throw denied("CANDIDATE_ORDER_VERSION_CHANGED");
    }

    private void requireCandidate(OrderId orderId) {
        if (!candidate.orderId().equals(orderId)) throw denied("CANDIDATE_ORDER_MISMATCH");
    }

    private static OrderCommandValidationException denied(String reason) {
        return new OrderCommandValidationException(reason);
    }
}
