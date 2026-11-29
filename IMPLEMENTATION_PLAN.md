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

### Implemented startup path — 29 November 2026

The application target now uses port `55434`. The fixed application and registry
database/role identities and all other datasource guard predicates are retained.
Four affected configuration test classes include explicit rejection of the
retired 55432 port and bootstrap identities.

The executable entry point is now `scripts/Initialize-LocalApplication.ps1`.
Run it in **Windows PowerShell 5.1**, from the existing `develop` checkout after
synchronizing this change while preserving the existing staged/unstaged work:

```powershell
Set-Location 'D:\Yogendra\kite-hybrid-platform'
.\scripts\Initialize-LocalApplication.ps1 -Start
```

The command uses an existing JDK 21 and the repository Maven wrapper. It installs
no JDK, database server, Docker or other infrastructure. An existing JDK can be
selected explicitly with `-JavaHome` if automatic discovery cannot find it.

The command performs these steps in order:

1. Require the already-running local PostgreSQL listener on 55434. Run the four
   targeted Java configuration test classes, compile/run the database helper's
   20 isolated tests and run the inert PowerShell launcher checks before
   attempting database setup.
2. Ask for the **existing, working bootstrap password** in a local masked prompt.
   Verify the server's exact system identifier, port, address, PostgreSQL major
   version and bootstrap account before any database mutation.
3. Inspect the dedicated application resources. Reuse a complete valid resource
   set without password or privilege changes. Otherwise create only the missing
   restricted owner/runtime roles and `phase1447o_app_dev` database on this
   cluster, or resume a helper-marked partial setup. Preserve and reject an
   unrelated or unproven collision; do not reset passwords or delete resources.
4. For a new runtime account, generate its password and save a Windows
   DPAPI-encrypted `PSCredential` in the private local application directory
   **before** creating the role. Existing account credentials are requested
   locally only if no saved credential is available. No password is printed,
   placed on a command line or committed.
5. Prove a fresh connection as `phase1447o_app_runtime`, verifying the
   application database and effective restrictions. This milestone grants only
   database `CONNECT`; it runs no schema migrations. The disabled-feature
   startup and JDBC health check do not require application tables yet.
6. Start the actual `TradingCoreApplication` in the foreground with explicit
   `development` profile, UTC, loopback HTTP and the dedicated runtime identity.
   Kite REST, market data, order execution, live trading, Entra and Redis health
   remain disabled; PAPER mode and the emergency stop remain enabled. Flyway and
   SQL initialization remain disabled.

The bootstrap setup and application processes use temporary process settings;
the command does not change global Java or environment configuration. The
runtime credential is kept at:

```text
%LOCALAPPDATA%\KiteLocalDevelopment\postgres18-55434\application\phase1447o-app-runtime.credential.xml
```

The foreground console stays open while the application runs. Check readiness
in another local PowerShell window:

```powershell
Invoke-RestMethod 'http://127.0.0.1:8080/actuator/health/readiness'
```

**Done when:** the actual application starts and this endpoint returns
`status: UP`, including a successful JDBC health check. Record that local
response before marking this milestone complete.

For subsequent starts, `scripts/Start-LocalApplication.ps1` can reuse the saved
runtime credential without the bootstrap account. It accepts `-JavaHome` for an
existing JDK 21 and `-Port` if a different local HTTP port is needed.

The historical `Start-NativeDevelopment.ps1` remains a validation-only
preparation script. The Docker/Compose-based `Use-DevelopmentInfrastructure.ps1`
does not apply to this native setup. Neither is the new startup entry point.

### Validation and execution status

- **Passed here:** compilation and 20 executable JDK-only database-helper tests
  using transaction-aware JDBC fakes; Java source syntax checks; independent
  source reviews of the helper, launcher, initializer and relevant Spring
  startup/health configuration.
- **Pending on Windows:** the four-class Spring/JUnit gate, inert PowerShell
  execution, actual SQL setup/runtime authentication, Spring Boot startup and
  HTTP readiness. These are built into or immediately follow the command above.
- No Windows database setup, application launch or provider request was executed
  from the remote reviewing chat. This source implementation is ready for local
  execution; it is not evidence of a running application.

## Queued milestones

1. **Genuine Kite authentication:** complete the owner-assisted real login,
   callback validation, token exchange and intended encrypted-store readback.
2. Resume the existing strategy implementation and validation plan.

## Session update format

Completed | Verified result | Current blocker | Next action

Update this file when the active milestone advances. Do not claim application
startup, database connectivity or genuine authentication from source review.

