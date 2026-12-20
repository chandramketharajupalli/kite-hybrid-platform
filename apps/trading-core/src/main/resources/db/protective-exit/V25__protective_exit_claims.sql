-- Opt-in durable protective exits. Default and existing guarded histories are unchanged.
CREATE TABLE trading.protective_exit_claims (
    account_id UUID NOT NULL,
    instrument_id UUID NOT NULL,
    trading_date DATE NOT NULL CHECK (isfinite(trading_date)),
    entry_order_id UUID NOT NULL UNIQUE REFERENCES trading.orders(order_id),
    entry_version BIGINT NOT NULL CHECK (entry_version >= 0),
    session_id UUID NOT NULL,
    owned_quantity BIGINT NOT NULL CHECK (owned_quantity > 0),
    exit_trigger VARCHAR(24) NOT NULL CHECK (exit_trigger IN ('STOP_LOSS', 'TARGET', 'SQUARE_OFF_REQUIRED')),
    calendar_fingerprint CHAR(64) NOT NULL CHECK (calendar_fingerprint ~ '^[0-9a-f]{64}$'),
    square_off_second BIGINT NOT NULL,
    square_off_nano INTEGER NOT NULL CHECK (square_off_nano BETWEEN 0 AND 999999999),
    target_second BIGINT NOT NULL,
    target_nano INTEGER NOT NULL CHECK (target_nano BETWEEN 0 AND 999999999),
    claimed_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    correlation VARCHAR(20) UNIQUE CHECK (correlation ~ '^[A-Za-z0-9]{20}$'),
    started_at TIMESTAMPTZ CHECK (isfinite(started_at)),
    broker_order_id VARCHAR(128) CHECK (broker_order_id ~ '^[A-Za-z0-9][A-Za-z0-9_.:-]{0,127}$'),
    exchange_updated_at TIMESTAMPTZ CHECK (isfinite(exchange_updated_at)),
    PRIMARY KEY (account_id, instrument_id, trading_date),
    UNIQUE (account_id, broker_order_id),
    CHECK (ROW(square_off_second, square_off_nano) < ROW(target_second, target_nano)),
    CHECK ((correlation IS NULL) = (started_at IS NULL)),
    CHECK ((broker_order_id IS NULL) = (exchange_updated_at IS NULL)),
    CHECK (broker_order_id IS NULL OR (correlation IS NOT NULL AND exchange_updated_at >= started_at))
);

CREATE TABLE trading.protective_exit_fills (
    account_id UUID NOT NULL,
    instrument_id UUID NOT NULL,
    trading_date DATE NOT NULL,
    broker_trade_id VARCHAR(128) NOT NULL CHECK (broker_trade_id ~ '^[A-Za-z0-9][A-Za-z0-9_.:-]{0,127}$'),
    quantity BIGINT NOT NULL CHECK (quantity > 0),
    price NUMERIC NOT NULL CHECK (price > 0 AND price < 'Infinity'::numeric),
    filled_at TIMESTAMPTZ NOT NULL CHECK (isfinite(filled_at)),
    PRIMARY KEY (account_id, instrument_id, trading_date, broker_trade_id),
    FOREIGN KEY (account_id, instrument_id, trading_date)
        REFERENCES trading.protective_exit_claims(account_id, instrument_id, trading_date)
);

CREATE FUNCTION trading.protective_exit_claim_advance_only()
RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP = 'INSERT' THEN
        IF NEW.correlation IS NOT NULL OR NEW.broker_order_id IS NOT NULL THEN
            RAISE EXCEPTION 'PROTECTIVE_EXIT_CLAIM_MUST_START_UNARMED';
        END IF;
        RETURN NEW;
    END IF;
    IF TG_OP <> 'UPDATE' THEN
        RAISE EXCEPTION 'PROTECTIVE_EXIT_CLAIM_IMMUTABLE';
    END IF;
    IF (to_jsonb(OLD) - 'correlation' - 'started_at' - 'broker_order_id' - 'exchange_updated_at')
            IS DISTINCT FROM
        (to_jsonb(NEW) - 'correlation' - 'started_at' - 'broker_order_id' - 'exchange_updated_at')
        OR (OLD.correlation IS NULL AND (NEW.correlation IS NULL OR NEW.broker_order_id IS NOT NULL))
        OR (OLD.correlation IS NOT NULL AND (
            ROW(OLD.correlation, OLD.started_at) IS DISTINCT FROM ROW(NEW.correlation, NEW.started_at)
            OR NEW.broker_order_id IS NULL
            OR (OLD.broker_order_id IS NOT NULL AND (
                NEW.broker_order_id <> OLD.broker_order_id OR NEW.exchange_updated_at <= OLD.exchange_updated_at
            ))
        ))
    THEN
        RAISE EXCEPTION 'PROTECTIVE_EXIT_CLAIM_ADVANCE_INVALID';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER protective_exit_claim_advance_only
    BEFORE INSERT OR UPDATE OR DELETE ON trading.protective_exit_claims
    FOR EACH ROW EXECUTE FUNCTION trading.protective_exit_claim_advance_only();

CREATE TRIGGER protective_exit_claims_no_truncate
    BEFORE TRUNCATE ON trading.protective_exit_claims
    FOR EACH STATEMENT EXECUTE FUNCTION trading.protective_exit_claim_advance_only();

CREATE FUNCTION trading.protective_exit_fill_append_only()
RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'PROTECTIVE_EXIT_FILL_IMMUTABLE';
END;
$$;

CREATE TRIGGER protective_exit_fill_append_only
    BEFORE UPDATE OR DELETE ON trading.protective_exit_fills
    FOR EACH ROW EXECUTE FUNCTION trading.protective_exit_fill_append_only();

CREATE TRIGGER protective_exit_fills_no_truncate
    BEFORE TRUNCATE ON trading.protective_exit_fills
    FOR EACH STATEMENT EXECUTE FUNCTION trading.protective_exit_fill_append_only();
