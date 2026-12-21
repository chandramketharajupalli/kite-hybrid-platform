import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kitehybrid.platform.operator.infrastructure.PostgresEodOwnershipGrantProvisioner;
import com.kitehybrid.platform.operator.infrastructure.PostgresEodOwnershipGrantProvisioner.Scope;
import java.io.IOError;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.Collectors;
import org.flywaydb.core.api.Location;
import org.flywaydb.core.internal.resolver.ChecksumCalculator;
import org.flywaydb.core.internal.resource.filesystem.FileSystemResource;
import org.postgresql.ds.PGSimpleDataSource;
import org.postgresql.util.PasswordUtil;

/** Single-target admission of the two commissioned V27 roles. Verify is entirely offline. */
class EodOwnershipV27RuntimeAdmissionOwner55446 {
    private static final String MARKER = "EOD_OWNERSHIP_V27_ADMISSION_55446";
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
    private static final String GRANT_SEAL = "16C0FA48BDAECE84796241CA7D2F348609C15549E4A4D4E6D5B57F0F9E8C5B79";
    private static final String GRANT_BEGIN = "1BA854BEB199624942C3F52EE8D43E8709DE596C928ABF4A5836052837208932";
    private static final String GRANT_EXIT = "48808832FDB9E4AA47C2A333277D8E2E519E8B98F1F53F75602ED2C05F8E2908";
    private static final String PROVISIONER_JAR = "eod-ownership-v27-grants.jar";
    private static final String PROVISIONER_SHA = "06FF658E89C4EC0D7877AA6D5FAA694F03C5548EFA4007360D0152CA03224C6E";
    private static final List<HbaRule> ADMISSION_HBA = List.of(
            new HbaRule("postgres", ADMIN, HOST, "255.255.255.255", "scram-sha-256"),
            new HbaRule(DATABASE, ADMIN, HOST, "255.255.255.255", "scram-sha-256"),
            new HbaRule(DATABASE, PRODUCER, HOST, "255.255.255.255", "scram-sha-256"),
            new HbaRule(DATABASE, READER, HOST, "255.255.255.255", "scram-sha-256"),
            new HbaRule("all", "all", "0.0.0.0", "0.0.0.0", "reject"),
            new HbaRule("all", "all", "::", "::", "reject"));

