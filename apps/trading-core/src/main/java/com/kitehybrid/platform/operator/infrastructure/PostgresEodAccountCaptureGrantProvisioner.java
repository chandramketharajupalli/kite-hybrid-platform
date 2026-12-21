package com.kitehybrid.platform.operator.infrastructure;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;
import javax.sql.DataSource;

/** Commissioning and runtime verification for the two dedicated V26 capture roles. */
public final class PostgresEodAccountCaptureGrantProvisioner {
    private static final String FAILURE = "EOD_CAPTURE_V26_GRANTS_UNVERIFIED";

    private record Table(String name, List<String> columns) {}

    private static final List<Table> TABLES = List.of(
            new Table("eod_account_captures", List.of("account_id", "session_id", "trading_date",
                    "calendar_fingerprint", "captured_at", "owned_entry_count")),
            new Table("eod_account_owned_entries", List.of("account_id", "session_id", "trading_date", "entry_order_id")),
            new Table("eod_account_positions", List.of("account_id", "session_id", "trading_date", "entry_order_id",
                    "instrument_id", "entry_version", "opened_units", "initial_idempotency_key", "initial_quantity",
                    "initial_limit_price", "initial_disclosed_quantity")));

    private static final String EXPECTED_COLUMNS = TABLES.stream()
            .flatMap(table -> table.columns().stream().map(column -> "('" + table.name() + "','" + column + "')"))
            .collect(Collectors.joining(", "));
    private static final String CAPTURE_SCOPE = """
            WITH scope AS (SELECT CAST(? AS name) AS owner_name, CAST(? AS name) AS publisher_name,
                                  CAST(? AS name) AS reader_name),
            runtime AS (
                SELECT role.*, role.rolname=scope.publisher_name AS can_insert
                FROM pg_catalog.pg_roles AS role CROSS JOIN scope
                WHERE role.rolname IN (scope.publisher_name,scope.reader_name)
            ),
            expected(table_name,column_name) AS (VALUES %s)
            """.formatted(EXPECTED_COLUMNS);

    private static final String TARGET_SCOPE = """
            SELECT pg_catalog.current_database()=? AND pg_catalog.inet_server_port()=?
                AND pg_catalog.inet_server_addr() IN ('127.0.0.1'::inet,'::1'::inet)
                AND pg_catalog.current_setting('server_version_num')::integer >= 170000
                AND pg_catalog.current_setting('session_replication_role')='origin'
                AND current_user=?
            """;

    private static final String TARGET = "/* EOD_CAPTURE_TARGET */\n" + TARGET_SCOPE;
    private static final String RUNTIME_TARGET = "/* EOD_CAPTURE_RUNTIME_TARGET */\n" + TARGET_SCOPE + """
                AND session_user=current_user
                AND (pg_catalog.current_setting('transaction_read_only')='on')=?
            """;

