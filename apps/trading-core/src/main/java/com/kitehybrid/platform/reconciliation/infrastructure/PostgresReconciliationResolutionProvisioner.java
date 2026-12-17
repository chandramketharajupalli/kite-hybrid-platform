package com.kitehybrid.platform.reconciliation.infrastructure;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Objects;
import javax.sql.DataSource;

/** Explicit provisioning and read-only verification of the V23 resolution boundary. */
public final class PostgresReconciliationResolutionProvisioner {
    private static final String TABLE = "trading.reconciliation_resolutions";
    private static final String FUNCTION = "trading.resolve_reconciliation_audit(uuid,bigint,uuid,uuid)";
    private static final String IMMUTABLE = "trading.reconciliation_resolution_immutable()";
    private static final String SCRIPT = "/db/reconciliation-provisioning/resolve_reconciliation_audit.sql";
    private static final String MIGRATION = "/db/reconciliation-resolution/V23__reconciliation_audit_resolutions.sql";
    private static final String DELIMITER = "$operator_resolution$";
    private static final String FAILURE = "RECONCILIATION_V23_PROVISION_UNVERIFIED";
    private static final String TARGET = """
            SELECT current_database() = ? AND inet_server_port() = ?
              AND inet_server_addr() IN ('127.0.0.1'::inet,'::1'::inet)
              AND current_setting('server_version_num')::integer >= 170000
              AND current_user = ? AND (? OR session_user = current_user)
            """;
    private static final String HISTORY = """
            WITH history AS (SELECT * FROM public.flyway_schema_history)
            SELECT (SELECT count(*) FROM history WHERE version IS NOT NULL) = 11
              AND (SELECT count(DISTINCT version) FROM history WHERE success AND type='SQL'
                   AND version IN ('1','2','3','4','5','6','7','8','9','10','23')) = 11
              AND NOT EXISTS(SELECT FROM history WHERE NOT success OR (version IS NULL AND type <> 'SCHEMA'))
              AND (SELECT version FROM history WHERE version IS NOT NULL ORDER BY installed_rank DESC LIMIT 1) = '23'
              AND EXISTS(SELECT FROM history WHERE version='10'
                    AND script='V10__unique_broker_order_identity.sql' AND description='unique broker order identity')
              AND EXISTS(SELECT FROM history WHERE version='23'
                    AND script='V23__reconciliation_audit_resolutions.sql' AND description='reconciliation audit resolutions')
            """;
    private static final String OBJECT_SCOPE = """
            SELECT receipt.relowner = owner.oid AND receipt.relkind='r' AND receipt.relpersistence='p'
              AND NOT receipt.relrowsecurity AND guard.proowner = owner.oid AND NOT guard.prosecdef
              AND replace(guard.prosrc, chr(13) || chr(10), chr(10)) = ?
              AND (
                SELECT array_agg(attname::text ORDER BY attnum) = ARRAY['adverse_decision_id','recovery_decision_id',
                            'order_id','recovered_order_version','broker_order_id','recorded_at']
                  AND array_agg(format_type(atttypid,atttypmod) ORDER BY attnum) = ARRAY['uuid','uuid','uuid',
                            'bigint','character varying(128)','timestamp with time zone']
                  AND bool_and(attnotnull)
                FROM pg_catalog.pg_attribute WHERE attrelid=receipt.oid AND attnum>0 AND NOT attisdropped
              )
              AND EXISTS (
                SELECT FROM pg_catalog.pg_constraint
                WHERE conrelid=receipt.oid AND contype='p' AND conkey=ARRAY[1]::smallint[] AND convalidated
              )
              AND (
                SELECT count(*)=3 AND count(DISTINCT fk.conkey)=3 FROM pg_catalog.pg_constraint AS fk
                JOIN pg_catalog.pg_attribute AS referenced ON referenced.attrelid=fk.confrelid
                  AND fk.confkey=ARRAY[referenced.attnum]
                WHERE fk.conrelid=receipt.oid AND fk.contype='f' AND fk.convalidated
                  AND ((fk.conkey IN (ARRAY[1]::smallint[],ARRAY[2]::smallint[])
                    AND fk.confrelid='trading.reconciliation_decisions'::regclass AND referenced.attname='reconciliation_id')
                    OR (fk.conkey=ARRAY[3]::smallint[] AND fk.confrelid='trading.orders'::regclass
                    AND referenced.attname='order_id'))
              )
              AND EXISTS (
                SELECT FROM pg_catalog.pg_trigger AS trigger
                WHERE trigger.tgrelid = receipt.oid AND trigger.tgfoid = guard.oid
                  AND trigger.tgname = 'reconciliation_resolution_immutable'
                  AND trigger.tgtype = 27 AND trigger.tgenabled IN ('O','A') AND NOT trigger.tgisinternal
              )
              AND (SELECT count(*)=1 FROM pg_catalog.pg_trigger
                   WHERE tgrelid=receipt.oid AND NOT tgisinternal)
              AND EXISTS (
                SELECT FROM pg_catalog.pg_attrdef
                WHERE adrelid=receipt.oid AND adnum=6 AND pg_get_expr(adbin,adrelid)='clock_timestamp()'
              )
            FROM pg_catalog.pg_class AS receipt, pg_catalog.pg_proc AS guard, pg_catalog.pg_roles AS owner
            WHERE receipt.oid = to_regclass('%s') AND guard.oid = to_regprocedure('%s')
              AND owner.rolname = ? AND NOT owner.rolsuper AND NOT owner.rolcreatedb AND NOT owner.rolcreaterole
              AND NOT owner.rolreplication AND NOT owner.rolbypassrls
            """.formatted(TABLE, IMMUTABLE);
    private static final String FUNCTION_PRESENT = "SELECT to_regprocedure('" + FUNCTION + "') IS NOT NULL";
    private static final String FUNCTION_SCOPE = """
            SELECT fn.proowner = owner.oid AND fn.prosecdef AND fn.prokind='f' AND fn.provolatile='v'
              AND NOT fn.proretset AND fn.prorettype='boolean'::regtype AND lang.lanname='plpgsql'
              AND fn.proconfig = ARRAY['search_path=pg_catalog, pg_temp']::text[] AND fn.prosrc = ?
            FROM pg_catalog.pg_proc AS fn, pg_catalog.pg_language AS lang, pg_catalog.pg_roles AS owner
            WHERE fn.oid = to_regprocedure('%s') AND lang.oid = fn.prolang AND owner.rolname = ?
            """.formatted(FUNCTION);
    private static final String GRANTS = """
            SELECT has_schema_privilege(reader.oid, receipt.relnamespace, 'USAGE')
              AND has_schema_privilege(writer.oid, receipt.relnamespace, 'USAGE')
              AND has_table_privilege(reader.oid, receipt.oid, 'SELECT')
              AND has_function_privilege(writer.oid, fn.oid, 'EXECUTE')
              AND has_table_privilege(reader.oid, (
                SELECT t.oid FROM pg_catalog.pg_class AS t JOIN pg_catalog.pg_namespace AS ns ON ns.oid=t.relnamespace
                WHERE ns.nspname='public' AND t.relname='flyway_schema_history' AND t.relkind='r'
              ), 'SELECT')
              AND has_table_privilege(reader.oid, 'trading.orders', 'SELECT')
              AND has_table_privilege(reader.oid, 'trading.reconciliation_decisions', 'SELECT')
              AND has_table_privilege(reader.oid, 'trading.reconciliation_trades', 'SELECT')
              AND NOT pg_has_role(reader.oid, owner.oid, 'MEMBER')
              AND NOT EXISTS (SELECT FROM pg_catalog.pg_auth_members WHERE member = writer.oid)
              AND NOT has_database_privilege(writer.oid, current_database(), 'CREATE')
              AND NOT EXISTS (
                SELECT FROM pg_catalog.pg_namespace AS schema
                WHERE schema.nspname !~ '^pg_' AND schema.nspname <> 'information_schema'
                  AND has_schema_privilege(writer.oid, schema.oid, 'CREATE')
              )
              AND NOT EXISTS (
                SELECT FROM pg_catalog.pg_roles AS role
                WHERE (role.oid = reader.oid OR pg_has_role(reader.oid, role.oid, 'SET'))
                  AND (role.rolsuper OR role.rolcreatedb OR role.rolcreaterole OR role.rolreplication OR role.rolbypassrls
                    OR has_schema_privilege(role.oid, receipt.relnamespace, 'CREATE')
                    OR has_table_privilege(role.oid, receipt.oid,
                        'INSERT,UPDATE,DELETE,TRUNCATE,REFERENCES,TRIGGER,MAINTAIN,SELECT WITH GRANT OPTION')
                    OR has_any_column_privilege(role.oid, receipt.oid, 'INSERT,UPDATE,REFERENCES,SELECT WITH GRANT OPTION')
                    OR has_function_privilege(role.oid, fn.oid, 'EXECUTE')
                    OR has_function_privilege(role.oid, guard.oid, 'EXECUTE'))
              )
              AND NOT EXISTS (
                SELECT FROM pg_catalog.pg_class AS t JOIN pg_catalog.pg_namespace AS schema ON schema.oid=t.relnamespace
                WHERE schema.nspname !~ '^pg_' AND schema.nspname <> 'information_schema'
                  AND CASE WHEN t.relkind IN ('r','p','v','m','f')
                  THEN has_table_privilege(writer.oid, t.oid, 'SELECT,INSERT,UPDATE,DELETE,TRUNCATE,REFERENCES,TRIGGER,MAINTAIN')
                    OR has_any_column_privilege(writer.oid, t.oid, 'SELECT,INSERT,UPDATE,REFERENCES') ELSE false END
              )
              AND NOT EXISTS (
                SELECT FROM pg_catalog.pg_class AS seq JOIN pg_catalog.pg_namespace AS ns ON ns.oid=seq.relnamespace
                WHERE ns.nspname IN ('trading','public') AND CASE WHEN seq.relkind='S'
                  THEN has_sequence_privilege(writer.oid, seq.oid, 'USAGE,SELECT,UPDATE') ELSE false END
              )
              AND NOT EXISTS (
                SELECT FROM pg_catalog.pg_proc AS p JOIN pg_catalog.pg_namespace AS schema ON schema.oid=p.pronamespace
                WHERE schema.nspname !~ '^pg_' AND schema.nspname <> 'information_schema' AND p.oid <> fn.oid
                  AND has_function_privilege(writer.oid, p.oid, 'EXECUTE')
              )
              AND EXISTS (
                SELECT FROM aclexplode(receipt.relacl) AS acl WHERE acl.grantee = reader.oid
                  AND acl.grantor = owner.oid AND acl.privilege_type = 'SELECT' AND NOT acl.is_grantable
              )
              AND NOT EXISTS (
                SELECT FROM aclexplode(receipt.relacl) AS acl WHERE acl.grantee <> owner.oid
                  AND (acl.grantee <> reader.oid OR acl.grantor <> owner.oid
                    OR acl.privilege_type <> 'SELECT' OR acl.is_grantable)
              )
              AND NOT EXISTS (
                SELECT FROM pg_catalog.pg_attribute AS col CROSS JOIN LATERAL aclexplode(col.attacl) AS acl
                WHERE col.attrelid=receipt.oid AND acl.grantee <> owner.oid
              )
              AND EXISTS (
                SELECT FROM aclexplode(fn.proacl) AS acl WHERE acl.grantee = writer.oid
                  AND acl.grantor = owner.oid AND acl.privilege_type = 'EXECUTE' AND NOT acl.is_grantable
              )
              AND NOT EXISTS (
                SELECT FROM aclexplode(coalesce(fn.proacl, acldefault('f',fn.proowner))) AS acl
                WHERE acl.grantee <> owner.oid AND (acl.grantee <> writer.oid OR acl.grantor <> owner.oid
                  OR acl.privilege_type <> 'EXECUTE' OR acl.is_grantable)
              )
              AND NOT EXISTS (
                SELECT FROM aclexplode(coalesce(guard.proacl, acldefault('f',guard.proowner))) AS acl
                WHERE acl.grantee <> owner.oid
              )
            FROM pg_catalog.pg_class AS receipt, pg_catalog.pg_proc AS fn, pg_catalog.pg_proc AS guard,
                 pg_catalog.pg_roles AS owner, pg_catalog.pg_roles AS reader, pg_catalog.pg_roles AS writer
            WHERE receipt.oid=to_regclass('%s') AND fn.oid=to_regprocedure('%s') AND guard.oid=to_regprocedure('%s')
              AND owner.rolname=? AND reader.rolname=? AND writer.rolname=?
              AND reader.rolcanlogin AND writer.rolcanlogin AND NOT writer.rolsuper AND NOT writer.rolcreatedb
              AND NOT writer.rolcreaterole AND NOT writer.rolreplication AND NOT writer.rolbypassrls
            """.formatted(TABLE, FUNCTION, IMMUTABLE);

