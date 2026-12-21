import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kitehybrid.platform.operator.infrastructure.PostgresEodOwnershipGrantProvisioner;
import com.kitehybrid.platform.operator.infrastructure.PostgresEodOwnershipGrantProvisioner.Scope;
import java.io.IOException;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import javax.sql.DataSource;
import org.flywaydb.core.api.Location;
import org.flywaydb.core.internal.resolver.ChecksumCalculator;
import org.flywaydb.core.internal.resource.filesystem.FileSystemResource;
import org.postgresql.ds.PGSimpleDataSource;

/** Single-target, dormant-role commissioning. Verify uses no database connection. */
class EodOwnershipV27GrantOwner55446 {
    private static final String MARKER = "EOD_OWNERSHIP_V27_GRANT_55446";
    private static final String BASELINE_SHA = "36C4379B7B61DE8F0B1526A262A44F41DA71A823C4F49FE80210F8DDF2AB3FC3";
    private static final String SYSTEM_ID = "7721695678574917308";
    private static final String HOST = "127.0.0.1";
    private static final int PORT = 55446;
    private static final String DATABASE = "eod_ownership_v27_baseline";
    private static final String ADMIN = "eod_ownership_v27_bootstrap";
    private static final String OWNER = "eod_ownership_v27_owner";
    private static final String PRODUCER = "eod_ownership_v27_producer";
    private static final String READER = "eod_ownership_v27_reader";
    private static final Scope SCOPE = new Scope(DATABASE, PORT, OWNER, PRODUCER, READER);
    private static final Set<String> BASELINE_ROOT = Set.of("manifest.json", "target.json", "role-plan.json",
            "flyway.conf", "migration-inputs.csv", "pg_hba.conf", "pg_ident.conf", "verify-baseline.sql", "migrations");
    private static final List<String> MIGRATION_NAMES = List.of(
            "V1__platform_baseline.sql", "V2__kite_access_tokens.sql", "V3__kite_login_attempts.sql", "V4__orders.sql",
            "V5__risk_decisions.sql", "V6__reconciliation_audit.sql", "V7__order_broker_correlation.sql",
            "V8__strategy_evaluations.sql", "V9__execution_authorization_audit.sql",
            "V10__unique_broker_order_identity.sql", "V27__approved_eod_ownership.sql");
    private static final List<Integer> VERSIONS = List.of(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 27);
    private static final List<String> HBA = List.of(
            "host postgres eod_ownership_v27_bootstrap 127.0.0.1/32 scram-sha-256",
            "host eod_ownership_v27_baseline eod_ownership_v27_bootstrap 127.0.0.1/32 scram-sha-256",
            "host all all 0.0.0.0/0 reject", "host all all ::/0 reject");
    private static final String ADMIN_TARGET = """
            SELECT control.system_identifier::text = ?
              AND replace(current_setting('data_directory'), chr(92), '/') = ?
              AND current_setting('server_version_num')::integer / 10000 = 18
              AND inet_server_port() = 55446 AND host(inet_server_addr()) = '127.0.0.1'
              AND host(inet_client_addr()) = '127.0.0.1'
              AND current_database() = 'eod_ownership_v27_baseline'
              AND session_user = 'eod_ownership_v27_bootstrap' AND current_user = session_user
              AND admin.rolcanlogin AND admin.rolsuper AND NOT pg_is_in_recovery()
              AND current_setting('default_transaction_read_only') = 'on'
              AND current_setting('transaction_read_only') = 'on'
              AND current_setting('session_replication_role') = 'origin'
              AND current_setting('password_encryption') = 'scram-sha-256'
              AND upper(encode(sha256(pg_read_binary_file(current_setting('hba_file'))), 'hex')) = ?
              AND upper(encode(sha256(pg_read_binary_file(current_setting('ident_file'))), 'hex')) = ?
              AND current_setting('data_checksums') = 'on' AND current_setting('fsync') = 'on'
              AND current_setting('full_page_writes') = 'on' AND current_setting('synchronous_commit') = 'on'
            FROM pg_catalog.pg_control_system() AS control, pg_catalog.pg_roles AS admin
            WHERE admin.rolname = session_user
            """;
    private static final String OWNER_SESSION = """
            SELECT current_user = 'eod_ownership_v27_owner' AND session_user = 'eod_ownership_v27_bootstrap'
              AND current_database() = 'eod_ownership_v27_baseline'
              AND current_setting('transaction_read_only')::boolean = ?
              AND current_setting('default_transaction_read_only')::boolean = ?
            """;
    private static final String UNCHANGED_DATABASE_ROLES = """
            WITH roles AS (
                SELECT * FROM pg_catalog.pg_roles WHERE rolname IN
                  ('eod_ownership_v27_owner', 'eod_ownership_v27_producer', 'eod_ownership_v27_reader')
            ), runtime AS (
                SELECT * FROM roles WHERE rolname <> 'eod_ownership_v27_owner'
            )
            SELECT db.datdba = owner.oid AND db.datallowconn AND NOT db.datistemplate
              AND (SELECT count(*) = 3 AND bool_and(NOT rolcanlogin AND NOT rolinherit AND NOT rolsuper
                   AND NOT rolcreatedb AND NOT rolcreaterole AND NOT rolreplication AND NOT rolbypassrls)
                   FROM roles)
              AND NOT EXISTS (SELECT FROM pg_catalog.pg_auth_members m JOIN roles r ON r.oid IN (m.member, m.roleid))
              AND EXISTS (SELECT FROM pg_catalog.pg_db_role_setting s WHERE s.setdatabase = db.oid AND s.setrole = 0
                AND 'default_transaction_read_only=on' = ANY(s.setconfig))
              AND NOT EXISTS (SELECT FROM runtime r WHERE NOT EXISTS (
                  SELECT FROM aclexplode(db.datacl) acl WHERE acl.grantee = r.oid AND acl.grantor = owner.oid
                    AND acl.privilege_type = 'CONNECT' AND NOT acl.is_grantable
                ))
              AND NOT EXISTS (SELECT FROM aclexplode(coalesce(db.datacl, acldefault('d', db.datdba))) acl
                  WHERE acl.grantee <> owner.oid AND (acl.grantee NOT IN (SELECT oid FROM runtime)
                    OR acl.grantor <> owner.oid OR acl.privilege_type <> 'CONNECT' OR acl.is_grantable))
            FROM pg_catalog.pg_database db, roles owner
            WHERE db.datname = current_database() AND owner.rolname = 'eod_ownership_v27_owner'
            """;

