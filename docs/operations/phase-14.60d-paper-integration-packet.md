# Phase 14.60D disposable paper integration execution packet

Status: **prepared, not approved or executed**. No database migration or test
requiring database state changes was run. This packet is separate from the
native PostgreSQL 18.6 connectivity/startup approval.

## Reviewed source binding

Paths are relative to `apps/trading-core/`; SHA-256 values bind this revision.

| File | SHA-256 |
| --- | --- |
| `src/main/resources/db/paper/V11__durable_synthetic_paper_ledger.sql` | `DBE59050B66B0C046AFE7F8E072A2D18C2208C917A08EA016635418BFDD31F0C` |
| `src/main/java/com/kitehybrid/platform/paper/infrastructure/PostgresPaperLedgerRepository.java` | `A2BA90FE658CF623C630407911BFB745E566BFF89D5F58113469BC2EF98FF10F` |
| `src/main/java/com/kitehybrid/platform/paper/infrastructure/PaperPersistenceCodec.java` | `59E232AAF41B03867E55544700F665717E4763CD8EBF536730850F32219E3F0C` |
| `src/integrationTest/java/com/kitehybrid/platform/PostgresPaperLedgerRepositoryIntegrationTest.java` | `DDEAF014E06873C0DB1134052D63071F3AD5302C14373A702A642218A6105C57` |

The preservation commit remains intact. Recompute the hashes after any source
change; approval of a previous revision does not authorize a changed packet.

## Disposable resource and command

The integration class constructs its own Testcontainers `postgres:17.6` instance,
using the existing repository baseline, an automatically mapped host port and
no persistent/reused volume. It accepts no external JDBC URL or owner password.
It asserts that its mapped port is neither 5432 nor 55434. PostgreSQL fsync remains
enabled. Only generated synthetic accounts/fills/orders are inserted. Existing
operational/historical clusters and the 5432 service are excluded.

Fresh read-only lookup did not find `docker` on PATH. No Docker/JDK install is
authorized. Before requesting execution approval, identify an existing Docker
runtime, confirm it is the intended local context, and capture immutable image
digests for `postgres:17.6` and the helper images required by the installed
Testcontainers version. Image availability/digests and any bounded remote image
retrieval must be included in the final approval binding; a mutable tag alone
is not an approved download. No image retrieval was attempted here.

After those prerequisites and separate explicit owner approval, the proposed
single execution from the repository root is:

```powershell
# Existing JDK21 selected only in this process; no global changes.
$env:JAVA_HOME = 'C:\Program Files\Java\jdk-21.0.12.1'
& 'C:\Users\Chandram K\.m2\wrapper\dists\apache-maven-3.9.11\03d7e36a140982eea48e22c1dcac01d8862b2550b2939e09a0809bbc5182a5bc\bin\mvn.cmd' -o -pl apps/trading-core -Pintegration '-Dit.test=PostgresPaperLedgerRepositoryIntegrationTest' verify
```

Run with a 20-minute external deadline and no automatic retries. This proposed
command runs normal unit tests, then only the named integration class. It applies
historical V1–V10 plus opt-in V11 in the new empty disposable container database;
normal application migration discovery remains unchanged. No real provider
diagnostics or native PostgreSQL runner are invoked.

Fresh compile-only validation passed with the same Maven and
`-Pintegration -DskipUnitTests=true test-compile compiler:testCompile@compile-integration-tests`
(32 integration source files, exit0). It invokes no Failsafe test or database.
The earlier `pre-integration-test` lifecycle attempt stopped on uncached packaging
plugin dependencies. The proposed `verify` execution additionally needs those
existing plugin dependencies in cache or separately scoped retrieval before its
offline invocation. Compile success does not validate SQL or database behavior.

## Six cases and failure/cleanup boundaries

1. Restart a repository/service and recover identical journal/projection hashes,
   original command outcomes, cash, inventory, orders, fills and reservations.
2. Throw after all SQL writes are staged; verify rollback of journal and every
   projection, and zero recovered sequence.
3. Race two reservations exceeding shared cash; accept exactly one.
4. Replay duplicate fill and alias receipts; retain one fill/money movement;
   reject conflicting fill/source/order identities including raw SQL uniqueness.
5. Reject skipped journal sequence and UPDATE/DELETE of immutable evidence.
6. Corrupt a disposable cash projection; fail recovery/admission without repair.

On failure preserve Maven/JUnit logs and the container identity; do not rerun or
attempt operational repair. Testcontainers normally removes only its own labeled
container/resources. On interrupted cleanup, identify the exact created container
and obtain approval for any manual cleanup; never prune Docker resources or stop
unrelated containers. No deletion or reinitialization of a native cluster is
part of this package.

Safe alternative: retain the twelve inert JDBC contracts and existing pure
domain/replay tests while an owner supplies an existing disposable runtime.
An empty owner-operated native database is a different execution package and
requires a separately reviewed harness, endpoint/system identity, writable scope
and approval; this class cannot be redirected to it.
