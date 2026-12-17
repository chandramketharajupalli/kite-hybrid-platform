CREATE FUNCTION trading.resolve_reconciliation_audit(
    target_order_id uuid, target_recovered_version bigint, target_adverse_id uuid, target_recovery_id uuid
) RETURNS boolean
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, pg_temp
AS $operator_resolution$
BEGIN
    IF target_order_id IS NULL OR target_recovered_version IS NULL OR target_recovered_version <= 0
        OR target_adverse_id IS NULL OR target_recovery_id IS NULL OR target_adverse_id = target_recovery_id THEN
        RETURN false;
    END IF;

    PERFORM o.order_id FROM trading.orders AS o WHERE o.order_id = target_order_id FOR UPDATE;
    IF NOT FOUND THEN
        RETURN false;
    END IF;

    -- The order lock serializes requests for the same order and fences the current order version.
    -- On exact replay, a newer local version is allowed only while the original broker ID is retained.
    IF EXISTS (
        SELECT FROM trading.reconciliation_resolutions AS receipt
        JOIN trading.reconciliation_decisions AS adverse ON adverse.reconciliation_id = receipt.adverse_decision_id
        JOIN trading.reconciliation_decisions AS recovered ON recovered.reconciliation_id = receipt.recovery_decision_id
        JOIN trading.orders AS o ON o.order_id = receipt.order_id
        WHERE receipt.adverse_decision_id = target_adverse_id AND receipt.recovery_decision_id = target_recovery_id
          AND receipt.order_id = target_order_id AND receipt.recovered_order_version = target_recovered_version
          AND adverse.order_id = receipt.order_id AND recovered.order_id = receipt.order_id
          AND adverse.local_version = recovered.local_version
          AND recovered.local_version = receipt.recovered_order_version - 1
          AND adverse.outcome IN ('AMBIGUOUS','CONFLICT','BROKER_ORDER_MISSING','BROKER_STATE_UNAVAILABLE')
          AND adverse.state_before = 'SUBMITTING' AND adverse.state_after = 'SUBMITTING'
          AND recovered.outcome = 'ADVANCED' AND recovered.reason = 'VERIFIED_CORRELATION_RECOVERED'
          AND recovered.state_before = 'SUBMITTING' AND recovered.state_after = 'SUBMITTED'
          AND recovered.observed_at >= adverse.observed_at AND receipt.recorded_at >= recovered.observed_at
          AND o.version >= receipt.recovered_order_version
          AND (o.version > receipt.recovered_order_version OR o.state = recovered.state_after)
          AND o.broker_order_id = receipt.broker_order_id
    ) THEN
        RETURN true;
    END IF;

    INSERT INTO trading.reconciliation_resolutions (
        adverse_decision_id, recovery_decision_id, order_id, recovered_order_version, broker_order_id
    )
    SELECT adverse.reconciliation_id, recovered.reconciliation_id, o.order_id, o.version, o.broker_order_id
    FROM trading.reconciliation_decisions AS adverse
    JOIN trading.reconciliation_decisions AS recovered ON recovered.reconciliation_id = target_recovery_id
    JOIN trading.orders AS o ON o.order_id = adverse.order_id
    WHERE adverse.reconciliation_id = target_adverse_id AND o.order_id = target_order_id
      AND o.version = target_recovered_version AND recovered.order_id = adverse.order_id
      AND recovered.local_version = adverse.local_version AND recovered.local_version = o.version - 1
      AND adverse.outcome IN ('AMBIGUOUS','CONFLICT','BROKER_ORDER_MISSING','BROKER_STATE_UNAVAILABLE')
      AND adverse.state_before = 'SUBMITTING' AND adverse.state_after = 'SUBMITTING'
      AND recovered.outcome = 'ADVANCED' AND recovered.reason = 'VERIFIED_CORRELATION_RECOVERED'
      AND recovered.state_before = 'SUBMITTING' AND recovered.state_after = 'SUBMITTED'
      AND recovered.observed_at >= adverse.observed_at AND recovered.observed_at <= clock_timestamp()
      AND o.state = recovered.state_after AND o.broker_order_id IS NOT NULL
    ON CONFLICT (adverse_decision_id) DO NOTHING;

    RETURN FOUND;
END;
$operator_resolution$;
