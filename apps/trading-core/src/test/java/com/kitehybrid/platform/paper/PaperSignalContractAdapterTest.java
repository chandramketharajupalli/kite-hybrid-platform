package com.kitehybrid.platform.paper;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.kitehybrid.platform.paper.application.*;
import com.kitehybrid.platform.paper.infrastructure.PaperSignalContractAdapter;
import com.kitehybrid.platform.shared.domain.Identifiers.InstrumentId;
import com.networknt.schema.*;
import java.math.BigDecimal;
import java.nio.file.*;
import java.time.*;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PaperSignalContractAdapterTest {
    static final ObjectMapper JSON=new ObjectMapper();
    static final Instant NOW=Instant.parse("2026-11-28T05:00:00Z");
    static final Path CONTRACTS=Path.of(System.getProperty("contracts.dir"));
    static PaperSignalQualification qualification(){
        var q=mock(PaperSignalQualification.class);
        when(q.fingerprint()).thenReturn("a".repeat(64));when(q.strategyFingerprint()).thenReturn(PaperSignalQualification.STRATEGIES.get("S06"));
        when(q.routeVersion()).thenReturn(PaperSignalQualification.ROUTE);when(q.executionVersion()).thenReturn(PaperSignalQualification.EXECUTION);
        when(q.policyFingerprint()).thenReturn(PaperSignalQualification.POLICY);when(q.universeFingerprint()).thenReturn(PaperSignalQualification.UNIVERSE);
        when(q.familySize()).thenReturn(13380);when(q.historyMonths()).thenReturn(6);return q;
    }
    static ObjectNode fixture(){
        return fixture(qualification());
    }
    private static ObjectNode fixture(PaperSignalQualification q){
        var root=JSON.createObjectNode();root.put("schema_version",1);root.put("event_type","PaperSignalRequest");root.put("scope","SYNTHETIC_ONLY");
        root.put("account_id",PaperMonitoringHttpSecurityTest.ACCOUNT.toString());root.put("scenario","fixture-contract");root.put("strategy_version","1");
        root.put("strategy_fingerprint",q.strategyFingerprint());root.put("expires_at",NOW.plusSeconds(60).toString());root.put("cash_bound","1234.5000");
        root.put("indicator_warmup_complete",true);root.put("qualification_fingerprint",q.fingerprint());
        var research=root.putObject("research");research.put("route_version",q.routeVersion());research.put("execution_version",q.executionVersion());research.put("universe_fingerprint",q.universeFingerprint());
        research.put("policy_fingerprint",q.policyFingerprint());research.put("hypothesis_family_size",13380);research.put("history_window_months",q.historyMonths());
        var event=root.putObject("signal_event");event.put("schema_version",1);event.put("event_id",UUID.randomUUID().toString());event.put("event_type","SignalEvent");event.put("event_timestamp",NOW.toString());
        var payload=event.putObject("payload");payload.put("signal_id",UUID.randomUUID().toString());payload.put("strategy_id","S06");payload.put("instrument_id",UUID.randomUUID().toString());
        payload.put("side","BUY");payload.put("quantity",10);payload.put("reference_price","123.4500");return root;
    }
    static PaperSignalContractAdapter adapter(){return new PaperSignalContractAdapter(CONTRACTS,Clock.fixed(NOW,ZoneOffset.UTC));}
    static JsonSchema schema(){
        var factory=JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012,builder->builder.schemaMappers(mappers->mappers.mapPrefix(
                "https://kite-hybrid.local/contracts/v1/",CONTRACTS.resolve("schemas/v1").toUri().toString())));
        return factory.getSchema(SchemaLocation.of("https://kite-hybrid.local/contracts/v1/PaperSignalRequest.v1.schema.json"),SchemaValidatorsConfig.builder().formatAssertionsEnabled(true).build());
    }
    @Test void validWrapperValidatesLocalSchemaAndMapsExistingDomainSignalWithoutPrecisionLoss(){
        var raw=fixture();assertTrue(schema().validate(raw).isEmpty());var parsed=adapter().parse(raw.toString(),qualification());
        assertEquals(PaperSignalRequest.VERSION,parsed.version());assertEquals("1",parsed.signal().strategyVersion());
        assertEquals(new BigDecimal("123.4500"),parsed.signal().referencePrice());assertEquals(10,parsed.signal().quantity());assertTrue(parsed.correlationId().isEmpty());
    }
    @Test void actualPythonProducerBytesParseWithIndependentlyBoundJavaSyntheticQualification() throws Exception {
        var at=Instant.parse("2026-10-05T04:05:00Z");
        var instrument=new InstrumentId(UUID.fromString("8f82b0c5-33dc-3480-82bf-f4eef2c34476"));
        var q=PaperSignalFixtures.qualification("SBIN","S06",instrument,at);
        assertEquals("8b35b7d9eb40433be5cc9285eac0131f220b36eafaa6f42440630c25a3d54321",q.fingerprint());
        assertTrue(q.methodologyMatches());assertTrue(q.fixtureChecksPassed());assertFalse(q.genuineQualification());
        String raw=Files.readString(CONTRACTS.resolve("fixtures/v1/paper-signal.python.synthetic.json"));
        assertTrue(schema().validate(JSON.readTree(raw)).isEmpty());
        var request=new PaperSignalContractAdapter(CONTRACTS,Clock.fixed(at,ZoneOffset.UTC)).parse(raw,q);
        assertEquals(UUID.fromString("11111111-1111-4111-8111-111111111111"),request.eventId());
        assertEquals(UUID.fromString("33333333-3333-4333-8333-333333333333"),request.signal().id().value());
        assertEquals("f1460f00-0000-4000-8000-000000000001",request.accountId().value().toString());
        assertEquals("python-fixture-only",request.context().scenario());assertEquals(instrument,request.signal().instrumentId());
        assertEquals("S06",request.signal().strategyId().value());assertEquals(at,request.signal().timestamp());
        assertEquals(at.plusSeconds(5),request.expiresAt());assertEquals(0,new BigDecimal("104").compareTo(request.cashBound()));
    }
    @Test void samePairCannotBorrowTheOtherWindowsQualification() {
        var instrument = PaperSignalUniverse.syntheticInstrument("SBIN");
        var sixMonths = PaperSignalFixtures.qualification("SBIN", "S06", instrument, NOW, 6);
        var twelveMonths = PaperSignalFixtures.qualification("SBIN", "S06", instrument, NOW, 12);
        assertNotEquals(sixMonths.fingerprint(), twelveMonths.fingerprint());

        var adapter = adapter();
        var schema = schema();
        for (var qualification : List.of(sixMonths, twelveMonths)) {
            var otherWindow = qualification == sixMonths ? twelveMonths : sixMonths;
            var envelope = fixture(qualification);
            ((ObjectNode) envelope.path("signal_event").path("payload"))
                    .put("instrument_id", instrument.value().toString());

            assertTrue(schema.validate(envelope).isEmpty());
            var request = adapter.parse(envelope.toString(), qualification);
            assertEquals(instrument, request.signal().instrumentId());
            assertSame(qualification, request.qualification());
            assertFalse(request.qualification().genuineQualification());

            assertEquals("PAPER_SIGNAL_CONTRACT_REJECTED", assertThrows(IllegalArgumentException.class,
                    () -> adapter.parse(envelope.toString(), otherWindow)).getMessage());

            envelope.put("qualification_fingerprint", otherWindow.fingerprint());
            assertTrue(schema.validate(envelope).isEmpty(), "the adapter must enforce the window binding");
            assertEquals("PAPER_SIGNAL_CONTRACT_REJECTED", assertThrows(IllegalArgumentException.class,
                    () -> adapter.parse(envelope.toString(), otherWindow)).getMessage());
        }
    }

    @Test void unknownFieldsAtEveryObjectLevelRejectBeforeDomainBinding(){
        for(String path:List.of("","signal_event","payload","research")){
            var raw=fixture();ObjectNode target=switch(path){case "signal_event"->(ObjectNode)raw.get("signal_event");case "payload"->(ObjectNode)raw.path("signal_event").get("payload");case "research"->(ObjectNode)raw.get("research");default->raw;};
            target.put("unexpected",true);assertFalse(schema().validate(raw).isEmpty());assertThrows(IllegalArgumentException.class,()->adapter().parse(raw.toString(),qualification()));
        }
    }
    @Test void lexicalIntegerAndDecimalStringRulesAreStricterThanNumericCoercion(){
        var fractional=fixture();((ObjectNode)fractional.path("signal_event").get("payload")).put("quantity",10.0);
        assertThrows(IllegalArgumentException.class,()->adapter().parse(fractional.toString(),qualification()));
        for(String price:List.of("1e2","01.00","-1","0","NaN","1.123456789")){
            var raw=fixture();((ObjectNode)raw.path("signal_event").get("payload")).put("reference_price",price);
            assertThrows(IllegalArgumentException.class,()->adapter().parse(raw.toString(),qualification()));
        }
        var numeric=fixture();numeric.put("cash_bound",1234.5);assertThrows(IllegalArgumentException.class,()->adapter().parse(numeric.toString(),qualification()));
    }
    @Test void canonicalUuidUtcExpiryAndVersionsReject(){
        for(String value:List.of("2026-11-28T05:00:00+00:00","2026-11-28T05:00:00.1234567Z","2026-02-30T05:00:00Z",NOW.toString())){
            var raw=fixture();raw.put("expires_at",value);assertThrows(IllegalArgumentException.class,()->adapter().parse(raw.toString(),qualification()));
        }
        var future=fixture();((ObjectNode)future.get("signal_event")).put("event_timestamp",NOW.plusSeconds(1).toString());assertThrows(IllegalArgumentException.class,()->adapter().parse(future.toString(),qualification()));
        var id=fixture();id.put("account_id","00000000-0000-0000-0000-00000000000A");assertThrows(IllegalArgumentException.class,()->adapter().parse(id.toString(),qualification()));
        var version=fixture();version.put("schema_version",2);assertThrows(IllegalArgumentException.class,()->adapter().parse(version.toString(),qualification()));
        var genuine=fixture();genuine.put("scope","GENUINE");assertThrows(IllegalArgumentException.class,()->adapter().parse(genuine.toString(),qualification()));
    }
    @Test void qualificationResearchBindingsCannotBeReplacedOrInvented(){
        var raw=fixture();raw.put("qualification_fingerprint","b".repeat(64));assertThrows(IllegalArgumentException.class,()->adapter().parse(raw.toString(),qualification()));
        var bad=fixture();((ObjectNode)bad.get("research")).put("hypothesis_family_size",6);assertFalse(schema().validate(bad).isEmpty());assertThrows(IllegalArgumentException.class,()->adapter().parse(bad.toString(),qualification()));
    }
    @Test void duplicateKeysTrailingDocumentsAndOversizedInputFailWithSanitizedError(){
        String valid=fixture().toString();for(String raw:List.of(valid+" {}",valid.replace("\"schema_version\":1","\"schema_version\":1,\"schema_version\":1")," ".repeat(65537))){
            assertEquals("PAPER_SIGNAL_CONTRACT_REJECTED",assertThrows(IllegalArgumentException.class,()->adapter().parse(raw,qualification())).getMessage());
        }
    }
    @Test void externalSchemaReferencesNeverResolve(@TempDir Path temporary) throws Exception {
        var directory=Files.createDirectories(temporary.resolve("schemas/v1"));for(String name:List.of("PaperSignalRequest.v1.schema.json","SignalEvent.v1.schema.json","envelope.schema.json"))Files.copy(CONTRACTS.resolve("schemas/v1").resolve(name),directory.resolve(name));
        var file=directory.resolve("PaperSignalRequest.v1.schema.json");Files.writeString(file,Files.readString(file).replace("SignalEvent.v1.schema.json","https://example.invalid/signal.json"));
        assertThrows(IllegalArgumentException.class,()->new PaperSignalContractAdapter(temporary,Clock.fixed(NOW,ZoneOffset.UTC)));
    }
}
