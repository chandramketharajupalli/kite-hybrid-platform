-- Opt-in ORB release reviews, separate from the existing ORB migrations.
CREATE TABLE trading.nifty_orb_release_reviews (
    account_id TEXT NOT NULL CHECK (length(account_id) BETWEEN 1 AND 128 AND account_id = btrim(account_id)),
    session_id UUID NOT NULL,
    trading_date DATE NOT NULL CHECK (isfinite(trading_date)),
    instrument_id UUID NOT NULL,
    revision BIGINT NOT NULL CHECK (revision > 0),
    payload JSONB NOT NULL CHECK (jsonb_typeof(payload) = 'object' AND octet_length(payload::text) <= 32768),
    published_second BIGINT NOT NULL,
    published_nano INTEGER NOT NULL CHECK (published_nano BETWEEN 0 AND 999999999),
    withdrawn_second BIGINT,
    withdrawn_nano INTEGER,
    PRIMARY KEY (account_id, session_id, trading_date, instrument_id, revision),
    CHECK (
        (withdrawn_second IS NULL AND withdrawn_nano IS NULL)
        OR (
            withdrawn_second IS NOT NULL AND withdrawn_nano IS NOT NULL
            AND withdrawn_nano BETWEEN 0 AND 999999999
            AND ROW(withdrawn_second, withdrawn_nano) >= ROW(published_second, published_nano)
        )
    )
);

CREATE FUNCTION trading.nifty_orb_release_review_withdrawal_only()
RETURNS trigger LANGUAGE plpgsql SET search_path = pg_catalog AS $$
BEGIN
    IF TG_OP = 'INSERT' THEN
        IF NEW.withdrawn_second IS NOT NULL OR NEW.withdrawn_nano IS NOT NULL THEN
            RAISE EXCEPTION 'NIFTY_ORB_RELEASE_REVIEW_INSERT_WITHDRAWN';
        END IF;
        RETURN NEW;
    END IF;
    IF TG_OP <> 'UPDATE' THEN
        RAISE EXCEPTION 'NIFTY_ORB_RELEASE_REVIEW_IMMUTABLE';
    END IF;
    IF OLD.withdrawn_second IS NOT NULL OR OLD.withdrawn_nano IS NOT NULL
        OR NEW.withdrawn_second IS NULL OR NEW.withdrawn_nano IS NULL
        OR ROW(NEW.account_id, NEW.session_id, NEW.trading_date, NEW.instrument_id,
               NEW.revision, NEW.payload, NEW.published_second, NEW.published_nano)
            IS DISTINCT FROM
           ROW(OLD.account_id, OLD.session_id, OLD.trading_date, OLD.instrument_id,
               OLD.revision, OLD.payload, OLD.published_second, OLD.published_nano)
    THEN
        RAISE EXCEPTION 'NIFTY_ORB_RELEASE_REVIEW_WITHDRAWAL_ONLY';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER nifty_orb_release_review_withdrawal_only
    BEFORE INSERT OR UPDATE OR DELETE ON trading.nifty_orb_release_reviews
    FOR EACH ROW EXECUTE FUNCTION trading.nifty_orb_release_review_withdrawal_only();

CREATE TRIGGER nifty_orb_release_reviews_no_truncate
    BEFORE TRUNCATE ON trading.nifty_orb_release_reviews
    FOR EACH STATEMENT EXECUTE FUNCTION trading.nifty_orb_release_review_withdrawal_only();

REVOKE ALL ON TABLE trading.nifty_orb_release_reviews FROM PUBLIC;
REVOKE ALL ON FUNCTION trading.nifty_orb_release_review_withdrawal_only() FROM PUBLIC;
