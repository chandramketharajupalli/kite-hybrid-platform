-- Opt-in approved ownership evidence upstream of V26.
-- The trusted Java writer publishes the header, inventory and settlement pins in one transaction.
CREATE TABLE trading.eod_approved_ownership_snapshots (
    snapshot_id UUID PRIMARY KEY,
    account_id UUID NOT NULL,
    session_id UUID NOT NULL,
    trading_date DATE NOT NULL CHECK (isfinite(trading_date)),
    calendar_fingerprint CHAR(64) NOT NULL CHECK (calendar_fingerprint ~ '^[0-9a-f]{64}$'),
    captured_at TIMESTAMPTZ NOT NULL CHECK (isfinite(captured_at)),
    approved_at TIMESTAMPTZ NOT NULL CHECK (isfinite(approved_at) AND approved_at >= captured_at),
    owned_entry_count INTEGER NOT NULL CHECK (owned_entry_count > 0),
    UNIQUE (account_id, session_id, trading_date)
);

CREATE TABLE trading.eod_approved_owned_entries (
    snapshot_id UUID NOT NULL REFERENCES trading.eod_approved_ownership_snapshots(snapshot_id),
    entry_order_id UUID NOT NULL REFERENCES trading.orders(order_id),
    instrument_id UUID NOT NULL,
    initial_idempotency_key VARCHAR(128) NOT NULL CHECK (initial_idempotency_key ~ '^[A-Za-z0-9][A-Za-z0-9_.:-]{0,127}$'),
    initial_quantity BIGINT NOT NULL CHECK (initial_quantity > 0),
    initial_limit_price NUMERIC NOT NULL CHECK (initial_limit_price > 0 AND initial_limit_price < 'Infinity'::numeric),
    initial_disclosed_quantity BIGINT NOT NULL CHECK (initial_disclosed_quantity BETWEEN 0 AND initial_quantity),
    PRIMARY KEY (snapshot_id, entry_order_id),
    UNIQUE (snapshot_id, instrument_id)
);

CREATE TABLE trading.eod_approved_settlement_pins (
    snapshot_id UUID NOT NULL,
    entry_order_id UUID NOT NULL,
    settled_version BIGINT NOT NULL CHECK (settled_version >= 0),
    reconciliation_id UUID NOT NULL REFERENCES trading.reconciliation_decisions(reconciliation_id),
    filled_units BIGINT NOT NULL CHECK (filled_units > 0),
    PRIMARY KEY (snapshot_id, entry_order_id),
    UNIQUE (snapshot_id, reconciliation_id),
    FOREIGN KEY (snapshot_id, entry_order_id)
        REFERENCES trading.eod_approved_owned_entries(snapshot_id, entry_order_id)
);

CREATE FUNCTION trading.eod_approved_ownership_append_only()
RETURNS trigger LANGUAGE plpgsql SET search_path = pg_catalog AS $$
BEGIN
    RAISE EXCEPTION 'EOD_APPROVED_OWNERSHIP_IMMUTABLE';
END;
$$;

CREATE TRIGGER eod_approved_ownership_snapshots_append_only
    BEFORE UPDATE OR DELETE OR TRUNCATE ON trading.eod_approved_ownership_snapshots
    FOR EACH STATEMENT EXECUTE FUNCTION trading.eod_approved_ownership_append_only();

CREATE TRIGGER eod_approved_owned_entries_append_only
    BEFORE UPDATE OR DELETE OR TRUNCATE ON trading.eod_approved_owned_entries
    FOR EACH STATEMENT EXECUTE FUNCTION trading.eod_approved_ownership_append_only();

CREATE TRIGGER eod_approved_settlement_pins_append_only
    BEFORE UPDATE OR DELETE OR TRUNCATE ON trading.eod_approved_settlement_pins
    FOR EACH STATEMENT EXECUTE FUNCTION trading.eod_approved_ownership_append_only();

REVOKE ALL ON TABLE trading.eod_approved_ownership_snapshots, trading.eod_approved_owned_entries,
    trading.eod_approved_settlement_pins FROM PUBLIC;
REVOKE ALL ON FUNCTION trading.eod_approved_ownership_append_only() FROM PUBLIC;