    private static final String INSTALLED_SCHEMA = CAPTURE_SCOPE + """
            SELECT db.datdba=owner.oid AND db.datallowconn AND NOT db.datistemplate AND ns.nspowner=owner.oid
              AND (SELECT count(*)=2 FROM runtime)
              AND NOT EXISTS (
                SELECT FROM runtime AS r WHERE r.rolinherit OR r.rolsuper OR r.rolcreatedb
                  OR r.rolcreaterole OR r.rolreplication OR r.rolbypassrls
                  OR pg_catalog.has_parameter_privilege(r.oid,'session_replication_role','SET')
                  OR NOT pg_catalog.has_database_privilege(r.oid,db.oid,'CONNECT')
                  OR pg_catalog.has_database_privilege(r.oid,db.oid,'CREATE,TEMPORARY,CONNECT WITH GRANT OPTION')
              )
              AND NOT EXISTS (SELECT FROM pg_catalog.pg_auth_members AS m
                  WHERE m.member IN (SELECT oid FROM runtime) OR m.roleid IN (SELECT oid FROM runtime))
              AND guard.proowner=owner.oid AND NOT guard.prosecdef AND NOT guard.proretset
              AND guard.prorettype='pg_catalog.trigger'::regtype AND guard.prokind='f' AND guard.provolatile='v'
              AND guard.proconfig=ARRAY['search_path=pg_catalog']::text[] AND lang.lanname='plpgsql'
              AND pg_catalog.btrim(pg_catalog.replace(guard.prosrc,pg_catalog.chr(13),''),pg_catalog.chr(10))=$body$BEGIN
                RAISE EXCEPTION 'EOD_ACCOUNT_CAPTURE_IMMUTABLE';
            END;$body$
              AND NOT EXISTS (
                SELECT FROM (SELECT DISTINCT table_name FROM expected) AS e
                WHERE NOT EXISTS (
                  SELECT FROM pg_catalog.pg_class AS t
                  WHERE t.relnamespace=ns.oid AND t.relname=e.table_name AND t.relowner=owner.oid
                    AND t.relkind='r' AND t.relpersistence='p' AND NOT t.relrowsecurity AND NOT t.relforcerowsecurity
                    AND NOT t.relhasrules
                    AND NOT EXISTS (SELECT FROM pg_catalog.pg_inherits WHERE inhrelid=t.oid OR inhparent=t.oid)
                    AND (SELECT count(*) FROM pg_catalog.pg_attribute
                         WHERE attrelid=t.oid AND attnum>0 AND NOT attisdropped)
                        =(SELECT count(*) FROM expected WHERE table_name=e.table_name)
                    AND NOT EXISTS (
                      SELECT FROM expected AS col WHERE col.table_name=e.table_name AND NOT EXISTS (
                        SELECT FROM pg_catalog.pg_attribute AS a WHERE a.attrelid=t.oid AND a.attnum>0
                          AND NOT a.attisdropped AND a.attname=col.column_name AND a.attnotnull
                          AND NOT a.atthasdef AND a.attidentity='' AND a.attgenerated=''
                      )
                    )
                    AND (SELECT count(*)=1 AND bool_and(g.tgname=e.table_name || '_append_only'
                           AND g.tgfoid=guard.oid AND g.tgtype=58 AND g.tgenabled IN ('O','A')
                           AND g.tgqual IS NULL AND g.tgattr::text='' AND g.tgnargs=0)
                         FROM pg_catalog.pg_trigger AS g WHERE g.tgrelid=t.oid AND NOT g.tgisinternal)
                )
              )
            FROM scope, pg_catalog.pg_database AS db, pg_catalog.pg_roles AS owner, pg_catalog.pg_namespace AS ns,
                 pg_catalog.pg_proc AS guard, pg_catalog.pg_language AS lang
            WHERE db.datname=pg_catalog.current_database() AND owner.rolname=scope.owner_name AND ns.nspname='trading'
              AND guard.oid=pg_catalog.to_regprocedure('trading.eod_account_capture_append_only()') AND lang.oid=guard.prolang
            """;

    private static final String SCHEMA = "/* EOD_CAPTURE_SCHEMA */\n" + INSTALLED_SCHEMA + """
              AND NOT EXISTS (SELECT FROM runtime AS r WHERE r.rolcanlogin)
              AND (SELECT count(*)=1 AND bool_and(success AND type='SQL' AND checksum IS NOT NULL
                    AND script='V26__eod_account_captures.sql')
                   FROM public.flyway_schema_history WHERE version='26')
            """;

    // Runtime credentials have no access to the owner's Flyway history.
    private static final String RUNTIME_SCHEMA = "/* EOD_CAPTURE_RUNTIME_SCHEMA */\n" + INSTALLED_SCHEMA + """
              AND EXISTS (SELECT FROM runtime AS r WHERE r.rolname=current_user AND r.rolcanlogin)
            """;

