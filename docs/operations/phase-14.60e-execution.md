# Phase 14.60E functional paper risk and database execution

Date:2026-11-28. Existing Python environment, uv.lock, six frozen strategies,
1,115 symbols/13,380 combinations and approved paper accounting are preserved.
Java remains authoritative; no live trading, genuine-data acquisition, real Kite
diagnostic, password/TOTP automation or operational migration is included.

## Infrastructure results

Git Credential Manager browser authentication used the existing owner account;
the reviewed feature branch was pushed successfully. Remote identity was verified
as `08d67b127c3e962add664f41a3d836469edb2274`; develop/main were unchanged.
Preservation `0da8a71` and all later local commits remain intact. Later E commits
and publication are recorded by [the Git report](phase-14.60e-git.md).

Functional E commit `d900eb46ace2ad58757634bef2936d346de45762` contains16 exact
paper source/test/V12 paths and was pushed with remote SHA readback verified.
The final worktree source-secret scan covered2,081 text files with zero findings.
Copied source and normalized staged blobs were verified; the six legacy staged
paths remain intact. A reviewed whitespace-only blank line was retained to keep
the source byte-identical to the already sealed database packet; no semantic
change or refreshed approval binding was inferred from formatting.

The exact operational preflight failure was an evidence-writer collision:
`FileMode.CreateNew` targeted an existing C result file. The old generic catch
reported `OPERATION_FAILED`; no mandatory safety predicate failed in E's direct
read-only check. Existing runner/evidence were preserved. No new automated
operational startup runner was developed. Independent pg_controldata identified
the expected system ID and clean stopped state. Owner approved
`PHASE-14.60E-OWNER-MANUAL-55434-01`; a visible owner console was prepared for the
manual password-prompted procedure. The owner execution result remains pending
until fresh SQL and clean-shutdown evidence exist. See [manual packet](phase-14.60e-postgres.md).

The smallest disposable alternative uses existing PG18.6 binaries, a fresh private
owner-local root and fixed loopback55436, excluding5432/55434 and historical
clusters. Eight source-bound cases cover the six ledger cases plus durable risk,
rollback, recovery and account isolation. V11 is unchanged; new V12 is opt-in.
The package includes generated transient protected credentials, one identity-bound
shutdown, no retries/deletion, and retained synthetic evidence. Execution requires
the separate [disposable packet](phase-14.60e-disposable.md) approval. Final actual
approval/execution outcome is recorded below, not inferred from compilation.

## Implemented functionality

- `PaperRiskAdmissionCoordinator` evaluates and reserves inside the existing
  account transaction. Durable policy/session/calendar binding, explicit recovery
  epoch, emergency/risk halts, full command/mark/warm-up evidence and immutable
  admission/rejection receipts share the PostgreSQL ledger transaction.
- Policy-controlled cash/reservations, pending BUY exposure, per-instrument and
  aggregate caps, no averaging down, concurrent instruments and marked daily
  loss are enforced. Missing/stale/future marks latch a risk halt for entries;
  explicitly authorized reductions require fresh own-instrument evidence.
- Restart requires reconciliation and explicit owner recovery. Price recovery
  never automatically clears a halt. Repeated commands replay original receipts.
  SQL storage verifies risk-control history linkage/checksums and accepted receipt
  linkage to the original ledger journal; caught storage failures poison rollback.
- `PaperSessionSchedule` binds the existing versioned calendar fingerprint and
  normal-session instants. Unknown/holiday/special-session evidence rejects.
  The normal stages are09:20,14:45,15:00,15:10,15:15 and calendar close15:30
  Asia/Kolkata. Explicit indicator warm-up is required for entries.
- `PaperEodService.advance` is an injected-clock scheduler tick. It blocks entries
  at cutoff, cancels pending entries at15:00 through existing journal commands,
  requests available owned-unit reductions at15:10, and latches unresolved EOD
  state at15:15 without inventing fills. At close it cancels remaining reservations
  and reconciles. Unresolved state blocks the next session pending owner review.
- `PaperSyntheticExecutionService` records supplied synthetic evidence only after
  checking durable risk admission, account/scenario/calendar/session binding and
  explicit recovery. It never generates a fill or calls a broker. Existing
  `PaperTransactionService` performs all accounting/journal mutations; no second
  trading engine or dependency was introduced.

Owner approved the consolidated synthetic policy reference
`PHASE-14.60E-SYNTHETIC-PAPER-POLICY-01`. The [approved decisions](phase-14.60e-policy-approval.md)
define fixed100,000 capital,10,000 order/instrument caps,60,000 aggregate,
five instruments,1,000 daily loss,20,000 reserve,100 units, five-second marks and
1.005 buffer. They also explicitly distinguish risk halt from emergency stop,
permit authorized reductions and late exits, and retain unresolved positions.
No real-trading limits or activation are authorized by this approval.

## Validation and discovery

The D baseline audit found123 distinct Java test classes and2,040 unique case
identities; zero duplicate executions. Java source discovery and integration
source sets are separate. Python D/E identifier sets match exactly:67 unique
tests. Fresh E Python run:67 passed in69.07seconds with unchanged environment,
no installation or dependency retrieval. [Discovery evidence](phase-14.60e-validation.md).

Initial E synthetic paper runs passed58 then67 tests. They include end-to-end
explicit BUY/SELL fills, INR98 net realized P&L on a fabricated trade, zero ending
inventory, cutoff/cancellation separation, loss/staleness halts, authorized
reductions, restart blocking, rollback, idempotency and missing execution evidence.
These are synthetic/mock results, not real stock qualification or PostgreSQL
durability claims. Final full Java unit suite: **2,059 tests, zero failures/errors/
skips, Maven exit0**, completed14:45:55 local. The count is the original2,040 plus
seven EOD/workflow, nine risk-coordinator and three adapter cases. Evidence:
`apps/trading-core/target/phase-14.60e-tests/full-unit.log`. Native integration
compile passed33 source files; SQL results require separate execution below.

## Owner decisions and critical path

The consolidated synthetic risk/EOD policy is approved. Operational connectivity
approval is also recorded; its owner-entered password step remains owner-operated.
Disposable creation/migrations/tests require their own exact packet approval.
Account-specific genuine-data retention/derivative rights and broker eligibility
remain clarification work; no external messages or provider calls were made.

After verified SQL integration, the next functional path is to bind an approved
calendar and mark/signal source to the already implemented paper services in a
dedicated paper deployment, preserving fail-closed defaults. A durable daily
session rollover and explicit unresolved-EOD review/resume workflow remain
necessary for unattended multi-day operation. Estimate1–2 engineering days after
the dedicated paper database/calendar/inputs are available; this is not an
operational-readiness or live-trading declaration. Infrastructure investigation
is capped at two hours per workstream, with native disposable execution replacing
container/operational blockers rather than repeating their troubleshooting.
