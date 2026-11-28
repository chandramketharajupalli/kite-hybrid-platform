package com.kitehybrid.platform.paper;

import com.kitehybrid.platform.paper.application.*;
import com.kitehybrid.platform.paper.domain.PaperAccount;
import com.kitehybrid.platform.historical.domain.TradingCalendar;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PaperAccountInitializationTest{
    static final PaperAccount.Id ACCOUNT=new PaperAccount.Id(UUID.randomUUID());
    static final LocalDate DAY=LocalDate.of(2026,11,27);
    static final Clock CLOCK=Clock.fixed(DAY.atTime(9,0).atZone(TradingCalendar.NSE_ZONE).toInstant(),ZoneOffset.UTC);
    static final PaperJournalCommand.SyntheticContext CONTEXT=new PaperJournalCommand.SyntheticContext("approved-account-init");
    static PaperSessionSchedule schedule(){var day=new TradingCalendar.Day(TradingCalendar.Status.EXPECTED_SESSION,List.of(new TradingCalendar.Session(LocalTime.of(9,15),LocalTime.of(15,30))));
        var calendar=new TradingCalendar("init.v1","synthetic approved account fixture",Map.of(DAY,day));
        return PaperSessionSchedule.normal(calendar,calendar.fingerprint(),PaperApprovedPolicy.REFERENCE,DAY,PaperApprovedPolicy.INITIAL_CAPITAL);}
    @Test void existingExactFundingInitializesApprovedPolicyButNeverResumes(){
        var store=new SyntheticPaperRiskRepository(ACCOUNT,PaperApprovedPolicy.INITIAL_CAPITAL);
        var init=new PaperAccountInitialization(store,CLOCK);var control=init.initialize(CONTEXT,ACCOUNT,schedule(),"EXPLICIT-OWNER-INIT");
        assertDoesNotThrow(()->PaperApprovedPolicy.require(control.policy()));assertTrue(control.emergencyStop());assertTrue(control.riskHalt());
        assertFalse(control.entriesAuthorized());assertEquals("",control.recoveryEpoch());assertEquals(schedule().calendarFingerprint(),control.calendarFingerprint());
        assertThrows(IllegalStateException.class,()->init.initialize(CONTEXT,ACCOUNT,schedule(),"EXPLICIT-OWNER-INIT"));
    }
    @Test void wrongCapitalOrMissingAuthorizationCannotInitialize(){
        var wrong=new SyntheticPaperRiskRepository(ACCOUNT,new BigDecimal("100001"));
        assertThrows(IllegalStateException.class,()->new PaperAccountInitialization(wrong,CLOCK).initialize(CONTEXT,ACCOUNT,schedule(),"OWNER"));
        var store=new SyntheticPaperRiskRepository(ACCOUNT,PaperApprovedPolicy.INITIAL_CAPITAL);
        assertThrows(IllegalArgumentException.class,()->new PaperAccountInitialization(store,CLOCK).initialize(CONTEXT,ACCOUNT,schedule(),""));
    }
    @Test void ClaimedApprovedReferenceCannotConcealLooserPolicySemantics(){
        var approved=PaperApprovedPolicy.policy();var loose=new PaperAdmissionPolicy.Policy(approved.approvalReference(),approved.limits(),
                6,approved.maxDailyLoss(),approved.maxInstrumentExposure(),approved.allowAveragingDown());
        assertThrows(IllegalArgumentException.class,()->PaperApprovedPolicy.require(loose));
        var averaging=new PaperAdmissionPolicy.Policy(approved.approvalReference(),approved.limits(),5,approved.maxDailyLoss(),approved.maxInstrumentExposure(),true);
        assertThrows(IllegalArgumentException.class,()->PaperApprovedPolicy.require(averaging));assertDoesNotThrow(()->PaperApprovedPolicy.require(approved));
    }
    @Test void initializationFailureRollsBackPolicyAndLeavesFundedAccountBlocked(){
        var store=new SyntheticPaperRiskRepository(ACCOUNT,PaperApprovedPolicy.INITIAL_CAPITAL);store.failBeforeCommit=true;
        assertThrows(IllegalStateException.class,()->new PaperAccountInitialization(store,CLOCK).initialize(CONTEXT,ACCOUNT,schedule(),"OWNER"));
        boolean absent=store.inAccountTransaction(ACCOUNT,locked->locked.riskControl().isEmpty());assertTrue(absent);assertTrue(store.journal().isEmpty());
    }
}
