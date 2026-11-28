package com.kitehybrid.platform.paper.application;

import com.kitehybrid.platform.historical.domain.TradingCalendar;
import com.kitehybrid.platform.paper.domain.*;
import java.time.*;
import java.util.Objects;

/** Explicit daily lifecycle; no timer, market-data acquisition, fills or automatic resume. */
public final class PaperSessionLifecycle {
    private final PaperLedgerRepository repository;private final Clock clock;
    public PaperSessionLifecycle(PaperLedgerRepository repository,Clock clock){this.repository=Objects.requireNonNull(repository);this.clock=Objects.requireNonNull(clock);}
    public PaperSessionClose closeSession(PaperJournalCommand.SyntheticContext context,PaperAccount.Id account,
            PaperSessionSchedule schedule,String unresolvedReviewReference){
        return repository.inAccountTransaction(account,locked->{
            var control=locked.riskControl().orElseThrow();requireScope(context,control,schedule);
            if(clock.instant().isBefore(schedule.marketClose()))throw new IllegalStateException("Paper session has not closed");
            var checked=flatReconcile(locked);var day=day(schedule.earliestEntry());
            if(control.unresolvedEod()&&!explicit(unresolvedReviewReference))throw new IllegalStateException("Explicit unresolved EOD review required");
            var existing=locked.sessionClose(day);
            if(existing.isPresent()){
                var proof=existing.orElseThrow();
                boolean same=proof.ledgerRevision()==checked.revision()&&proof.ledgerStateHash().equals(checked.stateHash())
                        &&proof.calendarFingerprint().equals(schedule.calendarFingerprint());
                if(same&&(!control.unresolvedEod()||proof.unresolvedReviewed()))return proof;
                if(!explicit(unresolvedReviewReference))throw new IllegalStateException("Explicit review required to supersede paper close proof");
            }
            var proof=new PaperSessionClose(PaperSessionClose.VERSION,account,day,schedule.calendarFingerprint(),schedule.marketClose(),
                    checked.revision(),checked.stateHash(),control.unresolvedEod(),explicit(unresolvedReviewReference)?unresolvedReviewReference:"",clock.instant(),
                    existing.map(value->Math.incrementExact(value.proofRevision())).orElse(0L));
            locked.appendSessionClose(proof);
            locked.replaceRiskControl(control.revision(),control.transition(true,true,false,false,control.unresolvedEod(),"",checked.stateHash(),
                    "SESSION-CLOSE:"+day,clock.instant()));return proof;
        });
    }
    public PaperRiskControl rollover(PaperJournalCommand.SyntheticContext context,PaperAccount.Id account,TradingCalendar calendar,
            PaperSessionSchedule next,String authorizationReference,String unresolvedReviewReference){
        if(!explicit(authorizationReference))throw new IllegalArgumentException("Explicit rollover authorization required");
        return repository.inAccountTransaction(account,locked->{
            var control=locked.riskControl().orElseThrow();
            if(!control.scenario().equals(context.scenario())||!control.policy().approvalReference().equals(next.approvalReference())
                    ||!calendar.fingerprint().equals(next.calendarFingerprint())||!control.calendarFingerprint().equals(calendar.fingerprint()))
                throw new IllegalArgumentException("Paper rollover provenance mismatch");
            var previousDay=day(control.session().opensAt());var nextDay=day(next.earliestEntry());var today=day(clock.instant());
            if(!nextDay.isAfter(previousDay)||!nextDay.equals(today)||clock.instant().isBefore(control.session().exitDeadline())
                    ||!clock.instant().isBefore(next.entryCutoff()))throw new IllegalArgumentException("Paper rollover day/time rejected");
            long gap=java.time.temporal.ChronoUnit.DAYS.between(previousDay,nextDay);
            if(gap>366)throw new IllegalArgumentException("Paper calendar recovery range exceeded");
            for(var date=previousDay.plusDays(1);date.isBefore(nextDay);date=date.plusDays(1))
                if(calendar.day(date).status()!=TradingCalendar.Status.NON_TRADING_DAY)throw new IllegalArgumentException("Skipped or unknown paper session");
            var canonical=PaperSessionSchedule.normal(calendar,calendar.fingerprint(),next.approvalReference(),nextDay,next.openingEquity());
            if(!canonical.equals(next))throw new IllegalArgumentException("Paper rollover schedule mismatch");
            var checked=flatReconcile(locked);var proof=locked.sessionClose(previousDay).orElseThrow(()->new IllegalStateException("Previous close proof required"));
            if(!proof.calendarFingerprint().equals(control.calendarFingerprint())||proof.ledgerRevision()!=checked.revision()
                    ||!proof.ledgerStateHash().equals(checked.stateHash())||!proof.marketClose().equals(control.session().exitDeadline()))
                throw new IllegalStateException("Previous close proof invalidated");
            if(control.unresolvedEod()&&(!proof.unresolvedReviewed()||!explicit(unresolvedReviewReference)
                    ||!proof.reviewReference().equals(unresolvedReviewReference)))throw new IllegalStateException("Unresolved EOD review binding required");
            if(next.openingEquity().compareTo(locked.snapshot().account().cash())!=0)throw new IllegalArgumentException("Paper opening equity must equal actual flat cash");
            var replacement=new PaperRiskControl(PaperRiskControl.VERSION,account,control.scenario(),control.policy(),next.admissionSession(),
                    Math.incrementExact(control.revision()),true,true,false,false,false,"",checked.stateHash(),authorizationReference,
                    next.calendarFingerprint(),clock.instant());
            locked.replaceRiskControl(control.revision(),replacement);return replacement;
        });
    }
    private static PaperJournalReplay.Reconciliation flatReconcile(PaperLedgerRepository.LockedAccount locked){
        var checked=PaperJournalReplay.reconcile(locked.genesis(),locked.journal(),locked.snapshot());
        if(!locked.snapshot().reservations().isEmpty()||locked.snapshot().positions().values().stream().anyMatch(position->position.quantity()!=0)
                ||locked.snapshot().account().reservedCash().signum()!=0)throw new IllegalStateException("Paper session is not flat and unreserved");
        return checked;
    }
    private static void requireScope(PaperJournalCommand.SyntheticContext context,PaperRiskControl control,PaperSessionSchedule schedule){
        if(!control.scenario().equals(context.scenario())||!control.session().equals(schedule.admissionSession())
                ||!control.calendarFingerprint().equals(schedule.calendarFingerprint())||!control.policy().approvalReference().equals(schedule.approvalReference()))
            throw new IllegalArgumentException("Paper session scope mismatch");
    }
    private static LocalDate day(Instant at){return at.atZone(TradingCalendar.NSE_ZONE).toLocalDate();}
    private static boolean explicit(String value){return value!=null&&!value.isBlank();}
}