    public static void main(String[] args) {
        String stage = "ARGUMENTS";
        char[] password = null;
        int exit = 0;
        try {
            boolean execute = args.length == 4 && "Execute".equals(args[0]) && SYSTEM_ID.equals(args[3]);
            require(execute || (args.length == 3 && "Verify".equals(args[0])));
            stage = "SEALED_INPUTS";
            Baseline baseline = readBaseline(Path.of(args[1]));
            verifyProvisionerOrigin(Path.of(args[2]));
            stage = "OFFLINE_GRANT_PLAN";
            verifyGrantPlan();
            if (!execute) {
                System.out.println(MARKER + "_JAVA_OFFLINE_VERIFIED");
                return;
            }
            stage = "OWNER_CONSOLE";
            var console = System.console();
            require(console != null);
            password = console.readPassword("Enter the retained 55446 bootstrap administrator password (hidden): ");
            require(password != null && password.length >= 20 && password.length <= 128);
            stage = "OWNER_GRANTS";
            new GrantWindow(baseline, password).run();
            System.out.println(MARKER + "_OWNER_VERIFIED");
        } catch (Exception failure) {
            System.out.println(MARKER + "_JAVA_STOPPED Stage=" + stage);
            exit = 2;
        } finally {
            if (password != null) Arrays.fill(password, '\0');
        }
        if (exit != 0) System.exit(exit);
    }

    private record Migration(String name, int version, int checksum) {}

    private record Baseline(String directory, String hbaHash, String identHash,
                            List<Migration> migrations, String baselineSql) {}

