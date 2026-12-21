package com.kitehybrid.platform.operator.infrastructure;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javax.sql.DataSource;

/** Owner-side provisioning and readback for dedicated, dormant V27 ownership roles. */
public final class PostgresEodOwnershipGrantProvisioner {
    private static final String FAILURE = "EOD_OWNERSHIP_V27_GRANTS_UNVERIFIED";

    private record Table(String name, List<String> columns) {}

    private static final List<Table> APPROVAL_TABLES = List.of(
            new Table("eod_approved_ownership_snapshots", List.of("snapshot_id", "account_id", "session_id",
                    "trading_date", "calendar_fingerprint", "captured_at", "approved_at", "owned_entry_count")),
            new Table("eod_approved_owned_entries", List.of("snapshot_id", "entry_order_id", "instrument_id",
                    "initial_idempotency_key", "initial_quantity", "initial_limit_price", "initial_disclosed_quantity")),
            new Table("eod_approved_settlement_pins", List.of("snapshot_id", "entry_order_id", "settled_version",
                    "reconciliation_id", "filled_units")));
    private static final Table PIN_ORDERS = new Table("orders", List.of("order_id", "version", "updated_at",
            "instrument_id", "idempotency_key", "created_at", "side", "product", "order_type", "validity", "variety",
            "failure_category", "broker_order_id", "broker_correlation_id", "state", "quantity"));
    private static final Table INVENTORY_ORDER_TERMS = new Table("orders",
            List.of("limit_price", "trigger_price", "disclosed_quantity"));
    private static final Table READER_ORDERS = new Table("orders", Stream.concat(PIN_ORDERS.columns().stream(),
            INVENTORY_ORDER_TERMS.columns().stream()).toList());
    private static final Table DECISIONS = new Table("reconciliation_decisions", List.of("order_id",
            "reconciliation_id", "observed_at", "state_before", "state_after", "outcome", "local_version"));
    private static final Table TRADES = new Table("reconciliation_trades", List.of("reconciliation_id",
            "broker_order_id", "broker_trade_id", "quantity", "price", "filled_at"));

    private static final String EXPECTED = Stream.of(
                    expectedRows(APPROVAL_TABLES, true, true), expectedRows(List.of(PIN_ORDERS, DECISIONS), true, false),
                    expectedRows(List.of(INVENTORY_ORDER_TERMS, TRADES), false, false))
            .flatMap(rows -> rows).collect(Collectors.joining(", "));

    private static final String SCOPE = """
            WITH scope AS (SELECT CAST(? AS name) AS owner_name, CAST(? AS name) AS producer_name,
                                  CAST(? AS name) AS reader_name),
            runtime AS (
                SELECT r.*, r.rolname=scope.producer_name AS is_producer
                FROM pg_catalog.pg_roles AS r CROSS JOIN scope
                WHERE r.rolname IN (scope.producer_name,scope.reader_name)
            ), expected(table_name,column_name,producer_select,producer_insert) AS (VALUES %s)
            """.formatted(EXPECTED);

    private static final String TARGET_SCOPE = """
            SELECT pg_catalog.current_database()=? AND pg_catalog.inet_server_port()=? AND current_user=?
              AND pg_catalog.inet_server_addr() IN ('127.0.0.1'::inet,'::1'::inet)
              AND pg_catalog.current_setting('server_version_num')::integer>=170000
              AND pg_catalog.current_setting('session_replication_role')='origin'
            """;

    private static final String TARGET = "/* EOD_OWNERSHIP_TARGET */\n" + TARGET_SCOPE;
    private static final String RUNTIME_TARGET = "/* EOD_OWNERSHIP_RUNTIME_TARGET */\n" + TARGET_SCOPE + """
              AND session_user=current_user
              AND (pg_catalog.current_setting('transaction_read_only')='on')=?
              AND pg_catalog.current_setting('transaction_isolation')=
                CASE pg_catalog.current_setting('transaction_read_only')
                  WHEN 'on' THEN 'repeatable read' ELSE 'read committed'
                END
            """;

