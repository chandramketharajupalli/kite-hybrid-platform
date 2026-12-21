package com.kitehybrid.platform.operator.infrastructure;

import com.kitehybrid.platform.operator.application.CandidateOrderLifecycle.Candidate;
import com.kitehybrid.platform.operator.application.GuardedAccountEodReadiness.CloseScope;
import com.kitehybrid.platform.operator.infrastructure.PostgresFrozenEodInventorySource.OwnedEntry;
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
import java.sql.Statement;
import java.time.Clock;
import java.time.LocalDate;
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
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class PostgresEodOwnershipReaderTest {
    private static final UUID ACCOUNT = id(1);
    private static final UUID SESSION = id(2);
    private static final UUID SNAPSHOT = id(3);
    private static final UUID FIRST_ORDER = id(4);
    private static final UUID SECOND_ORDER = id(5);
    private static final UUID FIRST_INSTRUMENT = id(6);
    private static final UUID SECOND_INSTRUMENT = id(7);
    private static final UUID FIRST_DECISION = id(8);
    private static final UUID SECOND_DECISION = id(9);
    private static final UUID FOREIGN = id(10);
    private static final LocalDate DATE = LocalDate.of(2027, 1, 20);
    private static final CloseScope SCOPE = new CloseScope(ACCOUNT, SESSION, DATE);
    private static final String FINGERPRINT = "c".repeat(64);
    private static final OffsetDateTime CAPTURED = OffsetDateTime.parse("2027-01-20T10:00:01Z");
    private static final OffsetDateTime APPROVED = CAPTURED.plusSeconds(1);
    private static final Clock CLOCK = Clock.fixed(APPROVED.toInstant(), ZoneOffset.UTC);
    private static final Map<String, Object> HEADER = Map.of(
            "snapshot_id", SNAPSHOT, "account_id", ACCOUNT, "session_id", SESSION, "trading_date", DATE,
            "calendar_fingerprint", FINGERPRINT, "captured_at", CAPTURED, "approved_at", APPROVED,
            "owned_entry_count", 2);
    private static final Map<String, Object> FIRST_ENTRY = entry(FIRST_ORDER, FIRST_INSTRUMENT, "entry-first", 4,
            "101.25", 1);
    private static final Map<String, Object> SECOND_ENTRY = entry(SECOND_ORDER, SECOND_INSTRUMENT, "entry-second", 9,
            "30.125", 0);
    private static final Map<String, Object> FIRST_PIN = pin(FIRST_ORDER, FIRST_DECISION, 7, 6);
    private static final Map<String, Object> SECOND_PIN = pin(SECOND_ORDER, SECOND_DECISION, 12, 3);
    private static final List<Map<String, Object>> ENTRIES = List.of(FIRST_ENTRY, SECOND_ENTRY);
    private static final List<Map<String, Object>> PINS = List.of(SECOND_PIN, FIRST_PIN);

    @Test
    void readsTheExactApprovedScopeAndJoinsPinsByOrderWithoutChangingOriginalBuyTerms() throws SQLException {
        var fixture = new Fixture(List.of(HEADER), ENTRIES, PINS);

        var snapshot = reader().readApproved(fixture.connection, SCOPE).orElseThrow();

        assertEquals(SCOPE, snapshot.scope());
        assertEquals(FINGERPRINT, snapshot.calendarFingerprint());
        assertEquals(CAPTURED.toInstant(), snapshot.capturedAt());
        assertEquals(2, snapshot.ownedEntryCount());
        assertEquals(Set.of(new OwnedEntry(candidate(FIRST_ORDER, FIRST_INSTRUMENT, "entry-first", 4, "101.25", 1),
                        7, FIRST_DECISION, 6),
                new OwnedEntry(candidate(SECOND_ORDER, SECOND_INSTRUMENT, "entry-second", 9, "30.125", 0),
                        12, SECOND_DECISION, 3)), Set.copyOf(snapshot.entries()));

        var sequence = inOrder(fixture.connection, fixture.header, fixture.owned, fixture.pins);
        sequence.verify(fixture.connection).prepareStatement(anyString());
        sequence.verify(fixture.header).setObject(1, ACCOUNT);
        sequence.verify(fixture.header).setObject(2, SESSION);
        sequence.verify(fixture.header).setObject(3, DATE);
        sequence.verify(fixture.header).executeQuery();
        sequence.verify(fixture.connection).prepareStatement(anyString());
        sequence.verify(fixture.owned).setObject(1, SNAPSHOT);
        sequence.verify(fixture.owned).executeQuery();
        sequence.verify(fixture.connection).prepareStatement(anyString());
        sequence.verify(fixture.pins).setObject(1, SNAPSHOT);
        sequence.verify(fixture.pins).executeQuery();

        for (var statement : List.of(fixture.header, fixture.owned, fixture.pins)) {
            verify(statement).close();
            verify(statement, never()).executeUpdate();
            verify(statement, never()).execute();
        }
        verify(fixture.connection, never()).createStatement();
        verify(fixture.connection, never()).setAutoCommit(anyBoolean());
        verify(fixture.connection, never()).setReadOnly(anyBoolean());
        verify(fixture.connection, never()).setTransactionIsolation(anyInt());
        verify(fixture.connection, never()).commit();
        verify(fixture.connection, never()).rollback();
        verify(fixture.connection, never()).close();
    }

    @Test
    void missingDuplicateOrForeignHeadersCannotReadOwnershipOrPins() throws SQLException {
        for (var headers : List.of(List.<Map<String, Object>>of(), List.of(HEADER, HEADER),
                List.of(changed(HEADER, "account_id", FOREIGN)),
                List.of(changed(HEADER, "session_id", FOREIGN)),
                List.of(changed(HEADER, "trading_date", DATE.plusDays(1))))) {
            var fixture = new Fixture(headers, ENTRIES, PINS);

            assertTrue(reader().readApproved(fixture.connection, SCOPE).isEmpty());
            verifyNoInteractions(fixture.owned, fixture.pins);
        }
    }

    @Test
    void invalidApprovalChronologyAndMalformedHeaderDataCannotReadOwnershipOrPins() throws SQLException {
        for (var invalid : List.of(changed(HEADER, "snapshot_id", null),
                changed(HEADER, "calendar_fingerprint", "not-a-fingerprint"),
                changed(HEADER, "captured_at", null),
                changed(HEADER, "approved_at", CAPTURED.minusNanos(1)),
                changed(HEADER, "approved_at", APPROVED.plusNanos(1)),
                changed(HEADER, "owned_entry_count", 0),
                changed(HEADER, "owned_entry_count", null))) {
            var fixture = new Fixture(List.of(invalid), ENTRIES, PINS);

            assertTrue(reader().readApproved(fixture.connection, SCOPE).isEmpty());
            verifyNoInteractions(fixture.owned, fixture.pins);
        }
    }

    @Test
    void incompleteRepeatedOrMalformedOwnershipCannotSupplyPositions() throws SQLException {
        for (var invalid : List.of(List.of(FIRST_ENTRY), List.of(FIRST_ENTRY, FIRST_ENTRY),
                List.of(FIRST_ENTRY, SECOND_ENTRY, SECOND_ENTRY),
                List.of(FIRST_ENTRY, changed(SECOND_ENTRY, "instrument_id", FIRST_INSTRUMENT)),
                List.of(FIRST_ENTRY, changed(SECOND_ENTRY, "snapshot_id", FOREIGN)),
                List.of(FIRST_ENTRY, changed(SECOND_ENTRY, "entry_order_id", null)),
                List.of(FIRST_ENTRY, changed(SECOND_ENTRY, "initial_idempotency_key", " ")),
                List.of(FIRST_ENTRY, changed(SECOND_ENTRY, "initial_quantity", 0L)),
                List.of(FIRST_ENTRY, changed(SECOND_ENTRY, "initial_limit_price", BigDecimal.ZERO)),
                List.of(FIRST_ENTRY, changed(SECOND_ENTRY, "initial_disclosed_quantity", 10L)))) {
            var fixture = new Fixture(List.of(HEADER), invalid, PINS);

            assertTrue(reader().readApproved(fixture.connection, SCOPE).isEmpty(), invalid::toString);
        }
    }

    @Test
    void pinsMustMatchTheSnapshotAndExactOwnedOrderSetOneForOne() throws SQLException {
        for (var invalid : List.of(List.of(FIRST_PIN), List.of(FIRST_PIN, FIRST_PIN),
                List.of(FIRST_PIN, SECOND_PIN, SECOND_PIN),
                List.of(FIRST_PIN, changed(SECOND_PIN, "snapshot_id", FOREIGN)),
                List.of(FIRST_PIN, changed(SECOND_PIN, "entry_order_id", FOREIGN)),
                List.of(FIRST_PIN, changed(SECOND_PIN, "reconciliation_id", FIRST_DECISION)))) {
            var fixture = new Fixture(List.of(HEADER), ENTRIES, invalid);

            assertTrue(reader().readApproved(fixture.connection, SCOPE).isEmpty(), invalid::toString);
        }
    }

    @Test
    void malformedPinsAndNonpositiveSettledQuantitiesFailClosed() throws SQLException {
        for (var invalid : List.of(changed(SECOND_PIN, "reconciliation_id", null),
                changed(SECOND_PIN, "settled_version", -1L),
                changed(SECOND_PIN, "settled_version", null),
                changed(SECOND_PIN, "filled_units", 0L),
                changed(SECOND_PIN, "filled_units", null))) {
            var fixture = new Fixture(List.of(HEADER), ENTRIES, List.of(FIRST_PIN, invalid));

            assertTrue(reader().readApproved(fixture.connection, SCOPE).isEmpty(), invalid::toString);
        }
    }

    @Test
    void propagatesJdbcFailureWithoutClosingOrCommittingTheSuppliedConnection() throws SQLException {
        var fixture = new Fixture(List.of(HEADER), ENTRIES, PINS);
        var failure = new SQLException("mocked pin query failure", "08006");
        when(fixture.pins.executeQuery()).thenThrow(failure);

        assertSame(failure, assertThrows(SQLException.class, () -> reader().readApproved(fixture.connection, SCOPE)));
        verify(fixture.header).close();
        verify(fixture.owned).close();
        verify(fixture.pins).close();
        verify(fixture.connection, never()).close();
        verify(fixture.connection, never()).commit();
        verify(fixture.connection, never()).rollback();
    }

    @Test
    void outerRepeatableReadTransactionRollsBackTruncatedOwnershipBeforeReadingOrderHistory() throws SQLException {
        var fixture = new Fixture(List.of(HEADER), List.of(FIRST_ENTRY), PINS);
        var dataSource = mock(DataSource.class);
        var control = mock(Statement.class);
        when(dataSource.getConnection()).thenReturn(fixture.connection);
        when(fixture.connection.getAutoCommit()).thenReturn(true);
        when(fixture.connection.getTransactionIsolation()).thenReturn(Connection.TRANSACTION_READ_COMMITTED);
        when(fixture.connection.createStatement()).thenReturn(control);
        var jdbc = new JdbcTemplate(dataSource);
        jdbc.setExceptionTranslator(new SQLStateSQLExceptionTranslator());

        assertTrue(new PostgresFrozenEodInventorySource(jdbc, reader()).readApproved(SCOPE).isEmpty());

        var sequence = inOrder(fixture.connection, control, fixture.header, fixture.owned);
        sequence.verify(fixture.connection).setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
        sequence.verify(control).executeUpdate("SET TRANSACTION READ ONLY");
        sequence.verify(fixture.header).executeQuery();
        sequence.verify(fixture.owned).executeQuery();
        sequence.verify(fixture.connection).rollback();
        sequence.verify(fixture.connection).close();
        verify(dataSource).getConnection();
        verify(fixture.connection, never()).commit();
    }

    private static PostgresEodOwnershipReader reader() {
        return new PostgresEodOwnershipReader(CLOCK);
    }

    private static Candidate candidate(UUID order, UUID instrument, String key, long quantity,
                                       String price, long disclosed) {
        var instrumentId = new InstrumentId(instrument);
        return new Candidate(ACCOUNT, SESSION, new OrderId(order), new PlaceOrder(key, instrumentId, OrderSide.BUY,
                quantity, OrderType.LIMIT, OrderProduct.INTRADAY, OrderValidity.DAY,
                Optional.of(new BigDecimal(price)), Optional.empty(), disclosed, OrderVariety.REGULAR));
    }

    private static Map<String, Object> entry(UUID order, UUID instrument, String key, long quantity,
                                             String price, long disclosed) {
        return Map.of("snapshot_id", SNAPSHOT, "entry_order_id", order, "instrument_id", instrument,
                "initial_idempotency_key", key, "initial_quantity", quantity, "initial_limit_price",
                new BigDecimal(price), "initial_disclosed_quantity", disclosed);
    }

    private static Map<String, Object> pin(UUID order, UUID decision, long version, long filled) {
        return Map.of("snapshot_id", SNAPSHOT, "entry_order_id", order, "reconciliation_id", decision,
                "settled_version", version, "filled_units", filled);
    }

    private static Map<String, Object> changed(Map<String, Object> original, String field, Object replacement) {
        var copy = new HashMap<>(original);
        copy.put(field, replacement);
        return copy;
    }

    private static UUID id(long value) {
        return new UUID(0, value);
    }

    private static ResultSet rows(List<Map<String, Object>> data) {
        var index = new AtomicInteger(-1);
        return mock(ResultSet.class, call -> switch (call.getMethod().getName()) {
            case "next" -> index.incrementAndGet() < data.size();
            case "getObject" -> call.getArgument(1, Class.class).cast(data.get(index.get()).get(call.getArgument(0, String.class)));
            case "getString", "getBigDecimal" -> data.get(index.get()).get(call.getArgument(0, String.class));
            default -> Answers.RETURNS_DEFAULTS.answer(call);
        });
    }

    private static final class Fixture {
        private final Connection connection = mock(Connection.class);
        private final PreparedStatement header = mock(PreparedStatement.class);
        private final PreparedStatement owned = mock(PreparedStatement.class);
        private final PreparedStatement pins = mock(PreparedStatement.class);

        private Fixture(List<Map<String, Object>> headers, List<Map<String, Object>> entries,
                        List<Map<String, Object>> checkpoints) throws SQLException {
            when(connection.prepareStatement(anyString())).thenAnswer(call -> {
                var sql = call.getArgument(0, String.class);
                var compact = sql.replaceAll("\\s+", "").toLowerCase(Locale.ROOT);
                if (sql.contains("/* EOD_APPROVED_OWNERSHIP_HEADER */")) {
                    assertTrue(compact.contains("select") && compact.contains("trading.eod_approved_ownership_snapshots")
                            && compact.contains("account_id=?") && compact.contains("session_id=?")
                            && compact.contains("trading_date=?"));
                    return header;
                }
                if (sql.contains("/* EOD_APPROVED_OWNERSHIP_ENTRIES */")) {
                    assertTrue(compact.contains("select") && compact.contains("trading.eod_approved_owned_entries")
                            && compact.contains("snapshot_id=?"));
                    return owned;
                }
                if (sql.contains("/* EOD_APPROVED_SETTLEMENT_PINS */")) {
                    assertTrue(compact.contains("select") && compact.contains("trading.eod_approved_settlement_pins")
                            && compact.contains("snapshot_id=?"));
                    return pins;
                }
                throw new AssertionError("Unexpected query in approved ownership reader");
            });
            when(header.executeQuery()).thenReturn(rows(headers));
            when(owned.executeQuery()).thenReturn(rows(entries));
            when(pins.executeQuery()).thenReturn(rows(checkpoints));
        }
    }
}