    private static Baseline readBaseline(Path supplied) throws Exception {
        Path root = checkedDirectory(supplied);
        require("eod-ownership-v27-baseline-packet-55446-v1".equals(root.getFileName().toString())
                && BASELINE_ROOT.equals(names(root)));
        Path migrations = checkedDirectory(root.resolve("migrations"));
        require(names(migrations).equals(Set.copyOf(MIGRATION_NAMES)));
        var mapper = new ObjectMapper().enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
                .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
        byte[] manifestBytes = read(root.resolve("manifest.json"));
        require(BASELINE_SHA.equals(digest(manifestBytes)));
        var manifest = mapper.readTree(manifestBytes);
        require("EodOwnershipV27BaselineManifest/v1".equals(manifest.path("format").asText()));
        var hashes = manifest.path("files");
        var expected = new HashSet<>(BASELINE_ROOT);
        expected.remove("manifest.json");
        expected.remove("migrations");
        MIGRATION_NAMES.forEach(name -> expected.add("migrations/" + name));
        require(hashes.isObject() && hashes.size() == expected.size());
        var files = new HashMap<String, byte[]>();
        for (var name : expected) {
            var bytes = read(root.resolve(name));
            require(digest(bytes).equals(hashes.path(name).asText()));
            files.put(name, bytes);
        }
        var target = mapper.readTree(files.get("target.json"));
        String directory = target.path("dataDirectory").asText();
        Path local = Path.of(System.getProperty("user.home"), "AppData", "Local", "KiteEodOwnershipV27Baseline-01", "data");
        require(Path.of(directory).equals(local) && target.path("port").asInt() == PORT
                && HOST.equals(target.path("host").asText()) && DATABASE.equals(target.path("database").asText())
                && ADMIN.equals(target.path("administrator").asText()) && OWNER.equals(target.path("owner").asText())
                && PRODUCER.equals(target.path("producer").asText()) && READER.equals(target.path("reader").asText())
                && target.path("runtimeInitiallyNoLogin").asBoolean() && target.path("defaultTransactionReadOnly").asBoolean()
                && "CONNECT".equals(target.path("runtimeInitialDatabasePrivilege").asText())
                && HBA.equals(text(files, "pg_hba.conf").lines().toList()) && files.get("pg_ident.conf").length == 0);
        var rows = text(files, "migration-inputs.csv").lines().toList();
        require(rows.size() == VERSIONS.size() + 1 && "version,path,sha256,flywayChecksum".equals(rows.getFirst()));
        var location = new Location("filesystem:" + migrations.toString().replace('\\', '/'));
        var inventory = new ArrayList<Migration>();
        for (int i = 0; i < VERSIONS.size(); i++) {
            var row = rows.get(i + 1).split(",", -1);
            var filename = MIGRATION_NAMES.get(i);
            var version = VERSIONS.get(i);
            var path = "migrations/" + filename;
            require(row.length == 4 && version.toString().equals(row[0]) && path.equals(row[1])
                    && hashes.path(path).asText().equals(row[2]));
            var resource = new FileSystemResource(location, migrations.resolve(filename).toString(),
                    StandardCharsets.UTF_8, false);
            int checksum = ChecksumCalculator.calculate(resource);
            require(Integer.toString(checksum).equals(row[3]));
            inventory.add(new Migration(filename, version, checksum));
        }
        return new Baseline(directory, hashes.path("pg_hba.conf").asText(), hashes.path("pg_ident.conf").asText(),
                List.copyOf(inventory), text(files, "verify-baseline.sql"));
    }

    private static void verifyProvisionerOrigin(Path packet) throws Exception {
        Path library = checkedDirectory(checkedDirectory(packet).resolve("lib")).resolve("eod-ownership-v27-grants.jar");
        require(Files.isRegularFile(library, LinkOption.NOFOLLOW_LINKS) && !isLink(library));
        var origin = Path.of(PostgresEodOwnershipGrantProvisioner.class.getProtectionDomain()
                .getCodeSource().getLocation().toURI()).toAbsolutePath().normalize();
        require(library.equals(origin));
    }

    private static final class GrantWindow {
        private final Baseline baseline;
        private final PGSimpleDataSource database = new PGSimpleDataSource();

        GrantWindow(Baseline baseline, char[] password) {
            this.baseline = baseline;
            database.setServerNames(new String[] {HOST});
            database.setPortNumbers(new int[] {PORT});
            database.setDatabaseName(DATABASE);
            database.setUser(ADMIN);
            database.setPassword(new String(password));
            Arrays.fill(password, '\0');
            database.setConnectTimeout(5);
            database.setSocketTimeout(35);
            database.setSslMode("disable");
            database.setApplicationName("eod-ownership-v27-grant-owner");
            database.setOptions("-c TimeZone=UTC -c statement_timeout=30000 -c lock_timeout=5000"
                    + " -c idle_in_transaction_session_timeout=60000 -c search_path=pg_catalog,public");
        }

