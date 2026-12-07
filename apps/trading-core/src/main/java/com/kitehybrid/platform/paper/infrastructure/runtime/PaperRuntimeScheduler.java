package com.kitehybrid.platform.paper.infrastructure.runtime;

import com.kitehybrid.platform.historical.domain.TradingCalendar;
import com.kitehybrid.platform.paper.application.*;
import com.kitehybrid.platform.paper.domain.*;
import com.kitehybrid.platform.shared.domain.Identifiers.InstrumentId;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.*;
import org.springframework.scheduling.annotation.Scheduled;

/** Opt-in clock hook: cancellation/reductions/close proof only, never entries, fills or automatic recovery. */
public final class PaperRuntimeScheduler {
    private final PaperLedgerRepository repository;
    private final PaperRiskAdmissionCoordinator risk;
    private final PaperAutomatedWorkflow workflow;
    private final PaperAutomatedFixtureBook marks;
    private final PaperSessionLifecycle lifecycle;
    private final TradingCalendar calendar;
    private final Clock clock;
    private final PaperAccount.Id account;
    public record Snapshot(String status, PaperSessionSchedule.Phase phase, int reductionsAdmitted, boolean closeRecorded) { }
    private volatile Snapshot latest=new Snapshot("NOT_RUN",null,0,false);
    public PaperRuntimeScheduler(PaperLedgerRepository repository,PaperRiskAdmissionCoordinator risk,
            PaperAutomatedWorkflow workflow,PaperAutomatedFixtureBook marks,PaperSessionLifecycle lifecycle,
            TradingCalendar calendar,Clock clock,PaperAccount.Id account){
        this.repository=Objects.requireNonNull(repository);this.risk=Objects.requireNonNull(risk);this.workflow=Objects.requireNonNull(workflow);
        this.marks=Objects.requireNonNull(marks);this.lifecycle=Objects.requireNonNull(lifecycle);this.calendar=Objects.requireNonNull(calendar);
        this.clock=Objects.requireNonNull(clock);this.account=Objects.requireNonNull(account);
    }
    @Scheduled(fixedDelay=1000)
    public void scheduledTick(){latest=tick();}
    public Snapshot latest(){return latest;}
    public Snapshot tick(){
        try{
            var control=repository.inAccountTransaction(account,locked->{
                PaperJournalReplay.reconcile(locked.genesis(),locked.journal(),locked.snapshot());
                return locked.riskControl().orElseThrow();
            });
            var context=new PaperJournalCommand.SyntheticContext(control.scenario());
            var day=control.session().opensAt().atZone(TradingCalendar.NSE_ZONE).toLocalDate();
            var schedule=PaperSessionSchedule.normal(calendar,control.calendarFingerprint(),control.policy().approvalReference(),day,control.session().openingEquity());
            var result=workflow.advanceEod(context,account,schedule);
            int admitted=0;boolean missingEvidence=false;Set<InstrumentId> visited=new HashSet<>();
            if(!result.reductionsRequired().isEmpty() && !control.emergencyStop() && control.reductionsAuthorized() && risk.recovered(control)){
                var observations=marks.get();
                for(var entry:workflow.recoverEntries(context,account)){
                    var instrument=entry.signal().instrumentId();
                    if(!visited.add(instrument))continue;
                    Long units=result.reductionsRequired().get(instrument);if(units==null||units<=0)continue;
                    var mark=observations.get(instrument);var now=clock.instant();
                    if(mark==null||mark.observedAt().isAfter(now)||mark.observedAt().isBefore(now.minus(control.policy().limits().marketDataMaxAge()))){missingEvidence=true;continue;}
                    var event=UUID.nameUUIDFromBytes(("PaperScheduledReduction.v1|"+account.value()+"|"+instrument.value()+"|"+mark.observedAt())
                            .getBytes(StandardCharsets.UTF_8));
                    var instruction=new PaperAutomatedWorkflow.ExitInstruction(event,mark.observedAt(),
                            Math.min(units,control.policy().limits().maxOrderQuantity()),new BigDecimal("0.02"),new BigDecimal("0.02"));
                    var reduced=workflow.onExitObservation(entry,instruction,schedule);
                    if(reduced.admission()!=null&&reduced.admission().approved())admitted++;
                }
            }
            // A late fill can flatten the ledger while the missed-target incident remains latched.
            boolean unresolvedEod = control.unresolvedEod() || !result.unresolved().isEmpty();
            boolean closed=false;
            if(result.phase()==PaperSessionSchedule.Phase.CLOSED&&result.finalReconciled()&&!unresolvedEod){
                lifecycle.closeSession(context,account,schedule,"");closed=true;
            }
            String status=unresolvedEod?"UNRESOLVED_EOD":closed?"SESSION_CLOSED":
                    missingEvidence?"EXECUTION_EVIDENCE_REQUIRED":"TICK_COMPLETED";
            return latest=new Snapshot(status,result.phase(),admitted,closed);
        }catch(RuntimeException unavailable){
            try{risk.setHalt(account,false,true,"PAPER-SCHEDULER-UNAVAILABLE");}catch(RuntimeException storageUnavailable){/* Admission still fails closed. */}
            return latest=new Snapshot("UNAVAILABLE_HALTED",null,0,false);
        }
    }
}
