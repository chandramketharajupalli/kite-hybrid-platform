package com.kitehybrid.platform.orb.infrastructure;

import javax.sql.DataSource;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Explicit owner-side grants and verification for the isolated V31 release review table. */
public final class PostgresNiftyOrbReleaseReviewGrantProvisioner {
    private static final String FAILURE = "V31_ORB_RELEASE_GRANTS_UNVERIFIED";
    private static final String TABLE = "trading.nifty_orb_release_reviews";
    private static final String GUARD = "trading.nifty_orb_release_review_withdrawal_only()";
    private static final String MIGRATION = "/db/nifty-orb-release/V31__nifty_orb_release_reviews.sql";
    private static final int QUERY_TIMEOUT_SECONDS = 5;
    private static final List<String> ISSUANCE = List.of("account_id", "session_id", "trading_date", "instrument_id",
            "revision", "payload", "published_second", "published_nano");
    private static final List<String> WITHDRAWAL = List.of("withdrawn_second", "withdrawn_nano");
    private static final List<String> ALL_COLUMNS = Stream.concat(ISSUANCE.stream(), WITHDRAWAL.stream()).toList();

    private static final String TARGET_SCOPE = """
            SELECT pg_catalog.current_database()=? AND pg_catalog.inet_server_port()=?
              AND pg_catalog.inet_server_addr() IN ('127.0.0.1'::inet,'::1'::inet)
              AND pg_catalog.current_setting('server_version_num')::integer >= 170000
              AND pg_catalog.current_setting('session_replication_role')='origin' AND current_user=?
            """;
    private static final String TARGET = "/* V31_ORB_RELEASE_TARGET */\n" + TARGET_SCOPE;
    private static final String RUNTIME_TARGET = "/* V31_ORB_RELEASE_RUNTIME_TARGET */\n" + TARGET_SCOPE + """
              AND session_user=current_user
              AND NOT pg_catalog.pg_is_in_recovery()
              AND (pg_catalog.current_setting('transaction_read_only')='on')=?
            """;
    private static final String ROLE_SCOPE = """
            WITH scope AS (SELECT CAST(? AS name) AS owner_name, CAST(? AS name) AS writer_name,
                                  CAST(? AS name) AS reader_name),
            runtime AS (
                SELECT r.*, r.rolname=scope.writer_name AS writer
                FROM pg_catalog.pg_roles AS r CROSS JOIN scope
                WHERE r.rolname IN (scope.writer_name,scope.reader_name)
            )
            """;

    private static final String INSTALLED_SCHEMA = ROLE_SCOPE + """
            , expected AS (SELECT CAST(? AS text) AS guard_body)
            SELECT db.datdba=owner.oid AND db.datallowconn AND NOT db.datistemplate
              AND NOT owner.rolsuper AND NOT owner.rolcreatedb AND NOT owner.rolcreaterole
              AND NOT owner.rolreplication AND NOT owner.rolbypassrls
              AND ns.nspname='trading' AND ns.nspowner=owner.oid
              AND receipt.relowner=owner.oid AND receipt.relkind='r' AND receipt.relpersistence='p'
              AND NOT receipt.relrowsecurity AND NOT receipt.relforcerowsecurity AND NOT receipt.relhasrules
              AND NOT EXISTS (SELECT FROM pg_catalog.pg_inherits WHERE inhrelid=receipt.oid OR inhparent=receipt.oid)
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
              AND (
                SELECT count(*)=10
                  AND array_agg(attname::text ORDER BY attnum)=ARRAY['%s']
                  AND array_agg(pg_catalog.format_type(atttypid,atttypmod) ORDER BY attnum)=ARRAY[
                    'text','uuid','date','uuid','bigint','jsonb','bigint','integer','bigint','integer']
                  AND bool_and(attnotnull=(attnum<=8) AND NOT atthasdef AND attidentity='' AND attgenerated='')
                FROM pg_catalog.pg_attribute WHERE attrelid=receipt.oid AND attnum>0 AND NOT attisdropped
              )
              AND (
                SELECT count(*)=7 AND bool_and(convalidated AND NOT condeferrable)
                  AND count(*) FILTER (WHERE contype='p' AND conkey=ARRAY[1,2,3,4,5]::smallint[])=1
                  AND count(*) FILTER (WHERE contype='c')=6
                FROM pg_catalog.pg_constraint WHERE conrelid=receipt.oid AND contype IN ('p','u','f','c')
              )
              AND guard.proowner=owner.oid AND NOT guard.prosecdef AND NOT guard.proretset
              AND guard.prorettype='pg_catalog.trigger'::regtype AND guard.prokind='f' AND guard.provolatile='v'
              AND guard.proconfig=ARRAY['search_path=pg_catalog']::text[] AND lang.lanname='plpgsql'
              AND pg_catalog.replace(guard.prosrc,pg_catalog.chr(13) || pg_catalog.chr(10),pg_catalog.chr(10))
                  =expected.guard_body
              AND (
                SELECT count(*)=2 AND bool_and(tgfoid=guard.oid AND tgenabled IN ('O','A')
                  AND tgqual IS NULL AND tgattr::text='' AND tgnargs=0)
                  AND count(*) FILTER (WHERE tgname='nifty_orb_release_review_withdrawal_only' AND tgtype=31)=1
                  AND count(*) FILTER (WHERE tgname='nifty_orb_release_reviews_no_truncate' AND tgtype=34)=1
                FROM pg_catalog.pg_trigger WHERE tgrelid=receipt.oid AND NOT tgisinternal
              )
            FROM scope, expected, pg_catalog.pg_database AS db, pg_catalog.pg_roles AS owner,
                 pg_catalog.pg_namespace AS ns, pg_catalog.pg_class AS receipt, pg_catalog.pg_proc AS guard,
                 pg_catalog.pg_language AS lang
            WHERE db.datname=pg_catalog.current_database() AND owner.rolname=scope.owner_name
              AND receipt.oid=pg_catalog.to_regclass('%s') AND ns.oid=receipt.relnamespace
              AND guard.oid=pg_catalog.to_regprocedure('%s') AND guard.pronamespace=ns.oid AND lang.oid=guard.prolang
            """.formatted(String.join("','", ALL_COLUMNS), TABLE, GUARD);
    private static final String SCHEMA = "/* V31_ORB_RELEASE_SCHEMA */\n" + INSTALLED_SCHEMA + """
              AND NOT EXISTS (SELECT FROM runtime WHERE rolcanlogin)
            """;
    private static final String RUNTIME_SCHEMA = "/* V31_ORB_RELEASE_RUNTIME_SCHEMA */\n" + INSTALLED_SCHEMA + """
              AND EXISTS (SELECT FROM runtime WHERE rolname=current_user AND rolcanlogin)
            """;

