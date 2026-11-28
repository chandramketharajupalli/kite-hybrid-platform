# Phase 14.60F synthetic signal and paper workflow

Implemented an explicit Java fixture workflow over the existing paper risk,
transaction, execution and EOD services. Python still emits signals only. No
broker capability, genuine qualification, provider connection or automatic
strategy/fill engine was added.

## Signal boundary and durable admission

`PaperSignalRequest.v1` wraps the unchanged `SignalEvent.v1` contract with explicit
strategy version/fingerprint, expiry, fixture scope, reservation bound and pinned
research metadata. The strict local adapter rejects unknown/duplicate fields,
numeric/coerced money, floating quantities, noncanonical UUIDs, non-UTC timestamps,
unsupported versions and future/expired events. Qualification is a separately
supplied synthetic artifact, bound by its full fingerprint.

The canonical source family remains1115 symbols, S01–S06 version1,6/12 months and
13380 hypotheses. Research policy fingerprint:
`aaf9b9eeebf23816728174b99a8dec2584205a9d12b9d7bf131c645df9ffedde`.
The exact preserved universe bytes have fingerprint
`1f5846c7caa4a0d7c265d054b90e292b16f2d1e0159ee87e27281878b2c2e16d`.
`PaperSignalUniverse.fromCsvBytes` verifies those bytes before deriving1115
synthetic instrument UUIDs; a caller-supplied hash/count is insufficient.
The runtime fixture resource preserves these approved bytes independently of
checkout newline normalization. Historical research inputs/contracts are not
rewritten. These UUIDs never substitute for broker tokens or genuine mappings.

Qualification checks bind instrument/symbol, strategy/version/hash, current
dataset/evaluation evidence, the exact IST-midnight month window and the existing
70% holdout/three-fold partition function. They reuse the frozen100 OOS/30-fold
sample requirements,70%/60% win rates,10% drawdown bound and adjusted confidence
bound above0.5, with the current13380-family policy identity. They validate
captured results; they do not rerun strategies or calculate confidence intervals.
The full report validator uses the unchanged `Phase14PairReport.v1` schema,
checks the captured OOS/fold/CI/drawdown metadata and binds the complete raw
artifact SHA-256 into provenance. Its output remains synthetic.

The explicit fixture outcome is `SYNTHETIC_PAPER_ONLY`.
`StockStrategyQualificationEvidence.decision()` remains unchanged and can never
return genuine `QUALIFIED`; every trading-authority/genuine-qualification flag
remains false. The hand-built qualification test artifacts are fabricated
fixtures, not claims of historical performance or a qualification research run.

`PaperSignalAdmissionCoordinator` reconciles before even replaying a receipt.
Within one account transaction it checks the signal, invokes the existing risk
coordinator, reserves the deterministic paper order and appends an immutable
signal receipt. The receipt persists the complete validated request, its full
fingerprint and original risk outcome. Exact duplicates replay across expiry or
restart; changed timestamps, strategies, versions or other payload fields
conflict. A failed commit rolls back signal/risk receipts and reservation together.
Lost acknowledgments replay the committed original outcome.

## Explicit fixture execution and exit workflow

`PaperAutomatedFixtureBook` is empty by default and publishes immutable synthetic
observations with retained provenance. Expired/future provenance returns no usable
marks. The same book supplies workflow decisions and monitoring.

The sequence is fixture marks, signal, risk reservation/order, separately supplied
simulated fill evidence, existing inventory/cash projections, protective reduction,
EOD and reconciliation. Each transition uses the existing account transaction and
journal; the whole trade is not represented as one database transaction.

A new fill must match an explicit book observation's instrument, price and
timestamp and the existing approved mark-age policy. Its source provenance must
still be current. The guard and existing execution transition share one account
transaction. Missing/mismatched/expired evidence retains the reservation and
creates no fill. An already committed identical fill replays after source expiry;
the original journal payload binding still rejects altered retries.

Protective exit instructions explicitly supply the unchanged S01–S06 v1 stop and
target fractions,2% each, and an identified fixture observation. A threshold
breach or the existing EOD exit stage reserves only an owned-unit SELL through
the same risk coordinator. It never generates a fill or zeroes inventory.
Actual execution price/charges/model identity remain separate supplied fixture
evidence. This is a point-observation fixture workflow, not a second OHLC
backtester or a new execution model.

Persisted requests and immutable entry fills reconstruct trigger inputs after
restart. New execution still requires the existing explicit recovery approval;
restoring evidence never clears emergency/risk halts. Daily-loss halts preserve
authorized reducing-only requests. Missing EOD execution evidence retains units
and the unresolved incident. No new financial risk thresholds were activated.

## Dependency decision and fresh validation

The already pinned/cache-present `com.networknt:json-schema-validator:1.5.9`
dependency was promoted from test scope to compile/runtime scope solely for
strict complete report-schema validation in paper infrastructure. Reusing it
avoids a second schema interpreter. No version, download, service or global tool
installation was introduced; its existing managed transitive closure must be
included by the executable artifact's normal runtime packaging. Inputs and schema
sizes are bounded, schema paths are local, the draft/ID are fixed, and external
ordinary/dynamic/recursive references are rejected before resolution. No schema
fetch or provider access is part of validation.

Fresh offline existing Java21/Maven tests:

- Selected signal gate: **24 tests,0 failures/errors/skips**, Maven0 at
  `2026-11-28T15:47:42+05:30`: workflow11, codec2, strict adapter/interoperability8
  and full-report validation3. Log:
  `apps/trading-core/target/phase-14.60f-signal-report-tests.log`.
- Earlier selected compatibility gate: **30 tests,0 failures/errors/skips**,
  including existing risk9, EOD7, architecture1 and the overlapping workflow/codec
  cases. Log: `apps/trading-core/target/phase-14.60f-signal-workflow-tests.log`.
  These overlapping totals must not be added together.
- The adapter gate includes unchanged bytes emitted by the new Python fixture
  producer for the existing S06 definition, not a handwritten Java-only envelope.
- Full request/receipt codec tests preserve present/empty nested Optionals,
  nanosecond timestamps, Decimal precision and immutable hashes, plus versioned
  session-close proof revisions.

No database migration/integration, application server or provider was started by
this signal implementation scope. V13 signal/session receipt persistence and
runtime deployment have their own adapter/execution evidence. Unit and codec
results do not establish real PostgreSQL behavior or operational readiness.
