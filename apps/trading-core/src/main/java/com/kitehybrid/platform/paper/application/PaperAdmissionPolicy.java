package com.kitehybrid.platform.paper.application;

import com.kitehybrid.platform.order.domain.command.OrderSide;
import com.kitehybrid.platform.paper.domain.*;
import com.kitehybrid.platform.risk.domain.RiskLimits;
import com.kitehybrid.platform.shared.domain.Identifiers.InstrumentId;
import com.kitehybrid.platform.shared.domain.Identifiers.OrderId;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.*;

/** Unwired synthetic policy evaluator. No defaults, dispatch, activation or risk bypass.
 * A future coordinator must evaluate and reserve under the same account transaction.
 */
public final class PaperAdmissionPolicy {
    public record Policy(String approvalReference, RiskLimits limits, int maxConcurrentPositions,
                         BigDecimal maxDailyLoss, BigDecimal maxInstrumentExposure, boolean allowAveragingDown) {
        public Policy(String reference, RiskLimits limits, int concurrent, BigDecimal loss) {
            this(reference, limits, concurrent, loss, limits.maxExposure(), true);
        }
        public Policy {
            Objects.requireNonNull(limits); Objects.requireNonNull(maxDailyLoss); Objects.requireNonNull(maxInstrumentExposure);
            if (approvalReference == null || approvalReference.isBlank() || maxConcurrentPositions <= 0
                    || maxDailyLoss.signum() <= 0 || maxDailyLoss.precision() > 36
                    || Math.abs((long) maxDailyLoss.scale()) > 18 || maxInstrumentExposure.signum() <= 0
                    || maxInstrumentExposure.precision() > 36 || Math.abs((long) maxInstrumentExposure.scale()) > 18)
                throw new IllegalArgumentException("Explicit paper policy required");
        }
    }
    public record Mark(BigDecimal price, Instant observedAt) {
        public Mark {
            Objects.requireNonNull(price); Objects.requireNonNull(observedAt);
            if (price.signum() <= 0 || price.precision() > 36 || Math.abs((long) price.scale()) > 18)
                throw new IllegalArgumentException("Invalid paper mark");
        }
    }
    /** Session instants and opening equity must come from verified account/session evidence. */
    public record Session(Instant opensAt, Instant entryCutoff, Instant exitDeadline, BigDecimal openingEquity) {
        public Session {
            Objects.requireNonNull(opensAt); Objects.requireNonNull(entryCutoff); Objects.requireNonNull(exitDeadline);
            Objects.requireNonNull(openingEquity);
            if (!opensAt.isBefore(entryCutoff) || !entryCutoff.isBefore(exitDeadline) || openingEquity.signum() <= 0)
                throw new IllegalArgumentException("Invalid paper session evidence");
        }
    }
    public enum Reason {
        APPROVED, POLICY_UNAPPROVED, HALTED, RECOVERY_REQUIRED, SESSION_CLOSED, ENTRY_CUTOFF,
        UNRESOLVED_EOD, STALE_MARK, INVALID_ORDER, QUANTITY_LIMIT, VALUE_LIMIT, EXPOSURE_LIMIT,
        CONCURRENT_POSITION_LIMIT, DAILY_LOSS_LIMIT, CAPITAL_UNAVAILABLE, OWNED_UNITS_UNAVAILABLE,
        AVERAGING_DOWN
    }
    public record Decision(Reason reason, Instant evaluatedAt, String approvalReference) {
        public boolean approved() { return reason == Reason.APPROVED; }
    }
    private final Clock clock;
    public PaperAdmissionPolicy(Clock clock) { this.clock = Objects.requireNonNull(clock); }

    public Decision evaluate(Optional<Policy> approvedPolicy, PaperLedger ledger, PaperOrder order,
                             BigDecimal cashBound, Map<InstrumentId, Mark> marks, Session session,
                             boolean emergencyStop, boolean reconciledAfterRestart, boolean unresolvedEod) {
        Instant now = clock.instant();
        if (approvedPolicy.isEmpty()) return new Decision(Reason.POLICY_UNAPPROVED, now, "UNAPPROVED");
        Policy policy = approvedPolicy.orElseThrow();
        Reason reason;
        try { reason = check(policy, ledger, order, cashBound, Map.copyOf(marks), session, now,
                emergencyStop, reconciledAfterRestart, unresolvedEod); }
        catch (RuntimeException invalidEvidence) { reason = Reason.INVALID_ORDER; }
        return new Decision(reason, now, policy.approvalReference());
    }

