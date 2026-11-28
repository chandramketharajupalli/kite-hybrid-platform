# Phase 14.60G database execution preparation

Status: **not executable and not approved**. No database was initialized,
started, connected, migrated or shut down in this review. The preceding E
attempt reached neither any of its eight test bodies nor Flyway. One clean
shutdown was independently observed; the protected before snapshot was not
persisted. See [the prior evidence review](phase-14.60f-database-review.md).

## Proposed fresh disposable boundary

Candidate reference `PHASE-14.60G-DISPOSABLE-PAPER-01`: one fresh private root
`C:/Users/Chandram K/AppData/Local/KitePaperIntegration-14.60g-01`, loopback
`127.0.0.1:55437`, PostgreSQL 18.6; no reuse of E's 55436 cluster. Read-only
inspection found that candidate root absent and no TCP row on 55437; repeat at
execution. The new system identifier can only be known after approved initdb;
record it from control data before startup and require exact equality at every
subsequent gate. Exclude operational identifier `7703302551191064340` and prior
fixture identifier `7713151317417665228`. Proposed limit 30 minutes, one init,
one startup and one identity-verified fast shutdown, no retry or deletion.

Binary SHA-256 pins were freshly read: initdb
`D59423EA6106821670EA7289B6D5476FEB8741D5FDC8537DE25F22DDA1F13532`, pg_ctl
`329DACA106CAB8F02ABE15B3A2EA9D833C60F94995D57A54161C218A940F9193`, postgres
`8B8BF5D400487159E3E117053D3F5A89FAD0C740B310A3AC69E5720CE4F818E1`,
pg_controldata `F82B31E5CB116BB7BB4EF1594F1D65F70C4111BA045D646C96AF08B500987EE6`.
The V1–V13 source hashes are in the [deployment manifest](phase-14.60f-deployment.md#migration-source-manifest);
they must be rechecked against actual test classpath before approval.

Required execution evidence: protected owner-only immutable before snapshot of
5432 service, operational 55434 and historical cluster identities/states; its
digest and completion must be persisted before any mutation. Finally, on both
success and every failure path, persist after snapshots and explicit per-item
comparison, including unavailable observations and cleanup outcome. If identity
is uncertain, do not guess a process or issue a shutdown; preserve evidence for
owner recovery. Use a randomly generated protected temporary initdb password
file, remove it on every init outcome, pass the credential only to the owned
test process environment, never print it, and retain no credential in Git.

The SQL identity query must normalize with `host(inet_server_addr())` and record
all finite mismatch codes without credentials; the observed E mismatch is not
known, so address normalization alone cannot be treated as a proven fix. The
test process must validate fresh cluster identity, exclusivity and database
marker before any create/migrate statement, execute only synthetic cases and
V1–V13, retain logs and migration results privately, and stop after any failed
gate. Test completion must include actual journal, risk, recovery, signal receipt
and session close/replay persistence coverage, not merely compilation.

The eight selected methods are `restartReplayPreservesOrdersFillsReceiptsCashInventoryAndReservations`,
`exceptionAfterAllStagedWritesRollsBackEveryProjectionAndJournal`,
`concurrentAdmissionCannotReserveTheSameCashTwice`,
`duplicateFillIsReceiptOnlyAndConflictingIdentityFailsWithoutChangingMoney`,
`sequenceTriggerAndImmutableEvidenceRejectDirectRewrites`,
`corruptProjectionBlocksRecoveryAndAdmissionWithoutRepair`,
`durableRiskPolicyReceiptsHaltAndRestartAreAccountScoped`, and
`admissionReservationReceiptAndRiskHaltRollbackAtomicallyInPostgres`.
New V13 signal/session SQL test names and fingerprints remain to be established.

The simplest proposed alternative is one visible owner-operated PowerShell
session using existing PostgreSQL and Maven binaries, with reviewed bounded
commands and no new persistent runner. The owner persists the before snapshot,
initializes the new cluster with a private temporary password lease, records its
identifier, starts it once, verifies process/port, runs the sealed test command
once, and verifies identity before one clean stop. A finally-path records the
after snapshot and comparison on every outcome, marking missing observations
unknown. Exact command text, test target and failure-path rehearsal remain to be
sealed; this paragraph does not authorize execution.

## Blocking preparation before an execution-specific approval

The current `NativePostgresPaperLedgerRepositoryIntegrationTest` SHA-256
`C1A1E0A7B445B189E7FD7C12D133CC461888A84C93D2AB69F25578D0A0EADA12`
hardcodes the consumed E approval, old E data directory, port, database and
marker. The helper `NativePaperDatabaseIdentity` SHA-256
`FB0C4E8529287E17B677FECC847B1671598F949691AF539C6B7D666A5756BC57`
also restricts port 55436 and reports the first mismatch only. Neither is a
safe G execution binding as-is. Existing eight cases do not establish V13
signal/session database behavior. The protected snapshot and failure comparison
procedure is specified above but has not been implemented and verified as an
executable packet. Do not run the E harness against the old cluster or request
approval for an unsealed replacement. Prepare the minimal revised test binding,
actual session/signal SQL cases and auditable owner-operated snapshot procedure;
compile/test without SQL, seal exact sources, commands, inventories and deadlines,
then request one consolidated disposable execution approval.

## Operational 55434

The owner previously approved one manual attempt under
`PHASE-14.60E-OWNER-MANUAL-55434-01`; no startup was observed. That approval
binds the fixed old SQL/parser and its fresh evidence location. Later review
identified that its parser expects a bare address while its fixed SQL returns an
inet text value with a netmask. The prescribed evidence directory was already
created for the idle owner console, so its originally fresh-directory preflight
also needs a current reassessment. Approval cannot safely be treated as approval
of modified SQL, parser, evidence path or newly established preflight; first
prepare and seal the smallest correction, then obtain renewed scoped approval.
Keep the original evidence and approval intact; no restart or query is implied.
