# Windows-native PostgreSQL provisioning preparation

Phase 14.48B prepares stage packets and validates synthetic observations only.
It does not authorize or implement a live database transport. No SQL in this
packet was executed against PostgreSQL. Phase 14.48B preserved the four Phase
14.48A files, their accepted 59-test evidence and the Entra runbook. The Phase
14.49A datasource restrictions below supplement that preparation baseline;
they do not authorize provisioning or startup.

## Approved resource mapping

| Resource | Name | Intended responsibility |
|---|---|---|
| Primary database | `phase1447o_app_dev` | Primary Spring datasource; future separately approved application operations |
| Registry database | `phase1447o_registry_dev` | Dedicated Entra diagnostic session registry |
| Migration identity | `phase1447o_migrator` | Owner of these two new databases and their migrated objects |
| Application identity | `phase1447o_app_runtime` | CONNECT to primary database; no application-table grants in this first diagnostic-only scope |
| Registry identity | `phase1447o_registry_runtime` | CONNECT to registry database and narrowly scoped V14 DML |

Only `127.0.0.1:55432`, PostgreSQL 18.6, system identifier
`7702826009631100992`, data directory `D:/Yogendra/pg18-test-cluster/data`, UTC
and SCRAM-SHA-256 are approved. Port 5432 and protected databases are excluded.
Names are approved for preparation; approval does not establish resource absence,
ownership, privileges or permission to execute a future packet.

## Schema findings

The primary datasource in `application.yml` and the internal registry datasource
in `EntraDevelopmentAuthenticationConfiguration` are separate. The registry is
not a Spring DataSource bean and does not redirect primary persistence. The Entra
profile disables automatic Flyway. Explicitly configure both URLs and both roles.
Phase 14.49A rejects missing or unapproved targets inside the application; a
port-5432 fallback is not an accepted runtime configuration.

## Application datasource restrictions (Phase 14.49A)

The application validates datasource configuration before constructing an active
connection pool or running Flyway. The PowerShell dry run is an additional
preparation check; bypassing it with an IDE, Java command or Spring command-line
arguments does not bypass the application restrictions.

| Datasource | Required JDBC URL | Required runtime identity | Credential input |
|---|---|---|---|
| Primary | `jdbc:postgresql://127.0.0.1:55432/phase1447o_app_dev` | `phase1447o_app_runtime` | Explicit nonempty `spring.datasource.password` supplied privately |
| Registry | `jdbc:postgresql://127.0.0.1:55432/phase1447o_registry_dev` | `phase1447o_registry_runtime` | Explicit external `operator.entra-development.database-password-file` reference |

The registry has no fallback to the primary datasource. These are separate
databases and identities. A migration identity, fixture administrator, superuser,
another `phase1447o_*` name, `localhost`, port 5432, a remote host or JDBC URL
parameters cannot substitute for an approved value. Protected fixture and
migration-evidence databases are excluded by the exact target allowlist.
The early guard checks the registry credential reference for an explicit,
absolute normalized local path. The existing Entra secret reader subsequently
checks path/file safety and nonempty secret contents before registry datasource
construction. Neither check certifies owner ACLs, credential validity or server
role attributes.

Activate `development` explicitly. Only `development` and the optional
`entra-development` profile are allowed for datasource use; a default profile,
`paper`, `test`, `production` or an additional profile is not a launch exemption.
Registry configuration requires `entra-development` as well. Set
`spring.flyway.enabled=false` and `spring.sql.init.mode=never`: runtime identities
must not execute migrations or SQL initialization. Only `url`, `username` and
`password` are accepted under `spring.datasource`; Hikari properties, alternate
pool types, JNDI and driver properties are rejected. Separate Flyway connection
credentials/URLs and SQL initialization credentials are also rejected.

Configuration is checked after Spring resolves its sources. Review environment
variables, JVM properties, Spring arguments, profile files and configuration
imports when a previously accepted preparation packet fails the application
check. Do not work around a rejection by changing a profile, reusing a privileged
identity or copying credentials into arguments. Preserve only the sanitized
failure message; inspect inputs locally without dumping resolved configuration,
passwords or credential-file contents.

Failures use `Development datasource configuration rejected:` followed by a
fixed reason such as `profiles`, `primary-target`, `primary-identity`,
`primary-credential`, `registry-target`, `registry-identity`,
`registry-credential-reference`, `primary-options`, `migration-disabled`,
`sql-initialization-disabled`, `trading-safety` or `binding`. These messages omit
the submitted values and nested parser/binding causes. A `binding` failure can
mean an unresolved placeholder or malformed override; review the relevant input
privately rather than enabling verbose configuration output.

