# Phase 14.60D environment closure and durable paper implementation

Date: 2026-11-28. Java owns accounting, control and execution authority; Python
remains offline research/signals only. PAPER, live trading disabled and emergency
stop remain the safety baseline. No operational migration, provisioning, genuine
market-data acquisition, real provider diagnostic or password/TOTP automation ran.

## Python recovery and research

Portable CPython 3.12.16 and uv 0.13.10 were installed at the previously approved
protected owner-local root after fresh official release metadata and exact asset
size/SHA-256 verification. No global PATH/registry/system/security configuration
changed. Offline locked synchronization was attempted first. The missing cache
was filled with 36 exact hash-verified locked wheels, 27,406,060 bytes, within
the 256 MiB/ten-minute limit. Final offline locked sync passed; uv.lock SHA-256
remains `122EA77EF1EAA1252EEEAE2DBC2DF2813BC610F9BB4E0FC0FA99A11799C1EB46`.

Fresh selected pytest: **67 passed** in 68.45 seconds. Focused Ruff and strict
mypy: **passed**, six files checked by mypy. Causal regressions and full-family
replay are included. Synthetic scale: **1,115 × six × two = 13,380 keys**,
16.765 seconds, peak traced allocation 1,080,058 bytes, one in-flight dataset,
zero genuine qualified pairs. This uses six fabricated bars and window labels;
it does not establish genuine six/twelve-month coverage or profitability.
Universe, six frozen strategies, windows, accounting and qualification policies
are preserved. Full details and retained failure history: [Python report](phase-14.60d-python.md).

## PostgreSQL controlled startup

Exact corrected runner/module/fixed-SQL hashes match Phase C. Fresh full inert
checks failed twice after four cases; an isolated fifth-case diagnostic passed.
Fresh exact read-only preflight returned `OPERATION_FAILED`. No startup occurred.
These are fresh qualification failures, not a connectivity pass or an approved
operational attempt. Investigation was stopped within the two-hour blocker cap.

[The execution binding](phase-14.60d-postgres.md) names existing PostgreSQL18.6,
loopback55434, expected system identifier7703302551191064340, protected package,
owner, fingerprints, deadlines, fixed read-only SQL and identity-bound shutdown.
Execution is **not ready for approval** until fresh qualification succeeds or a
separately approved owner-operated packet replaces it. The simpler manual route
is retained in the C runbook; it requires its own approval, owner password prompt
and fresh evidence. Zero automatic startup retries. Port5432 and historical
clusters were preserved. No reinstall/reinitialization occurred.

## Implemented durable paper slice

The explicit, unwired PostgreSQL repository implements the existing Java paper
transaction port. One account row lock spans loading, replay, callback, journal,
projection/receipt writes and commit. It persists orders, fills, capital/cash,
inventory, reservations and scoped idempotency receipts; enforces journal sequence
and hash linkage; rejects immutable-evidence rewrites and duplicate fill/source/
order identities; reconciles on restart; and rolls back callback, SQL and commit
failures. Caught mutation failures poison the transaction. Account creation is
explicit and synthetic only. No new dependency or automatic registration exists.

The storage envelope is versioned separately from journal semantics. Existing
INR, fully funded long, all-or-none, weighted-average/DECIMAL128/final-residual
and explicit synthetic-charge policies remain unchanged. Full history replay is
bounded at100,000 events, linear per mutation, with no production throughput or
privileged rollback-resistance claim. [Implementation details](phase-14.60d-paper.md).

New opt-in migration: `db/paper/V11__durable_synthetic_paper_ledger.sql`.
Historical migrations and default migration discovery are unchanged. Twelve
inert JDBC/codec tests validate orchestration, not real PostgreSQL durability.
Six disposable integration tests are prepared. [Separate execution packet](phase-14.60d-paper-integration-packet.md)
binds sources, selector, command, synthetic writes, deadline and cleanup scope.
Existing Docker runtime and immutable image/helper digests remain missing binding
prerequisites. No container/image retrieval or database integration ran.

## Risk, halt, recovery, EOD and authentication

Added pure `PaperAdmissionPolicy`, reusing `RiskLimits`, plus seven synthetic
tests. Explicit policy inputs gate quantity/value/exposure/concurrent positions,
marked daily loss, reservation/cash, stale/future marks, halt, recovery, cutoff,
owned-unit reductions and unresolved EOD. EOD planning never erases inventory or
invents fills. The evaluator is unwired and caller evidence is not a durable
approval. Operational evaluation/reservation must share an account transaction
and authoritative registry, session, mark, halt and recovery evidence.

[Exact proposed policies and required owner decisions](phase-14.60d-risk-policy.md)
include all numerical limits, mark age/buffer, calendar/cutoff/deadline, strict
halt, bounded reducing exits and unresolved-EOD review. No financial threshold was
invented or activated. Existing mock authentication/callback tests remain in Java
validation. Account-specific broker/data/compliance clarification remains prepared
for owner review; no external message or provider request was sent.

