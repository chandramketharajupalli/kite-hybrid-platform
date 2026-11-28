# Phase 14.60E consolidated synthetic paper policy approval

Owner approved the consolidated synthetic paper policy in this session on
2026-11-28, reference `PHASE-14.60E-SYNTHETIC-PAPER-POLICY-01`. No real-trading
activation or database execution approval is included.

Use INR100,000 virtual funding; fixed INR10,000 order and instrument exposure
caps, INR60,000 aggregate exposure, five concurrent instruments, INR1,000 daily
net loss, INR20,000 minimum available cash after reservations, 100 units/order
and instrument, five-second mark age and multiplier1.005. Exposure includes all
inventory and pending BUY units; pending SELLs do not reduce it. Valuation uses
fresh marks and the buffer. Equality passes each maximum, while loss at or above
INR1,000 blocks new exposure. Five instruments each capped10% imply at most50%
under those caps; the independent60% aggregate cap remains a further ceiling.

Proposed decisions resolving differences from Phase D:

1. Include the0.5% buffer inside the order/instrument/exposure caps. Add explicit
   synthetic charges to the cash reservation. No implicit cost schedule or
   price rounding is introduced. Reusing an order/fill key must replay its
   original durable result rather than re-evaluate at a newer price.
2. No averaging down means reject a BUY in an owned instrument when its fresh
   mark is below entry-inclusive weighted-average inventory cost per unit.
   Reject missing/unavailable evidence; no leverage or shorts.
3. Measure daily loss as approved session-opening equity minus current equity
   (cash plus marked inventory), including realized and unrealized P&L and actual
   explicit synthetic charges. No external funding changes during the session.
   The loss threshold stays INR1,000, rather than floating with gains.
4. Missing/future/stale portfolio marks make daily loss unknown and latch a risk
   halt blocking new exposure. Explicitly authorized owned-unit reductions may
   proceed with a fresh mark for their own instrument. They cannot fabricate
   execution or short inventory; stale own-instrument evidence blocks them.
5. Separate risk halt from emergency stop. Risk halt blocks BUYs but preserves
   owner-authorized reducing SELLs. Emergency stop defaults true and blocks all
   admission until an explicit owner recovery authorization permits reductions.
   No automatic restart or automatic clearing of a loss/staleness halt.
6. Reducing SELLs remain bound by available owned units and100 units/order;
   entry-only value/exposure/capital/concurrent-position/daily-loss restrictions
   must not trap a position. Approve this explicit exception to the order-value
   cap for authorized reductions.
7. Bind the existing versioned exchange calendar to the session, requiring an
   explicit expected normal session with sufficient trading hours. Unknown days,
   holidays, shortened or special sessions fail closed pending explicit session
   evidence. No weekday-only calendar or guessed holiday list.
8. Asia/Kolkata normal session: earliest BUY09:20 plus explicit indicator warm-up;
   reject new entries at14:45; keep previously pending entries until cancellation
   at15:00; initiate reducing-only exits at15:10; target completion15:15; reconcile
   at/after calendar close. Phase D cancelled entries already at14:45 and blocked
   every action at15:15. The new staged schedule replaces those semantics only
   when explicitly selected. Deadline is a target, not authority to erase units.
9. At/after15:15 retain unresolved positions and latch halt. Permit separately
   authorized late reductions until actual calendar close with valid evidence;
   no new exposure, fabricated fills or automatic overnight acceptance. Final
   reconciliation after close blocks the next session if positions, pending
   reservations or mismatches remain. Restart always requires replay and explicit
   resume authorization, even when the prior process had entries enabled.

Approval reference proposed: `PHASE-14.60E-SYNTHETIC-PAPER-POLICY-01`, binding all
nine decisions above and the numeric inputs. This document does not authorize
operational PostgreSQL startup or disposable database migrations; those have
separately scoped execution packets. No policy here applies to real trading.