        void run() throws SQLException {
            try (var lock = guardedAdmin()) {
                require(yes(lock, "SELECT pg_try_advisory_lock(837127500046::bigint)"));
                PostgresEodOwnershipGrantProvisioner.provisionDormant(new OwnerSource(), SCOPE);
                try (var readback = guardedAdmin()) {
                    readback.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
                    readback.setAutoCommit(false);
                    require(yes(readback, UNCHANGED_DATABASE_ROLES) && exactHistory(readback, baseline.migrations()));
                    execute(readback, "SET LOCAL ROLE " + OWNER);
                    require(yes(readback, OWNER_SESSION, true, true)
                            && PostgresEodOwnershipGrantProvisioner.verifyDormant(readback, SCOPE));
                    readback.commit();
                }
            } finally {
                database.setPassword(null);
            }
        }

        private Connection guardedAdmin() throws SQLException {
            var connection = database.getConnection();
            try {
                require(connection.getAutoCommit());
                connection.setReadOnly(true);
                require(yes(connection, ADMIN_TARGET, SYSTEM_ID, baseline.directory(), baseline.hbaHash(), baseline.identHash()));
                return connection;
            } catch (SQLException | RuntimeException failure) {
                closeOnFailure(connection, failure);
                throw failure;
            }
        }

        private Connection ownerConnection() throws SQLException {
            var connection = guardedAdmin();
            try {
                require(yes(connection, baseline.baselineSql()));
                connection.setReadOnly(false);
                execute(connection, "SET SESSION default_transaction_read_only=off");
                execute(connection, "SET ROLE " + OWNER);
                require(yes(connection, OWNER_SESSION, false, false));
                return connection;
            } catch (SQLException | RuntimeException failure) {
                closeOnFailure(connection, failure);
                throw failure;
            }
        }

        private final class OwnerSource extends PGSimpleDataSource {
            @Override public Connection getConnection() throws SQLException {
                return ownerConnection();
            }

            @Override public Connection getConnection(String user, String password) throws SQLException {
                throw new SQLException(MARKER + "_SCOPE");
            }
        }
    }

    private static boolean exactHistory(Connection connection, List<Migration> expected) throws SQLException {
        try (var statement = connection.createStatement()) {
            statement.setQueryTimeout(5);
            try (var rows = statement.executeQuery("""
                    SELECT installed_rank, version, type, script, checksum, success
                    FROM public.flyway_schema_history ORDER BY installed_rank
                    """)) {
                int rank = 0;
                for (var migration : expected) {
                    if (!rows.next() || rows.getInt("installed_rank") != ++rank
                            || !Integer.toString(migration.version()).equals(rows.getString("version"))
                            || !"SQL".equals(rows.getString("type")) || !migration.name().equals(rows.getString("script"))
                            || !Integer.valueOf(migration.checksum()).equals(rows.getObject("checksum", Integer.class))
                            || !rows.getBoolean("success")) return false;
                }
                return !rows.next();
            }
        }
    }

    private static void execute(Connection connection, String sql) throws SQLException {
        try (var statement = connection.createStatement()) {
            statement.setQueryTimeout(5);
            statement.execute(sql);
        }
    }

    private static boolean yes(Connection connection, String sql, Object... parameters) throws SQLException {
        try (var statement = connection.prepareStatement(sql)) {
            statement.setQueryTimeout(5);
            for (int i = 0; i < parameters.length; i++) statement.setObject(i + 1, parameters[i]);
            try (var rows = statement.executeQuery()) {
                return rows.next() && Boolean.TRUE.equals(rows.getObject(1, Boolean.class)) && !rows.next();
            }
        }
    }

    private static void closeOnFailure(Connection connection, Exception failure) {
        try {
            connection.close();
        } catch (SQLException closing) {
            failure.addSuppressed(closing);
        }
    }

