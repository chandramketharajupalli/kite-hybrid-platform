import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.PrintStream;
import java.lang.reflect.InvocationTargetException;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Arrays;
import java.util.Base64;
import java.util.Properties;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Owner-invoked setup for the existing local cluster. Compile with the JDK only;
 * PostgreSQL JDBC 42.7.11 must be on the runtime classpath.
 *
 * Usage: LocalApplicationDatabase inspect|prepare|verify
 * Redirected stdin: Base64(UTF-8(admin password)), newline,
 * Base64(UTF-8(runtime password)), newline, EOF. The second line may be empty
 * for inspect. No credentials are accepted in arguments or environment variables.
 * Stdout is exactly one JSON result. Failures intentionally omit exception text.
 *
 * prepare creates missing, restricted application resources, never resets an
 * existing role's password, never migrates a schema, and never starts/stops a
 * server. Complete existing resources are only verified. Partial resources may
 * be resumed only when all existing resources bear this helper's exact marker.
 */
public final class LocalApplicationDatabase {
    static final String ADMIN = "phase1456_cluster_admin";
    static final String OWNER = "phase1447o_migrator";
    static final String RUNTIME = "phase1447o_app_runtime";
    static final String DATABASE = "phase1447o_app_dev";
    static final String SYSTEM_ID = "7703302551191064340";
    static final String ADMIN_URL = "jdbc:postgresql://127.0.0.1:55434/postgres";
    static final String RUNTIME_URL = "jdbc:postgresql://127.0.0.1:55434/" + DATABASE;
    static final String MARKER = "kite-hybrid-platform/local-app/v1/" + SYSTEM_ID + "/";
    static final long LOCK_KEY = 1447055434L;
    private static final int MAX_SECRET_BYTES = 4096;

    static final String IDENTITY_SQL = """
            SELECT current_user AS username, current_database() AS database_name,
                   host(inet_server_addr()) AS address, inet_server_port() AS port,
                   system_identifier::text AS system_id,
                   current_setting('server_version_num')::integer AS version_number,
                   (SELECT rolsuper FROM pg_roles WHERE rolname=current_user) AS is_admin
              FROM pg_control_system()
            """;
    static final String ROLES_SQL = """
            SELECT r.oid, r.rolname, r.rolcanlogin, r.rolsuper, r.rolcreatedb,
                   r.rolcreaterole, r.rolreplication, r.rolbypassrls, r.rolinherit,
                   EXISTS(SELECT 1 FROM pg_auth_members m
                          WHERE m.member=r.oid OR m.roleid=r.oid) AS memberships,
                   COALESCE(a.rolpassword LIKE 'SCRAM-SHA-256$%', false) AS has_scram,
                   shobj_description(r.oid, 'pg_authid') AS marker
              FROM pg_roles r JOIN pg_authid a ON a.oid=r.oid
             WHERE r.rolname IN (?, ?)
            """;
    static final String DATABASE_SQL = """
            SELECT d.oid, d.datdba AS owner_oid, r.rolname AS owner_name,
                   d.datistemplate, d.datallowconn, pg_encoding_to_char(d.encoding) AS encoding,
                   shobj_description(d.oid, 'pg_database') AS marker
              FROM pg_database d JOIN pg_roles r ON r.oid=d.datdba WHERE d.datname=?
            """;
    static final String RUNTIME_SQL = """
            SELECT current_user AS username, current_database() AS database_name,
                   host(inet_server_addr()) AS address, inet_server_port() AS port,
                   current_setting('server_version_num')::integer AS version_number,
                   has_database_privilege(current_user, current_database(), 'CONNECT') AS can_connect,
                   has_database_privilege(current_user, current_database(), 'CREATE') AS can_create,
                   has_database_privilege(current_user, current_database(), 'TEMP') AS can_temp,
                   has_schema_privilege(current_user, 'public', 'CREATE') AS can_create_public,
                   EXISTS(SELECT 1 FROM pg_shdepend
                          WHERE refclassid='pg_authid'::regclass
                            AND refobjid=(SELECT oid FROM pg_roles WHERE rolname=current_user)
                            AND deptype='o') AS owns_objects
            """;

    enum Mode { INSPECT, PREPARE, VERIFY }
    enum Stage { INPUT, ADMIN_CONNECT, IDENTITY, LOCK, CATALOG, ROLES, DATABASE_CREATE,
        DATABASE_MARK, DATABASE_PRIVILEGES, RUNTIME_CONNECT, RUNTIME_VERIFY, COMPLETE }
    enum Code { INVALID_INPUT, IDENTITY_MISMATCH, BUSY, UNSAFE_ROLE, DATABASE_COLLISION,
        UNMARKED_PARTIAL, INCOMPLETE, RUNTIME_IDENTITY, RUNTIME_PRIVILEGES, SQL_ERROR, UNEXPECTED }
    enum State {
        EMPTY("empty"), MANAGED_PARTIAL("managed-partial"), COMPLETE_EXISTING("complete-existing");
        final String json;
        State(String json) { this.json = json; }
    }

