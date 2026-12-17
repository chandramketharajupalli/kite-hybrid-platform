-- Opt-in V23 history. Keep the default V1-V10 migration location unchanged.
CREATE TABLE trading.reconciliation_resolutions (
    adverse_decision_id UUID PRIMARY KEY REFERENCES trading.reconciliation_decisions(reconciliation_id),
    recovery_decision_id UUID NOT NULL REFERENCES trading.reconciliation_decisions(reconciliation_id),
    order_id UUID NOT NULL REFERENCES trading.orders(order_id),
    recovered_order_version BIGINT NOT NULL CHECK (recovered_order_version > 0),
    broker_order_id VARCHAR(128) NOT NULL CHECK (broker_order_id ~ '^[A-Za-z0-9][A-Za-z0-9_.:-]{0,127}$'),
    recorded_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp() CHECK (isfinite(recorded_at)),
    CHECK (adverse_decision_id <> recovery_decision_id)
);

CREATE FUNCTION trading.reconciliation_resolution_immutable()
RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'RECONCILIATION_RESOLUTION_IMMUTABLE';
END;
$$;

CREATE TRIGGER reconciliation_resolution_immutable
    BEFORE UPDATE OR DELETE ON trading.reconciliation_resolutions
    FOR EACH ROW EXECUTE FUNCTION trading.reconciliation_resolution_immutable();