    private static final String ADMIN_TARGET = """
            SELECT control.system_identifier::text = ?
              AND replace(current_setting('data_directory'), chr(92), '/') = ?
              AND lower(replace(current_setting('hba_file'), chr(92), '/')) = ?
              AND current_setting('server_version_num')::integer / 10000 = 18
              AND inet_server_port() = 55446 AND host(inet_server_addr()) = '127.0.0.1'
              AND host(inet_client_addr()) = '127.0.0.1'
              AND current_setting('listen_addresses') = '127.0.0.1'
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
    private static final String ROLE_SCOPE = """
            WITH roles AS (
                SELECT * FROM pg_catalog.pg_authid WHERE rolname IN
                  ('eod_ownership_v27_owner', 'eod_ownership_v27_producer', 'eod_ownership_v27_reader')
            ), runtime AS (
                SELECT * FROM roles WHERE rolname <> 'eod_ownership_v27_owner'
            )
            SELECT db.datdba = owner.oid AND db.datallowconn AND NOT db.datistemplate
              AND NOT owner.rolcanlogin AND owner.rolpassword IS NULL
              AND (SELECT count(*) = 2 AND bool_and(rolcanlogin = ? AND
                   CASE WHEN rolcanlogin THEN coalesce(rolpassword ~ ?, false) ELSE rolpassword IS NULL END)
                   FROM runtime)
              AND (SELECT bool_and(NOT rolinherit AND NOT rolsuper AND NOT rolcreatedb AND NOT rolcreaterole
                   AND NOT rolreplication AND NOT rolbypassrls AND rolconnlimit = -1 AND rolvaliduntil IS NULL)
                   FROM roles)
              AND NOT EXISTS (SELECT FROM pg_catalog.pg_auth_members m JOIN roles r ON r.oid IN (m.member, m.roleid))
              AND NOT EXISTS (SELECT FROM pg_catalog.pg_db_role_setting s JOIN roles r ON s.setrole = r.oid)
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
    // Compare catalog privileges and ownership before, within, and after the login-only transaction.
    private static final String ACL_FINGERPRINT = """
            WITH schemas AS (SELECT oid,nspowner,nspacl FROM pg_catalog.pg_namespace
                            WHERE nspname !~ '^pg_' AND nspname <> 'information_schema'),
                 relations AS (SELECT oid,relowner,relacl FROM pg_catalog.pg_class
                               WHERE relnamespace IN (SELECT oid FROM schemas))
            SELECT encode(sha256(convert_to(jsonb_build_array(
              (SELECT jsonb_agg(jsonb_build_array(oid,datdba,datacl) ORDER BY oid) FROM pg_catalog.pg_database),
              (SELECT jsonb_agg(to_jsonb(s) ORDER BY oid) FROM schemas s),
              (SELECT jsonb_agg(to_jsonb(r) ORDER BY oid) FROM relations r),
              (SELECT jsonb_agg(jsonb_build_array(attrelid,attnum,attacl) ORDER BY attrelid,attnum)
                 FROM pg_catalog.pg_attribute WHERE attrelid IN (SELECT oid FROM relations) AND attnum > 0),
              (SELECT jsonb_agg(jsonb_build_array(oid,proowner,proacl) ORDER BY oid)
                 FROM pg_catalog.pg_proc WHERE pronamespace IN (SELECT oid FROM schemas)),
              (SELECT jsonb_agg(to_jsonb(a) ORDER BY oid) FROM pg_catalog.pg_default_acl a)
            )::text, 'UTF8')), 'hex')
            """;
    private static final String HBA_RULES = """
            SELECT rule_number, file_name, line_number, type, array_to_string(database, ','),
                   array_to_string(user_name, ','), address, netmask, auth_method, cardinality(options), error
            FROM pg_catalog.pg_hba_file_rules ORDER BY rule_number NULLS LAST, line_number
            """;
    private static final List<String> PRIVATE_SETTINGS = List.of(
            "SET LOCAL track_activities=off", "SET LOCAL log_statement='none'",
            "SET LOCAL log_min_error_statement='panic'", "SET LOCAL log_min_duration_statement=-1",
            "SET LOCAL log_min_duration_sample=-1", "SET LOCAL log_statement_sample_rate=0",
            "SET LOCAL log_transaction_sample_rate=0", "SET LOCAL log_duration=off");
    private static final String PRIVATE_STATEMENT = """
            SELECT session_user = 'eod_ownership_v27_bootstrap' AND current_user = session_user
              AND current_setting('transaction_read_only') = 'off'
              AND current_setting('session_replication_role') = 'origin'
              AND current_setting('track_activities') = 'off'
              AND current_setting('log_statement') = 'none'
              AND current_setting('log_min_error_statement') = 'panic'
              AND current_setting('log_min_duration_statement') = '-1'
              AND current_setting('log_min_duration_sample') = '-1'
              AND current_setting('log_statement_sample_rate')::numeric = 0
              AND current_setting('log_transaction_sample_rate')::numeric = 0
              AND current_setting('log_duration') = 'off'
              AND current_setting('shared_preload_libraries') = ''
              AND current_setting('session_preload_libraries') = ''
              AND current_setting('local_preload_libraries') = ''
            """;
    private static final String RUNTIME_TARGET = """
            SELECT pg_postmaster_start_time()::text = ?
              AND current_setting('server_version_num')::integer / 10000 = 18
              AND inet_server_port() = 55446 AND host(inet_server_addr()) = '127.0.0.1'
              AND host(inet_client_addr()) = '127.0.0.1'
              AND current_database() = 'eod_ownership_v27_baseline'
              AND session_user::text = ? AND current_user = session_user
              AND NOT pg_is_in_recovery() AND current_setting('session_replication_role') = 'origin'
              AND current_setting('default_transaction_read_only') = 'on'
              AND current_setting('transaction_read_only') = 'on'
            """;
    private static final String SCRAM_VERIFIER =
            "^SCRAM-SHA-256\\$4096:[A-Za-z0-9+/]{22}==\\$[A-Za-z0-9+/]{43}=:[A-Za-z0-9+/]{43}=$";