    // Assert the compiled provisioner's actual SQL against an independent, exact allowlist.
    private static final List<String> EXPECTED_GRANTS = """
            GRANT USAGE ON SCHEMA trading TO "eod_ownership_v27_producer", "eod_ownership_v27_reader"
            GRANT SELECT (snapshot_id, account_id, session_id, trading_date, calendar_fingerprint, captured_at, approved_at, owned_entry_count) ON TABLE trading.eod_approved_ownership_snapshots TO "eod_ownership_v27_producer", "eod_ownership_v27_reader"
            GRANT INSERT (snapshot_id, account_id, session_id, trading_date, calendar_fingerprint, captured_at, approved_at, owned_entry_count) ON TABLE trading.eod_approved_ownership_snapshots TO "eod_ownership_v27_producer"
            GRANT SELECT (snapshot_id, entry_order_id, instrument_id, initial_idempotency_key, initial_quantity, initial_limit_price, initial_disclosed_quantity) ON TABLE trading.eod_approved_owned_entries TO "eod_ownership_v27_producer", "eod_ownership_v27_reader"
            GRANT INSERT (snapshot_id, entry_order_id, instrument_id, initial_idempotency_key, initial_quantity, initial_limit_price, initial_disclosed_quantity) ON TABLE trading.eod_approved_owned_entries TO "eod_ownership_v27_producer"
            GRANT SELECT (snapshot_id, entry_order_id, settled_version, reconciliation_id, filled_units) ON TABLE trading.eod_approved_settlement_pins TO "eod_ownership_v27_producer", "eod_ownership_v27_reader"
            GRANT INSERT (snapshot_id, entry_order_id, settled_version, reconciliation_id, filled_units) ON TABLE trading.eod_approved_settlement_pins TO "eod_ownership_v27_producer"
            GRANT SELECT (order_id, version, updated_at, instrument_id, idempotency_key, created_at, side, product, order_type, validity, variety, failure_category, broker_order_id, broker_correlation_id, state, quantity) ON TABLE trading.orders TO "eod_ownership_v27_producer"
            GRANT SELECT (order_id, version, updated_at, instrument_id, idempotency_key, created_at, side, product, order_type, validity, variety, failure_category, broker_order_id, broker_correlation_id, state, quantity, limit_price, trigger_price, disclosed_quantity) ON TABLE trading.orders TO "eod_ownership_v27_reader"
            GRANT SELECT (order_id, reconciliation_id, observed_at, state_before, state_after, outcome, local_version) ON TABLE trading.reconciliation_decisions TO "eod_ownership_v27_producer", "eod_ownership_v27_reader"
            GRANT SELECT (reconciliation_id, broker_order_id, broker_trade_id, quantity, price, filled_at) ON TABLE trading.reconciliation_trades TO "eod_ownership_v27_reader"
            """.lines().toList();

    private static void verifyGrantPlan() throws SQLException {
        var accepts = new OfflineGrantSession(true);
        PostgresEodOwnershipGrantProvisioner.provisionDormant(accepts.source(), SCOPE);
        accepts.verifyResult("commit");

        var denies = new OfflineGrantSession(false);
        try {
            PostgresEodOwnershipGrantProvisioner.provisionDormant(denies.source(), SCOPE);
            throw new IllegalStateException(MARKER + "_OFFLINE_ROLLBACK_REQUIRED");
        } catch (SQLException expected) {
            denies.verifyResult("rollback");
        }
    }

    private static final class OfflineGrantSession {
        private static final List<String> CHECKS = List.of("TARGET", "SCHEMA", "PRIVILEGES");
        private final boolean privilegesVerified;
        private final List<String> operations = new ArrayList<>();
        private int checkIndex;
        private int grantIndex;

        OfflineGrantSession(boolean privilegesVerified) {
            this.privilegesVerified = privilegesVerified;
        }

        DataSource source() {
            return proxy(DataSource.class, (ignored, method, args) -> {
                require("getConnection".equals(method.getName()) && method.getParameterCount() == 0);
                operations.add("open");
                return connection();
            });
        }

        private Connection connection() {
            return proxy(Connection.class, (ignored, method, args) -> switch (method.getName()) {
                case "getAutoCommit" -> true;
                case "isReadOnly" -> false;
                case "setAutoCommit" -> {
                    require(Boolean.FALSE.equals(args[0]));
                    operations.add("begin");
                    yield null;
                }
                case "prepareStatement" -> check((String) args[0]);
                case "createStatement" -> grants();
                case "commit", "rollback", "close" -> {
                    operations.add(method.getName());
                    yield null;
                }
                default -> throw new SQLException(MARKER + "_UNEXPECTED_OFFLINE_CONNECTION_CALL");
            });
        }

