package com.kitehybrid.platform.broker.infrastructure.kite;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.kitehybrid.platform.broker.application.auth.KiteAccessToken;
import com.kitehybrid.platform.historical.domain.HistoricalDataException;
import com.kitehybrid.platform.historical.domain.TradingCalendar;
import com.kitehybrid.platform.instrument.application.InstrumentRegistry;
import com.kitehybrid.platform.instrument.infrastructure.InMemoryInstrumentRegistry;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class KiteInfyBacktestSampleTest {
    private static final LocalDate DATE = LocalDate.of(2026, 10, 5);
    private static final LocalTime OPEN = LocalTime.of(9, 15);
    private static final LocalTime CLOSE = LocalTime.of(15, 30);
    private static final Instant AS_OF = Instant.parse("2026-10-05T10:01:00Z");
    private static final Clock CLOCK = Clock.fixed(AS_OF, ZoneOffset.UTC);
    private static final DateTimeFormatter KITE_TIME = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ssXX");
    private final ObjectMapper json = new ObjectMapper();

    @Test void officialSampleDeniesBeforeConsultingReferenceDataOrSession() {
        var reference = mock(InstrumentRegistry.class);
        var failure = assertThrows(HistoricalDataException.class,
                () -> KiteInfyBacktestSample.prepareGenuine(null, reference, null, null, null));
        assertEquals(HistoricalDataException.Reason.DATA_USE_NOT_AUTHORIZED, failure.reason());
        verifyNoInteractions(reference);
    }

    @Test void existingAdapterBuildsOneBoundedFrameAndDropsInclusiveCloseOverlap() throws Exception {
        var fixture = new Fixture("INFY");
        var frame = json.readTree(fixture.prepare("valid"));
        var series = frame.path("series");
        assertEquals("InfyInMemoryBacktest.v1", frame.path("schema_version").asText());
        assertEquals("NSE", series.path("exchange").asText());
        assertEquals("INFY", series.path("symbol").asText());
        assertEquals("5minute", series.path("interval").asText());
        assertEquals("SYNTHETIC_FIXTURE", series.path("source").asText());
        assertTrue(series.path("synthetic").asBoolean());
        assertEquals(75, series.path("bars").size());
        assertEquals("100.123456789", series.path("bars").get(0).path("open").asText());
        assertEquals("2026-10-05T09:55:00Z", series.path("bars").get(74).path("start").asText());
        assertEquals("2026-10-05T10:00:00Z", series.path("to_exclusive").asText());
    }

    @ParameterizedTest
    @ValueSource(strings = {"missing", "duplicate", "unordered"})
    void incompleteOrInvalidCandleSequencesAreRejected(String mode) {
        var fixture = new Fixture("INFY");
        var failure = assertThrows(HistoricalDataException.class, () -> fixture.prepare(mode));
        assertEquals(HistoricalDataException.Reason.INVALID_RESPONSE, failure.reason());
        fixture.server.verify();
    }

    @Test void differentInstrumentAndIncompleteSessionFailBeforeTheMockRequest() {
        var wrongSymbol = new Fixture("TCS");
        assertEquals(HistoricalDataException.Reason.REFERENCE_UNAVAILABLE,
                assertThrows(HistoricalDataException.class, () -> KiteInfyBacktestSample.prepareFixture(
                        wrongSymbol.adapter, wrongSymbol.registry, calendar(DATE), DATE, CLOCK)).reason());
        var fixture = new Fixture("INFY");
        var tomorrow = DATE.plusDays(1);
        assertEquals(HistoricalDataException.Reason.INVALID_REQUEST,
                assertThrows(HistoricalDataException.class, () -> KiteInfyBacktestSample.prepareFixture(
                        fixture.adapter, fixture.registry, calendar(tomorrow), tomorrow, CLOCK)).reason());
        wrongSymbol.server.verify();
        fixture.server.verify();
    }

    @Test
    @EnabledIfSystemProperty(named = "infy.sample.python", matches = ".+")
    void mockedKiteFrameRunsAllSixStrategiesThroughAnOptInMemoryPipe() throws Exception {
        var frame = new Fixture("INFY").prepare("valid");
        var repository = Path.of(System.getProperty("contracts.dir")).toAbsolutePath().normalize().getParent();
        var builder = new ProcessBuilder(System.getProperty("infy.sample.python"), "-B", "-m",
                "strategy_engine.phase1460b.infy_sample")
                .directory(repository.toFile())
                .redirectErrorStream(true);
        var env = builder.environment();
        env.clear();
        for (var name : List.of("SystemRoot", "WINDIR", "SystemDrive", "TEMP", "TMP")) {
            var value = System.getenv(name);
            if (value != null) env.put(name, value);
        }
        env.put("PYTHONPATH", repository.resolve("apps/strategy-engine/src").toString());
        var tariff = (json.readTree(FIXTURE_COSTS).toString() + "\n").getBytes(StandardCharsets.UTF_8);
        var process = builder.start();
        var writer = new FutureTask<Void>(() -> {
            try (var input = process.getOutputStream()) {
                input.write(tariff);
                input.write(frame);
            } finally {
                Arrays.fill(frame, (byte) 0);
            }
            return null;
        });
        var reader = new FutureTask<>(() -> {
            try (var output = process.getInputStream()) {
                return output.readNBytes(4097);
            }
        });
        Thread.ofVirtual().start(writer);
        Thread.ofVirtual().start(reader);
        try {
            assertTrue(process.waitFor(20, TimeUnit.SECONDS), "Synthetic runner timed out");
            assertEquals(0, process.exitValue(), "Synthetic runner rejected the fixture");
            writer.get(2, TimeUnit.SECONDS);
            var output = reader.get(2, TimeUnit.SECONDS);
            assertTrue(output.length <= 4096, "Summary exceeded its bound");
            var report = json.readTree(output);
            assertEquals("InfyInMemoryBacktestSummary.v1", report.path("schema_version").asText());
            assertEquals("NSE:INFY", report.path("symbol").asText());
            assertTrue(report.path("synthetic").asBoolean());
            assertTrue(report.path("genuine_qualification").isBoolean());
            assertFalse(report.path("genuine_qualification").asBoolean());
            assertEquals(75, report.path("bars").asInt());
            var summaries = report.path("strategies");
            assertEquals(6, summaries.size());
            var results = new ArrayList<String>();
            for (int index = 0; index < 6; index++) {
                var summary = summaries.get(index);
                var strategy = "S0" + (index + 1);
                assertEquals(strategy, summary.path("strategy").asText());
                assertEquals(4, summary.size());
                assertTrue(summary.path("trades").isIntegralNumber());
                assertTrue(summary.path("wins").isIntegralNumber());
                assertTrue(summary.path("net_pnl_inr").isTextual());
                results.add(strategy + "=" + summary.path("trades").asInt());
            }
            assertTrue(summaries.get(5).path("trades").asInt() > 0);
            System.out.println("INFY_FIXTURE_PIPE_PASS bars=75 simulated_trades " + String.join(",", results));
        } finally {
            if (process.isAlive()) {
                process.destroyForcibly();
                process.waitFor(5, TimeUnit.SECONDS);
            }
        }
    }

    private static TradingCalendar calendar(LocalDate date) {
        return new TradingCalendar("fixture-v1", "SYNTHETIC_FIXTURE",
                Map.of(date, new TradingCalendar.Day(TradingCalendar.Status.EXPECTED_SESSION,
                        List.of(new TradingCalendar.Session(OPEN, CLOSE)))));
    }

    private static final class Fixture {
        private final InstrumentRegistry registry = new InMemoryInstrumentRegistry();
        private final MockRestServiceServer server;
        private final KiteHistoricalAdapter adapter;

        Fixture(String symbol) {
            var instrument = new KiteInstrumentCsvMapper().map("""
                    instrument_token,tradingsymbol,exchange,segment,instrument_type,expiry,strike,tick_size,lot_size
                    123,%s,NSE,NSE,EQ,,0,0.05,1
                    """.formatted(symbol)).getFirst();
            registry.replace(List.of(instrument), AS_OF);
            var session = new KiteSession(new KiteProperties("syntheticHistoricalKey", "", "", true), CLOCK);
            session.install(new KiteAccessToken("syntheticHistoricalToken", AS_OF, AS_OF.plusSeconds(3600)));
            session.profileValidated();
            var builder = RestClient.builder().baseUrl("http://127.0.0.1");
            server = MockRestServiceServer.bindTo(builder).build();
            adapter = new KiteHistoricalAdapter(new KiteRestTransport(builder.build(), session),
                    registry, CLOCK, true, () -> { });
        }

        byte[] prepare(String mode) {
            server.expect(requestTo(org.hamcrest.Matchers.containsString("/instruments/historical/123/5minute?")))
                    .andExpect(method(HttpMethod.GET))
                    .andExpect(request -> assertEquals("from=2026-10-05 09:15:00&to=2026-10-05 15:30:00&continuous=0&oi=0",
                            request.getURI().getQuery()))
                    .andRespond(withSuccess(mockBody(mode), MediaType.APPLICATION_JSON));
            var result = KiteInfyBacktestSample.prepareFixture(adapter, registry, calendar(DATE), DATE, CLOCK);
            server.verify();
            return result;
        }

        private static String mockBody(String mode) {
            var data = JsonNodeFactory.instance.objectNode();
            data.put("status", "success");
            var candles = data.putObject("data").putArray("candles");
            var indices = new ArrayList<Integer>();
            for (int i = 0; i <= 75; i++) indices.add(i);
            switch (mode) {
                case "missing" -> indices.remove(20);
                case "duplicate" -> indices.set(20, 19);
                case "unordered" -> Collections.swap(indices, 19, 20);
                default -> { }
            }
            for (int index : indices) {
                var price = BigDecimal.valueOf(100 + (index < 3 ? 0 : Math.min(index, 7)));
                var row = candles.addArray();
                row.add(DATE.atTime(OPEN.plusMinutes(index * 5L)).atZone(TradingCalendar.NSE_ZONE).format(KITE_TIME));
                row.add(index == 0 ? new BigDecimal("100.123456789") : price);
                row.add(price.add(BigDecimal.ONE));
                row.add(price.subtract(BigDecimal.ONE));
                row.add(price);
                row.add(100_000);
            }
            return data.toString();
        }
    }

    private static final String FIXTURE_COSTS = """
            {"version":"synthetic-v1","source_version":"SYNTHETIC_NOT_BROKER_TARIFF",
             "effective_from":"2025-01-01","effective_to":"2027-01-01","basis":"HISTORICAL","as_of":null,
             "scope":"NSE_CASH_SHARES_RESIDENT_RETAIL_FULL_CASH","rounding":"EXACT_ACCRUAL_NOT_CONTRACT_NOTE",
             "stt_basis":"FLAT_ROUND_TRIP_AVERAGE","brokerage_rate":"0.0003","brokerage_cap":"20","stt_rate":"0.00025",
             "exchange_rate":"0.00003","ipft_rate":"0.000001","sebi_rate":"0.000001","gst_rate":"0.18","stamp_rate":"0.00003"}
            """;
}