    private static final String PRIVILEGES = "/* V31_ORB_RELEASE_PRIVILEGES */\n" + ROLE_SCOPE + """
            , expected(column_name,privilege,writer_only) AS (VALUES %s),
            schemas AS (
                SELECT oid,nspname,nspacl FROM pg_catalog.pg_namespace
                WHERE nspname !~ '^pg_' AND nspname<>'information_schema'
            ), relations AS (
                SELECT t.oid,t.relkind,t.relowner,t.relacl
                FROM pg_catalog.pg_class AS t JOIN schemas AS s ON s.oid=t.relnamespace
            ), columns AS (
                SELECT t.oid,a.attnum,a.attname,a.attacl FROM relations AS t
                JOIN pg_catalog.pg_attribute AS a ON a.attrelid=t.oid
                WHERE t.relkind IN ('r','p','v','m','f') AND a.attnum>0 AND NOT a.attisdropped
            ), allowed AS (
                SELECT r.oid AS grantee,c.oid AS relation,c.attnum,e.privilege
                FROM runtime AS r CROSS JOIN columns AS c JOIN expected AS e ON c.attname=e.column_name
                WHERE c.oid=pg_catalog.to_regclass('%s') AND (NOT e.writer_only OR r.writer)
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
                  SELECT FROM allowed AS a WHERE a.grantee=r.oid AND a.relation=c.oid
                    AND a.attnum=c.attnum AND a.privilege=p.privilege
                ) OR pg_catalog.has_column_privilege(r.oid,c.oid,c.attnum,p.privilege || ' WITH GRANT OPTION')
              )
              AND receipt.relowner=owner.oid
              AND NOT EXISTS (SELECT FROM pg_catalog.aclexplode(receipt.relacl) AS acl WHERE acl.grantee<>owner.oid)
              AND NOT EXISTS (
                SELECT FROM columns AS c CROSS JOIN LATERAL pg_catalog.aclexplode(c.attacl) AS acl
                WHERE c.oid=receipt.oid AND acl.grantee<>owner.oid
                  AND NOT EXISTS (SELECT FROM allowed AS a WHERE a.grantee=acl.grantee AND a.relation=c.oid
                    AND a.attnum=c.attnum AND a.privilege=acl.privilege_type AND acl.grantor=owner.oid AND NOT acl.is_grantable)
              )
              AND guard.proowner=owner.oid
              AND NOT EXISTS (
                SELECT FROM pg_catalog.aclexplode(coalesce(guard.proacl,pg_catalog.acldefault('f',guard.proowner))) AS acl
                WHERE acl.grantee<>owner.oid
              )
              AND NOT EXISTS (
                SELECT FROM runtime AS r CROSS JOIN pg_catalog.pg_proc AS fn JOIN schemas AS s ON s.oid=fn.pronamespace
                WHERE pg_catalog.has_schema_privilege(r.oid,s.oid,'USAGE')
                  AND pg_catalog.has_function_privilege(r.oid,fn.oid,'EXECUTE')
              )
            FROM scope, pg_catalog.pg_roles AS owner, relations AS receipt, pg_catalog.pg_proc AS guard
            WHERE owner.rolname=scope.owner_name AND receipt.oid=pg_catalog.to_regclass('%s')
              AND guard.oid=pg_catalog.to_regprocedure('%s')
            """.formatted(expectedPrivileges(), TABLE, TABLE, GUARD);

