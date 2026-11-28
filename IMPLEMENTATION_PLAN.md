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

## Active milestone: reset the local database password and verify connection

**Current owner authorization, 28 November 2026:** "better reset password and proceed".
This expressly authorizes resetting the existing local PostgreSQL bootstrap
account password and verifying the connection. Do not ask the owner to approve
the same reset again or route this task back to the consumed read-only attempt.

Target only the existing PostgreSQL 18.6 cluster:
- Endpoint: `127.0.0.1:55434`
- Database: `postgres`
- Role: `phase1456_cluster_admin`
- System identifier: `7703302551191064340`
- Data: `C:\Users\Chandram K\AppData\Local\KiteLocalDevelopment\postgres18-55434\data`

### Execute locally

1. In the existing Windows owner session, verify the exact target and stopped
   state before recovery. Preserve its databases and existing data. Leave the
   separate 5432 service and other clusters untouched.
2. Capture and confirm the **new** password through masked local input while
   the target is stopped. Do not request the old password or a separate READY
   acknowledgement. Keep the new value out of chat, Git, command arguments,
   plaintext files, transcripts and diagnostic output.
3. Use the installed PostgreSQL's native single-user recovery mode against that
   verified data directory to change only this role's password, using SCRAM.
   Pass the properly escaped credential-bearing SQL through private process stdin
   with statement, duration and error-statement logging suppressed for recovery;
   never echo it. Do not change `pg_hba.conf` to trust, reinstall, reinitialize,
   create another cluster, or repurpose the disposable initdb helper.
4. Start the existing target normally and verify a fresh authenticated TCP
   connection using the new credential. Validate database, role and system
   identifier. Handle the credential privately during verification; an offline
   backend exit code alone is not proof of successful authentication.
5. Record the sanitized reset and connection outcome, the target's final running
   or stopped state, and the exact next application-startup action. Do not launch
   another reset if an outcome is uncertain; inspect that specific failure.

This is a new owner-authorized recovery operation, not a replay of window 01 or
window 02. The historical read-only packet's approval IDs and human-input
countdown are not the authorization mechanism for this reset. Preserve the old
packets and evidence unchanged. Required process identity and secret-handling
checks still apply.

**Status: reset authorized; Windows execution and authenticated verification
remain unperformed by this chat.** The current chat has repository access but
cannot execute Windows processes. Local Codex must perform the reset and report
the actual result.

### Historical result

Attempt 01 started PostgreSQL successfully. Its password prompt timed out after
120 seconds and the query produced no data. Identity-verified shutdown succeeded,
the expected system identifier and checksum version 1 were observed, the target
PID/listener were absent, and protected snapshots matched. This does not establish
that the old password was incorrect. Existing private evidence remains under
`evidence/phase-14.60i-manual-01/`.

The previous foreground-readiness workaround is superseded by the owner's reset
instruction. Do not create another readiness-only plan or numbered approval
packet before carrying out this authorized recovery.

## Queued milestones

1. **Application startup:** start the application on this machine with its
   verified intended database binding and pass the relevant health checks.
2. **Genuine Kite authentication:** complete the owner-assisted real login,
   callback validation, token exchange and intended encrypted-store readback.
3. Resume the existing strategy implementation and validation plan.

## Session update format

Completed | Verified result | Current blocker | Next action

Update this file when the active milestone advances. Do not claim application
startup, database connectivity or genuine authentication from source review.
