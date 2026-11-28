# Phase 14.60D durable synthetic paper ledger

The explicit Java `PostgresPaperLedgerRepository` implements the existing
`PaperLedgerRepository` transaction port. It has no Spring registration or
operational admission wiring. Java accounting, synthetic-only inputs, fully
funded INR longs, all-or-none fills and the approved Decimal128 residual basis
policy remain unchanged. No additional dependency was introduced: JDBC, Jackson
and PostgreSQL/Flyway support already exist in the module.

## Implemented storage and transaction behavior

- One owned JDBC connection/transaction per account callback. A PostgreSQL
  `FOR UPDATE` account lock spans loading, complete replay/reconciliation, the
  callback, writes and commit. Transactions for different accounts use different
  rows. Ambient transactions are rejected. Lock timeout is five seconds and each
  statement is bounded to thirty seconds; no retry loop exists.
- Durable account cash/capital/revision fields and separate orders, inventory,
  reservations, fills, receipts and journal tables. Record JSONB payloads retain
  Java Decimal precision and nanosecond observations; integral IDs and unique
  keys are relational columns. Storage encoding is explicitly `PaperStorage.v1`
  and is distinct from `PaperJournal.v1` semantics and any transport encoding.
- The adapter checks SQL identities against decoded payloads, account scope,
  complete state fingerprints and full genesis-to-tip replay on load. Missing,
  truncated, reordered or mismatching evidence fails closed; it never silently
  repairs or auto-creates an account. Explicit synthetic account setup is a
  separate method, never called by the service.
- Before mutation it verifies replacement revision and replay equality. Journal
  insertion, compare-and-set account revision, orders/projections and new
  immutable fill/receipt evidence share a single transaction. A SQL trigger also
  locks the account and rejects nonadjacent sequence/hash links.
- Fill identity, source-event identity and one fill per all-or-none order are
  unique within each account. Journal command keys and receipt operation/key
  pairs are account scoped. Existing committed idempotency outcomes are returned
  by the existing service even after later revisions; fill aliases add a receipt
  without moving money/inventory again.
- Journal, fills and receipts have SQL UPDATE/DELETE rejection triggers. The
  adapter independently rejects removal or alteration of immutable fill/receipt
  projections. Callback, validation, SQL and commit failures trigger rollback;
  failed mutations poison the transaction even if a callback catches the error.
  Acknowledgment occurs after commit only. A lost/uncertain commit acknowledgment
  must be resolved by reopening and replaying the same idempotent command.
- Account locks, immutable snapshots and SQL uniqueness protect concurrent
  admission. The existing full journal replay/reconciliation is deliberately
  bounded at 100,000 entries and remains linear per transaction, without a
  production throughput claim or checkpoint/compaction policy.

`PaperLedger.restore` is a persistence-neutral reconstruction factory validating
all map identities and account ownership. The adapter always reconciles the
restored ledger before exposing a callback. Domain/application packages retain
the infrastructure/network prohibition; infrastructure has a separate rule
prohibiting broker, order execution and operator dependencies.

## Migration boundary

`src/main/resources/db/paper/V11__durable_synthetic_paper_ledger.sql` is an
**opt-in** new versioned migration. Historical `db/migration` V1–V10 files are
unchanged. Normal Flyway startup does not discover `db/paper`; only the separately
approved disposable test combines both locations. New prefixed tables are in
the disposable database's default schema. No operational migration was run.

## Validation boundary

`PostgresPaperLedgerRepositoryTest` contains twelve inert tests for command/event
encoding, precision/time preservation, unknown encoding/tampering rejection,
lock/callback/commit order, rollback, commit failure, missing accounts, projection
hash mismatch, ambient transaction rejection, SQL write failure, caught mutation
failure, successful projection-write/commit ordering and restored scope/identity mismatch. These mocked JDBC tests cannot
prove PostgreSQL isolation, trigger behavior or durability.

`PostgresPaperLedgerRepositoryIntegrationTest` prepares six synthetic disposable
cases: restart and every durable projection, rollback after all staged writes,
concurrent capital admission, duplicate fills/SQL uniqueness, sequence and
immutable-evidence triggers, and mismatch recovery rejection. They have not
been executed. Fresh coordinated Java unit and compile-only results are recorded
in the Phase 14.60D execution report; no claim here substitutes for those results.

See [the separate integration execution packet](phase-14.60d-paper-integration-packet.md).
No real Kite requests, genuine market data, operational database connection or
financial risk threshold activation occurred in this slice.
