package com.kitehybrid.platform.reconciliation.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;

class PostgresReconciliationResolutionProvisionerTest {
    private static final String FUNCTION = "trading.resolve_reconciliation_audit(uuid,bigint,uuid,uuid)";
    private static final PostgresReconciliationResolutionProvisioner.Scope SCOPE =
            new PostgresReconciliationResolutionProvisioner.Scope("paper_mock", 55438,
                    "paper_mock_owner", "paper_mock_reader", "paper_mock_resolver");

    @Test
    void ownerProvisionsOnlySelectAndBoundExecutionAndCommitsAfterVerification() throws SQLException {
        var db = new Database(true, true, true, false, true, true);

        PostgresReconciliationResolutionProvisioner.provision(db.source, SCOPE);

        var order = inOrder(db.connection, db.ddl, db.queries.getLast());
        order.verify(db.connection).setAutoCommit(false);
        order.verify(db.ddl).execute(PostgresReconciliationResolutionProvisioner.functionScript());
        order.verify(db.ddl).execute("REVOKE ALL PRIVILEGES ON TABLE trading.reconciliation_resolutions"
                + " FROM PUBLIC, \"paper_mock_reader\", \"paper_mock_resolver\"");
        order.verify(db.ddl).execute("REVOKE ALL PRIVILEGES ON FUNCTION trading.reconciliation_resolution_immutable()"
                + " FROM PUBLIC, \"paper_mock_reader\", \"paper_mock_resolver\"");
        order.verify(db.ddl).execute("REVOKE ALL PRIVILEGES ON FUNCTION " + FUNCTION
                + " FROM PUBLIC, \"paper_mock_reader\", \"paper_mock_resolver\"");
        order.verify(db.ddl).execute("GRANT USAGE ON SCHEMA trading TO \"paper_mock_reader\", \"paper_mock_resolver\"");
        order.verify(db.ddl).execute("GRANT SELECT ON TABLE trading.reconciliation_resolutions TO \"paper_mock_reader\"");
        order.verify(db.ddl).execute("GRANT EXECUTE ON FUNCTION " + FUNCTION + " TO \"paper_mock_resolver\"");
        order.verify(db.queries.getLast()).executeQuery();
        order.verify(db.connection).commit();
        order.verify(db.connection).close();
        verify(db.ddl, times(7)).execute(anyString());
        verify(db.connection, never()).rollback();
        db.assertSession("paper_mock_owner", true);
        verify(db.queries.get(4)).setObject(1, PostgresReconciliationResolutionProvisioner.functionBody(
                PostgresReconciliationResolutionProvisioner.functionScript()));
        verify(db.queries.get(4)).setObject(2, "paper_mock_owner");
    }

    @Test
    void exactReprovisionChecksTheExistingRoutineAndUsesNoReplacementDdl() throws SQLException {
        var db = new Database(true, true, true, true, true, true);

        PostgresReconciliationResolutionProvisioner.provision(db.source, SCOPE);

        var commands = ArgumentCaptor.forClass(String.class);
        verify(db.ddl, times(6)).execute(commands.capture());
        assertThat(commands.getAllValues()).allMatch(sql -> sql.startsWith("GRANT ") || sql.startsWith("REVOKE "));
        verify(db.connection).commit();
    }

    @Test
    void refusesAnotherTargetBeforeHistoryAndDdl() throws SQLException {
        var db = new Database(false);

        assertThatThrownBy(() -> PostgresReconciliationResolutionProvisioner.provision(db.source, SCOPE))
                .isInstanceOf(SQLException.class).hasMessage("RECONCILIATION_V23_PROVISION_UNVERIFIED");

        assertThat(db.sql).hasSize(1);
        db.assertSession("paper_mock_owner", true);
        verify(db.connection, never()).createStatement();
        verify(db.connection, never()).commit();
        verify(db.connection).rollback();
    }

    @Test
    void refusesWrongHistoryBeforeObjectOrGrantChanges() throws SQLException {
        var db = new Database(true, false);

        assertThatThrownBy(() -> PostgresReconciliationResolutionProvisioner.provision(db.source, SCOPE))
                .isInstanceOf(SQLException.class);

        assertThat(db.sql).hasSize(2);
        assertThat(db.sql.get(1)).contains("count(*) FROM history WHERE version IS NOT NULL) = 11",
                "script='V23__reconciliation_audit_resolutions.sql'", "ORDER BY installed_rank DESC LIMIT 1) = '23'");
        verify(db.connection, never()).createStatement();
        verify(db.connection).rollback();
    }

