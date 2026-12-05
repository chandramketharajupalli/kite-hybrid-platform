# Permanent engineering rules

- Java owns the trading/control plane; Python owns strategy/quant research and emits signals only.
- Python must not authenticate for trading, execute/modify/cancel broker orders, own authoritative orders/positions, or bypass Java risk.
- PostgreSQL is authoritative durable trading state. Redis is ephemeral only.
- Risk approval is required before execution. Errors fail closed.
- Default to PAPER, ENABLE_LIVE_TRADING=false, EMERGENCY_STOP=true. Phase 1 has no live adapter.
- Domain types must not depend on infrastructure, Spring, or broker SDKs.
- Use versioned language-independent contracts; transport and encoding are separate decisions.
- Use BigDecimal/Decimal for money, integral instrument units for quantity, UTC timestamps and injected clocks.
- Never commit secrets. Do not print discovered credentials.
- Remain modular first. Justify every new infrastructure dependency.
- Accompany critical domain behavior with meaningful tests. Never claim unexecuted checks passed.
- Do not install a JDK or Docker automatically or change global JAVA_HOME.
- Keep unit tests independent of Docker; run integration tests explicitly.
- Phase 4 permits the existing official interactive Kite authentication, read-only profile/instrument GETs, and explicitly enabled market-data WebSocket streaming. No order placement/modification/cancellation, strategies, signals, risk decisions, position management, P&L or automated trading in market-data work.
- Market data must use the existing authenticated KiteSession, remain disabled by default, and never start real broker streaming in automated tests. Live diagnostics require explicit user action.
- Never run real Kite diagnostics as part of normal tests; report mock and real validation separately.

# Delivery focus and implementation discipline

- Target operational readiness for the existing Kite Connect intraday strategies by **1 January 2027**. Before starting a task, confirm that it directly contributes to this objective and defer unrelated work.
- Focus on genuine Kite integration, the six existing strategies (S01–S06), backtesting the frozen 1,115-stock universe over six- and twelve-month windows, all 13,380 stock–strategy–window combinations, stock-wise qualification and reporting, automated paper validation, and compliant intraday readiness. Require at least a 70% success rate for every qualifying stock–strategy pair alongside the existing profitability and risk criteria.
- Keep live trading disabled until mandatory operational, performance, risk and compliance requirements pass. Retain essential safeguards and use the existing strategies and architecture. Defer optional security and advanced backup, recovery, scalability and infrastructure upgrades until after the initial launch.
- Work only on the existing Windows machine with installed software and working configuration. Do not introduce additional machines, Linux servers, cloud deployments or unnecessary infrastructure.
- Treat verified PostgreSQL connectivity, application startup, genuine Kite authentication, encrypted token storage, profile API and NSE instrument access as completed. Reopen one only when a new concrete defect warrants it.
- While a data-use decision is pending, advance the existing pipeline with synthetic fixtures, validate all six strategies, complete full-family orchestration and stock-wise qualification reporting, validate paper order execution, stop-loss, target and end-of-day square-off, fix integration defects, and prepare genuine execution within its existing safeguards. Keep synthetic results separate from genuine qualification. Acquire genuine data only within documented permission. Permission for the INFY sample does not extend to the full universe.
- Record pending provider responses as external dependencies and continue independent implementation. Avoid repeated email, ticket and forum checks. For acknowledged Zerodha ticket 599364, check only after a response notification arrives or its stated response window of 24 working hours has elapsed.
- Limit initial blocker analysis to 15 minutes, identify practical alternatives within 30 minutes, and cap resolution work on each technical blocker at two hours. If unresolved, record the exact cause, choose a safe alternative and proceed with independent work. Repeat investigations or create another diagnostic package only when materially new evidence justifies it.
- Use `IMPLEMENTATION_PLAN.md` as the single implementation status record. In each meaningful session, record completed functionality, actual execution results, time spent on blockers, pending external dependencies, the next task and impact on the 1 January 2027 target. Distinguish offline or mock results from runtime evidence. Follow the existing plan, avoid separate roadmaps and use documentation and tests to support working functionality.
- Preserve existing local changes and reuse valid authorization within its approved scope. A consumed one-attempt approval is not a retry authorization.

# Git and interaction policy

- The owner directs all implementation work to `develop`. Use the existing `develop` checkout; do not create feature or preservation branches.
- The owner authorizes merging the existing feature work into `develop` and reviewed implementation commits and pushes to `develop` within the agreed scope.
- Commit and push completed, tested, reviewed changes on `develop` promptly under existing authorization.
- Preserve staged/unstaged changes and existing history. Do not reset, discard, force-push or delete branches without separate authorization.
- Make routine engineering decisions independently. Continue implementation, relevant checks and authorized Git operations without asking for the same permission again or adding approval gates for routine work.
- Ask only for credentials, interactive broker login, a material business decision or an operation outside existing authorization. Keep any necessary question short, explain its specific cause, and consolidate related missing inputs.
- Keep credentials private, live trading disabled and explicit execution limits intact. An owner password prompt requires owner attendance; a Git instruction does not renew a consumed database attempt.
