package com.kitehybrid.platform.paper;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kitehybrid.platform.paper.application.PaperAdmissionPolicy;
import com.kitehybrid.platform.paper.application.PaperSignalQualification;
import com.kitehybrid.platform.paper.application.PaperSignalReceipt;
import com.kitehybrid.platform.paper.application.PaperSignalRequest;
import com.kitehybrid.platform.paper.application.PaperSignalUniverse;
import com.kitehybrid.platform.paper.domain.PaperOrder;
import com.kitehybrid.platform.shared.domain.Identifiers.StrategyId;
import com.kitehybrid.platform.strategy.domain.StrategyDefinition;
import com.kitehybrid.platform.trading.domain.StockStrategyQualificationEvidence;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

import static com.kitehybrid.platform.paper.PaperSignalFixtures.d;
import static com.kitehybrid.platform.paper.PaperSignalFixtures.provenance;
import static org.junit.jupiter.api.Assertions.*;

class PaperCausalQualificationReplayTest {
    private static final Path CAPTURE = Path.of(System.getProperty("contracts.dir"))
            .resolve("fixtures/v1/paper-causal-qualification.synthetic.json");

    @Test
    void causalMetricsFromBothWindowsDriveSyntheticPaperAdmission() throws Exception {
        byte[] bytes = Files.readAllBytes(CAPTURE);
        String captureHash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        var capture = new ObjectMapper().enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
                .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).readTree(bytes);
        assertEquals("synthetic-causal-qualification-control.v1", text(capture, "fixture"));
        assertEquals(PaperSignalQualification.POLICY, text(capture, "policy_hash"));
        assertEquals(PaperSignalQualification.UNIVERSE, text(capture, "universe_hash"));
        assertEquals(PaperSignalQualification.ROUTE, text(capture, "route_version"));
        assertEquals(PaperSignalQualification.EXECUTION, text(capture, "execution_version"));
        assertEquals(13380, capture.required("family_size").intValue());

        var controls = new HashMap<String, JsonNode>();
        for (var row : capture.required("results")) {
            String key = text(row, "symbol") + ":" + row.required("months").intValue();
            assertNull(controls.put(key, row), "duplicate captured qualification " + key);
            assertEquals("S06", text(row, "strategy"));
            assertTrue(row.required("synthetic").booleanValue());
            assertEquals("SYNTHETIC", text(row, "data_status"));
            assertFalse(row.required("qualified").booleanValue());
        }
        assertEquals(Set.of("INFY:6", "INFY:12", "TCS:6", "TCS:12"), controls.keySet());

