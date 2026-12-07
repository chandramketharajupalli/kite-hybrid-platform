package com.kitehybrid.platform.paper;

import com.kitehybrid.platform.order.domain.command.OrderSide;
import com.kitehybrid.platform.paper.application.PaperAdmissionPolicy;
import com.kitehybrid.platform.paper.application.PaperApprovedPolicy;
import com.kitehybrid.platform.paper.application.PaperJournalCommand;
import com.kitehybrid.platform.paper.application.PaperLedgerFingerprint;
import com.kitehybrid.platform.paper.application.PaperSignalReceipt;
import com.kitehybrid.platform.paper.application.PaperSignalRequest;
import com.kitehybrid.platform.paper.application.PaperSignalUniverse;
import com.kitehybrid.platform.paper.domain.PaperOrder;
import com.kitehybrid.platform.shared.domain.Identifiers.InstrumentId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

import static com.kitehybrid.platform.paper.PaperSignalFixtures.d;
import static org.junit.jupiter.api.Assertions.*;

class PaperPortfolioConcurrentAdmissionTest {
    @Test
    void competingSymbolsShareAggregateLimitAcrossHoldingsAndPendingBuys() throws Exception {
        var fixture = new PaperSignalWorkflowTest.Fixture();
        var policy = fixture.store.control().policy();
        PaperApprovedPolicy.require(policy);

        var firstHolding = fixture.request("AARTIIND", "S01", 90, "100");
        var secondHolding = fixture.request("ABB", "S02", 90, "100");
        var pending = fixture.request("INFY", "S03", 90, "100");
        mark(fixture, Map.of("AARTIIND", "100", "ABB", "100", "INFY", "100"));
        for (var request : List.of(firstHolding, secondHolding, pending)) {
            assertTrue(fixture.workflow.onSignal(request).paperEligible());
        }
        fixture.entry(firstHolding, "100", "concurrent-exposure-entry-aartiind");
        fixture.entry(secondHolding, "100", "concurrent-exposure-entry-abb");
        assertEquals(Set.of(pending.orderId()), fixture.store.snapshot().reservations().keySet());

        fixture.clock.now = fixture.clock.now.plusSeconds(1);
        mark(fixture, Map.of("AARTIIND", "160", "ABB", "160", "INFY", "160", "RELIANCE", "100", "SBIN", "100"));
        var firstCandidate = fixture.request("RELIANCE", "S05", 90, "100");
        var secondCandidate = fixture.request("SBIN", "S06", 90, "100");

        // Three symbols at 90 x 160 consume 43,416 after the buffer. Each contender adds 9,045.
        var existingExposure = d("43200").multiply(policy.limits().priceBuffer());
        var candidateExposure = d("9000").multiply(policy.limits().priceBuffer());
        var aggregateLimit = policy.limits().maxExposure();
        assertTrue(existingExposure.add(candidateExposure).compareTo(aggregateLimit) < 0);
        assertTrue(existingExposure.add(candidateExposure.multiply(d("2"))).compareTo(aggregateLimit) > 0);
        assertEquals(5, policy.maxConcurrentPositions());

        assertCompetingSignals(fixture, firstCandidate, secondCandidate, PaperAdmissionPolicy.Reason.EXPOSURE_LIMIT);
    }

    @Test
    void competingSymbolsShareTheLastPositionSlot() throws Exception {
        var fixture = new PaperSignalWorkflowTest.Fixture();
        PaperApprovedPolicy.require(fixture.store.control().policy());
        var holding = fixture.request("AARTIIND", "S01", 1, "100");
        var abb = fixture.request("ABB", "S02", 1, "100");
        var infy = fixture.request("INFY", "S03", 1, "100");
        var tcs = fixture.request("TCS", "S04", 1, "100");
        mark(fixture, Map.of("AARTIIND", "100", "ABB", "100", "INFY", "100", "TCS", "100",
                "RELIANCE", "100", "SBIN", "100"));

        for (var entry : List.of(holding, abb, infy, tcs)) {
            assertTrue(fixture.workflow.onSignal(entry).paperEligible());
        }
        fixture.entry(holding, "100", "concurrent-slot-entry-aartiind");
        assertEquals(1L, fixture.store.snapshot().positions().get(holding.signal().instrumentId()).quantity());
        assertEquals(Set.of(abb.orderId(), infy.orderId(), tcs.orderId()),
                fixture.store.snapshot().reservations().keySet());

        var firstCandidate = fixture.request("RELIANCE", "S05", 1, "100");
        var secondCandidate = fixture.request("SBIN", "S06", 1, "100");
        assertCompetingSignals(fixture, firstCandidate, secondCandidate,
                PaperAdmissionPolicy.Reason.CONCURRENT_POSITION_LIMIT);
        assertEquals(4, fixture.store.snapshot().reservations().size());
        assertEquals(1, fixture.store.snapshot().fills().size());
    }

