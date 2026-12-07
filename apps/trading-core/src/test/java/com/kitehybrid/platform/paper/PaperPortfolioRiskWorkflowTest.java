package com.kitehybrid.platform.paper;

import com.kitehybrid.platform.order.domain.command.OrderSide;
import com.kitehybrid.platform.paper.application.PaperAdmissionPolicy;
import com.kitehybrid.platform.paper.application.PaperApprovedPolicy;
import com.kitehybrid.platform.paper.application.PaperAutomatedWorkflow;
import com.kitehybrid.platform.paper.application.PaperSessionLifecycle;
import com.kitehybrid.platform.paper.application.PaperSignalReceipt;
import com.kitehybrid.platform.paper.application.PaperSignalRequest;
import com.kitehybrid.platform.paper.application.PaperSignalUniverse;
import com.kitehybrid.platform.paper.domain.PaperFill;
import com.kitehybrid.platform.paper.domain.PaperOrder;
import com.kitehybrid.platform.shared.domain.Identifiers.InstrumentId;
import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

import static com.kitehybrid.platform.paper.PaperSignalFixtures.d;
import static org.junit.jupiter.api.Assertions.*;

class PaperPortfolioRiskWorkflowTest {
    private static final int UNITS = 90;

    @Test
    void markedPortfolioDeniesNewExposureUntilExplicitReductionFills() throws Exception {
        var fixture = new PaperSignalWorkflowTest.Fixture();
        PaperApprovedPolicy.require(fixture.store.control().policy());
        var schedule = PaperEodWorkflowTest.schedule();
        var first = fixture.request("AARTIIND", "S01", UNITS, "100");
        var second = fixture.request("ABB", "S02", UNITS, "100");
        var third = fixture.request("INFY", "S03", UNITS, "100");
        var pending = fixture.request("TCS", "S04", UNITS, "100");
        mark(fixture, Map.of("AARTIIND", "100", "ABB", "100", "INFY", "100", "TCS", "100"));

        for (var request : List.of(first, second, third, pending)) {
            assertTrue(fixture.workflow.onSignal(request).paperEligible());
        }
        assertTrue(fixture.store.snapshot().fills().isEmpty());
        for (var request : List.of(first, second, third)) {
            fixture.entry(request, "100", "entry-" + request.qualification().symbol());
        }
        assertEquals(Set.of(pending.orderId()), fixture.store.snapshot().reservations().keySet());

        fixture.clock.now = fixture.clock.now.plusSeconds(1);
        mark(fixture, Map.of("AARTIIND", "150", "ABB", "150", "INFY", "150", "TCS", "150", "RELIANCE", "100"));
        var tooMuch = fixture.request("RELIANCE", "S06", UNITS, "100");
        assertEquals(0, d("63315").compareTo(proposedExposure(fixture, tooMuch)));
        var denied = assertExposureDenied(fixture, tooMuch);

        var target = exitInstruction(fixture);
        var targetResult = fixture.workflow.onExitObservation(first, target, schedule);
        assertEquals(PaperAutomatedWorkflow.ExitReason.TARGET, targetResult.reason());
        assertTrue(targetResult.admission().approved());
        assertEquals(UNITS, fixture.store.snapshot().positions().get(first.signal().instrumentId()).quantity());
        assertEquals(3, fixture.store.snapshot().fills().size());
        var whileSellIsReserved = fixture.request("RELIANCE", "S06", UNITS, "100");
        assertEquals(0, d("63315").compareTo(proposedExposure(fixture, whileSellIsReserved)));
        assertExposureDenied(fixture, whileSellIsReserved);

        recordExit(fixture, first, target, targetResult, "150");
        assertEquals(0, fixture.store.snapshot().positions().get(first.signal().instrumentId()).quantity());
        var reduced = fixture.workflow.reconcile(fixture.context, fixture.account);
        assertEquals(denied, fixture.workflow.onSignal(tooMuch));
        assertEquals(reduced, fixture.workflow.reconcile(fixture.context, fixture.account));
        var fresh = fixture.request("RELIANCE", "S06", UNITS, "100");
        assertEquals(0, d("49747.50").compareTo(proposedExposure(fixture, fresh)));
        assertTrue(fixture.workflow.onSignal(fresh).paperEligible());
        assertEquals(Set.of(pending.orderId(), fresh.orderId()), fixture.store.snapshot().reservations().keySet());

        fixture.clock.now = schedule.initiateExits();
        var eod = fixture.workflow.advanceEod(fixture.context, fixture.account, schedule);
        assertEquals(Set.of(pending.orderId(), fresh.orderId()), eod.cancelled());
        assertEquals(Map.of(second.signal().instrumentId(), (long) UNITS, third.signal().instrumentId(), (long) UNITS),
                eod.reductionsRequired());
        assertEquals(4, fixture.store.snapshot().fills().size());
        mark(fixture, Map.of("ABB", "100", "INFY", "100"));
        for (var request : List.of(second, third)) {
            var exit = exitInstruction(fixture);
            var result = fixture.workflow.onExitObservation(request, exit, schedule);
            assertEquals(PaperAutomatedWorkflow.ExitReason.EOD, result.reason());
            assertTrue(result.admission().approved());
            recordExit(fixture, request, exit, result, "100");
        }

        fixture.clock.now = schedule.marketClose();
        assertTrue(fixture.workflow.advanceEod(fixture.context, fixture.account, schedule).finalReconciled());
        var ledger = fixture.store.snapshot();
        assertTrue(ledger.reservations().isEmpty());
        assertTrue(ledger.positions().values().stream().allMatch(position -> position.quantity() == 0));
        assertEquals(6, ledger.fills().size());
        assertEquals(0, d("104494").compareTo(ledger.account().cash()));
        assertEquals(0, d("4494").compareTo(ledger.account().realizedNetPnl()));
        var reconciliation = fixture.workflow.reconcile(fixture.context, fixture.account);
        assertEquals(16, reconciliation.sequence());
        var lifecycle = new PaperSessionLifecycle(fixture.store, fixture.clock);
        var proof = lifecycle.closeSession(fixture.context, fixture.account, schedule, "");
        assertEquals(reconciliation.stateHash(), proof.ledgerStateHash());
        assertEquals(reconciliation.revision(), proof.ledgerRevision());
        assertEquals(proof, fixture.store.inAccountTransaction(fixture.account,
                locked -> locked.sessionClose(PaperEodWorkflowTest.DATE)).orElseThrow());
        assertTrue(fixture.store.control().emergencyStop());
    }