        for (int months : List.of(6, 12)) {
            var fixture = new PaperSignalWorkflowTest.Fixture();
            var positive = controls.get("INFY:" + months);
            var negative = controls.get("TCS:" + months);
            assertTrue(positive.required("numerical_gate").booleanValue());
            assertFalse(negative.required("numerical_gate").booleanValue());
            var rejected = request(fixture, capture, negative, captureHash);
            var accepted = request(fixture, capture, positive, captureHash);
            assertTrue(accepted.qualification().fixtureChecksPassed());
            assertTrue(accepted.qualification().outOfSample().trades() >= 100);
            assertFalse(rejected.qualification().fixtureChecksPassed());
            assertTrue(rejected.qualification().outOfSample().trades() < 100);
            fixture.marks(Map.of(
                    accepted.signal().instrumentId(), new PaperAdmissionPolicy.Mark(d("100"), fixture.clock.now),
                    rejected.signal().instrumentId(), new PaperAdmissionPolicy.Mark(d("100"), fixture.clock.now)));

            var before = fixture.workflow.reconcile(fixture.context, fixture.account);
            var riskBefore = fixture.store.control();
            var denial = fixture.workflow.onSignal(rejected);
            assertEquals(PaperSignalReceipt.Reason.QUALIFICATION_REJECTED, denial.reason());
            assertNull(denial.admission());
            assertTrue(fixture.store.receipts().isEmpty());
            assertTrue(fixture.store.snapshot().orders().isEmpty());
            assertTrue(fixture.store.snapshot().reservations().isEmpty());
            assertEquals(riskBefore, fixture.store.control());
            assertEquals(before, fixture.workflow.reconcile(fixture.context, fixture.account));

            var approval = fixture.workflow.onSignal(accepted);
            assertEquals(PaperSignalReceipt.Reason.SYNTHETIC_PAPER_ONLY, approval.reason());
            assertTrue(approval.admission().approved());
            assertFalse(approval.genuineQualification());
            assertFalse(accepted.qualification().stock().tradingAuthorized());
            assertEquals(PaperOrder.State.RESERVED, fixture.store.snapshot().orders().get(accepted.orderId()).state());
            assertEquals(Set.of(accepted.orderId()), fixture.store.snapshot().reservations().keySet());
            assertEquals(Set.of(accepted.key()), fixture.store.receipts().keySet());
            assertEquals(Set.of(accepted.key(), rejected.key()), fixture.store.signalReceipts().keySet());
            assertTrue(fixture.store.snapshot().fills().isEmpty());
            assertTrue(fixture.store.snapshot().positions().isEmpty());

            var after = fixture.workflow.reconcile(fixture.context, fixture.account);
            assertEquals(approval, fixture.workflow.onSignal(accepted));
            assertEquals(denial, fixture.workflow.onSignal(rejected));
            assertEquals(after, fixture.workflow.reconcile(fixture.context, fixture.account));
        }
    }

    private static PaperSignalRequest request(PaperSignalWorkflowTest.Fixture fixture, JsonNode capture,
            JsonNode row, String captureHash) {
        String symbol = text(row, "symbol");
        String strategy = text(row, "strategy");
        int months = row.required("months").intValue();
        var base = fixture.request(symbol, strategy, 1, "100");
        var end = Instant.parse(text(row, "period_end"));
        var observed = end.plusSeconds(1);
        var expires = fixture.clock.now.plus(Duration.ofDays(1));
        var holdout = metrics(row.required("holdout"));
        var policy = new StockStrategyQualificationEvidence.PolicyEvidence(
                "frozen.phase1415", "1", text(capture, "policy_hash"), 100, d("70"), true);
        // The aggregate fixture digest binds the captured projection. The dataset and result
        // digests retain the producer's lineage without carrying candles or individual trades.
        var stock = new StockStrategyQualificationEvidence(
                PaperSignalUniverse.syntheticInstrument(symbol),
                new StrategyDefinition(new StrategyId(strategy), text(row, "strategy_version")),
                Duration.ofMinutes(5), Instant.parse(text(row, "period_start")), end,
                holdout.trades(), holdout.wins(), holdout.losses() + holdout.breakeven(),
                text(row, "cost_model"), holdout.costs(), decimal(row, "slippage_bps"),
                provenance("python-causal-fixture-dataset", text(row, "dataset_hash"), observed, expires),
                Optional.of(policy),
                provenance("python-causal-fixture:" + text(row, "result_hash"), captureHash, observed, expires));
        var boundaries = new ArrayList<Instant>();
        row.required("fold_boundaries").forEach(node -> boundaries.add(Instant.parse(node.textValue())));
        var folds = new ArrayList<PaperSignalQualification.Metrics>();
        row.required("folds").forEach(node -> folds.add(metrics(node)));
        var reasons = new ArrayList<String>();
        row.required("reasons").forEach(node -> reasons.add(node.textValue()));
        var qualification = new PaperSignalQualification(stock, symbol, text(capture, "policy_hash"),
                text(capture, "universe_hash"), text(row, "strategy_hash"), text(capture, "route_version"),
                text(capture, "execution_version"), capture.required("family_size").intValue(), months,
                Instant.parse(text(row, "holdout_start")), boundaries, holdout, folds,
                decimal(row, "adjusted_wilson_lower"), decimal(row, "marked_drawdown"),
                row.required("synthetic").booleanValue(), row.required("numerical_gate").booleanValue(), reasons);
        assertTrue(qualification.methodologyMatches());
        return PaperSignalWorkflowTest.copy(base, base.signal(), base.expiresAt(), qualification);
    }

    private static PaperSignalQualification.Metrics metrics(JsonNode node) {
        return new PaperSignalQualification.Metrics(node.required("trades").longValue(),
                node.required("wins").longValue(), node.required("losses").longValue(),
                node.required("breakeven").longValue(), decimal(node, "win_rate"),
                decimal(node, "expectancy"), decimal(node, "net"), decimal(node, "costs"),
                decimal(node, "drawdown"));
    }

    private static BigDecimal decimal(JsonNode node, String field) {
        return d(text(node, field));
    }

    private static String text(JsonNode node, String field) {
        return node.required(field).textValue();
    }
}
