package com.kitehybrid.platform.paper;

import com.kitehybrid.platform.order.domain.command.OrderSide;
import com.kitehybrid.platform.paper.application.*;
import com.kitehybrid.platform.paper.domain.PaperFill;
import com.kitehybrid.platform.paper.domain.PaperOrder;
import com.kitehybrid.platform.paper.infrastructure.runtime.PaperRuntimeScheduler;
import com.kitehybrid.platform.shared.domain.Identifiers.InstrumentId;
import java.math.BigDecimal;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static com.kitehybrid.platform.paper.PaperSignalFixtures.d;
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

    @Test
    void multiSymbolCloseWaitsForSeparateDelayedFillEvidence() throws Exception {
        var f = new PaperSignalWorkflowTest.Fixture();
        var schedule = PaperEodWorkflowTest.schedule();
        var first = f.request("AARTIIND", "S01", 2, "100");
        var second = f.request("ABB", "S02", 3, "100");
        var pending = f.request("INFY", "S03", 1, "100");
        var firstInstrument = first.signal().instrumentId();
        var secondInstrument = second.signal().instrumentId();
        var entryMark = new PaperAdmissionPolicy.Mark(d("100"), f.clock.now);
        f.marks(Map.of(firstInstrument, entryMark, secondInstrument, entryMark, pending.signal().instrumentId(), entryMark));
        assertTrue(f.workflow.onSignal(first).paperEligible());
        assertTrue(f.workflow.onSignal(second).paperEligible());
        assertTrue(f.workflow.onSignal(pending).paperEligible());
        var firstEntry = f.entry(first, "100", "scheduler-first-entry");
        var secondEntry = f.entry(second, "100", "scheduler-second-entry");
        var entryFills = Map.of(firstEntry.id(), firstEntry, secondEntry.id(), secondEntry);
        var scheduler = scheduler(f);

        f.clock.now = schedule.cancelEntries();
        var cancellation = scheduler.tick();
        assertEquals(PaperSessionSchedule.Phase.CANCEL_ENTRIES, cancellation.phase());
        assertEquals(PaperOrder.State.CANCELLED, f.store.snapshot().orders().get(pending.orderId()).state());
        assertTrue(f.store.snapshot().reservations().isEmpty());
        assertEquals(entryFills, f.store.snapshot().fills());

        f.clock.now = schedule.initiateExits();
        f.mark("AARTIIND", "100");
        var missingMark = scheduler.tick();
        assertEquals("EXECUTION_EVIDENCE_REQUIRED", missingMark.status());
        assertEquals(1, missingMark.reductionsAdmitted());
        var firstReduction = reductionReceipt(f, firstInstrument, 2);
        assertEquals(Set.of(firstReduction.request().order().id()), f.store.snapshot().reservations().keySet());
        assertEquals(entryFills, f.store.snapshot().fills());

        f.clock.now = f.clock.now.plusSeconds(30);
        f.mark("ABB", "100");
        assertEquals(1, scheduler.tick().reductionsAdmitted());
        var secondReduction = reductionReceipt(f, secondInstrument, 3);
        assertEquals(Set.of(firstReduction.request().order().id(), secondReduction.request().order().id()),
                f.store.snapshot().reservations().keySet());
        var reservedJournal = f.store.journal();
        assertEquals(0, scheduler.tick().reductionsAdmitted());
        assertEquals(reservedJournal, f.store.journal());
        assertEquals(entryFills, f.store.snapshot().fills());
        assertTrue(closeProof(f).isEmpty());

        var execution = new PaperSyntheticExecutionService(f.store, f.clock, f.risk);
        f.clock.now = f.clock.now.plusSeconds(30);
        var firstExit = exitFill(f, firstReduction, "101", "scheduler-first-exit");
        var firstOutcome = execution.recordEvidence(f.context, firstReduction.commandKey(), "first-exit", firstExit, schedule);
        var oneRemaining = f.store.snapshot();
        assertEquals(0, oneRemaining.positions().get(firstInstrument).quantity());
        assertEquals(3, oneRemaining.positions().get(secondInstrument).quantity());
        assertEquals(Set.of(secondReduction.request().order().id()), oneRemaining.reservations().keySet());
        assertEquals(3, oneRemaining.fills().size());
        assertFalse(scheduler.tick().closeRecorded());
        assertEquals(oneRemaining.fills(), f.store.snapshot().fills());
        assertTrue(closeProof(f).isEmpty());

        f.clock.now = f.clock.now.plusSeconds(30);
        var secondExit = exitFill(f, secondReduction, "99", "scheduler-second-exit");
        var secondOutcome = execution.recordEvidence(f.context, secondReduction.commandKey(), "second-exit", secondExit, schedule);
        var flat = f.store.snapshot();
        assertTrue(flat.positions().values().stream().allMatch(position -> position.quantity() == 0));
        assertTrue(flat.reservations().isEmpty());
        assertEquals(0, flat.account().reservedCash().signum());
        assertEquals(0, d("99995").compareTo(flat.account().cash()));
        assertEquals(0, d("-5").compareTo(flat.account().realizedNetPnl()));
        assertEquals(Map.of(firstEntry.id(), firstEntry, secondEntry.id(), secondEntry,
                firstExit.id(), firstExit, secondExit.id(), secondExit), flat.fills());
        assertFalse(scheduler.tick().closeRecorded());
        assertTrue(closeProof(f).isEmpty());

        f.clock.now = schedule.marketClose();
        var close = scheduler.tick();
        assertEquals("SESSION_CLOSED", close.status());
        assertTrue(close.closeRecorded());
        var reconciled = f.workflow.reconcile(f.context, f.account);
        var proof = closeProof(f).orElseThrow();
        assertEquals(reconciled.stateHash(), proof.ledgerStateHash());
        assertEquals(reconciled.revision(), proof.ledgerRevision());
        assertEquals(10, reconciled.sequence());
        var finalRisk = f.store.control();
        assertTrue(finalRisk.emergencyStop());
        assertFalse(finalRisk.entriesAuthorized());
        assertFalse(finalRisk.reductionsAuthorized());

        assertEquals(firstOutcome, execution.recordEvidence(f.context, firstReduction.commandKey(), "first-exit", firstExit, schedule));
        assertEquals(secondOutcome, execution.recordEvidence(f.context, secondReduction.commandKey(), "second-exit", secondExit, schedule));
        assertEquals("SESSION_CLOSED", scheduler.tick().status());
        assertEquals(proof, closeProof(f).orElseThrow());
        assertEquals(finalRisk, f.store.control());
        assertEquals(reconciled, f.workflow.reconcile(f.context, f.account));
    }

    @Test
    void missedTargetRemainsUnresolvedAtMarketCloseAfterLateFillUntilReviewed() throws Exception {
        var f = new PaperSignalWorkflowTest.Fixture();
        var schedule = PaperEodWorkflowTest.schedule();
        var signal = f.request("SBIN", "S06", 2, "100");
        f.mark("SBIN", "100");
        assertTrue(f.workflow.onSignal(signal).paperEligible());
        f.entry(signal, "100", "scheduler-late-case-entry");
        var scheduler = scheduler(f);

        f.clock.now = schedule.initiateExits();
        f.mark("SBIN", "100");
        assertEquals(1, scheduler.tick().reductionsAdmitted());
        var reduction = reductionReceipt(f, signal.signal().instrumentId(), 2);
        f.clock.now = schedule.targetDeadline();
        assertEquals("UNRESOLVED_EOD", scheduler.tick().status());
        assertTrue(f.store.control().unresolvedEod());
        assertEquals(2, f.store.snapshot().positions().get(signal.signal().instrumentId()).quantity());

        f.clock.now = f.clock.now.plusSeconds(1);
        var fill = exitFill(f, reduction, "100", "scheduler-late-case-exit");
        new PaperSyntheticExecutionService(f.store, f.clock, f.risk)
                .recordEvidence(f.context, reduction.commandKey(), "late-exit", fill, schedule);
        assertEquals(0, f.store.snapshot().positions().get(signal.signal().instrumentId()).quantity());
        assertTrue(f.store.snapshot().reservations().isEmpty());

        f.clock.now = schedule.marketClose();
        var close = scheduler.tick();
        assertEquals(PaperSessionSchedule.Phase.CLOSED, close.phase());
        assertFalse(close.closeRecorded());
        assertTrue(closeProof(f).isEmpty());
        assertTrue(f.store.control().unresolvedEod());
        assertEquals("UNRESOLVED_EOD", close.status());

        var lifecycle = new PaperSessionLifecycle(f.store, f.clock);
        assertThrows(IllegalStateException.class, () -> lifecycle.closeSession(f.context, f.account, schedule, ""));
        var proof = lifecycle.closeSession(f.context, f.account, schedule, "SYNTHETIC-DEADLINE-REVIEW");
        assertTrue(proof.unresolvedReviewed());
        assertEquals(proof, closeProof(f).orElseThrow());
        assertEquals(f.workflow.reconcile(f.context, f.account).stateHash(), proof.ledgerStateHash());
    }

    private static PaperRiskReceipt reductionReceipt(PaperSignalWorkflowTest.Fixture f, InstrumentId instrument, long units) {
        var receipt = f.store.receipts().values().stream().filter(candidate -> {
            var order = candidate.request().order();
            return order.side() == OrderSide.SELL && order.instrumentId().equals(instrument);
        }).findFirst().orElseThrow();
        assertTrue(receipt.approved());
        assertEquals(units, receipt.request().order().quantity());
        return receipt;
    }

    private static PaperFill exitFill(PaperSignalWorkflowTest.Fixture f, PaperRiskReceipt receipt, String price, String source) {
        var order = receipt.request().order();
        return new PaperFill(UUID.randomUUID(), f.account, order.id(), order.instrumentId(), order.side(), order.quantity(),
                d(price), BigDecimal.ONE, source, "explicit-synthetic-model.v1", f.clock.now);
    }

    private static Optional<PaperSessionClose> closeProof(PaperSignalWorkflowTest.Fixture f) {
        return f.store.inAccountTransaction(f.account, locked -> locked.sessionClose(PaperEodWorkflowTest.DATE));
    }
}
