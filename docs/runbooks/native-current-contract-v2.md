# Native current-state contract v2

Phase 14.49C aligns the dry-run launcher with the Phase 14.49A application guards.
`NativeProvisioning.v2`, revision `phase-14.49c-r1`, is the current preparation
contract in `scripts/provisioning/native-current-v2.json`. It does not authorize
database execution or approve an application runtime inventory. Operational
readiness remains NO_GO.

| Datasource | Exact JDBC URL | Exact runtime identity |
|---|---|---|
| Primary | `jdbc:postgresql://127.0.0.1:55432/phase1447o_app_dev` | `phase1447o_app_runtime` |
| Registry | `jdbc:postgresql://127.0.0.1:55432/phase1447o_registry_dev` | `phase1447o_registry_runtime` |

The Entra workflow requires `development,entra-development`, PAPER, emergency
stop enabled, and broker/live/order/risk features disabled. Automatic Flyway must
be `false` and `spring.sql.init.mode` must be `never`. The launcher still only
validates: it cannot start the application. Separate external credential files,
owner ACL review, TLS, secure cookies, tenant policy and operations approvals
remain required. A matching name does not establish database existence or grants.

## Trust and integrity

The v2 adapter requires `-ApprovedContractSha256` supplied from an independent
review of this exact contract revision. There is no default, refresh switch,
automatic hash acceptance or replacement policy. A future content change needs
explicit owner approval, a new revision, updated exact inventories and targeted
tests. Calculating a hash is not approval; never calculate a new value merely to
get past a rejection. `ExecutionApprovalId` records a separately granted owner
authorization; it is an audit reference, not an authentication credential.

Before importing the v2 validator, the adapter verifies its bytes against the
approved contract. The reviewed adapter itself is the bootstrap trust boundary:
the execution authorization must name both its hash and the contract hash.
The validator pins launcher/guard/configuration/runbook sources, test sources,
historical evidence and migrations. It requires the expected HEAD and branch,
an empty index and exact modified/untracked path sets and hashes. Unexpected
files, missing files, changed bytes, hidden index flags, path aliases and reparse
paths fail closed. The contract cannot hash itself; its exact path is included
in the worktree inventory and its bytes are bound by the external approval digest.

Ignored `target/classes` and test reports are generated artifacts. The Phase
14.49B application-output observation is historical evidence, not an approved
runtime classpath. The owner must independently approve the complete external
application manifest and dependency selection before any later application launch.
Stage A uses only the pinned standalone harness and the pinned JDBC driver.

The original `NativeProvisioning.psm1`, `Invoke-NativeStageA.ps1`, twelve-file
preservation CSV and migration CSV remain unchanged. Their stale current-path
checks remain fail-closed; do not use them as the current entry point. Original
launcher/test/example bytes are retained under
`scripts/provisioning/historical/phase-14.48a/`. Architecture-review records and
all Phase 14.49B observations remain intact. New v2 records link to those original
observations without pretending their old hashes describe today's files.

## Offline verification

Use the independently reviewed digest as a literal input. These commands perform
only synthetic tests and validation; their success gives no execution permission:

```powershell
powershell.exe -NoProfile -NonInteractive -ExecutionPolicy Bypass -File scripts/Test-NativeDevelopment.ps1
powershell.exe -NoProfile -NonInteractive -ExecutionPolicy Bypass -File scripts/provisioning/Test-NativeCurrentContract.ps1 -ApprovedContractSha256 '<independently-reviewed-v2-digest>'
powershell.exe -NoProfile -NonInteractive -ExecutionPolicy Bypass -File scripts/provisioning/Test-NativeStageAV2.ps1 -ApprovedContractSha256 '<independently-reviewed-v2-digest>'
```

The temporary process execution policy does not change machine policy. Tests use
synthetic files and isolated settings; the Java helper tests omit JDBC from their
classpath. They do not start Spring, connect to PostgreSQL or contact providers.
Failures use fixed redacted messages. Retain sanitized outcomes and stop; do not
dump configuration, secrets or raw nested errors, refresh pins, repair or retry.

## Next bounded Stage A authorization

After accepting all offline checks, separately authorize one owner-operated
read-only attempt through `scripts/provisioning/Invoke-NativeStageAV2.ps1`.
The authorization must identify the adapter and contract hashes, an approval
reference, the existing JDK 21 and pinned JDBC 42.7.11, a fresh owner-approved
external evidence directory, and the following unchanged scope:

- `127.0.0.1:55432`, PostgreSQL 18.6, cluster `7702826009631100992`, data directory
  `D:/Yogendra/pg18-test-cluster/data`, UTC, SCRAM-SHA-256.
- Administrator `evidence_fixture_admin`, masked input in the persistent owner
  console. No credential file, environment password, pipeline or redirected I/O.
- Initial administrative database `postgres`; bounded read-only history queries
  to `evidence_fixture_flyway13` and `evidence_fixture_flyway14` only, with repeated
  identity checks and existing protected OID/history assertions.
- Exact proposed databases/roles must remain absent. No adoption of collisions.
- Only the pinned harness's fixed read-only query set; no user SQL, role/database
  creation, migrations, grants, cleanup, application startup or provider requests.
- One attempt marker, bounded timeouts, rollback/close and preserved evidence;
  stop on failure with no retry.

The v2 adapter defaults to dry-run validation. `-Execute` additionally requires
the separate approval reference and persistent console. This runbook does not
grant that execution authorization. Application runtime readiness remains NO_GO.
