package com.kitehybrid.platform.operator.application;

import com.kitehybrid.platform.shared.domain.Identifiers.OrderId;
import java.util.UUID;

/** Explicit operator action for a single adverse audit and its verified recovery. */
@FunctionalInterface
public interface ReconciliationAuditResolver {
    boolean resolve(OrderId orderId, long recoveredOrderVersion, UUID adverseDecisionId, UUID recoveryDecisionId);
}
