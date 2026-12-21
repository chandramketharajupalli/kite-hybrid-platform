package com.kitehybrid.platform.operator.infrastructure;

import com.kitehybrid.platform.operator.infrastructure.PostgresEodOwnershipGrantProvisioner.Scope;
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

class PostgresEodOwnershipGrantProvisionerTest {
    private static final String DATABASE = "eod_ownership_fixture";
    private static final int PORT = 55490;
    private static final String OWNER = "eod_owner_fixture";
    private static final String PRODUCER = "eod_producer_fixture";
    private static final String READER = "eod_reader_fixture";
    private static final Scope SCOPE = new Scope(DATABASE, PORT, OWNER, PRODUCER, READER);

    private static final String PRODUCER_ROLE = "\"" + PRODUCER + "\"";
    private static final String READER_ROLE = "\"" + READER + "\"";
    private static final String BOTH_ROLES = PRODUCER_ROLE + ", " + READER_ROLE;
    private static final String SNAPSHOT = "snapshot_id, account_id, session_id, trading_date, calendar_fingerprint, "
            + "captured_at, approved_at, owned_entry_count";
    private static final String OWNED = "snapshot_id, entry_order_id, instrument_id, initial_idempotency_key, "
            + "initial_quantity, initial_limit_price, initial_disclosed_quantity";
    private static final String PIN = "snapshot_id, entry_order_id, settled_version, reconciliation_id, filled_units";
    private static final String PRODUCER_ORDERS = "order_id, version, updated_at, instrument_id, idempotency_key, "
            + "created_at, side, product, order_type, validity, variety, failure_category, broker_order_id, "
            + "broker_correlation_id, state, quantity";
    private static final String READER_ORDERS = PRODUCER_ORDERS + ", limit_price, trigger_price, disclosed_quantity";
    private static final String DECISIONS = "order_id, reconciliation_id, observed_at, state_before, state_after, "
            + "outcome, local_version";
    private static final String TRADES = "reconciliation_id, broker_order_id, broker_trade_id, quantity, price, filled_at";

    @Test
    void grantsOnlyExactProducerAndReaderColumnsBeforeCommitting() throws SQLException {
        var fixture = new JdbcFixture();

        PostgresEodOwnershipGrantProvisioner.provisionDormant(fixture.source, SCOPE);

        assertThat(fixture.commands).containsExactlyElementsOf(expectedGrants());
        assertCatalogScope(fixture);
        assertThat(fixture.events).startsWith("TARGET", "SCHEMA")
                .endsWith("GRANT", "PRIVILEGES", "COMMIT").hasSize(15);
        verify(fixture.connection).setAutoCommit(false);
        verify(fixture.connection).commit();
        verify(fixture.connection, never()).rollback();
        verify(fixture.connection).close();
    }

    @ParameterizedTest
    @EnumSource(value = Check.class, names = {"TARGET", "SCHEMA"})
    void rejectsWrongTargetOrSchemaBeforeFirstGrant(Check failedCheck) throws SQLException {
        var fixture = new JdbcFixture();
        fixture.answers.put(failedCheck, Answer.FALSE);

        assertThatThrownBy(() -> PostgresEodOwnershipGrantProvisioner.provisionDormant(fixture.source, SCOPE))
                .isInstanceOf(SQLException.class);

        assertThat(fixture.catalog.getLast().check()).isEqualTo(failedCheck);
        assertThat(fixture.commands).isEmpty();
        verify(fixture.connection, never()).createStatement();
        verify(fixture.connection).rollback();
        verify(fixture.connection, never()).commit();
    }

    @ParameterizedTest
    @EnumSource(value = Answer.class, names = "TRUE", mode = EnumSource.Mode.EXCLUDE)
    void rollsBackForWrongOrAmbiguousEffectivePrivileges(Answer result) throws SQLException {
        var fixture = new JdbcFixture();
        fixture.answers.put(Check.PRIVILEGES, result);

        assertThatThrownBy(() -> PostgresEodOwnershipGrantProvisioner.provisionDormant(fixture.source, SCOPE))
                .isInstanceOf(SQLException.class);

        assertThat(fixture.commands).containsExactlyElementsOf(expectedGrants());
        assertThat(fixture.events).endsWith("GRANT", "PRIVILEGES");
        verify(fixture.connection).rollback();
        verify(fixture.connection, never()).commit();
    }

