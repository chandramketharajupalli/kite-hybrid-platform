package com.kitehybrid.platform.paper;

import com.kitehybrid.platform.historical.domain.TradingCalendar;
import com.kitehybrid.platform.order.domain.command.OrderSide;
import com.kitehybrid.platform.paper.application.*;
import com.kitehybrid.platform.paper.domain.*;
import com.kitehybrid.platform.risk.domain.RiskLimits;
import com.kitehybrid.platform.shared.domain.Identifiers.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PaperEodWorkflowTest {
    static final String APPROVAL="PHASE-14.60E-SYNTHETIC-PAPER-POLICY-01";
    static final LocalDate DATE=LocalDate.of(2026,11,27);
    static final PaperAccount.Id ACCOUNT=new PaperAccount.Id(UUID.randomUUID());
    static final InstrumentId INSTRUMENT=new InstrumentId(UUID.randomUUID());
    static final PaperJournalCommand.SyntheticContext CONTEXT=new PaperJournalCommand.SyntheticContext("synthetic-eod-e");
    static BigDecimal d(String value) { return new BigDecimal(value); }
    static TradingCalendar calendar() {
        return new TradingCalendar("synthetic-approved.v1","fabricated normal session, no genuine data",Map.of(DATE,
                new TradingCalendar.Day(TradingCalendar.Status.EXPECTED_SESSION,List.of(new TradingCalendar.Session(LocalTime.of(9,15),LocalTime.of(15,30))))));
    }
    static PaperSessionSchedule schedule() {
        var calendar=calendar(); return PaperSessionSchedule.normal(calendar,calendar.fingerprint(),APPROVAL,DATE,d("100000"));
    }
    static PaperAdmissionPolicy.Policy policy() {
        return new PaperAdmissionPolicy.Policy(APPROVAL,new RiskLimits(true,100,d("10000"),100,d("60000"),
                Duration.ofSeconds(5),Duration.ofSeconds(5),d("1.005"),d("20000")),5,d("1000"),d("10000"),false);
    }
    static final class MutableClock extends Clock {
        Instant now=schedule().earliestEntry().plusSeconds(60);
        public ZoneId getZone(){return ZoneOffset.UTC;} public Clock withZone(ZoneId zone){return this;}
        public Instant instant(){return now;}
    }
    static PaperOrder order(InstrumentId instrument,OrderSide side,long units,Instant at) {
        return new PaperOrder(ACCOUNT,new OrderId(UUID.randomUUID()),instrument,side,units,at,PaperOrder.State.RECORDED);
    }
    static Map<InstrumentId,PaperAdmissionPolicy.Mark> marks(Instant at,String price) {
        return Map.of(INSTRUMENT,new PaperAdmissionPolicy.Mark(d(price),at));
    }
    static PaperFill fill(PaperOrder order,String price,Instant at,String event) {
        return new PaperFill(UUID.randomUUID(),ACCOUNT,order.id(),order.instrumentId(),order.side(),order.quantity(),
                d(price),d("1"),event,"explicit-synthetic.v1",at);
    }
    static PaperRiskAdmissionCoordinator ready(SyntheticPaperRiskRepository store,MutableClock clock) {
        var risk=new PaperRiskAdmissionCoordinator(store,clock);
        risk.initializeSyntheticPolicy(CONTEXT,ACCOUNT,policy(),schedule(),APPROVAL);
        risk.recover(ACCOUNT,new PaperRiskAdmissionCoordinator.RecoveryAuthorization(APPROVAL,true,true,true,true)); return risk;
    }
    @Test void calendarAndEveryExactBoundaryAreExplicit() {
        var s=schedule();
        assertEquals(PaperSessionSchedule.Phase.BEFORE_ENTRY,s.phase(s.earliestEntry().minusNanos(1)));
        assertEquals(PaperSessionSchedule.Phase.ENTRY,s.phase(s.earliestEntry()));
        assertEquals(PaperSessionSchedule.Phase.ENTRY_CLOSED,s.phase(s.entryCutoff()));
        assertEquals(PaperSessionSchedule.Phase.CANCEL_ENTRIES,s.phase(s.cancelEntries()));
        assertEquals(PaperSessionSchedule.Phase.EXIT_REQUIRED,s.phase(s.initiateExits()));
        assertEquals(PaperSessionSchedule.Phase.TARGET_MISSED,s.phase(s.targetDeadline()));
        assertEquals(PaperSessionSchedule.Phase.CLOSED,s.phase(s.marketClose()));
        assertThrows(IllegalArgumentException.class,()->PaperSessionSchedule.normal(calendar(),"0".repeat(64),APPROVAL,DATE,d("100000")));
        assertThrows(IllegalArgumentException.class,()->PaperSessionSchedule.normal(calendar(),calendar().fingerprint(),APPROVAL,DATE.plusDays(1),d("100000")));
    }
    @Test void fullSyntheticEntryExitCostsReconciliationAndRestartUseExistingServices() {
        var store=new SyntheticPaperRiskRepository(ACCOUNT,d("100000")); var clock=new MutableClock(); var risk=ready(store,clock);
        var buy=order(INSTRUMENT,OrderSide.BUY,10,clock.now);
        assertTrue(risk.admit(CONTEXT,"entry",buy,d("1006"),marks(clock.now,"100"),true).approved());
        var execution=new PaperSyntheticExecutionService(store,clock,risk); var entryFill=fill(buy,"100",clock.now,"entry-event");
        var accepted=execution.recordEvidence(CONTEXT,"entry","entry-fill",entryFill,schedule());
        clock.now=schedule().initiateExits(); var tick=new PaperEodService(store,clock).advance(CONTEXT,ACCOUNT,schedule());
        assertEquals(Map.of(INSTRUMENT,10L),tick.reductionsRequired()); assertTrue(store.control().riskHalt());
        var sell=order(INSTRUMENT,OrderSide.SELL,10,clock.now);
        assertTrue(risk.admit(CONTEXT,"exit",sell,BigDecimal.ZERO,marks(clock.now,"110")).approved());
        execution.recordEvidence(CONTEXT,"exit","exit-fill",fill(sell,"110",clock.now,"exit-event"),schedule());
        assertEquals(0,store.snapshot().account().cash().compareTo(d("100098")));
        assertEquals(0,store.snapshot().account().realizedNetPnl().compareTo(d("98")));
        assertEquals(0,store.snapshot().positions().get(INSTRUMENT).quantity());
        clock.now=schedule().marketClose(); assertTrue(new PaperEodService(store,clock).advance(CONTEXT,ACCOUNT,schedule()).finalReconciled());
        assertEquals(accepted,execution.recordEvidence(CONTEXT,"entry","entry-fill",entryFill,schedule()));
        var restarted=new PaperRiskAdmissionCoordinator(store,clock);
        assertEquals(PaperAdmissionPolicy.Reason.RECOVERY_REQUIRED,restarted.admit(CONTEXT,"after-restart",order(INSTRUMENT,OrderSide.BUY,1,clock.now),d("101"),marks(clock.now,"100"),true).reason());
    }
    @Test void cutoffKeepsPendingEntryUntil1500ThenCancelsDurablyAndIdempotently() {
        var store=new SyntheticPaperRiskRepository(ACCOUNT,d("100000")); var clock=new MutableClock();var risk=ready(store,clock);
        var buy=order(INSTRUMENT,OrderSide.BUY,1,clock.now); assertTrue(risk.admit(CONTEXT,"pending",buy,d("102"),marks(clock.now,"100"),true).approved());
        var eod=new PaperEodService(store,clock); clock.now=schedule().entryCutoff();
        assertTrue(eod.advance(CONTEXT,ACCOUNT,schedule()).cancelled().isEmpty());
        assertEquals(PaperOrder.State.RESERVED,store.snapshot().orders().get(buy.id()).state());
        clock.now=schedule().cancelEntries(); assertEquals(Set.of(buy.id()),eod.advance(CONTEXT,ACCOUNT,schedule()).cancelled());
        assertEquals(PaperOrder.State.CANCELLED,store.snapshot().orders().get(buy.id()).state());
        assertTrue(eod.advance(CONTEXT,ACCOUNT,schedule()).cancelled().isEmpty());
        assertEquals(0,store.snapshot().account().reservedCash().signum());
    }
    @Test void absentExecutionEvidenceRetainsUnitsAndLatchesUnresolvedHalt() {
        var store=new SyntheticPaperRiskRepository(ACCOUNT,d("100000"));var clock=new MutableClock();var risk=ready(store,clock);
        var buy=order(INSTRUMENT,OrderSide.BUY,10,clock.now);risk.admit(CONTEXT,"buy",buy,d("1006"),marks(clock.now,"100"),true);
        new PaperSyntheticExecutionService(store,clock,risk).recordEvidence(CONTEXT,"buy","fill",fill(buy,"100",clock.now,"entry"),schedule());
        clock.now=schedule().targetDeadline();var result=new PaperEodService(store,clock).advance(CONTEXT,ACCOUNT,schedule());
        assertEquals(Set.of(INSTRUMENT),result.unresolved()); assertTrue(store.control().unresolvedEod());
        assertEquals(10,store.snapshot().positions().get(INSTRUMENT).quantity());assertEquals(1,store.snapshot().fills().size());
        var late=order(INSTRUMENT,OrderSide.SELL,10,clock.now);
        assertTrue(risk.admit(CONTEXT,"late-reducing",late,BigDecimal.ZERO,marks(clock.now,"100")).approved());
        clock.now=schedule().marketClose();var closed=new PaperEodService(store,clock).advance(CONTEXT,ACCOUNT,schedule());
        assertFalse(closed.finalReconciled());assertTrue(closed.cancelled().contains(late.id()));
    }
    @Test void noAveragingDownAndInstrumentCapAreSeparateFromAggregateCap() {
        var store=new SyntheticPaperRiskRepository(ACCOUNT,d("100000"));var clock=new MutableClock();var risk=ready(store,clock);
        var buy=order(INSTRUMENT,OrderSide.BUY,10,clock.now);risk.admit(CONTEXT,"buy",buy,d("1006"),marks(clock.now,"100"),true);
        new PaperSyntheticExecutionService(store,clock,risk).recordEvidence(CONTEXT,"buy","fill",fill(buy,"100",clock.now,"entry"),schedule());
        assertEquals(PaperAdmissionPolicy.Reason.AVERAGING_DOWN,risk.admit(CONTEXT,"down",order(INSTRUMENT,OrderSide.BUY,1,clock.now),d("101"),marks(clock.now,"99"),true).reason());
        assertEquals(PaperAdmissionPolicy.Reason.EXPOSURE_LIMIT,risk.admit(CONTEXT,"instrument",order(INSTRUMENT,OrderSide.BUY,60,clock.now),d("10050"),marks(clock.now,"150"),true).reason());
    }
    @Test void executionAfterRestartRequiresExplicitRecoveryAndInvalidEvidenceCannotMoveMoney() {
        var store=new SyntheticPaperRiskRepository(ACCOUNT,d("100000"));var clock=new MutableClock();var risk=ready(store,clock);
        var buy=order(INSTRUMENT,OrderSide.BUY,10,clock.now);risk.admit(CONTEXT,"buy",buy,d("1006"),marks(clock.now,"100"),true);
        var restarted=new PaperRiskAdmissionCoordinator(store,clock);
        var execution=new PaperSyntheticExecutionService(store,clock,restarted);var evidence=fill(buy,"100",clock.now,"entry");
        assertThrows(IllegalStateException.class,()->execution.recordEvidence(CONTEXT,"buy","fill",evidence,schedule()));
        assertEquals(0,store.snapshot().fills().size());assertEquals(0,store.snapshot().account().cash().compareTo(d("100000")));
        restarted.recover(ACCOUNT,new PaperRiskAdmissionCoordinator.RecoveryAuthorization(APPROVAL,true,true,true,true));
        var invalid=new PaperFill(UUID.randomUUID(),ACCOUNT,buy.id(),INSTRUMENT,OrderSide.BUY,9,d("100"),d("1"),"invalid","synthetic.v1",clock.now);
        assertThrows(IllegalArgumentException.class,()->execution.recordEvidence(CONTEXT,"buy","invalid",invalid,schedule()));
        assertEquals(0,store.snapshot().fills().size());
        execution.recordEvidence(CONTEXT,"buy","fill",evidence,schedule());assertEquals(1,store.snapshot().fills().size());
    }
    @Test void eodCancellationAndControlTransitionRollBackTogether() {
        var store=new SyntheticPaperRiskRepository(ACCOUNT,d("100000"));var clock=new MutableClock();var risk=ready(store,clock);
        var buy=order(INSTRUMENT,OrderSide.BUY,1,clock.now);risk.admit(CONTEXT,"buy",buy,d("102"),marks(clock.now,"100"),true);
        var before=store.control();var hash=PaperLedgerFingerprint.of(store.snapshot());clock.now=schedule().cancelEntries();
        store.failBeforeCommit=true;
        assertThrows(IllegalStateException.class,()->new PaperEodService(store,clock).advance(CONTEXT,ACCOUNT,schedule()));
        assertEquals(before,store.control());assertEquals(hash,PaperLedgerFingerprint.of(store.snapshot()));
        assertEquals(PaperOrder.State.RESERVED,store.snapshot().orders().get(buy.id()).state());
    }
}
