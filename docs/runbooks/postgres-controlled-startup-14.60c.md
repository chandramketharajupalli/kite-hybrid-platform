# Phase 14.60C controlled PostgreSQL candidate

Preparation only. **No renewed operational startup is authorized by this document.**
The Phase 14.60B executed runner/evidence remain unchanged. Its defect was an
unbounded pipe drain after a bounded pg_ctl root wait; a server descendant retained
the inherited pipe. The command line also used forward-slash Windows paths.

## Corrected implementation and evidence

- `scripts/postgres-control/NativeClient.psm1`: inherited console handles for
  persistent startup/shutdown; bounded concurrent async output for short utilities,
  one monotonic root/drain deadline, capped capture, retained invocation ownership
  and cancellation of explicitly owned client roots only. No process-name/tree kill.
- `Invoke-ControlledPostgres.ps1`: exact fixed SQL, path normalization, PID-file /
  creation-time / executable / endpoint correlation and retained server handle;
  one start, one identity-verified fast stop, zero retries. psql inherits the owner
  console and prompts with `-W`; no credential argument/file/environment capture.
- `Test-NativeClient.ps1`: **14 inert regressions passed**, including actual
  persistent-descendant pipe inheritance, bounded drain failure, inherited-console
  success, timeout, cancellation, output limits (including a fast-exit race),
  canonical paths and rejected aliases/arguments. No PostgreSQL executable ran.

The final protected preparation package is
`C:/Users/Chandram K/AppData/Local/KitePostgresStartup-14.60c-01`.
Earlier C preparation files/results are retained separately as preliminary.

| Artifact | SHA-256 |
|---|---|
| Final runner | `BE619378DA069D83FF59F4899834FA9DCBAA16315F7AEAE48D6E5712D42E0A65` |
| Bounded client module | `49FB440A88EA5A43FB88FFAE461C9552739800CE53245FF63C73E1D50D281B19` |
| Fixed SQL, unchanged from B | `D3A7EE5D5A2ABC23E5F575EB23B6FE8CC0BB60A612FA1C0C412E620BB71DA45E` |
| Preserved executed B runner | `DA3A66CBCE7C9948CDD87D6B87816F13DFF195DE6457C54A94F7388084E51E55` |
| Reviewed current stopped pg_control | `BC016636884ACE3CDA6C6E1ABA2AFAA9C33DCDACBBA6CB11B6A2F9E864FE674E` |
| B manual recovery result | `C8597CA5B5930CA9308B3B46E7EDD3A3FCB737EFE52617A133E884A4F6A1E10D` |

Final `-PreflightOnly` exited 0. All 24 old initialization references remain bound,
with the single legitimately changed pg_control checked against the separate
post-shutdown baseline above. The old manifest is never rewritten. 775 installed
support pins, supplier archive, binary/configuration pins, ACL/ancestry checks,
no target PID/listener, and static existing-instance preservation were verified.
The protected `preflight-result-final.json` and `inert-test-results-final/results.json`
record qualification. Authentication, SQL, effective HBA and operational readiness
remain unverified. Unit/inert tests are not an operational certificate.

After a renewed exact scoped approval, the proposed owner command is:

```powershell
& 'C:\Windows\System32\WindowsPowerShell\v1.0\powershell.exe' -NoProfile -NoExit -ExecutionPolicy Bypass `
  -File 'C:\Users\Chandram K\AppData\Local\KitePostgresStartup-14.60c-01\Invoke-ControlledPostgres.ps1' `
  -Execute -ApprovedRunnerSHA256 'BE619378DA069D83FF59F4899834FA9DCBAA16315F7AEAE48D6E5712D42E0A65' `
  -ExecutionApprovalId '<renewed owner approval reference>'
