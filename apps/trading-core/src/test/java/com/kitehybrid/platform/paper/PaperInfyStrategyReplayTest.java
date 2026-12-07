package com.kitehybrid.platform.paper;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kitehybrid.platform.order.domain.Signal;
import com.kitehybrid.platform.order.domain.command.OrderSide;
import com.kitehybrid.platform.paper.application.PaperAdmissionPolicy;
import com.kitehybrid.platform.paper.application.PaperApprovedPolicy;
import com.kitehybrid.platform.paper.application.PaperAutomatedWorkflow;
import com.kitehybrid.platform.paper.application.PaperSignalReceipt;
import com.kitehybrid.platform.paper.application.PaperSignalUniverse;
import com.kitehybrid.platform.paper.domain.PaperAccount;
import com.kitehybrid.platform.paper.domain.PaperFill;
import com.kitehybrid.platform.paper.domain.PaperOrder;
import com.kitehybrid.platform.paper.infrastructure.PaperSignalContractAdapter;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import static com.kitehybrid.platform.paper.PaperSignalFixtures.d;
import static org.junit.jupiter.api.Assertions.*;

class PaperInfyStrategyReplayTest {
    private static final Path CONTRACTS = Path.of(System.getProperty("contracts.dir"));
    private static final PaperAccount.Id ACCOUNT =
            new PaperAccount.Id(UUID.fromString("f1460f00-0000-4000-8000-000000000001"));

    static List<Arguments> exportedSignals() throws Exception {
        var mapper = new ObjectMapper();
        var cases = new ArrayList<Arguments>();
        var eventIds = new HashSet<String>();
        var signalIds = new HashSet<String>();
        for (int months : List.of(6, 12)) {
            var suffix = months == 6 ? "six" : "twelve";
            var envelopes = mapper.readTree(
                    CONTRACTS.resolve("fixtures/v1/paper-signal.infy-" + suffix + ".synthetic.json").toFile());
            assertTrue(envelopes.isArray(), "producer envelopes must be an array");
            var strategies = new ArrayList<String>();
            for (var envelope : envelopes) {
                assertEquals(months, envelope.path("research").path("history_window_months").intValue());
                var event = envelope.path("signal_event");
                var strategy = event.path("payload").path("strategy_id").asText();
                assertTrue(eventIds.add(event.path("event_id").asText()), "duplicate export event");
                assertTrue(signalIds.add(event.path("payload").path("signal_id").asText()), "duplicate export signal");
                strategies.add(strategy);
                cases.add(Arguments.of(months, strategy, envelope));
            }
            assertEquals(List.of("S01", "S02", "S03", "S04", "S05", "S06"), strategies);
        }
        return cases;
    }

