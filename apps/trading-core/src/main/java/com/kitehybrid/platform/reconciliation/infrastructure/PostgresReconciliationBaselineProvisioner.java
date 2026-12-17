package com.kitehybrid.platform.reconciliation.infrastructure;

import com.kitehybrid.platform.reconciliation.infrastructure.PostgresReconciliationResolutionProvisioner.Scope;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.IntStream;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationInfo;
import org.flywaydb.core.api.MigrationState;
import org.springframework.jdbc.datasource.AbstractDataSource;

/** Explicit preparation of a new, isolated V1–10 database. No startup or automatic invocation. */
public final class PostgresReconciliationBaselineProvisioner {
    private static final String FAILURE = "RECONCILIATION_BASELINE_UNVERIFIED";
    private static final String ADMIN_TARGET = """
            SELECT control.system_identifier::text = ?
              AND replace(current_setting('data_directory'), chr(92), '/') = ?
              AND current_setting('server_version_num')::integer / 10000 = ?
              AND inet_server_port() = ? AND host(inet_server_addr()) = '127.0.0.1'
              AND host(inet_client_addr()) = '127.0.0.1'
              AND current_database() = ? AND session_user = ? AND current_user = session_user
              AND admin.rolcanlogin AND admin.rolsuper AND NOT pg_is_in_recovery()
              AND current_setting('default_transaction_read_only') = 'on'
              AND current_setting('transaction_read_only') = 'on'
              AND current_setting('password_encryption') = 'scram-sha-256'
              AND current_setting('data_checksums') = 'on' AND current_setting('fsync') = 'on'
              AND current_setting('full_page_writes') = 'on' AND current_setting('synchronous_commit') = 'on'
            FROM pg_catalog.pg_control_system() AS control, pg_catalog.pg_roles AS admin
            WHERE admin.rolname = session_user
            """;
    private static final String NAMES_FREE = """
            SELECT NOT EXISTS (SELECT FROM pg_catalog.pg_database WHERE datname = ?)
              AND NOT EXISTS (SELECT FROM pg_catalog.pg_roles WHERE rolname IN (?, ?, ?))
            """;
    private static final String DORMANT_ROLES = """
            WITH scope_roles AS (SELECT * FROM pg_catalog.pg_roles WHERE rolname IN (?, ?, ?))
            SELECT count(*) = 3 AND bool_and(NOT rolcanlogin AND NOT rolinherit AND NOT rolsuper
              AND NOT rolcreatedb AND NOT rolcreaterole AND NOT rolreplication AND NOT rolbypassrls)
              AND NOT EXISTS (SELECT FROM pg_catalog.pg_auth_members m JOIN scope_roles r
                ON r.oid = m.member OR r.oid = m.roleid) AS dormant_roles
            FROM scope_roles
            """;
    private static final String DATABASE_SCOPE = """
            SELECT db.datallowconn AND NOT db.datistemplate AND pg_encoding_to_char(db.encoding) = 'UTF8'
              AND db.datdba = owner.oid
              AND has_database_privilege(reader.oid, db.oid, 'CONNECT')
              AND has_database_privilege(writer.oid, db.oid, 'CONNECT')
              AND NOT EXISTS (
                SELECT FROM aclexplode(coalesce(db.datacl, acldefault('d', db.datdba))) acl
                WHERE acl.grantee <> owner.oid AND
                  (acl.grantee NOT IN (reader.oid, writer.oid) OR acl.privilege_type <> 'CONNECT' OR acl.is_grantable)
              ) AS database_scope
            FROM pg_catalog.pg_database db, pg_catalog.pg_roles owner, pg_catalog.pg_roles reader, pg_catalog.pg_roles writer
            WHERE db.datname = ? AND owner.rolname = ? AND reader.rolname = ? AND writer.rolname = ?
            """;
    private static final String EMPTY_BASELINE = """
            SELECT to_regnamespace('public') IS NOT NULL
              AND to_regnamespace('trading') IS NULL
              AND NOT EXISTS (
                SELECT FROM pg_catalog.pg_namespace WHERE nspname !~ '^pg_' AND nspname NOT IN ('public','information_schema')
              )
              AND NOT EXISTS (SELECT FROM pg_catalog.pg_class WHERE relnamespace = 'public'::regnamespace)
              AND NOT EXISTS (SELECT FROM pg_catalog.pg_proc WHERE pronamespace = 'public'::regnamespace)
              AND NOT EXISTS (SELECT FROM pg_catalog.pg_extension WHERE extname <> 'plpgsql') AS empty_baseline
            """;
    private static final String OWNER_SESSION = """
            SELECT current_user = ? AND session_user = ? AND current_database() = ?
              AND NOT current_setting('transaction_read_only')::boolean AS owner_session
            """;
    private static final List<Migration> BASELINE = List.of(
            new Migration("V1__platform_baseline.sql", 1126476710),
            new Migration("V2__kite_access_tokens.sql", 2086892986),
            new Migration("V3__kite_login_attempts.sql", -364876331),
            new Migration("V4__orders.sql", 150280887),
            new Migration("V5__risk_decisions.sql", 2140640158),
            new Migration("V6__reconciliation_audit.sql", -1994852529),
            new Migration("V7__order_broker_correlation.sql", -1075609537),
            new Migration("V8__strategy_evaluations.sql", -1667990278),
            new Migration("V9__execution_authorization_audit.sql", 1781249265),
            new Migration("V10__unique_broker_order_identity.sql", -36485582));
    private static final List<String> READER_TABLES = List.of("public.flyway_schema_history",
            "trading.orders", "trading.reconciliation_decisions", "trading.reconciliation_trades");
    private static final String BASELINE_ACL = """
            WITH allowed AS (
                SELECT unnest(ARRAY['public.flyway_schema_history'::regclass, 'trading.orders'::regclass,
                    'trading.reconciliation_decisions'::regclass, 'trading.reconciliation_trades'::regclass])::oid AS rel
            ), scoped_tables AS (
                SELECT c.oid, c.relowner, c.relacl FROM pg_catalog.pg_class c
                WHERE c.relnamespace IN ('public'::regnamespace, 'trading'::regnamespace)
                  AND c.relkind IN ('r','p','v','m','f','S')
            )
            SELECT (SELECT count(*) = 2 AND bool_and(nspowner = owner.oid)
                    FROM pg_catalog.pg_namespace WHERE nspname IN ('public', 'trading'))
              AND NOT EXISTS (SELECT FROM scoped_tables t WHERE t.relowner <> owner.oid)
              AND NOT EXISTS (
                SELECT FROM scoped_tables t CROSS JOIN LATERAL aclexplode(t.relacl) acl
                WHERE acl.grantee <> owner.oid AND
                  (acl.grantee <> reader.oid OR acl.grantor <> owner.oid OR acl.privilege_type <> 'SELECT'
                    OR acl.is_grantable OR t.oid NOT IN (SELECT rel FROM allowed))
              )
              AND NOT EXISTS (
                SELECT FROM scoped_tables t JOIN pg_catalog.pg_attribute a ON a.attrelid=t.oid
                CROSS JOIN LATERAL aclexplode(a.attacl) acl WHERE acl.grantee <> owner.oid
              )
              AND NOT EXISTS (SELECT FROM allowed WHERE NOT has_table_privilege(reader.oid, rel, 'SELECT'))
              AND has_schema_privilege(reader.oid, 'public', 'USAGE')
              AND has_schema_privilege(reader.oid, 'trading', 'USAGE')
              AND NOT has_schema_privilege(reader.oid, 'public', 'CREATE')
              AND NOT has_schema_privilege(reader.oid, 'trading', 'CREATE')
              AND NOT has_schema_privilege(writer.oid, 'public', 'USAGE,CREATE')
              AND NOT has_schema_privilege(writer.oid, 'trading', 'USAGE,CREATE')
              AND to_regclass('trading.reconciliation_resolutions') IS NULL
              AND to_regprocedure('trading.resolve_reconciliation_audit(uuid,bigint,uuid,uuid)') IS NULL AS baseline_acl
            FROM pg_catalog.pg_roles owner, pg_catalog.pg_roles reader, pg_catalog.pg_roles writer
            WHERE owner.rolname = ? AND reader.rolname = ? AND writer.rolname = ?
            """;

