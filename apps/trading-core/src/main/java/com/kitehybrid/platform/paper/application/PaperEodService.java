package com.kitehybrid.platform.paper.application;

import com.kitehybrid.platform.order.domain.command.OrderSide;
import com.kitehybrid.platform.paper.domain.*;
import com.kitehybrid.platform.shared.domain.Identifiers.*;
import java.time.Clock;
import java.util.*;

/** Deterministic scheduler tick over the existing ledger; never submits orders or manufactures fills. */
public final class PaperEodService {
    private final PaperLedgerRepository repository;
    private final PaperTransactionService transactions;
    private final Clock clock;
    public PaperEodService(PaperLedgerRepository repository, Clock clock) {
        this.repository=Objects.requireNonNull(repository); this.clock=Objects.requireNonNull(clock);
        transactions=new PaperTransactionService(repository,clock);
    }
    public record Result(PaperSessionSchedule.Phase phase, Set<OrderId> cancelled,
            Map<InstrumentId,Long> reductionsRequired, Set<InstrumentId> unresolved,
            boolean finalReconciled, String stateHash) {
        public Result {
            cancelled=Set.copyOf(cancelled); reductionsRequired=Map.copyOf(reductionsRequired); unresolved=Set.copyOf(unresolved);
        }
    }
    public Result advance(PaperJournalCommand.SyntheticContext context, PaperAccount.Id account, PaperSessionSchedule schedule) {
        return repository.inAccountTransaction(account, locked -> {
            var control=locked.riskControl().orElseThrow(() -> new IllegalStateException("Paper policy required"));
            if (!control.scenario().equals(context.scenario()) || !control.session().equals(schedule.admissionSession())
                    || !control.calendarFingerprint().equals(schedule.calendarFingerprint())
                    || !control.policy().approvalReference().equals(schedule.approvalReference()))
                throw new IllegalArgumentException("Paper EOD scope mismatch");
            var now=clock.instant(); var phase=schedule.phase(now);
            PaperJournalReplay.reconcile(locked.genesis(),locked.journal(),locked.snapshot());
            boolean cutoff=!now.isBefore(schedule.entryCutoff());
            boolean cancellation=!now.isBefore(schedule.cancelEntries());
            boolean exit=!now.isBefore(schedule.initiateExits());
            boolean deadline=!now.isBefore(schedule.targetDeadline());
            boolean closed=!now.isBefore(schedule.marketClose());
            Set<OrderId> cancelled=new HashSet<>();
            for (var order:List.copyOf(locked.snapshot().orders().values())) {
                if (order.state()!=PaperOrder.State.RESERVED) continue;
                if (closed || control.emergencyStop() || (order.side()==OrderSide.BUY && (cancellation || control.riskHalt()))) {
                    String key="eod:"+order.id().value();
                    transactions.executeWithinAccountTransaction(locked,
                            new PaperJournalCommand.Cancel(context,key,account,order.id(),now));
                    cancelled.add(order.id());
                }
            }
            Map<InstrumentId,Long> reducing=new HashMap<>(); Set<InstrumentId> unresolved=new HashSet<>();
            for (var position:locked.snapshot().positions().values()) {
                if (position.quantity()>0 && deadline) unresolved.add(position.instrumentId());
                if (position.availableUnits()>0 && exit && !closed) reducing.put(position.instrumentId(),position.availableUnits());
            }
            boolean incident=control.unresolvedEod() || !unresolved.isEmpty();
            var checked=PaperJournalReplay.reconcile(locked.genesis(),locked.journal(),locked.snapshot());
            boolean halt=control.riskHalt() || exit || incident;
            boolean entries=control.entriesAuthorized() && !cutoff;
            boolean reductions=control.reductionsAuthorized() && !closed;
            if (halt!=control.riskHalt() || entries!=control.entriesAuthorized()
                    || reductions!=control.reductionsAuthorized() || incident!=control.unresolvedEod()) {
                locked.replaceRiskControl(control.revision(),control.transition(control.emergencyStop(),halt,entries,reductions,
                        incident,control.recoveryEpoch(),checked.stateHash(),
                        "EOD:"+schedule.calendarFingerprint()+":"+phase,now));
            }
            return new Result(phase,cancelled,reducing,unresolved,closed && unresolved.isEmpty()
                    && locked.snapshot().reservations().isEmpty(),checked.stateHash());
        });
    }
}
