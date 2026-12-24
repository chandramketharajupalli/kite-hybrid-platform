package com.kitehybrid.platform.orb.infrastructure;

import com.kitehybrid.platform.orb.infrastructure.PostgresNiftyOrbReleaseReviewGrantProvisioner.Scope;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;

import javax.sql.DataSource;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PostgresNiftyOrbReleaseReviewGrantProvisionerTest {
    private static final String DATABASE = "mock_orb_release";
    private static final int PORT = 55491;
    private static final String OWNER = "mock_release_owner";
    private static final String WRITER = "mock_release_writer";
    private static final String READER = "mock_release_reader";
    private static final Scope SCOPE = new Scope(DATABASE, PORT, OWNER, WRITER, READER);
    private static final String TABLE = "trading.nifty_orb_release_reviews";
    private static final String MIGRATION = "V31__nifty_orb_release_reviews.sql";
    private static final String BOTH = "\"" + WRITER + "\", \"" + READER + "\"";
    private static final String ONLY_WRITER = "\"" + WRITER + "\"";
    private static final String ISSUANCE = "account_id, session_id, trading_date, instrument_id, revision, payload, "
            + "published_second, published_nano";
    private static final String WITHDRAWAL = "withdrawn_second, withdrawn_nano";
    private static final List<String> GRANTS = List.of("GRANT USAGE ON SCHEMA trading TO " + BOTH,
            grant("SELECT", ISSUANCE + ", " + WITHDRAWAL, BOTH), grant("INSERT", ISSUANCE, ONLY_WRITER),
            grant("UPDATE", WITHDRAWAL, ONLY_WRITER));

    @Test
    void verifiesTheDormantRolesAndCommitsOnlyTheFourColumnScopedGrants() throws IOException, SQLException {
        var db = new JdbcFixture();

        PostgresNiftyOrbReleaseReviewGrantProvisioner.provision(db.ownerSource, SCOPE);

        assertThat(db.commands).containsExactlyElementsOf(GRANTS);
        assertThat(db.events).containsExactly(Check.TARGET, Check.SCHEMA, Event.GRANT, Event.GRANT, Event.GRANT,
                Event.GRANT, Check.PRIVILEGES, Event.COMMIT);
        var target = db.calls.getFirst();
        assertTarget(target, OWNER);
        assertThat(target.sql()).contains("session_replication_role", "origin");
        var schema = db.calls.get(1);
        assertRoleParameters(schema);
        assertMigrationGuard(schema);
        assertThat(schema.sql()).contains("rolcanlogin", "pg_auth_members", "instrument_id", "published_nano",
                "withdrawn_second", "withdrawn_nano").doesNotContain("schema_history");
        assertExactPrivileges(db.calls.getLast());
        verify(db.connection).setAutoCommit(false);
        verify(db.connection).commit();
        verify(db.connection, never()).rollback();
        verify(db.connection).close();
    }

    @ParameterizedTest
    @EnumSource(value = Check.class, names = {"TARGET", "SCHEMA"})
    void rejectsTheWrongTargetOrInstalledSchemaBeforeAnyGrant(Check rejected) throws SQLException {
        var db = new JdbcFixture();
        db.answers.put(rejected, Answer.DENY);

        assertThatThrownBy(() -> PostgresNiftyOrbReleaseReviewGrantProvisioner.provision(db.ownerSource, SCOPE))
                .isInstanceOf(SQLException.class);

        assertThat(db.calls.getLast().kind()).isEqualTo(rejected);
        assertThat(db.commands).isEmpty();
        verify(db.connection, never()).createStatement();
        verifyNoCommitAndRolledBack(db);
    }

    @ParameterizedTest
    @EnumSource(value = Answer.class, names = "ALLOW", mode = EnumSource.Mode.EXCLUDE)
    void rollsBackWhenEffectiveRightsAreExcessiveOrCannotBeVerified(Answer response) throws SQLException {
        var db = new JdbcFixture();
        db.answers.put(Check.PRIVILEGES, response);

        assertThatThrownBy(() -> PostgresNiftyOrbReleaseReviewGrantProvisioner.provision(db.ownerSource, SCOPE))
                .isInstanceOf(SQLException.class);

        assertThat(db.commands).containsExactlyElementsOf(GRANTS);
        assertThat(db.events).endsWith(Check.PRIVILEGES, Event.ROLLBACK);
        verifyNoCommitAndRolledBack(db);
    }

    @Test
    void rollsBackWhenOneOfTheGrantsFails() throws SQLException {
        var db = new JdbcFixture();
        db.failGrant = 3;

        assertThatThrownBy(() -> PostgresNiftyOrbReleaseReviewGrantProvisioner.provision(db.ownerSource, SCOPE))
                .isInstanceOf(SQLException.class);

        assertThat(db.commands).containsExactlyElementsOf(GRANTS.subList(0, 3));
        assertThat(db.calls).extracting(CatalogCall::kind).containsExactly(Check.TARGET, Check.SCHEMA);
        verifyNoCommitAndRolledBack(db);
    }

    @ParameterizedTest
    @EnumSource(Answer.class)
    void dormantVerificationRequiresExactlyOneAffirmativePrivilegeResult(Answer response) throws SQLException {
        var db = new JdbcFixture();
        db.answers.put(Check.PRIVILEGES, response);

        assertThat(PostgresNiftyOrbReleaseReviewGrantProvisioner.verifyDormant(db.connection, SCOPE))
                .isEqualTo(response == Answer.ALLOW);
        assertThat(db.events).containsExactly(Check.TARGET, Check.SCHEMA, Check.PRIVILEGES);
        assertInspectionOnly(db);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void runtimeVerificationBindsTheExactReaderOrWriterAndTransactionMode(boolean reader) throws SQLException, IOException {
        var db = runtime(reader);

        assertThat(verifyRuntime(db, reader)).isTrue();

        assertThat(db.events).containsExactly(Check.RUNTIME_TARGET, Check.RUNTIME_SCHEMA, Check.PRIVILEGES);
        var target = db.calls.getFirst();
        assertTarget(target, reader ? READER : WRITER);
        verify(target.statement()).setObject(4, reader);
        assertThat(target.sql()).contains("session_user", "current_user", "transaction_read_only");
        var schema = db.calls.get(1);
        assertRoleParameters(schema);
        assertMigrationGuard(schema);
        assertThat(schema.sql()).contains("rolcanlogin", "pg_auth_members").doesNotContain("flyway_schema_history");
        assertExactPrivileges(db.calls.getLast());
        assertInspectionOnly(db);
    }

    @ParameterizedTest
    @EnumSource(value = Check.class, names = {"RUNTIME_TARGET", "RUNTIME_SCHEMA", "PRIVILEGES"})
    void eitherRuntimeRoleStopsAtTheFirstUnverifiedCheck(Check rejected) throws SQLException {
        for (boolean reader : new boolean[] {true, false}) {
            var db = runtime(reader);
            db.answers.put(rejected, Answer.DENY);

            assertThat(verifyRuntime(db, reader)).isFalse();

            var expected = List.of(Check.RUNTIME_TARGET, Check.RUNTIME_SCHEMA, Check.PRIVILEGES);
            assertThat(db.events).containsExactlyElementsOf(expected.subList(0, expected.indexOf(rejected) + 1));
            assertInspectionOnly(db);
        }
    }

    @Test
    void rejectsUnscopedRolesUnsafeIdentifiersAndProtectedMainPort() {
        assertThatIllegalArgumentException().isThrownBy(() -> new Scope(DATABASE, 5432, OWNER, WRITER, READER));
        assertThatIllegalArgumentException().isThrownBy(() -> new Scope(DATABASE, PORT, OWNER, OWNER, READER));
        assertThatIllegalArgumentException().isThrownBy(() -> new Scope(DATABASE, PORT, OWNER, WRITER, WRITER));
        assertThatIllegalArgumentException().isThrownBy(() -> new Scope("wrong.db", PORT, OWNER, WRITER, READER));
        assertThatIllegalArgumentException().isThrownBy(() -> new Scope(DATABASE, PORT, OWNER, "wrong\"role", READER));
        assertThatIllegalArgumentException().isThrownBy(() -> new Scope(DATABASE, PORT, OWNER, WRITER, "public"));
        assertThatIllegalArgumentException().isThrownBy(() -> new Scope(DATABASE, PORT, OWNER, WRITER, "pg_read_all_data"));
    }

    private static JdbcFixture runtime(boolean readOnly) throws SQLException {
        var db = new JdbcFixture();
        when(db.connection.getAutoCommit()).thenReturn(false);
        when(db.connection.isReadOnly()).thenReturn(readOnly);
        return db;
    }

    private static boolean verifyRuntime(JdbcFixture db, boolean reader) throws SQLException {
        return reader ? PostgresNiftyOrbReleaseReviewGrantProvisioner.verifyReader(db.connection, SCOPE)
                : PostgresNiftyOrbReleaseReviewGrantProvisioner.verifyWriter(db.connection, SCOPE);
    }

    private static void assertTarget(CatalogCall target, String role) throws SQLException {
        verify(target.statement()).setObject(1, DATABASE);
        verify(target.statement()).setObject(2, PORT);
        verify(target.statement()).setObject(3, role);
        assertThat(target.sql()).contains("current_database()", "inet_server_port()", "inet_server_addr()",
                "'127.0.0.1'", "'::1'", "current_user");
    }

    private static void assertRoleParameters(CatalogCall call) throws SQLException {
        verify(call.statement()).setObject(1, OWNER);
        verify(call.statement()).setObject(2, WRITER);
        verify(call.statement()).setObject(3, READER);
    }

    private static void assertMigrationGuard(CatalogCall call) throws IOException, SQLException {
        assertThat(call.sql()).contains(TABLE, "nifty_orb_release_review_withdrawal_only", "nifty_orb_release_reviews_no_truncate",
                "prosrc", "proconfig", "pg_trigger");
        var body = ArgumentCaptor.forClass(Object.class);
        verify(call.statement()).setObject(eq(4), body.capture());
        try (var migration = PostgresNiftyOrbReleaseReviewGrantProvisionerTest.class
                .getResourceAsStream("/db/nifty-orb-release/" + MIGRATION)) {
            assertThat(migration).isNotNull();
            var sql = new String(migration.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n");
            var guard = sql.split("\\$\\$", -1)[1].strip();
            assertThat(body.getValue()).isInstanceOfSatisfying(String.class,
                    actual -> assertThat(actual.strip()).isEqualTo(guard));
        }
    }

    private static void assertExactPrivileges(CatalogCall call) throws SQLException {
        assertRoleParameters(call);
        var sql = call.sql();
        assertThat(sql).contains(TABLE, "aclexplode", "WITH GRANT OPTION", "grantor", "is_grantable",
                "has_schema_privilege", "has_column_privilege", "has_table_privilege", "has_sequence_privilege",
                "has_function_privilege");
        for (String column : ISSUANCE.split(", ")) {
            assertThat(sql).contains("('" + column + "','SELECT',false)", "('" + column + "','INSERT',true)")
                    .doesNotContain("('" + column + "','UPDATE'");
        }
        for (String column : WITHDRAWAL.split(", ")) {
            assertThat(sql).contains("('" + column + "','SELECT',false)", "('" + column + "','UPDATE',true)")
                    .doesNotContain("('" + column + "','INSERT'");
        }
    }

    private static void verifyNoCommitAndRolledBack(JdbcFixture db) throws SQLException {
        verify(db.connection).setAutoCommit(false);
        verify(db.connection).rollback();
        verify(db.connection, never()).commit();
        verify(db.connection).close();
    }

    private static void assertInspectionOnly(JdbcFixture db) throws SQLException {
        assertThat(db.commands).isEmpty();
        verify(db.ownerSource, never()).getConnection();
        verify(db.connection, never()).createStatement();
        verify(db.connection, never()).setAutoCommit(false);
        verify(db.connection, never()).commit();
        verify(db.connection, never()).rollback();
        verify(db.connection, never()).close();
    }

    private static String grant(String operation, String columns, String roles) {
        return "GRANT " + operation + " (" + columns + ") ON TABLE " + TABLE + " TO " + roles;
    }

    private enum Check { TARGET, SCHEMA, RUNTIME_TARGET, RUNTIME_SCHEMA, PRIVILEGES }
    private enum Answer { ALLOW, DENY, NULL, MISSING, DUPLICATE }
    private enum Event { GRANT, COMMIT, ROLLBACK }
    private record CatalogCall(Check kind, String sql, PreparedStatement statement) {}

    private static final class JdbcFixture {
        final DataSource ownerSource = mock(DataSource.class);
        final Connection connection = mock(Connection.class);
        final Statement grants = mock(Statement.class);
        final Map<Check, Answer> answers = new EnumMap<>(Check.class);
        final List<CatalogCall> calls = new ArrayList<>();
        final List<String> commands = new ArrayList<>();
        final List<Object> events = new ArrayList<>();
        int failGrant;

        JdbcFixture() throws SQLException {
            when(ownerSource.getConnection()).thenReturn(connection);
            when(connection.getAutoCommit()).thenReturn(true);
            when(connection.createStatement()).thenReturn(grants);
            when(connection.prepareStatement(anyString())).thenAnswer(call -> {
                var sql = call.getArgument(0, String.class);
                var marker = sql.stripLeading().split("\\s+", 3)[1];
                assertThat(marker).startsWith("V31_ORB_RELEASE_");
                var kind = Check.valueOf(marker.substring("V31_ORB_RELEASE_".length()));
                var rows = mock(ResultSet.class);
                var answer = answers.getOrDefault(kind, Answer.ALLOW);
                when(rows.next()).thenReturn(answer != Answer.MISSING, answer == Answer.DUPLICATE, false);
                when(rows.getObject(1, Boolean.class)).thenReturn(answer == Answer.NULL ? null : answer != Answer.DENY);
                var query = mock(PreparedStatement.class);
                when(query.executeQuery()).thenAnswer(unused -> {
                    calls.add(new CatalogCall(kind, sql, query));
                    events.add(kind);
                    return rows;
                });
                return query;
            });
            when(grants.execute(anyString())).thenAnswer(call -> {
                commands.add(call.getArgument(0, String.class));
                events.add(Event.GRANT);
                if (commands.size() == failGrant) throw new SQLException("Mock grant failed");
                return false;
            });
            doAnswer(call -> { events.add(Event.COMMIT); return null; }).when(connection).commit();
            doAnswer(call -> { events.add(Event.ROLLBACK); return null; }).when(connection).rollback();
        }
    }
}