These checks establish application configuration constraints, not live resource
identity or database grants. The owner must separately complete the applicable
stages below, verify cluster identity, resource ownership and runtime least
privilege, and review credential custody/rotation. A correctly named role could
still have excessive privileges; the offline guard cannot certify catalog state.
No source change or passing offline test authorizes a connection, migration,
application launch or provider request. Operational readiness remains NO_GO.

The Phase 14.48 preparation tools retain their historical input fingerprints,
including the earlier Entra runbook. This authorized documentation update changes
that input, so those checks must reject it until a separately reviewed inventory
refresh accepts the new baseline. Do not silently repin hashes or treat an old
manifest as approval of the changed application/resources.

Both new databases use the existing V1-V14 migration sequence, four locations
`classpath:db/migration`, `classpath:db/historical`, `classpath:db/evidence`,
`classpath:db/operator`, target 14, `defaultSchema=public`, `schemas=public`, and
`public.flyway_schema_history`. V1 creates the `trading` schema; all application
and registry tables are qualified under `trading`. Public holds Flyway history.
No separate `registry` schema, alternate history table or registry-only migration
is introduced. V14's header explicitly specifies migration-zero including V1-V13;
the accepted `PostgresOperatorSessionRegistryTest` and
`EntraDevelopmentAuthenticationFlowTest` both use all four locations and expect
14 migrations. Although V14's table definitions depend primarily on the `trading`
namespace, selecting only V1/V14 would depart from that validated migration plan.

The current fourteen SQL files require ordinary schema/table/index/function/trigger
DDL, with no extension installation, role creation, superuser-only operation or
sequence/identity/serial object. UUIDs and integer revisions are supplied by code.
The migration role therefore requires object ownership and database/schema creation
authority within its two owned databases, not SUPERUSER, CREATEDB, CREATEROLE,
REPLICATION or BYPASSRLS. The existing administrator creates the databases with
that owner only during a separately authorized stage. Do not grant migration-role
membership or ownership to either runtime identity.

## Runtime privilege findings

For the first Entra diagnostic-only launch, application features remain disabled.
`KiteAuthenticationUseCase.restore()` returns before storage access when its
session is disabled. JDBC repository constructors do not issue schema DDL or
startup table queries. Primary datasource health needs a connection/validation
query, so CONNECT-only is the least-privilege starting point; no primary-table
read/write grants are prepared. Broader application functionality is deliberately
unavailable and requires a new reviewed grant scope if later enabled.

`PostgresOperatorSessionRegistry` uses only these V14 objects:

| Registry object | Required runtime privilege | Reason |
|---|---|---|
| Database `phase1447o_registry_dev` | CONNECT | Open bounded JDBC transactions |
| Schema `trading` | USAGE, no CREATE | Resolve the three qualified tables |
| `operator_session_owners` | SELECT, INSERT, UPDATE on column `issuer` only | Insert owner, then `SELECT ... FOR UPDATE` to serialize lifecycle operations |
| `operator_sessions` | SELECT, INSERT, UPDATE on `revoked`, `revision`, `last_activity_at` only | Establish, revoke, touch and rotate without changing original grants |
| `operator_session_audit` | INSERT only | Append action/time audit records with application-generated UUIDs |

