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

# Current delivery focus

- Read `IMPLEMENTATION_PLAN.md` when resuming implementation; it holds the active milestone and current status.
- Complete the active milestone before starting optional improvements or unrelated workstreams.
- Update that same plan with verified outcomes, the next action and any concrete blocker; distinguish mock checks from local runtime results.
- Preserve existing local changes and reuse valid authorization within its approved scope. A consumed one-attempt approval is not a retry authorization.

# Git and interaction policy

- The owner directs all implementation work to `develop`. Use the existing `develop` checkout; do not create feature or preservation branches.
- The owner authorizes merging the existing feature work into `develop` and reviewed implementation commits and pushes to `develop` within the agreed scope.
- Preserve staged/unstaged changes and existing history. Do not reset, discard, force-push or delete branches without separate authorization.
- Continue routine implementation, relevant checks and authorized Git operations without asking for the same permission again.
- Ask only for a genuinely unresolved decision, a required private interaction or an action outside existing authorization. Keep any necessary question short, explain its specific cause, and consolidate related missing inputs.
- Keep credentials private, live trading disabled and explicit execution limits intact. An owner password prompt requires owner attendance; a Git instruction does not renew a consumed database attempt.
