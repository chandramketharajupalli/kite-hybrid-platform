# Phase 14.60F separate paper deployment approval package

Status: preparation only. No cluster provisioning, migration, account creation,
application startup, real provider call or renewed database attempt is authorized
by this document. The previous disposable attempt failed with zero cases and zero
migrations; its evidence remains separate. No automatic retry is proposed here.

## Fixed deployment scope

| Binding | Proposed value |
| --- | --- |
| Private root | `C:/Users/Chandram K/AppData/Local/PaperDeployment-14.60f-01` |
| New data directory | `<private-root>/data`, previously absent |
| Binaries | Existing independently verified PostgreSQL 18.6 only |
| Listener | `127.0.0.1:55438`; no other address or port |
| Database | `paper_runtime_1460f` |
| Database marker | `PRIVATE-PAPER-14.60F-01` |
| DDL owner role | `paper_runtime_owner`, confined to this new database |
| Application role | `paper_runtime_app`, no superuser/createdb/createrole/replication or owner membership |
| Paper account | `f1460f00-0000-4000-8000-000000000001` |
| Funding and policy | INR100,000; `PHASE-14.60E-SYNTHETIC-PAPER-POLICY-01` exact numeric semantics |
| Approval reference | `PHASE-14.60F-PAPER-DEPLOYMENT-01` after final execution binding |

The system identifier must be minted by the explicitly approved fresh-cluster
step, then recorded and separately checked before any migration or application
startup. It is not guessed here. Existing 5432 service, native 55434 operational
cluster, previous 55436 disposable root and every historical cluster are excluded.
No reinstall, reinitialization of an existing directory, JDK/Docker installation,
global PATH/JAVA_HOME change, cluster deletion or cross-cluster cleanup is in scope.

## Execution stages and approval binding

The owner may approve one consolidated, fully bound package covering provisioning,
migration, account initialization and startup, or a selected subset. The numbered
stages below are execution dependencies and identity gates, not five mandatory
approval dialogs. Required private calendar/authentication inputs and the sealed
runtime artifact must be supplied before that final binding is complete.

1. Review the exact existing binary hashes, absolute absent new target directory,
   process owner, free loopback port, storage/ACL checks and one-attempt startup/
   shutdown deadlines. Include new private provisioning in the approved scope. Use local
   owner-entered role passwords; no password/TOTP automation or command-line
   credentials. Do not substitute an existing cluster if a prerequisite fails.
2. Bind the newly reported system identifier and database marker to this fixed
   target. Review a sealed V1–V13 source/checksum manifest and owner-only migration
   command, authorizing those migrations in this database only within the package.
   Flyway locations are exactly `classpath:db/migration` plus `classpath:db/paper`.
   Historical V1–V12 sources remain unchanged. Runtime Flyway migration stays off.
3. Review and grant the narrow application permissions listed below. Include
   explicit account funding and policy/calendar initialization through
   existing Java services. No startup auto-initialization or hand-written control
   JSON is permitted. A partially initialized account stays blocked; stop and
   preserve evidence rather than automatically retrying creation.
4. Seal the actual runtime classpath/artifact/source revision and the owner-supplied
   synthetic fixtures/calendar. Bind a single dedicated application startup.
   Startup performs identity/schema checks, full account replay and
   a durable halt write. It does not clear emergency stop, recover an execution
   epoch, enable strategies, synthesize fills or resume activity.
5. Explicitly authorize account recovery with distinct emergency/risk-halt and
   entry/reduction permissions. Any new process again requires that authorization.
   Approval of startup alone never grants recovery or signal execution. The owner
   may include the exact recovery action in the same consolidated package.

No stage is authorized by elapsed time or by setting a string in a properties
file. A final execution binding needs exact source/artifact hashes, new system
identifier, validated process ownership, finite deadlines, log destinations and
one identity-verified shutdown. If any stage fails, stop without retry and preserve
evidence. The simpler owner-operated alternative needs its own concrete approval.

## Application privilege contract

The DDL owner applies migrations; the application role owns neither database,
schema, relations nor functions. Revoke database/schema CREATE and owner-role
membership from the application role and PUBLIC where inherited permissions
would otherwise grant them. Grant only:

