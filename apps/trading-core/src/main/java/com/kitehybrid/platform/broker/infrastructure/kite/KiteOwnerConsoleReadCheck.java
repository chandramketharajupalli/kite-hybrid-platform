package com.kitehybrid.platform.broker.infrastructure.kite;

import com.kitehybrid.platform.broker.application.auth.KiteAccessToken;
import com.kitehybrid.platform.instrument.domain.InstrumentType;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Path;
import java.sql.SQLException;
import java.time.Clock;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import org.apache.hc.client5.http.config.RequestConfig;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.core5.util.Timeout;
import org.springframework.http.client.HttpComponentsClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import static com.kitehybrid.platform.broker.infrastructure.kite.KiteOwnerConsoleAuthentication.*;

/** Two bounded read-only Kite checks using the existing encrypted owner-assisted token. */
public final class KiteOwnerConsoleReadCheck {
    static final String APPROVAL = "KITE-OWNER-READ-CHECK-01";
    private static final String NSE = "NSE";
    private static final String SYMBOL = "INFY";

    private KiteOwnerConsoleReadCheck() { }

    public static void main(String[] args) {
        var console = System.console();
        int result;
        try (var http = new OfficialReadClient()) {
            var services = new Services(Clock.systemUTC(), KiteOwnerConsoleAuthentication::disableLogging,
                    (key, encryption, identifier, password) -> ownerStore(key, encryption, identifier, password, true)
                            .loadCurrent(), http::open);
            result = run(args, System.getenv(), console == null ? null : prompt -> console.readPassword("%s ", prompt),
                    services, System.out);
        }
        System.exit(result);
    }

    static int run(String[] args, Map<String, String> environment, MaskedInput console,
                   Services services, PrintStream output) {
        var checks = new Checks();
        Path receipt = null;
        try {
            receipt = resultPath(environment.get("KITE_OWNER_CONSOLE_RESULT_PATH"));
            checkConsole(args, environment, console, APPROVAL);
            checkStoredToken(environment, console, services, checks);
        } catch (SQLException | RuntimeException unavailable) {
            // Surface only the fixed stage and completed checks.
        }
        String result = checks.result();
        if (receipt != null) {
            try {
                writeResult(receipt, result);
            } catch (IOException | RuntimeException unavailable) {
                checks.stage = Stage.RESULT_RECEIPT;
                result = checks.result();
            }
        }
        output.println(result);
        return checks.stage == Stage.VERIFIED ? 0 : 2;
    }

    private static void checkStoredToken(Map<String, String> environment, MaskedInput console,
                                         Services services, Checks checks) throws SQLException {
        String identifier = environment.getOrDefault("KITE_DIAGNOSTIC_SYSTEM_IDENTIFIER", "");
        String password = environment.getOrDefault("KITE_DIAGNOSTIC_DATABASE_PASSWORD", "");
        String encryption = environment.getOrDefault("KITE_TOKEN_ENCRYPTION_KEY", "");
        if (!identifier.matches("[0-9]{19,20}") || password.isBlank() || encryption.isBlank()) {
            throw new IllegalStateException();
        }
        services.disableLogging().run();

        checks.stage = Stage.LOCAL_INPUT;
        String key = readMasked(console, "Registered Kite application API key (masked):", API_KEY);
        String expectedAccount = readMasked(console, "Expected Zerodha account ID (masked):", ACCOUNT_ID);

        checks.stage = Stage.TOKEN_LOAD;
        var persisted = services.tokenReader().load(key, encryption, identifier, password);
        if (persisted.isEmpty() || !persisted.get().isUsableAt(services.clock().instant())
                || !TOKEN.matcher(persisted.get().value()).matches()) {
            checks.stage = Stage.TOKEN_UNAVAILABLE;
            throw new IllegalStateException();
        }

        var session = new KiteSession(new KiteProperties(key, "", "", true), services.clock());
        try {
            session.install(persisted.get());
            var transport = services.transport().apply(session);
            checks.stage = Stage.PROFILE_GET;
            checks.profileAttempts = 1;
            var profile = new KiteProfileAdapter(transport, session).currentProfile();

            checks.stage = Stage.ACCOUNT_CHECK;
            if (!expectedAccount.equals(profile.userId())) throw new IllegalStateException();
            checks.accountVerified = true;

            checks.stage = Stage.NSE_ACCESS_CHECK;
            if (!profile.exchanges().contains(NSE)) throw new IllegalStateException();
            checks.nseAccessVerified = true;

            checks.stage = Stage.NSE_INSTRUMENT_GET;
            checks.nseInstrumentAttempts = 1;
            var instrument = new KiteInstrumentMasterAdapter(transport).retrieveNseCash(SYMBOL);
            if (!NSE.equals(instrument.exchange()) || !SYMBOL.equals(instrument.tradingSymbol())
                    || instrument.type() != InstrumentType.CASH) throw new IllegalStateException();
            checks.nseCashInstrumentVerified = true;
            checks.stage = Stage.VERIFIED;
        } finally {
            session.clear();
        }
    }

