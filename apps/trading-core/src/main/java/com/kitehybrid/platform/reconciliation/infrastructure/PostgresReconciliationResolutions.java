package com.kitehybrid.platform.reconciliation.infrastructure;

import com.kitehybrid.platform.reconciliation.infrastructure.PostgresReconciliationResolutionProvisioner.Scope;
import com.kitehybrid.platform.shared.domain.Identifiers.OrderId;
import java.util.Objects;
import java.util.UUID;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/** Explicit V23 resolution writer and read-only readiness evidence. */
public final class PostgresReconciliationResolutions {
    private static final String ADVERSE_OUTCOMES =
            "'AMBIGUOUS','CONFLICT','BROKER_ORDER_MISSING','BROKER_STATE_UNAVAILABLE'";

    private static final String VERIFIED_RECOVERY = """
            adverse.outcome IN (%s)
            AND adverse.state_before = 'SUBMITTING' AND adverse.state_after = 'SUBMITTING'
            AND recovered.outcome = 'ADVANCED' AND recovered.reason = 'VERIFIED_CORRELATION_RECOVERED'
            AND recovered.state_before = 'SUBMITTING' AND recovered.state_after = 'SUBMITTED'
            AND recovered.order_id = adverse.order_id AND recovered.local_version = adverse.local_version
            AND recovered.observed_at >= adverse.observed_at
            """.formatted(ADVERSE_OUTCOMES);

    private static final String RECEIPT_EVIDENCE = """
            FROM trading.reconciliation_resolutions receipt
            JOIN trading.reconciliation_decisions recovered ON recovered.reconciliation_id = receipt.recovery_decision_id
            JOIN trading.orders o ON o.order_id = receipt.order_id
            WHERE receipt.adverse_decision_id = adverse.reconciliation_id
              AND receipt.order_id = adverse.order_id
              AND receipt.recovered_order_version - 1 = recovered.local_version
              AND receipt.recorded_at >= recovered.observed_at
              AND o.version >= receipt.recovered_order_version
              AND (o.version > receipt.recovered_order_version OR o.state = recovered.state_after)
              AND o.broker_order_id = receipt.broker_order_id
              AND %s
            """.formatted(VERIFIED_RECOVERY);

    private static final String LEGACY_CLEAR = """
            SELECT NOT EXISTS (SELECT 1 FROM trading.reconciliation_decisions adverse
              WHERE adverse.outcome IN (%s))
            """.formatted(ADVERSE_OUTCOMES);

    private static final String RESOLUTIONS_CLEAR = """
            SELECT NOT EXISTS (SELECT 1 FROM trading.reconciliation_decisions adverse
              WHERE adverse.outcome IN (%s)
              AND NOT EXISTS (SELECT 1 %s))
            """.formatted(ADVERSE_OUTCOMES, RECEIPT_EVIDENCE);

    private final JdbcTemplate jdbc;
    private final Scope scope;
    private final TransactionTemplate transaction;

    public PostgresReconciliationResolutions(JdbcTemplate jdbc, Scope scope) {
        this.jdbc = Objects.requireNonNull(jdbc);
        this.scope = Objects.requireNonNull(scope);
        var manager = new DataSourceTransactionManager(Objects.requireNonNull(jdbc.getDataSource()));
        manager.setRollbackOnCommitFailure(true);
        transaction = new TransactionTemplate(manager);
        transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        transaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        transaction.setTimeout(5);
    }

    /** Records one explicit resolution, or confirms an existing exact receipt without writing another row. */
    public boolean resolve(OrderId orderId, long recoveredOrderVersion, UUID adverseDecisionId,
                           UUID recoveryDecisionId) {
        Objects.requireNonNull(orderId);
        Objects.requireNonNull(adverseDecisionId);
        Objects.requireNonNull(recoveryDecisionId);
        if (recoveredOrderVersion <= 0 || adverseDecisionId.equals(recoveryDecisionId)) return false;

        return Boolean.TRUE.equals(transaction.execute(status -> {
            boolean writerMatches = Boolean.TRUE.equals(jdbc.execute((ConnectionCallback<Boolean>) connection ->
                    PostgresReconciliationResolutionProvisioner.writerSessionMatches(connection, scope)));
            if (!writerMatches) return false;
            return Boolean.TRUE.equals(jdbc.queryForObject(
                    "SELECT trading.resolve_reconciliation_audit(?::uuid, ?::bigint, ?::uuid, ?::uuid)",
                    Boolean.class, orderId.value(), recoveredOrderVersion, adverseDecisionId, recoveryDecisionId));
        }));
    }

    /** Uses the caller's read-only readiness transaction. */
    public static boolean conflictsClear(JdbcTemplate jdbc, boolean resolutionProfile) {
        return Boolean.TRUE.equals(jdbc.queryForObject(resolutionProfile ? RESOLUTIONS_CLEAR : LEGACY_CLEAR, Boolean.class));
    }
}