    public static void main(String[] args) {
        String stage = "ARGUMENTS";
        Admission admission = null;
        try {
            require(args.length == 4 && ("Verify".equals(args[0]) || "Execute".equals(args[0])));
            stage = "SEALED_INPUTS";
            var hba = AdmissionHba.open(Path.of(args[3]));
            var baseline = readBaseline(Path.of(args[1]));
            verifyGrantBinding(Path.of(args[2]), hba.path().getParent());
            if ("Verify".equals(args[0])) {
                System.out.println(MARKER + "_JAVA_OFFLINE_VERIFIED");
                return;
            }
            stage = "OWNER_CONSOLE";
            var console = System.console();
            try (var credentials = readCredentials(console == null ? null : console::readPassword)) {
                Logger.getLogger("org.postgresql").setLevel(Level.OFF);
                admission = new Admission(baseline, hba);
                admission.run(credentials);
            }
            System.out.println(MARKER + "_OWNER_VERIFIED");
            return;
        } catch (CredentialFailure failure) {
            System.out.println(MARKER + "_JAVA_STOPPED Stage=" + stage + " Code=" + failure.getMessage());
        } catch (Exception failure) {
            System.out.println(MARKER + "_JAVA_STOPPED Stage=" + (admission == null ? stage : admission.stage));
        }
        System.exit(2);
    }

    @FunctionalInterface
    interface PasswordReader {
        char[] readPassword(String prompt);
    }

    record Credentials(char[] administrator, char[] producer, char[] reader) implements AutoCloseable {
        @Override public void close() {
            scrub(administrator);
            scrub(producer);
            scrub(reader);
        }
    }

    static final class CredentialFailure extends Exception {
        CredentialFailure(String code) { super(code); }
    }

    static Credentials readCredentials(PasswordReader reader) throws CredentialFailure {
        if (reader == null) throw new CredentialFailure("CONSOLE_UNAVAILABLE");
        char[] administrator = null;
        char[] producer = null;
        char[] runtimeReader = null;
        boolean success = false;
        try {
            administrator = readPassword(reader, "retained bootstrap administrator", "ADMIN");
            producer = readConfirmed(reader, "producer", "PRODUCER");
            if (Arrays.equals(administrator, producer)) throw new CredentialFailure("PRODUCER_MATCHES_ADMIN");
            runtimeReader = readConfirmed(reader, "reader", "READER");
            if (Arrays.equals(administrator, runtimeReader)) throw new CredentialFailure("READER_MATCHES_ADMIN");
            if (Arrays.equals(producer, runtimeReader)) throw new CredentialFailure("READER_MATCHES_PRODUCER");
            success = true;
            return new Credentials(administrator, producer, runtimeReader);
        } finally {
            if (!success) {
                scrub(administrator);
                scrub(producer);
                scrub(runtimeReader);
            }
        }
    }

    private static char[] readConfirmed(PasswordReader reader, String role, String label) throws CredentialFailure {
        char[] password = readPassword(reader, "new " + role, label);
        char[] confirmation = null;
        boolean success = false;
        try {
            confirmation = readPassword(reader, "new " + role + " confirmation", label + "_CONFIRMATION");
            if (!Arrays.equals(password, confirmation)) throw new CredentialFailure(label + "_CONFIRMATION_MISMATCH");
            success = true;
            return password;
        } finally {
            scrub(confirmation);
            if (!success) scrub(password);
        }
    }

    private static char[] readPassword(PasswordReader reader, String prompt, String label) throws CredentialFailure {
        char[] value;
        try {
            value = reader.readPassword("Enter the 55446 " + prompt + " password (hidden): ");
        } catch (IOError | RuntimeException failure) {
            throw new CredentialFailure(label + "_CONSOLE_IO_ERROR");
        }
        if (value == null) throw new CredentialFailure(label + "_MISSING");
        if (value.length < 20 || value.length > 128) {
            scrub(value);
            throw new CredentialFailure(label + "_LENGTH_INVALID");
        }
        return value;
    }