    private static final String INSTALLED_SCHEMA = SCOPE + """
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
                RAISE EXCEPTION 'EOD_APPROVED_OWNERSHIP_IMMUTABLE';
            END;$body$
              AND NOT EXISTS (
                SELECT FROM (SELECT DISTINCT table_name,producer_insert FROM expected) AS e
                WHERE NOT EXISTS (
                  SELECT FROM pg_catalog.pg_class AS t
                  WHERE t.relnamespace=ns.oid AND t.relname=e.table_name AND t.relowner=owner.oid
                    AND t.relkind='r' AND t.relpersistence='p' AND NOT t.relrowsecurity AND NOT t.relforcerowsecurity
                    AND NOT t.relhasrules
                    AND NOT EXISTS (SELECT FROM pg_catalog.pg_inherits WHERE inhrelid=t.oid OR inhparent=t.oid)
                    AND NOT EXISTS (
                      SELECT FROM expected AS col WHERE col.table_name=e.table_name AND NOT EXISTS (
                        SELECT FROM pg_catalog.pg_attribute AS a WHERE a.attrelid=t.oid AND a.attnum>0
                          AND NOT a.attisdropped AND a.attname=col.column_name
                          AND (NOT e.producer_insert OR (a.attnotnull AND NOT a.atthasdef
                                AND a.attidentity='' AND a.attgenerated=''))
                      )
                    )
                    AND (NOT e.producer_insert OR (
                      (SELECT count(*) FROM pg_catalog.pg_attribute
                       WHERE attrelid=t.oid AND attnum>0 AND NOT attisdropped)
                        =(SELECT count(*) FROM expected WHERE table_name=e.table_name)
                      AND (SELECT count(*)=1 AND bool_and(g.tgname=e.table_name || '_append_only'
                             AND g.tgfoid=guard.oid AND g.tgtype=58 AND g.tgenabled IN ('O','A')
                             AND g.tgqual IS NULL AND g.tgattr::text='' AND g.tgnargs=0)
                           FROM pg_catalog.pg_trigger AS g WHERE g.tgrelid=t.oid AND NOT g.tgisinternal)
                    ))
                )
              )
            FROM scope, pg_catalog.pg_database AS db, pg_catalog.pg_roles AS owner, pg_catalog.pg_namespace AS ns,
                 pg_catalog.pg_proc AS guard, pg_catalog.pg_language AS lang
            WHERE db.datname=pg_catalog.current_database() AND owner.rolname=scope.owner_name AND ns.nspname='trading'
              AND guard.oid=pg_catalog.to_regprocedure('trading.eod_approved_ownership_append_only()')
              AND lang.oid=guard.prolang
            """;

    private static final String SCHEMA = "/* EOD_OWNERSHIP_SCHEMA */\n" + INSTALLED_SCHEMA + """
              AND NOT EXISTS (SELECT FROM runtime AS r WHERE r.rolcanlogin)
              AND (SELECT count(*)=1 AND bool_and(success AND type='SQL' AND checksum IS NOT NULL
                    AND script='V27__approved_eod_ownership.sql') FROM public.flyway_schema_history WHERE version='27')
            """;

    // The runtime roles have no access to the owner's migration history.
    private static final String RUNTIME_SCHEMA = "/* EOD_OWNERSHIP_RUNTIME_SCHEMA */\n" + INSTALLED_SCHEMA + """
              AND EXISTS (SELECT FROM runtime AS r WHERE r.rolname=current_user AND r.rolcanlogin)
            """;

    private static final String PRIVILEGES = "/* EOD_OWNERSHIP_PRIVILEGES */\n" + SCOPE + """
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
                WHERE (p.privilege='SELECT' AND (NOT r.is_producer OR e.producer_select))
                   OR (p.privilege='INSERT' AND r.is_producer AND e.producer_insert)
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
                WHERE t.nspname='trading' AND t.relname IN (SELECT table_name FROM expected WHERE producer_insert)
                  AND acl.grantee<>owner.oid
              )
              AND NOT EXISTS (
                SELECT FROM columns AS c CROSS JOIN LATERAL pg_catalog.aclexplode(c.attacl) AS acl
                WHERE acl.grantee<>owner.oid AND (
                    acl.grantee IN (SELECT oid FROM runtime)
                    OR (c.nspname='trading' AND c.relname IN (
                        SELECT table_name FROM expected WHERE producer_insert OR acl.grantee=0
                    ))
                  )
                  AND NOT EXISTS (SELECT FROM allowed AS a WHERE a.grantee=acl.grantee AND a.relation=c.oid
                    AND a.attnum=c.attnum AND a.privilege=acl.privilege_type AND acl.grantor=owner.oid AND NOT acl.is_grantable)
              )
              AND NOT EXISTS (
                SELECT FROM runtime AS r CROSS JOIN schemas AS s JOIN pg_catalog.pg_proc AS fn ON fn.pronamespace=s.oid
                WHERE pg_catalog.has_function_privilege(r.oid,fn.oid,'EXECUTE')
                  AND (pg_catalog.has_schema_privilege(r.oid,s.oid,'USAGE') OR fn.proowner=r.oid)
              )
              AND NOT EXISTS (
                SELECT FROM pg_catalog.pg_proc AS fn
                CROSS JOIN LATERAL pg_catalog.aclexplode(coalesce(fn.proacl,pg_catalog.acldefault('f',fn.proowner))) AS acl
                WHERE fn.oid=pg_catalog.to_regprocedure('trading.eod_approved_ownership_append_only()')
                  AND acl.grantee<>owner.oid
              )
            FROM scope JOIN pg_catalog.pg_roles AS owner ON owner.rolname=scope.owner_name
            """;

