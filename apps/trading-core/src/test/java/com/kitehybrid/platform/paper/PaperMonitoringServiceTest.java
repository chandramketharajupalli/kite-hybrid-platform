package com.kitehybrid.platform.paper;

import com.kitehybrid.platform.paper.application.*;
import java.math.BigDecimal;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import static com.kitehybrid.platform.paper.PaperEodWorkflowTest.*;
import static com.kitehybrid.platform.order.domain.command.OrderSide.*;
import static org.junit.jupiter.api.Assertions.*;

class PaperMonitoringServiceTest {
    static final class Fixture {
        final SyntheticPaperRiskRepository store = new SyntheticPaperRiskRepository(ACCOUNT,d("100000"));
        final MutableClock clock = new MutableClock();
        final PaperRiskAdmissionCoordinator risk = ready(store,clock);
        final AtomicReference<Map<com.kitehybrid.platform.shared.domain.Identifiers.InstrumentId,PaperAdmissionPolicy.Mark>> marks = new AtomicReference<>(Map.of());
        final PaperMonitoringService monitor = new PaperMonitoringService(store,clock,risk::recovered,marks::get);
        void buy() {
            var order=order(INSTRUMENT,BUY,10,clock.now);
            assertTrue(risk.admit(CONTEXT,"buy",order,d("1006"),marks(clock.now,"100"),true).approved());
            new PaperSyntheticExecutionService(store,clock,risk).recordEvidence(CONTEXT,"buy","buy-fill",fill(order,"100",clock.now,"buy-event"),schedule());
        }
        void sell() {
            var order=order(INSTRUMENT,SELL,10,clock.now);
            assertTrue(risk.admit(CONTEXT,"sell",order,BigDecimal.ZERO,marks(clock.now,"110")).approved());
            new PaperSyntheticExecutionService(store,clock,risk).recordEvidence(CONTEXT,"sell","sell-fill",fill(order,"110",clock.now,"sell-event"),schedule());
        }
    }
    @Test void freshCompleteMarksReuseLedgerValuationAndDailyOpeningEquity() {
        var f=new Fixture();f.buy();f.marks.set(marks(f.clock.now,"110"));
        var read=f.monitor.read(ACCOUNT);
        assertEquals("FRESH_SYNTHETIC_MARKS",read.pnl().valuationStatus());
        assertEquals(0,d("99").compareTo(d(read.pnl().unrealized())));
        assertEquals(0,d("100099").compareTo(d(read.pnl().equity())));
        assertEquals(0,d("99").compareTo(d(read.dailyPerformance().netMarked())));
        assertEquals("MATCH",read.health().reconciliation());assertEquals("RECOVERED",read.risk().recoveryStatus());
    }
    @Test void missingStaleAndFutureMarksStayUnavailableWhileCapitalRemainsReadable() {
        var f=new Fixture();f.buy();
        for(var supplied: java.util.List.of(Map.<com.kitehybrid.platform.shared.domain.Identifiers.InstrumentId,PaperAdmissionPolicy.Mark>of(),
                marks(f.clock.now.minusSeconds(6),"110"),marks(f.clock.now.plusNanos(1),"110"))) {
            f.marks.set(supplied);var read=f.monitor.read(ACCOUNT);
            assertEquals("MARKS_UNAVAILABLE",read.pnl().valuationStatus());assertNull(read.pnl().equity());assertNull(read.pnl().unrealized());
            assertNull(read.dailyPerformance().netMarked());assertNotNull(read.capital().cash());
        }
    }
    @Test void exactFreshnessBoundaryAndFlatAccountRequireNoInventedMark() {
        var f=new Fixture();f.buy();f.marks.set(marks(f.clock.now.minusSeconds(5),"110"));
        assertEquals("FRESH_SYNTHETIC_MARKS",f.monitor.read(ACCOUNT).pnl().valuationStatus());
        f.sell();f.marks.set(Map.of());var read=f.monitor.read(ACCOUNT);
        assertEquals("LEDGER_FLAT",read.pnl().valuationStatus());assertEquals("0",read.pnl().unrealized());
        assertEquals(0,d("100098").compareTo(d(read.pnl().equity())));assertTrue(read.positions().isEmpty());
        assertEquals(0,d("98").compareTo(d(read.dailyPerformance().realizedNet())));
    }
    @Test void differentProcessCannotReportRecoveredAndReadsDoNotMutateAccounting() {
        var f=new Fixture();f.buy();var revision=f.store.snapshot().account().revision();
        var restarted=new PaperRiskAdmissionCoordinator(f.store,f.clock);
        var read=new PaperMonitoringService(f.store,f.clock,restarted::recovered).read(ACCOUNT);
        assertEquals("RECOVERY_REQUIRED",read.risk().recoveryStatus());assertEquals(revision,f.store.snapshot().account().revision());
    }
    @Test void explicitRolloverUsesNewOpeningEquityAndDoesNotRepeatPreviousDayPnl() {
        var day=new com.kitehybrid.platform.historical.domain.TradingCalendar.Day(
                com.kitehybrid.platform.historical.domain.TradingCalendar.Status.EXPECTED_SESSION,
                java.util.List.of(new com.kitehybrid.platform.historical.domain.TradingCalendar.Session(java.time.LocalTime.of(9,15),java.time.LocalTime.of(15,30))));
        var calendar=new com.kitehybrid.platform.historical.domain.TradingCalendar("two-day.synthetic","fabricated",Map.of(DATE,day,DATE.plusDays(1),day));
        var first=PaperSessionSchedule.normal(calendar,calendar.fingerprint(),APPROVAL,DATE,d("100000"));
        var clock=new MutableClock();clock.now=first.earliestEntry().plusSeconds(60);
        var store=new SyntheticPaperRiskRepository(ACCOUNT,d("100000"));var risk=new PaperRiskAdmissionCoordinator(store,clock);
        risk.initializeSyntheticPolicy(CONTEXT,ACCOUNT,policy(),first,APPROVAL);
        var tx=new PaperTransactionService(store,clock);
        var buy=order(INSTRUMENT,BUY,10,clock.now);tx.reserve(CONTEXT,"buy",buy,d("1006"));tx.recordFill(CONTEXT,"buy-fill",fill(buy,"100",clock.now,"b"));
        var sell=order(INSTRUMENT,SELL,10,clock.now);tx.reserve(CONTEXT,"sell",sell,BigDecimal.ZERO);tx.recordFill(CONTEXT,"sell-fill",fill(sell,"110",clock.now,"s"));
        var lifecycle=new PaperSessionLifecycle(store,clock);clock.now=first.marketClose();lifecycle.closeSession(CONTEXT,ACCOUNT,first,"");
        var next=PaperSessionSchedule.normal(calendar,calendar.fingerprint(),APPROVAL,DATE.plusDays(1),d("100098"));clock.now=next.earliestEntry();
        lifecycle.rollover(CONTEXT,ACCOUNT,calendar,next,APPROVAL,"");
        var read=new PaperMonitoringService(store,clock,risk::recovered).read(ACCOUNT);
        assertEquals(0,d("98").compareTo(d(read.pnl().realizedNet())));
        assertEquals(0,BigDecimal.ZERO.compareTo(d(read.dailyPerformance().realizedNet())));
        assertEquals(0,BigDecimal.ZERO.compareTo(d(read.dailyPerformance().netMarked())));
        assertEquals("RECOVERY_REQUIRED",read.risk().recoveryStatus());assertTrue(read.risk().emergencyStop());
    }
    @Test void sessionViewReportsScheduleBoundariesAndPersistedCloseProof() {
        var f=new Fixture();var schedule=schedule();
        f.clock.now=schedule.entryCutoff();var cutoff=f.monitor.read(ACCOUNT).session();
        assertEquals("ENTRY_CLOSED",cutoff.phase());assertEquals(schedule.cancelEntries(),cutoff.cancelEntries());
        assertEquals(schedule.initiateExits(),cutoff.initiateExits());assertEquals(schedule.targetDeadline(),cutoff.targetDeadline());
        assertEquals(schedule.calendarFingerprint(),cutoff.calendarFingerprint());assertEquals("MISSING",cutoff.closeProofStatus());
        f.clock.now=schedule.marketClose();new PaperSessionLifecycle(f.store,f.clock).closeSession(CONTEXT,ACCOUNT,schedule,"");
        var closed=f.monitor.read(ACCOUNT).session();assertEquals("CLOSED",closed.phase());assertEquals("PRESENT",closed.closeProofStatus());
        var transaction=new PaperTransactionService(f.store,f.clock);var order=order(INSTRUMENT,BUY,1,f.clock.now);
        transaction.reserve(CONTEXT,"late-accounting-fixture",order,d("102"));
        assertEquals("INVALIDATED",f.monitor.read(ACCOUNT).session().closeProofStatus());
    }
}
