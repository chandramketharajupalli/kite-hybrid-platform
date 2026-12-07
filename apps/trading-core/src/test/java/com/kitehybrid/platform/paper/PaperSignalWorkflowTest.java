package com.kitehybrid.platform.paper;

import com.kitehybrid.platform.order.domain.Signal;
import com.kitehybrid.platform.order.domain.command.OrderSide;
import com.kitehybrid.platform.paper.application.*;
import com.kitehybrid.platform.paper.domain.*;
import com.kitehybrid.platform.shared.domain.Identifiers.*;
import com.kitehybrid.platform.trading.domain.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;
import org.junit.jupiter.api.Test;
import static com.kitehybrid.platform.paper.PaperSignalFixtures.*;
import static org.junit.jupiter.api.Assertions.*;

class PaperSignalWorkflowTest {
    static final class Fixture {
        final PaperAccount.Id account;
        final PaperJournalCommand.SyntheticContext context=new PaperJournalCommand.SyntheticContext("signal-workflow-fixture");
        final PaperEodWorkflowTest.MutableClock clock=new PaperEodWorkflowTest.MutableClock();
        final PaperSignalUniverse universe;
        final SyntheticPaperRiskRepository store;
        final PaperRiskAdmissionCoordinator risk;
        final PaperSignalAdmissionCoordinator signals;
        final PaperAutomatedFixtureBook book;
        final PaperAutomatedWorkflow workflow;
        Fixture() throws Exception { this(new PaperAccount.Id(UUID.randomUUID())); }
        Fixture(PaperAccount.Id account) throws Exception { this(account, PaperEodWorkflowTest.schedule()); }
        Fixture(PaperAccount.Id account, PaperSessionSchedule schedule) throws Exception {
            clock.now = schedule.earliestEntry().plusSeconds(60);
            this.account=account;
            universe=universe();store=new SyntheticPaperRiskRepository(account,d("100000"));
            risk=new PaperRiskAdmissionCoordinator(store,clock);
            risk.initializeSyntheticPolicy(context,account,PaperEodWorkflowTest.policy(),schedule,PaperEodWorkflowTest.APPROVAL);
            resume(risk,account);signals=new PaperSignalAdmissionCoordinator(store,risk,clock,universe);
            book=new PaperAutomatedFixtureBook(clock);workflow=new PaperAutomatedWorkflow(store,risk,signals,book,clock);
        }
        PaperSignalRequest request(String symbol,String strategy,int quantity,String price) {
            return request(symbol, strategy, quantity, price, 6);
        }
        PaperSignalRequest request(String symbol, String strategy, int quantity, String price,
                int historyMonths, int... foldTradeCounts) {
            var instrument=PaperSignalUniverse.syntheticInstrument(symbol);
            var signal=new Signal(new SignalId(UUID.randomUUID()),new StrategyId(strategy),instrument,Signal.Side.BUY,
                    quantity,d(price),clock.now,"1",Signal.Reason.THRESHOLD_CROSSED);
            return new PaperSignalRequest(PaperSignalRequest.VERSION,account,context,UUID.randomUUID(),1,"SignalEvent",Optional.empty(),signal,
                    clock.now.plusSeconds(30),d(price).multiply(BigDecimal.valueOf(quantity)).multiply(d("1.005")).add(BigDecimal.ONE),true,
                    qualification(symbol, strategy, instrument, clock.now, historyMonths, foldTradeCounts));
        }
        void marks(Map<InstrumentId,PaperAdmissionPolicy.Mark> values) {
            book.observe(values,provenance("explicit-fabricated-marks","c".repeat(64),clock.now,clock.now.plusSeconds(300)));
        }
        void mark(String symbol,String price) { marks(Map.of(PaperSignalUniverse.syntheticInstrument(symbol),new PaperAdmissionPolicy.Mark(d(price),clock.now))); }
        PaperFill entry(PaperSignalRequest request,String price,String key) {
            return entry(request, price, key, PaperEodWorkflowTest.schedule());
        }
        PaperFill entry(PaperSignalRequest request, String price, String key, PaperSessionSchedule schedule) {
            var fill=new PaperFill(UUID.randomUUID(),account,request.orderId(),request.signal().instrumentId(),OrderSide.BUY,
                    request.signal().quantity(),d(price),BigDecimal.ONE,key,"explicit-synthetic-model.v1",clock.now);
            workflow.recordEntryEvidence(request,key,fill,schedule);return fill;
        }
    }
    static void resume(PaperRiskAdmissionCoordinator risk,PaperAccount.Id account) {
        risk.recover(account,new PaperRiskAdmissionCoordinator.RecoveryAuthorization(PaperEodWorkflowTest.APPROVAL,true,true,true,true));
    }
    static PaperSignalRequest copy(PaperSignalRequest r,Signal signal,Instant expires,PaperSignalQualification qualification) {
        return new PaperSignalRequest(r.version(),r.accountId(),r.context(),r.eventId(),r.envelopeVersion(),r.eventType(),r.correlationId(),
                signal,expires,r.cashBound(),r.indicatorWarmupComplete(),qualification);
    }
    static PaperSignalQualification altered(PaperSignalQualification q,String policy,List<Instant> boundaries,List<String> reasons) {
        return new PaperSignalQualification(q.stock(),q.symbol(),policy,q.universeFingerprint(),q.strategyFingerprint(),q.routeVersion(),q.executionVersion(),
                q.familySize(),q.historyMonths(),q.outOfSampleStart(),boundaries,q.outOfSample(),q.folds(),q.adjustedWilsonLower(),q.markedDrawdown(),
                q.reportSynthetic(),q.reportChecksPassed(),reasons);
    }
    @Test void nextInfySessionRequiresExplicitRecoveryAndFreshSignalsAfterRollover() throws Exception {
        var calendar = PaperSessionLifecycleTest.calendar();
        var firstDay = PaperSessionLifecycleTest.FIRST;
        var nextDay = PaperSessionLifecycleTest.NEXT;
        var approval = PaperApprovedPolicy.REFERENCE;
        var first = PaperSessionSchedule.normal(calendar, calendar.fingerprint(), approval, firstDay, d("100000"));
        var next = PaperSessionSchedule.normal(calendar, calendar.fingerprint(), approval, nextDay, d("99998"));
        var f = new Fixture(new PaperAccount.Id(UUID.randomUUID()), first);
        var lifecycle = new PaperSessionLifecycle(f.store, f.clock);

        var firstSignal = f.request("INFY", "S01", 1, "100");
        var unseenFirstSignal = f.request("INFY", "S02", 1, "100");
        f.mark("INFY", "100");
        var firstAdmission = f.workflow.onSignal(firstSignal);
        assertTrue(firstAdmission.paperEligible());
        f.entry(firstSignal, "100", "first-entry", first);
        var firstClose = closeInfySession(f, lifecycle, firstSignal, first, "first-exit");
        var priorLedger = f.workflow.reconcile(f.context, f.account);
        assertEquals(4L, firstClose.ledgerRevision());

        f.clock.now = next.earliestEntry();
        var rolled = lifecycle.rollover(f.context, f.account, calendar, next, "SYNTHETIC-ROLLOVER", "");
        assertTrue(rolled.emergencyStop());
        assertFalse(f.risk.recovered(rolled));

        f.mark("INFY", "100");
        var beforeRecovery = f.request("INFY", "S06", 1, "100");
        var denied = f.workflow.onSignal(beforeRecovery);
        assertEquals(PaperSignalReceipt.Reason.RISK_REJECTED, denied.reason());
        assertEquals(PaperAdmissionPolicy.Reason.RECOVERY_REQUIRED, denied.admission().reason());
        assertEquals(priorLedger, f.workflow.reconcile(f.context, f.account));

        var recovery = f.risk.recover(f.account, new PaperRiskAdmissionCoordinator.RecoveryAuthorization(
                "SYNTHETIC-NEXT-SESSION-RECOVERY", true, true, true, true));
        assertEquals(rolled.revision() + 1, recovery.revision());
        assertTrue(f.risk.recovered(recovery));
        assertEquals(firstClose.ledgerStateHash(), recovery.recoveryStateHash());

        assertEquals(denied, f.workflow.onSignal(beforeRecovery));
        assertEquals(firstAdmission, f.workflow.onSignal(firstSignal));
        assertEquals(PaperSignalReceipt.Reason.EXPIRED_SIGNAL, f.workflow.onSignal(unseenFirstSignal).reason());
        assertEquals(priorLedger, f.workflow.reconcile(f.context, f.account));

        var nextSignal = f.request("INFY", "S06", 1, "100");
        assertTrue(f.workflow.onSignal(nextSignal).paperEligible());
        assertEquals(PaperOrder.State.RESERVED, f.store.snapshot().orders().get(nextSignal.orderId()).state());
        assertEquals(2, f.store.snapshot().fills().size(), "admission does not fabricate execution evidence");
        f.entry(nextSignal, "100", "next-entry", next);
        var nextClose = closeInfySession(f, lifecycle, nextSignal, next, "next-exit");

        var ledger = f.store.snapshot();
        var finalReplay = f.workflow.reconcile(f.context, f.account);
        assertEquals(4, ledger.fills().size());
        assertEquals(0L, ledger.positions().get(nextSignal.signal().instrumentId()).quantity());
        assertTrue(ledger.reservations().isEmpty());
        assertEquals(0, d("99996").compareTo(ledger.account().cash()));
        assertEquals(8L, finalReplay.sequence());
        assertEquals(8L, nextClose.ledgerRevision());
        assertEquals(finalReplay.stateHash(), nextClose.ledgerStateHash());
        assertEquals(firstClose, f.store.inAccountTransaction(f.account, locked -> locked.sessionClose(firstDay)).orElseThrow());
        assertEquals(nextClose, f.store.inAccountTransaction(f.account, locked -> locked.sessionClose(nextDay)).orElseThrow());
        assertTrue(f.store.control().emergencyStop());
        assertFalse(f.risk.recovered(f.store.control()));
    }