    private record HbaRule(String database, String role, String address, String mask, String method) {
        String line() {
            String addressSpec = switch (address) {
                case "127.0.0.1" -> "127.0.0.1/32";
                case "0.0.0.0" -> "0.0.0.0/0";
                case "::" -> "::/0";
                default -> throw new IllegalStateException(MARKER + "_HBA_SCOPE");
            };
            return String.join(" ", "host", database, role, addressSpec, method);
        }
    }

    record AdmissionHba(Path path, String digest) {
        static AdmissionHba open(Path supplied) throws Exception {
            Path path = supplied.normalize();
            checkedDirectory(path.getParent());
            require("pg_hba.runtime-admission.conf".equals(path.getFileName().toString()));
            byte[] bytes = read(path);
            var expected = String.join("\n", ADMISSION_HBA.stream().map(HbaRule::line).toList()) + "\n";
            require(Arrays.equals(expected.getBytes(StandardCharsets.UTF_8), bytes));
            return new AdmissionHba(path, EodOwnershipV27RuntimeAdmissionOwner55446.digest(bytes));
        }

        String serverPath() { return path.toString().replace('\\', '/').toLowerCase(Locale.ROOT); }

        void verify() throws Exception { require(equals(open(path))); }

        void verifyActiveRules(Connection connection) throws SQLException {
            try (var query = connection.createStatement()) {
                query.setQueryTimeout(5);
                try (var rows = query.executeQuery(HBA_RULES)) {
                    int line = 0;
                    for (var rule : ADMISSION_HBA) {
                        require(rows.next() && rows.getInt(1) == ++line
                                && serverPath().equals(rows.getString(2).replace('\\', '/').toLowerCase(Locale.ROOT))
                                && rows.getInt(3) == line && "host".equals(rows.getString(4))
                                && rule.database().equals(rows.getString(5)) && rule.role().equals(rows.getString(6))
                                && rule.address().equals(rows.getString(7)) && rule.mask().equals(rows.getString(8))
                                && rule.method().equals(rows.getString(9)) && rows.getInt(10) == 0
                                && rows.getString(11) == null);
                    }
                    require(!rows.next());
                }
            }
        }
    }

    private record Migration(String name, int version, int checksum) {}

