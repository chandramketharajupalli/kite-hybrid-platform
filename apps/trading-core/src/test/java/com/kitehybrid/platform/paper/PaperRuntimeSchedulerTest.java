package com.kitehybrid.platform.paper;

import com.kitehybrid.platform.paper.application.*;
import com.kitehybrid.platform.paper.domain.PaperOrder;
import com.kitehybrid.platform.paper.infrastructure.runtime.PaperRuntimeScheduler;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PaperRuntimeSchedulerTest {
    static PaperRuntimeScheduler scheduler(PaperSignalWorkflowTest.Fixture f){
        return new PaperRuntimeScheduler(f.store,f.risk,f.workflow,f.book,new PaperSessionLifecycle(f.store,f.clock),
                PaperEodWorkflowTest.calendar(),f.clock,f.account);
    }
    @Test void actualTickCancelsPendingEntriesWithoutCreatingFills()throws Exception{
        var f=new PaperSignalWorkflowTest.Fixture();var signal=f.request("SBIN","S06",1,"100");f.mark("SBIN","100");
        assertTrue(f.workflow.onSignal(signal).paperEligible());f.clock.now=PaperEodWorkflowTest.schedule().cancelEntries();
        var result=scheduler(f).tick();assertEquals("TICK_COMPLETED",result.status());
        assertEquals(PaperOrder.State.CANCELLED,f.store.snapshot().orders().get(signal.orderId()).state());
        assertTrue(f.store.snapshot().fills().isEmpty());assertEquals(0,f.store.snapshot().account().reservedCash().signum());
    }
    @Test void exitInitiationReservesOnlyAuthorizedOwnedReductionsAndNeverFabricatesFills()throws Exception{
        var f=new PaperSignalWorkflowTest.Fixture();var signal=f.request("SBIN","S06",1,"100");f.mark("SBIN","100");
        f.workflow.onSignal(signal);f.entry(signal,"100","entry");f.clock.now=PaperEodWorkflowTest.schedule().initiateExits();f.mark("SBIN","100");
        var scheduler=scheduler(f);assertEquals(1,scheduler.tick().reductionsAdmitted());
        assertEquals(0,scheduler.tick().reductionsAdmitted());assertEquals(1,f.store.snapshot().fills().size());
        assertEquals(1,f.store.snapshot().positions().get(signal.signal().instrumentId()).quantity());
        f.clock.now=PaperEodWorkflowTest.schedule().targetDeadline();assertEquals("UNRESOLVED_EOD",scheduler.tick().status());
        assertTrue(f.store.control().unresolvedEod());
    }
    @Test void expiredMarketEvidenceLeavesPositionUnresolvedInsteadOfInventingAnExit()throws Exception{
        var f=new PaperSignalWorkflowTest.Fixture();var signal=f.request("SBIN","S06",1,"100");f.mark("SBIN","100");
        f.workflow.onSignal(signal);f.entry(signal,"100","entry");f.clock.now=PaperEodWorkflowTest.schedule().initiateExits();
        assertEquals("EXECUTION_EVIDENCE_REQUIRED",scheduler(f).tick().status());
        assertEquals(1,f.store.snapshot().orders().size());assertEquals(1,f.store.snapshot().fills().size());
    }
    @Test void normalFlatCloseRecordsProofAndDoesNotRollOverOrResume()throws Exception{
        var f=new PaperSignalWorkflowTest.Fixture();f.clock.now=PaperEodWorkflowTest.schedule().marketClose();
        var result=scheduler(f).tick();assertEquals("SESSION_CLOSED",result.status());assertTrue(result.closeRecorded());
        assertTrue(f.store.control().emergencyStop());assertEquals("",f.store.control().recoveryEpoch());
        assertTrue(f.store.inAccountTransaction(f.account,locked->Boolean.valueOf(locked.sessionClose(PaperEodWorkflowTest.DATE).isPresent())).booleanValue());
    }
}