    @Test
    void existingRoutineWithWrongBodyOrOwnerIsNeverReplacedOrGranted() throws SQLException {
        var db = new Database(true, true, true, true, false);

        assertThatThrownBy(() -> PostgresReconciliationResolutionProvisioner.provision(db.source, SCOPE))
                .isInstanceOf(SQLException.class);

        verify(db.connection, never()).createStatement();
        verify(db.connection, never()).commit();
        verify(db.connection).rollback();
        assertThat(db.sql.getLast()).contains("fn.proowner = owner.oid", "fn.prosecdef", "fn.prosrc = ?",
                "search_path=pg_catalog, pg_temp");
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(booleans = false)
    void ambiguousOrExcessiveEffectivePrivilegesRollBackTheChange(Boolean verified) throws SQLException {
        var db = new Database(true, true, true, false, true, verified);

        assertThatThrownBy(() -> PostgresReconciliationResolutionProvisioner.provision(db.source, SCOPE))
                .isInstanceOf(SQLException.class);

        verify(db.connection).rollback();
        verify(db.connection, never()).commit();
    }

    @Test
    void readbackUsesSelectOnlyAndChecksDirectAndEffectivePrivilegesUnderRuntimeReader() throws SQLException {
        var db = new Database(true, true, true, true, true);

        assertThat(PostgresReconciliationResolutionProvisioner.verify(db.connection, SCOPE)).isTrue();

        db.assertSession("paper_mock_reader", false);
        assertThat(db.sql).allMatch(sql -> sql.startsWith("SELECT ") || sql.startsWith("WITH "));
        assertThat(db.sql.get(2)).contains("replace(guard.prosrc, chr(13) || chr(10), chr(10)) = ?",
                "count(DISTINCT fk.conkey)=3",
                "WHERE tgrelid=receipt.oid AND NOT tgisinternal", "pg_get_expr(adbin,adrelid)='clock_timestamp()'");
        assertThat(db.sql.getLast()).contains(
                "NOT pg_has_role(reader.oid, owner.oid, 'MEMBER')",
                "pg_has_role(reader.oid, role.oid, 'SET')",
                "pg_catalog.pg_auth_members WHERE member = writer.oid",
                "has_any_column_privilege(writer.oid, t.oid, 'SELECT,INSERT,UPDATE,REFERENCES')",
                "has_sequence_privilege(writer.oid, seq.oid, 'USAGE,SELECT,UPDATE')",
                "has_function_privilege(role.oid, fn.oid, 'EXECUTE')",
                "acl.privilege_type = 'SELECT' AND NOT acl.is_grantable",
                "acl.privilege_type = 'EXECUTE' AND NOT acl.is_grantable",
                "aclexplode(coalesce(fn.proacl, acldefault('f',fn.proowner)))");
        verify(db.queries.getLast()).setObject(1, "paper_mock_owner");
        verify(db.queries.getLast()).setObject(2, "paper_mock_reader");
        verify(db.queries.getLast()).setObject(3, "paper_mock_resolver");
        verify(db.connection, never()).createStatement();
        verify(db.connection, never()).commit();
    }

    @Test
    void wrongPrivilegesKeepReadbackClosedAndWriterRequiresTheExactSession() throws SQLException {
        var reader = new Database(true, true, true, true, false);
        var writer = new Database(false);

        assertThat(PostgresReconciliationResolutionProvisioner.verify(reader.connection, SCOPE)).isFalse();
        assertThat(PostgresReconciliationResolutionProvisioner.writerSessionMatches(writer.connection, SCOPE)).isFalse();

        writer.assertSession("paper_mock_resolver", false);
        assertThat(writer.sql).hasSize(1);
        verify(reader.connection, never()).createStatement();
    }

    @Test
    void writerUsesOnlyBoundSessionAndCatalogVerificationBeforeTheCall() throws SQLException {
        var verified = new Database(true, true, true, true);
        var denied = new Database(true, true, true, false);

        assertThat(PostgresReconciliationResolutionProvisioner.writerSessionMatches(verified.connection, SCOPE)).isTrue();
        assertThat(PostgresReconciliationResolutionProvisioner.writerSessionMatches(denied.connection, SCOPE)).isFalse();

        verified.assertSession("paper_mock_resolver", false);
        assertThat(verified.sql).hasSize(4).allMatch(sql -> sql.startsWith("SELECT "))
                .noneMatch(sql -> sql.contains("FROM public.flyway_schema_history"));
        assertThat(verified.sql.get(2)).contains("fn.prosrc = ?");
        assertThat(verified.sql.get(3)).contains("has_function_privilege(writer.oid, fn.oid, 'EXECUTE')");
        verify(verified.connection, never()).createStatement();
    }

    @Test
    void invalidScopeCannotSelectAnotherRoleOrInjectIdentifiers() {
        assertThatIllegalArgumentException().isThrownBy(() ->
                new PostgresReconciliationResolutionProvisioner.Scope("paper_mock", 55438,
                        "paper_mock_owner", "paper_mock_reader", "paper_mock_reader"));
        assertThatIllegalArgumentException().isThrownBy(() ->
                new PostgresReconciliationResolutionProvisioner.Scope("paper_mock", 55438,
                        "paper_mock_owner", "paper_mock_reader", "role\"; GRANT SELECT"));
        assertThatIllegalArgumentException().isThrownBy(() ->
                new PostgresReconciliationResolutionProvisioner.Scope("paper_mock", 0,
                        "paper_mock_owner", "paper_mock_reader", "pg_write_all_data"));
    }

    @Test
    void boundedFunctionReceivesNoCallerSqlAndPinsExactOrderVersionAndAudits() throws SQLException {
        String routine = PostgresReconciliationResolutionProvisioner.functionScript();
        String body = PostgresReconciliationResolutionProvisioner.functionBody(routine);

        assertThat(routine).contains("RETURNS boolean", "SECURITY DEFINER", "SET search_path = pg_catalog, pg_temp");
        assertThat(body).contains(
                "o.order_id = target_order_id FOR UPDATE",
                "receipt.adverse_decision_id = target_adverse_id AND receipt.recovery_decision_id = target_recovery_id",
                "receipt.order_id = target_order_id AND receipt.recovered_order_version = target_recovered_version",
                "o.version = target_recovered_version", "recovered.local_version = adverse.local_version",
                "recovered.local_version = o.version - 1", "recovered.observed_at >= adverse.observed_at",
                "recovered.reason = 'VERIFIED_CORRELATION_RECOVERED'",
                "INSERT INTO trading.reconciliation_resolutions", "ON CONFLICT (adverse_decision_id) DO NOTHING")
                .doesNotContain("EXECUTE ", "UPDATE trading.", "DELETE FROM", "TRUNCATE ");
    }

    private static final class Database {
        final DataSource source = mock(DataSource.class);
        final Connection connection = mock(Connection.class);
        final Statement ddl = mock(Statement.class);
        final List<String> sql = new ArrayList<>();
        final List<PreparedStatement> queries = new ArrayList<>();

        Database(Boolean... results) throws SQLException {
            when(source.getConnection()).thenReturn(connection);
            when(connection.getAutoCommit()).thenReturn(true);
            when(connection.createStatement()).thenReturn(ddl);
            when(connection.prepareStatement(anyString())).thenAnswer(call -> {
                int index = sql.size();
                if (index >= results.length) throw new AssertionError("Unexpected query");
                sql.add(call.getArgument(0));
                var query = mock(PreparedStatement.class);
                var rows = mock(ResultSet.class);
                when(rows.next()).thenReturn(true, false);
                when(rows.getObject(1, Boolean.class)).thenReturn(results[index]);
                when(query.executeQuery()).thenReturn(rows);
                queries.add(query);
                return query;
            });
        }

        void assertSession(String role, boolean maySwitch) throws SQLException {
            assertThat(sql.getFirst()).contains("current_database() = ?", "inet_server_port() = ?",
                    "inet_server_addr()", "current_user = ? AND (? OR session_user = current_user)");
            verify(queries.getFirst()).setObject(1, "paper_mock");
            verify(queries.getFirst()).setObject(2, 55438);
            verify(queries.getFirst()).setObject(3, role);
            verify(queries.getFirst()).setObject(4, maySwitch);
        }
    }
}