    private static final String PRIVILEGES = "/* EOD_CAPTURE_PRIVILEGES */\n" + CAPTURE_SCOPE + """
            , schemas AS (
                SELECT oid,nspname,nspacl FROM pg_catalog.pg_namespace
                WHERE nspname !~ '^pg_' AND nspname<>'information_schema'
            ), relations AS (
                SELECT t.oid,t.relname,t.relkind,t.relacl,s.nspname
                FROM pg_catalog.pg_class AS t JOIN schemas AS s ON s.oid=t.relnamespace
            ), columns AS (
                SELECT t.oid,t.relname,t.nspname,a.attnum,a.attname,a.attacl
                FROM relations AS t JOIN pg_catalog.pg_attribute AS a ON a.attrelid=t.oid
                WHERE t.relkind IN ('r','p','v','m','f') AND a.attnum>0 AND NOT a.attisdropped
            ), allowed AS (
                SELECT r.oid AS grantee,c.oid AS relation,c.attnum,p.privilege
                FROM runtime AS r CROSS JOIN columns AS c
                JOIN expected AS e ON c.nspname='trading' AND c.relname=e.table_name AND c.attname=e.column_name
                CROSS JOIN (VALUES ('SELECT'),('INSERT')) AS p(privilege)
                WHERE p.privilege='SELECT' OR r.can_insert
            )
            SELECT (SELECT count(*)=2 FROM runtime)
              AND NOT EXISTS (
                SELECT FROM runtime AS r WHERE NOT EXISTS (
                  SELECT FROM schemas AS s CROSS JOIN LATERAL pg_catalog.aclexplode(s.nspacl) AS acl
                  WHERE s.nspname='trading' AND acl.grantee=r.oid AND acl.grantor=owner.oid
                    AND acl.privilege_type='USAGE' AND NOT acl.is_grantable
                )
              )
              AND NOT EXISTS (
                SELECT FROM runtime AS r CROSS JOIN schemas AS s
                WHERE pg_catalog.has_schema_privilege(r.oid,s.oid,'USAGE')<>(s.nspname='trading')
                  OR pg_catalog.has_schema_privilege(r.oid,s.oid,'CREATE,USAGE WITH GRANT OPTION')
              )
              AND NOT EXISTS (
                SELECT FROM schemas AS s CROSS JOIN LATERAL pg_catalog.aclexplode(s.nspacl) AS acl
                WHERE s.nspname='trading' AND acl.grantee=0
              )
              AND NOT EXISTS (
                SELECT FROM runtime AS r CROSS JOIN relations AS t WHERE CASE
                  WHEN t.relkind IN ('r','p','v','m','f') THEN pg_catalog.has_table_privilege(r.oid,t.oid,
                    'SELECT,INSERT,UPDATE,DELETE,TRUNCATE,REFERENCES,TRIGGER,MAINTAIN')
                  WHEN t.relkind='S' THEN pg_catalog.has_sequence_privilege(r.oid,t.oid,'USAGE,SELECT,UPDATE')
                  ELSE false END
              )
              AND NOT EXISTS (
                SELECT FROM allowed AS a JOIN columns AS c ON c.oid=a.relation AND c.attnum=a.attnum
                WHERE NOT EXISTS (SELECT FROM pg_catalog.aclexplode(c.attacl) AS acl
                    WHERE acl.grantee=a.grantee AND acl.grantor=owner.oid
                      AND acl.privilege_type=a.privilege AND NOT acl.is_grantable)
              )
              AND NOT EXISTS (
                SELECT FROM runtime AS r CROSS JOIN columns AS c
                CROSS JOIN (VALUES ('SELECT'),('INSERT'),('UPDATE'),('REFERENCES')) AS p(privilege)
                WHERE pg_catalog.has_column_privilege(r.oid,c.oid,c.attnum,p.privilege)<>EXISTS (
                  SELECT FROM allowed AS a WHERE a.grantee=r.oid AND a.relation=c.oid AND a.attnum=c.attnum
                    AND a.privilege=p.privilege
                ) OR pg_catalog.has_column_privilege(r.oid,c.oid,c.attnum,p.privilege || ' WITH GRANT OPTION')
              )
              AND NOT EXISTS (
                SELECT FROM relations AS t CROSS JOIN LATERAL pg_catalog.aclexplode(t.relacl) AS acl
                WHERE t.nspname='trading' AND t.relname IN (SELECT table_name FROM expected) AND acl.grantee<>owner.oid
              )
              AND NOT EXISTS (
                SELECT FROM columns AS c CROSS JOIN LATERAL pg_catalog.aclexplode(c.attacl) AS acl
                WHERE c.nspname='trading' AND c.relname IN (SELECT table_name FROM expected) AND acl.grantee<>owner.oid
                  AND NOT EXISTS (SELECT FROM allowed AS a WHERE a.grantee=acl.grantee AND a.relation=c.oid
                    AND a.attnum=c.attnum AND a.privilege=acl.privilege_type AND acl.grantor=owner.oid AND NOT acl.is_grantable)
              )
              AND NOT EXISTS (
                SELECT FROM pg_catalog.pg_proc AS fn
                CROSS JOIN LATERAL pg_catalog.aclexplode(coalesce(fn.proacl,pg_catalog.acldefault('f',fn.proowner))) AS acl
                WHERE fn.oid=pg_catalog.to_regprocedure('trading.eod_account_capture_append_only()') AND acl.grantee<>owner.oid
              )
              AND NOT EXISTS (
                SELECT FROM runtime AS r CROSS JOIN schemas AS s JOIN pg_catalog.pg_proc AS fn ON fn.pronamespace=s.oid
                WHERE pg_catalog.has_schema_privilege(r.oid,s.oid,'USAGE') AND pg_catalog.has_function_privilege(r.oid,fn.oid,'EXECUTE')
              )
            FROM scope JOIN pg_catalog.pg_roles AS owner ON owner.rolname=scope.owner_name
            """;

