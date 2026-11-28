# Phase 14.60F paper runtime, session lifecycle and signal integration

Date:2026-11-28. Implementation and isolated verification only. No operational
provisioning/migration, database retry, application deployment/startup, authenticated
Kite call or genuine-data acquisition occurred. Live trading remains disabled.

## Previous database outcome

The eight selected Phase E database cases and V1–V12 migrations did not execute.
The suite failed at its pre-migration identity gate after initialization/startup.
One identity-verified shutdown completed. Fresh read-only Phase F inspection
again confirms system ID7713151317417665228, clean stopped state, checksum1,
no target PID/listener55436 and no temporary password lease. The existing
PostgreSQL service is running. No command targeted operational/historical state.

The failed predicate values were not captured: the exact observed blocker remains
the generic identity exception. A confirmed address-format defect was corrected
in a separate source revision; it is not proof that no other mismatch existed.
The missing persisted protected-instance before snapshot prevents a complete
before/after preservation claim. [Detailed review](phase-14.60f-database-review.md).
The safe alternative is isolated synthetic validation plus a separately approved
fresh database package with canonical addresses and finite per-field diagnostics.
No retained failed database was reused, restarted, recreated or deleted.

## Dedicated deployment implementation

`PaperRuntimeApplication` is an explicit paper-only launcher without broker
component scanning. `application-paper.yml` disables runtime, monitoring and the
scheduler by default. PAPER, live=false, emergency stop=true, Flyway migration off
and SQL init=never are retained. The guard rejects live/provider capabilities,
shared data sources, unexpected profiles, automatic account initialization and
incorrect private deployment bindings before constructing a datasource.

Qualified wiring shares the existing durable repository, transaction service,
risk coordinator, EOD/lifecycle services, signal bridge, fixture book and automated
workflow. The private target is loopback55438/database paper_runtime_1460f with a
least-privileged application role. Every connection verifies identity, privileges,
marker, durability settings and complete V1–V13 checksum history read-only.
No runtime migrate/repair/clean path exists.

The common approved policy factory binds the exact Phase E synthetic limits;
claiming the reference with looser numbers rejects. Explicit INR100,000 funding
and policy/calendar initialization are separate from startup, which always
reconciles and persists a halt with an empty recovery epoch. The separate
initializer CLI requires an exact owner-approved token/configuration and never
runs through normal startup or tests. [Deployment approval package](phase-14.60f-deployment.md).

## Daily lifecycle and scheduling

Immutable versioned close proofs bind account/day, calendar, actual close,
ledger revision/hash and any explicit unresolved-incident review. Closing requires
full replay, zero inventory and no reservations. A post-close mutation invalidates
the old proof; a reviewed superseding proof retains that history.

Rollover requires a valid previous proof, the current next explicitly expected
exchange day, unchanged approved calendar provenance and no skipped/unknown
intervening sessions. Opening equity equals actual flat cash; daily P&L/loss
baseline resets while fixed policy caps stay fixed. Both directions and the
recovery epoch remain blocked until explicit recovery; no automatic halt clearing.

The default-off clock hook executes only approved synthetic EOD cancellation,
authorized owned-unit reduction reservations and close reconciliation. Its normal
Asia/Kolkata stages remain09:20/14:45/15:00/15:10/15:15/15:30, with indicator warm-up
required for entries. It never emits entry signals, fabricates fills, rolls over
or resumes on its own. Missing execution evidence leaves units unresolved and
halted. Manual tick tests exercise the hook without a scheduler thread/server.

## Signals and complete synthetic workflow

The new Python exporter calls the unchanged six frozen research definitions on
contiguous completed bars from one explicit synthetic session. It emits the
existing SignalEvent.v1 inside an additive versioned paper wrapper. It has no
credential, broker, storage, execution or qualification authority. Future bars
cannot alter the exported signal. The actual emitted fixture is parsed by Java
against independently supplied synthetic qualification evidence.

Java validates identity, strategy version/hash, exact1,115-symbol byte-bound
universe, timestamps/expiry, full frozen report methodology and qualification
binding. Six strategies,6/12-month windows,13,380 combinations, policy thresholds
and Series v1 remain unchanged. Complete immutable request receipts bind duplicate
signals atomically with risk/capital reservation and preserve original outcomes
across restart. Synthetic eligibility never becomes genuine qualification or
production trading authority. [Signal implementation](phase-14.60f-signals.md).

The workflow reuses the existing ledger/risk/execution services. Explicit fixture
marks drive signals/risk; separate valid execution evidence is required for a
simulated fill. New fills must match fresh, unexpired fixture price/time/instrument;
stop/target/EOD triggers reserve reducing orders but never invent execution.
Existing frozen2% strategy protection is explicitly supplied. Restart reconstructs
entry bindings from durable receipts/fills and still requires explicit recovery.
Tests include multiple/concurrent instruments, duplicate/conflicting signals,
capital/position limits, stale evidence, daily loss, halts, stop/target/EOD,
missing fills, database-failure contracts and lost acknowledgments.