    private PostgresEodOwnershipGrantProvisioner() {}

    public record Scope(String database, int port, String owner, String producer, String reader) {
        public Scope {
            if (!identifier(database) || !identifier(owner) || !identifier(producer) || !identifier(reader)
                    || owner.equals(producer) || owner.equals(reader) || producer.equals(reader)
                    || port < 1 || port > 65535 || port == 5432) {
                throw new IllegalArgumentException("EOD_OWNERSHIP_V27_SCOPE_INVALID");
            }
        }

        private static boolean identifier(String value) {
            return value != null && value.matches("[a-z][a-z0-9_]{0,62}")
                    && !value.startsWith("pg_") && !value.equals("public");
        }
    }

    /** Grant only the V27 columns and required upstream reads without changing either role's login state. */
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

    /** Verify the dedicated V27 scope through catalog reads without applying grants. */
    public static boolean verifyDormant(Connection owner, Scope scope) throws SQLException {
        Objects.requireNonNull(scope);
        return matchesInstalledScope(owner, scope) && matchesPrivileges(owner, scope);
    }

    static boolean verifyReader(Connection connection, Scope scope) throws SQLException {
        return verifyRuntime(connection, scope, scope.reader(), true);
    }

    static boolean verifyProducer(Connection connection, Scope scope) throws SQLException {
        return verifyRuntime(connection, scope, scope.producer(), false);
    }

    private static boolean verifyRuntime(Connection connection, Scope scope, String role, boolean readOnly)
            throws SQLException {
        return yes(connection, RUNTIME_TARGET, scope.database(), scope.port(), role, readOnly)
                && yes(connection, RUNTIME_SCHEMA, scope.owner(), scope.producer(), scope.reader())
                && matchesPrivileges(connection, scope);
    }

    private static Stream<String> expectedRows(List<Table> tables, boolean producerSelect, boolean producerInsert) {
        return tables.stream().flatMap(table -> table.columns().stream().map(column -> "('" + table.name()
                + "','" + column + "'," + producerSelect + "," + producerInsert + ")"));
    }

    private static boolean matchesInstalledScope(Connection owner, Scope scope) throws SQLException {
        return yes(owner, TARGET, scope.database(), scope.port(), scope.owner())
                && yes(owner, SCHEMA, scope.owner(), scope.producer(), scope.reader());
    }

    private static boolean matchesPrivileges(Connection owner, Scope scope) throws SQLException {
        return yes(owner, PRIVILEGES, scope.owner(), scope.producer(), scope.reader());
    }

    private static void applyGrants(Connection owner, Scope scope) throws SQLException {
        var producer = '"' + scope.producer() + '"';
        var reader = '"' + scope.reader() + '"';
        var both = producer + ", " + reader;
        try (var grant = owner.createStatement()) {
            grant.setQueryTimeout(5);
            grant.execute("GRANT USAGE ON SCHEMA trading TO " + both);
            for (var table : APPROVAL_TABLES) {
                grant.execute(columnGrant("SELECT", table, both));
                grant.execute(columnGrant("INSERT", table, producer));
            }
            grant.execute(columnGrant("SELECT", PIN_ORDERS, producer));
            grant.execute(columnGrant("SELECT", READER_ORDERS, reader));
            grant.execute(columnGrant("SELECT", DECISIONS, both));
            grant.execute(columnGrant("SELECT", TRADES, reader));
        }
    }

    private static String columnGrant(String privilege, Table table, String grantees) {
        return "GRANT " + privilege + " (" + String.join(", ", table.columns()) + ") ON TABLE trading."
                + table.name() + " TO " + grantees;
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