    private PostgresReconciliationBaselineProvisioner() {}

    public record Target(Scope scope, String administrator, String systemIdentifier, int serverMajor, String dataDirectory) {
        public Target {
            Objects.requireNonNull(scope);
            if (administrator == null || !administrator.matches("[a-z][a-z0-9_]{0,62}") || administrator.startsWith("pg_")
                    || List.of(scope.owner(), scope.runtimeReader(), scope.resolutionWriter()).contains(administrator)
                    || systemIdentifier == null || !systemIdentifier.matches("[1-9][0-9]{0,18}") || serverMajor < 17
                    || dataDirectory == null || !dataDirectory.matches("(?:[A-Za-z]:)?/[^\\\\]+")
                    || dataDirectory.contains("//") || dataDirectory.contains("/../") || dataDirectory.contains("/./")
                    || dataDirectory.endsWith("/") || dataDirectory.endsWith("/..") || dataDirectory.endsWith("/."))
                throw new IllegalArgumentException("RECONCILIATION_BASELINE_TARGET");
        }
    }

    @FunctionalInterface
    interface BaselineMigration {
        void migrate(DataSource ownerDataSource) throws SQLException;
    }

    /** Data sources must supply fresh, nonpooled admin sessions for postgres and the exact new database. */
    public static void provision(DataSource clusterAdmin, DataSource databaseAdmin, Target target) throws SQLException {
        provision(clusterAdmin, databaseAdmin, target, PostgresReconciliationBaselineProvisioner::migrate);
    }

