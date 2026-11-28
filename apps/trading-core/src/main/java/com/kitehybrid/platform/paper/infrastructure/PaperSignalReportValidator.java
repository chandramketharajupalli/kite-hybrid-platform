package com.kitehybrid.platform.paper.infrastructure;

import com.fasterxml.jackson.core.*;
import com.fasterxml.jackson.databind.*;
import com.kitehybrid.platform.paper.application.PaperSignalQualification;
import com.kitehybrid.platform.trading.domain.*;
import com.networknt.schema.*;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.time.Instant;
import java.util.*;

/** Validates the existing complete report artifact and binds its bytes; never runs strategies or recomputes confidence intervals. */
public final class PaperSignalReportValidator {
    private static final int MAX_BYTES=1048576;
    private static final Map<String,String> NAMES=Map.of("S01","RSI/EMA Reversal","S02","EMA Trend Crossover",
            "S03","RSI Momentum","S04","Bollinger Reversion","S05","VWAP Reclaim","S06","Opening Range Breakout");
    private final ObjectMapper json;
    private final JsonSchema schema;
    public PaperSignalReportValidator(Path contractsDirectory) {
        var factory=JsonFactory.builder().streamReadConstraints(StreamReadConstraints.builder().maxNestingDepth(64)
                .maxStringLength(MAX_BYTES).maxNumberLength(64).build()).build();
        json=new ObjectMapper(factory).enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
                .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);
        try {
            var file=contractsDirectory.resolve("schemas/v1/Phase14PairReport.v1.schema.json");
            String absolute=file.toAbsolutePath().toString();
            if(absolute.startsWith("\\\\") || absolute.startsWith("//") || Files.isSymbolicLink(file)
                    || !Files.isRegularFile(file) || Files.size(file)>65536) throw rejected();
            var definition=json.readTree(Files.readString(file));
            if(!definition.path("$id").asText().equals("https://kite-hybrid.local/schemas/v1/Phase14PairReport.v1.schema.json")
                    || !definition.path("$schema").asText().equals("https://json-schema.org/draft/2020-12/schema"))throw rejected();
            localOnly(definition);
            schema=JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012).getSchema(definition,
                    SchemaValidatorsConfig.builder().formatAssertionsEnabled(true).build());
        } catch(Exception unavailable) { throw rejected(); }
    }
    public PaperSignalQualification bindValidatedFixtureReport(String input,PaperSignalQualification captured) {
        try {
            Objects.requireNonNull(captured);if(input==null || input.getBytes(StandardCharsets.UTF_8).length>MAX_BYTES)throw rejected();
            var report=json.readTree(input);if(!schema.validate(report).isEmpty())throw rejected();
            var simulation=report.path("simulation");var qualification=report.path("qualification");var window=report.path("window");
            if(!captured.methodologyMatches() || !captured.fixtureChecksPassed()
                    || !text(report,"schema_version").equals("Phase14PairReport.v1") || !text(report,"state").equals("BACKTEST_ONLY")
                    || !text(report,"exchange").equals("NSE") || !text(report,"symbol").equals(captured.symbol())
                    || !text(report,"strategy").equals(NAMES.get(captured.stock().strategy().id().value()))
                    || !text(report,"strategy_hash").equals(captured.strategyFingerprint())
                    || !text(report,"policy_hash").equals(captured.policyFingerprint()) || !text(report,"status").equals("SIMULATED")
                    || !strings(report.path("reasons")).equals(captured.reportReasons())
                    || number(report,"missing_bars").signum()!=0 || number(report,"unexpected_bars").signum()!=0
                    || !simulation.path("synthetic").isBoolean() || !simulation.path("synthetic").booleanValue()
                    || !text(simulation,"symbol").equals(captured.symbol()) || !text(simulation,"strategy_hash").equals(captured.strategyFingerprint())
                    || !text(simulation,"input_hash").equals(captured.stock().dataset().fingerprint())
                    || number(simulation,"marked_drawdown").compareTo(captured.markedDrawdown())!=0
                    || !qualification.path("qualified").isBoolean() || !qualification.path("qualified").booleanValue()
                    || !strings(qualification.path("reasons")).isEmpty()
                    || number(qualification,"adjusted_wilson_lower").compareTo(captured.adjustedWilsonLower())!=0
                    || number(window,"months").intValueExact()!=captured.historyMonths()
                    || !Instant.parse(text(window,"end")).equals(captured.stock().periodEnd())
                    || !Instant.parse(text(window,"oos_start")).equals(captured.outOfSampleStart())) throw rejected();
            var boundaries=window.path("fold_boundaries");if(boundaries.size()!=4)throw rejected();
            for(int i=0;i<4;i++)if(!Instant.parse(boundaries.get(i).textValue()).equals(captured.foldBoundaries().get(i)))throw rejected();
            metrics(qualification.path("out_of_sample"),captured.outOfSample());
            var folds=qualification.path("folds");if(folds.size()!=3)throw rejected();for(int i=0;i<3;i++)metrics(folds.get(i),captured.folds().get(i));
            long declared=number(simulation.path("metrics"),"trades").longValueExact();
            if(declared!=simulation.path("trades").size() || declared<captured.outOfSample().trades())throw rejected();
            var s=captured.stock();var p=s.provenance();String hash=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(input.getBytes(StandardCharsets.UTF_8)));
            var provenance=new EvidenceProvenance(p.sourceIdentity(),hash,p.observedAt(),p.expiresAt(),p.origin(),p.retention());
            var bound=new StockStrategyQualificationEvidence(s.instrumentId(),s.strategy(),s.timeframe(),s.periodStart(),s.periodEnd(),s.evaluatedTrades(),
                    s.wins(),s.losses(),s.costModel(),s.transactionCosts(),s.slippageBasisPoints(),s.dataset(),s.policy(),provenance);
            return new PaperSignalQualification(bound,captured.symbol(),captured.policyFingerprint(),captured.universeFingerprint(),captured.strategyFingerprint(),
                    captured.routeVersion(),captured.executionVersion(),captured.familySize(),captured.historyMonths(),captured.outOfSampleStart(),captured.foldBoundaries(),
                    captured.outOfSample(),captured.folds(),captured.adjustedWilsonLower(),captured.markedDrawdown(),true,true,captured.reportReasons());
        } catch(Exception invalid) { throw rejected(); }
    }
    private static void metrics(JsonNode node,PaperSignalQualification.Metrics m) {
        if(number(node,"trades").longValueExact()!=m.trades() || number(node,"wins").longValueExact()!=m.wins()
                || number(node,"losses").longValueExact()!=m.losses() || number(node,"breakeven").longValueExact()!=m.breakeven()
                || number(node,"win_rate").compareTo(m.winRate())!=0 || number(node,"expectancy").compareTo(m.expectancy())!=0
                || number(node,"net").compareTo(m.net())!=0 || number(node,"costs").compareTo(m.costs())!=0
                || number(node,"drawdown").compareTo(m.drawdown())!=0)throw rejected();
    }
    private static BigDecimal number(JsonNode parent,String key) {
        var value=parent.get(key);if(value==null || (!value.isNumber()&&!value.isTextual()))throw rejected();
        var number=new BigDecimal(value.asText());if(number.precision()>64 || Math.abs((long)number.scale())>64)throw rejected();return number;
    }
    private static String text(JsonNode parent,String key) { var value=parent.get(key);if(value==null || !value.isTextual())throw rejected();return value.textValue(); }
    private static List<String> strings(JsonNode node) { if(!node.isArray())throw rejected();var result=new ArrayList<String>();for(var value:node){if(!value.isTextual())throw rejected();result.add(value.textValue());}return List.copyOf(result); }
    private static void localOnly(JsonNode node) {
        if(node.isObject())node.fields().forEachRemaining(e->{
            if(Set.of("$ref","$dynamicRef","$recursiveRef").contains(e.getKey())
                    && (!e.getValue().isTextual() || !e.getValue().asText().startsWith("#")))throw rejected();
            if(e.getKey().equals("$id")&&!e.getValue().asText().equals("https://kite-hybrid.local/schemas/v1/Phase14PairReport.v1.schema.json"))throw rejected();
            if(e.getKey().equals("$schema")&&!e.getValue().asText().equals("https://json-schema.org/draft/2020-12/schema"))throw rejected();
            localOnly(e.getValue());});
        else if(node.isArray())node.forEach(PaperSignalReportValidator::localOnly);
    }
    private static IllegalArgumentException rejected() { return new IllegalArgumentException("PAPER_SYNTHETIC_REPORT_REJECTED"); }
}