    private static PaperSignalReceipt assertExposureDenied(PaperSignalWorkflowTest.Fixture fixture,
            PaperSignalRequest request) {
        var before = fixture.workflow.reconcile(fixture.context, fixture.account);
        var risk = fixture.store.control();
        var receipt = fixture.workflow.onSignal(request);
        assertEquals(PaperSignalReceipt.Reason.RISK_REJECTED, receipt.reason());
        assertEquals(PaperAdmissionPolicy.Reason.EXPOSURE_LIMIT, receipt.admission().reason());
        assertEquals(receipt, fixture.store.signalReceipts().get(request.key()));
        assertEquals(receipt.admission(), fixture.store.receipts().get(request.key()));
        assertEquals(before, fixture.workflow.reconcile(fixture.context, fixture.account));
        assertEquals(risk, fixture.store.control());
        assertFalse(fixture.store.snapshot().orders().containsKey(request.orderId()));
        return receipt;
    }

    private static BigDecimal proposedExposure(PaperSignalWorkflowTest.Fixture fixture, PaperSignalRequest request) {
        var ledger = fixture.store.snapshot();
        var marks = fixture.book.get();
        BigDecimal value = marks.get(request.signal().instrumentId()).price()
                .multiply(BigDecimal.valueOf(request.signal().quantity()));
        for (var position : ledger.positions().values()) {
            if (position.quantity() > 0) {
                value = value.add(marks.get(position.instrumentId()).price().multiply(BigDecimal.valueOf(position.quantity())));
            }
        }
        for (var order : ledger.orders().values()) {
            if (order.side() == OrderSide.BUY && order.state() == PaperOrder.State.RESERVED) {
                value = value.add(marks.get(order.instrumentId()).price().multiply(BigDecimal.valueOf(order.quantity())));
            }
        }
        return value.multiply(PaperApprovedPolicy.policy().limits().priceBuffer());
    }

    private static void mark(PaperSignalWorkflowTest.Fixture fixture, Map<String, String> prices) {
        var marks = new HashMap<InstrumentId, PaperAdmissionPolicy.Mark>();
        prices.forEach((symbol, price) -> marks.put(PaperSignalUniverse.syntheticInstrument(symbol),
                new PaperAdmissionPolicy.Mark(d(price), fixture.clock.now)));
        fixture.marks(marks);
    }

    private static PaperAutomatedWorkflow.ExitInstruction exitInstruction(PaperSignalWorkflowTest.Fixture fixture) {
        return new PaperAutomatedWorkflow.ExitInstruction(UUID.randomUUID(), fixture.clock.now, UNITS, d("0.02"), d("0.02"));
    }

    private static void recordExit(PaperSignalWorkflowTest.Fixture fixture, PaperSignalRequest request,
            PaperAutomatedWorkflow.ExitInstruction instruction, PaperAutomatedWorkflow.ExitResult result, String price) {
        var key = "portfolio-exit-" + request.qualification().symbol();
        var fill = new PaperFill(UUID.randomUUID(), fixture.account, result.admission().request().order().id(),
                request.signal().instrumentId(), OrderSide.SELL, instruction.quantity(), d(price),
                BigDecimal.ONE, key, "explicit-synthetic-model.v1", fixture.clock.now);
        fixture.workflow.recordExitEvidence(request, instruction, key, fill, PaperEodWorkflowTest.schedule());
    }
}