    private Reason check(Policy policy, PaperLedger ledger, PaperOrder order, BigDecimal cashBound,
                         Map<InstrumentId, Mark> marks, Session session, Instant now,
                         boolean halted, boolean recovered, boolean unresolved) {
        var limits = policy.limits();
        if (!limits.enabled() || !limits.configured()) return Reason.POLICY_UNAPPROVED;
        if (halted) return Reason.HALTED;
        if (!recovered) return Reason.RECOVERY_REQUIRED;
        if (unresolved) return Reason.UNRESOLVED_EOD;
        if (now.isBefore(session.opensAt()) || !now.isBefore(session.exitDeadline())) return Reason.SESSION_CLOSED;
        if (!ledger.account().id().equals(order.accountId()) || order.state() != PaperOrder.State.RECORDED
                || ledger.orders().containsKey(order.id()) || order.recordedAt().isAfter(now)) return Reason.INVALID_ORDER;
        boolean entry = order.side() == OrderSide.BUY;
        if (entry && !now.isBefore(session.entryCutoff())) return Reason.ENTRY_CUTOFF;
        if (order.quantity() > limits.maxOrderQuantity()) return Reason.QUANTITY_LIMIT;

        Set<InstrumentId> occupied = new HashSet<>();
        Map<InstrumentId, Long> units = new HashMap<>();
        ledger.positions().forEach((id, p) -> { if (p.quantity() > 0) units.put(id, p.quantity()); });
        for (var pending : ledger.orders().values()) {
            if (pending.state() == PaperOrder.State.RESERVED && pending.side() == OrderSide.BUY)
                units.merge(pending.instrumentId(), pending.quantity(), Math::addExact);
        }
        if (entry) occupied.addAll(units.keySet());
        occupied.add(order.instrumentId());
        for (var id : occupied) {
            var mark = marks.get(id);
            if (mark == null || mark.observedAt().isAfter(now)
                    || mark.observedAt().isBefore(now.minus(limits.marketDataMaxAge()))) return Reason.STALE_MARK;
        }
        BigDecimal orderValue = marks.get(order.instrumentId()).price().multiply(BigDecimal.valueOf(order.quantity()))
                .multiply(limits.priceBuffer());
        if (entry && orderValue.compareTo(limits.maxOrderValue()) > 0) return Reason.VALUE_LIMIT;
        BigDecimal equity = ledger.account().cash();
        if (entry) for (var position : ledger.positions().values()) {
            if (position.quantity() > 0) equity = equity.add(marks.get(position.instrumentId()).price()
                    .multiply(BigDecimal.valueOf(position.quantity())));
        }
        // Loss blocks additions; an owned-unit reduction remains eligible under every other check.
        if (entry && session.openingEquity().subtract(equity).compareTo(policy.maxDailyLoss()) >= 0)
            return Reason.DAILY_LOSS_LIMIT;
        if (entry) {
            var owned = ledger.positions().get(order.instrumentId());
            if (!policy.allowAveragingDown() && owned != null && owned.quantity() > 0
                    && marks.get(order.instrumentId()).price().multiply(BigDecimal.valueOf(owned.quantity()))
                    .compareTo(owned.inventoryCost()) < 0) return Reason.AVERAGING_DOWN;
            units.merge(order.instrumentId(), order.quantity(), Math::addExact);
            if (units.size() > policy.maxConcurrentPositions()) return Reason.CONCURRENT_POSITION_LIMIT;
            if (units.get(order.instrumentId()) > limits.maxPositionQuantity()) return Reason.EXPOSURE_LIMIT;
            if (marks.get(order.instrumentId()).price().multiply(BigDecimal.valueOf(units.get(order.instrumentId())))
                    .multiply(limits.priceBuffer()).compareTo(policy.maxInstrumentExposure()) > 0) return Reason.EXPOSURE_LIMIT;
            BigDecimal exposure = BigDecimal.ZERO;
            for (var item : units.entrySet()) exposure = exposure.add(marks.get(item.getKey()).price()
                    .multiply(BigDecimal.valueOf(item.getValue())).multiply(limits.priceBuffer()));
            if (exposure.compareTo(limits.maxExposure()) > 0) return Reason.EXPOSURE_LIMIT;
            if (cashBound.compareTo(orderValue) < 0
                    || cashBound.add(limits.cashReserve()).compareTo(ledger.account().availableCash()) > 0)
                return Reason.CAPITAL_UNAVAILABLE;
        } else {
            var position = ledger.positions().get(order.instrumentId());
            if (cashBound.signum() != 0 || position == null || position.availableUnits() < order.quantity())
                return Reason.OWNED_UNITS_UNAVAILABLE;
        }
        return Reason.APPROVED;
    }

    public record EodPlan(Set<OrderId> cancelReservations, Set<InstrumentId> unresolvedPositions,
                          boolean reducingOnly, boolean blockNextSession) {
        public EodPlan { cancelReservations = Set.copyOf(cancelReservations); unresolvedPositions = Set.copyOf(unresolvedPositions); }
    }
    /** Proposed actions only. Caller must journal cancellations, never invent fills or zero inventory. */
    public EodPlan planEod(PaperLedger ledger, Session session, boolean emergencyStop) {
        Instant now = clock.instant();
        boolean cutoff = !now.isBefore(session.entryCutoff());
        boolean deadline = !now.isBefore(session.exitDeadline());
        Set<OrderId> cancel = new HashSet<>(); Set<InstrumentId> unresolved = new HashSet<>();
        ledger.orders().forEach((id, order) -> {
            if (order.state() == PaperOrder.State.RESERVED && (emergencyStop || deadline
                    || (cutoff && order.side() == OrderSide.BUY))) cancel.add(id);
        });
        if (deadline) ledger.positions().forEach((id, position) -> { if (position.quantity() > 0) unresolved.add(id); });
        return new EodPlan(cancel, unresolved, cutoff || emergencyStop, !unresolved.isEmpty());
    }
}
