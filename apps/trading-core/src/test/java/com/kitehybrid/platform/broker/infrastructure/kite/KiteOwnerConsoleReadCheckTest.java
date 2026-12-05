package com.kitehybrid.platform.broker.infrastructure.kite;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kitehybrid.platform.broker.application.auth.KiteAccessToken;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.client.ResponseActions;
import org.springframework.web.client.RestClient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

/** In-process mock HTTP only. This suite never contacts the provider or a database. */
class KiteOwnerConsoleReadCheckTest {
    private static final Instant NOW = Instant.parse("2026-12-05T10:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
    private static final String KEY = "syntheticOwnerKey";
    private static final String ACCOUNT = "OWNER123";
    private static final String SECRET = "syntheticOwnerAccessToken";
    private static final String DB_PASSWORD = "syntheticDbPassword";
    private static final String ENCRYPTION_KEY = Base64.getEncoder().encodeToString(new byte[32]);
    private static final String CSV_HEADER = "instrument_token,tradingsymbol,exchange,segment,"
            + "instrument_type,expiry,strike,tick_size,lot_size\n";
    private static final String NSE_CSV = CSV_HEADER + "123,INFY,NSE,NSE,EQ,,0,0.05,1\n";
    private static final ObjectMapper JSON = new ObjectMapper();

    @TempDir Path temp;
    private Path receipt;
    private Map<String, String> environment;
    private final List<String> steps = new ArrayList<>();
    private final List<char[]> inputs = new ArrayList<>();
    private Optional<KiteAccessToken> token;
    private KiteSession session;
    private RestClient client;
    private MockRestServiceServer server;

    @BeforeEach void prepare() throws IOException {
        receipt = Files.createDirectory(temp.resolve("kite-owner-console")).resolve("read-result.json");
        environment = new HashMap<>(Map.of(
                "KITE_OWNER_CONSOLE_RESULT_PATH", receipt.toString(),
                "KITE_OWNER_CONSOLE_APPROVAL", KiteOwnerConsoleReadCheck.APPROVAL,
                "KITE_DIAGNOSTIC_SYSTEM_IDENTIFIER", "7722222222222222222",
                "KITE_DIAGNOSTIC_DATABASE_PASSWORD", DB_PASSWORD,
                "KITE_TOKEN_ENCRYPTION_KEY", ENCRYPTION_KEY));
        token = Optional.of(new KiteAccessToken(SECRET, NOW.minusSeconds(60), NOW.plusSeconds(3600)));
        var builder = RestClient.builder().baseUrl("https://example.invalid");
        server = MockRestServiceServer.bindTo(builder).build();
        client = builder.build();
    }

    @Test void confirmsOneProfileAndOneNseCashGetUsingOnlyThePersistedToken() throws Exception {
        expectProfile(ACCOUNT, "NSE");
        expect("/instruments/NSE").andRespond(withSuccess(NSE_CSV, MediaType.valueOf("text/csv")));

        Run result = run(input(KEY, ACCOUNT));

        assertThat(result.code()).isZero();
        assertThat(result.json().path("schema").asText()).isEqualTo("KITE_OWNER_CONSOLE_READ_RESULT_V1");
        assertThat(result.json().path("stage").asText()).isEqualTo("VERIFIED");
        assertThat(result.json().path("outcome").asText()).isEqualTo("VERIFIED");
        assertThat(result.json().path("profileAttempts").asInt()).isEqualTo(1);
        assertThat(result.json().path("nseInstrumentAttempts").asInt()).isEqualTo(1);
        for (String name : List.of("accountVerified", "nseAccessVerified", "nseCashInstrumentVerified")) {
            assertThat(result.json().path(name).asBoolean()).isTrue();
        }
        assertThat(result.json().path("tradingAuthority").asBoolean()).isFalse();
        assertThat(JSON.readTree(Files.readString(receipt))).isEqualTo(result.json());
        assertThat(result.output()).doesNotContain(KEY, ACCOUNT, SECRET, DB_PASSWORD,
                ENCRYPTION_KEY, "private@example.invalid", "INFY");
        assertThat(steps).containsExactly("disable-logging", "masked", "masked", "load-token", "open-read-transport");
        assertThat(inputs).hasSize(2).allSatisfy(buffer -> assertThat(buffer).containsOnly('\0'));
        assertThat(session.tokenAvailable()).isFalse();
        server.verify();
    }

    @Test void stopsBeforeNseWhenTheProfileAccountDiffers() throws Exception {
        expectProfile("DIFFERENT123", "NSE");
        Run result = run(input(KEY, ACCOUNT));
        assertFailure(result, "ACCOUNT_CHECK", 1, 0);
        assertThat(result.output()).doesNotContain("DIFFERENT123");
        assertThat(session.tokenAvailable()).isFalse();
        server.verify();
    }

    @Test void stopsBeforeNseWhenTheAccountLacksNseAccess() throws Exception {
        expectProfile(ACCOUNT, "BSE");
        assertFailure(run(input(KEY, ACCOUNT)), "NSE_ACCESS_CHECK", 1, 0);
        assertThat(session.tokenAvailable()).isFalse();
        server.verify();
    }

    @Test void unauthorizedProfileDoesNotRetryOrAttemptAnInstrumentGet() throws Exception {
        expect("/user/profile").andRespond(withStatus(HttpStatus.UNAUTHORIZED).body("upstreamSensitiveBody"));
        Run result = run(input(KEY, ACCOUNT));
        assertFailure(result, "PROFILE_GET", 1, 0);
        assertThat(result.output()).doesNotContain("upstreamSensitiveBody");
        assertThat(session.tokenAvailable()).isFalse();
        server.verify();
    }

    @Test void anInvalidNseBodyIsNotRetriedOrReported() throws Exception {
        expectProfile(ACCOUNT, "NSE");
        expect("/instruments/NSE").andRespond(withSuccess(CSV_HEADER + "231,OTHER,NSE,NSE,EQ,,0,0.05,1\n",
                MediaType.valueOf("text/csv")));
        Run result = run(input(KEY, ACCOUNT));
        assertFailure(result, "NSE_INSTRUMENT_GET", 1, 1);
        assertThat(result.output()).doesNotContain("OTHER");
        assertThat(session.tokenAvailable()).isFalse();
        server.verify();
    }

    @Test void missingTokenDoesNotOpenTransport() throws Exception {
        token = Optional.empty();
        assertFailure(run(input(KEY, ACCOUNT)), "TOKEN_UNAVAILABLE", 0, 0);
        assertThat(steps).doesNotContain("open-read-transport");
        server.verify();
    }

    @Test void expiredTokenDoesNotOpenTransport() throws Exception {
        token = Optional.of(new KiteAccessToken(SECRET, NOW.minusSeconds(60), NOW));
        assertFailure(run(input(KEY, ACCOUNT)), "TOKEN_UNAVAILABLE", 0, 0);
        assertThat(steps).doesNotContain("open-read-transport");
        server.verify();
    }

    @Test void rejectsLiveTradingAndExternalAccessTokenBeforePrompting() throws Exception {
        environment.put("TRADING_ENABLE_LIVE_TRADING", "true");
        assertFailure(run(input()), "CONFIGURATION", 0, 0);
        environment.remove("TRADING_ENABLE_LIVE_TRADING");
        environment.put("KITE_ACCESS_TOKEN", "anotherSyntheticToken");
        environment.put("KITE_OWNER_CONSOLE_RESULT_PATH", receipt.resolveSibling("another-result.json").toString());
        assertFailure(run(input()), "CONFIGURATION", 0, 0);
        assertThat(steps).isEmpty();
        server.verify();
    }

    @Test void rejectsAuthenticationApprovalInTheSeparateReadCheck() throws Exception {
        environment.put("KITE_OWNER_CONSOLE_APPROVAL", KiteOwnerConsoleAuthentication.APPROVAL);
        assertFailure(run(input()), "CONFIGURATION", 0, 0);
        assertThat(steps).isEmpty();
        server.verify();
    }

    private void expectProfile(String user, String exchange) {
        expect("/user/profile").andRespond(withSuccess("""
                {"status":"success","data":{"user_id":"%s","broker":"ZERODHA",
                "exchanges":["%s"],"email":"private@example.invalid"}}
                """.formatted(user, exchange), MediaType.APPLICATION_JSON));
    }

    private ResponseActions expect(String path) {
        return server.expect(once(), requestTo("https://example.invalid" + path)).andExpect(method(HttpMethod.GET))
                .andExpect(header("X-Kite-Version", "3")).andExpect(header("Authorization", "token " + KEY + ":" + SECRET));
    }

    private KiteOwnerConsoleAuthentication.MaskedInput input(String... values) {
        var remaining = List.of(values).iterator();
        return prompt -> {
            steps.add("masked");
            char[] next = remaining.next().toCharArray();
            inputs.add(next);
            return next;
        };
    }

    private Run run(KiteOwnerConsoleAuthentication.MaskedInput console) throws IOException {
        var services = new KiteOwnerConsoleReadCheck.Services(CLOCK, () -> steps.add("disable-logging"),
                (key, encryption, identifier, password) -> {
                    steps.add("load-token");
                    assertThat(key).isEqualTo(KEY);
                    assertThat(encryption).isEqualTo(ENCRYPTION_KEY);
                    assertThat(identifier).isEqualTo("7722222222222222222");
                    assertThat(password).isEqualTo(DB_PASSWORD);
                    return token;
                }, currentSession -> {
                    steps.add("open-read-transport");
                    session = currentSession;
                    return new KiteRestTransport(client, currentSession);
                });
        var bytes = new ByteArrayOutputStream();
        try (var output = new PrintStream(bytes, true, StandardCharsets.UTF_8)) {
            int code = KiteOwnerConsoleReadCheck.run(new String[0], environment, console, services, output);
            String text = bytes.toString(StandardCharsets.UTF_8);
            return new Run(code, text, JSON.readTree(text));
        }
    }

    private static void assertFailure(Run result, String stage, int profileAttempts, int nseInstrumentAttempts) {
        assertThat(result.code()).isEqualTo(2);
        assertThat(result.json().path("stage").asText()).isEqualTo(stage);
        assertThat(result.json().path("outcome").asText()).isEqualTo("FAILED");
        assertThat(result.json().path("profileAttempts").asInt()).isEqualTo(profileAttempts);
        assertThat(result.json().path("nseInstrumentAttempts").asInt()).isEqualTo(nseInstrumentAttempts);
        assertThat(result.json().path("tradingAuthority").asBoolean()).isFalse();
    }

    private record Run(int code, String output, JsonNode json) { }
}