    static PaperSessionClose closeInfySession(Fixture f, PaperSessionLifecycle lifecycle,
            PaperSignalRequest entry, PaperSessionSchedule schedule, String fillKey) {
        var instrument = entry.signal().instrumentId();
        f.clock.now = schedule.initiateExits();
        var required = f.workflow.advanceEod(f.context, f.account, schedule);
        assertEquals(Map.of(instrument, 1L), required.reductionsRequired());
        var price = entry.signal().referencePrice();
        f.mark("INFY", price.toPlainString());
        var instruction = new PaperAutomatedWorkflow.ExitInstruction(UUID.randomUUID(), f.clock.now, 1, d("0.02"), d("0.02"));
        var exit = f.workflow.onExitObservation(entry, instruction, schedule);
        assertEquals(PaperAutomatedWorkflow.ExitReason.EOD, exit.reason());
        assertTrue(exit.admission().approved());
        assertEquals(1L, f.store.snapshot().positions().get(instrument).quantity());
        var fill = new PaperFill(UUID.randomUUID(), f.account, exit.admission().request().order().id(),
                instrument, OrderSide.SELL, 1, price, BigDecimal.ONE, fillKey, "explicit-synthetic-model.v1", f.clock.now);
        f.workflow.recordExitEvidence(entry, instruction, fillKey, fill, schedule);
        f.clock.now = schedule.marketClose();
        return lifecycle.closeSession(f.context, f.account, schedule, "");
    }