- CONNECT to this database and USAGE on its `public` schema.
- SELECT on its `flyway_schema_history` for read-only checksum validation.
- Explicit SELECT/INSERT/UPDATE rights needed by `paper_ledger_accounts` and
  `paper_ledger_orders`; SELECT/INSERT/DELETE for mutable positions/reservations;
  SELECT/INSERT for immutable ledger journal, fills and accounting receipts.
- SELECT/INSERT/UPDATE on `paper_risk_controls`; SELECT/INSERT on immutable risk
  history/receipts, signal receipts and session close proofs.
- Narrow `GRANT EXECUTE ON FUNCTION pg_catalog.pg_control_system() TO
  paper_runtime_app` for system identity. Do not grant `pg_monitor`, superuser,
  broad role membership or arbitrary function/schema privileges.

Validate these grants and the explicit trigger-function execution requirements
against PostgreSQL 18.6 in the approved disposable execution. Runtime checks the
identity, loopback host/port, marker, server version, fsync/synchronous commit,
checksums, role attributes and DDL/owner membership before releasing each
connection. It rejects unknown/failed/missing migration history and runs only
Flyway **validate**, using the same read-only connection to compare current
classpath names/checksums. It never calls migrate, repair or clean.

## Runtime and account contracts

The dedicated entry point is
`com.kitehybrid.platform.paper.infrastructure.runtime.PaperRuntimeApplication`.
It explicitly imports the paper services and monitoring security; it performs no
component scan that could discover broker execution infrastructure. Select
`paper` explicitly. Normal `TradingCoreApplication` remains a separate entry
point; its existing development guard does not authorize this deployment.

`application-paper.yml` defaults `paper.runtime.enabled=false`, scheduling and monitoring off,
PAPER mode, live trading false, emergency stop true, Flyway false and SQL init
never. Disabled runtime creates no datasource/repository/startup runner. The guard
still rejects live/provider flags, automatic account initialization and shared
datasources. Enabled runtime requires the fixed target/role/account, actual new
system identity, deployment reference and protected process-local credential.

`PaperAccountInitialization.initialize(context,account,schedule,ownerReference)`
initializes an **already explicitly funded** account through the existing risk
coordinator while retaining one account transaction. It verifies revision zero,
full replay, exact INR100,000 funding/cash, approved calendar/session opening
equity and absence of an existing control. `PaperApprovedPolicy` is the common
factory/semantic check; reusing its reference with looser limits is rejected.
Initialization leaves emergency/risk halt set and the recovery epoch empty.
The adapter's separate `createSyntheticAccount` is never called by startup.

The runtime classpath and its integrity manifest are prepared from the existing
cached dependency plugin and a direct Java metadata helper, with **105 runtime
entries**. Preparation did not start the application or connect to a database.
The ignored workspace artifacts are:

| Artifact | SHA-256 |
| --- | --- |
| `apps/trading-core/target/phase-14.60f-runtime-artifacts/runtime-classpath.txt` | `9cecf39c6d5660e7efe8e00d884e3e2f3f6fbbedb4b5524dc3da477729ef8a2a` |
| `apps/trading-core/target/phase-14.60f-runtime-artifacts/runtime-classpath-manifest.tsv` | `a580decc331e8fb6f9c36e4c2513a581fa32dd1d163c9340f6d174e9d0b148e4` |

These bind this workspace's compiled classes/resources and runtime dependencies.
Rebuild and rehash after any source, build, classpath or dependency change; paths
are workspace-specific. This is a prepared classpath, not a portable runnable jar.
The default Boot jar still names `TradingCoreApplication` and must not be used as
a substitute. After the required execution approval, the dedicated launch is:

```powershell
$approvedPaperRuntimeClasspath = (Get-Content -Raw -LiteralPath 'D:\Yogendra\kite-hybrid-platform\apps\trading-core\target\phase-14.60f-runtime-artifacts\runtime-classpath.txt').Trim()
& 'C:\Program Files\Java\jdk-21.0.12.1\bin\java.exe' -cp $approvedPaperRuntimeClasspath com.kitehybrid.platform.paper.infrastructure.runtime.PaperRuntimeApplication --spring.profiles.active=paper
```

