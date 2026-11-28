# Phase 14.60E durable synthetic risk admission

`PaperRiskAdmissionCoordinator` combines the existing policy evaluator and
`PaperTransactionService` under the existing account transaction. It is explicitly
constructed, has no Spring registration, and cannot authenticate or contact a
broker. The owner-approved `PHASE-14.60E-SYNTHETIC-PAPER-POLICY-01` is used explicitly
in synthetic fixtures; it grants no real-trading authority.

## Durable state and admission

`PaperRiskControl.v1` stores the account/scenario, complete explicit policy,
session instants, opening equity and calendar fingerprint, control revision, emergency stop, risk halt,
entry/reduction authorization, unresolved-EOD state, recovery epoch/state hash,
authorization reference and injected-clock observation time. Initialization starts
with emergency stop and risk halt set, no admission authorizations and no recovered
epoch. It does not resume activity.

Every coordinator instance creates a new recovery epoch. Ledger replay alone
cannot restore admission authority: explicit recovery authorization must reconcile
the full ledger and bind that instance to the persisted control. Clearing emergency
stop and clearing risk halt are separate explicit flags. Unresolved EOD state is
preserved. `setHalt` only latches; it cannot clear a halt. The synthetic fill wrapper
uses the same recovered coordinator before accepting new execution evidence.
Previously committed idempotent outcomes remain replayable after a restart/halt.

Admission holds the account row lock while reconciling, consulting immutable risk
receipts, reading control/policy, evaluating evidence, optionally latching halt,
reserving capital/owned units through the existing transaction service, and
appending the risk receipt. Policy evaluation and reservation never use separate
transactions. A failed receipt write rolls back its reservation/journal; a rejected
request's halt transition and receipt also commit or roll back together.

BUY admission requires explicit indicator warm-up proof. The overload without a
proof defaults to false. Missing, stale or future portfolio marks and daily loss
at the configured threshold latch risk halt and disable new entries. Fresh prices
do not automatically resume. Explicitly authorized reducing SELLs retain the
existing owned-unit, quantity and fresh own-instrument checks; risk halt does not
block them. Emergency stop blocks all new admission. The evaluator implements the
approved buffered caps, cash floor, pending-BUY exposure, distinct instruments,
daily realized/unrealized loss and no-averaging-down rules.

`PaperRiskReceipt.v1` stores the complete reserve request, observations, warm-up
proof, request/evidence digests, control/ledger revisions, reason/time and original
accounting outcome where approved. Rejected keys are bound too. A changed request
conflicts; a repeated identical request returns its original decision even when
new marks or later account state differ. No second reservation is made. Receipt
decoding recomputes request/evidence digests; approved receipts are checked against
their original accounting journal event/outcome.

## Persistence and migration boundary

The existing PostgreSQL adapter lazily reads risk state only when these APIs are
used. Its account lock covers risk and ledger writes. It verifies current control
checksums against the complete sequential, hash-linked immutable control history;
unknown versions, mismatch, backwards time or excessive history fail closed. All
risk write/read failures poison the transaction even if callback code catches the
exception. Risk receipts carry an additional storage checksum and SQL identity
checks. Control revisions use compare-and-set; history and receipts reject SQL
UPDATE/DELETE. The new SQL append trigger also enforces control adjacency/linkage.

`db/paper/V12__durable_synthetic_paper_risk.sql` adds only risk controls, immutable
control history, immutable admission receipts and their constraints/triggers. V11
and historical migrations are unchanged. `db/paper` remains opt-in; normal
application startup does not discover it. No operational migration is authorized.

The schedule-based initialization persists its calendar fingerprint and exact
admission session. The EOD and fill wrappers require the same fingerprint, session
and policy reference. The old generic-session overload is retained for isolated
synthetic fixtures without calendar authority; its empty calendar fingerprint
cannot satisfy the schedule-bound EOD or fill wrappers. Registry readiness, operator authentication
and any future operational service activation remain separate contracts.

## Validation scope

Nine synthetic coordinator tests cover initialization/restart/warm-up gates,
original idempotent outcome across restart, latched stale-data halt, daily loss
and authorized reductions, emergency stop, atomic rollback of admission/receipt
and halt/receipt, concurrent admission, account isolation and evidence tampering.
Three additional inert JDBC tests cover durable risk encoding, control history
write ordering and a caught SQL failure forcing rollback. The shared
`SyntheticPaperRiskRepository` is test-only copy-on-commit storage.

Two additional native disposable cases are prepared alongside the six ledger
cases: control/receipt restart plus halt/account isolation, and real SQL rollback
of admission/reservation/receipt and halt transitions after staging. Database
execution requires the separately approved native disposable execution packet.
Fresh executed test counts and any integration results are recorded in the phase
execution report; prepared tests alone are not a database-validation claim.
