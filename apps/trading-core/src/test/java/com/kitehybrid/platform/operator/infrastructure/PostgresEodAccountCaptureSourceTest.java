package com.kitehybrid.platform.operator.infrastructure;

import com.kitehybrid.platform.historical.domain.TradingCalendar;
import com.kitehybrid.platform.operator.application.CandidateOrderLifecycle.Candidate;
import com.kitehybrid.platform.operator.application.GuardedAccountEodReadiness;
import com.kitehybrid.platform.operator.application.GuardedAccountEodReadiness.CloseScope;
import com.kitehybrid.platform.operator.application.GuardedAccountEodReadiness.EntryBasis;
import com.kitehybrid.platform.operator.application.GuardedProtectiveExitLifecycle;
import com.kitehybrid.platform.operator.application.GuardedProtectiveExitLifecycle.EodReadiness;
import com.kitehybrid.platform.operator.application.IntradayProtectiveExitService.PositionKey;
import com.kitehybrid.platform.operator.application.JavaOwnedEodRosterSource;
import com.kitehybrid.platform.operator.application.JavaOwnedEodRosterSource.Position;
import com.kitehybrid.platform.order.application.OrderRepository;
import com.kitehybrid.platform.order.domain.command.OrderProduct;
import com.kitehybrid.platform.order.domain.command.OrderSide;
import com.kitehybrid.platform.order.domain.command.OrderType;
import com.kitehybrid.platform.order.domain.command.OrderValidity;
import com.kitehybrid.platform.order.domain.command.OrderVariety;
import com.kitehybrid.platform.order.domain.command.PlaceOrder;
import com.kitehybrid.platform.shared.application.ExecutionSession;
import com.kitehybrid.platform.shared.domain.Identifiers.InstrumentId;
import com.kitehybrid.platform.shared.domain.Identifiers.OrderId;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.mockito.Answers;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.SQLStateSQLExceptionTranslator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class PostgresEodAccountCaptureSourceTest {
    private static final UUID ACCOUNT = new UUID(0, 1);
    private static final UUID SESSION = new UUID(0, 2);
    private static final UUID FOREIGN = new UUID(0, 3);
    private static final LocalDate DATE = LocalDate.of(2027, 1, 15);
    private static final CloseScope SCOPE = new CloseScope(ACCOUNT, SESSION, DATE);
    private static final OffsetDateTime CAPTURED = OffsetDateTime.parse("2027-01-15T10:00:01Z");
    private static final Clock CLOCK = Clock.fixed(CAPTURED.plusSeconds(1).toInstant(), ZoneOffset.UTC);
    private static final TradingCalendar CALENDAR = new TradingCalendar("capture-fixture", "mock NSE calendar",
            Map.of(DATE, new TradingCalendar.Day(TradingCalendar.Status.EXPECTED_SESSION,
                    List.of(new TradingCalendar.Session(LocalTime.of(9, 15), LocalTime.of(15, 30))))));
    private static final OrderId FIRST = new OrderId(new UUID(0, 4));
    private static final OrderId SECOND = new OrderId(new UUID(0, 5));
    private static final InstrumentId FIRST_INSTRUMENT = new InstrumentId(new UUID(0, 6));
    private static final InstrumentId SECOND_INSTRUMENT = new InstrumentId(new UUID(0, 7));
    private static final Map<String, Object> HEADER = scoped(Map.of("calendar_fingerprint", CALENDAR.fingerprint(),
            "captured_at", CAPTURED, "owned_entry_count", 2));
    private static final Map<String, Object> FIRST_OWNED = owned(FIRST);
    private static final Map<String, Object> SECOND_OWNED = owned(SECOND);
    private static final List<Map<String, Object>> OWNED = List.of(FIRST_OWNED, SECOND_OWNED);
    private static final Map<String, Object> FIRST_DETAIL = position(FIRST, FIRST_INSTRUMENT, "buy-1", 5, "101.25", 1, 4, 3);
    private static final Map<String, Object> SECOND_DETAIL = position(SECOND, SECOND_INSTRUMENT, "buy-2", 2, "202.50", 0, 7, 4);
    private static final List<Map<String, Object>> POSITIONS = List.of(FIRST_DETAIL, SECOND_DETAIL);

    @Test
    void exactCaptureUsesAnEnforcedReadOnlySnapshotAndRetainsOriginalTerms() throws SQLException {
        var db = new Fixture(List.of(HEADER), OWNED, POSITIONS);
        var captured = db.source.read(SCOPE).orElseThrow();
        assertEquals(SCOPE, captured.scope());
        assertEquals(CALENDAR.fingerprint(), captured.calendarFingerprint());
        assertEquals(CAPTURED.toInstant(), captured.capturedAt());
        assertEquals(Set.of(FIRST, SECOND), captured.ownedEntryOrders());
        assertEquals(Set.of(
                expected(FIRST, FIRST_INSTRUMENT, "buy-1", 5, "101.25", 1, 4, 3),
                expected(SECOND, SECOND_INSTRUMENT, "buy-2", 2, "202.50", 0, 7, 4)), Set.copyOf(captured.positions()));
        assertEquals(2, captured.positions().size());

        verify(db.dataSource).getConnection();
        verify(db.connection).setReadOnly(true);
        verify(db.connection).setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
        verify(db.connection).setAutoCommit(false);
        var sequence = inOrder(db.control, db.header, db.owned, db.positions, db.connection);
        sequence.verify(db.control).executeUpdate("SET TRANSACTION READ ONLY");
        sequence.verify(db.header).executeQuery();
        sequence.verify(db.owned).executeQuery();
        sequence.verify(db.positions).executeQuery();
        sequence.verify(db.connection).commit();
        sequence.verify(db.connection).close();
        verify(db.connection).setReadOnly(false);
        verify(db.connection).setTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED);
        verify(db.connection).setAutoCommit(true);
        verify(db.control).close();
        verifyNoMoreInteractions(db.control);
        for (var statement : List.of(db.header, db.owned, db.positions)) {
            verify(statement).setObject(1, ACCOUNT);
            verify(statement).setObject(2, SESSION);
            verify(statement).setObject(3, DATE);
            verify(statement, never()).executeUpdate();
            verify(statement).close();
        }
        for (var rows : db.resultSets) verify(rows).close();
    }

    @Test
    void absentDuplicateOrForeignHeaderNeverReadsPositionRows() throws SQLException {
        for (var headers : List.of(List.<Map<String, Object>>of(), List.of(HEADER, HEADER),
                List.of(changed(HEADER, "account_id", FOREIGN)), List.of(changed(HEADER, "session_id", FOREIGN)),
                List.of(changed(HEADER, "trading_date", DATE.minusDays(1))))) {
            var db = new Fixture(headers, OWNED, POSITIONS);
            assertTrue(db.source.read(SCOPE).isEmpty());
            verifyNoInteractions(db.owned, db.positions);
            verify(db.connection).close();
        }
    }

    @Test
    void matchingButTruncatedInventoryAndDetailsKeepReadinessUnverified() throws SQLException {
        var db = new Fixture(List.of(HEADER), List.of(FIRST_OWNED), List.of(FIRST_DETAIL));
        var orders = mock(OrderRepository.class);
        var session = mock(ExecutionSession.class);
        when(session.executionIdentity()).thenReturn(Optional.of(SESSION));
        var source = new JavaOwnedEodRosterSource(db.source, orders, session, CALENDAR, CLOCK);
        var lifecycle = mock(GuardedProtectiveExitLifecycle.class);

        assertEquals(EodReadiness.UNVERIFIED,
                new GuardedAccountEodReadiness(CLOCK, source).assess(SCOPE, CALENDAR, List.of(lifecycle)));
        verifyNoInteractions(orders, lifecycle);
        verify(db.connection).close();
    }

    @Test
    void duplicateAndForeignOwnedEntriesWithholdCapture() throws SQLException {
        for (var owned : List.of(List.of(FIRST_OWNED, FIRST_OWNED),
                List.of(FIRST_OWNED, changed(SECOND_OWNED, "session_id", FOREIGN)),
                List.of(FIRST_OWNED, changed(SECOND_OWNED, "trading_date", DATE.plusDays(1))))) {
            var db = new Fixture(List.of(HEADER), owned, POSITIONS);
            assertTrue(db.source.read(SCOPE).isEmpty());
        }
    }

    @Test
    void detailsMustCoverExactlyTheOwnedEntriesAndDistinctInstruments() throws SQLException {
        var extra = position(new OrderId(new UUID(0, 8)), new InstrumentId(new UUID(0, 9)), "buy-3", 2, "101", 0, 3, 2);
        for (var positions : List.of(List.of(FIRST_DETAIL), List.of(FIRST_DETAIL, SECOND_DETAIL, extra),
                List.of(FIRST_DETAIL, extra), List.of(FIRST_DETAIL, FIRST_DETAIL),
                List.of(FIRST_DETAIL, changed(SECOND_DETAIL, "account_id", FOREIGN)),
                List.of(FIRST_DETAIL, changed(SECOND_DETAIL, "instrument_id", FIRST_INSTRUMENT.value())))) {
            var db = new Fixture(List.of(HEADER), OWNED, positions);
            assertTrue(db.source.read(SCOPE).isEmpty());
        }
    }

    @Test
    void malformedHeaderAndEntryDetailsFailClosed() throws SQLException {
        for (var header : List.of(changed(HEADER, "owned_entry_count", 0),
                changed(HEADER, "calendar_fingerprint", "invalid"), changed(HEADER, "captured_at", null))) {
            var db = new Fixture(List.of(header), OWNED, POSITIONS);
            assertTrue(db.source.read(SCOPE).isEmpty());
            verifyNoInteractions(db.owned, db.positions);
        }
        for (var badDetail : List.of(changed(SECOND_DETAIL, "opened_units", 0L),
                changed(SECOND_DETAIL, "entry_version", null), changed(SECOND_DETAIL, "entry_version", -1L),
                changed(SECOND_DETAIL, "initial_limit_price", BigDecimal.ZERO),
                changed(SECOND_DETAIL, "initial_disclosed_quantity", 3L))) {
            var db = new Fixture(List.of(HEADER), OWNED, List.of(FIRST_DETAIL, badDetail));
            assertTrue(db.source.read(SCOPE).isEmpty());
            verify(db.connection).close();
        }
    }

    @Test
    void jdbcFailureRollsBackAndClosesTheConnection() throws SQLException {
        var db = new Fixture(List.of(HEADER), OWNED, POSITIONS);
        when(db.positions.executeQuery()).thenThrow(new SQLException("simulated read failure", "08006"));

        assertTrue(db.source.read(SCOPE).isEmpty());
        verify(db.connection).rollback();
        verify(db.connection, never()).commit();
        verify(db.connection).close();
    }

    @Test
    void failureToEnforceReadOnlyPreventsCaptureQueries() throws SQLException {
        var db = new Fixture(List.of(HEADER), OWNED, POSITIONS);
        when(db.control.executeUpdate("SET TRANSACTION READ ONLY")).thenThrow(new SQLException("read-only unavailable"));

        assertTrue(db.source.read(SCOPE).isEmpty());
        verifyNoInteractions(db.header, db.owned, db.positions);
        verify(db.connection).close();
    }

    private static Position expected(OrderId id, InstrumentId instrument, String key, long initialQuantity,
                                     String limit, long disclosed, long version, long opened) {
        var terms = new PlaceOrder(key, instrument, OrderSide.BUY, initialQuantity, OrderType.LIMIT,
                OrderProduct.INTRADAY, OrderValidity.DAY, Optional.of(new BigDecimal(limit)), Optional.empty(),
                disclosed, OrderVariety.REGULAR);
        return new Position(new PositionKey(ACCOUNT, instrument, DATE), new Candidate(ACCOUNT, SESSION, id, terms),
                new EntryBasis(version, opened));
    }

    private static Map<String, Object> owned(OrderId order) {
        return scoped(Map.of("entry_order_id", order.value()));
    }

    private static Map<String, Object> position(OrderId order, InstrumentId instrument, String key, long quantity,
                                                String limit, long disclosed, long version, long opened) {
        return scoped(Map.of("entry_order_id", order.value(), "instrument_id", instrument.value(),
                "initial_idempotency_key", key, "initial_quantity", quantity, "initial_limit_price", new BigDecimal(limit),
                "initial_disclosed_quantity", disclosed, "entry_version", version, "opened_units", opened));
    }

    private static Map<String, Object> scoped(Map<String, ?> fields) {
        var result = new HashMap<String, Object>(fields);
        result.put("account_id", ACCOUNT);
        result.put("session_id", SESSION);
        result.put("trading_date", DATE);
        return result;
    }

    private static Map<String, Object> changed(Map<String, Object> row, String name, Object value) {
        var result = new HashMap<>(row);
        result.put(name, value);
        return result;
    }

    private static ResultSet rows(List<Map<String, Object>> data) {
        var index = new AtomicInteger(-1);
        return mock(ResultSet.class, call -> switch (call.getMethod().getName()) {
            case "next" -> index.incrementAndGet() < data.size();
            case "getObject" -> call.getArgument(1, Class.class).cast(
                    data.get(index.get()).get(call.getArgument(0, String.class)));
            case "getString", "getBigDecimal" -> data.get(index.get()).get(call.getArgument(0, String.class));
            default -> Answers.RETURNS_DEFAULTS.answer(call);
        });
    }

    private static final class Fixture {
        private final DataSource dataSource = mock(DataSource.class);
        private final Connection connection = mock(Connection.class);
        private final Statement control = mock(Statement.class);
        private final PreparedStatement header = mock(PreparedStatement.class);
        private final PreparedStatement owned = mock(PreparedStatement.class);
        private final PreparedStatement positions = mock(PreparedStatement.class);
        private final List<ResultSet> resultSets;
        private final PostgresEodAccountCaptureSource source;

        private Fixture(List<Map<String, Object>> headers, List<Map<String, Object>> inventory,
                        List<Map<String, Object>> details) throws SQLException {
            when(dataSource.getConnection()).thenReturn(connection);
            when(connection.getAutoCommit()).thenReturn(true);
            when(connection.getTransactionIsolation()).thenReturn(Connection.TRANSACTION_READ_COMMITTED);
            when(connection.createStatement()).thenReturn(control);
            when(connection.prepareStatement(anyString())).thenAnswer(call -> {
                var sql = call.getArgument(0, String.class).stripLeading().toLowerCase(Locale.ROOT);
                var compact = sql.replaceAll("\\s+", "");
                assertTrue(sql.startsWith("select"));
                assertTrue(compact.contains("account_id=?") && compact.contains("session_id=?")
                        && compact.contains("trading_date=?"));
                if (compact.contains("fromtrading.eod_account_captures")) return header;
                if (compact.contains("fromtrading.eod_account_owned_entries")) return owned;
                if (compact.contains("fromtrading.eod_account_positions")) return positions;
                throw new AssertionError("Unexpected capture query");
            });
            resultSets = List.of(rows(headers), rows(inventory), rows(details));
            when(header.executeQuery()).thenReturn(resultSets.get(0));
            when(owned.executeQuery()).thenReturn(resultSets.get(1));
            when(positions.executeQuery()).thenReturn(resultSets.get(2));
            var jdbc = new JdbcTemplate(dataSource);
            jdbc.setExceptionTranslator(new SQLStateSQLExceptionTranslator());
            source = new PostgresEodAccountCaptureSource(jdbc);
        }
    }
}