Verify both artifact fingerprints and the manifest's individual entries before
using `$approvedPaperRuntimeClasspath`. No application execution was attempted.
The separate compiled initializer is implemented. After approval that includes
account writes, the exact launch shape is:

```powershell
& 'C:\Program Files\Java\jdk-21.0.12.1\bin\java.exe' -cp $approvedPaperRuntimeClasspath com.kitehybrid.platform.paper.infrastructure.runtime.PaperRuntimeAccountInitializer PHASE-14.60F-PAPER-ACCOUNT-INIT-01
```

It does not start Spring or a server. It first applies the runtime identity guard
and reads the owner-supplied local calendar; then it explicitly calls the existing
adapter to fund the fixed new account and the account-initialization contract to
persist policy/session control. Funding and policy initialization are separate
transactions; if the second step fails, the funded account remains blocked with
no policy. The command stops without retrying either step. Duplicate account
creation is an error requiring evidence review, not an instruction to reset it.

Both commands require these process-local inputs, captured in the final approval
binding without storing or displaying credentials:

| Input | Binding |
| --- | --- |
| `PAPER_RUNTIME_ENABLED` | `true` only for the owner-approved execution |
| `PAPER_DEPLOYMENT_APPROVAL` | `PHASE-14.60F-PAPER-DEPLOYMENT-01` |
| `PAPER_DB_URL` | `jdbc:postgresql://127.0.0.1:55438/paper_runtime_1460f` |
| `PAPER_DB_USER` | `paper_runtime_app` |
| `PAPER_DB_PASSWORD` | Protected owner-entered process-local credential; never in command arguments/logs |
| `PAPER_DB_SYSTEM_IDENTIFIER` | Newly minted, reviewed private-cluster identifier |
| `PAPER_ACCOUNT_ID` | `f1460f00-0000-4000-8000-000000000001` |
| `PAPER_CALENDAR_PATH` | Absolute local owner-approved JSON file, maximum 256 KiB |
| `PAPER_CALENDAR_SHA256` | Exact SHA-256 of those calendar bytes |
| `PAPER_SESSION_DATE` | Explicit normal session date present in that calendar |
| `PAPER_MONITORING_ENABLED` / `PAPER_SCHEDULER_ENABLED` | `false` for initialization; separately bound for deployment |

The fixed initialization scenario is `paper-runtime-fixture`. The calendar loader
performs no network calls and does not guess missing days. The selected session
must satisfy the approved normal-session schedule. Startup compares the persisted
calendar fingerprint with these same supplied calendar contents.

Runtime wiring includes the existing signal admission coordinator and automated
workflow. Their synthetic fixture book is also the monitoring mark supplier,
empty by default, with immutable snapshots and explicit synthetic-retention
provenance on observations. Signals, marks and simulated execution evidence are
explicit inputs; a mark never fabricates a fill. No entry-strategy process starts
automatically. The optional one-second scheduler is off by default and requires a
separately included execution scope; it reuses existing protective-exit/EOD and
flat-close services without generating entry signals, fills, automatic recovery
or rollover.

The classpath symbol metadata resource is an exact copy of
`config/universes/phase14_unique_universe.csv`, preserving 1,115 members:
SHA-256 `1f5846c7caa4a0d7c265d054b90e292b16f2d1e0159ee87e27281878b2c2e16d`.
`PaperSignalUniverse` verifies these bytes before constructing synthetic UUIDs.
The asset has one explicit Git `-text` rule to preserve its bytes across checkout;
the separate Python resource with a different byte hash is not substituted.

## Migration source manifest

These are SHA-256 fingerprints of the reviewed source files in this workspace.
The sealed runtime artifact must bind its actual classpath resources too; repeat
the comparison after any source/build/checkout change before execution approval.

