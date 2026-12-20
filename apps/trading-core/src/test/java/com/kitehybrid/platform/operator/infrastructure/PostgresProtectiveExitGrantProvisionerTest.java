package com.kitehybrid.platform.operator.infrastructure;

import com.kitehybrid.platform.operator.infrastructure.PostgresProtectiveExitGrantProvisioner.Scope;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PostgresProtectiveExitGrantProvisionerTest {
    private static final String DATABASE = "protective_runtime_fixture";
    private static final int PORT = 55489;
    private static final String OWNER = "protective_owner_fixture";
    private static final String RUNTIME = "protective_writer_fixture";
    private static final Scope SCOPE = new Scope(DATABASE, PORT, OWNER, RUNTIME);
    private static final List<String> ROUTINES = List.of(
            "trading.lock_protective_entry(uuid,uuid,bigint,bigint)",
            "trading.lock_protective_sell(uuid,uuid,uuid,date)",
            "trading.create_protective_sell(uuid,uuid,date,uuid,text,numeric,text)",
            "trading.advance_protective_sell(uuid,uuid,date,uuid,bigint)");
    private static final Pattern COLUMNS = Pattern.compile("^grant (select|insert|update)\\(([^)]+)\\) on ([^ ]+) to ([^ ]+)$");
    private static final Pattern BODY = Pattern.compile("(?is)\\bAS\\s+(\\$[a-z_]+\\$)(.*?)\\1");

    @Test
    void provisionsOnlyScopedV25GrantsAndTheFourConstrainedCapabilities() throws SQLException {
        var db = new Database();

        PostgresProtectiveExitGrantProvisioner.provisionDormant(db.source, SCOPE);

        assertThat(db.ddlCommands.stream().map(PostgresProtectiveExitGrantProvisionerTest::normalize)
                .filter(sql -> sql.startsWith("create function "))).hasSize(4);
        for (var signature : ROUTINES) {
            var name = signature.substring(0, signature.indexOf('('));
            var script = db.ddlCommands.stream().filter(sql -> normalize(sql).startsWith("create function " + name + "("))
                    .findFirst().orElseThrow();
            assertThat(normalize(script)).contains("security definer", "search_path=pg_catalog,pg_temp")
                    .doesNotContain("create or replace", " execute ");
            assertRestrictedBody(name, normalize(script));
            var matcher = BODY.matcher(script);
            assertThat(matcher.find()).isTrue();
            var index = ROUTINES.indexOf(signature);
            var returned = name.endsWith("advance_protective_sell") ? "boolean" : "uuid";
            var present = db.callsOf(Check.ROUTINE_PRESENT).get(index);
            var checked = db.callsOf(Check.ROUTINE).get(index);
            verify(present.statement()).setObject(1, signature);
            verify(checked.statement()).setObject(1, signature);
            verify(checked.statement()).setObject(2, OWNER);
            verify(checked.statement()).setObject(3, returned);
            verify(checked.statement()).setObject(4, matcher.group(2).replace("\r\n", "\n"));
            assertThat(db.ddlCommands.stream().map(PostgresProtectiveExitGrantProvisionerTest::normalize))
                    .anyMatch(sql -> sql.startsWith("revoke ") && sql.contains("on function " + signature)
                            && sql.endsWith("from public"));
        }
        var normalized = db.ddlCommands.stream().map(PostgresProtectiveExitGrantProvisionerTest::normalize).toList();
        assertThat(normalized).anyMatch(sql -> sql.startsWith("revoke ")
                && sql.contains("on function trading.protective_exit_claim_advance_only()") && sql.endsWith("from public"));
        assertThat(normalized).anyMatch(sql -> sql.startsWith("revoke ")
                && sql.contains("on function trading.protective_exit_fill_append_only()") && sql.endsWith("from public"));
        assertThat(db.grants()).containsExactlyInAnyOrderElementsOf(expectedGrants());
        assertThat(normalized).noneMatch(sql -> sql.startsWith("alter role ") || sql.startsWith("create role "));
        assertThat(db.events.indexOf(Check.GRANTS)).isGreaterThan(db.events.lastIndexOf(Event.GRANT));
        assertThat(db.events.getLast()).isEqualTo(Event.COMMIT);
        assertTargetScope(db);
        verify(db.connection).setAutoCommit(false);
        verify(db.connection, never()).rollback();
    }

    @Test
    void verifiesExistingRoutinesRatherThanReplacingTheirBodies() throws SQLException {
        var db = new Database();
        db.answers.put(Check.ROUTINE_PRESENT, true);

        PostgresProtectiveExitGrantProvisioner.provisionDormant(db.source, SCOPE);

        assertThat(db.ddlCommands.stream().map(PostgresProtectiveExitGrantProvisionerTest::normalize))
                .allMatch(sql -> sql.startsWith("grant ") || sql.startsWith("revoke "));
        assertThat(db.grants()).containsExactlyInAnyOrderElementsOf(expectedGrants());
        assertThat(db.callsOf(Check.ROUTINE)).hasSize(4);
        verify(db.connection).commit();
    }

    @ParameterizedTest
    @EnumSource(value = Check.class, names = {"TARGET", "SCHEMA", "ROUTINE"})
    void rejectsUnverifiedTargetDormantSchemaOrRoutineWithoutGranting(Check rejected) throws SQLException {
        var db = new Database();
        db.answers.put(Check.ROUTINE_PRESENT, true);
        db.answers.put(rejected, false);

        assertThatThrownBy(() -> PostgresProtectiveExitGrantProvisioner.provisionDormant(db.source, SCOPE))
                .isInstanceOf(SQLException.class);

        assertThat(db.calls.getLast().check()).isEqualTo(rejected);
        assertThat(db.grants()).isEmpty();
        verify(db.connection).rollback();
        verify(db.connection, never()).commit();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void rejectsOverbroadOrAmbiguousEffectivePrivilegesAndRollsBack(boolean duplicate) throws SQLException {
        var db = new Database();
        if (duplicate) db.duplicate = Check.GRANTS;
        else db.answers.put(Check.GRANTS, false);

        assertThatThrownBy(() -> PostgresProtectiveExitGrantProvisioner.provisionDormant(db.source, SCOPE))
                .isInstanceOf(SQLException.class);

        assertThat(db.grants()).containsExactlyInAnyOrderElementsOf(expectedGrants());
        assertThat(db.calls.getLast().check()).isEqualTo(Check.GRANTS);
        verify(db.connection).rollback();
        verify(db.connection, never()).commit();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void readbackUsesCatalogSelectsOnlyAndRequiresTheExactEffectiveScope(boolean accepted) throws SQLException {
        var db = new Database();
        db.answers.put(Check.ROUTINE_PRESENT, true);
        db.answers.put(Check.GRANTS, accepted);

        assertThat(PostgresProtectiveExitGrantProvisioner.verifyDormant(db.connection, SCOPE)).isEqualTo(accepted);

        assertTargetScope(db);
        var routine = db.callsOf(Check.ROUTINE).getFirst().sql();
        assertThat(routine).contains("proconfig", "prosrc", "proowner", "prosecdef");
        var grants = db.callsOf(Check.GRANTS).getFirst();
        assertThat(grants.sql()).contains("has_column_privilege", "has_table_privilege", "has_function_privilege",
                "has_schema_privilege", "WITH GRANT OPTION", "aclexplode");
        verify(grants.statement()).setObject(1, OWNER);
        verify(grants.statement()).setObject(2, RUNTIME);
        assertThat(db.ddlCommands).isEmpty();
        verify(db.connection, never()).createStatement();
        verify(db.connection, never()).commit();
        verify(db.connection, never()).rollback();
    }

    @Test
    void rejectsUnsafeScopeBeforeObtainingAConnection() {
        assertThatIllegalArgumentException().isThrownBy(() -> new Scope(DATABASE, 0, OWNER, RUNTIME));
        assertThatIllegalArgumentException().isThrownBy(() -> new Scope(DATABASE, 5432, OWNER, RUNTIME));
        assertThatIllegalArgumentException().isThrownBy(() -> new Scope(DATABASE, PORT, OWNER, OWNER));
        assertThatIllegalArgumentException().isThrownBy(() -> new Scope(DATABASE, PORT, OWNER, "runtime\"; grant all"));
    }

    private static void assertTargetScope(Database db) throws SQLException {
        var target = db.callsOf(Check.TARGET).getFirst();
        assertThat(target.sql()).contains("current_database()", "inet_server_port()", "inet_server_addr()", "current_user");
        verify(target.statement()).setObject(1, DATABASE);
        verify(target.statement()).setObject(2, PORT);
        verify(target.statement()).setObject(3, OWNER);
        var schema = db.callsOf(Check.SCHEMA).getFirst();
        assertThat(schema.sql()).contains("rolcanlogin", "rolinherit", "rolbypassrls", "pg_auth_members",
                "V4__orders.sql", "V7__order_broker_correlation.sql", "V10__unique_broker_order_identity.sql",
                "V25__protective_exit_claims.sql");
        verify(schema.statement()).setObject(1, OWNER);
        verify(schema.statement()).setObject(2, RUNTIME);
    }

    private static void assertRestrictedBody(String routine, String sql) {
        switch (routine) {
            case "trading.lock_protective_entry" -> assertThat(sql).contains("entry.order_id=$1",
                    "entry.instrument_id=$2", "entry.version=$3", "entry.quantity=$4", "entry.side='buy'",
                    "for share of entry").doesNotContain("insert into", "update trading.", "delete from");
            case "trading.lock_protective_sell" -> assertThat(sql).contains("sell.order_id=$1", "claim.account_id=$2",
                    "claim.instrument_id=$3", "claim.trading_date=$4", "sell.broker_correlation_id=claim.correlation",
                    "sell.quantity=claim.owned_quantity", "sell.side='sell'", "for update of sell")
                    .doesNotContain("insert into", "update trading.", "delete from");
            case "trading.create_protective_sell" -> assertThat(sql).contains("claim.account_id=$1",
                    "claim.instrument_id=$2", "claim.trading_date=$3", "claim.broker_order_id is null",
                    "trading.lock_protective_entry(", "for update of claim", "insert into trading.order_idempotency(",
                    "insert into trading.orders(", "'sell',claim.owned_quantity", "'submitting'",
                    "'protective-exit:' || claim.correlation", "on conflict(idempotency_key) do nothing")
                    .doesNotContain("update trading.", "delete from");
            case "trading.advance_protective_sell" -> assertThat(sql).contains("claim.account_id=$1",
                    "claim.instrument_id=$2", "claim.trading_date=$3", "sell.order_id=$4", "sell.version=$5",
                    "sell.side='sell'", "sell.broker_correlation_id=totals.correlation", "sum(fill.quantity)",
                    "totals.units <=totals.owned_quantity", "version=sell.version + 1", "update trading.orders")
                    .doesNotContain("insert into", "delete from");
            default -> throw new AssertionError("Unexpected restricted routine " + routine);
        }
    }

    private static List<String> expectedGrants() {
        var expected = new ArrayList<>(List.of(
                grant("usage on schema trading"),
                columns("select", "orders", "order_id,idempotency_key,instrument_id,side,quantity,order_type,product,"
                        + "validity,limit_price,trigger_price,disclosed_quantity,variety,state,broker_order_id,"
                        + "broker_correlation_id,failure_category,created_at,updated_at,version"),
                columns("select", "order_idempotency", "order_id,idempotency_key"),
                columns("select", "protective_exit_claims", "account_id,instrument_id,trading_date,entry_order_id,"
                        + "entry_version,session_id,owned_quantity,exit_trigger,calendar_fingerprint,"
                        + "square_off_second,square_off_nano,target_second,target_nano,correlation,started_at,"
                        + "broker_order_id,exchange_updated_at"),
                columns("insert", "protective_exit_claims", "account_id,instrument_id,trading_date,entry_order_id,"
                        + "entry_version,session_id,owned_quantity,exit_trigger,calendar_fingerprint,"
                        + "square_off_second,square_off_nano,target_second,target_nano"),
                columns("update", "protective_exit_claims", "correlation,started_at,broker_order_id,exchange_updated_at"),
                columns("select", "protective_exit_fills", "account_id,instrument_id,trading_date,broker_trade_id,"
                        + "quantity,price,filled_at"),
                columns("insert", "protective_exit_fills", "account_id,instrument_id,trading_date,broker_trade_id,"
                        + "quantity,price,filled_at")));
        ROUTINES.forEach(signature -> expected.add(grant("execute on function " + signature)));
        return expected;
    }

    private static String columns(String verb, String table, String names) {
        return grant(verb + "(" + names + ") on trading." + table);
    }

    private static String grant(String clause) {
        return canonicalGrant("grant " + clause + " to " + RUNTIME);
    }

    private static String normalize(String sql) {
        return sql.toLowerCase(Locale.ROOT).replace("\"", "").strip().replaceAll("\\s+", " ")
                .replace(" on table ", " on ").replaceAll("\\s*([,=(])\\s*", "$1").replaceAll("\\s*\\)", ")");
    }

    private static String canonicalGrant(String statement) {
        String sql = normalize(statement);
        var match = COLUMNS.matcher(sql);
        if (!match.matches()) return sql;
        var names = Arrays.stream(match.group(2).split(",")).sorted().collect(Collectors.joining(","));
        return "grant " + match.group(1) + "(" + names + ") on " + match.group(3) + " to " + match.group(4);
    }

    private enum Check { TARGET, SCHEMA, ROUTINE_PRESENT, ROUTINE, GRANTS }

    private enum Event { GRANT, COMMIT }

    private record CatalogCall(Check check, String sql, PreparedStatement statement) {}

    private static final class Database {
        private final DataSource source = mock(DataSource.class);
        private final Connection connection = mock(Connection.class);
        private final Statement ddl = mock(Statement.class);
        private final Map<Check, Boolean> answers = new EnumMap<>(Check.class);
        private final List<CatalogCall> calls = new ArrayList<>();
        private final List<String> ddlCommands = new ArrayList<>();
        private final List<Object> events = new ArrayList<>();
        private Check duplicate;

        private Database() throws SQLException {
            when(source.getConnection()).thenReturn(connection);
            when(connection.getAutoCommit()).thenReturn(true);
            when(connection.createStatement()).thenReturn(ddl);
            when(connection.prepareStatement(anyString())).thenAnswer(invocation -> {
                String sql = invocation.getArgument(0);
                var check = Arrays.stream(Check.values())
                        .filter(value -> sql.stripLeading().startsWith("/* PROTECTIVE_EXIT_" + value.name() + " */"))
                        .findFirst().orElseThrow(() -> new AssertionError("Unexpected catalog query " + sql));
                var statement = mock(PreparedStatement.class);
                var result = mock(ResultSet.class);
                boolean answer = answers.getOrDefault(check, check != Check.ROUTINE_PRESENT);
                when(result.next()).thenReturn(true, check == duplicate, false);
                when(result.getObject(1, Boolean.class)).thenReturn(answer);
                when(result.getBoolean(1)).thenReturn(answer);
                when(statement.executeQuery()).thenReturn(result);
                calls.add(new CatalogCall(check, sql, statement));
                events.add(check);
                return statement;
            });
            when(ddl.execute(anyString())).thenAnswer(invocation -> {
                String sql = invocation.getArgument(0);
                ddlCommands.add(sql);
                if (normalize(sql).startsWith("grant ")) events.add(Event.GRANT);
                return false;
            });
            doAnswer(invocation -> {
                events.add(Event.COMMIT);
                return null;
            }).when(connection).commit();
        }

        private List<CatalogCall> callsOf(Check check) {
            return calls.stream().filter(call -> call.check() == check).toList();
        }

        private List<String> grants() {
            return ddlCommands.stream().map(PostgresProtectiveExitGrantProvisionerTest::canonicalGrant)
                    .filter(sql -> sql.startsWith("grant ")).toList();
        }
    }
}