    @ParameterizedTest(name = "{0} months, {1} INFY synthetic replay")
    @MethodSource("exportedSignals")
    void replaysEntryRiskExplicitFillsAndMarketClose(int months, String strategy, JsonNode envelope) throws Exception {
        // Each producer fixture represents its own fabricated session for this instrument.
        var fixture = new PaperSignalWorkflowTest.Fixture(ACCOUNT);
        var schedule = PaperEodWorkflowTest.schedule();
        fixture.clock.now = Instant.parse(envelope.path("signal_event").path("event_timestamp").asText());
        var instrument = PaperSignalUniverse.syntheticInstrument("INFY");
        var qualification = PaperSignalFixtures.qualification("INFY", strategy, instrument, fixture.clock.now, months);
        var adapter = new PaperSignalContractAdapter(CONTRACTS, fixture.clock);
        var otherWindow = PaperSignalFixtures.qualification("INFY", strategy, instrument, fixture.clock.now,
                months == 6 ? 12 : 6);
        assertEquals("PAPER_SIGNAL_CONTRACT_REJECTED", assertThrows(IllegalArgumentException.class,
                () -> adapter.parse(envelope.toString(), otherWindow)).getMessage());
        var request = adapter.parse(envelope.toString(), qualification);
        assertEquals(months, request.qualification().historyMonths());
        assertEquals(ACCOUNT, request.accountId());
        assertEquals(fixture.context, request.context());
        assertEquals(instrument, request.signal().instrumentId());
        assertEquals(Signal.Side.BUY, request.signal().side());
        assertEquals(1L, request.signal().quantity());
        assertFalse(request.qualification().genuineQualification());
        assertFalse(request.qualification().stock().tradingAuthorized());
        PaperApprovedPolicy.require(fixture.store.control().policy());

        var price = request.signal().referencePrice();
        fixture.mark("INFY", price.toPlainString());
        var journalBeforeDenial = fixture.workflow.reconcile(fixture.context, ACCOUNT);
        var oversized = fixture.request("INFY", strategy,
                Math.toIntExact(fixture.store.control().policy().limits().maxOrderQuantity() + 1), price.toPlainString());
        var rejected = fixture.workflow.onSignal(oversized);
        assertEquals(PaperSignalReceipt.Reason.RISK_REJECTED, rejected.reason());
        assertEquals(PaperAdmissionPolicy.Reason.QUANTITY_LIMIT, rejected.admission().reason());
        assertEquals(journalBeforeDenial, fixture.workflow.reconcile(fixture.context, ACCOUNT));

        var admitted = fixture.workflow.onSignal(request);
        assertTrue(admitted.paperEligible());
        assertTrue(admitted.admission().approved());
        assertEquals(admitted, fixture.workflow.onSignal(request));
        assertEquals(PaperOrder.State.RESERVED, fixture.store.snapshot().orders().get(request.orderId()).state());
        assertTrue(fixture.store.snapshot().positions().isEmpty());
        assertTrue(fixture.store.snapshot().fills().isEmpty(), "admission reserves an order without filling it");

        var buy = new PaperFill(eventId(strategy, "buy"), ACCOUNT, request.orderId(), instrument,
                OrderSide.BUY, 1, price, BigDecimal.ONE, "entry", "explicit-synthetic-model.v1", fixture.clock.now);
        fixture.workflow.recordEntryEvidence(request, "entry", buy, schedule);
        assertEquals(buy, fixture.store.snapshot().fills().get(buy.id()));
        assertEquals(1L, fixture.store.snapshot().positions().get(instrument).quantity());

        fixture.clock.now = schedule.initiateExits();
        fixture.mark("INFY", price.toPlainString());
        var eod = fixture.workflow.advanceEod(fixture.context, ACCOUNT, schedule);
        assertEquals(Map.of(instrument, 1L), eod.reductionsRequired());
        var instruction = new PaperAutomatedWorkflow.ExitInstruction(eventId(strategy, "eod"), fixture.clock.now,
                1L, d("0.02"), d("0.02"));
        var exit = fixture.workflow.onExitObservation(request, instruction, schedule);
        assertEquals(PaperAutomatedWorkflow.ExitReason.EOD, exit.reason());
        assertTrue(exit.admission().approved());
        assertEquals(1, fixture.store.snapshot().fills().size(), "the EOD instruction must supply its own fill");
        assertEquals(1L, fixture.store.snapshot().positions().get(instrument).quantity());

        var sell = new PaperFill(eventId(strategy, "sell"), ACCOUNT, exit.admission().request().order().id(),
                instrument, OrderSide.SELL, 1, price, BigDecimal.ONE, "eod-fill", "explicit-synthetic-model.v1", fixture.clock.now);
        var recorded = fixture.workflow.recordExitEvidence(request, instruction, "eod-fill", sell, schedule);
        assertEquals(recorded, fixture.workflow.recordExitEvidence(request, instruction, "eod-fill", sell, schedule));

        var ledger = fixture.store.snapshot();
        assertEquals(Map.of(buy.id(), buy, sell.id(), sell), ledger.fills());
        assertEquals(2, ledger.orders().size());
        assertTrue(ledger.orders().values().stream().allMatch(order -> order.state() == PaperOrder.State.FILLED));
        assertEquals(0L, ledger.positions().get(instrument).quantity());
        assertTrue(ledger.reservations().isEmpty());
        assertEquals(0, d("99998").compareTo(ledger.account().cash()));
        assertEquals(0, d("-2").compareTo(ledger.account().realizedNetPnl()));

        var scheduler = PaperRuntimeSchedulerTest.scheduler(fixture);
        fixture.clock.now = schedule.marketClose();
        var close = scheduler.tick();
        assertEquals("SESSION_CLOSED", close.status());
        assertTrue(close.closeRecorded());
        var proof = fixture.store.inAccountTransaction(ACCOUNT,
                account -> account.sessionClose(PaperEodWorkflowTest.DATE)).orElseThrow();
        var reconciliation = fixture.workflow.reconcile(fixture.context, ACCOUNT);
        assertEquals(4L, reconciliation.sequence());
        assertEquals(4L, reconciliation.revision());
        assertEquals(reconciliation.stateHash(), proof.ledgerStateHash());
        assertEquals(reconciliation.revision(), proof.ledgerRevision());
        assertTrue(fixture.store.control().emergencyStop());
        assertEquals("", fixture.store.control().recoveryEpoch());

        var riskRevision = fixture.store.control().revision();
        fixture.clock.now = fixture.clock.now.plusSeconds(1);
        assertEquals("SESSION_CLOSED", scheduler.tick().status());
        assertEquals(proof, fixture.store.inAccountTransaction(ACCOUNT,
                account -> account.sessionClose(PaperEodWorkflowTest.DATE)).orElseThrow());
        assertEquals(reconciliation, fixture.workflow.reconcile(fixture.context, ACCOUNT));
        assertEquals(riskRevision, fixture.store.control().revision());
    }

    private static UUID eventId(String strategy, String type) {
        return UUID.nameUUIDFromBytes(("synthetic-infy-replay:" + strategy + ":" + type).getBytes(StandardCharsets.UTF_8));
    }
}
