package com.kitehybrid.platform.paper.infrastructure;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.StreamReadConstraints;
import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.databind.*;
import com.kitehybrid.platform.order.domain.Signal;
import com.kitehybrid.platform.paper.application.*;
import com.kitehybrid.platform.paper.domain.PaperAccount;
import com.kitehybrid.platform.shared.domain.Identifiers.*;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.*;
import java.util.*;

/** Closed structural/lexical validator for the additive local contract. No generic remote schema resolver. */
public final class PaperSignalContractAdapter {
    private static final int MAX_BYTES=65536;
    private static final String UUID_PATTERN="[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}";
    private static final String UTC="\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}(?:\\.\\d{1,6})?Z";
    private static final String DECIMAL="(0|[1-9][0-9]{0,11})(\\.[0-9]{1,8})?";
    private final ObjectMapper json;
    private final Clock clock;
    public PaperSignalContractAdapter(Path contractsDirectory,Clock clock) {
        this.clock=Objects.requireNonNull(clock);
        var factory=JsonFactory.builder().streamReadConstraints(StreamReadConstraints.builder().maxNestingDepth(32)
                .maxStringLength(MAX_BYTES).maxNumberLength(64).build()).build();
        json=new ObjectMapper(factory).enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
                .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
        try {
            Path local=Objects.requireNonNull(contractsDirectory).resolve("schemas/v1");
            for(String name:List.of("PaperSignalRequest.v1.schema.json","SignalEvent.v1.schema.json","envelope.schema.json")) {
                Path file=local.resolve(name);
                if(Files.isSymbolicLink(file)||!Files.isRegularFile(file)||Files.size(file)>MAX_BYTES)throw invalid();
                var schema=json.readTree(Files.readString(file));
                if(!schema.path("$id").asText().equals("https://kite-hybrid.local/contracts/v1/"+name))throw invalid();
                localReferences(schema);
            }
        } catch(Exception unavailable){throw invalid();}
    }
    /** Schema rules are checked before constructing domain records; qualification is independently supplied. */
    public PaperSignalRequest parse(String input,PaperSignalQualification qualification) {
        try {
            Objects.requireNonNull(qualification);
            if(input==null||input.getBytes(StandardCharsets.UTF_8).length>MAX_BYTES)throw invalid();
            var root=json.readTree(input);
            keys(root,Set.of("schema_version","event_type","scope","account_id","scenario","signal_event","strategy_version",
                    "strategy_fingerprint","expires_at","cash_bound","indicator_warmup_complete","research","qualification_fingerprint"),Set.of());
            if(integer(root,"schema_version")!=1||!text(root,"event_type").equals("PaperSignalRequest")
                    ||!text(root,"scope").equals("SYNTHETIC_ONLY")||!text(root,"strategy_version").equals("1"))throw invalid();
            UUID account=uuid(root,"account_id");
            String scenario=text(root,"scenario");if(!scenario.matches("[A-Za-z0-9][A-Za-z0-9_.:-]{0,127}"))throw invalid();
            if(!hash(root,"qualification_fingerprint").equals(qualification.fingerprint())
                    ||!hash(root,"strategy_fingerprint").equals(qualification.strategyFingerprint()))throw invalid();
            var research=root.get("research");
            keys(research,Set.of("route_version","execution_version","universe_fingerprint","policy_fingerprint","hypothesis_family_size","history_window_months"),Set.of());
            if(!text(research,"route_version").equals(qualification.routeVersion())||!text(research,"execution_version").equals(qualification.executionVersion())
                    ||!text(research,"route_version").equals(PaperSignalQualification.ROUTE)
                    ||!text(research,"execution_version").equals(PaperSignalQualification.EXECUTION)
                    ||!hash(research,"universe_fingerprint").equals(PaperSignalQualification.UNIVERSE)
                    ||!hash(research,"policy_fingerprint").equals(PaperSignalQualification.POLICY)
                    ||!hash(research,"universe_fingerprint").equals(qualification.universeFingerprint())
                    ||!hash(research,"policy_fingerprint").equals(qualification.policyFingerprint())
                    ||integer(research,"hypothesis_family_size")!=13380||qualification.familySize()!=13380
                    ||integer(research,"history_window_months")!=qualification.historyMonths()
                    ||!Set.of(6,12).contains(qualification.historyMonths()))throw invalid();
            var event=root.get("signal_event");
            keys(event,Set.of("schema_version","event_id","event_type","event_timestamp","payload"),Set.of("correlation_id"));
            if(integer(event,"schema_version")!=1||!text(event,"event_type").equals("SignalEvent"))throw invalid();
            var payload=event.get("payload");
            keys(payload,Set.of("signal_id","strategy_id","instrument_id","side","quantity","reference_price"),Set.of());
            String strategy=text(payload,"strategy_id");if(!strategy.matches("[a-zA-Z0-9][a-zA-Z0-9_.-]{0,63}"))throw invalid();
            String side=text(payload,"side");if(!Set.of("BUY","SELL").contains(side))throw invalid();
            long quantity=integer(payload,"quantity");if(quantity<1||quantity>Integer.MAX_VALUE)throw invalid();
            Instant at=timestamp(event,"event_timestamp"),expires=timestamp(root,"expires_at"),now=clock.instant();
            if(at.isAfter(now)||!expires.isAfter(at)||!now.isBefore(expires))throw invalid();
            var signal=new Signal(new SignalId(uuid(payload,"signal_id")),new StrategyId(strategy),new InstrumentId(uuid(payload,"instrument_id")),
                    Signal.Side.valueOf(side),(int)quantity,decimal(payload,"reference_price",true),at,text(root,"strategy_version"),Signal.Reason.THRESHOLD_CROSSED);
            var warmup=root.get("indicator_warmup_complete");if(!warmup.isBoolean())throw invalid();
            return new PaperSignalRequest(PaperSignalRequest.VERSION,new PaperAccount.Id(account),new PaperJournalCommand.SyntheticContext(scenario),
                    uuid(event,"event_id"),1,"SignalEvent",event.has("correlation_id")?Optional.of(uuid(event,"correlation_id")):Optional.empty(),
                    signal,expires,decimal(root,"cash_bound",false),warmup.booleanValue(),qualification);
        } catch(Exception rejected){throw invalid();}
    }
    private static void keys(JsonNode node,Set<String> required,Set<String> optional) {
        if(node==null||!node.isObject())throw invalid();var fields=new HashSet<String>();node.fieldNames().forEachRemaining(fields::add);
        if(!fields.containsAll(required)||fields.stream().anyMatch(k->!required.contains(k)&&!optional.contains(k)))throw invalid();
    }
    private static String text(JsonNode parent,String key){var node=parent.get(key);if(node==null||!node.isTextual())throw invalid();return node.textValue();}
    private static long integer(JsonNode parent,String key){var node=parent.get(key);if(node==null||!node.isIntegralNumber()||!node.canConvertToLong())throw invalid();return node.longValue();}
    private static UUID uuid(JsonNode parent,String key){String value=text(parent,key);if(!value.matches(UUID_PATTERN))throw invalid();return UUID.fromString(value);}
    private static String hash(JsonNode parent,String key){String value=text(parent,key);if(!value.matches("[a-f0-9]{64}"))throw invalid();return value;}
    private static Instant timestamp(JsonNode parent,String key){String value=text(parent,key);if(!value.matches(UTC))throw invalid();return Instant.parse(value);}
    private static BigDecimal decimal(JsonNode parent,String key,boolean positive){String value=text(parent,key);if(!value.matches(DECIMAL))throw invalid();var result=new BigDecimal(value);if(positive&&result.signum()==0)throw invalid();return result;}
    private static void localReferences(JsonNode node){
        if(node.isObject())node.fields().forEachRemaining(e->{if(e.getKey().equals("$ref")){
            String ref=e.getValue().asText();if(!ref.startsWith("#")&&!Set.of("SignalEvent.v1.schema.json","envelope.schema.json","envelope.schema.json#/$defs/uuid").contains(ref))throw invalid();
        }else localReferences(e.getValue());});
        else if(node.isArray())node.forEach(PaperSignalContractAdapter::localReferences);
    }
    private static IllegalArgumentException invalid(){return new IllegalArgumentException("PAPER_SIGNAL_CONTRACT_REJECTED");}
}
