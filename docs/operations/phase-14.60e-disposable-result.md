# Phase 14.60E disposable PostgreSQL attempt result

Executed once under owner approval **PHASE-14.60E-NATIVE-PAPER-DB-01**, bound to
packet SHA-256 `7B4BACB5A763D4BC2999669588A5394BD14131890E187A63C14E2CE74908F068`.
Outcome: **FAILED_CLOSED; no automatic retry**. The cluster was cleanly stopped
after the failure. The eight integration cases did not execute.

## Executed scope and actual results

Existing PostgreSQL18.6 binaries initialized only the new private directory
`C:/Users/Chandram K/AppData/Local/KitePaperIntegration-14.60e-01/data` and started
it on `127.0.0.1:55436`. Fresh system identifier:
`7713151317417665228`. No operational or historical cluster was targeted.

| Stage | Actual result |
| --- | --- |
| Packet/source/owner/private-root/port/support checks | Passed before initialization |
| Fresh initdb | Exit0, no timeout |
| Initial control inspection | Exit0; new system ID, stopped state and checksum version1 |
| One startup | Exit0, no timeout; PID/path/owner/start-time/listener/retained handle verified |
| Maven/Failsafe | Exit1; suite initialization failed before fixture database creation/Flyway |
| Eight selected case bodies | **0 executed**, not eight passes |
| JUnit result | One suite-initialization error, zero assertion failures, zero skips |
| One identity-verified fast shutdown | Exit0, no timeout |
| Automatic retries | 0 |
| Approved temporary credential lease | Removed immediately after initdb; absent after cleanup |

The sequence completed in **56,359ms**, at
`2026-11-28T09:26:47.7604806Z`, inside its approved30-minute window. The fresh
synthetic password was generated in memory, never printed, placed only in the
private temporary initdb lease and the owned Maven JVM's environment. No owner
credential was read. No package download, installation, genuine data or provider
diagnostic occurred.

## Exact failure and limits of the diagnosis

Failsafe selected only `NativePostgresPaperLedgerRepositoryIntegrationTest`.
Its `@BeforeAll utc()` called `approvedSource("postgres")`, which threw:

```text
IllegalStateException: Disposable database identity mismatch before migration
approvedSource:74 -> utc:96
```

This guard executes before the explicit fixture `CREATE DATABASE`/comment and
before any Flyway migration or account/order/fill/risk fixture setup. None of
those code paths was reached. This is control-flow evidence, not a later direct
SQL inventory query: the database was not restarted to inspect it.

The JVM's expected system-ID property was captured selectively and matches the
fresh control ID exactly. The identity result map was **not captured**, so the
specific mismatching field is not established by this execution's log. The
address cast is the leading source-level explanation: PostgreSQL's documented
`inet`-to-text conversion retains the netmask, whereas the guard compares with
bare `127.0.0.1`. The documentation distinguishes `host(inet)` for the address
alone. This is a documented inference, not a captured runtime value. See the
[official PostgreSQL18 network functions](https://www.postgresql.org/docs/18/functions-net.html).

Any correction is a separately reviewed current revision. It does not alter
the historical packet, this failed execution, or authorize another attempt.

## Fresh shutdown evidence and preserved original result

The immutable original `result.json` records `FailureShutdown=COMPLETED` but
`FinalStopped=false`: that success-path field was not updated on the failure
cleanup path. It has **not** been rewritten to imply success.

Separate read-only inspection at `2026-11-28T09:30:44.8452964Z` recorded:

- pg_controldata exit0, matching system ID, `shut down`, checksum version1;
- no postmaster PID file, no retained owned server process and zero55436 listeners;
- no temporary password lease;
- the JVM expected identifier matches the initial control identifier.

These facts establish the fresh physical clean-stop observation independently
of the original result's success-path flag. The preserved new data directory
was not deleted, reused or reinitialized.

## Protected-instance evidence limitation

The attempt computed its protected-instance before snapshot in memory, but did
not persist that snapshot. Its failure path did not execute the success-path
before/after comparison. Therefore **a fresh protected-instance comparison is
unavailable and must not be reported as passed**.

The separate current observation produced protected fingerprint
`FE28D3288F3A8CD38AE346BCCECB52F84E55F52E4DDE58FCE98E547D61DE6E18`, which differs
from the historical C fingerprint
`CF01C658AB8617B8271A92F6BD19F70E9D47FB3C8076A2C11F9C8BE7A5F341D9`.
The difference was not diagnosed in this bounded attempt. A historical digest is
not a substitute for the missing fresh before snapshot. The executed command
targets exclude5432, operational55434 and historical clusters; no command was
issued to modify or stop those resources. This target-scope evidence is stated
separately from the unavailable comparison.

## Retained evidence and next boundary

Private evidence remains under
`C:/Users/Chandram K/AppData/Local/KitePaperIntegration-14.60e-01/evidence`:
approval/initial/server identity JSON, original result JSON, native control and
Maven/server logs, `native-suite-init-failure.xml`, and the separate
`post-failure-observation.json`. The temporary credential file is absent; password
values are excluded from these reports. These generated and
protected artifacts are excluded from Git; this report contains only sanitized
results and references.

No second database attempt is included. A future attempt requires a corrected,
source-bound package and separate approval, with an explicitly fresh disposable
resource and persisted before/after/failure-cleanup observations. Do not reuse
this retained failed fixture or count compile-only/unit validation as SQL
integration success. The independent owner-operated55434 packet remains a
separate workflow. Live trading remains disabled.
