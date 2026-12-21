package com.kitehybrid.platform.operator.infrastructure;

import com.kitehybrid.platform.broker.domain.read.TradingReadTypes.Product;
import com.kitehybrid.platform.broker.domain.read.TradingReadTypes.Side;
import com.kitehybrid.platform.historical.domain.TradingCalendar;
import com.kitehybrid.platform.operator.application.CandidateOrderLifecycle.Candidate;
import com.kitehybrid.platform.operator.application.GuardedAccountEodReadiness.CloseScope;
import com.kitehybrid.platform.operator.application.ReconciledEodInventory;
import com.kitehybrid.platform.operator.infrastructure.PostgresEodOwnershipGrantProvisioner.Scope;
import com.kitehybrid.platform.operator.infrastructure.PostgresFrozenEodInventorySource.OwnedEntry;
import com.kitehybrid.platform.operator.infrastructure.PostgresFrozenEodInventorySource.OwnershipReader;
import com.kitehybrid.platform.operator.infrastructure.PostgresFrozenEodInventorySource.OwnershipSnapshot;
import com.kitehybrid.platform.order.domain.OrderState;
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
import java.sql.Timestamp;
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
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.mockito.Answers;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.SQLStateSQLExceptionTranslator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class PostgresFrozenEodInventorySourceTest {
    private static final UUID ACCOUNT = id(1);
    private static final UUID SESSION = id(2);
    private static final UUID ORDER = id(3);
    private static final UUID INSTRUMENT = id(4);
    private static final UUID RECONCILIATION = id(5);
    private static final UUID FOREIGN = id(6);
    private static final LocalDate DATE = LocalDate.of(2027, 1, 20);
    private static final CloseScope SCOPE = new CloseScope(ACCOUNT, SESSION, DATE);
    private static final String FINGERPRINT = "a".repeat(64);
    private static final String BROKER_ORDER = "broker-buy";
    private static final long SETTLED_VERSION = 7L;
    private static final OffsetDateTime CREATED = OffsetDateTime.parse("2027-01-20T04:00:01Z");
    private static final OffsetDateTime SETTLED = OffsetDateTime.parse("2027-01-20T09:50:00Z");
    private static final OffsetDateTime FROZEN = OffsetDateTime.parse("2027-01-20T10:00:01Z");
    private static final Candidate BUY = new Candidate(ACCOUNT, SESSION, new OrderId(ORDER),
            new PlaceOrder("entry", new InstrumentId(INSTRUMENT), OrderSide.BUY, 4, OrderType.LIMIT,
                    OrderProduct.INTRADAY, OrderValidity.DAY, Optional.of(new BigDecimal("101.25")),
                    Optional.empty(), 1, OrderVariety.REGULAR));
    private static final OwnedEntry OWNED = new OwnedEntry(BUY, SETTLED_VERSION, RECONCILIATION, 6);
    private static final Map<String, Object> CHECKPOINT = checkpoint();
    private static final Map<String, Object> EARLIER = fill("trade-1", 2, CREATED.plusSeconds(3),
            CREATED.plusSeconds(4), 4L, "PARTIALLY_FILLED");
    private static final Map<String, Object> FINAL = fill("trade-2", 4, SETTLED.minusSeconds(1),
            SETTLED, SETTLED_VERSION - 1, "FILLED");
    private static final List<Map<String, Object>> TRADES = List.of(EARLIER, FINAL);
    private static final Scope GRANTS = new Scope("ownership_runtime_fixture", 55486,
            "ownership_owner_fixture", "ownership_producer_fixture", "ownership_reader_fixture");

    @Test
    void readsOwnershipAndEarlierCommittedFillsInOneEnforcedReadOnlySnapshot() throws SQLException {
        var db = new Fixture(Optional.of(ownership(SCOPE, 1, List.of(OWNED))), List.of(CHECKPOINT), TRADES);

        var frozen = db.source.readApproved(SCOPE).orElseThrow();

        assertEquals(SCOPE, frozen.scope());
        assertEquals(FINGERPRINT, frozen.calendarFingerprint());
        assertEquals(FROZEN.toInstant(), frozen.capturedAt());
        assertEquals(1, frozen.ownedEntryCount());
        assertEquals(List.of(BUY), frozen.ownedEntries());
        var reconciled = frozen.reconciledEntries().getFirst();
        assertEquals(SCOPE, reconciled.scope());
        assertEquals(new OrderId(ORDER), reconciled.order().id());
        assertEquals(SETTLED_VERSION, reconciled.order().version());
        assertEquals(OrderState.FILLED, reconciled.order().state());
        assertEquals(SETTLED.toInstant(), reconciled.reconciledAt());
        assertEquals(6, reconciled.filledUnits());
        assertEquals(List.of("trade-1", "trade-2"), reconciled.fills().stream().map(fill -> fill.brokerTradeId()).toList());
        assertEquals(List.of(2L, 4L), reconciled.fills().stream().map(fill -> fill.quantity()).toList());
        assertTrue(reconciled.fills().stream().allMatch(fill -> fill.instrumentId().equals(BUY.initialTerms().instrumentId())
                && fill.side() == Side.BUY && fill.product() == Product.INTRADAY
                && fill.brokerOrderId().equals(BROKER_ORDER)));

        verify(db.dataSource).getConnection();
        verify(db.connection).setReadOnly(true);
        verify(db.connection).setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
        verify(db.connection).setAutoCommit(false);
        var sequence = inOrder(db.control, db.owned, db.settled, db.fills, db.connection);
        sequence.verify(db.control).executeUpdate("SET TRANSACTION READ ONLY");
        sequence.verify(db.owned).executeQuery();
        sequence.verify(db.settled).executeQuery();
        sequence.verify(db.fills).executeQuery();
        sequence.verify(db.connection).commit();
        sequence.verify(db.connection).close();
        verify(db.connection).setReadOnly(false);
        verify(db.connection).setTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED);
        verify(db.connection).setAutoCommit(true);
        verify(db.connection, never()).rollback();
        verify(db.control).close();
        verifyNoMoreInteractions(db.control);

        verify(db.owned).setObject(1, ACCOUNT);
        verify(db.owned).setObject(2, SESSION);
        verify(db.owned).setObject(3, DATE);
        verify(db.settled).setObject(1, ORDER);
        verify(db.settled).setObject(2, RECONCILIATION);
        verify(db.settled).setObject(3, SETTLED_VERSION);
        verify(db.fills).setObject(1, ORDER);
        for (var statement : List.of(db.owned, db.settled, db.fills)) {
            verify(statement, never()).executeUpdate();
            verify(statement).close();
        }
    }

    @Test
    void verifiesTheReaderInsideItsReadOnlySnapshotAndRechecksOnNextUse() throws SQLException {
        var db = new Fixture(Optional.of(ownership(SCOPE, 1, List.of(OWNED))), List.of(CHECKPOINT), TRADES, GRANTS);

        var frozen = db.source.readApproved(SCOPE).orElseThrow();

        assertEquals(List.of(BUY), frozen.ownedEntries());
        assertEquals(6, frozen.reconciledEntries().getFirst().filledUnits());
        var sequence = inOrder(db.control, db.target, db.schema, db.privileges, db.owned, db.settled, db.fills, db.connection);
        sequence.verify(db.control).executeUpdate("SET TRANSACTION READ ONLY");
        sequence.verify(db.target).executeQuery();
        sequence.verify(db.schema).executeQuery();
        sequence.verify(db.privileges).executeQuery();
        sequence.verify(db.owned).executeQuery();
        sequence.verify(db.settled).executeQuery();
        sequence.verify(db.fills).executeQuery();
        sequence.verify(db.connection).commit();
        verify(db.dataSource).getConnection();
        for (var statement : List.of(db.target, db.schema, db.privileges, db.owned, db.settled, db.fills)) {
            verify(statement, never()).executeUpdate();
        }
        verify(db.target).setObject(1, GRANTS.database());
        verify(db.target).setObject(2, GRANTS.port());
        verify(db.target).setObject(3, GRANTS.reader());
        verify(db.target).setObject(4, true);
        for (var statement : List.of(db.schema, db.privileges)) {
            verify(statement).setObject(1, GRANTS.owner());
            verify(statement).setObject(2, GRANTS.producer());
            verify(statement).setObject(3, GRANTS.reader());
        }

        doReturn(catalogRows(false, true, false)).when(db.privileges).executeQuery();
        assertTrue(db.source.readApproved(SCOPE).isEmpty());
        verify(db.dataSource, times(2)).getConnection();
        for (var statement : List.of(db.target, db.schema, db.privileges)) verify(statement, times(2)).executeQuery();
        for (var statement : List.of(db.owned, db.settled, db.fills)) verify(statement).executeQuery();
        verify(db.connection).rollback();
        verify(db.connection).commit();
    }

    @Test
    void rejectsWrongReaderTargetOrSchemaAndInvalidPrivilegesBeforeAnyDomainRead() throws SQLException {
        for (int index = 0; index < 3; index++) {
            var db = new Fixture(Optional.of(ownership(SCOPE, 1, List.of(OWNED))), List.of(CHECKPOINT), TRADES, GRANTS);
            var checks = List.of(db.target, db.schema, db.privileges);
            doReturn(catalogRows(false, true, false)).when(checks.get(index)).executeQuery();

            assertTrue(db.source.readApproved(SCOPE).isEmpty());

            for (var attempted : checks.subList(0, index + 1)) verify(attempted).executeQuery();
            for (var skipped : checks.subList(index + 1, checks.size())) verifyNoInteractions(skipped);
            verifyNoInteractions(db.ownership, db.owned, db.settled, db.fills);
            db.verifyRollback();
        }
    }

    @Test
    void rejectsIncompleteOrUnavailableReaderPrivilegeEvidence() throws SQLException {
        var malformedRows = List.of(catalogRows(true, false, false), catalogRows(null, true, false),
                catalogRows(true, true, true));
        for (var rows : malformedRows) {
            var db = new Fixture(Optional.of(ownership(SCOPE, 1, List.of(OWNED))), List.of(CHECKPOINT), TRADES, GRANTS);
            doReturn(rows).when(db.privileges).executeQuery();
            assertTrue(db.source.readApproved(SCOPE).isEmpty());
            verifyNoInteractions(db.ownership, db.owned, db.settled, db.fills);
            db.verifyRollback();
        }

        var db = new Fixture(Optional.of(ownership(SCOPE, 1, List.of(OWNED))), List.of(CHECKPOINT), TRADES, GRANTS);
        doThrow(new SQLException("mocked catalog query failure", "42501")).when(db.schema).executeQuery();
        assertTrue(db.source.readApproved(SCOPE).isEmpty());
        verifyNoInteractions(db.privileges, db.ownership, db.owned, db.settled, db.fills);
        db.verifyRollback();
    }

    @Test
    void projectsCommittedFillsIntoAnApprovedInventoryWithTheOriginalBuyTerms() throws SQLException {
        var calendar = new TradingCalendar("snapshot-fixture", "mock exchange calendar",
                Map.of(DATE, new TradingCalendar.Day(TradingCalendar.Status.EXPECTED_SESSION,
                        List.of(new TradingCalendar.Session(LocalTime.of(9, 15), LocalTime.of(15, 30))))));
        var header = new OwnershipSnapshot(SCOPE, calendar.fingerprint(), FROZEN.toInstant(), 1, List.of(OWNED));
        var db = new Fixture(Optional.of(header), List.of(CHECKPOINT), TRADES);
        var source = new ReconciledEodInventory(db.source, calendar, Clock.fixed(FROZEN.plusSeconds(1).toInstant(),
                ZoneOffset.UTC));

        var approved = source.readApproved(SCOPE).orElseThrow();
        assertEquals(1, approved.ownedEntryCount());
        var position = approved.evidence().positions().getFirst();
        assertEquals(BUY, position.entry());
        assertEquals(SETTLED_VERSION, position.basis().entryVersion());
        assertEquals(6, position.basis().openedUnits());
        verify(db.connection).commit();
    }
    @Test
    void acceptsAPartiallyFilledCancellationAtAnExactInSyncVersion() throws SQLException {
        var pin = new OwnedEntry(BUY, SETTLED_VERSION, RECONCILIATION, 2);
        var confirmed = changed(CHECKPOINT, "state", "CANCELLED", "state_before", "CANCELLED",
                "state_after", "CANCELLED", "outcome", "IN_SYNC", "local_version", SETTLED_VERSION,
                "observed_at", SETTLED.plusSeconds(1));
        var db = new Fixture(Optional.of(ownership(SCOPE, 1, List.of(pin))), List.of(confirmed), List.of(EARLIER));

        var reconciled = db.source.readApproved(SCOPE).orElseThrow().reconciledEntries().getFirst();
        assertEquals(OrderState.CANCELLED, reconciled.order().state());
        assertEquals(SETTLED_VERSION, reconciled.order().version());
        assertEquals(SETTLED.plusSeconds(1).toInstant(), reconciled.reconciledAt());
        assertEquals(2, reconciled.filledUnits());
        verify(db.connection).commit();
    }

    @Test
    void absentForeignOrTruncatedOwnershipCannotStartOrderOrFillReads() throws SQLException {
        var wrongOwner = new Candidate(FOREIGN, SESSION, BUY.orderId(), BUY.initialTerms());
        var wrongSession = new Candidate(ACCOUNT, FOREIGN, BUY.orderId(), BUY.initialTerms());
        for (var invalid : List.of(Optional.<OwnershipSnapshot>empty(),
                Optional.of(ownership(new CloseScope(FOREIGN, SESSION, DATE), 1, List.of(OWNED))),
                Optional.of(ownership(new CloseScope(ACCOUNT, FOREIGN, DATE), 1, List.of(OWNED))),
                Optional.of(ownership(new CloseScope(ACCOUNT, SESSION, DATE.plusDays(1)), 1, List.of(OWNED))),
                Optional.of(ownership(SCOPE, 2, List.of(OWNED))),
                Optional.of(ownership(SCOPE, 2, List.of(OWNED, OWNED))),
                Optional.of(ownership(SCOPE, 1, List.of(new OwnedEntry(wrongOwner, SETTLED_VERSION, RECONCILIATION, 6)))),
                Optional.of(ownership(SCOPE, 1, List.of(new OwnedEntry(wrongSession, SETTLED_VERSION, RECONCILIATION, 6)))))) {
            var db = new Fixture(invalid, List.of(CHECKPOINT), TRADES);
            assertTrue(db.source.readApproved(SCOPE).isEmpty());
            verifyNoInteractions(db.settled, db.fills);
            db.verifyRollback();
        }
    }

    @Test
    void absentDuplicateOrWrongSettlementCannotReadFills() throws SQLException {
        for (var checkpoints : List.of(List.<Map<String, Object>>of(), List.of(CHECKPOINT, CHECKPOINT),
                List.of(changed(CHECKPOINT, "order_id", FOREIGN)),
                List.of(changed(CHECKPOINT, "settled_order_id", FOREIGN)),
                List.of(changed(CHECKPOINT, "settled_reconciliation_id", FOREIGN)),
                List.of(changed(CHECKPOINT, "version", SETTLED_VERSION + 1)),
                List.of(changed(CHECKPOINT, "local_version", SETTLED_VERSION)),
                List.of(changed(CHECKPOINT, "state_after", "CANCELLED")),
                List.of(changed(CHECKPOINT, "outcome", "CONFLICT")),
                List.of(changed(CHECKPOINT, "observed_at", FROZEN.plusSeconds(1))))) {
            var db = ready(checkpoints, TRADES);
            assertTrue(db.source.readApproved(SCOPE).isEmpty());
            verifyNoInteractions(db.fills);
            db.verifyRollback();
        }
    }

    @Test
    void missingOverfilledOrDuplicateRowsCannotSatisfyTheIndependentQuantity() throws SQLException {
        for (var trades : List.of(List.<Map<String, Object>>of(), List.of(FINAL),
                List.of(EARLIER, changed(FINAL, "quantity", 5L)),
                List.of(EARLIER, changed(FINAL, "broker_trade_id", "trade-1")),
                List.of(EARLIER, changed(FINAL, "quantity", Long.MAX_VALUE)))) {
            var db = ready(List.of(CHECKPOINT), trades);
            assertTrue(db.source.readApproved(SCOPE).isEmpty());
            db.verifyRollback();
        }
    }

    @Test
    void foreignAdverseOrLateFillEvidenceIsRejectedEvenWithTheRightQuantity() throws SQLException {
        for (var invalid : List.of(changed(FINAL, "order_id", FOREIGN),
                changed(FINAL, "broker_order_id", "other-broker-order"),
                changed(FINAL, "outcome", "AMBIGUOUS"),
                changed(FINAL, "local_version", SETTLED_VERSION + 1),
                changed(FINAL, "observed_at", SETTLED.plusNanos(1000)),
                changed(FINAL, "filled_at", SETTLED.plusNanos(1000)))) {
            var db = ready(List.of(CHECKPOINT), List.of(EARLIER, invalid));
            assertTrue(db.source.readApproved(SCOPE).isEmpty());
            db.verifyRollback();
        }
    }

    @Test
    void jdbcExceptionsRollBackAndCloseWithoutCommitting() throws SQLException {
        var db = ready(List.of(CHECKPOINT), TRADES);
        when(db.fills.executeQuery()).thenThrow(new SQLException("mocked read failure", "08006"));

        assertTrue(db.source.readApproved(SCOPE).isEmpty());
        db.verifyRollback();
    }

    @Test
    void inabilityToEnforceReadOnlyStopsBeforeReadingOwnership() throws SQLException {
        var db = ready(List.of(CHECKPOINT), TRADES);
        when(db.control.executeUpdate("SET TRANSACTION READ ONLY")).thenThrow(new SQLException("read-only unavailable"));

        assertTrue(db.source.readApproved(SCOPE).isEmpty());
        verifyNoInteractions(db.ownership, db.owned, db.settled, db.fills);
        verify(db.connection, never()).commit();
        verify(db.connection).close();
    }

    private static Fixture ready(List<Map<String, Object>> checkpoints, List<Map<String, Object>> trades) throws SQLException {
        return new Fixture(Optional.of(ownership(SCOPE, 1, List.of(OWNED))), checkpoints, trades);
    }

    private static OwnershipSnapshot ownership(CloseScope scope, int count, List<OwnedEntry> entries) {
        return new OwnershipSnapshot(scope, FINGERPRINT, FROZEN.toInstant(), count, entries);
    }

    private static Map<String, Object> checkpoint() {
        return Map.ofEntries(Map.entry("order_id", ORDER), Map.entry("idempotency_key", "entry"),
                Map.entry("instrument_id", INSTRUMENT), Map.entry("side", "BUY"), Map.entry("quantity", 6L),
                Map.entry("order_type", "LIMIT"), Map.entry("product", "INTRADAY"), Map.entry("validity", "DAY"),
                Map.entry("limit_price", new BigDecimal("102.25")), Map.entry("disclosed_quantity", 1L),
                Map.entry("variety", "REGULAR"), Map.entry("state", "FILLED"), Map.entry("broker_order_id", BROKER_ORDER),
                Map.entry("broker_correlation_id", "00000000000000000007"),
                Map.entry("created_at", Timestamp.from(CREATED.toInstant())),
                Map.entry("updated_at", Timestamp.from(SETTLED.toInstant())), Map.entry("version", SETTLED_VERSION),
                Map.entry("settled_reconciliation_id", RECONCILIATION), Map.entry("settled_order_id", ORDER),
                Map.entry("state_before", "PARTIALLY_FILLED"), Map.entry("state_after", "FILLED"),
                Map.entry("outcome", "FILLED"), Map.entry("local_version", SETTLED_VERSION - 1),
                Map.entry("observed_at", SETTLED));
    }

    private static Map<String, Object> fill(String id, long units, OffsetDateTime filled, OffsetDateTime observed,
                                             long version, String outcome) {
        return Map.of("order_id", ORDER, "broker_order_id", BROKER_ORDER, "broker_trade_id", id, "quantity", units,
                "price", new BigDecimal("101.00"), "filled_at", filled, "local_version", version,
                "observed_at", observed, "outcome", outcome);
    }

    private static Map<String, Object> changed(Map<String, Object> original, Object... changes) {
        var result = new HashMap<>(original);
        for (int index = 0; index < changes.length; index += 2) result.put((String) changes[index], changes[index + 1]);
        return result;
    }

    private static ResultSet rows(List<Map<String, Object>> data) {
        var index = new AtomicInteger(-1);
        return mock(ResultSet.class, call -> switch (call.getMethod().getName()) {
            case "next" -> index.incrementAndGet() < data.size();
            case "getObject" -> call.getArgument(1, Class.class).cast(data.get(index.get()).get(call.getArgument(0, String.class)));
            case "getString", "getBigDecimal", "getTimestamp" -> data.get(index.get()).get(call.getArgument(0, String.class));
            case "getLong" -> ((Number) data.get(index.get()).get(call.getArgument(0, String.class))).longValue();
            default -> Answers.RETURNS_DEFAULTS.answer(call);
        });
    }

    private static ResultSet catalogRows(Boolean value, boolean first, boolean duplicate) throws SQLException {
        var rows = mock(ResultSet.class);
        when(rows.next()).thenReturn(first, duplicate, false);
        when(rows.getObject(1, Boolean.class)).thenReturn(value);
        return rows;
    }

    private static UUID id(long value) {
        return new UUID(0, value);
    }

    private static final class Fixture {
        private static final String OWNERSHIP_SQL = "SELECT * FROM mock_approved_ownership WHERE account_id=? AND session_id=? AND trading_date=?";
        private final DataSource dataSource = mock(DataSource.class);
        private final Connection connection = mock(Connection.class);
        private final Statement control = mock(Statement.class);
        private final PreparedStatement target = mock(PreparedStatement.class);
        private final PreparedStatement schema = mock(PreparedStatement.class);
        private final PreparedStatement privileges = mock(PreparedStatement.class);
        private final PreparedStatement owned = mock(PreparedStatement.class);
        private final PreparedStatement settled = mock(PreparedStatement.class);
        private final PreparedStatement fills = mock(PreparedStatement.class);
        private final OwnershipReader ownership = mock(OwnershipReader.class);
        private final PostgresFrozenEodInventorySource source;

        private Fixture(Optional<OwnershipSnapshot> snapshot, List<Map<String, Object>> checkpoints,
                        List<Map<String, Object>> trades) throws SQLException {
            this(snapshot, checkpoints, trades, null);
        }

        private Fixture(Optional<OwnershipSnapshot> snapshot, List<Map<String, Object>> checkpoints,
                        List<Map<String, Object>> trades, Scope grantScope) throws SQLException {
            when(dataSource.getConnection()).thenReturn(connection);
            when(connection.getAutoCommit()).thenReturn(true);
            when(connection.getTransactionIsolation()).thenReturn(Connection.TRANSACTION_READ_COMMITTED);
            when(connection.createStatement()).thenReturn(control);
            when(connection.prepareStatement(anyString())).thenAnswer(call -> {
                var sql = call.getArgument(0, String.class);
                var compact = sql.replaceAll("\\s+", "").toLowerCase(Locale.ROOT);
                if (sql.contains("/* EOD_OWNERSHIP_RUNTIME_TARGET */")) {
                    assertTrue(compact.contains("current_database()=?") && compact.contains("inet_server_port()=?")
                            && compact.contains("current_user=?") && compact.contains("session_user=current_user")
                            && compact.contains("inet_server_addr()") && compact.contains("'transaction_read_only'"));
                    return target;
                }
                if (sql.contains("/* EOD_OWNERSHIP_RUNTIME_SCHEMA */")) {
                    assertTrue(compact.contains("rolcanlogin") && !compact.contains("flyway_schema_history"));
                    return schema;
                }
                if (sql.contains("/* EOD_OWNERSHIP_PRIVILEGES */")) return privileges;
                if (sql.equals(OWNERSHIP_SQL)) return owned;
                if (sql.contains("/* EOD_INVENTORY_SETTLED_ENTRY */")) {
                    assertTrue(compact.contains("select") && compact.contains("trading.orders")
                            && compact.contains("trading.reconciliation_decisions"));
                    return settled;
                }
                if (sql.contains("/* EOD_INVENTORY_COMMITTED_FILLS */")) {
                    assertTrue(compact.contains("select") && compact.contains("trading.reconciliation_trades")
                            && compact.contains("trading.reconciliation_decisions"));
                    return fills;
                }
                throw new AssertionError("Unexpected snapshot query");
            });
            for (var statement : List.of(target, schema, privileges)) {
                when(statement.executeQuery()).thenAnswer(call -> catalogRows(true, true, false));
            }
            when(ownership.readApproved(any(Connection.class), eq(SCOPE))).thenAnswer(call -> {
                try (var statement = call.getArgument(0, Connection.class).prepareStatement(OWNERSHIP_SQL)) {
                    var scope = call.getArgument(1, CloseScope.class);
                    statement.setObject(1, scope.accountId());
                    statement.setObject(2, scope.sessionId());
                    statement.setObject(3, scope.tradingDate());
                    try (var ignored = statement.executeQuery()) {
                        return snapshot;
                    }
                }
            });
            when(owned.executeQuery()).thenReturn(rows(List.of()));
            when(settled.executeQuery()).thenReturn(rows(checkpoints));
            when(fills.executeQuery()).thenReturn(rows(trades));
            var jdbc = new JdbcTemplate(dataSource);
            jdbc.setExceptionTranslator(new SQLStateSQLExceptionTranslator());
            source = grantScope == null ? new PostgresFrozenEodInventorySource(jdbc, ownership)
                    : new PostgresFrozenEodInventorySource(jdbc, ownership, grantScope);
        }

        private void verifyRollback() throws SQLException {
            verify(connection).rollback();
            verify(connection, never()).commit();
            verify(connection).close();
        }
    }
}
