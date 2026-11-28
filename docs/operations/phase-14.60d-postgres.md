# Phase 14.60D PostgreSQL execution preparation

Date: 2026-11-28. No PostgreSQL startup, authentication, SQL execution, migration,
provisioning or shutdown was performed. Existing service and historical clusters
were not modified. The prior C evidence is historical evidence, not a fresh pass.

## Exact candidate and fresh qualification

The repository and protected owner package both match the C runner SHA-256
`BE619378DA069D83FF59F4899834FA9DCBAA16315F7AEAE48D6E5712D42E0A65` and module
`49FB440A88EA5A43FB88FFAE461C9552739800CE53245FF63C73E1D50D281B19`.
The unchanged fixed SQL pin is
`D3A7EE5D5A2ABC23E5F575EB23B6FE8CC0BB60A612FA1C0C412E620BB71DA45E`.
No protected runner or module was rewritten.

Fresh full inert suite execution failed twice after four passing cases, at the
fifth persistent-descendant bounded-drain assertion. These are failed checks,
not 14 fresh passes. Fresh output directories are
`apps/trading-core/target/phase-14.60d-postgres-inert` and
`phase-14.60d-postgres-inert-repeat`. An isolated diagnostic of that fifth case
returned the expected OUTPUT_DRAIN_DEADLINE, exited root/exit 0, 2012 ms,
OutputComplete=false and RootTerminationRequested=false; it does not supersede
the full-suite failures. Diagnostic output is in
`phase-14.60d-postgres-inert-diagnostic/result.json`. Timing sensitivity remains
unresolved. No PostgreSQL executable is used by these inert tests.

The exact protected runner's fresh `-PreflightOnly` emitted
`PHASE_14_60C_STOP: OPERATION_FAILED`. It did not reach execution mode, and no
startup occurred. The generic error did not identify the failed gate. Diagnostic
wrapper exit status is not acceptance evidence; only explicit PREFLIGHT_PASS
would qualify. Stop qualification here and preserve this failure evidence. Do
not retry startup or claim operational readiness. Investigation stayed below the
two-hour blocker cap.

## Execution-specific approval binding (pending, not ready to execute)

Renewed approval must name all of the following, followed by fresh successful
qualification or a separately approved owner-operated replacement packet:

- Approval reference proposed: `PHASE-14.60D-PG18-55434-ONE-ATTEMPT-01`.
- Protected runner:
  `C:/Users/Chandram K/AppData/Local/KitePostgresStartup-14.60c-01/Invoke-ControlledPostgres.ps1`,
  runner/module/SQL hashes above. This is the exact corrected candidate, not an
  inferred approval of a future revision.
- Existing PostgreSQL 18.6 binaries under `C:/Program Files/PostgreSQL/18/bin`;
  existing data directory
  `C:/Users/Chandram K/AppData/Local/KiteLocalDevelopment/postgres18-55434/data`;
  IPv4 loopback port 55434; expected system identifier `7703302551191064340`.
- Fresh absent evidence directory remains the runner-bound
  `.../postgres18-55434/evidence/phase-14.60c-01`; do not rename or reuse it.
- Non-elevated owner SID `S-1-5-21-3594510421-3482233528-791799643-1001`;
  private ACL/no-reparse/ancestry and historical 24-entry/775-support-pin gates.
- Exactly one startup and at most one identity-verified fast shutdown, no retry;
  PID file + canonical executable/data path + creation/start ticks + endpoint
  correlation, retained server Process handle, no process-name/tree termination.
- Local visible owner console, `psql -X -W`, owner-entered password only;
  no password argument, environment override, transcript or input capture.
- Only the runner's fixed `BEGIN READ ONLY` / inspection SELECTs / `ROLLBACK`;
  no DDL/DML, role/database creation, application launch or broker call.
- pg_ctl wait 60 s, native supervisor allowance 65 s; connect 5 s, statement 5 s,
  lock 2 s, transaction 30 s; supervised password entry 120 s; psql total at most
  150 s, remaining-budget dependent; control inspection 30 s; overall 300 s.
  An OS/filesystem stall cannot be guaranteed away by a user-space deadline.
- Any failure stops acceptance. Cleanup may perform only the single shutdown
  after exact identity verification. Uncertain identity means preserve state
  for owner recovery. Protect existing port 5432 service and historical clusters.

Because fresh qualification failed, do not approve execution by reference to the
historical 14-pass report alone. The simpler owner-operated alternative is
prepared in [the C runbook](../runbooks/postgres-controlled-startup-14.60c.md).
It requires separate approval naming fresh `phase-14.60c-manual-01` evidence,
the exact target/pins, manual wall-clock supervision and all identity gates.
It must replace an automated attempt, never run as an automatic fallback.

## Separately scoped disposable integration proposal

The final source-bound proposal is [the disposable paper integration packet](phase-14.60d-paper-integration-packet.md).
This approval is independent of read-only operational connectivity. Proposed
reference: `PHASE-14.60D-DISPOSABLE-PAPER-DB-01`. It permits only synthetic
paper-ledger integration against a newly created, explicitly identified disposable
database/server. It excludes the operational 55434 cluster, 5432 service and all
historical clusters. Do not run migrations or integration tests until approved.

Use an existing supported PostgreSQL runtime/container only; no Docker/JDK install,
operational reinitialization or global environment changes. Before execution bind
the final integration test/migration hashes, exact source commit, image digest or
binary pins, fresh disposable endpoint and database identity, owner, credentials
handling, evidence path and exact command. A missing endpoint/image is a pending
binding, not permission to provision. Prefer a dedicated disposable server to a
schema in a shared operational database. Synthetic setup creates accounts/funding;
no genuine data or provider call is included.

The adapter migration is
`apps/trading-core/src/main/resources/db/paper/V11__durable_synthetic_paper_ledger.sql`
in a separate opt-in location. The default operational `db/migration` remains
unchanged through V10; research V11/V12 live in their separate location. Preserve
all existing migration bytes. The dedicated test uses explicit Flyway locations
`db/migration` and `db/paper`, a container-owned `postgres:17.6`, dynamic port
asserted distinct from 5432/55434 and no persistent volumes/external endpoint.
Pending command (not executed):
`mvn -o -pl apps/trading-core -Pintegration -Dit.test=PostgresPaperLedgerRepositoryIntegrationTest verify`.
This also runs normal unit tests. Bind final source/migration hashes and container
image identity before approval; the tag alone is not an immutable image binding.

Required scenarios: atomic snapshot/journal/receipt rollback at failure stages;
durable orders/fills/cash/inventory/reservations; duplicate fill and idempotency
conflict; monotone sequence and hash/state reconciliation; close/reopen repository
restart replay; two independent connections racing admission on the same account;
cross-account independence; malformed/corrupt projection rejection. Record actual
DB engine version and SQL/test results separately from mock/unit results.

Cleanup authority is limited to the exact disposable resources created for this
packet after identity verification. No wildcard termination/deletion, no shared
database drop, and no operational migration. If that environment is unavailable,
retain compiled integration sources and mock contract tests and report real SQL
validation as pending.
