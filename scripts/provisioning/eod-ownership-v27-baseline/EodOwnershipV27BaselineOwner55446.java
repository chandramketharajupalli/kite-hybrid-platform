import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.stream.Collectors;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.Location;
import org.flywaydb.core.api.MigrationInfo;
import org.flywaydb.core.api.MigrationState;
import org.flywaydb.core.internal.resolver.ChecksumCalculator;
import org.flywaydb.core.internal.resource.filesystem.FileSystemResource;
import org.postgresql.ds.PGSimpleDataSource;

/** One-purpose owner runner. Verify mode has no connection or credential path. */
class EodOwnershipV27BaselineOwner55446 {
    private static final String MANIFEST_SHA256 = "36C4379B7B61DE8F0B1526A262A44F41DA71A823C4F49FE80210F8DDF2AB3FC3";
    private static final String HOST = "127.0.0.1";
    private static final int PORT = 55446;
    private static final String BOOTSTRAP_DATABASE = "postgres";
    private static final String DATABASE = "eod_ownership_v27_baseline";
    private static final String ADMIN = "eod_ownership_v27_bootstrap";
    private static final String OWNER = "eod_ownership_v27_owner";
    private static final String PRODUCER = "eod_ownership_v27_producer";
    private static final String READER = "eod_ownership_v27_reader";
    private static final String PACKET_NAME = "eod-ownership-v27-baseline-packet-55446-v1";
    private static final Set<String> ROOT_NAMES = Set.of("manifest.json", "target.json", "role-plan.json", "flyway.conf",
            "migration-inputs.csv", "pg_hba.conf", "pg_ident.conf", "verify-baseline.sql", "migrations");
    private static final List<String> MIGRATION_NAMES = List.of(
            "V1__platform_baseline.sql", "V2__kite_access_tokens.sql", "V3__kite_login_attempts.sql", "V4__orders.sql",
            "V5__risk_decisions.sql", "V6__reconciliation_audit.sql", "V7__order_broker_correlation.sql",
            "V8__strategy_evaluations.sql", "V9__execution_authorization_audit.sql",
            "V10__unique_broker_order_identity.sql", "V27__approved_eod_ownership.sql");
    private static final List<Integer> VERSIONS = List.of(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 27);
    private static final List<String> DORMANT_ATTRIBUTES = List.of(
            "NOLOGIN", "NOINHERIT", "NOSUPERUSER", "NOCREATEDB", "NOCREATEROLE", "NOREPLICATION", "NOBYPASSRLS");
    private static final List<String> HBA = List.of(
            "host postgres eod_ownership_v27_bootstrap 127.0.0.1/32 scram-sha-256",
            "host eod_ownership_v27_baseline eod_ownership_v27_bootstrap 127.0.0.1/32 scram-sha-256",
            "host all all 0.0.0.0/0 reject",
            "host all all ::/0 reject");
    private static final List<String> WRITABLE_SETUP = List.of(
            "SET SESSION default_transaction_read_only=off", "SET SESSION statement_timeout='30s'",
            "SET SESSION lock_timeout='5s'");
    private static final String ADMIN_TARGET = """
            SELECT control.system_identifier::text = ?
              AND replace(current_setting('data_directory'), chr(92), '/') = ?
              AND current_setting('server_version_num')::integer / 10000 = 18
              AND inet_server_port() = 55446 AND host(inet_server_addr()) = '127.0.0.1'
              AND host(inet_client_addr()) = '127.0.0.1'
              AND current_database() = ? AND session_user = 'eod_ownership_v27_bootstrap' AND current_user = session_user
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
    private static final String NAMES_FREE = """
            SELECT NOT EXISTS (SELECT FROM pg_catalog.pg_database WHERE datname NOT IN ('postgres','template0','template1'))
              AND NOT EXISTS (SELECT FROM pg_catalog.pg_roles WHERE rolname NOT LIKE 'pg\\_%'
                AND rolname <> 'eod_ownership_v27_bootstrap')
            """;
    private static final String DORMANT_ROLES = """
            WITH scope_roles AS (
                SELECT * FROM pg_catalog.pg_roles WHERE rolname IN
                  ('eod_ownership_v27_owner','eod_ownership_v27_producer','eod_ownership_v27_reader')
            )
            SELECT count(*) = 3 AND bool_and(NOT rolcanlogin AND NOT rolinherit AND NOT rolsuper
                AND NOT rolcreatedb AND NOT rolcreaterole AND NOT rolreplication AND NOT rolbypassrls
                AND NOT has_parameter_privilege(oid, 'session_replication_role', 'SET'))
              AND NOT EXISTS (SELECT FROM pg_catalog.pg_auth_members m JOIN scope_roles r
                ON r.oid = m.member OR r.oid = m.roleid)
            FROM scope_roles
            """;
    private static final String DATABASE_SCOPE = """
            WITH runtime_roles AS (
                SELECT oid FROM pg_catalog.pg_roles WHERE rolname IN ('eod_ownership_v27_producer','eod_ownership_v27_reader')
            )
            SELECT db.datallowconn AND NOT db.datistemplate AND pg_encoding_to_char(db.encoding)='UTF8'
              AND db.datdba=owner.oid AND (SELECT count(*) = 2 FROM runtime_roles)
              AND EXISTS (
                SELECT FROM pg_catalog.pg_db_role_setting settings
                WHERE settings.setdatabase = db.oid AND settings.setrole = 0
                  AND 'default_transaction_read_only=on' = ANY(settings.setconfig)
              )
              AND NOT EXISTS (
                SELECT FROM runtime_roles runtime
                WHERE NOT has_database_privilege(runtime.oid,db.oid,'CONNECT')
                  OR has_database_privilege(runtime.oid,db.oid,'CREATE,TEMPORARY,CONNECT WITH GRANT OPTION')
                  OR NOT EXISTS (
                    SELECT FROM aclexplode(db.datacl) acl
                    WHERE acl.grantee = runtime.oid AND acl.grantor = owner.oid
                      AND acl.privilege_type = 'CONNECT' AND NOT acl.is_grantable
                  )
              )
              AND NOT EXISTS (
                SELECT FROM aclexplode(coalesce(db.datacl, acldefault('d', db.datdba))) acl
                WHERE acl.grantee <> owner.oid AND (acl.grantee NOT IN (SELECT oid FROM runtime_roles) OR acl.grantor <> owner.oid
                  OR acl.privilege_type <> 'CONNECT' OR acl.is_grantable)
              )
            FROM pg_catalog.pg_database db, pg_catalog.pg_roles owner
            WHERE db.datname='eod_ownership_v27_baseline' AND owner.rolname='eod_ownership_v27_owner'
            """;
    private static final String EMPTY_BASELINE = """
            SELECT to_regnamespace('public') IS NOT NULL
              AND NOT EXISTS (
                SELECT FROM pg_catalog.pg_namespace WHERE nspname !~ '^pg_' AND nspname NOT IN ('public','information_schema')
              )
              AND NOT EXISTS (SELECT FROM pg_catalog.pg_class WHERE relnamespace='public'::regnamespace)
              AND NOT EXISTS (SELECT FROM pg_catalog.pg_proc WHERE pronamespace='public'::regnamespace)
              AND NOT EXISTS (SELECT FROM pg_catalog.pg_extension WHERE extname <> 'plpgsql')
            """;
    private static final String OWNER_SESSION = """
            SELECT current_user='eod_ownership_v27_owner' AND session_user='eod_ownership_v27_bootstrap'
              AND current_database()='eod_ownership_v27_baseline' AND NOT current_setting('transaction_read_only')::boolean
            """;
    private static final String FAILURE = "EOD_OWNERSHIP_V27_BASELINE_SCOPE";

    public static void main(String[] args) {
        String stage = "ARGUMENTS";
        char[] password = null;
        int exit = 0;
        try {
            boolean execute = args.length == 3 && "Execute".equals(args[0])
                    && args[2].matches("[1-9][0-9]{18,19}");
            require(execute || (args.length == 2 && "Verify".equals(args[0])));
            stage = "SEALED_INPUTS";
            Packet packet = verify(Path.of(args[1]));
            if (!execute) {
                require(Files.notExists(Path.of(packet.directory()).getParent(), LinkOption.NOFOLLOW_LINKS));
                System.out.println("EOD_OWNERSHIP_V27_BASELINE_55446_JAVA_OFFLINE_VERIFIED");
                return;
            }
            stage = "OWNER_CONSOLE";
            var console = System.console();
            require(console != null);
            password = console.readPassword("Enter the 55446 bootstrap administrator password (hidden): ");
            require(password != null && password.length >= 20 && password.length <= 128);
            stage = "OWNER_PROVISION";
            new Provisioning(packet, args[2], password).run();
            System.out.println("EOD_OWNERSHIP_V27_BASELINE_55446_OWNER_VERIFIED BaselineReadbackSQLSHA256="
                    + packet.verifySqlHash());
        } catch (Exception failure) {
            System.out.println("EOD_OWNERSHIP_V27_BASELINE_55446_JAVA_STOPPED Stage=" + stage);
            exit = 2;
        } finally {
            if (password != null) Arrays.fill(password, '\0');
        }
        if (exit != 0) System.exit(exit);
    }

    private record Migration(String filename, int version, int checksum) {
        boolean pending(MigrationInfo entry) {
            return entry.getVersion() != null && Integer.toString(version).equals(entry.getVersion().getVersion())
                    && "SQL".equals(entry.getType().name()) && filename.equals(entry.getScript())
                    && Integer.valueOf(checksum).equals(entry.getChecksum()) && entry.getState() == MigrationState.PENDING;
        }
    }

    private record Packet(Path root, String directory, String hbaHash, String identHash, List<Migration> migrations, Properties flyway,
                          List<List<String>> steps, String verifySql, String verifySqlHash) {}

    private static Packet verify(Path supplied) throws Exception {
        Path root = supplied.toAbsolutePath().normalize();
        require(root.getRoot() != null && root.getRoot().toString().matches("[A-Za-z]:\\\\")
                && root.getFileName() != null && PACKET_NAME.equals(root.getFileName().toString())
                && Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS) && ROOT_NAMES.equals(names(root)));
        for (Path parent = root; parent != null; parent = parent.getParent()) {
            require(Files.isDirectory(parent, LinkOption.NOFOLLOW_LINKS) && !isLink(parent));
        }
        byte[] manifestBytes = read(root.resolve("manifest.json"));
        require(MANIFEST_SHA256.equals(sha256(manifestBytes)));
        var mapper = new ObjectMapper().enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
                .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
        var manifest = mapper.readTree(manifestBytes);
        require("EodOwnershipV27BaselineManifest/v1".equals(manifest.path("format").asText()));
        var hashes = manifest.path("files");
        require(hashes.isObject() && hashes.size() == 18);
        var migrations = root.resolve("migrations");
        require(Files.isDirectory(migrations, LinkOption.NOFOLLOW_LINKS) && !isLink(migrations)
                && names(migrations).equals(Set.copyOf(MIGRATION_NAMES)));
        var expected = new HashSet<>(ROOT_NAMES);
        expected.remove("manifest.json");
        expected.remove("migrations");
        MIGRATION_NAMES.forEach(name -> expected.add("migrations/" + name));
        Map<String, byte[]> files = new HashMap<>();
        for (var name : expected) {
            byte[] bytes = read(root.resolve(name));
            require(sha256(bytes).equals(hashes.path(name).asText()));
            files.put(name, bytes);
        }
        var target = mapper.readTree(files.get("target.json"));
        String directory = verifyTarget(target);
        var rolePlan = mapper.readTree(files.get("role-plan.json"));
        var steps = verifyRoles(rolePlan);
        require(HBA.equals(text(files, "pg_hba.conf").lines().toList()) && files.get("pg_ident.conf").length == 0);
        var inventory = verifyInventory(migrations, files, hashes);
        var flyway = flywayProperties(migrations, files);
        return new Packet(root, directory, hashes.path("pg_hba.conf").asText(), hashes.path("pg_ident.conf").asText(),
                inventory, flyway, steps,
                text(files, "verify-baseline.sql"), hashes.path("verify-baseline.sql").asText());
    }

    private static String verifyTarget(JsonNode target) throws SQLException {
        String directory = target.path("dataDirectory").asText();
        Path expected = Path.of(System.getProperty("user.home"), "AppData", "Local", "KiteEodOwnershipV27Baseline-01", "data");
        require("EodOwnershipV27BaselineTarget/v1".equals(target.path("format").asText())
                && HOST.equals(target.path("host").asText()) && target.path("port").asInt() == PORT
                && target.path("serverMajor").asInt() == 18 && Path.of(directory).equals(expected)
                && DATABASE.equals(target.path("database").asText()) && ADMIN.equals(target.path("administrator").asText())
                && OWNER.equals(target.path("owner").asText()) && PRODUCER.equals(target.path("producer").asText())
                && READER.equals(target.path("reader").asText())
                && target.path("systemIdentifier").isNull()
                && target.path("dataChecksumsRequired").asBoolean() && target.path("defaultTransactionReadOnly").asBoolean()
                && target.path("runtimeInitiallyNoLogin").asBoolean()
                && "CONNECT".equals(target.path("runtimeInitialDatabasePrivilege").asText())
                && target.path("runtimeInitialSchemaOrObjectPrivileges").isArray()
                && target.path("runtimeInitialSchemaOrObjectPrivileges").isEmpty()
                && jsonStrings(target.path("dormantRoleAttributes")).equals(DORMANT_ATTRIBUTES)
                && !target.path("clusterInitialized").asBoolean(true)
                && !target.path("effectiveDatabaseRolesVerified").asBoolean(true)
                && !target.path("initAuthorized").asBoolean(true)
                && !target.path("startupAuthorized").asBoolean(true)
                && !target.path("roleActivationAuthorized").asBoolean(true)
                && "pg_hba.conf".equals(target.path("hbaFileRelativeToPacket").asText())
                && "pg_ident.conf".equals(target.path("identFileRelativeToPacket").asText())
                && "migrations".equals(target.path("flywayLocationRelativeToPacket").asText())
                && "public.flyway_schema_history".equals(target.path("historyTable").asText())
                && !target.path("grantCommissioningAuthorized").asBoolean(true)
                && !target.path("flywayOutOfOrder").asBoolean(true)
                && !target.path("flywayBaselineOnMigrate").asBoolean(true)
                && target.path("flywayGroup").asBoolean() && target.path("flywayCleanDisabled").asBoolean()
                && "27".equals(target.path("flywayTarget").asText()));
        var versions = target.path("migrationVersions");
        require(versions.isArray() && versions.size() == VERSIONS.size());
        for (int i = 0; i < versions.size(); i++) require(versions.get(i).asInt() == VERSIONS.get(i));
        return directory;
    }

    private static List<List<String>> verifyRoles(JsonNode plan) throws SQLException {
        require("offline-plan".equals(plan.path("status").asText())
                && HOST.equals(plan.path("host").asText()) && plan.path("port").asInt() == PORT
                && BOOTSTRAP_DATABASE.equals(plan.path("bootstrapDatabase").asText())
                && DATABASE.equals(plan.path("database").asText())
                && ADMIN.equals(plan.path("bootstrapAdministrator").asText())
                && OWNER.equals(plan.path("owner").asText()) && PRODUCER.equals(plan.path("producer").asText())
                && READER.equals(plan.path("reader").asText())
                && !plan.path("initAuthorized").asBoolean(true) && !plan.path("startupAuthorized").asBoolean(true)
                && !plan.path("roleActivationAuthorized").asBoolean(true));
        var policy = plan.path("sessionPolicy");
        require(policy.path("defaultTransactionReadOnly").asBoolean()
                && policy.path("readbackRequiresFreshReadOnlySession").asBoolean()
                && jsonStrings(policy.path("guardedWritableSessionSetup")).equals(WRITABLE_SETUP));
        var steps = plan.path("steps");
        require(steps.isArray() && steps.size() == 6);
        List<String> transactions = List.of("single", "autocommit", "single", "single", "session", "single");
        var attributes = String.join(" ", DORMANT_ATTRIBUTES);
        List<List<String>> expected = List.of(
                List.of("CREATE ROLE " + OWNER + " " + attributes, "CREATE ROLE " + PRODUCER + " " + attributes,
                        "CREATE ROLE " + READER + " " + attributes),
                List.of("CREATE DATABASE " + DATABASE + " WITH OWNER " + OWNER
                        + " TEMPLATE template0 ENCODING 'UTF8' ALLOW_CONNECTIONS false"),
                List.of("REVOKE ALL PRIVILEGES ON DATABASE " + DATABASE + " FROM PUBLIC", "SET LOCAL ROLE " + OWNER,
                        "GRANT CONNECT ON DATABASE " + DATABASE + " TO " + PRODUCER,
                        "GRANT CONNECT ON DATABASE " + DATABASE + " TO " + READER, "RESET ROLE",
                        "ALTER DATABASE " + DATABASE + " SET default_transaction_read_only TO on",
                        "ALTER DATABASE " + DATABASE + " WITH ALLOW_CONNECTIONS true"),
                List.of("ALTER SCHEMA public OWNER TO " + OWNER, "REVOKE ALL PRIVILEGES ON SCHEMA public FROM PUBLIC"),
                List.of("SET ROLE " + OWNER),
                List.of("REVOKE ALL PRIVILEGES ON SCHEMA trading FROM PUBLIC",
                        "REVOKE ALL PRIVILEGES ON FUNCTION trading.eod_approved_ownership_append_only() FROM PUBLIC"));
        List<List<String>> statements = new ArrayList<>();
        for (int i = 0; i < steps.size(); i++) {
            var step = steps.get(i);
            require((i < 3 ? BOOTSTRAP_DATABASE : DATABASE).equals(step.path("database").asText())
                    && ADMIN.equals(step.path("sessionUser").asText())
                    && transactions.get(i).equals(step.path("transaction").asText())
                    && (i < 5 ? ADMIN : OWNER).equals(step.path("activeRole").asText()));
            var command = jsonStrings(step.path("statements"));
            require(command.equals(expected.get(i)));
            statements.add(command);
        }
        return List.copyOf(statements);
    }

    private static List<Migration> verifyInventory(Path migrations, Map<String, byte[]> files, JsonNode hashes)
            throws SQLException {
        List<String> rows = text(files, "migration-inputs.csv").lines().toList();
        require(rows.size() == VERSIONS.size() + 1
                && "version,path,sha256,flywayChecksum".equals(rows.getFirst()));
        var location = new Location("filesystem:" + migrations.toString().replace('\\', '/'));
        List<Migration> inventory = new ArrayList<>();
        for (int i = 0; i < VERSIONS.size(); i++) {
            var row = rows.get(i + 1).split(",", -1);
            String filename = MIGRATION_NAMES.get(i);
            int version = VERSIONS.get(i);
            String path = "migrations/" + filename;
            require(row.length == 4 && Integer.toString(version).equals(row[0]) && path.equals(row[1])
                    && hashes.path(path).asText().equals(row[2]));
            var resource = new FileSystemResource(location, migrations.resolve(filename).toString(),
                    StandardCharsets.UTF_8, false);
            int checksum = ChecksumCalculator.calculate(resource);
            require(Integer.toString(checksum).equals(row[3]));
            inventory.add(new Migration(filename, version, checksum));
        }
        return List.copyOf(inventory);
    }

    private static Properties flywayProperties(Path migrations, Map<String, byte[]> files) throws Exception {
        var props = new Properties();
        props.load(new StringReader(text(files, "flyway.conf")));
        var expected = Map.ofEntries(
                Map.entry("flyway.locations", "filesystem:migrations"), Map.entry("flyway.defaultSchema", "public"),
                Map.entry("flyway.schemas", "public"), Map.entry("flyway.table", "flyway_schema_history"),
                Map.entry("flyway.target", "27"), Map.entry("flyway.createSchemas", "false"),
                Map.entry("flyway.baselineOnMigrate", "false"), Map.entry("flyway.outOfOrder", "false"),
                Map.entry("flyway.validateOnMigrate", "true"), Map.entry("flyway.validateMigrationNaming", "true"),
                Map.entry("flyway.skipDefaultCallbacks", "true"), Map.entry("flyway.failOnMissingLocations", "true"),
                Map.entry("flyway.executeInTransaction", "true"), Map.entry("flyway.group", "true"),
                Map.entry("flyway.mixed", "false"), Map.entry("flyway.cleanDisabled", "true"),
                Map.entry("flyway.lockRetryCount", "0"));
        require(props.equals(expected));
        props.setProperty("flyway.locations", "filesystem:" + migrations.toString().replace('\\', '/'));
        props.setProperty("flyway.connectRetries", "0");
        return props;
    }

    private static final class Provisioning {
        private final Packet packet;
        private final String systemId;
        private final PGSimpleDataSource bootstrap = adminSource(BOOTSTRAP_DATABASE);
        private final PGSimpleDataSource database = adminSource(DATABASE);

        Provisioning(Packet packet, String systemId, char[] chars) {
            this.packet = packet;
            this.systemId = systemId;
            String password = new String(chars);
            Arrays.fill(chars, '\0');
            bootstrap.setPassword(password);
            database.setPassword(password);
        }

        void run() throws Exception {
            try (var admin = guardedAdmin(bootstrap, BOOTSTRAP_DATABASE)) {
                require(yes(admin, "SELECT pg_try_advisory_lock(837127500046::bigint)") && yes(admin, NAMES_FREE));
                verify(packet.root());
                enableWrites(admin);
                transaction(admin, () -> {
                    execute(admin, packet.steps().get(0));
                    require(yes(admin, DORMANT_ROLES));
                });
                execute(admin, packet.steps().get(1));
                transaction(admin, () -> {
                    execute(admin, packet.steps().get(2));
                    require(yes(admin, DATABASE_SCOPE) && yes(admin, DORMANT_ROLES));
                });
                try (var fresh = guardedAdmin(database, DATABASE)) {
                    require(yes(fresh, DATABASE_SCOPE) && yes(fresh, DORMANT_ROLES) && yes(fresh, EMPTY_BASELINE));
                    enableWrites(fresh);
                    transaction(fresh, () -> execute(fresh, packet.steps().get(3)));
                }
                var flyway = Flyway.configure().configuration(packet.flyway()).dataSource(new OwnerSource()).load();
                var pending = flyway.info().all();
                require(pending.length == packet.migrations().size());
                for (int i = 0; i < pending.length; i++) require(packet.migrations().get(i).pending(pending[i]));
                verify(packet.root());
                require(flyway.migrate().migrationsExecuted == packet.migrations().size());
                flyway.validate();
                try (var owner = ownerConnection()) {
                    transaction(owner, () -> {
                        require(exactHistory(owner));
                        execute(owner, packet.steps().get(5));
                    });
                }
                verify(packet.root());
                try (var readback = guardedAdmin(database, DATABASE)) {
                    require(yes(readback, packet.verifySql()));
                }
            } finally {
                bootstrap.setPassword(null);
                database.setPassword(null);
            }
        }

        private Connection guardedAdmin(PGSimpleDataSource source, String name) throws SQLException {
            var connection = source.getConnection();
            try {
                require(connection.getAutoCommit());
                connection.setReadOnly(true);
                require(yes(connection, ADMIN_TARGET, systemId, packet.directory(), name, packet.hbaHash(), packet.identHash()));
                return connection;
            } catch (SQLException | RuntimeException failure) {
                closeOnFailure(connection, failure);
                throw failure;
            }
        }

        private Connection ownerConnection() throws SQLException {
            var connection = guardedAdmin(database, DATABASE);
            try {
                require(yes(connection, DORMANT_ROLES) && yes(connection, DATABASE_SCOPE));
                enableWrites(connection);
                execute(connection, packet.steps().get(4));
                require(yes(connection, OWNER_SESSION));
                return connection;
            } catch (SQLException | RuntimeException failure) {
                closeOnFailure(connection, failure);
                throw failure;
            }
        }

        private boolean exactHistory(Connection connection) throws SQLException {
            try (var statement = connection.createStatement()) {
                statement.setQueryTimeout(5);
                try (var rows = statement.executeQuery("""
                        SELECT installed_rank, version, type, script, checksum, success
                        FROM public.flyway_schema_history ORDER BY installed_rank
                        """)) {
                    int rank = 0;
                    for (var migration : packet.migrations()) {
                        if (!rows.next() || rows.getInt("installed_rank") != ++rank
                                || !Integer.toString(migration.version()).equals(rows.getString("version"))
                                || !"SQL".equals(rows.getString("type"))
                                || !migration.filename().equals(rows.getString("script"))
                                || !Integer.valueOf(migration.checksum()).equals(rows.getObject("checksum", Integer.class))
                                || !rows.getBoolean("success")) return false;
                    }
                    return !rows.next();
                }
            }
        }

        private final class OwnerSource extends PGSimpleDataSource {
            @Override public Connection getConnection() throws SQLException {
                return ownerConnection();
            }

            @Override public Connection getConnection(String user, String password) throws SQLException {
                throw new SQLException(FAILURE);
            }
        }
    }

    private static PGSimpleDataSource adminSource(String name) {
        var source = new PGSimpleDataSource();
        source.setServerNames(new String[] {HOST});
        source.setPortNumbers(new int[] {PORT});
        source.setDatabaseName(name);
        source.setUser(ADMIN);
        source.setConnectTimeout(5);
        source.setSocketTimeout(35);
        source.setSslMode("disable");
        source.setApplicationName("eod-ownership-v27-baseline-owner");
        source.setOptions("-c TimeZone=UTC -c statement_timeout=30000 -c lock_timeout=5000"
                + " -c idle_in_transaction_session_timeout=60000 -c search_path=pg_catalog,public");
        return source;
    }

    private static void enableWrites(Connection connection) throws SQLException {
        require(connection.getAutoCommit());
        connection.setReadOnly(false);
        execute(connection, WRITABLE_SETUP);
    }

    @FunctionalInterface
    private interface Work {
        void perform() throws SQLException;
    }

    private static void transaction(Connection connection, Work work) throws SQLException {
        connection.setAutoCommit(false);
        try {
            work.perform();
            connection.commit();
        } catch (SQLException | RuntimeException failure) {
            try {
                connection.rollback();
            } catch (SQLException rollbackFailure) {
                failure.addSuppressed(rollbackFailure);
            }
            throw failure;
        }
        connection.setAutoCommit(true);
    }

    private static void execute(Connection connection, List<String> sql) throws SQLException {
        try (var statement = connection.createStatement()) {
            statement.setQueryTimeout(30);
            for (String command : sql) statement.execute(command);
        }
    }

    private static boolean yes(Connection connection, String sql, Object... args) throws SQLException {
        try (var statement = connection.prepareStatement(sql)) {
            statement.setQueryTimeout(5);
            for (int i = 0; i < args.length; i++) statement.setObject(i + 1, args[i]);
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

    private static List<String> jsonStrings(JsonNode array) throws SQLException {
        require(array.isArray());
        List<String> result = new ArrayList<>();
        for (var item : array) {
            require(item.isTextual());
            result.add(item.asText());
        }
        return List.copyOf(result);
    }

    private static Set<String> names(Path directory) throws IOException {
        try (var members = Files.list(directory)) {
            return members.map(path -> path.getFileName().toString()).collect(Collectors.toSet());
        }
    }

    private static boolean isLink(Path path) throws IOException {
        var attributes = Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        return attributes.isSymbolicLink() || attributes.isOther();
    }

    private static byte[] read(Path file) throws IOException, SQLException {
        require(Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) && !isLink(file));
        return Files.readAllBytes(file);
    }

    private static String sha256(byte[] input) throws NoSuchAlgorithmException {
        return HexFormat.of().withUpperCase().formatHex(MessageDigest.getInstance("SHA-256").digest(input));
    }

    private static String text(Map<String, byte[]> files, String name) {
        return new String(files.get(name), StandardCharsets.UTF_8);
    }

    private static void require(boolean verified) throws SQLException {
        if (!verified) throw new SQLException(FAILURE);
    }
}