    private PostgresNiftyOrbReleaseReviewGrantProvisioner() {}

    public record Scope(String database, int port, String owner, String writer, String reader) {
        public Scope {
            if (!identifier(database) || !identifier(owner) || !identifier(writer) || !identifier(reader)
                    || owner.equals(writer) || owner.equals(reader) || writer.equals(reader)
                    || port < 1 || port > 65535 || port == 5432) {
                throw new IllegalArgumentException("V31_ORB_RELEASE_SCOPE_INVALID");
            }
        }
    }

    /** Apply only these grants to the existing dedicated NOLOGIN roles on a scoped owner connection. */
    public static void provision(DataSource owner, Scope scope) throws SQLException {
        Objects.requireNonNull(scope);
        try (var connection = owner.getConnection()) {
            require(connection.getAutoCommit() && !connection.isReadOnly());
            connection.setAutoCommit(false);
            try {
                require(matchesDormantScope(connection, scope));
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

    public static boolean verifyDormant(Connection owner, Scope scope) throws SQLException {
        return matchesDormantScope(owner, scope) && matchesPrivileges(owner, scope);
    }

    public static boolean verifyReader(Connection connection, Scope scope) throws SQLException {
        return verifyRuntime(connection, scope, scope.reader(), true);
    }

    public static boolean verifyWriter(Connection connection, Scope scope) throws SQLException {
        return verifyRuntime(connection, scope, scope.writer(), false);
    }

    private static boolean verifyRuntime(Connection connection, Scope scope, String role, boolean readOnly)
            throws SQLException {
        return yes(connection, RUNTIME_TARGET, scope.database(), scope.port(), role, readOnly)
                && yes(connection, RUNTIME_SCHEMA, scope.owner(), scope.writer(), scope.reader(), guardBody())
                && matchesPrivileges(connection, scope);
    }

    private static boolean matchesDormantScope(Connection connection, Scope scope) throws SQLException {
        return yes(connection, TARGET, scope.database(), scope.port(), scope.owner())
                && yes(connection, SCHEMA, scope.owner(), scope.writer(), scope.reader(), guardBody());
    }

    private static boolean matchesPrivileges(Connection connection, Scope scope) throws SQLException {
        return yes(connection, PRIVILEGES, scope.owner(), scope.writer(), scope.reader());
    }

    private static void applyGrants(Connection connection, Scope scope) throws SQLException {
        var writer = '"' + scope.writer() + '"';
        var both = writer + ", \"" + scope.reader() + '"';
        try (var statement = connection.createStatement()) {
            statement.setQueryTimeout(QUERY_TIMEOUT_SECONDS);
            statement.execute("GRANT USAGE ON SCHEMA trading TO " + both);
            statement.execute(grant("SELECT", ALL_COLUMNS, both));
            statement.execute(grant("INSERT", ISSUANCE, writer));
            statement.execute(grant("UPDATE", WITHDRAWAL, writer));
        }
    }

    private static boolean identifier(String value) {
        return value != null && value.matches("[a-z][a-z0-9_]{0,62}")
                && !value.startsWith("pg_") && !value.equals("public");
    }

    private static String grant(String permission, List<String> columns, String roles) {
        return "GRANT " + permission + " (" + String.join(", ", columns) + ") ON TABLE " + TABLE + " TO " + roles;
    }

    private static String expectedPrivileges() {
        return Stream.of(privileges(ALL_COLUMNS, "SELECT", false), privileges(ISSUANCE, "INSERT", true),
                privileges(WITHDRAWAL, "UPDATE", true)).flatMap(entries -> entries)
                .collect(Collectors.joining(", "));
    }

    private static Stream<String> privileges(List<String> columns, String permission, boolean writerOnly) {
        return columns.stream().map(column -> "('" + column + "','" + permission + "'," + writerOnly + ")");
    }

    private static String guardBody() throws SQLException {
        try (var resource = PostgresNiftyOrbReleaseReviewGrantProvisioner.class.getResourceAsStream(MIGRATION)) {
            require(resource != null);
            var sql = new String(resource.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n");
            int start = sql.indexOf("$$");
            int end = sql.indexOf("$$", start + 2);
            require(start >= 0 && end > start && end == sql.lastIndexOf("$$"));
            return sql.substring(start + 2, end);
        } catch (IOException failure) {
            throw new SQLException(FAILURE, failure);
        }
    }

    private static boolean yes(Connection connection, String sql, Object... values) throws SQLException {
        try (var statement = connection.prepareStatement(sql)) {
            statement.setQueryTimeout(QUERY_TIMEOUT_SECONDS);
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