    interface Connector {
        Connection open(String url, String user, char[] password) throws SQLException;
    }
    interface PasswordChanger {
        void change(Connection connection, String user, char[] password) throws SQLException;
    }

    record Role(long oid, String name, boolean login, boolean superuser, boolean createDb,
                boolean createRole, boolean replication, boolean bypassRls, boolean inherit,
                boolean memberships, boolean scram, String marker) {
        boolean safe(boolean expectedLogin) {
            return login == expectedLogin && !superuser && !createDb && !createRole
                    && !replication && !bypassRls && !inherit && !memberships
                    && (!expectedLogin || scram);
        }
    }
    record Database(long oid, long ownerOid, String ownerName, boolean template,
                    boolean allowConnections, String encoding, String marker) { }
    record Catalog(Role owner, Role runtime, Database database, State state) { }
    record Result(String status, Catalog catalog, boolean runtimeVerified, boolean changed) {
        String json() {
            return "{\"status\":\"" + status + "\",\"state\":\"" + catalog.state.json
                    + "\",\"ownerExists\":" + (catalog.owner != null)
                    + ",\"runtimeExists\":" + (catalog.runtime != null)
                    + ",\"databaseExists\":" + (catalog.database != null)
                    + ",\"runtimeVerified\":" + runtimeVerified + ",\"changed\":" + changed + "}";
        }
    }
    static final class Failure extends Exception {
        final Stage stage;
        final Code code;
        final String sqlState;
        Failure(Stage stage, Code code, String sqlState) {
            super(code.name(), null, false, false);
            this.stage = stage;
            this.code = code;
            this.sqlState = sqlState != null && sqlState.matches("[A-Z0-9]{5}") ? sqlState : "";
        }
        String json() {
            return "{\"status\":\"ERROR\",\"stage\":\"" + stage + "\",\"code\":\""
                    + code + "\",\"sqlState\":\"" + sqlState + "\"}";
        }
    }

    static final class Engine {
        private final Connector connector;
        private final PasswordChanger passwords;
        private Stage stage = Stage.INPUT;

        Engine(Connector connector, PasswordChanger passwords) {
            this.connector = connector;
            this.passwords = passwords;
        }

        Result run(Mode mode, char[] adminPassword, char[] runtimePassword) throws Failure {
            if (mode == null || !validSecret(adminPassword) || (mode != Mode.INSPECT && !validSecret(runtimePassword))) {
                throw failure(Code.INVALID_INPUT);
            }
            stage = Stage.ADMIN_CONNECT;
            try (Connection admin = connector.open(ADMIN_URL, ADMIN, adminPassword)) {
                if (mode != Mode.PREPARE) {
                    admin.setReadOnly(true);
                    admin.setAutoCommit(false);
                }
                verifyAdmin(admin);
                if (mode == Mode.PREPARE) {
                    stage = Stage.LOCK;
                    try (Statement sql = admin.createStatement();
                         ResultSet row = sql.executeQuery("SELECT pg_try_advisory_lock(" + LOCK_KEY + ") AS acquired")) {
                        if (!row.next() || !row.getBoolean("acquired")) throw failure(Code.BUSY);
                    }
                    // Session lock lasts across CREATE DATABASE's required autocommit.
                    // Closing this owned connection releases it on every success/failure path.
                }
                Catalog catalog = inspect(admin);
                if (mode == Mode.INSPECT) return new Result("INSPECTED", catalog, false, false);
                boolean changed = false;
                if (catalog.state != State.COMPLETE_EXISTING) {
                    if (mode == Mode.VERIFY) throw failure(Code.INCOMPLETE);
                    provision(admin, catalog, runtimePassword);
                    changed = true;
                    catalog = inspect(admin);
                    if (catalog.state != State.COMPLETE_EXISTING) throw failure(Code.INCOMPLETE);
                }
                verifyRuntime(runtimePassword);
                stage = Stage.COMPLETE;
                return new Result(mode == Mode.PREPARE ? "PREPARED" : "VERIFIED", catalog, true, changed);
            } catch (SQLException problem) {
                throw new Failure(stage, Code.SQL_ERROR, problem.getSQLState());
            } catch (RuntimeException problem) {
                throw new Failure(stage, Code.UNEXPECTED, null);
            }
        }

