# One disposable PostgreSQL integration run

The owner can approve one execution of **PHASE-14.60H-NATIVE-PAPER-DB-01** bound to seal SHA-256 **042702782DFBC86D7659A4AEA550E424714A5038BE9CBFECF4E501A0354CE5BB**. This approval is independent of the owner-operated connectivity test on port 55434. Schedule the two windows sequentially. Protected PostgreSQL instances must remain stable throughout each comparison.

Use a fresh non-elevated owner Windows PowerShell 5.1 console in the reviewed checkout at `D:\Yogendra\kite-hybrid-platform`. The seal fingerprints the actual file bytes there. Another checkout with different normalized line endings requires a new verification and binding. The existing protected 775-file support manifest and previously installed Java, Maven and PostgreSQL 18.6 binaries must be present. The fresh data and evidence directories will be kept under `%LOCALAPPDATA%\KitePaperIntegration-14.60h-01`.

Read-only verification passed with zero starts. To repeat it, run this command:

```powershell
powershell.exe -NoProfile -NonInteractive -ExecutionPolicy Bypass -File .\scripts\postgres-control\Invoke-DisposablePaperIntegration-1460j.ps1 -Mode Verify -SealSha256 042702782DFBC86D7659A4AEA550E424714A5038BE9CBFECF4E501A0354CE5BB
```

After separate owner approval, the owner or Codex acting in the non-elevated owner context may invoke the following command once. The owner must hold the 55434 manual attempt for this entire window. The disposable credential is generated privately inside the process and requires no password prompt.

```powershell
powershell.exe -NoProfile -NonInteractive -ExecutionPolicy Bypass -File .\scripts\postgres-control\Invoke-DisposablePaperIntegration-1460j.ps1 -Mode Execute -Approval PHASE-14.60H-NATIVE-PAPER-DB-01 -SealSha256 042702782DFBC86D7659A4AEA550E424714A5038BE9CBFECF4E501A0354CE5BB
```

The packet repeats the input checks and creates the private root only if it was absent. It compares protected snapshots of the 5432 service, historical installations, 55434 and the preceding disposable 55436. It persists the before snapshot before initdb, generates a fresh private password lease, removes the lease in a finally block, and reads the newly minted system ID and checksum from stopped control data. It starts a single server bound to 127.0.0.1 on 55437. The identity checks correlate the retained process handle and start ticks with the server PID file, data directory, executable, owner SID and listening socket.

The owned offline Maven JVM receives the disposable credential through its own process environment. The packet selects the ten methods of NativePostgresPaperLedgerHIntegrationTest, with fresh private report output and zero test forks. This permits creation of the synthetic fixture database, V1–V13 migrations and the ledger, risk, failure, signal and session fixtures in that database. The SQL guard checks the full new server and database identity, inventory and exclusivity before migration. The suite checks the thirteen pending migration identities and validated applied history. Accept a pass only when the private report has the exact ten successful cases, the JVM exited successfully, shutdown was verified clean and the protected after snapshot matches.

The 30-minute execution window caps initdb at 120 seconds, the test process at 20 minutes, and each pg_ctl wait at 60 seconds plus five seconds for the client to finish. Four minutes are reserved after the test deadline for cleanup. Every outcome after initialization starts enters the cleanup path. An uncertain startup requires a fresh positive process identity before stopping it. If the identity remains unavailable, retain the failure and leave the server for owner recovery. Shutdown targets the single verified process once. Credentials do not belong in chat, command arguments or evidence summaries.

Review `evidence/outcome.json`, both protected snapshots, their comparison, the initialized control identity, and the private Failsafe report and logs. If the evidence directory or storage cannot be trusted or written, the console failure itself is the available observation. Filesystem or OS stalls cannot be absolutely bounded by user-space deadlines. Preserve the directory and report the failed stage without retrying or resetting it.

Preparation verified the read-only preflight, compiled the SQL test sources, and exercised the credential lease, child timeout, identity, preservation and eight combined sequencing outcomes with inert fixtures. The actual test and migration results are pending this execution.
