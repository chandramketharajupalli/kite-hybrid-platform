package com.kitehybrid.platform.paper.application;

import com.kitehybrid.platform.order.domain.command.OrderSide;
import com.kitehybrid.platform.paper.domain.*;
import com.kitehybrid.platform.shared.domain.Identifiers.*;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;

/** Explicit synthetic fixture loop over existing admission/accounting/execution/EOD services; no strategy or fill engine. */
public final class PaperAutomatedWorkflow {
    private final PaperLedgerRepository repository;
    private final PaperRiskAdmissionCoordinator risk;
    private final PaperSignalAdmissionCoordinator signals;
    private final PaperAutomatedFixtureBook marks;
    private final PaperSyntheticExecutionService execution;
    private final PaperTransactionService transactions;
    private final PaperEodService eod;
    private final Clock clock;
    public PaperAutomatedWorkflow(PaperLedgerRepository repository, PaperRiskAdmissionCoordinator risk,
            PaperSignalAdmissionCoordinator signals, PaperAutomatedFixtureBook marks, Clock clock) {
        this.repository=Objects.requireNonNull(repository);this.risk=Objects.requireNonNull(risk);
        this.signals=Objects.requireNonNull(signals);this.marks=Objects.requireNonNull(marks);this.clock=Objects.requireNonNull(clock);
        execution=new PaperSyntheticExecutionService(repository,clock,risk);
        transactions=new PaperTransactionService(repository,clock);eod=new PaperEodService(repository,clock);
    }
    public PaperSignalReceipt onSignal(PaperSignalRequest request) { return signals.admit(request,marks.get()); }
    /** A mark never creates a fill. The caller must supply separately identified, explicit simulated execution evidence. */
    public PaperTransactionService.Outcome recordEntryEvidence(PaperSignalRequest request, String fillKey,
            PaperFill fill, PaperSessionSchedule schedule) {
        return repository.inAccountTransaction(request.accountId(),locked -> {
            requireEntry(locked,request);requireFillObservation(locked,request.context(),fillKey,fill);
            return execution.recordEvidenceWithinAccountTransaction(locked,request.context(),request.key(),fillKey,fill,schedule);
        });
    }
    public enum ExitReason { NONE, STOP_LOSS, TARGET, EOD }
    /** Values must be explicitly supplied and match the unchanged S01–S06 v1 research definitions. */
    public record ExitInstruction(UUID eventId, Instant observedAt, long quantity,
            BigDecimal stopFraction, BigDecimal targetFraction) {
        public ExitInstruction {
            Objects.requireNonNull(eventId);Objects.requireNonNull(observedAt);
            if(quantity<=0 || stopFraction==null || targetFraction==null
                    || stopFraction.compareTo(new BigDecimal("0.02"))!=0 || targetFraction.compareTo(new BigDecimal("0.02"))!=0)
                throw new IllegalArgumentException("Explicit frozen strategy stop/target fractions required");
        }
    }
    public record ExitResult(ExitReason reason, PaperRiskReceipt admission) { }
    /** Reserves a reducing-only order when its explicit fixture observation triggers protection or EOD; never fills it. */
    public ExitResult onExitObservation(PaperSignalRequest entry, ExitInstruction instruction, PaperSessionSchedule schedule) {
        var observations=marks.get();
        return repository.inAccountTransaction(entry.accountId(),locked -> {
            requireEntry(locked,entry);
            var control=locked.riskControl().orElseThrow();
            if(!control.session().equals(schedule.admissionSession()) || !control.calendarFingerprint().equals(schedule.calendarFingerprint())
                    || !control.policy().approvalReference().equals(schedule.approvalReference()))
                throw new IllegalArgumentException("Protective exit calendar scope mismatch");
            var entryFill=locked.snapshot().fills().values().stream().filter(fill -> fill.orderId().equals(entry.orderId()))
                    .findFirst().orElseThrow(() -> new IllegalStateException("Explicit entry fill evidence required"));
            String key=exitKey(entry,instruction);
            var previous=locked.riskReceipt(key);
            var captured=previous.map(value -> {
                var map=new HashMap<InstrumentId,PaperAdmissionPolicy.Mark>(); value.marks().forEach(mark -> map.put(mark.instrumentId(),mark.mark()));
                return Map.copyOf(map);
            }).orElse(observations);
            var mark=captured.get(entry.signal().instrumentId());
            if(mark==null || !mark.observedAt().equals(instruction.observedAt()) || instruction.observedAt().isAfter(clock.instant())
                    || instruction.observedAt().isBefore(entryFill.filledAt()))
                throw new IllegalArgumentException("Exit must bind its explicit nonfuture fixture observation");
            var reason=exitReason(mark.price(),entryFill.price(),instruction,schedule);
            if(reason==ExitReason.NONE) return new ExitResult(reason,null);
            var id=new OrderId(UUID.nameUUIDFromBytes(("PaperAutomatedReduction.v1|"+entry.accountId().value()+"|"+key).getBytes(StandardCharsets.UTF_8)));
            var order=new PaperOrder(entry.accountId(),id,entry.signal().instrumentId(),OrderSide.SELL,instruction.quantity(),
                    instruction.observedAt(),PaperOrder.State.RECORDED);
            var admission=risk.admitWithinAccountTransaction(locked,entry.context(),key,order,BigDecimal.ZERO,captured,false);
            return new ExitResult(reason,admission);
        });
    }
    public PaperTransactionService.Outcome recordExitEvidence(PaperSignalRequest entry, ExitInstruction instruction,
            String fillKey, PaperFill fill, PaperSessionSchedule schedule) {
        return repository.inAccountTransaction(entry.accountId(),locked -> {
            requireEntry(locked,entry);requireFillObservation(locked,entry.context(),fillKey,fill);
            return execution.recordEvidenceWithinAccountTransaction(locked,entry.context(),exitKey(entry,instruction),fillKey,fill,schedule);
        });
    }
    /** Durable signal and fill evidence reconstructs trigger inputs; this never clears the process recovery gate. */
    public List<PaperSignalRequest> recoverEntries(PaperJournalCommand.SyntheticContext context, PaperAccount.Id account) {
        return repository.inAccountTransaction(account,locked -> {
            PaperJournalReplay.reconcile(locked.genesis(),locked.journal(),locked.snapshot());
            return locked.signalReceipts().stream().filter(PaperSignalReceipt::paperEligible)
                    .map(PaperSignalReceipt::request)
                    .filter(request -> request.accountId().equals(account) && request.context().equals(context)
                        && request.signal().side()==com.kitehybrid.platform.order.domain.Signal.Side.BUY)
                    .filter(request -> locked.snapshot().positions().containsKey(request.signal().instrumentId())
                        && locked.snapshot().positions().get(request.signal().instrumentId()).quantity()>0
                        && locked.snapshot().fills().values().stream().anyMatch(fill -> fill.orderId().equals(request.orderId())))
                    .sorted(Comparator.comparing(request -> request.signal().id().value())).toList();
        });
    }
    public PaperEodService.Result advanceEod(PaperJournalCommand.SyntheticContext context, PaperAccount.Id account, PaperSessionSchedule schedule) {
        return eod.advance(context,account,schedule);
    }
    public PaperJournalReplay.Reconciliation reconcile(PaperJournalCommand.SyntheticContext context, PaperAccount.Id account) {
        return transactions.recover(context,account);
    }
    private static String exitKey(PaperSignalRequest entry, ExitInstruction instruction) { return "exit:"+entry.signal().id().value()+":"+instruction.eventId(); }
    private void requireFillObservation(PaperLedgerRepository.LockedAccount locked, PaperJournalCommand.SyntheticContext context,
            String fillKey, PaperFill fill) {
        var command=new PaperJournalCommand.Fill(context,fillKey,fill);
        if(locked.journal().stream().anyMatch(event -> event.command().receiptKey().equals(command.receiptKey()))) return;
        var now=clock.instant();var mark=marks.get().get(fill.instrumentId());
        var control=locked.riskControl().orElseThrow();
        if(mark==null || mark.price().compareTo(fill.price())!=0 || !mark.observedAt().equals(fill.filledAt())
                || fill.filledAt().isAfter(now) || fill.filledAt().isBefore(now.minus(control.policy().limits().marketDataMaxAge())))
            throw new IllegalArgumentException("Matching current explicit fixture fill observation required");
    }
    private static ExitReason exitReason(BigDecimal price, BigDecimal entryPrice, ExitInstruction instruction, PaperSessionSchedule schedule) {
        if(price.compareTo(entryPrice.multiply(BigDecimal.ONE.subtract(instruction.stopFraction())))<=0) return ExitReason.STOP_LOSS;
        if(price.compareTo(entryPrice.multiply(BigDecimal.ONE.add(instruction.targetFraction())))>=0) return ExitReason.TARGET;
        return !instruction.observedAt().isBefore(schedule.initiateExits())?ExitReason.EOD:ExitReason.NONE;
    }
    private static PaperSignalReceipt requireEntry(PaperLedgerRepository.LockedAccount locked, PaperSignalRequest request) {
        PaperJournalReplay.reconcile(locked.genesis(),locked.journal(),locked.snapshot());
        var receipt=locked.signalReceipt(request.key()).orElseThrow(() -> new IllegalStateException("Signal admission receipt required"));
        if(!receipt.fingerprint().equals(request.fingerprint()) || !receipt.paperEligible()
                || !receipt.accountId().equals(request.accountId()) || !receipt.signalId().equals(request.signal().id().value()))
            throw new IllegalArgumentException("Accepted synthetic signal identity required");
        return receipt;
    }
}
