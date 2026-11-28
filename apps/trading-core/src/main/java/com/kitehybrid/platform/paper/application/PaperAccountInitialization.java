package com.kitehybrid.platform.paper.application;

import com.kitehybrid.platform.paper.domain.PaperAccount;
import java.time.Clock;
import java.util.Objects;
import java.util.function.Function;

/** Explicit contract for an already created/funded synthetic account; no funding, provisioning or auto-retry. */
public final class PaperAccountInitialization{
    private final PaperLedgerRepository repository;private final Clock clock;
    public PaperAccountInitialization(PaperLedgerRepository repository,Clock clock){this.repository=Objects.requireNonNull(repository);this.clock=Objects.requireNonNull(clock);}
    public PaperRiskControl initialize(PaperJournalCommand.SyntheticContext context,PaperAccount.Id account,PaperSessionSchedule schedule,String ownerReference){
        if(ownerReference==null||ownerReference.isBlank()||!PaperApprovedPolicy.REFERENCE.equals(schedule.approvalReference()))
            throw new IllegalArgumentException("Explicit approved account initialization required");
        return repository.inAccountTransaction(account,locked->{
            var checked=PaperJournalReplay.reconcile(locked.genesis(),locked.journal(),locked.snapshot());
            if(checked.revision()!=0||locked.genesis().account().contributedCapital().compareTo(PaperApprovedPolicy.INITIAL_CAPITAL)!=0
                    ||locked.snapshot().account().cash().compareTo(PaperApprovedPolicy.INITIAL_CAPITAL)!=0
                    ||schedule.openingEquity().compareTo(PaperApprovedPolicy.INITIAL_CAPITAL)!=0||locked.riskControl().isPresent())
                throw new IllegalStateException("New exactly funded synthetic paper account required");
            PaperLedgerRepository bound=new PaperLedgerRepository(){
                @Override public <T>T inAccountTransaction(PaperAccount.Id requested,Function<LockedAccount,T> work){
                    if(!account.equals(requested))throw new IllegalArgumentException("Paper initialization account scope mismatch");
                    return work.apply(locked);
                }
            };
            return new PaperRiskAdmissionCoordinator(bound,clock).initializeSyntheticPolicy(context,account,PaperApprovedPolicy.policy(),schedule,ownerReference);
        });
    }
}