    @Test
    void rollsBackAfterPartialGrantExecution() throws SQLException {
        var fixture = new JdbcFixture();
        fixture.failGrantNumber = 5;

        assertThatThrownBy(() -> PostgresEodOwnershipGrantProvisioner.provisionDormant(fixture.source, SCOPE))
                .isInstanceOf(SQLException.class).hasMessage("simulated grant failure");

        assertThat(fixture.commands).containsExactlyElementsOf(expectedGrants().subList(0, 5));
        assertThat(fixture.catalog).extracting(CatalogCall::check).containsExactly(Check.TARGET, Check.SCHEMA);
        verify(fixture.connection).rollback();
        verify(fixture.connection, never()).commit();
        verify(fixture.connection).close();
    }

    @Test
    void refusesCallerTransactionsAndReadOnlyOwnerConnections() throws SQLException {
        var existingTransaction = new JdbcFixture();
        when(existingTransaction.connection.getAutoCommit()).thenReturn(false);
        var readOnlyConnection = new JdbcFixture();
        when(readOnlyConnection.connection.isReadOnly()).thenReturn(true);

        for (var fixture : List.of(existingTransaction, readOnlyConnection)) {
            assertThatThrownBy(() -> PostgresEodOwnershipGrantProvisioner.provisionDormant(fixture.source, SCOPE))
                    .isInstanceOf(SQLException.class);
            assertThat(fixture.events).isEmpty();
            verify(fixture.connection, never()).setAutoCommit(false);
            verify(fixture.connection, never()).rollback();
            verify(fixture.connection).close();
        }
    }

    @ParameterizedTest
    @EnumSource(Answer.class)
    void readbackRequiresOneTruePrivilegeResultAndPerformsNoWrites(Answer result) throws SQLException {
        var fixture = new JdbcFixture();
        fixture.answers.put(Check.PRIVILEGES, result);

        assertThat(PostgresEodOwnershipGrantProvisioner.verifyDormant(fixture.connection, SCOPE))
                .isEqualTo(result == Answer.TRUE);

        assertCatalogScope(fixture);
        assertThat(fixture.events).containsExactly("TARGET", "SCHEMA", "PRIVILEGES");
        assertThat(fixture.commands).isEmpty();
        verify(fixture.connection, never()).createStatement();
        verify(fixture.connection, never()).setAutoCommit(false);
        verify(fixture.connection, never()).commit();
        verify(fixture.connection, never()).rollback();
        verify(fixture.connection, never()).close();
    }

    @Test
    void scopeRejectsProductionPortDuplicateRolesAndUnsafeIdentifiers() {
        assertThatIllegalArgumentException().isThrownBy(() -> new Scope(DATABASE, 5432, OWNER, PRODUCER, READER));
        assertThatIllegalArgumentException().isThrownBy(() -> new Scope(DATABASE, PORT, OWNER, OWNER, READER));
        assertThatIllegalArgumentException().isThrownBy(() -> new Scope(DATABASE, PORT, OWNER, PRODUCER, OWNER));
        assertThatIllegalArgumentException().isThrownBy(() -> new Scope(DATABASE, PORT, OWNER, PRODUCER, PRODUCER));
        assertThatIllegalArgumentException().isThrownBy(() -> new Scope("other.db", PORT, OWNER, PRODUCER, READER));
        assertThatIllegalArgumentException().isThrownBy(() -> new Scope(DATABASE, PORT, OWNER, "bad\"role", READER));
        assertThatIllegalArgumentException().isThrownBy(() -> new Scope(DATABASE, PORT, OWNER, PRODUCER, "public"));
        assertThatIllegalArgumentException().isThrownBy(() -> new Scope(DATABASE, PORT, OWNER, PRODUCER, "pg_read_all_data"));
    }

