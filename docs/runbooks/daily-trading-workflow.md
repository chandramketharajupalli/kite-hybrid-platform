# Daily intraday workflow

Upstox Historical Candle API V3 supplies the private research corpus. Python
evaluates S01–S06 and emits signals. Java owns the Kite session, account and
instrument checks, risk admission, orders, fills and reconciliation. Use the
existing PostgreSQL state and Windows runtime. Research credentials and raw
historical data stay in the private research environment.

## Before the session

1. Confirm the exact trading date and approved exchange calendar, including the
   instrument's continuous-session close. Keep the runtime halted if the date,
   opening ledger, prior close proof or unresolved reconciliation is uncertain.
2. Use the established Windows startup procedure for the reviewed local runtime.
   Run the daily preflight in PowerShell 7. It reads existing state from the already
   running loopback application. A deployment exposing only base health will
   return `HOLD` when the next status observation is unavailable.

   ```powershell
   .\scripts\Test-DailyTradingPreflight.ps1 -ObserveLocal
   ```

   The script reads application readiness, PAPER halt state and Java's existing
   Kite authentication status once each, in that order. It stops at the first
   blocking stage. `PAPER_PREFLIGHT_OK` and exit 0 mean these observations
   support proceeding to PAPER review. `HOLD` and exit 2 identify the blocking
   stage. Neither result authorizes orders or changes runtime state.
