package com.kitehybrid.platform.operator.infrastructure;

import com.kitehybrid.platform.operator.application.CandidateOrderLifecycle.Candidate;
import com.kitehybrid.platform.operator.application.GuardedAccountEodReadiness.CloseScope;
import com.kitehybrid.platform.operator.application.GuardedAccountEodReadiness.EntryBasis;
import com.kitehybrid.platform.operator.application.IntradayProtectiveExitService.PositionKey;
import com.kitehybrid.platform.operator.application.JavaOwnedEodRosterSource.AccountEvidence;
import com.kitehybrid.platform.operator.application.JavaOwnedEodRosterSource.Position;
import com.kitehybrid.platform.order.domain.command.OrderProduct;
import com.kitehybrid.platform.order.domain.command.OrderSide;
import com.kitehybrid.platform.order.domain.command.OrderType;
import com.kitehybrid.platform.order.domain.command.OrderValidity;
import com.kitehybrid.platform.order.domain.command.OrderVariety;
import com.kitehybrid.platform.order.domain.command.PlaceOrder;
import com.kitehybrid.platform.shared.domain.Identifiers.InstrumentId;
import com.kitehybrid.platform.shared.domain.Identifiers.OrderId;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.mockito.Answers;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.SQLStateSQLExceptionTranslator;

