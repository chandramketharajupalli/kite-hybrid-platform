# Native Stage A read-only preflight

Phase 14.48C adds an owner-operated Stage A adapter. It preserves all four
Phase 14.48A files and all eight Phase 14.48B files. It does not implement Stage
B, C or D execution, database creation, migrations, grants or cleanup.

## Fixed scope

The adapter requires the explicit target `127.0.0.1:55432`, PostgreSQL 18.6,
system identifier `7702826009631100992`, data directory
`D:/Yogendra/pg18-test-cluster/data`, UTC and SCRAM-SHA-256. The existing
administrator is `evidence_fixture_admin`; the administrative connection is to
`postgres` on that isolated cluster only. No port 5432 connection is permitted.

The proposed databases `phase1447o_app_dev`, `phase1447o_registry_dev` and roles
`phase1447o_migrator`, `phase1447o_app_runtime`, `phase1447o_registry_runtime`
must be absent. A collision is a failure, never an ownership claim or invitation
to adopt, drop or recreate the resource.

Bounded read-only connections to retained `evidence_fixture_flyway13` and
`evidence_fixture_flyway14` inspect their public Flyway history. Identity must
match again on each connection. Existing historical OIDs are 16389 and 16902;
the protected `evidence_fixture_pg18a` OID is 16388. Expected owner is
`evidence_fixture_admin`. The protected databases are never mutation targets.
The main `kite_hybrid_dev` database is not opened; catalog findings from the
isolated cluster must not be confused with the main instance.

## Owner console and credentials

Use the existing persistent interactive Windows PowerShell console. Do not use
an IDE terminal with redirected I/O, a transient new window, a pipeline, or a
background helper. Both of these checks must return `False`:

```powershell
[Console]::IsInputRedirected
[Console]::IsOutputRedirected
```

The adapter rejects redirected input/output before attempting a connection.
The Java process independently requires a console and prompts for the existing
administrator password using masked console input. Prompt time is bounded;
expiry, blank input or cancellation must stop the attempt without retry.

This adapter uses interactive authentication only. Do not supply a password,
password file, environment credential or command argument. Nonempty
`-CredentialReference` and `-Sql` options are rejected. The Phase 14.48B secret
reference template is for later provisioning custody; it is not a Stage A input.
No credential values, verifiers or authentication tokens belong in evidence.
JVM override variables and arbitrary classpath injection must be absent.

The JDBC properties require SCRAM-SHA-256 and establish read-only sessions with
bounded connection/query/socket timeouts. Transaction rollback/connection close
and credential-reference clearing happen on completion or failure. Java strings
used internally by JDBC cannot be promised cryptographically erased from memory;
the short-lived process must exit after the bounded attempt.

## External evidence custody

The owner selects an existing approved directory outside the repository for
`-EvidenceRoot`. It must have a restrictive Windows ACL, approved ownership and
no reparse-point or UNC path. Do not point at an old attempt directory. The
adapter creates a fresh child with restricted ACLs and preserves compiler/process
exit status, query inventory, source/artifact fingerprints and sanitized findings.
It must not overwrite any prior report or silently reuse an attempt.

Select an already installed Java 21 JDK and the locally cached PostgreSQL JDBC
42.7.11 JAR. No dependency is downloaded. The default dry run checks inputs only;
it does not compile, launch Java or connect to PostgreSQL. With `-Execute`, the
adapter compiles only its external Stage A harness into the new evidence child,
then launches that harness with the literal `'-Duser.timezone=UTC'` argument.
The Kite Hybrid Platform application is never compiled or started by this adapter.

## Owner-run command

Run the new offline suite before the authorized live attempt:

```powershell
powershell.exe -NoProfile -NonInteractive -ExecutionPolicy Bypass -File scripts/provisioning/Test-NativeStageA.ps1
```

This suite must not open database connections. Compare the final accepted test
fingerprints with the PowerShell adapter, Java harness, test sources and JDBC JAR
before live execution; a changed input requires fresh targeted testing. Preserve
the twelve prior-phase fingerprints and all fourteen migration fingerprints too.
Do not infer test acceptance merely from an existing output directory.