    private PostgresReconciliationResolutionProvisioner() {}

    public record Scope(String database, int port, String owner, String runtimeReader, String resolutionWriter) {
        public Scope {
            if (!identifier(database) || !identifier(owner) || !identifier(runtimeReader) || !identifier(resolutionWriter)
                    || port < 1 || port > 65535 || owner.equals(runtimeReader) || owner.equals(resolutionWriter)
                    || runtimeReader.equals(resolutionWriter)) {
                throw new IllegalArgumentException("RECONCILIATION_V23_SCOPE");
            }
        }

        private static boolean identifier(String value) {
            return value != null && !value.startsWith("pg_") && value.matches("[a-z][a-z0-9_]{0,62}");
        }
    }

    /** The supplied connection source must already assume the explicitly named schema owner. */
    public static void provision(DataSource owner, Scope scope) throws SQLException {
        Objects.requireNonNull(scope);
        String script = functionScript();
        String body = functionBody(script);
        try (var connection = owner.getConnection()) {
            if (!connection.getAutoCommit() || connection.isReadOnly()) throw new SQLException(FAILURE);
            connection.setAutoCommit(false);
            try {
                require(matchesSession(connection, scope, scope.owner(), true) && scopeAndHistory(connection, scope));
                if (!yes(connection, FUNCTION_PRESENT)) {
                    execute(connection, script);
                }
                require(yes(connection, FUNCTION_SCOPE, body, scope.owner()));
                String reader = '"' + scope.runtimeReader() + '"';
                String writer = '"' + scope.resolutionWriter() + '"';
                String grantees = "PUBLIC, " + reader + ", " + writer;
                execute(connection,
                        "REVOKE ALL PRIVILEGES ON TABLE " + TABLE + " FROM " + grantees,
                        "REVOKE ALL PRIVILEGES ON FUNCTION " + IMMUTABLE + " FROM " + grantees,
                        "REVOKE ALL PRIVILEGES ON FUNCTION " + FUNCTION + " FROM " + grantees,
                        "GRANT USAGE ON SCHEMA trading TO " + reader + ", " + writer,
                        "GRANT SELECT ON TABLE " + TABLE + " TO " + reader,
                        "GRANT EXECUTE ON FUNCTION " + FUNCTION + " TO " + writer);
                require(yes(connection, GRANTS, scope.owner(), scope.runtimeReader(), scope.resolutionWriter()));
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

    /** Runs under the exact runtime reader in the caller's read-only readiness transaction. */
    public static boolean verify(Connection connection, Scope scope) throws SQLException {
        return matchesSession(connection, scope, scope.runtimeReader(), false)
                && yes(connection, HISTORY) && verifyCatalogs(connection, scope);
    }

    /** Binds the write transaction to the explicit dedicated writer before any function call. */
    public static boolean writerSessionMatches(Connection connection, Scope scope) throws SQLException {
        return matchesSession(connection, scope, scope.resolutionWriter(), false) && verifyCatalogs(connection, scope);
    }

    private static boolean matchesSession(Connection connection, Scope scope, String role, boolean allowRoleSwitch)
            throws SQLException {
        return yes(connection, TARGET, scope.database(), scope.port(), role, allowRoleSwitch);
    }

    private static boolean scopeAndHistory(Connection connection, Scope scope) throws SQLException {
        return yes(connection, HISTORY) && matchesReceiptTable(connection, scope);
    }

    private static boolean verifyCatalogs(Connection connection, Scope scope) throws SQLException {
        return matchesReceiptTable(connection, scope)
                && yes(connection, FUNCTION_SCOPE, functionBody(functionScript()), scope.owner())
                && yes(connection, GRANTS, scope.owner(), scope.runtimeReader(), scope.resolutionWriter());
    }

    private static boolean matchesReceiptTable(Connection connection, Scope scope) throws SQLException {
        return yes(connection, OBJECT_SCOPE, body(resource(MIGRATION), "$$"), scope.owner());
    }

    private static boolean yes(Connection connection, String sql, Object... bindings) throws SQLException {
        try (var statement = connection.prepareStatement(sql)) {
            statement.setQueryTimeout(5);
            for (int i = 0; i < bindings.length; i++) statement.setObject(i + 1, bindings[i]);
            try (var rows = statement.executeQuery()) {
                return rows.next() && Boolean.TRUE.equals(rows.getObject(1, Boolean.class)) && !rows.next();
            }
        }
    }

    private static void execute(Connection connection, String... commands) throws SQLException {
        try (var statement = connection.createStatement()) {
            statement.setQueryTimeout(5);
            for (String command : commands) statement.execute(command);
        }
    }

    private static void require(boolean verified) throws SQLException {
        if (!verified) throw new SQLException(FAILURE);
    }

    static String functionBody(String script) throws SQLException {
        return body(script, DELIMITER);
    }

    private static String body(String script, String delimiter) throws SQLException {
        int start = script.indexOf(delimiter);
        int end = script.lastIndexOf(delimiter);
        if (start < 0 || start == end) throw new SQLException(FAILURE);
        return script.substring(start + delimiter.length(), end);
    }

    static String functionScript() throws SQLException {
        return resource(SCRIPT);
    }

    private static String resource(String path) throws SQLException {
        try (var resource = PostgresReconciliationResolutionProvisioner.class.getResourceAsStream(path)) {
            if (resource == null) throw new SQLException(FAILURE);
            return new String(resource.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n");
        } catch (IOException failure) {
            throw new SQLException(FAILURE, failure);
        }
    }
}