The owners-table UPDATE grant is required for row locking, even though the
implementation never issues an UPDATE on that table. PostgreSQL requires UPDATE
on at least one column for `SELECT ... FOR UPDATE`; this narrow column grant is
the smallest compatible privilege without a source/migration change. It is not
an absolute database prohibition on owner-column changes. See the
[PostgreSQL 18 SELECT documentation](https://www.postgresql.org/docs/18/sql-select.html).

No runtime sequence privileges, history-table access, function creation, trigger
creation, schema CREATE, DELETE, TRUNCATE, REFERENCES or ownership are required.
V14's original-grant and retention triggers remain unchanged. Migration history
inspection uses the migration/inspection identity, not a widened runtime grant.
Remove PUBLIC function EXECUTE defaults on the new schema as part of reviewed
grant hardening; runtime code does not call application-defined functions directly.
Do not modify trigger definitions or disable their checks.

The following dormant SQL capabilities were inspected for completeness. They are
**not included in the current grant packet**:

| Tables under `trading` | Operations present in repository code |
|---|---|
| `kite_access_tokens` | SELECT, INSERT, UPDATE of encrypted token/nonce/timestamps, DELETE |
| `kite_login_attempts` | INSERT, SELECT, DELETE with returned rows and bounded expiry cleanup |
| `orders` | SELECT/row locking, INSERT, UPDATE of state/broker order ID/failure/update time/version |
| `order_idempotency` | SELECT, INSERT with conflict handling |
| `risk_decisions` | SELECT, INSERT; risk workflow also locks/updates orders |
| `execution_authorizations` | INSERT; operational readiness also reads this table |
| `reconciliation_decisions` | INSERT, SELECT |
| `reconciliation_trades` | INSERT, SELECT, conflict UPDATE of `quantity` to itself |
| `strategy_evaluations` | INSERT, SELECT, UPDATE of intent/order IDs |
| `historical_ingestion_chunks` | INSERT, SELECT, UPDATE of inserted count |
| `historical_bars` | INSERT, SELECT |
| Four `evidence_*_snapshots` tables | SELECT in the manually constructed query adapter |

Historical bars must not receive runtime persistence privileges for real Kite
data. Raw candles remain memory-only, with no persistent or temporary raw cache;
only non-reconstructable derived outputs may be retained under separate approval.
No real Kite or Entra requests are permitted during provisioning preparation.

## Credential custody and owner prerequisites

The owner supplies three distinct approved credential references for migration,
application and registry identities, plus a protected administrator input mechanism
for eventual creation. Do not reuse the fixture administrator as an application
identity. Never insert a password or verifier into generated SQL, command-line
arguments, source, Git, packet JSON, environment dumps or reports. A later executor
must use a separately reviewed protected local mechanism and suppress sensitive
native errors. Provisioning cannot proceed merely because three paths differ;
the owner must ensure independently generated credentials and approved custody.

External files and their custody directories require restrictive Windows ACLs:
current operator, SYSTEM and local Administrators only; no broad inherited Allow
entries or reparse-point paths. Review ancestor replacement rights and backups.
Preparation checks references and ACLs without validating real password contents.

Owner inputs still required: approved administrator identity and secure input
mechanism; credential references and ACL review; role credential validity/rotation;
fresh live cluster/HBA/resource/session observations; per-stage authorization;
ownership record location; retained build/migration hashes; and later TLS, tenant,
MFA, callback, session-retention and recovery approvals from the Entra runbook.

SCRAM requires the matching effective HBA rule and SCRAM role verifiers; the
`password_encryption` setting alone is insufficient evidence. Inspection must
report method/booleans, never verifier contents or HBA options containing secrets.
If current authentication requires changes, stop for separate authorization.

## Explicit stages and acceptance

The preparation tool produces/validates separate structured stage plans. It has
no unrestricted execute-all path. Read-only SQL review templates under
`scripts/provisioning/stages` are inspection specifications, not launch commands.
Even read-only database execution requires the next authorization.

1. **A — Cluster/resource preflight.** Independently inspect the listener and
   executable/data directory, then authenticate only to the approved isolated
   cluster. Verify every expected identity value, effective SCRAM rule, names'
   absence, no unexpected sessions/prepared transactions, and administrator
   capability. All three roles and both databases must be absent; a collision
   stops the workflow. Repeated inspection is allowed; it never adopts resources.
2. **B — Role/database creation.** Separate owner authorization binds exact stage,
   cluster and names. Recheck absence immediately before each operation. Create
   only the three approved roles and two approved databases; record OIDs, owner,
   creator, time and operation outcomes. Runtime roles are LOGIN, NOSUPERUSER,
   NOCREATEDB, NOCREATEROLE, NOREPLICATION, NOBYPASSRLS with no memberships. The
   migrator owns both databases but has none of those cluster-wide powers. No
   raw password-bearing CREATE/ALTER ROLE statement is emitted by preparation.
3. **C — Migrations.** Separate authorization plus recorded OID/ownership guards
   and fresh empty-state/session checks. Use Flyway 11.7.2, JDBC 42.7.11 and UTC.
   Run application database first, then registry only after full first acceptance.
   Require all fourteen approved source hashes, versions 1-14 exactly once,
   matching recorded Flyway checksums, public history and successful validate.
   `cleanDisabled(true)` remains fixed. No clean, repair, baseline, reset or retry.
4. **D — Grants.** Separate authorization; verify migrated resource OIDs/owners and
   history before granting. Revoke PUBLIC database privileges only on the two
   new databases, harden schema/function defaults there, then grant the exact
   mapping above. No blanket ALL TABLES runtime grants or cross-role membership.
   Creation/grant ownership remains exclusively with the migrator/admin boundary.
5. **E — Verification.** Inspect identity, owners/OIDs, memberships, direct and
   inherited/public effective privileges, object/column grants, history,
   successful migration checksums and remaining sessions. Retain sanitized
   evidence before considering any application launch. A failure stops progression.

PUBLIC grants on pre-existing databases may allow new roles to connect elsewhere.
Revoking PUBLIC only on the two owned databases cannot establish cluster-wide
denial. Do not alter protected database ACLs or HBA rules in this packet. Review
that exposure separately and preserve the exact-target/process connection boundary;
escalate any additional isolation requirement for explicit authorization.

## Preparing and testing the packets

From the repository root, prepare one stage at a time:

```powershell
powershell.exe -NoProfile -NonInteractive -ExecutionPolicy Bypass -File scripts/provisioning/Prepare-NativeProvisioning.ps1 -Stage A
powershell.exe -NoProfile -NonInteractive -ExecutionPolicy Bypass -File scripts/provisioning/Test-NativeProvisioning.ps1
```

The process-scoped execution policy does not change machine policy. Stage A is
the default. Valid stage values are A, B, C, D and E; there is no All stage.
`-Execute` is rejected, even with a valid snapshot. JSON packets contain only
fixed resource names, source fingerprints, the exact privilege matrix and stage
instructions. `executionSupported=false` and `liveVerified=false` are intentional.
The tool cannot turn an approval file or offline observation into mutation authority.
The future live executor must enforce fresh checks immediately before each operation;
these packets are its reviewed contract, not a runnable database installer.

The optional `-CredentialReferencesPath` accepts an external copy of
`scripts/provisioning/credential-references.example.json`. Replace placeholders
with distinct approved protected paths, never credential values. All four files
and containing directories must have protected ACLs; the checker reads metadata,
not contents. Canonical path aliases are rejected. File existence does not prove
distinct password values. Hard-link identity and ancestor custody require owner
review before any credential loading. No examples carry actual approval values.

The optional `-SnapshotPath` accepts sanitized observations with fields
`identity`, `databases`, `roles`, `sessions`, `ownership`, `history`, `grants`,
`userObjects`; see the synthetic builders in `Test-NativeProvisioning.ps1` for
the exact structural format. The identity has `host`, `port`, `version`,
`systemIdentifier`, `dataDirectory`, `timezone`, `authentication`. A/B require
empty resources; C requires exact owned OIDs with empty history/object state;
D/E require 28 successful history rows, fourteen per database. E requires the
exact effective runtime grant matrix including column grants. A metadata boolean
such as `scram` is only an observation, never independent authentication proof.

The live collection/verification boundary must additionally evaluate effective
HBA ordering, prepared transactions, default ACLs, runtime object ownership,
PUBLIC/inherited privileges, protected-resource fingerprints and source freshness.
Never translate missing catalog visibility into an empty observation. Treat the
entire observation as untrusted for live authorization; no snapshot grants an
exception to an execution gate. Run A/E SQL specifications only inside a separately
authorized guarded session, never paste them into an unidentified console.

`migration-inputs.csv` pins all fourteen original source SHA-256 values and the
Flyway checksums from accepted V13/V14 evidence. The preparation module also pins
the four unchanged Phase 14.48A file hashes. Previous 59-test evidence remains
in the accepted Phase 14.48A execution transcript; this phase runs only its new
targeted suite. No old tests or database validation are repeated.

## Failure, recovery and cleanup

Stop on the first mismatch, failed mutation, migration error or privilege excess.
Preserve partial resources and sanitized evidence; do not retry, repair, reset,
reuse or infer ownership from a matching name. CREATE DATABASE is not transactionally
rolled back, so record each successful creation before the next step. Existing
resources are never overwritten or deleted. No cleanup is authorized: future
cleanup requires exact names/OIDs, independent creation provenance, dependency and
session checks, and its own owner approval. No FORCE, CASCADE, DROP OWNED or broad
cluster cleanup. Do not terminate unrelated sessions.

Protected: `kite_hybrid_dev`, `evidence_fixture_pg18a`, `evidence_fixture_flyway13`,
`evidence_fixture_flyway14`, all historical validation evidence and port 5432.
Automatic Flyway stays off in application configuration. Protected Trading APIs
remain DENY-ONLY; PAPER, emergency stop, disabled broker execution and live trading
remain fixed. AutoGit INACTIVE. Operational readiness NO_GO.
