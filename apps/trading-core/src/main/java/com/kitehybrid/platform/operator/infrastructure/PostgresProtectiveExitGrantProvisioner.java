package com.kitehybrid.platform.operator.infrastructure;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import javax.sql.DataSource;

/** Owner-side commissioning for one isolated protective-exit database and dormant runtime role. */
public final class PostgresProtectiveExitGrantProvisioner {
    private static final String FAILURE = "PROTECTIVE_EXIT_GRANTS_UNVERIFIED";
    private static final String RESOURCE = "/db/protective-exit-provisioning/protective_exit_runtime.sql";
    private static final Pattern ROUTINE_DDL =
            Pattern.compile("(?ms)^CREATE FUNCTION trading\\.([a-z_]+)\\s*\\(.*?^AS (\\$protective_[a-z_]+\\$)(.*?)\\2;");

    private record Routine(String name, String parameters, String result) {
        String signature() {
            return "trading." + name + "(" + parameters + ")";
        }
    }

    private record Definition(Routine routine, String ddl, String body) {}
    private record Grant(String table, String privilege, String columns) {}

    private static final List<Routine> ROUTINES = List.of(
            new Routine("lock_protective_entry", "uuid,uuid,bigint,bigint", "uuid"),
            new Routine("lock_protective_sell", "uuid,uuid,uuid,date", "uuid"),
            new Routine("create_protective_sell", "uuid,uuid,date,uuid,text,numeric,text", "uuid"),
            new Routine("advance_protective_sell", "uuid,uuid,date,uuid,bigint", "boolean"));
    private static final String CLAIM_INPUTS = "account_id, instrument_id, trading_date, entry_order_id, entry_version, "
            + "session_id, owned_quantity, exit_trigger, calendar_fingerprint, square_off_second, square_off_nano, "
            + "target_second, target_nano";
    private static final String CLAIM_PROGRESS = "correlation, started_at, broker_order_id, exchange_updated_at";
    private static final String FILLS = "account_id, instrument_id, trading_date, broker_trade_id, quantity, price, filled_at";
    private static final List<Grant> COLUMN_GRANTS = List.of(
            new Grant("orders", "SELECT", "order_id, idempotency_key, instrument_id, side, quantity, order_type, "
                    + "product, validity, limit_price, trigger_price, disclosed_quantity, variety, state, broker_order_id, "
                    + "broker_correlation_id, failure_category, created_at, updated_at, version"),
            new Grant("order_idempotency", "SELECT", "idempotency_key, order_id"),
            new Grant("protective_exit_claims", "SELECT", CLAIM_INPUTS + ", " + CLAIM_PROGRESS),
            new Grant("protective_exit_fills", "SELECT", FILLS),
            new Grant("protective_exit_claims", "INSERT", CLAIM_INPUTS),
            new Grant("protective_exit_claims", "UPDATE", CLAIM_PROGRESS),
            new Grant("protective_exit_fills", "INSERT", FILLS));
    private static final String TARGET = """
            /* PROTECTIVE_EXIT_TARGET */
            SELECT current_database()=? AND inet_server_port()=?
              AND inet_server_addr() IN ('127.0.0.1'::inet,'::1'::inet)
              AND current_setting('server_version_num')::integer >= 170000 AND current_user=?
            """;
    private static final String SCHEMA = """
            /* PROTECTIVE_EXIT_SCHEMA */
            WITH tables AS (
                SELECT t.oid,t.relname,t.relowner FROM pg_catalog.pg_class AS t
                JOIN pg_catalog.pg_namespace AS ns ON ns.oid=t.relnamespace
                WHERE ns.nspname='trading' AND t.relkind='r' AND t.relpersistence='p'
                  AND NOT t.relrowsecurity AND NOT t.relforcerowsecurity
                  AND t.relname IN ('orders','order_idempotency','protective_exit_claims','protective_exit_fills')
            ), guards(relation_name, trigger_name, function_name, trigger_type) AS (
                VALUES ('protective_exit_claims','protective_exit_claim_advance_only','protective_exit_claim_advance_only',31),
                       ('protective_exit_claims','protective_exit_claims_no_truncate','protective_exit_claim_advance_only',34),
                       ('protective_exit_fills','protective_exit_fill_append_only','protective_exit_fill_append_only',27),
                       ('protective_exit_fills','protective_exit_fills_no_truncate','protective_exit_fill_append_only',34)
            )
            SELECT db.datdba=owner.oid AND db.datallowconn AND NOT db.datistemplate
              AND NOT EXISTS (
                SELECT FROM pg_catalog.pg_roles AS role
                WHERE role.oid IN (owner.oid,runtime.oid)
                  AND (role.rolcanlogin OR role.rolinherit OR role.rolsuper OR role.rolcreatedb
                    OR role.rolcreaterole OR role.rolreplication OR role.rolbypassrls)
              )
              AND NOT EXISTS (SELECT FROM pg_catalog.pg_auth_members
                  WHERE member IN (owner.oid,runtime.oid) OR roleid IN (owner.oid,runtime.oid))
              AND has_database_privilege(runtime.oid,db.oid,'CONNECT')
              AND NOT has_database_privilege(runtime.oid,db.oid,'CREATE,TEMPORARY,CONNECT WITH GRANT OPTION')
              AND EXISTS (SELECT FROM aclexplode(db.datacl) AS acl
                  WHERE acl.grantee=runtime.oid AND acl.grantor=owner.oid
                    AND acl.privilege_type='CONNECT' AND NOT acl.is_grantable)
              AND NOT EXISTS (SELECT FROM aclexplode(coalesce(db.datacl,acldefault('d',db.datdba))) AS acl
                  WHERE acl.grantee<>owner.oid AND (acl.grantee<>runtime.oid OR acl.grantor<>owner.oid
                    OR acl.privilege_type<>'CONNECT' OR acl.is_grantable))
              AND EXISTS (SELECT FROM pg_catalog.pg_namespace WHERE nspname='trading' AND nspowner=owner.oid)
              AND (SELECT count(*) FROM tables WHERE relowner=owner.oid)=4
              AND (SELECT count(*)=4 AND count(DISTINCT version)=4 AND bool_and(success AND type='SQL')
                   AND bool_and((version,script) IN (
                     ('4','V4__orders.sql'), ('7','V7__order_broker_correlation.sql'),
                     ('10','V10__unique_broker_order_identity.sql'), ('25','V25__protective_exit_claims.sql')))
                   FROM public.flyway_schema_history WHERE version IN ('4','7','10','25'))
              AND NOT EXISTS (
                SELECT FROM guards AS wanted WHERE NOT EXISTS (
                  SELECT FROM tables AS t JOIN pg_catalog.pg_trigger AS g ON g.tgrelid=t.oid
                  JOIN pg_catalog.pg_proc AS fn ON fn.oid=g.tgfoid
                  WHERE t.relname=wanted.relation_name AND g.tgname=wanted.trigger_name
                    AND NOT g.tgisinternal AND g.tgenabled IN ('O','A') AND g.tgtype=wanted.trigger_type
                    AND fn.oid=to_regprocedure('trading.' || wanted.function_name || '()')
                    AND fn.proowner=owner.oid AND NOT fn.prosecdef
                )
              )
            FROM pg_catalog.pg_database AS db, pg_catalog.pg_roles AS owner, pg_catalog.pg_roles AS runtime
            WHERE db.datname=current_database() AND owner.rolname=? AND runtime.rolname=?
            """;
    private static final String ROUTINE_PRESENT =
            "/* PROTECTIVE_EXIT_ROUTINE_PRESENT */ SELECT to_regprocedure(?) IS NOT NULL";
    private static final String ROUTINE_SCOPE = """
            /* PROTECTIVE_EXIT_ROUTINE */
            WITH expected AS (
                SELECT to_regprocedure(?) AS function_oid, CAST(? AS name) AS owner_name,
                       to_regtype(?) AS result_type, CAST(? AS text) AS body
            )
            SELECT fn.proowner=owner.oid AND fn.prosecdef AND fn.prokind='f' AND fn.provolatile='v'
              AND NOT fn.proretset AND NOT fn.proleakproof AND NOT fn.proisstrict AND fn.proargdefaults IS NULL
              AND fn.prorettype=expected.result_type AND lang.lanname='sql'
              AND fn.proconfig=ARRAY['search_path=pg_catalog, pg_temp']::text[]
              AND replace(fn.prosrc,chr(13) || chr(10),chr(10))=expected.body
            FROM pg_catalog.pg_proc AS fn JOIN pg_catalog.pg_language AS lang ON lang.oid=fn.prolang,
                 pg_catalog.pg_roles AS owner, expected
            WHERE fn.oid=expected.function_oid AND owner.rolname=expected.owner_name
            """;
    private static final String GRANTS = """
            /* PROTECTIVE_EXIT_GRANTS */
            WITH expected(table_name,column_name,privilege) AS (VALUES %s),
            expected_routines(oid) AS (VALUES %s),
            schemas AS (
                SELECT oid,nspname,nspacl,nspowner FROM pg_catalog.pg_namespace
                WHERE nspname !~ '^pg_' AND nspname<>'information_schema'
            ), relations AS (
                SELECT t.oid,t.relname,t.relkind,ns.nspname
                FROM pg_catalog.pg_class AS t JOIN schemas AS ns ON ns.oid=t.relnamespace
            ), columns AS (
                SELECT t.oid,t.relname,t.nspname,a.attnum,a.attname,a.attacl
                FROM relations AS t JOIN pg_catalog.pg_attribute AS a ON a.attrelid=t.oid
                WHERE t.relkind IN ('r','p','v','m','f') AND a.attnum>0 AND NOT a.attisdropped
            )
            SELECT EXISTS (
                SELECT FROM schemas AS ns CROSS JOIN LATERAL aclexplode(ns.nspacl) AS acl
                WHERE ns.nspname='trading' AND acl.grantee=runtime.oid AND acl.grantor=owner.oid
                  AND acl.privilege_type='USAGE' AND NOT acl.is_grantable
              )
              AND NOT EXISTS (
                SELECT FROM schemas AS ns WHERE has_schema_privilege(runtime.oid,ns.oid,'USAGE')<>(ns.nspname='trading')
                  OR has_schema_privilege(runtime.oid,ns.oid,'CREATE,USAGE WITH GRANT OPTION')
              )
              AND NOT EXISTS (
                SELECT FROM schemas AS ns CROSS JOIN LATERAL aclexplode(ns.nspacl) AS acl
                WHERE ns.nspname='trading' AND acl.grantee=0
              )
              AND NOT EXISTS (
                SELECT FROM relations AS t WHERE CASE
                  WHEN t.relkind IN ('r','p','v','m','f') THEN has_table_privilege(runtime.oid,t.oid,
                    'SELECT,INSERT,UPDATE,DELETE,TRUNCATE,REFERENCES,TRIGGER,MAINTAIN')
                  WHEN t.relkind='S' THEN has_sequence_privilege(runtime.oid,t.oid,'USAGE,SELECT,UPDATE')
                  ELSE false END
              )
              AND NOT EXISTS (
                SELECT FROM expected AS e WHERE NOT EXISTS (
                  SELECT FROM columns AS c CROSS JOIN LATERAL aclexplode(c.attacl) AS acl
                  WHERE c.nspname='trading' AND c.relname=e.table_name AND c.attname=e.column_name
                    AND acl.grantee=runtime.oid AND acl.grantor=owner.oid
                    AND acl.privilege_type=e.privilege AND NOT acl.is_grantable
                )
              )
              AND NOT EXISTS (
                SELECT FROM columns AS c CROSS JOIN (VALUES ('SELECT'),('INSERT'),('UPDATE'),('REFERENCES')) AS p(privilege)
                WHERE has_column_privilege(runtime.oid,c.oid,c.attnum,p.privilege)<>EXISTS (
                  SELECT FROM expected AS e WHERE c.nspname='trading' AND c.relname=e.table_name
                    AND c.attname=e.column_name AND p.privilege=e.privilege
                ) OR has_column_privilege(runtime.oid,c.oid,c.attnum,p.privilege || ' WITH GRANT OPTION')
              )
              AND NOT EXISTS (
                SELECT FROM columns AS c CROSS JOIN LATERAL aclexplode(c.attacl) AS acl
                WHERE c.nspname='trading' AND c.relname IN (SELECT table_name FROM expected) AND acl.grantee=0
              )
              AND NOT EXISTS (
                SELECT FROM expected_routines AS e WHERE NOT EXISTS (
                  SELECT FROM pg_catalog.pg_proc AS fn CROSS JOIN LATERAL aclexplode(fn.proacl) AS acl
                  WHERE fn.oid=e.oid AND acl.grantee=runtime.oid AND acl.grantor=owner.oid
                    AND acl.privilege_type='EXECUTE' AND NOT acl.is_grantable
                )
              )
              AND NOT EXISTS (
                SELECT FROM expected_routines AS e JOIN pg_catalog.pg_proc AS fn ON fn.oid=e.oid
                CROSS JOIN LATERAL aclexplode(coalesce(fn.proacl,acldefault('f',fn.proowner))) AS acl
                WHERE acl.grantee<>owner.oid AND (acl.grantee<>runtime.oid OR acl.grantor<>owner.oid
                  OR acl.privilege_type<>'EXECUTE' OR acl.is_grantable)
              )
              AND NOT EXISTS (
                SELECT FROM pg_catalog.pg_proc AS fn JOIN schemas AS ns ON ns.oid=fn.pronamespace
                WHERE has_schema_privilege(runtime.oid,ns.oid,'USAGE') AND has_function_privilege(runtime.oid,fn.oid,'EXECUTE')
                  AND NOT EXISTS (SELECT FROM expected_routines AS e WHERE e.oid=fn.oid)
              )
            FROM pg_catalog.pg_roles AS owner, pg_catalog.pg_roles AS runtime
            WHERE owner.rolname=? AND runtime.rolname=?
            """.formatted(expectedColumns(), ROUTINES.stream().map(routine -> "(to_regprocedure('" + routine.signature() + "'))")
                    .collect(Collectors.joining(", ")));

