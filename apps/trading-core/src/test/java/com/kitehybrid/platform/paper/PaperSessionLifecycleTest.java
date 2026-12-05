package com.kitehybrid.platform.paper;

import com.kitehybrid.platform.paper.application.*;
import com.kitehybrid.platform.paper.domain.*;
import com.kitehybrid.platform.historical.domain.TradingCalendar;
import com.kitehybrid.platform.order.domain.command.OrderSide;
import com.kitehybrid.platform.risk.domain.RiskLimits;
import com.kitehybrid.platform.shared.domain.Identifiers.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PaperSessionLifecycleTest{
    static final LocalDate FIRST=LocalDate.of(2026,11,26),NEXT=FIRST.plusDays(1);
    static final String APPROVAL="PHASE-14.60E-SYNTHETIC-PAPER-POLICY-01";
    static final PaperJournalCommand.SyntheticContext CONTEXT=new PaperJournalCommand.SyntheticContext("session-lifecycle");
    static final PaperAccount.Id ACCOUNT=new PaperAccount.Id(UUID.randomUUID());
    static final InstrumentId INSTRUMENT=new InstrumentId(UUID.randomUUID());
    static BigDecimal d(String value){return new BigDecimal(value);}
    static final class MutableClock extends Clock{
        Instant now;MutableClock(Instant now){this.now=now;}public ZoneId getZone(){return ZoneOffset.UTC;}
        public Clock withZone(ZoneId zone){return this;}public Instant instant(){return now;}
    }
    static TradingCalendar calendar(){
        var normal=new TradingCalendar.Day(TradingCalendar.Status.EXPECTED_SESSION,List.of(new TradingCalendar.Session(LocalTime.of(9,15),LocalTime.of(15,30))));
        return new TradingCalendar("lifecycle.v1","synthetic explicit sessions",Map.of(FIRST,normal,NEXT,normal,NEXT.plusDays(1),normal));
    }
    static final class Fixture{
        final TradingCalendar calendar=calendar();
        final PaperSessionSchedule first=schedule(FIRST,"100000");
        final MutableClock clock=new MutableClock(first.earliestEntry().plusSeconds(60));
        final SyntheticPaperRiskRepository store=new SyntheticPaperRiskRepository(ACCOUNT,d("100000"));
        final PaperRiskAdmissionCoordinator risk=new PaperRiskAdmissionCoordinator(store,clock);
        final PaperSessionLifecycle lifecycle=new PaperSessionLifecycle(store,clock);
        final PaperTransactionService transactions=new PaperTransactionService(store,clock);
        Fixture(){
            var limits=new RiskLimits(true,100,d("10000"),100,d("60000"),Duration.ofSeconds(5),Duration.ofSeconds(5),d("1.005"),d("20000"));
            risk.initializeSyntheticPolicy(CONTEXT,ACCOUNT,new PaperAdmissionPolicy.Policy(APPROVAL,limits,5,d("1000"),d("10000"),false),first,APPROVAL);
            risk.recover(ACCOUNT,new PaperRiskAdmissionCoordinator.RecoveryAuthorization(APPROVAL,true,true,true,true));
        }
        PaperSessionSchedule schedule(LocalDate day,String opening){return PaperSessionSchedule.normal(calendar,calendar.fingerprint(),APPROVAL,day,d(opening));}
        PaperOrder order(OrderSide side){return new PaperOrder(ACCOUNT,new OrderId(UUID.randomUUID()),INSTRUMENT,side,2,clock.instant(),PaperOrder.State.RECORDED);}
        void trade(PaperOrder order,String price,String key){
            transactions.reserve(CONTEXT,key,order,order.side()==OrderSide.BUY?d("250"):BigDecimal.ZERO);
            transactions.recordFill(CONTEXT,key+"fill",new PaperFill(UUID.randomUUID(),ACCOUNT,order.id(),INSTRUMENT,order.side(),2,d(price),BigDecimal.ZERO,key,"fixture.v1",clock.instant()));
        }
        void close(){clock.now=first.marketClose();lifecycle.closeSession(CONTEXT,ACCOUNT,first,"");}
        PaperRiskControl rollover(String opening,String review){clock.now=schedule(NEXT,opening).earliestEntry().minusSeconds(60);return lifecycle.rollover(CONTEXT,ACCOUNT,calendar,schedule(NEXT,opening),"OWNER-ROLLOVER",review);}
    }
    @Test void flatCloseAndNextSessionResetActualEquityWithoutResumingHaltsOrChangingCaps(){
        var f=new Fixture();f.trade(f.order(OrderSide.BUY),"100","buy");f.trade(f.order(OrderSide.SELL),"110","sell");
        f.close();var proof=f.store.inAccountTransaction(ACCOUNT,locked->locked.sessionClose(FIRST).orElseThrow());
        assertEquals(proof,f.lifecycle.closeSession(CONTEXT,ACCOUNT,f.first,""));
        var policy=f.store.control().policy();var next=f.rollover("100020","");
        assertEquals(0,next.session().openingEquity().compareTo(d("100020")));assertEquals(policy,next.policy());
        assertTrue(next.emergencyStop());assertTrue(next.riskHalt());assertFalse(next.entriesAuthorized());assertFalse(next.reductionsAuthorized());
        assertEquals("",next.recoveryEpoch());assertEquals(f.calendar.fingerprint(),next.calendarFingerprint());
        assertFalse(f.risk.recovered(next));
    }
    @Test void closeRejectsBeforeMarketClosePendingReservationsAndOwnedInventory(){
        var f=new Fixture();assertThrows(IllegalStateException.class,()->f.lifecycle.closeSession(CONTEXT,ACCOUNT,f.first,""));
        var order=f.order(OrderSide.BUY);f.transactions.reserve(CONTEXT,"pending",order,d("250"));f.clock.now=f.first.marketClose();
        assertThrows(IllegalStateException.class,()->f.lifecycle.closeSession(CONTEXT,ACCOUNT,f.first,""));
        var owned=new Fixture();owned.trade(owned.order(OrderSide.BUY),"100","owned");owned.clock.now=owned.first.marketClose();
        assertThrows(IllegalStateException.class,()->owned.lifecycle.closeSession(CONTEXT,ACCOUNT,owned.first,""));
    }
    @Test void rolloverRequiresExactUnmodifiedPreviousCloseProofAndActualCashBaseline(){
        var missing=new Fixture();missing.clock.now=missing.schedule(NEXT,"100000").earliestEntry();
        assertThrows(IllegalStateException.class,()->missing.rollover("100000",""));
        var f=new Fixture();f.close();assertThrows(IllegalArgumentException.class,()->f.rollover("100001",""));
        f.clock.now=f.first.marketClose().plusSeconds(1);var order=f.order(OrderSide.BUY);
        f.transactions.reserve(CONTEXT,"stray",order,d("250"));f.transactions.cancelReservation(CONTEXT,"stray-cancel",ACCOUNT,order.id(),f.clock.instant());
        assertTrue(f.store.snapshot().reservations().isEmpty());
        assertThrows(IllegalStateException.class,()->f.rollover("100000",""));
    }
    @Test void rolloverRejectsSameBackwardFutureAndSkippedExpectedSessionDays(){
        var f=new Fixture();f.close();f.clock.now=f.schedule(NEXT,"100000").earliestEntry();
        assertThrows(IllegalArgumentException.class,()->f.lifecycle.rollover(CONTEXT,ACCOUNT,f.calendar,f.first,"OWNER",""));
        var later=f.schedule(NEXT.plusDays(1),"100000");
        assertThrows(IllegalArgumentException.class,()->f.lifecycle.rollover(CONTEXT,ACCOUNT,f.calendar,later,"OWNER",""));
        f.clock.now=later.earliestEntry();assertThrows(IllegalArgumentException.class,()->f.lifecycle.rollover(CONTEXT,ACCOUNT,f.calendar,later,"OWNER",""));
    }
    @Test void rolloverRejectsExtendingTheCalendarBoundToTheInfyCloseProof() {
        var retained = PaperEodWorkflowTest.calendar();
        var previousDay = PaperEodWorkflowTest.DATE;
        var nextDay = previousDay.plusDays(3);
        var first = PaperEodWorkflowTest.schedule();
        assertEquals(TradingCalendar.Status.UNKNOWN_SESSION, retained.day(nextDay).status());
        assertThrows(IllegalArgumentException.class, () ->
                PaperSessionSchedule.normal(retained, retained.fingerprint(), APPROVAL, nextDay, d("100000")));

        var closed = new TradingCalendar.Day(TradingCalendar.Status.NON_TRADING_DAY, List.of());
        var extended = new TradingCalendar(retained.version(), retained.source(), Map.of(
                previousDay, retained.day(previousDay),
                previousDay.plusDays(1), closed,
                previousDay.plusDays(2), closed,
                nextDay, retained.day(previousDay)));
        assertNotEquals(retained.fingerprint(), extended.fingerprint());

        var clock = new MutableClock(first.earliestEntry());
        var store = new SyntheticPaperRiskRepository(ACCOUNT, d("100000"));
        var risk = new PaperRiskAdmissionCoordinator(store, clock);
        var lifecycle = new PaperSessionLifecycle(store, clock);
        var transactions = new PaperTransactionService(store, clock);
        risk.initializeSyntheticPolicy(CONTEXT, ACCOUNT, PaperApprovedPolicy.policy(), first, APPROVAL);
        clock.now = first.marketClose();
        var proof = lifecycle.closeSession(CONTEXT, ACCOUNT, first, "");
        assertEquals(retained.fingerprint(), proof.calendarFingerprint());
        var controls = store.control();
        var ledger = transactions.recover(CONTEXT, ACCOUNT);

        var next = PaperSessionSchedule.normal(extended, extended.fingerprint(), APPROVAL, nextDay, d("100000"));
        clock.now = next.earliestEntry();
        var rejected = assertThrows(IllegalArgumentException.class, () ->
                lifecycle.rollover(CONTEXT, ACCOUNT, extended, next, "SYNTHETIC-ROLLOVER", ""));
        assertEquals("Paper rollover provenance mismatch", rejected.getMessage());
        assertEquals(controls, store.control());
        assertEquals(ledger, transactions.recover(CONTEXT, ACCOUNT));
        assertEquals(proof, store.inAccountTransaction(ACCOUNT,
                account -> account.sessionClose(previousDay)).orElseThrow());
        assertFalse(risk.recovered(controls));
    }


    @Test void unresolvedIncidentRequiresExplicitReviewAndSeparateRecoveryEvenAfterFlatClose(){
        var f=new Fixture();f.store.inAccountTransaction(ACCOUNT,locked->{var state=locked.riskControl().orElseThrow();
            locked.replaceRiskControl(state.revision(),state.transition(false,true,false,true,true,state.recoveryEpoch(),state.recoveryStateHash(),"UNRESOLVED",f.clock.instant()));return null;});
        f.clock.now=f.first.marketClose();assertThrows(IllegalStateException.class,()->f.lifecycle.closeSession(CONTEXT,ACCOUNT,f.first,""));
        var proof=f.lifecycle.closeSession(CONTEXT,ACCOUNT,f.first,"OWNER-INCIDENT-REVIEW");assertTrue(proof.unresolvedReviewed());
        assertThrows(IllegalStateException.class,()->f.rollover("100000","WRONG-REVIEW"));
        var next=f.rollover("100000","OWNER-INCIDENT-REVIEW");assertFalse(next.unresolvedEod());assertTrue(next.emergencyStop());assertEquals("",next.recoveryEpoch());
    }
    @Test void failedCloseAndRolloverNeverLeavePartialProofOrControlState(){
        var f=new Fixture();f.clock.now=f.first.marketClose();long revision=f.store.control().revision();f.store.failBeforeCommit=true;
        assertThrows(IllegalStateException.class,()->f.lifecycle.closeSession(CONTEXT,ACCOUNT,f.first,""));
        assertEquals(revision,f.store.control().revision());boolean absent=f.store.inAccountTransaction(ACCOUNT,locked->locked.sessionClose(FIRST).isEmpty());assertTrue(absent);
        f.close();var before=f.store.control();f.store.failBeforeCommit=true;assertThrows(IllegalStateException.class,()->f.rollover("100000",""));assertEquals(before,f.store.control());
    }
    @Test void explicitPostCloseReviewAppendsNewProofVersionInsteadOfReplacingTheOldEvidence(){
        var f=new Fixture();f.close();var original=f.store.inAccountTransaction(ACCOUNT,locked->locked.sessionClose(FIRST).orElseThrow());
        f.clock.now=f.first.marketClose().plusSeconds(1);var order=f.order(OrderSide.BUY);
        f.transactions.reserve(CONTEXT,"post-close",order,d("250"));f.transactions.cancelReservation(CONTEXT,"post-close-cancel",ACCOUNT,order.id(),f.clock.instant());
        assertThrows(IllegalStateException.class,()->f.lifecycle.closeSession(CONTEXT,ACCOUNT,f.first,""));
        var reviewed=f.lifecycle.closeSession(CONTEXT,ACCOUNT,f.first,"OWNER-POST-CLOSE-REVIEW");
        assertEquals(0,original.proofRevision());assertEquals(1,reviewed.proofRevision());assertTrue(reviewed.ledgerRevision()>original.ledgerRevision());
        var next=f.rollover("100000","");assertTrue(next.emergencyStop());assertEquals("",next.recoveryEpoch());
    }
}