        private void verifyAdmin(Connection admin) throws SQLException, Failure {
            stage = Stage.IDENTITY;
            try (Statement sql = admin.createStatement(); ResultSet row = sql.executeQuery(IDENTITY_SQL)) {
                if (!row.next() || !ADMIN.equals(row.getString("username"))
                        || !"postgres".equals(row.getString("database_name"))
                        || !"127.0.0.1".equals(row.getString("address")) || row.getInt("port") != 55434
                        || !SYSTEM_ID.equals(row.getString("system_id")) || !version18(row.getInt("version_number"))
                        || !row.getBoolean("is_admin") || row.next()) throw failure(Code.IDENTITY_MISMATCH);
            }
        }

        private Catalog inspect(Connection admin) throws SQLException, Failure {
            stage = Stage.CATALOG;
            Role owner = null;
            Role runtime = null;
            try (PreparedStatement sql = admin.prepareStatement(ROLES_SQL)) {
                sql.setString(1, OWNER);
                sql.setString(2, RUNTIME);
                try (ResultSet rows = sql.executeQuery()) {
                    while (rows.next()) {
                        Role role = new Role(rows.getLong("oid"), rows.getString("rolname"), rows.getBoolean("rolcanlogin"),
                                rows.getBoolean("rolsuper"), rows.getBoolean("rolcreatedb"), rows.getBoolean("rolcreaterole"),
                                rows.getBoolean("rolreplication"), rows.getBoolean("rolbypassrls"), rows.getBoolean("rolinherit"),
                                rows.getBoolean("memberships"), rows.getBoolean("has_scram"), rows.getString("marker"));
                        if (OWNER.equals(role.name)) owner = role;
                        else if (RUNTIME.equals(role.name)) runtime = role;
                        else throw failure(Code.UNSAFE_ROLE);
                    }
                }
            }
            if ((owner != null && !owner.safe(false)) || (runtime != null && !runtime.safe(true))) {
                throw failure(Code.UNSAFE_ROLE);
            }
            Database database = null;
            try (PreparedStatement sql = admin.prepareStatement(DATABASE_SQL)) {
                sql.setString(1, DATABASE);
                try (ResultSet row = sql.executeQuery()) {
                    if (row.next()) {
                        database = new Database(row.getLong("oid"), row.getLong("owner_oid"), row.getString("owner_name"),
                                row.getBoolean("datistemplate"), row.getBoolean("datallowconn"), row.getString("encoding"),
                                row.getString("marker"));
                        if (row.next()) throw failure(Code.DATABASE_COLLISION);
                    }
                }
            }
            if (database != null && (owner == null || database.ownerOid != owner.oid
                    || !OWNER.equals(database.ownerName) || database.template || !"UTF8".equals(database.encoding))) {
                throw failure(Code.DATABASE_COLLISION);
            }
            if (owner == null && runtime == null && database == null) {
                return new Catalog(null, null, null, State.EMPTY);
            }
            if (owner != null && runtime != null && database != null && database.allowConnections) {
                return new Catalog(owner, runtime, database, State.COMPLETE_EXISTING);
            }
            if ((owner != null && !(MARKER + "owner").equals(owner.marker))
                    || (runtime != null && !(MARKER + "runtime").equals(runtime.marker))
                    || (database != null && !(MARKER + "database").equals(database.marker))) {
                throw failure(Code.UNMARKED_PARTIAL);
            }
            return new Catalog(owner, runtime, database, State.MANAGED_PARTIAL);
        }

        private void provision(Connection admin, Catalog before, char[] runtimePassword) throws SQLException, Failure {
            if (before.owner == null || before.runtime == null) {
                stage = Stage.ROLES;
                transaction(admin, () -> {
                    if (before.owner == null) {
                        execute(admin, "CREATE ROLE " + OWNER
                                + " NOLOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS NOINHERIT");
                        execute(admin, "COMMENT ON ROLE " + OWNER + " IS '" + MARKER + "owner'");
                    }
                    if (before.runtime == null) {
                        execute(admin, "CREATE ROLE " + RUNTIME
                                + " LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS NOINHERIT");
                        char[] passwordCopy = runtimePassword.clone();
                        try {
                            passwords.change(admin, RUNTIME, passwordCopy);
                        } finally {
                            Arrays.fill(passwordCopy, '\0');
                        }
                        execute(admin, "COMMENT ON ROLE " + RUNTIME + " IS '" + MARKER + "runtime'");
                    }
                });
            }
            if (before.database == null) {
                stage = Stage.DATABASE_CREATE;
                execute(admin, "CREATE DATABASE " + DATABASE + " OWNER " + OWNER
                        + " TEMPLATE template0 ENCODING 'UTF8' ALLOW_CONNECTIONS false");
                // PostgreSQL cannot combine CREATE DATABASE and COMMENT atomically.
                // A failure here preserves the closed database; an unmarked database
                // is deliberately rejected on retry, rather than silently adopted.
                stage = Stage.DATABASE_MARK;
                execute(admin, "COMMENT ON DATABASE " + DATABASE + " IS '" + MARKER + "database'");
            }
            stage = Stage.DATABASE_PRIVILEGES;
            transaction(admin, () -> {
                execute(admin, "REVOKE ALL ON DATABASE " + DATABASE + " FROM PUBLIC");
                execute(admin, "GRANT CONNECT ON DATABASE " + DATABASE + " TO " + RUNTIME);
                execute(admin, "ALTER DATABASE " + DATABASE + " ALLOW_CONNECTIONS true");
            });
        }

