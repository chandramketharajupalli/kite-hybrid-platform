# Phase 14.60F synthetic paper monitoring

The read-only route `/api/paper/v1/accounts/{accountId}/{view}` supports `summary`,
`capital`, `positions`, `orders`, `fills`, `pnl`, `daily-performance`, `risk`,
`session`, `recovery`, `reconciliation`, and `health`. It provides no trading,
halt-clearance, rollover or recovery command. Account identifiers are explicitly
server-bound; callers cannot select another account by path, query or header.

The narrow security chain always exists and denies by default. Read handlers and
service wiring require the `paper` profile, absence of `production`, and both
`paper.runtime.enabled=true` and `paper.monitoring.enabled=true`. This does not
itself authenticate anyone. Existing independently configured Entra development
authentication, its HTTPS/cookie policy and durable operator-session registry own
authentication. Monitoring reuses the existing server session handle and
`OperatorSessionLifecycle`: it requires all three orders/positions/risk grants,
fresh non-revoked registry evidence and an explicitly configured operator-account
grant. Missing authentication or registry dependencies fail closed. No alternate
header, broker token, generated password or synthetic HTTP login is introduced.
Existing deny-only Trading API controls remain intact.

Enabled reads require local HTTPS, the bound localhost port and loopback remote
address; forwarded headers, query selectors, URL session IDs and ambiguous session
cookies are rejected. All successful/error responses avoid caching. Repository
failures return sanitized unavailable responses without exception text.

Each snapshot reads ledger, risk control and journal under one account transaction
and reconciles the journal before disclosure. Money is emitted as decimal strings.
Open positions exclude zero-unit projections. Receipts, session handles, policy
approval references, recovery epoch identifiers, source-event keys, raw provider
evidence and credentials are excluded from DTOs. Recovery reflects the current
coordinator epoch; reading never resumes the account. No monitoring response
grants admission authority; health explicitly reports `liveExecutionAuthorized=false`.

The optional qualified `paperMonitoringMarks` supplier accepts only the dedicated
synthetic fixture source wired by the paper runtime. Valuation reuses existing
`PaperLedger.valueAtSuppliedMarks`; every open instrument needs a nonfuture mark
within the approved policy's existing maximum age. Missing, stale, future or
failed mark evidence returns explicit unavailable marked P&L/equity rather than
zero. Flat ledger equity equals durable cash and unrealized P&L is zero without
requiring invented prices. Daily realized P&L subtracts replayed pre-session
realized P&L; daily marked P&L uses the bound session opening equity, preserving
correct results after explicit rollover.

Fresh Python validation reused the unchanged protected environment and lock:
**67 passed in 68.02 seconds**, no installation or dependency retrieval. Evidence:
`target/phase-14.60f-validation/pytest.xml`. Frozen research strategies, universe,
windows and qualification policy remain unchanged. Java HTTP/security/projection
tests passed: **16 tests, zero failures/errors/skips, Maven exit 0**, completed
15:33:32 local. These comprise ten actual HTTP filter-chain/account-authorization
tests and six coherent projection/valuation/rollover/close-proof tests. Evidence:
`apps/trading-core/target/phase-14.60f-tests/monitoring-final.log`. The earlier
combined run retained ten HTTP fixture-context errors caused by duplicate bean
aliases; one fixture bean with two aliases corrected that test setup. No
authentication or authorization check was weakened.

The session view is separate from daily performance. It reports the bound trading
day/timezone, current normal-session phase, entry cutoff/cancellation/exit target/
actual close instants, calendar fingerprint, unresolved flag and close proof
status. Close proofs are checked against current reconciled revision/state hash,
calendar and close time, distinguishing missing, unsupported and invalidated
proofs. Monitoring never treats an obsolete proof as a current flat close.

## Additive signal contract boundary

The strict infrastructure adapter and new `PaperSignalRequest.v1.schema.json`
wrap the unchanged `SignalEvent.v1` contract. They reject unknown/duplicate fields,
trailing JSON, over-64-KiB input, noncanonical UUIDs, numeric money tokens,
coerced integer quantities, non-UTC timestamps, excess timestamp precision,
expired/future signals, unsupported versions and changed qualification/research
bindings. Local schemas have closed references; the adapter has no network schema
resolver and adds no runtime dependency. Domain binding occurs only after the
closed structural/lexical checks; test-scope schema validation cross-checks the
same contract with the existing validator.

Fresh adapter suite: **eight passed, zero failures/errors/skips, Maven exit 0**,
15:41:55 local (`apps/trading-core/target/phase-14.60f-tests/python-java-interop.log`).
This includes the actual Python-generated contract fixture
`contracts/fixtures/v1/paper-signal.python.synthetic.json`, not a manually rebuilt
Java signal. Its independently supplied Java synthetic qualification fingerprint
is `8b35b7d9eb40433be5cc9285eac0131f220b36eafaa6f42440630c25a3d54321`.
The producer neither creates qualification evidence nor promotes it to genuine
qualification. Parsing is a validation boundary and grants no risk/execution
authority; the account-scoped Java workflow applies those checks separately.