    @FunctionalInterface interface TokenReader {
        Optional<KiteAccessToken> load(String apiKey, String encryptionKey, String systemIdentifier,
                                       String password) throws SQLException;
    }

    record Services(Clock clock, Runnable disableLogging, TokenReader tokenReader,
                    Function<KiteSession, KiteRestTransport> transport) { }

    /** Construct the transport only after the local token gate and logging suppression. */
    private static final class OfficialReadClient implements AutoCloseable {
        private CloseableHttpClient client;

        KiteRestTransport open(KiteSession session) {
            var config = RequestConfig.custom().setConnectTimeout(Timeout.ofSeconds(10))
                    .setConnectionRequestTimeout(Timeout.ofSeconds(10)).setResponseTimeout(Timeout.ofSeconds(30))
                    .setAuthenticationEnabled(false).build();
            client = HttpClients.custom().disableAutomaticRetries().disableRedirectHandling()
                    .disableCookieManagement().disableAuthCaching().disableContentCompression()
                    .setDefaultRequestConfig(config).build();
            var rest = RestClient.builder().baseUrl(KiteEquityReadRequestFactory.OFFICIAL.toString())
                    .requestFactory(new HttpComponentsClientHttpRequestFactory(client)).build();
            return new KiteRestTransport(rest, session);
        }

        @Override public void close() {
            if (client != null) {
                try { client.close(); } catch (IOException ignored) { /* Keep wire errors out of output. */ }
            }
        }
    }

    private enum Stage {
        CONFIGURATION, LOCAL_INPUT, TOKEN_LOAD, TOKEN_UNAVAILABLE, PROFILE_GET, ACCOUNT_CHECK,
        NSE_ACCESS_CHECK, NSE_INSTRUMENT_GET, RESULT_RECEIPT, VERIFIED
    }

    private static final class Checks {
        private Stage stage = Stage.CONFIGURATION;
        private int profileAttempts;
        private int nseInstrumentAttempts;
        private boolean accountVerified;
        private boolean nseAccessVerified;
        private boolean nseCashInstrumentVerified;

        String result() {
            return ("{\"schema\":\"KITE_OWNER_CONSOLE_READ_RESULT_V1\",\"pid\":%d,\"stage\":\"%s\","
                    + "\"outcome\":\"%s\",\"profileAttempts\":%d,\"nseInstrumentAttempts\":%d,"
                    + "\"accountVerified\":%b,\"nseAccessVerified\":%b,"
                    + "\"nseCashInstrumentVerified\":%b,\"tradingAuthority\":false}")
                    .formatted(ProcessHandle.current().pid(), stage, stage == Stage.VERIFIED ? "VERIFIED" : "FAILED",
                            profileAttempts, nseInstrumentAttempts, accountVerified, nseAccessVerified,
                            nseCashInstrumentVerified);
        }
    }
}