    static void provision(DataSource clusterAdmin, DataSource databaseAdmin, Target target, BaselineMigration migration)
            throws SQLException {
        var scope = target.scope();
        try (var admin = clusterAdmin.getConnection()) {
            adminTarget(admin, target, "postgres");
            require(yes(admin, "SELECT pg_try_advisory_lock(837125500023::bigint)"));
            require(yes(admin, NAMES_FREE, scope.database(), scope.owner(), scope.runtimeReader(), scope.resolutionWriter()));
            allowSessionWrite(admin);
            transaction(admin, connection -> {
                for (String role : List.of(scope.owner(), scope.runtimeReader(), scope.resolutionWriter())) {
                    execute(connection, "CREATE ROLE " + quote(role)
                            + " NOLOGIN NOINHERIT NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS");
                }
                require(dormantRoles(connection, scope));
            });
            String db = quote(scope.database());
            // CREATE DATABASE requires auto-commit. A failure after it may leave a private, closed database.
            execute(admin, "CREATE DATABASE " + db + " WITH OWNER " + quote(scope.owner())
                    + " TEMPLATE template0 ENCODING 'UTF8' ALLOW_CONNECTIONS false");
            transaction(admin, connection -> {
                execute(connection, "REVOKE ALL PRIVILEGES ON DATABASE " + db + " FROM PUBLIC");
                execute(connection, "GRANT CONNECT ON DATABASE " + db + " TO "
                        + quote(scope.runtimeReader()) + ", " + quote(scope.resolutionWriter()));
                execute(connection, "ALTER DATABASE " + db + " WITH ALLOW_CONNECTIONS true");
                require(databaseScope(connection, scope) && dormantRoles(connection, scope));
            });
            try (var fresh = databaseAdmin.getConnection()) {
                adminTarget(fresh, target, scope.database());
                require(databaseScope(fresh, scope) && dormantRoles(fresh, scope) && yes(fresh, EMPTY_BASELINE));
                allowSessionWrite(fresh);
                transaction(fresh, connection -> {
                    execute(connection, "ALTER SCHEMA public OWNER TO " + quote(scope.owner()));
                    execute(connection, "REVOKE ALL PRIVILEGES ON SCHEMA public FROM PUBLIC");
                });
            }
            var owner = new OwnerDataSource(databaseAdmin, target);
            migration.migrate(owner);
            try (var connection = owner.getConnection()) {
                transaction(connection, session -> {
                    require(exactHistory(session) && dormantRoles(session, scope) && databaseScope(session, scope));
                    execute(session, "REVOKE ALL PRIVILEGES ON SCHEMA trading FROM PUBLIC");
                    execute(session, "GRANT USAGE ON SCHEMA public, trading TO " + quote(scope.runtimeReader()));
                    execute(session, "GRANT SELECT ON TABLE " + String.join(", ", READER_TABLES)
                            + " TO " + quote(scope.runtimeReader()));
                    require(yes(session, BASELINE_ACL, scope.owner(), scope.runtimeReader(), scope.resolutionWriter()));
                });
            }
        }
    }

    private static void migrate(DataSource ownerDataSource) throws SQLException {
        var flyway = baselineFlyway(ownerDataSource);
        var pending = flyway.info().all();
        require(pending.length == BASELINE.size()
                && IntStream.range(0, pending.length).allMatch(i -> BASELINE.get(i).matches(pending[i], i + 1)));
        require(flyway.migrate().migrationsExecuted == BASELINE.size());
        flyway.validate();
    }

    static Flyway baselineFlyway(DataSource ownerDataSource) {
        return Flyway.configure().dataSource(ownerDataSource).locations("classpath:db/migration")
                .defaultSchema("public").schemas("public").table("flyway_schema_history").target("10")
                .createSchemas(false).baselineOnMigrate(false).validateOnMigrate(true).validateMigrationNaming(true)
                .skipDefaultCallbacks(true).outOfOrder(false).executeInTransaction(true).group(true).mixed(false)
                .cleanDisabled(true).lockRetryCount(0)
                .configuration(Map.of("flyway.postgresql.transactional.lock", "false")).load();
    }

