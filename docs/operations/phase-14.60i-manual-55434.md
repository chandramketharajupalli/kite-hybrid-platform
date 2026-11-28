# Phase 14.60I: owner-operated PostgreSQL 55434 connectivity

**Prepared; execution requires renewed owner approval.** One owner-operated
startup, one visible password-prompted read-only query, and at most one
identity-verified fast shutdown. The user explicitly required renewed scope
after correction. No migration, account creation, operational configuration
change, reinitialization, reinstall or retry is included.

The historical SQL and runner remain unchanged. The new read-only SQL
`scripts/postgres-control/verify-55434-1460i.sql`, SHA-256
`AC9BBD65BD03B4E63C5CE1CC4A97C5F9C6440E6E2E7252C28905A75B17C694BF`,
differs only by replacing `inet_server_addr()::text` with
`host(inet_server_addr())`. This makes the address bare, matching the existing
pinned `ParseQuery` check without relaxing the accepted identity. It executes
the prior `BEGIN READ ONLY`, catalog/settings checks and `ROLLBACK` only.
The inert `Test-Manual55434Query-1460i.ps1` regression passed: a synthetic
normalized-address result is accepted and a masked-address result is rejected.

Proposed approval reference **`PHASE-14.60I-OWNER-MANUAL-55434-01`** binds:
non-elevated owner SID `S-1-5-21-3594510421-3482233528-791799643-1001`, existing
PostgreSQL 18.6 binaries and verified hashes in the [E packet](phase-14.60e-postgres.md),
data directory `C:/Users/Chandram K/AppData/Local/KiteLocalDevelopment/postgres18-55434/data`,
loopback port `55434`, system identifier `7703302551191064340`, database
`postgres`, role `phase1456_cluster_admin`, new evidence directory
`C:/Users/Chandram K/AppData/Local/KiteLocalDevelopment/postgres18-55434/evidence/phase-14.60i-manual-01`,
the SQL hash above, and one supervised 300-second window (start 60 seconds,
prompt up to 120 seconds, query up to 150 seconds and stop 60 seconds, with
cleanup budget reserved). Existing 5432, the 55436/55437 disposable targets and
historical clusters are excluded.

## Fresh read-only preflight

The owner-context PowerShell 5.1 execution of
`scripts/postgres-control/Test-Manual55434Preflight-1460i.ps1`, SHA-256
`9FCE8D8AF166CCC4EE4166C23630FB66525D305B2AD38564D82B84F97FFD9A30`,
passed the original pinned mandatory `ValidatePreflight` predicates, substituting
only the existing runner path for automatic script variables and the fresh Phase I
evidence path. The protected-state digest was
`FE28D3288F3A8CD38AE346BCCECB52F84E55F52E4DDE58FCE98E547D61DE6E18`.
That snapshot was used for this check only, not persisted as execution evidence.
Owner was non-elevated, target had no PID/TCP row, control data showed the expected
identifier, shut down and checksum version 1; the 5432 service was running.
This is not authenticated connectivity or authorization to start PostgreSQL.

Immediately before an approved attempt, recheck the two new file hashes, rerun
that preflight in the owner console, and stop on any failure. The preflight
checks existing pinned executable/support/initializer manifests, private ACLs,
reparse points, environment override presence, target process/PID/TCP absence and
protected-instance state. A later pass supersedes the above observation; its
digest may change if legitimate protected process identity changes, so compare
the actual before/after snapshots of the execution, not this historical digest.

## Manual sequence after approval

Use the **same one visible owner PowerShell 5.1 console and exact operational
sequence in the E packet**, with these explicit substitutions:

For concrete helper loading in that console, after checking the two file hashes:

```powershell
. 'D:\Yogendra\kite-hybrid-platform\scripts\postgres-control\Test-Manual55434Preflight-1460i.ps1'
# Continue only after the PASS line. The dot-sourced script
# exposes the pinned ASTs and functions, with no startup or private writes.
foreach ($name in @('NewPrivateDirectory','NewPrivateFile','WritePrivate')) {
    . ([scriptblock]::Create((FunctionText $helperAst $name)))
}
foreach ($name in @('TargetIdentity','ParseQuery')) {
    . ([scriptblock]::Create((FunctionText $runnerAst $name)))
}
NewPrivateDirectory $pgEvidence
$before = HistoricalState
WritePrivate (Join-Path $pgEvidence 'protected-before.json') ($utf8.GetBytes($before))
Get-FileHash -LiteralPath (Join-Path $pgEvidence 'protected-before.json') -Algorithm SHA256
```

After the single successful start and before connecting, verify the owner and
retain the process handle (the `TargetIdentity` function alone does not check SID):

