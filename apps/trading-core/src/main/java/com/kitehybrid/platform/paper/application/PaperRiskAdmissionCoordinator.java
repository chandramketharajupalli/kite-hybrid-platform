package com.kitehybrid.platform.paper.application;

import com.kitehybrid.platform.order.domain.command.OrderSide;
import com.kitehybrid.platform.paper.domain.*;
import com.kitehybrid.platform.shared.domain.Identifiers.InstrumentId;
import java.math.BigDecimal;
import java.time.Clock;
import java.util.*;

/** Synthetic-only durable risk/admission coordination. No Spring registration or broker capability. */
public final class PaperRiskAdmissionCoordinator {
    private final PaperLedgerRepository repository;
    private final Clock clock;
    private final PaperAdmissionPolicy evaluator;
    private final PaperTransactionService transactions;
    private final String epoch = UUID.randomUUID().toString();
    public PaperRiskAdmissionCoordinator(PaperLedgerRepository repository, Clock clock) {
        this.repository = Objects.requireNonNull(repository); this.clock = Objects.requireNonNull(clock);
        evaluator = new PaperAdmissionPolicy(clock); transactions = new PaperTransactionService(repository, clock);
    }
    public record RecoveryAuthorization(String reference, boolean clearEmergencyStop, boolean clearRiskHalt,
                                        boolean allowEntries, boolean allowReducingExits) {
        public RecoveryAuthorization {
            if (reference == null || reference.isBlank()) throw new IllegalArgumentException("Explicit recovery authorization required");
        }
    }
    public PaperRiskControl initializeSyntheticPolicy(PaperJournalCommand.SyntheticContext context, PaperAccount.Id account,
            PaperAdmissionPolicy.Policy policy, PaperAdmissionPolicy.Session session, String authorizationReference) {
        return initialize(context,account,policy,session,"",authorizationReference);
    }
    public PaperRiskControl initializeSyntheticPolicy(PaperJournalCommand.SyntheticContext context, PaperAccount.Id account,
            PaperAdmissionPolicy.Policy policy, PaperSessionSchedule schedule, String authorizationReference) {
        if (!policy.approvalReference().equals(schedule.approvalReference())) throw new IllegalArgumentException("Paper calendar approval mismatch");
        return initialize(context,account,policy,schedule.admissionSession(),schedule.calendarFingerprint(),authorizationReference);
    }
    private PaperRiskControl initialize(PaperJournalCommand.SyntheticContext context, PaperAccount.Id account,
            PaperAdmissionPolicy.Policy policy, PaperAdmissionPolicy.Session session, String calendarFingerprint, String authorizationReference) {
        Objects.requireNonNull(context);
        return repository.inAccountTransaction(account, locked -> {
            reconcile(locked);
            if (locked.riskControl().isPresent()) throw new IllegalStateException("PAPER_RISK_POLICY_ALREADY_INITIALIZED");
            var control = new PaperRiskControl(PaperRiskControl.VERSION, account, context.scenario(), policy, session, 0,
                    true, true, false, false, false, "", PaperJournalEntry.ROOT, authorizationReference, calendarFingerprint, clock.instant());
            locked.replaceRiskControl(-1, control); return control;
        });
    }
    /** Replay alone never resumes. A new coordinator process always has a different recovery epoch. */
    public PaperRiskControl recover(PaperAccount.Id account, RecoveryAuthorization authorization) {
        Objects.requireNonNull(authorization);
        return repository.inAccountTransaction(account, locked -> {
            var recovered = reconcile(locked);
            var current = locked.riskControl().orElseThrow(() -> new IllegalStateException("PAPER_RISK_POLICY_REQUIRED"));
            // Session rollover/unresolved positions require their own explicit resolution; never clear them here.
            boolean emergency = current.emergencyStop() && !authorization.clearEmergencyStop();
            boolean risk = current.riskHalt() && !authorization.clearRiskHalt();
            var next = current.transition(emergency, risk, authorization.allowEntries(), authorization.allowReducingExits(),
                    current.unresolvedEod(), epoch, recovered.stateHash(), authorization.reference(), clock.instant());
            locked.replaceRiskControl(current.revision(), next); return next;
        });
    }
    /** Latches only. Clearing requires recover with explicit authorization and fresh reconciliation. */
    public PaperRiskControl setHalt(PaperAccount.Id account, boolean emergencyStop, boolean riskHalt, String reference) {
        return repository.inAccountTransaction(account, locked -> {
            var current = locked.riskControl().orElseThrow();
            var next = current.transition(current.emergencyStop() || emergencyStop, current.riskHalt() || riskHalt,
                    false, current.reductionsAuthorized(), current.unresolvedEod(), current.recoveryEpoch(),
                    current.recoveryStateHash(), reference, clock.instant());
            locked.replaceRiskControl(current.revision(), next); return next;
        });
    }
    public PaperRiskReceipt admit(PaperJournalCommand.SyntheticContext context, String key, PaperOrder order,
            BigDecimal cashBound, Map<InstrumentId, PaperAdmissionPolicy.Mark> marks) {
        return admit(context, key, order, cashBound, marks, false);
    }
    /** Warm-up proof is explicit and bound into the immutable request/evidence receipt. */
    public PaperRiskReceipt admit(PaperJournalCommand.SyntheticContext context, String key, PaperOrder order,
            BigDecimal cashBound, Map<InstrumentId, PaperAdmissionPolicy.Mark> marks, boolean indicatorWarmupComplete) {
        return repository.inAccountTransaction(order.accountId(), locked ->
                admitWithinAccountTransaction(locked, context, key, order, cashBound, marks, indicatorWarmupComplete));
    }
    /** Uses the caller's already-held account transaction; risk, reservation and outer receipts commit together. */
    public PaperRiskReceipt admitWithinAccountTransaction(PaperLedgerRepository.LockedAccount locked,
            PaperJournalCommand.SyntheticContext context, String key, PaperOrder order,
            BigDecimal cashBound, Map<InstrumentId, PaperAdmissionPolicy.Mark> marks, boolean indicatorWarmupComplete) {
        var command = new PaperJournalCommand.Reserve(context, key, order, cashBound);
        var observations = Map.copyOf(marks);
        String commandHash = PaperLedgerFingerprint.hash("PaperRiskRequest.v1", command.payloadHash(), indicatorWarmupComplete);
        var evidence = observations.entrySet().stream().map(item -> new PaperRiskReceipt.Observation(item.getKey(), item.getValue())).toList();
        String evidenceHash = PaperRiskReceipt.evidenceOf(evidence, indicatorWarmupComplete);
        if (!locked.snapshot().account().id().equals(order.accountId()))
            throw new IllegalArgumentException("Paper account scope mismatch");
            var checked = reconcile(locked);
            var previous = locked.riskReceipt(key);
            if (previous.isPresent()) {
                if (!previous.orElseThrow().commandHash().equals(commandHash)) throw new IllegalArgumentException("PAPER_RISK_IDEMPOTENCY_CONFLICT");
                return previous.orElseThrow();
            }
            var control = locked.riskControl();
            var reason = PaperAdmissionPolicy.Reason.POLICY_UNAPPROVED;
            boolean entry = order.side() == OrderSide.BUY;
            if (control.isPresent()) {
                var state = control.orElseThrow();
                if (!state.scenario().equals(context.scenario())) throw new IllegalArgumentException("PAPER_RISK_SCENARIO_CONFLICT");
                if (!state.recoveryEpoch().equals(epoch)) reason = PaperAdmissionPolicy.Reason.RECOVERY_REQUIRED;
                else if (state.emergencyStop() || (entry && (state.riskHalt() || !state.entriesAuthorized()))
                        || (!entry && !state.reductionsAuthorized())) reason = PaperAdmissionPolicy.Reason.HALTED;
                else if (entry && !indicatorWarmupComplete) reason = PaperAdmissionPolicy.Reason.INVALID_ORDER;
                else {
                    // A risk/unresolved halt must preserve explicitly authorized reductions until calendar close.
                    reason = evaluator.evaluate(Optional.of(state.policy()), locked.snapshot(), order, cashBound, observations,
                            state.session(), false, true, entry && state.unresolvedEod()).reason();
                    if (entry && (reason == PaperAdmissionPolicy.Reason.STALE_MARK || reason == PaperAdmissionPolicy.Reason.DAILY_LOSS_LIMIT)) {
                        var halted = state.transition(false, true, false, state.reductionsAuthorized(), state.unresolvedEod(),
                                state.recoveryEpoch(), checked.stateHash(), "AUTOMATIC-" + reason.name(), clock.instant());
                        locked.replaceRiskControl(state.revision(), halted); control = Optional.of(halted);
                    }
                }
            }
            PaperTransactionService.Outcome outcome = null;
            if (reason == PaperAdmissionPolicy.Reason.APPROVED)
                outcome = transactions.executeWithinAccountTransaction(locked, command);
            var receipt = new PaperRiskReceipt(PaperRiskReceipt.VERSION, order.accountId(), key, commandHash, evidenceHash,
                    command, evidence,
                    indicatorWarmupComplete, control.map(PaperRiskControl::revision).orElse(-1L), locked.snapshot().account().revision(), reason,
                    clock.instant(), outcome);
            locked.appendRiskReceipt(receipt); return receipt;
    }
    public boolean recovered(PaperRiskControl control) { return epoch.equals(Objects.requireNonNull(control).recoveryEpoch()); }
    PaperRiskControl requireRecovered(PaperLedgerRepository.LockedAccount locked) {
        var control = locked.riskControl().orElseThrow(() -> new IllegalStateException("PAPER_RISK_POLICY_REQUIRED"));
        if (!epoch.equals(control.recoveryEpoch())) throw new IllegalStateException("PAPER_RECOVERY_REQUIRED");
        return control;
    }
    private static PaperJournalReplay.Reconciliation reconcile(PaperLedgerRepository.LockedAccount locked) {
        return PaperJournalReplay.reconcile(locked.genesis(), locked.journal(), locked.snapshot());
    }
}