    private static void assertCompetingSignals(PaperSignalWorkflowTest.Fixture fixture, PaperSignalRequest first,
            PaperSignalRequest second, PaperAdmissionPolicy.Reason expectedDenial) throws Exception {
        assertNotEquals(first.signal().instrumentId(), second.signal().instrumentId());
        var before = fixture.store.snapshot();
        var journalBefore = fixture.store.journal();
        var riskBefore = fixture.store.control();
        var expectedSignals = new HashMap<>(fixture.store.signalReceipts());
        var expectedRisk = new HashMap<>(fixture.store.receipts());

        var ready = new CountDownLatch(2);
        var start = new CountDownLatch(1);
        List<PaperSignalReceipt> receipts;
        var requests = List.of(first, second);
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var contenders = requests.stream().map(request -> executor.submit(() -> {
                ready.countDown();
                assertTrue(start.await(10, TimeUnit.SECONDS), "Both contenders must be released");
                return fixture.workflow.onSignal(request);
            })).toList();
            try {
                assertTrue(ready.await(10, TimeUnit.SECONDS), "Both contenders must be ready before release");
            } finally {
                start.countDown();
            }
            receipts = List.of(contenders.getFirst().get(10, TimeUnit.SECONDS),
                    contenders.getLast().get(10, TimeUnit.SECONDS));
        }

        assertEquals(1, receipts.stream().filter(PaperSignalReceipt::paperEligible).count());
        var accepted = receipts.stream().filter(PaperSignalReceipt::paperEligible).findFirst().orElseThrow();
        var denied = receipts.stream().filter(receipt -> !receipt.paperEligible()).findFirst().orElseThrow();
        assertEquals(PaperAdmissionPolicy.Reason.APPROVED, accepted.admission().reason());
        assertEquals(PaperSignalReceipt.Reason.RISK_REJECTED, denied.reason());
        assertEquals(expectedDenial, denied.admission().reason());
        assertNull(denied.admission().outcome());

        var request = accepted.request();
        var order = new PaperOrder(fixture.account, request.orderId(), request.signal().instrumentId(),
                OrderSide.BUY, request.signal().quantity(), request.signal().timestamp(), PaperOrder.State.RECORDED);
        var reservation = new PaperJournalCommand.Reserve(fixture.context, request.key(), order, request.cashBound());
        assertEquals(reservation, accepted.admission().request());
        var expectedLedger = reservation.apply(before);
        var after = fixture.store.snapshot();
        assertEquals(PaperLedgerFingerprint.of(expectedLedger), PaperLedgerFingerprint.of(after));
        assertEquals(before.fills(), after.fills());
        assertFalse(after.orders().containsKey(denied.request().orderId()));
        assertFalse(after.reservations().containsKey(denied.request().orderId()));
        assertEquals(riskBefore, fixture.store.control());

        var journal = fixture.store.journal();
        assertEquals(journalBefore.size() + 1, journal.size());
        assertEquals(journalBefore, journal.subList(0, journalBefore.size()));
        assertEquals(reservation, journal.getLast().command());
        for (int index = 0; index < requests.size(); index++) {
            var contender = requests.get(index);
            var receipt = receipts.get(index);
            assertEquals(contender, receipt.request());
            assertEquals(after.account().revision(), receipt.admission().ledgerRevision());
            expectedSignals.put(contender.key(), receipt);
            expectedRisk.put(contender.key(), receipt.admission());
        }
        assertEquals(expectedSignals, fixture.store.signalReceipts());
        assertEquals(expectedRisk, fixture.store.receipts());

        var reconciled = fixture.workflow.reconcile(fixture.context, fixture.account);
        assertEquals(receipts.getFirst(), fixture.workflow.onSignal(first));
        assertEquals(receipts.getLast(), fixture.workflow.onSignal(second));
        assertEquals(expectedSignals, fixture.store.signalReceipts());
        assertEquals(expectedRisk, fixture.store.receipts());
        assertEquals(reconciled, fixture.workflow.reconcile(fixture.context, fixture.account));
    }

    private static void mark(PaperSignalWorkflowTest.Fixture fixture, Map<String, String> prices) {
        var marks = new HashMap<InstrumentId, PaperAdmissionPolicy.Mark>();
        prices.forEach((symbol, price) -> marks.put(PaperSignalUniverse.syntheticInstrument(symbol),
                new PaperAdmissionPolicy.Mark(d(price), fixture.clock.now)));
        fixture.marks(marks);
    }
}