    private record Migration(String script, int checksum) {
        boolean matches(MigrationInfo info, int version) {
            return info.getVersion() != null && Integer.toString(version).equals(info.getVersion().getVersion())
                    && "SQL".equals(info.getType().name()) && script.equals(info.getScript())
                    && Integer.valueOf(checksum).equals(info.getChecksum()) && info.getState() == MigrationState.PENDING;
        }
    }

    private static boolean exactHistory(Connection connection) throws SQLException {
        try (var statement = connection.prepareStatement("""
                SELECT version, type, script, checksum, success FROM public.flyway_schema_history
                ORDER BY installed_rank
                """)) {
            statement.setQueryTimeout(5);
            try (var rows = statement.executeQuery()) {
                for (int i = 0; i < BASELINE.size(); i++) {
                    var migration = BASELINE.get(i);
                    if (!rows.next() || !Integer.toString(i + 1).equals(rows.getString("version"))
                            || !"SQL".equals(rows.getString("type")) || !migration.script().equals(rows.getString("script"))
                            || !Integer.valueOf(migration.checksum()).equals(rows.getObject("checksum", Integer.class))
                            || !Boolean.TRUE.equals(rows.getObject("success", Boolean.class))) return false;
                }
                return !rows.next();
            }
        }
    }

    private static void adminTarget(Connection connection, Target target, String database) throws SQLException {
        require(connection.getAutoCommit());
        connection.setReadOnly(true);
        require(yes(connection, ADMIN_TARGET, target.systemIdentifier(), target.dataDirectory(), target.serverMajor(),
                target.scope().port(), database, target.administrator()));
    }

    private static boolean dormantRoles(Connection connection, Scope scope) throws SQLException {
        return yes(connection, DORMANT_ROLES, scope.owner(), scope.runtimeReader(), scope.resolutionWriter());
    }

    private static boolean databaseScope(Connection connection, Scope scope) throws SQLException {
        return yes(connection, DATABASE_SCOPE, scope.database(), scope.owner(), scope.runtimeReader(), scope.resolutionWriter());
    }

    private static void allowSessionWrite(Connection connection) throws SQLException {
        connection.setReadOnly(false);
        execute(connection, "SET SESSION default_transaction_read_only=off");
        execute(connection, "SET SESSION statement_timeout='30s'");
        execute(connection, "SET SESSION lock_timeout='5s'");
    }

    private static final class OwnerDataSource extends AbstractDataSource {
        private final DataSource administrator;
        private final Target target;

        OwnerDataSource(DataSource administrator, Target target) {
            this.administrator = administrator;
            this.target = target;
        }

        @Override public Connection getConnection() throws SQLException {
            var connection = administrator.getConnection();
            try {
                var scope = target.scope();
                adminTarget(connection, target, scope.database());
                require(databaseScope(connection, scope) && dormantRoles(connection, scope));
                allowSessionWrite(connection);
                execute(connection, "SET ROLE " + quote(scope.owner()));
                require(yes(connection, OWNER_SESSION, scope.owner(), target.administrator(), scope.database()));
                return connection;
            } catch (SQLException | RuntimeException failure) {
                try { connection.close(); } catch (SQLException closeFailure) { failure.addSuppressed(closeFailure); }
                throw failure;
            }
        }

        @Override public Connection getConnection(String username, String password) throws SQLException {
            throw new SQLException(FAILURE);
        }
    }

    @FunctionalInterface
    private interface ConnectionWork {
        void run(Connection connection) throws SQLException;
    }

    private static void transaction(Connection connection, ConnectionWork work) throws SQLException {
        connection.setAutoCommit(false);
        try {
            work.run(connection);
            connection.commit();
        } catch (SQLException | RuntimeException failure) {
            try { connection.rollback(); } catch (SQLException rollbackFailure) { failure.addSuppressed(rollbackFailure); }
            throw failure;
        }
        connection.setAutoCommit(true);
    }

    private static boolean yes(Connection connection, String sql, Object... arguments) throws SQLException {
        try (var statement = connection.prepareStatement(sql)) {
            statement.setQueryTimeout(5);
            for (int i = 0; i < arguments.length; i++) statement.setObject(i + 1, arguments[i]);
            try (var rows = statement.executeQuery()) {
                return rows.next() && Boolean.TRUE.equals(rows.getObject(1, Boolean.class)) && !rows.next();
            }
        }
    }

    private static void execute(Connection connection, String sql) throws SQLException {
        try (var statement = connection.createStatement()) {
            statement.setQueryTimeout(30);
            statement.execute(sql);
        }
    }

    private static void require(boolean verified) throws SQLException {
        if (!verified) throw new SQLException(FAILURE);
    }

    private static String quote(String identifier) {
        return '"' + identifier + '"';
    }
}