3. For `OWNER_INTERACTIVE_LOGIN_REQUIRED`, use the established owner-driven
   [Kite login flow](../../README.md#kite-authentication) in the reviewed
   application. Keep the same registered callback and browser throughout the
   interactive login. Review `KITE_INITIALIZATION_PENDING` in that Java
   process before accepting its instrument registry. A different process's
   diagnostic session or an earlier successful login is insufficient.
4. Confirm the approved stock-wise qualification evidence and its exact
   universe, strategy, window and provenance. Hold live decisions while the
   genuine corpus, applicable data-use clearance, report approval, broker
   compliance or production runtime acceptance is outstanding. Synthetic
   results support PAPER review only.

## During the session

Check fresh market evidence, current account capacity and reconciliation before
the existing Java risk and order gates admit a candidate. Use the documented
[local order workflow](order-command-local.md) and retain bounded order,
decision and fill evidence. Keep PAPER during rehearsal. A halt, stale or
mismatched evidence, unresolved order status or lost broker acknowledgement
requires review through the existing lifecycle and
[reconciliation procedure](order-reconciliation.md). Preserve partial fills
and resolve open exposure before reopening the gate.

## Close and rollover

Use the reviewed session schedule to stop new entries, cancel pending entries,
and confirm actual reducing fills for owned positions. Verify the reconciled
ledger, zero reservations or remaining inventory, and the dated close proof
before rollover. Unresolved EOD or conflicting broker evidence requires review
through the existing workflow. Keep the following session halted until its
separate account and risk recovery checks pass.

For a guarded protective SELL, use the lifecycle's dated close assessment.
`FLAT_RECONCILED` confirms the reviewed position after the approved session
closes. The account assessment requires a complete close roster for the
same account, session, date and calendar. Java verifies every frozen
account entry against its committed BUY and total opened units, including
positions already flat or still awaiting a SELL. The guarded assessment
matches that version and quantity before treating a SELL as flat. The
opt-in V26 PostgreSQL reader loads the capture, owned entries and position
details in one read-only snapshot and holds on incomplete evidence. The
Java publisher takes the independently enumerated account capture and saves
all three parts in one transaction. It rejects incomplete or mismatched
positions and accepts replay only when the entire committed capture matches.
Capture timestamps must use PostgreSQL's microsecond precision. The
reader and publisher are verified with mocked JDBC. Complete the
account-wide reconciliation and dated close proof before rollover.

The V26 grant provisioner expects an isolated database with V26 installed
and two dedicated dormant roles that already have database CONNECT. It
grants schema USAGE and column SELECT on the three capture tables to
both roles. Only the publisher receives column INSERT. Catalog checks
verify the explicit grants, reject broader effective privileges, and
roll back the grant transaction if any check fails. The provisioner and
catalog readback are verified with mocked JDBC.

The reader and publisher each default to disabled. Enable an individual
adapter with `kite.operator-control.eod-capture.reader.enabled` or
`kite.operator-control.eod-capture.publisher.enabled` and supply its Java
ports. Operator control must be enabled, with execution disabled in PAPER.
Use a dedicated connection for each adapter. If both are enabled, they
must refer to the same V26 grant scope. The reader also requires the
approved trading calendar. Each operation checks its exact login and
effective grants in the transaction before accessing capture rows. An
unverified reader holds EOD readiness and an unverified publisher
rejects publication.

The V26 frozen-ledger handoff uses both adapters and an approved Java
ledger port. The provider reads a single approved frozen revision for the
exact account, execution session and trading date. Its independent count
must match both the owned-entry inventory and position details, including
already-flat entries and entries without a protective exit. The handoff
verifies membership and committed BUY evidence before publication. After
a commit or exact replay, it checks the durable roster against the
frozen one before assessing protective exits. Missing, unapproved or
inconsistent ledger evidence keeps the close unverified.

`ReconciledEodInventory` builds the approved ledger snapshot from Java's
independent acquisition inventory and complete settled BUY fills. It
includes already-flat positions and positions without protective claims.
The settled order version and exact cumulative filled units form each
position's entry basis. Missing or foreign reconciliation evidence,
duplicate trades within an order, and inconsistent fill quantities hold
publication.

`PostgresFrozenEodInventorySource` binds that input to committed
PostgreSQL evidence. The explicitly supplied Java ownership reader uses
the same read-only repeatable-read connection as the settled-order
and reconciliation queries. It supplies the independent inventory count,
original BUY terms, exact settled checkpoint and cumulative filled units.
The binding reads fills across all reconciliation decisions for each
approved order and rejects incomplete or conflicting evidence. Use a
dedicated upstream read connection with the approved ownership and
order/reconciliation access. The V26 output reader and publisher keep
their existing capture-table grants.

`PostgresEodOwnershipReader` reads the approved ownership snapshot, its
independent entry inventory and the matching settlement pins on that
connection. The optional upstream schema lives in `db/eod-ownership`
at V27. `PostgresEodOwnershipPublisher` commits the already approved
header, owned entries and settlement pins in one transaction. Each new
pin must match its committed BUY order, settled version and reconciliation
decision. A failed pin rolls back the whole approval. Exact replay
reuses the committed approval without adding entries or pins. The
reader holds the close before settled-order or fill reads when the
approval is missing, future, incomplete or mismatched.

The V27 grant provisioner requires the exact isolated loopback database,
schema owner and two dedicated `NOLOGIN` roles. The producer gets column
`SELECT` and `INSERT` on the three approval tables and column `SELECT`
on the order and decision fields used to validate settled BUY pins. The
reader gets column `SELECT` on the approval tables and the order,
decision and trade fields used by the frozen inventory read. Effective
permissions must match the allowlist before the grant transaction commits.
Owner readback uses catalog queries. V27 grant commissioning and login
admission require separate runtime evidence.

The V27 reader and producer default to disabled. Enable them independently
with `kite.operator-control.eod-ownership.reader.enabled=true` and
`kite.operator-control.eod-ownership.producer.enabled=true` under operator
control, in PAPER mode with execution disabled. Supply the matching
`EodOwnershipConfiguration.ReaderPorts` and `ProducerPorts` beans with
dedicated data sources and the exact V27 grant scope. The reader also
needs the approved trading calendar. When both adapters are enabled,
they require distinct data sources with the same grant scope.

Each operation verifies the loopback target, authenticated login,
transaction mode, installed objects and exact grants on its own
connection before accessing business rows. The reader uses read-only
repeatable read across approval, settlement and fills. The producer
uses writable read committed for publication and replay. When V26
handoff and the V27 reader are enabled, approval comes from V27.
Missing or unauthorized V27 evidence holds the close.

## Offline verification

```powershell
.\scripts\Test-DailyTradingPreflight.Tests.ps1
```

The tests inject responses for the existing Java endpoints. They exercise the
passive check order, safe PAPER hold, missing or malformed observations, and the
interactive login and initialization handoffs. They use no local service or
provider. Durability, permitted production order types, account/session limits,
market-data freshness and completed live operational acceptance remain separate
release evidence.