        private PreparedStatement check(String sql) throws SQLException {
            require(checkIndex < CHECKS.size());
            String name = CHECKS.get(checkIndex++);
            require(sql.startsWith("/* EOD_OWNERSHIP_" + name + " */"));
            List<Object> parameters = "TARGET".equals(name)
                    ? List.of(DATABASE, PORT, OWNER) : List.of(OWNER, PRODUCER, READER);
            var bindings = new HashMap<Integer, Object>();
            return proxy(PreparedStatement.class, (ignored, method, args) -> switch (method.getName()) {
                case "setQueryTimeout", "close" -> null;
                case "setObject" -> {
                    require(bindings.putIfAbsent((Integer) args[0], args[1]) == null);
                    yield null;
                }
                case "executeQuery" -> {
                    require(bindings.size() == parameters.size());
                    for (int i = 0; i < parameters.size(); i++) require(parameters.get(i).equals(bindings.get(i + 1)));
                    operations.add(name);
                    yield row(!"PRIVILEGES".equals(name) || privilegesVerified);
                }
                default -> throw new SQLException(MARKER + "_UNEXPECTED_OFFLINE_CATALOG_CALL");
            });
        }

        private ResultSet row(boolean answer) {
            return proxy(ResultSet.class, new InvocationHandler() {
                private boolean seen;

                @Override public Object invoke(Object ignored, java.lang.reflect.Method method, Object[] args) throws SQLException {
                    return switch (method.getName()) {
                        case "next" -> {
                            boolean first = !seen;
                            seen = true;
                            yield first;
                        }
                        case "getObject" -> answer;
                        case "close" -> null;
                        default -> throw new SQLException(MARKER + "_UNEXPECTED_OFFLINE_ROW_CALL");
                    };
                }
            });
        }

        private Statement grants() {
            return proxy(Statement.class, (ignored, method, args) -> switch (method.getName()) {
                case "setQueryTimeout", "close" -> null;
                case "execute" -> {
                    require(grantIndex < EXPECTED_GRANTS.size() && EXPECTED_GRANTS.get(grantIndex).equals(args[0]));
                    grantIndex++;
                    operations.add("grant");
                    yield false;
                }
                default -> throw new SQLException(MARKER + "_UNEXPECTED_OFFLINE_GRANT_CALL");
            });
        }

        void verifyResult(String terminal) throws SQLException {
            var expected = new ArrayList<>(List.of("open", "begin", "TARGET", "SCHEMA"));
            EXPECTED_GRANTS.forEach(ignored -> expected.add("grant"));
            expected.addAll(List.of("PRIVILEGES", terminal, "close"));
            require(operations.equals(expected));
        }
    }

    private static <T> T proxy(Class<T> type, InvocationHandler handler) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, handler));
    }

    private static Path checkedDirectory(Path supplied) throws IOException, SQLException {
        require(supplied.isAbsolute());
        Path path = supplied.normalize();
        require(path.getRoot() != null && path.getRoot().toString().matches("[A-Za-z]:\\\\"));
        for (Path member = path; member != null; member = member.getParent()) {
            require(Files.isDirectory(member, LinkOption.NOFOLLOW_LINKS) && !isLink(member));
        }
        return path;
    }

    private static Set<String> names(Path directory) throws IOException {
        try (var entries = Files.list(directory)) {
            return entries.map(path -> path.getFileName().toString()).collect(Collectors.toSet());
        }
    }

    private static boolean isLink(Path file) throws IOException {
        var attributes = Files.readAttributes(file, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        return attributes.isSymbolicLink() || attributes.isOther();
    }

    private static byte[] read(Path file) throws IOException, SQLException {
        require(Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) && !isLink(file));
        return Files.readAllBytes(file);
    }

    private static String text(Map<String, byte[]> files, String name) {
        return new String(files.get(name), StandardCharsets.UTF_8);
    }

    private static String digest(byte[] bytes) throws Exception {
        return HexFormat.of().withUpperCase().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }

    private static void require(boolean condition) throws SQLException {
        if (!condition) throw new SQLException(MARKER + "_SCOPE");
    }
}
