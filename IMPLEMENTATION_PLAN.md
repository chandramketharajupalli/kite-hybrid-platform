# Kite implementation plan

## Goal and working method

Target: readiness for the owner's intended intraday trading start on **1 January 2027**.
Implement the existing agreed strategies on the existing Windows machine at
`D:\Yogendra\kite-hybrid-platform`. Keep optional infrastructure and other
enhancements deferred. The existing engineering and trading safeguards apply.

The local Windows Codex session owns execution. Use this file as the single
current plan and status record. Preserve local staged and unstaged work when
synchronizing the feature branch. Continue authorized work within the active
milestone; involve the owner for private password entry, broker login or a
genuinely missing decision. Timebox a concrete blocker to two hours, then report
the cause and simplest same-machine alternative without repeatedly retrying.

## Active milestone: working local database connection

**Status: AWAITING LOCAL EXECUTION.** Repository review on 28 November 2026 does
not establish the current state of any Windows process.

Target: the existing PostgreSQL cluster at `127.0.0.1:55434`, database
`postgres`, role `phase1456_cluster_admin`, system identifier
`7703302551191064340`.

The owner already approved `PHASE-14.60I-OWNER-MANUAL-55434-01` in the
conversation. The latest committed [execution result](docs/operations/phase-14.60j-disposable-result.md)
at `ef6f3e16705c1a97d2e0aed1c58f18e56c9bb929` says this manual attempt was
held. Its successful JDBC read was against the separate disposable 55437 target;
it does not complete this milestone.

### Next action on Windows

1. Read the existing [55434 procedure](docs/operations/phase-14.60i-manual-55434.md)
   and its referenced native commands. Confirm from local evidence that the
   authorized attempt remains unconsumed.
2. In the non-elevated owner Windows PowerShell 5.1 console, verify the two
   procedure-pinned file hashes and run its existing read-only preflight:
   `scripts/postgres-control/Test-Manual55434Preflight-1460i.ps1`.
3. If all gates pass, follow that same approved manual sequence: one startup,
   target identity verification, one visible owner-password prompt with the
   fixed read-only SQL, and the identity-verified shutdown and evidence checks.
   Keep the existing deadline, failure handling and no-retry limits.
4. Record only the sanitized connection result, validated target identity,
   shutdown result and protected-evidence references here. Keep credentials and
   private evidence out of Git and chat.

Do not substitute the old automated runner or the disposable integration
procedure. This milestone uses the existing approved procedure; it does not
introduce another cluster or a new process supervisor.

**Done when:** the fixed authenticated SQL succeeds, its target identity is
validated, the approved shutdown and before/after checks pass, and the local
result is recorded. A preflight pass or mock test alone is not completion.

**Current execution limitation:** the reviewing chat has GitHub access but no
Windows terminal access. The local Codex/owner console must execute the procedure.
No new database failure has been observed by this repository review.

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
