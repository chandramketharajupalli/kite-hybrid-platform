**Phase 14.50: Stage B preparation is blocked by PUBLIC access.**

The successful retained Stage A attempt is
`stage-a-v2-88be87cb12f8400aa8abd1602121c3c0`, under the owner temporary
`kite-stage-a-v2-phase1449f-af657df7f9404ab8bb1c48497489f9e2` directory.
It verified PostgreSQL 18.6 at `127.0.0.1:55432`, cluster
`7702826009631100992`, `D:/Yogendra/pg18-test-cluster/data`, UTC and SCRAM.
Both proposed databases and all three roles were absent. Retained V13/V14
histories matched. Do not repeat Stage A simply to regenerate this evidence.

The same evidence records PUBLIC CONNECT and TEMPORARY on
`evidence_fixture_pg18a`, `evidence_fixture_flyway13`,
`evidence_fixture_flyway14` and `postgres`, plus PUBLIC CONNECT on `template1`.
PUBLIC includes every role. A narrow explicit grant, per-role revocation or
NOINHERIT does not remove rights received through PUBLIC. The existing broad
SCRAM HBA rules authenticate these identities without restricting their database
targets. A JDBC URL guard protects this application path, but does not constrain
someone using a runtime credential through a different client.

Strict isolation therefore cannot be achieved within the present scope. No
protected database ACL or HBA change is authorized. The executor rejects
`-Execute` before prompting, loading a JDBC driver, creating attempt evidence or
connecting. Its standalone Java entry point also rejects execution. No flag or
boolean in a snapshot can waive this decision. Operational readiness is NO_GO.

The new `NativeProvisioning.StageB.v1` preparation contract, revision
`phase-14.50-r3`, preserves the original `NativeProvisioning.v2` bytes and digest
`5B6DDBA8413E54E58A503853CDE694EA91806BF6D0D77CF850EECF648BD40517`.
It verifies all 87 original pins and the exact original worktree plus the eight
explicit new Stage B paths. The old Stage A current-worktree gate will reject
these new paths; that historical behavior is retained. The new validator checks
the original file/shape rules and its own exact expanded inventory; it does not
disable or rewrite the historical gate. Its digest is supplied independently
for offline review. It is not execution approval, and there is no refresh command.

`stages/B-create-proposed.sql` contains the exact seven-statement dormant
proposal: three NOLOGIN, PASSWORD NULL roles with no cluster privileges or
memberships; two databases owned by the migrator, copied from `template0` with
connections disabled; and revocation of PUBLIC rights only on those two newly
created databases. No existing resource is adopted or modified. The Java
coordinator permits only these fixed statements and records each created OID
before continuing. It rechecks identity, protected resources, safe attributes,
memberships, sessions, isolation and exact ownership/provenance before every
operation. A partial or uncertain creation stops without retry or cleanup.

Dormant roles and closed databases are staging measures. They do not establish
isolation for future LOGIN roles. They also differ from the earlier runbook's
completed Stage B LOGIN state. The owner must explicitly approve a revised
credential/activation boundary before any implementation is activated. Creation,
Stage C migrations and Stage D grants remain separate approvals. No LOGIN,
ALLOW_CONNECTIONS true, migrations, grants or password-bearing SQL is included
in this proposal.

The candidate has a synthetic transport interface for deterministic lifecycle
tests and no live JDBC transport. Credential handling is likewise a tested
in-memory boundary, not a provisioned credential path. A future reviewed version
must collect administrator and three separate role credentials using bounded,
masked owner-console input, reject reuse and failed confirmation, and clear
mutable buffers on every exit. No credential may come from command arguments,
environment variables, generated SQL, evidence files or logs. SCRAM assignment
and verifier checks need a reviewed server-side logging boundary; disabling
client exception details alone does not establish secrecy for credential DDL.
No credential is collected or assigned by this blocked release.

The least disruptive isolation proposal is role-specific HBA policy that allows
each runtime role only its own database, permits the migrator only the two new
databases, then rejects those roles elsewhere before existing broad rules. It
must cover every reachable local/network/SSL/GSS path and preserve existing
administrator/test access. This requires separate owner authorization and review
of exact rule ordering, reload/verification, failure handling and affected users.
Alternatively, changing protected PUBLIC ACLs requires a separate impact review
and replacement access plan. Neither remedy is implemented here. HBA denial
restricts connections; it does not erase PUBLIC ACLs or justify pretending they
were revoked. A future isolation validator must explicitly model the selected
mechanism, with a new contract revision and independent fingerprints.

Before any future Stage B connection or creation, require all of:

- An approved, implemented and independently verified isolation design.
- An approved dormant-versus-LOGIN credential/activation boundary.
- A reviewed live transport and secure SCRAM credential-delivery/logging design,
  with deterministic offline tests and a new versioned contract/approval packet.
- Exact approved source, driver and JDK fingerprints, protected external evidence
  custody, a fresh one-attempt marker, and explicit owner execution authorization.
- Fresh in-session identity, absence, role attributes/memberships, protected OIDs,
  session/prepared-transaction and isolation checks immediately before creation.
  Retained Stage A evidence is historical support, not a substitute for fresh guards.
- No protected resource mutation, arbitrary SQL, automatic retry, adoption,
  cleanup, application startup, provider authentication or trading activation.

The offline preparation command is
`powershell.exe -NoProfile -NonInteractive -ExecutionPolicy Bypass -File scripts/provisioning/Invoke-NativeStageB.ps1 -ReviewedContractSha256 <reviewed-digest>`.
Its successful result still says `PHASE_14_50_STAGE_B_BLOCKED`. The targeted
PowerShell test script uses the same digest; standalone Java tests compile with
the installed JDK 21 and no JDBC JAR. Test fixtures are synthetic and never grant
production authority. The original successful and failed Stage A evidence and
all historical investigation records must remain unchanged.