    @Test void twoInstrumentsFlowThroughSignalsRiskExplicitFillsStopsTargetsEodAndReconciliation() throws Exception {
        var f=new Fixture();var a=f.request("AARTIIND","S01",10,"100");var b=f.request("ABB","S06",5,"200");
        f.marks(Map.of(a.signal().instrumentId(),new PaperAdmissionPolicy.Mark(d("100"),f.clock.now),b.signal().instrumentId(),new PaperAdmissionPolicy.Mark(d("200"),f.clock.now)));
        assertTrue(f.workflow.onSignal(a).paperEligible());assertTrue(f.workflow.onSignal(b).paperEligible());
        assertTrue(f.store.snapshot().fills().isEmpty());assertTrue(f.store.snapshot().positions().isEmpty());
        f.entry(a,"100","entry-a");f.entry(b,"200","entry-b");
        assertEquals(10,f.store.snapshot().positions().get(a.signal().instrumentId()).quantity());
        f.clock.now=f.clock.now.plusSeconds(1);
        f.marks(Map.of(a.signal().instrumentId(),new PaperAdmissionPolicy.Mark(d("97"),f.clock.now),b.signal().instrumentId(),new PaperAdmissionPolicy.Mark(d("205"),f.clock.now)));
        var stop=new PaperAutomatedWorkflow.ExitInstruction(UUID.randomUUID(),f.clock.now,10,d("0.02"),d("0.02"));
        var target=new PaperAutomatedWorkflow.ExitInstruction(UUID.randomUUID(),f.clock.now,5,d("0.02"),d("0.02"));
        var stopResult=f.workflow.onExitObservation(a,stop,PaperEodWorkflowTest.schedule());
        var targetResult=f.workflow.onExitObservation(b,target,PaperEodWorkflowTest.schedule());
        assertEquals(PaperAutomatedWorkflow.ExitReason.STOP_LOSS,stopResult.reason());assertEquals(PaperAutomatedWorkflow.ExitReason.TARGET,targetResult.reason());
        assertTrue(stopResult.admission().approved());assertTrue(targetResult.admission().approved());
        assertEquals(10,f.store.snapshot().positions().get(a.signal().instrumentId()).quantity(),"a trigger must not invent a fill");
        for(var pair:List.of(new Object[]{a,stop,stopResult,"97"},new Object[]{b,target,targetResult,"205"})) {
            var request=(PaperSignalRequest)pair[0];var instruction=(PaperAutomatedWorkflow.ExitInstruction)pair[1];var result=(PaperAutomatedWorkflow.ExitResult)pair[2];
            var fill=new PaperFill(UUID.randomUUID(),f.account,result.admission().request().order().id(),request.signal().instrumentId(),OrderSide.SELL,
                    instruction.quantity(),d((String)pair[3]),BigDecimal.ONE,"exit-"+instruction.eventId(),"explicit-synthetic-model.v1",f.clock.now);
            f.workflow.recordExitEvidence(request,instruction,"exit-"+instruction.eventId(),fill,PaperEodWorkflowTest.schedule());
        }
        assertEquals(0,d("99991").compareTo(f.store.snapshot().account().cash()));assertEquals(0,d("-9").compareTo(f.store.snapshot().account().realizedNetPnl()));
        assertEquals(4,f.store.snapshot().fills().size());assertEquals(2,f.store.signalReceipts().size());
        f.clock.now=PaperEodWorkflowTest.schedule().marketClose();
        assertTrue(f.workflow.advanceEod(f.context,f.account,PaperEodWorkflowTest.schedule()).finalReconciled());
        assertEquals(PaperLedgerFingerprint.of(f.store.snapshot()),f.workflow.reconcile(f.context,f.account).stateHash());
        assertFalse(a.qualification().genuineQualification());assertFalse(a.qualification().stock().tradingAuthorized());
        assertEquals(TradingProjection.QualificationState.INSUFFICIENT_EVIDENCE,a.qualification().stock().decision());
    }
    @Test void exactSignalReplaySurvivesExpiryAndRestartButAnyPayloadChangeConflicts() throws Exception {
        var f=new Fixture();var request=f.request("AARTIIND","S01",1,"100");f.mark("AARTIIND","100");
        var original=f.workflow.onSignal(request);f.clock.now=f.clock.now.plusSeconds(31);
        var restarted=new PaperSignalAdmissionCoordinator(f.store,new PaperRiskAdmissionCoordinator(f.store,f.clock),f.clock,f.universe);
        assertEquals(original,restarted.admit(request,f.book.get()));assertEquals(1,f.store.snapshot().orders().size());
        var s=request.signal();
        for(var changed:List.of(new Signal(s.id(),s.strategyId(),s.instrumentId(),s.side(),s.quantity(),s.referencePrice(),s.timestamp().plusSeconds(1),s.strategyVersion(),s.reason()),
                new Signal(s.id(),new StrategyId("S02"),s.instrumentId(),s.side(),s.quantity(),s.referencePrice(),s.timestamp(),s.strategyVersion(),s.reason()),
                new Signal(s.id(),s.strategyId(),s.instrumentId(),s.side(),s.quantity(),s.referencePrice(),s.timestamp(),"2",s.reason())))
            assertThrows(IllegalArgumentException.class,()->restarted.admit(copy(request,changed,request.expiresAt(),request.qualification()),f.book.get()));
        assertEquals(1,f.store.signalReceipts().size());
    }
    @Test void concurrentDuplicateSignalsReserveOnlyOnceAndConcurrentPositionsUseExistingCap() throws Exception {
        var f=new Fixture();var same=f.request("AARTIIND","S01",1,"100");f.mark("AARTIIND","100");
        try(var executor=Executors.newVirtualThreadPerTaskExecutor()) {
            var start=new CountDownLatch(1);var tasks=new ArrayList<Future<PaperSignalReceipt>>();
            for(int i=0;i<8;i++)tasks.add(executor.submit(()->{start.await();return f.workflow.onSignal(same);}));
            start.countDown();var first=tasks.getFirst().get(10,TimeUnit.SECONDS);
            for(var task:tasks)assertEquals(first,task.get(10,TimeUnit.SECONDS));
        }
        assertEquals(1,f.store.snapshot().orders().size());assertEquals(1,f.store.signalReceipts().size());
        f.entry(same, "100", "entry-duplicate-source");
        var names=f.universe.members().values().stream().filter(s->!s.equals("AARTIIND")).sorted().limit(5).toList();
        var observations=new HashMap<InstrumentId,PaperAdmissionPolicy.Mark>(f.book.get());
        for(var name:names)observations.put(PaperSignalUniverse.syntheticInstrument(name),new PaperAdmissionPolicy.Mark(d("100"),f.clock.now));
        f.marks(observations);
        for(int i=0;i<4;i++)assertTrue(f.workflow.onSignal(f.request(names.get(i),"S01",1,"100")).paperEligible());
        assertEquals(1L, f.store.snapshot().positions().get(same.signal().instrumentId()).quantity());
        assertEquals(4, f.store.snapshot().reservations().size());
        var beforeDenial = f.workflow.reconcile(f.context, f.account);
        var rejected=f.workflow.onSignal(f.request(names.getLast(),"S02",1,"100"));
        assertEquals(PaperAdmissionPolicy.Reason.CONCURRENT_POSITION_LIMIT, rejected.admission().reason());
        assertEquals(5, f.store.snapshot().orders().size());
        assertEquals(beforeDenial, f.workflow.reconcile(f.context, f.account));
    }
    @Test void timeQualificationAndCanonicalUniverseChecksFailClosed() throws Exception {
        var f=new Fixture();f.mark("AARTIIND","100");
        var stale=f.request("AARTIIND","S01",1,"100");var s=stale.signal();
        var old=new Signal(s.id(),s.strategyId(),s.instrumentId(),s.side(),s.quantity(),s.referencePrice(),s.timestamp().minusSeconds(6),s.strategyVersion(),s.reason());
        assertEquals(PaperSignalReceipt.Reason.STALE_SIGNAL,f.workflow.onSignal(copy(stale,old,stale.expiresAt(),stale.qualification())).reason());
        var future=f.request("AARTIIND","S01",1,"100");var v=future.signal();
        var ahead=new Signal(v.id(),v.strategyId(),v.instrumentId(),v.side(),v.quantity(),v.referencePrice(),v.timestamp().plusSeconds(1),v.strategyVersion(),v.reason());
        assertEquals(PaperSignalReceipt.Reason.FUTURE_SIGNAL,f.workflow.onSignal(copy(future,ahead,future.expiresAt(),future.qualification())).reason());
        var expired=f.request("AARTIIND","S01",1,"100");f.clock.now=f.clock.now.plusSeconds(30);
        assertEquals(PaperSignalReceipt.Reason.EXPIRED_SIGNAL,f.workflow.onSignal(expired).reason());
        var weak=f.request("AARTIIND","S01",1,"100");
        assertEquals(PaperSignalReceipt.Reason.METHODOLOGY_MISMATCH,f.workflow.onSignal(copy(weak,weak.signal(),weak.expiresAt(),altered(weak.qualification(),"0".repeat(64),weak.qualification().foldBoundaries(),weak.qualification().reportReasons()))).reason());
        var folds=f.request("AARTIIND","S01",1,"100");var shifted=new ArrayList<>(folds.qualification().foldBoundaries());shifted.set(1,shifted.get(1).plusSeconds(86400));
        assertEquals(PaperSignalReceipt.Reason.QUALIFICATION_REJECTED,f.workflow.onSignal(copy(folds,folds.signal(),folds.expiresAt(),altered(folds.qualification(),PaperSignalQualification.POLICY,shifted,folds.qualification().reportReasons()))).reason());
        var emptyReasons=f.request("AARTIIND","S01",1,"100");
        assertEquals(PaperSignalReceipt.Reason.QUALIFICATION_REJECTED,f.workflow.onSignal(copy(emptyReasons,emptyReasons.signal(),emptyReasons.expiresAt(),altered(emptyReasons.qualification(),PaperSignalQualification.POLICY,emptyReasons.qualification().foldBoundaries(),List.of()))).reason());
        assertThrows(IllegalArgumentException.class,()->PaperSignalUniverse.fromCsvBytes("1115 arbitrary symbols with a claimed fingerprint".getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        assertTrue(f.store.snapshot().orders().isEmpty());
    }

    @Test void mixedWindowQualificationsAdmitOnlyPassingStockStrategyWindows() throws Exception {
        var f = new Fixture();
        var shortWindowPass = f.request("INFY", "S01", 1, "100", 6);
        var longWindowFail = f.request("INFY", "S01", 1, "100", 12, 29, 100, 100);
        var shortWindowFail = f.request("TCS", "S06", 1, "100", 6, 29, 100, 100);
        var longWindowPass = f.request("TCS", "S06", 1, "100", 12);
        f.marks(Map.of(
                shortWindowPass.signal().instrumentId(), new PaperAdmissionPolicy.Mark(d("100"), f.clock.now),
                longWindowPass.signal().instrumentId(), new PaperAdmissionPolicy.Mark(d("100"), f.clock.now)));

        var before = f.workflow.reconcile(f.context, f.account);
        var riskBefore = f.store.control();
        var riskReceiptsBefore = f.store.receipts();
        var rejected = List.of(f.workflow.onSignal(longWindowFail), f.workflow.onSignal(shortWindowFail));
        for (var receipt : rejected) {
            var qualification = receipt.request().qualification();
            assertTrue(qualification.methodologyMatches());
            assertEquals(229, qualification.outOfSample().trades());
            assertEquals(29, qualification.folds().getFirst().trades());
            assertFalse(qualification.fixtureChecksPassed());
            assertEquals(PaperSignalReceipt.Reason.QUALIFICATION_REJECTED, receipt.reason());
            assertFalse(receipt.paperEligible());
            assertNull(receipt.admission());
            assertEquals(receipt, f.store.signalReceipts().get(receipt.key()));
        }
        assertEquals(2, f.store.signalReceipts().size());
        assertEquals(riskBefore, f.store.control());
        assertEquals(riskReceiptsBefore, f.store.receipts());
        assertEquals(before, f.workflow.reconcile(f.context, f.account));
        assertTrue(f.store.snapshot().orders().isEmpty());
        assertTrue(f.store.snapshot().reservations().isEmpty());

        for (var request : List.of(shortWindowPass, longWindowPass)) {
            var receipt = f.workflow.onSignal(request);
            assertTrue(request.qualification().fixtureChecksPassed());
            assertEquals(PaperSignalReceipt.Reason.SYNTHETIC_PAPER_ONLY, receipt.reason());
            assertTrue(receipt.admission().approved());
            assertFalse(receipt.genuineQualification());
            assertFalse(request.qualification().stock().tradingAuthorized());
        }
        var snapshot = f.store.snapshot();
        var reservedOrders = Set.of(shortWindowPass.orderId(), longWindowPass.orderId());
        assertEquals(reservedOrders, snapshot.orders().keySet());
        assertEquals(reservedOrders, snapshot.reservations().keySet());
        assertTrue(snapshot.orders().values().stream().allMatch(order -> order.state() == PaperOrder.State.RESERVED));
        assertTrue(snapshot.fills().isEmpty());
        assertTrue(snapshot.positions().isEmpty());
        assertEquals(Set.of(shortWindowPass.key(), longWindowPass.key()), f.store.receipts().keySet());

        var after = f.workflow.reconcile(f.context, f.account);
        for (var receipt : rejected) {
            assertEquals(receipt, f.workflow.onSignal(receipt.request()));
        }
        assertEquals(after, f.workflow.reconcile(f.context, f.account));
        assertEquals(4, f.store.signalReceipts().size());
    }

    @Test void databaseFailureRollsBackSignalRiskAndOrderWhileLostAckReplaysCommittedOutcome() throws Exception {
        var f=new Fixture();var request=f.request("AARTIIND","S01",1,"100");f.mark("AARTIIND","100");f.store.failBeforeCommit=true;
        assertThrows(IllegalStateException.class,()->f.workflow.onSignal(request));
        assertTrue(f.store.snapshot().orders().isEmpty());assertTrue(f.store.signalReceipts().isEmpty());assertTrue(f.store.receipts().isEmpty());
        var lost=new AtomicBoolean(true);
        PaperLedgerRepository acknowledgmentLost=new PaperLedgerRepository() {
            public <T>T inAccountTransaction(PaperAccount.Id account,Function<LockedAccount,T> work) {
                T result=f.store.inAccountTransaction(account,work);if(lost.getAndSet(false))throw new IllegalStateException("Synthetic lost acknowledgment");return result;
            }
        };
        var bridge=new PaperSignalAdmissionCoordinator(acknowledgmentLost,f.risk,f.clock,f.universe);
        assertThrows(IllegalStateException.class,()->bridge.admit(request,f.book.get()));
        assertTrue(bridge.admit(request,f.book.get()).paperEligible());assertEquals(1,f.store.snapshot().orders().size());
        assertEquals(1,f.store.journal().size());assertEquals(1,f.store.signalReceipts().size());assertEquals(1,f.store.receipts().size());
    }
    @Test void corruptedProjectionCannotReplayAnAcceptedSignalReceipt() throws Exception {
        var f=new Fixture();var request=f.request("AARTIIND","S01",1,"100");f.mark("AARTIIND","100");f.workflow.onSignal(request);
        PaperLedgerRepository corrupt=new PaperLedgerRepository() {
            public <T>T inAccountTransaction(PaperAccount.Id account,Function<LockedAccount,T> work) {
                return f.store.inAccountTransaction(account,locked->work.apply(new LockedAccount() {
                    public PaperLedger snapshot(){return PaperLedger.funded(account,d("100001"));}
                    public PaperLedger genesis(){return locked.genesis();}public List<PaperJournalEntry> journal(){return locked.journal();}
                    public void replace(long revision,PaperLedger replacement){throw new AssertionError("No write permitted");}
                }));
            }
        };
        assertThrows(IllegalStateException.class,()->new PaperSignalAdmissionCoordinator(corrupt,f.risk,f.clock,f.universe).admit(request,f.book.get()));
    }
    @Test void restartRestoresFullEntryEvidenceButNewProtectiveExecutionNeedsExplicitRecovery() throws Exception {
        var f=new Fixture();var request=f.request("AARTIIND","S01",10,"100");f.mark("AARTIIND","100");f.workflow.onSignal(request);f.entry(request,"100","entry");
        var restartedRisk=new PaperRiskAdmissionCoordinator(f.store,f.clock);var restarted=new PaperAutomatedWorkflow(f.store,restartedRisk,
                new PaperSignalAdmissionCoordinator(f.store,restartedRisk,f.clock,f.universe),f.book,f.clock);
        assertEquals(List.of(request),restarted.recoverEntries(f.context,f.account));f.clock.now=f.clock.now.plusSeconds(31);f.mark("AARTIIND","97");
        var blocked=new PaperAutomatedWorkflow.ExitInstruction(UUID.randomUUID(),f.clock.now,10,d("0.02"),d("0.02"));
        assertEquals(PaperAdmissionPolicy.Reason.RECOVERY_REQUIRED,restarted.onExitObservation(request,blocked,PaperEodWorkflowTest.schedule()).admission().reason());
        resume(restartedRisk,f.account);var authorized=new PaperAutomatedWorkflow.ExitInstruction(UUID.randomUUID(),f.clock.now,10,d("0.02"),d("0.02"));
        assertTrue(restarted.onExitObservation(restarted.recoverEntries(f.context,f.account).getFirst(),authorized,PaperEodWorkflowTest.schedule()).admission().approved());
        assertEquals(1,f.store.snapshot().fills().size(),"recovery and trigger alone do not create an execution");
    }
    @Test void dailyLossHaltBlocksNewSignalsWhileExplicitReductionsAndUnresolvedEodStayHonest() throws Exception {
        var f=new Fixture();var entry=f.request("AARTIIND","S01",50,"100");f.mark("AARTIIND","100");f.workflow.onSignal(entry);f.entry(entry,"100","entry");
        var next=f.request("ABB","S02",1,"100");f.marks(Map.of(entry.signal().instrumentId(),new PaperAdmissionPolicy.Mark(d("70"),f.clock.now),
                next.signal().instrumentId(),new PaperAdmissionPolicy.Mark(d("100"),f.clock.now)));
        var denied=f.workflow.onSignal(next);assertEquals(PaperAdmissionPolicy.Reason.DAILY_LOSS_LIMIT,denied.admission().reason());assertTrue(f.store.control().riskHalt());
        var exit=new PaperAutomatedWorkflow.ExitInstruction(UUID.randomUUID(),f.clock.now,50,d("0.02"),d("0.02"));
        assertTrue(f.workflow.onExitObservation(entry,exit,PaperEodWorkflowTest.schedule()).admission().approved());
        f.clock.now=PaperEodWorkflowTest.schedule().targetDeadline();
        var missed=f.workflow.advanceEod(f.context,f.account,PaperEodWorkflowTest.schedule());assertTrue(missed.unresolved().contains(entry.signal().instrumentId()));
        assertEquals(50,f.store.snapshot().positions().get(entry.signal().instrumentId()).quantity());
        f.clock.now=PaperEodWorkflowTest.schedule().marketClose();assertFalse(f.workflow.advanceEod(f.context,f.account,PaperEodWorkflowTest.schedule()).finalReconciled());
        assertEquals(1,f.store.snapshot().fills().size());
    }
    @Test void newFillNeedsMatchingInstrumentPriceAndTimeWhileReservationStaysIntact() throws Exception {
        var f=new Fixture();var request=f.request("AARTIIND","S01",1,"100");f.mark("AARTIIND","100");f.workflow.onSignal(request);
        var fill=new PaperFill(UUID.randomUUID(),f.account,request.orderId(),request.signal().instrumentId(),OrderSide.BUY,1,d("100"),BigDecimal.ONE,
                "explicit-event","explicit-synthetic-model.v1",f.clock.now);
        f.marks(Map.of());assertThrows(IllegalArgumentException.class,()->f.workflow.recordEntryEvidence(request,"fill",fill,PaperEodWorkflowTest.schedule()));
        f.mark("AARTIIND","99");assertThrows(IllegalArgumentException.class,()->f.workflow.recordEntryEvidence(request,"fill",fill,PaperEodWorkflowTest.schedule()));
        f.clock.now=f.clock.now.plusSeconds(1);f.mark("AARTIIND","100");
        assertThrows(IllegalArgumentException.class,()->f.workflow.recordEntryEvidence(request,"fill",fill,PaperEodWorkflowTest.schedule()));
        assertTrue(f.store.snapshot().fills().isEmpty());assertEquals(1,f.store.snapshot().reservations().size());
    }
    @Test void expiredFixtureProvenanceRejectsAnOtherwiseFreshFill() throws Exception {
        var f=new Fixture();var request=f.request("AARTIIND","S01",1,"100");f.mark("AARTIIND","100");f.workflow.onSignal(request);
        var at=f.clock.now;f.book.observe(Map.of(request.signal().instrumentId(),new PaperAdmissionPolicy.Mark(d("100"),at)),
                provenance("expires-before-fill","d".repeat(64),at,at.plusNanos(1)));f.clock.now=at.plusNanos(1);
        var fill=new PaperFill(UUID.randomUUID(),f.account,request.orderId(),request.signal().instrumentId(),OrderSide.BUY,1,d("100"),BigDecimal.ONE,
                "explicit-event","explicit-synthetic-model.v1",at);
        assertTrue(f.book.get().isEmpty());assertThrows(IllegalArgumentException.class,()->f.workflow.recordEntryEvidence(request,"fill",fill,PaperEodWorkflowTest.schedule()));
        assertEquals(1,f.store.snapshot().reservations().size());assertTrue(f.store.snapshot().fills().isEmpty());
    }
    @Test void acceptedFillReplaysAfterBothSourceExpiryAndStalenessWithoutNewPriceEvidence() throws Exception {
        var f=new Fixture();var request=f.request("AARTIIND","S01",1,"100");f.mark("AARTIIND","100");f.workflow.onSignal(request);
        var at=f.clock.now;f.book.observe(Map.of(request.signal().instrumentId(),new PaperAdmissionPolicy.Mark(d("100"),at)),
                provenance("short-lived-fixture","e".repeat(64),at,at.plusNanos(1)));
        var fill=new PaperFill(UUID.randomUUID(),f.account,request.orderId(),request.signal().instrumentId(),OrderSide.BUY,1,d("100"),BigDecimal.ONE,
                "explicit-event","explicit-synthetic-model.v1",at);
        var accepted=f.workflow.recordEntryEvidence(request,"fill",fill,PaperEodWorkflowTest.schedule());f.clock.now=at.plusSeconds(6);
        assertTrue(f.book.get().isEmpty());assertEquals(accepted,f.workflow.recordEntryEvidence(request,"fill",fill,PaperEodWorkflowTest.schedule()));
        assertEquals(1,f.store.snapshot().fills().size());assertEquals(0,d("99899").compareTo(f.store.snapshot().account().cash()));
    }
}
