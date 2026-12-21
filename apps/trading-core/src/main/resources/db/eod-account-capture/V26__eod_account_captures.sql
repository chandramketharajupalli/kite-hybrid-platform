-- Opt-in EOD account capture with separate inventory and position details.
CREATE TABLE trading.eod_account_captures (
    account_id UUID NOT NULL,
    session_id UUID NOT NULL,
    trading_date DATE NOT NULL CHECK (isfinite(trading_date)),
    calendar_fingerprint CHAR(64) NOT NULL CHECK (calendar_fingerprint ~ '^[0-9a-f]{64}$'),
    captured_at TIMESTAMPTZ NOT NULL CHECK (isfinite(captured_at)),
    owned_entry_count INTEGER NOT NULL CHECK (owned_entry_count > 0),
    PRIMARY KEY (account_id, session_id, trading_date)
);

CREATE TABLE trading.eod_account_owned_entries (
    account_id UUID NOT NULL,
    session_id UUID NOT NULL,
    trading_date DATE NOT NULL,
    entry_order_id UUID NOT NULL REFERENCES trading.orders(order_id),
    PRIMARY KEY (account_id, session_id, trading_date, entry_order_id),
    FOREIGN KEY (account_id, session_id, trading_date)
        REFERENCES trading.eod_account_captures(account_id, session_id, trading_date)
);

CREATE TABLE trading.eod_account_positions (
    account_id UUID NOT NULL,
    session_id UUID NOT NULL,
    trading_date DATE NOT NULL,
    entry_order_id UUID NOT NULL,
    instrument_id UUID NOT NULL,
    entry_version BIGINT NOT NULL CHECK (entry_version >= 0),
    opened_units BIGINT NOT NULL CHECK (opened_units > 0),
    initial_idempotency_key VARCHAR(128) NOT NULL CHECK (initial_idempotency_key ~ '^[A-Za-z0-9][A-Za-z0-9_.:-]{0,127}$'),
    initial_quantity BIGINT NOT NULL CHECK (initial_quantity > 0),
    initial_limit_price NUMERIC NOT NULL CHECK (initial_limit_price > 0 AND initial_limit_price < 'Infinity'::numeric),
    initial_disclosed_quantity BIGINT NOT NULL CHECK (initial_disclosed_quantity BETWEEN 0 AND initial_quantity),
    PRIMARY KEY (account_id, session_id, trading_date, entry_order_id),
    UNIQUE (account_id, session_id, trading_date, instrument_id),
    FOREIGN KEY (account_id, session_id, trading_date, entry_order_id)
        REFERENCES trading.eod_account_owned_entries(account_id, session_id, trading_date, entry_order_id)
);

CREATE FUNCTION trading.eod_account_capture_append_only()
RETURNS trigger LANGUAGE plpgsql SET search_path = pg_catalog AS $$
BEGIN
    RAISE EXCEPTION 'EOD_ACCOUNT_CAPTURE_IMMUTABLE';
END;
$$;

CREATE TRIGGER eod_account_captures_append_only
    BEFORE UPDATE OR DELETE OR TRUNCATE ON trading.eod_account_captures
    FOR EACH STATEMENT EXECUTE FUNCTION trading.eod_account_capture_append_only();

CREATE TRIGGER eod_account_owned_entries_append_only
    BEFORE UPDATE OR DELETE OR TRUNCATE ON trading.eod_account_owned_entries
    FOR EACH STATEMENT EXECUTE FUNCTION trading.eod_account_capture_append_only();

CREATE TRIGGER eod_account_positions_append_only
    BEFORE UPDATE OR DELETE OR TRUNCATE ON trading.eod_account_positions
    FOR EACH STATEMENT EXECUTE FUNCTION trading.eod_account_capture_append_only();

REVOKE ALL ON TABLE trading.eod_account_captures, trading.eod_account_owned_entries,
    trading.eod_account_positions FROM PUBLIC;
REVOKE ALL ON FUNCTION trading.eod_account_capture_append_only() FROM PUBLIC;
