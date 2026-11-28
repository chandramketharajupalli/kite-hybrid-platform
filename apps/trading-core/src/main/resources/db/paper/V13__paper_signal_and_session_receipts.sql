-- Explicit opt-in. Signal admission bindings and flat close proofs share the existing account lock.
CREATE TABLE paper_signal_receipts (
    account_id UUID NOT NULL REFERENCES paper_ledger_accounts(account_id),
    signal_id UUID NOT NULL,
    command_key TEXT NOT NULL,
    fingerprint TEXT NOT NULL CHECK(fingerprint ~ '^[0-9a-f]{64}$'),
    receipt_hash TEXT NOT NULL CHECK(receipt_hash ~ '^[0-9a-f]{64}$'),
    payload JSONB NOT NULL CHECK(jsonb_typeof(payload)='object'),
    PRIMARY KEY(account_id,command_key), UNIQUE(account_id,signal_id)
);
CREATE TABLE paper_session_close_proofs (
    account_id UUID NOT NULL REFERENCES paper_ledger_accounts(account_id),
    session_day DATE NOT NULL,
    proof_revision BIGINT NOT NULL CHECK(proof_revision>=0),
    ledger_revision BIGINT NOT NULL CHECK(ledger_revision>=0),
    ledger_state_hash TEXT NOT NULL CHECK(ledger_state_hash ~ '^[0-9a-f]{64}$'),
    proof_hash TEXT NOT NULL CHECK(proof_hash ~ '^[0-9a-f]{64}$'),
    payload JSONB NOT NULL CHECK(jsonb_typeof(payload)='object'),
    PRIMARY KEY(account_id,session_day,proof_revision)
);
CREATE TRIGGER paper_signal_receipts_immutable BEFORE UPDATE OR DELETE ON paper_signal_receipts
    FOR EACH ROW EXECUTE FUNCTION paper_ledger_no_rewrite();
CREATE TRIGGER paper_session_close_proofs_immutable BEFORE UPDATE OR DELETE ON paper_session_close_proofs
    FOR EACH ROW EXECUTE FUNCTION paper_ledger_no_rewrite();