```

The reference records consent; it is not an authentication credential. Execution
also repeats preflight. The new evidence directory `phase-14.60c-01` must be absent.
Startup/shutdown native waits are 60 seconds; psql connect 5 seconds, statement
5 seconds, lock 2 seconds, transaction 30 seconds; local password entry is
supervised at 120 seconds, client total at most 150 seconds. The 300-second
supervised envelope reserves cleanup time. A kernel/filesystem failure cannot be
converted into a guaranteed hard deadline; uncertain state stops acceptance.
No PostgreSQL service registration, configuration change, role/database creation,
migration, application launch or broker operation is included.

## Simpler owner-operated alternative

Use this only under a separately scoped renewed approval naming a fresh protected
`phase-14.60c-manual-01` evidence directory and this exact target. Do not run it in
addition to the automated attempt. No redirection/pipeline is used around pg_ctl.
The owner stays in the console and supervises the wall-clock limits.

1. Verify the same pins, stopped baseline, owner/non-elevation, private ACLs,
   reparse/auxiliary-file gates, no target process/listener, preserved old clusters
   and current 5432 service/listeners. Reject PG/environment overrides without
   displaying values. Create only the approved private evidence directory and
   one-attempt marker. Record the protected-instance snapshot. Any mismatch stops.
2. Set the fixed paths and extract only the fixed SQL literal and identity function
   from the hash-verified runner AST; do not dot-source its top-level execution.

```powershell
$pgBin = 'C:\Program Files\PostgreSQL\18\bin'
$pgData = 'C:\Users\Chandram K\AppData\Local\KiteLocalDevelopment\postgres18-55434\data'
$manualEvidence = 'C:\Users\Chandram K\AppData\Local\KiteLocalDevelopment\postgres18-55434\evidence\phase-14.60c-manual-01'
$runner = 'C:\Users\Chandram K\AppData\Local\KitePostgresStartup-14.60c-01\Invoke-ControlledPostgres.ps1'
if ((Get-FileHash -LiteralPath $runner).Hash -cne 'BE619378DA069D83FF59F4899834FA9DCBAA16315F7AEAE48D6E5712D42E0A65') { throw 'RUNNER_PIN_MISMATCH' }
$tokens=$null; $errors=$null
$ast=[Management.Automation.Language.Parser]::ParseFile($runner,[ref]$tokens,[ref]$errors)
if (@($errors).Count) { throw 'RUNNER_SYNTAX_REJECTED' }
$sqlNodes=@($ast.FindAll({param($n) $n -is [Management.Automation.Language.StringConstantExpressionAst] -and $n.StringConstantType.ToString() -ceq 'SingleQuotedHereString'},$true))
$identityNodes=@($ast.FindAll({param($n) $n -is [Management.Automation.Language.FunctionDefinitionAst] -and $n.Name -ceq 'TargetIdentity'},$true))
if ($sqlNodes.Count -ne 1 -or $identityNodes.Count -ne 1) { throw 'PACKET_SHAPE_REJECTED' }
$verificationSql=$sqlNodes[0].Value
. ([scriptblock]::Create($identityNodes[0].Extent.Text))
$startAt=[DateTime]::UtcNow
& "$pgBin\pg_ctl.exe" start -D $pgData -p "$pgBin\postgres.exe" -l "$manualEvidence\server.log" -w -t 60
$startExit=$LASTEXITCODE
```

3. If startup returns zero, use `TargetIdentity` to bind the exact new server,
   retain its Process handle and start ticks, then execute exactly once:

```powershell
$identity=TargetIdentity
$serverHandle=[Diagnostics.Process]::GetProcessById([int]$identity.ProcessId)
if ($serverHandle.HasExited -or $serverHandle.StartTime.ToUniversalTime().Ticks -ne $identity.StartTicks) { throw 'TARGET_HANDLE_REJECTED' }
& "$pgBin\psql.exe" -X -W --csv -P pager=off -v ON_ERROR_STOP=1 `
  --dbname="host=127.0.0.1 hostaddr=127.0.0.1 port=55434 dbname=postgres user=phase1456_cluster_admin connect_timeout=5 sslmode=disable gssencmode=disable options='-c default_transaction_read_only=on -c statement_timeout=5000 -c lock_timeout=2000 -c idle_in_transaction_session_timeout=10000 -c transaction_timeout=30000'" `
  --command=$verificationSql --output="$manualEvidence\query-results.csv"
$queryExit=$LASTEXITCODE
```

4. On success or failure, close any owned psql client, recheck `TargetIdentity`
   against the retained server handle and start ticks, then make one fast stop:

```powershell
$now=TargetIdentity
if ($serverHandle.HasExited -or $now.ProcessId -ne $identity.ProcessId -or $now.StartTicks -ne $identity.StartTicks) { throw 'TARGET_REPLACED' }
& "$pgBin\pg_ctl.exe" stop -D $pgData -m fast -w -t 60
$stopExit=$LASTEXITCODE
$serverHandle.Dispose()
& "$pgBin\pg_controldata.exe" -D $pgData
$controlExit=$LASTEXITCODE
```

If startup times out, skip authentication. Inspect its PID file, executable,
canonical data path, creation/start times and endpoint before that one stop.
If identity is unavailable, do not kill a process by name or guess a PID; preserve
the uncertain state and stop for owner recovery. No startup/shutdown retry.

5. Verify clean shutdown, expected system identifier/checksum, no target PID,
   process or listener, unchanged protected instances and the fixed SQL results.
   SQL failure means connectivity verification failed even if shutdown succeeds.
   Retain sanitized exit/timing/identity evidence; never capture password input,
   transcript or screenshots. The manual route is a fallback proposal, not a claim
   that its operational sequence has been executed or a replacement for review.
