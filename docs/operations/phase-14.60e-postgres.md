# Phase 14.60E manual PostgreSQL connectivity packet

Owner approved `PHASE-14.60E-OWNER-MANUAL-55434-01` in this session on2026-11-28.
Execution results remain pending. No new automated startup runner is proposed.
This replaces the automated startup route for this attempt. It does not authorize
the separate disposable database package.

## Exact diagnosis, 2026-11-28

The C runner/module bytes remain unchanged. Their SHA-256 values are respectively
`BE619378DA069D83FF59F4899834FA9DCBAA16315F7AEAE48D6E5712D42E0A65` and
`49FB440A88EA5A43FB88FFAE461C9552739800CE53245FF63C73E1D50D281B19`.

Read-only extraction/invocation of the unchanged `ValidatePreflight` predicates
passed in E. Only automatic script-path variables were bound to the original
protected paths because extracted functions have no script-file context. The
runner's top-level try/execution/evidence-writing block was excluded. This is a
fresh safety-gate check, not a claim that the full old runner passed.

The old `-PreflightOnly` writes a fixed `preflight-result-final.json` using
`WritePrivate -> NewPrivateFile -> FileMode.CreateNew`. That file already exists
from C, timestamp `2026-11-28T08:03:13.7916908Z`, SHA-256
`DDF2579CE5999700BF1DBE623E889B09745CB10A4B5A7E661D272D7A98FFF64C`.
CreateNew rejects an existing file. The outer catch masks the exception as
`OPERATION_FAILED`. This evidence-wrapper collision explains the repeated
preflight failure; do not delete/overwrite the historical result to make it pass.
No failing mandatory safety predicate was observed in E's direct check.

The D inert descendant test failures remain failed checks. An isolated probe
passed, but their full-suite timing failure is unresolved. The manual route
does not use that process/pipe wrapper. It retains the mandatory safety checks.

Read-only `pg_controldata` at `2026-11-28T09:01:28Z` independently reported
system identifier `7703302551191064340`, state `shut down`, checksum version 1.
This is an E stopped-control-file observation, not authenticated connectivity.

## Approval binding

Proposed approval: **`PHASE-14.60E-OWNER-MANUAL-55434-01`**. Approval permits
exactly one owner-operated startup, one password-prompted read-only connection,
and at most one identity-verified fast shutdown. No startup retry or alternative
automated runner is included.

| Binding | Exact value |
| --- | --- |
| Owner | Non-elevated SID `S-1-5-21-3594510421-3482233528-791799643-1001` |
| Binaries | Existing `C:/Program Files/PostgreSQL/18/bin`, version 18.6 |
| Data | `C:/Users/Chandram K/AppData/Local/KiteLocalDevelopment/postgres18-55434/data` |
| Endpoint / identity | `127.0.0.1:55434`, system ID `7703302551191064340` |
| Database / role | Existing `postgres` / `phase1456_cluster_admin` |
| Fresh evidence | `C:/Users/Chandram K/AppData/Local/KiteLocalDevelopment/postgres18-55434/evidence/phase-14.60e-manual-01` |
| SQL | Existing C single fixed SQL literal, SHA-256 `D3A7EE5D5A2ABC23E5F575EB23B6FE8CC0BB60A612FA1C0C412E620BB71DA45E` |
| Deadline | Owner-supervised 300 seconds total; start 60 s; password entry 120 s; query/client at most 150 s; shutdown 60 s; stop input/SQL before cleanup budget is exhausted |

Installed binary SHA-256 pins:

| Binary | SHA-256 |
| --- | --- |
| `pg_ctl.exe` | `329DACA106CAB8F02ABE15B3A2EA9D833C60F94995D57A54161C218A940F9193` |
| `postgres.exe` | `8B8BF5D400487159E3E117053D3F5A89FAD0C740B310A3AC69E5720CE4F818E1` |
| `psql.exe` | `FDE952534F520909C02DB04675588ECB1DA8D618B6E5C93E106F42A752DAF720` |
| `pg_controldata.exe` | `F82B31E5CB116BB7BB4EF1594F1D65F70C4111BA045D646C96AF08B500987EE6` |

Immediately before execution repeat the read-only safety predicates: owner and
non-elevation, private ACLs/ancestry/no reparse points, zero PG/environment
overrides without displaying their values, unchanged initializer/manifests and
775 support pins, reviewed stopped pg_control hash, no target PID/process/TCP
row, fresh evidence directory, and protected 5432 service/historical cluster
snapshot. These are mandatory; the old fixed result-file write is not a safety
predicate. Never edit old manifests, evidence or configs to satisfy a gate.

## Minimal owner sequence after approval

