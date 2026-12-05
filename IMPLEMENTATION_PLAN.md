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

## Verified on Windows, 5 December 2026

| Area | Working result | Next action |
| --- | --- | --- |
| Application startup | **Complete.** The existing 55434 cluster started once and matched system ID 7703302551191064340. The restricted application runtime connected successfully. At 13:47:22 IST, loopback HTTP readiness returned 200 with status UP. The application process held ten established JDBC connections to 55434. | Use the confirmed startup as the baseline for the separately authorized owner-interactive Kite login. |
| Genuine Kite authentication | **Approved, local launch blocked before setup.** Windows PowerShell 5.1 policy rejected the script. Port 55439 is vacant and the retained paper fixture matched its hashes. The focused isolated-route suite passed 26 offline tests. The account's registered callback, auth database setup and genuine token readback remain unverified. | Use the installed Microsoft PowerShell 7.6.9 host with its existing policy for a newly authorized local launch. Confirm the exact developer-console Redirect URL before starting the existing isolated Java flow. |
| Existing strategies and historical backtesting | Python 3.12.16 passed 145 backtest, causal execution, research import and signal tests. The six existing strategies completed all 13,380 synthetic combinations in 56.875 seconds. Six fabricated bars were used and zero genuine combinations qualified. | Use the existing strategy and causal execution contracts. Obtain permitted five-minute data and confirm the applicable acquisition and retention terms before genuine qualification. |
| Paper validation | N25 verified halted paper startup and access controls. N33 verified the synthetic loopback HTTPS workflow, and N40 verified matching ledger reconciliation after restart. N48 initialized its disposable database but stopped before any workflow or end-of-day check. | Continue with the existing paper ledger and controlled synthetic inputs. Verify a complete risk and end-of-day session through the application path. |

N46's retained result is **FAILED** at INITDB readiness. Its coordinator sent
the old policy to the helper. The attempt initialized and started zero
databases, and its preservation check passed. N48 passed that readiness gate
but could not adopt its newly started fixture because its filesystem module
hash was stale. N49 verified one fast shutdown of 55442 with zero retries.
The original postmaster and listener are gone, 5432's identity matched, and N49
verified the pinned evidence and the existing server log prefix. The N49
stop-only run performed no startup, SQL, or broker requests.

The simplest startup route is the existing 55434 cluster and the application
launcher under the already permitted PowerShell 7 host. Windows PowerShell 5.1
reports Restricted on this machine. The launcher now supports Windows
PowerShell 7 under the existing execution policy. Reuse the retained
bootstrap password in the local masked prompt and the restricted application
role created or reused by the initializer.

## Working branch

Use **`develop` only**, as directed by the owner on 28 November 2026.
The committed feature work through `5478b5442ed54672089068f0b945a79e99d12f0c`
was integrated into remote `develop` by fast-forward, preserving all 38 commits.
No feature or preservation branch is to be created for subsequent work.

The original working tree has overlapping local edits against remote
`develop`. The 5 December changes were tested in a clean `develop` checkout
under the ignored workspace target directory so the original work and
evidence could stay in place. Integrate reviewed local changes when
synchronizing the original checkout without discarding work. Keep existing
history and use ordinary fast-forward pushes.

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

## Completed milestone: application startup on the existing Windows machine

On 5 December 2026 the owner launched PostgreSQL 18.6 once from the existing
data directory on port 55434 and completed the local masked prompt. The
initializer verified the restricted `phase1447o_app_runtime` connection to
`phase1447o_app_dev` before launching the development application. Its Windows
DPAPI credential file is present for subsequent starts. PostgreSQL reports
the expected system identifier and both the database and application are
running on loopback. The protected 5432 service matched its recorded identity
after startup and again after readiness.

At 13:47:22 IST, `http://127.0.0.1:8080/actuator/health/readiness` returned HTTP
200 and `{"status":"UP"}`. The readiness group includes `readinessState` and
`db`. Windows independently showed ten established JDBC connections from the
Java listener to the verified 55434 postmaster. The approved launcher disables
Flyway, SQL initialization, Kite requests and live trading, and leaves the
emergency stop enabled.

### Implemented startup path — 29 November 2026

The application target now uses port `55434`. The fixed application and registry
database/role identities and all other datasource guard predicates are retained.
Four affected configuration test classes include explicit rejection of the
retired 55432 port and bootstrap identities.

The executable entry point is now `scripts/Initialize-LocalApplication.ps1`.
Run it in an allowed **PowerShell 7** session on Windows from the reviewed
`develop` checkout. Windows PowerShell 5.1 is also supported where authorized:

```powershell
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

- **Passed on Windows:** the four startup binding test classes, the 20 JDK-only
  database-helper tests using transaction-aware JDBC fakes, and the seven
  inert PowerShell checks. The mock session tests used local loopback and the
  cached Mockito test agent at JVM startup.
- **Passed on Windows:** one start of the existing 55434 server, restricted
  runtime authentication, foreground application startup, and readiness UP
  with independently observed JDBC connections. No migration or broker call
  was part of the startup.

## Next milestone and queued work

### Genuine Kite authentication

The owner approved one genuine login with no orders or live trading. The
startup transcript and live localhost status confirm the application at
`127.0.0.1:8080` is ready with Kite disabled. The isolated login application
requires the restricted `kite_auth_diagnostic_app` role and
`kite_auth_diagnostic` database on loopback port 55439. The port is idle, the
recorded fixture for it is the N26 paper database, and the authentication
guard excludes the running 55434 cluster. No dedicated authentication store
or private configuration source has been verified. No provider request or
login attempt was made.

The owner then approved a fresh auth-only PostgreSQL directory on 55439. The
local initializer uses the installed server, loopback SCRAM, and the two
existing authentication table definitions. It uses masked password prompts,
grants the dedicated application role only the required access, and checks the
role with a synthetic transaction that rolls back. The PowerShell source
passed syntax checks. One local Windows PowerShell 5.1 invocation was denied
under Restricted before the script ran. No directory, database, listener or
role verification marker appeared. The installed Microsoft PowerShell 7.6.9
host was verified under its existing RemoteSigned policy. The local scripts
await the real Windows runtime check before publication. The 5432 and 55434
identities and the stopped paper fixture hashes were rechecked.

The owner checks the Redirect URL for the same app in the Kite Connect developer
console. Verify its exact scheme, host, port and callback path against the
configured isolated listener. If the registered port is already occupied,
resolve that before generating a login URL. After the isolated store and
callback are verified, open `/api/broker/kite/auth/login` on that exact origin
once and complete the official login in the same browser. The callback must
return `DIAGNOSTIC_AUTHENTICATED` and the local status must subsequently report
`authenticated=true` and `tradingAuthority=false`. The isolated route gates
success on saving ciphertext to PostgreSQL, reading it back through JDBC,
decrypting it, and comparing the token and timestamps locally.

Resume the existing strategy implementation and validation plan in parallel
where inputs are already authorized.

## Session update format

Completed | Verified result | Current blocker | Next action

Update this file when the active milestone advances. Do not claim application
startup, database connectivity or genuine authentication from source review.

