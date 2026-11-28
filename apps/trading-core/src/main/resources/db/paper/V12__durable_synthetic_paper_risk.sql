-- Explicit opt-in only. Control state and admission outcomes share the existing account transaction.
CREATE TABLE paper_risk_controls (
    account_id UUID PRIMARY KEY REFERENCES paper_ledger_accounts(account_id),
    revision BIGINT NOT NULL CHECK (revision >= 0),
    state_hash TEXT NOT NULL CHECK (state_hash ~ '^[0-9a-f]{64}$'),
    payload JSONB NOT NULL CHECK (jsonb_typeof(payload) = 'object')
);
CREATE TABLE paper_risk_control_history (
    account_id UUID NOT NULL REFERENCES paper_ledger_accounts(account_id),
    revision BIGINT NOT NULL CHECK (revision >= 0),
    previous_hash TEXT NOT NULL CHECK (previous_hash ~ '^[0-9a-f]{64}$'),
    state_hash TEXT NOT NULL CHECK (state_hash ~ '^[0-9a-f]{64}$'),
    payload JSONB NOT NULL CHECK (jsonb_typeof(payload) = 'object'),
    PRIMARY KEY (account_id, revision)
);
CREATE TABLE paper_risk_receipts (
    account_id UUID NOT NULL REFERENCES paper_ledger_accounts(account_id),
    command_key TEXT NOT NULL,
    command_hash TEXT NOT NULL CHECK (command_hash ~ '^[0-9a-f]{64}$'),
    receipt_hash TEXT NOT NULL CHECK (receipt_hash ~ '^[0-9a-f]{64}$'),
    payload JSONB NOT NULL CHECK (jsonb_typeof(payload) = 'object'),
    PRIMARY KEY (account_id, command_key)
);
CREATE TRIGGER paper_risk_control_history_immutable BEFORE UPDATE OR DELETE ON paper_risk_control_history
    FOR EACH ROW EXECUTE FUNCTION paper_ledger_no_rewrite();
CREATE TRIGGER paper_risk_receipts_immutable BEFORE UPDATE OR DELETE ON paper_risk_receipts
    FOR EACH ROW EXECUTE FUNCTION paper_ledger_no_rewrite();
CREATE FUNCTION paper_risk_check_transition() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE current_revision BIGINT := -1; current_hash TEXT := repeat('0', 64);
BEGIN
    PERFORM 1 FROM paper_ledger_accounts WHERE account_id = NEW.account_id FOR UPDATE;
    SELECT revision,state_hash INTO current_revision,current_hash FROM paper_risk_controls WHERE account_id = NEW.account_id;
    IF NOT FOUND THEN current_revision := -1; current_hash := repeat('0',64); END IF;
    IF NEW.revision <> current_revision + 1 OR NEW.previous_hash <> current_hash THEN
        RAISE EXCEPTION 'PAPER_RISK_SEQUENCE_CONFLICT';
    END IF;
    RETURN NEW;
END $$;
CREATE TRIGGER paper_risk_control_append BEFORE INSERT ON paper_risk_control_history
    FOR EACH ROW EXECUTE FUNCTION paper_risk_check_transition();