Preparation stays in one visible owner PowerShell 5.1 console, without transcript
or screen/input recording. No password is supplied to the assistant. Bind the
paths above; extract only the fixed SQL and `TargetIdentity`/`ParseQuery`
function definitions from the hash-verified C runner AST. Check exactly one SQL
literal and one of each function, zero AST parse errors, and the SQL hash above.
Do not dot-source the runner's top-level statements. Load only the existing
private-directory helpers from the hash-verified initializer
`C:/Users/Chandram K/AppData/Local/KiteSourcePreservation-14.60b-01/ignored/local-initialization-14.59rb/Initialize-FreshLocalCluster.ps1`,
SHA-256 `B9157EF47F699D87930C6C75AF4F9F82155055C1049DCE8F1E42F2380FBEF1BF`.
Create the single fresh private evidence directory using its existing
`NewPrivateDirectory`, after the safety checks; do not create credential files.
Set `$pgEvidence` to that directory for `ParseQuery`.

These are the actual native calls; they are not a new runner:

```powershell
$pgBin = 'C:\Program Files\PostgreSQL\18\bin'
$pgData = 'C:\Users\Chandram K\AppData\Local\KiteLocalDevelopment\postgres18-55434\data'
$pgEvidence = 'C:\Users\Chandram K\AppData\Local\KiteLocalDevelopment\postgres18-55434\evidence\phase-14.60e-manual-01'
$startAt = [DateTime]::UtcNow
& "$pgBin\pg_ctl.exe" start -D $pgData -p "$pgBin\postgres.exe" -l "$pgEvidence\server.log" -w -t 60
# Inspect LASTEXITCODE immediately. Nonzero/timeout: skip authentication.
```

After startup success, call the extracted `TargetIdentity`, retain its PID/start
ticks and Process handle, and verify the process owner SID equals the owner above.
It correlates PID file, data directory, executable/command line, creation/start
times and the unique loopback 55434 listener. Reject any protected-5432 collision.

```powershell
$identity = TargetIdentity
$serverHandle = [Diagnostics.Process]::GetProcessById([int]$identity.ProcessId)
# Retained handle/start ticks and process owner must match before proceeding.
$connection = "host=127.0.0.1 hostaddr=127.0.0.1 port=55434 dbname=postgres user=phase1456_cluster_admin connect_timeout=5 sslmode=disable gssencmode=disable options='-c default_transaction_read_only=on -c statement_timeout=5000 -c lock_timeout=2000 -c idle_in_transaction_session_timeout=10000 -c transaction_timeout=30000'"
& "$pgBin\psql.exe" -X -W --csv -P pager=off -v ON_ERROR_STOP=1 --dbname=$connection --command=$pgVerificationSql --output="$pgEvidence\query-results.csv"
# Owner enters existing password locally. Inspect LASTEXITCODE; then ParseQuery.
```

The SQL is only `BEGIN READ ONLY`, the existing identity/settings/catalog SELECTs,
and `ROLLBACK`. No migration, role/database/config change or application launch.
On success or failure, recheck exact identity against the retained handle/ticks
before this one shutdown:

```powershell
$now = TargetIdentity
# Stop only if handle is still live and now PID/start ticks match identity.
& "$pgBin\pg_ctl.exe" stop -D $pgData -m fast -w -t 60
# Inspect LASTEXITCODE; no shutdown retry.
& "$pgBin\pg_controldata.exe" -D $pgData
```

Accept only verified fixed SQL results, matching clean shutdown/system ID/checksum,
no target PID/listener/process and unchanged protected-instance snapshot. Record
sanitized exit codes/timestamps/identity and fresh stopped-control hash; never
passwords. SQL failure remains connectivity failure even if cleanup succeeds.
If startup is uncertain, authenticate nowhere: identify the new exact target
before that single stop. If identity is unavailable, preserve state and obtain
owner recovery; no guessed PID, process-name/tree kill or automatic retry.
An OS/filesystem stall is not guaranteed bounded by a user-space deadline.

## Subsequent parser review: manual execution remains pending

The disposable attempt exposed a relevant source-level issue in this historical
manual packet too: its unchanged fixed SQL uses `inet_server_addr()::text`, while
the extracted old `ParseQuery` expects bare `127.0.0.1`. PostgreSQL documents that
the inet-to-text conversion retains the netmask; `host(inet)` returns the address
alone. Thus valid loopback results can be rejected by that old parser. See the
[official PostgreSQL18 network functions](https://www.postgresql.org/docs/18/functions-net.html).
The disposable failure did not capture its identity map, so this remains a
documented explanation rather than a captured mismatching runtime value.

The C runner, its pins and the fixed SQL have **not** been changed. No operational
startup, authenticated query or shutdown was invoked by the assistant in this
manual workflow. The approved visible owner console remains idle, with only its
read-only preparation/approval marker completed. The manual procedure awaits
parser/interpretation review before execution; no new manual action is requested
now. An old parser rejection must not by itself be reported as failed password
authentication. This appended review is neither a revised SQL packet nor another
execution approval, and includes no automatic startup or retry.

The visible owner console titled `Phase 14.60E APPROVED owner PostgreSQL 55434`
was opened with read-only preparation and the fresh approved evidence directory.
The assistant did not issue startup or password input. The owner was asked to
perform the documented sequence and return only completion/failure stage. At the
last read-only observation, target PID/listener and query-results CSV were absent;
no authenticated connectivity or shutdown result is inferred from this handoff.
