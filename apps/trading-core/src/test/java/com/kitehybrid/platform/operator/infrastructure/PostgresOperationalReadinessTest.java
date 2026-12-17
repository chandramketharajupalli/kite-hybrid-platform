package com.kitehybrid.platform.operator.infrastructure;

import com.kitehybrid.platform.operator.application.OperationalReadiness.Evidence;
import com.kitehybrid.platform.reconciliation.infrastructure.PostgresReconciliationResolutionProvisioner.Scope;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockingDetails;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class PostgresOperationalReadinessTest {
    private static final String HISTORY_QUERY = "WITH history";
    private static final String RESOLUTION_QUERY = "trading.reconciliation_resolutions receipt";
    private static final String LEGACY_AUDITS = "FROM trading.reconciliation_decisions";
    private static final Evidence UNAVAILABLE = new Evidence(false, false, false, false);
    private static final Scope SCOPE = new Scope("reviewed_db", 55437, "reviewed_owner", "reviewed_reader", "reviewed_writer");

    @Test
    void defaultChecksTheExactV1ThroughV10HistoryAndBlocksAdverseAudits() throws SQLException {
        var fixture = new Fixture("public", "flyway_schema_history");
        when(fixture.jdbc.queryForObject("SELECT current_schema()", String.class)).thenReturn("public");
        when(fixture.jdbc.queryForObject(argThat(sql -> sql != null && sql.contains(LEGACY_AUDITS)
                && !sql.contains(RESOLUTION_QUERY)), eq(Boolean.class))).thenReturn(false);

        var readiness = new PostgresOperationalReadiness(fixture.jdbc, fixture.readsAvailable).inspect();

        assertThat(readiness).isEqualTo(new Evidence(true, true, false, true));
        assertThat(fixture.queryContaining(HISTORY_QUERY)).contains(
                "FROM \"public\".\"flyway_schema_history\"",
                "script='V10__unique_broker_order_identity.sql'",
                "ORDER BY installed_rank DESC LIMIT 1)='10'",
                "WHERE version IS NOT NULL)=10",
                "version IN ('1','2','3','4','5','6','7','8','9','10'))=10")
                .doesNotContain("V23__", RESOLUTION_QUERY);
        verify(fixture.jdbc, never()).queryForObject(contains(RESOLUTION_QUERY), eq(Boolean.class));
        verify(fixture.jdbc, never()).execute(any(ConnectionCallback.class));
        fixture.verifyReadOnly();
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(booleans = {true, false})
    void explicitProfileUsesThePerAuditResolutionProbe(Boolean noUnresolvedAdverse) throws SQLException {
        var fixture = new Fixture("public", "flyway_schema_history");
        when(fixture.jdbc.queryForObject(contains(RESOLUTION_QUERY), eq(Boolean.class))).thenReturn(noUnresolvedAdverse);

        var readiness = fixture.resolutionProfile().inspect();

        assertThat(readiness).isEqualTo(new Evidence(true, true, Boolean.TRUE.equals(noUnresolvedAdverse), true));
        assertThat(fixture.queryContaining(HISTORY_QUERY)).contains(
                "FROM \"public\".\"flyway_schema_history\"",
                "script='V10__unique_broker_order_identity.sql'",
                "version='23' AND success AND type='SQL'",
                "script='V23__reconciliation_audit_resolutions.sql' AND description='reconciliation audit resolutions'",
                "ORDER BY installed_rank DESC LIMIT 1)='23'",
                "WHERE version IS NOT NULL)=11",
                "version IN ('1','2','3','4','5','6','7','8','9','10'))=10");
        verify(fixture.jdbc, never()).queryForObject("SELECT current_schema()", String.class);
        assertThat(fixture.queryContaining(RESOLUTION_QUERY)).contains(
                "SELECT NOT EXISTS (SELECT 1 FROM trading.reconciliation_decisions adverse",
                "adverse.outcome IN ('AMBIGUOUS','CONFLICT','BROKER_ORDER_MISSING','BROKER_STATE_UNAVAILABLE')",
                "AND NOT EXISTS (SELECT 1",
                RESOLUTION_QUERY,
                "receipt.adverse_decision_id = adverse.reconciliation_id",
                "recovered.reconciliation_id = receipt.recovery_decision_id",
                "receipt.order_id = adverse.order_id",
                "recovered.order_id = adverse.order_id AND recovered.local_version = adverse.local_version",
                "recovered.reason = 'VERIFIED_CORRELATION_RECOVERED'",
                "recovered.observed_at >= adverse.observed_at",
                "receipt.recovered_order_version - 1 = recovered.local_version",
                "o.version >= receipt.recovered_order_version",
                "o.version > receipt.recovered_order_version OR o.state = recovered.state_after",
                "o.broker_order_id = receipt.broker_order_id");
        fixture.verifyReadOnly();
    }

    @Test
    void explicitProfileRefusesInvalidHistoryBeforeReadingResolutionEvidence() throws SQLException {
        var fixture = new Fixture("public", "flyway_schema_history");
        when(fixture.jdbc.queryForObject(startsWith(HISTORY_QUERY), eq(Boolean.class))).thenReturn(false);

        assertThat(fixture.resolutionProfile().inspect()).isEqualTo(UNAVAILABLE);
        verify(fixture.jdbc, never()).queryForObject(contains(RESOLUTION_QUERY), eq(Boolean.class));
        verify(fixture.jdbc, never()).execute(any(ConnectionCallback.class));
        verifyNoInteractions(fixture.readsAvailable);
        fixture.verifyReadOnly();
    }

    @Test
    void explicitProfileRefusesAnAlternateHistoryEvenIfItLooksValid() throws SQLException {
        var fixture = new Fixture("other_schema", "flyway_schema_history");

        assertThat(fixture.resolutionProfile().inspect()).isEqualTo(UNAVAILABLE);
        verify(fixture.jdbc, never()).queryForObject(startsWith(HISTORY_QUERY), eq(Boolean.class));
        verify(fixture.jdbc, never()).execute(any(ConnectionCallback.class));
        verifyNoInteractions(fixture.readsAvailable);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(booleans = false)
    void incompleteProvisioningBlocksEvenWhenNoAdverseAuditExists(Boolean verified) throws SQLException {
        var fixture = new Fixture("public", "flyway_schema_history");
        when(fixture.jdbc.execute(org.mockito.ArgumentMatchers.<ConnectionCallback<Boolean>>any())).thenReturn(verified);
        when(fixture.jdbc.queryForObject(contains(RESOLUTION_QUERY), eq(Boolean.class))).thenReturn(true);

        assertThat(fixture.resolutionProfile().inspect()).isEqualTo(UNAVAILABLE);
        verify(fixture.jdbc, never()).queryForObject(contains(RESOLUTION_QUERY), eq(Boolean.class));
        verifyNoInteractions(fixture.readsAvailable);
        fixture.verifyReadOnly();
    }

    @Test
    void missingOrInaccessibleResolutionEvidenceDoesNotFallBackToTheLegacyGate() throws SQLException {
        var fixture = new Fixture("public", "flyway_schema_history");
        when(fixture.jdbc.queryForObject(contains(RESOLUTION_QUERY), eq(Boolean.class)))
                .thenThrow(new DataAccessResourceFailureException("fixture SELECT unavailable"));

        assertThat(fixture.resolutionProfile().inspect()).isEqualTo(UNAVAILABLE);
        verify(fixture.jdbc, never()).queryForObject(argThat(sql -> sql != null && sql.contains(LEGACY_AUDITS)
                && !sql.contains(RESOLUTION_QUERY)), eq(Boolean.class));
        verifyNoInteractions(fixture.readsAvailable);
        fixture.verifyReadOnly();
    }

    private static final class Fixture {
        private final DataSource dataSource = mock(DataSource.class);
        private final Connection connection = mock(Connection.class);
        private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
        private final BooleanSupplier readsAvailable = mock(BooleanSupplier.class);
        private final String schema;
        private final String table;

        private Fixture(String schema, String table) throws SQLException {
            this.schema = schema;
            this.table = table;
            when(dataSource.getConnection()).thenReturn(connection);
            when(connection.getAutoCommit()).thenReturn(true);
            when(jdbc.getDataSource()).thenReturn(dataSource);
            when(jdbc.queryForObject(contains("n.nspname=? AND c.relname=?"), eq(Boolean.class), eq(schema), eq(table)))
                    .thenReturn(true);
            when(jdbc.queryForObject(startsWith(HISTORY_QUERY), eq(Boolean.class))).thenReturn(true);
            when(jdbc.queryForObject(contains("FROM trading.reconciliation_trades"), eq(Long.class))).thenReturn(0L);
            when(jdbc.execute(org.mockito.ArgumentMatchers.<ConnectionCallback<Boolean>>any())).thenReturn(true);
            when(readsAvailable.getAsBoolean()).thenReturn(true);
        }

        private PostgresOperationalReadiness resolutionProfile() {
            return new PostgresOperationalReadiness(jdbc, readsAvailable, schema, table, SCOPE);
        }

        private String queryContaining(String fragment) {
            return mockingDetails(jdbc).getInvocations().stream()
                    .filter(call -> call.getMethod().getName().equals("queryForObject"))
                    .map(call -> (String) call.getArgument(0))
                    .filter(query -> query.contains(fragment))
                    .findFirst().orElseThrow();
        }

        private void verifyReadOnly() throws SQLException {
            verify(connection).setReadOnly(true);
            verify(connection, never()).createStatement();
            assertThat(mockingDetails(jdbc).getInvocations().stream()
                    .filter(call -> !call.getMethod().getName().equals("getDataSource"))
                    .toList()).allSatisfy(call -> {
                        if (call.getMethod().getName().equals("execute")) {
                            assertThat((Object) call.getArgument(0)).isInstanceOf(ConnectionCallback.class);
                            return;
                        }
                        assertThat(call.getMethod().getName()).isEqualTo("queryForObject");
                        String sql = call.getArgument(0);
                        assertThat(sql.stripLeading()).matches("(?s)(SELECT|WITH)\\b.*");
                        assertThat(sql.toUpperCase(Locale.ROOT)).doesNotContainPattern(
                                "\\b(INSERT|UPDATE|DELETE|MERGE|CREATE|ALTER|DROP|TRUNCATE|GRANT|REVOKE|CALL|LOCK)\\b");
                    });
        }
    }
}
