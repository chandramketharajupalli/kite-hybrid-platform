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
needed to proceed. The database attempt result and execution limits below remain
in effect.

## Active milestone: working local database connection

**Status: PostgreSQL startup verified in attempt 01; authenticated query pending.**

Target: the existing PostgreSQL 18.6 cluster at `127.0.0.1:55434`, database
`postgres`, role `phase1456_cluster_admin`, system identifier
`7703302551191064340`.

| Completed | Verified result | Current blocker | Next action |
| --- | --- | --- | --- |
| [Manual attempt 01](docs/operations/phase-14.60i-manual-55434.md), 28 November 2026 | Startup succeeded. The visible `psql` password prompt timed out after 120 seconds. The fixed SQL produced zero bytes. | Authenticated database and role identity remain unverified. The one-time approval was consumed. | Complete the foreground-console handoff below, then use the already-prepared window 02 when its required approval is present. |

The identity-checked shutdown returned exit 0. A local read of the stopped
cluster confirmed system identifier `7703302551191064340` and checksum version
1. The PID file was absent, port 55434 was free, and the protected before/after
snapshots matched byte for byte.

Private evidence references under the target cluster's
`evidence/phase-14.60i-manual-01/` directory are `outcome.json`,
`query-results.csv`, `protected-before.json` and `protected-after.json`.

A fresh window must bind the verified post-shutdown control-file fingerprint
and a fresh `evidence/phase-14.60i-manual-02/` directory. Recheck all preflight
conditions immediately before startup. Keep the same [manual procedure](docs/operations/phase-14.60i-manual-55434.md),
fixed read-only SQL, visible password prompt, identity checks, 300-second limit,
one shutdown and no retries. Preserve attempt 01 and its evidence.

### Correct the password handoff before another startup

The 120-second password-prompt timeout is not evidence of a rejected password or
a failed PostgreSQL startup. Do not repeat the unattended timed launch or create
another database, supervisor or numbered packet to address this timeout.

Use the already-prepared window 02 and its existing approval request. Local
Codex must first bring the actual non-elevated owner PowerShell console into view.
Before starting the operational sequence or its timer, require readiness in
**that console**, not in a separate chat dialog:

```powershell
if ((Read-Host 'Have the existing database password ready. Type READY only; do not enter the password here') -cne 'READY') {
    throw 'OWNER_NOT_READY'
}
```

Keep PostgreSQL stopped while waiting for this local acknowledgement. Place this
step before invoking the existing bound packet; do not edit the sealed packet
to add it. It performs no database action and does not consume a startup attempt.

After local readiness and the required window-02 approval, execute the existing
preflight and manual sequence without an intervening chat handoff. Run native
`psql -W` in that same visible console, with its input available to the owner.
The password belongs only at the actual `psql` prompt. Keep the existing SQL,
identity checks, 300-second execution limit and verified shutdown unchanged.

If the local agent cannot provide an owner-interactive console, report that
specific handoff limitation before startup; do not start a timer and then wait
for chat input. Report the actual `psql` outcome rather than labelling another
input timeout as rejected database credentials.

This fixes the handoff procedure, not the unverified database login. Attempt 01
remains consumed; this repository edit does not claim window 02 was approved or
executed.

The milestone completes when the fixed SQL verifies the authenticated target
and role, shutdown succeeds, and the protected snapshots match.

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
