package com.kitehybrid.platform.paper;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.*;
import com.kitehybrid.platform.paper.application.*;
import com.kitehybrid.platform.paper.infrastructure.PaperSignalReportValidator;
import com.kitehybrid.platform.trading.domain.TradingProjection;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class PaperSignalReportValidatorTest {
    final ObjectMapper json=new ObjectMapper();
    final PaperSignalQualification q=PaperSignalFixtures.qualification("AARTIIND","S01",PaperSignalUniverse.syntheticInstrument("AARTIIND"),Instant.parse("2026-11-27T03:51:00Z"));
    final Path contracts=Path.of(System.getProperty("contracts.dir"));
    ObjectNode metrics(PaperSignalQualification.Metrics m) {
        var n=json.createObjectNode();n.put("trades",m.trades()).put("wins",m.wins()).put("losses",m.losses()).put("breakeven",m.breakeven());
        n.put("win_rate",m.winRate().toPlainString()).put("expectancy",m.expectancy().toPlainString()).put("net",m.net().toPlainString())
                .put("net_return","0.003").put("costs",m.costs().toPlainString()).put("drawdown",m.drawdown().toPlainString());return n;
    }
    ObjectNode report() {
        return report(q);
    }
    private ObjectNode report(PaperSignalQualification q) {
        var r=json.createObjectNode();r.put("schema_version","Phase14PairReport.v1").put("state","BACKTEST_ONLY").put("exchange","NSE")
                .put("symbol",q.symbol()).put("strategy","RSI/EMA Reversal").put("strategy_hash",q.strategyFingerprint())
                .put("policy_hash",q.policyFingerprint()).put("status","SIMULATED").put("missing_bars",0).put("unexpected_bars",0);
        r.putArray("reasons").add("SYNTHETIC_NOT_HISTORICAL_PERFORMANCE");
        var w=r.putObject("window");w.put("months",q.historyMonths()).put("end",q.stock().periodEnd().toString()).put("oos_start",q.outOfSampleStart().toString());
        var boundaries=w.putArray("fold_boundaries");q.foldBoundaries().forEach(value->boundaries.add(value.toString()));
        var qualification=r.putObject("qualification");qualification.put("qualified",true).put("adjusted_wilson_lower",q.adjustedWilsonLower());qualification.putArray("reasons");
        qualification.set("out_of_sample",metrics(q.outOfSample()));var folds=qualification.putArray("folds");q.folds().forEach(value->folds.add(metrics(value)));
        var simulation=r.putObject("simulation");simulation.put("synthetic",true).put("symbol",q.symbol()).put("strategy_hash",q.strategyFingerprint())
                .put("input_hash",q.stock().dataset().fingerprint()).put("config_hash","c".repeat(64)).put("engine","phase14-five-minute-v1")
                .put("mode","BACKTEST_ONLY").put("marked_drawdown",q.markedDrawdown()).put("exposure_seconds",18000);
        simulation.set("metrics",metrics(q.outOfSample()));simulation.putArray("no_fills");var trades=simulation.putArray("trades");
        // Fully fabricated report records, not an assertion that a research run or real market produced them.
        for(int fold=0;fold<3;fold++)for(int i=0;i<100;i++) {
            var entry=q.foldBoundaries().get(fold).plus(Duration.ofHours(9)).plus(Duration.ofMinutes(20))
                    .plus(Duration.ofDays(i/50)).plus(Duration.ofMinutes((i%50)*5L));
            trades.addObject().put("signal_at",entry.minusSeconds(300).toString()).put("entry_at",entry.toString()).put("exit_at",entry.plusSeconds(60).toString())
                    .put("entry","100").put("exit","101.01").put("quantity",1).put("reason","TARGET").put("gross","1.01").put("fees","0.01").put("net","1");
        }
        return r;
    }
    @Test void unchangedExistingReportSchemaAndCompleteCapturedChecksBindRawBytesWithoutGenuineQualification() throws Exception {
        var raw=json.writeValueAsString(report());var bound=new PaperSignalReportValidator(contracts).bindValidatedFixtureReport(raw,q);
        assertTrue(bound.fixtureChecksPassed());assertFalse(bound.genuineQualification());assertFalse(bound.stock().tradingAuthorized());
        assertEquals(TradingProjection.QualificationState.INSUFFICIENT_EVIDENCE,bound.stock().decision());
        assertEquals(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(raw.getBytes(StandardCharsets.UTF_8))),bound.stock().provenance().fingerprint());
        assertNotEquals(q.fingerprint(),bound.fingerprint(),"the complete report bytes become part of the request binding");
    }
    @Test void twelveMonthReportBindsOnlyToItsOwnWindow() throws Exception {
        var twelveMonths = PaperSignalFixtures.qualification(q.symbol(), "S01", q.stock().instrumentId(),
                Instant.parse("2026-11-27T03:51:00Z"), 12);
        var validator = new PaperSignalReportValidator(contracts);
        String raw = json.writeValueAsString(report(twelveMonths));
        var bound = validator.bindValidatedFixtureReport(raw, twelveMonths);
        assertEquals(12, bound.historyMonths());
        assertTrue(bound.fixtureChecksPassed());
        assertFalse(bound.genuineQualification());
        assertFalse(bound.stock().tradingAuthorized());
        assertNotEquals(twelveMonths.fingerprint(), bound.fingerprint(), "report bytes are bound");

        assertEquals("PAPER_SYNTHETIC_REPORT_REJECTED", assertThrows(IllegalArgumentException.class,
                () -> validator.bindValidatedFixtureReport(raw, q)).getMessage());
        assertEquals("PAPER_SYNTHETIC_REPORT_REJECTED", assertThrows(IllegalArgumentException.class,
                () -> validator.bindValidatedFixtureReport(json.writeValueAsString(report()), twelveMonths))
                .getMessage());
    }

    @Test void policyFoldConfidenceDrawdownUnknownFieldsAndEmptySimulationAreRejected() throws Exception {
        var validator=new PaperSignalReportValidator(contracts);
        var policy=report();policy.put("policy_hash","0".repeat(64));
        var fold=report();((ObjectNode)fold.path("qualification").path("folds").get(0)).put("trades",29);
        var confidence=report();((ObjectNode)confidence.path("qualification")).put("adjusted_wilson_lower","0.49");
        var drawdown=report();((ObjectNode)drawdown.path("simulation")).put("marked_drawdown","0.11");
        var unknown=report();unknown.put("unapproved_field",true);
        var empty=report();((ArrayNode)empty.path("simulation").path("trades")).removeAll();
        for(var bad:List.of(policy,fold,confidence,drawdown,unknown,empty))
            assertThrows(IllegalArgumentException.class,()->validator.bindValidatedFixtureReport(json.writeValueAsString(bad),q));
    }
    @Test void externalSchemaReferencesAreRejectedBeforeSchemaResolution(@TempDir Path temp) throws Exception {
        var directory=Files.createDirectories(temp.resolve("schemas/v1"));
        String original=Files.readString(contracts.resolve("schemas/v1/Phase14PairReport.v1.schema.json"));
        Files.writeString(directory.resolve("Phase14PairReport.v1.schema.json"),original.replace("#/$defs/Window","https://untrusted.invalid/schema"));
        assertThrows(IllegalArgumentException.class,()->new PaperSignalReportValidator(temp));
    }
}