Complete frozen-report schema validation promotes the existing pinned/cached
networknt1.5.9 validator from test scope to infrastructure runtime scope. This
avoids inventing a second schema engine; no new version or broker SDK was added.
Schema references are local-only and inputs bounded. Domain types remain free
of Spring/Jackson/SQL infrastructure. The strict signal wrapper adds no additional
runtime dependency. This promotion is included in the runtime artifact closure.

## Monitoring and authentication

Read-only paper endpoints expose summary, capital, open positions, orders/fills,
realized/unrealized and daily P&L, risk/session/recovery/reconciliation and health.
They reuse the existing authenticated operator session, registry permissions and
server-side account binding, with local HTTPS/origin constraints and no fallback
identity. Missing/revoked grants, account mismatch and unsafe requests deny.
Stale/missing/future marks show unavailable valuations; flat cash is known without
inventing market prices. Session proof status distinguishes missing/invalidated
evidence. No endpoint grants trading authority. [Monitoring report](phase-14.60f-monitoring.md).

Public Kite/exchange documentation was reviewed; no provider API was invoked.
The shortest state/callback, daily authentication, token, registry and WebSocket
packages plus unsent account-specific broker/data-rights drafts are in
[the closure packages](phase-14.60f-kite-and-genuine-packages.md). Kite's terms
restrict mock/live-data use, so paper remains fabricated-fixture only unless a
separately attributable permission/licensed source changes that boundary.

## Validation, publication and remaining executable work

Focused Java gates passed monitoring16, adapter8 including actual Python bytes,
and signal/report24; these overlap and must not be summed into a unique total.
Fresh combined Python: **81 passed**, retaining67 regressions plus14 new exporter/
interop cases; focused Ruff and strict mypy passed. `uv.lock`, environment and
frozen research sources are unchanged. Generated/protected evidence is excluded
from commits; the explicitly reviewed synthetic contract fixture is source.

The first full Java run executed2,143 cases and failed four new runtime properties
binding/context assertions. That failure was retained; the constructor-binding
correction was verified with the focused context/guard gate and the full suite
was rerun. Final result: **2,143 passed, zero failures/errors/skips** in138 suites.
The Surefire XML audit contains2,143 distinct class/test-name pairs and **zero
duplicates**. This uses the same unit-test discovery scope as the2,059 baseline;
the84 additional cases are new Phase F coverage, not repeated focused runs.

The integration profile compiled33 source files successfully with
`test-compile compiler:testCompile@compile-integration-tests`; no Failsafe
execution, connection or migration was invoked. Database durability and the
eight actual integration cases remain unvalidated after the failed Phase E gate.

The cached runtime dependency graph was resolved offline and the metadata-only
Java helper sealed105 classpath entries, excluding test dependencies. Classpath
SHA-256: `9cecf39c6d5660e7efe8e00d884e3e2f3f6fbbedb4b5524dc3da477729ef8a2a`;
manifest SHA-256:
`a580decc331e8fb6f9c36e4c2513a581fa32dd1d163c9340f6d174e9d0b148e4`.
The workspace-specific artifacts are under ignored
`apps/trading-core/target/phase-14.60f-runtime-artifacts/`. The helper never starts
Spring or SQL. An earlier optional exec-plugin resolution failed offline before
launching a child; the existing cached dependency-plugin/direct-Java alternative
succeeded without installing tools or fetching packages. See the deployment
package for revalidation and execution bindings.

Git source scopes, secret review, logical commits and remote read-back are
recorded in [the Git report](phase-14.60f-git.md). Generated artifacts and test
evidence stay out of source commits.

No SQL integration pass or deployed operational platform is claimed. The remaining
owner inputs are the exact calendar/fixture binding, private TLS/operator settings,
new database identity after approved provisioning, and approval of the reviewed
provision/migrate/init/start scope. A single consolidated package may authorize
all named stages, with identity gates; flags or elapsed time never supply approval.
Next executable work is that bounded database/deployment window, followed by
owner-authorized recovery and fixture replay. Real Kite and genuine backtesting
remain separately scoped behind their account/data permissions. Infrastructure
blockers were bounded and did not stop independent functional implementation.

## Critical path from this implementation

1. Owner supplies the hash-bound calendar/fixture and private operator/TLS inputs;
   seal the new database/deployment execution binding. Preparation is complete
   except for those private inputs and the identity minted during approved
   provisioning. No further runner generation or environment installation is needed.
2. Validate the actual database cases and V1–V13 in a separately scoped disposable
   target, never against the deployment account. After that gate, the approved
   deployment window provisions only the new private deployment target, applies
   migrations/least privileges, initializes the fixed account and verifies one
   halted startup. Stop on the first failed gate; keep infrastructure blockers
   within the established two-hour timebox. Neither window is authorized here.
3. After explicit recovery/fixture execution authorization, run a synthetic session
   through the deployed adapter, close proof and next-session rollover. Unit and
   contract results are already available; SQL/runtime proof is the next blocker.
4. Independently obtain the account-specific callback/data-rights/broker answers,
   then bind one interactive authentication diagnostic and the genuine research
   package. Their timing depends on owner/broker permission, not coding completion.
