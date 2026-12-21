package com.kitehybrid.platform.operator.infrastructure;

import com.kitehybrid.platform.operator.infrastructure.PostgresEodAccountCaptureGrantProvisioner.Scope;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PostgresEodAccountCaptureGrantProvisionerTest {
    private static final String DATABASE = "eod_capture_fixture";
    private static final int PORT = 55489;
    private static final String OWNER = "eod_owner_fixture";
    private static final String PUBLISHER = "eod_publisher_fixture";
    private static final String READER = "eod_reader_fixture";
    private static final Scope SCOPE = new Scope(DATABASE, PORT, OWNER, PUBLISHER, READER);
    private static final String BOTH = "\"" + PUBLISHER + "\", \"" + READER + "\"";
    private static final String HEADER = "account_id, session_id, trading_date, calendar_fingerprint, captured_at, owned_entry_count";
    private static final String OWNED = "account_id, session_id, trading_date, entry_order_id";
    private static final String DETAIL = "account_id, session_id, trading_date, entry_order_id, instrument_id, entry_version, "
            + "opened_units, initial_idempotency_key, initial_quantity, initial_limit_price, initial_disclosed_quantity";

    @Test
    void grantsExactColumnsToBothRolesAndInsertToPublisherOnly() throws SQLException {
        var db = new Database();

        PostgresEodAccountCaptureGrantProvisioner.provisionDormant(db.source, SCOPE);

        assertThat(db.commands).containsExactlyElementsOf(expectedGrants());
        assertCatalogScope(db);
        assertThat(db.catalog.get(1).sql()).contains(
                "script='V26__eod_account_captures.sql'",
                "guard.proowner=owner.oid AND NOT guard.prosecdef",
                "guard.proconfig=ARRAY['search_path=pg_catalog']",
                "RAISE EXCEPTION 'EOD_ACCOUNT_CAPTURE_IMMUTABLE'",
                "g.tgfoid=guard.oid AND g.tgtype=58 AND g.tgenabled IN ('O','A')",
                "pg_catalog.pg_auth_members", "r.rolcanlogin");
        assertThat(db.catalog.getLast().sql()).contains(
                "role.rolname=scope.publisher_name AS can_insert",
                "WHERE p.privilege='SELECT' OR r.can_insert",
                "pg_catalog.has_table_privilege(r.oid,t.oid,",
                "'SELECT,INSERT,UPDATE,DELETE,TRUNCATE,REFERENCES,TRIGGER,MAINTAIN'",
                "pg_catalog.has_column_privilege(r.oid,c.oid,c.attnum,p.privilege)<>EXISTS",
                "p.privilege || ' WITH GRANT OPTION'",
                "acl.grantee=a.grantee AND acl.grantor=owner.oid",
                "acl.privilege_type=a.privilege AND NOT acl.is_grantable",
                "acl.grantee=0", "pg_catalog.has_function_privilege", "pg_catalog.has_sequence_privilege");
        assertThat(db.events).containsExactly(Check.TARGET, Check.SCHEMA, Event.GRANT, Event.GRANT, Event.GRANT,
                Event.GRANT, Event.GRANT, Event.GRANT, Event.GRANT, Check.PRIVILEGES, Event.COMMIT);
        verify(db.source).getConnection();
        verify(db.connection).setAutoCommit(false);
        verify(db.connection).commit();
        verify(db.connection, never()).rollback();
        verify(db.connection).close();
    }

    @ParameterizedTest
    @EnumSource(value = Check.class, names = {"TARGET", "SCHEMA"})
    void rejectsWrongTargetOrUnverifiedDormantSchemaBeforeGranting(Check check) throws SQLException {
        var db = new Database();
        db.answers.put(check, Answer.WRONG);

        assertThatThrownBy(() -> PostgresEodAccountCaptureGrantProvisioner.provisionDormant(db.source, SCOPE))
                .isInstanceOf(SQLException.class);

        assertThat(db.catalog.getLast().check()).isEqualTo(check);
        assertThat(db.commands).isEmpty();
        verify(db.connection, never()).createStatement();
        verify(db.connection).rollback();
        verify(db.connection, never()).commit();
    }

    @ParameterizedTest
    @EnumSource(value = Answer.class, names = "MATCH", mode = EnumSource.Mode.EXCLUDE)
    void rollsBackGrantsForWrongOrNonSingletonEffectivePrivileges(Answer response) throws SQLException {
        var db = new Database();
        db.answers.put(Check.PRIVILEGES, response);

        assertThatThrownBy(() -> PostgresEodAccountCaptureGrantProvisioner.provisionDormant(db.source, SCOPE))
                .isInstanceOf(SQLException.class);

        assertThat(db.commands).containsExactlyElementsOf(expectedGrants());
        assertThat(db.catalog.getLast().check()).isEqualTo(Check.PRIVILEGES);
        verify(db.connection).rollback();
        verify(db.connection, never()).commit();
    }

    @Test
    void rollsBackPartialGrantExecutionAndDoesNotVerifyOrCommit() throws SQLException {
        var db = new Database();
        db.failGrant = 4;

        assertThatThrownBy(() -> PostgresEodAccountCaptureGrantProvisioner.provisionDormant(db.source, SCOPE))
                .isInstanceOf(SQLException.class);

        assertThat(db.commands).containsExactlyElementsOf(expectedGrants().subList(0, 4));
        assertThat(db.catalog).extracting(CatalogCall::check).containsExactly(Check.TARGET, Check.SCHEMA);
        verify(db.connection).rollback();
        verify(db.connection, never()).commit();
        verify(db.connection).close();
    }

    @Test
    void rejectsExistingOrReadOnlyTransactionsBeforeCatalogAndGrants() throws SQLException {
        var alreadyActive = new Database();
        when(alreadyActive.connection.getAutoCommit()).thenReturn(false);
        var readOnly = new Database();
        when(readOnly.connection.isReadOnly()).thenReturn(true);

        for (var db : List.of(alreadyActive, readOnly)) {
            assertThatThrownBy(() -> PostgresEodAccountCaptureGrantProvisioner.provisionDormant(db.source, SCOPE))
                    .isInstanceOf(SQLException.class);
            assertThat(db.events).isEmpty();
            verify(db.connection, never()).setAutoCommit(false);
            verify(db.connection, never()).commit();
            verify(db.connection, never()).rollback();
            verify(db.connection).close();
        }
    }

    @ParameterizedTest
    @EnumSource(Answer.class)
    void readbackRequiresExactEffectivePrivilegesAndExecutesOnlyCatalogReads(Answer response) throws SQLException {
        var db = new Database();
        db.answers.put(Check.PRIVILEGES, response);

        assertThat(PostgresEodAccountCaptureGrantProvisioner.verifyDormant(db.connection, SCOPE))
                .isEqualTo(response == Answer.MATCH);

        assertCatalogScope(db);
        assertThat(db.events).containsExactly(Check.TARGET, Check.SCHEMA, Check.PRIVILEGES);
        assertThat(db.commands).isEmpty();
        verify(db.connection, never()).createStatement();
        verify(db.connection, never()).setAutoCommit(false);
        verify(db.connection, never()).commit();
        verify(db.connection, never()).rollback();
        verify(db.connection, never()).close();
    }

    @Test
    void verifiesReaderAsTheLoginRoleInAReadOnlyTransaction() throws SQLException {
        var db = new Database();

        assertThat(PostgresEodAccountCaptureGrantProvisioner.verifyReader(db.connection, SCOPE)).isTrue();

        assertRuntimeScope(db, READER, true);
    }

    @Test
    void verifiesPublisherAsTheLoginRoleInAWritableTransaction() throws SQLException {
        var db = new Database();

        assertThat(PostgresEodAccountCaptureGrantProvisioner.verifyPublisher(db.connection, SCOPE)).isTrue();

        assertRuntimeScope(db, PUBLISHER, false);
    }

    @ParameterizedTest
    @EnumSource(value = Check.class, names = {"RUNTIME_TARGET", "RUNTIME_SCHEMA", "PRIVILEGES"})
    void deniesUnverifiedRuntimeRoleWithoutMovingPastTheFailedCheck(Check check) throws SQLException {
        for (boolean readOnly : new boolean[] {true, false}) {
            var db = new Database();
            db.answers.put(check, Answer.WRONG);

            assertThat(verifyRuntime(db, readOnly)).isFalse();

            var checks = List.of(Check.RUNTIME_TARGET, Check.RUNTIME_SCHEMA, Check.PRIVILEGES);
            assertThat(db.events).containsExactlyElementsOf(checks.subList(0, checks.indexOf(check) + 1));
            assertCatalogReadsOnly(db);
        }
    }

    @ParameterizedTest
    @EnumSource(value = Answer.class, names = {"NULL", "MISSING", "DUPLICATE"})
    void deniesIncompleteOrAmbiguousRuntimePrivilegeEvidence(Answer response) throws SQLException {
        for (boolean readOnly : new boolean[] {true, false}) {
            var db = new Database();
            db.answers.put(Check.PRIVILEGES, response);

            assertThat(verifyRuntime(db, readOnly)).isFalse();

            assertRuntimeScope(db, readOnly ? READER : PUBLISHER, readOnly);
        }
    }

    @Test
    void propagatesRuntimeCatalogFailureWithoutApprovingTheRole() throws SQLException {
        var db = new Database();
        db.failQuery = Check.RUNTIME_SCHEMA;

        assertThatThrownBy(() -> PostgresEodAccountCaptureGrantProvisioner.verifyPublisher(db.connection, SCOPE))
                .isInstanceOf(SQLException.class);

        assertThat(db.events).containsExactly(Check.RUNTIME_TARGET, Check.RUNTIME_SCHEMA);
        assertCatalogReadsOnly(db);
    }

    @Test
    void rejectsUnsafeScopeIdentifiersDuplicateRolesAndMainPort() {
        for (var port : List.of(0, 5432, 65536)) {
            assertThatIllegalArgumentException().isThrownBy(() -> new Scope(DATABASE, port, OWNER, PUBLISHER, READER));
        }
        assertThatIllegalArgumentException().isThrownBy(() -> new Scope(DATABASE, PORT, OWNER, OWNER, READER));
        assertThatIllegalArgumentException().isThrownBy(() -> new Scope(DATABASE, PORT, OWNER, PUBLISHER, OWNER));
        assertThatIllegalArgumentException().isThrownBy(() -> new Scope(DATABASE, PORT, OWNER, PUBLISHER, PUBLISHER));
        assertThatIllegalArgumentException().isThrownBy(() -> new Scope("other.db", PORT, OWNER, PUBLISHER, READER));
        assertThatIllegalArgumentException().isThrownBy(() -> new Scope(DATABASE, PORT, OWNER, "writer\"; malformed", READER));
        assertThatIllegalArgumentException().isThrownBy(() -> new Scope(DATABASE, PORT, OWNER, PUBLISHER, "public"));
        assertThatIllegalArgumentException().isThrownBy(() -> new Scope(DATABASE, PORT, OWNER, PUBLISHER, "pg_read_all_data"));
    }

    private static boolean verifyRuntime(Database db, boolean readOnly) throws SQLException {
        return readOnly ? PostgresEodAccountCaptureGrantProvisioner.verifyReader(db.connection, SCOPE)
                : PostgresEodAccountCaptureGrantProvisioner.verifyPublisher(db.connection, SCOPE);
    }

    private static void assertRuntimeScope(Database db, String expectedRole, boolean readOnly) throws SQLException {
        assertThat(db.events).containsExactly(Check.RUNTIME_TARGET, Check.RUNTIME_SCHEMA, Check.PRIVILEGES);
        var target = db.catalog.getFirst();
        verify(target.statement()).setObject(1, DATABASE);
        verify(target.statement()).setObject(2, PORT);
        verify(target.statement()).setObject(3, expectedRole);
        verify(target.statement()).setObject(4, readOnly);
        assertThat(target.sql()).contains("pg_catalog.current_database()=?", "pg_catalog.inet_server_port()=?",
                "'127.0.0.1'::inet", "'::1'::inet", "pg_catalog.current_setting('server_version_num')::integer >= 170000",
                "pg_catalog.current_setting('session_replication_role')='origin'", "current_user=?",
                "session_user=current_user", "(pg_catalog.current_setting('transaction_read_only')='on')=?");
        for (var call : db.catalog.subList(1, 3)) {
            verify(call.statement()).setObject(1, OWNER);
            verify(call.statement()).setObject(2, PUBLISHER);
            verify(call.statement()).setObject(3, READER);
            assertThat(call.sql()).doesNotContain("flyway_schema_history");
        }
        assertThat(db.catalog.get(1).sql()).contains("r.rolname=current_user AND r.rolcanlogin",
                "pg_catalog.pg_auth_members", "g.tgfoid=guard.oid AND g.tgtype=58");
        assertThat(db.catalog.getLast().sql()).contains("WHERE p.privilege='SELECT' OR r.can_insert",
                "pg_catalog.has_column_privilege(r.oid,c.oid,c.attnum,p.privilege)<>EXISTS");
        assertCatalogReadsOnly(db);
    }

    private static void assertCatalogReadsOnly(Database db) throws SQLException {
        assertThat(db.commands).isEmpty();
        verify(db.connection, never()).createStatement();
        verify(db.connection, never()).setAutoCommit(false);
        verify(db.connection, never()).commit();
        verify(db.connection, never()).rollback();
        verify(db.connection, never()).close();
    }

    private static void assertCatalogScope(Database db) throws SQLException {
        assertThat(db.catalog).extracting(CatalogCall::check).containsExactly(Check.TARGET, Check.SCHEMA, Check.PRIVILEGES);
        var target = db.catalog.getFirst();
        verify(target.statement()).setObject(1, DATABASE);
        verify(target.statement()).setObject(2, PORT);
        verify(target.statement()).setObject(3, OWNER);
        for (var call : db.catalog.subList(1, 3)) {
            verify(call.statement()).setObject(1, OWNER);
            verify(call.statement()).setObject(2, PUBLISHER);
            verify(call.statement()).setObject(3, READER);
        }
    }

    private static List<String> expectedGrants() {
        return List.of("GRANT USAGE ON SCHEMA trading TO " + BOTH,
                select("eod_account_captures", HEADER), insert("eod_account_captures", HEADER),
                select("eod_account_owned_entries", OWNED), insert("eod_account_owned_entries", OWNED),
                select("eod_account_positions", DETAIL), insert("eod_account_positions", DETAIL));
    }

    private static String select(String table, String columns) {
        return "GRANT SELECT (" + columns + ") ON TABLE trading." + table + " TO " + BOTH;
    }

    private static String insert(String table, String columns) {
        return "GRANT INSERT (" + columns + ") ON TABLE trading." + table + " TO \"" + PUBLISHER + "\"";
    }

    private enum Check { TARGET, SCHEMA, RUNTIME_TARGET, RUNTIME_SCHEMA, PRIVILEGES }

    private enum Answer { MATCH, WRONG, NULL, MISSING, DUPLICATE }

    private enum Event { GRANT, COMMIT }

    private record CatalogCall(Check check, String sql, PreparedStatement statement) {}

    private static final class Database {
        private final DataSource source = mock(DataSource.class);
        private final Connection connection = mock(Connection.class);
        private final Statement grants = mock(Statement.class);
        private final Map<Check, Answer> answers = new EnumMap<>(Check.class);
        private final List<CatalogCall> catalog = new ArrayList<>();
        private final List<String> commands = new ArrayList<>();
        private final List<Object> events = new ArrayList<>();
        private int failGrant;
        private Check failQuery;

        private Database() throws SQLException {
            when(source.getConnection()).thenReturn(connection);
            when(connection.getAutoCommit()).thenReturn(true);
            when(connection.createStatement()).thenReturn(grants);
            when(connection.prepareStatement(anyString())).thenAnswer(invocation -> {
                String sql = invocation.getArgument(0);
                var marker = sql.stripLeading().split("\\s+", 3)[1];
                var check = Check.valueOf(marker.substring("EOD_CAPTURE_".length()));
                var statement = mock(PreparedStatement.class);
                var rows = mock(ResultSet.class);
                var response = answers.getOrDefault(check, Answer.MATCH);
                when(rows.next()).thenReturn(response != Answer.MISSING, response == Answer.DUPLICATE, false);
                when(rows.getObject(1, Boolean.class))
                        .thenReturn(response == Answer.NULL ? null : response != Answer.WRONG);
                when(statement.executeQuery()).thenAnswer(query -> {
                    catalog.add(new CatalogCall(check, sql, statement));
                    events.add(check);
                    if (check == failQuery) throw new SQLException("simulated catalog failure");
                    return rows;
                });
                return statement;
            });
            when(grants.execute(anyString())).thenAnswer(invocation -> {
                commands.add(invocation.getArgument(0));
                events.add(Event.GRANT);
                if (commands.size() == failGrant) throw new SQLException("simulated grant failure");
                return false;
            });
            doAnswer(invocation -> {
                events.add(Event.COMMIT);
                return null;
            }).when(connection).commit();
        }
    }
}