        private void verifyRuntime(char[] password) throws SQLException, Failure {
            stage = Stage.RUNTIME_CONNECT;
            try (Connection runtime = connector.open(RUNTIME_URL, RUNTIME, password)) {
                runtime.setReadOnly(true);
                runtime.setAutoCommit(false);
                stage = Stage.RUNTIME_VERIFY;
                try (Statement sql = runtime.createStatement(); ResultSet row = sql.executeQuery(RUNTIME_SQL)) {
                    if (!row.next() || !RUNTIME.equals(row.getString("username"))
                            || !DATABASE.equals(row.getString("database_name"))
                            || !"127.0.0.1".equals(row.getString("address")) || row.getInt("port") != 55434
                            || !version18(row.getInt("version_number"))) throw failure(Code.RUNTIME_IDENTITY);
                    if (!row.getBoolean("can_connect") || row.getBoolean("can_create") || row.getBoolean("can_temp")
                            || row.getBoolean("can_create_public") || row.getBoolean("owns_objects")) {
                        throw failure(Code.RUNTIME_PRIVILEGES);
                    }
                    if (row.next()) throw failure(Code.RUNTIME_IDENTITY);
                }
            }
        }

        private Failure failure(Code code) { return new Failure(stage, code, null); }
    }

    @FunctionalInterface
    private interface SqlWork { void run() throws SQLException; }

    private static void transaction(Connection connection, SqlWork work) throws SQLException {
        connection.setAutoCommit(false);
        boolean transactionEnded = false;
        try {
            work.run();
            connection.commit();
            transactionEnded = true;
        } catch (SQLException | RuntimeException problem) {
            try {
                connection.rollback();
                transactionEnded = true;
            } catch (SQLException rollbackFailure) {
                problem.addSuppressed(rollbackFailure);
            }
            throw problem;
        } finally {
            // setAutoCommit(true) could commit an unresolved transaction. If a
            // rollback failed, close the connection without attempting that switch.
            if (transactionEnded) connection.setAutoCommit(true);
        }
    }

    private static void execute(Connection connection, String command) throws SQLException {
        try (Statement sql = connection.createStatement()) { sql.execute(command); }
    }

    private static boolean version18(int version) { return version >= 180000 && version < 190000; }
    private static boolean validSecret(char[] secret) {
        if (secret == null || secret.length == 0 || secret.length > MAX_SECRET_BYTES) return false;
        for (char character : secret) if (character == 0 || character == '\r' || character == '\n') return false;
        return true;
    }

    private static final class JdbcConnector implements Connector {
        @Override
        public Connection open(String url, String user, char[] password) throws SQLException {
            Properties properties = new Properties();
            properties.setProperty("user", user);
            properties.setProperty("password", new String(password));
            properties.setProperty("connectTimeout", "5");
            properties.setProperty("socketTimeout", "10");
            properties.setProperty("cancelSignalTimeout", "2");
            properties.setProperty("ApplicationName", "kite-local-application-setup");
            properties.setProperty("sslmode", "disable");
            String options = "-c statement_timeout=10000 -c lock_timeout=2000 -c TimeZone=UTC";
            if (ADMIN.equals(user)) {
                options += " -c log_statement=none -c log_duration=off -c log_min_duration_statement=-1"
                        + " -c log_min_duration_sample=-1 -c log_transaction_sample_rate=0"
                        + " -c log_min_error_statement=panic";
            }
            properties.setProperty("options", options);
            try {
                Connection connection = DriverManager.getConnection(url, properties);
                try {
                    if (!"42.7.11".equals(connection.getMetaData().getDriverVersion())) {
                        throw new SQLException("Unexpected JDBC driver version", "0A000");
                    }
                    return connection;
                } catch (SQLException | RuntimeException problem) {
                    try { connection.close(); } catch (SQLException ignored) { /* sanitized by caller */ }
                    throw problem;
                }
            } finally {
                properties.remove("password");
            }
        }
    }

