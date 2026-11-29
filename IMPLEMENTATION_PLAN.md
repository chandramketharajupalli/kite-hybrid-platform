# Kite implementation plan

## Goal and working method

Target: readiness for the owner's intended intraday trading start on **1 January 2027**.
Implement the existing agreed strategies on the existing Windows machine at
`D:\Yogendra\kite-hybrid-platform`. Keep optional infrastructure and other
enhancements deferred. The existing engineering and trading safeguards apply.

The local Windows Codex session owns execution. Use this file as the single
current plan and status record. Preserve local staged and unstaged work when
synchronizing `develop`. Continue authorized work within the active
milestone; involve the owner for private password entry, broker login or a
genuinely missing decision. Timebox a concrete blocker to two hours, then report
the cause and simplest same-machine alternative without repeatedly retrying.

## Working branch

Use **`develop` only**, as directed by the owner on 28 November 2026.
The committed feature work through `5478b5442ed54672089068f0b945a79e99d12f0c`
was integrated into remote `develop` by fast-forward, preserving all 38 commits.
No feature or preservation branch is to be created for subsequent work.

The latest local report lists six staged files and an existing preservation
branch. A remote merge does not move or commit those local files. The local
Codex session must preserve them, update the existing `develop` checkout without
discarding work, and incorporate reviewed local changes there. Keep existing
history; do not delete branches or use reset/force-push to make the checkout clean.

Routine work already authorized by the owner continues without repeated
confirmation. Request only the specific private interaction or missing decision
needed to proceed. Follow the latest owner-authorized scope below; preserve
historical attempt records without applying their consumed approval as a veto
on a newly authorized operation.

## Completed milestone: working local database connection

**COMPLETE — 29 November 2026, verified from the owner's pasted Windows terminal
output.** The existing server started successfully, accepted the entered password
and returned this result inside a read-only transaction:

| Field | Verified value |
| --- | --- |
| Database user | `phase1456_cluster_admin` |
| Database | `postgres` |
| Server address | `127.0.0.1` |
| Server port | `55434` |
| System identifier | `7703302551191064340` |

The query completed with `BEGIN`, one result row and `ROLLBACK`.
The rollback intentionally ended the read-only verification transaction; it was
not an authentication failure. The server was left running by that command.

The entered password works. **Do not reset it or initialize a fresh cluster to
solve the previous connection refusal.** The pending reset/fresh-setup fallback
is no longer needed and is superseded by this successful result. Keep the
credential private and preserve the existing data directory:
`C:\Users\Chandram K\AppData\Local\KiteLocalDevelopment\postgres18-55434\data`.

This record proves the local PostgreSQL connection. It does not claim application
startup, provisioned application schemas/roles or genuine Kite authentication.
The remote reviewing chat did not execute the Windows commands.

## Active milestone: application startup on the existing Windows machine

Continue on `develop` using the verified 55434 cluster. Do not reopen password
recovery or create another infrastructure workstream.

### Concrete source findings

- `DevelopmentDataSourceGuard.java` currently pins the application URL to
  `jdbc:postgresql://127.0.0.1:55432/phase1447o_app_dev` and runtime role
  `phase1447o_app_runtime`. The old 55432 binding must be deliberately aligned
  with the verified 55434 cluster while retaining the dedicated application
  identity and the guard's other checks.
- `scripts/Start-NativeDevelopment.ps1` is a validation-only preparation script,
  including without `-DryRun`; it contains no application-start path. Do not
  report it as a running application.
- `scripts/Use-DevelopmentInfrastructure.ps1` requires Docker/Compose and writes
  a 5432 datasource URL. Do not use that loader for this native 55434 setup.
- Flyway and SQL initialization are disabled in the current configuration.
  The successful bootstrap connection does not establish that the application
  database, role, grants or tables exist.

### Next implementation and execution steps

1. Correct the existing native application target to the verified cluster and
   run the relevant configuration regressions. Preserve the loopback restriction,
   dedicated runtime identity and trading safeguards; do not remove the guard
   or configure Spring with the bootstrap superuser to force startup.
2. Check the existing application database/runtime-role state locally. Reuse
   existing valid bindings and complete only the application setup required on
   this same cluster. Keep credentials in the local private configuration.
3. Use the existing JDK 21 and Maven entry point with an explicitly active
   `development` profile and the application datasource binding. Use
   `-Duser.timezone=UTC` for the application JVM. For this initial startup keep
   Kite REST, market data and order execution disabled, PAPER mode selected,
   live trading disabled and the emergency stop enabled.
4. Verify the actual Spring Boot startup and local
   `/actuator/health/readiness` result with database health included. The basic
   disabled-feature startup does not require enabling Entra/TLS or Redis.

The Maven entry point, after the configuration is corrected, is
`mvnw.cmd -pl apps/trading-core -Dspring-boot.run.jvmArguments=-Duser.timezone=UTC spring-boot:run`.
This is not a claim that the current unmodified 55432 configuration can launch
against 55434.

**Done when:** the application runs locally with its intended application
database/runtime role, readiness reports UP, and provider/trading operations
remain disabled during this startup verification.

## Queued milestones

1. **Genuine Kite authentication:** complete the owner-assisted real login,
   callback validation, token exchange and intended encrypted-store readback.
2. Resume the existing strategy implementation and validation plan.

## Session update format

Completed | Verified result | Current blocker | Next action

Update this file when the active milestone advances. Do not claim application
startup, database connectivity or genuine authentication from source review.