## Fresh Java validation

Existing Java21.0.12.1 and cached Maven3.9.11 ran offline. Targeted risk suite:
7 passed. Coordinated changed-source/architecture selection: **235 passed**, zero
failures/errors/skips, including12 adapter contracts and existing paper/callback/
authentication regressions. A full run initially found one obsolete diagnostic
assertions (two registry snapshots expected, four actual after the existing CSV
binding safety check, plus obsolete mutable-registry lookup expectations). The
test now reflects both checks per endpoint and asserts that resolution makes no
separate mutable lookup; public-field and no-extra-interaction assertions remain.

Final full suite: **2,040 tests, zero failures/errors/skips, Maven exit0**
(`final-unit.log`, completed14:18:21 local). Integration **compile only passed**,
32 source files including the six new test methods, Maven exit0
(`direct-integration-compile.log`, completed14:19:13). The exact offline command
used `-Pintegration -DskipUnitTests=true test-compile
compiler:testCompile@compile-integration-tests`; it invokes no Failsafe test or
database. The earlier lifecycle `pre-integration-test` attempt stopped at uncached
Spring Boot packaging-plugin dependencies. Direct compiler execution avoided that
unrelated packaging step without downloads. Evidence is under
`apps/trading-core/target/phase-14.60d-tests`; earlier compile/capture/test failures
are retained separately. No unexecuted check is a pass.

## Git execution

The preservation commit `0da8a712316ee8e80c067adb482d30e5df412484` remains intact.
Standing local authorization was used on the separate `codex/phase-14.60c`
worktree; active develop/index and unrelated work are preserved. Functional B33
was split by dependency/validation boundary rather than blocking Java on Python.
The raw archived B manifest remains unchanged; corrected validated Python source
was committed as a current revision. No historical binding was rewritten.

- `b3bea9c970e3d27efdc2302638386112171203c1`:21 archived Java baseline paths;
  169 relevant/architecture tests passed. The archived full worktree run had two
  recorded failures: directory-name fixture assumption and old snapshot count.
- `fe8a04a367672b5902e7344efb4f2b2a39d07d56`:six corrected, validated Python paths.

Each scope requires source/hash/secret review, verified owner commit identity,
remote repository and feature branch destination. No direct develop/main push,
force push, destructive reset, merge or unmerged deletion is authorized/performed.
Protected evidence and generated outputs are excluded. Repository heuristic scan
initially passed2,080 text files with zero potential secret locations; final branch
scope scans are recorded by Git execution. This is heuristic evidence, not a claim
that arbitrary secrets are impossible.

`dc85cb9504298aa6e61fd44e173723c3d8f0f246` records19 paper transaction/replay,
adapter, opt-in migration, risk and prepared integration source paths after235
relevant tests and final source/identity/secret review. The authorized native
non-force feature push failed because CLI credentials were unavailable and
interactive prompting was disabled; no remote write occurred. No retry was made.
After owner sign-in through the existing Git Credential Manager, the scoped
alternative is the exact feature push in [the Git report](phase-14.60d-git.md).
No password/token automation or global Git configuration change is implied.

`5109f966f1196cd6c2c5b60aa4632981f884164c` separately records the corrected
diagnostic interaction test after the full2,040-test pass. Final reports form a
separate documentation scope. The six previously staged B reports/acquisition
paths remain preserved; failed PostgreSQL script qualification is not represented
as a passed functional scope or included in the Java commit.

## Remaining critical path and practical alternatives

| Work | Current state | Next bounded step / estimate |
|---|---|---|
| Python selected validation | Complete | Reuse protected runtime/cache; broader research only when scope requires it |
| Operational connectivity | Fresh qualification failed; no startup invoked | Separately approve exact owner-operated replacement after its gates; one supervised5-minute execution window, no automated retry |
| Durable SQL integration | Code and test packet prepared, execution pending | Identify existing disposable runtime/digests or review native-empty-DB harness;2–4 engineering hours after environment and separate approval; no operational migration |
| Risk policy | Pure checks/tests implemented; thresholds pending | Owner supplies values and approves semantics; integrate durable evidence/admission under account lock in1–2 days after decisions and SQL integration |
| Recovery/EOD operation | Pure replay/planner implemented | Durable halt/session state, incident workflow and session tests in1–2 days after approved calendar/exit policies |
| Authentication/compliance | Mock regressions and clarification packet | External owner/broker/data-rights evidence; no fixed completion promise or real diagnostics without separate approval |

Independent functional development proceeded while infrastructure checks failed.
No repeated broad readiness assessment or operational/live readiness claim is
made. Live trading remains disabled.
