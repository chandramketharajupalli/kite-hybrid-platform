-- New synthetic-only ledger. No existing orders, historical tables or migrations change.
-- Numeric values are unconstrained NUMERIC to preserve DECIMAL128 residual accounting exactly.
CREATE TABLE paper_ledger_accounts (
    account_id UUID PRIMARY KEY,
    scope TEXT NOT NULL DEFAULT 'SYNTHETIC_ONLY' CHECK (scope = 'SYNTHETIC_ONLY'),
    currency TEXT NOT NULL DEFAULT 'INR' CHECK (currency = 'INR'),
    contributed_capital NUMERIC NOT NULL CHECK (contributed_capital > 0),
    cash NUMERIC NOT NULL CHECK (cash >= 0),
    reserved_cash NUMERIC NOT NULL CHECK (reserved_cash >= 0 AND reserved_cash <= cash),
    realized_net_pnl NUMERIC NOT NULL,
    revision BIGINT NOT NULL CHECK (revision >= 0),
    state_hash TEXT NOT NULL CHECK (state_hash ~ '^[0-9a-f]{64}$')
);
CREATE TABLE paper_ledger_orders (
    account_id UUID NOT NULL REFERENCES paper_ledger_accounts(account_id),
    order_id UUID NOT NULL,
    payload JSONB NOT NULL CHECK (jsonb_typeof(payload) = 'object'),
    PRIMARY KEY (account_id, order_id)
);
CREATE TABLE paper_ledger_positions (
    account_id UUID NOT NULL REFERENCES paper_ledger_accounts(account_id),
    instrument_id UUID NOT NULL,
    payload JSONB NOT NULL CHECK (jsonb_typeof(payload) = 'object'),
    PRIMARY KEY (account_id, instrument_id)
);
CREATE TABLE paper_ledger_reservations (
    account_id UUID NOT NULL,
    order_id UUID NOT NULL,
    payload JSONB NOT NULL CHECK (jsonb_typeof(payload) = 'object'),
    PRIMARY KEY (account_id, order_id),
    FOREIGN KEY (account_id, order_id) REFERENCES paper_ledger_orders(account_id, order_id)
);
CREATE TABLE paper_ledger_fills (
    account_id UUID NOT NULL,
    fill_id UUID NOT NULL,
    order_id UUID NOT NULL,
    source_event_key TEXT NOT NULL,
    payload JSONB NOT NULL CHECK (jsonb_typeof(payload) = 'object'),
    PRIMARY KEY (account_id, fill_id),
    UNIQUE (account_id, order_id),
    UNIQUE (account_id, source_event_key),
    FOREIGN KEY (account_id, order_id) REFERENCES paper_ledger_orders(account_id, order_id)
);
CREATE TABLE paper_ledger_receipts (
    account_id UUID NOT NULL REFERENCES paper_ledger_accounts(account_id),
    operation TEXT NOT NULL CHECK (operation IN ('RESERVE', 'RECORD_FILL', 'CANCEL_RESERVATION')),
    command_key TEXT NOT NULL,
    payload JSONB NOT NULL CHECK (jsonb_typeof(payload) = 'object'),
    PRIMARY KEY (account_id, operation, command_key)
);
CREATE TABLE paper_ledger_journal (
    account_id UUID NOT NULL REFERENCES paper_ledger_accounts(account_id),
    sequence BIGINT NOT NULL CHECK (sequence > 0),
    previous_hash TEXT NOT NULL CHECK (previous_hash ~ '^[0-9a-f]{64}$'),
    event_hash TEXT NOT NULL CHECK (event_hash ~ '^[0-9a-f]{64}$'),
    operation TEXT NOT NULL CHECK (operation IN ('RESERVE', 'RECORD_FILL', 'CANCEL_RESERVATION')),
    command_key TEXT NOT NULL,
    payload JSONB NOT NULL CHECK (jsonb_typeof(payload) = 'object'),
    PRIMARY KEY (account_id, sequence),
    UNIQUE (account_id, operation, command_key)
);
-- Lock the account even for direct journal inserts; enforce adjacency and hash linkage in SQL too.
CREATE FUNCTION paper_ledger_check_append() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE current_revision BIGINT; previous_event TEXT;
BEGIN
    SELECT revision INTO STRICT current_revision FROM paper_ledger_accounts
        WHERE account_id = NEW.account_id FOR UPDATE;
    IF NEW.sequence <> current_revision + 1 THEN
        RAISE EXCEPTION 'PAPER_JOURNAL_SEQUENCE_CONFLICT';
    END IF;
    IF current_revision = 0 THEN
        previous_event := repeat('0', 64);
    ELSE
        SELECT event_hash INTO STRICT previous_event FROM paper_ledger_journal
            WHERE account_id = NEW.account_id AND sequence = current_revision;
    END IF;
    IF NEW.previous_hash <> previous_event THEN
        RAISE EXCEPTION 'PAPER_JOURNAL_LINK_CONFLICT';
    END IF;
    RETURN NEW;
END $$;
CREATE TRIGGER paper_ledger_journal_append BEFORE INSERT ON paper_ledger_journal
    FOR EACH ROW EXECUTE FUNCTION paper_ledger_check_append();
CREATE FUNCTION paper_ledger_no_rewrite() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN RAISE EXCEPTION 'PAPER_IMMUTABLE_EVIDENCE'; END $$;
CREATE TRIGGER paper_ledger_journal_immutable BEFORE UPDATE OR DELETE ON paper_ledger_journal
    FOR EACH ROW EXECUTE FUNCTION paper_ledger_no_rewrite();
CREATE TRIGGER paper_ledger_fills_immutable BEFORE UPDATE OR DELETE ON paper_ledger_fills
    FOR EACH ROW EXECUTE FUNCTION paper_ledger_no_rewrite();
CREATE TRIGGER paper_ledger_receipts_immutable BEFORE UPDATE OR DELETE ON paper_ledger_receipts
    FOR EACH ROW EXECUTE FUNCTION paper_ledger_no_rewrite();
