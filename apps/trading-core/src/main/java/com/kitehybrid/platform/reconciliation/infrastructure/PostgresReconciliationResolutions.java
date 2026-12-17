package com.kitehybrid.platform.reconciliation.infrastructure;

import com.kitehybrid.platform.shared.domain.Identifiers.OrderId;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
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

    private static final String EXACT_RECEIPT = """
            SELECT EXISTS (
                SELECT 1 FROM trading.reconciliation_decisions adverse WHERE adverse.reconciliation_id = ?
                AND EXISTS (SELECT 1 %s
                  AND receipt.recovery_decision_id=? AND receipt.order_id=? AND receipt.recovered_order_version=?)
            )
            """.formatted(RECEIPT_EVIDENCE);

    private static final String INSERT_RECEIPT = """
            INSERT INTO trading.reconciliation_resolutions (
                adverse_decision_id, recovery_decision_id, order_id, recovered_order_version, broker_order_id)
            SELECT adverse.reconciliation_id, recovered.reconciliation_id, o.order_id, o.version, o.broker_order_id
            FROM trading.reconciliation_decisions adverse
            JOIN trading.reconciliation_decisions recovered ON recovered.reconciliation_id = ?
            JOIN trading.orders o ON o.order_id = adverse.order_id
            WHERE adverse.reconciliation_id = ? AND o.order_id = ? AND o.version = ?
              AND o.version > 0 AND recovered.local_version = o.version - 1
              AND o.state = recovered.state_after AND o.broker_order_id IS NOT NULL
              AND recovered.observed_at <= clock_timestamp()
              AND %s
            ON CONFLICT (adverse_decision_id) DO NOTHING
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
    private final TransactionTemplate transaction;

    public PostgresReconciliationResolutions(JdbcTemplate jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc);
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
            var id = orderId.value();
            var locked = jdbc.query("SELECT order_id FROM trading.orders WHERE order_id=? FOR UPDATE",
                    (row, ignored) -> row.getObject("order_id", UUID.class), id);
            if (!locked.equals(List.of(id))) return false;
            if (Boolean.TRUE.equals(jdbc.queryForObject(EXACT_RECEIPT, Boolean.class,
                    adverseDecisionId, recoveryDecisionId, id, recoveredOrderVersion))) return true;

            int inserted = jdbc.update(INSERT_RECEIPT, recoveryDecisionId, adverseDecisionId, id, recoveredOrderVersion);
            if (inserted > 1) throw new IllegalStateException("Reconciliation resolution write returned multiple rows");
            return inserted == 1;
        }));
    }

    /** Uses the caller's read-only readiness transaction. */
    public static boolean conflictsClear(JdbcTemplate jdbc, boolean resolutionProfile) {
        return Boolean.TRUE.equals(jdbc.queryForObject(resolutionProfile ? RESOLUTIONS_CLEAR : LEGACY_CLEAR, Boolean.class));
    }
}
