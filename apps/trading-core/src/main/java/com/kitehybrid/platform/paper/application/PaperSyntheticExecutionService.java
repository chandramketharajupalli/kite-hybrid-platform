package com.kitehybrid.platform.paper.application;

import com.kitehybrid.platform.order.domain.command.OrderSide;
import com.kitehybrid.platform.paper.domain.*;
import java.time.Clock;
import java.util.Objects;

/** Records explicit synthetic execution evidence behind durable admission; no fill generation or broker path. */
public final class PaperSyntheticExecutionService {
    private final PaperLedgerRepository repository;
    private final PaperTransactionService transactions;
    private final Clock clock;
    private final PaperRiskAdmissionCoordinator risk;
    public PaperSyntheticExecutionService(PaperLedgerRepository repository, Clock clock, PaperRiskAdmissionCoordinator risk) {
        this.repository=Objects.requireNonNull(repository); this.clock=Objects.requireNonNull(clock);
        this.risk=Objects.requireNonNull(risk);
        transactions=new PaperTransactionService(repository,clock);
    }
    public PaperTransactionService.Outcome recordEvidence(PaperJournalCommand.SyntheticContext context,
            String admissionKey, String fillKey, PaperFill fill, PaperSessionSchedule schedule) {
        return repository.inAccountTransaction(fill.accountId(),locked ->
                recordEvidenceWithinAccountTransaction(locked,context,admissionKey,fillKey,fill,schedule));
    }
    /** Allows an outer fixture-observation guard and the existing fill transition to share the account transaction. */
    public PaperTransactionService.Outcome recordEvidenceWithinAccountTransaction(PaperLedgerRepository.LockedAccount locked,
            PaperJournalCommand.SyntheticContext context, String admissionKey, String fillKey, PaperFill fill, PaperSessionSchedule schedule) {
            if(!locked.snapshot().account().id().equals(fill.accountId())) throw new IllegalArgumentException("Paper fill account mismatch");
            PaperJournalReplay.reconcile(locked.genesis(),locked.journal(),locked.snapshot());
            var admission=locked.riskReceipt(admissionKey).orElseThrow(() -> new IllegalStateException("Admission evidence required"));
            var control=locked.riskControl().orElseThrow();
            if (!admission.approved() || !admission.request().context().equals(context)
                    || !admission.request().order().id().equals(fill.orderId())
                    || !control.scenario().equals(context.scenario()) || !control.session().equals(schedule.admissionSession())
                    || !control.calendarFingerprint().equals(schedule.calendarFingerprint())
                    || !control.policy().approvalReference().equals(schedule.approvalReference()))
                throw new IllegalArgumentException("Paper execution scope mismatch");
            var command=new PaperJournalCommand.Fill(context,fillKey,fill);
            // Existing accepted evidence must replay even after a halt or the end of its session.
            boolean replay=locked.journal().stream().anyMatch(event -> event.command().receiptKey().equals(command.receiptKey()));
            if (!replay) {
                risk.requireRecovered(locked);
                var now=clock.instant();
                if (control.emergencyStop() || fill.filledAt().isBefore(schedule.earliestEntry())
                        || !fill.filledAt().isBefore(schedule.marketClose()) || fill.filledAt().isAfter(now)
                        || (fill.side()==OrderSide.BUY && (control.riskHalt() || !fill.filledAt().isBefore(schedule.cancelEntries()))))
                    throw new IllegalStateException("Paper execution evidence outside authorized session");
            }
            return transactions.executeWithinAccountTransaction(locked,command);
    }
}
