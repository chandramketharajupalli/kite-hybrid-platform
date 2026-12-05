package com.kitehybrid.platform.broker.infrastructure.kite;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.LoggerContext;
import com.kitehybrid.platform.broker.application.auth.KiteAccessToken;
import com.kitehybrid.platform.broker.application.auth.KiteAccessTokenStore;
import java.io.IOException;
import java.io.PrintStream;
import java.net.ConnectException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.nio.CharBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.sql.SQLException;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.logging.LogManager;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/** Standalone private console flow. No web server, callback handler or trading session. */
public final class KiteOwnerConsoleAuthentication {
    static final String APPROVAL = "KITE-OWNER-CONSOLE-AUTH-01";
    static final Pattern API_KEY = Pattern.compile("[A-Za-z0-9]{1,128}");
    static final Pattern ACCOUNT_ID = Pattern.compile("[A-Za-z0-9]{1,128}");
    static final Pattern TOKEN = Pattern.compile("[A-Za-z0-9_-]{1,256}");
    private static final String READY = "KITE_OWNER_CONSOLE_READY";

    private KiteOwnerConsoleAuthentication() { }

    public static void main(String[] args) {
        var console = System.console();
        var clock = Clock.systemUTC();
        var services = new Services(clock, KiteOwnerConsoleAuthentication::disableLogging,
                KiteOwnerConsoleAuthentication::checkCallbackPort,
                (properties, auth, systemIdentifier, password) ->
                        prepareSession(properties, auth, systemIdentifier, password, clock));
        System.exit(run(args, System.getenv(),
                console == null ? null : prompt -> console.readPassword("%s ", prompt), services, System.out));
    }