    /** PGConnection API introduced in 42.7.2; the runtime driver is pinned to 42.7.11. */
    private static void changePassword(Connection connection, String user, char[] password) throws SQLException {
        try {
            Class<?> pgConnection = Class.forName("org.postgresql.PGConnection");
            Object pg = connection.unwrap(pgConnection);
            pgConnection.getMethod("alterUserPassword", String.class, char[].class, String.class)
                    .invoke(pg, user, password, "scram-sha-256");
        } catch (InvocationTargetException problem) {
            if (problem.getCause() instanceof SQLException sql) throw sql;
            throw new SQLException("Password operation unavailable", "0A000");
        } catch (ReflectiveOperationException | RuntimeException problem) {
            throw new SQLException("Password operation unavailable", "0A000");
        }
    }

    static int invoke(String[] arguments, InputStream input, PrintStream output,
                      Connector connector, PasswordChanger passwords) {
        char[] admin = null;
        char[] runtime = null;
        try {
            if (arguments.length != 1) throw new Failure(Stage.INPUT, Code.INVALID_INPUT, null);
            Mode mode = switch (arguments[0]) {
                case "inspect" -> Mode.INSPECT;
                case "prepare" -> Mode.PREPARE;
                case "verify" -> Mode.VERIFY;
                default -> throw new Failure(Stage.INPUT, Code.INVALID_INPUT, null);
            };
            BufferedInputStream source = new BufferedInputStream(input);
            admin = readSecret(source);
            runtime = readSecret(source);
            if (source.read() != -1) throw new Failure(Stage.INPUT, Code.INVALID_INPUT, null);
            output.println(new Engine(connector, passwords).run(mode, admin, runtime).json());
            return 0;
        } catch (Failure problem) {
            output.println(problem.json());
            return 1;
        } catch (Exception problem) {
            output.println(new Failure(Stage.INPUT, Code.INVALID_INPUT, null).json());
            return 1;
        } finally {
            if (admin != null) Arrays.fill(admin, '\0');
            if (runtime != null) Arrays.fill(runtime, '\0');
        }
    }

    private static char[] readSecret(InputStream input) throws Exception {
        ByteArrayOutputStream line = new ByteArrayOutputStream();
        byte[] encoded = null;
        byte[] decoded = null;
        CharBuffer characters = null;
        try {
            int value;
            boolean ended = false;
            while ((value = input.read()) != -1) {
                if (value == '\n') { ended = true; break; }
                if (line.size() >= 6000 || value > 127) {
                    throw new Failure(Stage.INPUT, Code.INVALID_INPUT, null);
                }
                line.write(value);
            }
            if (!ended) throw new Failure(Stage.INPUT, Code.INVALID_INPUT, null);
            encoded = line.toByteArray();
            if (encoded.length > 0 && encoded[encoded.length - 1] == '\r') {
                byte[] trimmed = Arrays.copyOf(encoded, encoded.length - 1);
                Arrays.fill(encoded, (byte) 0);
                encoded = trimmed;
            }
            decoded = Base64.getDecoder().decode(encoded);
            if (decoded.length > MAX_SECRET_BYTES) throw new Failure(Stage.INPUT, Code.INVALID_INPUT, null);
            characters = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(decoded));
            char[] result = new char[characters.remaining()];
            characters.get(result);
            return result;
        } catch (IllegalArgumentException | CharacterCodingException problem) {
            throw new Failure(Stage.INPUT, Code.INVALID_INPUT, null);
        } finally {
            if (encoded != null) Arrays.fill(encoded, (byte) 0);
            if (decoded != null) Arrays.fill(decoded, (byte) 0);
            if (characters != null && characters.hasArray()) Arrays.fill(characters.array(), '\0');
            line.reset();
        }
    }

    public static void main(String[] arguments) {
        // No interactive fallback: the owner wrapper supplies the two lines via
        // redirected stdin. Application/admin passwords must never be command args.
        if (System.console() != null) {
            System.out.println(new Failure(Stage.INPUT, Code.INVALID_INPUT, null).json());
            System.exit(1);
        }
        Logger.getLogger("org.postgresql").setLevel(Level.OFF);
        DriverManager.setLogWriter(null);
        System.exit(invoke(arguments, System.in, System.out, new JdbcConnector(), LocalApplicationDatabase::changePassword));
    }
}