    private PostgresEodAccountCaptureGrantProvisioner() {}

    public record Scope(String database, int port, String owner, String publisher, String reader) {
        public Scope {
            if (!identifier(database) || !identifier(owner) || !identifier(publisher) || !identifier(reader)
                    || owner.equals(publisher) || owner.equals(reader) || publisher.equals(reader)
                    || port < 1 || port > 65535 || port == 5432) {
                throw new IllegalArgumentException("EOD_CAPTURE_V26_SCOPE_INVALID");
            }
        }

        private static boolean identifier(String value) {
            return value != null && value.matches("[a-z][a-z0-9_]{0,62}")
                    && !value.startsWith("pg_") && !value.equals("public");
        }
    }

    /** Apply only the capture grants. Both runtime roles keep their existing NOLOGIN state. */
    public static void provisionDormant(DataSource owner, Scope scope) throws SQLException {
        Objects.requireNonNull(scope);
        try (var connection = owner.getConnection()) {
            require(connection.getAutoCommit() && !connection.isReadOnly());
            connection.setAutoCommit(false);
            try {
                require(matchesInstalledScope(connection, scope));
                applyGrants(connection, scope);
                require(matchesPrivileges(connection, scope));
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

    /** Check installed V26 and actual grants using catalog reads only. */
    public static boolean verifyDormant(Connection owner, Scope scope) throws SQLException {
        Objects.requireNonNull(scope);
        return matchesInstalledScope(owner, scope) && matchesPrivileges(owner, scope);
    }

    static boolean verifyReader(Connection connection, Scope scope) throws SQLException {
        return verifyRuntime(connection, scope, scope.reader(), true);
    }

    static boolean verifyPublisher(Connection connection, Scope scope) throws SQLException {
        return verifyRuntime(connection, scope, scope.publisher(), false);
    }

    private static boolean verifyRuntime(Connection connection, Scope scope, String role, boolean readOnly)
            throws SQLException {
        return yes(connection, RUNTIME_TARGET, scope.database(), scope.port(), role, readOnly)
                && yes(connection, RUNTIME_SCHEMA, scope.owner(), scope.publisher(), scope.reader())
                && matchesPrivileges(connection, scope);
    }

    private static boolean matchesInstalledScope(Connection connection, Scope scope) throws SQLException {
        return yes(connection, TARGET, scope.database(), scope.port(), scope.owner())
                && yes(connection, SCHEMA, scope.owner(), scope.publisher(), scope.reader());
    }

    private static boolean matchesPrivileges(Connection connection, Scope scope) throws SQLException {
        return yes(connection, PRIVILEGES, scope.owner(), scope.publisher(), scope.reader());
    }

    private static void applyGrants(Connection connection, Scope scope) throws SQLException {
        var publisher = '"' + scope.publisher() + '"';
        var reader = '"' + scope.reader() + '"';
        try (var statement = connection.createStatement()) {
            statement.setQueryTimeout(5);
            statement.execute("GRANT USAGE ON SCHEMA trading TO " + publisher + ", " + reader);
            for (var table : TABLES) {
                var suffix = " (" + String.join(", ", table.columns()) + ") ON TABLE trading." + table.name() + " TO ";
                statement.execute("GRANT SELECT" + suffix + publisher + ", " + reader);
                statement.execute("GRANT INSERT" + suffix + publisher);
            }
        }
    }

    private static boolean yes(Connection connection, String sql, Object... values) throws SQLException {
        try (var statement = connection.prepareStatement(sql)) {
            statement.setQueryTimeout(5);
            for (int i = 0; i < values.length; i++) statement.setObject(i + 1, values[i]);
            try (var rows = statement.executeQuery()) {
                return rows.next() && Boolean.TRUE.equals(rows.getObject(1, Boolean.class)) && !rows.next();
            }
        }
    }

    private static void require(boolean verified) throws SQLException {
        if (!verified) throw new SQLException(FAILURE);
    }
}
