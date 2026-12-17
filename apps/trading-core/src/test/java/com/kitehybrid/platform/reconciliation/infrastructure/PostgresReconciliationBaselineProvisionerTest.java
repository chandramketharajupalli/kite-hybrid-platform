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
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.kitehybrid.platform.reconciliation.infrastructure.PostgresReconciliationBaselineProvisioner.Target;
import com.kitehybrid.platform.reconciliation.infrastructure.PostgresReconciliationResolutionProvisioner.Scope;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;
import javax.sql.DataSource;
import org.flywaydb.core.api.Location;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class PostgresReconciliationBaselineProvisionerTest {
    private static final String SYSTEM = "7600000000000000123";
    private static final String ADMIN = "baseline_admin";
    private static final String DATA_DIRECTORY = "D:/fixture/postgres/data";
    private static final Scope SCOPE = new Scope("baseline_mock", 55434,
            "baseline_mock_owner", "baseline_mock_reader", "baseline_mock_writer");
    private static final Target TARGET = new Target(SCOPE, ADMIN, SYSTEM, 18, DATA_DIRECTORY);
    private static final List<String> SCRIPTS = List.of("V1__platform_baseline.sql", "V2__kite_access_tokens.sql",
            "V3__kite_login_attempts.sql", "V4__orders.sql", "V5__risk_decisions.sql", "V6__reconciliation_audit.sql",
            "V7__order_broker_correlation.sql", "V8__strategy_evaluations.sql", "V9__execution_authorization_audit.sql",
            "V10__unique_broker_order_identity.sql");
    private static final List<Integer> CHECKSUMS = List.of(1126476710, 2086892986, -364876331, 150280887, 2140640158,
            -1994852529, -1075609537, -1667990278, 1781249265, -36485582);

    @Test
    void flywayConfigurationPinsV10AndDefaultHistoryWithoutOpeningAConnection() {
        var owner = mock(DataSource.class);

        var configuration = PostgresReconciliationBaselineProvisioner.baselineFlyway(owner).getConfiguration();

        assertThat(configuration.getDataSource()).isSameAs(owner);
        assertThat(configuration.getDefaultSchema()).isEqualTo("public");
        assertThat(configuration.getSchemas()).containsExactly("public");
        assertThat(configuration.getTable()).isEqualTo("flyway_schema_history");
        assertThat(configuration.getTarget().getVersion()).isEqualTo("10");
        assertThat(configuration.getLocations()).extracting(Location::getDescriptor).containsExactly("classpath:db/migration");
        assertThat(configuration.isBaselineOnMigrate()).isFalse();
        assertThat(configuration.isOutOfOrder()).isFalse();
        assertThat(configuration.isCreateSchemas()).isFalse();
        assertThat(configuration.isCleanDisabled()).isTrue();
        assertThat(configuration.isValidateMigrationNaming()).isTrue();
        assertThat(configuration.isValidateOnMigrate()).isTrue();
        assertThat(configuration.getLockRetryCount()).isZero();
        verifyNoInteractions(owner);
    }

    @Test
    void mismatchOnMaintenanceConnectionCannotReachDdlOrMigration() throws SQLException {
        var cluster = new Session(sql -> false);
        var database = new Session(sql -> true);

        assertThatThrownBy(() -> PostgresReconciliationBaselineProvisioner.provision(
                cluster.source, database.source, TARGET, source -> {
                    throw new AssertionError("Migration reached after cluster identity denial");
                })).isInstanceOf(SQLException.class);

        assertThat(cluster.commands).isEmpty();
        assertThat(cluster.queries).hasSize(1);
        assertThat(cluster.queries.getFirst()).contains("inet_server_port", "current_database", "system_identifier");
        verify(cluster.connection).setReadOnly(true);
        verify(cluster.prepared.getFirst()).setObject(1, SYSTEM);
        verify(cluster.prepared.getFirst()).setObject(2, DATA_DIRECTORY);
        verify(cluster.prepared.getFirst()).setObject(3, 18);
        verify(cluster.prepared.getFirst()).setObject(4, 55434);
        verify(cluster.prepared.getFirst()).setObject(5, "postgres");
        verify(cluster.prepared.getFirst()).setObject(6, ADMIN);
        verify(database.source, never()).getConnection();
    }

    @Test
    void occupiedDatabaseOrRoleCheckFailsBeforeAnyCreationOrMigration() throws SQLException {
        var cluster = new Session(sql -> !sql.contains("select not exists (select from pg_catalog.pg_database"));
        var database = new Session(sql -> true);

        assertThatThrownBy(() -> PostgresReconciliationBaselineProvisioner.provision(
                cluster.source, database.source, TARGET, source -> {
                    throw new AssertionError("Migration reached after occupied-name denial");
                })).isInstanceOf(SQLException.class);

        assertThat(cluster.commands).noneMatch(sql -> sql.startsWith("CREATE "));
        assertThat(cluster.queries).anySatisfy(sql -> assertThat(sql).contains("pg_database", "pg_roles"));
        var names = cluster.prepared.getLast();
        verify(names).setObject(1, SCOPE.database());
        verify(names).setObject(2, SCOPE.owner());
        verify(names).setObject(3, SCOPE.runtimeReader());
        verify(names).setObject(4, SCOPE.resolutionWriter());
        verify(database.source, never()).getConnection();
    }

    @Test
    void busyAdvisoryLockFailsClosedWithoutCreationOrMigration() throws SQLException {
        var cluster = new Session(sql -> !sql.contains("pg_try_advisory_lock"));
        var database = new Session(sql -> true);

        assertThatThrownBy(() -> PostgresReconciliationBaselineProvisioner.provision(
                cluster.source, database.source, TARGET, source -> {
                    throw new AssertionError("Migration reached after an unavailable setup lock");
                })).isInstanceOf(SQLException.class);

        assertThat(cluster.commands).noneMatch(sql -> sql.startsWith("CREATE "));
        assertThat(cluster.queries).anySatisfy(sql -> assertThat(sql).contains("pg_try_advisory_lock"));
        verify(database.source, never()).getConnection();
    }

    @Test
    void destinationIdentityMismatchNeverMigratesOrGrantsOnThatConnection() throws SQLException {
        var cluster = new Session(sql -> true);
        var database = new Session(sql -> false);

        assertThatThrownBy(() -> PostgresReconciliationBaselineProvisioner.provision(
                cluster.source, database.source, TARGET, source -> {
                    throw new AssertionError("Migration reached on a mismatched target database");
                })).isInstanceOf(SQLException.class);

        assertThat(database.queries).hasSize(1);
        assertThat(database.commands).isEmpty();
    }

    @Test
    void verifiesFreshDatabaseBeforeOneMigrationAndGrantsOnlyBoundReadAccess() throws SQLException {
        var cluster = new Session(sql -> true);
        var database = new Session(sql -> true);
        var migrations = new AtomicInteger();

        PostgresReconciliationBaselineProvisioner.provision(cluster.source, database.source, TARGET, source -> {
            assertThat(source).isNotSameAs(cluster.source).isNotSameAs(database.source);
            assertThat(database.queries).isNotEmpty();
            try (var owner = source.getConnection()) {
                assertThat(owner).isNotNull();
                migrations.incrementAndGet();
            }
        });

        assertThat(migrations).hasValue(1);
        var clusterDdl = String.join("\n", cluster.commands).replace("\"", "");
        assertThat(clusterDdl)
                .containsPattern("CREATE ROLE baseline_mock_owner (WITH )?NOLOGIN\\b")
                .containsPattern("CREATE ROLE baseline_mock_reader (WITH )?NOLOGIN\\b")
                .containsPattern("CREATE ROLE baseline_mock_writer (WITH )?NOLOGIN\\b")
                .contains("CREATE DATABASE baseline_mock", "TEMPLATE template0", "ALLOW_CONNECTIONS false")
                .doesNotContain("PASSWORD", "GRANT ALL")
                .doesNotContainPattern("\\bSUPERUSER\\b");
        assertThat(clusterDdl.indexOf("CREATE DATABASE baseline_mock"))
                .isLessThan(clusterDdl.indexOf("FROM PUBLIC"));
        assertThat(clusterDdl.indexOf("FROM PUBLIC"))
                .isLessThan(clusterDdl.indexOf("ALLOW_CONNECTIONS true"));

        var setup = inOrder(database.statement, database.connection);
        setup.verify(database.statement).execute("ALTER SCHEMA public OWNER TO \"baseline_mock_owner\"");
        setup.verify(database.statement).execute("REVOKE ALL PRIVILEGES ON SCHEMA public FROM PUBLIC");
        setup.verify(database.connection).commit();
        setup.verify(database.statement).execute("SET ROLE \"baseline_mock_owner\"");
        var tableGrants = database.commands.stream().filter(sql -> sql.startsWith("GRANT SELECT ")).toList();
        assertThat(tableGrants).isNotEmpty().allMatch(sql -> sql.contains(SCOPE.runtimeReader()));
        assertThat(String.join(" ", tableGrants))
                .contains("public.flyway_schema_history", "trading.orders", "trading.reconciliation_decisions",
                        "trading.reconciliation_trades")
                .doesNotContain("trading.kite_access_tokens", "trading.kite_login_attempts",
                        "trading.reconciliation_resolutions", SCOPE.resolutionWriter(), "WITH GRANT OPTION");
        assertThat(database.commands)
                .noneMatch(sql -> sql.startsWith("GRANT ") && (sql.contains("INSERT") || sql.contains("UPDATE")
                        || sql.contains("DELETE") || sql.contains("EXECUTE")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"missing", "extra", "wrong_checksum", "failed_step"})
    void nonExactHistoryAfterMigrationIsNeverAcknowledgedAsBaseline(String history) throws SQLException {
        var cluster = new Session(sql -> true);
        var migrations = new AtomicInteger();
        var database = new Session(sql -> true, history);

        assertThatThrownBy(() -> PostgresReconciliationBaselineProvisioner.provision(
                cluster.source, database.source, TARGET, source -> migrations.incrementAndGet()))
                .isInstanceOf(SQLException.class);

        assertThat(migrations).hasValue(1);
        assertThat(database.queries).anySatisfy(sql -> assertThat(sql)
                .contains("SELECT version, type, script, checksum, success FROM public.flyway_schema_history"));
        assertThat(database.commands).noneMatch(sql -> sql.startsWith("GRANT SELECT"));
        verify(database.connection).rollback();
        verify(database.connection, times(1)).commit();
    }

    @Test
    void excessiveTableOrSchemaGrantReadbackRollsBackTheReaderGrants() throws SQLException {
        var cluster = new Session(sql -> true);
        var database = new Session(sql -> !sql.contains("as baseline_acl"));

        assertThatThrownBy(() -> PostgresReconciliationBaselineProvisioner.provision(
                cluster.source, database.source, TARGET, source -> {})).isInstanceOf(SQLException.class);

        var check = database.prepared.getLast();
        verify(check).setObject(1, SCOPE.owner());
        verify(check).setObject(2, SCOPE.runtimeReader());
        verify(check).setObject(3, SCOPE.resolutionWriter());
        assertThat(database.queries.getLast()).contains("t.relowner <> owner.oid", "acl.is_grantable",
                "aclexplode(a.attacl)", "NOT has_schema_privilege(writer.oid, 'public', 'USAGE,CREATE')",
                "to_regclass('trading.reconciliation_resolutions') IS NULL");
        var order = inOrder(database.statement, check, database.connection);
        order.verify(database.statement).execute("GRANT SELECT ON TABLE public.flyway_schema_history, "
                + "trading.orders, trading.reconciliation_decisions, trading.reconciliation_trades TO \"baseline_mock_reader\"");
        order.verify(check).executeQuery();
        order.verify(database.connection).rollback();
        verify(database.connection, times(1)).commit();
    }

    @Test
    void rejectsUnsafeRoleBindingsAndPhysicalIdentity() {
        assertThatIllegalArgumentException().isThrownBy(() -> new Scope(
                SCOPE.database(), SCOPE.port(), SCOPE.owner(), SCOPE.runtimeReader(), SCOPE.runtimeReader()));
        assertThatIllegalArgumentException().isThrownBy(() -> new Target(SCOPE, SCOPE.owner(), SYSTEM, 18, DATA_DIRECTORY));
        assertThatIllegalArgumentException().isThrownBy(() -> new Target(SCOPE, ADMIN, "0", 18, DATA_DIRECTORY));
        assertThatIllegalArgumentException().isThrownBy(() -> new Target(SCOPE, ADMIN, SYSTEM, 16, DATA_DIRECTORY));
        assertThatIllegalArgumentException().isThrownBy(() -> new Target(SCOPE, ADMIN, SYSTEM, 18, "data"));
        assertThatIllegalArgumentException().isThrownBy(() -> new Target(SCOPE, ADMIN, SYSTEM, 18, "D:/fixture/../data"));
    }

    private static final class Session {
        final DataSource source = mock(DataSource.class);
        final Connection connection = mock(Connection.class);
        final Statement statement = mock(Statement.class);
        final List<String> queries = new ArrayList<>();
        final List<String> commands = new ArrayList<>();
        final List<PreparedStatement> prepared = new ArrayList<>();

        Session(Predicate<String> allowedQuery) throws SQLException {
            this(allowedQuery, "exact");
        }

        Session(Predicate<String> allowedQuery, String history) throws SQLException {
            when(source.getConnection()).thenReturn(connection);
            when(connection.getAutoCommit()).thenReturn(true);
            when(connection.createStatement()).thenReturn(statement);
            when(statement.execute(anyString())).thenAnswer(invocation -> {
                commands.add(normalized(invocation.getArgument(0)));
                return false;
            });
            when(statement.executeUpdate(anyString())).thenAnswer(invocation -> {
                commands.add(normalized(invocation.getArgument(0)));
                return 1;
            });
            when(connection.prepareStatement(anyString())).thenAnswer(invocation -> {
                String sql = invocation.getArgument(0);
                queries.add(sql);
                var statement = mock(PreparedStatement.class);
                prepared.add(statement);
                if (sql.startsWith("SELECT version, type, script, checksum, success")) {
                    var rows = historyRows(history);
                    when(statement.executeQuery()).thenReturn(rows);
                } else {
                    var rows = mock(ResultSet.class);
                    boolean allowed = allowedQuery.test(sql.toLowerCase(Locale.ROOT));
                    when(rows.next()).thenReturn(true, false);
                    when(rows.getObject(1, Boolean.class)).thenReturn(allowed);
                    when(statement.executeQuery()).thenReturn(rows);
                }
                return statement;
            });
        }

        private static ResultSet historyRows(String history) throws SQLException {
            var rows = mock(ResultSet.class);
            int count = switch (history) {
                case "missing" -> 9;
                case "extra" -> 11;
                default -> 10;
            };
            var row = new AtomicInteger(-1);
            when(rows.next()).thenAnswer(invocation -> row.incrementAndGet() < count);
            when(rows.getString("version")).thenAnswer(invocation -> Integer.toString(row.get() + 1));
            when(rows.getString("type")).thenReturn("SQL");
            when(rows.getString("script")).thenAnswer(invocation -> SCRIPTS.get(row.get()));
            when(rows.getObject("checksum", Integer.class)).thenAnswer(invocation ->
                    history.equals("wrong_checksum") && row.get() == 3 ? 0 : CHECKSUMS.get(row.get()));
            when(rows.getObject("success", Boolean.class)).thenAnswer(invocation ->
                    !history.equals("failed_step") || row.get() != 3);
            return rows;
        }
    }

    private static String normalized(String sql) {
        return sql.strip().replaceAll("\\s+", " ");
    }
}
