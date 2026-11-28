# Phase 14.60D proposed paper risk and EOD policy

Status: owner decisions pending. No numerical policy is approved by this document.
The new `PaperAdmissionPolicy` is an unwired synthetic evaluator and EOD planner;
it has no Spring registration, fill generator, execution connection or scheduler.
Synthetic test values are fixtures only. Existing accounting policies are retained.

## Exact proposed decisions

| Control | Proposed semantics | Owner input required |
|---|---|---|
| Order quantity/value | Reject quantities above maximum; value is units × fresh mark × explicit conservative price buffer; equality passes | Maximum integral units, INR value and buffer |
| Position and exposure | Include existing units and every pending BUY; do not net pending SELLs; bound instrument units and aggregate marked buffered exposure | Instrument quantity cap and aggregate INR cap; approve this exposure definition |
| Concurrent positions | Count distinct instruments with inventory or pending BUY, including proposed entry | Maximum count |
| Daily loss | Opening session equity less current cash plus marked inventory equity; includes unrealized loss and charged costs; reject additions at or above limit | INR loss cap; approve opening-equity baseline and treatment of funding adjustments (none permitted by current ledger) |
| Capital | Explicit BUY reservation must cover buffered notional and leave the approved cash reserve; accounting additionally requires actual synthetic fill including charges to fit its reservation | INR cash reserve, conservative reservation/charge model |
| Marks | Require every inventory/pending-entry instrument and proposed instrument; reject missing, future or older-than-bound timestamps; exact age boundary passes | Maximum age and approved mark source/health evidence |
| Emergency halt | Reject every new reservation, including reductions; propose cancellation of all pending reservations; record already committed facts; never manufacture fills | Approve strict halt and operator-assisted exit procedure |
| Restart | Start halted; no new admission until account journal and projections reconcile and unresolved EOD evidence is reviewed; no silent repair | Approve recovery review and authority to resume |
| Entry cutoff | At exact cutoff reject BUYs; cancel pending BUY reservations; permit only owned available-unit SELL reductions subject to all other controls | Trading calendar source, exchange timezone, exact session cutoff instants and holidays |
| Daily-loss reductions | Permit owned-unit SELLs despite breached daily loss; quantity/value, freshness, session and halt controls still apply | Approve this narrow exception |
| Exit deadline | At exact deadline reject all new reservations and cancel every pending reservation | Exact deadline and relation to exchange session |
| Unresolved EOD | Retain units and basis, flag unresolved instruments, block next session pending explicit review; no invented liquidation price, zeroing or overnight eligibility | Approve incident escalation/custody and resolution procedure |

Reuse: the existing `RiskLimits` type supplies quantity, value, position, exposure,
mark-age, buffer and cash-reserve validation. Broker-backed `OrderRiskInput` and
the fixed `cash-v1` durable decision format are intentionally not repurposed as
paper decisions. A future integration needs its own versioned durable approval
receipt binding policy, account revision, session, observations and proposal.
The pure decision returned here does not authorize execution or certify an
owner approval reference. No existing risk defaults or contracts were modified.

## Implementation boundary

The evaluator accepts explicit policy/session/mark evidence, injected UTC clock,
halt, recovery and unresolved flags. Missing policy rejects. Arithmetic overflow
and invalid evidence reject. Pending BUYs consume capital and exposure before a
fill; reserved SELL units cannot be admitted twice. EOD planning only returns
identities: cancellations must be applied through the existing journaled service.
It never cancels broker orders or creates synthetic fills.

Operational integration remains gated on durable halt/session/approval evidence,
an authoritative calendar/mark snapshot, and evaluation plus reservation under
the same account lock. Caller-provided booleans are test inputs, not durable
readiness evidence. No runtime paper admission route has been enabled.

Tests cover missing approval, halt/recovery/EOD gates, equality boundaries,
quantity/value/exposure/capital limits, pending exposure/concurrent instruments,
stale/future/missing marks, cutoff and deadline, daily marked loss, owned-unit
reductions and EOD preservation. Actual fresh results are in the execution report.

## Authentication and compliance continuation

The existing mock callback/authentication suites remain part of Java validation.
No real Kite API, password or TOTP operation is authorized here. The account
clarification questions in `phase-14.60b-authentication-compliance.md` remain the
owner review packet: account classification and broker acceptance, supported
order types, static-IP registration, login lifecycle, attributable retention and
derivative-output permissions, rate caps and audit custody. These are unresolved
questions, not newly verified legal or broker guidance. No external message sent.
