-- Opt-in order mutation receipts. Existing Flyway locations and histories remain valid.
CREATE TABLE trading.order_mutations (
    idempotency_key VARCHAR(128) PRIMARY KEY REFERENCES trading.order_idempotency(idempotency_key),
    order_id UUID NOT NULL REFERENCES trading.orders(order_id),
    order_version BIGINT NOT NULL CHECK (order_version >= 0),
    broker_order_id VARCHAR(128) NOT NULL CHECK (broker_order_id ~ '^[A-Za-z0-9][A-Za-z0-9_.:-]{0,127}$'),
    approval_id UUID NOT NULL,
    claimed_at TIMESTAMPTZ NOT NULL CHECK (isfinite(claimed_at)),
    closed_at TIMESTAMPTZ CHECK (closed_at IS NULL OR (isfinite(closed_at) AND closed_at >= claimed_at)),
    reconciliation_id UUID UNIQUE REFERENCES trading.reconciliation_decisions(reconciliation_id),
    status VARCHAR(16) NOT NULL CHECK (status IN ('PENDING','RISK_DENIED','BROKER_REJECTED','APPLIED','SUPERSEDED')),
    command_kind VARCHAR(8) NOT NULL CHECK (command_kind IN ('MODIFY','CANCEL')),
    order_type VARCHAR(16),
    quantity BIGINT,
    limit_price NUMERIC CHECK (limit_price IS NULL OR (limit_price >= 0 AND limit_price < 'Infinity'::numeric)),
    trigger_price NUMERIC CHECK (trigger_price IS NULL OR (trigger_price >= 0 AND trigger_price < 'Infinity'::numeric)),
    disclosed_quantity BIGINT,
    validity VARCHAR(24),
    original_order_type VARCHAR(16) NOT NULL CHECK (original_order_type IN ('MARKET','LIMIT','STOP_LIMIT','STOP_MARKET')),
    original_quantity BIGINT NOT NULL CHECK (original_quantity > 0),
    original_limit_price NUMERIC CHECK (original_limit_price IS NULL OR (original_limit_price >= 0 AND original_limit_price < 'Infinity'::numeric)),
    original_trigger_price NUMERIC CHECK (original_trigger_price IS NULL OR (original_trigger_price >= 0 AND original_trigger_price < 'Infinity'::numeric)),
    original_disclosed_quantity BIGINT NOT NULL CHECK (original_disclosed_quantity BETWEEN 0 AND original_quantity),
    original_validity VARCHAR(24) NOT NULL CHECK (original_validity IN ('DAY','IMMEDIATE_OR_CANCEL','TIME_TO_LIVE')),
    CHECK ((status = 'PENDING') = (closed_at IS NULL)),
    CHECK ((status IN ('APPLIED','SUPERSEDED')) = (reconciliation_id IS NOT NULL)),
    CHECK (
        (command_kind = 'CANCEL' AND order_type IS NULL AND quantity IS NULL AND limit_price IS NULL
            AND trigger_price IS NULL AND disclosed_quantity IS NULL AND validity IS NULL)
        OR (command_kind = 'MODIFY' AND order_type IS NOT NULL
            AND order_type IN ('MARKET','LIMIT','STOP_LIMIT','STOP_MARKET')
            AND quantity IS NOT NULL AND quantity > 0 AND disclosed_quantity IS NOT NULL
            AND disclosed_quantity BETWEEN 0 AND quantity AND validity IS NOT NULL
            AND validity IN ('DAY','IMMEDIATE_OR_CANCEL','TIME_TO_LIVE'))
    )
);

CREATE UNIQUE INDEX order_mutations_pending_per_order
    ON trading.order_mutations (order_id) WHERE status = 'PENDING';

CREATE FUNCTION trading.order_mutation_finalize_only()
RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP = 'DELETE' THEN
        RAISE EXCEPTION 'ORDER_MUTATION_RECEIPT_IMMUTABLE';
    END IF;
    IF OLD.status <> 'PENDING' OR NEW.status = 'PENDING'
        OR (to_jsonb(OLD) - 'status' - 'closed_at' - 'reconciliation_id')
            IS DISTINCT FROM (to_jsonb(NEW) - 'status' - 'closed_at' - 'reconciliation_id')
    THEN
        RAISE EXCEPTION 'ORDER_MUTATION_RECEIPT_IMMUTABLE';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER order_mutation_finalize_only
    BEFORE UPDATE OR DELETE ON trading.order_mutations
    FOR EACH ROW EXECUTE FUNCTION trading.order_mutation_finalize_only();