    private record Baseline(String directory, String identHash, List<Migration> migrations) {}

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
        return new Baseline(directory, hashes.path("pg_ident.conf").asText(), List.copyOf(inventory));
    }


    private static void verifyGrantBinding(Path supplied, Path packet) throws Exception {
        Path root = checkedDirectory(supplied);
        require("v27-g2".equals(root.getFileName().toString()));
        Path execution = checkedDirectory(root.resolve("execution"));
        var mapper = new ObjectMapper().enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
                .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
        byte[] manifest = read(root.resolve("manifest.json"));
        byte[] begin = read(execution.resolve("begin.json"));
        byte[] exit = read(execution.resolve("exit.json"));
        require(GRANT_SEAL.equals(digest(manifest)) && GRANT_BEGIN.equals(digest(begin)) && GRANT_EXIT.equals(digest(exit)));
        var first = mapper.readTree(begin);
        var last = mapper.readTree(exit);
        for (var receipt : List.of(first, last)) {
            require("EodOwnershipV27GrantR2NativeReceipt/v1".equals(receipt.path("Format").asText())
                    && GRANT_SEAL.equals(receipt.path("ManifestSHA256").asText())
                    && BASELINE_SHA.equals(receipt.path("BaselineManifestSHA256").asText())
                    && SYSTEM_ID.equals(receipt.path("SystemIdentifier").asText()) && receipt.path("Port").asInt() == PORT);
        }
        var result = last.path("Detail");
        require("begin.json".equals(first.path("Kind").asText()) && "exit.json".equals(last.path("Kind").asText())
                && first.path("LauncherPID").asInt() > 0 && first.path("LauncherPID").equals(last.path("LauncherPID"))
                && "GRANTS_VERIFIED_CLEAN_STOP".equals(result.path("Outcome").asText())
                && result.path("CleanStop").asBoolean() && result.path("ProtectedPreserved").asBoolean()
                && result.path("ConfigurationPreserved").asBoolean());
        for (var phase : List.of("Start", "Java", "Stop")) {
            var nativeExit = result.path(phase);
            require(nativeExit.path("Calls").asInt() == 1 && nativeExit.path("ExitObserved").asBoolean()
                    && nativeExit.path("ExitCode").asInt(-1) == 0 && !nativeExit.path("TimedOut").asBoolean(true));
        }
        var library = checkedDirectory(packet.resolve("lib")).resolve(PROVISIONER_JAR);
        var origin = Path.of(PostgresEodOwnershipGrantProvisioner.class.getProtectionDomain()
                .getCodeSource().getLocation().toURI()).toAbsolutePath().normalize();
        require(library.equals(origin) && PROVISIONER_SHA.equals(digest(read(library))));
    }

    private static final class Admission {
        private final Baseline baseline;
        private final AdmissionHba hba;
        private final PGSimpleDataSource admin = source(ADMIN);
        private String stage = "DORMANT_PREFLIGHT";

        Admission(Baseline baseline, AdmissionHba hba) {
            this.baseline = baseline;
            this.hba = hba;
        }

        void run(Credentials credentials) throws Exception {
            try {
                admin.setPassword(new String(credentials.administrator()));
                scrub(credentials.administrator());
                try (var guard = guardedAdmin()) {
                    require(yes(guard, "SELECT pg_try_advisory_lock(837127500046::bigint)"));
                    String postmaster = scalar(guard, "SELECT pg_postmaster_start_time()::text");
                    stage = "ROLE_LOGIN_TRANSACTION";
                    String grants = admit(postmaster, credentials);
                    stage = "PRODUCER_SCRAM_READBACK";
                    verifyLogin(postmaster, PRODUCER, credentials.producer());
                    stage = "READER_SCRAM_READBACK";
                    verifyLogin(postmaster, READER, credentials.reader());
                    stage = "FINAL_OWNER_READBACK";
                    try (var after = guardedAdmin()) {
                        after.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
                        after.setAutoCommit(false);
                        require(postmaster.equals(scalar(after, "SELECT pg_postmaster_start_time()::text"))
                                && yes(after, ROLE_SCOPE, true, SCRAM_VERIFIER) && exactHistory(after, baseline.migrations())
                                && grants.equals(scalar(after, ACL_FINGERPRINT)));
                        after.rollback();
                    }
                    hba.verify();
                }
            } finally {
                admin.setPassword(null);
            }
        }

        private Connection guardedAdmin() throws Exception {
            hba.verify();
            var connection = admin.getConnection();
            try {
                require(connection.getAutoCommit());
                connection.setReadOnly(true);
                require(yes(connection, ADMIN_TARGET, SYSTEM_ID, baseline.directory(), hba.serverPath(),
                        hba.digest(), baseline.identHash()));
                hba.verifyActiveRules(connection);
                return connection;
            } catch (SQLException | RuntimeException failure) {
                closeOnFailure(connection, failure);
                throw failure;
            }
        }

        private String admit(String postmaster, Credentials credentials) throws Exception {
            try (var connection = guardedAdmin()) {
                require(postmaster.equals(scalar(connection, "SELECT pg_postmaster_start_time()::text")));
                connection.setReadOnly(false);
                execute(connection, "SET SESSION default_transaction_read_only=off");
                connection.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
                return inAdmissionTransaction(connection, () -> {
                    for (var command : PRIVATE_SETTINGS) execute(connection, command);
                    require(yes(connection, PRIVATE_STATEMENT) && yes(connection, ROLE_SCOPE, false, SCRAM_VERIFIER)
                            && exactHistory(connection, baseline.migrations()));
                    String grants = scalar(connection, ACL_FINGERPRINT);
                    execute(connection, "SET LOCAL ROLE " + OWNER);
                    require(PostgresEodOwnershipGrantProvisioner.verifyDormant(connection, SCOPE));
                    execute(connection, "SET LOCAL ROLE NONE");
                    hba.verify();
                    hba.verifyActiveRules(connection);
                    require(yes(connection, PRIVATE_STATEMENT));
                    alterLogins(connection, credentials.producer(), credentials.reader());
                    require(yes(connection, ROLE_SCOPE, true, SCRAM_VERIFIER)
                            && exactHistory(connection, baseline.migrations())
                            && grants.equals(scalar(connection, ACL_FINGERPRINT)));
                    return grants;
                });
            }
        }

        private void verifyLogin(String postmaster, String role, char[] password) throws SQLException {
            var roleSource = source(role);
            try {
                roleSource.setPassword(new String(password));
                scrub(password);
                try (var connection = roleSource.getConnection()) {
                    require(connection.getAutoCommit());
                    connection.setReadOnly(true);
                    require(yes(connection, RUNTIME_TARGET, postmaster, role));
                    try (var statement = connection.createStatement()) {
                        statement.setQueryTimeout(5);
                        try (var rows = statement.executeQuery("""
                                SELECT snapshot_id,account_id,session_id,trading_date,calendar_fingerprint,captured_at,
                                       approved_at,owned_entry_count FROM trading.eod_approved_ownership_snapshots WHERE false
                                """)) {
                            require(!rows.next());
                        }
                    }
                }
            } finally {
                roleSource.setPassword(null);
            }
        }
    }

    @FunctionalInterface
    interface AdmissionStep {
        String run() throws Exception;
    }

    static String inAdmissionTransaction(Connection connection, AdmissionStep action) throws Exception {
        require(connection.getAutoCommit() && !connection.isReadOnly());
        connection.setAutoCommit(false);
        try {
            String result = action.run();
            connection.commit();
            return result;
        } catch (Exception failure) {
            try {
                connection.rollback();
            } catch (SQLException rollbackFailure) {
                failure.addSuppressed(rollbackFailure);
            }
            throw failure;
        }
    }

    static void alterLogins(Connection connection, char[] producer, char[] reader) throws SQLException {
        require(!connection.getAutoCommit() && !connection.isReadOnly());
        var producerVerifier = verifier(producer);
        var readerVerifier = verifier(reader);
        execute(connection, "ALTER ROLE " + PRODUCER + " LOGIN PASSWORD '" + producerVerifier + "'");
        execute(connection, "ALTER ROLE " + READER + " LOGIN PASSWORD '" + readerVerifier + "'");
    }

    private static String verifier(char[] password) throws SQLException {
        char[] copy = password.clone();
        try {
            String verifier = PasswordUtil.encodeScramSha256(copy);
            require(verifier.matches(SCRAM_VERIFIER));
            return verifier;
        } finally {
            scrub(copy);
        }
    }

    private static PGSimpleDataSource source(String role) {
        var source = new PGSimpleDataSource();
        source.setServerNames(new String[] {HOST});
        source.setPortNumbers(new int[] {PORT});
        source.setDatabaseName(DATABASE);
        source.setUser(role);
        source.setRequireAuth("scram-sha-256");
        source.setConnectTimeout(5);
        source.setSocketTimeout(35);
        source.setSslMode("disable");
        source.setGssEncMode("disable");
        source.setApplicationName("eod-ownership-v27-runtime-admission");
        source.setOptions("-c TimeZone=UTC -c statement_timeout=30000 -c lock_timeout=5000"
                + " -c idle_in_transaction_session_timeout=60000 -c search_path=pg_catalog,public");
        return source;
    }

    private static String scalar(Connection connection, String sql) throws SQLException {
        try (var query = connection.createStatement()) {
            query.setQueryTimeout(5);
            try (var rows = query.executeQuery(sql)) {
                require(rows.next());
                String value = rows.getString(1);
                require(value != null && !rows.next());
                return value;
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

    private static Path checkedDirectory(Path supplied) throws IOException, SQLException {
        require(supplied != null && supplied.isAbsolute());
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

    private static void scrub(char[] value) {
        if (value != null) Arrays.fill(value, '\0');
    }

    private static void require(boolean condition) throws SQLException {
        if (!condition) throw new SQLException(MARKER + "_SCOPE");
    }
}
