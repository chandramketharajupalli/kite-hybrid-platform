package com.kitehybrid.platform.order.application;

import com.kitehybrid.platform.broker.domain.read.BrokerTrade;
import com.kitehybrid.platform.order.domain.OrderRecord;
import com.kitehybrid.platform.order.domain.command.CancelOrder;
import com.kitehybrid.platform.order.domain.command.ModifyOrder;
import com.kitehybrid.platform.order.domain.command.OrderCommand;
import com.kitehybrid.platform.reconciliation.domain.ReconciliationDecision;
import com.kitehybrid.platform.shared.domain.Identifiers.OrderId;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** Durable authority for a single outstanding mutation on an order. */
public interface OrderMutationStore {
    enum Status { PENDING, RISK_DENIED, BROKER_REJECTED, APPLIED, SUPERSEDED }

    record Attempt(OrderCommand command, OrderId orderId, long orderVersion, String brokerOrderId,
                   UUID approvalId, Instant claimedAt, Status status) {
        public Attempt {
            Objects.requireNonNull(command);
            Objects.requireNonNull(orderId);
            Objects.requireNonNull(approvalId);
            Objects.requireNonNull(claimedAt);
            Objects.requireNonNull(status);
            boolean orderMatches = switch (command) {
                case ModifyOrder modify -> modify.orderId().equals(orderId);
                case CancelOrder cancel -> cancel.orderId().equals(orderId);
                default -> false;
            };
            if (!orderMatches || orderVersion < 0 || brokerOrderId == null
                    || !brokerOrderId.matches("[A-Za-z0-9][A-Za-z0-9_.:-]{0,127}")) {
                throw new IllegalArgumentException("Invalid order mutation attempt");
            }
        }

        public String key() { return command.idempotencyKey(); }
    }

    record Claim(Attempt attempt, boolean dispatch) {
        public Claim {
            Objects.requireNonNull(attempt);
            if (dispatch && attempt.status() != Status.PENDING)
                throw new IllegalArgumentException("Invalid dispatch claim");
        }
    }

    Optional<Attempt> find(String key);

    /** Verify the exact order and commit the claim before granting the exclusive dispatch right. */
    Claim claim(OrderRecord expected, Attempt proposed, Runnable recheck);

    /** Close only a definitive pre-dispatch denial or broker rejection. */
    boolean closeWithoutChange(Attempt expected, Status terminal, Instant now);

    /** Atomically apply verified order terms, lifecycle, fill audit and mutation resolution. */
    boolean reconcile(Attempt expected, OrderRecord before, OrderRecord after, Status terminal,
                      ReconciliationDecision decision, List<BrokerTrade> fills);
}