    private static void assertCatalogScope(JdbcFixture fixture) throws SQLException {
        assertThat(fixture.catalog).extracting(CatalogCall::check)
                .containsExactly(Check.TARGET, Check.SCHEMA, Check.PRIVILEGES);
        var target = fixture.catalog.getFirst();
        verify(target.statement()).setObject(1, DATABASE);
        verify(target.statement()).setObject(2, PORT);
        verify(target.statement()).setObject(3, OWNER);
        assertThat(target.sql()).contains("current_database()", "inet_server_port()", "inet_server_addr()",
                "'127.0.0.1'", "'::1'", "current_user", "'session_replication_role'");

        for (var call : fixture.catalog.subList(1, 3)) {
            verify(call.statement()).setObject(1, OWNER);
            verify(call.statement()).setObject(2, PRODUCER);
            verify(call.statement()).setObject(3, READER);
        }
        assertThat(fixture.catalog.get(1).sql()).contains("V27__approved_eod_ownership.sql",
                "eod_approved_ownership_append_only", "EOD_APPROVED_OWNERSHIP_IMMUTABLE",
                "rolcanlogin", "pg_auth_members");
        assertThat(fixture.catalog.getLast().sql()).contains("aclexplode", "WITH GRANT OPTION",
                "has_schema_privilege", "has_column_privilege", "has_table_privilege",
                "has_sequence_privilege", "has_function_privilege",
                "acl.grantor=owner.oid AND NOT acl.is_grantable", "producer_insert OR acl.grantee=0",
                "('orders','limit_price',false,false)", "('reconciliation_trades','price',false,false)",
                "('orders','quantity',true,false)", "('eod_approved_settlement_pins','filled_units',true,true)");
    }

    private static List<String> expectedGrants() {
        return List.of("GRANT USAGE ON SCHEMA trading TO " + BOTH_ROLES,
                grant("SELECT", "eod_approved_ownership_snapshots", SNAPSHOT, BOTH_ROLES),
                grant("INSERT", "eod_approved_ownership_snapshots", SNAPSHOT, PRODUCER_ROLE),
                grant("SELECT", "eod_approved_owned_entries", OWNED, BOTH_ROLES),
                grant("INSERT", "eod_approved_owned_entries", OWNED, PRODUCER_ROLE),
                grant("SELECT", "eod_approved_settlement_pins", PIN, BOTH_ROLES),
                grant("INSERT", "eod_approved_settlement_pins", PIN, PRODUCER_ROLE),
                grant("SELECT", "orders", PRODUCER_ORDERS, PRODUCER_ROLE),
                grant("SELECT", "orders", READER_ORDERS, READER_ROLE),
                grant("SELECT", "reconciliation_decisions", DECISIONS, BOTH_ROLES),
                grant("SELECT", "reconciliation_trades", TRADES, READER_ROLE));
    }

    private static String grant(String privilege, String table, String columns, String roles) {
        return "GRANT " + privilege + " (" + columns + ") ON TABLE trading." + table + " TO " + roles;
    }

    private enum Check { TARGET, SCHEMA, PRIVILEGES }

    private enum Answer { TRUE, FALSE, NULL, MISSING, DUPLICATE }

    private record CatalogCall(Check check, String sql, PreparedStatement statement) {}

    private static final class JdbcFixture {
        private final DataSource source = mock(DataSource.class);
        private final Connection connection = mock(Connection.class);
        private final Statement grants = mock(Statement.class);
        private final Map<Check, Answer> answers = new EnumMap<>(Check.class);
        private final List<CatalogCall> catalog = new ArrayList<>();
        private final List<String> commands = new ArrayList<>();
        private final List<String> events = new ArrayList<>();
        private int failGrantNumber;

        private JdbcFixture() throws SQLException {
            when(source.getConnection()).thenReturn(connection);
            when(connection.getAutoCommit()).thenReturn(true);
            when(connection.createStatement()).thenReturn(grants);
            when(connection.prepareStatement(anyString())).thenAnswer(invocation -> {
                String sql = invocation.getArgument(0);
                String marker = sql.stripLeading().split("\\s+", 3)[1];
                var check = Check.valueOf(marker.substring("EOD_OWNERSHIP_".length()));
                var reply = answers.getOrDefault(check, Answer.TRUE);
                var rows = mock(ResultSet.class);
                when(rows.next()).thenReturn(reply != Answer.MISSING, reply == Answer.DUPLICATE, false);
                when(rows.getObject(1, Boolean.class))
                        .thenReturn(reply == Answer.NULL ? null : reply != Answer.FALSE);
                var statement = mock(PreparedStatement.class);
                when(statement.executeQuery()).thenAnswer(query -> {
                    catalog.add(new CatalogCall(check, sql, statement));
                    events.add(check.name());
                    return rows;
                });
                return statement;
            });
            when(grants.execute(anyString())).thenAnswer(invocation -> {
                commands.add(invocation.getArgument(0));
                events.add("GRANT");
                if (commands.size() == failGrantNumber) throw new SQLException("simulated grant failure");
                return false;
            });
            doAnswer(invocation -> {
                events.add("COMMIT");
                return null;
            }).when(connection).commit();
        }
    }
}