| Version/file | SHA-256 |
| --- | --- |
| V1 `db/migration/V1__platform_baseline.sql` | `EDF1A704FBD2717A2D008D18C698274CB4E090AFB0F60F13BB8CFC52D3A4BD33` |
| V2 `db/migration/V2__kite_access_tokens.sql` | `64C2DDA99D340B156EE016552F3F942F06C39499388A1331E08292FAAFD6AD14` |
| V3 `db/migration/V3__kite_login_attempts.sql` | `5D4A34D1CB0BBEC7B308B3A528695BAB59B0DF781F80EC7306E087ED9326291E` |
| V4 `db/migration/V4__orders.sql` | `F55D88E1F9D26EFA0C8BAFF6334DD44DFA23892B13496923CD019A4AB338DE1A` |
| V5 `db/migration/V5__risk_decisions.sql` | `B3B2BD0FCF17B407C7A69FB150774605BDFF5036EB5656044AA3FDBAE971A11D` |
| V6 `db/migration/V6__reconciliation_audit.sql` | `FCBBC864C4288A9AE95D5EEC5F58017C65B8CD5FDD4AFB3AA59B9E07468D21BD` |
| V7 `db/migration/V7__order_broker_correlation.sql` | `2D0D3BC2389D27040BD90C7E3BB818BB1D85FEBB603647914DC3648423FEE5CF` |
| V8 `db/migration/V8__strategy_evaluations.sql` | `CAF88839453FCC615D1A96BC6F8E15ADA666923FC8B26B64CD7DE85D42EB699F` |
| V9 `db/migration/V9__execution_authorization_audit.sql` | `9263D49CB3BEF9DB101C77E9E5E2CF83E27A8502EF589346D843C42594D19918` |
| V10 `db/migration/V10__unique_broker_order_identity.sql` | `34AE450B27E96DF63CC1C7F9DDEADAC6D8333487431C50AB9FCDACA9015A79A3` |
| V11 `db/paper/V11__durable_synthetic_paper_ledger.sql` | `DBE59050B66B0C046AFE7F8E072A2D18C2208C917A08EA016635418BFDD31F0C` |
| V12 `db/paper/V12__durable_synthetic_paper_risk.sql` | `3022019CCFD081D84EB8484900B1A022D9029AF4F868E770EDB5BF6C1D17B6DC` |
| V13 `db/paper/V13__paper_signal_and_session_receipts.sql` | `F5997F4CA9BABCCF2B0DF71170E182CD04A48A2DB980B832D9B4C9484D7E39D7` |

Monitoring uses existing authenticated operator sessions/account grants, not a
new authentication fallback. If separately approved existing Entra authentication
is enabled, use the explicitly reviewed `paper,development,entra-development`
profiles and existing authentication/registry contract. Runtime and monitoring
account IDs must match and an explicit operator-account binding is required.
No real provider authentication or password/TOTP automation is part of this work.

## Session lifecycle and retention

`PaperSessionLifecycle.closeSession` can append a close proof only after actual
calendar close, complete reconciliation, zero inventory and no reservations. A
prior incident needs an explicit review reference. Proof versions are immutable;
a changed post-close ledger requires a new reviewed proof, retaining the old one.

`rollover` requires that proof's exact ledger revision/hash, unchanged calendar
provenance, the next explicit expected normal session, monotonic exchange day and
the current exchange date before entry cutoff. Skipped expected sessions and
unknown intervening dates reject. Opening equity must equal actual flat cash;
fixed risk caps remain unchanged. An unresolved incident requires the matching
review binding. Rollover clears the old recovery epoch, blocks both directions
and retains emergency/risk halt. Explicit recovery is still necessary.

All fixture prices, fills and strategy qualification in this scope are synthetic.
The existing symbol universe is metadata, not genuine price evidence. Kite API/
live-data [terms, clause 2(a)](https://kite.trade/terms/) restrict virtual/mock trading usage; a genuine feed would require
attributable permission or an appropriately licensed alternative and a separate
execution scope. No genuine feed, acquisition or real provider diagnostic is
introduced here. Preserve existing data-retention restrictions and private
evidence ACLs; no credentials or generated output belong in Git.

Fresh unit/integration counts and source manifests belong to the Phase 14.60F
execution report. Prepared contracts and mocks do not establish PostgreSQL
durability, operational readiness or permission to trade.
