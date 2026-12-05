package com.kitehybrid.platform.broker.infrastructure.kite;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kitehybrid.platform.broker.application.auth.KiteAccessToken;
import com.kitehybrid.platform.broker.application.auth.KiteAccessTokenStore;
import com.kitehybrid.platform.broker.application.auth.KiteAuthenticationException;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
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

import static org.assertj.core.api.Assertions.assertThat;

class KiteOwnerConsoleAuthenticationTest {
    private static final Instant NOW = Instant.parse("2026-12-05T10:00:00.500123789Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
    private static final KiteAccessToken ISSUED = new KiteAccessToken("localTestAccessToken", NOW,
            NOW.plusSeconds(3600));
    private static final KiteAccessToken CANONICAL = new KiteAccessToken(ISSUED.value(),
            Instant.parse("2026-12-05T10:00:00.500123Z"), Instant.parse("2026-12-05T11:00:00.500123Z"));
    private static final ObjectMapper JSON = new ObjectMapper();

    @TempDir Path temp;
    private Path receipt;
    private Map<String, String> environment;
    private final List<String> steps = new ArrayList<>();
    private final List<char[]> copiedInputs = new ArrayList<>();
    private final TestExchange exchange = new TestExchange();
    private final TestStore store = new TestStore();
    private KiteOwnerConsoleAuthentication.Services services;

    @BeforeEach void prepare() throws IOException {
        receipt = Files.createDirectory(temp.resolve("kite-owner-console")).resolve("result.json");
        environment = new HashMap<>(Map.of(
                "KITE_OWNER_CONSOLE_RESULT_PATH", receipt.toString(),
                "KITE_OWNER_CONSOLE_APPROVAL", KiteOwnerConsoleAuthentication.APPROVAL,
                "KITE_REDIRECT_URL", "http://localhost:8080/api/broker/kite/auth/callback",
                "KITE_DIAGNOSTIC_SYSTEM_IDENTIFIER", "7722222222222222222",
                "KITE_DIAGNOSTIC_DATABASE_PASSWORD", "databaseTestPassword",
                "KITE_TOKEN_ENCRYPTION_KEY", Base64.getEncoder().encodeToString(new byte[32])));
        services = new KiteOwnerConsoleAuthentication.Services(CLOCK, () -> steps.add("disable-logging"),
                port -> steps.add("check-port-" + port), this::openSession);
    }

    @Test void persistsAndReadsBackOneIdentityVerifiedTokenAtDatabasePrecision() throws Exception {
        exchange.token = ISSUED;
        store.readback = CANONICAL;
        Run completed = run(standardInput());
        assertThat(completed.code()).isZero();
        assertThat(completed.output()).contains("KITE_OWNER_CONSOLE_READY");
        assertThat(completed.result().path("stage").asText()).isEqualTo("VERIFIED");
        assertThat(completed.result().path("exchangeAttempts").asInt()).isEqualTo(1);
        assertThat(completed.result().path("accountVerified").asBoolean()).isTrue();
        assertThat(completed.result().path("applicationVerified").asBoolean()).isTrue();
        assertThat(completed.result().path("encryptedPersisted").asBoolean()).isTrue();
        assertThat(completed.result().path("encryptedReadbackVerified").asBoolean()).isTrue();
        assertThat(completed.result().path("tradingAuthority").asBoolean()).isFalse();
        assertThat(JSON.readTree(Files.readString(receipt))).isEqualTo(completed.result());
        assertThat(steps).containsExactly("disable-logging", "masked", "masked", "masked", "guarded-database",
                "check-port-8080", "masked", "check-port-8080", "exchange", "persist", "readback");
        assertThat(exchange.calls).containsExactly(new ExchangeCall("requestTestToken", "LOCAL123"));
        assertThat(store.saved).singleElement().satisfies(token -> {
            assertThat(token.issuedAt()).isEqualTo(CANONICAL.issuedAt());
            assertThat(token.expiresAt()).isEqualTo(CANONICAL.expiresAt());
        });
        assertThat(store.reads).isEqualTo(1);
        assertThat(copiedInputs).allSatisfy(buffer -> assertThat(buffer).containsOnly('\0'));
        assertThat(completed.output()).doesNotContain("localTestKey", "localTestSecret", "LOCAL123",
                "requestTestToken", "localTestAccessToken", "databaseTestPassword");
    }

    @Test void rejectsMissingConsoleBeforeDatabaseOrProviderAccess() throws Exception {
        Run completed = run(null);
        assertFailure(completed, "CONFIGURATION", 0);
        assertThat(steps).isEmpty();
        assertNoProviderOrStoreCalls();
    }

    @Test void rejectsLiveTradingConfigurationBeforePrompting() throws Exception {
        environment.put("TRADING_ENABLE_LIVE_TRADING", "true");
        assertFailure(run(standardInput()), "CONFIGURATION", 0);
        assertThat(steps).isEmpty();
        assertNoProviderOrStoreCalls();
    }

    @Test void rejectsMissingApprovalBeforePrompting() throws Exception {
        environment.remove("KITE_OWNER_CONSOLE_APPROVAL");
        assertFailure(run(standardInput()), "CONFIGURATION", 0);
        assertThat(steps).isEmpty();
        assertNoProviderOrStoreCalls();
    }

    @Test void refusesToReplaceAnExistingReceiptBeforePrompting() throws Exception {
        Files.writeString(receipt, "previous-result");
        assertFailure(run(standardInput()), "CONFIGURATION", 0);
        assertThat(Files.readString(receipt)).isEqualTo("previous-result");
        assertThat(steps).isEmpty();
        assertNoProviderOrStoreCalls();
    }

    @Test void guardedDatabaseFailureNeverReachesBrowserHandoffOrProvider() throws Exception {
        services = new KiteOwnerConsoleAuthentication.Services(CLOCK, () -> { }, port -> { },
                (key, auth, id, password) -> { throw new SQLException("sensitiveFakeFailure"); });
        Run completed = run(standardInput());
        assertFailure(completed, "DATABASE_CHECK", 0);
        assertThat(completed.output()).doesNotContain("KITE_OWNER_CONSOLE_READY", "sensitiveFakeFailure");
        assertThat(copiedInputs).hasSize(3);
        assertNoProviderOrStoreCalls();
    }

    @Test void occupiedCallbackPortFailsBeforeBrowserHandoffOrProvider() throws Exception {
        services = new KiteOwnerConsoleAuthentication.Services(CLOCK, () -> { },
                port -> { throw new IOException("listener exists"); }, this::openSession);
        Run completed = run(standardInput());
        assertFailure(completed, "BROWSER_HANDOFF", 0);
        assertThat(completed.output()).doesNotContain("KITE_OWNER_CONSOLE_READY", "listener exists");
        assertThat(copiedInputs).hasSize(3);
        assertNoProviderOrStoreCalls();
    }

    @Test void anUnexpectedListenerAfterHandoffPreventsExchange() throws Exception {
        services = new KiteOwnerConsoleAuthentication.Services(CLOCK, () -> { }, port -> {
            if (steps.contains("first-port-check")) throw new IOException("listener appeared");
            steps.add("first-port-check");
        }, this::openSession);
        assertFailure(run(standardInput()), "TOKEN_INPUT", 0);
        assertThat(copiedInputs).hasSize(4);
        assertNoProviderOrStoreCalls();
    }

    @Test void rejectsFullCallbackUrlAndClearsTheMaskedInput() throws Exception {
        String callbackUrl = "http://localhost:8080/api/broker/kite/auth/callback?request_token=urlSecret";
        Run completed = run(input("localTestKey", "localTestSecret", "LOCAL123", callbackUrl));
        assertFailure(completed, "TOKEN_INPUT", 0);
        assertThat(completed.output()).doesNotContain(callbackUrl, "urlSecret");
        assertThat(copiedInputs).allSatisfy(buffer -> assertThat(buffer).containsOnly('\0'));
        assertNoProviderOrStoreCalls();
    }

    @Test void rejectedProviderIdentityDoesNotPersistAndIsNotRetried() throws Exception {
        exchange.failure = new KiteAuthenticationException(KiteAuthenticationException.Code.AUTHENTICATION_FAILED);
        Run completed = run(standardInput());
        assertFailure(completed, "TOKEN_EXCHANGE", 1);
        assertThat(completed.result().path("accountVerified").asBoolean()).isFalse();
        assertThat(completed.result().path("applicationVerified").asBoolean()).isFalse();
        assertThat(exchange.calls).containsExactly(new ExchangeCall("requestTestToken", "LOCAL123"));
        assertThat(store.saved).isEmpty();
        assertThat(store.reads).isZero();
    }

    @Test void mismatchedFreshReadbackDoesNotReportAuthentication() throws Exception {
        exchange.token = ISSUED;
        store.readback = new KiteAccessToken("independentOldToken", CANONICAL.issuedAt(), CANONICAL.expiresAt());
        Run completed = run(standardInput());
        assertFailure(completed, "TOKEN_READBACK", 1);
        assertThat(completed.result().path("encryptedPersisted").asBoolean()).isTrue();
        assertThat(completed.output()).doesNotContain("independentOldToken");
        assertThat(exchange.calls).containsExactly(new ExchangeCall("requestTestToken", "LOCAL123"));
        assertThat(store.saved).hasSize(1);
        assertThat(store.reads).isEqualTo(1);
    }

    private KiteOwnerConsoleAuthentication.Session openSession(KiteProperties key,
                                                                 KiteAuthenticationProperties auth,
                                                                 String systemIdentifier, String password) {
        steps.add("guarded-database");
        assertThat(key.authenticationConfigured()).isTrue();
        assertThat(auth.redirectUri().getPort()).isEqualTo(8080);
        assertThat(systemIdentifier).isEqualTo("7722222222222222222");
        assertThat(password).isEqualTo("databaseTestPassword");
        return new KiteOwnerConsoleAuthentication.Session(exchange, store);
    }

    private KiteOwnerConsoleAuthentication.MaskedInput standardInput() {
        return input("localTestKey", "localTestSecret", "LOCAL123", "requestTestToken");
    }

    private KiteOwnerConsoleAuthentication.MaskedInput input(String... values) {
        var remaining = List.of(values).iterator();
        return prompt -> {
            steps.add("masked");
            char[] next = remaining.next().toCharArray();
            copiedInputs.add(next);
            return next;
        };
    }

    private Run run(KiteOwnerConsoleAuthentication.MaskedInput console) throws IOException {
        var bytes = new ByteArrayOutputStream();
        try (var out = new PrintStream(bytes, true, StandardCharsets.UTF_8)) {
            int code = KiteOwnerConsoleAuthentication.run(new String[0], environment, console, services, out);
            String output = bytes.toString(StandardCharsets.UTF_8);
            return new Run(code, output, JSON.readTree(output.lines().toList().getLast()));
        }
    }

    private static void assertFailure(Run run, String stage, int attempts) {
        assertThat(run.code()).isEqualTo(2);
        assertThat(run.result().path("stage").asText()).isEqualTo(stage);
        assertThat(run.result().path("outcome").asText()).isEqualTo("FAILED");
        assertThat(run.result().path("exchangeAttempts").asInt()).isEqualTo(attempts);
        assertThat(run.result().path("encryptedReadbackVerified").asBoolean()).isFalse();
        assertThat(run.result().path("tradingAuthority").asBoolean()).isFalse();
    }

    private void assertNoProviderOrStoreCalls() {
        assertThat(exchange.calls).isEmpty();
        assertThat(store.saved).isEmpty();
        assertThat(store.reads).isZero();
    }

    private final class TestExchange implements KiteOwnerConsoleAuthentication.OwnerExchange {
        private final List<ExchangeCall> calls = new ArrayList<>();
        private KiteAccessToken token;
        private RuntimeException failure;

        @Override public KiteAccessToken exchange(String requestToken, String accountId) {
            steps.add("exchange");
            calls.add(new ExchangeCall(requestToken, accountId));
            if (failure != null) throw failure;
            return token;
        }
    }

    private final class TestStore implements KiteAccessTokenStore {
        private final List<KiteAccessToken> saved = new ArrayList<>();
        private KiteAccessToken readback;
        private int reads;

        @Override public Optional<KiteAccessToken> loadCurrent() {
            steps.add("readback");
            reads++;
            return Optional.ofNullable(readback);
        }

        @Override public void save(KiteAccessToken token) {
            steps.add("persist");
            saved.add(token);
        }

        @Override public void clear() {
            throw new AssertionError("The console must leave existing token rows intact");
        }
    }

    private record ExchangeCall(String requestToken, String accountId) { }

    private record Run(int code, String output, JsonNode result) { }
}