    private PostgresProtectiveExitGrantProvisioner() {}

    public record Scope(String database, int port, String owner, String runtime) {
        public Scope {
            if (!identifier(database) || !identifier(owner) || !identifier(runtime)
                    || owner.equals(runtime) || port < 1 || port > 65535 || port == 5432) {
                throw new IllegalArgumentException("PROTECTIVE_EXIT_GRANT_SCOPE_INVALID");
            }
        }

        private static boolean identifier(String value) {
            return value != null && value.matches("[a-z][a-z0-9_]{0,62}")
                    && !value.startsWith("pg_") && !value.equals("public");
        }
    }

    public static void provisionDormant(DataSource owner, Scope scope) throws SQLException {
        Objects.requireNonNull(scope);
        var definitions = definitions();
        try (var connection = owner.getConnection()) {
            require(connection.getAutoCommit() && !connection.isReadOnly());
            connection.setAutoCommit(false);
            try {
                require(matchesTarget(connection, scope));
                var runtime = '"' + scope.runtime() + '"';
                for (var definition : definitions) {
                    var signature = definition.routine().signature();
                    var present = readBoolean(connection, ROUTINE_PRESENT, signature);
                    require(present != null);
                    if (!present) execute(connection, definition.ddl());
                    require(matchesRoutine(connection, scope, definition));
                    execute(connection, "REVOKE ALL PRIVILEGES ON FUNCTION " + signature + " FROM PUBLIC",
                            "GRANT EXECUTE ON FUNCTION " + signature + " TO " + runtime);
                }
                execute(connection,
                        "REVOKE ALL PRIVILEGES ON FUNCTION trading.protective_exit_claim_advance_only() FROM PUBLIC",
                        "REVOKE ALL PRIVILEGES ON FUNCTION trading.protective_exit_fill_append_only() FROM PUBLIC",
                        "GRANT USAGE ON SCHEMA trading TO " + runtime);
                for (var grant : COLUMN_GRANTS) {
                    execute(connection, "GRANT " + grant.privilege() + " (" + grant.columns() + ") ON TABLE trading."
                            + grant.table() + " TO " + runtime);
                }
                require(yes(connection, GRANTS, scope.owner(), scope.runtime()));
                connection.commit();
            } catch (SQLException | RuntimeException failure) {
                try {
                    connection.rollback();
                } catch (SQLException rollbackFailure) {
                    failure.addSuppressed(rollbackFailure);
                }
                throw failure;
            }
        }
    }