```powershell
$identity = TargetIdentity
$serverHandle = [Diagnostics.Process]::GetProcessById([int]$identity.ProcessId)
$serverProcess = Get-CimInstance Win32_Process -Filter ('ProcessId=' + [int]$identity.ProcessId)
$ownerResult = Invoke-CimMethod -InputObject $serverProcess -MethodName GetOwnerSid
if ($ownerResult.ReturnValue -ne 0 -or $ownerResult.Sid -cne 'S-1-5-21-3594510421-3482233528-791799643-1001' -or $serverHandle.HasExited -or $serverHandle.StartTime.ToUniversalTime().Ticks -ne [long]$identity.StartTicks) { throw 'TARGET_OWNER_OR_HANDLE_REJECTED' }
```

Immediately before the single shutdown, require the same live handle and start
time; otherwise do not guess a target:

```powershell
$now = TargetIdentity
if ($serverHandle.HasExited -or $now.ProcessId -ne $identity.ProcessId -or $now.StartTicks -ne $identity.StartTicks -or $serverHandle.StartTime.ToUniversalTime().Ticks -ne [long]$identity.StartTicks) { throw 'TARGET_SHUTDOWN_IDENTITY_REJECTED' }
```

The 300-second total begins immediately before `pg_ctl start`. The owner must
actively supervise the visible prompt and interrupt it early enough to reserve
the shutdown budget; the prompt has no automatic timeout.

Stop immediately on any exception. Do not run the creation statements until
after renewed approval; the preceding read-only preflight may be run separately.
For the credential prompt the concrete command is:

```powershell
$connection = "host=127.0.0.1 hostaddr=127.0.0.1 port=55434 dbname=postgres user=phase1456_cluster_admin connect_timeout=5 sslmode=disable gssencmode=disable options='-c default_transaction_read_only=on -c statement_timeout=5000 -c lock_timeout=2000 -c idle_in_transaction_session_timeout=10000 -c transaction_timeout=30000'"
$outputArgument = '--output=' + (Join-Path $pgEvidence 'query-results.csv')
& (Join-Path $pgBin 'psql.exe') -X -W --csv -P pager=off -v ON_ERROR_STOP=1 --dbname=$connection --file='D:\Yogendra\kite-hybrid-platform\scripts\postgres-control\verify-55434-1460i.sql' $outputArgument
```

This command follows successful startup and process identity verification; it
does not initiate either. Check its exit code before calling `ParseQuery`.

1. Use the Phase I evidence path above, and use the Phase I preflight instead
   of the historical fixed-result-file `-PreflightOnly` command. Bind and verify
   the unchanged runner and initializer hashes before AST-extracting their
   named `HistoricalState`, `TargetIdentity`, `ParseQuery` and private-directory
   helpers as specified in E. The old `ParseQuery` is not edited or dot-sourced
   with runner top-level code. Create the fresh evidence directory with the
   pinned `NewPrivateDirectory`; do not overwrite any prior evidence.
2. Before startup persist `HistoricalState` in `protected-before.json` with the
   pinned owner-only `WritePrivate`. Record its digest. Do not start if the
   observation or persistence fails. Set `$startAt` immediately before the E
   `pg_ctl start` command; enforce the documented timeout. Check exit status,
   exact PID/data/executable/start time/listener and owner SID; retain the
   identity and process handle. On uncertain identity do not connect or guess.
3. Use E's exact `psql -X -W --csv` connection settings and output location,
   replacing only `--command=$pgVerificationSql` by
   `--file=D:/Yogendra/kite-hybrid-platform/scripts/postgres-control/verify-55434-1460i.sql`.
   Owner types the existing password at the visible local prompt. Verify the
   file hash immediately before invocation. Check process exit status and run the
   unchanged pinned `ParseQuery` on `query-results.csv`.
4. On success **or failure**, re-verify identity against the retained process
   handle and start ticks before the one `pg_ctl stop -m fast -w -t 60`; if
   identity cannot be established, do not issue a guessed stop and preserve the
   failure for owner recovery. Do not repeat startup, query or stop.
5. Regardless of outcome, attempt a new `HistoricalState`, persist it as
   `protected-after.json`, compare it byte-for-byte with the persisted before
   snapshot and record comparison or `UNAVAILABLE` plus failure stage and
   shutdown outcome in owner-only evidence. After confirmed stop verify
   `pg_controldata` system ID/clean shutdown/checksum, absent PID and target TCP
   rows. A failed SQL, incomplete snapshot, mismatch or uncertain stop is a
   failed attempt even if other checks passed. Do not print or retain passwords.

The E packet's AST-extraction and process checks remain execution requirements;
this document does not authorize improvising a replacement process supervisor.
An operating-system or filesystem stall cannot be made absolutely bounded by
user-space timeouts. No attempt has been made in Phase I.