    static int run(String[] args, Map<String, String> environment,
                   MaskedInput console, Services services, PrintStream output) {
        var checks = new Checks();
        Path receipt = null;
        try {
            receipt = resultPath(environment.get("KITE_OWNER_CONSOLE_RESULT_PATH"));
            authenticate(args, environment, console, services, output, checks);
        } catch (IOException | SQLException | RuntimeException unavailable) {
            // The stage and completed checks are the only failure details surfaced.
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

    private static void authenticate(String[] args, Map<String, String> environment, MaskedInput console,
                                     Services services, PrintStream output, Checks checks)
            throws IOException, SQLException {
        checkConsole(args, environment, console, APPROVAL);
        String systemIdentifier = environment.getOrDefault("KITE_DIAGNOSTIC_SYSTEM_IDENTIFIER", "");
        String password = environment.getOrDefault("KITE_DIAGNOSTIC_DATABASE_PASSWORD", "");
        if (!systemIdentifier.matches("[0-9]{19,20}") || password.isBlank()) throw new IllegalStateException();

        var auth = new KiteAuthenticationProperties(environment.get("KITE_REDIRECT_URL"),
                environment.get("KITE_TOKEN_ENCRYPTION_KEY"));
        auth.requireConfigured();
        URI redirect = auth.redirectUri();
        int port = redirect.getPort();
        if (!"http".equals(redirect.getScheme()) || port < 1 || port > 65535
                || !"localhost".equals(redirect.getHost()) && !"127.0.0.1".equals(redirect.getHost())
                || !"/api/broker/kite/auth/callback".equals(redirect.getRawPath())) {
            throw new IllegalStateException();
        }
        services.disableLogging().run();

        checks.stage = Stage.LOCAL_INPUT;
        String apiKey = readMasked(console, "Registered Kite application API key (masked):", API_KEY);
        String apiSecret = readMasked(console, "Registered Kite application secret (masked):", TOKEN);
        String account = readMasked(console, "Expected Zerodha account ID, known independently (masked):", ACCOUNT_ID);
        var properties = new KiteProperties(apiKey, apiSecret, "", true);

        checks.stage = Stage.DATABASE_CHECK;
        Session session = services.sessionFactory().open(properties, auth, systemIdentifier, password);

        checks.stage = Stage.BROWSER_HANDOFF;
        services.callbackPort().verify(port);
        output.println(READY);
        output.println("In your separate browser, open the official Kite login for this app once.");
        output.println("At the loopback redirect, copy only the request_token value into this local prompt.");

        checks.stage = Stage.TOKEN_INPUT;
        String requestToken = readMasked(console, "Request token from the callback URL (masked; value only):", TOKEN);
        services.callbackPort().verify(port);

        checks.stage = Stage.TOKEN_EXCHANGE;
        checks.exchangeAttempts = 1;
        KiteAccessToken issued = session.exchange().exchange(requestToken, account);
        checks.identitiesVerified = true;
        KiteAccessToken canonical = atDatabasePrecision(issued);
        if (!canonical.isUsableAt(services.clock().instant())) throw new IllegalStateException();

        checks.stage = Stage.TOKEN_PERSISTENCE;
        session.store().save(canonical);
        checks.encryptedPersisted = true;

        checks.stage = Stage.TOKEN_READBACK;
        KiteAccessToken readback = session.store().loadCurrent().orElseThrow();
        if (!readback.isUsableAt(services.clock().instant()) || !sameToken(canonical, readback)) {
            throw new IllegalStateException();
        }
        checks.encryptedReadbackVerified = true;
        checks.stage = Stage.VERIFIED;
    }

    static void checkConsole(String[] args, Map<String, String> environment, MaskedInput console, String approval) {
        if (args.length != 0 || console == null || !approval.equals(environment.get("KITE_OWNER_CONSOLE_APPROVAL"))
                || !"false".equalsIgnoreCase(environment.getOrDefault("ENABLE_LIVE_TRADING", "false"))
                || !"false".equalsIgnoreCase(environment.getOrDefault("TRADING_ENABLE_LIVE_TRADING", "false"))
                || !environment.getOrDefault("KITE_ACCESS_TOKEN", "").isBlank()) {
            throw new IllegalStateException();
        }
    }

    static Path resultPath(String value) {
        if (value == null || value.isBlank()) throw new IllegalStateException();
        try {
            Path path = Path.of(value);
            Path parent = path.getParent();
            if (!path.isAbsolute() || !path.equals(path.normalize()) || parent == null
                    || !"kite-owner-console".equalsIgnoreCase(parent.getFileName().toString())
                    || !path.getFileName().toString().matches("[A-Za-z0-9_-]{1,128}\\.json")
                    || !Files.isDirectory(parent, LinkOption.NOFOLLOW_LINKS)
                    || Files.exists(path, LinkOption.NOFOLLOW_LINKS)) {
                throw new IllegalStateException();
            }
            return path;
        } catch (InvalidPathException invalid) {
            throw new IllegalStateException();
        }
    }

    static void writeResult(Path receipt, String result) throws IOException {
        Files.writeString(receipt, result + System.lineSeparator(), StandardCharsets.UTF_8,
                StandardOpenOption.CREATE_NEW);
    }

    private static Session prepareSession(KiteProperties properties, KiteAuthenticationProperties auth,
                                          String systemIdentifier, String password, Clock clock) throws SQLException {
        var store = ownerStore(properties.apiKey(), auth.encryptionKey(), systemIdentifier, password, false);
        var adapter = new KiteAuthenticationAdapter(properties, auth, KiteRestTransport.productionClient(), clock);
        return new Session(adapter::exchangeForOwner, store);
    }

    static KiteAccessTokenStore ownerStore(String apiKey, String encryptionKey, String systemIdentifier,
                                          String password, boolean readOnly) throws SQLException {
        String url = "jdbc:postgresql://127.0.0.1:55439/kite_auth_diagnostic?connectTimeout=5&socketTimeout=10";
        if (readOnly) url += "&readOnly=true&readOnlyMode=always";
        var source = new DriverManagerDataSource(url, "kite_auth_diagnostic_app", password);
        var guarded = new KiteDiagnosticGuardedDataSource(source, systemIdentifier);
        try (var connection = guarded.getConnection()) {
            // Acquiring the connection verifies cluster, database and restricted role.
            if (readOnly && !connection.isReadOnly()) throw new IllegalStateException();
        }
        return new PostgresKiteAccessTokenStore(new JdbcTemplate(guarded),
                KiteAuthenticationAdapter.digest("kite-owner-console-v1:" + apiKey), encryptionKey);
    }

    static void disableLogging() {
        if (!(LoggerFactory.getILoggerFactory() instanceof LoggerContext context)) throw new IllegalStateException();
        context.reset();
        context.getLogger(Logger.ROOT_LOGGER_NAME).setLevel(Level.OFF);
        LogManager.getLogManager().reset();
    }

    private static void checkCallbackPort(int port) throws IOException {
        for (String address : List.of("127.0.0.1", "::1")) {
            try (var probe = new Socket()) {
                probe.connect(new InetSocketAddress(InetAddress.getByName(address), port), 1000);
            } catch (ConnectException refused) {
                continue;
            }
            throw new IOException("Loopback callback port is occupied");
        }
    }

    static String readMasked(MaskedInput console, String prompt, Pattern pattern) {
        char[] input = console.read(prompt);
        if (input == null) throw new IllegalStateException();
        try {
            if (!pattern.matcher(CharBuffer.wrap(input)).matches()) throw new IllegalStateException();
            return new String(input);
        } finally {
            Arrays.fill(input, '\0');
        }
    }

    private static KiteAccessToken atDatabasePrecision(KiteAccessToken token) {
        return new KiteAccessToken(token.value(), token.issuedAt().truncatedTo(ChronoUnit.MICROS),
                token.expiresAt().truncatedTo(ChronoUnit.MICROS));
    }

    private static boolean sameToken(KiteAccessToken expected, KiteAccessToken actual) {
        byte[] expectedValue = expected.value().getBytes(StandardCharsets.UTF_8);
        byte[] actualValue = actual.value().getBytes(StandardCharsets.UTF_8);
        try {
            return expected.issuedAt().equals(actual.issuedAt()) && expected.expiresAt().equals(actual.expiresAt())
                    && MessageDigest.isEqual(expectedValue, actualValue);
        } finally {
            Arrays.fill(expectedValue, (byte) 0);
            Arrays.fill(actualValue, (byte) 0);
        }
    }

    @FunctionalInterface interface MaskedInput {
        char[] read(String prompt);
    }

    @FunctionalInterface interface CallbackPort {
        void verify(int port) throws IOException;
    }

    @FunctionalInterface interface SessionFactory {
        Session open(KiteProperties properties, KiteAuthenticationProperties auth,
                     String systemIdentifier, String password) throws SQLException;
    }

    @FunctionalInterface interface OwnerExchange {
        KiteAccessToken exchange(String requestToken, String accountId);
    }

    record Services(Clock clock, Runnable disableLogging, CallbackPort callbackPort, SessionFactory sessionFactory) { }

    record Session(OwnerExchange exchange, KiteAccessTokenStore store) { }

    private enum Stage {
        CONFIGURATION, LOCAL_INPUT, DATABASE_CHECK, BROWSER_HANDOFF, TOKEN_INPUT, TOKEN_EXCHANGE,
        TOKEN_PERSISTENCE, TOKEN_READBACK, RESULT_RECEIPT, VERIFIED
    }

    private static final class Checks {
        private Stage stage = Stage.CONFIGURATION;
        private int exchangeAttempts;
        private boolean identitiesVerified;
        private boolean encryptedPersisted;
        private boolean encryptedReadbackVerified;

        String result() {
            return ("{\"schema\":\"KITE_OWNER_CONSOLE_RESULT_V1\",\"pid\":%d,\"stage\":\"%s\","
                    + "\"outcome\":\"%s\",\"exchangeAttempts\":%d,\"accountVerified\":%b,"
                    + "\"applicationVerified\":%b,\"encryptedPersisted\":%b,"
                    + "\"encryptedReadbackVerified\":%b,\"tradingAuthority\":false}")
                    .formatted(ProcessHandle.current().pid(), stage, stage == Stage.VERIFIED ? "VERIFIED" : "FAILED",
                            exchangeAttempts, identitiesVerified, identitiesVerified,
                            encryptedPersisted, encryptedReadbackVerified);
        }
    }
}