import static com.kitehybrid.platform.operator.infrastructure.PostgresEodAccountCapturePublisher.PublishResult.PUBLISHED;
import static com.kitehybrid.platform.operator.infrastructure.PostgresEodAccountCapturePublisher.PublishResult.REJECTED;
import static com.kitehybrid.platform.operator.infrastructure.PostgresEodAccountCapturePublisher.PublishResult.REPLAYED;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class PostgresEodAccountCapturePublisherTest {
    private static final UUID ACCOUNT = new UUID(0, 1);
    private static final UUID SESSION = new UUID(0, 2);
    private static final UUID FOREIGN = new UUID(0, 3);
    private static final LocalDate DATE = LocalDate.of(2027, 1, 15);
    private static final CloseScope SCOPE = new CloseScope(ACCOUNT, SESSION, DATE);
    private static final OffsetDateTime CAPTURED_AT = OffsetDateTime.parse("2027-01-15T10:00:01.123456Z");
    private static final String FINGERPRINT = "a".repeat(64);
    private static final OrderId FIRST = new OrderId(new UUID(0, 4));
    private static final OrderId SECOND = new OrderId(new UUID(0, 5));
    private static final OrderId EXTRA = new OrderId(new UUID(0, 6));
    private static final InstrumentId INFY = new InstrumentId(new UUID(0, 7));
    private static final InstrumentId TCS = new InstrumentId(new UUID(0, 8));
    private static final Position FIRST_DETAIL = position(FIRST, INFY, 4, 5);
    private static final Position SECOND_DETAIL = position(SECOND, TCS, 7, 1);
    private static final Set<OrderId> INVENTORY = Set.of(FIRST, SECOND);
    private static final List<Position> POSITIONS = List.of(FIRST_DETAIL, SECOND_DETAIL);
    private static final AccountEvidence CAPTURE = evidence(INVENTORY, POSITIONS);
    private static final String HEADER = "eod_account_captures";
    private static final String OWNED = "eod_account_owned_entries";
    private static final String DETAIL = "eod_account_positions";

    @Test
    void publishesExactHeaderInventoryAndPositionsInOneTransaction() throws SQLException {
        var db = new Fixture();

        assertEquals(PUBLISHED, db.publisher.publish(SCOPE, CAPTURE));

        assertEquals(List.of(HEADER, OWNED, OWNED, DETAIL, DETAIL),
                db.inserts().stream().map(StatementCall::table).toList());
        assertEquals(args(FINGERPRINT, CAPTURED_AT, 2), db.inserts(HEADER).getFirst().parameters());
        assertEquals(Set.of(args(FIRST.value()), args(SECOND.value())), db.parameters("insert", OWNED));
        assertEquals(Set.of(args(FIRST.value(), INFY.value(), 4L, 5L, "buy-4", 3L, new BigDecimal("101.25"), 1L),
                args(SECOND.value(), TCS.value(), 7L, 1L, "buy-5", 3L, new BigDecimal("101.25"), 1L)),
                db.parameters("insert", DETAIL));
        assertTrue(db.calls.stream().allMatch(call -> call.operation().equals("insert")));
        verify(db.dataSource).getConnection();
        var order = inOrder(db.connection);
        order.verify(db.connection).setTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED);
        order.verify(db.connection).setAutoCommit(false);
        order.verify(db.connection, times(5)).prepareStatement(anyString());
        order.verify(db.connection).commit();
        order.verify(db.connection).close();
        verify(db.connection).setTransactionIsolation(Connection.TRANSACTION_SERIALIZABLE);
        verify(db.connection).setAutoCommit(true);
        verify(db.connection, never()).rollback();
    }

    @Test
    void rejectsForeignAccountSessionAndDateBeforeJdbc() throws SQLException {
        var db = new Fixture();
        for (var foreignScope : List.of(new CloseScope(FOREIGN, SESSION, DATE),
                new CloseScope(ACCOUNT, FOREIGN, DATE), new CloseScope(ACCOUNT, SESSION, DATE.plusDays(1)))) {
            var foreign = new AccountEvidence(foreignScope, FINGERPRINT, CAPTURED_AT.toInstant(), INVENTORY, POSITIONS);
            assertEquals(REJECTED, db.publisher.publish(SCOPE, foreign));
        }

        var key = FIRST_DETAIL.position();
        var entry = FIRST_DETAIL.entry();
        for (var foreignKey : List.of(new PositionKey(FOREIGN, INFY, DATE), new PositionKey(ACCOUNT, INFY, DATE.plusDays(1)))) {
            assertInvalidDetail(db, new Position(foreignKey, entry, FIRST_DETAIL.basis()));
        }
        for (var foreignEntry : List.of(new Candidate(FOREIGN, SESSION, FIRST, entry.initialTerms()),
                new Candidate(ACCOUNT, FOREIGN, FIRST, entry.initialTerms()))) {
            assertInvalidDetail(db, new Position(key, foreignEntry, FIRST_DETAIL.basis()));
        }
        verifyNoInteractions(db.dataSource);
    }

    @Test
    void rejectsMissingExtraDuplicateAndUnpersistablePositionsBeforeJdbc() throws SQLException {
        var db = new Fixture();
        for (var invalid : List.of(
                evidence(INVENTORY, List.of(FIRST_DETAIL)),
                evidence(INVENTORY, List.of(FIRST_DETAIL, SECOND_DETAIL, position(EXTRA, TCS, 9, 1))),
                evidence(INVENTORY, List.of(FIRST_DETAIL, position(EXTRA, TCS, 9, 1))),
                evidence(INVENTORY, List.of(FIRST_DETAIL, FIRST_DETAIL)),
                evidence(INVENTORY, List.of(FIRST_DETAIL, position(SECOND, INFY, 7, 1))),
                evidence(Set.of(), List.of()))) {
            assertEquals(REJECTED, db.publisher.publish(SCOPE, invalid));
        }
        assertInvalidDetail(db, new Position(new PositionKey(ACCOUNT, TCS, DATE), FIRST_DETAIL.entry(), FIRST_DETAIL.basis()));
        var unpersistablePrice = new PlaceOrder("buy-4", INFY, OrderSide.BUY, 3L, OrderType.LIMIT,
                OrderProduct.INTRADAY, OrderValidity.DAY, Optional.of(new BigDecimal("1E+36")),
                Optional.empty(), 1L, OrderVariety.REGULAR);
        for (var invalidTerms : List.of(terms(FIRST, INFY, OrderSide.SELL, 1), terms(FIRST, INFY, OrderSide.BUY, 4),
                unpersistablePrice)) {
            assertInvalidDetail(db, new Position(FIRST_DETAIL.position(), new Candidate(ACCOUNT, SESSION, FIRST, invalidTerms),
                    FIRST_DETAIL.basis()));
        }
        for (var invalid : List.of(
                new AccountEvidence(SCOPE, "bad fingerprint", CAPTURED_AT.toInstant(), INVENTORY, POSITIONS),
                new AccountEvidence(SCOPE, FINGERPRINT, CAPTURED_AT.toInstant().plusNanos(1), INVENTORY, POSITIONS))) {
            assertEquals(REJECTED, db.publisher.publish(SCOPE, invalid));
        }
        verifyNoInteractions(db.dataSource);
    }

    @Test
    void failureAfterFirstPositionRollsBackHeaderInventoryAndDetails() throws SQLException {
        var db = new Fixture();
        db.failLastDetail = true;

        assertEquals(REJECTED, db.publisher.publish(SCOPE, CAPTURE));

        assertEquals(List.of(HEADER, OWNED, OWNED, DETAIL, DETAIL),
                db.inserts().stream().map(StatementCall::table).toList());
        var order = inOrder(db.connection);
        order.verify(db.connection, times(5)).prepareStatement(anyString());
        order.verify(db.connection).rollback();
        order.verify(db.connection).close();
        verify(db.connection, never()).commit();
        verify(db.connection).setAutoCommit(true);
    }

    @Test
    void unexpectedChildUpdateCountRollsBackWithoutContinuingToDetails() throws SQLException {
        var db = new Fixture();
        db.ownedCount = 0;

        assertEquals(REJECTED, db.publisher.publish(SCOPE, CAPTURE));

        assertEquals(List.of(HEADER, OWNED), db.inserts().stream().map(StatementCall::table).toList());
        verify(db.connection).rollback();
        verify(db.connection, never()).commit();
    }

    @Test
    void failedCommitNeverReportsPublished() throws SQLException {
        var db = new Fixture();
        doThrow(new SQLException("simulated commit failure", "08006")).when(db.connection).commit();

        assertEquals(REJECTED, db.publisher.publish(SCOPE, CAPTURE));

        assertEquals(5, db.inserts().size());
        var order = inOrder(db.connection);
        order.verify(db.connection).commit();
        order.verify(db.connection).rollback();
        order.verify(db.connection).close();
    }

    @Test
    void exactReplayWithReorderedPositionsDoesNotInsertChildrenAgain() throws SQLException {
        var db = new Fixture();

        assertEquals(PUBLISHED, db.publisher.publish(SCOPE, CAPTURE));
        db.headerCount = 0;
        assertEquals(REPLAYED, db.publisher.publish(SCOPE, evidence(INVENTORY, List.of(SECOND_DETAIL, FIRST_DETAIL))));

        assertEquals(2, db.inserts(HEADER).size());
        assertEquals(2, db.inserts(OWNED).size());
        assertEquals(2, db.inserts(DETAIL).size());
        for (var table : List.of(HEADER, OWNED, DETAIL)) {
            assertEquals(Set.of(args()), db.parameters("select", table));
        }
        verify(db.dataSource, times(2)).getConnection();
        verify(db.connection, times(2)).commit();
        verify(db.connection, never()).rollback();
    }

    @Test
    void replayRejectsChangedOrIncompleteCaptureWithoutUpdatingImmutableRows() throws SQLException {
        var db = new Fixture();
        db.headerCount = 0;
        for (var changed : List.of(
                new AccountEvidence(SCOPE, "b".repeat(64), CAPTURED_AT.toInstant(), INVENTORY, POSITIONS),
                new AccountEvidence(SCOPE, FINGERPRINT, CAPTURED_AT.plusSeconds(1).toInstant(), INVENTORY, POSITIONS),
                evidence(INVENTORY, List.of(position(FIRST, INFY, 5, 5), SECOND_DETAIL)),
                evidence(INVENTORY, List.of(position(FIRST, INFY, 4, 4), SECOND_DETAIL)))) {
            assertEquals(REJECTED, db.publisher.publish(SCOPE, changed));
        }
        db.rows.put(DETAIL, List.of(detail(FIRST_DETAIL)));
        assertEquals(REJECTED, db.publisher.publish(SCOPE, CAPTURE));
        db.rows.put(OWNED, List.of(scoped(Map.of("entry_order_id", FIRST.value()))));
        assertEquals(REJECTED, db.publisher.publish(SCOPE, CAPTURE));
        db.rows.put(HEADER, List.of(scoped(Map.of("calendar_fingerprint", FINGERPRINT, "captured_at", CAPTURED_AT,
                "owned_entry_count", 2, "session_id", FOREIGN))));
        assertEquals(REJECTED, db.publisher.publish(SCOPE, CAPTURE));

        assertEquals(7, db.inserts(HEADER).size());
        assertTrue(db.inserts(OWNED).isEmpty());
        assertTrue(db.inserts(DETAIL).isEmpty());
        verify(db.connection, times(7)).rollback();
        verify(db.connection, never()).commit();
    }

    private static void assertInvalidDetail(Fixture db, Position position) {
        assertEquals(REJECTED, db.publisher.publish(SCOPE, evidence(INVENTORY, List.of(position, SECOND_DETAIL))));
    }

    private static Position position(OrderId order, InstrumentId instrument, long version, long openedUnits) {
        return new Position(new PositionKey(ACCOUNT, instrument, DATE),
                new Candidate(ACCOUNT, SESSION, order, terms(order, instrument, OrderSide.BUY, 1)),
                new EntryBasis(version, openedUnits));
    }

    private static PlaceOrder terms(OrderId order, InstrumentId instrument, OrderSide side, long disclosed) {
        return new PlaceOrder("buy-" + order.value().getLeastSignificantBits(), instrument, side, 3L, OrderType.LIMIT,
                OrderProduct.INTRADAY, OrderValidity.DAY, Optional.of(new BigDecimal("101.2500")),
                Optional.empty(), disclosed, OrderVariety.REGULAR);
    }

    private static AccountEvidence evidence(Set<OrderId> inventory, List<Position> details) {
        return new AccountEvidence(SCOPE, FINGERPRINT, CAPTURED_AT.toInstant(), inventory, details);
    }

    private static List<Object> args(Object... suffix) {
        List<Object> parameters = new ArrayList<>(List.of(ACCOUNT, SESSION, DATE));
        parameters.addAll(List.of(suffix));
        return parameters;
    }

    private static Map<String, Object> scoped(Map<String, Object> extra) {
        var fields = new HashMap<String, Object>(Map.of("account_id", ACCOUNT, "session_id", SESSION, "trading_date", DATE));
        fields.putAll(extra);
        return fields;
    }

    private static Map<String, Object> detail(Position position) {
        var entry = position.entry();
        var terms = entry.initialTerms();
        return scoped(Map.of("entry_order_id", entry.orderId().value(), "instrument_id", terms.instrumentId().value(),
                "entry_version", position.basis().entryVersion(), "opened_units", position.basis().openedUnits(),
                "initial_idempotency_key", terms.idempotencyKey(), "initial_quantity", terms.quantity(),
                "initial_limit_price", terms.limitPrice().orElseThrow().setScale(4),
                "initial_disclosed_quantity", terms.disclosedQuantity()));
    }

    private static ResultSet resultSet(List<Map<String, Object>> rows) {
        var iterator = rows.iterator();
        var current = new HashMap<String, Object>();
        return mock(ResultSet.class, call -> switch (call.getMethod().getName()) {
            case "next" -> {
                current.clear();
                if (!iterator.hasNext()) yield false;
                current.putAll(iterator.next());
                yield true;
            }
            case "getObject" -> call.getArgument(1, Class.class).cast(current.get(call.getArgument(0, String.class)));
            case "getString", "getBigDecimal" -> current.get(call.getArgument(0, String.class));
            default -> Answers.RETURNS_DEFAULTS.answer(call);
        });
    }

    private record StatementCall(String operation, String table, List<Object> parameters) {}

    private static final class Fixture {
        private final DataSource dataSource = mock(DataSource.class);
        private final Connection connection = mock(Connection.class);
        private final PostgresEodAccountCapturePublisher publisher;
        private final List<StatementCall> calls = new ArrayList<>();
        private final Map<String, List<Map<String, Object>>> rows = new HashMap<>(Map.of(
                HEADER, List.of(scoped(Map.of("calendar_fingerprint", FINGERPRINT, "captured_at", CAPTURED_AT,
                        "owned_entry_count", 2))),
                OWNED, List.of(scoped(Map.of("entry_order_id", FIRST.value())),
                        scoped(Map.of("entry_order_id", SECOND.value()))),
                DETAIL, List.of(detail(FIRST_DETAIL), detail(SECOND_DETAIL))));
        private int headerCount = 1;
        private int ownedCount = 1;
        private boolean failLastDetail;

        private Fixture() throws SQLException {
            when(dataSource.getConnection()).thenReturn(connection);
            when(connection.getAutoCommit()).thenReturn(true);
            when(connection.getTransactionIsolation()).thenReturn(Connection.TRANSACTION_SERIALIZABLE);
            when(connection.prepareStatement(anyString())).thenAnswer(call -> statement(call.getArgument(0, String.class)));
            var jdbc = new JdbcTemplate(dataSource);
            jdbc.setExceptionTranslator(new SQLStateSQLExceptionTranslator());
            publisher = new PostgresEodAccountCapturePublisher(jdbc);
        }

        private PreparedStatement statement(String rawSql) {
            var sql = rawSql.strip().toLowerCase(Locale.ROOT);
            var compact = sql.replaceAll("\\s+", "");
            var table = List.of(HEADER, OWNED, DETAIL).stream().filter(name -> compact.contains("trading." + name))
                    .findFirst().orElseThrow();
            if (sql.startsWith("insert")) {
                assertTrue(compact.startsWith("insertintotrading." + table + "(account_id,session_id,trading_date,"));
                if (table.equals(HEADER)) {
                    assertTrue(compact.endsWith("onconflict(account_id,session_id,trading_date)donothing"));
                }
            } else {
                assertTrue(sql.startsWith("select"), "Capture SQL may only insert or read");
                assertTrue(compact.contains("whereaccount_id=?andsession_id=?andtrading_date=?"));
            }
            var parameters = new TreeMap<Integer, Object>();
            return mock(PreparedStatement.class, call -> {
                var method = call.getMethod().getName();
                if (method.startsWith("set") && call.getArguments().length >= 2) {
                    parameters.put(call.getArgument(0, Integer.class), call.getArgument(1));
                    return null;
                }
                if (method.equals("executeUpdate")) {
                    assertTrue(sql.startsWith("insert"));
                    calls.add(new StatementCall("insert", table, List.copyOf(parameters.values())));
                    if (table.equals(HEADER)) return headerCount;
                    if (table.equals(OWNED)) return ownedCount;
                    if (failLastDetail && inserts(DETAIL).size() == 2) throw new SQLException("simulated position write failure", "23503");
                    return 1;
                }
                if (method.equals("executeQuery")) {
                    assertTrue(sql.startsWith("select"));
                    calls.add(new StatementCall("select", table, List.copyOf(parameters.values())));
                    return resultSet(rows.get(table));
                }
                return Answers.RETURNS_DEFAULTS.answer(call);
            });
        }

        private List<StatementCall> inserts() {
            return calls.stream().filter(call -> call.operation().equals("insert")).toList();
        }

        private List<StatementCall> inserts(String table) {
            return inserts().stream().filter(call -> call.table().equals(table)).toList();
        }

        private Set<List<Object>> parameters(String operation, String table) {
            return Set.copyOf(calls.stream().filter(call -> call.operation().equals(operation) && call.table().equals(table))
                    .map(StatementCall::parameters).toList());
        }
    }
}