From `D:\Yogendra\kite-hybrid-platform`, replace only the evidence-root placeholder
with the existing owner-approved protected directory. This placeholder is not an
approved location. The remaining values below are the fixed approved target.

```powershell
$stageA = @{
    ServerHost = '127.0.0.1'
    Port = 55432
    ClusterIdentifier = '7702826009631100992'
    DataDirectory = 'D:/Yogendra/pg18-test-cluster/data'
    Administrator = 'evidence_fixture_admin'
    AdministrativeDatabase = 'postgres'
    Stage = 'A'
    JavaHome = 'C:\Program Files\Java\jdk-21.0.12.1'
    JdbcJar = Join-Path $env:USERPROFILE '.m2\repository\org\postgresql\postgresql\42.7.11\postgresql-42.7.11.jar'
    EvidenceRoot = '<existing-owner-approved-protected-external-directory>'
}
.\scripts\provisioning\Invoke-NativeStageA.ps1 @stageA
```

Only after the offline tests and dry-run checks pass, run the single authorized
Stage A attempt in that same persistent console:

```powershell
.\scripts\provisioning\Invoke-NativeStageA.ps1 @stageA -Execute
```

Do not pipe, redirect or transcript the interactive invocation. Do not automatically
repeat it on a nonzero exit. The adapter records sanitized evidence itself.
If script policy blocks a reviewed script, use the owner's established approved
process-scoped policy; never change machine policy or start another console merely
to bypass the interactive guard.

## Evidence interpretation

Stage A inspects identity, resource absence, database owners, PUBLIC CONNECT
exposure, role collisions, sessions/prepared transactions and retained migration
history. SQL comes from the harness's immutable query allowlist; arbitrary shell
interpolation and supplied SQL scripts are not accepted.

HBA rule inspection excludes secret-bearing options and raw parser-error text.
First-match ordering matters. An unresolved earlier rule must not be skipped to
find a convenient later SCRAM rule. The parsed HBA file is not, by itself, proof
of the currently loaded rules; actual JDBC SCRAM enforcement and any configuration
freshness checks must be distinguished in the report.

Because the proposed runtime roles must be absent, their concrete memberships and
effective inherited privileges do not yet exist. Report that as not instantiated,
not as verified zero privilege. PUBLIC database CONNECT findings show potential
exposure that new roles would inherit. Creating roles later does not automatically
isolate them from databases with PUBLIC CONNECT. Do not modify existing database
ACLs or HBA to close that exposure in Stage A.

Matching protected database OIDs/owners and Flyway history proves those observed
metadata/history invariants only. It is not a full fingerprint of every retained
table, row or ACL, nor proof that the main PostgreSQL instance was inspected.

PowerShell preflight rejection exits 20 and harness compilation rejection exits
21. Once Java runs, its exact process exit code is recorded in process-status;
the adapter propagates it after preservation checks pass. A later preservation
failure instead rejects the adapter and must not hide the recorded child status.
Use result and process-status evidence together. The attempt marker is consumed
before compilation, so a compilation or output-directory failure can leave only
that marker and a sanitized adapter failure. This does not demonstrate a JDBC
attempt. A missing result or premature console termination is indeterminate,
never a successful preflight. Preserve that attempt and do not retry automatically.

## Stage B boundary

Stage A success is not resource-creation authorization. Before Stage B, obtain
separate approval bound to the exact cluster, the two database names, the three
role names, newly verified absence, credential custody and PUBLIC-access findings.
The Stage B executor must repeat live identity/absence checks immediately before
each mutation and record every resulting OID and creation provenance. It is not
part of this Stage A adapter. No automatic retry, migration, grants, rollback by
deletion or cleanup is authorized here.

AutoGit INACTIVE. Protected Trading APIs DENY-ONLY. Live orders DISABLED.
Operational readiness NO_GO.
