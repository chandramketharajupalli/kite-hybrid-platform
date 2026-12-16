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

## Launch-critical status, 16 December 2026

**Genuine historical qualification is blocked on a licence that covers the
required data handling.** Zerodha replied in ticket `600882` on 10 December
2026 at 10:24 IST (Gmail message `1a25e4de55c128bc`). It reiterated that
raw Kite market data cannot be stored, including in RAM, and could not
confirm an exemption for rolling or session buffers or incremental parsing. It
suggested a suitably licensed exchange-authorized historical data vendor.
It permits retention of non-reconstructable derived indicators and aggregate
metrics subject to exchange data-use rules. Obtain explicit coverage for the
frozen study and retention after expiry. The current Java transport and
Python evaluator require raw input buffers, so keep genuine Kite acquisition
closed for both the INFY sample and the full universe.

Prioritize licensed five-minute NSE cash-equity OHLCV with the full frozen
twelve-month coverage. The earlier TrueData and Global Datafeeds products
advertised six and 4.5 months respectively. Ask for custom historical coverage
within the existing two-hour blocker timebox when owner authorization to
contact a provider is available. The fallback is NSE Data & Analytics
historical Capital Market trade data under a subscriber agreement and
licensed trade-to-candle conversion on the existing Windows host. Compare
written scope for local acquisition and processing, time and symbol
coverage, calendar and corporate actions, derived-summary retention and
deletion conditions. Verify the frozen mappings, including the `NSDL BSE`
label, without reducing the denominator. No eligible archive, signed licence
or complete dated coverage has been verified.
[TrueData history](https://feedback.truedata.in/knowledge-base/article/historical-data-availability-through-rest-api)
· [Global Datafeeds history](https://globaldatafeeds.in/global-datafeeds-apis/global-datafeeds-apis/introduction/type-of-data-available/)
· [NSE historical products](https://betanseapi.nseindia.com/static/market-data/eod-historical-data-subscription)
· [NSE data policy](https://betanseapi.nseindia.com/static/market-data/nse-data-policy)

The offline request plan covers the shared twelve-month span in four disjoint
IST ranges of 100, 100, 100 and 65 calendar dates. At most 4,460 initial
historical requests are needed if all 1,115 labels map, before failures or a
provider-required change to the plan. Even spacing of 333,333,334 ns respects
three starts per rolling second and puts the first-to-last request starts
24 minutes 46.33 seconds apart under ideal conditions. This estimate excludes
mapping, transfer, evaluation and any rate-limit delay. The plan performs no
dispatch. With the installed project Python on Windows, the
`strategy_engine.phase1460b.historical_runner --mode plan` module check passed
for 365 distinct dates and all frozen counts. `--mode genuine` returned exit 2
and `GENUINE_RESEARCH_NOT_AUTHORIZED`. The focused pytest collection was blocked
when Windows Application Control denied loading Python's `_overlapped`
extension. The direct CLI check used the existing permitted interpreter.
S01–S06, both frozen windows, all 13,380 evaluations and the 70%
stock-wise threshold with the existing sample, profitability, out-of-sample
and risk criteria remain in force. After written clearance, validate the
provider path on a bounded INFY sample before a full-universe run under its
documented permission. Verify both frozen windows, date and instrument
coverage, and immutable provenance before counting any genuine result.

Continue mock-based strategy-to-order work while acquisition is blocked.
Use retained synthetic evidence and add synthetic session work only for a
named mandatory acceptance gap. The eighth-session INFY exit remains
unverified. Its owner handoff and the disposable 55442 cluster stay paused.

**Third-session synthetic EOD readback is complete.** After the owner authorized
one restart and attended the masked prompt, the 10 December rebound seal ran
once on isolated `55442`. One fresh read-only JDBC transaction verified all
three dated EOD proofs, six unchanged fills, twelve journal entries and a
reconciled flat ledger with zero reservations at risk revision 11. The cycle
verified one startup, one workflow, one clean shutdown and preservation of
protected `5432` and its listeners. Independent Windows metadata confirmed
`55442` was shut down at 09:35:55 IST with no listener, and the `5432` service
and listener PIDs matched the seal. The connection closed. There were zero
SQL writes, retries, Kite requests or live trades. The owner-exit receipt
`E662398E34DCFBAE08309BA55BDE41DB9CA44E1652CD34F67D216C7BE5BC5245`
binds cycle `251C6CB413C60F45C3D5C86705B14FFA23F116CDC25C1DCF50CDD6CE6EDF823D`
and workflow `9052E3A7DCE0E9248548EEFDA383F135968274AB7DDC597042B9A1BF823364C3`
under the rebound seal below. This completes the pending synthetic restart
check.

**Live acceptance:** verify the account's retail-algo classification and broker
undertaking, the Windows egress IP against the app allowlist, order tagging and
rate policy, and allowed segment, product and order types with Zerodha. The
Kite adapter currently emits `MARKET` and `SL-M` without `market_protection`.
Do not select those types for acceptance on that evidence. Confirm the allowed
bounded order type before changing the adapter or choosing a candidate. The
controlled one-order path also needs a legitimate risk-approved candidate.
The only main-source caller of `OrderApplicationService.place` is
[`StrategyOrderCoordinator`](apps/trading-core/src/main/java/com/kitehybrid/platform/strategy/application/StrategyOrderCoordinator.java).
It has no production invocation and builds `MARKET`/`DELIVERY`/`DAY` orders
for the reference strategy path. The controlled console starts from an
existing candidate and its documented creation invocation is fixture-only.
The mock-tested intraday proposal boundary below accepts an explicitly
versioned signal and a Java-owned eligibility result. It retains the
production gates. Review the actual candidate source and order parameters
after genuine qualification and account clearance. The path also needs fresh same-JVM
session and market data, operational schema and recovery/reconciliation
evidence, reviewed limits and a separately authorized one-use arm.
Application JDBC readiness and isolated account authentication
are already verified. Production automated execution and live acceptance are
unverified. Keep PAPER, live disabled and the emergency stop set.
[NSE retail algo circular](https://nsearchives.nseindia.com/content/circulars/INSP77559.pdf)
· [Zerodha Kite Connect FAQ](https://support.zerodha.com/category/trading-and-markets/general-kite/kite-api/articles/kite-connect-api-faqs)
· [Kite order parameters](https://kite.trade/docs/connect/v3/orders/#regular-order-parameters)
· [Controlled one-order procedure](docs/runbooks/controlled-one-order-live-test.md)

## Verified on Windows, 5 December 2026

| Area | Working result | Next action |
| --- | --- | --- |
| Application startup | **Baseline verified, currently stopped.** The existing 55434 cluster matched system ID 7703302551191064340. At 13:47:22 IST, the development application returned loopback readiness UP with ten established JDBC connections. The foreground console stop used to release 8080 also cleanly stopped 55434. | Start the development application and 55434 again under their own startup scope when needed. |
| Genuine Kite authentication | **Owner-assisted token and read-only access verified.** One real token exchange matched the expected Zerodha account and app. Encrypted 55439 readback passed. The stored token passed one profile check and one NSE instrument check for `INFY`. Trading authority remained false. | Keep the existing callback state and cookie checks mandatory and the verified owner token in its isolated scope. |
| Existing strategies and historical backtesting | The causal pipeline published 13,380 synthetic qualification rows in 147.125 seconds, with zero genuine qualifications. The bounded INFY sample passed from a mocked Kite response through the existing Java adapter and in-memory S01–S06 runner. The registered app shows active historical-data entitlement with a 5 January 2027 expiry. | The 10 December reply in ticket `600882` provides no confirmed Kite buffer exemption. Establish a written exchange-authorized source, verify the bounded INFY sample, then qualify the full frozen universe under its documented scope. |
| Paper validation | **Durable synthetic EOD and protective exits passed.** Disposable `55442` verified EOD risk denials, cancellation and close-proof replay. A separate loopback HTTPS run verified stop-loss and target fills with fresh read-only PostgreSQL reconciliation. The fixture shut down cleanly and `5432` was preserved. The durable S01–S06 INFY replay verified six risk denials, 12 fills and an EOD close proof. A read-only restart confirmed all fills and the same EOD proof. A fresh multi-session fixture passed HTTPS rollover and a read-only restart verified the durable rollover, preserved EOD proof and closed recovery gate. | Carry forward the verified synthetic paper evidence. Genuine strategy qualification and applicable compliance clearance still gate live trading. |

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

The owner approved one genuine login with orders and live trading disabled.
The isolated login application uses the restricted
`kite_auth_diagnostic_app` role and `kite_auth_diagnostic` database on loopback
port 55439. Releasing port 8080 by stopping the foreground development console
also stopped 55434. Its control file confirmed the recorded identity and a
clean shutdown. Port 5432 continued under the same service and listener, and
the stopped N26 paper fixture's control and configuration hashes matched.

The owner then approved a fresh auth-only PostgreSQL directory on 55439. The
local initializer uses the installed server, loopback SCRAM, and the two
existing authentication table definitions. It uses masked password prompts,
grants the dedicated application role only the required access, and checks the
role with a synthetic transaction that rolls back. The PowerShell source
passed syntax checks. One local Windows PowerShell 5.1 invocation was denied
under Restricted before the script ran. The separately authorized launch used
the installed Microsoft PowerShell 7.6.9 host under its existing RemoteSigned
policy and completed once, with zero retries. `KITE_AUTH_STORE_READY` was
verified against the running loopback postmaster, private data directory,
and system ID `7715739081908755272`. The 5432 and 55434 identities still
matched, and the stopped N26 paper fixture's control and configuration hashes
matched. The isolated store remains running.

The owner confirmed `http://localhost:8080/api/broker/kite/auth/callback` from
the Kite Connect developer console. The scheme, host, port and path match the
isolated launcher, and the URL has no query or fragment. The first isolated
application startup inherited a JDBC readiness contributor that is absent
from its application context and exited before accepting a login. The
isolated profile now includes only its readiness state. The development
profile retains JDBC readiness. The local configuration regression and
related authentication and datasource tests passed (170 tests).
The corrected standalone application started on loopback. At 14:40:36 IST,
its status endpoint returned HTTP 200 with authentication and trading
authority both false.

The owner completed one interactive sign-in. The browser reached the exact
registered callback with a request token and a success status. The query
omitted `state`, and the callback returned `DIAGNOSTIC_REJECTED`. The
isolated state guard runs before exchange, so this run issued and stored no
access token. At 14:47:59 IST, an independent HTTP status check against the
same process returned `authenticated=false` and `tradingAuthority=false`.
Port 5432, the isolated 55439 listener, and the stopped paper fixture matched
their recorded identities. The development cluster on 55434 remained cleanly
stopped. The approved attempt ended at the rejection.

A follow-up checked the completed attempt using parameter names and presence
only. Kite documents forwarding the keys inside the URL-encoded
`redirect_params` query. [Official login flow](https://kite.trade/docs/connect/v3/user/#login-flow)

| Boundary | Names and presence | Evidence |
| --- | --- | --- |
| Application-generated login redirect | `v`, `api_key`, and `redirect_params` present. One decode of `redirect_params` yields the single key `state`. | Offline adapter tests. The isolated listener uses the same adapter. The live response header from the completed attempt was unavailable. |
| Broker and browser redirects | `redirect_params` and `state` presence unknown. | The reviewed project files and pasted evidence did not contain a redirect capture. |
| Final localhost callback | `status`, `request_token`, `action`, and `type` present. `state` absent. | The completed browser callback returned `DIAGNOSTIC_REJECTED`. |

The callback is the first **observed** boundary where state was absent. The
evidence cannot identify the hop that omitted it. The fresh offline suite
passed 153 adapter, redirect, cookie-binding, replay, and persistence tests
with zero failures or skips. The state and browser cookie checks remain
mandatory, and this follow-up performed no additional login.

#### Capture prepared for one owner-interactive login

The [offline worksheet](docs/runbooks/kite-redirect-capture.html) accepts
fixed parameter names with **Present**, **Absent**, or **Unobserved** choices.
Review the [capture procedure](docs/runbooks/kite-auth-callback.md#names-and-presence-capture-for-one-approved-diagnostic-login)
before starting the browser attempt. It uses the existing Chrome Network
panel with Preserve log. Only the worksheet report is retained. No HAR,
query values, cookies, form data, or full URLs are included in the report.

The four observations are the app's redirect, the first Kite login request,
the broker response targeting the registered callback, and the localhost
callback request. The worksheet keeps an unseen response distinct from an
inspected response with a missing parameter. A synthetic rehearsal verified
the worksheet controls, the boundary conclusions, and rejection of
non-allowlisted input. The offline Java suite passed 153 tests with zero
failures, errors, or skips. The capture changes are confined to the runbook
and offline worksheet. Existing state and cookie checks still gate exchange.

**Approved capture execution.** On 5 December 2026 the
prior, spent isolated process was identified on port 8080. Although the
process ancestry differed, releasing that listener also triggered a fast
shutdown of the isolated 55439 store. Its log confirmed clean shutdown at
15:03:51 IST. Control data confirmed system identifier `7715739081908755272`.
The old postmaster, pidfile, and 55439 listener were gone. Port 5432 kept its
verified service and listener identities, 55434 stayed stopped, and the
retained paper fixture matched its control and configuration checks.

The owner approved one start of the retained auth store. At 15:10:39 IST,
`pg_ctl` completed that start with zero retries. The system identifier,
data directory, loopback listener, and original log prefix matched. The
5432 server and service identities matched before and after startup. The
operation performed no initialization, provisioning, migration, or SQL.

The prior owner launcher entry stopped at the auth-store identity gate
when 55439 was down. It did not reach the browser. At 15:14:26 IST the
fresh isolated listener returned `authenticated=false` and
`tradingAuthority=false` on the exact registered origin. The owner reported
`DIAGNOSTIC_REJECTED` for the single browser attempt. At 15:19:53 IST the
same listener independently returned `authenticated=false` and
`tradingAuthority=false`. Encrypted token readback remains unverified.

The browser record shows the Kite `/connect/finish` response (302) as the
initiator of the localhost callback (403). The owner inspected that
response's `Location` and confirmed the top-level `state` key was absent.
The callback contained `action`, `type`, `status`, and `request_token` and
also lacked `state`. The application rejected it before token exchange.

State was already absent when Kite issued its final redirect. The initial
local redirect and first Kite ingress were unobserved, so the earlier
point of omission remains unverified. This update records only the
parameter names and presence, the routes, and the response statuses.

The owner approved the exact [Zerodha support draft](docs/operations/kite-connect-state-support-draft.md)
on 5 December 2026. The draft distinguishes the offline URL checks from
the observed callback and includes only names and presence as query
evidence.

Zerodha directs Kite Connect technical inquiries to its public developer
forum. Its support ticket system does not handle Kite Connect API support.
[Official API FAQ](https://support.zerodha.com/category/trading-and-markets/general-kite/kite-api/articles/kite-connect-api-faqs)
[Public developer forum](https://kite.trade/forum/discussions)

The owner approved a single public post and later reported posting the
exact draft. A discussion permalink was not supplied. The exact title
did not appear in the public forum results, and the signed-in profile
showed no discussions. The reported submission remains independently
unverified pending a public permalink. No additional post was submitted
and no Kite API login was retried.

The 55439 cluster and isolated listener remain running. The existing 5432
server and service, stopped 55434 cluster, and retained paper fixture matched
the preservation checks. No browser login retry or order was performed.

#### Owner-assisted local Kite authentication

The existing browser callback retains its mandatory state and cookie checks.
The separate Java console flow uses one manual official Kite login with the
registered loopback callback port free. The owner enters the expected Zerodha
account, the registered app credentials, and only the request-token value
at masked local prompts. The console does not open an HTTP endpoint. It
uses the existing adapter for one token exchange and compares the returned
account and API key with the owner-supplied values before persistence.
[Official Kite Connect login flow](https://kite.trade/docs/connect/v3/user/#login-flow)

The console uses the restricted 55439 role and existing PostgreSQL
AES-256-GCM store under a separate namespace. A fresh guarded readback must
match the token and timestamps. Only the fixed result is written to ignored
local output. The console starts without trading authority.

Run `scripts/Start-KiteOwnerConsoleAuthentication.ps1` from a visible local
PowerShell 7 console. The launcher takes the exact registered loopback URL
and a unique attempt ID. A request token belongs only in the masked Java
prompt. The owner completes one official login in a separate browser tab
after the console reports readiness.

The integrated offline authentication and encryption suite passed 201
tests with no failures or skips. A direct noninteractive invocation failed
closed before any exchange. The prior spent isolated web JVM was retired
by exact process identity. Port 8080 was free afterward, and the retained
5432 and 55439 PostgreSQL listeners matched their verified identities.

At 16:12:03 IST on 5 December 2026, the owner-assisted console reported
`VERIFIED` after one real exchange. The expected Zerodha account and API
application matched. The token was persisted using the encrypted store
and matched on a separate database readback. The masked prompt took only
the request-token value. The console process exited, and the local return
marker showed exit code 0. No order or live-trading action ran.

The earlier browser launcher briefly reopened before the console attempt.
Only its identified Java process was stopped. Port 8080 stayed free during
the console attempt. Subsequent checks confirmed the preserved 5432
service, the running isolated 55439 store, the stopped 55434 cluster, and
the retained paper fixture. The login through the existing callback was
not retried.

#### Read-only profile and NSE instrument check

The owner authorized one profile check and one NSE instrument check using
the verified owner-console token. The read-only Java entry point loads it
from the existing isolated 55439 namespace. The existing adapters issue a
profile GET and validate the expected Zerodha account and NSE access
before a GET of the NSE instrument master. The instrument check looks for
the published sample symbol `INFY` and validates its NSE cash mapping in
memory. The result contains only the checks and request counts.
[Kite profile API](https://kite.trade/docs/connect/v3/user/#user-profile)
[Kite instruments API](https://kite.trade/docs/connect/v3/market-quotes/#instruments)

The launcher uses the existing masked local prompts for the restricted
database password, API key and independently known account ID. The
read-only flow opens no HTTP listener, starts no browser or Kite login,
and creates no trading session outside its process. No raw response or
catalog rows are retained.

The integrated offline suite passed 233 tests with no failures or skips.
A noninteractive invocation failed closed with zero broker requests.

At 16:40:55 IST on 5 December 2026, the owner-assisted read-only run
reported `VERIFIED` and exited. The persisted token authenticated exactly
one `GET /user/profile`. The returned account matched the expected
Zerodha account and the profile included NSE access. One
`GET /instruments/NSE` confirmed a unique valid `NSE:INFY` cash mapping.
Only the result checks and attempt counts were retained. The run made no
login or order request and reported no trading authority.

Afterward, the 5432 service and isolated 55439 listener matched their prior
identities. The development cluster on 55434 remained stopped and port
8080 remained free.

The latest forum reference remained a placeholder. The public post stays
unverified while this implementation proceeds independently.

Resume the existing strategy implementation and validation plan in parallel
where inputs are already authorized.

#### NSE:INFY five-minute backtest permission and smoke test

On 5 December 2026, the historical API reference confirmed five-minute candles
and a Kite forum administrator identified backtesting as the endpoint's intended
use. Zerodha's subscription documentation limits historical access to the paid
plan. Its terms restrict mock-trading apps and making permanent copies of API
content. A recent forum reply to a private NSE five-minute backtesting and local
storage question directed the requester to Zerodha for clarification.
[Kite historical API](https://kite.trade/docs/connect/v3/historical/)
· [Kite forum guidance](https://kite.trade/forum/discussion/13354/history-data-using-get-market-historical-param-method-is-not-accurate)
· [Zerodha subscription plans](https://support.zerodha.com/category/trading-and-markets/general-kite/kite-api/articles/what-are-the-charges-for-kite-apis)
· [Kite Connect terms](https://kite.trade/terms/)
· [Comparable permission inquiry](https://kite.trade/forum/discussion/16386/permission-for-private-historical-backtesting-and-local-data-storage)

The profile and instrument checks established authentication and the NSE cash
mapping. At the time of the smoke test, the app's historical entitlement and
the permission basis for in-memory acquisition, disposal and aggregate-only
output were unverified. The genuine-candle gate stayed closed, with zero historical
requests, login retries, orders or live-trading actions. The existing Java
and Python acquisition and research gates were kept in force.
[Acquisition policy](docs/operations/phase-14.36-data-acquisition-policy.md)
· [Terms decision](docs/operations/phase-14.6-terms-decision.md)

The in-memory fallback used the `NSE:INFY` label, five fabricated 09:15–15:30
IST sessions, the unchanged S01–S06 registry and
`Phase1460BSyntheticCausalRoute.v1`. It processed 375 fabricated five-minute
bars with the existing one-share default and hypothetical test fee schedule.
The run found no missing or out-of-session bars, rejected entries or unresolved
exits. It kept bars in process memory and emitted only aggregate results.

| Strategy | Closed simulated trades | Wins | Simulated net INR |
| --- | ---: | ---: | ---: |
| S01 | 0 | 0 | 0.00 |
| S02 | 15 | 10 | 109.36 |
| S03 | 18 | 18 | 480.25 |
| S04 | 5 | 5 | 121.22 |
| S05 | 23 | 18 | 327.54 |
| S06 | 25 | 20 | 385.91 |

All 35 targeted causal execution and data-use policy tests passed. The first
test run hit Windows path-length failures in the default sandbox temp directory.
The rerun passed from a fresh, shorter path in the existing local test area.

These are fixture execution results. Genuine performance and qualification
remain unmeasured. A genuine one-symbol sample can proceed after confirming
historical access and documenting the applicable permission for in-memory
processing and aggregate-only output, or with an existing licensed source that
grants those rights. The frozen 13,380-combination research family is unchanged.

#### Registered Kite app entitlement and permission request

On 5 December 2026, the existing signed-in Kite developer console showed the
app matching the registered loopback callback. Its product label was
`Kite connect + Historical Chart data`, its status was `Active`, and the
subscription listed `05 Jan 2027` under expiry. This verifies the app-level
historical entitlement shown by Zerodha on that date. The check used no
fresh Kite login, historical request, order or live-trading action.
[Kite developer console](https://developers.kite.trade/apps)
· [Zerodha Kite Connect FAQ](https://support.zerodha.com/category/trading-and-markets/general-kite/kite-api/articles/kite-connect-api-faqs)

**Ticket 599364 | Written reply received, evaluator scope unresolved**

Sent on 5 December 2026 at 17:12:12 IST. Gmail Sent contains exactly one
matching message with the approved subject, recipient and body.
Gmail thread reference `1a24603028cdcef1`.

The 17:14 IST check on 5 December 2026 found only the outbound request. At
17:29:08 IST, Zerodha acknowledged ticket `599364` in the same thread. Gmail
message `1a246128942840d8` passed DKIM and DMARC checks for Zerodha's mail
domain. The acknowledgment says its team will respond within 24 working hours.

**To** `kiteconnect@zerodha.com`

**Subject** Permission for one private in-memory NSE:INFY backtest

> Hello Kite Connect team,
>
> Please confirm in writing whether my registered app may make one read-only
> request to the Kite Connect Historical Data API for up to 375 five-minute
> OHLCV candles for NSE:INFY, covering up to five completed regular NSE sessions.
> I would use them once to backtest six strategies (S01–S06) privately on my
> Windows computer for my own research.
>
> The raw candles would stay in memory and be discarded when the run ends.
> I would keep raw candles out of files, databases, logs and backups. The run
> would use historical data and local computation only, with no broker orders,
> live trading or redistribution.
>
> May I retain only private per-strategy totals for simulated trades, wins
> and net P&L after modeled costs? Please confirm any limits on retaining those
> aggregates, including after subscription expiry, and identify any applicable
> Zerodha or exchange permissions or conditions. If you need an app identifier,
> please tell me how to provide it securely.
>
> Thank you.

[Kite Connect compliance contact](https://kite.trade/forum/discussion/10622/kite-connect-api-terms-and-conditions)
· [Zerodha forum referral for comparable data-use questions](https://kite.trade/forum/discussion/16386/permission-for-private-historical-backtesting-and-local-data-storage)

On 9 December 2026 at 10:14:22 IST, Kite Connect replied in message
`1a2591defedf3f84` on ticket `599364`. Gmail recorded SPF, DKIM and
DMARC passes for Zerodha's mail domain. The written reply permits fetching
five-minute NSE:INFY candles for private analysis on an active paid
subscription, subject to API limits and discarding the raw data after use.
It permits private strategy-level counts and aggregate net P&L after expiry
when the output cannot expose or reconstruct raw data. It states the
described personal, non-commercial, no-order research does not require
separate exchange registration for algorithmic trading.

The reply also excludes mock trading, simulated trading and virtual
portfolios. Our existing S01–S06 evaluator models historical entries,
exits and costs to compute counts and P&L. The reply leaves open whether
this exact offline evaluator falls within the exclusion. Keep the genuine
INFY gate closed pending clarification on those mechanics, and keep all Kite
candles out of paper-trading workflows. Limit any future sample to the
original one-request scope. The existing fixture covers one regular
session of 75 candles. [Kite Connect terms](https://kite.trade/terms/)

#### Permission-gated in-memory INFY sample

On 5 December 2026, the existing Java `KiteHistoricalAdapter` parsed one mocked
five-minute response for a completed regular `NSE:INFY` session. One session
fits the existing one-day request bound and the ticket's one-request limit.
The adapter path checks the instrument mapping, calendar, session boundary and
all 75 expected candles. Missing, duplicate and unordered candles fail closed.

The explicit offline integration test transferred a bounded tariff line and
the versioned sample frame to the Python runner over stdin. The existing
causal S01–S06 route processed the fabricated candles and returned only
per-strategy simulated trade counts, wins and net P&L. S05 and S06 each closed
one simulated trade. No candle files, database connections or broker requests
were involved, and no genuine qualification was recorded.

The production adapter and transport still deny historical acquisition before
credential use or network dispatch. The Python runner also rejects genuine
input. The legacy direct acquisition command now checks the same data-use
policy before reading configuration or reaching the database. Ticket `599364`
was left unpolled. The next execution step depends on a written decision that
covers handling the candles in memory and retaining the requested aggregates.
The 1 January 2027 target still depends on genuine qualification and compliance.

All 43 targeted Java and 32 Python tests passed, including the cross-language
pipe and denial regressions. Ruff and mypy passed on the new Python files.
About five minutes of troubleshooting covered the mock registry lookup, the
legacy entry guard and Windows removal of JSON quotes from a child argument.
The tariff now travels over stdin alongside the separate bounded candle frame.

#### Paper validation while ticket 599364 is pending

On 5 December 2026, 14 Python tests verified the synthetic signal producer and
pinned cross-language fixture. The 83 targeted offline Java tests passed,
covering fixture import, risk admission, explicit fills, HTTP access controls,
reconciliation and end-of-day processing.

`PaperControlWorkflowHttpTest` now advances the injected market clock on the
same synthetic account populated through MockMvc. The market-close scheduler
records a proof bound to the reconciled ledger hash and revision. The account
is flat and unreserved, the emergency stop is set, and a second tick changes
neither the proof, ledger nor risk revision. The test used an in-memory store
and opened no application network listener or database connection.

The runtime check reused the existing loopback HTTPS workflow on the retained
N48 disposable PostgreSQL fixture. The operational database and Kite remained
outside the check.

The owner approved one startup and write cycle on 5 December 2026. The retained
`55442` fixture has system identifier `7715721541580512252` and was confirmed
cleanly stopped, with HTTPS port `18087` free and the protected `5432` listener
unchanged. The read-only preflight passed with zero password reads, database
connections and broker requests. The existing N48 Java workflow and grant SQL
remain intact. The resume launcher uses the retained cluster and a new local
evidence directory, so it performs no second initialization and leaves the
original packet untouched.

Assembly and preflight took about 12 minutes. Independent research continued
while the owner prepared for the local password prompts. The one approved
attempt ran from 18:32:24 to 18:34:20 IST on 5 December 2026 and returned `PASS`
with zero retries. It applied and validated 13 migrations in the disposable
database, seeded one synthetic account and verified the restricted app role.
All 73 workflow JDBC connections closed.

The fixture processed 35 requests through TLS-verified loopback HTTPS on
`18087`. It verified three risk denials and three HTTP denial cases with zero
repository transactions for the HTTP denial cases. The ledger recorded three
simulated orders, two explicit fills, one pending-entry cancellation and six
journal entries. It ended flat with zero reservations, INR 100,028 cash and
INR 28 realized net P&L. The stored close proof and its replay matched the
reconciled ledger at revision 6.

Independent post-run checks confirmed the exact `55442` cluster was shut down,
its recorded postmaster exited, its PID file was absent, and ports `55442` and
`18087` had no listeners. The `5432` service and both listener identities
matched their preflight values. The `55439` listener and original N48/N49 seals
also matched. No Kite request, operational application start or live-trading
action ran. The local cycle receipt is
`target/paper-eod-55442-20261205/cycle-result.json`, SHA-256
`6045979DF5A40767F471EA639229C772D764F632B84C18E7F93F9469C3AE806D`.

#### Synthetic stop-loss and target through loopback HTTPS

On 5 December 2026, the existing Spring-filtered paper workflow processed 22
TLS-verified requests on `127.0.0.1:18087`. The test reused the N48 listener,
controller, admission filter and HTTPS client with a fresh in-memory synthetic
ledger and separate local sandbox. The sealed source was preserved. The JVM
completed in 5.802 seconds with no runtime blocker or retry.

| Trigger | Explicit buy | Explicit sell | Realized net INR |
| --- | --- | --- | ---: |
| Stop-loss | 10 units at INR 100 | 10 units at INR 97 | −32 |
| Target | 5 units at INR 200 | 5 units at INR 205 | +23 |

Both triggers reserved owned units while leaving fills and cash unchanged.
The controller rejected a mismatched fill for each exit with HTTP 400 and no
ledger or journal mutation. Matching fills settled both positions, and replay
returned the same fill receipts without a second mutation. Reconciliation
matched the ledger and journal at revision 8. The account ended flat with
four simulated orders, four explicit fills, no reservations, INR 99,991 cash
and INR −9 realized net P&L after INR 1 per fill.

The HTTPS listener closed. The `5432` service and both listeners matched their
preflight identities. This run used zero PostgreSQL connections and zero Kite
requests. Live trading stayed disabled. The local receipt is
`target/paper-protective-exits-20261205/result-01.json`, SHA-256
`F38A6F40994C5763A0DC99CF19C67A550FF9A7EA095349A85B284607D99EC6F8`.
This closes the synthetic HTTPS protective-exit check. The 1 January 2027
target still depends on permitted historical data, genuine pair qualification
and applicable compliance requirements. Ticket `599364` was left unpolled.

#### Durable protective exits through loopback HTTPS

**Passed on 5 December 2026.** The single disposable `55442` run completed
from admission at 19:31:03 IST to the final receipt at 19:32:44 IST in
101.25 seconds, including local password entry and shutdown. It applied and
validated 13 migrations in the isolated `paper_protective_20261205` database
and used its restricted application role. The earlier EOD database was
outside the write scope and its pinned receipt was unchanged.

The synthetic application processed 22 TLS-verified requests on
`127.0.0.1:18087`. The stop-loss sold 10 units at INR 97 after entry at INR
100, realizing INR −32 net. The target sold 5 units at INR 205 after entry
at INR 200, realizing INR +23 net. Two mismatched exit-fill requests were
rejected, and two replays produced no duplicate fills.

After the HTTPS listener closed, a fresh read-only JDBC transaction verified
all four persisted fills and replayed eight journal entries through revision 8.
The reconciliation and journal hashes matched the HTTPS response. The account
ended flat with no reservations, INR 99,991 cash and INR −9 realized net P&L.
The verification transaction rolled back and closed. All 44 workflow JDBC
connections closed.

One start and one identity-verified shutdown completed with zero retries.
An independent control-file and listener check confirmed `55442` was shut
down, its postmaster and PID file were gone, and `18087` was free. The
`5432` service and both listener identities matched the baseline. The prior
EOD and HTTPS receipts and N48/N49 seals retained their pinned hashes.
The run made zero broker requests and established no live trading authority.

Local cycle receipt `target/paper-protective-db-20261205/cycle-result.json`,
SHA-256 `16478860487E5CEA9043C489CE40F9AFE1C2318947FACD53CDDF977C28C34D36`.
Reconciliation hash
`6ea8693b4bff3b30ec30e2a7ad749bb1ea052c6faa01e3a9e1ecd9b739a2650e`.
Journal hash
`60b7c5970f7e4fb62887cb276c38833c5395aef60f3374f45e65233800ccebb3`.

This run closes the durable synthetic protective-exit check with no technical
blocker. The next genuine-data step remains the bounded INFY sample after
written permission is established. Ticket `599364` was left unpolled. The
1 January 2027 target still depends on permitted historical coverage, genuine
strategy qualification and applicable compliance requirements.


#### Synthetic INFY strategy replay through paper execution

**Passed on 5 December 2026.** The existing Python exporter evaluated the
frozen S01–S06 definitions on fabricated five-minute INFY candles for a
normal NSE session. Each emitted one BUY from completed bars. Perturbing the
next future bar left each export unchanged. Java independently bound the
synthetic qualification fingerprints and parsed the six existing
`PaperSignalRequest.v1` envelopes. These fixtures have zero genuine strategy
qualifications.

The Java replay used the approved paper risk policy and six independent,
in-memory INFY sessions to preserve per-strategy attribution. For each
strategy, an oversized order was rejected with `QUANTITY_LIMIT` and unchanged
ledger reconciliation. The accepted signal reserved cash for one unit and
produced no fill until explicit evidence arrived. At 15:10 IST, the EOD workflow admitted
one owned-unit reduction and settled it only with separate synthetic sell
evidence. Fill replay created no duplicate. At 15:30 IST, scheduler close
recorded a proof matching replay at ledger revision 4. A second close
preserved the proof and ledger and left the emergency stop latched.

All six sessions ended flat with zero reservations. They recorded six buy
fills and six sell fills, 24 journal entries across the sessions, and six
reconciled close proofs. Matching entry and exit prices with INR 1 charges
per fill produced INR 99,998 cash and INR −2 net P&L per session. No database
or application listener was started in this replay. The previous durable
`55442` receipt was unchanged.

The six-case replay passed in 0.915 seconds within the 28-test offline Java
selection, which passed in 8.466 seconds. All 14 existing Python producer
tests passed in 5.12 seconds. The broader Java run stalled in the existing
MockMvc test and was stopped after 4 minutes 30 seconds. The focused run
used the same risk and EOD services and verified every replay
case. The cause of the MockMvc stall remains unconfirmed.

The fixture is `contracts/fixtures/v1/paper-signal.infy-six.synthetic.json`,
SHA-256 `233B9B863E6A1459F3545BACD82F9C7C12BC6A3D24A719150A8F3A1171651891`.
The local Java log is `target/infy-paper-replay-20261205/java-replay-tests.log`.
No Kite calls or ticket polling occurred, and live trading stayed disabled.
The next genuine-data step is the bounded INFY backtest once written
permission is established. The 1 January 2027 target still depends on
permitted historical coverage, genuine strategy qualification and compliance.


#### Durable INFY S01–S06 replay through loopback HTTPS

**Passed on 5 December 2026.** One disposable `55442` run completed from
19:56:53 to 19:58:33 IST in 99.686 seconds with zero retries. It validated
all 13 migrations in the isolated `paper_infy_20261205` database and used
its restricted application role. The earlier EOD and protective-exit
databases stayed outside the write scope.

The fixture processed 60 TLS-verified requests at `127.0.0.1:18087` and
replayed the six existing synthetic INFY signals with their original
timestamps. One account processed them in order `S05, S06, S04, S01, S03,
S02`. Five positions closed with explicit target fills and S02 closed with an
explicit EOD fill at 15:10 IST. All six oversized probes returned
`QUANTITY_LIMIT` without changing the ledger. Six accepted orders reserved
cash before entry evidence arrived. Fill replay created no duplicate. Two
transport guard denials occurred before repository access.

After the HTTPS listener closed, a fresh read-only JDBC transaction verified
all 12 fills, 12 signal receipts, 18 risk receipts and 24 journal entries.
The replay matched the HTTPS journal and ledger hashes at revision 24 and the
15:30 IST close proof bound to that ledger. The close replay preserved the
proof and latched emergency stop. The account ended flat with zero
reservations, INR 100,008 cash and INR +8 synthetic net P&L. All 120 workflow
JDBC connections closed, including the rolled-back readback transaction.

An independent check confirmed one clean shutdown of `55442`, exit of its
postmaster, absence of its PID file and closure of the HTTPS listener.
The protected `5432` service and listeners retained their identities. The
prior EOD and protective-exit receipts and N48/N49 seals retained their
pinned hashes.

The in-memory HTTPS rehearsal needed an authorized loopback execution after
the workspace sandbox denied its socket. That blocker took about one minute
and did not consume the disposable attempt. The rehearsal and PostgreSQL
run produced matching reconciliation and journal hashes. There were zero
Kite calls or ticket polls, and live trading stayed disabled.

Local cycle receipt `target/infy-paper-https-55442-20261205/cycle-result.json`,
SHA-256 `61C6638F9D240B58C8FD25D5DEEC36273B803A3B75C77105066109FC8325C578`.
Reconciliation hash
`e7417ceb770a540436399a6dcc63ac99711008b48f8f80fb56b15fafe9b57a21`.
Journal hash
`0a9c2b396e3759debb6f3ee54b9d4c2dfd4900b8ee13af9341efd75c26ccab45`.

The next genuine-data step is the bounded INFY backtest once written
permission is established. The 1 January 2027 target still depends on
permitted historical coverage, genuine strategy qualification and
compliance.


#### Read-only restart of the durable INFY ledger

**Passed on 5 December 2026.** The same disposable `55442` cluster
(`7715721541580512252`) started a distinct postmaster and shut down cleanly
in a single cycle from 20:22:28 to 20:22:45 IST, taking 17.362 seconds with
zero retries. PostgreSQL started with server-default read-only enabled and
autovacuum disabled. The existing restricted INFY role opened one JDBC
connection for the SELECT-only verification, rolled back its read-only
transaction and closed the connection.

The verifier read all 12 persisted INFY fills, 12 signal receipts, 18 risk
receipts and 24 journal entries. Replay at revision 24 matched the prior
ledger and journal hashes and the stored 15:30 IST EOD proof. The account
remained flat, with zero reservations, INR 100,008 cash and INR +8 synthetic
net P&L. The cycle issued zero SQL writes and started no application.
PostgreSQL performed its normal startup and shutdown bookkeeping.

An independent check found the cluster shut down, the new postmaster gone
and the target listener and PID file absent. The original `5432` service and
both listener identities matched the baseline. Seven pinned prior receipts
and seals retained their hashes. No Kite calls or ticket polls occurred,
and live trading stayed disabled.

A classpath normalization mismatch in preflight was corrected in about one
minute before startup. The corrected preflight passed without a database connection or
credential input. The disposable restart then completed on its first
attempt.

Local cycle receipt `target/infy-paper-readonly-restart-20261205/cycle-result.json`,
SHA-256 `DCC684B3A7971B97A269D4DA8623B2F92558A5459644BE1B3CDFEF936A270ECC`.
The next genuine-data step is the bounded INFY backtest once written
permission is established. The 1 January 2027 target still depends on
permitted historical coverage, genuine strategy qualification and
compliance.


#### Next-session rollover from the retained INFY close

**Blocked before startup on 5 December 2026.** The retained INFY EOD proof
is bound to a synthetic calendar containing only 27 November 2026. The
existing lifecycle requires an explicit next session, explicit evidence for
any intervening non-trading days, and the same calendar fingerprint on the
current risk control, prior close proof and next schedule. The one-day
calendar treats all later dates as unknown. Appending dates changes its
fingerprint and fails the provenance check before a rollover write.

A new in-memory regression recreated the one-session calendar and proved that
an explicit extension is rejected. The ledger reconciliation, risk control
and original close proof remained equal, and the recovery gate remained
closed. The existing predeclared multi-session tests also passed. Their
successful rollover preserved the emergency stop and risk halt, left entries
and reductions disabled, and required separate recovery. The focused offline
selection passed all 29 tests in 18.974 seconds.
Local log `target/infy-rollover-provenance-20261205/offline-rollover-tests.log`.

The provenance blocker was confirmed within about three minutes. The
disposable `55442` cluster was never started for this task. An independent
control-file check confirmed its existing cleanly stopped state and absent
PID file. The original `5432` service and both listeners retained their
identities. The retained 12-fill EOD proof, revision 24 and prior receipt
hashes were preserved. This task performed zero SQL writes, Kite calls or
ticket polls, and live trading remained disabled.

A fresh isolated fixture with both sessions and any intervening days pinned
before its first entry is the simplest route to a durable rollover test
under the existing policy. Continuing this exact retained proof requires a
reviewed calendar succession rule that retains its original fingerprint and
requires separate authorization and recovery. The unresolved genuine INFY
data permission and performance and compliance gates still apply to the
1 January 2027 target.


#### Fresh two-session INFY fixture on disposable PostgreSQL

**HTTPS rollover passed. Fresh durable readback was rejected.** One
disposable `55442` cycle ran from 20:59:35 to 21:01:18 IST on 5 December 2026,
taking 102.663 seconds with zero retries. The isolated
`paper_infy_rollover_20261205` database applied and validated 13 migrations
and used a new restricted application role. The calendar pinned the first
session on 27 November, both intervening non-trading days and the next
session on 30 November before the first replayed trade.

The fixture completed all 63 authenticated loopback HTTPS requests. The first
session recorded 12 fills and a flat EOD proof. Rollover advanced risk
revision 4 to 5 with INR 100,008 opening equity and left the ledger at
revision 24. The HTTPS check matched the prior ledger and journal hashes and
the complete 27 November close proof. The new session reported
`RECOVERY_REQUIRED`. The emergency stop and risk halt remained set, entries
and reductions stayed disabled, and the recovery epoch was empty.

The independent JDBC verifier stopped at `DURABLE_REREAD`. Its archived
close-proof lookup filtered only by account, so a check for an absent
30 November proof returned the 27 November row and triggered the integrity
guard. The final cycle recorded `FAILED`, but all 127 workflow connections
were accounted for as closed, and the listener closed. An independent
control-file and listener check verified clean shutdown, no remaining
`55442` postmaster and original `5432` identities. The earlier INFY proof
and pinned receipts were preserved. Zero Kite calls or ticket polling
occurred, and live trading stayed disabled.

Diagnosis and correction took about six minutes. A separate read-only
verifier now filters the next-day absence check by both account and date.
An offline regression reproduced the old failure and verified that the
correction accepts an absent next-day proof and rejects an unexpected row.
The corrected preflight passed with zero credential reads and database
connections. The initial failed artifacts were retained. No second
PostgreSQL start or rollover write occurred.

Local original cycle receipt
`target/infy-paper-rollover-55442-20261205/cycle-result.json`,
SHA-256 `90ED5DFC39F5D73481D867B15EADB6C012181EC492E0E529205E210252060D20`.
The separately authorized read-only follow-up below verifies the existing
rollover without repeating the write path. The genuine INFY
data permission and the performance and compliance gates still apply to
the 1 January 2027 target.


#### Read-only verification of the durable INFY rollover

**Passed on 5 December 2026.** The corrected verifier checked the existing
two-session fixture after one read-only `55442` restart, from 23:11:05 to
23:11:42 IST in 37.148 seconds. The verifier used one fresh JDBC connection
under the existing restricted role. The server default and transaction were
read-only. The transaction rolled back and the connection closed. The
cycle made zero SQL writes, application starts, broker requests or retries.

Durable risk history advanced exactly from revision 4 to 5 for the
30 November synthetic session, with INR 100,008 opening equity. The
recovery gate remained `RECOVERY_REQUIRED`. The emergency stop and risk
halt were set, entries and reductions were disabled, and the recovery epoch
was empty. The verifier also confirmed that the next session had no close
proof.

The date-scoped readback matched all 12 fills, 12 signal receipts, 18 risk
receipts and 24 journal entries. It verified the existing 27 November close
proof's digest, and ledger and journal hashes matched the HTTPS result at
revision 24. The original rollover artifacts and earlier INFY proofs
remained intact, with 12 prior evidence hashes independently rechecked.

An independent inspection confirmed a distinct postmaster for the restart,
clean shutdown, an absent postmaster and PID file, and free fixture ports.
The `5432` service and both listeners retained their original identities.
No technical blocker occurred in the corrected cycle. Ticket `599364` was
left unpolled, and live trading stayed disabled.

Local cycle receipt
`target/infy-paper-rollover-readback-55442-20261205/cycle-result.json`,
SHA-256 `78C0DE5919CF18480679AE9CCD43F69269A27EB1CA7E08576D92F981B0638D9B`.
The next genuine-data step remains the bounded INFY backtest after written
permission. The 1 January 2027 target still depends on permitted historical
coverage, genuine strategy qualification and applicable compliance.


#### Explicit recovery and next-session synthetic INFY execution

On 6 December 2026, a two-session in-memory Java workflow verified that
rollover blocks fresh entries with `RECOVERY_REQUIRED`. Explicit recovery
bound the new risk state to the first session's close proof. Previously
approved and denied signals replayed their original outcomes without adding
orders. An unseen expired signal was rejected. A fresh S06 signal after
recovery reserved capital, and explicit synthetic fills completed the next
session through the existing paper and EOD services. The fixture finished
with four fills, eight journal entries, two preserved close proofs, cash
of ₹99,996, zero open units or reservations, and the emergency stop latched.

All 41 targeted offline tests passed in 19.333 seconds. No technical blocker
required investigation. This run used one in-memory fixture. It did not
start PostgreSQL, execute SQL, call Kite, or poll ticket `599364`.

The next genuine execution is the bounded in-memory INFY backtest once written
permission covers its scope. The 1 January 2027 target still depends on that
decision, separately permitted universe coverage, genuine strategy
qualification and applicable compliance clearance.

#### Next-session INFY recovery over loopback HTTPS

On 6 December 2026, the synthetic in-memory HTTPS rehearsal passed 82
requests for the two pinned sessions. The rollover blocked entry before
explicit recovery. Original acceptance and denial receipts replayed
unchanged, an expired prior-session signal was rejected, and the fresh S06
signal produced one buy and one EOD sell. Both close proofs verified. The
fixture reconciled 14 fills and 28 journal entries with ₹100,006 cash,
₹6 net realized P&L, zero open units or reservations and both risk halts
latched at the final close.

The local sandbox blocked the initial loopback connection. The same-machine
loopback run exposed a one-second difference between the fill timestamp and
its fixture mark. Replaying with a matching fresh mark passed 108 seconds
after that failure. The fresh read-only JDBC verifier compiled, and preflight
confirmed the disposable 55442 system identity and clean stopped state,
HTTPS port availability and the protected 5432 listener.

**Closed as launch unverified on 6 December 2026.** The owner reported one
local launch. A 30-second receipt watch and read-only checks found no
admission, runtime or exit receipt, no matching runner process, and no
55442 or 18087 listener. The launcher, manifest and PowerShell host hashes
matched. Console PID 13840 had no matching command in its 24 most recent
in-memory history entries. The available metadata did not establish
submission or child execution. Retries stayed at zero.

The 55442 control file reported a clean stopped state with the expected
system identifier and no postmaster PID file. Both 5432 listeners retained
their original process identity, and the prior rollover proof hash matched.
The passing 82-request in-memory rehearsal remains the verified result.
Readback of 14 durable fills and both stored EOD proofs remains pending.

Written INFY data-use permission remains external under ticket `599364`.
No Kite calls or ticket polling occurred. The 1 January 2027 target still
depends on genuine data coverage, strategy qualification and compliance.

#### Fresh recorded INFY recovery replay

On 6 December 2026, a new local replay directory retained the same
disposable 55442 identity, restricted fixture database and role, and
acceptance checks for 14 durable fills, both date-scoped EOD proofs,
matching reconciliation and verified clean shutdown. The recorder uses
the existing N46 native adapter with the owner console attached. It writes
pre-admission and dispatch receipts before child startup, verifies bound
runtime and native exit receipts, and writes a terminal owner receipt.
The original launch-unverified packet and prior proof remain preserved.

The recorder seal and read-only preflight passed. Twenty offline checks
passed, including a real inert child, duplicate dispatch rejection,
child identity binding, and rejection of tampered ledger proof. An
isolated outer launch rejected before dispatch and left durable
pre-admission and exit receipts. The fresh in-memory HTTPS rehearsal
passed all 82 requests with 14 fills, 28 journal entries, both EOD proofs
and matching reconciliation. The copied private-file helper's obsolete
runtime path was rebound to the signed PowerShell 7.7.0 assembly in
under 2 minutes. No operational startup was needed.

The local packet is `target/infy-paper-recovery-55442-20261206-r2`, with
recorder seal SHA-256
`DF7F212201C0BEACCC890588C4651593FFFE1B271B314AA470798EFEF65FE79F`.
**R2 passed on 6 December 2026** in 92.1 seconds from pre-admission
to the owner exit receipt. The single approved cycle applied and validated
13 fixture migrations, verified the restricted application role, and
completed 82 synthetic loopback HTTPS requests. Fresh read-only JDBC
readback before shutdown confirmed 14 fills, 14 orders, 28 journal
entries, and both EOD proofs for 27 and 30 November. The first proof
digest matched the prior verified rollover. The second proof's ledger
hash matched the stored state and reconciliation hashes. The fixture
closed flat with
₹100,006 cash and ₹6 net realized P&L. Risk revisions 5, 6 and 9 verified
the rollover gate, explicit recovery and final halt. All 160 workflow
JDBC connections closed.

The owner, native and runtime receipts bound the same attempt and child
exit code 0. One startup and one clean shutdown were verified. A separate
read-only control and listener check confirmed 55442 stopped, 18087
released, and the original 5432 listener process preserved. Prior
evidence hashes matched. Zero retries, Kite requests or ticket polls
occurred. No blocker required investigation during the executed cycle.

Cycle receipt `target/infy-paper-recovery-55442-20261206-r2/cycle-result.json`,
SHA-256 `6449BE9BD53A52B41B095BB15DDD7A23F0799502117495B69D3959043B8A0BA2`.
The next genuine step remains the bounded in-memory INFY backtest after
written permission under ticket `599364`. The 1 January 2027 target
still depends on permitted genuine data, qualification and compliance
clearance.

#### Read-only restart of the R2 recovery fixture

On 6 December 2026, the sealed verifier bound the R2 cycle, workflow,
runtime exit and prior postmaster receipts. Preflight verified the stopped
55442 cluster and protected 5432 listeners. The single approved restart
reached the local password prompt. The verifier returned `REJECTED` at
`PASSWORD` with one password-read attempt and zero JDBC connection
attempts. The receipt cannot distinguish an expired read from locally
rejected input. PostgreSQL authentication and the 14 fills and two EOD
proofs were therefore unverified for this restart. The successful R2
same-cycle durable readback remains valid.

The attempt ended in 78.7 seconds with one verified clean shutdown and
zero retries, SQL writes, application starts or broker requests. Independent
read-only checks confirmed the stopped control state, free replay ports,
original 5432 listener identities and preserved R2 evidence. The cycle
receipt is `target/infy-paper-recovery-readback-55442-20261206/cycle-result.json`,
SHA-256 `222FBB40563A43D283F0D560702CED28B15E0A35A459AC3B42D6FC4B8FCB0F76`.

Post-restart readback remains pending. No ticket polling occurred. The next
genuine step remains the bounded INFY backtest after written data-use
permission. The 1 January 2027 target still depends on permitted genuine
data, strategy qualification and compliance clearance.

#### Readiness before the read-only password prompt

On 6 December 2026, non-secret receipts placed the previous failure at
the local password stage with zero JDBC attempts. The verifier receipt
was written 63.3 seconds after the postmaster receipt, consistent with
the 60-second password timeout and Java launch overhead. The retained
receipt does not prove which local input outcome occurred. Initial
diagnosis used only timestamps and the verifier's control flow.

A fresh sealed packet reuses the fixed-button readiness dialog. A
verified, fresh Yes in the owner session is required before Java starts
the one 60-second masked password read. Decline, cancel, stale readiness
or an unverified helper exit prevents the password timer from starting.
The verifier reports only fixed input outcomes for timeout, end of
input, format rejection and input errors. Read-only JDBC, both EOD
proofs, all 14 fills, reconciliation and verified clean shutdown remain
acceptance gates.

Read-only preflight passed, along with 81 offline dialog cases, three
readiness wiring cases and 24 offline verifier cases. Preparation
displayed no readiness dialog and started no database or password
timer. The prior receipts and 5432 listener identities were preserved.
The fresh packet is `target/infy-paper-recovery-readback-ready-55442-20261206`
with seal SHA-256
`D1D5EA70E7C584E57302360CC1209D7A9429FE6F1D8A88FFB50556886CBCA910`.

The owner approved one cycle on 6 December 2026. The launcher recorded
the owner's Yes and Java then rejected the readiness receipt before
starting the password timer or attempting JDBC. The cluster shut down
cleanly. The protected 5432 listeners and prior evidence were preserved.
The cycle took about 25 seconds and had one startup, one shutdown and
zero retries. The receipt is
`target/infy-paper-recovery-readback-ready-55442-20261206/cycle-result.json`
with SHA-256
`744D9F815523DC6118CBF733340712C5F5E9AD3F0BD8BC0E19A7D26719702BF5`.

The recorded receipt reproduced the Java failure offline. PowerShell
included `Category`, which the verifier's field allowlist omitted.
The corrected verifier requires `Category` to equal `YES_SELECTED`.
It accepted the recorded receipt and rejected missing, different and
stale readiness evidence. The correction and stopped-fixture preflight
took about four minutes. The corrected execution files are in
`target/infy-paper-recovery-readback-ready-55442-20261206-r2` with seal
SHA-256 `BF17F7D5CFD161F8581D335B21C72DD432C5E4C7A693BAC75CA2095BF3F0FC2B`.

The owner separately approved the corrected R2 seal. Read-only preflight
passed. During execution, the launcher passed the R2 approval label
to the readiness helper, whose validator still required the original
label. The helper exited before displaying the readiness dialog. The
cycle recorded `PASSWORD_READINESS_HELPER_REJECTED`, with zero password
timer starts and no JDBC connection. Preflight did not exercise the
launcher-to-helper argument binding.

The cycle took 16.6 seconds. The owner and cycle receipts matched,
with one startup and one verified clean shutdown. Independent checks
found 55442 stopped, replay ports free, 5432 unchanged and earlier
evidence hashes intact. Cycle receipt
`target/infy-paper-recovery-readback-ready-55442-20261206-r2/cycle-result.json`,
SHA-256 `9EB0C14584CDF31F66B57E0B321F43DCE1F3941086FF7DB69D5FC8D4AD9230CE`.

Post-restart verification of 14 fills and both EOD proofs remains
pending. The next readiness test must exercise the launcher's actual
arguments against the helper's validator. There were zero retries,
SQL writes, application starts, Kite calls or ticket polls. The
1 January 2027 target continues to depend on permitted genuine data,
qualification and compliance clearance.

#### Read-only restart launcher handoff correction

The R3 launcher forwards the approval label, stage, policy, seal and
owner identity from the readiness frame to the dialog helper. The R3
approval for the one database cycle and Java verifier stays scoped to
that execution. The helper and its validator are unchanged.

The offline handoff test captured the arguments from the actual R2 and
R3 launcher functions and passed them through the helper's parameter
binding and validator. The R2 label reproduced the rejection. The R3
frame passed, while the tampered operational label was rejected.
All five cases passed, including explicit No and Cancel. No dialogs,
database startups, password prompts or JDBC connections occurred
during testing.

Sealed packet `target/infy-paper-recovery-readback-ready-55442-20261206-r3`,
SHA-256 `93D4C48A13B38621417DD5925C9F8723951BB335B43A21B43643A895A97CF030`.
Read-only preflight passed. The owner then approved the exact R3 seal
and ran it once on 6 December 2026. The verifier bound the recorded
Yes to the owner session and started one hidden password timer
3,141 milliseconds after confirmation. A single JDBC connection
verified a newer postmaster, server default read-only and a read-only
transaction. The connection closed after rollback.

The durable readback matched the R2 baseline across 14 fills, 14 orders,
28 journal entries, and both EOD proofs for 27 and 30 November. Both proof
digests and the reconciliation hash matched. The account remained flat
and unreserved with ₹100,006 cash and ₹6 realized P&L.

The cycle passed in 49.1 seconds with one startup, one verified
clean shutdown and zero retries. Independent checks verified the owner
process exited, 55442 stopped, 18087 was free, and 5432 and the prior
evidence were preserved. Zero SQL writes, application starts, Kite calls
or ticket polls occurred. No blocker arose during the executed cycle.

Cycle receipt
`target/infy-paper-recovery-readback-ready-55442-20261206-r3/cycle-result.json`,
SHA-256 `511E3B41036D057E255F5C6D1DFDA844FCB952E4772725EDCF8A4060F7514EDB`.
The next genuine step remains the bounded INFY backtest after written
data-use permission. The 1 January 2027 target still depends on permitted
genuine data, qualification and compliance clearance.

#### Full-family synthetic qualification and reporting

The existing causal runner processed 2,230 fabricated stock/window inputs for
1,115 stocks, both six- and twelve-month labels, and S01–S06. It published and
verified all 13,380 stock–strategy–window rows in CSV and JSON in 147.125 seconds.
All rows reported `INSUFFICIENT_EVIDENCE`, with zero genuine qualifications.
Each input contains one fabricated six-bar session. This verifies the
orchestration and stock-wise reporting path while leaving actual historical
performance unmeasured. The frozen 70% threshold, profitability, risk and
out-of-sample rules remain in force. All 16 targeted research tests passed.

A separate in-memory `INFY` rehearsal ran S01–S06 on 9,825 fabricated
five-minute bars across six simulated months and 19,575 bars across twelve
simulated months. The runs closed 590 and 1,175 simulated trades, respectively,
with no rejected fills or unresolved exits. The six-month run took 63.157
seconds. The initial twelve-month process hit its 120-second cap after S04.
Separate bounded workers completed only S05 and S06 on the identical fixture,
in 18.921 and 4.734 seconds of worker time. This establishes a bounded way to
finish the longer synthetic run. The candles stayed in memory and the result
qualifies no genuine pairs.

Local run ID `0a3b97fb5a1b375b10864c44d05f1721b9e0829029c4e4cc4f38d62448f8d5de`.
The reports and fabricated input files remain in the protected local research
evidence directory. The 1 January 2027 launch target still depends on permitted
actual historical coverage, genuine pair qualification and the remaining
paper and compliance checks.

#### Bounded three-stock synthetic qualification run — 6 December 2026

The existing causal backtest runner completed S01–S06 for synthetic INFY, TCS
and RELIANCE in 247.8 seconds. Each stock used 9,825 fabricated five-minute
bars across 131 simulated weekdays in the six-month window and 19,575 bars
across 261 simulated weekdays in the twelve-month window. Both windows ended
at the 1 December 2026 IST boundary and shared identical candles where they
overlapped. The candles stayed in memory.

| Synthetic stock | Closed trades, six months | Closed trades, twelve months |
| --- | ---: | ---: |
| INFY | 479 | 953 |
| TCS | 481 | 959 |
| RELIANCE | 476 | 956 |

An independent verifier reconciled all 36 stock–strategy–window keys, trade
counts, fees, net results and fold metrics across the CSV and JSON reports.
All six strategies closed trades in every stock/window run. All 36
qualification rows were `INSUFFICIENT_EVIDENCE`, with zero genuinely qualified
pairs. The run retained the frozen qualification policy for the 13,380-row
family. No worker retries, Kite calls, ticket polling or live trading occurred.

Local reports and the passing verification receipt are under
`target/synthetic-multistock-20261206/report/`. The SHA-256 of
`qualification-ledger.csv` is
`FDFE1AA021228DC4F31415ADB602C058FE2D4B70B54882AD1C0431AC3FC0D443`.

No technical blocker arose. The next genuine backtest remains the bounded
in-memory INFY run after ticket `599364` provides written permission covering
the intended data use and aggregate retention. The 1 January 2027 target still
depends on permitted historical coverage for the full universe, genuine
qualification and compliance clearance.

#### Bounded ten-stock synthetic qualification run — 6 December 2026

S01–S06 completed both windows for AXISBANK, HDFCBANK, HINDUNILVR, ICICIBANK,
INFY, ITC, LT, RELIANCE, SBIN and TCS using the existing causal backtest
runner. Each stock used 9,825 fabricated five-minute bars over 131 weekdays
in the six-month window and 19,575 bars over 261 weekdays in the twelve-month
window. Both windows ended at the 1 December 2026 IST boundary, used identical
candles where they overlapped, and kept candles in memory. The 20 workers
completed in 276.6 seconds with up to six concurrent workers and zero retries.

| Synthetic window | Verified qualification rows | Closed simulated trades |
| --- | ---: | ---: |
| Six months | 60 | 4,799 |
| Twelve months | 60 | 9,565 |

The independent verifier checked all 120 unique stock–strategy–window keys,
recomputed trade and fold metrics, and reconciled the CSV and JSON
qualification reports. Every combination closed simulated trades and reported
`INSUFFICIENT_EVIDENCE`. Zero pairs qualified for genuine trading. The
frozen 13,380-combination policy remained in force. There were no Kite calls
or ticket polls, and live trading stayed disabled.

Local evidence is under `target/synthetic-ten-stock-20261206/report/`.
The SHA-256 of `qualification-ledger.csv` is
`6507AF18993C4BEF628BE5BF73314CA028EFFE5E9C47736F8B4682B8AD10F847`.
The SHA-256 of `verification-result.json` is
`388FF02915866423F58C9A7F41C9F36CA8CCD367FDCBC914FEF9FCD3F9B19F9D`.

No backtest blocker arose. The next genuine run is the bounded in-memory
INFY backtest once written permission under ticket `599364` covers the
intended data use and aggregate retention. The 1 January 2027 target still
depends on permission for full-universe coverage, genuine qualification
and compliance clearance.

#### Bounded 25-stock synthetic qualification run — 6 December 2026

The existing causal backtest completed S01–S06 for both windows across 25
frozen-universe stock labels. The run kept the prior ten labels and added
ASIANPAINT, BAJFINANCE, BHARTIARTL, CIPLA, DRREDDY, HCLTECH, NTPC, ONGC,
POWERGRID, SUNPHARMA, TATACONSUM, TATASTEEL, TECHM, TITAN and WIPRO.

Each stock used 9,825 fabricated five-minute bars across 131 weekdays for
six months and 19,575 bars across 261 weekdays for twelve months. Both
windows ended at the 1 December 2026 IST boundary and shared identical
overlapping candles. Candles stayed in memory. The run and report export
took 727.7 seconds with at most ten concurrent workers and zero retries.

| Synthetic window | Verified qualification rows | Closed simulated trades |
| --- | ---: | ---: |
| Six months | 150 | 11,997 |
| Twelve months | 150 | 23,911 |

The independent verifier matched every CSV and JSON qualification row,
recomputed trade and fold metrics, and checked the report hashes. Every
combination closed simulated trades and reported `INSUFFICIENT_EVIDENCE`.
Zero genuine pairs qualified. Trade counts and net results for the original
ten stocks matched the earlier run. The frozen 13,380-combination policy
remained in force. No Kite calls or ticket polling occurred, and live
trading stayed disabled.

Local evidence is under `target/synthetic-25-stock-20261206/report/`.
The SHA-256 of `qualification-ledger.csv` is
`03DFA7A8333CF92F10DBF037DAD40A4EB8E56A83186FFA4950FDD0A2DC83FB64`.
The SHA-256 of `verification-result.json` is
`8924BBACEABDA599CF7AEA6BFB2C68BA55EA04F270E17C6BE56099ECF7AFB436`.

No time was spent on technical blockers. The next genuine run remains the
bounded in-memory INFY backtest after written permission under ticket
`599364` covers the intended data use and aggregate retention. The
1 January 2027 target still depends on permission for full-universe coverage,
genuine qualification and compliance clearance.

#### Bounded 50-stock synthetic qualification run — 6 December 2026

The existing causal backtest ran S01–S06 over both windows for 50 stock
labels from the frozen universe. The cohort kept the previous 25 labels
and added 25. Each stock used 9,825 fabricated five-minute candles over
131 weekdays for six months and 19,575 over 261 weekdays for twelve months.
Both windows ended at the 1 December 2026 IST boundary and shared identical
candles on overlapping dates. Candles stayed in memory. All 100 jobs
finished with zero retries and at most 12 concurrent workers. Execution
and export took 22 minutes 51 seconds.

| Synthetic window | Verified qualification rows | Closed simulated trades |
| --- | ---: | ---: |
| Six months | 300 | 23,996 |
| Twelve months | 300 | 47,828 |

The independent verifier reconciled every stock–strategy–window key,
trade totals, costs and fold metrics across the CSV and JSON reports.
All 600 combinations closed simulated trades and reported
`INSUFFICIENT_EVIDENCE`, with zero genuine qualifications. The previous
25 stocks reproduced their trade counts and net results. The frozen
13,380-combination family and qualification policy were retained. No Kite
calls or ticket polling occurred, and live trading stayed disabled.

Local evidence is under `target/synthetic-50-stock-20261206/report/`.
The SHA-256 of `qualification-ledger.csv` is
`9FF748AC1E4029EEB2B61F51EBF2F80FE78967F8465DC35CFA489C0E98EAE05D`.
The SHA-256 of `verification-result.json` is
`A079C534FB80BB3604A4E00FB3E1DD4433ABCA130EFC7FF8184D6AF4B2415ADC`.

No backtest blocker arose. The next genuine run remains the bounded
in-memory INFY backtest after written permission under ticket `599364`
covers the intended data use and aggregate retention. The 1 January 2027
target still depends on permission for full-universe coverage, genuine
qualification and compliance clearance.

#### Bounded 100-stock synthetic qualification run — 6 December 2026

The existing causal backtest ran S01–S06 afresh over both windows for 100
stocks. The cohort kept the previous 50 labels and added the first 50
remaining enabled NSE labels with alphanumeric symbols in frozen-universe
file order. Each stock used 9,825 fabricated five-minute candles over
131 weekdays for six months and 19,575 over 261 weekdays for twelve months.
Both windows ended at the 1 December 2026 IST boundary. Candle hashes
matched over the shared dates for all 100 stocks, and candles stayed in
memory. The 200 jobs ran with at most 14 concurrent workers and zero
retries. The run and export took 35 minutes 35 seconds.

| Synthetic window | Verified qualification rows | Closed simulated trades |
| --- | ---: | ---: |
| Six months | 600 | 47,989 |
| Twelve months | 600 | 95,655 |

The independent verifier reconciled all 1,200 stock–strategy–window keys,
trade totals, costs and fold metrics across the CSV and JSON reports.
Every combination closed simulated trades and reported
`INSUFFICIENT_EVIDENCE`, with zero genuine qualifications. The previous
50 stocks reproduced their trade counts and net results. The frozen
13,380-combination family and qualification policy remained in force.
No Kite calls or ticket polling occurred, and live trading stayed disabled.

Local evidence is under `target/synthetic-100-stock-20261206/report/`.
The SHA-256 of `qualification-ledger.csv` is
`CCE2DFED0F013CF077FD282864B6A4D75FB530955A380CA8A8A4C4604735CA26`.
The SHA-256 of `verification-result.json` is
`2C6C77F0BC817E4E84DAE9463548E78EF5E11687F071BF8CF303874B004F058D`.

No runtime blocker arose. The next genuine run remains the bounded
in-memory INFY backtest after written permission under ticket `599364`
covers the intended data use and aggregate retention. The 1 January 2027
target still depends on permission for full-universe coverage, genuine
qualification and compliance clearance.

#### Bounded 200-stock synthetic qualification run — 6 December 2026

The existing causal backtest covered S01–S06 and both windows for 200
stocks. The original 100 used 200 retained stock-window checkpoints after
the engine rechecked the regenerated inputs, configuration and policy.
All checkpoint result hashes matched the prior verified report. The first
100 remaining enabled NSE labels with alphanumeric symbols in the frozen
universe were run afresh, giving 200 new stock-window simulations. All
qualification rows were regenerated. The run and export took 34 minutes
49 seconds with at most 14 concurrent workers and zero retries.

Each stock used 9,825 fabricated five-minute candles over 131 weekdays for
six months and 19,575 over 261 weekdays for twelve months. Both windows
ended at the 1 December 2026 IST boundary. Candle hashes matched across
shared dates for all 200 stocks. Candles stayed in memory.

| Synthetic window | Verified qualification rows | Closed simulated trades |
| --- | ---: | ---: |
| Six months | 1,200 | 95,985 |
| Twelve months | 1,200 | 191,319 |

The independent verifier reconciled all 2,400 stock–strategy–window keys,
trade counts, costs and fold metrics across CSV and JSON. It verified the
fresh and retained counts and provenance. Every combination closed
simulated trades and reported `INSUFFICIENT_EVIDENCE`, with zero genuine
qualifications. The retained stocks matched their prior trade counts and
net results. The frozen 13,380-combination policy remained in force.
No Kite calls or ticket polling occurred, and live trading stayed disabled.

Local evidence is under `target/synthetic-200-stock-20261206/report/`.
The SHA-256 of `qualification-ledger.csv` is
`41B5C25F5D3F9527A3B8BA02367552159207782A2744471A14F303CA7CAE73BA`.
The SHA-256 of `verification-result.json` is
`4B14A90AABAC0CB21879E42FE1837AA267A5F07381F44FAD810FD91F724E5D1B`.

No backtest blocker arose. The next genuine run remains the bounded
in-memory INFY backtest after written permission under ticket `599364`
covers the intended data use and aggregate retention. The 1 January 2027
target still depends on permission for full-universe coverage, genuine
qualification and compliance clearance.

#### Bounded 400-stock synthetic qualification run — 6 December 2026

The existing causal backtest covered S01–S06 in both windows for 400
stock labels. For the original 200 stocks, the engine revalidated
400 stock-window checkpoints against the regenerated candles,
configuration and policy. Their result hashes matched the previous
verified report. The next 200 enabled NSE labels with alphanumeric
symbols in frozen-universe file order ran both windows afresh.
All 4,800 qualification rows were regenerated. The run and export
took 44 minutes 11 seconds with at most 14 concurrent workers and zero
retries.

Each stock used 9,825 fabricated five-minute candles over 131 weekdays
for six months and 19,575 over 261 weekdays for twelve months. Both
windows ended at the 1 December 2026 IST boundary, and the candle hashes
matched on shared dates for all 400 stocks. Candles stayed in memory.

| Synthetic window | Verified qualification rows | Closed simulated trades |
| --- | ---: | ---: |
| Six months | 2,400 | 191,964 |
| Twelve months | 2,400 | 382,630 |

The independent verifier reconciled all 4,800 CSV and JSON
stock–strategy–window keys, trade counts, costs and fold metrics. It
verified 400 fresh jobs and 400 verified checkpoint jobs. Every
combination closed simulated trades and reported `INSUFFICIENT_EVIDENCE`,
with zero genuine qualifications. The retained stocks matched their
prior trade counts and net results. The frozen 13,380-combination policy
remained in force. No Kite calls or ticket polling occurred, and live
trading stayed disabled.

Local evidence is under `target/synthetic-400-stock-20261206/report/`.
The SHA-256 of `qualification-ledger.csv` is
`DB358BA4BBDD6BB40F852C29F6CF117D9D899D9EE63109664507E6770422EDB1`.
The SHA-256 of `verification-result.json` is
`FE3627AB53185330387AA58467BFDFEEA06C301468A0182D2CC4F68C5D26C5EC`.

No backtest blocker arose. The next genuine run remains the bounded
in-memory INFY backtest after written permission under ticket `599364`
covers the intended data use and aggregate retention. The 1 January 2027
target still depends on permission for full-universe coverage, genuine
qualification and compliance clearance.

#### Bounded 800-stock synthetic qualification run — 6 December 2026

The existing causal backtest covered S01–S06 in both windows for 800
stock labels. The engine revalidated 800 stock-window checkpoints for
the original 400 stocks against the regenerated candles, configuration
and policy. Their result hashes matched the previous verified report.
The next 400 enabled NSE labels with alphanumeric symbols in frozen
universe file order ran both windows afresh. All 9,600 qualification rows
were regenerated. The 1,600 jobs and report export took 1 hour 47 minutes
7 seconds, with at most 14 concurrent workers and zero retries.

Each stock used 9,825 fabricated five-minute candles over 131 weekdays for
six months and 19,575 over 261 weekdays for twelve months. Both windows
ended at the 1 December 2026 IST boundary. Candle hashes matched across
the shared dates for all 800 stocks. Candles stayed in memory, and the
pair report was exported and verified one result partition at a time.

| Synthetic window | Verified qualification rows | Closed simulated trades |
| --- | ---: | ---: |
| Six months | 4,800 | 383,935 |
| Twelve months | 4,800 | 765,269 |

Independent verification reconciled every stock–strategy–window key,
trade count, fee and fold metric across the CSV and JSON reports, and
confirmed 800 fresh jobs and 800 verified checkpoint jobs. Every
combination closed simulated trades and reported `INSUFFICIENT_EVIDENCE`,
with zero genuine qualifications. The original 400 stocks matched their
prior trade counts and net results. The frozen 13,380-combination policy
remained in force. No Kite calls or ticket polling occurred, and live
trading stayed disabled.

Local evidence is under `target/synthetic-800-stock-20261206/report/`.
The SHA-256 of `qualification-ledger.csv` is
`66039E8DB8E8C209BA6096EE6682850C8FF83D685C206238221DCCB2BE82AE76`.
The SHA-256 of `verification-result.json` is
`C6D4EFEFA91E327B2CF1BD26BA68AF0190D851B17EFDE35BEE702A67F5561A85`.

No backtest blocker arose. The next genuine run remains the bounded
in-memory INFY backtest after written permission under ticket `599364`
covers the intended data use and aggregate retention. The 1 January 2027
target still depends on permission for full-universe coverage, genuine
qualification and compliance clearance.

#### Full 1,115-stock synthetic qualification run — 6 December 2026

The existing causal backtest covered S01–S06 in both windows for all
1,115 stock labels in the frozen NSE universe. All labels were preserved,
including those with punctuation, spaces or leading digits. The engine
revalidated 1,600 stock-window checkpoints for the original 800 stocks
against regenerated candles, configuration and policy. Their result
hashes matched the previous verified report. Both windows ran afresh
for the remaining 315 stocks, completing 630 fresh simulations. All
13,380 qualification rows were regenerated. The run and export took
1 hour 32 minutes 25 seconds with at most 14 workers and zero retries.

Each stock used 9,825 fabricated five-minute candles over 131 weekdays
for six months and 19,575 over 261 weekdays for twelve months. Both windows
ended at the 1 December 2026 IST boundary. Candle hashes matched across
the overlapping dates for all stocks, and the candles stayed in memory.

| Synthetic window | Verified qualification rows | Closed simulated trades |
| --- | ---: | ---: |
| Six months | 6,690 | 535,109 |
| Twelve months | 6,690 | 1,066,591 |

The independent verifier confirmed the `FULL_FAMILY` manifest, reconciled
every stock–strategy–window key, trade count, fee and fold metric across
the CSV and JSON reports, and verified the fresh and retained counts.
The frozen family and policy hashes matched the prior report. Every
combination closed simulated trades and reported `INSUFFICIENT_EVIDENCE`,
with zero genuine qualifications. The original 800 stocks reproduced their
prior trade counts and net results. No Kite calls or ticket polling
occurred, and live trading stayed disabled.

Local evidence is under `target/synthetic-1115-stock-20261206/report/`.
The SHA-256 of `qualification-ledger.csv` is
`8545198D18C543B2015AC5DAA581B266F6794A618967420CA2E79CFBB6A4FBA3`.
The SHA-256 of `verification-result.json` is
`866EAB04C6E442CADF73BE3B76836CE4DFDC50B89695150F322779916215CE75`.

No backtest blocker arose. The next genuine run remains the bounded
in-memory INFY backtest after written permission under ticket `599364`
covers the intended data use and aggregate retention. The 1 January 2027
target still depends on permission for full-universe coverage, genuine
qualification and compliance clearance.

#### Full-universe historical permission gates — 7 December 2026

An offline test supplied a mock permission scoped to one in-memory five-minute
`NSE:INFY` sample, up to five sessions and 375 candles, with private strategy
aggregates only. The importer rejected attempts to apply it to six- or
twelve-month inputs for INFY or TCS with `GENUINE_DATA_IMPORT_NOT_AUTHORIZED`
before reading candles or writing output. The complete 1,115-stock job also
rejected an INFY record claiming genuine provenance before starting simulation
or creating the run directory. Java tests verified that official acquisition
and the legacy corpus command deny access before provider or database use.

One new regression exposed a provenance gap in research checkpoint replay.
The result gate now rejects unsupported or qualified results at checkpoint
admission and qualification row creation. Withheld results must be free of
performance metrics and trades. All 13,380 prior synthetic pair rows passed
the new result gate with zero genuine qualifications.

All 108 targeted Python tests and 59 offline Java tests passed. Ruff and strict
mypy passed on the four changed Python files. The first Java process stalled
when Windows blocked Mockito's dynamic agent attachment. The offline rerun
used the cached agent at JVM startup and completed roughly six minutes after the
first launch. A mis-scoped Python test fixture was corrected before the
passing rerun. No Kite calls, ticket polling or live trading occurred.

Genuine acquisition remains disabled in this release. Ticket `599364` concerns
the requested sample scope. A written decision covering that scope and a
reviewed implementation are needed for genuine INFY research. A separate
permission covering the full universe, both windows and the intended data
handling is still required for the 1 January 2027 target.

#### Full-universe Zerodha permission request — 7 December 2026

**Ticket 600882 | Written reply received, proposed in-memory run blocked**

Gmail confirmed the send to `kiteconnect@zerodha.com`. The message and thread
reference is `1a24e89eafee9e1d`.

The proposed windows use the same 1 December 2026 IST cutoff as the verified
synthetic run. The 12-month span contains 261 weekdays, so one request per
stock per weekday would cap the proposed study at 291,015 requests. The
retention request covers up to 13,380 private aggregate rows. These are
proposed bounds, subject to written permission and provider limits.

**Recipient** `kiteconnect@zerodha.com`

**Subject** Written permission for private 1,115-stock historical backtesting and aggregate retention

> Hello Kite Connect team,
>
> Please confirm in writing whether I may use my registered Kite Connect app
> for a one-time private backtest of six intraday strategies on a frozen list
> of 1,115 NSE cash-equity stock labels. This is a separate request from ticket
> 599364, which concerns a bounded INFY sample.
>
> The requested data is read-only five-minute historical OHLCV for completed
> regular NSE weekday sessions. The two windows use these inclusive trading
> dates in IST.
>
> - Twelve months, 1 December 2025 through 30 November 2026
> - Six months, 1 June 2026 through 30 November 2026
>
> I would reuse the overlapping candles in memory and discard them after
> processing each stock on my Windows machine. The proposed ceiling is
> 291,015 read-only requests, based on one request per stock per weekday over
> the longer window. Please confirm the allowed instrument mappings, request
> rate, date range, and volume limits, and whether you require smaller batches
> or a different approved access method.
>
> May I retain up to 13,380 private summary rows, one per stock, strategy and
> window? The intended fields are trade and outcome counts, win rate, net
> simulated P&L after modeled costs, expectancy, profit factor, drawdown and
> qualification status. Raw candles and individual simulated trades would stay
> in memory and be discarded. The summaries would stay on my local machine
> for my own research. The requested use is limited to historical research.
>
> Please confirm separately whether retrieval, in-memory processing and
> private aggregate retention are permitted for this app. Please identify
> any excluded instruments, retention duration or deletion requirements,
> including after subscription expiry, and any additional NSE or data licence
> conditions. If this scope requires a different authorisation, please direct
> me to the appropriate team or approved source. I can provide the frozen
> symbol list and app identifier through your secure support channel.
>
> Thank you.

The approved text was checked against the frozen stock inventory and both
date windows, then sent as a separate message on 7 December. Zerodha
acknowledged ticket `600882`, then replied on 9 December at 16:41:33 IST
in Gmail message `1a25a8069940d342`. Gmail recorded SPF, DKIM and DMARC
passes for Zerodha's mail domain.

The reply confirms the per-instrument request model, daily instrument dump
for available NSE instrument tokens, 100-day maximum per five-minute
request and three historical requests per second. It describes no bulk
endpoint and no published daily or monthly limit. It warns that delisted
or missing instruments may be unavailable.
[Historical Candle Data API](https://kite.trade/docs/connect/v3/historical/)
· [API rate limits](https://kite.trade/docs/connect/v3/exceptions/#api-rate-limit)

The reply explicitly disallows storing raw market data even temporarily in
RAM, as well as in caches, files and databases. The proposed runner retains
and reuses raw candles in RAM per stock, so this reply does not clear that
workflow. Summary retention is subject to the applicable data-use rules and
requires outputs that cannot reconstruct raw data. The reply leaves
retention after expiry and approval of the proposed 13,380-row study
unresolved. The INFY reply applies to its own request.

Both genuine acquisition gates remain closed. Keep the runners on synthetic
fixtures while the exact offline INFY evaluator and an approved full-universe
processing method and retention scope are clarified. This limits genuine
qualification for 1 January 2027. The reply review took under 15 minutes.
No Kite calls, candle requests, orders or live trades occurred during the review.

#### Full-universe offline historical runner — 7 December 2026

The `strategy_engine.phase1460b.historical_runner` command uses the existing
causal evaluator, frozen NSE universe, S01–S06 and qualification policy. It
pins the 1 December 2026 IST cutoff from the Zerodha request. A genuine-mode
invocation returned exit 2 and `GENUINE_RESEARCH_NOT_AUTHORIZED` before
reading inputs or creating output. No provider or credential path is wired.

The offline command ran all 13,380 combinations. For each stock it used a
six-bar fabricated session on 16 November 2026 in both windows and another
on 16 March 2026 in the twelve-month window. The six-month window reused
the same overlapping candle objects. These sparse fixtures exercise execution,
window slicing and reporting. The separate full-length synthetic run above
covers the larger candle workload.

| Synthetic window | Verified qualification rows | Closed simulated trades |
| --- | ---: | ---: |
| Six months | 6,690 | 2,230 |
| Twelve months | 6,690 | 4,460 |

CSV and JSON agreed on all ordered keys and values. Every row was synthetic
and `INSUFFICIENT_EVIDENCE`, with zero genuine qualifications. The ledger
contains holdout aggregates and status. Raw candles and trade-level details
stay in memory. The report receipt verifies both ledger hashes. Evidence is
in `target/p1115-offline-20261207/report-verified/` under the original workspace,
outside the `develop` checkout. The SHA-256 of `run-summary.json` is
`4b1cd7cc171fa75a2ced9465b43bb2f28dcd2c810dec2b8ac4c533ab3aae17cf`.

With `apps/strategy-engine/src` on `PYTHONPATH`, the offline command is
`python -B -m strategy_engine.phase1460b.historical_runner --mode offline`
with `--costs` pointing to a local synthetic tariff JSON and `--output`
pointing to a fresh directory outside the checkout.

The first rehearsal exposed a missing open-interest field in the fabricated
bars. The fixture now supplies an explicit absent value. The corrected run
and 40 targeted tests passed, along with Ruff and strict mypy. No Kite calls,
ticket polling or live trading occurred. Keep genuine acquisition blocked
pending written permission covering retrieval, processing and aggregate
retention under Gmail thread `1a24e89eafee9e1d`. Genuine data permission and
qualification still gate the 1 January 2027 target.

#### Full-length offline historical rehearsal — 7 December 2026

The historical runner now shares one aggregate publisher between its
sparse smoke fixture and the full-length rehearsal. It requires the
complete ordered stock–window–strategy family and rejects extra fields,
non-synthetic rows and incomplete families before publishing a ledger.

The rehearsal regenerated 2,230 datasets for 1,115 stocks and ran the
aggregate publisher across S01–S06 and both windows. Each fabricated
weekday session contained 75 five-minute bars. The overlapping bars
matched in both windows. All 13,380 result checkpoints matched the
regenerated input hashes and the frozen evaluation settings. Fresh
evaluations for INFY and NSDL BSE matched all 24 corresponding checkpoints
exactly. The other 13,356 results reused those verified checkpoints.

| Synthetic window | Sessions per stock | Candles per stock | Aggregate rows | Holdout trades | Whole-window trades |
| --- | ---: | ---: | ---: | ---: | ---: |
| Six months | 131 | 9,825 | 6,690 | 158,983 | 535,109 |
| Twelve months | 261 | 19,575 | 6,690 | 318,892 | 1,066,591 |

The independent verifier recomputed the holdout counts, win rates,
net P&L, expectancy, profit factors and drawdowns for all 13,380 rows.
The CSV and JSON agreed on every key and value. The new reports contain
only aggregates and qualification status. Every row is synthetic and
`INSUFFICIENT_EVIDENCE`, with zero genuine qualifications.

The report and verification receipt are under the original workspace
`target/p1115-full-offline-20261207/`. The SHA-256 of
`report/run-summary.json` is
`e11a75cbdad106a6798006eeff79eb3a30cfc9931c5c7a94b9e1406c3299e6c1`.
The SHA-256 of `verification-result.json` is
`4c8eb99e3a8310fb9e97b8f09a329bff2df6a8f2315315c8419edefced32975b`.

Application Control blocked Python multiprocessing before evaluation.
The rehearsal switched to bounded local subprocesses in about a minute
under the existing policy. The sparse CLI regression reproduced both
prior aggregate files byte for byte. The genuine-mode check returned
exit 2 without output files. All 44 targeted tests, Ruff lint and
formatting, and strict mypy passed.

No Kite calls, ticket polling or live trading occurred. The next genuine
run depends on Zerodha's written permission for full-universe retrieval,
processing and aggregate retention under Gmail thread `1a24e89eafee9e1d`.
The offline workload and report are verified. Genuine qualification
still gates the 1 January 2027 target.

#### Fresh full-length synthetic backtest — 7 December 2026

A single offline run regenerated all 2,230 stock-window datasets and
evaluated S01–S06 directly for every stock and both windows. The six-month
window used 9,825 five-minute candles per stock and the twelve-month window
used 19,575. The 14 workers completed 13,380 fresh evaluations in 34 minutes
57 seconds with zero checkpoint reuse. Candles and individual trades stayed
in memory.

Independent verification matched every aggregate field and key against
the preceding rehearsal, with 6,690 rows per window. The CSV and JSON
ledgers were byte-identical to the prior ledgers. Holdout trade counts were
158,983 and 318,892 for six and twelve months, respectively. Whole-window
counts matched at 535,109 and 1,066,591. All rows remained synthetic and
`INSUFFICIENT_EVIDENCE`, with zero genuine qualifications.

The fresh report and comparison receipt are under the original workspace
`target/p1115-full-fresh-20261207/`. The SHA-256 of
`report/run-summary.json` is
`5a8b811941a82889a03d70ea0007925b376408e22716d1148aa65c6bbd1a5a10`.
The SHA-256 of `verification-result.json` is
`edbb29b4356371e70875012f338388967b5b203247bdd053954ba84607e0e2bd`.

Preparation stopped at a missing fixture import before any evaluation.
Adding the existing test-helper directory to the local launch path resolved
it in under a minute. The evaluator, strategies and qualification policy
were unchanged. No Kite calls, ticket polling or live trading occurred.
The next genuine run requires Zerodha's written full-universe permission
for retrieval, processing and aggregate retention under Gmail thread
`1a24e89eafee9e1d`. Genuine qualification still gates the 1 January 2027
target.

#### Synthetic 50% qualification sensitivity — 7 December 2026

Tested 50% as a research-only holdout win-rate screen. The existing
qualification policy still requires 70%. The comparison retained the
100-trade holdout minimum, positive after-cost expectancy, 10% realized and
marked drawdown limits, the three walk-forward folds and the family-adjusted
confidence requirement. It checked each stock–strategy pair separately.

| Synthetic window | Rows checked | At least 50% wins | Exactly 50% wins | Passed every gate at 50% |
| --- | ---: | ---: | ---: | ---: |
| Six months | 6,690 | 2,972 | 1,023 | 0 |
| Twelve months | 6,690 | 2,693 | 744 | 0 |

Every row clearing 50% failed the trade-count, walk-forward and adjusted
confidence gates. After costs, 113 of those six-month rows and 132 of those
twelve-month rows also failed expectancy. All of them met the drawdown
limits. Zero rows reached 70% and zero stock–strategy pairs passed both
windows at either cutoff. The comparison used the pinned aggregate ledgers
from the fresh run and matching per-fold evidence from the earlier
rehearsal. It created zero genuine qualifications.

Sixteen targeted fixture cases passed across both windows. They verified
the inclusive 50% boundary, stock isolation, zero and negative after-cost
expectancy, realized and intrabar drawdown, sample size, fold stability and
adjusted confidence. A profitable fixture at exactly 50% cleared the win-rate
screen while failing fold stability and confidence. The 65% control passed
the other numerical gates. All fixture rows remained synthetic.
All 209 targeted regression tests passed, along with Ruff and strict mypy.

The local comparison receipt is
`target/p1115-threshold-20261207/threshold-sensitivity.json`
under the original workspace. Its SHA-256 is
`78fca65b2abae6dd01fb72c6e3284c044d848679f7c65ae57630e53bbb7f19a1`.

No technical blocker arose. No Kite calls, ticket polling or live trading
occurred. Genuine backtesting remains pending written full-universe data
permission for retrieval, processing and aggregate retention. Genuine
qualification still gates the 1 January 2027 target.

#### High-signal synthetic qualification control — 7 December 2026

Ran the frozen S01–S06 evaluator on one shared, fabricated INFY-labeled
candle stream at the existing 1 December 2026 IST cutoff. The six- and
twelve-month datasets contained 9,825 and 19,575 five-minute candles,
respectively. Their overlapping candles matched. The fixture uses four
intraday rebounds and engineered target wicks, with one weekly stop-first
session to produce losses as well as wins. All candles and individual
trades stayed in memory.

| Synthetic window | Holdout trades per strategy | Win rate | Fewest trades in any fold | Lowest after-cost expectancy per trade | Highest realized drawdown | Lowest adjusted Wilson bound |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| Six months | 117–156 | 79.49% | 39 | 1.186132 | 0.105380% | 0.584104 |
| Twelve months | 234–312 | 80.77% | 78 | 1.245332 | 0.105002% | 0.664969 |

All 12 strategy-window results passed the frozen numerical qualification
gate, including the 70% holdout screen, after-cost profitability, realized
and marked drawdown, sample size, walk-forward stability and adjusted
confidence. The evaluator emitted only the synthetic-evidence exclusion.
The qualification rows retained `INSUFFICIENT_EVIDENCE` and produced zero
genuine qualifications. The regression test lives in
`apps/strategy-engine/tests/test_high_signal_backtest.py`.

The positive control passed in 42 seconds. All 209 related regression
tests passed, along with Ruff and strict mypy. The aggregate-only receipt
is `target/p1115-high-signal-20261207/positive-control.json` under the
original workspace. Its SHA-256 is
`de4c0e8aa3355f489983f5b1ccfb9980c655d0662b25ebfd7162431939c6ceff`.

No technical blocker arose. No Kite calls, ticket polling or live trading
occurred. Genuine backtesting remains pending written full-universe data
permission for retrieval, processing and aggregate retention. Genuine
qualification still gates the 1 January 2027 target.

#### Ten-stock synthetic qualification controls — 7 December 2026

Ran 120 fresh S01–S06 evaluations over 20 datasets using the frozen
evaluator and qualification policy. Each fabricated stock had 9,825
five-minute candles over six months and 19,575 over twelve months. The
overlapping candles matched for every stock. Candles and individual
trades stayed in memory. The run took 37.406 seconds.

| Predeclared control | Fabricated stock labels | Six-month rows | Twelve-month rows | Observed numerical outcome |
| --- | --- | ---: | ---: | --- |
| Positive | INFY, TCS, SBIN, RELIANCE, HDFCBANK | 30 | 30 | Passed every gate |
| Low sample | ITC, LT | 12 | 12 | Rejected for insufficient holdout trades |
| Low win rate | AXISBANK | 6 | 6 | Rejected below the frozen 70% threshold |
| Negative expectancy | ICICIBANK | 6 | 6 | Rejected for negative after-cost expectancy |
| Excessive marked drawdown | WIPRO | 6 | 6 | Rejected by the marked drawdown limit alone |

The positive controls had 117–156 holdout trades per strategy at a 79.49%
win rate over six months and 234–312 at 80.77% over twelve months. Both
low-sample stocks had 100% win rates and failed the trade-count gate.
The marked-drawdown stock retained positive expectancy and met the other
numerical gates. Independent verification reconciled all 120 keys,
holdout and fold arithmetic, adjusted Wilson bounds and gate diagnostics.
Every result retained `INSUFFICIENT_EVIDENCE`, yielding zero genuine
qualifications.

The aggregate matrix, local runner and verifier are under the original
workspace `target/synthetic-10-controls-20261207/`. The SHA-256 of
`control-matrix.json` is
`57874e625b76eded98dc84d62c5291c0c72d2f938d4360a4379e4bc7bd508d8c`.
The SHA-256 of `verification-result.json` is
`82452a3388a46dd1fcc396115413db1bf0c4f6a6252eb5a4a063028757af3015`.

No technical blocker arose. No Kite calls, ticket polling or live trading
occurred. Genuine backtesting remains pending written full-universe data
permission for retrieval, processing and aggregate retention. Genuine
qualification still gates the 1 January 2027 target.

#### Twenty-five-stock cross-window synthetic controls — 7 December 2026

Expanded the mixed-control rehearsal to 25 fabricated stock labels, with 300
fresh S01–S06 evaluations over 50 full-length datasets and zero checkpoint
reuse. The run took 132.968 seconds. Each stock retained the same fabricated
candles in the overlapping portion of its six- and twelve-month windows.
Independent verification reconciled all 300 keys, gate diagnostics, holdout
and fold arithmetic, and adjusted Wilson bounds. It also matched every
aggregate field and decision in the original 120 rows. The expanded fixture
used its own dataset identities.

| Synthetic window | Rows verified | Passed numerical gates | Expected rejections |
| --- | ---: | ---: | ---: |
| Six months | 150 | 66 | 84 |
| Twelve months | 150 | 60 | 90 |

Of 150 stock–strategy pairs, 54 passed both windows, 12 passed six months
only, six passed twelve months only, and 78 passed neither. The two
six-month-only controls passed over the recent window and failed
walk-forward stability over twelve months. The twelve-month-only control
passed the longer window and had just 69–92 six-month holdout trades across
the strategies, below the 100-trade gate. Both outcomes used the existing
per-window qualification checks. The original low-sample, low-win-rate,
negative-expectancy and marked-drawdown controls continued to reject as
expected. All rows retained `INSUFFICIENT_EVIDENCE`, with zero genuine
qualifications.

The aggregate matrix, local runner and verifier are under the original
workspace `target/synthetic-25-controls-20261207/`. The SHA-256 of
`control-matrix.json` is
`b8c88f3e61776273e68c942c7f0b0f988e77003c877e667a7a0e868aa06a7d09`.
The SHA-256 of `verification-result.json` is
`50c60b608424b8232ec5116053702c3c26fd4ec92d5aa7f521b9ccf87f73fa7a`.

No technical blocker arose. No Kite calls, ticket polling or live trading
occurred. Genuine backtesting remains pending written full-universe data
permission for retrieval, processing and aggregate retention. Genuine
qualification still gates the 1 January 2027 target.

#### Fifty-stock cross-window synthetic controls — 7 December 2026

Ran 600 fresh S01–S06 evaluations on 100 datasets for 50 fabricated stock
labels in 266.125 seconds. Each stock had 9,825 five-minute candles over six
months and 19,575 over twelve months, with identical candles in the overlap.
The run reused zero checkpoints. Independent verification checked all keys,
holdout and fold metrics, adjusted Wilson bounds and expected gate outcomes.
All 300 original aggregate rows and gate decisions matched the 25-stock
baseline. The expanded fixture used its own dataset identities.

| Synthetic window | Rows verified | Numerical passes | Expected rejections |
| --- | ---: | ---: | ---: |
| Six months | 300 | 132 | 168 |
| Twelve months | 300 | 120 | 180 |

Of 300 stock–strategy pairs, 108 passed both windows, 24 passed only six
months, 12 passed only twelve months, and 156 passed neither. The separate
low-sample, low-win-rate, negative-expectancy and marked-drawdown controls
rejected 120, 72, 72 and 48 rows, respectively. The six-month-only controls
failed the longer window's walk-forward gate. The twelve-month-only controls
failed the shorter window's holdout trade minimum. All rows retained
`INSUFFICIENT_EVIDENCE`, with zero genuine qualifications.

The aggregate matrix, local runner and verifier are under the original
workspace `target/synthetic-50-controls-20261207/`. The SHA-256 of
`control-matrix.json` is
`516066bec911f4aa14eee3e7485d5ed59e163869bced09cefc9b901951ba2f4b`.
The SHA-256 of `verification-result.json` is
`65925a9428fa1c9335f067044f324b4ad0bf4c18cba03ea0b09be105fe7252dd`.

No technical blocker arose. No Kite calls, ticket polling or live trading
occurred. Genuine backtesting remains pending written full-universe data
permission for retrieval, processing and aggregate retention. Genuine
qualification still gates the 1 January 2027 target.

#### Hundred-stock cross-window synthetic controls — 7 December 2026

Ran 1,200 fresh S01–S06 evaluations on 200 full-length datasets for 100
fabricated stock labels in 535.032 seconds. The added 50 labels came from
the frozen universe order and used the established control profiles with
distinct synthetic price scales. Each stock used 9,825 six-month and
19,575 twelve-month five-minute candles with identical overlapping bars.
The run reused zero checkpoints. Independent verification checked all
keys, holdout and fold metrics, adjusted Wilson bounds and expected
gate outcomes. All 600 aggregate rows and decisions from the 50-stock
baseline matched. The expanded fixture used its own dataset identities.

| Synthetic window | Rows verified | Numerical passes | Expected rejections |
| --- | ---: | ---: | ---: |
| Six months | 600 | 264 | 336 |
| Twelve months | 600 | 240 | 360 |

Of 600 stock–strategy pairs, 216 passed both windows, 48 passed six
months only, 24 passed twelve months only, and 312 passed neither.
The low-sample, low-win-rate, negative-expectancy and marked-drawdown
controls rejected 240, 144, 144 and 96 rows, respectively. The
six-month-only controls failed the longer window's walk-forward gate.
The twelve-month-only controls failed the shorter window's holdout
trade minimum. All rows retained `INSUFFICIENT_EVIDENCE`, with zero
genuine qualifications.

The aggregate matrix, local runner and verifier are under the original
workspace `target/synthetic-100-controls-20261207/`. The SHA-256 of
`control-matrix.json` is
`5516446a33da2a70e0f00ce15c8c2825a65d14360d039dfc8ef00e6914c73d28`.
The SHA-256 of `verification-result.json` is
`0d10d53ed846f05897e02087c22f7b86666e8ab93d68980f166c5d7d1712f08e`.

No technical blocker arose. No Kite calls, ticket polling or live trading
occurred. Genuine backtesting remains pending written full-universe data
permission for retrieval, processing and aggregate retention. Genuine
qualification still gates the 1 January 2027 target.

#### Two-hundred-stock cross-window synthetic controls — 7 December 2026

Ran and independently verified 2,400 fresh S01–S06 evaluations on 400
full-length datasets for 200 fabricated stock labels. Each stock used
9,825 six-month and 19,575 twelve-month five-minute candles with identical
overlapping bars. The 100 added labels came from the frozen universe
order. The completed run took 1,223.328 seconds and reused zero checkpoints.
Verification checked all keys, holdout and fold metrics, adjusted Wilson
bounds and expected gates. All 1,200 aggregate rows and decisions matched
the pinned 100-stock baseline. The expanded fixture used its own dataset
identities.

| Synthetic window | Rows verified | Numerical passes | Expected rejections |
| --- | ---: | ---: | ---: |
| Six months | 1,200 | 528 | 672 |
| Twelve months | 1,200 | 480 | 720 |

Of 1,200 stock–strategy pairs, 432 passed both windows, 96 passed only six
months, 48 passed only twelve months, and 624 passed neither. The
low-sample, low-win-rate, negative-expectancy and marked-drawdown controls
rejected 480, 288, 288 and 192 rows, respectively. The six-month-only
controls failed the longer window's walk-forward gate. The twelve-month-only
controls failed the shorter window's holdout trade minimum. All rows
retained `INSUFFICIENT_EVIDENCE`, with zero genuine qualifications.

The first attempt stopped when an added stock's OHLC multiplication
exceeded the existing ten-place Decimal limit. The correction capped the
added scale factors at six decimal places and validated 750 distinct candle
shapes for each added stock within a few minutes. The corrected run saved
each stock's aggregate block and finished with all 200.

The aggregate matrix, two local runners and verifier are under
`target/synthetic-200-controls-20261207/` in the original workspace.
The SHA-256 of `control-matrix.json` is
`13c9077ab0c494e3e2310aee835ea32c0319bffd2a8a512e0f56b93e5aa238af`.
The SHA-256 of `verification-result.json` is
`bb4b05c1cdc9758deb223a815407baa566e94673252778848adc00cda02e13c9`.

No Kite calls, ticket polling or live trading occurred. Genuine
backtesting remains pending written full-universe data permission for
retrieval, processing and aggregate retention. Genuine qualification
still gates the 1 January 2027 target.

#### Four-hundred-stock cross-window synthetic controls — 7 December 2026

Ran 4,800 fresh S01–S06 evaluations on 800 full-length datasets for 400
fabricated stock labels in 2,191.938 seconds. Added 200 labels in frozen
universe order and validated 750 distinct candle shapes per added stock
before evaluation. Every stock shared the same candles across overlapping
dates in its six- and twelve-month windows. The run retained 400 stock-level
aggregate blocks and reused zero checkpoints.

| Synthetic window | Rows verified | Numerical passes | Expected rejections |
| --- | ---: | ---: | ---: |
| Six months | 2,400 | 1,056 | 1,344 |
| Twelve months | 2,400 | 960 | 1,440 |

Of 2,400 stock–strategy pairs, 864 passed both windows, 192 passed only six
months, 96 passed only twelve months, and 1,248 passed neither. Independent
verification checked all keys, holdout and fold arithmetic, adjusted Wilson
bounds and expected gate outcomes, including all passing, failing and
cross-window controls. All 2,400 prior aggregate rows and gate decisions
reconciled with the pinned 200-stock report. Every row retained
`INSUFFICIENT_EVIDENCE`, yielding zero genuine qualifications.

The aggregate matrix, runner and verifier are under
`target/synthetic-400-controls-20261207/` in the original workspace.
The SHA-256 of `control-matrix.json` is
`45419a09c59663a054abd6a275f3cc5815476babd1f36dd2c94368c2b02a5857`.
The SHA-256 of `verification-result.json` is
`7398e4121c257d3e169f82b239af9643d465351ed03d77b71e01870251d9b1ba`.

No technical blocker arose. No Kite calls, ticket polling or live trading
occurred. Genuine backtesting remains pending written full-universe data
permission for retrieval, processing and aggregate retention. Genuine
qualification still gates the 1 January 2027 target.

#### Eight-hundred-stock cross-window synthetic controls — 7 December 2026

Expanded the S01–S06 matrix to 800 fabricated stock labels and 1,600
stock-window datasets. The run produced 4,800 fresh evaluations for 400
added labels in frozen universe order. It also carried forward 4,800
aggregate rows from the pinned and independently verified 400-stock
report. Baseline rows matched exactly, including dataset hashes. The
new-stock evaluation and combined publication took 1,328.890 seconds.
The added stocks passed candle precision preflight and each retained
identical candles across the overlapping window dates.

| Synthetic window | Rows verified | Numerical passes | Expected rejections |
| --- | ---: | ---: | ---: |
| Six months | 4,800 | 2,112 | 2,688 |
| Twelve months | 4,800 | 1,920 | 2,880 |

Of 4,800 stock–strategy pairs, 1,728 passed both windows, 384 passed only
six months, 192 passed only twelve months, and 2,496 passed neither.
Independent verification checked all 9,600 keys, holdout and fold
arithmetic, adjusted Wilson bounds, and passing, failing and cross-window
outcomes under the frozen policy. All rows retained
`INSUFFICIENT_EVIDENCE`, yielding zero genuine qualifications.

The aggregate matrix, runner and verifier are under
`target/synthetic-800-controls-20261207/` in the original workspace.
The SHA-256 of `control-matrix.json` is
`83276b429bbc137235f58cc33a77936046dc175562da7965783729f57b39aa3d`.
The SHA-256 of `verification-result.json` is
`480a69ea35c2b9b43cbd5d46fa1cb766410ce4ae5b10b7f44e1dfe690a7c3bce`.

No technical blocker arose. No Kite calls, ticket polling or live trading
occurred. Genuine backtesting remains pending written full-universe data
permission for retrieval, processing and aggregate retention. Genuine
qualification still gates the 1 January 2027 target.

#### Full-universe cross-window synthetic controls — 7 December 2026

Completed the mixed-control S01–S06 matrix for all 1,115 frozen stock
labels and 2,230 stock-window datasets. The run evaluated the remaining
315 labels fresh over both full-length windows, producing 3,780 rows.
It carried forward 9,600 aggregate rows from the pinned and verified
800-stock report. Those rows matched exactly, including dataset hashes.
The new cohort passed candle precision preflight, and overlapping candles
matched within each stock. Evaluation and publication took 1,041.281
seconds.

| Synthetic window | Rows verified | Numerical passes | Expected rejections |
| --- | ---: | ---: | ---: |
| Six months | 6,690 | 2,958 | 3,732 |
| Twelve months | 6,690 | 2,694 | 3,996 |

Of 6,690 stock–strategy pairs, 2,430 passed both windows, 528 passed only
six months, 264 passed only twelve months, and 3,468 passed neither.
Independent verification checked all 13,380 keys, holdout and fold
arithmetic, adjusted Wilson bounds, and the expected passing, failing
and cross-window outcomes under the frozen policy. The deliberately
fabricated control outcomes produced zero genuine qualifications.
Every row retained `INSUFFICIENT_EVIDENCE`.

The aggregate matrix, runner and verifier are under
`target/synthetic-1115-controls-20261207/` in the original workspace.
The SHA-256 of `control-matrix.json` is
`eb222a0322197148a3a46f6f4fca7e97421198013f6c69cedaa6985004b1d83a`.
The SHA-256 of `verification-result.json` is
`b76d320c4b8dc828c3950aec653dc8145f89ee7fce8097d915f66ac80346cfb5`.

No technical blocker arose. No Kite calls, ticket polling or live trading
occurred. The full-universe mixed-control test is complete. The next
genuine run depends on written full-universe permission covering
retrieval, processing and aggregate retention. Genuine qualification
still gates the 1 January 2027 target.

#### Paper signal session boundaries — 6 December 2026

The synthetic paper signal exporter could treat the first available candle as
the session open. For S06, dropping a high opening candle lowered the apparent
opening range and allowed a false breakout. The exporter now requires every
completed five-minute candle from the declared session open through decision
time. S06 applies the research executor's 09:15 IST opening-range rule. At or
after the session close the exporter returns no entry.

Five regression cases failed before the fix. All 20 exporter tests passed after
the fix in 5.80 seconds, including the existing Python-to-Java fixture match.
Ruff lint and formatting and strict mypy passed on both changed Python files.
About five minutes went to resolving a test-helper typing issue and selecting
mypy's file cache after Windows application control blocked its SQLite module.
Verification used synthetic data only. This cycle made no broker requests,
started no database and left live trading disabled.

The next planned execution is the bounded in-memory INFY backtest once
Zerodha's written decision on ticket `599364` covers the requested use. The
1 January 2027 target still requires separately permitted universe coverage,
genuine qualification and applicable compliance clearance.

#### Cross-window qualification handoff to paper admission — 7 December 2026

Added three Java regressions for the six- and twelve-month synthetic
qualification handoff. The signal adapter accepted each window with its
matching qualification and rejected the other window's evidence, even
when the caller replaced the fingerprint in the envelope. The existing
complete fixture-report validator bound a twelve-month report to its own
window and rejected cross-window report substitutions in both directions.

The mixed-window test sent four requests through the existing Java paper
workflow on one in-memory synthetic account. The INFY/S01 control passed
six months and failed twelve months. TCS/S06 passed twelve months and failed
six months. Each failed window had 229 holdout trades and a 29-trade fold,
below the minimum of 30. The failures produced two replayable
`QUALIFICATION_REJECTED` receipts without risk receipts, orders,
reservations or ledger changes. The passing windows produced two
`SYNTHETIC_PAPER_ONLY` reservations with separate risk receipts. No fills,
positions or genuine qualifications were created.

All 60 targeted Java tests passed on cached Java 21 and Maven in offline
mode. The suite included contract binding, admission, risk, persistence
codec, HTTP workflow, reconciliation and session lifecycle. The tests used
fabricated Java qualification/report fixtures. The full-universe
aggregate ledger remains research evidence. The test receipt is
`target/paper-window-handoff-20261207/verification-result.json` under the
original workspace, with SHA-256
`e13578d814443385e9fc6b4aeadc5e1c1ebeaffa1820281b1aa3e676a8e47c5e`.

A cached Maven path correction took under a minute before the test run.
No database or application listener started. No Kite calls, ticket
polling or live trading occurred. Genuine backtesting remains pending
written data permission, and genuine qualification still gates the
1 January 2027 target.

#### Twelve-month Python signals through Java paper replay — 7 December 2026

The existing Python signal exporter emitted one INFY signal for each of
S01–S06 from a fabricated five-minute candle session. Each twelve-month
envelope used a separately computed Java synthetic qualification
fingerprint. The Python regression regenerated all six envelopes and
matched the checked-in fixture. The six-month producer fixture remained
at its existing digest.

The Java replay ran all six strategies for both qualification windows.
Each of the 12 cases rejected qualification evidence from the other
window, then admitted the correctly bound envelope through the existing
synthetic paper risk flow. Each case verified a quantity-limit rejection
without journal mutation, an approved reservation without a fabricated
fill, and two explicit simulated fills. The market-close proof replayed
against the reconciled journal, with zero open units and reservations.
Each case used its own in-memory synthetic ledger. The twelve-month
label refers to the qualification evidence window.

All 21 targeted Python tests and all 72 targeted Java tests passed. Ruff
and strict mypy passed on the Python test. The twelve-month fixture
`contracts/fixtures/v1/paper-signal.infy-twelve.synthetic.json` has SHA-256
`71163e124c3bfb2a5ab41a9d12d26bf420453fbf9d47b800eaabb596c7fe07a2`.
The receipt `target/paper-infy-twelve-replay-20261207/verification-result.json`
under the original workspace has SHA-256
`658e2d4c9dbb6a4e4a117564ccf1e6dbfd27b497345f9086d9c6794549c74930`.

Correcting a local fixture-pin preflight took under a minute before Maven
ran. The tests assembled no genuine qualifications and started no
database or application listener. No Kite calls, ticket polling or live
trading occurred. Genuine backtesting remains pending written data
permission, and genuine qualification still gates the 1 January 2027
target.

#### Computed Python qualification metrics through Java paper admission — 7 December 2026

Ran four S06 cases through the existing causal backtester and carried their
computed aggregate metrics into the Java synthetic paper-admission test.
The fixture uses INFY as the high-signal control and TCS with fabricated
Monday-only sessions as the low-sample control. The Python regression
regenerated the fixture from candles, checked the dataset and execution
bindings, and matched the computed holdout, fold and drawdown metrics.
Candles and individual trades stayed in memory.

| Synthetic control | Six-month holdout trades | Twelve-month holdout trades | Java paper decision |
| --- | ---: | ---: | --- |
| INFY/S06 | 160 | 312 | Two risk-approved synthetic reservations |
| TCS/S06 | 32 | 64 | Two qualification rejections |

The TCS control won every simulated holdout trade and still failed the
sample and walk-forward requirements. The Java test bound each dataset and
the aggregate fixture digest to its qualification evidence. It verified
that rejections created no risk receipt, order, reservation or ledger
change. The two reservations created no fills or positions. Both outcomes
replayed with the same receipts, and the fixture granted zero genuine
qualifications or trading authority.

All 22 targeted Python tests and 73 targeted offline Java tests passed,
along with Ruff and strict mypy on the new Python test. The aggregate
fixture `contracts/fixtures/v1/paper-causal-qualification.synthetic.json`
has SHA-256
`e7d8927a9e2278eabbe4213d53e16a3ab6ec79655f13e7659b15ddb8007be9c1`.
The local receipt
`target/paper-causal-qualification-replay-20261207/verification-result.json`
has SHA-256
`fd30a2c8cbb1d971cc6822078343da4ce3cf6e43f0878df1507e1112b6b6b1dd`.

No technical blocker arose. No database or application listener started.
No Kite calls, ticket polling or live trading occurred. Genuine
backtesting remains pending written data permission, and genuine
qualification still gates the 1 January 2027 target.

#### Python signals and computed qualifications through paper EOD — 7 December 2026

Replayed four envelopes from the Python S06 signal exporter through the
Java contract adapter and paper workflow. The runner paired each signal
with qualification metrics computed from synthetic candles for its
six- or twelve-month window. Java checked both the qualification fixture
digest and the per-envelope fingerprint. Swapping INFY and TCS evidence
was rejected at parsing.

| Synthetic control | Six-month window | Twelve-month window |
| --- | --- | --- |
| INFY/S06 | Risk-approved entry, two explicit fills and EOD proof | Risk-approved entry, two explicit fills and EOD proof |
| TCS/S06 | Low-sample rejection before a ledger change | Low-sample rejection before a ledger change |

Each accepted case finished flat with zero reservations, four ledger
entries, cash of 99,998 and realized net P&L of −2 after synthetic fees.
The reconciled hash and revision matched the close proof. Replaying the
signals and close command preserved their receipts and ledger state.
Admission alone created no fill.

All 23 targeted Python tests and 73 targeted offline Java tests passed.
The Python tests regenerated the envelopes and recomputed their
qualification metrics. The new fixture
`contracts/fixtures/v1/paper-signal.causal-qualification.synthetic.json`
has SHA-256
`c48398364580577e78909d0bcedcecaf9e32553b6b0d91b8e8d7547782437408`.
The local receipt
`target/computed-paper-eod-replay-20261207/verification-result.json` has
SHA-256 `b107527c86c4ae8b407a6673acacc3076cfd715e37565525f7921218d8132b4f`.

The standalone fixture generator needed the existing contracts-directory
property to start. Adding it took under one minute. This in-memory test
started no database or application listener and made no Kite calls. The
next independent step is to run the combined handoff through the existing
synthetic loopback HTTPS workflow. Genuine backtesting and qualification
remain pending written data permission for the applicable scope, which
still gates the 1 January 2027 target.

#### Computed qualifications through synthetic loopback HTTPS — 7 December 2026

Replayed the Python S06 signal envelopes and computed qualifications through
the existing Spring-filtered HTTPS harness at `127.0.0.1:18088`. The
six- and twelve-month cases each used a fresh in-memory paper ledger and
24 requests over verified TLS. The first six-month run stopped at the
quantity-risk check because the default JSON tree decoder rounded
qualification decimals. Reproducing and correcting the blocker took about
five minutes. The paper control endpoint now decodes decimals directly as
`BigDecimal`. Both new HTTP regressions verify exact signal and
qualification fingerprints and risk approval for the original INFY
envelope. All 89 targeted Java tests passed.

| Window | Risk checks | Fills and EOD |
| --- | --- | --- |
| Six months | TCS qualification denied before risk or ledger mutation. Oversized INFY denied by the quantity limit. One-unit entry and EOD reduction approved. | Two explicit fills and one matching EOD proof |
| Twelve months | TCS qualification denied before risk or ledger mutation. Oversized INFY denied by the quantity limit. One-unit entry and EOD reduction approved. | Two explicit fills and one matching EOD proof |

Each window closed with zero open units and reservations, four journal
entries, cash of 99,998 and realized net P&L of −2. Both close proofs
matched the reconciled ledger hashes. Signal, fill and close replays
preserved the results. Admission alone created no fill. Missing fixture
admission, a non-paper route and a missing CSRF token were denied before
repository access. Both HTTPS listeners closed, and the observed 5432
endpoints and owner PID matched the preflight snapshot.

The local receipt
`target/computed-paper-https-20261207/verification-result.json` has
SHA-256 `a57b8d49b5214e40cd21c9a7059c2d4f1b7c8ace4ac17c7da7daaa40f8241b28`.
This run used in-memory state and made no database starts, Kite calls,
ticket polls or live trades. The next paper validation is durable
readback of this handoff using the existing disposable PostgreSQL workflow.
Genuine full-universe historical execution remains dependent on written
data permission. Genuine qualification still gates the 1 January 2027
target.

#### Durable computed-qualification HTTPS replay — 7 December 2026

The approved single `55442` cycle stopped at `LOCAL_PASSWORDS` with
`FIXTURE_PASSWORD_CONFIRMATION` after three hidden console reads. The
gate accepts a new fixture password only when its two entries agree and
it differs from the retained administrator password. The receipt records
the combined condition. The failure occurred before JDBC, so the cycle
created no fixture databases or role, applied no migrations and opened
no workflow HTTPS listener. Four durable fills and two EOD proofs remain
pending.

The 48-request, two-window HTTPS rehearsal passed with four in-memory
fills. The owner cycle took 50 seconds from admission to the
terminal receipt. The disposable postmaster started once and exited
after one verified clean shutdown. Independent control and listener
checks confirmed system `7715721541580512252` was cleanly stopped,
`55442` and `18088` were free, and the protected `5432` listener and
service owners were unchanged. Earlier evidence was preserved. No
retries, Kite calls, ticket polling or live trading occurred.

The receipts are under `target/computed-paper-https-55442-20261207`.
The workflow receipt `run-01/workflow-result.json` has SHA-256
`32fe291e4c6459b3aad31ee454ea2b226daf31ee0774ff955bcb0e22d13a61f`.
The `cycle-result.json` receipt has SHA-256
`244dec257caa132823b473964e5e345171d9a3c0596bf78c75fba0966c5afb9a`.
The next durable replay needs a separately authorized cycle and a
distinct local fixture password confirmed identically. Genuine
full-universe historical execution remains dependent on written data
permission, which still gates the 1 January 2027 target.

#### Local password confirmation before the disposable replay — 7 December 2026

The revised owner launcher completes the three hidden password reads
while `55442` is stopped. A mismatch and reuse of the administrator
password now produce distinct fixed codes. The Java worker keeps the
passwords in memory. The supervisor starts only the verified disposable
cluster after receiving a readiness receipt that matches its child PID
and run nonce, then releases that worker to run the existing paper
workflow after verifying the started server.

All 16 offline Java protocol cases, nine simulated launcher controls and
the native Java argument check passed. The read-only preflight confirmed
the stopped disposable cluster, the protected `5432` service and free
fixture ports. The confirmation fix and verification took about five
minutes. No database started, no credentials were read, and no JDBC,
Kite, ticket polling or live trading activity occurred. The original
failed cycle and earlier evidence were preserved.

The revised launcher is under
`target/computed-paper-https-55442-20261207-confirm-first`.
Its manifest SHA-256 is
`d1414d954bd6f0002eeb2d15fffbe48b2c65222610bd02a0494b39114061e9ad`.
The offline `verification-result.json` has SHA-256
`39c062db706287cb24d29e9307adb9a285266ee6493663ee2e98676825b23c40`.
The next separately authorized `55442` cycle must still verify four
durable fills, two EOD proofs and clean shutdown. Written permission for
genuine full-universe historical execution remains an external dependency
for the 1 January 2027 target.

#### Confirm-first durable replay stopped at the password gate — 7 December 2026

The approved owner run ended after 75 seconds with
`FIXTURE_PASSWORD_MATCHES_ADMIN`. The confirmed fixture password matched
the value entered at the administrator prompt. The Java worker exited
before publishing readiness. The cycle recorded zero PostgreSQL
startups, JDBC connections, migrations, and HTTPS workflow invocations.
The four durable fills and both EOD proofs remain pending.

Independent read-only checks confirmed that disposable system
`7715721541580512252` remained cleanly stopped. The Java worker exited,
ports `55442` and `18088` were free, and the `5432` listeners and service
kept their owners. The earlier run evidence was preserved. No retry,
Kite call, ticket poll or live trading occurred.

The verified no-start receipt is
`target/computed-paper-https-55442-20261207-confirm-first/approved-run-verification.json`
with SHA-256 `7a92cc0a9231578ca36e3c7e7d19d19ee54fe6f44d6935dbf7df4849afd04b53`.
The remaining blocker for the durable replay is a distinct fixture
password entered and confirmed locally during a separately authorized
run. Written permission for genuine full-universe historical execution
remains an external dependency for the 1 January 2027 target.

#### Single-prompt durable computed-qualification replay — 7 December 2026

The single-prompt launcher resolved fixture-password reuse by generating a
separate fixture-role password in Java memory. The owner entered the retained
administrator password once. The runner held the generated password only for
this run, and PostgreSQL stored its SCRAM verifier. Offline testing checked
64 generated samples and nine launcher controls. The approved execution
finished in 39 seconds with one startup, one workflow, and one clean
shutdown of `55442`.

| Window | HTTPS requests | Durable fills | EOD proofs | Final position |
| --- | ---: | ---: | ---: | --- |
| Six months | 24 | 2 | 1 | Flat |
| Twelve months | 24 | 2 | 1 | Flat |

Each window rejected the low-sample TCS signal and the oversized INFY
order. A fresh read-only JDBC connection verified the approved INFY entry
and EOD exit fills, the complete ledger journal, and the matching close
proof. Both ledgers closed with no open units or reservations. The
postmaster exited, the control file confirmed a clean stopped state, and
the protected `5432` listeners and service kept their owners. Earlier
receipts were preserved. No retries, Kite calls, ticket polling, or live
trading occurred.

The local verification receipt
`target/computed-paper-https-55442-20261207-single-prompt/approved-run-verification.json`
has SHA-256 `6e30c18658daaaca6a96aa8346c2291293e692179d5cadff298941436bdde95e`.
The cycle and fresh readback hashes are preserved there. The password-entry
blocker is resolved for this replay. The next independent paper check is
cross-stock risk admission in one synthetic session. Genuine full-universe
historical qualification still requires written data permission for the
1 January 2027 target.

#### Shared paper portfolio risk across stocks — 7 December 2026

Verified two cross-stock controls using the approved synthetic paper policy
and a shared in-memory ledger per case. One held symbol and four reserved
buy symbols exhausted the five-symbol limit. The sixth was denied with
`CONCURRENT_POSITION_LIMIT` and the reconciled ledger remained identical.

The aggregate case used three filled positions and one pending buy. Rising
fixture marks and a new buy took proposed exposure to INR 63,315 against
the INR 60,000 limit. Risk recorded `EXPOSURE_LIMIT` both before the
reducing sell and while it was reserved. The explicit sell fill reduced
proposed exposure to INR 49,747.50. A fresh entry was admitted and the
original denial replayed from its receipt.

At EOD, two pending buys were canceled and the remaining positions were
closed with explicit fills. The final flat ledger reconciled six fills
and sixteen journal entries, with a matching close proof and the risk
halt latched. All 58 targeted offline tests passed in 14.836 seconds.
No technical blocker arose and there was no database startup, Kite call,
ticket polling, or live trading.

The local receipt `target/paper-cross-stock-portfolio-20261207/verification-result.json`
has SHA-256 `1fc43fb5c985435caef47273d1128155da771691ab3ba4134e31be4a697764ab`.
The next independent check is to carry the shared-portfolio case through
the existing loopback HTTPS paper workflow. Genuine full-universe
qualification remains dependent on written historical-data permission
for the 1 January 2027 target.

#### Shared paper portfolio through loopback HTTPS — 7 December 2026

The existing Spring-filtered loopback HTTPS workflow passed 33 requests
with verified TLS and one in-memory paper account. Proposed exposure was
INR 63,315 against the INR 60,000 cap. Both the original request and a
fresh request during the pending reducing sell were denied. After the
explicit sell fill, proposed exposure fell to INR 49,747.50 and a fresh
buy was admitted. Replaying the original denial preserved its receipt.

Two held symbols plus three pending buys then exhausted the five-symbol
limit. The sixth symbol was denied even though its proposed aggregate
exposure remained below the portfolio cap. Each risk denial preserved
the reconciled ledger. EOD canceled all three pending buys and filled two
explicit reductions. The session finished flat with six fills, 18 journal
entries, cash of INR 104,494 and realized net P&L of INR 4,494 from
fabricated marks. The EOD close proof matched the ledger and replayed
without a ledger change.

The HTTPS listener closed and the protected `5432` owner was verified
before and after. Disposable `55442` stayed stopped. No technical blocker,
database startup, Kite call, ticket polling, or live trading occurred.
The local receipt `target/paper-cross-stock-https-20261207/verification-result.json`
has SHA-256 `ccc556a05d127f60d4d079ac63b38fa91119bf3f1fd6f44d3055ffe06fc5b3e1`.

The next independent risk check is concurrent admission of competing
symbols at the shared portfolio limits. Genuine full-universe
qualification still requires written historical-data permission for the
1 January 2027 target.

#### Concurrent admission at shared paper portfolio limits — 7 December 2026

Two competing-symbol races passed through Java paper signal admission
using the approved policy and synchronized in-memory account storage.
Both candidates were released together in each case. With one holding
and three pending buys, only one of two new symbols took the last
position slot. The other returned `CONCURRENT_POSITION_LIMIT`.

The aggregate case used two holdings and one pending buy with revalued
fixture marks. Each candidate alone would propose INR 52,461 of
exposure. Both together would propose INR 61,506 against the INR 60,000
cap while occupying five symbols. One candidate was admitted and the
other returned `EXPOSURE_LIMIT`.

Each race added exactly one reservation and journal entry. Both signal
and risk receipts bound to the committed ledger revision, and replay
returned the same receipts with the same reconciled ledger. No fill
was created by either race. All 60 targeted offline tests passed in
21.227 seconds without a blocker. No database started and no Kite call,
ticket poll, or live trade occurred.

The local receipt `target/paper-concurrent-portfolio-20261207/verification-result.json`
has SHA-256 `fa9cae9433a8d8b813c60fba44542c1c9e20dd035669325d8432337f26a99aff`.
The next independent check is to submit the competing signals through
the existing loopback HTTPS paper workflow. Genuine full-universe
qualification still requires written historical-data permission for
the 1 January 2027 target.

#### Concurrent paper portfolio admission through loopback HTTPS — 7 December 2026

The local Spring-filtered HTTPS replay passed 32 TLS requests. In each
pair, both authenticated signal requests reached the secured route
before either entered the controller. The aggregate race admitted one
of two buys whose combined proposed exposure was INR 61,506 against
the INR 60,000 cap. The second race admitted one of two buys competing
for the fifth symbol slot while two held symbols and two pending buys
occupied the other slots.

Each race added one reservation and one journal entry. All four signals
replayed with their original receipts and no extra journal change.
EOD canceled three pending buys and recorded two explicit reductions.
The session closed flat with four total fills, 14 journal entries, and
a matching close proof that replayed without changing the ledger.

The test used the in-memory paper repository. The HTTPS listener closed
and read-only metadata confirmed preservation of the protected `5432`
listeners and the absence of a `55442` listener. No technical blocker,
database startup, Kite call, ticket polling or live trading occurred.
The local receipt `target/paper-concurrent-https-20261207/verification-result.json`
has SHA-256 `bae7d460ff24654b3a907a98245bc3bb40c001b80f2c6224b6cab6b305f9eeca`.

The next independent risk validation is the same admission race with
durable account locking on the existing disposable PostgreSQL fixture
in a separately authorized cycle. Genuine full-universe qualification
still requires written historical-data permission for the 1 January
2027 target.

#### Durable concurrent paper admission attempt — 7 December 2026

The disposable fixture compiled with the installed JDK 21 and passed
Java artifact and stopped-cluster preflight. It targets one fresh
database and restricted role for the test. The fixture requires two
distinct PostgreSQL backends to reach the application's account row
lock in each race. Its final checks require four fills, 14 journal
entries and one EOD close proof from a fresh read-only connection.

The single owner launch ended at `LOCAL_PASSWORDS` with
`PASSWORD_GATE_CHILD_EXIT`. The worker recorded one masked read attempt
and returned exit code 2 before publishing password readiness. Its
93.2-second cycle is consistent with the 90-second local prompt timeout.
The worker recorded a generic failure code and made zero JDBC connection
attempts, so no database authentication was evaluated. There were zero
startups, workflow attempts and retries. Independent metadata confirmed
`55442` stayed shut down, `18088` stayed free, the protected `5432`
service and listeners kept their identity, and pinned earlier receipts
matched. The in-memory HTTPS replay remains passing. The durable races,
fills and EOD proof from this fixture are pending.

The local receipt
`target/paper-durable-concurrent-55442-20261207/approved-run-verification.json`
has SHA-256 `b67bfb207067bcf85e0d994af6672597d959122a562bea16fed49f52a7bee34b`.
The pending paper task is the durable race with the owner ready at the
masked prompt before a separately authorized launch. Written historical
data permission still gates genuine qualification for the 1 January
2027 target. No Kite calls, ticket polling or live trading occurred.

#### Durable concurrent paper admission verified — 7 December 2026

One owner-assisted cycle passed on the existing disposable `55442` cluster
in 49.6 seconds, with zero retries. The fixture used a fresh database and
a restricted role with a two-connection limit. The owner completed one
masked administrator prompt, and the runner generated the fixture-role
password in memory. No technical blocker delayed this cycle.

The fixture completed 32 loopback HTTPS requests. Two separate PostgreSQL
backends reached the application's account row lock in each race. One of
two buys was approved under the INR 60,000 aggregate exposure cap, and
one of two buys took the last symbol slot. The competing requests received
`EXPOSURE_LIMIT` and `CONCURRENT_POSITION_LIMIT`, respectively. Each race
added one reservation and journal entry. All four signal receipts replayed
without changing the ledger.

A fresh read-only JDBC transaction verified four fills, 14 journal entries,
three canceled reservations, both risk denial receipts and the matching
EOD close proof. The synthetic account finished flat with no reservations,
INR 99,996 cash and INR −4 realized net P&L. The worker closed all 85 JDBC
connections. Independent checks confirmed that the disposable postmaster
exited, ports `55442` and `18088` were free, the `5432` service and listener
identity were preserved, and the pinned prior receipts matched.

The local receipt
`target/paper-durable-concurrent-55442-20261207-r2/approved-run-verification.json`
has SHA-256 `109491b7cfaf264933b675bd8e05d73593f6afab98a9e71def7063ce7dbefa5b`.
The next paper check is whether the existing EOD scheduler handles delayed
fill evidence across several holdings in one synthetic account. Written
historical-data permission remains the external dependency for genuine
qualification and the 1 January 2027 target. This cycle made zero Kite
calls and ticket polls. Live trading remained disabled.

#### Multi-symbol scheduled EOD with delayed fills — 7 December 2026

The existing scheduler handled two synthetic holdings on one account.
It canceled an unfilled entry and reserved one reduction for each holding
when its mark became available. Repeated ticks kept the same reservations
and journal until separate sell evidence arrived for each symbol. After
the first sell the other holding stayed open and its reservation remained.
Two entry fills and two exit fills produced 10 journal entries, INR 99,995
cash and INR −5 realized net P&L. The scheduler issued the matching close
proof at market close once the ledger was flat and reconciled. Replaying
the fills and repeating the close tick preserved the proof and ledger.

The deadline-miss regression reproduced a status defect. A late sell
flattened the account after the 15:15 IST target, while the scheduler
reported `TICK_COMPLETED` and withheld the close proof. The scheduler now
reports `UNRESOLVED_EOD` when the risk incident remains latched. The test
verified that explicit review was still required to record a reconciled
close proof after a missed target.

All 75 targeted offline Java tests passed, including both new scenarios
and three MockMvc paper control cases. The initial run reproduced one
failure before the fix. About three minutes went to isolating the MockMvc
stall and rerunning it with the cached Mockito agent loaded at JVM startup.
The passing logs are under `target/paper-multi-symbol-scheduler-20261207/`.
The in-memory tests opened no database or network listener. Earlier
durable receipts matched their recorded hashes. No Kite calls, ticket
polls or live trades occurred.

The next paper check is to verify the scheduled multi-symbol close and
its proof through the existing durable paper runtime. Written historical
data permission remains the external dependency for genuine qualification
and the 1 January 2027 target.

#### Durable scheduled EOD fixture ready for owner launch — 7 December 2026

The exact fixture replay passed in memory. It canceled one pending entry,
recorded four distinct fills and reconciled ten journal entries. The
second sell filled after the target. The scheduler kept `UNRESOLVED_EOD`
visible and withheld the close proof until explicit review. The reviewed
proof matched the flat ledger and replayed without a ledger change.

The sealed launcher passed the stopped-cluster check for disposable
`55442` and the identity check for protected `5432`. The preflight read
zero passwords and opened zero JDBC connections. The single launch was
unused when this status was recorded. The remaining local prerequisite is
owner entry at the masked administrator prompt. Durable readback and
shutdown verification are pending. No technical blocker occurred during
rehearsal or preflight. Written historical-data permission still gates
genuine qualification for the 1 January 2027 target.

The in-memory evidence is
`target/paper-durable-scheduled-eod-55442-20261207/offline-result.json`
with SHA-256 `c9d871710cd11473fb9d25faa11f4fe29acc8eb5985646f895c4f352869270fc`.

#### Durable scheduled EOD launch closed as unverified — 7 December 2026

The owner reported one local launch. Windows showed the matching
PowerShell process, which later exited without an admission, password
readiness, postmaster, workflow or cycle receipt. The launch ended before
the recorded workflow stages. The owner confirmed that the original
console shows no fixed result. The attempt is closed with its first
failing check unclassified. No retry was made.

Read-only verification confirmed that the `55442` control state was
`shut down` with the expected system identifier, no postmaster PID file
and no listener. The protected `5432` service and loopback listeners
matched their recorded identities. Earlier durable receipts matched
their hashes. Metadata verification took less than five minutes.

Follow-up static checks matched all 65 sealed artifacts, 15 prior artifact
pins and seven configuration or helper hashes. The launcher parsed and
the run directory was empty. Available Windows event metadata contained
no matching exit or error record for the owner PID. The launcher prints
pre-admission failures to the console and persists a cycle receipt only
after admission. At closure the fixture was still stopped, the protected
`5432` service and listeners matched, and the seal, rehearsal and earlier
durable receipts still matched their recorded hashes.

The in-memory delayed-fill and review-gate result still passes. Durable
fills, the reviewed close proof and shutdown from this attempt remain
unverified. Written historical-data permission still gates genuine
qualification for the 1 January 2027 target. No database startup, Kite
calls, ticket polling or live trades were performed during closure.

#### Scheduled EOD recorder R2 ready for approval — 7 December 2026

The fresh `55442` packet uses a one-shot owner recorder. It flushes a
create-once receipt before the host and seal gates, then records the
failure stage or child exit. The child binds its cycle receipt to the
recorder process and nonce. A bound child can persist a failure that
occurs before workflow admission. Duplicate launches preserve the
existing receipts.

Six offline tests passed, covering seal-only verification, successful
inert dispatch, duplicate refusal, child rejection, wrong-seal rejection,
and a forced rejection through the original child receipt code. The
isolated clones used inert workers or removed the operational code.
The exact replay still verified delayed fills, the review gate, four
fills, ten journal entries and a matching reviewed close proof in
memory. The final seal and stopped-cluster preflight passed. `5432`
matched its protected identity and prior evidence hashes matched.

R2 manifest SHA-256 is
`48fadb700f9205efb237a7958139f7bbad558140790ef48027881143f37f59b4`.
The offline receipt report SHA-256 is
`7d7ed6fc621d41ea48d891c824f0942d4502c802e3fc2eaccfea8a2f3417f069`.
The fresh recorder and workflow directories are empty. No database
started, no credentials were entered, and no Kite calls, ticket polls
or live trades occurred. The next step is owner approval of this seal before
the one disposable startup. Written historical-data permission still
gates genuine qualification for the 1 January 2027 target.

#### Scheduled EOD recorder R2 verified on 55442 — 7 December 2026

The owner ran the approved seal once in 53.9 seconds. The durable
pre-admission and exit receipts matched the manifest, recorder process
and nonce. The recorder bound the cycle digest to the observed child,
which exited with code zero. There were zero retries.

In the synthetic session, the scheduler canceled one pending entry and
waited for distinct sell evidence on two holdings. One sell arrived
before the 15:15 IST target and the other arrived one second after it.
The deadline incident stayed latched through market close. The scheduler
withheld the proof until explicit review, then replay preserved the
reviewed close proof and reconciled ledger.

A fresh read-only JDBC transaction verified four durable fills, ten
journal entries, the incident history and one reviewed EOD proof. The
account finished flat with zero reservations, INR 99,995 cash and
INR −5 realized net P&L. The worker closed all 71 JDBC connections.
Independent metadata verified that the recorder, child and disposable
postmaster exited, the `55442` listener was absent, and the cluster
state was `shut down`. The protected `5432` listener identity and
earlier evidence hashes matched.

The local receipt
`target/paper-durable-scheduled-eod-55442-20261207-r2/approved-run-verification.json`
has SHA-256 `724d09e0ee8daf2257423ea624eaaf2d3233a66fc35f73fcfbd8c6f57863920a`.
There was no runtime blocker. The verified scheduled close is available
for the paper readiness review. Genuine backtesting still awaits written
historical-data permission, which gates qualification for the 1 January
2027 target. The cycle made zero Kite calls, ticket polls or live trades.

#### Scheduled EOD read-only restart stopped before startup — 7 December 2026

The sealed readback verified prior R2 receipts and the exact read-only
startup arguments. An offline check accepted the pinned loopback start
vector and rejected five malformed vectors. The restart verifier was
bound to `paper_scheduled_eod_20261207` and the existing reviewed proof.
It used the retained disposable administrator prompt because R2 generated
its restricted app-role password in memory.

The single launch ended after 102.2 seconds. The worker reported
`LOCAL_PASSWORD_TIMEOUT` during its one masked read and exited with code 2
before opening a JDBC connection or starting the database. Both durable
recorder receipts and their binding to the child cycle and exit verified.
Independent checks confirmed `55442` stayed stopped, `5432` retained its
protected identity, and earlier evidence matched. The readback remains
unverified after restart. The original R2 durable fills and reviewed proof
remain verified from that earlier cycle.

The local receipt
`target/paper-durable-scheduled-eod-readback-55442-20261207/approved-run-verification.json`
has SHA-256 `b31d5bf4285ce2edf444fa1f0261d43db731a12d374b5d6c4f8e32d9a5032dce`.
There were zero SQL writes, startups, retries, Kite calls, ticket polls or
live trades. A post-restart readback remains pending a separately authorized
launch with the owner ready for the masked prompt. Written historical-data
permission still gates genuine qualification for the 1 January 2027 target.

#### Readiness-gated scheduled EOD readback ready for approval — 7 December 2026

The fresh read-only verifier waits for one local non-secret `READY`
confirmation and flushes its PID- and nonce-bound readiness receipt
before the masked password timer begins. A cancelled, invalid or timed-out
readiness response leaves password reads and timer starts at zero.
Database startup follows a separate password-ready receipt. The verifier
retains the R2 checks for four fills, ten journal entries and the reviewed
EOD proof using a fresh read-only transaction and one clean shutdown.

Seven offline Java tests passed using synthetic confirmation input. Nine
offline PowerShell tests passed against the readiness receipt validator.
The sealed packet passed read-only preflight with zero startups, password
reads and JDBC attempts. `55442` was stopped, `5432` matched its protected
identity and prior evidence hashes matched. The runtime directories remain
empty. The offline tests encountered no unresolved blocker.

Manifest SHA-256 is
`473ecd1626b26b641c2621ae40b34551e04ec061f1490496407a1c9aef8176c0`.
The next step is approval of this seal before the one read-only restart.
Written historical-data permission still gates genuine qualification
for the 1 January 2027 target.

#### Readiness-gated scheduled EOD readback closed before startup — 7 December 2026

The approved seal and read-only preflight passed. The one owner launch
ended after 16.7 seconds with `LOCAL_READINESS_DENIED`. The verifier
recorded one readiness attempt, zero password timer starts, zero password
reads and zero JDBC connections. The recorder and child exited, and both
durable recorder receipts matched the child cycle and exit code 2.

Independent checks confirmed that `55442` stayed stopped, `5432` retained
its protected listener identity, and the prior evidence hashes matched.
The local result
`target/paper-durable-scheduled-eod-readback-ready-55442-20261207/approved-run-verification.json`
has SHA-256 `99aa2968f11a4ccb51b63696e5bf1822cc6d8675c316f91860c84de70748ae5a`.
No startup, SQL write, retry, Kite call, ticket poll or live trade occurred.

The four durable fills and reviewed EOD proof remain verified from the
original R2 cycle. Post-restart verification is still pending and would
require a separately authorized launch. Written historical-data permission
still gates genuine qualification for the 1 January 2027 target.

#### Fixed-button scheduled EOD readback ready for approval — 7 December 2026

The fresh packet reuses the previously verified fixed-button readiness
dialog. The launcher records the decision and verifies the helper exit
before launching the password reader. A verified `Yes` starts the masked
prompt. The verifier binds that decision to the current launcher,
manifest and nonce and checks its freshness before starting the password
timer. The separate password-ready receipt still gates read-only startup.

Seven offline caller-to-helper cases passed with simulated dialog results,
including acceptance, decline, cancellation, timeout and invalid proof.
Thirteen Java receipt tests passed. All 12 rejected proofs left the
password timer and reads at zero. The fresh seal and stopped read-only
preflight passed with no live dialog, password input, database startup
or SQL write. `5432` matched its protected identity and prior evidence
hashes matched. The live dialog and restart readback remain pending.

Manifest SHA-256 is
`b1c05ce8e44333965923a248cd0c093744c7b3745293e8607d8abd7ec778fbea`.
The next action is approval of this seal for one read-only restart to
verify the four durable fills, reviewed EOD proof and clean shutdown.
Written historical-data permission still gates genuine qualification
for the 1 January 2027 target.

#### Fixed-button restart observed and JDBC binding corrected — 7 December 2026

The single approved readback ran in 34.1 seconds. The dialog recorded
`YES_SELECTED` with verified helper exit before the password prompt.
One authenticated JDBC connection opened after the read-only restart.
The verifier stopped at `READ_ONLY_IDENTITY` with SQLSTATE `22023`
before reading the ledger. It closed the connection. Both recorder
receipts, the dialog and password handoff, and one clean `55442`
shutdown verified. Protected `5432` and earlier evidence matched.
There were no retries, SQL writes, Kite calls, ticket polls or live trades.

The installed JDBC driver reproduced `22023` offline when the identity
query's fifth parameter was unbound. The fresh verifier supplies the
administrator identity to both user predicates and binds the exact
data directory to parameter five. The driver accepted all five
bindings offline. The identity predicates, read-only options and
durable-fill and reviewed-proof checks still apply. The two regression
cases made zero database or credential operations.

The completed attempt's receipt SHA-256 is
`a9b89ea0f43a56c9b9961b604afbd73171ce3b108b633f9d59f41eaa2c5ad6ae`.
The corrected packet passed stopped-cluster preflight and remains unused.
Its manifest SHA-256 is
`05218e09912d31e34d852d62696e04e89d6208059de5d83e3ee221b1695f2cf1`.
One separately approved restart would verify the four fills and reviewed
EOD proof after startup. Written historical-data permission still gates
genuine qualification for the 1 January 2027 target.

#### Scheduled EOD proof verified after read-only restart — 8 December 2026

The installed PowerShell runtime moved to a new package path. The
readback packet was resealed for the new location after verifying the
Microsoft signature and matching the executable and all three dialog
component hashes. The original packet and earlier evidence were retained.
The refreshed manifest SHA-256 is
`78703720a4ec882c70c395c5968e418d9d132d9075bf6bb06fcec788907433d8`.

The one owner launch completed in 36.9 seconds. The fixed-button dialog
recorded `YES_SELECTED` and verified helper exit before the password
prompt. Both recorder receipts matched the seal and process identity.
The child exited with code 0. One read-only JDBC transaction verified
the new postmaster, four durable fills, ten journal entries and the
same reviewed EOD proof and reconciliation hash as R2. The account was
flat with zero reservations, and the deadline incident remained latched.

Independent checks confirmed clean shutdown, the absence of the `55442`
listener and the preserved `5432` service and listener identities.
All sealed artifact hashes and earlier R2 receipts matched. There were
zero retries, SQL writes, Kite calls, ticket polls or live trades.
The local verification receipt is
`target/paper-durable-scheduled-eod-dialog-readback-bind-55442-20261208/approved-run-verification.json`
with SHA-256 `20697a5bf7f851ea25a7dfc5cb611fb1ad36ab6fd2c695169b60abc4fa1f2fb8`.

The host path blocker was resolved by rebinding the same binaries before
startup. The synthetic scheduled close and post-restart readback are
complete. The next genuine backtest still depends on written historical
data permission, which gates qualification for the 1 January 2027 target.

#### Reviewed EOD rollover blocked by the pinned calendar — 8 December 2026

The retained reviewed EOD proof and its risk control bind the calendar
containing only the 27 November 2026 session. The calendar marks 28–30
November as unknown. Adding the intervening non-trading days and the 30
November session changes the fingerprint. The existing lifecycle then
rejects rollover with `Paper rollover provenance mismatch` before any
ledger or risk-control write. Blocker analysis completed within 15 minutes.

The 14 offline lifecycle and scheduler tests passed. The regression
using the same single-day calendar verified that rejection preserves the
proof, ledger and controls and leaves recovery closed. A separate
synthetic control with the sessions already pinned verified that a
matching review permits rollover while the emergency stop stays active
and recovery remains required.

The R2 replay source, three compiled replay classes and all 19 receipt
hashes referenced by the approved run and restart records matched.
Both records retain the same reviewed proof and four durable fills.
Read-only host metadata confirmed that `55442` remained cleanly stopped
with no postmaster PID file or listener and that the protected `5432`
service and listener identities matched. This check made zero database
starts, SQL calls, retries, Kite calls, ticket polls or live trades.
Durable rollover from the retained reviewed proof remains blocked.

The smallest next test is a fresh isolated synthetic fixture that pins
both sessions and all intervening days before generating its own reviewed
EOD proof. It requires separate approval because it uses a different proof.
Written historical-data permission remains the external dependency for
genuine qualification and the 1 January 2027 target.

#### Reviewed EOD rollover and recovery gate verified on 55442 — 8 December 2026

The fresh `paper_reviewed_rollover_20261208` fixture pinned the 27 and
30 November sessions and both intervening non-trading days before the
first trade. The offline rehearsal and 21 focused lifecycle, scheduler
and EOD tests passed. The single owner run completed in 64.0 seconds.

The workflow required the matching review reference to roll forward and
rejected new execution with `PAPER_RECOVERY_REQUIRED`. A fresh read-only
JDBC transaction verified the sole reviewed EOD proof, all four fills,
ten journal entries, and the risk revision transition from 6 to 7 across
eight history rows. The rollover preserved the proof and ledger. The
account was flat with zero reservations and opening equity of `99995`.
The emergency stop and risk halt stayed active, with entries and reductions
disabled and the recovery epoch empty. The reconciliation and proof ledger
hashes both matched `b9f07db5964e66f11060583c2b44f63cb126494f66969dfe55c353fc961aa535`.

One startup, workflow and clean shutdown verified. Both recorder receipts
matched the seal and the child exited with code 0. The postmaster exited,
`55442` had no listener or PID file, and `5432` retained its service and
listener identities. All 68 sealed artifacts and 19 earlier receipt hashes
matched. There were zero retries, Kite calls, ticket polls or live trades.
The local verification receipt is
`target/paper-durable-reviewed-rollover-55442-20261208/approved-run-verification.json`
with SHA-256 `b03619a8ce8d66f677b1c7ca534084f7acc6538dc581e31981d488025e4974ad`.

The fresh two-session fixture resolved the calendar blocker for this test.
No new technical blocker arose. The next synthetic validation is explicit
recovery from the reviewed rollover before admitting next-session signals.
Written historical-data permission still gates genuine qualification for
the 1 January 2027 target.

#### Explicit recovery launch unverified — 8 December 2026

The offline rehearsal recovered the 30 November session from risk revision
7 to 8. The existing signal and risk workflow approved one synthetic INFY
S03 buy for one unit and reserved `101.5` in cash. The reviewed EOD proof
and its ten-entry journal prefix remained intact. The rehearsal ended with
four original fills, zero new fills and zero open units. All 30 focused
risk, lifecycle and signal workflow tests passed.

The retained `paper_reviewed_rollover_20261208` database and its restricted
role are bound to the recovery launcher. Its single masked administrator
prompt authenticates the local connection before the launcher sets the
session and current SQL identities to the fixture role. The launcher
performs no database provisioning, migration or password rotation. The
seal and stopped-cluster gates passed with zero JDBC or credential input.
The manifest SHA-256 is
`b98810c37a19727093ca79cca562108057ccdbf4750878187d6deb34ac9a168e`.

The owner reported one local launch. Four minutes of observation found no
admission, workflow, cycle or exit receipt and no matching recorder or
worker. The owner ran a metadata-only check in the original idle
PowerShell console and reported `RECOVERY_HISTORY_NO_MATCH`. The check
found no retained matching history entry. The cause remains unknown,
and the reported launch is closed as unverified before admission.

The last verified durable state is risk revision 7 with one reviewed EOD
proof and zero reservations. Durable recovery and the INFY reservation
remain pending. Read-only host metadata confirmed that `55442` is cleanly
stopped and that the protected `5432` service and listener identities
match. All 86 sealed artifacts, three prior verification reports and their
28 referenced receipt hashes matched. There were zero retries, database
starts, Kite calls, ticket polls or live trades during closeout. Written
historical-data permission still gates genuine qualification for the
1 January 2027 target.

#### Reviewed recovery R2 sealed and tested offline — 8 December 2026

R2 uses a fresh receipt directory and the same retained recovery fixture.
The sealed recorder wrote its durable pre-admission receipt before
starting one inert child, then wrote the matching exit receipt after
verifying the child identity and exit code 0. A second offline claim was
rejected before child dispatch and both receipt hashes stayed identical.
The runtime receipt directories were left empty. R1 remains closed as an
unverified launch and its 86 sealed artifacts matched their prior hashes.

The offline replay matched all 34 expected outputs, including risk
revision 7 to 8, one INFY S03 reservation for `101.5`, zero new fills and
preservation of the reviewed proof. All 30 focused tests passed. The
104-artifact seal and stopped-cluster preflight passed. The protected
`5432` identities, three prior verification reports and 28 referenced
receipt hashes matched. There were zero database starts, JDBC connections,
credential reads, Kite calls, ticket polls or live trades.

R2 manifest SHA-256 is
`bf55c9a3b05f494809daebd68beb8fde7ef6a58397be794a2ab5f7ec48ae5ab9`.
The local verification receipt is
`target/paper-durable-reviewed-recovery-55442-20261208-r2/offline-verification.json`
with SHA-256 `cdeb850a853951c5e08a532478cc1cc84ccf25bb4b689860bfac3710113673a3`.
No new technical blocker arose in offline testing. One approved owner run
is pending to verify durable recovery, the INFY reservation and clean
shutdown. Written historical-data permission still gates genuine
qualification for the 1 January 2027 target.

#### Reviewed recovery R2 and durable INFY admission verified — 8 December 2026

The one owner launch completed in 31.8 seconds. The durable pre-admission
and exit receipts matched the approved R2 seal, recorder identity and
child cycle hash. The worker and recorder exited with code 0.

A fresh read-only JDBC transaction verified explicit recovery from risk
revision 7 to 8 and one approved INFY S03 buy reservation for one unit and
`101.5` cash. The admission bound to recovery revision 8. The recovery
epoch, nine risk history rows and both admission receipts matched. The
ledger replay verified six orders, eleven journal entries, four original
fills, zero new fills and zero open units. The sole reviewed EOD proof
and its original journal prefix were preserved. The current
reconciliation hash is
`ab4ad98e0e9b2f6744662a2eb67413d933e1c43364c62a264935984d80abdec3`.

One startup, workflow and clean shutdown verified. The postmaster exited
and `55442` had no listener or PID file. The protected `5432` identities,
104 sealed artifacts, 28 prior receipt hashes, the R1 packet and offline
R2 receipts matched. The run made zero retries, Kite calls, ticket polls
or live trades. The local verification receipt is
`target/paper-durable-reviewed-recovery-55442-20261208-r2/approved-run-verification.json`
with SHA-256 `e1e362fc681ef841d9d27147724ab58458f3b6ebd9561c6c9baa787d57fd909d`.

R2 resolved the launch blocker and completed this synthetic admission
check. The reservation remains unfilled in the stopped disposable fixture.
The next synthetic validation can verify retained recovery and reservation
readback after a restart. Written historical-data permission still gates
genuine qualification for the 1 January 2027 target.

#### Recovery readback stopped at readiness — 8 December 2026

The sealed readback reused the R2 durable verifier and the signed
PowerShell runtime at its updated package path. The offline checks passed
for the read-only startup arguments, one readback receipt and nine
invalid variants. The 135-artifact seal and stopped-cluster preflight
passed with no database or credential input.

The single local launch ended after 69.2 seconds. Both recorder receipts
matched and confirmed worker exit code 2. The fixed-button helper exited
with `TIMEOUT`, and the worker recorded `PASSWORD_READINESS_TIMEOUT`.
The password timer never started. The cycle recorded zero database
starts, JDBC attempts, SQL writes and retries. The retained cluster
stayed cleanly stopped, with the protected `5432` identities, all
135 sealed artifacts and 37 prior receipt hashes verified. There were
zero Kite calls, ticket polls or live trades.

Post-restart readback of risk revision 8, the `101.5` INFY reservation
and the reviewed EOD proof remains pending. The previously verified R2
result is preserved. The closeout receipt is
`target/paper-durable-reviewed-recovery-readback-55442-20261208/approved-run-verification.json`
with SHA-256 `90cbc850674988800a636c89428557cca75a9270ce95c7a83669794265ac82f1`.
For a separately approved attempt, the established masked console prompt
from the passing R2 run can serve as the gate before startup. Written
historical-data permission still gates genuine qualification for the
1 January 2027 target.

#### Recovery and INFY reservation verified after read-only restart — 8 December 2026

One owner launch used a single masked console prompt and completed in
19.1 seconds. The seal and read-only startup options passed preflight.
Both launch receipts matched, and the recorder and worker exited with
code 0. The prompt resolved the prior readiness blocker. Its timeout
receipts remain intact.

One fresh JDBC transaction confirmed a new postmaster, a read-only server
default and a read-only transaction. All durable fields matched R2.
Risk revision 8 and its recovery epoch persisted. The INFY S03 buy
still reserved `101.5` cash for one unit, with zero open units, four
original fills and zero new fills. The original reviewed EOD proof and
journal prefix matched, and ledger replay matched reconciliation hash
`ab4ad98e0e9b2f6744662a2eb67413d933e1c43364c62a264935984d80abdec3`.
The transaction closed without writes.

One clean shutdown verified, including postmaster exit and the absence
of the `55442` listener and PID file. Protected `5432` service and
listener identities, 136 sealed artifacts and 43 prior receipt hashes
matched. There were zero retries, Kite calls, ticket polls or live trades.
The verification receipt is
`target/paper-durable-reviewed-recovery-single-prompt-readback-55442-20261208/approved-run-verification.json`
with SHA-256 `0eed863c4a3e2c8effbba694b0ae9d49838305637341bbd73cbef6e1df7316ed`.

This completes synthetic post-restart retention verification. The
reservation is still unfilled in the stopped fixture. Written historical
data permission remains the dependency for genuine backtesting and
qualification for the 1 January 2027 target.

#### Retained INFY reservation filled and reconciled — 8 December 2026

One owner launch on the retained `55442` fixture completed in 25.6
seconds. The offline replay matched all 34 outputs and 29 focused tests
passed. Both runtime recorder receipts matched the seal, and the worker
and recorder exited with code 0 after one masked password read.

The workflow verified the exact R2 reservation and revision-8 admission
before any application write. The existing recovery gate issued a fresh
owner-run epoch at revision 9 without clearing any halt. Recovery and
the one synthetic fill committed in one account transaction. The INFY
S03 buy filled one unit at `100` with a `1` charge. Cash became `99894`,
reserved cash and reservations became zero, and one synthetic INFY unit
remained open. Realized net P&L remained `-5`.

Fresh read-only JDBC verified five total fills, one new fill, six orders,
twelve journal entries and the same reviewed EOD proof. All four signal
receipts and six risk receipts retained their identities and hashes. The
ledger replay matched reconciliation hash
`eff80f710ea58044d8632aa67f8c70ea10362766dde3768e5c2d41da906e080d`.
The stored recovery epoch applies to the completed synthetic owner run.

One startup, workflow and clean shutdown verified. The postmaster exited
and `55442` had no listener or PID file. The protected `5432` identities,
163 sealed artifacts and 52 prior receipt hashes matched. There were zero
retries, Kite calls, ticket polls or live trades. The verification receipt is
`target/paper-durable-reviewed-recovery-infy-fill-55442-20261208/approved-run-verification.json`
with SHA-256 `11b93c2b28036cffa828521f20d47f45b63595c86f939cc8b9ff956e99112b15`.

No new technical blocker arose. One open synthetic position remains in
the stopped fixture. A subsequent read-only restart can verify retention
of the fill and position. Written historical-data permission still
gates genuine qualification for the 1 January 2027 target.

#### Retained INFY fill and open unit verified after read-only restart — 8 December 2026

One owner launch used a single masked prompt and completed in 28.8 seconds.
The seal, read-only startup options and stopped-cluster gates passed.
The recorder receipts matched the seal and worker identity, and both
processes exited with code 0.

One fresh JDBC transaction verified the new postmaster, read-only server
default and read-only transaction. All 41 durable fields matched the
approved fill result. The same INFY S03 fill at `100` with a `1` charge
persisted, with one open unit, zero reservations, cash `99894`, five total
fills and twelve journal entries. Risk revision 9 and the original
reviewed EOD proof remained intact. The ten stored signal and risk
receipts passed identity and digest checks. Ledger replay matched
`eff80f710ea58044d8632aa67f8c70ea10362766dde3768e5c2d41da906e080d`.
The transaction closed without writes.

One clean shutdown verified, including postmaster exit and the absence
of the `55442` listener and PID file. Protected `5432` identities,
184 sealed artifacts and 61 prior receipt hashes matched. There were
zero retries, Kite calls, ticket polls or live trades. The verification
receipt is
`target/paper-durable-reviewed-recovery-infy-fill-readback-55442-20261208/approved-run-verification.json`
with SHA-256 `ee058a7a179ee3659c7bb0f4c27cb4bd181fc9c073a7fb71841b3e5102d51d5c`.

No new technical blocker arose. The next synthetic validation is a
reducing-only exit and EOD reconciliation for the retained open unit.
Written historical-data permission still gates genuine qualification
for the 1 January 2027 target.

#### Retained INFY reducing-only exit and EOD close verified — 8 December 2026

The offline replay matched all 40 outputs, and 28 focused tests passed.
One owner launch on `55442` completed in 22.9 seconds using one masked
prompt. The recorder and worker exited with code 0, and both launch
receipts matched the seal and child cycle.

The workflow bound the original INFY S03 entry to a fresh recovery at
risk revision 10 with entries disabled and reductions allowed. One
synthetic EOD sell filled the held unit at `100` with a `1` charge.
Recovery, reduction, fill and close proof committed together. A fresh
read-only JDBC transaction verified six durable fills, seven orders,
fourteen journal entries and two EOD proofs. The account was flat with
zero reservations, cash `99993` and realized net P&L `-7`. The close
halted further admission at risk revision 11. The original reviewed
proof and ten prior signal and risk receipts remained intact. The new
EOD proof matched the ledger reconciliation hash
`43b7a8eabc5136250ebd3a041e93b045c8122974f8e317ee86411523187fe2f2`.

One startup, workflow and clean shutdown verified. The postmaster exited
and `55442` had no listener or PID file. The protected `5432` identities,
212 sealed artifacts and 70 prior receipt hashes matched. There were
zero retries, Kite calls, ticket polls or live trades. The verification
receipt is
`target/paper-durable-reviewed-recovery-infy-exit-55442-20261208/approved-run-verification.json`
with SHA-256 `7b83739b5442384d3c2597f8e913d76b9667152730c8aac7f0ed7078f5ab772f`.

No new technical blocker arose. The retained synthetic position is closed.
The next synthetic check is retention of the exit and both EOD proofs
after a read-only restart. Written historical-data permission still
gates genuine qualification for the 1 January 2027 target.

#### INFY exit and both EOD proofs verified after read-only restart — 8 December 2026

The sealed readback passed offline checks and the stopped-cluster gate.
One owner launch used one masked prompt and completed in 24.7 seconds.
Both recorder receipts matched, and the recorder and worker exited with
code 0.

One JDBC transaction verified a fresh postmaster, read-only server default
and read-only transaction. The durable INFY reducing sell for one unit
at `100` with a `1` charge matched the approved exit receipt. All 43
durable fields matched, including six fills, fourteen journal entries,
zero open units, zero reservations, cash `99993` and risk revision 11.
Both EOD proofs matched their stored dates and hashes. Ledger replay
matched the later proof and reconciliation hash
`43b7a8eabc5136250ebd3a041e93b045c8122974f8e317ee86411523187fe2f2`.
The four signal and seven risk receipts passed identity and digest checks.

One clean shutdown verified, including postmaster exit and the absence
of the `55442` listener and PID file. The protected `5432` identities,
233 sealed artifacts and 79 prior receipt hashes matched. There were
zero SQL writes, retries, Kite calls, ticket polls or live trades. The
local verification receipt is
`target/paper-durable-reviewed-recovery-infy-exit-readback-55442-20261208/approved-run-verification.json`
with SHA-256 `d8900cf6dce04b0c9cf1ee2d16371590748db407d17eb5fbfcfeeff00def28c4`.

No new technical blocker arose. This completes the retained synthetic
INFY chain from recovery and admission through entry, exit, EOD close
and post-restart verification. Written historical-data permission still
gates the next genuine backtest and qualification for the 1 January
2027 target.

#### Verified INFY exit and EOD close replayed offline — 8 December 2026

The in-memory fixture reconstructed the verified exit and matched its
stored workflow result before replay. A fresh coordinator replayed the
same reducing admission, fill and 30 November EOD close through the
existing services. The calls returned the original results without
recovering the coordinator or committing a new operation. Reusing the
same fill key with a changed charge was rejected as an idempotency
conflict.

There were zero duplicate fills, journal entries or EOD proofs. The
ledger still held six fills, fourteen journal entries and two proofs.
Risk revision 11, both proof hashes, all signal and risk receipts, and
the journal and reconciliation hashes matched the verified baseline.

`55442` remained cleanly stopped and its control-file hash matched before
and after the replay. Protected `5432` service and listener identities,
233 sealed artifacts, ten earlier verification reports and their 88
receipt hashes matched. There were zero database starts, JDBC attempts,
SQL writes, Kite calls, ticket polls or live trades. The local evidence is
`target/paper-durable-reviewed-recovery-infy-exit-idempotency-offline-20261208/offline-verification.json`
with SHA-256 `576b4674a4df3f42b3de81029d2177f2d02e5b78b097ad70682568a056d897e4`.

No workflow blocker arose. Same-key exit and EOD replay now have exact
synthetic evidence. Written historical-data permission remains the gate
for the next genuine backtest and qualification for the 1 January 2027
target.

#### INFY exit and EOD close replayed on PostgreSQL — 8 December 2026

The exact saved INFY reduction admission, fill and EOD close were replayed
once on disposable PostgreSQL `55442` after the offline rehearsal passed.
The replay used the normal account row lock and rejected any ledger
mutation. It returned the original admission, fill and close proof with
zero new fills, journal entries or EOD proofs.

Fresh read-only checks before and after matched all 43 durable fields and
all eleven signal and risk receipt digests. The ledger retained six fills,
fourteen journal entries and two EOD proofs, with zero open units or
reservations and risk revision 11. Both proof hashes matched and the
later proof still matched reconciliation at
`43b7a8eabc5136250ebd3a041e93b045c8122974f8e317ee86411523187fe2f2`.

The single cycle completed in 18 seconds with clean shutdown and no
remaining `55442` listener or PID file. The launch and exit receipts,
protected `5432` process and listeners, 234 sealed artifacts and 88 prior
receipt hashes all matched. There were zero retries, Kite calls, ticket
polls or live trades. The local verification receipt is
`target/paper-durable-reviewed-recovery-infy-exit-replay-55442-20261208/approved-run-verification.json`
with SHA-256 `bee0e34c33dbe3354340f0ef40fb97ff9def8ff883df7d97a3b32bd6271a6058`.

No runtime blocker arose. This closes the retained synthetic INFY replay
check. The next genuine backtest remains gated on written historical-data
permission for its scope, which still affects the 1 January 2027 target.

#### INFY replay state verified after read-only restart — 8 December 2026

One restart of disposable PostgreSQL `55442` completed in 18 seconds
using a single masked prompt. A fresh postmaster and one JDBC session
verified both the server's read-only default and the read-only transaction.

The ledger matched all 43 durable fields from the approved INFY replay,
including six fills, fourteen journal entries, two EOD proofs, zero open
units or reservations, and risk revision 11. Both proof hashes and all
eleven signal and risk receipt digests matched. Ledger replay reconciled
to the later proof at
`43b7a8eabc5136250ebd3a041e93b045c8122974f8e317ee86411523187fe2f2`.

Clean shutdown was verified by postmaster exit and the absence of the
`55442` listener and PID file. The protected `5432` service and listeners,
255 sealed artifacts and 97 prior receipt hashes matched. The cycle recorded
zero SQL writes, retries, Kite calls, ticket polls or live trades. The local
verification receipt is
`target/paper-durable-reviewed-recovery-infy-exit-replay-readback-55442-20261208/approved-run-verification.json`
with SHA-256 `508979d22d27f0d9fa720553b7f25f948317207af254d4548146e2cc5ea737a8`.

No runtime blocker arose. This verifies durable state after the synthetic
replay and restart. The next genuine backtest and qualification still
depend on written historical-data permission for the applicable scope,
which remains a dependency for the 1 January 2027 target.

#### Second INFY EOD rollover blocked by the pinned calendar — 8 December 2026

The retained 30 November close proof and risk revision 11 bind a calendar
with trading sessions on 27 and 30 November and non-trading days on 28 and
29 November. The calendar has no 1 December entry. Appending that date
changes the fingerprint and the existing rollover service rejects it
before it updates the risk control or ledger.

The blocker was confirmed within 15 minutes. All eight offline
`PaperSessionLifecycleTest` cases passed. The calendar-extension regression
confirmed that the provenance rejection preserves the proof and ledger
and leaves recovery closed. The existing post-replay readback shows the
retained ledger at six fills, fourteen journal entries and two EOD proofs,
with the emergency stop and risk halt at revision 11.

Host metadata confirmed `55442` remained cleanly stopped with no listener
or postmaster PID file. The protected `5432` service and listeners,
255 sealed artifacts and 106 prior receipt hashes matched. No database
startup, SQL, retries, Kite calls, ticket polling or live trading occurred.
The second close proof and reconciliation remain
`43b7a8eabc5136250ebd3a041e93b045c8122974f8e317ee86411523187fe2f2`.

A separate three-session synthetic fixture can verify a third-session
rollover with all dates pinned before generating its own close proofs.
It needs owner approval because it uses different proof provenance.
Written historical-data permission remains the dependency for genuine
backtesting and qualification for the 1 January 2027 target.

#### Third-session INFY rollover verified on a fresh fixture — 8 December 2026

The fresh `paper_infy_three_session_20261208` fixture pinned the 27 and
30 November and 1 December trading sessions and the 28–29 November
non-trading days before generating its EOD proofs. Two INFY S03 round
trips produced a reviewed first close and a clean second close.
The existing lifecycle rolled from the second proof into 1 December at
03:50 UTC and advanced the risk revision from 6 to 7.

A third-session INFY entry returned `RECOVERY_REQUIRED`. The denial probe
was rolled back after verification. Fresh read-only JDBC checks confirmed
the emergency stop and risk halt, disabled entry and reduction authority,
and an empty recovery epoch. Both EOD proofs, four fills and eight ledger
journal entries persisted. The account was flat with zero reservations,
cash `99996` and realized net P&L `-4`. The second proof matched
reconciliation at
`de5a575d9c85053aadecbfc3f5f8a980169bafa76068e07b71ed60392963ff5c`.

The 23.6-second cycle matched the offline rehearsal and completed one
startup, workflow and clean shutdown. The protected `5432` identities and
106 prior receipt hashes matched. All 255 artifacts from the preceding
seal and 242 artifacts from the new seal verified. There were zero retries,
Kite calls, ticket polls or live trades. The local verification receipt is
`target/paper-durable-infy-three-session-rollover-55442-20261208/approved-run-verification.json`
with SHA-256 `db4a02d9fffcf7d9f1c7346767fe220d3f93adf299dab7c0ccb3841c824044af`.

No runtime blocker arose. The next synthetic check is a read-only restart
of the third-session gate. Written historical-data permission remains
the dependency for genuine backtesting and qualification for 1 January 2027.

#### Third-session recovery gate verified after read-only restart — 8 December 2026

One read-only restart of disposable PostgreSQL `55442` completed in 26.3
seconds using one masked prompt. One JDBC transaction verified a fresh
postmaster and read-only settings at both the server and transaction levels.

The durable ledger matched the approved rollover, including four fills,
eight journal entries and both EOD proofs. The second proof matched ledger
reconciliation at
`de5a575d9c85053aadecbfc3f5f8a980169bafa76068e07b71ed60392963ff5c`.
On the third session, risk revision 7 retained the emergency stop, risk
halt, disabled entry and reduction authority, and empty recovery epoch.
The readback confirmed the fail-closed state and the absence of third-session
admission receipts or a close proof. The account remained flat with zero
reservations.

Clean shutdown was verified by postmaster exit and the absence of the
`55442` listener and PID file. The protected `5432` service and listeners,
all 115 prior receipt hashes, and both the preceding and restart seals
matched. There were zero SQL writes, retries, Kite calls, ticket polls or
live trades. The local verification receipt is
`target/paper-durable-infy-three-session-rollover-readback-55442-20261208/approved-run-verification.json`
with SHA-256 `62e37c46defb69c4fa59d06f475d1e7b7f13afd664ced39a355ea93de57a7b80`.

No runtime blocker arose. Explicit paper recovery is the next synthetic
step for this fixture. Written historical-data permission remains the
dependency for genuine backtesting and qualification for 1 January 2027.

#### Third-session INFY recovery and admission verified — 8 December 2026

One explicit synthetic paper recovery on the retained `55442` fixture
advanced risk revision 7 to 8. The existing risk workflow admitted the
same INFY S03 buy candidate that the third-session gate had denied. The
recovery and paper admission committed together in one account transaction.

A fresh read-only JDBC check verified one reservation of `101.50`, five
orders, nine journal entries and zero open units. The four existing fills,
both earlier EOD proofs and all six prior signal and risk receipt digests
matched. The workflow added no fill. Cash stayed `99996` and realized net
P&L stayed `-4`. Ledger reconciliation matched the offline rehearsal at
`3349547820ebd022f9724a31ac925339a2646c4534a5b111ff431e4f0df5d9f7`.

The 17.4-second cycle completed one startup, workflow and clean shutdown.
The protected `5432` service and listeners, 124 prior receipt hashes,
254 predecessor artifacts and 193 current sealed artifacts matched.
There were zero retries, Kite calls, ticket polls or live trades.
The local verification receipt is
`target/paper-durable-infy-third-session-recovery-55442-20261208/approved-run-verification.json`
with SHA-256 `899072871a81cbd51af097fcc95b2f1b6108e2ccbc174526a95ed478c7ffa168`.

No runtime blocker arose. The next synthetic check is retaining revision
8 and the reservation through a read-only restart. Written historical-data
permission remains the dependency for genuine backtesting and qualification
for 1 January 2027.

#### Third-session INFY recovery and reservation verified after restart — 9 December 2026

One read-only restart of disposable PostgreSQL `55442` completed in 55.3
seconds using one masked prompt. One JDBC transaction verified a fresh
postmaster and read-only settings at the server and transaction levels.

Readback matched all 38 durable fields from the approved recovery.
Risk and paper admission remained at revision 8. The same INFY S03 buy
retained its `101.50` reservation. Four fills, nine journal entries, both
earlier EOD proofs and zero open units were confirmed. All three signal
and five risk receipts passed identity and digest validation. Replaying
the ledger with the reservation matched reconciliation at
`3349547820ebd022f9724a31ac925339a2646c4534a5b111ff431e4f0df5d9f7`.

Clean shutdown was verified by postmaster exit and the absence of the
`55442` listener and PID file. The protected `5432` service and listeners,
133 prior receipt hashes, 193 predecessor artifacts and 214 restart
artifacts matched. There were zero SQL writes, retries, Kite calls, ticket
polls or live trades. The local verification receipt is
`target/paper-durable-infy-third-session-recovery-readback-55442-20261209/approved-run-verification.json`
with SHA-256 `c3238923afbf1b375756bbfc9206bb24cdd2241b2475912ad3446369b2065610`.

No runtime blocker arose. The next synthetic step is to verify a paper fill
against the retained reservation. Written historical-data permission
remains the dependency for genuine backtesting and qualification for
1 January 2027.

#### Third-session INFY fill committed with readback pending — 9 December 2026

The single synthetic fill attempt on `55442` passed the revision 8
baseline and completed the fill transaction against the retained INFY
reservation. The PostgreSQL repository commits before returning. The
recorded `DURABLE_READBACK` checkpoint is reached only after that return
and the workflow's fill assertions pass. The in-memory rehearsal also
confirmed revision 9 with new entries disabled, a one-unit fill at `100`
with a `1` charge, zero reservations and both earlier EOD proofs.

The separate readback failed with `N40_READONLY_STORAGE_REJECTED`.
Source and compiled bytecode checks identified the cause within 15
minutes. The fill verifier requested an EOD proof by session day, but its
read-only adapter queried both proofs by account and required a single
row. A fresh durable check of the fill, open unit and reconciliation
remains pending. Use the earlier verified date-filtered proof query if
a separate read-only check is authorized.

The only cycle recorded one startup, one workflow and one clean shutdown.
Protected `5432` identities and 142 prior receipt hashes matched, along
with 214 predecessor artifacts and 240 artifacts from the fill seal.
No retries, Kite calls, ticket polls or live trades occurred. The local
verification receipt records the incomplete result at
`target/paper-durable-infy-third-session-fill-55442-20261209/approved-run-verification.json`
with SHA-256 `2b67c34e918802653f90d9af536a82759b65b95e270fe843bc22200c038fcb91`.

This verifier defect leaves synthetic fill durability unconfirmed.
Written historical-data permission remains the dependency for genuine
backtesting and qualification for 1 January 2027.

#### Third-session INFY fill verified after date-filtered restart — 9 December 2026

The readback verifier now selects each EOD proof by account and session
date. An offline test covered both populated dates, the absent third
session, and rejection of duplicate and wrong-date rows. The sealed
restart passed preflight and used exactly one masked prompt.

One read-only JDBC transaction verified the committed INFY S03 fill of
one unit at `100` with a `1` charge, one open INFY unit, zero reservations,
five total fills and ten journal entries. Risk revision 9 retained disabled
entries and enabled reductions. Both earlier EOD proofs matched their
dated journal prefixes. The current ledger, including the open unit,
reconciled at
`b9c662a1934d8ef24b6bd36b7fd9c652730681c6fd9aede99496f309d7c090fd`.
All three signal and five risk receipt identities and digests validated.

The 27.5-second cycle completed one startup and one clean shutdown.
Protected `5432` identities, 151 prior receipt hashes, 240 predecessor
artifacts and 242 restart artifacts matched. No fill was replayed and there
were zero SQL writes, retries, Kite calls, ticket polls or live trades.
The local verification receipt is
`target/paper-durable-infy-third-session-fill-readback-55442-20261209/approved-run-verification.json`
with SHA-256 `5ae0c27bc856048f21730a509b76b3feb7b86b01e58af34fbc043cdd79ad7f58`.

The date-filtered verifier resolved the prior readback blocker. The next
synthetic step is a reducing-only exit of the held unit. Written
historical-data permission remains the dependency for genuine backtesting
and qualification for 1 January 2027.

#### Third-session reducing-only INFY exit prepared — 9 December 2026

The reducing-only exit compiled and passed a full in-memory rehearsal.
A synthetic one-unit INFY S03 sell at `100` with a `1` charge left zero
open units and reservations. The rehearsal produced six fills and twelve
journal entries with both earlier dated EOD proofs intact. Recovery
advanced from risk revision 9 to 10 with new entries disabled and
reductions enabled. Simulated ledger reconciliation matched
`e7efee64a9c52c8f78176572d23f1e755c6f1cbe34ebffbe141a72a2d4b48243`.

The single-run packet passed seal and stopped-cluster preflight. It uses
the already-verified date-filtered proof lookup. The disposable `55442`
cluster was cleanly stopped, and protected `5432` service and listener
identities matched. The launch receipt was absent at this checkpoint.
Preflight made no database connection, retries, Kite calls, ticket polls
or live trades.

The next action is the one local launch with a masked administrator
prompt, followed by fresh durable verification and clean shutdown.
The packet is
`target/paper-durable-infy-third-session-exit-55442-20261209`
with manifest SHA-256 `43f6d52c77f122c80e11d005168ef898236563c3fa127b77fd06166d35a2675e`.
The offline checks encountered no unresolved technical blocker.
Written historical-data permission remains the dependency for genuine
backtesting and qualification for 1 January 2027.

#### Third-session INFY exit launch reported with no recorder receipt — 9 December 2026

The owner reported launching the sealed reducing-only exit once. The
packet had no pre-admission, workflow or exit receipt, and Windows
metadata showed no active recorder or runner for that packet. Host
metadata showed the disposable `55442` cluster cleanly stopped with no
listener or postmaster PID file. This establishes current stopped
state. The reported execution and its shutdown remain unverified.

The protected `5432` service and listeners matched. All 160 prior receipt
hashes, 242 predecessor artifacts and 243 exit seal artifacts matched.
The last verified durable result still shows one open INFY unit in
the dated fill readback. The synthetic exit rehearsal remains verified
offline. Durable reducing-only fill, flatness and reconciliation remain
pending.

The owner saw an idle PowerShell prompt without a fixed marker. The
cluster's latest checkpoint occurred at 07:52:15 IST, during the previous
verified fill readback and before the exit packet was sealed. The exit
recorder writes pre-admission before its host and seal checks and before
launching the runner. Empty receipt directories and the checkpoint
provide no evidence that the reported invocation reached pre-admission.
The original console returned `INFY_EXIT_HISTORY: NO_MATCH` with
`Found=false` and no invocation duration. This history contains no exact
launch command for the sealed exit. The result does not establish what
happened outside that session. The exit stays unverified, and the last
verified ledger still has one open INFY unit. Both receipt directories
remained empty and all 243 seal artifacts matched.

Static review also found a separate completion-check defect. The sealed
recorder expects four durable fills, while the exit runner verifies six.
That mismatch is downstream of pre-admission. Preserve the original
seal as evidence. The next safe step is offline preparation of a
corrected seal, with a recorder test that accepts six durable fills and
rejects a mismatched count. Before any future exit write, verify the
position in a separately authorized read-only check.

The follow-up took under 15 minutes. It opened no database connection
and made no startup, retry, Kite call, ticket poll or live trade.
Written historical-data permission still governs genuine qualification
for the 1 January 2027 target.

#### Corrected third-session INFY exit packet verified offline — 9 December 2026

A fresh packet corrects the recorder's child-cycle acceptance to expect
six durable fills. The offline harness exercised the actual recorder
acceptance function and verified its runtime call site. It accepted six
fills with two prior EOD proofs and a clean shutdown receipt. It rejected
four, five, seven, a missing count, and a text-valued count, as well as
eight cases that violated existing exit or preservation checks.
The recorder test receipt is
`target/paper-durable-infy-third-session-exit-r2-55442-20261209/recorder-offline-test-result.json`
with SHA-256 `2c9d94f3cc0ff5dd251ebc19acdac61f60cb2eaa8e20d23e3a22da120fe7ef20`.

The rebuilt in-memory exit matched all 49 fields of the original
rehearsal. It ended at risk revision 10 with six fills, zero open units,
zero reservations and both prior EOD proofs intact. Seal and stopped
cluster preflight passed with zero startup attempts, JDBC connections
or password reads. The protected `5432` identities matched. The `55442`
control file hash was unchanged, and both packet receipt directories
were empty. All 160 prior receipt hashes and all 243 original packet
artifacts matched. The new packet seals 247 artifacts at
`d401180adc20e8908b87ab2d27010c830cf14bdda564f5ac7c5f8df35f93203b`.

The recorder validation defect is resolved offline. The reported old
exit remains unverified. The new packet is held for approval before
startup. A separately authorized read-only position check is the next
database action before any exit write. Historical-data permission
remains the dependency for genuine qualification for 1 January 2027.

#### Pre-exit INFY position check sealed and awaiting local launch — 9 December 2026

The read-only position verifier compiled and passed seal and stopped
cluster preflight. It binds the latest dated fill readback and its
postmaster identity, then requires a newer postmaster and exact parity
with all 42 durable fields. The prior verified baseline is one open
INFY unit, zero reservations, five fills, ten journal entries and risk
revision 9. Offline receipt tests accepted that baseline and rejected
16 altered results.

No launch receipt was recorded while waiting for the local masked
administrator prompt. The protected `5432` identities matched and the
original and corrected exit packets remained unused with all sealed
artifacts intact. Preflight made no database start, JDBC connection,
SQL write, retry, Kite call, ticket poll or live trade.

The single read-only restart remains pending the local launch. Its
238-artifact seal is
`8cef5c7108759a1d4886b4dfd61a880655e85dd8ffbf47998a45f75266dfb563`
in `target/paper-durable-infy-third-session-pre-exit-readback-55442-20261209`.
No unresolved technical blocker arose in preflight. The exit is held
while fresh position and shutdown verification remain pending. Written
historical-data permission still governs genuine qualification for
1 January 2027.

#### Pre-exit read-only restart reported without receipts — 9 December 2026

The owner reported one local launch of the read-only position check.
There was no pre-admission, workflow or exit receipt, and Windows
metadata showed no active recorder or runner for the packet. The
disposable `55442` cluster was cleanly stopped with no listener or PID
file. Its latest checkpoint was still 07:52:15 IST from the prior dated
fill readback. This verifies the current stopped state. The reported
restart, fresh position readback and its shutdown remain unverified.

The protected `5432` service and listeners matched. All 160 prior receipt
hashes and all 238 read-only packet artifacts matched. Both exit packets
remained unused, and all 243 original and 247 corrected exit artifacts
matched. The last verified ledger shows one open INFY unit. The exit
remains on hold.

The original PowerShell console was idle with no fixed result. The
sealed recorder writes pre-admission before host checks, seal checks or
starting the read-only runner. The absence of all receipts gives no
evidence the launch reached pre-admission. The recorder's completion
checks agree with the read-only runner's requirements.

The original console returned `INFY_PRE_EXIT_READBACK_HISTORY: NO_MATCH`
with `Found=false` and no duration. That session contains no exact match
for the sealed command. This does not establish what happened outside
that session. Both receipt directories remained empty and all 238
sealed artifacts matched. The restart remains unverified. The last verified
ledger shows one open INFY unit, and both exit packets remain unused.

The next safe step is an offline owner-console handoff check using the
same PowerShell executable and a separate test script that writes one
receipt to a fresh evidence directory and exits. It needs no password
and does not invoke the database runner. A successful handoff would
verify the launch path before a separately authorized position check.

The follow-up took under 15 minutes. It made no database connection,
startup, retry, Kite call, ticket poll or live trade. Historical-data
permission remains the dependency for genuine qualification for
1 January 2027.

#### Offline PowerShell handoff unverified (9 December 2026)

The password-free probe used the same pinned PowerShell executable as the
sealed 55442 packets. Static parsing and the command allowlist passed.
The owner reported `INFY_PRE_EXIT_HANDOFF_PASS` for the one-shot command.
The script prints that marker after closing its write-once receipt.
The expected `target/infy-pre-exit-powershell-handoff-20261209/handoff-receipt.json`
was absent in both Windows filesystem checks. The owner then returned
`INFY_HANDOFF_RECEIPT_ABSENT` from the read-only check in the original
console. The reported marker and missing receipt are recorded. The cause
of the discrepancy is unknown and the handoff remains unverified.

Read-only Windows metadata confirmed 55442 remained stopped with its control
file unchanged. The 5432 PostgreSQL process, service and listeners matched
the baseline. All 160 prior receipt hashes, 242 prior fill-readback artifact
hashes and 238 pre-exit packet artifact hashes matched. Both sealed exit
packets remained unused. This follow-up made no database connection,
startup, exit, retry, Kite call, ticket poll or live trade.

The receipt follow-up took under 15 minutes. Close this launch investigation
and keep the INFY exit on hold. The last verified fixture ledger shows one
open INFY unit at risk revision 9. Continue independent offline work. When
55442 work resumes under separate authorization, start with a read-only
position check whose durable receipt can be verified before any exit.
Historical-data permission remains the external dependency for genuine
qualification for 1 January 2027.

A later paste of the offline probe command returned
`CommandNotFoundException` before launching the script. The pinned
`v26-1207-868-0` executable path is absent after the runtime update. The
offline probe remains unverified and the obsolete command is retired.
The rebound read-only check below already completed with a verified receipt.
A read-only file and hash check confirmed the retired path and the retained
owner receipt in under 15 minutes.

#### Pre-exit read-only position check verified (9 December 2026)

The installed signed PowerShell executable moved to a new runtime path.
Its SHA-256 matched the executable pinned by the original verifier. A
fresh seal bound the same verifier to the installed path and kept the
original packet and both exit packets intact. The path blocker and
offline preflight took under 15 minutes. The new 238-artifact seal is
`B87E9D777F70EFCD1ECD3CC65E547D15297D97F601E76AE2BF0E08819E545650` in
`target/paper-durable-infy-third-session-pre-exit-bind-55442-20261209/`.

One startup, read-only JDBC transaction and clean shutdown completed on
55442 with zero retries. The readback confirmed **one open INFY unit
at risk revision 9**, zero reservations, five fills, ten journal entries
and both date-filtered EOD proofs. The journal and reconciliation hashes
matched the previous verified fill readback. One JDBC connection opened
and closed. The read-back transaction rolled back with zero SQL writes.

The durable `target/paper-durable-infy-third-session-pre-exit-bind-55442-20261209/run-01/workflow-result.json`
has SHA-256 `2977742B6FB874DDCACF7CD4D074530DBD34755703E2615E1A01C2C47B91932F`.
The recorder pre-admission, workflow and cycle receipts were verified
against the manifest, recorder identity and one child launch. The owner's
reported SHA-256 matched `target/paper-durable-infy-third-session-pre-exit-bind-55442-20261209/recorder-01/owner-exit-01.json`
at `A52415138B2D9E680AE13B5033607D7217BA20D80D90851188B53313EB03E1F6`.

The cluster control file reported a clean shutdown at 22:12:07 IST.
There was no 55442 listener or PID file. The 5432 process, service and
listener identities matched the baseline. All 160 prior receipt hashes and
all reachable sealed artifacts matched. Four historical manifest entries
point to the retired PowerShell path and their pins match the installed
binary. Both exit packets remained unused. There were no Kite calls,
ticket polls or live trades.

The synthetic pre-exit check is complete. The reducing-only exit remains
pending separate authorization. Genuine qualification for 1 January 2027
remains gated by written historical-data permission.

#### Third-session INFY exit rebound and verified offline (9 December 2026)

Rebound the tested reducing-only exit packet to the current signed
PowerShell installation. The executable SHA-256 matches the original
pin. The new 256-artifact seal also binds all nine artifacts from the
verified pre-exit readback. All 42 durable readback fields matched the
dated fill baseline, including one open INFY unit at risk revision 9.
The original and corrected exit packets remain intact.

The rebuilt in-memory rehearsal matched all 49 prior result fields.
It modeled one reducing-only INFY fill and reconciled a flat ledger
with six fills, zero reservations, risk revision 10 and two preserved
EOD proofs. The actual recorder guard accepted six fills and rejected
five invalid count cases and eight lifecycle violations. Its offline
receipt is `target/paper-durable-infy-third-session-exit-r2-bind-55442-20261209/recorder-offline-test-result.json`
with SHA-256 `396A3510C54771A44827C86457F6CD63CFA52B0C8E4CE87062E11C0A60F7A0A1`.

The seal-only and stopped-cluster preflight passed with zero startup
attempts, password reads, JDBC connections and broker requests. The
55442 control-file hash still matches the verified pre-exit shutdown.
The 5432 service and listener identities matched. All three exit packets
have empty runtime receipt directories. There were no database writes,
Kite calls, ticket polls or live trades.

The verified seal is `FCE7AEA44607868F74325CEEFB50862190A1CCF7DFAA5D8F0DC0E299AC93A500` in
`target/paper-durable-infy-third-session-exit-r2-bind-55442-20261209/`. Offline rebind and verification took under 15 minutes.
A durable exit remains pending separate startup and write authorization.
The Zerodha clarifications on tickets `599364` and `600882` still gate
genuine historical qualification for 1 January 2027.

#### Third-session reducing-only INFY exit verified on 55442 (9 December 2026)

The owner ran the sealed packet once with one masked prompt. The
pre-admission, owner and child receipts bind the same launch and manifest.
The owner's reported receipt hash matched the saved owner receipt, and
the recorder and worker returned exit code 0.

The synthetic workflow sold one INFY unit at 100 with a charge of 1.
Risk advanced from revision 9 to 10 with entries disabled and reductions
allowed. A fresh read-only JDBC connection verified the reducing-only
fill, six total fills, twelve journal entries, zero open units and zero
reservations. The ledger replay matched reconciliation hash
`e7efee64a9c52c8f78176572d23f1e755c6f1cbe34ebffbe141a72a2d4b48243`.
Both prior EOD proofs were preserved. The third-session close proof
remains pending as a separate step.

One startup, workflow and clean shutdown completed in 52.5 seconds.
All three JDBC connections closed. Independent Windows metadata verified
55442 stopped at 22:40:03 IST with no listener or postmaster PID file.
The 5432 service and listeners matched the baseline. All 256 current
seal artifacts, 160 earlier receipt hashes and nine pre-exit artifacts
matched. Both older exit packets remained unused. There were zero retries,
Kite calls, ticket polls or live trades.

The durable workflow receipt is
`target/paper-durable-infy-third-session-exit-r2-bind-55442-20261209/run-01/workflow-result.json`
with SHA-256 `A26C61C93BC5E29B409F9AFBA5F144A018A964CC4463AD222A58849556F4EC70`.
The owner receipt is `target/paper-durable-infy-third-session-exit-r2-bind-55442-20261209/recorder-01/owner-exit-01.json`
with SHA-256 `114A3D40882CFF6D9E279006B2B16CD37472F9AF560B8E86FB295559BB3CAC1C`.

No execution blocker arose. The next synthetic check is read-only
verification of the flat ledger after restart, under its own startup
scope. Genuine historical qualification for 1 January 2027 remains
gated by the clarifications to tickets `599364` and `600882`.

#### Third-session INFY exit verified after read-only restart (9 December 2026)

The verifier reused the existing date-filtered Java readback and the
PowerShell recorder. The 254-artifact seal bound the completed writer
and its saved evidence. The Java build and offline verifier passed.
The runner accepted the 50-field baseline and rejected 17 altered
results before any database startup.

One owner launch completed with one masked prompt. One read-only JDBC
transaction on a fresh 55442 postmaster confirmed the reducing-only INFY
fill, six total fills, twelve journal entries, risk revision 10, zero
open units and zero reservations. All 50 durable fields matched the
writer receipt. Both earlier EOD proofs matched by date, and there was
no third-session EOD proof. The journal and reconciliation hashes matched
the written exit. The connection rolled back and closed with zero SQL
writes.

One startup, workflow and clean shutdown completed in 26.6 seconds.
Independent Windows metadata confirmed the postmaster stopped at
22:51:39 IST with no listener or PID file. The 5432 service and listeners
matched the baseline. All 254 read-only seal artifacts, 256 writer seal
artifacts, ten writer evidence pins and 160 historical receipt hashes
matched. Both older exit packets remained unused. There were zero
retries, Kite calls, ticket polls or live trades.

The readback seal is `172C0493A5FCB249328CE2CD3E4F684578E345E670D2CA3B8342335BFFFCAF72`.
The workflow receipt is `target/paper-durable-infy-third-session-exit-readback-55442-20261209/run-01/workflow-result.json`
with SHA-256 `8F474C5EF05F2F2C4B018A1861629EF5F94F98E688E54634F83B0264EDB40D1D`.
The owner console reported the same SHA-256 as the saved owner receipt,
`0C55C07E441AB4A6F4D914F50CE632FBE5D19D10739131BB79F3BCB94D1B966B`.

Preparation and readback took under 15 minutes with no unresolved
technical blocker. The next synthetic step is to verify the
third-session close on the flat ledger within its own authorized write
scope. The Zerodha clarifications on tickets `599364` and `600882`
still gate genuine qualification for 1 January 2027.

#### Third-session synthetic INFY EOD close verified on 55442 (9 December 2026)

The sealed workflow reused the existing paper-session close and the
verified flat ledger at risk revision 10. The in-memory rehearsal
produced the third proof with zero new fills. The recorder accepted
six fills and three proofs, and rejected 19 altered completion results
before database startup.

One owner launch applied the synthetic close for 1 December 2026 at
10:00:00 UTC. A fresh read-only JDBC transaction verified all three
date-filtered EOD proofs, including the two unchanged prior proofs.
The new proof matches reconciliation hash
`e7efee64a9c52c8f78176572d23f1e755c6f1cbe34ebffbe141a72a2d4b48243`.
All six fills, twelve journal entries and nine signal/risk receipt
digests were unchanged. The ledger remained flat with zero reservations.
Risk revision 11 set the halt and disabled entries and reductions.

The owner, cycle and workflow receipts bind one attempt, with one
startup, one workflow and one clean shutdown in 32.8 seconds. All
JDBC connections closed. Independent Windows metadata confirmed 55442
stopped at 23:02:11 IST with no listener or PID file. The 5432 service
and listeners matched the baseline. All 256 sealed artifacts, nineteen
writer/readback evidence pins and 160 older receipt hashes matched.
There were zero retries, Kite calls, ticket polls and live trades.

The seal is `A5F5B3566FF1381E6372744178B8901510FD4F504B62F14CC02AD7B63A83B7D4`.
The durable workflow receipt is `target/paper-durable-infy-third-session-eod-55442-20261209/run-01/workflow-result.json`
with SHA-256 `7F08A6BEBD3AD1DF8C852C522B26A4C84EDA99E5A23B7DF42CBFE668E5D8F3DD`.
The saved owner receipt SHA-256 is
`F9FD7E04FECEE7FEE586156E6285DCE5686D545A0015FF0ADD7B3D31212760F3`.

Preparation and execution took under 15 minutes with no unresolved
technical blocker. The next synthetic step is one read-only restart
to confirm all three proofs and the unchanged journal after shutdown.
Zerodha's two outstanding clarifications still gate genuine historical
qualification for 1 January 2027.

#### Third-session EOD read-only restart failed verification (9 December 2026)

The 254-artifact verifier reused the completed EOD writer's date-filtered
readback. Java, the seal and stopped-cluster preflight passed without a
database connection. The offline runner accepted the 41-field durable
baseline and rejected 19 altered receipts. The offline checks omitted
the Java map comparison after a JSON round trip.

The owner launched the sealed verifier once. The owner console reported
exit code 2, and its receipt hash matched the saved owner receipt
`90DEE2B89A156F5E6C7E682F80FD7A1203DD005E7988DD218D439D5C14CA308E`.
The receipt binds the child cycle
`1959DE9A933AB3FE9ABB40C8B38C34731AD4965F231985B888C4E5C93A1A933E` and the workflow result
`A4C9E483672F13E6C59DCF8328377E5CC660FD78AE8573851F43065880ECAC75` in
`target/paper-durable-infy-third-session-eod-readback-55442-20261209/`. The seal remained
`13BE9C78E811D6C78F2E8CBE0C8BBB3268CD717C0080BB7BB90183B604F5E2DB`.

The worker authenticated, verified a fresh disposable postmaster and
opened one read-only JDBC transaction. It reached `READBACK` and
returned `INFY_THIRD_SESSION_EOD_DURABLE_MISMATCH`. The dated-proof,
flat-ledger and risk-history checks precede this failure point. The
verifier's raw Java map equality rejected six equal integral values
because the live map used `Long` and the saved JSON replay used
`Integer`. It returned an empty durable result before completing
receipt-digest checks. Full post-restart verification remains incomplete.
The last completed EOD write still establishes three dated proofs, six
unchanged fills, twelve journal entries and a flat ledger at revision 11.

The cycle recorded one startup, one workflow and one clean shutdown.
The single JDBC connection closed. Independent Windows metadata confirmed
55442 stopped at 23:15:27 IST with no listener or postmaster PID file.
5432 remained preserved. All 254 restart and 256 EOD writer seal
artifacts, ten EOD writer pins, nineteen preceding run pins and 160
historical receipt hashes matched. There were zero SQL writes, retries,
Kite calls, ticket polls or live trades.

Root-cause analysis took under 15 minutes. The next offline correction
is to compare the same integral values across the JSON round trip and
test that changed values still fail. Preserve this failed seal and hold
any further database startup for separate authorization. The Zerodha
clarifications still gate genuine qualification for 1 January 2027.

#### Third-session EOD readback comparison fixed offline (9 December 2026)

The corrected helper compares both replay maps through JSON serialization
and parsing. This normalizes the Java wrappers for integral values while
requiring exact field and value equality. The regression used the sealed
36-field EOD replay and reproduced the original raw-map failure on the
six fields that differed only in numeric wrapper. It verified the
compiled helper in the new packet accepted three equivalent cases and
rejected 103 changes, including every changed value, missing fields,
an extra field, and fractional, string or boolean type substitutions.

The 256-artifact read-only seal is
`F94C3DD8FA9C173DB7B9742D6267AFB5F41C86E4D957E3A07B5AFE823AEDBF9E` in
`target/paper-durable-infy-third-session-eod-readback-r2-55442-20261209/`. The seal binds the
tested helper and `offline-comparison-result.json`, whose SHA-256 is
`B66CD0D73175AB584FF2790775354DE864C8551CA95C0FC06824EE0A63D97AF8`. The Java build, seal-only check
and read-only startup preflight passed with zero password reads, JDBC
connections and SQL writes.

The corrected packet's runtime receipt directories are empty. Windows
metadata confirmed 55442 stayed stopped with the failed restart's
control-file hash unchanged. The 5432 service and listeners matched.
All 254 artifacts and nine evidence pins from the failed packet, 256
EOD writer artifacts, ten writer evidence pins, nineteen earlier run
pins and 160 historical receipt hashes matched. No database was started,
and no retry, Kite call, ticket poll or live trade occurred.

The numeric comparison blocker is resolved offline. Verification of the
three proofs and six unchanged fills after a fresh restart awaits
separate startup authorization. The Zerodha clarifications still gate
genuine qualification for 1 January 2027.

#### Third-session EOD R2 timed out before startup (9 December 2026)

The R2 seal and stopped-cluster gates passed. The one local invocation
wrote pre-admission and owner exit receipts. The child reached the
masked password prompt and returned `LOCAL_PASSWORD_TIMEOUT`.
The recorder returned exit code 2 after 99.5 seconds.
There were zero database startups, workflow invocations or shutdown
attempts. No JDBC connections were attempted. Neither a
password-ready nor a postmaster receipt was present.

The owner receipt SHA-256 is `545D3506C6535478B8287E392799058B66168E747B3B6B0874EBD0173C4BA2E0`.
It binds the child cycle `6D0B7A8DAC2238604F023A8912AE9C45E9B02F70472C2BD72D0CE41C88172E65`.
The workflow receipt SHA-256 is `DD6CB3E3A4A8E4E4EA26019F2F724FE0B4EBA8541466B1C61531FD947E1D431E`.
The receipts remain in `target/paper-durable-infy-third-session-eod-readback-r2-55442-20261209/`, under seal
`F94C3DD8FA9C173DB7B9742D6267AFB5F41C86E4D957E3A07B5AFE823AEDBF9E`.

The corrected comparison remains verified offline. This attempt produced
no fresh ledger result. The last completed EOD workflow still verifies
all three proofs, six unchanged fills, twelve journal entries, and a
flat ledger at revision 11. Independent metadata confirmed that 55442
remained stopped with the prior control-file hash unchanged, and that
5432 and its listeners matched. All 256 R2 artifacts, the failed R1
seal and its nine evidence pins, and prior writer/readback evidence
matched. All 160 historical receipt hashes matched.

The failed attempt and confirmation took under 15 minutes. There were
zero SQL writes, retries, Kite calls, ticket polls or live trades.
The R2 seal is spent. Any further restart requires separate authorization
and an attended masked prompt. Genuine qualification for 1 January 2027
remains gated by the two Zerodha clarifications.

#### Third-session EOD R3 readiness sealed offline (9 December 2026)

The R2 owner-console digest matched its sealed timeout receipt. The
fresh R3 runner requests a non-secret Enter key in the local console
before launching the masked password worker. Escape cancels, and the
separate five-minute readiness window can expire before the password
timer begins. The readiness check leaves the existing masked password
timer and read-only startup safeguards in place.

The offline test exercised the actual launcher callbacks with inert
stand-ins. Enter allowed exactly one mock owner-worker launch after
readiness and before the password timer. Six negative cases started
neither the worker nor the password timer. The recorder guard also
rejected six altered readiness or timer fields. The sealed comparator
regression passed again with three equal cases and 103 rejections.
The verifier retains checks for all three dated EOD proofs, six
unchanged fills, twelve journal entries and a flat ledger at revision 11.

The 256-artifact R3 seal is `65C86F494273A49A59C05E94503AAB6E2A63FDE3256BD046E62AC480D697D2CA` in
`target/paper-durable-infy-third-session-eod-readback-r3-55442-20261209/`. Its `offline-verification.json` has SHA-256
`EA5665FA847F66CAF4551DD2857A9E57DD49D407DB707E65F3860497E6520876`.
The seal-only and read-only preflight passed with zero readiness
attempts, password timers, password reads, JDBC connections or SQL
writes. The R3 runtime receipt directories are empty.

Windows metadata confirmed 55442 remained stopped with its control-file
hash unchanged and 5432 preserved. All seven R2 timeout evidence pins,
both prior readback seals, nine R1 evidence pins and 160 historical
receipt hashes matched. No database startup, retry, Kite call, ticket
poll or live trade occurred.

Preparation and offline verification took under 15 minutes. One R3
runtime readback remains pending separate startup authorization.
The Zerodha clarifications still gate genuine qualification for
1 January 2027.

#### Third-session EOD R3 rebound verified (10 December 2026)

The original R3 preflight stopped before admission at
`PROTECTED_5432_IDENTITY`. Windows booted at 09:08 IST and the
protected PostgreSQL service and listener had new process identities.
Read-only metadata verified the running PostgreSQL 18 service, its
configured data directory and both loopback 5432 listeners. The
disposable 55442 cluster remained stopped with its control-file hash
unchanged.

A fresh copy of the R3 verifier binds the post-reboot 5432 service and
listener identities. The original R3 seal remains intact and unused.
The rebuilt numeric comparison test accepted three equal cases and
rejected 103 altered cases. The readiness handoff again allowed one
inert worker launch and rejected six cases before the password timer.
The rebound seal has 256 artifacts and SHA-256
`F5680BCFD255D6F503231F5E23F07AAEA71D5075A875A3F8C40F106848B1DF4C` in
`target/paper-durable-infy-third-session-eod-readback-r3-bind-55442-20261210/`.
Seal-only and read-only preflight passed with no readiness attempts,
password timers, password reads, JDBC connections or SQL writes.

The rebound seal completed one owner launch. The pre-admission and
owner-exit receipts verified the recorder and runner identities and
bound the cycle to the workflow. Readiness was confirmed before the
single masked password prompt. A fresh read-only JDBC transaction
matched all 41 durable fields against the pinned EOD writer baseline.
It verified three EOD proofs by session date, six unchanged fills with
zero new fills, and twelve journal entries. The reconciled ledger had
zero open units and reservations at risk revision 11. The third proof
matched reconciliation hash
`e7efee64a9c52c8f78176572d23f1e755c6f1cbe34ebffbe141a72a2d4b48243`.

The cycle recorded one startup, one workflow and one clean shutdown.
Local PostgreSQL and Windows metadata confirmed that 55442 shut down
cleanly at 09:35:55 IST and that 5432 kept its post-reboot service and
listener identities. The original R3 remained unused. The rebound and
prior seals, 16 failed-attempt evidence hashes and 160 historical
receipt hashes matched. The JDBC connection closed with zero SQL
writes. The run recorded zero retries, Kite calls, ticket polls or live
trades.

The saved owner-exit receipt is
`target/paper-durable-infy-third-session-eod-readback-r3-bind-55442-20261210/recorder-01/owner-exit-01.json`
with SHA-256 `E662398E34DCFBAE08309BA55BDE41DB9CA44E1652CD34F67D216C7BE5BC5245`.
The synthetic three-session EOD close and restart verification are
complete.

#### Third-session INFY exit and EOD close replayed offline (10 December 2026)

An in-memory reconstruction matched the sealed third-session exit and
EOD writer results. The rebound R3 readback matched the EOD writer's
durable result. A fresh coordinator replayed the same reducing
admission, fill and 1 December close through the existing services.
Each returned the original result without a new commit. The original
fill key with a changed charge was rejected as an idempotency conflict.

The replay added zero fills, journal entries or EOD proofs. The ledger
remained flat with six fills, twelve journal entries, three dated proofs
and zero reservations at risk revision 11. The journal, reconciliation,
signal and risk receipts, proof hashes and halted risk control matched
the reconstructed baseline.

Before and after checks matched the protected 5432 service and listener
identities, the stopped 55442 control-file hash and 323 pinned prior
evidence files. There were zero database starts, JDBC attempts, SQL
writes, Kite calls, ticket polls or live trades. The local receipt is
`target/paper-durable-infy-third-session-exit-eod-idempotency-offline-20261210/offline-verification.json`
with SHA-256 `F076B4E3010072C1E4A5DFCBCA52F0C716017DC94DE01A476CF76C14D43A218F`.

The synthetic replay is complete. Genuine historical qualification
for the 1 January 2027 target still requires the applicable written
data-use permission.

#### Third-session INFY exit and EOD close replayed on 55442 (10 December 2026)

The owner ran one sealed replay on the retained synthetic fixture.
Under the PostgreSQL account row lock, the normal services returned the
original reducing admission, exit fill outcome and 1 December close
proof. The replay rejected a changed charge under the existing fill
key and committed no ledger mutation.

Fresh read-only transactions before and after the replay matched all
41 durable fields and all nine signal and risk receipt digests. The
ledger remained flat with six fills, twelve journal entries and three
dated EOD proofs. There were zero new fills, entries in the journal,
or proofs. Open units and reservations stayed at zero, risk revision
stayed at 11, and the third proof still matched reconciliation.

The launch and exit receipts bound one startup, one workflow and one
clean shutdown. The owner-reported exit digest matched the saved
receipt. Local PostgreSQL and Windows metadata confirmed that 55442
was stopped with no listener or PID file. Protected 5432 identities,
133 sealed artifacts and 323 prior evidence hashes matched. All three
JDBC connections closed. The run recorded zero retries, Kite calls,
ticket polls or live trades.

The saved verification is
`target/paper-durable-infy-third-session-exit-eod-replay-55442-20261210/approved-run-verification.json`
with SHA-256 `1B696A3A0A67BC75C44ACC2C226C922659164B53E6593D0F127DE466874A8002`.
The saved owner-exit receipt SHA-256 is
`FE332D2EE358EBB20E80FDF077BC575054BBA249B2D9D3170DB7E1A395966AAA`.

The third-session synthetic replay is complete on PostgreSQL. Genuine
historical qualification for 1 January 2027 still requires the
applicable written data-use permission.

#### Third-session post-replay read-only restart verified (10 December 2026)

The fresh readback binds the completed 55442 replay, the original EOD
writer and the latest approved verification. The comparator accepted
three equivalent numeric cases and rejected 103 altered results.
The launch checks accepted two valid runner and recorder cases each
and rejected 28 runner changes, 30 recorder changes and five invalid
startup options.

The 143-artifact seal is
`8626FA21E1113763477F36FB13F8A4024DC2FBF834DE4F5EAA8DE13C13B0EA83`
in `target/paper-durable-infy-third-session-exit-eod-replay-readback-55442-20261210/`.
Seal and stopped-cluster preflight passed with zero password reads,
database connections and SQL writes. The prior replay receipts, its
133 artifacts, the 323 earlier evidence hashes and protected 5432
identities matched.

The owner completed one read-only restart with a single masked prompt.
One fresh read-only JDBC transaction matched all 41 durable fields and
validated the nine current signal and risk receipt digests. The three
dated EOD proofs, six fills and twelve journal entries matched the
post-replay baseline. The ledger remained flat with zero reservations
at risk revision 11. The transaction rolled back and closed with
zero SQL writes.

The recorder verified one startup, one workflow and one clean
shutdown. Local metadata confirmed 55442 stopped with no listener or
PID file. The 5432 service and listener identities, 143 readback
artifacts, 133 replay artifacts and 323 earlier evidence hashes
matched. The run recorded zero retries, Kite calls, ticket polls or
live trades.

The saved verification is
`target/paper-durable-infy-third-session-exit-eod-replay-readback-55442-20261210/approved-run-verification.json`
with SHA-256 `B66C1C1D596C2561DAE8F63F8B171E8511749CB9F0466882BF12120258B4353A`.
Post-replay persistence is verified. The genuine historical run still
requires the applicable written data-use permission.

#### Fourth-session INFY rollover blocked by the pinned calendar (10 December 2026)

The retained 1 December EOD proof and risk revision 11 bind calendar
fingerprint
`0c97eb7f240ae1942191f20358609f5327d01eb28dec525d38965e254f87343b`.
That calendar has no 2 December session. Appending the proposed
synthetic session changes the fingerprint. The schedule builder
rejected both the unknown date and use of the old fingerprint with the
extended calendar.

An offline reconstruction matched all 41 durable fields from the
sealed EOD, replay and restart evidence. One lifecycle invocation
with the extended calendar returned `Paper rollover provenance mismatch`
before any mutation. The ledger retained six fills, twelve journal
entries and three dated proofs, with zero open units or reservations.
Both stops remained set at risk revision 11. Entry and reduction
authority stayed disabled and the coordinator remained unrecovered.

Passive checks confirmed that 55442 stayed cleanly shut down and its
control-file hash matched the prior restart. The 5432 service and
listeners and 395 prior evidence hashes matched. There were zero
database starts, JDBC connections, SQL writes, retries, Kite calls,
ticket polls or live trades. The local verification is
`target/infy-third-proof-rollover-calendar-offline-20261210/verification.json`
with SHA-256 `B98704BAF58650CBE8D06F68C8A7EF851D102EECB7DBE82E33BD13B159A6D806`.

A fresh synthetic fixture with all four sessions pinned before its
first proof is the next runnable rollover check under the existing
policy. That fixture would produce its own proofs. Continuing the
exact retained proof requires a reviewed calendar succession rule.
Genuine historical qualification for 1 January 2027 still requires the
applicable written data-use permission.

#### Fresh four-session INFY fixture passed offline and timed out before startup (10 December 2026)

The fresh synthetic calendar pins trading sessions on 27 and 30
November and 1 and 2 December, plus the 28–29 November non-trading days,
before the fixture generates any proof. The in-memory rehearsal
completed three S03 round trips and six fills. It rolled into
2 December at 03:50 UTC and advanced risk revision 9 to 10. The
fourth-session entry probe returned `RECOVERY_REQUIRED` and rolled
back. All three new dated proofs, six fills and twelve journal entries
matched before and after rollover. The ledger stayed flat and both
stops remained set with entry and reduction authority disabled.

The Java build and offline rehearsal passed. Runner and recorder
tests each accepted two valid receipts and rejected 32 and 39
altered receipts respectively. The 212-artifact seal
`D09FADA1E980790C154C195BD34764148A1657DEE58E8FA0DA16CAD44F129CEF`
passed preflight. The packet targets a fresh database and restricted
role on disposable 55442.

The single owner launch produced pre-admission and exit receipts.
Its masked password prompt timed out at `LOCAL_PASSWORD_TIMEOUT`
before any PostgreSQL startup or JDBC connection. The cycle recorded
`NO_START`. Passive checks confirmed 55442 stayed cleanly shut down
with its control-file hash unchanged. Port 5432, 212 sealed artifacts
and 395 prior evidence files matched. The attempt recorded zero
database creations, retries, Kite calls, ticket polls or live trades.

The local verification is
`target/paper-durable-infy-four-session-rollover-55442-20261210/no-start-verification.json`
with SHA-256 `3FD1F9DFAC915D33B2C87F7A424C9DDE898397F0641B752D8B43518B2E34A9EE`.
The offline rollover passed. Durable rollover and recovery-gate
readback remain pending a fresh one-attempt packet with owner
readiness before the password timer. Genuine historical qualification
still requires the applicable written data-use permission.

#### Four-session INFY R2 readiness packet (10 December 2026)

The fresh packet reuses the four-session synthetic fixture and preserves
the R1 timeout and receipts. The operator confirms readiness by
pressing Enter at the first masked prompt. The Java worker writes a
readiness receipt bound to its process and launch before starting the
90-second password timer. The runner verifies that readiness and
password receipts match the same worker before allowing startup.

The Java test accepted one readiness sequence and rejected six
variants. Five rejections occurred before the password timer. The
PowerShell checks rejected malformed or out-of-order markers and
altered runner and recorder receipts. The offline rollover matched all
54 fields of the R1 rehearsal and returned `RECOVERY_REQUIRED`.

The 226-artifact seal
`3338848163BE16C372AE198E6DA57FA9F75D8AFCB548D5F204B0139D25B0E82A`
in `target/paper-durable-infy-four-session-rollover-55442-20261210-r2/`
passed preflight. The protected 5432 service and listeners, stopped
55442 control metadata and 556 prior evidence files matched. Preflight
read zero passwords and opened zero JDBC connections.

The owner reported one R2 launch. Local checks found no pre-admission,
readiness, workflow, cycle or exit receipt and no matching recorder
or worker. The recorder writes pre-admission before starting its
runner. The launch is unverified, so durable rollover, the new-session
recovery gate, the three durable EOD proofs and the run's shutdown
remain pending.

The owner reported that the original console showed no fixed result.
Its filtered history check returned
`{"Marker":"INFY_FOUR_SESSION_R2_HISTORY","Found":false,"Status":"NO_MATCH"}`.
This records the absence of a matching command in that session's
history. The next safe step is a separate inert PowerShell handoff
probe through the pinned executable, with a new one-use receipt
verified from disk before any further fixture execution.

Passive checks confirmed that 55442 was cleanly stopped and its
control-file hash matched preflight. Protected 5432 identities, all
226 R2 seal artifacts and 556 earlier evidence hashes matched. This
verification performed no database startup, retries, Kite calls,
ticket polling or live trading. The metadata receipt is
`target/infy-four-session-r2-launch-verification-20261210/launch-verification.json`
with SHA-256 `4FB3E91DC1325E39F6A0150959BB613AB4630C380C6AE4AD62C50184835161E6`.

Genuine historical qualification still requires the applicable
written data-use permission.

#### Offline four-session INFY console handoff verified (10 December 2026)

The owner console delivered one accepted probe to the pinned
PowerShell executable. The dedicated probe verified the executable
path and hash, console identity and execution policy. It wrote a new
receipt and verified it from disk before reporting success. The
owner's console SHA-256 matched the saved receipt SHA-256
`59C85E757743C114941F34EF58D92E3C2A82C1213A8B3FC11931853509FB259C`.

Passive checks matched the protected 5432 identities, the stopped
55442 control-file hash, all 226 R2 artifacts and 556 prior evidence
files. The probe read no passwords, started no database, and made
no JDBC or Kite calls. There were no retries, ticket polls or live
trades. The verification is
`target/infy-four-session-r2-console-handoff-20261210/owner-verification.json`
with SHA-256 `58C284159A4465BFF78FAC65517BB7B84ACCC7A4F0DCF6DE3B8D915C2040B992`.

The R2 fixture launch remains
unverified and durable rollover still needs a separately authorized
one-attempt run. Genuine historical qualification still requires the
applicable written data-use permission.

#### Four-session INFY R3 launch verified with no database startup (10 December 2026)

R3 reused the four pinned sessions and the proved console command
handoff. All 54 offline rollover fields matched R2, including the
rolled-back `RECOVERY_REQUIRED` probe. Java and PowerShell readiness
tests and the 231-artifact seal passed preflight.

The single-line owner command produced durable pre-admission and exit
receipts. The console-reported exit hash matched the saved file. The
empty-line readiness gate received a non-empty response and closed
with `LOCAL_READINESS_NONEMPTY`. The password timer and password reads
both stayed at zero. The cycle recorded `NO_START`, zero JDBC
connections and zero database creations.

Passive checks confirmed 55442 remained cleanly shut down with its
control-file hash unchanged. Protected 5432 identities, all 231 R3
artifacts and 600 prior evidence files matched. There were zero
retries, Kite calls, ticket polls or live trades. The local verification is
`target/paper-durable-infy-four-session-rollover-55442-20261210-r3/no-start-verification.json`
with SHA-256 `FB202574065005CA322A84D152258483DE6A8D031C38B1DEB2311D42EC496DA0`.

Durable fourth-session rollover and recovery-gate readback remain
pending. Test a readiness confirmation separate from the password
console before a fresh authorized launch. Genuine historical
qualification still requires the applicable written data-use permission.

#### Four-session INFY R4 readiness dialog packet (10 December 2026)

R4 uses a Windows Yes/No/Cancel dialog for readiness before opening one
masked console prompt. The runner saves the affirmative decision, and
Java verifies its digest, launch nonce, runner PID, seal and freshness
before starting the password timer. The previous R3 no-start receipts
and the verified console handoff are preserved.

The offline launcher-to-helper test exercised the actual argument
binding with seven inert cases. Yes passed. No, Cancel, timeout and
three mismatched bindings were rejected. The Java receipt test passed
one valid receipt and rejected 17 invalid receipts before the
password timer. No dialog was opened by these tests. All 54 fields
in the synthetic rollover rehearsal matched R3, including the
`RECOVERY_REQUIRED` rollback.

The 239-artifact seal
`5A996AB6FC10AE03090AFA82C012187B50CDBE6C918DD6CD74954A75866E44B6`
in `target/paper-durable-infy-four-session-rollover-55442-20261210-r4/`
passed preflight. The 5432 identities, stopped 55442 control metadata
and 645 prior evidence files matched. Preflight read zero passwords
and opened zero JDBC connections.

The owner reported one R4 launch. The packet had no pre-admission,
readiness, workflow, cycle or exit receipt, and no matching recorder,
dialog or worker process was active. The recorder writes pre-admission
before dispatching the runner. Durable rollover, the recovery gate,
the three EOD proofs and shutdown for the reported run remain
unverified.

The original console showed no fixed result and its filtered
`INFY_FOUR_SESSION_R4_HISTORY` check returned `NO_MATCH`. The owner
reported that `INFY_FOUR_SESSION_R4_CONSOLE_PATHS` returned true for
`PinnedHostVisible`, `LauncherVisible` and `SealMatches`. These
checks establish file visibility and seal identity in that console.

The next safe diagnostic is a separate offline recorder-to-runner
handoff probe. Use a short local launcher with the same pinned
PowerShell executable, dispatch an inert child, and verify the
parent and child receipts from a new directory. That tests the
launch boundary while keeping R4 and both databases untouched.

Passive checks confirmed that 55442 was cleanly stopped and its
control-file hash matched preflight. Protected 5432 identities, all
239 R4 seal artifacts and 645 prior evidence hashes matched. This
verification performed no database startup, retries, Kite calls,
ticket polling or live trading. The metadata receipt is
`target/infy-four-session-r4-launch-verification-20261210/launch-verification.json`
with SHA-256 `F38D20C98E987A513D13C9E21B301F84A6E0FB559CAED4F0B461E36B27CB5031`.

Genuine historical qualification still requires the applicable
written data-use permission.

#### Offline R4 recorder-to-runner probe (10 December 2026)

A short local launcher calls the pinned PowerShell executable. The
probe recorder uses the same process-start mechanism as the fixture
recorder and dispatches one inert PowerShell child. The child binds
the recorder PID, start time and session before writing its receipt.
The recorder checks the child identity and exit, then saves a second
receipt that binds the child receipt hash.

The bootstrap passed preflight. Offline tests verified the actual
child arguments, accepted one valid receipt, rejected 14 altered
receipts and prevented overwriting a saved receipt. The test evidence is
`target/infy-four-session-r4-recorder-handoff-20261210/offline-verification.json`
with SHA-256 `30C65367AB06AFF983FE555348A11F03C8B73AAAF0755553E6846BD71111DA57`.

The original PowerShell console rejected the direct script invocation
with `PSSecurityException` and `UnauthorizedAccess` before the probe
started. The pinned PowerShell executable passed `-File` preflight
under its existing execution policy. The corrected command launched
one inert child, which exited successfully. Both saved receipts
matched the owner-console SHA-256 values and agreed on the recorder
and runner process IDs, start times and Windows session. The recorder
receipt also matched the saved runner receipt's SHA-256.

The receipt verification is
`target/infy-four-session-r4-recorder-handoff-20261210/owner-verification.json`
with SHA-256 `71A48D3090F78AC62EA7DCA0434FB6F4521D5791743EB7972173E9187D530CDA`.

Passive checks matched the protected 5432 process and listener
metadata, confirmed the 55442 cluster was stopped with the same
control-file hash, and verified 239 R4 artifacts and 645 prior
evidence files. The R4 launch remains unverified. The offline probe
used no database startup, database connections, passwords, retries, Kite
calls, ticket polling or live trading.

#### Four-session INFY R5 rollover (10 December 2026)

R5 uses its own fixture database `paper_infy_four_session_20261210_r5`
and fixture role on disposable 55442. Its pinned PowerShell launcher,
recorder dispatch and runner parent binding follow the verified
owner-console handoff. The earlier R4 packet and receipts were retained.
The R5 seal pins 239 artifacts and the prior evidence manifest pins 693
files, including the offline handoff receipts.

The in-memory replay matched the earlier four-session rehearsal. It
preserved the dated EOD proofs for 27 November, 30 November and
1 December 2026, six fills and 12 journal entries. The synthetic
2 December rollover advanced risk revision 9 to 10 and rejected the
entry as `RECOVERY_REQUIRED`. The denial probe rolled back.
Offline receipt checks rejected 37 altered runner cases and 47
altered recorder cases. The Java readiness tests rejected 17 cases
before password entry.

Recorder seal verification, Java preflight and the stopped-cluster
gate passed for manifest SHA-256
`48FE3F58AAFF4477E2E984668A9C52E9B1ACD4AC51FF022E0CD2318A43E5F45A`.
The packet is
`target/paper-durable-infy-four-session-rollover-55442-20261210-r5`.
The owner-console command was issued for one launch. The owner reported
`PS_PROMPT` and `INFY_FOUR_SESSION_R5_HISTORY` with `Found=false`,
`Status=NO_MATCH` and `SealMatch=null`. The one-time check of existing
PSReadLine saved history also returned
`INFY_FOUR_SESSION_R5_SAVED_HISTORY: NO_MATCH`. The recorder and runner
directories remain empty. The history and receipt checks leave R5
unverified. Durable rollover, recovery-gate, EOD-proof and shutdown
verification remain pending.

All 239 sealed R5 artifacts and 693 prior evidence files matched their
saved hashes. Passive metadata showed 55442 stopped with its original
control-file hash and the protected 5432 process and listeners matched.
Close the launch investigation with the R5 packet retained. Reopen it
only if a fixed console result or durable receipt surfaces. A new
runtime attempt requires separate authorization. Genuine historical
qualification still requires applicable written data-use permission.

#### Four-session INFY R6 offline packet (10 December 2026)

Prepared a fresh R6 packet under
`target/paper-durable-infy-four-session-rollover-55442-20261210-r6` with fixture database and role names specific to R6.
The R6 packet seal is
`3A9F48AE603497379699B3342C40A17415CC1B88E6A826257231924E17B6D2D3` across 240 artifacts.
The prior evidence manifest includes the unverified R5 packet.

The pinned launcher writes a new pre-dispatch receipt before its
single recorder launch. Its exit receipt binds the start digest,
recorder process ID, start time, session and exit code. In runtime
mode it also binds the recorder's pre-admission and exit receipts.
The existing recorder, readiness, password and startup gates remain
in effect.

The actual launcher-to-recorder test used seal-only mode. The
recorder exited 0, both saved receipt hashes matched the console
markers, and a duplicate launch claim was rejected before dispatch
with both receipts preserved. The offline verification is
`target/paper-durable-infy-four-session-rollover-55442-20261210-r6/launcher-offline-verification.json`
with SHA-256 `71713089E03007A2724701E2A3C98BE2BE299379DA8D34A74548ACCE712C395F`.

The in-memory replay preserved the three dated EOD proofs, six fills
and 12 journal entries. The fourth-session rollover moved risk
revision 9 to 10, and the `RECOVERY_REQUIRED` entry denial rolled
back. The runner and recorder validators rejected 37 and 47 altered
receipt cases respectively. The Java readiness checks rejected 17
cases before a password read.

Stopped-cluster preflight passed. The protected 5432 process and
listeners matched, 55442 remained stopped with the same control-file
hash, and 734 prior evidence files matched. R5 was retained and its
launch remains unverified. The R6 runtime receipt directories were
empty when preparation stopped before startup. Offline checks made
zero database connections, Kite calls or ticket polls. Genuine
historical qualification still requires written data-use permission.

#### Four-session INFY R6 runtime result (10 December 2026)

One owner launch used the approved R6 seal. Both launcher receipts
matched the console hashes and bound the recorder pre-admission and
exit receipts to the runner cycle. The runner started 55442 once,
created the R6 fixture database, applied 13 migrations and reached
durable readback after the replay matched the sealed rehearsal.

The durable readback failed with `N40_READONLY_STORAGE_REJECTED` and
the launcher exited 2. The recovery gate and all three dated EOD
proofs remain unverified by durable readback. The sealed read-only
adapter's `sessionClose(day)` query filters by account alone. Its
single-row check rejects a result with multiple session proofs.
The compiled class contains the same account-only query. Correct
and test the account-and-date query offline in a fresh copy before
seeking authorization for a read-only check of the retained fixture.

The cycle verified clean shutdown on its first attempt. An independent
metadata check confirmed 55442 stopped with the same cluster identity,
the protected 5432 process and listeners matched, and all 734 prior
evidence hashes matched. All 49 JDBC connections closed. The run
recorded zero retries, broker requests, Kite calls or ticket polls.
Live trading remained disabled. R5 remains unverified.

The inspected receipt chain and outcome are saved in
`target/paper-durable-infy-four-session-rollover-55442-20261210-r6/owner-verification.json`
with SHA-256 `47588AFAE4EAE269BFF9E8B0FCFC5A9F0A0C7E8BF57BAD68315A629A5034D17E`.

#### R6 date-filter correction and read-only readback packet (10 December 2026)

The fresh readback adapter binds the account ID and requested session
date in its close-proof query. The JDBC fixture returned the exact
sealed proof hashes for 27 November, 30 November and 1 December 2026,
found no proof for 2 December, and rejected wrong-day and duplicate
rows. The original R6 adapter failed the same date-filter test.
The synthetic reference also verified the `RECOVERY_REQUIRED` denial
and rollback.

The read-only verifier binds the retained R6 database and prior
receipts, checks the restarted cluster identity, then uses one
repeatable-read JDBC transaction with rollback. It checks all three
dated proofs, the revision 9-to-10 recovery gate, six fills and 12
journal entries. The sealed startup options set the server's default
transaction mode to read-only. The recorder rejected 18 altered
verification receipts. Both the launcher seal-only handoff and
stopped-cluster preflight passed.

The packet is `target/paper-durable-infy-four-session-r6-readback-55442-20261210`.
Its seal SHA-256 is `DCEC59AD4CEDE662ADA7715490CE5203B07BBB34570C23B07FA940F0A6FABEDE`.
The offline date proof is
`date-filter-offline-verification.json` in that packet, with SHA-256
`BC3456DD576091A1E7F6AF5A50359A861B3130A6546199DCB87FED3826B112CF`.
The seal-only launcher proof is `launcher-offline-verification.json`
with SHA-256 `FF29A92D13302348E1131F4C219381231FFE429795E363F59AAA94E32DEDC571`.

All 227 sealed artifacts and 792 prior evidence hashes matched.
The protected 5432 process and listeners matched, and 55442 remained
stopped with the same control-file hash. R6 and its receipts were
preserved. Preparation ended with empty runtime receipt directories
and zero database starts, connections, writes, Kite calls or ticket
polls. The packet was ready for a separately approved owner restart.

#### R6 read-only readback owner attempt (10 December 2026)

The owner launched the approved readback packet once. Both launcher
receipts matched the console digests and bound the recorder and runner
receipts. The single masked input failed local format validation with
`PASSWORD_FORMAT`. The cycle returned `PASSWORD_GATE_CHILD_EXIT`
with startup, workflow, shutdown and JDBC connection attempts all
zero. This records a local input rejection before PostgreSQL
authentication.

The three dated EOD proofs and recovery gate remain unverified by
durable readback. The offline date-filter tests still pass. Port
55442 stayed stopped with the same control-file hash, so a shutdown
was unnecessary. The protected 5432 process and listeners matched.
All 227 sealed artifacts and 792 prior evidence hashes matched.
The attempt recorded zero SQL writes, retries, Kite calls and ticket
polls. Live trading remained disabled.

The verified receipt chain is recorded in
`target/paper-durable-infy-four-session-r6-readback-55442-20261210/owner-verification.json`
with SHA-256 `7DB9413A663DF60F5B3FA9C8238D5C73C98809783094E279535B303798A55B9F`.
The sealed attempt and its evidence are retained. Durable verification
requires a separately approved read-only attempt.

#### R6 readiness-gated read-only packet (10 December 2026)

The previous readback failed at local `PASSWORD_FORMAT` validation
after one masked read. It had zero database starts and connection
attempts. The successful R6 writer and the readback both required
20–128 printable ASCII characters without whitespace. The writer
also rejected the dollar-sign/open-brace sequence. The prior receipt
records the failed gate with no input details, so it cannot identify
the rejected length or character.

The fresh readback uses the R6 writer's verified readiness dialog.
The runner saves and binds a fresh Yes receipt to its process, nonce
and seal before starting Java. Java verifies the receipt before
starting the 90-second timer and one masked read. PostgreSQL startup
requires the accepted password marker and retains the read-only
startup options. The verifier still checks the three dated EOD
proofs and the revision 9-to-10 `RECOVERY_REQUIRED` gate.

Offline tests accepted two valid boundary inputs, blocked 19
readiness failures before any password timer or read, rejected six
malformed inputs after valid readiness, and rejected a second read.
The corrected date filter again matched all three sealed proof hashes
and verified the synthetic recovery-gate denial and rollback.
The seal-only launcher handoff and stopped-cluster preflight passed.

The packet is `target/paper-durable-infy-four-session-r6-ready-readback-55442-20261210`.
Its seal SHA-256 is `64EB7908DE5C31FB68E9F11E05DFF2EE89D17BD7F154720A4D0A5EA19CC77766`.
The readiness test receipt `readiness-offline-verification.json` has
SHA-256 `3EE3BB9C872FBC33DFD4AE16578BCE2B9F9C6883AFD18FD9A206939513E1BD80`. The seal-only launcher receipt
verification has SHA-256 `7091FF035FF7974B229DE9F5470EBCB843A29209F8ABE432257624750EB27B77`.

All 234 sealed artifacts and 832 prior evidence hashes matched.
The protected 5432 process and listeners matched, and 55442 remained
stopped with the same control-file hash. The fresh runtime receipt
directories are empty. Preparation ended before startup with zero
database connections, SQL writes, real password reads, Kite calls or
ticket polls. The packet was ready for an approved owner restart.

#### R6 readiness-gated durable readback passed (10 December 2026)

The owner launched the approved read-only packet once. Both launcher
receipt hashes matched the console and bound the recorder and runner
receipts. The saved Yes receipt was verified before one password
timer and one masked read. A fresh postmaster started on disposable
55442 with default transactions read-only. The verifier opened and
closed one read-only JDBC connection.

The committed EOD proof hashes for 27 November, 30 November and
1 December 2026 matched the sealed reference. The 2 December
rollover remained at risk revision 10 from revision 9, with the
`RECOVERY_REQUIRED` denial and its rollback verified. Entries and
reductions remained disabled. The flat ledger retained six fills,
12 journal entries and three proofs. The readback added zero fills,
journal entries or proofs.

55442 shut down cleanly once and passive metadata confirmed it was
stopped. The protected 5432 process and listeners matched, and all
234 sealed artifacts and 832 prior evidence files matched their
hashes. The cycle recorded zero SQL writes, retries, Kite calls or
ticket polls. Live trading remained disabled.

The verified receipt chain and proof hashes are recorded in
`target/paper-durable-infy-four-session-r6-ready-readback-55442-20261210/owner-verification.json`
with SHA-256 `F2D6DEAA00AF9496FD698826BA1C1FF08A0AF226D342C012F5713BE992428D33`.

#### Fourth-session INFY explicit recovery (10 December 2026)

The recovery packet binds the verified R6 read-only receipt chain,
revision 10, and the three dated proofs of the retained disposable
55442 fixture. In the in-memory rehearsal, explicit recovery and
admission committed within one account transaction. Risk advanced to
revision 11 and the retained INFY signal reserved one unit at a
cash bound of 101.5. The six earlier fills and three EOD proofs
remained unchanged, and the journal advanced from 12 entries to 13.
A second recovery attempt was rejected in the in-memory test.

The packet is `target/paper-durable-infy-fourth-session-recovery-55442-20261210`.
Its seal SHA-256 is `3E8D0CD98220E25EEA7FDB5073594E45A3E7289385A1549F2A0AC957E239BAEC`.
The seal-only launcher and stopped-cluster preflight passed with zero
database starts, password reads or connections. The seal-only
launcher verification has SHA-256 `503549B92FA0948E89B1B119D8425D9A264EF8863632FCFB0D45E561D3640952`.
The runtime packet uses the verified Yes receipt before the masked
password timer and checks the persisted reservation and prior
receipt digests through a separate read-only transaction.

The owner command was issued for one launch. The bounded receipt
watch ended before any launcher start or exit receipt appeared.
The console output supplied afterward matched both launcher hashes
of the preceding R6 readiness readback. The fourth-session recovery
launcher files remained absent after the owner reported
`INFY_FOUR_SESSION_RECOVERY_HISTORY: NO_MATCH` and
`INFY_FOUR_SESSION_RECOVERY_SAVED_HISTORY: NO_MATCH` from the
original PowerShell console. The launch remains unverified. Passive metadata
confirmed stopped 55442 with the same control-file hash, unchanged
protected 5432 process and listeners, 232 verified sealed artifacts
and 884 matching prior evidence hashes.

The last verified durable state is revision 10. Recovery, paper
admission and shutdown for this packet remain pending. Close the
launch investigation and retain the sealed packet and its evidence.
Reopen only if an original console result or durable runtime receipt
for this launch surfaces.

#### Fourth-session INFY recovery R2 offline packet (10 December 2026)

R2 uses a fresh launcher, a distinct console marker, and empty
runtime receipt directories. It binds the verified R6 readback at
risk revision 10 and preserves the preceding unverified packet and
its evidence.

The in-memory rehearsal advanced risk to revision 11 and admitted
one synthetic INFY buy reservation with a cash bound of 101.5.
Six fills and three dated EOD proofs matched the baseline. The
ledger remained flat and gained one journal entry for a total of 13.
The recorder accepted two cycle fixtures and one readiness fixture.
It rejected 27 altered cycle receipts and ten altered readiness receipts.

The packet is `target/paper-durable-infy-fourth-session-recovery-55442-20261210-r2`.
Its seal SHA-256 is `CE3B03371DCDF158171F8A19F5CA9FD7E4477DE9699EFEF143DB40118276E6E8`.
The seal-only launcher verified both receipts for one recorder exit.
The packet's `launcher-offline-verification.json` has SHA-256
`9BD6743B8866BEADBD8D33F074911685070264795E7671E333E78BA7675BF045`.
Preflight passed with zero password reads, database starts, or JDBC connections.

The protected 5432 process and listeners matched the baseline.
55442 remained stopped with the same control-file hash, and all
232 sealed artifact hashes and 921 prior evidence hashes matched.
The last verified durable state is revision 10. Durable recovery
and paper admission await a separately approved owner launch.

##### R2 approval and first receipt check (10 December 2026)

R2 was approved for one owner launch. The manifest, 232 sealed
artifacts and 921 prior evidence hashes matched before the command
was issued. The single receipt check found neither launcher receipt
and no recorder, workflow or cycle receipt. At that check, 55442
reported shut down with its baseline control-file hash, the
protected 5432 process and listeners matched, and all artifact and
evidence hashes still matched.

R2 execution, durable revision 11, INFY paper admission and the
shutdown of an R2 cycle remain unverified. Revision 10 is the last
verified durable state. Verify the original R2 result and its saved
receipt chain when they are available.

The owner reported `INFY_FOUR_SESSION_RECOVERY_R2_HISTORY: NO_MATCH`
from the original PowerShell session. The preceding metadata check
found no runtime receipts or active R2 process. It confirmed stopped
55442 with the baseline control-file hash, the same protected 5432
process and listeners, and all 921 prior evidence hashes intact.
The owner then reported
`INFY_FOUR_SESSION_RECOVERY_R2_SAVED_HISTORY: NO_MATCH`
from the PSReadLine saved-history check. Neither history source
contained a matching command. The launch remains unverified.

Close the R2 launch investigation and retain the sealed packet and
its evidence. Reopen the investigation if a fixed result from the
original console or a durable R2 runtime receipt surfaces. Durable
revision 11 and INFY paper admission remain pending.

#### Fourth-session INFY recovery R3 offline packet (10 December 2026)

R3 binds the verified R6 readiness readback at revision 10. The
new launcher emits R3-specific start and exit markers, and its
runtime receipt directories are empty. The evidence index retains
all 37 files from the unverified R2 packet, including its seal
and offline receipts.

The in-memory rehearsal advanced risk from revision 10 to 11 and
admitted one synthetic INFY buy reservation at revision 11 with
a cash bound of 101.5. The ledger stayed flat with six fills and
three dated EOD proofs matching the baseline. One new journal entry
brought the total to 13. The recorder accepted two cycle fixtures
and one readiness fixture. It rejected 27 altered cycle receipts
and ten altered readiness receipts.

The packet is `target/paper-durable-infy-fourth-session-recovery-55442-20261210-r3`.
Its seal SHA-256 is `87A2FE1B4CD0A3170E501FDF8B846CE6D998AB24CD625450256DA9E1F623C9F3`.
The seal-only launcher produced durable start and exit receipts
with matching console digests and one confirmed recorder exit.
Its `launcher-offline-verification.json` has SHA-256
`65A1C611ED8C637E8F51CCB0AD63B897C3871C63F0A79E097858B12E078B981F`.

Java and stopped-cluster preflight passed with zero starts, password
reads or JDBC connections. 55442 remained stopped with the same
control-file hash. The protected 5432 process and listeners, 232
sealed artifacts and 958 prior evidence hashes matched their
baselines. The last verified durable state remains revision 10.
R3 stopped before startup and awaits separate approval for execution.

##### Approved R3 recovery execution and receipt verification (10 December 2026)

The owner launched R3 once. Its workflow and clean-shutdown cycle
reported `PASS`. Fresh read-only JDBC verification found durable
recovery from risk revision 10 to 11 and one synthetic INFY buy
reservation admitted at revision 11 with 101.5 reserved cash.
Order `68125539-4128-37d5-9fb3-c7e7b9a06c04` was present.
The ledger had zero open units, six fills, 13 journal entries and
the same three dated EOD proofs. All three JDBC connections closed.

The saved launcher start and exit receipts matched the owner console
hashes `D763A71D707B2BCE9E49CE1281B7A6FDCEE458679229A5E1AC0D90C217E98FD7` and
`DFA71FD985555976D4B248D7DB7B477A3976C24F6166BB421564BB1709560361`.
The exit receipt linked the recorder pre-admission and exit receipts.
The recorder exit linked the saved cycle, which matched the persisted
workflow result. The cycle and workflow SHA-256 values are
`C82B4E3669040ED5FEFE1793DD0CE600E3C4B7160D5BB0E06292D70E1CFD606A` and
`C90A1EA8546A0EED1E16C85EFD03D91D5EA8717A9CE2FBCA41BF2393952030EF`.

The launcher returned exit code 2 with
`R3_LAUNCHER_RECORDER_UNVERIFIED`. The saved recorder failure
`RECORDER_CHILD_NOT_VERIFIED` pointed to line 236. Its default
JSON parser converted `RecoveryAtUtc` to `DateTime` before a string
comparison. Offline verification reproduced the rejection from the
unchanged saved cycle. The same recorder checks accepted the cycle
and readiness receipt when the cycle was parsed with `-DateKind String`.
The original launcher and recorder failure statuses remain part of
the evidence.

The cycle recorded one startup, workflow and shutdown with
`VERIFIED_CLEAN`. Passive checks confirmed stopped 55442, the same
protected 5432 process and listeners, all 232 sealed artifact hashes,
and all 958 prior evidence hashes. There were zero retries, broker
requests, Kite calls or ticket polls, and live trading stayed disabled.
Revision 11 is the last independently verified durable state.

##### R3 offline recorder correction and sealed readback (10 December 2026)

The offline recorder copy uses `ConvertFrom-Json -DateKind String`
for the cycle receipt. It retains the original recorder's path
guard. Tests verified the saved R3 receipt chain against its exact
hashes and reproduced the original rejection. The corrected parser
accepted the original cycle and readiness receipt and rejected six
timestamp mutations, including a change to both replay and durable
timestamps. The sealed R3 packet and original exit code 2 evidence
were preserved. The correction report in `recorder-fix` has
SHA-256 `E296E3A5B10A2FFBF86DE17F9CEC687B92F9C244892659E586065AB2559F79E7`.

The new readback packet is
`target/paper-durable-infy-fourth-session-recovery-r3-readback-55442-20261210`
with seal SHA-256
`363F6AAA99A15B16E452F185A90A3DFBBF58E47320BA3050EF81009B8BA74360`.
It binds the original R3 workflow and postmaster and requires a
fresh 55442 postmaster, server and transaction read-only settings,
and a single read-only JDBC transaction. Its durable checks require
revision 11, the INFY buy reservation with 101.5 reserved cash,
zero open units, six fills, 13 journal entries and three dated
EOD proofs.

Both PowerShell guards accepted the offline readback fixture and
each rejected nine mutations. The seal-only launcher wrote both
offline receipts with matching console digests. Its verification
SHA-256 is `99AF8560DF12B6AF697EA8F1BC3F887AC0AF59E34A10D9ADC2911D6EA5A10F7C`.
Java and stopped-cluster preflight passed with zero starts,
password reads, JDBC connections or SQL writes.

The protected 5432 process and listeners matched. 55442 stayed
stopped with the same control-file hash. All 226 artifact hashes and
1,007 prior evidence hashes matched. Readback execution remains
pending approval.

##### Approved R3 read-only recovery readback (10 December 2026)

The owner ran one read-only restart on 55442. A fresh postmaster
and one read-only JDBC transaction verified durable revision 11
and the INFY buy reservation admitted at revision 11. Order
`68125539-4128-37d5-9fb3-c7e7b9a06c04` remained reserved with
101.5 cash. The ledger had zero open units, six fills, 13 journal
entries and the same three dated EOD proofs. The journal and
reconciliation hashes matched the original R3 recovery. The JDBC
connection closed and the workflow recorded zero SQL writes.

The launcher and recorder both exited 0. The saved launcher
start and exit hashes matched the owner console SHA-256 values
`821313C409CD4084BF8B6D74DE4B5E87ACEAFBB633DC72750A6F9C5493A321CA` and
`D169D2016C076994BA6BD3B195F5A00DF757A433B9DE215DA71185731154D529`.
The exit receipt linked the recorder receipts, and the recorder
exit linked the confirmed cycle. Cycle and workflow SHA-256 values
are `C11EC300C7FCDA2D737C917543479E6959AA4515B543DF2411A6E007F60087EC` and
`B26C1ED8DA448ED2201C695B5CA6C2E8650BEBDB2095CD9057B3002FB2415F8D`.

The cycle recorded one startup, workflow and shutdown with
`VERIFIED_CLEAN`. Passive checks confirmed stopped 55442, the same
protected 5432 process and listeners, all 226 sealed artifacts and
all 1,007 prior evidence hashes. The retained 55442 control-file
SHA-256 after shutdown is
`902B83096381DE242B4200BF868000BF7F7EB1F54BD61706DA0F271BF7D2D05B`.
There were zero retries, Kite calls or ticket polls, and live
trading stayed disabled.

#### Fourth-session INFY paper fill offline packet (10 December 2026)

The next synthetic fixture step fills the retained revision 11
INFY buy reservation on disposable 55442. It binds the verified
read-only restart and order `68125539-4128-37d5-9fb3-c7e7b9a06c04`.
The in-memory rehearsal consumed the reservation with one unit
at 100 and a charge of 1, advanced risk to revision 12, and left one
INFY unit open. Cash was 99,893. The ledger had seven fills, 14
journal entries and the same three dated EOD proofs. A duplicate
fill was rejected.

The packet is `target/paper-durable-infy-fourth-session-fill-55442-20261210`.
Its manifest SHA-256 is
`27FF0C11FAFF1FD591878CCC3502A5342BA663DBD1186EE5B11D7B3F640669A0`, and its offline
result SHA-256 is `34D4019AE1B4C6341E8C476B518A81C3A64E9313E93124F3B0EF8BBEAD61400D`.
Both PowerShell guards accepted the rehearsal fixture and each
rejected eight altered receipts, including a changed fill
timestamp in both replay and durable results. The seal-only
launcher wrote two matching receipts. Its verification SHA-256
is `6AD2975D0B4ED08D7EBE5C001F1BEBE4790605827DCEABE489C032AD244AAC9E`.

Java and stopped-cluster preflight passed with zero starts,
password reads or JDBC connections. The protected 5432 process
and listeners matched. All 240 sealed artifact hashes and 1,050
prior evidence hashes matched. 55442 stayed stopped with the
readback control-file hash. The last verified durable state is
revision 11 with the unfilled reservation. The fill packet awaits
approval for one synthetic write cycle.

##### Approved fourth-session INFY paper fill (10 December 2026)

One owner run filled the retained INFY buy reservation on disposable
55442. Fresh read-only JDBC verification matched the sealed
rehearsal. The fill `fc45d0d1-1932-3872-a9de-db799a75d596` recorded one unit
at 100 with a charge of 1 at `2026-12-02T03:50:02Z`.
Risk advanced from revision 11 to 12. The position held one INFY
unit and the reservation was consumed. The ledger had seven
fills, 14 journal entries and three unchanged dated EOD proofs.
Cash was 99,893 and all three JDBC connections closed.

The launcher and recorder both exited 0. The saved launcher
start and exit SHA-256 values are
`879B3D6C49DFD5D2DB26A41EC8F0EE3B654C2546CC6DD87958DC6B5CF1CDC170` and
`DCD47ED1B2AA056D53C835751EF0984BF809E53235908BF4D457EE41657D4A94`.
The exit receipt linked both recorder receipts, and the recorder
exit linked the confirmed cycle and workflow. Their SHA-256 values
are `2AE5C1C3BE4977FC086DF931E9EB072A8EA6C75C7A545960912680BF0C4F3DF4` and
`4BF4D578859302009D6751EA3916C722311180B0EE1AA875B5102B1173B61590`.

One startup, workflow and shutdown were recorded with
`VERIFIED_CLEAN`. Passive checks confirmed stopped 55442,
the same protected 5432 process and listeners, all 240 artifact
hashes, and all 1,050 prior evidence hashes. The retained 55442
control-file SHA-256 after shutdown is
`A7F9A9913C3C7CD47501A521D707D5907E4163352DE7E2CA8C021C1A7CAB1028`.
There were zero retries, Kite calls, broker requests or ticket
polls, and live trading stayed disabled.

##### Fourth-session INFY fill readback (10 December 2026)

The sealed readback packet is `target/paper-durable-infy-fourth-session-fill-readback-55442-20261210`.
Its manifest SHA-256 is
`CBEC85B480E51004C15CD67F6E1BB77C4C7CC2E32182DEEA6E4F1941FEF64985`.
The packet binds the prior fill and postmaster receipts and checks
a fresh postmaster and one read-only transaction on 55442. Both
PowerShell guards accepted the offline fixture and each rejected
nine altered receipts. Preflight used zero database starts and JDBC
connections. The seal-only launcher verified both offline receipts.
Its verification SHA-256 is
`0971925EA0D526A7F91884FF526353CCF599E42EC5A6FCD43023FB2F8B62B715`.

The one-time owner command was issued. The bounded receipt watch
ended with neither launcher receipt and no recorder, workflow or
cycle receipt. 55442 was stopped with the prior fill control-file
hash, the protected 5432 process and listeners matched, and all 231
artifact hashes and 1,099 prior evidence hashes matched.

The read-only restart remains unverified. The preceding fill cycle
is the latest durable evidence for revision 12 and one open INFY
unit. Verify the saved readback receipt chain if the original result
becomes available.

The owner reported `INFY_FOURTH_SESSION_FILL_READBACK_HISTORY: NO_MATCH`
from the original PowerShell session. The preceding passive snapshot
found no runtime receipts or matching active process. It confirmed
stopped 55442 with the prior fill control-file hash, the same protected
5432 process and listeners, and all 1,099 prior evidence hashes.
The owner then reported
`INFY_FOURTH_SESSION_FILL_READBACK_SAVED_HISTORY: NO_MATCH`.
Neither PowerShell history source contained a matching launch.
The readback remains unverified.

Close the investigation and retain the sealed packet and its evidence.
Reopen it if a fixed result from the original console or a durable
readback receipt surfaces. The preceding fill remains the latest
durable evidence for revision 12 and one open INFY unit.

##### Fourth-session INFY fill readback R2 offline (10 December 2026)

R2 binds the verified synthetic fill and checks revision 12, one
open INFY unit, zero reservations, seven fills, 14 journal entries
and three unchanged dated EOD proofs through a fresh read-only
transaction. Both PowerShell guards accepted the expected fixture
and each rejected 11 receipt alterations, including a changed
recovered revision and a changed open-unit count.

The fresh packet is `target/paper-durable-infy-fourth-session-fill-readback-55442-20261210-r2`.
Its seal SHA-256 is
`0C342B3D54820C594F9D9395D966B42D4A3CF9A70EC10E29F25F60A7897EAACC`.
The R2 seal-only launcher wrote two receipts whose hashes matched
the console markers and linked one successful recorder exit. Its
verification SHA-256 is
`D0F6C7064332A6F1979E003637472CDEBE14BC7D18D063CF4943929C13590F1C`.
Java and runner preflight passed with zero database starts,
password reads, JDBC connections or SQL writes.

55442 remained stopped with the prior fill's control-file hash.
The protected 5432 process and listeners, 231 artifact hashes,
and 1,127 prior evidence hashes matched. The evidence includes
all 28 files in the unverified predecessor packet. Both packets'
runtime receipt directories remained empty. R2 stopped before
startup and awaits separate approval for a read-only restart.

##### Approved R2 fill readback timed out before startup (10 December 2026)

The approved owner launch reached the masked password prompt
after readiness was confirmed. The password timer expired
with `LOCAL_PASSWORD_TIMEOUT`. The launcher exited 2 and the
cycle recorded `NO_START`, with zero startup, workflow,
shutdown or JDBC attempts and zero SQL writes.

Both saved launcher receipts matched the owner console SHA-256
values `C0BEAA01FC5D2DF29066C79EA740944467AA01DB5A24390F3E005FD55A03B876` and
`DD8BA1EB26B3FB5583C43977B8D96E71B3B0B368BF56D21AA59D844F85669E62`.
The exit linked the recorder receipts, and the recorder exit
linked the saved cycle. The cycle matched the timeout workflow.

Passive checks confirmed 55442 was still stopped with the prior
fill control-file hash. The protected 5432 process and listeners,
231 sealed artifacts and 1,127 prior evidence hashes matched.
The R2 attempt is closed with durable readback unverified. Revision 12
and one open INFY unit remain verified by the preceding fill cycle.
There were zero retries, Kite calls or ticket polls, and live
trading stayed disabled.

##### Fourth-session INFY fill readback R3 offline (10 December 2026)

R2 reached its masked password prompt after readiness and expired
before startup. R3 keeps one masked password read after the 60-second
readiness gate. It allows 150 seconds for password entry, up from 90,
and 165 seconds for the parent wait, up from 105. Offline tests with
synthetic input verified the timing, one successful prompt, rejection
before prompting on invalid readiness, timeout rejection and wiping
late input.

The fresh packet is `target/paper-durable-infy-fourth-session-fill-readback-55442-20261210-r3`.
Its manifest SHA-256 is
`998ABFB4AE27A1982E0A71129404DEA10F672926A4D677A230EAAAEC98DE7C11`.
The password test report SHA-256 is
`54B38B032F1AD9F4B1B8C646ED60877809178795E7395DDCE89482BF937B40CB`.
The R3 seal-only launcher produced both matching receipts. Its
verification SHA-256 is
`1CB2D7707D724E1517B3DF271197833F6EF60E5C93C4CF50D171003D8CC5F8CA`.

The readback keeps exact checks for revision 12, one open INFY
unit, seven fills, 14 journal entries, and all three dated EOD
proofs. Both offline receipt guards accepted the fixture and each
rejected 11 mutations. Java and runner preflight recorded zero
database starts, password reads, JDBC connections and SQL writes.

55442 stayed stopped. The protected 5432 process and listeners,
234 sealed artifacts and 1,163 prior evidence hashes matched,
including all 36 R2 files. R3 runtime receipt directories stayed
empty. A single read-only restart awaits separate approval.

##### R3 owner command and receipt watch (10 December 2026)

The one-time owner command was issued after the fresh seal and
stopped-cluster checks passed. The bounded receipt watch found
neither launcher receipt and no recorder, workflow or cycle
receipt. R3 execution and durable readback remain unverified.
Passive checks confirmed stopped 55442 with the prior fill
control-file hash, unchanged protected 5432 process and listeners,
and all 234 sealed artifacts and 1,163 prior evidence hashes.

The preceding fill remains the latest durable evidence for
revision 12 and one open INFY unit. After the owner returned to the
PowerShell prompt, a single passive check found no runtime receipt
or matching active R3 process. 55442 was stopped with the same
control-file hash. The protected 5432 process and listeners and
all 1,163 prior evidence hashes matched the baseline.

The owner reported both
`INFY_FOURTH_SESSION_FILL_READBACK_R3_HISTORY: NO_MATCH` and
`INFY_FOURTH_SESSION_FILL_READBACK_R3_SAVED_HISTORY: NO_MATCH`.
Close the launch investigation with R3 readback unverified and
retain the sealed packet and its evidence. Reopen if a fixed result
from the original console or a durable R3 runtime receipt surfaces.

##### Fourth-session INFY fill readback R4 offline handoff (10 December 2026)

R4 keeps the revision 12, one-open-unit readback and the
150-second masked password window. The new `VerifyOwnerHandoff`
mode checks the original interactive console and dispatches
the recorder in `VerifySealOnly` mode. It writes a separate
receipt pair and leaves the runtime receipt directories empty.
Offline routing, password, and receipt guard tests passed.

The fresh packet is `target/paper-durable-infy-fourth-session-fill-readback-55442-20261210-r4`.
Its manifest SHA-256 is
`9C15BBE68A24761670F0EA1B9A203ED85D19B5AD5BA27EBFE760B18869DEED68`.
Java and stopped-cluster preflight passed. The local seal-only
test wrote both offline launcher receipts with verification
SHA-256 `2D2C133FF6482EAA7934BF296848DF7634EA4AE447C4C793078BBE5C37D6B32A`.

The owner-console handoff exited 0 with one identity-verified
recorder child in the same session. The saved start and exit
receipts matched the console SHA-256 values `ED88379E6F160907F06129AF44A3CC1DFEFB9843559E79AD1AC2CB6D3876CA13` and
`5E88CE586EFA77146B0C83BF7BCD817B3F34EC6CADC68AA7208814110E426ACB`.
The recorder ran in seal-only mode. 55442 stayed stopped, the
protected 5432 process and listeners matched, and all 236
sealed artifacts and 1,194 prior evidence hashes matched.
R3 remains unverified. R4 readback execution awaits a separate
approval for one read-only restart.

##### Approved R4 fill readback (10 December 2026)

One read-only restart of disposable 55442 verified the same
fourth-session INFY fill `fc45d0d1-1932-3872-a9de-db799a75d596`
on a fresh postmaster. The durable state matched the fill at
risk revision 12 with one INFY unit open, zero reservations,
seven fills, 14 journal entries and three dated EOD proofs.
The journal and reconciliation hashes matched the fill.
One JDBC connection opened and closed, and the workflow recorded
zero SQL writes.

The saved launcher start and exit receipts matched the console hashes
`D160B89D9911D1537C07A138873938F75C575B3B7B432BF4633CE2236ECC4033` and
`531E838B26D5A7D56C12FCD076EF9D40F0BDF78FE305F8527777C480CB651DAA`.
The exit linked the original recorder receipts and the recorder
exit linked the verified cycle. The cycle and workflow SHA-256
values are `F5944A8E43CE62420B2053F0FB19A44BEA1008163DB5732D4F2C165D5D2022BE`
and `2C82937E90A213BF55C8792B68D0449174228C50726F3B345F0B9DFAF823E546`.
The launcher and recorder both exited 0. The offline owner handoff
receipt hashes still matched.

The cycle recorded one startup, workflow and shutdown with
`VERIFIED_CLEAN`. Passive checks confirmed stopped 55442 and
the same protected 5432 process and listeners. All 236 artifact
hashes and 1,194 prior evidence hashes matched. The retained
55442 control-file SHA-256 after this restart is
`E984E6A68301D87C1036C078562423A9452A76485A49D514A6F16F08A8C0DDA6`.
There were zero retries, Kite calls or ticket polls, and live
trading stayed disabled.

#### Fourth-session reducing-only INFY exit offline (10 December 2026)

The fresh packet binds the verified R4 readback at revision 12
with one open INFY unit. The synthetic rehearsal admitted one
reducing SELL and applied one fill at 100 with a charge of 1 at
`2026-12-02T09:40:01Z`. It advanced risk to revision 13 and
left a flat ledger with zero reservations, eight fills, and
16 journal entries. Cash was 99,992 and realized net P&L
was minus 8. All three dated EOD proofs matched the baseline.
The fourth-session EOD close remains a separate step.

The packet is `target/paper-durable-infy-fourth-session-exit-55442-20261210`.
Its seal SHA-256 is
`A025BC7CA4C6FB32E65C959675E11D47F8756E67B0E019E05B0F5028298855E4`.
The offline result SHA-256 is
`BE447FA01C09320CE0ABBA6205D5A66F749C26DD0521A6A21D3BADAFE242CFC8`
and the synthetic exit fill ID is `328b2824-148e-30e6-b45b-964792587d09`.
The rehearsal rejected a duplicate exit. Both receipt guards
accepted the expected fixture and each rejected 11 alterations.
Launcher routing tests confirmed the optional owner handoff mode
dispatches the recorder in seal-only mode.

Java and stopped-cluster preflight passed with zero starts,
password reads or JDBC connections. The seal-only launcher wrote
both receipts with matching console hashes. Its verification
SHA-256 is `22C7CAE3E14D4967C54FC5A2CC2DCBB6C6B39E434DCA851A462A23F096E543B4`.
The protected 5432 process and listeners, all 249 sealed artifacts
and 1,241 prior evidence hashes matched. 55442 stayed stopped with
the R4 control-file hash. The durable ledger remains at revision 12
with one open INFY unit. A single synthetic exit write cycle
awaits approval.

##### Approved fourth-session reducing-only INFY exit (10 December 2026)

One owner run applied a reducing SELL on disposable 55442.
The durable read proved fill `328b2824-148e-30e6-b45b-964792587d09`
closed the last INFY unit at 100 with a charge of 1. Risk advanced
to revision 13. Reconciliation matched the offline rehearsal with
zero open units and reservations, eight fills, 16 journal entries
and the same three dated EOD proofs. Cash was 99,992 and realized
net P&L was minus 8. The fourth-session close proof is still pending.
All three JDBC connections closed.

Both launcher and recorder exited 0. The saved launcher receipt
SHA-256 values are `B81B309B12AF38AC1013FDB00C707AA335A4C0BCA19E1368365DD0CCE8E282C5` and
`4A2BA4819BCB8D3AA6FB11B77115997BDF0665240C36CEC5D0F1CD8427F2CF90`.
The exit receipt linked the recorder receipts and the verified
cycle. The cycle and workflow SHA-256 values are
`774B27D67C94B91514851C8CA7F1DD9284179D61B03F9B3A5942EF9EBE08B8C0` and
`594ED10A536AFD0C3E35E53519F9A27B34C6225D58580A9BF2101143FB975036`.

The cycle recorded one startup, workflow and shutdown with
`VERIFIED_CLEAN`. Passive checks confirmed stopped 55442,
the same protected 5432 process and listeners, all 249 artifact
hashes and 1,241 prior evidence hashes. The retained 55442
control-file SHA-256 after shutdown is
`27DD99EAD22E2B76896538291716A92EA62BECCD7CAD70B06C19D9F2D32C741C`.
There were zero retries, Kite calls, broker requests or ticket polls,
and live trading stayed disabled.

#### Fourth-session synthetic INFY EOD close sealed offline (10 December 2026)

The offline rehearsal rebuilt the verified fourth-session exit baseline
with risk revision 13, eight fills, 16 journal entries, three dated EOD
proofs and a flat INFY ledger. It closed the synthetic 2 December session
at `2026-12-02T10:00:00Z` and advanced risk to revision 14 with the emergency
stop and risk halt active. The fourth proof matched reconciliation
`7aa0c3ee2ccd65de2972021a1564e8bd3232bcc0a98d5be93949517ec9a8331c`.
The three earlier proofs, eight fills, 16 journal entries and eight risk
receipts were preserved. The ledger had zero open units and reservations,
cash of 99,992 and realized net P&L of minus 8.

The offline rehearsal rejected a premature close and a close with an open
position. A repeated close returned the same proof and left the ledger and
risk revision unchanged. The offline rehearsal receipt SHA-256 is
`D4D361DC94805A2DA0ACFE1682BA14755F4DEC80117A5A9D3F37636E23402180`.
The runner and recorder both accepted the valid
receipt and rejected 16 altered receipts each, including changes to the
close timestamp, fill count, ledger state and proof hashes.

The new packet at
`target/paper-durable-infy-fourth-session-eod-55442-20261210/`
is sealed with manifest SHA-256 `D93CEBB49EA0B305E43BD07E9B30665A05694A075D94EA22E822C7A689D48667`. Java and PowerShell preflight
passed. The offline launcher start and exit receipts matched the saved
digests `0DBA7E191BEEF448A1BDADC720742A2E87C27B454EFF971A280FBFBCA8F1BCD5`
and `9F34D39C7FE56288979E49BBECC7A7E1062054D5E388464460AC2E016512B4E1`, and the recorder verified the seal.

Passive checks matched the protected 5432 processes and listeners and
all 255 sealed artifact hashes and 1,297 prior evidence hashes. Disposable 55442 remained stopped with
an unchanged control file. Preparation recorded no database startup,
JDBC connections, retries, Kite calls, polling or live trading.
The last durable state is still revision 13 with three proofs. The
fourth close is pending one approved synthetic 55442 cycle.

#### Fourth-session INFY EOD stopped at the local password gate (10 December 2026)

The owner launcher and recorder completed one attempt. Readiness was
confirmed and the single masked prompt returned `PASSWORD_FORMAT`.
The Java worker exited 2 before PostgreSQL startup or authentication.
The password format validator matches the one used by the successful
fourth-session exit. The receipt reports the stage and a generic format code.

The saved launcher start and exit SHA-256 values matched the console
digests `6FB1467A1D54A7A54F2B67181EAAFE1DDA86D38EECB982B1CA05F4DF015DD54F`
and `60D89304F0F3DA361A3417A54CD26DE4026634EB1A23945061D7E0729690B64D`.
The launcher bound both recorder receipts, and the owner-exit receipt
bound cycle SHA-256 `091D4924DC1077E3E44FB7718532F50AC7DE803155A85796C95B1ED97D0A10EE`.
The saved workflow SHA-256 is
`97937BD4DB0531FA085D5EA1CC874FB94EC7DE5D458466E42DDFA4DC87D7CA49`.

The cycle recorded zero startup attempts, workflow attempts, shutdown
attempts and JDBC connections, with shutdown status `NO_START`.
Passive checks confirmed 55442 was stopped with the preflight control
hash, the protected 5432 process and listeners matched, and all 255
sealed artifacts and 1,297 prior evidence files matched their hashes.
There were zero retries, Kite calls or ticket polls, and live trading
stayed disabled.

The fourth close is still pending. The last verified durable state is
revision 13 with three EOD proofs, eight fills, 16 journal entries and a
flat INFY ledger. The attempted packet and its receipts are retained.

#### Fourth-session INFY EOD R2 sealed offline (10 December 2026)

A fresh R2 packet binds the previous `PASSWORD_FORMAT` failure receipts and
the verified revision 13 exit baseline. The password validation rules are
the same as the successful exit. The readiness and masked-password
instructions now distinguish the two prompts and specify entering the
retained administrator password once within 150 seconds.

The exact compiled Java gate passed synthetic tests. Two invalid readiness
receipts were denied before the timer, three valid inputs received exactly
one masked read each, and seven malformed inputs were rejected and their
buffers cleared. The gate also distinguished EOF. The test receipt SHA-256
is `C855C832D3B44BC8BADFABF4D067D770C1FBD54C175904B56237FB84A21F8D2C`.

The in-memory close reproduced the sealed projection for the 2 December
10:00 UTC close. It advanced the simulated risk revision to 14 with four
dated proofs, eight unchanged fills, 16 unchanged journal entries, and a
flat INFY ledger. Both PowerShell receipt guards again rejected all 16
mutations. Java and PowerShell preflight passed.

The packet at
`target/paper-durable-infy-fourth-session-eod-55442-20261210-r2/`
has manifest SHA-256 `2597D0C5AF2EAD195B33C1846C1B16982F91FC54B1A93F35CC360B4ED170EA21`.
Offline launcher start and exit digests were
`79EC8198A8916301F18C5700E3947355FA9866D96EB60BF94B5718E20CB328C8` and
`3FC31B59D877F188633B7E3DCB1CF09608BFD0272D96F527A8F12B057A653AD9`.

Passive checks verified all 255 sealed artifacts, 1,347 prior evidence files,
and the protected 5432 service and listeners. Disposable 55442 remained
stopped with its prior control hash. The sealed preparation recorded zero
database startups, JDBC connections, retries, Kite calls, or ticket polls.
Live trading stayed disabled. The durable fourth close awaits an approved
R2 cycle.

#### Fourth-session INFY EOD R2 rebound to the installed runtime (11 December 2026)

The PowerShell package update removed the original R2 launcher path before
an owner run. The installed PowerShell executable and three dialog
dependencies matched all four sealed SHA-256 hashes. A fresh R2 packet at
`target/paper-durable-infy-fourth-session-eod-55442-20261211-r2-rebound/` binds those same binaries at their current paths. The Java
workflow and password validation rules were preserved.

The new manifest SHA-256 is `B8E0DA0B460756C42C2BAB8763E0969CEE9DF5CC2CCAF821DFC6330C87E1F37A`. Java preflight, PowerShell
preflight, all 16 receipt guard mutations, and the synthetic password gate
passed. The offline launcher start and exit hashes were
`9E7A73A8AD453F0BFAA9BCFD41B6CE955B7308FFE00167FFF75307711C086BFE` and
`E56C43D4972482F95D47EBAFB66823228F2C0F42F41BA4FF9502CC9840E99040`. The rebind verified all 255
sealed files and 1,389 prior evidence files,
including the 42 files in the original R2 packet. The protected 5432
service and the stopped 55442 cluster matched their preflight baselines.

#### Fourth-session INFY EOD R2 close verified on 55442 (11 December 2026)

The owner executed one synthetic close. A fresh JDBC readback verified
the four dated EOD proofs for 27 November, 30 November, 1 December and
2 December. The close at `2026-12-02T10:00:00Z` added one proof at
ledger revision 16 and advanced risk revision 13 to 14 with the halt
and emergency stop set. The new proof matched reconciliation
`7aa0c3ee2ccd65de2972021a1564e8bd3232bcc0a98d5be93949517ec9a8331c`.
The prior three proofs, eight fills, 16 journal entries and existing
risk and signal receipts matched the verified exit baseline. INFY had
zero open units and zero reservations.

Both launcher receipts matched the console SHA-256 digests
`8277A8BFCA1E884F9BEDAEF75043B34BF60CB67B10DA2DE8BB588DE04C50E0D5` and
`8332BE74E4162FDF375DD90AC9841635D3EACD27ACBEA4B755A8961569672AEE`.
The owner-exit receipt bound the saved cycle digest
`4B3889F376E6DA71964E56BCDA1E9A37130B61AC3333B71F1E07760B0ECBB59D`.
The durable workflow SHA-256 is
`3CD11F3CC20D65C35A4DF5F8AE830F4AD65205F8B0B4F5A9D06B3E501B023B1F`.

There was one startup, one workflow and one shutdown with
`VERIFIED_CLEAN`. All three JDBC connections closed. The passive
post-run check confirmed 55442 was stopped and retained control
SHA-256 `03889856A0090B67ED666E4EF21B68FFA9B75FE6ABB10568D1ACCD6982A8FA65`.
Protected 5432 and its listeners were preserved. All 255 sealed
artifacts and 1,389 prior evidence files matched their content hashes.
The cycle recorded zero retries, Kite calls, broker requests and
ticket polls, and live trading stayed disabled.

#### Fourth-session INFY EOD read-only restart on 55442 (11 December 2026)

The sealed packet at
`target/paper-durable-infy-fourth-session-eod-readback-55442-20261211/`
binds the verified R2 close receipts and stopped-cluster control metadata.
Its manifest SHA-256 is `89849583A8FA0FA3228929D951DFA4CF73A48F819305C708E0288D0A92650965`.
The offline runner and recorder accepted the saved closure projection
and rejected all 16 altered fixtures. Preflight verified the read-only
startup options and the launcher seal receipts without a database startup.
The offline launcher digests were
`5B6CC487A98C7300ED7A4F6E6A638F9891BAFDFEC60FC0DDDF7E65A3CA9281FC` and
`8B640C1149B6E8BC0F2A8224CDD7C222077348CAEBF792F8202229D2DDB5CFE9`.

The owner ran one restart. The server default and the sole JDBC
transaction were read-only. The connection closed and the verifier
recorded zero SQL writes. Fresh readback matched risk revision 14, the
proofs dated 27 November, 30 November, 1 December and 2 December,
eight unchanged fills, and 16 unchanged journal entries. The INFY
ledger was flat with zero open units and reservations. The fourth
proof and reconciliation hash both matched
`7aa0c3ee2ccd65de2972021a1564e8bd3232bcc0a98d5be93949517ec9a8331c`.

The saved launcher start and exit digests matched the owner console
`ED2BDFC5EB07EE224BFFF80757C09A2B8500BEA549CAE0FD8620258A51F66AFF` and
`3BF85CCC27DE1DDDAA6628EBDB1198C4A3847575A35C9E0FE1373CA05A428FA8`.
The recorder chain bound cycle digest
`981B5D84C0B2EBCEAF96B52B99CEC84E7F707D333CEFB09CA82034797FBBF076`
and the workflow SHA-256 is
`7DC19DD0A2BEDE2488605A33146C955DD27C45F1BEFD7BADC86C9DF9B1C1204B`.

The cycle recorded one startup, workflow and shutdown with
`VERIFIED_CLEAN`. The passive check confirmed stopped 55442 with
control SHA-256 `47F9506724766865519EC3464567F278794F9C98F7C25702B7086EC8BA3A2E45`.
Protected 5432, its listeners, all 244 sealed artifacts, and 1,443
prior evidence files verified. The cycle recorded zero retries, Kite
calls or ticket polls, and live trading stayed disabled.

#### Fourth-session INFY exit and EOD close replayed offline (11 December 2026)

The in-memory replay rebuilt the exact ledger from the verified exit,
EOD close, and revision 14 readback receipts. It repeated the saved exit
admission and fill, then repeated the close for 2 December. The services
returned the original exit risk receipt, fill at journal sequence 16, and
close proof at proof revision 0. A changed charge under the same fill key
was rejected. The replay used the normal paper services with mutations
blocked on the replay account.

The resulting ledger matched the baseline with eight fills, 16 journal
entries, four proofs dated 27 November through 2 December, risk revision 14,
and zero open units or reservations. No fills, journal entries or proofs
were added. The journal and reconciliation hashes, all four proof hashes,
and risk and signal receipts matched the original values.

The receipt at
`target/paper-durable-infy-fourth-session-exit-eod-replay-offline-20261211/offline-result.json`
has SHA-256 `D3A653B83DC9CA4B715112DBD5C81590F87F14F857D81C7CD2FB3BFD4994B564`.
Pre- and post-replay passive checks matched protected 5432, its listeners,
and the control hash of stopped 55442. All 1,484
prior evidence files and 244 prior sealed artifacts verified.
The offline replay recorded zero database startups, JDBC connections,
Kite calls, broker requests or ticket polls, and live trading stayed disabled.

#### Fourth-session INFY exit and EOD replay sealed for 55442 (11 December 2026)

The packet at `target/paper-durable-infy-fourth-session-exit-eod-replay-55442-20261211/`
binds the exact prior readback and published in-memory replay. Its
manifest SHA-256 is `AA4EB8B71F465949D949F83587E204B90E4094161DB6B316E7C0EADA99750EB3`.
Preflight verified the read-only startup options and stopped cluster
with zero database startups. The runner and recorder accepted the
exact fixture and rejected all 17 altered receipts.
The offline launcher SHA-256 values were
`F9C5EFF0CAD850C8380C124C3F3BA4EE80874CCE905640286974E82B3C4C1B00` and
`EBB78A483EADF128419A077935A45DECF518596E60566E54CA2202A39F477DB7`.

The packet is ready for the authorized single owner run. The offline
checks verified 255 sealed artifacts and 1,495
prior evidence hashes. The stopped 55442 control file and protected 5432
matched the saved readback baseline. At the execution receipt check,
the launcher, recorder, and workflow receipts were absent. The 55442
replay and its shutdown are pending verification.

#### Reported fourth-session INFY replay launch remains unverified (11 December 2026)

The owner reported one launch. A single passive check found the sealed
packet's execution launcher and recorder receipts absent. The admission,
postmaster, workflow, cycle, and server log files were also absent.
The owner reported an idle PowerShell prompt with no fixed result.
The original console session history and the available saved PowerShell
history both returned NO_MATCH for the replay launch.
The saved launcher receipts belong to the earlier `VerifySealOnly` run.

The 55442 cluster was stopped with the same control SHA-256
`47F9506724766865519EC3464567F278794F9C98F7C25702B7086EC8BA3A2E45`.
The protected 5432 service and listeners, all 255 sealed artifacts,
and 1,495 prior evidence hashes matched their baselines.
The in-memory replay remains verified. The 55442 duplicate counts and
clean shutdown remain unverified.
The latest verified durable state is revision 14 with eight fills,
16 journal entries, four EOD proofs, and a flat ledger.

#### Fourth-session INFY exit and EOD replay R2 sealed offline (11 December 2026)

The new R2 packet at `target/paper-durable-infy-fourth-session-exit-eod-replay-55442-20261211-r2/`
binds the verified revision 14 readback and the published offline replay.
Its manifest SHA-256 is `1DCD983395462B0472FB8CB9EA37586FD6FC75267858964B74651B53EE8DC65B`.
R2 records the launch start before checking the interactive console.
A redirected owner-handoff test returned a linked rejection pair and
started zero recorder processes. The runner and recorder guards accepted
the exact snapshots and rejected all 17 altered receipts.

The newly compiled in-memory replay matched the published projection.
The INFY ledger stayed flat at revision 14 with eight fills, 16 journal
entries, and four dated EOD proofs. The exit admission, fill, and close
replays added zero fills, journal entries, or proofs.

The actual R2 seal-only launch produced both saved receipts with
SHA-256 values `410385859D169AE43DD19CE1F8B8284E320CC11101C79E546568B78C4292D34C` and
`21B49921473B583A1D048E46D324FAB0795E5081C82536C0C2126F8A68016A95`.
The launcher bound the receipt pair and verified the exit of one
seal-only recorder. Java and PowerShell preflight passed with zero
database startups, password reads, JDBC connections or SQL writes.
The R2 runtime receipt directories are empty.

The stopped 55442 control hash and protected 5432 process and listeners
matched the prior baseline. All 255 sealed artifacts and
1,530 prior evidence hashes matched, including the R1 packet.
Preparation stopped before database startup. The offline replay recorded
zero Kite calls and ticket polls, and live trading stayed disabled.

#### Fourth-session INFY exit and EOD replay R2 verified on 55442 (11 December 2026)

The owner ran the sealed R2 cycle once. The exit admission, fill, and
2 December close replay returned their original results, with zero new
fills, journal entries, or proofs. The ledger stayed flat at risk
revision 14 with eight fills, 16 journal entries, four dated EOD proofs,
and zero reservations. The verification matched the saved readback and
the offline replay, including all four proof hashes, the journal hash,
and the reconciliation hash. A changed charge under the same fill key
was rejected.

The saved launcher start digest matched the console
`5A4094D0EA312B7F71AB86FE8A0994B6CC0F1B616FE367604BE63C7CF2F20142`.
The console transcript cut off the final launcher line. The saved launcher
exit receipt linked the start and recorder records, with SHA-256
`B4EFF92DC59A5A9F66E9D995B5F675C3350DF4D17C58C5A0081A992F9814C241`.
The recorder bound cycle SHA-256
`096EA9AAC916569E9EEE4E32D7A2FB1D8FCBD065A5AE92D455608E856A18DF2A`
and the saved workflow SHA-256 is
`02009BE49A5E9BC9730A1EA1CE741C9843994ACAC35CAD416838FF7277406A46`.

The cycle recorded one startup, replay, and shutdown with
`VERIFIED_CLEAN`. The sole JDBC transaction was read-only, the client
closed, and the verifier recorded zero SQL writes. Passive metadata
confirmed stopped 55442 with control SHA-256
`748A138E28D4BAB7854555556D72F15B4149B179F8FFA162C95793440670B03C`.
The protected 5432 service and listeners, all 255 sealed artifacts, and
1,530 prior evidence files verified. There were zero retries, Kite calls,
or ticket polls, and live trading stayed disabled.

#### Fourth-session INFY post-replay read-only restart on 55442 (11 December 2026)

The sealed readback packet at `target/paper-durable-infy-fourth-session-exit-eod-replay-readback-55442-20261211/`
verified the saved R2 replay and its zero duplicate counts before checking
the retained ledger. The manifest SHA-256 is `49F8739AB022EADE68F44039D6616468857776F24EAA979E15A7F6239823AB0E`.
Offline preflight confirmed the read-only startup options and the recorder
accepted the exact durable fixture while rejecting all 17 altered results.
The offline launcher receipt digests were
`EC459B8848C667C381A968B2596CF4E7B77666D9A7834C276B0982AD8BD7FA35` and
`CD8DB18A83C09DC79DEC22325EF67F2A839A17EF98A35D5CC9F591EF31078EAB`.

One fresh postmaster and one read-only JDBC transaction verified the
durable ledger after the replay. Risk revision 14, eight fills, 16
journal entries, and all four dated proofs matched the R2 state.
The INFY ledger had zero open units and reservations. Its journal and
reconciliation hashes matched, with fourth proof SHA-256
`7aa0c3ee2ccd65de2972021a1564e8bd3232bcc0a98d5be93949517ec9a8331c`.
The connection closed and the verifier recorded zero SQL writes.

The saved launcher start and exit digests matched the console
`E136B873EE04D8037FAAC48F720E6D0D82C8089076A0A46C657629487910A090` and
`CC7ABE27FD606880510F124D46A42FF38372F25C64BD1C3B0930D27263AA9259`.
The recorder bound cycle SHA-256
`08A0C76A374563D4FD11CE86BD46AB3331479768049B36CF0BE718E58E4D07D7`.
The saved workflow SHA-256 is
`5A98DB02C16FD486B63054865CAEA2731A0E48CC666FBA51CF33BFE7DC8C547B`.

The cycle recorded one startup, one verification and one shutdown with
`VERIFIED_CLEAN`. The passive check confirmed stopped 55442, with control
SHA-256 `FE57944FE8D02DBAFDB861CDE78E487E310914EDD054F09677F86C41330F79B2`.
Protected 5432, its listeners, all 249 sealed artifacts, and 1,577
prior evidence files verified. There were zero retries, Kite calls and
ticket polls, and live trading stayed disabled.

#### Fifth-session INFY rollover blocked by the retained calendar (11 December 2026)

The retained fourth EOD proof and risk revision 14 bind the synthetic
calendar fingerprint
`c785dfc0f8a242a5fb83bd9469909d49518c0b61b4339b7914387b880313666f`.
The calendar ends on 2 December and returns `UNKNOWN_SESSION` for
3 December. Adding that date changes the fingerprint to
`7f7dc0d3a7e53224cf58976e999c82c4cf000b879aba70f93e1b415b7b6cde87`.
The schedule builder rejected both the unpinned date and substitution
of the old fingerprint into the extended calendar.

The offline reconstruction matched all 47 durable fields from the saved
fourth close, R2 replay, and post-replay restart. One rollover call
with the synthetic 3 December session at 03:50 UTC returned
`Paper rollover provenance mismatch` before any mutation. Risk
stayed at revision 14 with both stops set and the recovery gate closed.
All four dated proofs and the flat ledger with eight fills, 16 journal
entries, zero open units, and zero reservations matched the baseline.

The test receipt at `target/infy-fourth-proof-fifth-session-calendar-offline-20261211/offline-result.json`
has SHA-256 `74FD1E946BDDE2B73B76691649D6DC26D64953B15D7C4E8210353AE16AF1C30D`.
Passive checks verified protected 5432, the unchanged control file of
stopped 55442, all 249 prior sealed artifacts, and
1,618 prior evidence hashes. The offline check recorded zero
database startups, JDBC connections, SQL writes, Kite calls, or ticket
polls. Live trading stayed disabled.

Continuing the exact fourth proof requires a reviewed calendar
succession rule. A fresh synthetic fixture can pin all five sessions
before generating its own proofs.

#### Fresh five-session INFY fixture verified offline (11 December 2026)

The fresh synthetic S03 fixture pinned trading sessions on 27 and
30 November and 1, 2, and 3 December, with 28–29 November explicitly
closed. It pinned the calendar before account initialization with
fingerprint
`7f7dc0d3a7e53224cf58976e999c82c4cf000b879aba70f93e1b415b7b6cde87`.
The separate fixture account generated its own four dated EOD proofs
at ledger revisions 4, 8, 12, and 16.

The fifth rollover at `2026-12-03T03:50:00Z` advanced fresh risk
revision 12 to 13. The fifth-session entry probe returned
`RECOVERY_REQUIRED` and rolled back. Both stops stayed active, entry
and reduction authority stayed disabled, and the recovery epoch stayed
empty. The rollover and probe preserved the flat ledger with eight
fills, 16 journal entries, and four EOD proofs. The fourth proof and
reconciliation hash were
`182e63de9ed619edde3f89c5718b34dbf20ed7b6febc0c43071ca3c147e68e09`.

The offline receipt at `target/infy-five-session-fixture-offline-20261211/offline-result.json`
has SHA-256 `453AE0AFBA056C5220AD3816EA97C3193B912E7B29E3C19EB2E4CAA4F9808F7D`.
Passive checks matched protected 5432, stopped 55442 and its unchanged
control file, 249 prior sealed artifacts, and 1,628 prior evidence
hashes. The retained 55442 fixture remains at its verified revision 14.
The rehearsal recorded zero database starts, JDBC connections, SQL
writes, Kite calls, broker requests, or ticket polls. Live trading
stayed disabled.

#### Fresh five-session INFY packet sealed offline for 55442 (11 December 2026)

The packet targets a separate synthetic database `paper_infy_five_session_20261211`
and restricted fixture role `paper_infy_five_session_app_20261211` on disposable 55442.
It pins the five-session calendar and the verified in-memory fixture. The
rehearsal advanced risk from revision 12 to 13 and rolled back the fifth-session
entry probe after `RECOVERY_REQUIRED`. Its ledger stayed flat at eight fills and
16 journal entries with four dated EOD proofs and zero open units or reservations.
Both stops stayed active. The retained four-session fixture evidence still binds
risk revision 14.

The Java packet compiled and its sealed preflight verified the retained receipts
and startup settings without a credential prompt or JDBC connection. The runner
and recorder each rejected 22 altered receipt cases. Offline tests verified
readiness before the 150-second password timer and tested the event-driven
database readiness marker with an inert fixture. The first seal-only check
exposed an outdated recorder commit pin. Its receipts were preserved before
correcting the pin and verifying the replacement seal.

The final packet at `target/paper-durable-infy-five-session-rollover-55442-20261211`
has manifest SHA-256 `8352B5B00EF376BBD7436BA3E6449CC18743FF6CE05916B9B8305296786D9E35` across 244 artifacts.
The offline launcher start receipt SHA-256 is
`DED6E199C0E1BAEFA9B6540EF1238DEF8D1A37D62DA6DDF90D64F0E97BA0DDC1`. The exit receipt SHA-256 is
`10FB9D0AFE3E3F37765ADF020B708528E6C5BE9B9082216F0F7B95ADB09D360D` and records `SEAL_VERIFIED`, exit code 0.

Passive checks matched protected 5432, 249 prior sealed artifacts,
and 1,640 prior evidence files. The 55442 cluster stayed stopped with
control SHA-256 `FE57944FE8D02DBAFDB861CDE78E487E310914EDD054F09677F86C41330F79B2`.
The runtime receipt directories stayed empty. There were zero database starts,
real password reads, JDBC connections, Kite calls, and ticket polls. Live
trading stayed disabled. Provisioning the new fixture requires a separate
authorized owner cycle.

#### Five-session INFY provisioning stopped cleanly after readback comparison failure (11 December 2026)

One owner run used the sealed five-session packet on disposable 55442.
It created `paper_infy_five_session_20261211`, applied 13 migrations,
and seeded one synthetic account. The run accepted the local password
and closed all 58 JDBC connections. The workflow stopped at `DURABLE_READBACK`
with `INFY_FIVE_SESSION_DURABLE_RESULT`. Its durable result counters are unset
because the final comparison failed before publishing the portfolio.

The JDBC reader's value comparison completed before the owner wrapper failed.
The wrapper compared Java maps with boxed equality. The replay represented
`NewJournalEntries` and `OpenUnits` as `Long(0)` and the durable reader represented
both as `Integer(0)`. This rejected equal values at the final receipt boundary.
Fresh read-only verification of the stored revision, recovery gate, fills,
journal, and dated proofs remains pending.

An offline test reproduced the rejection with the actual in-memory fixture.
The reader's value comparison accepted both equal mixed-width fields and
rejected changed values, including a changed dated proof ledger revision.
The reproduction receipt has SHA-256
`1DF7416CD288986B659550563F95CA66B6822F6FEBB3EB817DAC152204F29760`.

Saved receipt hashes matched the owner console and bound the recorder and cycle.
The launch start SHA-256 is
`EC0065FBC75066B9531E081AE62B0F289F45B74D5959BA8A8EA37FACCB6D767D`.
The launch exit SHA-256 is
`B1C148D8192D49C75D14CCB6885E17ECEFC7D582D450623E7BAEE73DB8FA305B` and has exit code 2.
The owner exit and cycle hashes are
`CDA800F7895FF66BAEA1247D3D3C2A6A33CD7B2854649E57773BDDA188A606F3` and
`954184AE3F3A8345B099BE530BDDC3616938AD35B0455525FE96F1916076CC2F`.
The passive report SHA-256 is
`411B36B6C4352A57CCADC44393E971094E5B8913C5680633A2A70B05848AE3DE`.

The cycle verified one startup, one workflow, and one clean shutdown.
Passive checks matched protected 5432, 244 sealed artifacts, and 1,640
prior evidence files. 55442 is stopped with control SHA-256
`6981AC15C33AA64B707D5EEF4CBED9E778075C7E252D94C6DF2F73AE9A0804E8`.
The run used zero retries, Kite calls, broker requests, or ticket polls.
Live trading stayed disabled. A corrected read-only verifier can check
the database already created by this cycle.

#### Corrected five-session INFY verifier sealed for read-only 55442 readback (11 December 2026)

The new verifier uses the reader's strict value comparison at the final
receipt boundary. Equal integral Java `Long` and `Integer` values now match
for `NewJournalEntries`, `OpenUnits`, and dated ledger revisions. The actual
compiled comparator accepted 10 valid cases and rejected 40 changes to
values, types, hashes, dates or receipt keys. The comparison report
SHA-256 is `5EFE0AF34FF106C20C3835A82B3E1EBD3E21B64575385801A615D993615EAC01`.
The runner and recorder each independently rejected 22 altered receipts.

The packet targets the existing `paper_infy_five_session_20261211`
database. It requires server and transaction read-only settings, a
repeatable-read JDBC transaction, and rollback. The expected state is risk
revision 13, the `RECOVERY_REQUIRED` gate, four dated EOD proofs, eight
fills, 16 journal entries, and zero open units and reservations. These
expected values were tested offline. The stored state still needs the
separately authorized readback.

The packet at `target/paper-durable-infy-five-session-rollover-readback-55442-20261211`
has manifest SHA-256 `C70193E9D8473E6759FF1D1F3314966692929400D203BB529D11384AEFCCCF4E` across 237 artifacts.
Java preflight verified the saved provisioning evidence and numeric
comparison evidence. The sealed Windows preflight confirmed the read-only
startup options. The offline launcher start receipt SHA-256 is
`A4A793E9698DB40D3554A4DDA9A0E9DE1F33DD6C7A69C396CC6E490D0AE4CB03`. The launcher exit receipt SHA-256 is
`5E73D84AC22D480B2EDF5B9571DE8E180065D4D023513E2F1191B63F96B7CBEE` with exit code 0.

Passive checks matched protected 5432, 244 provisioning artifacts,
249 prior fourth-session readback artifacts, and 1,704 evidence files.
55442 stayed stopped with control SHA-256
`6981AC15C33AA64B707D5EEF4CBED9E778075C7E252D94C6DF2F73AE9A0804E8`.
The work stopped before startup with zero database starts, password reads,
JDBC connections, SQL writes, Kite calls or polling.

#### Five-session INFY read-only restart verified on 55442 (11 December 2026)

One approved read-only restart verified the existing
`paper_infy_five_session_20261211` fixture. Both server and transaction
read-only settings verified, and the only JDBC connection closed. The
corrected durable receipt comparison passed against the sealed fixture.

Risk stayed at revision 13. The fifth-session `RECOVERY_REQUIRED` gate
remained in force with both stops active, entry and reduction authority
disabled, and an empty recovery epoch. The readback verified the persisted
gate evidence without rerunning admission. It verified all four EOD proofs
at ledger revisions 4, 8, 12, and 16 for 27 November, 30 November,
1 December, and 2 December. The fourth proof and reconciliation hash is
`182e63de9ed619edde3f89c5718b34dbf20ed7b6febc0c43071ca3c147e68e09`.
The ledger stayed flat with eight fills, 16 journal entries, zero open
units and zero reservations. The journal hash is
`dcf7e16771419f69350621a15ce404f0e61cbd5a31e192b3d3e05c4952d74a96`.

The launch start receipt SHA-256 is
`3789EA3339DFFE36CD9F672798DF685E357029F9A07772EF9BCB5E6F995F6B28`. The launch exit SHA-256 is
`1663512424CA602EB3F98EF8F2AC9E20F228F802020E7C4ED3A06D36E0C8A516` with exit code 0.
The launcher bound both recorder receipts. The cycle SHA-256 is
`C7A5C7EDD19B337BE29FF9BC65B23E2775F6B8B45CAE4349A650582E0CE7FB60` and the saved workflow SHA-256 is
`E0FF24A89F75E7B7C4C88312A32961130DAC5E642087CA6398E66B80C2302E8E`.
The passive verification report SHA-256 is `4AA3D3FFE7D6FEECFD8E1DC53BCD1003400F2CD95D75E9EF9093662840D19BE9`.

The cycle verified one startup, one workflow, and one clean shutdown.
Passive checks matched protected 5432, 237 current sealed artifacts, and
1,704 prior evidence files. Stopped 55442 reported control SHA-256
`733906666A63A1581A6210FAFB4B08624D2F165EF356EEF70361553DA0B63CE9` after the restart.
The run recorded zero SQL writes, retries, Kite calls, or ticket polls.
Live trading stayed disabled.

#### Fifth-session INFY recovery and paper admission rehearsed offline (11 December 2026)

The in-memory rehearsal rebuilt the five-session INFY fixture and matched
the baseline from the saved 55442 readback. It used the verified calendar
and the exact S03 candidate previously held at `RECOVERY_REQUIRED`.
At `2026-12-03T03:50:01Z` explicit recovery advanced risk revision 13
to 14 and admitted the one-unit synthetic INFY buy at revision 14.

All four dated EOD proofs and eight fills were preserved. The rehearsal
added one order, one journal entry, one signal receipt and one risk receipt.
The resulting ledger had nine orders, 17 journal entries, and zero open
units. Order `fa28cb05-7a12-369a-ad68-886cbd6b4faa` reserved 101.5.
The fifth session had no close proof.

Changing a dated proof blocked recovery before mutation. A second application
was rejected with the recovered snapshot intact. In a separate synthetic
test, a forced pre-commit failure rolled back both the recovery and the
reservation and preserved the exact revision-13 snapshot.

The offline receipt at `target/infy-fifth-session-recovery-offline-20261211/offline-result.json`
has SHA-256 `728DE7D7E6206298E9C39BE3A952DBDDC2AEF5E4D98D9BBF0629C25F0F8AAD4D`. It binds readback workflow
SHA-256 `E0FF24A89F75E7B7C4C88312A32961130DAC5E642087CA6398E66B80C2302E8E`.
The passive verification SHA-256 is
`044F2209861C9A18A23B80E465F5A016D803D904CA771C0735F5ED49C43FE5B5`.
Passive checks confirmed 5432, stopped 55442 and its unchanged control
file, 237 prior sealed artifacts, and 1,747 prior evidence files.
The rehearsal used zero database starts, JDBC connections, SQL writes,
Kite calls, broker requests or ticket polls. Live trading stayed disabled.
The next step is an offline seal for a separately approved 55442 recovery.

#### Fifth-session INFY recovery packet sealed offline for 55442 (11 December 2026)

The sealed packet targets the existing `paper_infy_five_session_20261211`
fixture on disposable 55442. It binds the verified revision-13 readback and
the offline rehearsal SHA-256
`728DE7D7E6206298E9C39BE3A952DBDDC2AEF5E4D98D9BBF0629C25F0F8AAD4D`.
The compiled recovery path accepted revision 14 with one S03 INFY buy reservation
for 101.5, four preserved EOD proofs, eight unchanged fills, and zero open
units. A changed reservation failed before commit and preserved the exact
revision-13 snapshot. Durable readback checks cover the receipt identities,
the 17-entry journal, and the reservation at revision 14.

Java preflight verified the saved receipts. The durable comparison rejected
23 altered projections and three invalid JDBC modes. The PowerShell runner
and recorder each rejected 25 altered receipts. The sealed Windows preflight
confirmed the recovery startup settings against stopped-cluster metadata.

The packet at `target/paper-durable-infy-fifth-session-recovery-55442-20261211`
has manifest SHA-256 `81793ABF8ECBAD4545852B31AE7783D5CA0DFC79C14F2559635FD699983BBF5A` across 255 artifacts.
The offline launcher start receipt SHA-256 is
`D547C1F21CAEC7DEFBD7609B8C1F3FACB2713DB382F3EA0145EB02522FCB0C92`. The launcher exit receipt SHA-256 is
`8BE3AD57A913343FAA878B52945ECE0DE1CF0BC9D81B628F212F41221309FAD1` and records `SEAL_VERIFIED`, exit code 0.

Passive checks matched protected 5432, 237 prior readback artifacts,
and 1,757 prior evidence files. 55442 stayed stopped with control
SHA-256 `733906666A63A1581A6210FAFB4B08624D2F165EF356EEF70361553DA0B63CE9`.
The runtime receipt directories stayed empty. The tests used zero database
starts, password reads, JDBC connections, retries, Kite calls, or polling.
Live trading stayed disabled. Durable recovery awaits a separately approved
owner cycle on 55442.

#### Fifth-session INFY recovery packet rebound and resealed offline (11 December 2026)

The approved original launch remained unverified. The original packet had
no execution receipts and its pinned PowerShell runtime path was retired.
Passive metadata confirmed that 55442 was stopped and its control file
matched the verified revision-13 baseline.

The fresh rebound packet uses the installed PowerShell runtime
`26.1209.1414.0`. SHA-256 matched the original `pwsh.exe`, Windows Forms
and Drawing assemblies, and PowerShell Utility module manifest. The
offline guard verified both retired runtime paths against those exact
four hashes and rejected a changed expected hash.

The rebound Java preflight and compiled rehearsal passed. The rehearsal
verified risk revision 14 with one synthetic INFY buy reservation and
preserved the exact revision-13 snapshot when an altered reservation
was rejected before commit. The runner and recorder each rejected
25 altered receipts.

The fresh packet at `target/paper-durable-infy-fifth-session-recovery-55442-20261211-rebound`
has manifest SHA-256 `1581253B653D9818791D9ACE6B6E2A6C1F2393CA197D61E0F17A625A177053EF` across 256 artifacts.
The seal-only launcher start receipt SHA-256 is
`B74D379231F4610156892C41899F9202492967B7229CACD76CD95541983E07F8`. The exit receipt SHA-256 is
`64403CE499A9BC673677714B6899FF5A5E6050738D16B89FEFABE77C989F2B33` and records `SEAL_VERIFIED`, exit code 0.

The final check preserved 5432, all 49 original packet files, and
1,806 indexed evidence files. 55442 stayed stopped with control SHA-256
`733906666A63A1581A6210FAFB4B08624D2F165EF356EEF70361553DA0B63CE9`.
Both packets' runtime receipt directories stayed empty. The tests used
zero database starts, password reads, JDBC connections, retries, Kite
calls, or polling. Live trading stayed disabled.

#### Rebound fifth-session INFY recovery verified on 55442 (11 December 2026)

The single approved rebound cycle recovered `paper_infy_five_session_20261211`
from risk revision 13 to 14 at `2026-12-03T03:50:01Z`.
Fresh readback verified admission at revision 14, one `RESERVED` S03 INFY
buy for one unit, and reserved cash of 101.5. The order ID is
`fa28cb05-7a12-369a-ad68-886cbd6b4faa`.

All four dated EOD proofs and eight fills were preserved. The fifth
session has no close proof. The prior journal and receipts matched, and
the recovery admission added one journal entry to reach 17. Open
units stayed at zero.

The saved launcher start receipt SHA-256 is
`83080C6A43D3A7B16C7440B2B64BC357F7206A16774C7B29A1F097F9996FE10A`. The exit receipt SHA-256 is
`901A7E1A69E147817792D02BFAA5EB1A5D3128F22E1D8B552AAC3F1E31146754` with exit code 0.
The launcher bound both recorder receipts. The cycle receipt SHA-256 is
`ABBDA93E65D6A00244035B6267BCE947B958BA82A998571E42948B7CFB24F40C` and the saved workflow SHA-256 is
`1A4532B7094060F63366C5E484E68CF6C54676F05B7168C8D525E270F2145F56`.
The passive verification report SHA-256 is `AE5CDA4FE5F83943B76B6E7F44CB6499FA8B9EA45F88C1EEF1B0EBD03BAA7EC9`.

The cycle recorded one startup, one recovery workflow, and one verified
clean shutdown. All three JDBC connections closed. Passive checks
matched protected 5432, 256 rebound artifacts, all 49 original
packet files, and 1,806 indexed evidence files. The stopped cluster
reported control SHA-256 `BADEE0357F93EA51F2FBF8B1DD2BDE71BD50632D4D0239EDA19432A1FD684BB4`.
The run recorded zero protected cluster writes, retries, Kite calls,
or ticket polls. Live trading stayed disabled.

#### Fifth-session INFY recovery reservation verified after read-only restart (11 December 2026)

The single read-only restart on 55442 verified that risk remained at
revision 14. The existing synthetic INFY buy remained reserved for one unit
and 101.5 at admission revision 14. The order ID is `fa28cb05-7a12-369a-ad68-886cbd6b4faa`.
The 17-entry journal, eight fills, and four dated EOD proofs matched the
recovery baseline. Open units remained zero and the fifth session had
no EOD proof. All 14 signal and risk receipt digests matched.

The readback packet manifest SHA-256 is
`DE474A7CA728100AEB54EB7D23A36F0CA64B05F5A008386013DD5FE4A9F0DCCD`. The saved launcher start receipt SHA-256 is
`BE0950CBD378F08EAFBC3B922ADBFEE9B65F7D0282D81400AA751DE491873A8A`. The saved launcher exit SHA-256 is
`5ABAD8725B3C43EC8A88E89D9ED201FEA573D244582711EF3D4A004881FD12F3` with exit code 0.
The exit linked both recorder receipts. The cycle SHA-256 is
`46A39CB8A6BC73AD21718EB5E5ABD6B59CDBBEB09F52003C9DDF7AC2FB6F785C` and the saved workflow SHA-256 is
`B112756596EE51A7EF4C0F2A96B82016160565CA0EEA9B769CC5949E910B04D5`.
The passive verification report SHA-256 is `05C2E43B45DE0F522E897C6B34E115EDC6B08F15E1B47232845B9F25B6EEDC91`.

Server and transaction read-only settings verified. The only JDBC
connection closed and the cycle recorded one startup, one workflow, and
one clean shutdown. Passive checks matched protected 5432, 246 sealed
readback artifacts, 256 prior recovery artifacts, and 1,869 evidence files.
The stopped 55442 control SHA-256 is `972589AE3D860C0AB5EA3978CC130DA02FCE31C017CD68640BDC17E2F116A904`.
The run recorded zero SQL writes, retries, Kite calls, or ticket polls.
Live trading stayed disabled.

#### Fifth-session synthetic INFY fill packet sealed offline for 55442 (11 December 2026)

The packet binds the verified revision-14 reservation in
`paper_infy_five_session_20261211`. The compiled synthetic fill rehearsal
advanced risk to revision 15, consumed the reservation, and opened one
INFY unit at 100 with a charge of 1. The fill ID is
`93aafbb1-32aa-35c5-a656-5c5efe7c5b46`.

The rehearsal preserved the eight existing fills and added one fill and
one journal entry, reaching 9 fills and 18 journal entries. Reserved cash
and reservation count both reached zero. All four dated EOD proofs and
their ledger revisions matched the prior readback. The fifth session
has no close proof.

The offline fill receipt SHA-256 is `46D1E6783174668BFFB2F5EE74BB6B1F473EEC459951D39CC75D7FDC42A76180`.
The compiled test rejected an altered result before commit, rejected a
duplicate fill without mutation, and preserved the revision-14 snapshot
after an injected commit failure. The runner and recorder each rejected
33 altered receipts. Offline Java and Windows preflight passed.

The packet at `target/paper-durable-infy-fifth-session-fill-55442-20261211`
has manifest SHA-256 `CD9317E934D32F0A674D790AB2828A8898098BD5F5AAAC120FB0A5E2ABCBC570` across 249 artifacts.
The seal-only launcher start receipt SHA-256 is
`30DFA1F4D6FAF3304DB11A708743D39F61E6F864021D5315C1E411F673FD8554`. The exit receipt SHA-256 is
`9BA9A5B56DDEEF7134551E52FE565A4240DE03B8AD173BB1023DB321E37000E5` with exit code 0.

Passive checks matched protected 5432, 246 previous readback artifacts, and
1,912 prior evidence files. 55442 stayed stopped with unchanged control
SHA-256 `972589AE3D860C0AB5EA3978CC130DA02FCE31C017CD68640BDC17E2F116A904`.
The packet stopped before startup with empty runtime receipt directories.
The offline tests used zero database starts, JDBC connections, retries,
Kite calls, or ticket polls. Live trading stayed disabled.

#### Fifth-session INFY fill committed before readback label mismatch (11 December 2026)

The approved synthetic fill ran once on disposable 55442. The fill
transaction returned after commit, and the workflow then failed at
`DURABLE_READBACK` with `INFY_FIFTH_SESSION_FILL_RECOVERY_TRANSITION`.
The result receipt contains an empty durable projection. A separate
read-only check is pending for revision 15, one open unit, the consumed
reservation, and the four retained EOD proofs.

The sealed writer used recovery reference
`SYNTHETIC-INFY-FOURTH-SESSION-FILL-RECOVERY`.
The readback required `SYNTHETIC-INFY-FIFTH-SESSION-FILL-RECOVERY`.
The compiled offline reproduction confirmed the exact reference
mismatch while matching the sealed fill projection and ledger hashes.
The reproduction report SHA-256 is `8228986CFFC5241381DCC5607E337EEEB060AFFA88E758ADBB0DBD7EEBCDB9A0`.
A corrected read-only verifier can bind the actual stored reference
without changing the control record.

The saved launcher start receipt SHA-256 is
`FA145C8803C54205478268D9FBEE0B744BD378F77FE632E9377D7F6461F9C2EC`. The exit receipt SHA-256 is
`B1157321E7A590606BEDD90F36C75C795386276D9A1AF70FAFFF56366239E08E` with exit code 2.
The launcher bound both recorder receipts. The cycle SHA-256 is
`989E9ED22D59741F080D2FA246D36246066B6400520B52136D1189E5A069178D` and the workflow SHA-256 is
`BB2893B3AB1394D4BEE4D5B7F30C5693823CA4C16DDEDF2C499E666768B77809`.
The passive verification SHA-256 is `D5C206238C787EC322104A1DEDDFF2ED6CEF4D371D21F4AD2A0105F6CECEA267`.

The cycle recorded one startup, one workflow, and one clean shutdown.
All three JDBC connections closed. The passive check matched protected
5432, 249 sealed fill artifacts, and 1,912 prior evidence files.
Stopped 55442 reported control SHA-256
`8B9B96E428CFBE3E5025449A63F0D067313C0BB11D0550477A3BB43EB00A738E`.
The run recorded zero protected cluster writes, retries, Kite calls, or
ticket polls. Live trading stayed disabled.

#### Corrected fifth-session INFY fill verifier sealed offline for 55442 (11 December 2026)

The fresh read-only packet binds the exact
`SYNTHETIC-INFY-FOURTH-SESSION-FILL-RECOVERY` reference written by the
committed fill. The corrected verifier accepted that reference in the
offline storage round trip and rejected the prior `FIFTH` expectation
and two other variants. The saved fill packet remained unchanged.

Offline checks matched revision 15, one open INFY unit, the consumed
reservation, nine fills, 18 journal entries, and all four dated EOD
proofs. All 14 signal and risk receipt digests matched, and negative
tests rejected altered digests, open-unit counts, and proof dates.
The corrected reader verification SHA-256 is
`0DB59ABCD9D88759B5E57312FE77FB3566EA515614A309EACFCC5E5394E0A072`.

Java and Windows preflight passed. The offline runner and recorder
guards rejected 29 and 30 altered receipts respectively.

The packet at `target/paper-durable-infy-fifth-session-fill-readback-55442-20261211`
has manifest SHA-256 `DC35E73D25741D3001EACE5B29F5A6E5CE032C65EB6E7F2F7A315B6A27954380` across 248 artifacts.
The seal-only launcher start receipt SHA-256 is
`C86EF43156C3AEFCDDD27FBDD02E2AC91080877965D0F84BE2ECF87555C243A8`. The exit receipt SHA-256 is
`0B266D0811F0D0BAB63AE06FB241046980F712978C24FE50AF7CCC7DE2CBE03D` with exit code 0.

Passive checks matched protected 5432, 249 original fill artifacts, and
1,967 prior evidence files. 55442 stayed stopped with control SHA-256
`8B9B96E428CFBE3E5025449A63F0D067313C0BB11D0550477A3BB43EB00A738E`.
The offline work stopped before startup with empty runtime receipt
directories and zero database starts, JDBC connections, or SQL writes.
Durable state confirmation awaits a separate read-only owner cycle.

#### Fifth-session INFY fill readback rebound for 55442 (12 December 2026)

The original corrected packet stopped in preflight on
`PROTECTED_5432_IDENTITY` before any startup or password prompt. Passive
inspection matched the registered 5432 service and both loopback
listeners to new process identities. The stopped 55442 system
identifier and control-file digest matched the earlier witness.
The original manifest and its 31 packet files were preserved.

The fresh packet at `target/paper-durable-infy-fifth-session-fill-readback-55442-20261212-rebound` has manifest SHA-256
`1F69DDD8151A70853AF85CE183A30ED454D26938308A1032C689FE9F15202FB0` across 250 artifacts. Java and Windows preflight
passed with zero database starts or JDBC connections. Offline guards
accepted the verified host identity and rejected nine altered identity
fixtures. The seal-only launcher linked start SHA-256
`7B3553D6772D3FC916EB68C0036D079844B37D2849D3E03E77DF6B62253C0AFF` and exit SHA-256
`AA6D1940BC4B9F4E990B57A1197C0999AB356E0E6D2ED04F251DC6F5E7CE59D7` with exit code 0.

1,998 prior evidence files were verified against the rebound index.
The owner command was issued for one read-only cycle. The first passive
check found no saved execution start or exit receipt. After the owner
reported an idle PowerShell prompt, a metadata-only check found empty
runtime directories and no startup marker. 55442 was stopped with the
preflight control-file digest. The protected 5432 service and listeners,
both packet manifests, and the evidence index still matched.

The owner reported `INFY_FIFTH_SESSION_FILL_READBACK_REBOUND_HISTORY: NO_MATCH`
from the original console. The owner's saved PSReadLine history check
also returned `INFY_FIFTH_SESSION_FILL_READBACK_REBOUND_SAVED_HISTORY: NO_MATCH`
with `SealMatch=null`. The launch and durable readback remain unverified,
including revision 15, one open INFY unit, the consumed reservation,
the four unchanged EOD proofs, and clean shutdown of the approved cycle.

The owner ran one offline `VerifyOwnerHandoff` in the original
PowerShell console. Both saved `owner-handoff-01` receipts matched
the console hashes. The start receipt SHA-256 is
`F64B17F4F80AE468DA366583A66663DFB8FC5DF44560407DE53AFCBAF1D7A9B8`. The linked exit receipt SHA-256 is
`66443FA90FA8021CB2A120AC24B653A4FF32FD0AA42014EA209B54DF16DE1D40` with exit code 0 and stage `OWNER_HANDOFF_VERIFIED`.
Both receipts matched the rebound manifest and the verified console.
The launcher started one recorder in `VerifySealOnly`. The execution
and runtime directories stayed empty, with no database startup marker.

Passive verification matched all 250 sealed artifacts and 1,998
indexed evidence files, including the original 31 packet files. The
separate seal-only receipts matched as well. 55442 was stopped with the
preflight control-file digest. The protected 5432 service and listeners
matched their preflight identities. The handoff is verified.

After the owner approved one rebound readback, preflight again passed
and the handoff receipts matched. The owner command was issued for one
read-only cycle. The single post-approval passive snapshot found
neither execution launcher receipt. 55442 reported `shut down` with
the preflight control-file digest, and the protected 5432 service and
listener identities matched. The handoff receipts retained their
verified hashes. Revision 15, one open INFY unit, the consumed
reservation, the four unchanged EOD proofs, and clean shutdown of the
approved cycle remain unverified.

The owner subsequently reported an idle PowerShell prompt. The
passive metadata check found empty execution directories and no startup
markers. The original and rebound manifests, handoff and seal-only
receipts, and evidence index matched. 55442 was stopped with the
preflight control-file digest. The protected 5432 identities matched.

The original console's post-handoff session history returned
`INFY_FIFTH_SESSION_FILL_READBACK_REBOUND_AFTER_HANDOFF_HISTORY: NO_MATCH`
with `Found=false` and `SealMatch=null`. The readback remains unverified.
The owner's saved history check also returned
`INFY_FIFTH_SESSION_FILL_READBACK_REBOUND_AFTER_HANDOFF_SAVED_HISTORY: NO_MATCH`
with `SealMatch=null`. A static check confirmed that the sealed launcher
writes its first execution receipt before it starts the recorder. The
execution and handoff receipt directories matched the pinned owner
scope and had identical access rules. These checks leave the launch,
durable readback, and shutdown of the approved cycle unverified.

Close this attempt with the existing packet and receipts preserved.
If durable verification is pursued, prepare and verify a separate
offline readback packet with its own seal and launch receipt paths.
Stop before startup.

#### Fresh R2 fifth-session INFY fill readback sealed offline (12 December 2026)

The R2 read-only packet is at `target/paper-durable-infy-fifth-session-fill-readback-55442-20261212-r2`.
Its manifest SHA-256 is `402CFAD01B1F8699D33A7CED04178F512991E3087B001DFF97071CE3DB51A982` across 252 artifacts.
The existing rebound packet remains preserved and its readback remains
unverified. R2 has separate launch, handoff, recorder, and workflow
receipt paths and distinct console markers.

The rebuilt Java reader regression and PowerShell guards matched risk
revision 15, one open INFY unit, the consumed reservation, zero
remaining reservations and zero reserved cash. All four retained EOD
proof hashes matched for 27 November, 30 November, 1 December, and
2 December 2026 at ledger revisions 4, 8, 12, and 16. The checks
rejected 14 altered receipt digests, altered position counts and
proof dates, and 29 runner, 30 recorder, and nine host-identity
mutations. The reader verification SHA-256 is
`0DB59ABCD9D88759B5E57312FE77FB3566EA515614A309EACFCC5E5394E0A072`.

Java and Windows preflight passed with read-only startup settings.
The R2 seal-only start receipt SHA-256 is
`367F194F305D9A16AB4F9EFD1E0F38E21B538C3DCBF1E7807B11A124ABCC6675`. The linked exit receipt SHA-256 is
`67FD439BFCFFD69FB4715F2108D61E93B6D424E4BF49E20A5A56AD9C08956329` with exit code 0.
R2 execution, owner handoff, recorder, and workflow receipt directories
remain empty. This offline verification did not read retained
database state.

Passive checks matched all 2,031 indexed evidence files, including
all 33 files in the rebound packet, and the protected 5432 service
and listeners. 55442 stayed stopped with the same control-file SHA-256,
`8B9B96E428CFBE3E5025449A63F0D067313C0BB11D0550477A3BB43EB00A738E`.
The work stopped before startup with zero password reads, JDBC
connections, SQL writes, retries, Kite calls, or ticket polls. Live
trading stayed disabled.

The owner reported one R2 `VerifyOwnerHandoff` invocation. The passive
check found neither saved handoff receipt under `owner-handoff-01`.
The R2 handoff and durable readback remain unverified. The R2 seal-only
receipts and all 2,031 indexed evidence files matched, and execution
directories and startup markers remained empty. 55442 was stopped
with its preflight control-file digest, and the protected 5432 service
and listeners matched their recorded identities.

The original console's R2 handoff history check returned
`INFY_FIFTH_SESSION_FILL_READBACK_R2_OWNER_HANDOFF_HISTORY: NO_MATCH`
with `Found=false` and `SealMatch=null`. The pinned PowerShell and
launcher matched the R2 seal. The handoff receipt directory matched the
pinned owner scope and shared the seal-only directory's access rules.
The saved PSReadLine check returned
`INFY_FIFTH_SESSION_FILL_READBACK_R2_OWNER_HANDOFF_SAVED_HISTORY: NO_MATCH`
with `SealMatch=null`. Offline parsing matched the issued command's
pinned executable, launcher path, mode, and R2 seal. The launcher
writes its start receipt before dispatching the recorder. The verified
handoff route would use `VerifySealOnly` and the separate
`owner-handoff-01` receipt directory.

Close the R2 handoff investigation with the handoff and durable
readback unverified. Preserve the packet and receipts and leave 55442
stopped. The verified rebound handoff remains evidence for its own
packet. No launcher invocation or database startup was performed
during the audit.

#### Standalone INFY owner console probe verified offline (12 December 2026)

A separate probe at `target/owner-console-probe-20261212/Test-OwnerConsole.ps1`
passed preflight under the same pinned PowerShell binary as R2. The
probe SHA-256 is `1D9D5BA222073550B59539C3ABD7DC2E63BA6D46C5E24057B7B92383CA1E9C46`.
The saved `owner-probe-receipt.json` SHA-256 is
`1514F70397150E9101778CCACA6B02C9B433D422C3BDCC7F58A21434B4820BB2`.
The receipt matched the probe script and the pinned binary and recorded
an interactive Windows session with unredirected standard streams.
The owner subsequently supplied the same SHA-256 from the console.

The probe had its own one-use receipt path. The R2 packet manifest,
evidence index and seal-only receipts matched, as did the rebound
manifest. R2 handoff and execution receipt directories stayed empty.
55442 remained stopped with its preflight control-file digest.
Protected 5432 process and listener identities matched. The standalone
probe is verified from its saved receipt. The R2 handoff and durable
readback remain unverified.

#### Short-path R3 fifth-session INFY fill readback sealed offline (12 December 2026)

The printed console probe SHA-256 matched the saved receipt. R3 uses
that same pinned PowerShell binary, a shorter absolute entry point
at `target/infy-fill-r3-55442/Launch.ps1`, and separate receipt paths.
The owner handoff command is 369 characters compared with 455 for R2.
Offline parsing bound its exact executable, launcher, handoff mode,
and manifest hash without invoking that mode.

The R3 manifest SHA-256 is
`FB14BC14A62E3CB2E4D8992FBBFFDF1EF896597225E3BEFB88785708CEC9F65F` across 254 artifacts.
Java and PowerShell offline checks matched revision 15, one open
INFY unit, the consumed reservation with zero remaining reservations,
and all four unchanged EOD proof hashes. Java and Windows preflight
passed with read-only startup settings. The seal-only start receipt is
`6F110DABC2DD011E47E281A7399CB45F3F2E22DA8B747979BE64436F5314F65F`. The linked exit receipt is
`CF146BDCA16D734944C472F91BA63D70EA250C0496A1F40A694DD67036142B0E` with exit code 0.

All 2,065 indexed evidence files matched, including the standalone
probe and all 32 R2 packet files. R3 handoff, execution, recorder and
workflow receipt directories stayed empty. The protected 5432 identities
matched and 55442 stayed stopped with its preflight control-file digest.
No passwords were read and there were zero database starts, JDBC
connections, SQL writes, retries, Kite calls, or ticket polls. Live
trading stayed disabled. Durable readback remains unverified.

The short R3 command was issued to the owner for one offline
`VerifyOwnerHandoff`. The single passive check found neither saved
handoff receipt under `owner-handoff-01`. The R3 seal and evidence
index matched, and 55442 was stopped with its preflight control-file
digest. The protected 5432 identities matched. The R3 handoff and
durable readback remain unverified.

The owner reported an idle prompt. The passive metadata check found
empty R3 handoff and execution receipt directories and no startup
markers. The R3 PowerShell and launcher pins, R2 manifest, R3 seal-only
receipts, standalone probe receipt, and evidence index matched.
55442 stayed stopped with the preflight control-file digest and
protected 5432 identities matched.

The post-probe, original-console session history returned
`INFY_FIFTH_SESSION_FILL_READBACK_R3_OWNER_HANDOFF_HISTORY: NO_MATCH`
with `Found=false` and `SealMatch=null`. The handoff and readback remain
unverified. The saved PSReadLine check also returned
`INFY_FIFTH_SESSION_FILL_READBACK_R3_OWNER_HANDOFF_SAVED_HISTORY: NO_MATCH`
with `SealMatch=null`. The R3 handoff investigation is closed with
R3 and its evidence retained.

#### Argument-free R4 INFY owner handoff prepared offline (12 December 2026)

A fresh read-only packet is sealed at `target/infy-fill-r4-55442`.
Its manifest SHA-256 is
`F3D7753F397A24444D50A81906964007D6959B08FD8A09D98957F3105D2C4BE2` across 253 artifacts.
The detached owner entry point at `target/infy-handoff-r4.ps1` embeds
the final R4 seal and the pinned PowerShell and launcher. It accepts
no arguments and dispatches only `VerifyOwnerHandoff`. Its command is
251 characters. Static validation matched the exact dispatch and
child exit propagation. A test verified that an extra argument
returns exit code 2 before launcher dispatch.

The detached helper SHA-256 is
`A3CB2198E7EC0E62F4C13B0134EB3B4F4C3EA5E84C221B7240CE25C488C9FBB9`; its offline verification report SHA-256 is
`6C2EB836EA44811FC2E33385175BE83643C94D81D5EC95EE6DE60AF3EF736C75`.
Both are outside the guarded packet to preserve the manifest digest.
Preflight and offline checks matched revision 15, one open INFY unit,
a consumed reservation with zero remaining, and four unchanged EOD
proofs. The seal-only start receipt SHA-256 is
`F13D726E171B1C31E18D7DEDCCDBE17456B9D126B52D3E94D8805640D7D6A759`. The linked exit receipt SHA-256 is
`ADD352433EEFAFC3ED92D5456739BF4E89D57CB13F19A44FA2E6A474473E14CF` with exit code 0.

The R4 handoff and execution receipt paths were empty. All 2,098 indexed
evidence files matched, including all 33 R3 files. 55442 stayed stopped
with its preflight control-file digest and the protected 5432 process
and listener identities matched. The owner handoff and durable readback
remain unverified.

The initial passive check found neither saved handoff receipt. The
owner subsequently supplied the detached helper's `ENTRY_BEGIN` and
the R4 launcher start and exit lines. Both console SHA-256 values
matched the saved `owner-handoff-01` receipts. The start receipt
SHA-256 is `1ABD691538F5C755272087D20C756ECB55D71426B97E71C79BDE4F0E36DEBDC6`. The linked exit receipt SHA-256 is
`5B21878BE7D1588288566F61ACDAC9ED36940F9B56A104D2838E8834FCDC805D` with exit code 0 and stage `OWNER_HANDOFF_VERIFIED`.
Recorder PID 21616 ran once in `VerifySealOnly` and returned exit
code 0 at `SEAL_VERIFIED`.

The R4 handoff is verified. The detached helper and report, all
253 sealed artifacts, and 2,098 indexed evidence files matched,
including all 33 R3 files. R4 execution directories stayed empty.
55442 remained stopped with the preflight control-file digest, and
the protected 5432 identities matched. Preserve the verified handoff
receipts and leave 55442 stopped. The durable readback remains
unverified and requires separate approval before startup.

After the owner approved one R4 read-only readback, sealed preflight
passed and the two verified R4 handoff receipts matched. A separate
argument-free execution helper at `target/infy-readback-r4.ps1`
was audited and issued to the owner for one read-only cycle. The
helper SHA-256 is `44D4BD22A7801D7B5DA24CF46DA24F93A6EC51BBF197987D99CB79A35D93E0A7`.
It passes the fixed R4 seal, checks the saved handoff pair and the
unused execution receipt paths, and rejects extra arguments before
dispatch.

The single passive observation found neither execution launcher
receipt. 55442 was stopped with the preflight control-file digest.
The protected 5432 identities, R4 seal and index, execution helper,
and saved handoff receipts matched. Durable revision 15, one open INFY
unit, the consumed reservation, the four unchanged EOD proofs, and
clean shutdown of the approved cycle remain unverified.

The owner later reported an idle prompt. The metadata check found
empty R4 execution directories and no startup markers. The R4 seal,
R3 manifest, standalone execution helper, verified handoff pair,
seal-only receipts, and evidence index matched. 55442 was stopped and
its control-file digest and the protected 5432 identities matched
preflight.

The original console's post-handoff session history returned
`INFY_FIFTH_SESSION_FILL_READBACK_R4_EXECUTE_HISTORY: NO_MATCH`.
The saved PSReadLine check for the exact argument-free R4 execution
helper also returned
`INFY_FIFTH_SESSION_FILL_READBACK_R4_EXECUTE_SAVED_HISTORY: NO_MATCH`.
The verified R4 owner handoff and seal-only receipts remain preserved.
The approved readback, durable state, and execution shutdown remain
unverified.

Close this launch check and keep 55442 stopped. Preserve the packet,
helper, and existing receipts. Resume verification if an existing
execution receipt or fixed console error becomes available.

#### Fresh R5 fifth-session INFY fill readback sealed offline (12 December 2026)

The fresh read-only packet at `target/infy-fill-r5-55442` has manifest
SHA-256 `27EC28B5FC388F3FCD2120E4AB412FDD5F6F3FB0C55333B87B822574DEDD142C` across 254 artifacts. R5 has separate
seal-only, owner-handoff, execution, recorder and workflow receipt
paths. The argument-free `target/infy-handoff-r5.ps1` is bound to
this seal and `VerifyOwnerHandoff`. It rejected extra arguments
before dispatch. The detached helper SHA-256 is
`902347480B6684B04ED578EC90B026F47091EE08CC156A3FCB57A1E8065A8303` and its verification report SHA-256 is
`79440CF578A311C15E0671BFC355C89993ED1F8499640D4B36D59666918E69ED`.

Recompiled Java offline tests and PowerShell guards matched risk
revision 15, one open INFY unit, consumption of the reservation
with zero remaining and zero reserved cash, and all four unchanged
EOD proof hashes. The proofs are dated 27 November, 30 November,
1 December, and 2 December 2026 at ledger revisions 4, 8, 12, and 16.
The tests rejected altered receipt digests, position counts and proof
dates. Java and Windows preflight passed with read-only startup settings.

The R5 seal-only start receipt SHA-256 is
`CFD786B6F22A88FF5B028F60FB32E9D0A30259D2DB7ED93911F7CED2DF0D0272`. The linked exit receipt SHA-256 is
`BE1EC21938FAE0A5FCAF5EB92116501F2506EEB3E6BE9E73186A63A5BD3E18B0` with exit code 0.
At offline sealing, owner handoff and execution receipt paths were empty.

All 2,134 indexed evidence files matched, including the 33 R4
packet files, the verified R4 handoff and seal-only receipt pairs,
and the detached R4 helpers and report. Protected 5432 identities
matched. 55442 stayed stopped with its preflight control-file digest.
There were zero database starts, JDBC connections, password reads,
SQL writes, retries, Kite calls, or ticket polls. Live trading stayed
disabled.

The R5 owner handoff is verified from its two saved
`owner-handoff-01` receipts. The start receipt SHA-256 is
`E85C518599747F9A93F34E0FF00967F286CB8AD99CBB06E5760C2F3E4903FBD7`. The linked exit receipt SHA-256 is
`CDB96A142FD40C51DFBCBB1080DD6CCC8B438A33CEF214DC5C06AB5EDB427396` with exit code 0 and stage `OWNER_HANDOFF_VERIFIED`.
The owner-console check passed and recorder PID 24052 exited 0
after one `VerifySealOnly` invocation. The detached helper printed its
`ENTRY_BEGIN` marker, and both printed launcher hashes matched the
saved receipts.

The R5 execution, recorder, and workflow directories stayed empty.
All 254 sealed artifacts and 2,134 indexed evidence files matched,
including all 33 R4 packet files and the verified R4 handoff receipts.
55442 remained stopped with its preflight control-file digest and the
protected 5432 process and listener identities matched. The durable
readback remains unverified.

#### R5 readback owner entry prepared offline (12 December 2026)

The detached argument-free helper at `target/infy-readback-r5.ps1`
binds the sealed R5 launcher and both verified R5 owner-handoff
receipts. It checks the owner session and unused execution paths.
Before dispatch, it writes and flushes a one-use, non-secret receipt
at `target/infy-readback-r5-entry-01/entry-start.json`. The
sealed launcher retains its own separate start and exit receipts.

The helper SHA-256 is `268348A37546B8FA6AC0D8ABC402C4EC31CFC756D9F04612D6FF56681B0B27C9`.
The detached verification report SHA-256 is
`2FF2A997045DE3C381CB2D70BCC3C1FBEBB00BBC22413F1736F5A11CA26E0EB7`.
Static validation matched the exact dispatch and the ordering of its
guards. The offline test rejected an extra argument before dispatch,
and a scratch-file test rejected a second claim without changing the
first receipt.

The R5 read-only preflight passed. The R4 and R5 handoff receipts,
R5 seal and evidence index matched. The detached entry receipt and
all R5 execution receipt paths remained empty. 55442 stayed stopped.
There were zero database starts, password reads, JDBC connections,
SQL writes, retries, Kite calls, or ticket polls. Live trading stayed
disabled. The durable readback remains unverified pending separately
approved startup.

The detached passive verifier at
`target/Verify-FifthFillR5Readback-27EC28B5.ps1` is ready for a future
single receipt snapshot. Its SHA-256 is
`F9343E6D6E9846C695FFDFDA20ACF6220524933F737A24B21AE283BD0707C71F`. The offline verification report SHA-256 is
`FC4D8DE18B31029FC376EA44F9948C81EFDFD8D788C595E5DD089B593A7E138E`.

The verifier distinguishes an entry claim from a completed cycle. It
correlates the claim and launcher by the R5 and handoff pins, owner
session, and timestamps, then verifies both launcher receipts and the
recorder, workflow, and cycle evidence. A passing readback must show
a read-only connection, revision 15, one open INFY unit, the consumed
reservation, all four dated proof hashes, and clean shutdown. The
final host check verifies that 55442 is stopped and protected 5432
matches its recorded identity.

Offline tests accepted a valid synthetic entry and linked launcher,
rejected 27 altered entry or launcher cases and 6 changed durable
fields, and verified the expected offline projection. The saved R4
and R5 evidence matched. The R5 entry receipt and execution paths
remained empty and 55442 was stopped. The full verifier awaits actual
receipts, and the durable readback remains unverified.

#### R5 durable fifth-session INFY fill readback verified (12 December 2026)

The owner completed one read-only R5 startup, workflow, and shutdown
on 55442. The entry receipt SHA-256 is `A545D7BA49B8A383DEE3FBCBE81E6B247E03516FE34D3F547565B434B8FED2AB`.
The linked execution launcher receipts have SHA-256
`CFC6470C7058E9A83ABADB9F70DF31C291C1C75733454DF99A100C3AD8A1D109` (start) and
`8E9BB6FD0B48017AF74B7118C903C9474ADCB5AA100D75892607B9CC0D20F8DF` (exit).
Both were verified from disk with the recorder and the saved cycle
and workflow. The cycle SHA-256 is
`51FBAFF696BA0B6514304D1D15FC78EE58EEC659868F6419BE0339ABD554338E` and the workflow SHA-256 is
`87C90A281FF80AD7D08D7D3BD41754B9418E23012EDA2F17D65C94540B2D058B`.

The fresh PostgreSQL session confirmed risk revision 15 after 14,
one open INFY unit, the consumed reservation, zero remaining
reservations, and zero reserved cash. Nine fills and 18 journal
entries matched. All four unchanged EOD proof hashes matched for
27 and 30 November and 1 and 2 December 2026 at ledger revisions
4, 8, 12, and 16. Both read-only settings were verified. One JDBC
connection opened and closed. The cycle recorded zero SQL writes,
retries, Kite calls, and ticket polls. Live trading stayed disabled.

The first passive verifier stopped at the protected-process comparison
because Windows returned unsigned process IDs. The verifier now
normalizes those IDs to 64-bit integers before comparing their values.
The corrected verifier SHA-256 is
`F57E98DAD29C07F99CB2AC9DC71872EC7960F2F04813EFCD66AA2AF7E5104E1F` and the final saved verification SHA-256 is
`5310F586B4B73D984CE87406A4C57E5FD3C6177E10CFABFEA4AFD8A6C5012B30`. The same saved execution receipts were
verified with the correction.

The cycle ended at `VERIFIED_CLEAN`. A passive host check found 55442
stopped with system identifier `7715721541580512252` and control-file
SHA-256 `93EDF004FE5798E0C4DEE1058BEF7EBF7280546F5CB81AAFC6F014CA43C0B975`.
The protected 5432 service and listeners matched. All
254 sealed artifacts and 2,134 indexed evidence files matched,
including all 33 R4 files, the R5 handoff receipts, and the seal-only
receipts.

#### Fifth-session reducing-only INFY exit rehearsed offline (12 December 2026)

Both console launcher hashes supplied for the R5 readback matched its
saved execution receipts. The in-memory exit rehearsal bound the
verified R5 report SHA-256
`5310F586B4B73D984CE87406A4C57E5FD3C6177E10CFABFEA4AFD8A6C5012B30` and workflow SHA-256
`87C90A281FF80AD7D08D7D3BD41754B9418E23012EDA2F17D65C94540B2D058B`.

The rehearsal admitted one reducing-only synthetic SELL at 100 with a
charge of 1. The exit observation was at `2026-12-03T09:40:00Z` and
the fill was one second later. Risk revision advanced from 15 to 16.
The reconciled ledger was flat with zero reservations, 10 fills,
20 journal entries, cash 99,990, and realized net P&L of minus 10.
The first 18 journal entries and prior receipts matched. One SELL
reservation and its fill accounted for journal entries 19 and 20.
All four prior EOD proof objects and hashes matched. The fifth-session
close remains separate.

The synthetic fill ID is `85347f63-904c-3737-87a6-83bbde776f2a` and the order ID is
`f1600c43-3176-3cb4-b814-448ad374dfb0`. The offline result at
`target/infy-fifth-session-exit-offline-20261212/offline-result.json` has SHA-256
`1687FA15422F546C63979FD61A6B3ABD956ADAC347AF9A09FEE52815C25A5C09`. An injected commit failure rolled back exactly.
A second invocation of the whole rehearsal rejected the stale
revision-15 baseline and preserved the resulting snapshot.

The retained 55442 ledger remains at its last verified revision 15
with one open INFY unit. 55442 was stopped with the post-readback
control-file digest. Protected 5432, the R5 evidence, and all
2,134 indexed evidence files matched. The rehearsal used in-memory
storage and recorded zero database starts, JDBC connections, SQL
writes, broker requests, Kite calls, or ticket polls. Live trading
stayed disabled.

#### Fifth-session reducing-only INFY exit packet sealed offline (12 December 2026)

The packet at `target/infy-exit-55442/manifest.json` binds the verified
R5 fill readback at risk revision 15 and the offline synthetic exit.
Manifest SHA-256 is
`FAB569FC5FF17531F5855263CED48659820CADD790803123933755FF2F06AEB3`.
All 246 sealed artifacts and 2,196 indexed evidence files
matched, including the preserved R5 packet and rehearsal. The evidence
index SHA-256 is
`41E8B562FBD80C80D38AAD3E58514C7330DB931220A41D54A20E77E4A4BC8E3D`.

The sealed exit accepts one reducing-only INFY SELL at 100 with a
charge of 1. Its in-memory projection advances risk revision 15 to 16,
flattens the ledger, clears reservations, and finishes with 10 fills
and 20 journal entries. The four existing EOD proofs match by date and
hash. The fifth-session EOD close remains separate.
The writer tests rejected a changed exit timestamp and a duplicate
attempt, and confirmed rollback on commit failure. The durable reader
tests rejected a changed position, proof revision or prior receipt,
incomplete risk history, and a writable connection.

Offline preflight passed. The saved seal-only launcher start and exit
receipts matched SHA-256
`6774EE668B5EFED05D14C94B4DD1AA995E4D7632065AD6DD4A792A7CD290036E` and
`C3030F5F664DBDF691CF00B80EF57ADD307CB1BD8E89D1BA8C3F6BFCF5FDB759`.
The argument-free `target/infy-exit-handoff.ps1` helper routes only to
`VerifyOwnerHandoff`. The owner handoff and execution receipt
directories are empty. The preparation verification report at
`target/infy-exit-handoff-verification.json` has SHA-256
`33464B0EA6EF4A0B56E02FA756A0B0DFDF53BD24309A7E4E315C1FE065BEB54F`.

55442 stayed stopped with system identifier `7715721541580512252` and
the R5 control-file SHA-256
`93EDF004FE5798E0C4DEE1058BEF7EBF7280546F5CB81AAFC6F014CA43C0B975`.
The protected 5432 service and listeners matched the saved baseline.
The last verified durable ledger is at revision 15 with one open INFY
unit. Preparation made zero database starts, JDBC connections, SQL
writes, password reads, broker requests, Kite calls, or ticket polls.
Live trading stayed disabled.

#### Fifth-session reducing-only INFY exit owner handoff verified (12 December 2026)

Both saved receipts in `target/infy-exit-55442/owner-handoff-01`
matched the sealed packet. The launcher verified the interactive owner
console and reached `OWNER_HANDOFF_VERIFIED` with exit code 0. It
started one verified recorder in `VerifySealOnly` mode. The saved
launcher start and exit SHA-256 values are
`F2EF68599BEBB11AAFE6E24F27C8C47FEEAFEEFAACC9867665001D6D44FCAD56` and
`FE5DDDDB99A3F4CCE66ACEE27238200267F29EED7883F5B65E815F872F83EDB9`.
The verification report at
`target/infy-exit-owner-handoff-verification.json` has SHA-256
`85E680D7A5E0AF9CC27D72CC6BC8440B805E257841880B598F33ED1837CC5936`.

The 246 sealed artifacts, 2,196 indexed evidence files, and the prior
seal-only receipts matched. Execution receipt directories are empty.
55442 remained stopped with its R5 control-file hash and the protected
5432 service and listeners matched. The last verified durable ledger
remains at risk revision 15 with one open INFY unit. The handoff used
zero database starts, password reads, JDBC connections, SQL writes,
broker requests, Kite calls, or ticket polls. Live trading stayed
disabled.

#### Fifth-session reducing-only INFY exit verified on 55442 (12 December 2026)

The sealed packet ran once in the owner console. Both saved execution
launcher receipts matched the seal, recorder, and cycle. The launcher
start and exit SHA-256 values are
`8F6C387F08D7C33983F1C2D2A227F01204E9ABD7E34D1D45F96D8EDE70DCB2BC` and
`2B72B31920B4902CF50A66E9398D3778505975E85228629DCD2F86740CB4252F`.
The recorder returned exit code 0. The cycle SHA-256 is
`D5EB2DE653FD4F3864DEA68AB9FB1760BE9A6C6EF6D4E93807FF09C7034834E6`, and the workflow SHA-256 is
`1832BE481F5420A730BDE3035CA26F6257FB32C3B2B6798BDC9018A0B1BF27E0`.

The retained paper ledger advanced risk revision 15 to 16. A read-only
connection verified one reducing-only synthetic INFY SELL at 100 with
a charge of 1, fill ID `85347f63-904c-3737-87a6-83bbde776f2a`, and order ID
`f1600c43-3176-3cb4-b814-448ad374dfb0`. The reconciled ledger is flat with zero
reservations, 10 fills, 20 journal entries, cash 99,990, and realized
net P&L of minus 10. All four earlier EOD proofs matched by session date,
hash, and ledger revision. The fifth-session EOD close remains pending.

The cycle ended at `VERIFIED_CLEAN` after one startup, one workflow,
and one shutdown. All three JDBC connections closed. A passive host
check found 55442 stopped with system identifier
`7715721541580512252` and post-exit control-file SHA-256
`797998C9911E0C4E67866CC709E8F1EFDD2EDB50D721F5C254F86BEE31C10BE2`.
The protected 5432 service and listeners, all 246 sealed artifacts,
and all 2,196 indexed evidence files matched. The run recorded zero
protected-cluster writes, broker requests, Kite calls, automatic
retries, and ticket polls. Live trading stayed disabled.

The saved verification at `target/infy-exit-55442/run-verification.json` has
SHA-256 `987738197155C960200040089EE8343609969BC567AB91A997600D175FBE3A73`.

#### Fifth-session INFY EOD close packet sealed offline (12 December 2026)

The owner-supplied launcher hashes matched both saved fifth-session exit
receipts. The close packet at `target/infy-eod-55442/manifest.json` binds
that verified revision-16 exit. The manifest SHA-256 is
`AFEB59C7F624E0483D340882B9971756CB0559AADB6489A527EBA5BDC213B502`.
All 244 sealed artifacts and 2,261 indexed evidence files matched,
including all 61 files in the exit packet. The evidence index SHA-256
is `99B38163AC90C659886A3A671959E25C0510AC9B728D9A2B5DE13AFB6605EEDD`.

The in-memory close at `2026-12-03T10:00:00Z` advanced risk revision
16 to 17 and produced the fifth EOD proof at proof revision 0 and
ledger revision 20. The prior four proof dates, ledger revisions, and
hashes matched. The fifth proof uses the verified exit reconciliation
hash `0948be8ee250ebf4ab5e009a8e36855a1012850b3eddf30f4e7af0a690b28e45`.
The ledger stayed flat with zero open units or reservations, 10
unchanged fills, 20 unchanged journal entries, cash 99,990, and realized
net P&L of minus 10. The rehearsal restored the emergency stop and risk
halt with entries and reductions disabled.

All eight session lifecycle tests passed. The rehearsal rejected
premature and nonflat closes, rolled back on an altered projection or
injected commit failure, and verified repeat-close behavior in memory.
The durable reader guard rejected changed receipt, proof, and risk
history evidence and verified the read-only connection requirements.
The PowerShell guards rejected 33 runner and 34 recorder mutations.
The offline result SHA-256 is
`0FC587F02B8FDF0941AE8592F29B7E0A9ECF10AF57B5C6BDDC5E65A4565A264B`.

Offline preflight and seal-only mode passed. The saved launcher start
and exit SHA-256 values are
`3B63DEBBCF94B03628C20E985A5D9E55A27D7774F3A67E6DE36A71E6F220976F` and
`320C9F65592B6ADE323C46E51474D88D4C59E370237A57C3D8EF16FBBB5F1E3D`.
The owner handoff and execution receipt directories are empty.
The preparation report at
`target/infy-eod-handoff-verification.json` has SHA-256
`D86219191859884FFB3B2AEA59A132F8EDFD1DB7FAB3B8FCE32E0E9B55BAD2D5`.

55442 stayed stopped with system identifier `7715721541580512252` and
unchanged post-exit control-file SHA-256
`797998C9911E0C4E67866CC709E8F1EFDD2EDB50D721F5C254F86BEE31C10BE2`.
The protected 5432 service and listeners matched. The last verified
durable ledger remains at risk revision 16 with four EOD proofs, ten
fills, and zero open units. Preparation recorded zero database starts,
JDBC connections, SQL writes, password reads, retries, Kite calls, and
ticket polls. Live trading stayed disabled. The packet is ready for the
offline owner handoff.

#### Fifth-session INFY EOD close owner handoff verified (12 December 2026)

The interactive owner handoff reached `OWNER_HANDOFF_VERIFIED` and
returned exit code 0. Both console hashes matched the saved receipts.
The launcher start and exit SHA-256 values are
`DBDFE3400B74F5E0F9FCB0398DB97E8BC7A867A8170C24073C33E0B8F2D6D99B` and
`F222D7D8DF974E3B5B62CF8D1954D9687244B3A7C49EE0D48DA88CBD1D5B2E7A`.
The verification report at
`target/infy-eod-owner-handoff-verification.json` has SHA-256
`F7E9D679A1F90659BBFE0E2E0414358AE45E3C7D6731093852351B361BECF0B1`.

All 244 sealed artifacts, 2,261 indexed evidence files, and the prior
seal-only receipts matched. The 55442 cluster stayed stopped and the
protected 5432 service and listeners matched. Execution receipt
directories were empty at handoff verification. The last verified
durable state was revision 16 with four EOD proofs. The handoff made no
database connections, password reads, retries, Kite calls, or ticket
polls. Live trading stayed disabled.

#### Fifth-session INFY EOD close verified on 55442 (12 December 2026)

The sealed close ran once in the owner console. Both saved launcher
receipts matched the sealed packet, recorder, and cycle. The launcher
start and exit SHA-256 values are
`B00C4CDE319746DDAD244B863AF7DC7C7FE2AC36B4EC05D28B1FEBA03912FEC5` and
`7547502A99D0B087A7E3633E4FF4A8B9322992004517D37370C9DB1CB27C1F31`.
The recorder returned exit code 0. The cycle and workflow SHA-256
values are `7328E14214577B367B415A9B590EFD3CA28538186B015BFCDF342832D335A364` and
`516734ADE74A6DE9F61B4BD4CA41A80ACA46E8384CD18C468BE8C9BEA433AF0C`.

The retained synthetic ledger advanced risk revision 16 to 17. The
read-only verification matched the four prior dated EOD proofs and
the fifth close at `2026-12-03T10:00:00Z`. The new proof is at proof
revision 0 and ledger revision 20, with ledger-state hash
`0948be8ee250ebf4ab5e009a8e36855a1012850b3eddf30f4e7af0a690b28e45`.
The ledger is flat with zero open units and reservations, 10 unchanged
fills, and 20 unchanged journal entries. The risk halt and emergency
stop are active, and entries and reductions are disabled.

The cycle recorded one startup, one workflow, one shutdown, and
`VERIFIED_CLEAN`. All three JDBC connections closed. A passive host
check found 55442 stopped with system identifier `7715721541580512252`
and post-close control-file SHA-256
`85772BDEC3552C515019802EF6699878977F13162F3374B97679396657FD7CB4`.
Protected 5432, its listeners, all 244 sealed artifacts, and all
2,261 indexed evidence files matched. The run recorded zero protected
cluster writes, broker requests, Kite calls, ticket polls, or retries.
Live trading stayed disabled.

The saved verification report at
`target/infy-eod-55442/run-verification.json` has SHA-256
`88BB5D567CCF22D0DECDBED1584B7695801ACC81692E91425AD57BDA8FC538B4`.
The retained five-proof state is ready for a separately approved
read-only restart check.

#### Fifth-session INFY EOD verified after a read-only restart (12 December 2026)

The pasted launcher hashes matched the saved fifth-session close.
The new packet at `target/infy-eod-readback-55442/manifest.json` has SHA-256
`6D97260E7DF746A37ACFEC8DD55459348DE24568DAAAC08FB825BB832C32B5C7`. It pins 256 artifacts and preserves
2,324 indexed evidence files, including the 59 files from the
verified close. The offline reader independently reproduced the five
dated proof records, 15 receipts, and 18 normalized risk revisions.
It rejected altered evidence and writable connection settings before
issuing SQL. Preflight and both seal-only receipts passed. Their
SHA-256 values are `C3C713AB2024CC2E03F47F116BB4786AF6C0AEF81A31AF17991DC5003138FBEE` and
`139EEBF106E07B14E5332F4A5EF42669F071B549ED5248CD385C1F12193B5F70`.
The preparation report at
`target/infy-eod-readback-preparation-verification.json` has SHA-256
`9DF44B6ADB6CD369EFDBD05A459D2BA912A951C9DC8649E7AED2E40B8A52463E`.

One startup created a fresh postmaster with server-default read-only
enabled. The verifier checked transaction read-only, used one JDBC
connection, and closed it. Both saved execution launcher receipts matched
the seal, recorder, and cycle. The launcher start and exit SHA-256 values
are `404C542C096AFB3240774C6E2DC5987FE54E4DBED054C2F27E88E198E6997C40` and
`516E843FA0932861BF58646EFA62670305B35F6C889AE3315F75E6A5B96C7E0E`.
The cycle and workflow SHA-256 values are
`8ECA1F39B6D8606363CBB5A2304F87D8E700615198A7942AA15E07E2604B386D` and
`8B7B8D53920F625830C64C53B2B13FB5EBE6548659C3E586CAECA29832432756`.

The durable state matched the verified close at risk revision 17.
All five dated EOD proofs and their ledger revisions matched. The
ledger is flat with zero open units and reservations, 10 unchanged fills,
and 20 unchanged journal entries. The risk halt and emergency stop
remain active. The verifier validated the raw risk-history hash chain
and matched the normalized history and receipt identities to the
offline baseline. The readback performed zero SQL writes.

The cycle ended at `VERIFIED_CLEAN`. Passive checks found 55442 stopped
with system identifier `7715721541580512252` and control-file SHA-256
`342F5900EF19F0641DB38A4036D781B6BDFAA38DB0A04BDEF59932A2AC013272`.
The protected 5432 service, all protected listeners, and existing
evidence matched their baselines. The run recorded zero retries, Kite
calls, or ticket polls. Live trading stayed disabled.

The saved report at `target/infy-eod-readback-55442/run-verification.json`
has SHA-256 `3D72F36D78D747AA25CC4D25C211F19E3C28E8AE35A1E7CC43FDE005FF7505F8`.

#### Fifth-session INFY exit and EOD close replayed offline (12 December 2026)

Both pasted launcher hashes matched the saved fifth-session EOD
readback. The replay rebuilt the ledger in memory and checked it
against the verified exit, close, and revision-17 readback. Fresh
coordinators replayed the original exit admission at journal sequence
19, the exit fill at sequence 20, and the 3 December EOD proof at
proof revision 0. The services returned the original receipts. Both a
changed admission quantity and a changed fill charge under the same
keys were rejected. The replay account blocked domain mutations.

Risk revision 17, 10 fills, 20 journal entries, five dated EOD proofs,
10 risk receipts, and five signal receipts matched the baseline.
The ledger remained flat, with zero open units and reservations. No
fills, journal entries, or proofs were added. The five proof hashes
and their ledger revisions, the journal hash, and the reconciliation
hash all matched. All 33 transaction, session lifecycle, and EOD
workflow unit tests passed offline.

The result at `target/infy-fifth-session-exit-eod-replay-offline-20261212/offline-result.json` has SHA-256
`55F562FC06A92C2E6A1BD006BF9C8F77B80CC32BA1BA6D4568736F0B6A2D701A`.
The preservation verification at
`target/infy-fifth-session-exit-eod-replay-offline-20261212/offline-verification.json` has SHA-256
`D16BE8C972C3F787EC8BA46B0DA20E0D523CA8FF6C5D5A4458FEB55419EFA409`.

Before and after the replay, passive checks found 55442 stopped with
control-file SHA-256 `342F5900EF19F0641DB38A4036D781B6BDFAA38DB0A04BDEF59932A2AC013272`.
The protected 5432 service, 256 sealed readback artifacts, 2,324 indexed
evidence files, and complete 58-file readback packet matched.
The replay recorded zero database starts, JDBC connections, SQL writes,
retries, broker requests, Kite calls, or ticket polls. Live trading
stayed disabled.

#### Fifth-session INFY exit and EOD replay packet sealed offline (12 December 2026)

The read-only replay packet at `target/infy-exit-eod-replay-55442/manifest.json`
has SHA-256 `CDC7FA174140ABF80B58331513BA051D396DB7D6FDB0101387CB8B2753898D36`.
All 247 sealed artifacts and 2,396 indexed evidence files
matched, including all 58 files from the verified readback and all
12 files from the offline replay. The evidence index SHA-256 is
`11C6B4DF2D2FCB13C283E3F6DEB7935BAF3C66376B376F236FD3FD16C23B63D9`.

The guarded offline replay returned the saved INFY exit admission,
fill receipt, and 3 December close proof. Same-key admission and fill
changes were rejected. It verified zero duplicate fills, journal
entries, or EOD proofs. Risk revision 17, 10 fills, 20 journal entries,
five dated EOD proofs, all risk and signal receipts, and the flat ledger
matched the baseline. The sealed runtime checks state before and after
replay on one read-only repeatable-read connection. The offline guards
rejected 16 Java mutations and 103 PowerShell mutations.

The initial seal-only check rejected an unnormalized recorder evidence
path with `RECORDER_PATH`. Its original receipts remain in
`offline-launch-01`, and its candidate files were preserved. The
recorder now constructs canonical evidence paths and retains the strict
path check. Three canonical path tests and one noncanonical path
rejection passed. The retained rejection record has SHA-256
`03BC4AD8CF8AEFF45B7AE0DEE074225641DC16158161C75C6A4F9146421BCB08`.

The revised packet passed preflight and seal-only verification.
The saved launcher start and exit receipts in `offline-launch-02`
have SHA-256 values `39A9EA208A40FA5EFD3A42722F06BCA1C7E422FEE4675F7C6F79EE25A75F74FC` and
`ECCBD45D4F5D5AF8151DECD5A0602592A400B8E073EE5674BD3E010631259C2F`.
The preparation verification at `target/infy-replay-handoff-verification.json`
has SHA-256 `B6ADC0D09C78C04A2AAD5E99E42310469E6F25A1C60E8558662107DDC7834608`.
The owner handoff and execution receipt directories are empty.

55442 stayed stopped at control-file SHA-256
`342F5900EF19F0641DB38A4036D781B6BDFAA38DB0A04BDEF59932A2AC013272`.
The protected 5432 service and listeners matched. Preparation recorded
zero database starts, JDBC connections, SQL writes, password reads,
automatic retries, broker requests, Kite calls, or ticket polls.
Live trading stayed disabled. The durable replay awaits an approved
owner execution.

#### Fifth-session INFY exit/EOD replay owner handoff verified (12 December 2026)

Both saved launcher receipts matched the corrected replay seal. The
interactive owner session reached `OWNER_HANDOFF_VERIFIED` with exit
code 0 and one verified seal-only recorder invocation. The launcher
start and exit SHA-256 values are
`2EF4F9A5249E9847E52394354052179BD25DD19D8B5A9025D6123AA101F3801E` and
`D1DE46B9736A7AE9D4C7825C908FFC79C71882C599FD306F37F3D6BAFEBCEF4B`.
The verification report at
`target/infy-replay-owner-handoff-verification.json` has SHA-256
`3C2708F1BBA9AFF640D384EC931C34843FE160955806EA2D65112C25B449BC10`.

All 247 sealed artifacts and 2,396 indexed evidence files matched,
including the initial rejection and corrected seal-only receipts.
Replay execution receipt directories remain empty. The protected
5432 service and listeners matched, and 55442 stayed stopped at
control-file SHA-256 `342F5900EF19F0641DB38A4036D781B6BDFAA38DB0A04BDEF59932A2AC013272`.
The last verified durable state remains revision 17 with five EOD
proofs. The handoff recorded zero database starts, JDBC connections,
SQL writes, password reads, retries, Kite calls, or ticket polls.
Live trading stayed disabled.

#### Fifth-session INFY exit/EOD replay verified on 55442 (12 December 2026)

The corrected packet ran once on 55442. Both saved execution launcher
receipts matched the seal, recorder, and cycle. The launcher start and
exit SHA-256 values are `09EB75958BA2F10F386ABB583BC7BB4D64C774C93E1C29D1200BE97BC1BC7B6D` and
`E417E3138648F156D939557D43497F79439A65990433DD2F29AEEC9F8B3AE6A5`.
The cycle SHA-256 is `F6A2F2B301418A29D5A97D26238CF10683413C9F2692110084F53E06EA19316F`
and the workflow SHA-256 is `023BB1BB8433CBFB8F0D9EE4BD347A4EDC30A0348450BFF98673AD7DF8DC0B31`.

One repeatable-read connection verified the retained state before and
after replay. Server-default and transaction read-only were both
verified. The replay returned the original exit admission at journal
sequence 19, fill receipt at sequence 20, and 3 December close proof
at revision 0. Changed admission and fill payloads under the same keys
were rejected. The ledger stayed flat at risk revision 17, with 10
unchanged fills, 20 unchanged journal entries, five unchanged EOD
proofs, and zero open units or reservations. No fills, journal entries,
or proofs were added.

The cycle recorded one startup, one workflow, and one shutdown at
`VERIFIED_CLEAN`. The JDBC connection closed. Passive checks confirmed
55442 was stopped with system identifier `7715721541580512252` and
control-file SHA-256 `1AA6E13FA5FC065553862BD50152CBD67C4AA7C029A775EFD7891B2B0AAD481C`.
Protected 5432 and its listeners matched. All 247 sealed artifacts and
2,396 indexed evidence files verified, including the preserved initial
seal rejection and corrected offline seal receipts. The replay
recorded zero SQL writes, retries, Kite calls, or ticket polls. Live
trading stayed disabled.

The saved report at `target/infy-exit-eod-replay-55442/run-verification.json`
has SHA-256 `27CF4EE3C5D5B2413ADADF4E6CE1F406AEC134D25541A5ED3EF59F7A1D1C9A60`.

#### Fifth-session INFY exit/EOD post-replay readback verified (12 December 2026)

The pasted replay launcher hashes matched both saved receipts. The
post-replay readback packet at `target/infy-replay-readback-55442/manifest.json`
has SHA-256 `1D5137C4F0D9B5D2942C313DBC85A71AA6F6187C0B4F6722458BBF67E0C95A7A`. Preflight and both seal-only
receipts passed. Their SHA-256 values are
`28851A9437C7F17BABCF5E2CC657C24BF39F3CBE4FF6441C1D0F5DC89137ABC1` and
`BE5351A9DAECB3F9B41EFA2EEAB88B50E1C420F85FE627EACCF40A393EB78F36`.
The preparation report at
`target/infy-replay-readback-preparation-verification.json` has
SHA-256 `6208AADA1E3712F7FCDD846BA503F10D92644F6E8EE62761FBBAB3C19A5FC164`.

The verifier bound the exact prior replay report, including its zero
duplicate counts, and reused the 51-field durable snapshot and canonical
proof, receipt, and risk-history checks. The Java offline guards
rejected 22 altered-evidence or unsafe-connection cases. The PowerShell
guards rejected 101 altered cases. The 2,460-file evidence index
includes the prior replay packet and archived initial seal rejection.

The owner ran one read-only restart. Both saved execution launcher
receipts matched the sealed packet, recorder, and cycle. The launcher
start and exit SHA-256 values are
`F2419EB0694765E20698183C4DEBF0000D1864F082829E2F9C70E11395063261` and
`073DB8F53A651C754711BF0FDB4AC19193A7EE519329EFCE83D669B554B00342`.
The cycle and workflow SHA-256 values are
`AF22A7A37D92ECC7204175B4F49381E8EC3391760B84609DB5CE2C4C9939C55E` and
`E235870934BCFA44C168E80558B014EEA4626C9C366DAAA848709E912D3D2016`.

A fresh postmaster and one read-only repeatable-read connection
verified the durable state after the replay. Risk revision 17, all
five EOD proof hashes and ledger revisions, all 10 fills, and all 20
journal entries matched. The ledger was flat with zero units and
reservations. The saved replay receipt matched the offline result and
recorded zero duplicate fills, journal entries, or proofs. The restart
performed no domain replay and recorded zero SQL writes.

The cycle ended at `VERIFIED_CLEAN` and the JDBC connection closed.
Passive checks found 55442 stopped with system identifier
`7715721541580512252` and control-file SHA-256
`238F0BB6C41535B53EE68C8B09D41E69991A049ACE8384812F8BD1402DDDDFDC`.
Protected 5432 and all protected listeners matched, along with all 245
sealed artifacts and 2,460 indexed evidence files. The run recorded
zero retries, Kite calls, or ticket polls. Live trading stayed disabled.

The saved report at `target/infy-replay-readback-55442/run-verification.json`
has SHA-256 `F01678D877EC38846752433A152E6A734FE63614F68E10839A9AF1B980708205`.

#### Sixth-session INFY rollover blocked by the retained calendar (12 December 2026)

Both pasted launcher hashes matched the saved fifth-session post-replay
readback. The retained synthetic calendar ends on 3 December and binds
fingerprint `7f7dc0d3a7e53224cf58976e999c82c4cf000b879aba70f93e1b415b7b6cde87`.
It returns `UNKNOWN_SESSION` for 4 December. Adding the proposed session
produces a different fingerprint
`1bda6bf8f78ed3e896b4f2a75d5ea90d9bcffb41756acd551b3383bf991b1f78`.
The schedule builder rejected the unpinned date and the old fingerprint
on the extended calendar. The independent calendar guard unit test passed.

The in-memory reconstruction matched all 51 durable fields from the
verified readback and the canonical proof and receipt digests. A single
guarded rollover call for the proposed session at
`2026-12-04T03:50:00Z` returned `Paper rollover provenance mismatch`
before any attempt to mutate the account. Risk stayed at revision 17.
The stops remained active, the recovery gate stayed closed, and the flat
ledger matched all five EOD proofs, 10 fills, and 20 journal entries.
The sixth-session proof was absent.

The offline result at `target/infy-fifth-proof-sixth-session-calendar-offline-20261212/offline-result.json`
has SHA-256 `CC83C193831196168E471422416CD81B7277A513C16F7E8465882BB5F3B0A997`.
The verification report at `target/infy-fifth-proof-sixth-session-calendar-offline-20261212/offline-verification.json`
has SHA-256 `6E3516ABDC40701E62CFFFA939FF7214168190C00047F0415045E442B498F821`.

Passive checks matched protected 5432 and the unchanged control file of
stopped 55442 with SHA-256 `238F0BB6C41535B53EE68C8B09D41E69991A049ACE8384812F8BD1402DDDDFDC`.
All 245 prior sealed artifacts, 2,460 indexed evidence files, and
the complete prior readback packet matched. The test recorded zero
database starts, JDBC connections, SQL writes, retries, Kite calls,
or ticket polls. Live trading stayed disabled.

Continuing this retained proof requires a reviewed calendar succession
rule. A fresh synthetic fixture can pin all six sessions before
generating its own proofs.

#### Fresh six-session INFY fixture verified offline (12 December 2026)

The separate synthetic S03 account `f1460f60-0000-4000-8000-000000000001` pinned
27 and 30 November and 1–4 December before account initialization.
28–29 November were explicitly closed. The calendar fingerprint is
`1bda6bf8f78ed3e896b4f2a75d5ea90d9bcffb41756acd551b3383bf991b1f78`.
An independent check verified all six schedules and confirmed that an
unpinned date stays unknown.

The fresh fixture generated five dated EOD proofs at ledger revisions
4, 8, 12, 16, and 20. Each proof hash differed from its retained
counterpart. The 4 December rollover at `2026-12-04T03:50:00Z`
advanced the fresh risk revision from 15 to 16. The sixth-session
entry probe returned `RECOVERY_REQUIRED` and rolled back both tentative
receipts. Both stops stayed active, entry and reduction authority
stayed disabled, and the recovery epoch stayed empty.

The rollover and probe preserved the flat ledger with 10 fills,
20 journal entries, five proofs, zero open units and reservations,
cash 99,990, and realized net P&L of minus 10. No sixth-session proof
or gate receipt was recorded. The fifth proof and reconciliation hash
were `1e251d709d746bdb45ba232f2dcfe18321e28cb40dd7d869774603d83f8e4195`.

The offline result at `target/infy-six-session-fixture-offline-20261212/offline-result.json`
has SHA-256 `721BEC6CC39D9549279F6101C0CDF0ACD2ECF8E7F07EADF4375D2E081D03C83C`.
The verification report at `target/infy-six-session-fixture-offline-20261212/offline-verification.json`
has SHA-256 `9C19219BC61E692CFF740D58E777D11842B911594DFEABC5FBF5BD7150BFC966`.

Passive checks matched protected 5432, the stopped 55442 control file,
all 245 prior sealed artifacts, and 2,460 indexed evidence files.
The retained 55442 fixture and its revision-17 evidence were preserved.
The fresh rehearsal recorded zero database starts, JDBC connections,
SQL writes, broker requests, Kite calls, ticket polls, and retries.
Live trading stayed disabled.

#### Fresh six-session INFY rollover packet sealed for 55442 (12 December 2026)

The packet binds the fresh synthetic calendar, account, and offline proof
hashes. The rehearsal advanced risk from revision 15 to 16 and verified
that the sixth-session entry candidate returned `RECOVERY_REQUIRED`.
Both tentative receipts rolled back. The risk halt and emergency stop
stayed active. Entry and reduction authority stayed disabled.

The five date-filtered EOD proofs correspond to 27 and 30 November and
1–3 December, at ledger revisions 4, 8, 12, 16, and 20. The sixth close
proof was absent. The ledger stayed flat with 10 fills, 20 journal entries,
zero open INFY units, zero reservations, cash 99,990, and realized net
P&L of minus 10.

Offline tests verified stable opening-equity hashing across the JSONB
number representation and accepted equal Integer and Long counts. The
sealed launcher and recorder passed the offline check. The packet
contains 226 direct pins, including all 13 migration files, and
binds all 2,525 indexed evidence files. The isolated database name is
`paper_infy_six_session_20261212` and its role is
`paper_infy_six_session_app_20261212`. The prior retained fixture and
its revision-17 evidence are preserved.

- `target/infy-six-rollover-55442/manifest.json` has SHA-256 `48D38A22C51995A90242F8592CAF5062B143F7E949F7B8C8A53A2EFBDA04DDA4`.
- `target/infy-six-rollover-55442/offline-launch-01/launcher-start.json` has SHA-256 `5B60E500268B1F6E56521F1968B482CE4B029856633906148B7F0DFF2A2CB34E`.
- `target/infy-six-rollover-55442/offline-launch-01/launcher-exit.json` has SHA-256 `16EAC2C32F9E6EAC169126BE6E49906D4873F43E8A1D0FFC3078B8A9AA44D701`.
- `target/infy-six-rollover-handoff-verification.json` has SHA-256 `5DC5D807CF3A7EE56028AD2E8951AFA0C66964F153D12A4D4753D78EA218ED2F`.

Passive checks matched protected 5432 and found 55442 cleanly stopped
with its control-file SHA-256 still
`238F0BB6C41535B53EE68C8B09D41E69991A049ACE8384812F8BD1402DDDDFDC`.
Preflight recorded zero database starts, password reads, JDBC connections,
SQL writes, retries, Kite calls, and ticket polls. Live trading stayed
disabled. Owner handoff and durable verification remain pending.

#### Six-session INFY owner handoff verified on 55442 (12 December 2026)

The detached owner command ran once in `VerifyOwnerHandoff`. The
launcher start and exit receipts matched the sealed manifest. The exit
linked the start digest, recorded one verified `VerifySealOnly`
recorder, and returned `OWNER_HANDOFF_VERIFIED` with exit code zero.

- `target/infy-six-rollover-55442/owner-handoff-01/launcher-start.json` has SHA-256 `7B21A417399F800BBCDE70675E8C4A5F3D53A0A57CEB290536FBE471C07CC2CB`.
- `target/infy-six-rollover-55442/owner-handoff-01/launcher-exit.json` has SHA-256 `C28BC4E2D66884E70E6861382260F858C89E2047D7172BCD36C08B8D5A10916E`.
- `target/infy-six-rollover-owner-handoff-verification.json` has SHA-256 `4558808938510E154C8B9A7727BA9D7488F585826D4C705426B79F8F378DF5C9`.

The prior seal-only receipts, all 226 manifest artifacts, and all
2,525 indexed evidence files matched. Protected 5432 matched its
listener and process baseline. 55442 remained stopped with its
control-file SHA-256
`238F0BB6C41535B53EE68C8B09D41E69991A049ACE8384812F8BD1402DDDDFDC`.
Execution receipt paths remained empty. There were zero database
starts, retries, Kite calls, or ticket polls. Live trading stayed
disabled. Durable six-session rollover verification remains pending.

#### Six-session INFY execution approved and verification pending (12 December 2026)

The one-time owner command is bound to the approved manifest and the
two verified owner handoff receipts. The detached helper
`target/infy-six-rollover-run.ps1` has SHA-256
`9B6360B51595731B448B702400BEC2DC705AFBBFEBE33C4CABBC9DEFACD4A87A`.

The single execution metadata check found no saved launcher start or exit
receipt, recorder receipt, workflow result, or cycle result. Durable
revision 16, the recovery gate, five EOD proofs, 10 fills, and the flat
ledger remain pending verification on 55442.

A passive check found 55442 stopped with the same control-file SHA-256
`238F0BB6C41535B53EE68C8B09D41E69991A049ACE8384812F8BD1402DDDDFDC`.
Protected 5432 matched its listener and process baseline. The seal audit
matched all 226 manifest artifacts, 2,525 indexed evidence files, and
both prior receipt pairs.

#### Durable six-session INFY rollover verified on 55442 (12 December 2026)

The single approved cycle provisioned the isolated synthetic paper
fixture in `paper_infy_six_session_20261212`. A fresh read-only JDBC
transaction verified risk revision 16 and the sixth-session
`RECOVERY_REQUIRED` denial. The gate rollback left both tentative
receipts absent. The risk halt and emergency stop remained active, and
entry and reduction authority remained disabled.

The verified ledger was flat with zero open INFY units and reservations,
10 fills, 20 journal entries, cash 99,990, and realized net P&L of
minus 10. All five date-filtered EOD proofs for 27 and 30 November
and 1–3 December matched the sealed fixture. No sixth-session proof
was created.

- `target/infy-six-rollover-55442/launch-01/launcher-start.json` has SHA-256 `0B87A5E711C34DF1F3A58EFE8D7B9DFD3E2AA4AD205A13F94BAC4EA104D0D928`.
- `target/infy-six-rollover-55442/launch-01/launcher-exit.json` has SHA-256 `7E31B09FF5DCCE1D8590479B27D14EED033B57C5E921F61241D24721D943D9E8`.
- `target/infy-six-rollover-55442/cycle-result.json` has SHA-256 `8EAD7ABF97B907B96CBCC36ABC8FB77CDD0E38F7DF3EB9FF7D044990557AABC4`.
- `target/infy-six-rollover-run-verification.json` has SHA-256 `29E32609ECA226DEB5E1954A48A2542A4A7885CD5770AC7A342741051AA638A0`.

The launcher and recorder receipts linked the exact manifest and
verified one startup, one workflow, and one clean shutdown. Both
launcher digests and the recorder exit digest matched the pasted
output. All 68 JDBC connections closed. A passive check found 55442 stopped with its expected
system identifier and post-run control-file SHA-256
`F9C357223F1083997F4F81A3FF2D9949086987B05BCB10410BD0B18AD1133FDD`. Protected 5432, all 226 manifest artifacts, the owner
handoff receipts, and 2,525 indexed evidence files matched. The cycle
recorded zero retries, broker requests, Kite calls, and ticket polls.
Live trading stayed disabled.

#### Six-session INFY read-only rollover readback sealed for 55442 (12 December 2026)

The fresh readback packet binds the completed six-session execution,
both launch receipts, and its exact durable proof and ledger digests.
Offline tests verified the readback projection for risk revision 16,
the `RECOVERY_REQUIRED` gate and absent tentative signal and risk
receipts, five dated EOD proofs, 10 fills, and a flat ledger with zero
open units and reservations. The sixth-session close proof was absent.

The sealed runner requires server read-only defaults and one read-only
JDBC transaction. It verifies the fresh postmaster against the saved
Windows start time and the prior owner-exit time. The prior receipts
recorded the Windows start time, so the owner exit provides a
conservative upper bound for the prior SQL startup time.

- `target/infy-six-rollover-readback-55442/manifest.json` has SHA-256 `66BCCB50B6853D798A3B81B7D0C494C25FF80D7DC7E8D9C4D8519C383D6F69CA`.
- `target/infy-six-rollover-readback-55442/offline-launch-01/launcher-start.json` has SHA-256 `352AD09B32C7E4D0C96F3E2BB8B612BDAF54F94AEAFC26DB0B3A6EEE112177C9`.
- `target/infy-six-rollover-readback-55442/offline-launch-01/launcher-exit.json` has SHA-256 `5B1A9C23945A2406024AC45B2A5EC854C3F4DB0C859AE5D912F049E7FECB4876`.
- `target/infy-six-rollover-readback-handoff-verification.json` has SHA-256 `9CAC3710C9308CE51450D50A5700A64214E27D1D0F6304EBE5C047DF9EDF77D3`.

Both seal-only receipts passed. All 208 direct pins and
2,599 indexed evidence files matched. Protected 5432 matched its
listener and process baseline, and 55442 remained stopped with
control-file SHA-256
`F9C357223F1083997F4F81A3FF2D9949086987B05BCB10410BD0B18AD1133FDD`.
The preparation recorded zero database starts, JDBC connections, SQL
writes, retries, Kite calls, and ticket polls. Live trading stayed
disabled. Owner handoff and restart verification remain pending.

#### Six-session INFY readback owner handoff verified on 55442 (12 December 2026)

The readback owner command ran once in `VerifyOwnerHandoff`. Both
saved launcher receipts matched the sealed manifest. The exit linked
the start digest and verified one seal-only recorder, with
`OWNER_HANDOFF_VERIFIED` and exit code zero.

- `target/infy-six-rollover-readback-55442/owner-handoff-01/launcher-start.json` has SHA-256 `A13F64564CEBD8318BEC598BFF6C18894AF4F8DD2D534B2D51E6BB09F8F3D26E`.
- `target/infy-six-rollover-readback-55442/owner-handoff-01/launcher-exit.json` has SHA-256 `2AE6328EAF115968CD1FE6F144D17A5898855DD2127046D3B735E22EDEB96648`.
- `target/infy-six-rollover-readback-owner-handoff-verification.json` has SHA-256 `E8FBEF00B14253EB1B771156AE7BD6B9291AA79B674F3948A28383DFE30CBF05`.

Protected 5432, all 208 sealed artifacts, and 2,599 indexed evidence
files matched. The disposable 55442 cluster remained stopped with
control-file SHA-256
`F9C357223F1083997F4F81A3FF2D9949086987B05BCB10410BD0B18AD1133FDD`.
The execution paths remained empty. Restart verification remains
pending.

#### Six-session INFY rollover readback verified after restart on 55442 (12 December 2026)

The single read-only restart reopened the retained synthetic six-session
fixture in `paper_infy_six_session_20261212`. The verifier matched the
fresh postmaster and confirmed the server and transaction were both
read-only. One JDBC connection opened and closed, with zero SQL writes.

The readback confirmed risk revision 16, the `RECOVERY_REQUIRED`
gate, and both tentative receipts absent. All five dated EOD proofs
for 27 and 30 November and 1–3 December matched. No sixth-session
close proof existed. The ledger held 10 fills and 20 journal entries,
with zero open INFY units or reservations, cash 99,990, and realized
net P&L of minus 10.

- `target/infy-six-rollover-readback-55442/launch-01/launcher-start.json` has SHA-256 `FCA9BCCA25E08D1AE84F00DA195B8B70622EA57450280B482802C82B2DECBD43`.
- `target/infy-six-rollover-readback-55442/launch-01/launcher-exit.json` has SHA-256 `E11F9B9D06AA4D01EBBED8E8BBE3F352A1665BFFE302CE2E16203EA2F892E1AB`.
- `target/infy-six-rollover-readback-run-verification.json` has SHA-256 `085EDB182C34F47E7E4C73D0DCDF34421BC3A1EF1A249490AF6D144E5244ACB4`.

Both launcher digests and the recorder exit digest matched the pasted
output. The receipts verified one startup, one readback, and clean
shutdown. A passive check found 55442 stopped with post-run
control-file SHA-256
`C1DC4B158CF22EEDB6614100DF1E09CBBC5AE57B94FAC5BB73BC8F01A4D132E7`.
Protected 5432, all 208 manifest artifacts, the owner handoff receipts,
and 2,599 indexed evidence files matched. The restart recorded zero
retries, Kite calls, or ticket polls. Live trading stayed disabled.

#### Sixth-session INFY recovery packet sealed for 55442 (12 December 2026)

The offline rehearsal used the verified readback at risk revision 16
and the same INFY signal that the sixth-session recovery gate denied.
One explicit synthetic recovery advanced risk to revision 17. Paper
admission at revision 17 reserved one INFY buy unit and 101.5 in cash.
The account had zero open units, cash 99,990, and realized net P&L of
minus 10. The reservation added one order and one journal entry in the same
transaction as recovery. All
10 fills and five dated EOD proofs were preserved. The sixth-session
close proof remained absent.

The packet targets the retained synthetic database
`paper_infy_six_session_20261212` and its existing application role.
The rehearsed transition used the sealed prior hashes and retained
schema. The offline route starts no operational application or
database and needs no password.

- `target/infy-sixth-recovery-55442/manifest.json` has SHA-256 `DEE5964C76C7DEF3A416B9324CA3F26FDE18A2B684FB56E56A481F3DF2142A14`.
- `target/infy-sixth-recovery-55442/offline-launch-01/launcher-start.json` has SHA-256 `2ABDF31B465756D7FDBAA74AEB8034B43A14B09D5D7D35004B076C84C0C7C1BE`.
- `target/infy-sixth-recovery-55442/offline-launch-01/launcher-exit.json` has SHA-256 `0B1A3C62E0CDA8EBE3B35ADDB5F4245EA7360923B0104984B2C631C28FA4AE25`.
- `target/infy-sixth-recovery-handoff-verification.json` has SHA-256 `E88446C69EBEDC2D7A138205DA1AAEA829844BD9B7435D925B4EFFF819F98411`.

Both seal-only receipts passed. All 218 direct pins and 2,660
indexed evidence files matched. Protected 5432 matched its listener
and process baseline, and 55442 remained stopped with control-file
SHA-256
`C1DC4B158CF22EEDB6614100DF1E09CBBC5AE57B94FAC5BB73BC8F01A4D132E7`.
There were zero database starts, JDBC connections, SQL writes,
retries, Kite calls, or ticket polls. Live trading stayed disabled.
Owner handoff and durable recovery remain pending.

#### Sixth-session INFY recovery owner handoff verified on 55442 (12 December 2026)

The recovery owner command ran once in `VerifyOwnerHandoff`. Both
saved launcher receipts matched the sealed manifest. The exit linked
the start digest and verified one seal-only recorder, with
`OWNER_HANDOFF_VERIFIED` and exit code zero.

- `target/infy-sixth-recovery-55442/owner-handoff-01/launcher-start.json` has SHA-256 `5346EE891B5338CF67650477A7EBD2422050F6B873ABCD4B504C9807B6E70519`.
- `target/infy-sixth-recovery-55442/owner-handoff-01/launcher-exit.json` has SHA-256 `7AD761528CE3DAF63880B53877E4A5CA5657AD4E1006C078E8908517C6C15B1A`.
- `target/infy-sixth-recovery-owner-handoff-verification.json` has SHA-256 `C5264364907DF134BF1D8A68ED510048C46BEE2ADC9CAE1DEDF2DB0790E64CAA`.

Protected 5432, all 218 sealed artifacts, and 2,660 indexed evidence
files matched. The disposable 55442 cluster remained stopped with
control-file SHA-256
`C1DC4B158CF22EEDB6614100DF1E09CBBC5AE57B94FAC5BB73BC8F01A4D132E7`.
The execution paths remained empty. Durable recovery remains pending.

#### Durable sixth-session INFY recovery verified on 55442 (12 December 2026)

The single approved recovery advanced risk from revision 16 to 17 in
`paper_infy_six_session_20261212`. Paper admission at revision 17
reserved one synthetic INFY buy unit and 101.5 in cash. The account
had zero open units, cash 99,990, and realized net P&L of minus 10.
The reservation added one order and one journal entry. All 10 fills
and all five dated EOD proofs matched the prior readback. The
sixth-session close proof remained absent.

- `target/infy-sixth-recovery-55442/launch-01/launcher-start.json` has SHA-256 `02BBCE385D1039B99845D210C5548C3D98E97C3E6AEB50D140F9468350B16404`.
- `target/infy-sixth-recovery-55442/launch-01/launcher-exit.json` has SHA-256 `33A2F1080A19064CCC822A355B7C49F483B9B2EA27533FB6E66F50DEBD848445`.
- `target/infy-sixth-recovery-run-verification.json` has SHA-256 `4B956B17C03A10549E599E982C3C0E87BE09608E5497F8EC692594649B7AA5B8`.

Both launcher digests and the recorder exit digest matched the pasted
output. The receipts verified one startup, one recovery workflow, and
clean shutdown. All three JDBC connections closed.
A passive check found 55442 stopped with post-run control-file SHA-256
`179160EC460E67E78C79AE3902DEFBE4A5DC55A239765909F04E43AAC777C85A`.
Protected 5432, all 218 manifest artifacts, the owner handoff receipts,
and 2,660 indexed evidence files matched. The recovery recorded zero
retries, broker requests, Kite calls, or ticket polls. Live trading
stayed disabled.

#### Sixth-session INFY recovery readback sealed for 55442 (13 December 2026)

Offline tests matched the retained synthetic database at risk revision 17.
The readback checks the exact INFY buy reservation for one unit and 101.5,
zero open units, 10 fills, 21 journal entries, and the same five dated EOD
proofs. The sixth-session close proof remains absent.

The sealed runner requires a new postmaster, server read-only defaults,
and one read-only JDBC transaction. The original recovery receipt records
Windows startup time. The subsequent recorder exit bounds the original
SQL startup time for the freshness check. The new packet pins the
installed PowerShell path. The binary and three dialog dependency hashes
match their archived values.

- `target/infy-sixth-recovery-readback-55442/manifest.json` has SHA-256 `A768F86469FE16D6831C1A11908A6EB84D6A54F0887B4F0C98FAC909E1D0BE11`.
- `target/infy-sixth-recovery-readback-55442/offline-launch-01/launcher-start.json` has SHA-256 `D1C1DEFA793CC888E8E126FE7F542B2871C510F199F84D10564208A869E48F5F`.
- `target/infy-sixth-recovery-readback-55442/offline-launch-01/launcher-exit.json` has SHA-256 `53E992E74E9693AEB739F09317DA65CF9B2E8590BB61CC2BD129D981258B3862`.
- `target/infy-sixth-recovery-readback-handoff-verification.json` has SHA-256 `8D50BCFC55F184828221C1D67D847FE55F8A91C807C1289106D189A11FD29969`.

Both seal-only receipts passed. All 205 direct pins and 2,731
indexed evidence files matched. Protected 5432 matched its listener
and process baseline. 55442 remained stopped with control-file SHA-256
`179160EC460E67E78C79AE3902DEFBE4A5DC55A239765909F04E43AAC777C85A`.
The preparation recorded zero database starts, JDBC connections, SQL
writes, retries, Kite calls, or ticket polls. Live trading stayed
disabled. Owner handoff and restart verification remain pending.

#### Sixth-session INFY recovery readback owner handoff verified on 55442 (13 December 2026)

The recovery readback owner command ran once in `VerifyOwnerHandoff`.
Both saved launcher receipts matched the sealed manifest and the
pasted digests. The exit linked the start digest and verified one
seal-only recorder, with `OWNER_HANDOFF_VERIFIED` and exit code zero.

- `target/infy-sixth-recovery-readback-55442/owner-handoff-01/launcher-start.json` has SHA-256 `AD727234B21F9BB2CBB7BB2784AB51E13D9554ADD9352D64241327BE5C75B217`.
- `target/infy-sixth-recovery-readback-55442/owner-handoff-01/launcher-exit.json` has SHA-256 `6D2CB31044D26BE1D900E03A5E64CBCEC91E9384C349E834900256388EB19646`.
- `target/infy-sixth-recovery-readback-owner-handoff-verification.json` has SHA-256 `BE5C8F70AEE82E739F650A9F7DCC3A6780534D1C45674C0EB4CFEB5C79A7CC29`.

Protected 5432, all 205 sealed artifacts, and 2,731 indexed evidence
files matched. 55442 remained stopped with control-file SHA-256
`179160EC460E67E78C79AE3902DEFBE4A5DC55A239765909F04E43AAC777C85A`.
The execution paths remained empty. Restart verification remains pending.

#### Sixth-session INFY recovery readback stopped at the password format gate (13 December 2026)

The one owner attempt produced both launcher receipts and a bound
recorder, cycle, readiness, and workflow chain. Readiness passed once.
The masked prompt returned `PASSWORD_FORMAT` at checkpoint `PASSWORD`
before PostgreSQL startup or authentication. The launcher and recorder
exited with code 2. The cycle recorded `NO_START`, zero database starts,
and zero JDBC connections or SQL writes.

- `target/infy-sixth-recovery-readback-55442/launch-01/launcher-start.json` has SHA-256 `2BEEE9A47EB010FDFC7DB8775913F95272759301FC9A8F217C2A117A878F182A`.
- `target/infy-sixth-recovery-readback-55442/launch-01/launcher-exit.json` has SHA-256 `690425A92F0C96D75F884D2D664CD129ECDB017F3D6D20913E79903D7F5DE229`.
- `target/infy-sixth-recovery-readback-rejected-run-verification.json` has SHA-256 `5020DE4296ABE0C59A9842C8B412D1BB33C4566E9277DD90D987037A080D6C2C`.

55442 remained stopped with unchanged control-file SHA-256
`179160EC460E67E78C79AE3902DEFBE4A5DC55A239765909F04E43AAC777C85A`.
Protected 5432, all 205 sealed artifacts, and all 2,731 indexed evidence
files matched. The attempt recorded zero retries, Kite calls, or ticket
polls. Live trading stayed disabled. Restart verification remains pending.

#### Sixth-session INFY recovery readback R2 sealed offline (13 December 2026)

The first readback stopped at `PASSWORD_FORMAT` before startup. Its
saved receipts matched the pasted output and remain archived. R2 uses
a fresh seal and separate receipt paths. The readiness dialog still
precedes the one masked read. The masked prompt now states the input
format, and offline tests exercised accepted and rejected synthetic
inputs using the existing password policy.

The readback baseline remains risk and admission revision 17, one
reserved INFY buy unit with 101.5 reserved cash, zero open units,
10 fills, 21 journal entries, and the same five dated EOD proofs.
R2 requires a fresh postmaster and a single read-only JDBC transaction.
The packet pins all 17 canonical signal and risk receipt hashes.

- `target/infy-sixth-recovery-readback-r2-55442/manifest.json` has SHA-256 `085E85F5894ED31EBCB7511720B8C5164BB511F479CA45B5FF71DEF813E93C26`.
- `target/infy-sixth-recovery-readback-r2-55442/offline-launch-01/launcher-start.json` has SHA-256 `1916985E343CA24D5412C0E5A2D7E2705B9BED6A8B9231FC336BA192E50E0CBE`.
- `target/infy-sixth-recovery-readback-r2-55442/offline-launch-01/launcher-exit.json` has SHA-256 `3649D634A8A9DFF5507DE37F4615B6CD6E36826722ACDC7F0E88552B1C8D0E51`.
- `target/infy-sixth-recovery-readback-r2-handoff-verification.json` has SHA-256 `24331A844C6673BFC9806F24E0DA2213E211954C41DB84234D451350CD4CA4B9`.

Both seal-only receipts passed. All 205 sealed artifacts and
2,789 indexed evidence files matched. Protected 5432 matched and 55442
remained stopped with control-file SHA-256
`179160EC460E67E78C79AE3902DEFBE4A5DC55A239765909F04E43AAC777C85A`.
The preparation recorded zero database starts, JDBC connections, SQL
writes, password reads, retries, Kite calls, or ticket polls.
Live trading stayed disabled. Owner handoff and restart verification
remain pending.

#### Sixth-session INFY recovery readback R2 owner handoff verified on 55442 (13 December 2026)

The R2 owner command ran once in `VerifyOwnerHandoff`. Both saved
launcher receipts matched the sealed manifest. The exit linked the
start digest and verified one seal-only recorder, with
`OWNER_HANDOFF_VERIFIED` and exit code zero.

- `target/infy-sixth-recovery-readback-r2-55442/owner-handoff-01/launcher-start.json` has SHA-256 `7ECA2D8AFB7FDA2139C8D93BD39A22CBB2F8941C8B7DCD0A8A8A548CDC2F9744`.
- `target/infy-sixth-recovery-readback-r2-55442/owner-handoff-01/launcher-exit.json` has SHA-256 `129CDB4CB94E91796DD2EED23D8FE8C5B1E5A059D7F9E5732DAFB1A4A3D52C00`.
- `target/infy-sixth-recovery-readback-r2-owner-handoff-verification.json` has SHA-256 `EA2551123FEB47B277DCB53DB747C5D44D8CFEDF6F22D71118F34DF5F5723414`.

Protected 5432, all 205 sealed artifacts, and 2,789 indexed evidence
files matched, including the first readback's failure receipts.
55442 remained stopped with unchanged control-file SHA-256
`179160EC460E67E78C79AE3902DEFBE4A5DC55A239765909F04E43AAC777C85A`.
The execution paths remained empty. Restart verification remains pending.

#### Sixth-session INFY recovery readback R2 verified after restart on 55442 (13 December 2026)

One read-only restart reopened `paper_infy_six_session_20261212`.
The new postmaster, server read-only default, and read-only JDBC
transaction verified risk and admission revision 17. The retained
INFY buy reservation still covered one unit with 101.5 in reserved cash, with zero
open units. All 17 canonical receipt hashes, 10 fills, 21 journal
entries, and all five dated EOD proofs matched. The sixth-session
close proof remained absent.

- `target/infy-sixth-recovery-readback-r2-55442/launch-01/launcher-start.json` has SHA-256 `5E311B80A199AC61773FA3F5B83FEEA5AA2623961F72D06C17732349534759A5`.
- `target/infy-sixth-recovery-readback-r2-55442/launch-01/launcher-exit.json` has SHA-256 `B90A5B412A2CAE08456ADBEDDD74DDFC117BA87FE281F194681896C8A13DD53A`.
- `target/infy-sixth-recovery-readback-r2-55442/recorder-01/owner-exit-01.json` has SHA-256 `B4F23D1E443DC3B837058F33D8F381234B04CBBB85230528CB4035583A9F8694`.
- `target/infy-sixth-recovery-readback-r2-run-verification.json` has SHA-256 `960C8FCBBCAE41F3A84F4D9745B926E845DFF9976AA165C985C4424D40218EDF`.

Both launcher digests and the recorder exit digest matched the owner
console. The saved receipts verified one startup, one readback, and
clean shutdown. One JDBC connection opened and closed, with zero SQL
writes. A passive check found 55442 stopped with control-file SHA-256
`9F07C80F767137D9F8E89959B885BD773C880296AF9DDF7516E2DD7B008D87E0`.
Protected 5432, all 205 sealed artifacts, and 2,789 indexed evidence
files matched, including the first readback's rejected attempt.
The cycle recorded zero retries, Kite calls, and ticket polls.
Live trading stayed disabled.

#### Sixth-session synthetic INFY fill packet sealed offline for 55442 (13 December 2026)

The packet binds the verified revision-17 reservation in
`paper_infy_six_session_20261212`. The compiled rehearsal filled one INFY
unit at 100 with a charge of 1 and advanced risk to revision 18. It
consumed the reservation, opened one unit, and ended with zero reserved
cash. The synthetic fill ID is `1437d076-e471-3a08-9d46-ca7cde329a6e`.

The rehearsal preserved the original 10 fills and 21 journal entries and
added one of each. All five dated EOD proofs and their ledger revisions
matched, and the sixth-session close proof remained absent. The rehearsal
also checked the exact recovery reference, rejected duplicate and changed
fill projections, and confirmed rollback after an injected failure before
commit. Java preflight passed. The runner and recorder each rejected 29
altered workflow receipts.

- `target/infy-sixth-fill-55442/manifest.json` seals 203 artifacts with SHA-256 `3D1CD925D3AD02DAEF3DD2A714F576DA3CB92FA48A270F7027079EE0FD3C219E`.
- `target/infy-sixth-fill-55442/offline-result.json` has SHA-256 `BD86A43B898140E47026143781F3CFC1CC392D4AD5B7D43EE75A68A9ECDC7D5E`.
- `target/infy-sixth-fill-55442/offline-launch-01/launcher-start.json` has SHA-256 `AA92C43D45206924BCC3C16142F95781007D3CEBA74E5DD9C436ED20662C93C2`.
- `target/infy-sixth-fill-55442/offline-launch-01/launcher-exit.json` has SHA-256 `6BA62BCD8BADC1A795288382ECB36C64534C45D5D11485CE3AAEFAF8A26AC2CB`.
- `target/infy-sixth-fill-offline-verification.json` has SHA-256 `C64C6E85312950C8D99875C7C629841F7654E79A7997705ED0708EB93539C7A4`.

Both seal-only receipts matched the launcher output. Passive checks
matched protected 5432 and confirmed 55442 stopped with unchanged
control-file SHA-256
`9F07C80F767137D9F8E89959B885BD773C880296AF9DDF7516E2DD7B008D87E0`.
All 2,844 indexed prior evidence files matched. The offline checks used
zero database starts, JDBC connections, retries, Kite calls or
ticket polls. Live trading stayed disabled.

The owner entry at `target/infy-sixth-fill-owner-entry.ps1` holds 122
compiled trading-core class pins from the packet's Java dependency scan
through handoff or execution. Its SHA-256 is `7AAFF0CE0EF90346D78B8D7A7789385F8F6F77C512282254946850C89B43765F`.
The class dependency verification at
`target/infy-sixth-fill-class-dependency-verification.json` has SHA-256
`0EFD61B94FA187F6ACF3C8829A419783F9812368228B0B16D61A33412E1DC4CE`. The check passed without dispatching the launcher.

The owner handoff is next. This advances synthetic paper-fill validation
for the 1 January 2027 readiness target. Durable fill verification
remains pending.

#### Sixth-session synthetic INFY fill handoff receipts absent (13 December 2026)

The owner reported one `VerifyOwnerHandoff` invocation. Both launcher
receipts were absent from `target/infy-sixth-fill-55442/owner-handoff-01`.
The handoff audit stopped at
`FILL_HANDOFF_DIRECTORY_RECEIPT_COUNT`. The execution receipt paths
were also empty. The handoff and durable fill remain unverified.

An offline audit matched both seal-only receipts, all 203 sealed
artifacts, 122 compiled dependency pins, and 2,844 indexed evidence
files. The passive host check matched protected 5432 and found 55442
stopped with unchanged control-file SHA-256
`9F07C80F767137D9F8E89959B885BD773C880296AF9DDF7516E2DD7B008D87E0`.

The observation at
`target/infy-sixth-fill-owner-handoff-observation-01.json` has SHA-256
`D92F4DEDD54480F20826D3B3B58E592D025F02839E8B45C24D9F097D41DF7F54`.
The next diagnostic is the fixed output from the original invocation,
if available.

#### Sixth-session synthetic INFY fill owner handoff verified on 55442 (13 December 2026)

The saved receipts became available after the earlier observation.
They identify one `VerifyOwnerHandoff` invocation. The launcher
verified the owner console and dispatched one seal-only recorder.
Both receipts bound the sealed manifest. The exit linked the start
digest and reported `OWNER_HANDOFF_VERIFIED` with exit code zero.

- `target/infy-sixth-fill-55442/owner-handoff-01/launcher-start.json` has SHA-256 `E4F4A5446B28E7D2EFFF1A4AA4EB7DE1969AC4FB10A21ACD3A9A90FB06D7DE64`.
- `target/infy-sixth-fill-55442/owner-handoff-01/launcher-exit.json` has SHA-256 `6A139FA3B7BA4993521313FDAC1056C67D3BC276C55986566869849114D8B0B2`.
- `target/infy-sixth-fill-owner-handoff-verification.json` has SHA-256 `353D7741AB2AED729FDACAD155ED576F6B0F1C07D5D762A7DE771B30E2FCD453`.

The packet seal, 122 compiled dependency pins, and 2,844 indexed
evidence files matched. Protected 5432 matched and 55442 remained
stopped with unchanged control-file SHA-256
`9F07C80F767137D9F8E89959B885BD773C880296AF9DDF7516E2DD7B008D87E0`.
The execution receipt paths remained empty. The handoff used zero
password reads, database starts, JDBC connections, retries, Kite calls
or ticket polls. Live trading stayed disabled. Durable verification of
the sixth-session fill remains pending, subject to separate approval
for one synthetic fill on disposable 55442.

#### Sixth-session synthetic INFY fill rejected before startup (13 December 2026)

The owner-approved execution ended at `PASSWORD_READINESS` with
`PASSWORD_READINESS_HELPER_REJECTED`. The saved launcher and recorder
receipts linked the denied readiness receipt and the failed cycle. The
launcher exited with code 2. The cycle recorded zero password timers,
Java workers, database startups or fill workflows. The fill remains
unverified.

The sealed runner launched PowerShell from runtime `26.1210.742.0`.
Its copied readiness helper required runtime path `26.1209.1414.0` for
both the helper and its parent. An offline call to the sealed identity
validator reproduced `N20_DIALOG_IDENTITY_REJECTED` with the current
runtime paths. The helper already used by the verified R2 recovery
readback accepted the current pair and rejected a mixed pair. The
diagnostic ran without launching a helper or opening a database
connection.

- `target/infy-sixth-fill-55442/launch-01/launcher-start.json` has SHA-256 `AAA0616BA77042416F5CE8749274B9969AB07B6096BDD1EBE8F91BA1BC6ECD66`.
- `target/infy-sixth-fill-55442/launch-01/launcher-exit.json` has SHA-256 `55624D47E79A0C7215DBE7193184DE063AFC8B5B0BA9F2FED70449765E6B83B5`.
- `target/infy-sixth-fill-55442/recorder-01/owner-exit-01.json` has SHA-256 `0B8C222C5060F604EFC3FFAE696B2E35C35FFB68E8D519FEBC709AEEA76D265B`.
- `target/infy-sixth-fill-rejected-run-verification.json` has SHA-256 `6F8809E33E88C4D45B0FB22141B06367F67AB9A24FDEE0BD1BED910127353D41`.

Passive checks matched protected 5432 and found 55442 stopped with
unchanged control-file SHA-256
`9F07C80F767137D9F8E89959B885BD773C880296AF9DDF7516E2DD7B008D87E0`.
All 2,844 indexed evidence files matched. The cycle recorded zero
retries, broker requests, Kite calls or ticket polls. Live trading
stayed disabled. The next milestone is an offline reseal with the
aligned readiness helper and fresh receipt paths, preserving the
consumed packet and its evidence.

#### Sixth-session synthetic INFY fill R2 sealed offline for 55442 (13 December 2026)

Both pasted launcher digests and the recorder exit digest matched the
original failed run. Its cycle stopped before the password timer and
database startup. The original packet and receipts are preserved.

R2 binds the readiness helper to PowerShell runtime `26.1210.742.0`,
the same runtime pinned by the runner. The offline launcher-to-helper
test rejected the old host-path binding, accepted the aligned helper
and rejected mixed runtime paths. R2 uses separate
receipt paths for seal, handoff and execution.

The rebuilt Java rehearsal matched the original projection exactly.
It advanced risk from 17 to 18, consumed the INFY reservation and
opened one unit. It produced 11 fills and 22 journal entries, with all
five dated EOD proofs unchanged. Java preflight, rollback and
duplicate-rejection tests passed. The R2 index also binds all 122
compiled trading-core class dependencies.

- `target/infy-sixth-fill-r2-55442/manifest.json` seals 205 artifacts with SHA-256 `E1456AFF6299C73CF787CDCFFDB2697C6DA9E483B603FD6A12CE4B2E1685EEDB`.
- `target/infy-sixth-fill-r2-55442/offline-launch-01/launcher-start.json` has SHA-256 `893CBFEECF4A53AC320A7FA9E0C86706AE3BF2B3AADBDEFB28B41B21340F34EA`.
- `target/infy-sixth-fill-r2-55442/offline-launch-01/launcher-exit.json` has SHA-256 `4525F701D42ED6C22B2A0108BB6E4F5DDB270F7FA0F94B6BF20EDDF89CDE9258`.
- `target/infy-sixth-fill-r2-offline-verification.json` has SHA-256 `B5BD808BC0C1E16736692F64C9F0CF6C1ACAEFB27C5B0A4096CDBA70A86BE3C0`.

The two seal-only receipts passed. Passive checks confirmed 55442
stopped with unchanged control-file SHA-256
`9F07C80F767137D9F8E89959B885BD773C880296AF9DDF7516E2DD7B008D87E0`.
Protected 5432 and all 2,995 indexed evidence files matched. The
checks used zero database starts, JDBC connections, retries, Kite
calls or ticket polls. Live trading stayed disabled.

The R2 owner handoff is next. Durable fill verification remains
pending. This advances synthetic paper validation for the
1 January 2027 readiness target.

#### Sixth-session synthetic INFY fill R2 owner handoff verified on 55442 (13 December 2026)

Both saved R2 launcher receipts bind the sealed manifest and one
`VerifyOwnerHandoff` invocation. The launcher verified the owner
console and dispatched one seal-only recorder. The exit linked the
start digest and reported `OWNER_HANDOFF_VERIFIED` with exit code zero.

- `target/infy-sixth-fill-r2-55442/owner-handoff-01/launcher-start.json` has SHA-256 `B492E36DBF029C2EF6DFF17136612A3502936DE0C1BDE533E9354298F3BAD4DA`.
- `target/infy-sixth-fill-r2-55442/owner-handoff-01/launcher-exit.json` has SHA-256 `FEE5926D66281F9A5C92C287DEB6A7D31BB989FA5ADEDE1CDA89B1F62BB1FED5`.
- `target/infy-sixth-fill-r2-owner-handoff-verification.json` has SHA-256 `407A3AEE4A759B52B08919087F72B06E979846F0DB2BCEF1346EB5DE7CBAAD32`.

The corrected readiness binding, all 205 sealed artifacts and 2,995
indexed evidence files matched, including the preserved rejected
packet. Protected 5432 matched, and 55442 stayed stopped with
unchanged control-file SHA-256
`9F07C80F767137D9F8E89959B885BD773C880296AF9DDF7516E2DD7B008D87E0`.
Execution receipt paths were empty. The seal-only handoff required
zero password reads, database starts, JDBC connections, retries,
Kite calls or ticket polls. Live trading stayed disabled. The
sixth-session fill remains unverified.

#### Sixth-session synthetic INFY fill R2 verified on 55442 (13 December 2026)

One owner-approved R2 synthetic fill consumed the revision-17 INFY buy
reservation and advanced risk to revision 18. A fresh read-only
connection verified fill `1437d076-e471-3a08-9d46-ca7cde329a6e`, one
open unit, zero reservations, zero reserved cash, 11 total fills and
22 journal entries. The five dated EOD proofs and their ledger
revisions matched the prior readback. The sixth-session close proof
remained absent. The 17 prior signal and risk receipt digests matched.

- `target/infy-sixth-fill-r2-55442/launch-01/launcher-start.json` has SHA-256 `9F11E3DA81C67B66BF80BA714EC89C256AB4741D4349CE53016C7E1CBFB7B168`.
- `target/infy-sixth-fill-r2-55442/launch-01/launcher-exit.json` has SHA-256 `540F43AE7B81613482B49068E3F384206CFF592C993650DB4A7B9037DB9A694F`.
- `target/infy-sixth-fill-r2-55442/recorder-01/owner-exit-01.json` has SHA-256 `FA279FC43118EA7E8D3E47178C671E1A7F6D05812FD4108485A7236D1C483A08`.
- `target/infy-sixth-fill-r2-run-verification.json` has SHA-256 `C353E0C1AD7A32C2D05CC81C6CFF3C51FEF9CCCF78339298844F983B77A7FA0A`.

The linked receipts verified one startup, one fill workflow and one
clean shutdown. All three JDBC connections closed. A passive check
found 55442 stopped with control-file SHA-256 `53A6B3B8D3050FA459A48A7EFA377646F7BEE641A841FD74A70CA12EEC707282`.
Protected 5432 and indexed evidence matched, including the first
packet's readiness rejection. The cycle recorded zero
retries, broker requests, Kite calls or ticket polls. Live trading
stayed disabled. A read-only restart check is the next milestone.

#### Sixth-session INFY fill R2 readback sealed offline for 55442 (13 December 2026)

The readback binds the verified R2 fill and the original pre-start
rejection. Its acceptance checks require a fresh postmaster,
server-default and transaction read-only mode, and one JDBC
connection closed after verification.

The offline checks matched revision 18, one open INFY unit, the
consumed reservation, 11 fills, 22 journal entries and all five dated
EOD proofs. The sixth-session close proof remains absent. The
verifier checks the 17 existing canonical signal and risk receipt
hashes and the exact recovery reference.

The readiness test exercised the runner and helper validators with
simulated transport. It verified the pinned PowerShell runtime and
rejected the stale helper binding. Java preflight and receipt
guard tests passed without starting a database.

- `target/infy-sixth-fill-r2-readback-55442/manifest.json` seals 201 artifacts with SHA-256 `43CBC77BCE6634B4D4BC6B85F6BBBB1E133CCBB1DFBA650CA90891971E3D1AD3`.
- `target/infy-sixth-fill-r2-readback-55442/offline-launch-01/launcher-start.json` has SHA-256 `C60A053181B522C14EBE3EED57B7E799576800E039B21A0C02B4FF8CBE09ECA7`.
- `target/infy-sixth-fill-r2-readback-55442/offline-launch-01/launcher-exit.json` has SHA-256 `645A8B68585496B29573E46F9893437C29B6BAE297709349BD06BE0427599B6A`.
- `target/infy-sixth-fill-r2-readback-offline-verification.json` has SHA-256 `73EB64FEA7243AE7116C74D778951630A34FFBD079CC6219D043C79324666AAC`.

Both seal-only receipts passed. Protected 5432 and all 3,051
indexed evidence files matched. The disposable 55442 cluster
remained stopped with control-file SHA-256
`53A6B3B8D3050FA459A48A7EFA377646F7BEE641A841FD74A70CA12EEC707282`.
Offline checks recorded zero password reads, database starts, JDBC
connections, SQL writes, retries, Kite calls or ticket polls. Live
trading stayed disabled. The owner handoff is next. The restart
readback remains pending. This advances synthetic paper restart validation
for the 1 January 2027 readiness target.

#### Sixth-session INFY fill R2 readback owner handoff verified on 55442 (13 December 2026)

Both saved launcher receipts bind the sealed readback manifest and
one `VerifyOwnerHandoff` invocation. The launcher verified the owner
console and dispatched one seal-only recorder. The exit linked the
start digest and reported `OWNER_HANDOFF_VERIFIED` with exit code zero.
Both digests and the seal-only recorder PID matched the console output.

- `target/infy-sixth-fill-r2-readback-55442/owner-handoff-01/launcher-start.json` has SHA-256 `09C7141DC2783F5F886AB87554D4DDC12FD5E98D1957FE25B86B7CFE8020DFBF`.
- `target/infy-sixth-fill-r2-readback-55442/owner-handoff-01/launcher-exit.json` has SHA-256 `A354EEB1CD3F541B4258FC7BCBEB7AF7D619C16B40B52030A944BDC03DEC3A09`.
- `target/infy-sixth-fill-r2-readback-owner-handoff-verification.json` has SHA-256 `72215079E0066713B08304CC458FB953FAD422C82C7190D9BF46BEFDF86B3431`.

All 201 sealed artifacts and 3,051 indexed evidence files matched,
including the verified synthetic fill and original readiness rejection.
Protected 5432 matched, and 55442 stayed stopped with unchanged
control-file SHA-256
`53A6B3B8D3050FA459A48A7EFA377646F7BEE641A841FD74A70CA12EEC707282`.
The execution receipt paths remained empty. The seal-only handoff
required zero password reads, database starts, JDBC connections, retries,
Kite calls or ticket polls. Live trading stayed disabled. Verification of
the post-restart fill state remains pending.

#### Sixth-session INFY fill R2 readback verified after restart on 55442 (13 December 2026)

One approved read-only restart reopened `paper_infy_six_session_20261212`.
The fresh postmaster, server default and JDBC transaction all passed the
read-only checks. The readback matched risk revision 18, one open INFY
unit, zero reservations and zero reserved cash. All 11 fills, 22
journal entries, five dated EOD proofs and 17 canonical receipt hashes
matched. The sixth-session close proof remained absent.

- `target/infy-sixth-fill-r2-readback-55442/launch-01/launcher-start.json` has SHA-256 `E2C6CF483D67F342DA206475F7A366B7C4EB9CC372FC28ED5189AE12539C852E`.
- `target/infy-sixth-fill-r2-readback-55442/launch-01/launcher-exit.json` has SHA-256 `08A475F90DE317F4E0F531231DD3E101ADECEEC6457C65EF8E303EDFCF639626`.
- `target/infy-sixth-fill-r2-readback-55442/recorder-01/owner-exit-01.json` has SHA-256 `6B811F067CFCCBFE8E2C01465B43831F609DCF8D0785402B8435141F65784C6E`.
- `target/infy-sixth-fill-r2-readback-run-verification.json` has SHA-256 `3366F52CC581EEC7EE86FA15225194CD81045DE72BEDEAC1FB21005FB714EA84`.

The receipt chain verified one startup, one readback and one clean
shutdown. One JDBC connection opened and closed, and the cycle recorded
zero SQL writes. Passive checks found 55442 stopped with control-file
SHA-256 `6EBF0461BFE46C96CC7200D8DB42CBF5383A0CF42189CF2F7824101357C1D560`.
Protected 5432 and indexed prior evidence matched. The cycle recorded
zero retries, Kite calls or ticket polls. Live trading stayed disabled.

#### Sixth-session synthetic INFY exit packet sealed offline for 55442 (13 December 2026)

The packet binds the verified read-only restart at revision 18.
The compiled rehearsal exercised one reducing-only synthetic INFY
exit from the open unit. It advanced risk to revision 19 and left
zero open units, zero reservations, and zero reserved cash. The
synthetic exit fill ID is `91f398cf-e7f2-3b63-b425-c3607eba99e6`.

The rehearsal preserved the 11 existing fills and added one, reaching
12 total. It reached 24 journal entries. All five dated EOD
proofs and their ledger revisions matched. The sixth-session close
proof remained absent. Java preflight, receipt integrity, rollback,
and duplicate-rejection checks passed. The independent verifier matched all
17 prior canonical receipt digests and one new reducing-risk receipt.

The readiness test exercised the actual runner and helper validators
with simulated transport, accepted the pinned current runtime, and
rejected stale or mixed runtime paths.

- `target/infy-sixth-exit-55442/manifest.json` seals 212 artifacts with SHA-256 `097F9F17506B7B2779C56EBD35E860DD36B1499F333E51CD1132CA9EE4D1F54E`.
- `target/infy-sixth-exit-55442/offline-result.json` has SHA-256 `C17E1B52FCBB385183057945C70731E9808F0B0809FCE3FBF5FB01A15CBF474A`.
- `target/infy-sixth-exit-55442/offline-launch-01/launcher-start.json` has SHA-256 `9C6B8757B4B90A070FB4911E6A742C0DD5809B07E2E5F4A016FA93A373338F8F`.
- `target/infy-sixth-exit-55442/offline-launch-01/launcher-exit.json` has SHA-256 `B91A83B0E4201194AC72CF8A33D5CC4EFA39159E6ABD3974B6BEDAD54113A0F9`.
- `target/infy-sixth-exit-offline-verification.json` has SHA-256 `2170250AEFEC306CA10EE5628E931E1A57B6C2391F94589BA54E4FB7E95B7942`.

Both seal-only receipts passed. Protected 5432 and all 3,103
indexed evidence files matched. Passive checks confirmed 55442
stopped with unchanged control-file SHA-256
`6EBF0461BFE46C96CC7200D8DB42CBF5383A0CF42189CF2F7824101357C1D560`.
The offline checks used zero database starts, JDBC connections,
Kite calls, ticket polls or retries. Live trading stayed disabled.

The owner handoff is next. Durable exit verification remains pending.
This advances synthetic paper exit validation for the 1 January 2027
readiness target.

#### Sixth-session synthetic INFY exit owner handoff verified on 55442 (13 December 2026)

Both saved launcher receipts bound the sealed exit manifest and
one `VerifyOwnerHandoff` invocation. The launcher verified the owner
console and dispatched one seal-only recorder. The exit linked the
start digest and reported `OWNER_HANDOFF_VERIFIED` with exit code zero.

- `target/infy-sixth-exit-55442/owner-handoff-01/launcher-start.json` has SHA-256 `49DC57655E998C3B0C9DC4B67EC0E1F19B260BA36E3D1CA8A3B4B11A7C429C0D`.
- `target/infy-sixth-exit-55442/owner-handoff-01/launcher-exit.json` has SHA-256 `A608E9499A8F644D3B2943DB74123C788285E096128F61E43904A78432FF536E`.
- `target/infy-sixth-exit-owner-handoff-verification.json` has SHA-256 `FB190A683D2CE02FD9AA3BCE5113DC62FD5F1106AE249D8F03F557BC99424F3E`.

All 212 sealed artifacts and 3,103 indexed evidence files matched,
including the verified fill readback and original readiness
rejection. Protected 5432 matched and 55442 stayed stopped with
unchanged control-file SHA-256
`6EBF0461BFE46C96CC7200D8DB42CBF5383A0CF42189CF2F7824101357C1D560`.
The execution receipt paths were empty. The seal-only handoff used
zero password reads, database starts, JDBC connections, retries,
Kite calls or ticket polls. Live trading stayed disabled. Durable
verification of the synthetic exit remains pending.

#### Sixth-session synthetic INFY exit verified on 55442 (13 December 2026)

One owner-approved reducing-only synthetic INFY exit advanced risk from
revision 18 to 19. The independent read-only connection verified exit
fill `91f398cf-e7f2-3b63-b425-c3607eba99e6`, 12 fills, 24 journal
entries, and a flat ledger with zero open units or reserve. All five
dated EOD proofs and their ledger revisions matched. The sixth-session
close proof remained absent. The verifier matched all 17 prior canonical
receipts and the new reducing-risk receipt.

- `target/infy-sixth-exit-55442/launch-01/launcher-start.json` has SHA-256 `129F482B81D2990D3A5AA56A1CBDEEFBBC96B3F5C3E6A4C39D0C7FED27C548D9`.
- `target/infy-sixth-exit-55442/launch-01/launcher-exit.json` has SHA-256 `2BF2B74B1A7E322F44B9B1EAB94CA2CC6747CCCC5B475E01FBABC8191B33E050`.
- `target/infy-sixth-exit-55442/recorder-01/owner-exit-01.json` has SHA-256 `5B67586AE4D9E01FFABFE3745CF247CA5559BD69A6E95C713B705BDD88F761EC`.
- `target/infy-sixth-exit-run-verification.json` has SHA-256 `E76C5EE82FC8E8F5ECE42B4E2AA2E3602F76346E38E7CC4D17E02BD26761E431`.

Both launcher receipts and the linked recorder chain verified one
startup, one exit workflow and one clean shutdown. All three JDBC
connections closed. A passive check found 55442 stopped with
control-file SHA-256 `15774CB7442A9AFD0522237F5DF7EFDC91CA4A06581F3EAB873DD7A3B1F23CFF`.
The detached audit passed after adding its missing expected cluster
identifier. It verified the saved evidence without launching the packet.
Protected 5432 and prior evidence matched. The cycle recorded zero
retries, broker requests, Kite calls or ticket polls. Live trading
stayed disabled. This verifies the synthetic exit needed for the
sixth-session EOD close.

#### Sixth-session INFY EOD close packet sealed offline for 55442 (13 December 2026)

The packet binds the verified, flat revision-19 synthetic INFY exit.
The in-memory close at `2026-12-04T10:00:00Z` advanced risk to revision
20 and created the sixth EOD proof for 4 December at ledger revision
24. The first five proof hashes and ledger revisions matched. The
sixth proof used the verified exit reconciliation hash `ee85698ce3a4e1b26ad11c8ce49734c03af9c03326a1ba7e2dcef01d37030672`.

The ledger stayed flat with zero open units or reserve, 12 unchanged
fills, and 24 unchanged journal entries. The close set the emergency
stop and risk halt and disabled entry and reduction authorization.
The independent reader matched all 18 existing canonical receipts.
Java preflight passed. The offline checks rejected premature and
non-flat closes, verified rollback, and confirmed that replay adds
no duplicate proof.

Both the seal and runner check the readiness helper's exact runtime
path. The simulated transport test exercised the actual runner and
helper validators and rejected stale or mixed runtime paths.

- `target/infy-sixth-eod-55442/manifest.json` seals 210 artifacts with SHA-256 `C110DAE0981E66A63E0D375B81E723FC94129FF7E7F8EAD8CE5B4305DB6E2910`.
- `target/infy-sixth-eod-55442/offline-result.json` has SHA-256 `9930359AC4579AA1205C52AF1C652AAE6F41C521CF83E8A7F3201F4E80719922`.
- `target/infy-sixth-eod-55442/offline-launch-01/launcher-start.json` has SHA-256 `700C113061AED7FFA443FB61A9DCF651EE7E7196680B3E8FC6C510CDA84A9498`.
- `target/infy-sixth-eod-55442/offline-launch-01/launcher-exit.json` has SHA-256 `1E6CFB7C53DA36758FB1B42AADFE86BB6E18545114BAE5EB59215272D348F538`.
- `target/infy-sixth-eod-offline-verification.json` has SHA-256 `CFEDAA8CD1E1B7CBCAD4F5DCF493C8B462056C41F4F7F2CFB8FC63FF722F016B`.

Both seal-only receipts passed. The protected 5432 identities and all
3,166 indexed evidence files matched. Port 55442 stayed stopped with
unchanged control-file SHA-256
`15774CB7442A9AFD0522237F5DF7EFDC91CA4A06581F3EAB873DD7A3B1F23CFF`.
Offline checks used zero database starts, JDBC connections, retries,
Kite calls or ticket polls. Live trading stayed disabled.

The owner handoff is next. The durable EOD close remains unverified.
This advances synthetic paper EOD validation for the 1 January 2027
readiness target.

#### Sixth-session INFY EOD close owner handoff verified on 55442 (13 December 2026)

Both saved launcher receipts bound the sealed EOD manifest and one
`VerifyOwnerHandoff` invocation. The launcher verified the owner
console and dispatched one seal-only recorder. The exit linked the
start digest and reported `OWNER_HANDOFF_VERIFIED` with exit code zero.

- `target/infy-sixth-eod-55442/owner-handoff-01/launcher-start.json` has SHA-256 `B0D556724C2F3EEBB286DA669F4ED1B21C73FEAA4CCB2744B69E99E508216166`.
- `target/infy-sixth-eod-55442/owner-handoff-01/launcher-exit.json` has SHA-256 `C67304C011212C76228499D98280328ABC72700E48249A959B2C4D74F1714935`.
- `target/infy-sixth-eod-owner-handoff-verification.json` has SHA-256 `E514C7335404743AEE3264B222A62C37CA4F25BEB41DEA82D0BB171FA154D792`.

All 210 sealed artifacts and 3,166 indexed evidence files matched,
including the verified exit and original readiness rejection.
Protected 5432 matched and 55442 stayed stopped with unchanged
control-file SHA-256
`15774CB7442A9AFD0522237F5DF7EFDC91CA4A06581F3EAB873DD7A3B1F23CFF`.
Execution receipt paths remained empty. The seal-only handoff required
zero password reads, database starts, JDBC connections, retries, Kite
calls or ticket polls. Live trading stayed disabled. Durable EOD close
verification remains pending.

#### Sixth-session INFY EOD close verified on 55442 (13 December 2026)

One owner-approved synthetic end-of-day close advanced risk from
revision 19 to 20. The independent read-only connection verified the
sixth dated EOD proof on 4 December at ledger revision 24. It matched
all five earlier proof hashes and ledger revisions. All 12 fills,
24 journal entries and 18 canonical receipt digests stayed unchanged.
The ledger remained flat with zero open units or reserve. The close
set the emergency stop and risk halt.

- `target/infy-sixth-eod-55442/launch-01/launcher-start.json` has SHA-256 `C5638C704C84D9B74E97BF8C43AB738665D7D1043A3ECEA2B9BDFC90AFC0B0B6`.
- `target/infy-sixth-eod-55442/launch-01/launcher-exit.json` has SHA-256 `B8497A877C63E4C0C62B4F4F9DBBB639C3F9B770932C00C0BAEFDD6F4D86CD09`.
- `target/infy-sixth-eod-55442/recorder-01/owner-exit-01.json` has SHA-256 `83AA340F703F8F7191ABC86DF837D4C1AC2895E44743E8B00DCA5122CD20CE72`.
- `target/infy-sixth-eod-run-verification.json` has SHA-256 `A231644C4E54AA32CDDF078CE68EBCF6F5E2431B94317B95AC7F94D0C544F7AD`.

Both launcher receipts and the linked recorder chain verified one
startup, one close workflow and one clean shutdown. All three JDBC
connections closed. A passive check found 55442 stopped with
control-file SHA-256 `F2C6C709E6D47AC77A227E7E6F048BEE9B3935A9AB1575FD08FD9414ADA0037E`.
Protected 5432 and prior evidence matched. The cycle recorded zero
retries, broker requests, Kite calls or ticket polls. Live trading
stayed disabled. Verification after a separate read-only restart
remains pending.

#### Sixth-session INFY EOD readback sealed offline for 55442 (13 December 2026)

The packet binds the verified sixth-session EOD close and all three
owner-supplied close digests. The readback checks require a fresh
postmaster, server-default and transaction read-only mode, and one
JDBC connection closed after verification.

The offline checks matched revision 20, six dated proofs, 12 unchanged
fills, 24 unchanged journal entries and all 18 canonical receipt
digests. The ledger was flat with zero reserve and the emergency stop
and risk halt set. Java preflight and the guard tests rejected altered
evidence, unsafe connections and stale readiness identities.

- `target/infy-sixth-eod-readback-55442/manifest.json` seals 203 artifacts with SHA-256 `8B60D4824623B438606918C90B1F075EEDB3382B184463B5511A299BC14EABBD`.
- `target/infy-sixth-eod-readback-55442/offline-launch-01/launcher-start.json` has SHA-256 `145DAF3E6A53099E106E7890B90AA1B27D09120CCD898A8575A07161DB6DE1B3`.
- `target/infy-sixth-eod-readback-55442/offline-launch-01/launcher-exit.json` has SHA-256 `BB546C98A22F7E621C5E610697BF76B88ADC5AC8E3AF64158ECCE5750664DD8E`.
- `target/infy-sixth-eod-readback-offline-verification.json` has SHA-256 `3A8B4DAAB36005C876D7C05F2E95F4D904DB6DE3ADBE2DD09BE22D64B3BFC275`.

Both seal-only receipts passed, protected 5432 matched, and all 3,227
indexed evidence files matched. The disposable cluster stayed stopped
with control-file SHA-256
`F2C6C709E6D47AC77A227E7E6F048BEE9B3935A9AB1575FD08FD9414ADA0037E`.
The offline checks used zero password reads, starts, JDBC connections,
SQL writes, retries, Kite calls or ticket polls. Live trading stayed
disabled. Durable restart verification remains pending.

#### Sixth-session INFY EOD readback verified on 55442 (13 December 2026)

One read-only restart confirmed risk revision 20 and the six dated INFY
EOD proofs. All 12 fills, 24 journal entries, and 18 canonical receipt
digests matched the close evidence. The ledger was flat with zero open
units and zero reservations. Emergency stop and risk halt were set.

- `target/infy-sixth-eod-readback-55442/launch-01/launcher-start.json` has SHA-256 `5545C7B4C23547D170CCC01D80010FC7596C1C7934AB44AC246C3F2F65519CB5`.
- `target/infy-sixth-eod-readback-55442/launch-01/launcher-exit.json` has SHA-256 `C4A561F017D656EDB000837BAE2CDDD04CB2E36211E399170D2885DCF946C5B9`.
- `target/infy-sixth-eod-readback-run-verification.json` has SHA-256 `94F0A547057078246C997EB43AB1300A764D6853D437A7A2DBBF1F3C23DD6D40`.

The saved launcher receipts and their recorder, workflow, and clean
shutdown records passed verification. The fresh postmaster and the
transaction both enforced read-only mode. The single JDBC connection
closed, with zero SQL writes, retries, Kite calls, or ticket polls.
Live trading stayed disabled. The passive host check confirmed that
55442 was stopped and the protected 5432 process and listeners matched.
All 3,227 indexed evidence files retained their hashes.

#### Sixth-session INFY exit/EOD replay sealed offline for 55442 (13 December 2026)

The three pasted EOD readback receipt digests matched their saved files.
Using that revision 20 evidence, the offline replay returned the original
reducing exit admission (journal sequence 23), fill (sequence 24), and
sixth dated EOD proof (proof revision 0). It rejected changed admission
and fill payloads under the same keys. The flat ledger retained 12 fills,
24 journal entries, all 18 canonical receipt digests, and six dated
proofs, with zero new fills, journal entries, or proofs.

The first sealed packet exposed a relative fixture path in the
stopped-cluster preflight. Its seal and receipts were preserved. The
fresh R2 packet pins the Java working directory to the develop checkout.
R2 passed Java and PowerShell guard tests, stopped-cluster read-only
preflight, and both seal-only launcher receipt checks.

- `target/infy-sixth-exit-eod-replay-55442-r2/manifest.json` seals 215 artifacts with SHA-256 `7D4F291D37C827B7130D3D82002F4D7685A9AAB8199A31B3C68954100A620144`.
- `target/infy-sixth-exit-eod-replay-55442-r2/offline-launch-01/launcher-start.json` has SHA-256 `8AAC27256BF30AE085225F11FE644EE01B8DBAF53082A996BD1A760EE79DCCB2`.
- `target/infy-sixth-exit-eod-replay-55442-r2/offline-launch-01/launcher-exit.json` has SHA-256 `342B29605B908A2BBA37B02BD4F54A3CBF05407B5C0A5CF04079C5C9400CBAF1`.
- `target/infy-sixth-exit-eod-replay-offline-verification.json` has SHA-256 `F5DA1181C96A84A2DA008E1EF1B8B09B4F99DA6D2C99B6C1BD747E5BB8718165`.

The 5432 process and listeners matched and all 3,278 indexed evidence
files verified. Port 55442 stayed stopped with the same control-file hash.
Offline verification used zero password reads, database starts, JDBC
connections, SQL writes, retries, Kite calls, or polls. Live trading
stayed disabled. Durable replay on 55442 remains pending.

#### Sixth-session INFY exit/EOD replay R2 owner handoff verified (13 December 2026)

The original owner console completed one `VerifyOwnerHandoff` for the
R2 seal. The saved start and exit receipts agree on the manifest,
launcher identity, session, and recorder exit. The exit recorded
`OWNER_HANDOFF_VERIFIED` with code 0. Both earlier seal-only receipts
also matched.

- `target/infy-sixth-exit-eod-replay-55442-r2/owner-handoff-01/launcher-start.json` has SHA-256 `6FC05E911C624C6E66A83B848286783404F3A850521818B7D177887CC879287C`.
- `target/infy-sixth-exit-eod-replay-55442-r2/owner-handoff-01/launcher-exit.json` has SHA-256 `37DBDEDE4757EE5B936D75F7BBD460F022248FFED084F324FF09ED72D91D7AB3`.
- `target/infy-sixth-exit-eod-replay-r2-owner-handoff-verification.json` has SHA-256 `C895F3C57A9C35392DBC911EAB93961B0449C4D267F373F0333FE1D4639EC10A`.

All 215 sealed artifacts and 3,278 indexed evidence files matched.
The protected 5432 process and listeners matched, and the 55442
cluster remained stopped with the same control-file hash. The handoff
used zero database starts, JDBC connections, SQL writes, retries, Kite
calls, or polls. Live trading stayed disabled. Durable replay on 55442
remains pending.

#### Sixth-session INFY exit/EOD replay R2 verified on 55442 (13 December 2026)

One owner-approved read-only cycle replayed the retained exit admission
at journal sequence 23, fill at sequence 24, and the sixth dated EOD
proof at proof revision 0. Changed payloads under the same admission or
fill keys were rejected. The replay added zero fills, journal entries,
or proofs. Risk revision 20, the flat ledger, 12 fills, 24 journal
entries, six dated proofs, and 18 canonical receipt digests matched
the earlier durable readback.

- `target/infy-sixth-exit-eod-replay-55442-r2/launch-01/launcher-start.json` has SHA-256 `E3698483E45D2B84565E0F6F20F98C3986A642388CB396E92DB52C0A13550538`.
- `target/infy-sixth-exit-eod-replay-55442-r2/launch-01/launcher-exit.json` has SHA-256 `E362A426C87D9907CA45974D81F8A49B45361C6147EBC991C9CB97878B2A4035`.
- `target/infy-sixth-exit-eod-replay-r2-run-verification.json` has SHA-256 `5010117D4DD36736FDD856CCFB05BB7B8927D282BE5B3D9152FEFF79501B3C9F`.

Both saved launcher receipts and the recorder, workflow, and clean
shutdown receipts verified. The server default and transaction enforced
read-only mode, and the one JDBC connection closed. The passive host
check confirmed that 55442 was stopped and the protected 5432 process
and listeners matched. All 3,278 indexed evidence files verified.
The cycle recorded zero SQL writes, retries, Kite calls, or polls.
Live trading stayed disabled.

#### Sixth-session INFY post-replay readback sealed offline for 55442 (13 December 2026)

The three pasted R2 replay digests matched the saved launcher and
recorder receipts. The post-replay packet binds those receipts and the
verified read-only replay outcome. Its offline guards check risk
revision 20, 12 fills, 24 journal entries, six dated EOD proofs, all
18 canonical receipt digests, and a flat ledger. The verified replay
added zero fills, journal entries, or proofs.

- `target/infy-sixth-exit-eod-replay-readback-55442/manifest.json` seals 219 artifacts with SHA-256 `0DD525A9B0314551F31339EF0A603544BB7F4DA654304D044844DBC6C31835AB`.
- `target/infy-sixth-exit-eod-replay-readback-55442/offline-launch-01/launcher-start.json` has SHA-256 `95A693658A589B7AC148895A6E15B4654A01AFA77D1D5F8053F7493AB355E4BE`.
- `target/infy-sixth-exit-eod-replay-readback-55442/offline-launch-01/launcher-exit.json` has SHA-256 `679D299C978CD52B5E083E798B4EE04BA2B53EBA703E538683D7A122642162E5`.
- `target/infy-sixth-exit-eod-replay-readback-offline-verification.json` has SHA-256 `E0A8F1ECC693AD49EE795694A386178768853FEA7F46A82523CC342D706E5C1A`.

The sealed runner passed read-only preflight, both seal-only receipts
verified, and all 3,338 indexed evidence files matched. The passive
host check found 55442 stopped with the same control-file hash and
the protected 5432 process and listeners intact. Offline preparation
used zero database starts, JDBC connections, SQL writes, retries,
Kite calls, or polls. Live trading stayed disabled. Post-replay
restart verification remains pending.

#### Sixth-session INFY post-replay readback verified on 55442 (13 December 2026)

One read-only restart confirmed revision 20, all 12 unchanged fills,
24 journal entries, and six dated EOD proofs. The ledger was flat with
zero open units and reservations. All 18 canonical receipt digests
matched. The fresh durable snapshot matched the verified R2 replay
evidence, including the original exit identities and all six proof hashes.

- `target/infy-sixth-exit-eod-replay-readback-55442/launch-01/launcher-start.json` has SHA-256 `88F60459D1A87815346D70E1DCBEE8427CA4E0D1D48FB391C529013BFC863512`.
- `target/infy-sixth-exit-eod-replay-readback-55442/launch-01/launcher-exit.json` has SHA-256 `5B11B8452B58C9C3A188ADAE63B6AEBAE2E04ABFACB9CFF0796CDCD735CAA8C7`.
- `target/infy-sixth-exit-eod-replay-readback-run-verification.json` has SHA-256 `3F0F6CEB2F6FC73299022119C8438DB1F890BFA09C43A8299BBFBE6A4A216687`.

Both saved launcher receipts and the recorder, workflow, and clean
shutdown receipts passed verification. The server default and
transaction enforced read-only mode, and the single JDBC connection
closed. The passive host check found 55442 stopped and the protected
5432 process and listeners matched. All 3,338 indexed evidence files
matched. The restart recorded zero SQL writes, retries, Kite calls,
or polls. Live trading stayed disabled.

#### Seven-session INFY rollover sealed offline for 55442 (14 December 2026)

All three pasted post-replay readback digests matched the saved receipts.
The new synthetic fixture advanced risk from revision 18 to 19 at the
7 December rollover. The entry candidate returned `RECOVERY_REQUIRED`.
The gate rolled back with neither candidate receipt retained, and
emergency stop and risk halt stayed on.

The flat ledger retained 12 fills, 24 journal entries, zero open units,
and zero reservations. Six date-filtered EOD proofs for 27 and
30 November and 1–4 December matched ledger revisions 4, 8, 12, 16, 20,
and 24. The seventh session had no close proof. The new fixture uses
`paper_infy_seven_session_20261213`, with its own account and role, and preserves
the earlier database and evidence.

The independent Java reader and PowerShell guards passed offline. The
reader accepted equal integer widths and rejected altered proofs, leaked
gate receipts, and stale timestamps. The stopped-cluster preflight and
both seal-only receipts passed. The seal binds all 13 migration files.

- `target/infy-seven-session-rollover-55442/manifest.json` seals 250 artifacts with SHA-256 `9178B693603292557EF34BAFA52157807619D870D35807394D7D1A3C6D4493A7`.
- `target/infy-seven-session-rollover-55442/offline-launch-01/launcher-start.json` has SHA-256 `A3032AD1C92ECF87EE3C2683C2EBE5600CE6B764D8991CFE7D72C37901C57C78`.
- `target/infy-seven-session-rollover-55442/offline-launch-01/launcher-exit.json` has SHA-256 `85EAE12C641252F4620183F5C40763795B40C0D027BE0B20DD73006646D0D6AA`.
- `target/infy-seven-session-rollover-offline-verification.json` has SHA-256 `98229B5783CF5FE3503604F344D86466442666158CE0F39218431D9C5C1656F4`.

Protected 5432 matched, all 3,386 indexed evidence files matched, and
55442 stayed stopped with the same control-file hash. Offline checks
used zero database starts, password reads, JDBC connections, SQL
writes, retries, Kite calls, or polls. Live trading stayed disabled.
Owner handoff and durable rollover verification remain pending.

#### Seven-session INFY rollover owner handoff verified (14 December 2026)

One `VerifyOwnerHandoff` in the owner console passed. The saved start
and exit receipts agree on the seal, launcher identity, session, and
recorder exit. The exit recorded `OWNER_HANDOFF_VERIFIED` with code 0.
Both prior seal-only receipts also matched.

- `target/infy-seven-session-rollover-55442/owner-handoff-01/launcher-start.json` has SHA-256 `271CF50FDB398B029C1E2A6A2AC92B575808FA70A05A27BBA6E7602638178853`.
- `target/infy-seven-session-rollover-55442/owner-handoff-01/launcher-exit.json` has SHA-256 `5B67A91AA1AAD9F04F90B37240930613CE2C3A475C597BFBEE09022CC91E8994`.
- `target/infy-seven-session-rollover-owner-handoff-verification.json` has SHA-256 `37E17CC254181B8A1DD8B302AEDD91FD3E0E7817BC6C69AEC2EE0BBE18D08F31`.

The audit matched all 250 sealed artifacts and 3,386 indexed evidence
files. The protected 5432 process and listeners matched, and 55442 stayed
stopped with the same control-file hash. The handoff used zero database
starts, JDBC connections, SQL writes, retries, Kite calls, or polls.
Live trading stayed disabled. Durable rollover verification remains
pending.

#### Durable seven-session INFY rollover verified on 55442 (14 December 2026)

One approved cycle created the isolated synthetic database
`paper_infy_seven_session_20261213`, applied 13 migrations, and seeded
the single planned paper account. The seventh-session rollover reached
risk revision 19 from 18. The candidate entry returned
`RECOVERY_REQUIRED`; the gate rolled back and neither candidate receipt
persisted. Risk halt and emergency stop stayed active.

The durable ledger matched the sealed offline result with 12 fills,
24 journal entries, six dated EOD proofs, zero open units, and zero
reservations. The rollover and gate probe added zero fills, journal
entries, or EOD proofs.

- `target/infy-seven-session-rollover-55442/launch-01/launcher-start.json` has SHA-256 `EB8902C1AA5CB38565D91D350B3DDB8217CBC0E6C82ADDEC170E0DA2D668F6F0`.
- `target/infy-seven-session-rollover-55442/launch-01/launcher-exit.json` has SHA-256 `45EE26038148EC286C8536B1F9A8271076B89C5E98012DFE66C7EC5A13990FC2`.
- `target/infy-seven-session-rollover-run-verification.json` has SHA-256 `3CC94439B7373E9A453108389AF0F0968B781778CD2C57EDCDA1BC9466176693`.

Both saved execution receipts and the recorder, workflow, and clean
shutdown receipts verified. All 78 JDBC connections closed. The
passive host check confirmed that 55442 was stopped and the protected
5432 process and listeners matched. All 3,386 indexed evidence files
matched. The cycle recorded zero protected cluster writes, broker
requests, retries, Kite calls, or polls. Live trading stayed disabled.

#### Seven-session INFY rollover readback sealed offline for 55442 (14 December 2026)

The three pasted rollover digests matched the saved launcher and
recorder receipts. The archived workflow, independent durable
projection, and offline rehearsal agreed on risk revision 19, 12 fills,
24 journal entries, all six dated EOD proofs, and a flat ledger with
zero open units and reservations.

The archived entry returned `RECOVERY_REQUIRED` and rolled back with
neither seventh-session gate receipt retained. The new readback checks
the durable gate state, missing receipts, and dates and hashes of all
six proofs through one future read-only JDBC snapshot. Java and
PowerShell offline guards rejected altered evidence, gate results, and
unsafe startup options.

- `target/infy-seven-session-rollover-readback-55442/manifest.json` seals 171 artifacts with SHA-256 `A4922203B8A1CCE079C969CCCD909F3791F6105DE7797B01C76838BEC2F36074`.
- `target/infy-seven-session-rollover-readback-55442/offline-launch-01/launcher-start.json` has SHA-256 `BFFA8C610CFDFE56A6EEF6B37DCF3C975C9C377360C133F50BB550E9B9426B13`.
- `target/infy-seven-session-rollover-readback-55442/offline-launch-01/launcher-exit.json` has SHA-256 `C756A8F0AD9D9EE67CC1423A2859A4E140FA544BD4BD9F6A1B2A025049584461`.
- `target/infy-seven-session-rollover-readback-offline-verification.json` has SHA-256 `DBDD0C981EAD5FB3A0DDDED3FA3CA4A0F79EC2CEFD8AFB832E5F970D3C7DE8D9`.

The sealed runner passed its read-only preflight and both seal-only
receipts verified. All 3,465 indexed evidence files matched, protected
5432 matched, and 55442 stayed stopped with the same control-file hash.
The offline checks used zero password reads, database starts, JDBC
connections, SQL writes, retries, Kite calls, or polls. Live trading
stayed disabled. Durable rollover readback remains pending.

#### Seven-session INFY rollover readback owner handoff verified (14 December 2026)

One `VerifyOwnerHandoff` completed in the owner console. The saved
launcher start and exit receipts agree on the manifest, launcher
identity, session, and recorder exit. The exit recorded
`OWNER_HANDOFF_VERIFIED` with code 0. Both prior seal-only receipts matched.

- `target/infy-seven-session-rollover-readback-55442/owner-handoff-01/launcher-start.json` has SHA-256 `8EB603E94AF7700BECE5117FDC68B81D181F6B88C3CE5B06BD361B1E0E6348A8`.
- `target/infy-seven-session-rollover-readback-55442/owner-handoff-01/launcher-exit.json` has SHA-256 `56C9A9086BD85ECE70FB9E20C16FFE797CB668ED897C65443A7ED2822ED66E40`.
- `target/infy-seven-session-rollover-readback-owner-handoff-verification.json` has SHA-256 `48CF71CBA2017AD6D084A8ACDD479C0275207A780F9337090B15D60434513E67`.

All 171 sealed artifacts and 3,465 indexed evidence files matched.
The protected 5432 process and listeners matched, and 55442 remained
stopped with the same control-file hash. The handoff used zero database
starts, JDBC connections, SQL writes, retries, Kite calls, or polls.
Live trading stayed disabled. Durable readback remains pending.

#### Seven-session INFY rollover readback execution receipts pending (14 December 2026)

The two pasted owner handoff digests matched the saved receipts and
stopped-cluster read-only preflight passed. The owner command was
issued once. The single saved-metadata observation found no execution
launcher, recorder, or workflow receipts, so the requested durable
readback and shutdown cycle remain unverified.

The passive check found 55442 stopped with the same control-file hash
and the protected 5432 process and listeners matched. The verified
handoff and sealed evidence were preserved.

- `target/infy-seven-session-rollover-readback-execution-observation.json` has SHA-256 `EFC4614C647E54405A0CE8F5EE96A5EAC5AFAF841EEC482812979ACDD7F3B0D8`.

#### Seven-session INFY rollover readback session history checked (14 December 2026)

The owner reported `PS_PROMPT` and the execute session-history marker
`INFY_SEVEN_SESSION_ROLLOVER_READBACK_EXECUTE_HISTORY` returned
`NO_MATCH` with `SealMatch=null`. The default saved history also
returned `NO_MATCH`. The original console's configured saved-history
path remains unconfirmed.

The execution receipt paths were empty and the durable readback remains
unverified. The archive audit matched all 171 sealed artifacts and
3,465 indexed evidence files. 55442 was stopped with the same control
file hash, and the protected 5432 process and listeners matched.

- `target/infy-seven-session-rollover-readback-history-observation.json` has SHA-256 `E05EA43B61797228346934DD9D0408CA6741FCF49221CCE7FB6479BA88553C5E`.

#### Seven-session INFY rollover readback saved history checked (14 December 2026)

The owner's configured saved-history check returned `NO_MATCH` with
`SealMatch=null` for
`INFY_SEVEN_SESSION_ROLLOVER_READBACK_EXECUTE_SAVED_HISTORY`. The prior
session-history check also returned `NO_MATCH`. The execution receipt
paths were empty, and the durable readback remains unverified.

The archive audit matched all 171 sealed artifacts and 3,465 indexed
evidence files, including the seal and handoff receipts. Protected 5432
matched, and 55442 was stopped with the same control-file hash.

The next preparation step is a fresh offline read-only packet with
new receipt paths and a visible entry marker. The current packet and
its handoff receipts remain archived.

- `target/infy-seven-session-rollover-readback-saved-history-observation.json` has SHA-256 `0F1E6D21EA565B07F882ED626CC4B6D9C6A4B713E3FD23E0CB5C54256AD9B7FE`.

#### Seven-session INFY rollover readback R2 sealed offline (14 December 2026)

R2 uses separate launcher, recorder, and run receipt paths. The
launcher emits `INFY_SEVEN_SESSION_ROLLOVER_READBACK_R2_ENTRY_BEGIN`
before receipt claim or native dispatch. The original packet, its
handoff and seal receipts, and both history observations remain archived.

The offline tests matched the verified rollover at risk revision 19
with six dated EOD proofs, 12 fills, 24 journal entries, and a flat
ledger. They verified the archived `RECOVERY_REQUIRED` denial and
rollback and bound the readback to an empty set of seventh-session gate
receipts. The future reader uses one read-only JDBC connection.

- `target/infy-seven-session-rollover-readback-55442-r2/manifest.json` seals 171 artifacts with SHA-256 `9ACF722C654492A4928B1D89E98E1556F97AF1F7B4F78CB4268FA1C2FCF014C9`.
- `target/infy-seven-session-rollover-readback-55442-r2/offline-launch-01/launcher-start.json` has SHA-256 `A3F197304B29D5C2D68BA8BE66FB083C7849B0F3636098E0B2F49FDD1BF373D0`.
- `target/infy-seven-session-rollover-readback-55442-r2/offline-launch-01/launcher-exit.json` has SHA-256 `E13EE6DAD71BFBEEB5DEBA9FF277CEBFB1F54613CD4088A190EABFF4373EC1D6`.
- `target/infy-seven-session-rollover-readback-r2-offline-verification.json` has SHA-256 `386A6A8E92095DC731D69141D62183198C179532CE3EED8683387B0D02A9EB51`.

Read-only preflight and both seal-only receipts passed. All 3,507
indexed evidence files matched. Protected 5432 matched, and 55442 stayed
stopped with the same control-file hash. Offline work used zero
password reads, database starts, JDBC connections, SQL writes, retries,
Kite calls, or polls. Live trading stayed disabled. Owner handoff and
durable readback remain pending.

#### Seven-session INFY rollover readback R2 owner handoff verified (14 December 2026)

One R2 `VerifyOwnerHandoff` completed in the owner console. The saved
start and exit receipts agree on the R2 seal, launcher identity,
session, and recorder exit. The exit recorded `OWNER_HANDOFF_VERIFIED`
with code 0. Both prior seal-only receipts and the offline R2 entry
marker proof matched.

- `target/infy-seven-session-rollover-readback-55442-r2/owner-handoff-01/launcher-start.json` has SHA-256 `487CE256AF0E8DCD74ABA490CF969E024432FFFF4AD5331B4ABBF9E5EF22A44E`.
- `target/infy-seven-session-rollover-readback-55442-r2/owner-handoff-01/launcher-exit.json` has SHA-256 `FE3F0E34E1DD179D7E8F57FF770AEEE0152E09FA4E84390E3D816009A27593F5`.
- `target/infy-seven-session-rollover-readback-r2-owner-handoff-verification.json` has SHA-256 `5E13D1A8D4B52A768701602C821DC9702F9CABC8501F042E1AC9ACA2D492F1BB`.

All 171 sealed artifacts and 3,507 indexed evidence files matched,
including the archived original readback packet. Protected 5432 matched,
and 55442 remained stopped with the same control-file hash. The handoff
used zero database starts, JDBC connections, SQL writes, retries, Kite
calls, or polls. Live trading stayed disabled. Durable R2 readback
remains pending.

#### Seven-session INFY rollover readback R2 verified on 55442 (14 December 2026)

One read-only restart confirmed risk revision 19, 12 unchanged fills,
24 journal entries, all six dated EOD proofs, and a flat ledger with
zero open units and reservations. The archived `RECOVERY_REQUIRED`
denial and rollback matched the saved rollover. The fresh snapshot
confirmed that the recovery gate held and neither candidate receipt
persisted.

- `target/infy-seven-session-rollover-readback-55442-r2/launch-01/launcher-start.json` has SHA-256 `62296F149437EF29F6491AB3B4A953002D1879D0D4597933CC15573C32DB6BF3`.
- `target/infy-seven-session-rollover-readback-55442-r2/launch-01/launcher-exit.json` has SHA-256 `60C19A8C49C3351F9ED7EBD350419170E23064961A23CEE625B9A8B30430BA57`.
- `target/infy-seven-session-rollover-readback-r2-run-verification.json` has SHA-256 `362E4D9E492EDB8C7AC6B67649DFCFA85575DE35E88112E47669A394CA2C18B9`.

Both saved execution receipts and the clean shutdown verified. Server
and transaction read-only mode held and the single JDBC connection
closed. The handoff ran in Windows session 2 and execution ran in
session 3. The sealed launcher verified the same owner account in
both. The corrected detached audit checks chronology across launches
and session continuity within each launch.

The passive check confirmed 55442 was stopped and protected 5432's
process and listeners matched. All 3,507 indexed evidence files
matched, including the original packet. R2 recorded zero SQL writes,
retries, Kite calls, or polls. Live trading stayed disabled.

#### Seventh-session INFY recovery packet sealed offline for 55442 (14 December 2026)

The pasted R2 manifest, launcher, and recorder digests matched the
saved revision 19 readback. The in-memory seventh-session recovery
advanced risk to revision 20 and reserved one synthetic INFY BUY unit.
The 12 fills and all six dated EOD proof hashes and ledger revisions
matched the prior readback. The one new journal entry was the
reservation. Open units remained zero.

Java and PowerShell offline guards checked the exact archived recovery
gate, proof identities, and stopped-cluster startup options. The
rehearsal rejected an altered proof and a second application without
changing the ledger, and an injected pre-commit failure rolled back the
recovery and reservation together.

- `target/infy-seventh-session-recovery-55442/manifest.json` seals 194 artifacts with SHA-256 `1FC45F4B68B17A8F634C9A937D3B659BFD1794E851D9F0BDE7AA532C9171C34E`.
- `target/infy-seventh-session-recovery-55442/offline-launch-01/launcher-start.json` has SHA-256 `AB0F60C2752DE7C77D4193EFC9BADDEF078D27B8EA6D9798F766EBF670CF23E2`.
- `target/infy-seventh-session-recovery-55442/offline-launch-01/launcher-exit.json` has SHA-256 `B24C123BC2575C505F86718236DB75FB3AF5F519A2411E533C90C8504AF9AAC7`.
- `target/infy-seventh-session-recovery-offline-verification.json` has SHA-256 `3C9782A33E8D600E722FF20F115BA1396E6FA8615286C77699DB4EA729E2DA9D`.

The first candidate preflight stopped at a missing PowerShell path
resolver. The rejected manifest was archived and the resolver restored
in the runner and recorder. The corrected stopped-cluster preflight
and both seal-only receipts passed. Protected 5432 matched, all 3,560
indexed evidence files matched, and 55442 stayed stopped with the
same control-file hash. Offline work used zero password reads,
database starts, JDBC connections, SQL writes, retries, Kite calls,
or polls. Live trading stayed disabled. Durable recovery remains
pending.

#### Seventh-session INFY recovery owner handoff verified (14 December 2026)

One `VerifyOwnerHandoff` completed in the owner console. The saved
launcher start and exit receipts agree on the manifest, launcher
identity, session, and recorder exit. The exit recorded
`OWNER_HANDOFF_VERIFIED` with code 0. Both earlier seal-only receipts
matched.

- `target/infy-seventh-session-recovery-55442/owner-handoff-01/launcher-start.json` has SHA-256 `C9E2FDD7AE2769F2CAEFED087CABB60C0BCF7E0F40E6C7E1E331C00F6801D76A`.
- `target/infy-seventh-session-recovery-55442/owner-handoff-01/launcher-exit.json` has SHA-256 `107C6C767B9EF438352DA8D029A8E9AA434E3C65455EFC97C4654BC186ECAF27`.
- `target/infy-seventh-session-recovery-owner-handoff-verification.json` has SHA-256 `2F26DFC7C7DC428E541C4ECBFF3AEC859D728F53EA0411322D45DD4C2EB75C07`.

All 194 sealed artifacts and 3,560 indexed evidence files matched.
Protected 5432 matched, and 55442 remained stopped with the same
control-file hash. The handoff used zero database starts, JDBC
connections, SQL writes, retries, Kite calls, or polls. Live trading
stayed disabled. Durable seventh-session recovery remains pending.

#### Seventh-session INFY recovery verified on 55442 (14 December 2026)

The owner ran the sealed recovery once. Both saved execution launcher
receipts matched the manifest and recorder chain. The launcher
completed with exit code 0.

- `target/infy-seventh-session-recovery-55442/launch-01/launcher-start.json` has SHA-256 `688B76EC69C2886F29ED30E26E946757869CDA1C5B1513EF37CCE3DB5B0D50C9`.
- `target/infy-seventh-session-recovery-55442/launch-01/launcher-exit.json` has SHA-256 `9400A00ADD773C33300785B008655216D84249619F31771476885B28FD4B50CB`.
- `target/infy-seventh-session-recovery-run-verification.json` has SHA-256 `B8168903AF93E079F285E8577183F3A2C0378BF1867619518144F63EFD27A60B`.

A fresh read-only JDBC connection verified durable risk revision 20,
advanced from 19, and one synthetic INFY BUY reservation for one unit
with 101.5 in reserved cash. The ledger stayed flat with zero open
units. It recorded one admission journal entry, bringing the ledger
revision and journal count to 25. All 12 fills and six date-keyed
EOD proofs matched the prior evidence.

The cycle recorded one startup, one workflow, and one verified clean
shutdown. Three JDBC connections closed. The passive host check found
55442 stopped and the protected 5432 service, process, and listeners
matched. All 194 sealed artifacts and 3,560 indexed evidence files
matched. The cycle recorded zero retries, Kite calls, or ticket polls.
Live trading stayed disabled.

#### Seventh-session INFY recovery readback sealed offline for 55442 (14 December 2026)

The saved recovery receipts and owner transcript agree on durable risk
revision 20, one synthetic INFY BUY reservation for one unit, and
101.5 in reserved cash. The offline readback tests bind that state,
12 fills, and all six dated EOD proof hashes and ledger revisions.
The future readback requires one read-only JDBC connection and checks
both the server default and transaction read-only settings.

- `target/infy-seventh-session-recovery-readback-55442/manifest.json` seals 174 artifacts with SHA-256 `E25BC4DD4D8427B76195F2C36A28C8F52AA2560DC510F6C3DD7F8378838451AD`.
- `target/infy-seventh-session-recovery-readback-55442/offline-launch-01/launcher-start.json` has SHA-256 `3B4013D7B39C344CBADE7CE84F0A9C117A2DC9B66624139917285CBBCA37F72F`.
- `target/infy-seventh-session-recovery-readback-55442/offline-launch-01/launcher-exit.json` has SHA-256 `FEF815959F02758A8B55D51F2787BFF06D48819E82496797414D1819D8E62FAB`.
- `target/infy-seventh-session-recovery-readback-offline-verification.json` has SHA-256 `7B049329F87A4D7B58081BB1E9B7AF8D5ADAAB7A71A9040D6F082C409F573DC1`.

Both seal-only receipts and the stopped-cluster preflight passed.
The 3,636 indexed evidence files matched, including all 69 files in
the completed recovery packet. Protected 5432 matched, and 55442
stayed stopped with the same control-file hash. Offline work used
zero database starts, password reads, JDBC connections, SQL writes,
retries, Kite calls, or ticket polls. Live trading stayed disabled.
Owner handoff and the post-restart readback remain pending as part of
the synthetic paper durability work for the 1 January 2027 target.

#### Seventh-session INFY recovery readback owner handoff receipts pending (14 December 2026)

The one-time seal-only owner command was issued. The receipt directory
was empty at the metadata check, so the owner handoff and post-restart
readback remain unverified. The offline audit verified both seal
receipts, 174 sealed artifacts, and 3,636 indexed evidence files.

The passive check found 55442 stopped at the saved control-file hash
and protected 5432 matched. The observation is saved in
`target/infy-seventh-session-recovery-readback-owner-handoff-observation.json` with SHA-256 `1FBB233DAAC48BE03376779CFAC7B1C62B6D155668FC63FC19EF344C46900E7C`. The pending owner
console result is the next input for receipt verification.

#### Seventh-session INFY recovery readback owner handoff verified (14 December 2026)

One `VerifyOwnerHandoff` completed in the owner console. Both saved
launcher receipts match the sealed manifest and bind the same
launcher, session, and recorder exit. The exit recorded
`OWNER_HANDOFF_VERIFIED` with code 0.

- `target/infy-seventh-session-recovery-readback-55442/owner-handoff-01/launcher-start.json` has SHA-256 `91A853E89224C2278B86F8AABAF9576A5A6AB946A4D2561097619820EF743C4B`.
- `target/infy-seventh-session-recovery-readback-55442/owner-handoff-01/launcher-exit.json` has SHA-256 `E08F227064AE94B4E7824D405CABEECAF2F394FCAF6BF2E58D5EB78FCD9B77D0`.
- `target/infy-seventh-session-recovery-readback-owner-handoff-verification.json` has SHA-256 `5BAFF7E73DF058FAB3723FC1646C9A4EDADA815793BB2703E9D78546301A4061`.

The offline seal receipts, 174 sealed artifacts, and 3,636 indexed
evidence files matched. Protected 5432 matched and 55442 stayed
stopped at the same control-file hash. The handoff used zero
database starts, JDBC connections, SQL writes, retries, Kite calls,
or ticket polls. Live trading stayed disabled. The post-restart
readback of revision 20, one INFY paper reservation, 12 fills, and
six unchanged EOD proofs remains pending.

#### Seventh-session INFY recovery readback verified on 55442 (14 December 2026)

One read-only owner restart verified durable risk revision 20 and
one reserved synthetic INFY BUY for one unit with 101.5 in reserved
cash. All 12 fills and six dated EOD proof hashes and ledger revisions
matched the recovery evidence. The ledger remained flat.

- `target/infy-seventh-session-recovery-readback-55442/launch-01/launcher-start.json` has SHA-256 `A69E3C7AF8659DB59CFB64F862963949D410A61DCA8CA84B1A9FB727F8AE6C2F`.
- `target/infy-seventh-session-recovery-readback-55442/launch-01/launcher-exit.json` has SHA-256 `DF9CE9107086B2EA5CCADA0F841E10DBB14AD2212514220107C53406C45FEC8A`.
- `target/infy-seventh-session-recovery-readback-run-verification.json` has SHA-256 `73A873A45F858DBFA31E0B379F626BBE6D2F6770203030DA1A2D78D7974581EB`.

Both execution receipts matched the owner handoff, manifest, and
recorder chain. The launcher exited with code 0. The server default
and JDBC transaction were read-only, and the only JDBC connection
closed. The cycle recorded one startup and one verified clean
shutdown. A passive check confirmed 55442 was stopped and protected
5432 matched. All 174 sealed artifacts and 3,636 indexed evidence
files matched. The cycle recorded zero SQL writes, retries, Kite
calls, or ticket polls. Live trading stayed disabled.

#### Seventh-session synthetic INFY fill packet sealed offline for 55442 (14 December 2026)

The saved recovery readback and owner transcript agree on revision 20,
one reserved paper BUY for one INFY unit, 12 fills, and six dated
EOD proofs. The offline fill rehearsal consumed the reservation and
advanced risk to revision 21. It produced one open INFY unit, 13
fills, and 26 journal entries. All six EOD proof hashes and ledger
revisions matched. The offline tests rejected a duplicate fill and
verified rollback on an injected failure.

- `target/infy-seventh-session-fill-55442/manifest.json` seals 183 artifacts with SHA-256 `E6605479C089CE0B13F1A137BE11398DA6BD77EACFFB575D91FF2564E8B6CBCE`.
- `target/infy-seventh-session-fill-55442/offline-launch-01/launcher-start.json` has SHA-256 `8DB38E8E09D0DDD94CADA11F464D8D4677EB1B5F5DCE7A8365F424621EF1CEAD`.
- `target/infy-seventh-session-fill-55442/offline-launch-01/launcher-exit.json` has SHA-256 `E13A39D273CE963ED0130C0688212B0D2CA8C2B3F3194C63FC6BA38B5F41838F`.
- `target/infy-seventh-session-fill-offline-verification.json` has SHA-256 `B5F1F5A80E2D0FF65B9002164FF3CB71DBF7777C9F5A5A1115D60E3321F7B7DC`.

Both seal-only receipts and preflight passed. The 3,693 indexed
evidence files matched, including all 49 files in the completed
recovery readback packet. Protected 5432 matched, and 55442 stayed
stopped at the same control-file hash. The offline work used zero
database starts, JDBC connections, SQL writes, retries, Kite calls,
or ticket polls. Live trading stayed disabled. The owner handoff
and durable fill verification remain pending for the synthetic
paper validation work for the 1 January 2027 readiness target.

#### Seventh-session synthetic INFY fill owner handoff verified (14 December 2026)

The owner ran one seal-only handoff. Both saved launcher receipts
matched the manifest and tied the same launcher and session to the
recorder exit. The launcher reported `OWNER_HANDOFF_VERIFIED` with
exit code 0.

- `target/infy-seventh-session-fill-55442/owner-handoff-01/launcher-start.json` has SHA-256 `2D675FE799A03CCF14F1CEF7A33E22F9AC785BB61CF2A1294F95E06A4A95D8EE`.
- `target/infy-seventh-session-fill-55442/owner-handoff-01/launcher-exit.json` has SHA-256 `4644AE81B1220ABFBFAE9CEE5D86071AAD22960E58EFAE46BAD87C36214B46CC`.
- `target/infy-seventh-session-fill-owner-handoff-verification.json` has SHA-256 `C6A7F13E0666FE9F66AEBBAC412F9705D36BCD8AD82DCD0A26E6D0DFC4B7F622`.

The offline seal receipts, all 183 sealed artifacts, and 3,693 indexed
evidence files matched. Protected 5432 matched and 55442 stayed
stopped at the saved control-file hash. The handoff used zero
database starts, JDBC connections, SQL writes, retries, Kite calls,
or ticket polls. Live trading stayed disabled. Durable fill
verification remains pending.

#### Seventh-session synthetic INFY fill verified on 55442 (14 December 2026)

The owner ran the sealed synthetic fill once. The fresh read-only
JDBC verification matched risk revision 21, one open INFY unit, and a
consumed reservation. There were 13 fills and 26 journal entries.
All six dated EOD proof hashes and ledger revisions matched the
verified pre-fill readback.

- `target/infy-seventh-session-fill-55442/launch-01/launcher-start.json` has SHA-256 `AF61A05D8CA42F878A5A196FBA265DD97ED9C079C3923A7A7900D874108F2971`.
- `target/infy-seventh-session-fill-55442/launch-01/launcher-exit.json` has SHA-256 `6DC1649F9C89BC016C224F0BC7D374DB98963A161253E41272BADD2DB514DB0E`.
- `target/infy-seventh-session-fill-run-verification.json` has SHA-256 `69CEDF4AA53AE8F607E4977A6B983217C83D7FD35AB94DB2635924DE0248E17B`.

Both saved execution receipts matched the manifest, owner handoff,
and recorder chain. The launcher exited with code 0. The cycle
recorded one startup and one verified clean shutdown. All three JDBC
connections closed. The passive check found 55442 stopped, and
protected 5432 matched. All 183 sealed artifacts and 3,693 indexed
evidence files matched. The cycle recorded zero retries, Kite calls,
or ticket polls. Live trading stayed disabled. The synthetic paper
fill is ready for a separate post-restart readback.

#### Seventh-session INFY fill readback sealed offline for 55442 (14 December 2026)

The saved fill execution and pasted owner transcript agree on durable
risk revision 21, one open INFY unit, the consumed reservation, 13
fills, and 26 journal entries. The offline readback checks bind the
exact fill and receipt identities and all six dated EOD proof hashes
and ledger revisions. The future readback uses one read-only JDBC
connection and requires both server default and transaction read-only.

- `target/infy-seventh-session-fill-readback-55442/manifest.json` seals 173 artifacts with SHA-256 `F20DB2A8359453A9C8BD980876B4CC0487A0BB1B45B873C8F6F56FD4B294B354`.
- `target/infy-seventh-session-fill-readback-55442/offline-launch-01/launcher-start.json` has SHA-256 `F7F35D0C59FBAF5C72AD981B85AE7EB476231A358BEF85F4770AE7D353FB0231`.
- `target/infy-seventh-session-fill-readback-55442/offline-launch-01/launcher-exit.json` has SHA-256 `BCB915FC26663C34DC41E480B8D2F86676E2718AE2156EF81480336493A6182D`.
- `target/infy-seventh-session-fill-readback-offline-verification.json` has SHA-256 `E7EFFF9AA075A4FB1B9090718B3BF729AD4B7840A31E54E9D3457916E2A65819`.

Both seal-only receipts and the stopped-cluster preflight passed.
All 3,758 indexed evidence files matched, including 58 files
in the completed fill packet. Protected 5432 matched and 55442
stayed stopped at the saved control-file hash. Offline work used
zero database starts, password reads, JDBC connections, SQL writes,
retries, Kite calls, or ticket polls. Live trading stayed disabled.
Owner handoff and the post-restart readback remain pending under the
synthetic paper validation work for the 1 January 2027 target.

#### Seventh-session INFY fill readback owner handoff verified (14 December 2026)

The owner ran one seal-only handoff. Both saved launcher receipts
matched the sealed manifest and tied the same launcher and session to
the recorder exit. The launcher reported `OWNER_HANDOFF_VERIFIED`
with exit code 0.

- `target/infy-seventh-session-fill-readback-55442/owner-handoff-01/launcher-start.json` has SHA-256 `E5E705F9DC9933BBA883A2412DFA68E99BCADDEEE1A8DE4BDEBAA84A2DEE04C4`.
- `target/infy-seventh-session-fill-readback-55442/owner-handoff-01/launcher-exit.json` has SHA-256 `34859EF9FA796FFBEEFA429F77B50DBC7555A9A7C68DFA32C44D059E9499C70B`.
- `target/infy-seventh-session-fill-readback-owner-handoff-verification.json` has SHA-256 `D84A28BC3BAAF243738ECB74B4651F0B63D8CAD916D1049D042805652B0D5DBC`.

The offline seal receipts, all 173 sealed artifacts, and 3,758
indexed evidence files matched. Protected 5432 matched and 55442
stayed stopped at the saved control-file hash. The handoff used zero
database starts, JDBC connections, SQL writes, retries, Kite calls,
or ticket polls. Live trading stayed disabled. The post-restart
readback of revision 21, one open INFY unit, zero reservations, 13
fills, and six unchanged EOD proofs remains pending.

#### Seventh-session INFY fill readback execution receipts pending (14 December 2026)

The pasted owner handoff matched both saved handoff receipts. The
one-time read-only restart command was issued. The execution receipt
paths were empty at the metadata check. The restart and durable
readback remain unverified.

The passive check found 55442 stopped at the saved post-fill control
hash, and protected 5432 matched. The offline audit matched all
173 sealed artifacts and 3,758 indexed evidence files. The record
`target/infy-seventh-session-fill-readback-execution-observation.json` has SHA-256
`F14349AC75E828D374A3EC156541FC6B309385B2FC6D7FF30FD976D9ED0563CA`. The owner console result remains pending.

#### Seventh-session INFY fill readback verified on 55442 (14 December 2026)

One read-only owner restart verified durable risk revision 21, one
open INFY unit, zero reservations, and all 13 fills and 26 journal
entries. All six dated EOD proof hashes and ledger revisions matched
the saved fill execution. The readback also verified the 20 retained
receipt digests.

- `target/infy-seventh-session-fill-readback-55442/launch-01/launcher-start.json` has SHA-256 `DAE8DDF6AC5171C82A1B08B6D066488C43DDAC9A778CF0A0706103414B572F65`.
- `target/infy-seventh-session-fill-readback-55442/launch-01/launcher-exit.json` has SHA-256 `77AFB638017B724AD255DC878C1B7BFEFBA62D6F651961AB3077599611392594`.
- `target/infy-seventh-session-fill-readback-run-verification.json` has SHA-256 `F9698F928C5914951B56BF2CC9F065744F695CCC34360B1D4158515901B1A041`.

Both execution receipts matched the manifest, handoff, and recorder
chain. The launcher exited with code 0. The server default and
transaction were read-only. One JDBC connection opened and closed.
The cycle recorded one startup and one verified clean shutdown.
The passive check found 55442 stopped and protected 5432 matched.
All 173 sealed artifacts and 3,758 indexed evidence files matched.
The cycle recorded zero SQL writes, retries, Kite calls, or ticket
polls. Live trading stayed disabled.

#### Seventh-session synthetic INFY exit packet sealed offline for 55442 (14 December 2026)

The saved fill readback and pasted owner transcript agree on risk
revision 21, one open INFY unit, no reservations, 13 fills, and six
dated EOD proofs. The offline exit rehearsal applied one reducing-only
synthetic SELL for that unit at end of day. Risk advanced to 22 and
the ledger was flat with 14 fills and 28 journal entries. All six
dated EOD proof hashes and ledger revisions matched.

- `target/infy-seventh-session-exit-55442/manifest.json` seals 187 artifacts with SHA-256 `7530885891334B02D874F1B015BC97FB8C32BBA62203B368D601FBDEA022D52D`.
- `target/infy-seventh-session-exit-55442/offline-launch-01/launcher-start.json` has SHA-256 `B9E7DE29C28F1CC10E19D84304C6E656F1801B5977B844624EFAA242D4DE22EB`.
- `target/infy-seventh-session-exit-55442/offline-launch-01/launcher-exit.json` has SHA-256 `B3134B6FCD3FB7B2FD33F99C922551E69E2C2A6918EE57432F6B703166D59773`.
- `target/infy-seventh-session-exit-offline-verification.json` has SHA-256 `D49BF4C291DF3F3CBA27FC9BEEC9594CC0B55AB137E4BEDE9C0E73540C2F02EB`.

Both seal-only receipts and the stopped-cluster preflight passed.
All 3,814 indexed evidence files matched, including 48 files
from the completed fill readback packet. Protected 5432 matched and
55442 stayed stopped at the saved control-file hash. Offline work
used zero database starts, password reads, JDBC connections, SQL
writes, retries, Kite calls, or ticket polls. Live trading stayed
disabled. The owner handoff and durable exit verification are pending
for the synthetic paper validation work for the 1 January 2027 target.

#### Seventh-session synthetic INFY exit owner handoff verified (14 December 2026)

The owner ran one seal-only handoff. Both saved launcher receipts
matched the sealed manifest and tied the launcher and session to the
recorder exit. The launcher reported `OWNER_HANDOFF_VERIFIED` with
exit code 0.

- `target/infy-seventh-session-exit-55442/owner-handoff-01/launcher-start.json` has SHA-256 `9F624C55F04AE3E3D0B5367D0578FC68597C4662A9E95F2E9CAAC75246D7FEE9`.
- `target/infy-seventh-session-exit-55442/owner-handoff-01/launcher-exit.json` has SHA-256 `BF7BF8B0F0914072352B379B5E3763E3BFF867C99FB130B9189570AEB11C1AAA`.
- `target/infy-seventh-session-exit-owner-handoff-verification.json` has SHA-256 `F4D1E060477923374C8C9B4E15B7741E41071D8AADB6BE79DBB76A0FED571CAF`.

The offline seal receipts, 187 sealed artifacts, and 3,814 indexed
evidence files matched. Protected 5432 matched and 55442 stayed
stopped at the saved control-file hash. The handoff used zero
database starts, JDBC connections, SQL writes, retries, Kite calls,
or ticket polls. Live trading stayed disabled. Durable exit
verification remains pending.

#### Seventh-session synthetic INFY exit stopped before startup (14 December 2026)

Both saved execution launcher receipts and their recorder and cycle
digests matched. The launcher exited with code 2. The readiness
dialog had been accepted, and the Java child exited at the password
gate. The cycle recorded zero password timer starts, database starts,
workflows, or shutdowns. The last verified state remains risk
revision 21 with one open INFY unit.

The sealed Java argument file omitted `paper.fixture.runRoot`. The
worker requires this property in Execute mode before reading the
password. Artifact-only preflight skipped that gate. The consumed
packet and its receipts remain preserved.

Protected 5432 matched, and 55442 was stopped with the same
control-file hash. All 187 sealed artifacts and 3,814 indexed evidence
files matched. There were zero retries, Kite calls, or ticket polls.
Live trading stayed disabled. The next step is to seal a fresh exit
packet offline with the correct run path and test that binding before
another owner attempt.

- `target/infy-seventh-session-exit-failed-run-verification.json` has SHA-256 `A11B3254DBD75C5996D0A581C6B3A36F062C01E525E56473C07F56532BF61175`.

#### Seventh-session synthetic INFY exit R2 sealed offline for 55442 (14 December 2026)

The original packet's saved failure receipts remain intact. The
pasted `ALREADY_USED` marker shows the repeat command stopped at
claim. The original failed before the password timer or database
startup. The last verified database state is revision 21 with one
open INFY unit.

R2 binds the Java launch arguments to the fresh R2 run directory.
Actual Java preflight rejects missing or incorrect run paths and
accepts the corrected binding. The offline exit rehearsal still
advances risk from 21 to 22 with a single reducing-only EOD sell,
a flat ledger, 14 fills, 28 journal entries, and six unchanged dated
EOD proofs.

- `target/infy-seventh-session-exit-r2-55442/manifest.json` seals 189 artifacts with SHA-256 `306B41D269EB2B24BD8148E703593319BD95FC5BE713813CE4883602FE070459`.
- `target/infy-seventh-session-exit-r2-55442/offline-launch-01/launcher-start.json` has SHA-256 `496F6EF70DD23F69A77B2E7A398112FD0C17523913D1EB07F71F70C56AC21532`.
- `target/infy-seventh-session-exit-r2-55442/offline-launch-01/launcher-exit.json` has SHA-256 `7563EAE4005512EEF5DFF34A2D2CF0DAE3AE8DBABEF43626C27895318F3C6DC1`.
- `target/infy-seventh-session-exit-r2-offline-verification.json` has SHA-256 `F69F6044157ECFFA0DC563A6B6AB8F4CF6759482A38874C5432CABBEEF85DDEF`.

Both offline seal receipts and stopped-cluster preflight passed. All
3,876 indexed evidence files matched, including 57 files from the
original exit packet. Protected 5432 matched and 55442 stayed stopped
at the saved control-file hash. Offline work used zero database starts,
password reads, JDBC connections, SQL writes, retries, Kite calls,
or ticket polls. Live trading stayed disabled. R2 owner handoff and
durable exit verification remain pending.

#### Seventh-session synthetic INFY exit R2 owner handoff verified (14 December 2026)

The owner ran one seal-only handoff. Both saved launcher receipts
matched the sealed manifest and tied the launcher and session to the
recorder exit. The launcher reported `OWNER_HANDOFF_VERIFIED` with
exit code 0. The corrected R2 Java run path and its offline negative
tests also matched the sealed evidence.

- `target/infy-seventh-session-exit-r2-55442/owner-handoff-01/launcher-start.json` has SHA-256 `3802FA54A49E19EC52F0F28E0290390F01DF7EC01AE7954200CC5994EB58FE41`.
- `target/infy-seventh-session-exit-r2-55442/owner-handoff-01/launcher-exit.json` has SHA-256 `DF40917E71E508C02413EC5AB8237C94C2071C36AA5C11567218A7118A7FD6DC`.
- `target/infy-seventh-session-exit-r2-owner-handoff-verification.json` has SHA-256 `C61AC382AD3BC619B469E2C2CC17FE207BA8A39BCAD8E2AC26CC1ECDC41B8A98`.

The original failed packet, both R2 offline seal receipts, 189 sealed
artifacts, and 3,876 indexed evidence files matched. Protected 5432
matched and 55442 stayed stopped at the same control-file hash.
The handoff used zero database starts, JDBC connections, SQL writes,
retries, Kite calls, or ticket polls. Live trading stayed disabled.
Durable exit verification remains pending.

#### Seventh-session INFY exit R2 execution receipts pending (14 December 2026)

The saved R2 owner handoff, corrected Java run path, and original
failed archive verified. The one-time R2 synthetic exit command was
issued. The execution receipt paths were empty at the metadata
check, so the durable exit remains unverified.

The passive check found 55442 stopped at the saved control hash and
protected 5432 matched. The offline audit matched 189 sealed
artifacts and 3,876 indexed evidence files. The observation report
`target/infy-seventh-session-exit-r2-execution-observation.json` has SHA-256
`0B945F42CB99A3D9A6117B5FDC0A976866844F11D2D017862329D36CBC47BCD6`. The owner console result remains pending.

#### Seventh-session INFY exit R2 timed out before startup (14 December 2026)

The pasted R2 launcher and recorder digests matched the saved receipts
and cycle. The corrected Java run-root binding verified. The readiness
dialog reached its 60-second deadline, so the launcher exited with
code 2. The password timer and PostgreSQL startup never began. The
last verified state remains risk revision 21 with one open INFY unit,
so the seventh-session EOD close remains pending.

55442 was stopped at the saved control-file hash. Protected 5432,
the original failed attempt, all 189 sealed R2 artifacts, and 3,876
indexed evidence files matched. There were zero retries, Kite calls,
or ticket polls. Live trading stayed disabled.

- `target/infy-seventh-session-exit-r2-failed-run-verification.json` has SHA-256 `962DF4BC6D8E9376F6F9DEBDA4DB4AF0D660EDABC651AFFB1630D9C1EDB8623C`.

#### Seventh-session synthetic INFY exit R3 sealed offline for 55442 (14 December 2026)

The pasted R2 timeout matched the saved launcher, recorder, and
cycle receipts. R2 stopped before the password timer and PostgreSQL
startup. The last verified state is risk revision 21 with one open
INFY unit. The original exit and R2 archives remain preserved.

R3 has a fresh run directory and separate receipt paths. Java
preflight verified the exact R3 path and rejected missing, old, and
relative paths. The readiness dialog retains its 60-second window
and the masked password prompt retains its separate 150-second
window. The offline exit rehearsal again advanced risk to revision
22 with one reducing-only EOD sell, a flat ledger with 14 fills and
28 journal entries, and all six dated EOD proof hashes and ledger
revisions preserved.

- `target/infy-seventh-session-exit-r3-55442/manifest.json` seals 189 artifacts with SHA-256 `31BF2E3448672E391B5BA6331D7CC140A175808057D973868004EE8F7AB99878`.
- `target/infy-seventh-session-exit-r3-55442/offline-launch-01/launcher-start.json` has SHA-256 `00A83814F7062C5D7F850D3061BB13B34647236930CB075887E24E9618E9593C`.
- `target/infy-seventh-session-exit-r3-55442/offline-launch-01/launcher-exit.json` has SHA-256 `C6EEFC34B59A559A7837D78939CA26A13EF3E6B8067BC08316098432AC662341`.
- `target/infy-seventh-session-exit-r3-offline-verification.json` has SHA-256 `9F60FEC27B7F040B352E377127241CA58EF37FBA342AD6D490D3E757A9710F21`.

Both seal-only receipts and stopped-cluster preflight passed. All
3,943 indexed evidence files matched, including 59 files from the
R2 packet. Protected 5432 matched and 55442 stayed stopped at the
saved control-file hash. Offline work used zero database starts,
password reads, JDBC connections, SQL writes, retries, Kite calls,
or ticket polls. Live trading stayed disabled. R3 owner handoff
and durable exit verification remain pending.

#### Seventh-session synthetic INFY exit R3 owner handoff verified (14 December 2026)

One seal-only owner handoff completed. Both saved launcher receipts
matched the R3 manifest and bound the same launcher and session to
the recorder exit. The launcher reported `OWNER_HANDOFF_VERIFIED`
with exit code 0. The sealed R3 run path and readiness deadline
checks matched.

- `target/infy-seventh-session-exit-r3-55442/owner-handoff-01/launcher-start.json` has SHA-256 `AFEC4E8DA545B0B4844BC57EEE340F907D60A0DC4434DE548C63C56E80DC306C`.
- `target/infy-seventh-session-exit-r3-55442/owner-handoff-01/launcher-exit.json` has SHA-256 `3839A6221461D80352181F5691C8A57CEE2ADF345FC388AC99DBD16E4D26E4AE`.
- `target/infy-seventh-session-exit-r3-owner-handoff-verification.json` has SHA-256 `0859E2577DB4E47FF89505E8557EF2A3843A66A96942B83A3EDBB034AC4A1B7F`.

Both earlier failed attempts, the R3 offline receipts, 189 sealed
artifacts, and 3,943 indexed evidence files matched. Protected 5432
matched and 55442 stayed stopped at the saved control-file hash.
The handoff used zero database starts, JDBC connections, SQL writes,
retries, Kite calls, or ticket polls. Live trading stayed disabled.
Durable exit verification remains pending.

#### Seventh-session synthetic INFY exit R3 verified on 55442 (14 December 2026)

One owner run verified the corrected R3 Java run path and the
reducing-only synthetic EOD exit. A fresh read-only JDBC connection
verified risk revision 22 and a flat ledger with zero reservations,
14 fills, and 28 journal entries. All six dated EOD proof hashes and
ledger revisions matched the pre-exit readback.

- `target/infy-seventh-session-exit-r3-55442/launch-01/launcher-start.json` has SHA-256 `2FB5ABD3907B24E685AE1C003A5E5FC3869FEA2DD7DC18DD56DB4EA6AF948A6A`.
- `target/infy-seventh-session-exit-r3-55442/launch-01/launcher-exit.json` has SHA-256 `2D09C1EDB9F53B025B5A77DDBEB432BE00EBEFFE15500F45EA6DCDD9410E7787`.
- `target/infy-seventh-session-exit-r3-run-verification.json` has SHA-256 `0E01C6D5A771B20F41CCEE3C3EF61142724CF4C910067337B5E17295748D9D50`.

Both execution receipts matched the R3 manifest, owner handoff, and
recorder chain, and the launcher exited with code 0. The cycle
recorded one startup and one verified clean shutdown. All three
JDBC connections closed, and the passive check confirmed 55442 was
stopped. Protected 5432, both previous failed attempts, 189 sealed R3
artifacts, and 3,943 indexed evidence files matched. The cycle
recorded zero retries, Kite calls, or ticket polls. Live trading
stayed disabled. The seventh-session EOD close remains pending.

#### Seventh-session synthetic INFY EOD close packet sealed offline for 55442 (14 December 2026)

The saved R3 exit receipts still verify risk revision 22, a flat
ledger with 14 fills and 28 journal entries, and all six dated EOD
proofs. The reported repeat command stopped at launch claim. The
successful R3 exit receipts remained byte-for-byte intact.

The offline EOD close advanced risk to revision 23 and wrote one
seventh-session proof in the rehearsal. The 14 fills and 28 journal
entries matched the pre-close ledger, which stayed flat. All six old
proof hashes and revisions matched. Java preflight verified the
fresh EOD run path and rejected missing or incorrect paths.

- `target/infy-seventh-session-eod-55442/manifest.json` seals 184 artifacts with SHA-256 `CC872DAE6C3544A8880C5F5476BA6B189210ECAE5120B7DB20B030E804FFDE56`.
- `target/infy-seventh-session-eod-55442/offline-launch-01/launcher-start.json` has SHA-256 `A8C4535B7BB5E3B59421F204DE39AEBD98A7D583BF8C473F0D5FC31FF6D47AE8`.
- `target/infy-seventh-session-eod-55442/offline-launch-01/launcher-exit.json` has SHA-256 `07D72D9370545B5C427DD31CE4886CEE75FE34367CC81C062E366E8058C15F93`.
- `target/infy-seventh-session-eod-offline-verification.json` has SHA-256 `54AB83D4668B662E36BFA1CA0928CA8C1CB50F917FED7A03AC1BB0C28078E5D4`.

Both seal-only receipts and stopped-cluster preflight passed. All
4,012 indexed evidence files matched, including 64 files in the
completed R3 exit packet. Protected 5432 matched and 55442 stayed
stopped at the saved control-file hash. Offline work used zero
database starts, password reads, JDBC connections, SQL writes,
retries, Kite calls, or ticket polls. Live trading stayed disabled.
Owner handoff and durable EOD verification remain pending.

#### Seventh-session synthetic INFY EOD close owner handoff verified (14 December 2026)

One owner-console run verified the EOD packet seal. Both saved
handoff receipts match the sealed manifest and bind the same
launcher and recorder processes. The launcher returned code 0.

- `target/infy-seventh-session-eod-55442/owner-handoff-01/launcher-start.json` has SHA-256 `C2CCEE97392DE68196E4F987C8D44B6C8247BCE90E65831AE317DEF86C492DDB`.
- `target/infy-seventh-session-eod-55442/owner-handoff-01/launcher-exit.json` has SHA-256 `6A12B9520D7DBAA3A59BC345F088A7A2473E99EC108BF0EC3A2DF48CC875AE6F`.
- `target/infy-seventh-session-eod-owner-handoff-verification.json` has SHA-256 `8584E90851086DDD1A37F87A0F7ABA1215FE3D9B0E5EECD32CF58CB0217F7F65`.

The 184 sealed artifacts, 4,012 indexed evidence files, and both
offline seal receipts matched. Protected 5432 matched and 55442
stayed stopped at the saved control-file hash. Execution receipt
paths remain unused. This run recorded zero database starts,
password reads, retries, Kite calls, or ticket polls. Live trading
stayed disabled. The durable EOD close remains pending.

#### Seventh-session synthetic INFY EOD close stopped before startup (14 December 2026)

The owner run passed readiness and reached the masked password
prompt. The prompt timed out with `LOCAL_PASSWORD_TIMEOUT`.
The launcher returned exit code 2. Both saved execution receipts
match the sealed manifest and the recorder’s failed cycle.

- `target/infy-seventh-session-eod-55442/launch-01/launcher-start.json` has SHA-256 `706ED168F5D978DCB59257EC94334B9B84A640F1820034D5242A379BB8E381DA`.
- `target/infy-seventh-session-eod-55442/launch-01/launcher-exit.json` has SHA-256 `0AA43C31D2150FE82B8DC539E2552749D44ADF3CF7CA7C8B269AD41BEDA76DA3`.
- `target/infy-seventh-session-eod-failure-verification.json` has SHA-256 `9AFE3115F9508BD8FCCAA3AF6905567A5D2BEF95076CA05D0B9716601C2F299F`.

The cycle recorded zero database starts, JDBC connections, SQL
writes, retries, Kite calls, or ticket polls. Live trading stayed
disabled. The passive check confirmed that 55442 stayed stopped
with the same control-file hash. Protected 5432, the 184 sealed
artifacts, and 4,012 indexed evidence files matched.

The last verified durable state remains risk revision 22, with six
EOD proofs, 14 fills, and a flat ledger. Revision 23 and the
seventh proof remain pending. The execution claim is consumed.

#### Seventh-session synthetic INFY EOD close R2 packet sealed offline for 55442 (14 December 2026)

The original EOD attempt timed out at the masked password prompt
with zero database starts. Its launch, recorder, readiness, and
workflow receipts still match the recorded failure. Protected 5432
matched and 55442 stayed stopped at the saved control-file hash.

The R2 offline rehearsal advanced risk from revision 22 to 23 and
added the seventh EOD proof. All six earlier proof hashes and
ledger revisions matched. The 14 fills and 28 journal entries
stayed unchanged, and the ledger stayed flat with zero reservations.
Java preflight accepted the fresh R2 run path and rejected missing,
relative, and original run paths.

- `target/infy-seventh-session-eod-r2-55442/manifest.json` seals 184 artifacts with SHA-256 `42F99EF60563083DCDF472162B451AE9DB691EE2F476DA5AE64A7865B2F74B69`.
- `target/infy-seventh-session-eod-r2-55442/offline-launch-01/launcher-start.json` has SHA-256 `FA03D2398AE15504E4E559E78CACAE79B7B623490504F7840E7EC9F75175BCEE`.
- `target/infy-seventh-session-eod-r2-55442/offline-launch-01/launcher-exit.json` has SHA-256 `F02EB9B5AF72FFEF8451A7B38CECA59E0CDCD7A6507B91FDF039ABA1B15F83CE`.
- `target/infy-seventh-session-eod-r2-offline-verification.json` has SHA-256 `8AADF8B6CCC23F4BF3B0789D58EB61F1965C20AEC4658BDDA4AD1E98380AA04D`.

Both R2 seal-only receipts verified. All 4,072 indexed evidence
files matched, including 55 original EOD packet files. R2 has fresh
owner-handoff and execution receipt paths. Offline work used zero
database starts, password reads, JDBC connections, writes, retries,
Kite calls, or ticket polls. Live trading stayed disabled. Owner
handoff and durable EOD verification remain pending.

#### Seventh-session synthetic INFY EOD close R2 owner handoff verified (14 December 2026)

One owner-console run verified the R2 seal. Both saved handoff
receipts match the R2 manifest and bind the same launcher and
recorder processes. The launcher returned exit code 0.

- `target/infy-seventh-session-eod-r2-55442/owner-handoff-01/launcher-start.json` has SHA-256 `72A57117EF93A19DB4575F6E1F3436D41E9E3AD31BF34708CB4B787DF9EB8C06`.
- `target/infy-seventh-session-eod-r2-55442/owner-handoff-01/launcher-exit.json` has SHA-256 `506F89FE467946BF8023530910D8AEB6554EBB55CB35FEF31624599A4943D7FD`.
- `target/infy-seventh-session-eod-r2-owner-handoff-verification.json` has SHA-256 `CDC82034505907D079CA4B0D0CC029D4C249E704D79B98887C23D77E94B9F1B8`.

The 184 sealed artifacts, 4,072 indexed evidence files, both
offline seal receipts, and the original timeout receipts matched.
Protected 5432 matched and 55442 stayed stopped at the saved
control-file hash. The execution receipt paths remain unused.
This handoff used zero database starts, password reads, retries,
Kite calls, or ticket polls. Live trading stayed disabled.
Durable EOD verification remains pending.

#### Seventh-session synthetic INFY EOD close R2 stopped after readback rejection (14 December 2026)

Both saved R2 execution receipts matched the console transcript.
The close transaction returned after PostgreSQL commit and its
projection matched the sealed expectation of revision 23, seven
EOD proofs, 14 unchanged fills, 28 unchanged journal entries, and
a flat ledger. The separate read-only verification failed with
`N40_READONLY_STORAGE_REJECTED`. The sealed R2 classpath selected
a reader whose account guard was bound to the sixth-session
fixture. The launcher returned exit code 2. The durable ledger
and proof checks remain unverified.

- `target/infy-seventh-session-eod-r2-55442/launch-01/launcher-start.json` has SHA-256 `CBE1D6B1FAC56FD51B20BB5765E0C9BA0D9AFA363D795F2B460FF52EC5C95AB1`.
- `target/infy-seventh-session-eod-r2-55442/launch-01/launcher-exit.json` has SHA-256 `8F083A68C9FDC56D8A4987D7485E61EEDDC3CE2C025CD34FC355F3D0E7ACC154`.
- `target/infy-seventh-session-eod-r2-failure-verification.json` has SHA-256 `FE3AB10A9A70A4B001D349AC79BF469906B02DB5E50F847C794819DC5D93C691`.

The cycle recorded one startup and one verified clean shutdown.
All three JDBC connections closed. The passive check confirmed
that 55442 stopped and protected 5432 matched. All 184 sealed
artifacts and 4,072 indexed evidence files matched, including the
original timeout evidence. The cycle recorded zero retries, Kite
calls, or ticket polls. Live trading stayed disabled. The R2
execution claim is consumed.

#### Seventh-session synthetic INFY EOD readback packet sealed offline for 55442 (14 December 2026)

The readback binds the seventh-session account to its read-only
repository. The full reader ran against mock JDBC rows on the
sealed classpath. The old sixth-session binding rejected the
seventh-session account, and the corrected binding verified risk
revision 23, seven dated EOD proofs, 14 unchanged fills, 28
unchanged journal entries, and a flat ledger. The first six proof
hashes and ledger revisions matched.

- `target/infy-seventh-session-eod-readback-55442/manifest.json` seals 183 artifacts with SHA-256 `175472EC5264C9D7CD297911B37BA7BD6CC391A79C5C728A2480965DB65D95D2`.
- `target/infy-seventh-session-eod-readback-55442/offline-launch-01/launcher-start.json` has SHA-256 `49B4656BDD637CEA62ED074D5BC13BAFC2A7323AD8487D10B841AEF49EA207E5`.
- `target/infy-seventh-session-eod-readback-55442/offline-launch-01/launcher-exit.json` has SHA-256 `C6E7C339E6B7D959DE5E8A5FA52F2E9E07B1EC34B237F3EF6B1D807531658AA0`.
- `target/infy-seventh-session-eod-readback-offline-verification.json` has SHA-256 `EACFC72BD14B87CD7ACF2FD435E53E135E27639BCEC2047549EFE218023CE614`.

Both seal-only receipts matched. The R2 failure receipts,
including the clean shutdown, still match. The cumulative index
preserves all 4,136 evidence files, including all 59 R2 packet
files. Read-only startup and Java run-path checks passed. 55442
stayed stopped at the R2 control-file hash and protected 5432
matched. Offline work used zero database starts, password reads,
real JDBC connections, writes, retries, Kite calls, or ticket
polls. Live trading stayed disabled. Owner handoff and durable
readback remain pending.

#### Seventh-session synthetic INFY EOD readback owner handoff verified (14 December 2026)

One owner-console run verified the read-only packet seal. Both
saved handoff receipts match the manifest and bind the same
launcher and recorder processes. The launcher returned exit code 0.

- `target/infy-seventh-session-eod-readback-55442/owner-handoff-01/launcher-start.json` has SHA-256 `DAACBDCA7EEC1E88971CDCFA8C4789A75B5D3CDE34213DBFE883B34297A8EF5F`.
- `target/infy-seventh-session-eod-readback-55442/owner-handoff-01/launcher-exit.json` has SHA-256 `BE39EE0A59CD8662074F937E4246F01044FCD9A35EB3313FA51DFA8B02DCE337`.
- `target/infy-seventh-session-eod-readback-owner-handoff-verification.json` has SHA-256 `EE7A0A67FACD2C9BCD713EB6E3400923F4A4441610A9A9B132CCC751F0532F4A`.

The 183 sealed artifacts, all 4,136 indexed evidence files, and
both offline seal receipts matched. The corrected account binding,
full offline reader regression, and prior R2 failure receipts
matched. Protected 5432 matched and 55442 stayed stopped at the
saved control-file hash. Execution paths remain unused. The handoff
used zero database starts, password reads, retries, Kite calls, or
ticket polls. Live trading stayed disabled. Durable readback
verification remains pending.

#### Seventh-session synthetic INFY EOD readback verified on 55442 (14 December 2026)

Both Execute receipts matched the sealed readback manifest and
recorder chain. A new read-only PostgreSQL transaction used the
corrected seventh-session reader to verify risk revision 23, seven
dated EOD proofs, 14 unchanged fills, and 28 unchanged journal
entries. The first six proof hashes and ledger revisions matched.
The ledger was flat with zero reservations.

- `target/infy-seventh-session-eod-readback-55442/launch-01/launcher-start.json` has SHA-256 `D6ACF6083FFBE41B93AA6F6503301AB3DB027A1FC182F6FBB38479072D03CC3B`.
- `target/infy-seventh-session-eod-readback-55442/launch-01/launcher-exit.json` has SHA-256 `4B094CC5943FB4C4B61BD199CD9A3E0177AFE98E8A2B29DAD6A560639C6A13E6`.
- `target/infy-seventh-session-eod-readback-run-verification.json` has SHA-256 `98A5DDAC632CF7B64542A925AB84F9064345FA7A6FD60CBC8ECDD19319F3653D`.

The cycle recorded one startup, one JDBC connection that closed,
and a verified clean shutdown. The passive check confirmed 55442
was stopped and protected 5432 matched. The 183 sealed artifacts
and 4,136 indexed evidence files matched, including the R2 failure
receipts. The duplicate owner-handoff claim left the original
handoff receipts intact. The readback recorded zero SQL writes,
retries, Kite calls, or ticket polls. Live trading stayed disabled.

#### Seventh-session synthetic INFY exit and EOD replay packet sealed offline for 55442 (14 December 2026)

The supplied console transcript matched both saved launcher
receipts and the recorder receipt from the verified seventh-session
EOD readback.

The offline replay resolved the existing reducing-only exit
admission, exit fill, and EOD proof. It added zero fills, journal
entries, or proofs and rejected a conflicting fill with the same
key. Risk revision 23, the flat ledger, 14 fills, 28 journal
entries, seven dated EOD proofs, and prior receipt identities all
matched the verified readback.

- `target/infy-seventh-exit-eod-replay-55442/manifest.json` seals 180 artifacts with SHA-256 `B2BB01DE044B9BB3DBD588D6319748FAC4FA9D645A2E91370C1A3B695D9193B3`.
- `target/infy-seventh-exit-eod-replay-55442/offline-launch-01/launcher-start.json` has SHA-256 `FB67A08BF6A07C8AACF3FE53DF29043CF3162A4A294FC52BE732CFAB80EA490B`.
- `target/infy-seventh-exit-eod-replay-55442/offline-launch-01/launcher-exit.json` has SHA-256 `990DD161E0A0967817986906701CE4E4F341776C685ABDC834B9B969C4E905F8`.
- `target/infy-seventh-exit-eod-replay-offline-verification.json` has SHA-256 `10C58692A9BE09809F1F805A4C4F9473712EC8173D01A4C76CD5B82FD459FF98`.

Both seal-only receipts matched. The cumulative index preserves
all 4,199 evidence files, including the 58 verified readback
packet files. 55442 stayed stopped at the same control-file hash
and protected 5432 matched. This offline work used zero database
starts, password reads, JDBC connections, writes, retries, Kite
calls, or ticket polls. Live trading stayed disabled. Owner
handoff and the read-only restart remain pending.

#### Seventh-session synthetic INFY exit and EOD replay owner handoff verified (14 December 2026)

One owner-console run verified the read-only replay packet seal.
Both saved handoff receipts match the supplied console lines and the manifest. They bind the same
launcher and recorder processes. The launcher returned exit code 0.

- `target/infy-seventh-exit-eod-replay-55442/owner-handoff-01/launcher-start.json` has SHA-256 `F93B050A667A5923542BDCFB82BB4012D7C77000BF061C0D1D2AB3B75311B1BA`.
- `target/infy-seventh-exit-eod-replay-55442/owner-handoff-01/launcher-exit.json` has SHA-256 `F5401178BC21F55D436CCA35F4550A0F67FD046A7CB21AB01050805F64C61CEC`.
- `target/infy-seventh-exit-eod-replay-owner-handoff-verification.json` has SHA-256 `DB1BF6ABA2007E9126C98A614619FE9296E102EB3F67A3090B6B4024AA029922`.

The 180 sealed artifacts, all 4,199 indexed evidence files, both
offline seal receipts, and the original readback receipts matched.
The offline replay witness still shows zero duplicate fills,
journal entries, or proofs. Protected 5432 matched and 55442
stayed stopped at the saved control-file hash. The execution paths
remain unused. The handoff used zero database starts, password
reads, retries, Kite calls, or ticket polls. Live trading stayed
disabled. The read-only restart remains pending.

#### Seventh-session synthetic INFY exit and EOD replay verified on 55442 (14 December 2026)

Both Execute receipts matched the replay manifest and recorder
chain. A fresh read-only PostgreSQL transaction matched the
verified seventh-session ledger at risk revision 23 with 14
fills, 28 journal entries, seven dated EOD proofs, and zero
open units or reservations. The saved offline replay witness
showed zero duplicate fills, journal entries, or proofs.

- `target/infy-seventh-exit-eod-replay-55442/launch-01/launcher-start.json` has SHA-256 `911CED8A05F3A28ADE81CE384779C2F1DF2B4CBE0EDFF414DD06F679E9183C1B`.
- `target/infy-seventh-exit-eod-replay-55442/launch-01/launcher-exit.json` has SHA-256 `7A58BAA775BFA5051D2EED7EDA5B53E0AC32A31D4C6B8A49FDC0727670EBB854`.
- `target/infy-seventh-exit-eod-replay-run-verification.json` has SHA-256 `978B2C9C4BA4003AB463285BA35E73C8C19999F8DF1A32D5B6DE84D1C95E6819`.

The cycle recorded one startup, one JDBC connection that closed,
and a verified clean shutdown. The passive check confirmed 55442
was stopped and protected 5432 matched. All 180 sealed artifacts and
4,199 indexed evidence files matched, including the previous
readback receipts. The run recorded zero SQL writes, retries, Kite
calls, or ticket polls. Live trading stayed disabled.

#### Seventh-session synthetic INFY post-replay readback packet sealed offline for 55442 (14 December 2026)

The new read-only packet binds the saved exit/EOD replay receipts
and clean shutdown. Offline verification matched the retained
risk revision 23, seven dated EOD proofs, 14 unchanged fills,
28 unchanged journal entries, and a flat ledger. The archived
replay added zero fills, journal entries, or proofs.

- `target/infy-seventh-exit-eod-replay-readback-55442/manifest.json` seals 168 artifacts with SHA-256 `722B0C5BC060E979F20A7862C46094EF9EF26C1B07B49F6519330778D306AF54`.
- `target/infy-seventh-exit-eod-replay-readback-55442/offline-launch-01/launcher-start.json` has SHA-256 `9C3EA2D0BB649ABDF5A569CC8EEE250A98BE52B63294DB8696135510B95D1D42`.
- `target/infy-seventh-exit-eod-replay-readback-55442/offline-launch-01/launcher-exit.json` has SHA-256 `BE367D559B1399F8E4B4F37526B298F043EF88403734B424C15EFC982FC077CD`.
- `target/infy-seventh-exit-eod-replay-readback-offline-verification.json` has SHA-256 `FE397D32B62BA3558187B75FEBBE55F2CC8EF05195F2A4F3C9976676C22B9C28`.

Both seal-only receipts matched. The cumulative index preserves
all 4,259 evidence files, including the 55 prior replay packet
files. Read-only startup and Java run-path validation passed.
55442 stayed stopped at the replay control-file hash and protected
5432 matched. Offline work used zero database starts, password
reads, JDBC connections, writes, retries, Kite calls, or ticket
polls. Live trading stayed disabled. Owner handoff and durable
post-replay verification remain pending.

#### Seventh-session synthetic INFY post-replay readback owner handoff verified (14 December 2026)

One owner-console run verified the post-replay readback packet
seal. Both saved handoff receipts match the console lines and the manifest.
They bind the launcher and recorder processes. The launcher
exited with code 0.

- `target/infy-seventh-exit-eod-replay-readback-55442/owner-handoff-01/launcher-start.json` has SHA-256 `ED4EBDD8EC6D83498067E2741E7CC1081DF4B43466E6D94E9EB729876C0E950C`.
- `target/infy-seventh-exit-eod-replay-readback-55442/owner-handoff-01/launcher-exit.json` has SHA-256 `CAF475DCF2B70921D3387E2A58BFFD19B8185A1E71FAE4B98F1B3A402A523DCB`.
- `target/infy-seventh-exit-eod-replay-readback-owner-handoff-verification.json` has SHA-256 `D6C76BB0D022AE1EE212CF8B76A755C3D3557C882257EAFD4A1BA89FCB98E224`.

The 168 sealed artifacts, all 4,259 indexed evidence files, both
offline seal receipts, and the prior completed replay receipts
matched. The retained replay witness shows zero changes to fills,
journal entries, and EOD proofs. Protected 5432 matched and 55442
stayed stopped at the saved control-file hash. Execution paths
remain unused. The handoff used zero database starts, password
reads, retries, Kite calls, or ticket polls. Live trading stayed
disabled. The post-replay read-only restart remains pending.

#### Seventh-session synthetic INFY post-replay readback verified on 55442 (14 December 2026)

Both saved Execute receipts matched the manifest and recorder
chain. The fresh read-only PostgreSQL transaction verified risk
revision 23, 14 unchanged fills, 28 unchanged journal entries,
and seven unchanged dated EOD proofs. The ledger was flat with
zero reservations. The saved replay witness had zero new fills,
journal entries, and proofs.

- `target/infy-seventh-exit-eod-replay-readback-55442/launch-01/launcher-start.json` has SHA-256 `D1C346A720FB27F2B856CC08E2C7277B14A9034DB1675E052C3C82D323DA5D73`.
- `target/infy-seventh-exit-eod-replay-readback-55442/launch-01/launcher-exit.json` has SHA-256 `FEE36428EF47CC06CAB90C991ED849D7C5F281E57B5438EC700F9298CA923CBC`.
- `target/infy-seventh-exit-eod-replay-readback-run-verification.json` has SHA-256 `B8BE5FA7F29C32BD38C04E3AD0B29E0201F9CFE8A17735EEDBA400FC82F879E0`.

The cycle recorded one startup, one JDBC connection that closed,
and a verified clean stop. The passive check confirmed 55442 was
stopped and protected 5432 matched. All 168 sealed artifacts and
4,259 indexed evidence files matched, including the prior
replay receipts. The run recorded zero SQL writes, retries, Kite
calls, or ticket polls. Live trading stayed disabled.

#### Eight-session INFY rollover sealed offline for 55442 (14 December 2026)

The pasted seventh-session post-replay transcript matched both launcher
receipts and the recorder exit. The new synthetic fixture reproduced
the seven closes and advanced risk from revision 21 to 22 at the
8 December rollover. The INFY entry candidate returned
`RECOVERY_REQUIRED`. The gate rolled back with neither candidate
receipt retained. Emergency stop and risk halt stayed on.

The offline ledger was flat with 14 fills, 28 journal entries, zero
open units, and zero reservations. Seven date-filtered EOD proofs for
27 and 30 November and 1–4 and 7 December matched ledger revisions 4, 8,
12, 16, 20, 24, and 28. There was no eighth-session close proof.

The packet binds all 13 migrations. A future approved rollover uses
`paper_infy_eight_session_20261214` with its own account and restricted
role. The independent Java reader and PowerShell guards passed offline.
Both seal-only receipts matched the launcher and recorder. The owner
handoff and durable rollover verification remain pending.

- `target/infy-eight-session-rollover-55442/manifest.json` seals 244 artifacts with SHA-256 `173D3134332C0A94E85019427262DBBA5ECEE503A63626222D86324C30B7D498`.
- `target/infy-eight-session-rollover-55442/offline-launch-01/launcher-start.json` has SHA-256 `B894CE29E8632EF2A9A3577B8E077E9FCE00ACA109B2E1A3062EB739942728A9`.
- `target/infy-eight-session-rollover-55442/offline-launch-01/launcher-exit.json` has SHA-256 `EA636517A0F0DA77E00DF61B064D360B2D759C8EF34B2DED0DC5461FD2B8E5F9`.
- `target/infy-eight-session-rollover-offline-verification.json` has SHA-256 `35AA639CFD11B8C963D64629C68BD65CB8F612D7FE2C25AA94D2F5C73A33E4FE`.

All 4,307 indexed evidence files matched. Protected 5432 matched its
saved process and listeners. The 55442 cluster stayed stopped with its
control-file hash preserved. The verification used zero database starts,
password reads, JDBC connections, SQL writes, retries, Kite calls, or
ticket polls. Live trading stayed disabled.

#### Eight-session INFY rollover owner handoff verified (14 December 2026)

One owner-console run verified the rollover seal. The two saved handoff
receipts bind the manifest, launcher and recorder identities, and the
owner console session. The launcher recorded `OWNER_HANDOFF_VERIFIED`
and exited with code 0.

- `target/infy-eight-session-rollover-55442/owner-handoff-01/launcher-start.json` has SHA-256 `FA572F57A4C013CB16FA3C879CDA8B7F6E06D287E17E13F4274D09E48EE74ED7`.
- `target/infy-eight-session-rollover-55442/owner-handoff-01/launcher-exit.json` has SHA-256 `180977284D2EF29C16186A70B90B54C9A731D46384A380F2083730E0EDA14817`.
- `target/infy-eight-session-rollover-owner-handoff-verification.json` has SHA-256 `805D4F53F9BCA1AB5CAF977C4ED445A6B3ED0D20A8BF0C88CB5E69BA71FB9FA1`.

Both offline seal receipts, all 244 sealed artifacts, and 4,307 indexed
evidence files matched. Protected 5432 matched its saved process and
listeners. The 55442 cluster stayed stopped with the same control-file
hash. There were zero password reads, database starts, JDBC connections,
SQL writes, retries, Kite calls, or ticket polls. Live trading stayed
disabled. Durable rollover verification remains pending.

#### Eight-session INFY rollover verified on 55442 (14 December 2026)

The one approved synthetic rollover completed in the fresh
`paper_infy_eight_session_20261214` database. The committed portfolio
matched the offline rehearsal at risk revision 22. The 8 December entry
was denied with `RECOVERY_REQUIRED`. The gate rolled back with no
candidate receipts left behind, and emergency stop and risk halt stayed on.

A fresh read-only transaction verified seven dated EOD proofs,
14 fills, 28 journal entries, zero open units, and zero reservations.
There was no eighth-session close proof. The seven proof ledger
revisions were 4, 8, 12, 16, 20, 24, and 28.

- `target/infy-eight-session-rollover-55442/launch-01/launcher-start.json` has SHA-256 `94C0BE7B46F518098155F02D965264DE3485500EC0DFC01E77BF9DBB528C8BC3`.
- `target/infy-eight-session-rollover-55442/launch-01/launcher-exit.json` has SHA-256 `C52A2ED05B2080F61E9AE1ED49EB6479F29B90A23A4E33C6D44A64333F9B7179`.
- `target/infy-eight-session-rollover-run-verification.json` has SHA-256 `834B6CBD83450C31BDC72095AE8D14B901966E3339BA07F71479F06C59E27100`.

Both saved launcher receipts matched the manifest and recorder chain.
The cycle recorded one startup, one workflow and one verified clean
shutdown. Both earlier receipt pairs and all 4,307 indexed evidence
files matched. The passive check confirmed 55442 was stopped and
protected 5432 matched its saved process and listeners. The run
recorded zero retries, Kite calls, or ticket polls. Live trading stayed
disabled.

#### Eight-session INFY rollover readback sealed offline for 55442 (14 December 2026)

The packet binds the verified rollover in
`paper_infy_eight_session_20261214` to its saved launcher and recorder
receipts. The offline preflight verified the archived revision 22 state,
the `RECOVERY_REQUIRED` denial and rollback, seven dated EOD proofs,
14 fills, 28 journal entries, and a flat ledger with zero reservations.
The eighth session has no close proof.

The readback requires a fresh postmaster, a read-only server default,
one read-only JDBC transaction, and zero SQL writes. It checks the dated
proofs and ledger against the committed rollover. Independent Java and
PowerShell tests passed offline, including rejection of changed
receipts and invalid startup settings.

- `target/infy-eight-session-rollover-readback-55442/manifest.json` seals 220 artifacts with SHA-256 `924D8E046C4FE7BFD5DEBA9FFA77ABD60FFAD7870C43AA3D291BDF77A49697CB`.
- `target/infy-eight-session-rollover-readback-55442/offline-launch-01/launcher-start.json` has SHA-256 `421F189A009CD14D4E0807C473C43F1EDEBF502AB449F095D4715EB2CF8B1768`.
- `target/infy-eight-session-rollover-readback-55442/offline-launch-01/launcher-exit.json` has SHA-256 `2F40D7E24BEF338E0C431428B94F3943D58EC8114EF9D457B5CA6BA612D233EC`.
- `target/infy-eight-session-rollover-readback-offline-verification.json` has SHA-256 `0E5BE9D7DF863B24A1F7DECBE18208102EE786F02D540C01658911526EA9F734`.

Both seal-only receipts verified. Protected 5432 matched, all 4,380
indexed evidence files matched, and 55442 stayed stopped at its saved
control-file hash. The offline checks used zero database starts,
password reads, JDBC connections, SQL writes, retries, Kite calls, or
ticket polls. Live trading stayed disabled. Owner handoff and fresh
durable readback verification remain pending.

#### Eight-session INFY rollover readback handoff remains unverified (14 December 2026)

The owner reported one `VerifyOwnerHandoff` invocation. The expected
handoff directory contained neither launcher receipt. The saved offline
seal pair still matched. The execution, recorder, and runtime directories
were empty. Both the owner handoff and the fresh durable readback remain
unverified.

The passive check found 55442 stopped with the same control-file hash.
Protected 5432 matched its saved process and listeners. Existing evidence
was preserved. The next evidence is the original console's launcher BEGIN
and RECEIPT lines or its fixed error.

- `target/infy-eight-session-rollover-readback-owner-handoff-observation.json` has SHA-256 `1C79F8D660574FCA1E986B7CDBF3F301FE04530CEA69E740BFD4B62D69235680`.

#### Eight-session INFY rollover readback handoff history had no match (14 December 2026)

The owner returned to the PowerShell prompt. Both the in-session and
saved history checks returned `NO_MATCH` for the sealed readback handoff.
Both offline seal receipts matched, and the handoff, launch, recorder,
and runtime directories were empty. The cause of the missing receipts
remains undetermined. The handoff and fresh durable readback remain
unverified.

The passive check confirmed 55442 was stopped at the same control-file
hash, and protected 5432 matched its saved process and listeners.
The next safe step is to seal a separate R2 read-only packet offline
with fresh receipt paths and an entry marker. Preserve the original
packet and stop before startup.

- `target/infy-eight-session-rollover-readback-owner-handoff-history-observation.json` has SHA-256 `8334F6236B9346845D6E541B62E3CE0DF6EB1E6A64F52234BCA17A6EDFDD9BC7`.

#### Eight-session INFY rollover readback R2 sealed offline for 55442 (14 December 2026)

R2 binds the verified eight-session rollover and preserves the original
unverified readback packet. The original handoff had no saved receipts.
Both of the owner's history checks returned `NO_MATCH`.

Offline verification matched risk revision 22, the `RECOVERY_REQUIRED`
gate and rollback, seven dated EOD proofs, 14 fills, 28 journal entries,
and a flat ledger with zero reservations. The eighth session has no
close proof. The sealed startup settings require a read-only server
default, and the readback verifies the setting inside its transaction.

The R2 launcher emits `INFY_EIGHT_SESSION_ROLLOVER_READBACK_R2_ENTRY_BEGIN`
before claiming a receipt path. The offline seal, owner handoff,
execution, recorder, and runtime paths are distinct from the original.
The offline tests verified the new run directory binding and rejected the
original run directory.

- `target/infy-eight-session-rollover-readback-55442-r2/manifest.json` seals 225 artifacts with SHA-256 `67D59BC221EDE9B4E13A64AEF4EDC1FD4D88E4CB9C7A9D9C70C3E4AA337281D9`.
- `target/infy-eight-session-rollover-readback-55442-r2/offline-launch-01/launcher-start.json` has SHA-256 `4894301F786856C641203B2BA382F19FABDC76847FF8FCB2A7DA5BE9FB66A30E`.
- `target/infy-eight-session-rollover-readback-55442-r2/offline-launch-01/launcher-exit.json` has SHA-256 `807CF7CD3ED21A095B50833305889658760B3E36ADD45AE2AAC2F425974CD60E`.
- `target/infy-eight-session-rollover-readback-r2-offline-verification.json` has SHA-256 `E464B6C7138BB9EC87B56712783AD49015B50E5760E8DBD5C92CFEE587B41730`.

Both R2 seal-only receipts verified. Protected 5432 matched, all 4,417
indexed evidence files matched, and 55442 stayed stopped at its saved
control-file hash. The offline checks used zero database starts,
password reads, JDBC connections, SQL writes, retries, Kite calls, or
ticket polls. Live trading stayed disabled. The R2 handoff and fresh
durable readback remain pending.

#### Eight-session INFY rollover readback R2 owner handoff verified (14 December 2026)

One owner-console handoff verified the R2 readback seal. The two saved
receipts bind the manifest, launcher, recorder, and owner console
session. The launcher recorded `OWNER_HANDOFF_VERIFIED` and exited
with code 0.

- `target/infy-eight-session-rollover-readback-55442-r2/owner-handoff-01/launcher-start.json` has SHA-256 `3D220BCD6AA25E1CED6E884EA78A6A561A6B3826BF6BF0D062E3093595E838D8`.
- `target/infy-eight-session-rollover-readback-55442-r2/owner-handoff-01/launcher-exit.json` has SHA-256 `39C099578736B17AE7B314C4BB5E25A398CC98EB4142633038AC60CA3DCE202E`.
- `target/infy-eight-session-rollover-readback-r2-owner-handoff-verification.json` has SHA-256 `32E83A2B995B2B8710F88EBE1A47BDEE1EDEA4121789D25100AC7E3B8ADAB226`.

Both offline seal receipts, all 225 sealed artifacts, and 4,417
indexed evidence files matched. The original packet and history
observations were preserved. The protected 5432 process and listeners
matched, and 55442 stayed stopped with the same control-file hash. The
handoff used zero password reads, database starts, JDBC connections,
SQL writes, retries, Kite calls, or ticket polls. Live trading stayed
disabled. The fresh readback remains pending.

#### Eight-session INFY rollover readback R2 verified on 55442 (14 December 2026)

A fresh PostgreSQL restart verified the committed INFY ledger in one
read-only JDBC transaction. Risk revision 22, the `RECOVERY_REQUIRED`
gate and rollback, seven dated EOD proofs, 14 fills, and 28 journal
entries matched the saved rollover. The ledger was flat with zero open
units and reservations. The attempted eighth-session entry left no
receipts, and the eighth session had no close proof.

- `target/infy-eight-session-rollover-readback-55442-r2/launch-01/launcher-start.json` has SHA-256 `235EFE44D15B32CA4C21DD57EB1E50223DA9190D68B8354386CC327B44396DBD`.
- `target/infy-eight-session-rollover-readback-55442-r2/launch-01/launcher-exit.json` has SHA-256 `2EB2B502C1B1F6BF2ACC6696EC51519A8D6BD4C9ED9CD3D4DA76B072C734C09A`.
- `target/infy-eight-session-rollover-readback-r2-run-verification.json` has SHA-256 `66BA78608CFB5A16352A6CB471DD9C4F3B88D04A702CEBB9DBA7BAC72FB49447`.

Both saved launcher receipts matched the manifest and recorder chain.
The cycle recorded one startup, one workflow, and one verified clean
shutdown. The JDBC connection closed, and the run recorded zero SQL
writes, retries, Kite calls, or ticket polls. Live trading stayed
disabled. 55442 was stopped at the final check. The original readback
packet, protected 5432, and all 4,417 indexed evidence files matched.

#### Eighth-session INFY recovery packet sealed offline for 55442 (14 December 2026)

The pasted R2 rollover readback matched both saved launcher receipts and
the recorder exit. In the in-memory rehearsal, explicit recovery took the
retained synthetic INFY account from risk revision 22 to 23 and reserved
one paper BUY unit. The 14 fills and seven dated EOD proofs were unchanged.
The reservation added one journal entry, for 29 total. The position stayed
flat, and there was no eighth-session close proof.

The offline tests verified the recovery and reservation together,
including rollback after an injected pre-commit failure. They also
rejected a changed proof and a duplicate application without altering the
ledger. The new packet binds the archived R2 readback and has its own
entry marker and receipt paths.

- `target/infy-eighth-session-recovery-55442/manifest.json` seals 247 artifacts with SHA-256 `20110B264B882AC63AD58573B6485BBD9A2B2440348EA5F005A1F5B680A60591`.
- `target/infy-eighth-session-recovery-55442/offline-launch-01/launcher-start.json` has SHA-256 `7310A4566881B01CB8738CD8FB26A0DA121B027BB907C37B75D6F09ADD8A34A4`.
- `target/infy-eighth-session-recovery-55442/offline-launch-01/launcher-exit.json` has SHA-256 `EF0FE502C74206922AD44C138186C7FB358A3186B65661D8F61BE1B1C458A27E`.
- `target/infy-eighth-session-recovery-offline-verification.json` has SHA-256 `48C6C87F9FC554F4D1C2A8BC50DA2846DF520C3A74D53CBDF94F5776A07EE98F`.

The stopped-cluster preflight and both seal-only receipts passed.
Protected 5432 matched, all 4,469 indexed evidence files matched, and
55442 stayed stopped with the same control-file hash. The offline checks
used zero database starts, password reads, JDBC connections, SQL writes,
retries, Kite calls, or ticket polls. Live trading stayed disabled.
Owner handoff and durable recovery verification remain pending.

#### Eighth-session INFY recovery owner handoff verified (14 December 2026)

The owner-console handoff verified the sealed recovery packet once.
Both saved launcher receipts bind the manifest, launcher, recorder, and
console session. The launcher recorded `OWNER_HANDOFF_VERIFIED` and
exited with code 0.

- `target/infy-eighth-session-recovery-55442/owner-handoff-01/launcher-start.json` has SHA-256 `CA928B3AF94C64362CFCB97597B89F83014AA407FDCD7F37376C41B662E3D0DC`.
- `target/infy-eighth-session-recovery-55442/owner-handoff-01/launcher-exit.json` has SHA-256 `0D8C0A1ABAEB84030F6A8FD7A3027E1BA85D1B012560ECAC22B744EFDCDD6341`.
- `target/infy-eighth-session-recovery-owner-handoff-verification.json` has SHA-256 `D4A2253762C36EF7BB3DC90EFC0DC4CA8F3BA23E815DC94E0DBF5AD9E10CC5F5`.

Both offline seal receipts, 247 sealed artifacts, and all 4,469 indexed
evidence files matched. The verified R2 readback and its console evidence
were preserved. Protected 5432 matched, and 55442 stayed stopped with
the same control-file hash. The handoff used zero database starts,
password reads, JDBC connections, SQL writes, retries, Kite calls, or
ticket polls. Live trading stayed disabled. Durable recovery remains
unverified.

#### Eighth-session INFY recovery verified on 55442 (14 December 2026)

The single approved recovery advanced the retained synthetic INFY account
from risk revision 22 to 23 and reserved one paper BUY unit. A fresh
read-only transaction verified the reservation and preserved all 14 fills
and seven dated EOD proof hashes and ledger revisions. The ledger’s
position stayed flat. The reservation added one journal entry, for 29
total, and there was no eighth-session close proof.

- `target/infy-eighth-session-recovery-55442/launch-01/launcher-start.json` has SHA-256 `9538E175321FD3DC94AFD2A9D169CC7D9960F5E6675D9F2E304BFD12A87888F6`.
- `target/infy-eighth-session-recovery-55442/launch-01/launcher-exit.json` has SHA-256 `B285FA4ECD82858DCC0D657601F8E0F565BA85B9318BE30887BB47A10F622D88`.
- `target/infy-eighth-session-recovery-run-verification.json` has SHA-256 `251A0FA19BA3FBAA0F2D567DA28E124679DCA51B0738BE311E21290434A91BEB`.

Both saved execution receipts matched the manifest and recorder chain.
The cycle recorded one startup, one workflow, and a clean stop matching
the PostgreSQL log. All JDBC connections closed. Protected 5432 and
all 4,469 indexed evidence files matched, and the final passive check
found 55442 stopped. The run recorded zero retries, Kite calls, or
ticket polls. Live trading stayed disabled.

#### Eighth-session INFY recovery readback sealed offline for 55442 (14 December 2026)

The new read-only packet binds the saved recovery receipts to risk
revision 23 and one reserved synthetic INFY BUY unit. The offline
verification matched 14 fills, 29 journal entries, seven unchanged
dated EOD proofs, and zero open units. The eighth session had no
close proof.

The saved recovery report rounded an older postmaster timestamp. The
new packet records the exact value from the original R2 postmaster
receipt and preserves the existing report. The current recovery
postmaster timestamp and the rest of the saved audit matched.

The readback requires one fresh PostgreSQL process, a read-only
server default, and one read-only JDBC transaction. Java and
PowerShell offline tests checked the receipt digests, proof identities,
run-directory binding, and startup settings.

- `target/infy-eighth-session-recovery-readback-55442/manifest.json` seals 245 artifacts with SHA-256 `37F900C21940D494F8F8D57AF510FB8F62B0064B30A57885D2417DD6D7EFB596`.
- `target/infy-eighth-session-recovery-readback-55442/offline-launch-01/launcher-start.json` has SHA-256 `BBF8272044ABA28C0621DA2FCF05C0A0EF24088012B8788DB2AD6B4E20F52212`.
- `target/infy-eighth-session-recovery-readback-55442/offline-launch-01/launcher-exit.json` has SHA-256 `B2C487FED3193D2FE85BD0C330CE5B92E8B4EF61C8DA1DEFAF7A16CD6B1880B7`.
- `target/infy-eighth-session-recovery-readback-offline-verification.json` has SHA-256 `FDEBD8035F1E604D2166F3A805DDC07FBBB6FE1320DF39191F354965956B4018`.

Both seal-only receipts passed. Protected 5432 and all 4,541 indexed
evidence files matched. 55442 stayed stopped with the same control-file
hash. Offline verification used zero database starts, password reads,
JDBC connections, SQL writes, retries, Kite calls, or ticket polls.
Live trading stayed disabled. Owner handoff and fresh durable readback
verification remain pending.

#### Eighth-session INFY recovery readback rebound to the installed runtime (15 December 2026)

A runtime update removed the PowerShell path pinned by the original
readback packet. The installed PowerShell executable and all three
sealed dependencies matched their original SHA-256 hashes. A new packet
binds the installed path and has independent receipt paths. The
original packet, its seal receipts, and its execution paths were preserved.

The offline preflight verified read-only startup options and the saved
recovery state at revision 23 with one INFY reservation, 14 fills, and
seven unchanged EOD proofs. Both rebound seal-only receipts matched.
Protected 5432 and all 4,578 indexed evidence files verified. 55442
stayed stopped with the same control-file hash.

- `target/infy-eighth-session-recovery-readback-55442-rebound/manifest.json` seals 250 artifacts with SHA-256 `3BB622714BB2C8CA194DA3AF0D6E0E76FB44FC8462BEA9429AF9D5B0DE6CD84C`.
- `target/infy-eighth-session-recovery-readback-55442-rebound/offline-launch-01/launcher-start.json` has SHA-256 `5D3A82FECBED70DAEDE54F1CDCBACC554E88C725B95C84C27CDDCF8D9971869D`.
- `target/infy-eighth-session-recovery-readback-55442-rebound/offline-launch-01/launcher-exit.json` has SHA-256 `0C33E4F00FF116995C5E4B0C472FE112949E509A951D27E5B4D3E3DCB92C7C0E`.
- `target/infy-eighth-session-recovery-readback-rebound-offline-verification.json` has SHA-256 `3DA913E4B066348184C332C3175AA6C5F95B37B1515BD11B182754427F6E4E1D`.

The rebound seal left the durable readback unverified.

#### Eighth-session INFY recovery readback rebound owner handoff verified (15 December 2026)

The one owner-console handoff verified the rebound packet seal. Both
saved launcher receipts bind the manifest, launcher, recorder, and
console session. The launcher recorded `OWNER_HANDOFF_VERIFIED` and
exited with code 0. The fresh durable readback remains unverified.

- `target/infy-eighth-session-recovery-readback-55442-rebound/owner-handoff-01/launcher-start.json` has SHA-256 `7BA52E551615B896B1696DAA12D6364F8B9A9878D29CD0AD33C3867BD1DB7867`.
- `target/infy-eighth-session-recovery-readback-55442-rebound/owner-handoff-01/launcher-exit.json` has SHA-256 `5D1AA2FE8E17544D9612C6F12BA551AAD24871CF591487382695DC0EB80D16EA`.
- `target/infy-eighth-session-recovery-readback-rebound-owner-handoff-verification.json` has SHA-256 `9EE4E28B28B16B7E739B4B6BE08758AFB5762287D1752A92B83E2C3C26E256A3`.

The original packet, both offline seal receipts, and all 4,578 indexed
evidence files matched. Protected 5432 matched its saved process and
listeners. 55442 stayed stopped with the same control-file hash. The
handoff used zero database starts, password reads, JDBC connections,
SQL writes, retries, Kite calls, or ticket polls. Live trading stayed
disabled.

#### Eighth-session INFY recovery readback verified on the rebound runtime (15 December 2026)

One read-only restart of 55442 verified risk revision 23 and one reserved
synthetic INFY BUY unit. All 14 fills and seven dated EOD proofs matched
the saved recovery. The ledger had 29 journal entries and zero open
units. There was no eighth-session close proof.

- `target/infy-eighth-session-recovery-readback-55442-rebound/launch-01/launcher-start.json` has SHA-256 `49AD35D75D54A70B578A7087279DD8E086BA3DC3A7D2095ED390F259CD005152`.
- `target/infy-eighth-session-recovery-readback-55442-rebound/launch-01/launcher-exit.json` has SHA-256 `26E37559499F37E18723CA9B3CBD02F09CEF4B47EBC1EB67E5D4A577B321E19B`.
- `target/infy-eighth-session-recovery-readback-rebound-run-verification.json` has SHA-256 `905E99AFEEDA80EF845E8E30519DA1217B54A2B4450657CC8251BB7D212125E9`.

Both saved execution receipts matched the manifest and recorder chain.
The server default and the single JDBC transaction were read-only. The
connection closed, and the saved shutdown log matched the one clean
stop. Protected 5432, the original packet, and all 4,578 indexed
evidence files matched. The cycle recorded zero SQL writes, retries,
Kite calls, or ticket polls. Live trading stayed disabled.

#### Eighth-session synthetic INFY fill sealed offline for 55442 (15 December 2026)

The offline rehearsal applied one synthetic fill to the verified
eighth-session INFY buy reservation. Risk advanced from revision 23
to 24. The fill consumed the reservation and left one open INFY unit,
15 fills, and 30 journal entries. The seven dated EOD proof hashes and
ledger revisions matched the saved recovery readback. There was no
eighth-session close proof.

The packet binds the prior recovery readback receipts and has a visible
entry marker and independent receipt paths. Java and PowerShell offline
tests verified the fill and the committed-state checks.

- `target/infy-eighth-session-fill-55442/manifest.json` seals 243 artifacts with SHA-256 `9EF9AA25B07AA6474B866A637ECA53A323F9E39FB95944A4DACE0290A8B86AEF`.
- `target/infy-eighth-session-fill-55442/offline-launch-01/launcher-start.json` has SHA-256 `F25125F715ABFED1590F1EC2CEB53BFBE182DEFE9F192707DA1C39523143D7CC`.
- `target/infy-eighth-session-fill-55442/offline-launch-01/launcher-exit.json` has SHA-256 `C9F85D0CB7441BBF1151885F05602AD7D7462048A166251814720406F2BC2126`.
- `target/infy-eighth-session-fill-offline-verification.json` has SHA-256 `39B6C2127D2C939D6709F124997B10CCE08369D1B8CEE8D1ADF4705104EAE7AF`.

The stopped-cluster preflight and both seal-only receipts passed.
Protected 5432 and all 4,634 indexed evidence files matched. 55442
stayed stopped with the same control-file hash. Offline verification
used zero database starts, password reads, JDBC connections, SQL writes,
retries, Kite calls, or ticket polls. Live trading stayed disabled.
Owner handoff and durable fill verification remain pending.

#### Eighth-session INFY fill handoff receipts missing (15 December 2026)

The owner reported one `VerifyOwnerHandoff` attempt. The sealed
`owner-handoff-01` directory had neither `launcher-start.json` nor
`launcher-exit.json`. The handoff and durable fill remain unverified.
The execution receipt directories were empty at the metadata check.

The packet's PowerShell package path was missing. The installed
`v26-1214-906-0` package matched all four sealed PowerShell
dependency hashes. The hash check matched all 243 manifest entries
and 4,634 indexed evidence entries using those installed copies.
55442 was stopped with the same cluster control-file hash, and the
protected 5432 service, postmaster, and listeners matched. The check
used no launcher or database connection.

- `target/infy-eighth-session-fill-owner-handoff-receipt-check.json` has SHA-256 `C425228E464A42380156C6215D3768EE87707FFE44C367402DAB924DC3B8BE37`.

#### Eighth-session INFY fill rebound and sealed offline for 55442 (15 December 2026)

The installed PowerShell package matched all four original dependency
hashes. The fresh packet binds its path and has independent seal,
owner handoff, and execution receipt paths. The original packet and
receipts match their saved hashes, including the earlier missing
handoff record.

The offline Java rehearsal reproduced the sealed witness byte for
byte. It verified revision 24, one open INFY unit, a consumed
reservation, 15 fills, 30 journal entries, and seven unchanged EOD
proofs. PowerShell routing, simulated readiness, and receipt guard
checks passed. One `VerifySealOnly` run exited successfully, and
both saved receipts matched the console hashes.

- `target/infy-eighth-session-fill-55442-rebound/manifest.json` seals 249 artifacts with SHA-256 `39945F2AD71681C9A07034FB7348AC6D9C2AC6A30D614DAD92B6413E15D043F1`.
- `target/infy-eighth-session-fill-55442-rebound/offline-launch-01/launcher-start.json` has SHA-256 `8C645DF8743A9C0985E41B16FDC0951E3B81157D61AC85147F8D9F684CD89C7F`.
- `target/infy-eighth-session-fill-55442-rebound/offline-launch-01/launcher-exit.json` has SHA-256 `07A2967B9CC28520273DE1D2A8799F8665A7002E65C57B38F761B7B984129B6A`.
- `target/infy-eighth-session-fill-rebound-offline-verification.json` has SHA-256 `541526D881561B50247D7F5BAEFAF208D9F1BE0D499E3A6039C05562B597E731`.

The seal matched all 4,634 indexed evidence entries. 55442 stayed
stopped with the same control-file hash, and the protected 5432
service and listener identities matched. The checks used zero
database starts, JDBC connections, SQL writes, retries, Kite calls,
or ticket polls. Live trading stayed disabled.

The owner handoff and durable fill remain unverified. The next
step in synthetic paper validation for the 1 January 2027 target
is the rebound owner handoff.

#### Rebound eighth-session INFY fill handoff receipts missing (15 December 2026)

The owner reported one `VerifyOwnerHandoff` attempt. The rebound
`owner-handoff-01` directory contained neither required launcher
receipt. The handoff and durable fill remain unverified. The sealed
PowerShell path was present and its executable hash matched. The
execution receipt paths were empty.

The offline audit matched both seal-only receipts, 249 sealed
artifacts, all 4,634 indexed evidence entries, and the original
packet snapshot. 55442 remained stopped at the same control-file
hash, and the protected 5432 service, postmaster, and listeners
matched. The checks started no database or launcher.

- `target/infy-eighth-session-fill-rebound-owner-handoff-receipt-check.json` has SHA-256 `FF1F291B189CE19FEED8CFB1DC7802FB9686949B760926E10FE6FAC9A7D6FB98`.

The original console markers or fixed error are needed to identify
where the reported handoff stopped.

#### Rebound eighth-session INFY fill handoff history had no match (15 December 2026)

The owner reported `Session=NO_MATCH` and `Saved=NO_MATCH` for
`INFY_EIGHTH_SESSION_FILL_REBOUND_HANDOFF_HISTORY`. The rebound
handoff receipt directory was empty. The owner handoff and durable
fill remain unverified.

Both offline seal receipts, all 249 manifest entries, all 4,634
indexed evidence entries, and the original packet snapshot matched.
55442 remained stopped with its baseline control-file hash, and
protected 5432 process and listener identities matched.

A standalone console probe passed preflight under the current sealed
PowerShell binary. It has its own one-use receipt path outside both
fill packets. The next step is to run the probe once from the owner
console and match its printed digest to its receipt. No fill launcher,
database startup, or owner probe execution occurred during this check.

- `target/infy-s8-console-probe-01/Probe.ps1` has SHA-256 `4113AD1F063BA8C88B35EAC87A284A56F141BAC299D2C4D83A964215E17AA251`.
- `target/infy-eighth-session-fill-rebound-handoff-history-verification.json` has SHA-256 `7A12A64340F58A7532D562F8983F3F1DBAD85C0380EBF2F2F435E5581F9F1CB4`.

#### Eighth-session INFY owner console probe receipt missing (15 December 2026)

The owner reported one standalone `OwnerProbe` run. Its
`owner-probe-receipt.json` was absent at the check. The pinned probe
script and PowerShell executable matched. The console probe, rebound
handoff, and durable fill remain unverified. Only the offline seal
receipts were present in the rebound fill packet.

The read-only audit matched 249 sealed artifacts, all 4,634 indexed
evidence entries, and the original packet snapshot. 55442 was stopped
with its baseline control-file hash. The protected 5432 process and
listener identities matched. The checks invoked neither the probe
nor the fill launcher and started no database.

- `target/infy-eighth-session-fill-console-probe-receipt-check.json` has SHA-256 `162A24B6FC00A98811F88E9100E3E9FB7990A9F37B430E6CF65E99DFF429AA2B`.

The next step is to inspect the original probe entry and receipt
markers or its fixed error.

#### Eighth-session INFY console probe history had no match (15 December 2026)

The owner reported `Session=NO_MATCH` for
`INFY_EIGHTH_SESSION_FILL_CONSOLE_PROBE_HISTORY`. The earlier search
of the standard saved ConsoleHost history also returned `NO_MATCH`.
The probe receipt was still absent. The probe, rebound owner handoff,
and durable fill remain unverified.

The probe script and pinned PowerShell executable matched their
hashes. Both offline seal receipts, 249 sealed artifacts, all 4,634
indexed evidence entries, and the original packet snapshot matched.
55442 was stopped with its baseline control-file hash, and protected
5432 process and listener identities matched.

- `target/infy-eighth-session-fill-console-probe-history-verification.json` has SHA-256 `A7DB3DE56D8F55B5D16685DEBD88A39784FF3F5E994BE3DA3084B7163A3FE0AF`.

The next diagnostic is a version check of the pinned PowerShell
executable from the original console. It invokes no probe or fill
script and uses no receipt path.

#### Eighth-session INFY owner console returned the pinned PowerShell version (15 December 2026)

The owner supplied `PowerShell 7.7.0` from the version-only command.
That matches the pinned executable's version. The probe receipt and
the rebound handoff and execution receipts were still absent. The
probe, rebound handoff, and durable fill remain unverified.

Both offline seal receipts, 249 sealed artifacts, all 4,634 indexed
evidence entries, and the original packet snapshot matched. 55442
was stopped with the baseline control-file hash, and protected 5432
process and listener identities matched.

A separate read-only `-File` check passed under the pinned binary in
automation. It prints an entry marker and fixed console metadata.
The owner-console check is pending. The check writes no receipts,
opens no database connections, and invokes no probe or fill launcher.

- `target/infy-s8-file-check.ps1` has SHA-256 `DC70FFB11DD08705F4A38FD5151CEE84A3496FFBEC62E7155489929E17D88C2F`.
- `target/infy-eighth-session-fill-console-version-verification.json` has SHA-256 `CB07CD256B31BFF3F7ED119E104F4A57F49773E01BCB5F5C6D3E7E5D3C6AE1EB`.

#### Eighth-session INFY standalone owner console file check verified (15 December 2026)

The owner supplied the entry marker and matching result for one
read-only `-File` run. The result reported PowerShell 7.7.0, the
pinned executable path and SHA-256, an interactive non-elevated
session, unredirected console streams, and `RemoteSigned`. The local
script and executable hashes matched the preflight pins. The check
prints the result in the console. The prior probe, rebound owner
handoff, and durable fill remain unverified.

Both offline seal receipts, all 249 sealed artifacts, all 4,634
indexed evidence entries, and the original packet snapshot matched.
55442 was stopped with its baseline control-file hash, and protected
5432 process and listener identities matched.

- `target/infy-eighth-session-fill-console-file-verification.json` has SHA-256 `173B5543DEB29B4887388FA33035060BEC8B775A5ED443C46B328D467D7D858C`.

The next safe step is a fresh packet sealed offline with a short
handoff entry path and independent receipt paths. Verify its
seal-only receipts and stop before any owner handoff or startup.

#### Eighth-session INFY fill R2 sealed offline for 55442 (15 December 2026)

The fresh packet uses the shorter `target/infy-fill-r2/Launch.ps1` entry and
separate receipt directories. Each mode retains its own receipt path.
R2 binds the verified owner-console file check and the rebound seal.
The original and rebound packet snapshots matched.

The offline rehearsal reproduced the retained witness byte for byte.
It confirmed revision 24, one open INFY unit, a consumed reservation,
15 fills, 30 journal entries, and seven unchanged EOD proofs. Java
preflight, predecessor receipt checks, PowerShell routing, simulated
readiness, and receipt guards passed.

One R2 `VerifySealOnly` run returned exit code 0. Both saved receipts
matched the console hashes and bound the same manifest and launcher
identity. The owner handoff and durable fill remain unverified.

- `target/infy-fill-r2/manifest.json` seals 255 artifacts with SHA-256 `EC7F17279B5556CDE80D33065C30529DA57636F99F38CE526AC6C77B57FD2D55`.
- `target/infy-fill-r2/offline-launch-01/launcher-start.json` has SHA-256 `2EAFBD55CEFE2A51C59596BBAED1A2D211ABA6851E3D78C6A88DCC79C4FF9477`.
- `target/infy-fill-r2/offline-launch-01/launcher-exit.json` has SHA-256 `38BF9A83229348757C8CC3B025BA7F7C2975D5170C0C1070BDD197A7BBB8CA33`.
- `target/infy-eighth-session-fill-r2-offline-verification.json` has SHA-256 `C7471A6C26F120A49BF24A0551FA641A78CD0D59A719D31EE4F4B96BED4C72A3`.

Both earlier packets and all 4,634 indexed evidence entries matched.
55442 stayed stopped with the same control-file hash. The protected
5432 process and listener identities matched. The checks used zero
database starts, JDBC connections, SQL writes, retries, Kite calls,
or ticket polls. Live trading stayed disabled.

#### Eighth-session INFY fill R2 owner handoff receipts missing (15 December 2026)

The owner reported one R2 `VerifyOwnerHandoff` attempt. The R2
handoff directory contained neither launcher receipt. The standard
saved ConsoleHost history returned `NO_MATCH` for the R2 handoff
command. The handoff and durable fill remain unverified.

Both seal-only receipts, all 255 manifest entries, and all 4,634
indexed evidence entries matched. The original and rebound packet
snapshots matched. 55442 stayed stopped with its baseline control-file
hash, and protected 5432 process and listener identities matched.

- `target/infy-eighth-session-fill-r2-owner-handoff-receipt-check.json` has SHA-256 `28ECA6F4A5B674AB33DD1169DBEFAD717FEE8CBE6F163B548B51139215E77FCB`.

The original console entry and receipt markers or the fixed error
are needed to diagnose the reported attempt.

#### Eighth-session INFY fill R2 handoff history had no match (15 December 2026)

The owner reported `Session=NO_MATCH` for
`INFY_EIGHTH_SESSION_FILL_R2_HANDOFF_HISTORY`. The earlier saved
ConsoleHost history check also returned `NO_MATCH`. The R2 handoff
receipt directory was empty. The handoff and durable fill remain
unverified.

Both R2 seal-only receipts, all 255 manifest entries, all 4,634
indexed evidence entries, and both predecessor packet snapshots
matched. 55442 stayed stopped with its baseline control-file hash.
Protected 5432 process and listener identities matched.

The standalone PowerShell argument check verified the expected mode
and seal in automation and flagged mismatched values. The next step
is to run that check in the original console. It returns only
argument and runtime metadata and writes no receipts.

- `target/infy-s8-args-check.ps1` has SHA-256 `CD31B9CE7FCA00EDCEB60C6C85E6CD74A66085199515CF1C3735ED0DC9C4C98E`.
- `target/infy-eighth-session-fill-r2-handoff-history-verification.json` has SHA-256 `13E1E133473A16E2ADD7E4A4896E268A68210422A1054C88147BB6D8D61E7BBD`.

#### Eighth-session INFY fill R2 owner console argument check verified (15 December 2026)

The owner supplied `INFY_EIGHTH_SESSION_FILL_R2_ARGUMENT_CHECK_ENTRY`
and a `PASS` result. The diagnostic received the requested mode and R2
manifest SHA-256 and verified the pinned PowerShell executable. The
local diagnostic script and executable hashes matched the offline
test pins. The R2 handoff receipt directory was empty. The R2 handoff
and durable fill remain unverified.

Both R2 seal-only receipts, 255 sealed artifacts, all 4,634 indexed
evidence entries, and both predecessor packet snapshots matched.
55442 stayed stopped with the same control-file hash. The protected
5432 process and listener identities matched.

- `target/infy-eighth-session-fill-r2-console-argument-verification.json` has SHA-256 `ABEBC6ED5179E5585B9A5B6CA31FA1D2EDE131E297E7FEBB193425FEE7FB6D98`.

The next safe step is to seal a fresh R3 packet offline with a
dedicated handoff entry and new receipt paths, then verify and stop
at its seal-only receipts.

#### Eighth-session INFY fill R3 sealed offline for 55442 (16 December 2026)

The fresh packet has separate receipt paths. Its dedicated
`target/infy-fill-r3/Handoff.ps1` entry accepts the manifest hash and pins
itself and the launcher before dispatching only `VerifyOwnerHandoff`
in the same PowerShell process. The launcher checks the dedicated
caller before a handoff claim. Offline routing tests rejected direct
handoff calls and altered artifact pins.

The offline rehearsal reproduced the retained witness byte for byte.
It confirmed revision 24, one open INFY unit, a consumed reservation,
15 fills, 30 journal entries, and seven unchanged EOD proofs. Prior
receipt checks, simulated readiness, and receipt guards passed.

One R3 `VerifySealOnly` run returned exit code 0. Both saved receipts
matched the console hashes and bound the same manifest and launcher
identity. The owner handoff and durable fill remain unverified.

- `target/infy-fill-r3/manifest.json` seals 256 artifacts with SHA-256 `8F901233B2563574F24EA39DC9313617AB0D46955352A70F3C0727F76A8BA368`.
- `target/infy-fill-r3/Handoff.ps1` has SHA-256 `5AAFE11B7D52D862FDDE4BD8204BC2ED536E7C16F456C3FD39871539D022C121`.
- `target/infy-fill-r3/offline-launch-01/launcher-start.json` has SHA-256 `F797F6E6502E3B8BD7D1311C507BB58BA592C332ED3996C2C9DA84B9C4AA7DFD`.
- `target/infy-fill-r3/offline-launch-01/launcher-exit.json` has SHA-256 `61977A8522B465BFF8E024E3974E9F8B274BBB75E9CA2849FEE2D21563D986FF`.
- `target/infy-eighth-session-fill-r3-offline-verification.json` has SHA-256 `4916DB624FCBB583D3ACF859278E81B6173C88E6AEBBCD7FD5784881DF5D9EAE`.

The original, rebound, and R2 packet snapshots and all 4,634 indexed
evidence entries matched. 55442 stayed stopped with the same
control-file hash, and protected 5432 process and listener identities
matched. The checks used zero database starts, JDBC connections, SQL
writes, retries, Kite calls, or ticket polls. Live trading stayed disabled.

#### Eighth-session INFY fill R3 owner handoff verified (16 December 2026)

Both saved launcher receipts matched the owner’s console hashes for
one R3 `VerifyOwnerHandoff` run. The dedicated entry and launcher
bound the R3 manifest and recorder identity. The launcher recorded
`OWNER_HANDOFF_VERIFIED` and returned exit code 0. The recorder ran
in seal-only mode. The durable fill remains unverified.

- `target/infy-fill-r3/owner-handoff-01/launcher-start.json` has SHA-256 `AACFD78FA2F36B4EF260D1CC420545C7874C4AAAD3B6B2D6F24B23FF6DB2DDA2`.
- `target/infy-fill-r3/owner-handoff-01/launcher-exit.json` has SHA-256 `720C8DCE8BB5E8D127EF60BAA0863AEBA462CF3B4598FCAF935A0D424182DD95`.
- `target/infy-eighth-session-fill-r3-owner-handoff-verification.json` has SHA-256 `5A2EB91CBF9AAC8229AC5F9FE7916D19CFFADD9BE9903BB9EF7339D203F5592A`.

Both offline seal receipts, all 256 sealed artifacts, and all 4,634
indexed evidence entries matched. The original, rebound, and R2
packet snapshots matched. 55442 stayed stopped with its baseline
control-file hash, and protected 5432 process and listener identities
matched. The handoff had zero database starts, password reads,
JDBC connections, SQL writes, retries, Kite calls, or ticket polls.
Live trading stayed disabled.

#### Eighth-session synthetic INFY fill R3 verified on 55442 (16 December 2026)

One owner-approved R3 fill completed in the retained disposable
55442 cluster. Both saved execute launcher receipts and the recorder
exit matched the pasted console hashes. The saved cycle and
PostgreSQL log confirmed a clean shutdown.

The fresh read-only JDBC verification confirmed risk revision 24,
one open INFY unit, zero reservations, 15 fills, 30 journal entries,
and seven unchanged dated EOD proofs. The fill consumed one
reservation and added one fill.

- `target/infy-fill-r3/launch-01/launcher-start.json` has SHA-256 `12A8F07E9A536D108B007556D8D95360F104F7ADD083B409E9571645978A59E7`.
- `target/infy-fill-r3/launch-01/launcher-exit.json` has SHA-256 `7EFAE81F4ADE630085CAD70E822DF890C660332DCF1A63F712FBD086D11F8FD8`.
- `target/infy-eighth-session-fill-r3-execute-verification.json` has SHA-256 `5DB84F74ECA75BF00FFBDE371657F226FC0A43BE53CA15643F0EEC22811E3D82`.

The original, rebound, and R2 packets, the R3 handoff receipts, and
all 4,634 indexed evidence entries matched. 55442 ended stopped under
the same system identifier with the updated control-file hash. The
protected 5432 process and listener identities matched. The run used
zero retries, Kite calls, or ticket polls. Live trading stayed disabled.

#### Eighth-session INFY fill readback sealed offline for 55442 (16 December 2026)

Sealed `target/infy-fill-readback-55442` for the retained synthetic
paper database. The packet has a dedicated `Handoff.ps1` entry and
separate receipt directories for the seal check, the owner handoff,
and execution. The current PowerShell package matched the four pinned
component hashes from R3. A detached offline re-audit verified the saved
R3 execution receipts and clean shutdown.

The Java and PowerShell offline checks matched the expected durable
state to the saved R3 evidence. Risk revision 24 has one open INFY
unit, zero reservations, zero reserved cash, 15 fills, 30 journal
entries, and seven unchanged dated EOD proofs. The fill consumed the
paper reservation. Preflight verified the read-only startup options.
A future authorized restart will check the server and transaction
read-only settings and compare the retained database to these values.

- `target/infy-fill-readback-55442/manifest.json` has SHA-256 `00221989DCD60346A4E816C235E23070995818198E5698545FE6B1791879E46F` and pins 227 artifacts.
- `target/infy-fill-readback-55442/offline-launch-01/launcher-start.json` has SHA-256 `280F1BF47314A2334A47D9BC4C3A36C9E4BF5D023931C2CD96B29A09CE647BCD`.
- `target/infy-fill-readback-55442/offline-launch-01/launcher-exit.json` has SHA-256 `6D424BBB1FB09B520CE7FA6327A1DFC8ABE42EB6275344D4C3E70E748026E1C6`.
- `target/infy-eighth-session-fill-readback-offline-verification.json` has SHA-256 `EC475DD9BE819B3BB3EB88B0257ED21EAAB5C1D0504DBA63EDE337FB808BE6EC`.

The two seal-only receipts matched the console digests and bound the
same manifest and launcher process. The original, rebound, R2, and R3
packet snapshots and 4,718 indexed evidence files matched. Passive
checks confirmed 55442 stayed stopped with the same control-file hash
and the protected 5432 process and listener identities matched.
Owner handoff and durable restart verification are pending. This
offline step used zero database starts, JDBC connections, SQL writes,
retries, Kite calls, or ticket polls. Live trading stayed disabled.

#### Eighth-session INFY fill readback owner handoff receipts missing (16 December 2026)

The owner reported one `VerifyOwnerHandoff` attempt. The
`owner-handoff-01` directory was empty, and the launch, recorder, and
run directories were empty. A passive process snapshot found no
active process for the packet. Owner handoff and fresh readback both
remain unverified.

The offline seal receipts, all 227 sealed artifacts, all 4,718 indexed
evidence files, and the original, rebound, R2, and R3 packet snapshots
matched. Passive host metadata confirmed 55442 was stopped with its
baseline control-file hash and the protected 5432 process and listener
identities matched.

`target/infy-eighth-session-fill-readback-owner-handoff-observation.json`
has SHA-256 `0A261496D19227CC35E5BB459BC7ABD398AD09F6AA6B6644637CF6234FF00502`. The next check uses the entry and launcher lines
or the fixed error from the original owner console.

#### Eighth-session INFY fill readback handoff absent from session history (16 December 2026)

The owner returned `INFY_EIGHTH_SESSION_FILL_READBACK_HANDOFF_HISTORY`
with `Status=NO_MATCH` and `SealMatch=null`. The handoff and execution
receipt directories were empty. The handoff and fresh readback remain
unverified.

The manifest, offline seal receipts, prior observation, and evidence
index matched. A passive metadata check confirmed 55442 was stopped
with its baseline control-file hash and the protected 5432 process and
listener identities matched. The next check is a single search of the
original PowerShell console’s saved PSReadLine history for the sealed
handoff command. It returns only match status and seal agreement.

#### Eighth-session INFY fill readback handoff absent from saved history (16 December 2026)

The owner returned `INFY_EIGHTH_SESSION_FILL_READBACK_HANDOFF_SAVED_HISTORY`
with `Status=NO_MATCH` and `SealMatch=null`. Both the session and
saved history checks found no matching handoff command. The handoff
and execution receipt directories were empty. The handoff and fresh
readback remain unverified.

All 227 sealed artifacts, both offline seal receipts, the observation
report, and the prior evidence index matched. Passive checks confirmed
55442 was stopped with its baseline control-file hash and protected
5432 process and listener identities matched.

The next packet can be sealed offline with a short dedicated owner
entry and new receipt paths. Keep the original packet and evidence
intact and stop at the offline seal.

#### Eighth-session INFY fill readback R2 sealed offline for 55442 (16 December 2026)

Sealed `target/infy-fill-rb-r2` with a short dedicated `H.ps1` owner
entry, an R2 entry marker, and separate R2 paths for seal-only, owner
handoff, launcher, recorder, and run receipts.

The offline checks matched the saved R3 fill evidence for risk
revision 24, one open INFY unit, zero reservations and reserved cash,
15 fills, 30 journal entries, and seven unchanged dated EOD proofs.
Preflight verified the read-only startup options. Owner handoff and
fresh durable readback remain unverified.

- `target/infy-fill-rb-r2/manifest.json` has SHA-256 `80E9465D5598B37D016DD37E391323F55A8A21C88ED54AF8F9DB82836E091D2D` and pins 227 artifacts.
- `target/infy-fill-rb-r2/offline-launch-02/launcher-start.json` has SHA-256 `DF9C550F94BD86E798807889AFA355E2DDBDD1C8604C8EABB32693A47BB7C689`.
- `target/infy-fill-rb-r2/offline-launch-02/launcher-exit.json` has SHA-256 `ACDB0FA70FD6F13EA6CA68BF5DC8F0DE303165EC6A7B45BC3D8C5D6C1C0555CB`.
- `target/infy-eighth-session-fill-readback-r2-offline-verification.json` has SHA-256 `EC6D1409676FAEE874B120DB2AC06F88B0EE1B0E03704420A9FC787C5F35BAC9`.

Both seal-only receipts matched the launcher output. The original
readback packet, the four earlier fill packets, and all 4,718
inherited evidence pins matched. The R2 index covers 4,754 files,
including the original readback packet and its two detached reports.
55442 stayed stopped with the same control-file hash. Protected 5432
process and listener identities matched.

#### Eighth-session INFY fill readback R2 owner handoff receipts missing (16 December 2026)

The owner reported one R2 `VerifyOwnerHandoff` attempt. Both saved
launcher receipts were absent from `owner-handoff-02`, and the launch,
recorder, and run directories were empty. A passive process snapshot
found no active R2 launcher or recorder. The handoff and fresh
readback remain unverified.

Both offline seal receipts, all 227 manifest artifacts, all 4,754
indexed evidence files, and the original readback and four earlier
fill packet snapshots matched. 55442 was stopped with its baseline
control-file hash, and protected 5432 process and listener identities
matched.

`target/infy-eighth-session-fill-readback-r2-owner-handoff-observation.json`
has SHA-256 `D1950F28BC409082FF6FF79E9A0459D213274AF8CDBA84FC177BAB9EB35D7543`. Check the R2 entry and launcher lines or the
fixed error from the original console.

#### Eighth-session INFY fill readback R2 handoff absent from both histories (16 December 2026)

The owner returned `INFY_EIGHTH_SESSION_FILL_READBACK_R2_HANDOFF_HISTORY`
with `Session=NO_MATCH` and `Saved=NO_MATCH`. The R2 handoff and
execution receipt directories were empty. The handoff and fresh
readback remain unverified.

The original manifest, R2 manifest, both offline seal receipts, prior
observation, and evidence index matched. Passive metadata confirmed
55442 was stopped with its baseline control-file hash and protected
5432 process and listener identities matched.

The next check is a standalone marker from the pinned PowerShell
runtime in the original owner console. This tests console launch
without touching either readback packet.

#### Eighth-session INFY fill readback R2 owner console marker observed (16 December 2026)

The owner reported `INFY_EIGHTH_SESSION_FILL_READBACK_R2_CONSOLE_PROBE`
from the standalone pinned PowerShell command. The R2 handoff and
execution receipt paths were empty. Handoff and fresh readback remain
unverified.

The original and R2 manifests, both R2 seal-only receipts, and the
evidence index matched. 55442 was stopped with its baseline
control-file hash and protected 5432 process and listener identities
matched.

The next step is one detached check of native `-File` and
`-ManifestSHA256` argument delivery from the owner console.
`target/infy-rb-args.ps1` has SHA-256 `DFA61B4CAE59F32CD9E87816ECE417F6A8628FB79B35E49A449BDDA71C193D15`.

#### Eighth-session INFY fill readback R2 owner file probe passed (16 December 2026)

The owner reported `PASS` from the detached `-File` probe. The
manifest argument and pinned PowerShell matched. The probe file hash
matched the recorded value. The handoff and execution receipt
directories were empty. The handoff and fresh readback remain
unverified.

Both R2 seal-only receipts, the original and R2 manifests, and prior
evidence pins matched. 55442 was stopped with its baseline control-file
hash, and protected 5432 process and listener identities matched.

The next step is to seal a fresh read-only R3 packet offline with a
short dedicated handoff entry and new receipt paths. Stop after the
seal-only verification.

#### Eighth-session INFY fill readback R3 sealed offline for 55442 (16 December 2026)

Sealed `target/infy-rb3` with a short `H.ps1` owner entry and fresh
receipt paths. The entry prints a fixed marker before checking the
manifest argument and a second marker when it dispatches the sealed
handoff. Offline tests verified rejection of missing and malformed
manifest arguments before dispatch.

The offline checks matched the saved eighth-session fill evidence
for risk revision 24, one open INFY unit, zero reservations and
reserved cash, 15 fills, 30 journal entries, and seven unchanged
dated EOD proofs. Preflight verified the read-only startup options.
Owner handoff and fresh database readback remain unverified.

- `target/infy-rb3/manifest.json` has SHA-256 `62349CBA9A7EA6022F68F8FCC754563EB820984025C46AA48A5BA5309325E48C` and pins 227 artifacts.
- `target/infy-rb3/offline-launch-03/launcher-start.json` has SHA-256 `EF4ACCE173A8BB41142F1CE3F79B6992924DB559D3253E663C0E514E0C4C0E60`.
- `target/infy-rb3/offline-launch-03/launcher-exit.json` has SHA-256 `B8A0CFABB05BDC0F0728191FD494501045D92A445B025DBE44B208479CD90EF2`.
- `target/infy-eighth-session-fill-readback-r3-offline-verification.json` has SHA-256 `6CE23668C094C0F745777E2103F0B27041E6FCADEAAB2F0A68E22067F718F702`.

Both seal-only receipts matched the launcher output. The original and
R2 readback packets, the four earlier fill packets, and all 4,754
inherited evidence pins matched. The new evidence index covers 4,791
files. 55442 stayed stopped with the same control-file hash, and
protected 5432 process and listener identities matched.

#### Eighth-session INFY fill readback R3 owner handoff verified (16 December 2026)

The owner entry and dispatch markers matched the sealed R3 handoff.
Both saved launcher receipts matched the console hashes and bound
the same manifest and process identities. The launcher recorded
`OWNER_HANDOFF_VERIFIED` and exit code 0. The recorder ran once in
`VerifySealOnly` mode. The execution receipt directories were empty
and fresh database readback remains unverified.

- `target/infy-rb3/owner-handoff-03/launcher-start.json` has SHA-256 `1627624D5FE67E6643E8E31251B4D221D3BB3DF35AFBA8A30F53A1302F9FC905`.
- `target/infy-rb3/owner-handoff-03/launcher-exit.json` has SHA-256 `FBE19CB4A2E951FC93E253CC6A3793275B7348F1DEC04E8511F137EB61D76200`.
- `target/infy-eighth-session-fill-readback-r3-owner-handoff-verification.json` has SHA-256 `1987D742C35387774DAB6F26527C2B847B55E5393DEFE654E7BC99FD4357C8B5`.

Both offline seal receipts, 227 manifest artifacts, 4,791 indexed
files, and the original, R2, and predecessor packet snapshots matched.
55442 stayed stopped with the same control-file hash, and protected
5432 process and listener identities matched. The handoff had zero
database starts, JDBC connections, SQL writes, retries, Kite calls,
or ticket polls. Live trading stayed disabled.

#### Eighth-session INFY fill readback R3 duplicate handoff rejected (16 December 2026)

The owner reported `EIGHTH_SESSION_FILL_READBACK_LAUNCHER_ALREADY_USED`
at stage `CLAIM` in `VerifyOwnerHandoff` mode. The one-time check
rejected the duplicate before writing a receipt. Both original handoff
receipts still matched their verified hashes. The separate execution,
recorder, and run receipt directories were empty. Fresh readback
remains unverified.

The R3 offline seal receipts, 227 manifest artifacts, all 4,791
indexed evidence files, and the predecessor snapshots matched.
55442 was stopped with the same control-file hash, and protected
5432 process and listener identities matched. The next execution step
requires specific approval for one read-only restart of 55442.

#### Eighth-session INFY fill readback R3 readiness timed out before startup (16 December 2026)

Both saved execution launcher receipts and the recorder exit receipt
matched the owner’s console hashes. The launcher returned exit code
2. The saved cycle and readiness receipt recorded one readiness
attempt ending in `PASSWORD_READINESS_TIMEOUT`. The password prompt
never started. The cycle recorded zero startup, workflow, and
shutdown attempts with status `NO_START`. The fresh readback remains
unverified.

- `target/infy-rb3/launch-03/launcher-start.json` has SHA-256 `32CC1937B76D3FCEBEECCB76BA51F67F2E3E672F80FECD985EC86BE2F500E55C`.
- `target/infy-rb3/launch-03/launcher-exit.json` has SHA-256 `3DB2D4915B3138C898A9E6E14ADC7DD20898341176152DB00A152EB7F364B838`.
- `target/infy-eighth-session-fill-readback-r3-execute-attempt-audit.json` has SHA-256 `537EC9B63ED5C58077E028BB42C98C28786EDB2F280020B06734F7DC8728511C`.

The original and predecessor packets, both seal-only and handoff
receipt pairs, and all 4,791 indexed files matched. 55442 remained
stopped with the same control-file hash and protected 5432 process
and listener identities matched. The next diagnostic is a standalone
readiness-dialog check in the owner console that uses no password or
database startup.

#### Standalone eighth-session INFY readback readiness check prepared (16 December 2026)

Prepared `target/infy-ready-check/Check.ps1` with SHA-256
`D29168A4F2B413AAC01D97F68798936C7BBAD33417074A544376F72C8AB4942B`.
The check uses the pinned R3 dialog helper and the same 60-second
timeout in the owner console. It uses a diagnostic seal and writes
its receipt pair outside the original and R3 packets. The check
ends after the dialog decision, with zero password prompts and
database starts.

The saved R3 timeout and 55442 control-file hash matched, and
protected 5432 process and listener identities matched. The owner
dialog result is pending and fresh database readback remains
unverified.

#### Standalone eighth-session INFY readback readiness check passed (16 December 2026)

The saved start and result receipts bound the same diagnostic seal,
process, and console session. The pinned helper returned
`YES_SELECTED` in 3,916 ms with verified exit. The diagnostic used
zero password prompts, database starts, or retries.

- `target/infy-ready-check/start.json` has SHA-256 `C8D0214C9BBC25D5CF9F357280190B88C7FD81C309096373FA479CF20D278E83`.
- `target/infy-ready-check/result.json` has SHA-256 `76BC322F5A7F4C87A1095ED5C0B47DF7FB81988A4DEDE144977E193EF886E559`.
- `target/infy-eighth-session-fill-readback-ready-check-verification.json` has SHA-256 `980DD81132018B9F6ACA9A164AB345C8E08CD9353363EA51F277E6E37D9EA7E3`.

The R3 timeout evidence and the original and R3 seals matched.
55442 stayed stopped with the same control-file hash. Protected
5432 process and listener identities matched. Fresh readback remains
unverified. A fresh read-only R4 packet can be sealed offline as the
next step.

#### Eighth-session INFY fill readback R4 sealed offline for 55442 (16 December 2026)

Sealed `target/infy-rb4` with a short `H.ps1` owner entry and fresh
receipt paths. The R4 index includes the R3 timeout receipts and
the standalone readiness check that returned `YES_SELECTED`.

Offline checks matched the saved eighth-session fill for risk
revision 24, one open INFY unit, zero reservations and reserved
cash, 15 fills, 30 journal entries, and seven unchanged dated EOD
proofs. Preflight verified the read-only startup options. Owner
handoff and fresh database readback remain unverified.

- `target/infy-rb4/manifest.json` has SHA-256 `DAA39FE339ABCF1DEFD2B48A78C93953080146DBC6FEF227F26C1404D6E0EAAA` and pins 227 artifacts.
- `target/infy-rb4/offline-launch-04/launcher-start.json` has SHA-256 `992670115DD9830FCA70E9D29117C0034CA99555832119245160FFBF3FF090BA`.
- `target/infy-rb4/offline-launch-04/launcher-exit.json` has SHA-256 `C9B2133B973B1AC6054AF677A66FE2F4686894DB8C37458DB54E67A828539B21`.
- `target/infy-eighth-session-fill-readback-r4-offline-verification.json` has SHA-256 `519473AE832F90CF23FAEEF8B4FE99E68657C1E7F8D502D28ABA44177771E043`.

Both seal-only receipts matched the launcher output. The original
and predecessor packet snapshots and all 4,791 inherited evidence
pins matched. The R4 evidence index covers 4,841 files. 55442 stayed
stopped with the same control-file hash, and protected 5432 process
and listener identities matched.

#### Eighth-session INFY fill readback R4 owner handoff verified (16 December 2026)

The R4 entry and dispatch markers matched. Both saved launcher
receipts matched the owner’s console hashes and bound the manifest
and recorder process. The launcher recorded `OWNER_HANDOFF_VERIFIED`
and exit code 0 after one `VerifySealOnly` recorder run. The execution
receipt directories were empty. Fresh database readback remains
unverified.

- `target/infy-rb4/owner-handoff-04/launcher-start.json` has SHA-256 `A3CB76876124819E1A3F3ADA05463595FC51ADD8E09EA41C83E3B730213BC5D1`.
- `target/infy-rb4/owner-handoff-04/launcher-exit.json` has SHA-256 `2FFB25CCC0F02CD5C9D09181E0941CE2E061EEECFF0720A911AE320D9DB4ACF1`.
- `target/infy-eighth-session-fill-readback-r4-owner-handoff-verification.json` has SHA-256 `9EF1AB27CBFACB7678B860549F66BC233FE9565D8D83117E4E18AA9F3B26CD76`.

Both offline seal receipts, 227 manifest artifacts, all 4,841 indexed
files, and the predecessor packet snapshots matched. 55442 stayed
stopped with its baseline control-file hash. Protected 5432 process
and listener identities matched. The next execution step requires
approval for one read-only restart on 55442.

#### Eighth-session INFY fill readback R4 verified on 55442 (16 December 2026)

Both saved execution launcher receipts and both recorder receipts
verified. The pasted console output supplied the launcher start and
recorder exit hashes. The saved launcher exit linked both recorder
receipts and recorded `COMPLETE` with exit code 0.

One restart verified read-only server defaults and a read-only
transaction. The single JDBC connection closed with zero open
connections. Revision 24, one open INFY unit, zero reservations and
reserved cash, 15 fills, 30 journal entries, and seven unchanged
dated EOD proofs matched the sealed expectations. The INFY fill
reservation was consumed.

- `target/infy-rb4/launch-04/launcher-start.json` has SHA-256 `983E9290487455708FFF7B1910507DD6E9F3A61EC4C7709A6B5877FE8134F270`.
- `target/infy-rb4/launch-04/launcher-exit.json` has SHA-256 `C37320839354F657BA64E9F8D57B2BDE3ADD8BCD9501702C93AB4B724E94D595`.
- `target/infy-eighth-session-fill-readback-r4-execute-verification.json` has SHA-256 `9993B97371B24B8E458AA21C5B70AADEC9D7C14719389ADE5317119368AE108D`.

The recorded postmaster log confirmed a clean shutdown after one
startup, workflow, and shutdown attempt. Passive metadata confirmed
55442 was stopped under the same system identifier with control-file
SHA-256 `3120158091911AE8EA6F77DAACD3F52C621A78083734BC7E3078B03BCD0FD188`.
Protected 5432 process and listener identities, original packet
snapshots, and all 4,841 indexed evidence files matched. The run
recorded zero SQL writes, retries, Kite calls, or ticket polls.
Live trading stayed disabled.

#### Eighth-session synthetic INFY exit packet sealed offline for 55442 (16 December 2026)

Sealed `target/infy-s8-exit` with a dedicated `H.ps1` owner entry
and fresh receipt paths. The packet pins the verified R4 readback
of risk revision 24 and one open INFY unit.

The offline rehearsal matched the saved ledger before applying a
reducing-only synthetic sell of one unit at 100 with a charge of 1.
The EOD observation was at `2026-12-08T09:40:00Z` and the fill was
one second later. The rehearsal reached revision 25, 16 fills,
32 journal entries, and a flat reconciled ledger with zero reserve.
All seven dated EOD proofs and their ledger revisions matched.
The independent reader verified the projected result. Offline tests
also verified rollback and duplicate rejection.

- `target/infy-s8-exit/manifest.json` has SHA-256 `9D90060CB126347A255D180151FAB619BE01A8366045339DBE383B9E252B70A5` and pins 242 artifacts.
- `target/infy-s8-exit/offline-launch-01/launcher-start.json` has SHA-256 `BEBC70790171C652426179768EC5A80A895B759DDFEF8DBD76CDE75E2BD05BF7`.
- `target/infy-s8-exit/offline-launch-01/launcher-exit.json` has SHA-256 `09136FAD36D894193962CA72CFCD29969EB172EC78D866D21874CF5C55B7BF3B`.
- `target/infy-eighth-session-exit-offline-verification.json` has SHA-256 `758851657E3E5B73E4B98479D955074B9D7A040E5EB984CDE65F34FE748D6645`.

Both seal-only receipts matched the launcher output. Preflight
verified the startup options and fresh run path. All 4,892 indexed
files and original packet snapshots matched. 55442 stayed stopped
with its post-R4 control-file hash, and protected 5432 process and
listener identities matched. Owner handoff and durable exit remain
unverified. The checks used zero database starts, JDBC connections,
SQL writes, retries, Kite calls, or ticket polls.

#### Eighth-session synthetic INFY exit owner handoff receipts missing (16 December 2026)

The owner reported one `VerifyOwnerHandoff` attempt. Both saved
handoff receipts were absent from `owner-handoff-01`, and the launch,
recorder, and run directories were empty. A passive process snapshot
found no active process for the exit packet. Handoff and durable
exit remain unverified.

The seal-only receipts, 242 manifest artifacts, all 4,892 indexed
evidence files, and the original and predecessor packet snapshots
matched. 55442 stayed stopped with the post-R4 control-file hash
and protected 5432 process and listener identities matched.

`target/infy-eighth-session-exit-owner-handoff-observation.json`
has SHA-256 `433BB797951873C6D9EAA0FB20242B3C935B915D919AE7E89364E6679F8C4EF8`. The next check uses the entry and launcher
lines or the fixed error from the original owner console.

#### Eighth-session synthetic INFY exit handoff absent from both histories (16 December 2026)

The owner returned `INFY_EIGHTH_SESSION_EXIT_HANDOFF_HISTORY` with
`Session=NO_MATCH` and `Saved=NO_MATCH`. Both seal-match fields were
null. The handoff and execution receipt directories were empty.
Owner handoff and durable exit remain unverified.

The manifest, all 242 sealed artifacts, both offline receipts, and
the prior evidence index matched. Passive metadata confirmed 55442
was stopped with its baseline control-file hash. Protected 5432
process and listener identities matched.

The next step is to seal a fresh R2 exit packet offline with a short
owner entry and new receipt paths. Preserve the original packet and
stop after verifying both seal-only receipts.

#### Eighth-session synthetic INFY exit R2 sealed offline for 55442 (16 December 2026)

Sealed R2 under `target/infy-x2`. The short owner handoff entry is
`H.ps1`. R2 has separate paths for seal-only, handoff, execution,
recorder, and run evidence. The original packet and its receipts
remain available.

The offline rehearsal and independent reader matched the revision
24 baseline and verified a reducing-only synthetic exit at revision
25. The result had 16 fills, 32 journal entries, and a flat,
reconciled ledger with zero open units and zero reserve. All seven
dated EOD proof hashes and ledger revisions matched.

- Manifest SHA-256 is `C5DB1D702F46AAC3C5D73E73A9E7A9A0F901327A89B1079275B3ED8196AC6685`. It pins 242 artifacts.
- `offline-launch-02/launcher-start.json` SHA-256 is `B58AF0638BF2F1C9387CDF16F12C99D838B34113434B7FEE91340A8DC371C787`.
- `offline-launch-02/launcher-exit.json` SHA-256 is `412C85A6A6C3DF572C171F7FA69CF72B23564036E56A97AE2D68E3E10148130D`.
- `target/infy-eighth-session-exit-r2-offline-verification.json` SHA-256 is `D3617AAFE303E9E6CAD8D7393F439AA2E3472C745B1394824E969162AD9E5727`.

Preflight verified the startup options and fresh run root. The
two seal-only receipts matched the launcher output and each other.
The evidence audit matched all 4,943 pins and nine packet snapshots,
including the original exit packet. The audit matched 13 historical
PowerShell pins against byte-identical files in the pinned runtime.
55442 stayed stopped with the same control-file hash. Protected
5432 processes and listeners
matched before and after sealing. Owner handoff and durable exit
remain unverified. The checks used zero database starts, JDBC
connections, SQL writes, retries, Kite calls, or ticket polls.

#### Eighth-session synthetic INFY exit R2 owner handoff unverified (16 December 2026)

The owner reported one R2 handoff attempt. Both expected saved
receipts were absent from `owner-handoff-02`. The handoff and
durable exit remain unverified.

The R2 seal-only receipts, the original packet, and prior evidence
matched. 55442 stayed stopped with the same control-file hash and
protected 5432 process and listener identities matched. The R2
execution paths remain empty. The original console's entry and launcher
lines or fixed error are the next evidence to check.

`target/infy-eighth-session-exit-r2-owner-handoff-verification.json` has SHA-256 `04884550B2385DAD3508284681300DB5C291D36FF31756FA3E4F515C4325E00F`.

#### Eighth-session synthetic INFY exit R2 handoff absent from both histories (16 December 2026)

The owner's `INFY_EIGHTH_SESSION_EXIT_R2_HANDOFF_HISTORY` check returned
`Session=NO_MATCH` and `Saved=NO_MATCH` for the exact published command.
Both saved handoff receipts were absent, and the execution, recorder,
and run paths were empty. The handoff and durable exit remain unverified.

The original and R2 manifest hashes and the saved receipt audit
matched. 55442 stayed stopped with the same control-file hash.
The protected 5432 process and listener identities matched.

The next step is a standalone console probe that invokes the pinned
PowerShell and prints a fixed marker. It checks command delivery in the
owner console without dispatching the R2 handoff or opening a database
connection.

#### Eighth-session synthetic INFY exit R2 owner console probe observed (16 December 2026)

The owner saw `INFY_EIGHTH_SESSION_EXIT_R2_CONSOLE_PROBE`. The pinned
PowerShell started in the owner console and printed its `-Command`
marker. The R2 handoff and durable exit remain unverified.

Prepared the standalone `-File` probe at `target/infy-x2-args.ps1`
outside both sealed packets. Its SHA-256 is
`248D966A61983F08E830A16E84524595CF5AFF8E0B6351D5DB1C76A70FCF5774`.
The local smoke check confirmed the manifest argument and pinned
PowerShell image. The owner-console `-File` check is pending.
The probe only reports the argument, image, and console metadata.

55442 stayed stopped with the same control-file hash. Protected
5432 process and listener identities matched. The original packet,
R2 seal, and prior evidence were preserved.

#### Eighth-session synthetic INFY exit R2 owner `-File` probe passed (16 December 2026)

The owner saw `INFY_EIGHTH_SESSION_EXIT_R2_FILE_CHECK_ENTRY` and the
result reported `PASS`. The manifest argument and pinned PowerShell
image matched. The owner session was interactive, console streams
were unredirected, and execution policy was `RemoteSigned`.

The probe passed in the owner console. The R2 handoff and durable
exit remain unverified. Both handoff receipts were absent and the
execution paths were empty. The original packet, R2 seal and offline
receipts, and prior audit evidence matched. 55442 remained stopped
with the same control-file hash and protected 5432 identities matched.

The next safe step is to seal a fresh R3 packet offline with separate
receipt paths. For a future owner handoff, the console command should
print markers before invoking pinned PowerShell and after it returns.
Keep separate markers for script entry, dispatch, and the two saved
receipts. Stop after offline preflight and seal-only verification.

#### Eighth-session synthetic INFY exit R3 sealed offline for 55442 (16 December 2026)

Sealed a separate R3 packet under `target/infy-x3`. It has new paths for
seal-only, handoff, execution, recorder, and run evidence. The outer
owner entry `O.ps1` prints a marker immediately before spawning pinned
PowerShell and a return marker with the result. Offline checks
verified the marker order and the fixed handoff route. If the child
stalls, the return marker waits for it to exit.

The offline rehearsal and independent reader matched the revision 24
baseline and verified the reducing-only projection at revision 25,
with 16 fills, 32 journal entries, and a flat, reconciled ledger with
zero reserve. All seven dated EOD proof hashes and ledger revisions
matched.

- Manifest SHA-256 is `9D10CE4936C36BCC533F01378E8FF8E48154ED5AB36CE6E4F43AF835C34D665F`. It pins 245 artifacts.
- `offline-launch-03/launcher-start.json` SHA-256 is `B50A6FE9DCD32F489DFF16098027C2463FB2E6ABBA7342486E053302E14E64E4`.
- `offline-launch-03/launcher-exit.json` SHA-256 is `563F171CC697987194B7D19BF6AB43B1FF90F6C2121817C39418E4355FC45A4C`.
- `target/infy-eighth-session-exit-r3-offline-verification.json` SHA-256 is `BC7953584AC2EA49199E05FB1CF071D7F2308C3F06FE4E4F7A2A43FBEDA8C497`.

Both R3 seal-only receipts matched the launcher output and each other.
Preflight verified the startup options and new run root. The audit
matched all 4,995 evidence pins and ten preserved packet snapshots,
including the original and R2 exit packets. 55442 stayed stopped with
the same control-file hash. The protected 5432 processes and listeners
matched. R3 owner handoff and durable exit remain unverified.

#### Eighth-session synthetic INFY exit R3 owner handoff blocked before entry (16 December 2026)

PowerShell refused to load the R3 owner entry `O.ps1` and reported
`PSSecurityException` with error ID `UnauthorizedAccess`. This was a
shell-level rejection before the script's first marker. The console
edition and effective policy scope remain unverified.

Both expected saved handoff receipts were absent from `owner-handoff-03`.
The execution, recorder, and run paths were empty. The R3 owner
handoff and durable exit remain unverified.

The R3 seal-only receipts, original and R2 packets, and all 4,995
prior evidence pins matched. 55442 stayed stopped with the same
control-file hash and protected 5432 identities matched.

`target/infy-eighth-session-exit-r3-owner-handoff-verification.json` has SHA-256 `E43A3E9D7BECDEEE457900B782CD95CA2C2B0C31E34686ABD14750EAC7343E13`.

#### Eighth-session synthetic INFY exit R3 owner-console policy check requested (16 December 2026)

Requested `INFY_EIGHTH_SESSION_EXIT_R3_OWNER_CONSOLE_POLICY` from the
same idle console that refused to load `O.ps1`. The inline check reads
PowerShell edition and version, the effective execution policy, and
the policy at each scope. The owner-console result is pending.

Compare the reported edition and effective policy with the R3 outer
entry's `Core` and `RemoteSigned` requirements. Use the scope output
to document the source of any mismatch before choosing a future
owner entry.

The R3 handoff and durable exit remain unverified. The original, R2,
and R3 seals and the prior evidence pins checked for this update
matched. 55442 stayed stopped with the same control-file hash and
protected 5432 identities matched.

#### Eighth-session synthetic INFY exit R3 owner-console policy mismatch confirmed (16 December 2026)

The owner returned `INFY_EIGHTH_SESSION_EXIT_R3_OWNER_CONSOLE_POLICY`
from the console that refused to load `O.ps1`. It reported edition
`Desktop`, version `5.1.26100.10248`, and effective policy `Restricted`.
The five displayed scopes `MachinePolicy`, `UserPolicy`, `Process`,
`CurrentUser`, and `LocalMachine` each reported `Undefined`.

The observed edition and policy differ from the sealed R3 entry's
`Core` and `RemoteSigned` requirements. The R3 owner handoff and
durable exit remain unverified. The handoff, execution, recorder,
and run paths were empty.

The next safe step is to run only the read-only policy check in an
already available non-elevated PowerShell Core console. Confirm it
already reports `Core` and `RemoteSigned` before considering any
future handoff.

The original, R2, and R3 seals, R3 seal-only receipts, and prior
evidence pins checked for this update matched. 55442 stayed stopped
with the same control-file hash and protected 5432 identities matched.

#### Eighth-session synthetic INFY exit owner Core console confirmed (16 December 2026)

The owner reported edition `Core` and effective policy `RemoteSigned`
from the candidate owner console. Those values match the edition and
policy requirements in the sealed R3 outer entry. The previous
Desktop console rejection and the new console check are both recorded.

R3 still has no saved owner handoff receipts. The handoff and durable
exit remain unverified. The original, R2, and R3 seals, R3 seal-only
receipts, and checked prior evidence matched. 55442 stayed stopped
with the same control-file hash and protected 5432 identities matched.

The next safe step is to prepare a fresh R4 offline with separate
receipt paths and keep the PowerShell start and return markers. Verify
both R4 seal-only receipts and stop before owner handoff.

#### Eighth-session synthetic INFY exit R4 sealed offline for 55442 (16 December 2026)

Sealed a separate R4 packet under `target/infy-x4`. It has new paths for
seal-only, handoff, execution, recorder, and run evidence. The outer
owner entry `O.ps1` prints a marker immediately before spawning pinned
PowerShell and a return marker with the result. Offline checks
verified the marker order and the fixed handoff route. If the child
stalls, the return marker waits for it to exit.

The offline rehearsal and independent reader matched the revision 24
baseline and verified the reducing-only projection at revision 25,
with 16 fills, 32 journal entries, and a flat, reconciled ledger with
zero reserve. All seven dated EOD proof hashes and ledger revisions
matched.

- Manifest SHA-256 is `6226C0C876C32DB0DB9A25958E65BB4EC8B0312F6A5D0B17FDEDCE2AB15D23C4`. It pins 245 artifacts.
- `offline-launch-04/launcher-start.json` SHA-256 is `8D6640C7D27C4ED9963DCD1B039B120C1FAB3DF93CB43B15422CB988BA0AC01E`.
- `offline-launch-04/launcher-exit.json` SHA-256 is `7CC1F85EC8EDDA1C9C3F7E7188D94727FFFC212776625178870B420ED1D0E3AB`.
- `target/infy-eighth-session-exit-r4-offline-verification.json` SHA-256 is `4F95FFD4830BD1C0BCFEB26E3E42155EDECC1E86BE2ACF013B0F39427AAFD914`.

Both R4 seal-only receipts matched the launcher output and each other.
Preflight verified the startup options and new run root. The audit
matched all 5,049 evidence pins and eleven preserved packet snapshots,
including the original, R2, and R3 exit packets. 55442 stayed stopped with
the same control-file hash. The protected 5432 processes and listeners
matched. R4 owner handoff and durable exit remain unverified.

#### Eighth-session synthetic INFY exit R4 owner handoff blocked before entry (16 December 2026)

PowerShell refused to load the R4 owner entry `O.ps1` and reported
`PSSecurityException` with error ID `UnauthorizedAccess`. The rejection
occurred before the script's first marker. The edition and policy of
the console that rejected R4 remain unconfirmed.

Both expected saved handoff receipts were absent from `owner-handoff-04`.
The execution, recorder, and run paths were empty. The R4 owner
handoff and durable exit remain unverified.

The R4 seal-only receipts, original, R2, and R3 packets, and all 5,049
evidence pins matched. 55442 stayed stopped with the same control-file
hash and protected 5432 identities matched.

`target/infy-eighth-session-exit-r4-owner-handoff-verification.json` has SHA-256 `B08C8BF8DF26209014093F13FD2FFA052A9FACDACC5DDC53E9F9C15186EBE8D9`.

#### Eighth-session synthetic INFY exit R4 owner-console policy check requested (16 December 2026)

Requested `INFY_EIGHTH_SESSION_EXIT_R4_OWNER_CONSOLE_POLICY` from the
exact console window that refused to load R4's `O.ps1`. The inline
check reads edition, version, effective execution policy, and scope
values. The result for the blocked console is pending.

Compare that console's values with the sealed entry requirements
`Core` and `RemoteSigned`. If both match, inspect the script-loading
metadata read-only before considering any later handoff.

The R4 handoff and durable exit remain unverified. The original, R2,
R3, and R4 seals and the checked receipt and evidence digests matched.
55442 stayed stopped with the same control-file hash and protected
5432 identities matched.

#### Eighth-session synthetic INFY exit R4 owner-console policy mismatch confirmed (16 December 2026)

The exact console window that rejected R4's `O.ps1` reported `Desktop`,
PowerShell `5.1.26100.10248`, and effective policy `Restricted` under
`INFY_EIGHTH_SESSION_EXIT_R4_OWNER_CONSOLE_POLICY`. The five displayed
scopes `MachinePolicy`, `UserPolicy`, `Process`, `CurrentUser`, and
`LocalMachine` each reported `Undefined`.

Those values differ from the sealed entry's `Core` and `RemoteSigned`
requirements. Both R4 handoff receipts were absent and the execution
paths were empty. The owner handoff and durable exit remain unverified.

The next safe step is `INFY_EIGHTH_SESSION_EXIT_OWNER_CONSOLE_IDENTITY`,
a read-only check in the intended non-elevated owner console. Record its
PID, process start time, edition, and effective policy, and keep that
console open. Any later authorized owner command can verify those
values in the same PowerShell process before loading a script.

The original, R2, R3, and R4 seals, R4 seal-only receipts, and the
checked evidence matched. 55442 stayed stopped with the same control
file hash and protected 5432 identities matched.

#### Eighth-session synthetic INFY exit owner console identity result pending process details (16 December 2026)

The owner reported `Core` and `RemoteSigned` from the console identity
check and said the same window remains open. Both values match the
sealed entry's console requirements. The `PID` and `StartUtcTicks`
fields from that output are pending.

The next safe step is to capture those two fields from the existing
`INFY_EIGHTH_SESSION_EXIT_OWNER_CONSOLE_IDENTITY` output. They can bind
any later authorized owner command to the same process before a script
loads.

Both R4 handoff receipts were absent. The handoff and durable exit
remain unverified. The original, R2, R3, and R4 seals, R4 offline
receipts, and checked evidence matched. 55442 stayed stopped with the
same control-file hash, and protected 5432 identities matched.

#### Eighth-session synthetic INFY exit owner identity result identifies Desktop console (16 December 2026)

The owner's `INFY_EIGHTH_SESSION_EXIT_OWNER_CONSOLE_IDENTITY` JSON
identified PID `22472`, UTC start ticks `639329871693170390`, edition
`Desktop`, and effective policy `Restricted`. The owner reported the
window remained open. The workspace process lookup returned
`UNAVAILABLE`, so the identity values come from the owner output.

The supplied PID and start time belong to the reported Desktop
console. The earlier `Core` and `RemoteSigned` report remains a
separate observation. The next safe step is to capture the complete
read-only identity JSON from the intended, already-open Core owner
console and keep that window open for any later authorization.

The R4 handoff receipts were absent and the exit remains unverified.
The original, R2, R3, and R4 seals, R4 offline receipts, and checked
evidence matched. 55442 stayed stopped with the same control-file
hash, and protected 5432 identities matched.

#### Eighth-session synthetic INFY exit Core console reported open with blank identity fields (16 December 2026)

The owner reported that the `Core` and `RemoteSigned` console remains
open. The supplied `PID` and `StartUtcTicks` fields were blank, so
that process identity remains pending. The prior Desktop PID `22472`
is tracked separately.

The next safe step is the inline read-only check in the intended Core
window. It checks edition and policy and prints the current process
ID and UTC start ticks as two plain-text lines. Keep that window open
and capture the two values.

The R4 handoff and durable exit remain unverified. 55442 stayed
stopped with the same control-file hash. Protected 5432 identities,
the original, R2, R3, and R4 seals, and checked evidence matched.

#### Eighth-session synthetic INFY exit owner console identity guard reported mismatch (16 December 2026)

The owner reported `OWNER_CONSOLE_MISMATCH` from the guarded
process-identity check, with `PID` and `StartUtcTicks` blank. The
prompt that evaluated the check failed the `Core` edition or
`RemoteSigned` policy requirement. The reported open Core window's
process identity remains pending.

The next safe step is one read-only snapshot from the intended
owner prompt that reports process name, PID, UTC process start ticks,
edition, and effective policy together. Use that prompt for any
later authorized action only after those values identify the
compatible console.

The R4 handoff and durable exit remain unverified. 55442 stayed
stopped with the same control-file hash. Protected 5432 identities,
the original, R2, R3, and R4 seals, and checked evidence matched.

#### Eighth-session synthetic INFY exit console snapshot confirms Windows PowerShell (16 December 2026)

The read-only owner snapshot reported process `powershell`, PID
`22472`, UTC start ticks `639329871693170390`, edition `Desktop`,
and effective policy `Restricted`. The process ID and start time
match the earlier Desktop identity reported by the owner.

Select a separate already-open, non-elevated PowerShell 7 console
for the next read-only check. Its snapshot should report a distinct
process ID, process name `pwsh`, edition `Core`, and effective policy
`RemoteSigned`. If a separate Core console is unavailable, pause at
this checkpoint.

Both R4 handoff receipts remain absent, and the handoff and durable
exit remain unverified. 55442 stayed stopped with the same control
file hash. Protected 5432 and the original, R2, R3, R4, and prior
evidence checked for this update matched.

#### Eighth-session synthetic INFY exit separate PowerShell Core snapshot reported (16 December 2026)

The owner reported a read-only snapshot with process name `pwsh`,
edition `Core`, effective policy `RemoteSigned`, and a PID different
from Desktop PID `22472`. The report matches the R4 edition and policy
requirements. The numeric `Id` and `StartUtcTicks` from the snapshot
remain pending.

The next safe step is to capture `Id` and `StartUtcTicks` from the
already printed snapshot and keep the Core window open. These values
can bind a later authorized command to that same process.

The R4 handoff and durable exit remain unverified. The handoff and
execution directories were empty. 55442 stayed stopped with the same
control-file hash, and protected 5432, the original, R2, R3, R4, and
the checked evidence matched.

#### Eighth-session synthetic INFY exit Core console identity remains local (16 December 2026)

The owner reported that the same Core window remains open and supplied
`[PID]` and `[ticks]` as placeholders. The numeric process identity
remains pending. The R4 handoff and durable exit remain unverified.

The next safe step is to capture PID and UTC start ticks in the
process-local `InfyEighthExitExpectedConsole` PowerShell variable in
the intended `pwsh` window. The inline check requires `Core` and
`RemoteSigned` before storing the identity and prints a fixed readiness
marker. Any later authorized command can compare that stored identity
with the current process before loading a handoff script.

55442 stayed stopped with the same control-file hash. Protected 5432,
the original, R2, R3, and R4 seals, and checked evidence matched.

#### Eighth-session synthetic INFY exit owner console binding report conflicted (16 December 2026)

The owner reported `INFY_EIGHTH_SESSION_EXIT_OWNER_CONSOLE_READY` and
included `OWNER_CONSOLE_MISMATCH` in the same message. The window was
reported open. The console binding remains unverified.

The next safe step is `INFY_EIGHTH_SESSION_EXIT_OWNER_CONSOLE_BINDING_CHECK`
in that window. This read-only snapshot compares the stored identity
with the current PowerShell process, edition, and policy and prints
one binding status. `MATCH` is the expected result before considering
any later handoff.

R4's saved handoff receipts and runtime artifacts remain absent. The
handoff and durable exit remain unverified. 55442 stayed stopped and
protected 5432, the original, R2, R3, R4, and checked evidence matched.

#### Eighth-session synthetic INFY exit owner binding JSON confirms console mismatch (16 December 2026)

The owner described `BindingStatus=MATCH` and supplied the
`INFY_EIGHTH_SESSION_EXIT_OWNER_CONSOLE_BINDING_CHECK` JSON. The JSON
reported `powershell`, edition `Desktop`, effective policy `Restricted`,
and `BindingStatus=CONSOLE_MISMATCH`. The compatible console binding
remains unverified.

Pause handoff preparation at this checkpoint. The next evidence must
come from the distinct, already-open `pwsh` owner console itself. Its
complete binding JSON should report `Core`, `RemoteSigned`, and `MATCH`.
Preserve the existing packets and receipts while that result is pending.

R4 still has no saved handoff receipts or runtime records, and the
exit remains unverified. 55442 stayed stopped with the same control-file
hash. Protected 5432, the original, R2, R3, R4, and checked evidence
matched.

#### Eighth-session synthetic INFY exit compatible owner console binding reported (16 December 2026)

The owner reported `pwsh`, `Core`, `RemoteSigned`, and `MATCH` from
the Core window's binding check and said the same window remains open.
The reported result applies to the console identity check. The R4
owner handoff and durable exit remain unverified.

The next safe step is to seal a fresh R5 packet offline with separate
receipt paths and PowerShell start and return markers. Prepare a future
owner command that checks the existing process-local binding inline
before loading any script. Stop after verifying both seal-only
receipts.

The R4 handoff and execution paths were empty. 55442 stayed stopped
with the same control-file hash. Protected 5432, the original, R2,
R3, R4, and prior evidence checked for this update matched.

#### Eighth-session synthetic INFY exit R5 sealed offline for 55442 (16 December 2026)

Sealed a separate R5 packet under `target/infy-x5`. It has new paths for
seal-only, handoff, execution, recorder, and run evidence. The sealed
`owner-handoff-command.txt` template checks the saved console binding
inline before loading `O.ps1`. `O.ps1` checks the binding again, then prints
PowerShell start and return markers. Offline tests verified the guard
and marker order without dispatching an owner handoff. If the child
stalls, the return marker waits for it to exit.

The offline rehearsal and independent reader matched the revision 24
baseline and verified the reducing-only projection at revision 25,
with 16 fills, 32 journal entries, and a flat, reconciled ledger with
zero reserve. All seven dated EOD proof hashes and ledger revisions
matched.

- Manifest SHA-256 is `FD38C3255B944C3373BDC622CC7E813CDB8CFB2F88DB6DE0A10CD6384B3BEE15`. It pins 248 artifacts.
- `offline-launch-05/launcher-start.json` SHA-256 is `340FF0854DCC9AD4C3AEE2308B45088268ECB00699A0029F8458E60F3F83F32B`.
- `offline-launch-05/launcher-exit.json` SHA-256 is `B66A1BF795060D6303150D4E300A365F4DEA884526B47D3E7CFCCFFCFB2E97E1`.
- `target/infy-eighth-session-exit-r5-offline-verification.json` SHA-256 is `26474F33BB0CF2E9DC2238EE67FCFE5D1ECECD9992A3A7ABED20292E8B3F5335`.

Both R5 seal-only receipts matched the launcher output and each other.
Preflight verified the startup options and new run root. The audit
matched all 5,103 evidence pins and twelve preserved packet snapshots,
including the original, R2, R3, and R4 exit packets. 55442 stayed stopped with
the same control-file hash. The protected 5432 processes and listeners
matched. R5 owner handoff and durable exit remain unverified.

#### Eighth-session synthetic INFY exit R5 owner handoff rejected by inline console check (16 December 2026)

The owner reported `INFY_EIGHTH_SESSION_EXIT_R5_INLINE_ENTRY_BEGIN`
followed by `INFY_EIGHTH_SESSION_EXIT_R5_INLINE_CONSOLE_REJECTED`. The
sealed inline command returns at that marker before dispatching
`O.ps1`. The marker gives the guard outcome and leaves the specific
failed check unresolved.

Both expected handoff receipts were absent from `owner-handoff-05`.
The execution, recorder, and run paths were empty. The R5 owner
handoff and durable exit remain unverified.

The R5 seal-only receipts, original and R2 through R4 packets, and
all 5,103 evidence pins matched. 55442 stayed stopped with the same
control-file hash, and protected 5432 identities matched.

`target/infy-eighth-session-exit-r5-owner-handoff-verification.json` has SHA-256 `8061CF5CD3A483EA18F766E820D682E8D8BCE0859B0F2132D75C319F5A28CDED`.

#### Eighth-session synthetic INFY exit R5 inline console diagnostic requested (16 December 2026)

Requested one read-only `INFY_EIGHTH_SESSION_EXIT_R5_INLINE_CONSOLE_DIAGNOSTIC`
result from the exact PowerShell window that printed the R5 rejection.
The check reads the current PowerShell image, edition, effective policy,
and saved local binding. It reports whether the stored PID and start
time match the current process without printing their raw values.

The next safe step is to classify the rejection from that JSON before
choosing any further action. The result is pending. The R5 handoff and
durable exit remain unverified.

55442 stayed stopped with the same control-file hash. Protected 5432
identities, the original and R2 through R5 seals, and the evidence
digests checked for this update matched.

#### Eighth-session synthetic INFY exit R5 diagnostic confirms Desktop console and absent binding (16 December 2026)

The owner supplied `INFY_EIGHTH_SESSION_EXIT_R5_INLINE_CONSOLE_DIAGNOSTIC`
with `Outcome=MISMATCH`, image `powershell.exe`, edition `Desktop`, and
effective policy `Restricted`. `BindingPresent`, `BindingFieldsPresent`,
`PidMatches`, and `StartUtcTicksMatch` were all `false`. This identifies
the console and binding conditions that failed at R5's inline gate.

Keep the handoff paused. The next safe step is to identify the separate,
already-open non-elevated `pwsh.exe` owner console and use the read-only
diagnostic in that window. The expected result is `Core`, `RemoteSigned`,
and `MATCH`. If the separate console is unavailable, stop at this
checkpoint with the packets sealed.

The R5 owner handoff and durable exit remain unverified. The R5 handoff
and execution directories were empty. 55442 stayed stopped with the same
control-file hash. Protected 5432, the original and R2 through R5 seals,
and the evidence checked for this update matched.

#### Eighth-session synthetic INFY exit R5 compatible console diagnostic reported (16 December 2026)

The owner reported `pwsh.exe`, `Core`, `RemoteSigned`, and `MATCH` from
the R5 console diagnostic in the separate owner window and said that
the same window remains open. This records the reported diagnostic.
Both R5 handoff receipts were absent, and the durable exit remains
unverified.

The next safe step is a fresh R6 offline seal with separate receipt
paths. Retain the inline process binding check before script loading
and the PowerShell start and return markers. Stop after verifying both
seal-only receipts.

55442 stayed stopped with the same control-file hash. Protected 5432
identities, the original and R2 through R5 packet seals, the R5 seal-only
receipts, and checked prior evidence matched.

#### Eighth-session synthetic INFY exit R6 sealed offline for 55442 (16 December 2026)

Sealed a separate R6 packet under `target/infy-x6`. It has new paths for
seal-only, handoff, execution, recorder, and run evidence. The sealed
`owner-handoff-command.txt` template checks the saved console binding
inline before loading `O.ps1`. `O.ps1` checks the binding again, then prints
PowerShell start and return markers. Offline tests verified the guard
and marker order without dispatching an owner handoff. If the child
stalls, the return marker waits for it to exit.

The offline rehearsal and independent reader matched the revision 24
baseline and verified the reducing-only projection at revision 25,
with 16 fills, 32 journal entries, and a flat, reconciled ledger with
zero reserve. All seven dated EOD proof hashes and ledger revisions
matched.

- Manifest SHA-256 is `979E11D00DA94CFB1CBD676D2BCFE6CA0C373BE733570BBC0CFE3A8610FE829C`. It pins 248 artifacts.
- `offline-launch-06/launcher-start.json` SHA-256 is `97F8E929233389F7A3337344248319EBE92BA2A060354A00FD5666E56C8384C5`.
- `offline-launch-06/launcher-exit.json` SHA-256 is `DE175CAB38AB966B91EEEA6F7D2106D2834B5E73A10E9CC676B7297F847BF65A`.
- `target/infy-eighth-session-exit-r6-offline-verification.json` SHA-256 is `0BECC19164777A86F673D3F713DF599E31CCC2494846E7751A9A8A181216AB3C`.

Both R6 seal-only receipts matched the launcher output and each other.
Preflight verified the startup options and new run root. The audit
matched all 5,160 evidence pins and thirteen preserved packet snapshots,
including the original and R2 through R5 exit packets. 55442 stayed stopped with
the same control-file hash. The protected 5432 processes and listeners
matched. R6 owner handoff and durable exit remain unverified.

#### Eighth-session synthetic INFY exit R6 owner handoff rejected by inline console check (16 December 2026)

The owner reported `INFY_EIGHTH_SESSION_EXIT_R6_INLINE_ENTRY_BEGIN`
followed by `INFY_EIGHTH_SESSION_EXIT_R6_INLINE_CONSOLE_REJECTED`.
The sealed inline block returns at that marker before loading `O.ps1`.
The marker leaves the specific failed console check unresolved.

Both expected handoff receipts were absent from `owner-handoff-06`.
The execution, recorder, and run paths were empty. The R6 owner
handoff and durable exit remain unverified.

The R6 seal-only receipts, original and R2 through R5 packets, and all
5,160 evidence pins matched. 55442 stayed stopped with the same
control-file hash, and protected 5432 identities matched.

`target/infy-eighth-session-exit-r6-owner-handoff-verification.json` has SHA-256 `1C69241C207E884DFD758A0A75AF3D803F26A71ABF27409EFA1CCF6521E1E6DA`.

#### Eighth-session synthetic INFY exit R6 inline console diagnostic requested (16 December 2026)

Requested one read-only `INFY_EIGHTH_SESSION_EXIT_R6_INLINE_CONSOLE_DIAGNOSTIC`
result from the exact PowerShell window that printed the R6 rejection.
The check reports the current image, edition, effective policy, and
whether the stored console identity matches the current process ID
and start time. The raw identity values stay local.

Classify the rejection from the JSON before choosing any further
action. The owner-console result is pending. The R6 handoff and
durable exit remain unverified.

55442 stayed stopped with the same control-file hash. Protected 5432,
the original and R2 through R6 seals, and the evidence checked for this
update matched.

#### Eighth-session synthetic INFY exit R6 diagnostic confirms Desktop console and absent binding (16 December 2026)

The owner supplied `INFY_EIGHTH_SESSION_EXIT_R6_INLINE_CONSOLE_DIAGNOSTIC`
with `Outcome=MISMATCH`, image `powershell.exe`, edition `Desktop`, and
effective policy `Restricted`. `BindingPresent`, `BindingFieldsPresent`,
`PidMatches`, and `StartUtcTicksMatch` were all `false`. Those values
identify the console and binding checks that failed at the inline gate.

Resolve the owner-console selection before preparing another packet.
Use only an already-open, non-elevated `pwsh.exe` window for the next
read-only diagnostic. The expected result is `Core`, `RemoteSigned`,
and `MATCH` in that same prompt. Keep the handoff paused if that console
is unavailable.

The R6 handoff and durable exit remain unverified. The handoff and run
paths were empty. 55442 stayed stopped with the same control-file hash.
Protected 5432, the original and R2 through R6 seals, and the evidence
checked for this update matched.

#### Eighth-session synthetic INFY exit R6 compatible console diagnostic reported (16 December 2026)

The owner reported `pwsh.exe`, `Core`, `RemoteSigned`, and `MATCH`
from the R6 diagnostic and said that the same owner console remains
open. This is a reported console match. Both R6 handoff receipts
remain absent, and the handoff and durable exit remain unverified.

The next safe step is to retain the complete diagnostic JSON from
that exact Core prompt and keep the window open. Use the JSON already
printed to capture the compatible binding before considering any
fresh packet or future owner command.

55442 stayed stopped with the same control-file hash. Protected 5432,
the original and R2 through R6 seals, the R6 seal-only receipts, and
the checked prior evidence matched.

#### Eighth-session synthetic INFY exit R6 matching Core console checks confirmed by owner (16 December 2026)

The owner confirmed that the R6 diagnostic JSON reports `pwsh.exe`,
`Core`, `RemoteSigned`, and `MATCH`, with both the PID and UTC
process start-time checks passing. The owner reported the same Core
window remains open. This records a console check only. The R6
handoff receipts remain absent and the durable exit is unverified.

The next safe step is to seal a fresh R7 packet offline with separate
receipt paths. Keep the inline process binding check and report the
image, edition, policy, and binding status before script loading.
Retain the PowerShell start and return markers. Stop after verifying
both seal-only receipts.

55442 stayed stopped with the same control-file hash. Protected 5432,
the original and R2 through R6 seals, R6 seal-only receipts, and
checked evidence matched.

#### Eighth-session synthetic INFY exit R7 sealed offline for 55442 (16 December 2026)

Sealed a separate R7 packet under `target/infy-x7`. It has new paths for
seal-only, handoff, execution, recorder, and run evidence. The sealed
`owner-handoff-command.txt` template checks the saved console binding
and prints image, edition, policy, and binding status before loading
`O.ps1`. `O.ps1` checks the binding again and prints PowerShell start and
return markers. Offline tests verified status ordering and fixed
output on acceptance and rejection. If the child stalls, the return
marker waits for it to exit.

The offline rehearsal and independent reader matched the revision 24
baseline and verified the reducing-only projection at revision 25,
with 16 fills, 32 journal entries, and a flat, reconciled ledger with
zero reserve. All seven dated EOD proof hashes and ledger revisions
matched.

- Manifest SHA-256 is `7FF640FAEBCB6AB0329696D46D06073BFE914D51D50DE204ED3A27B7F29FFAB4`. It pins 248 artifacts.
- `offline-launch-07/launcher-start.json` SHA-256 is `08D436037EB4457B177060C4B7D08449657ADFEF73CB64CFEE9ED92CA8FDF6E7`.
- `offline-launch-07/launcher-exit.json` SHA-256 is `C616A214E58694F43E8253EFAFF9ABF10812C03EF269340EFA30C0608600D276`.
- `target/infy-eighth-session-exit-r7-offline-verification.json` SHA-256 is `70DA90FE9B481DF7F000610E271F05599E16ED78849B7EC8C9549727CB87BD61`.

Both R7 seal-only receipts matched the launcher output and each other.
Preflight verified the startup options and new run root. The audit
matched all 5,217 evidence pins and fourteen preserved packet snapshots,
including the original and R2 through R6 exit packets. 55442 stayed stopped with
the same control-file hash. The protected 5432 processes and listeners
matched. R7 owner handoff and durable exit remain unverified.

#### Eighth-session synthetic INFY exit R7 owner handoff rejected in `Desktop` console (16 December 2026)

The owner reported `INFY_EIGHTH_SESSION_EXIT_R7_INLINE_STATUS` with
`powershell.exe`, `Desktop`, and `Restricted`. `BindingPresent`, `PidMatched`,
and `StartTicksMatched` were all false. The verdict was `REJECTED` and
the inline console rejection marker followed. The sealed inline gate
returns there before loading `O.ps1`.

Both expected handoff receipts were absent from `owner-handoff-07`.
The execution, recorder, and run paths were empty. The R7 owner
handoff and durable exit remain unverified.

The R7 seal-only receipts, original and R2 through R6 packets, and all
5,217 evidence pins matched. 55442 stayed stopped with the same
control-file hash, and protected 5432 identities matched.

`target/infy-eighth-session-exit-r7-owner-handoff-verification.json` has SHA-256 `0AF2882554AA2D30C0C2DCF860EFF7C36837828D1BB7BD993E000534288E1A5B`.

#### Eighth-session synthetic INFY exit R7 read-only Core console check requested (16 December 2026)

The R7 inline status already recorded the rejected prompt as
`powershell.exe`, `Desktop`, and `Restricted`, with no matching
binding. The next safe step is `INFY_EIGHTH_SESSION_EXIT_R7_OWNER_CONSOLE_CHECK`
in the intended, already-open non-elevated Core console.

The check reads the image, edition, policy, and both local binding
matches. For a match, it returns a fingerprint of the console process
ID and start time. The raw values stay local. Keep handoff preparation
paused while the Core result is pending.

Both R7 handoff receipts remain absent. The handoff and durable exit
remain unverified. 55442 stayed stopped with the same control-file hash.
Protected 5432, the original and R2 through R7 seals, and the checked
evidence matched.

#### Eighth-session synthetic INFY exit R7 console JSON reports Desktop mismatch (16 December 2026)

The owner described a Core match with a fingerprint. The supplied
`INFY_EIGHTH_SESSION_EXIT_R7_OWNER_CONSOLE_CHECK` JSON reports
`powershell.exe`, `Desktop`, `Restricted`, and `Outcome=MISMATCH`.
`BindingPresent`, `PidMatched`, and `StartTicksMatched` are false.
`ConsoleFingerprint` is null. A compatible console identity remains
unverified.

Pause handoff preparation. The next evidence is the complete check
JSON already printed by the intended separate Core window, with
`pwsh.exe`, `Core`, `RemoteSigned`, `MATCH`, and a fingerprint.
Keep R7 and its evidence sealed while that result is pending.

The handoff and durable exit remain unverified. 55442 stayed stopped
with the same control-file hash. Protected 5432, the original and
R2 through R7 seals, seal-only receipts, and checked evidence matched.

#### Eighth-session synthetic INFY exit R7 Core fingerprint reported (16 December 2026)

The owner reported `pwsh.exe`, `Core`, `RemoteSigned`, `MATCH`, and
a non-null fingerprint from the intended console, and said that
window remains open. The fingerprint value is pending.

The next safe step is to retain the complete matching JSON already
printed in the Core window and keep that window open. Its fingerprint
can identify the intended process before a later authorized owner
command loads any script.

Both R7 handoff receipts remain absent. The handoff and durable exit
remain unverified. 55442 stayed stopped with the same control-file
hash. Protected 5432, the original and R2 through R7 seals, R7 offline
receipts, and checked evidence matched.

#### Eighth-session synthetic INFY exit R7 fingerprint placeholder received (16 December 2026)

The owner reported `MATCH` and said the same Core window remains open.
The supplied `ConsoleFingerprint` field contained `[paste fingerprint]`.
The fingerprint value remains pending.

Keep the handoff paused. The next safe step is to copy the actual
64-character hexadecimal `ConsoleFingerprint` from the existing Core
output or share that complete JSON line.

The R7 handoff and durable exit remain unverified. 55442 stayed stopped
with the same control-file hash. Protected 5432, the original and R2
through R7 seals, R7 seal-only receipts, and checked evidence matched.

#### January readiness resumed and eighth-session INFY exit paused (16 December 2026)

Fetched `origin/develop` and verified `e4e60d2` is an ancestor of local
`develop`. The worktree was clean at `26537b7` and contained 182 local
commits beyond the remote, with zero remote-only commits. The history
required no merge. The local commits remain on `develop`.

The owner reported the Core window still open. The latest ConsoleFingerprint
field contains the literal placeholder `<paste actual 64-character value>`.
The console identity, R7 handoff and durable exit remain unverified.
Preserve the existing console output and retain the printed fingerprint
locally. Revisit it only if the exit addresses a named acceptance gap.
The original and R2–R7 manifest hashes and saved R7 handoff verification
report matched. Local metadata confirmed 55442 was shut down with no
listener, its pinned control-file hash matched, and the protected 5432
service and listener identities matched. No launch or policy change occurred.

The verified 10 December Zerodha response makes the licensed-data path the
next acquisition decision. Both frozen windows end 30 November 2026 IST.
Confirm coverage from 1 December 2025 across all 1,115 labels, including the
six-month window from 1 June 2026. Retain the existing authorization gate
while preparing and testing the production strategy-to-order boundary with
mocks. Any supplier communication or agreement requires the owner's
authorization.

#### Intraday signal to Java risk proposal verified offline (16 December 2026)

`IntradaySignalOrderCoordinator` connects a versioned domain signal to
the existing order application and Java risk services. It checks the
strategy ID and version, instrument, signal age and emergency stop against
the Java-owned eligibility boundary. The profile provides the authorized
side, quantity cap, notional cap and explicit limit price. The resulting
proposal is a regular intraday LIMIT order with DAY validity. This order
shape is exercised with mock terms pending actual broker/account clearance.
The existing order service retains one order per signal key and rejects
changed order terms. The coordinator checks scope before proposing and
rechecks halt and freshness before requesting risk evaluation.

Offline Maven on the existing Windows JDK ran 46 unit tests across the
coordinator, strategy replay and architecture, signal contract, intraday
candidate sizing, historical continuity and data-use policy. All passed,
including the verified no-dispatch path and the fail-closed historical
acquisition checks. The tests used in-memory data and mocks without DB
startup or broker calls.

Production still requires a schema-validated ingress with immutable
strategy-version provenance, durable linkage among the signal,
qualification and order, genuine eligibility and risk review, and an
explicitly reviewed candidate source. The coordinator has no production
registration. Keep PAPER, live disabled and the emergency stop set.

## Session update format

Completed | Verified result | Current blocker | Next action

Update this file when the active milestone advances. Do not claim application
startup, database connectivity or genuine authentication from source review.