    /** Read back the exact contract using catalog SELECTs. */
    public static boolean verifyDormant(Connection owner, Scope scope) throws SQLException {
        Objects.requireNonNull(scope);
        if (!matchesTarget(owner, scope)) return false;
        for (var definition : definitions()) {
            if (!matchesRoutine(owner, scope, definition)) return false;
        }
        return yes(owner, GRANTS, scope.owner(), scope.runtime());
    }

    private static boolean matchesTarget(Connection connection, Scope scope) throws SQLException {
        return yes(connection, TARGET, scope.database(), scope.port(), scope.owner())
                && yes(connection, SCHEMA, scope.owner(), scope.runtime());
    }

    private static boolean matchesRoutine(Connection connection, Scope scope, Definition definition) throws SQLException {
        var routine = definition.routine();
        return yes(connection, ROUTINE_SCOPE, routine.signature(), scope.owner(), routine.result(), definition.body());
    }

    private static String expectedColumns() {
        return COLUMN_GRANTS.stream().flatMap(grant -> Arrays.stream(grant.columns().split(", "))
                .map(column -> "('" + grant.table() + "','" + column + "','" + grant.privilege() + "')"))
                .collect(Collectors.joining(", "));
    }

    private static List<Definition> definitions() throws SQLException {
        try (var resource = PostgresProtectiveExitGrantProvisioner.class.getResourceAsStream(RESOURCE)) {
            require(resource != null);
            var sql = new String(resource.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n");
            var matches = ROUTINE_DDL.matcher(sql);
            var result = new ArrayList<Definition>();
            for (var routine : ROUTINES) {
                require(matches.find() && routine.name().equals(matches.group(1)));
                result.add(new Definition(routine, matches.group(), matches.group(3)));
            }
            require(!matches.find());
            return List.copyOf(result);
        } catch (IOException failure) {
            throw new SQLException(FAILURE, failure);
        }
    }

    private static boolean yes(Connection connection, String sql, Object... values) throws SQLException {
        return Boolean.TRUE.equals(readBoolean(connection, sql, values));
    }

    private static Boolean readBoolean(Connection connection, String sql, Object... values) throws SQLException {
        try (var statement = connection.prepareStatement(sql)) {
            statement.setQueryTimeout(5);
            for (int i = 0; i < values.length; i++) statement.setObject(i + 1, values[i]);
            try (var rows = statement.executeQuery()) {
                if (!rows.next()) return null;
                var result = rows.getObject(1, Boolean.class);
                return rows.next() ? null : result;
            }
        }
    }

    private static void execute(Connection connection, String... commands) throws SQLException {
        try (var statement = connection.createStatement()) {
            statement.setQueryTimeout(5);
            for (var command : commands) statement.execute(command);
        }
    }

    private static void require(boolean verified) throws SQLException {
        if (!verified) throw new SQLException(FAILURE);
    }
}
