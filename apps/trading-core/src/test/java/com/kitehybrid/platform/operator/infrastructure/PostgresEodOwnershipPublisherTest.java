package com.kitehybrid.platform.operator.infrastructure;

import com.kitehybrid.platform.operator.application.CandidateOrderLifecycle.Candidate;
import com.kitehybrid.platform.operator.application.GuardedAccountEodReadiness.CloseScope;
import com.kitehybrid.platform.operator.infrastructure.PostgresEodOwnershipGrantProvisioner.Scope;
import com.kitehybrid.platform.operator.infrastructure.PostgresEodOwnershipReader.Approval;
import com.kitehybrid.platform.operator.infrastructure.PostgresFrozenEodInventorySource.OwnedEntry;
import com.kitehybrid.platform.operator.infrastructure.PostgresFrozenEodInventorySource.OwnershipSnapshot;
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
import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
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

import static com.kitehybrid.platform.operator.infrastructure.PostgresEodOwnershipPublisher.PublishResult.PUBLISHED;
import static com.kitehybrid.platform.operator.infrastructure.PostgresEodOwnershipPublisher.PublishResult.REJECTED;
import static com.kitehybrid.platform.operator.infrastructure.PostgresEodOwnershipPublisher.PublishResult.REPLAYED;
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

class PostgresEodOwnershipPublisherTest {
    private static final UUID ACCOUNT = id(1);
    private static final UUID SESSION = id(2);
    private static final UUID FOREIGN = id(3);
    private static final UUID SNAPSHOT = id(4);
    private static final LocalDate DATE = LocalDate.of(2027, 1, 15);
    private static final CloseScope SCOPE = new CloseScope(ACCOUNT, SESSION, DATE);
    private static final OffsetDateTime CAPTURED_AT = OffsetDateTime.parse("2027-01-15T10:00:01.123456Z");
    private static final OffsetDateTime APPROVED_AT = CAPTURED_AT.plusSeconds(2);
    private static final Clock CLOCK = Clock.fixed(APPROVED_AT.plusSeconds(10).toInstant(), ZoneOffset.UTC);
    private static final String FINGERPRINT = "a".repeat(64);
    private static final OrderId FIRST = new OrderId(id(5));
    private static final OrderId SECOND = new OrderId(id(6));
    private static final InstrumentId INFY = new InstrumentId(id(7));
    private static final InstrumentId TCS = new InstrumentId(id(8));
    private static final UUID FIRST_DECISION = id(9);
    private static final UUID SECOND_DECISION = id(10);
    private static final OwnedEntry FIRST_PIN = pin(SCOPE, FIRST, INFY, OrderSide.BUY, 1, 4, FIRST_DECISION, 5);
    private static final OwnedEntry SECOND_PIN = pin(SCOPE, SECOND, TCS, OrderSide.BUY, 1, 7, SECOND_DECISION, 2);
    private static final Approval APPROVAL = approval(SCOPE, 2, List.of(FIRST_PIN, SECOND_PIN));

    private static final String INSERT_HEADER = "eod_approved_ownership_insert_header";
    private static final String INSERT_ENTRY = "eod_approved_ownership_insert_entry";
    private static final String INSERT_PIN = "eod_approved_ownership_insert_pin";
    private static final String READ_HEADER = "eod_approved_ownership_header";
    private static final String READ_ENTRIES = "eod_approved_ownership_entries";
    private static final String READ_PINS = "eod_approved_settlement_pins";
    private static final String TARGET = "eod_ownership_runtime_target";
    private static final String SCHEMA = "eod_ownership_runtime_schema";
    private static final String PRIVILEGES = "eod_ownership_privileges";
    private static final List<String> ROLE_CHECKS = List.of(TARGET, SCHEMA, PRIVILEGES);
    private static final Scope GRANTS = new Scope("ownership_runtime_fixture", 55486,
            "ownership_owner_fixture", "ownership_producer_fixture", "ownership_reader_fixture");

    @Test
    void publishesExactApprovalInventoryAndPinsInOneTransaction() throws SQLException {
        var fixture = new Fixture();

        assertEquals(PUBLISHED, fixture.publisher.publish(SCOPE, APPROVAL));

        assertEquals(List.of(INSERT_HEADER, INSERT_ENTRY, INSERT_ENTRY, INSERT_PIN, INSERT_PIN), fixture.markers());
        assertEquals(List.of(SNAPSHOT, ACCOUNT, SESSION, DATE, FINGERPRINT, CAPTURED_AT, APPROVED_AT, 2),
                fixture.parameters(INSERT_HEADER).getFirst());
        assertEquals(Set.of(List.of(SNAPSHOT, FIRST.value(), INFY.value(), "buy-5", 3L, new BigDecimal("101.25"), 1L),
                List.of(SNAPSHOT, SECOND.value(), TCS.value(), "buy-6", 3L, new BigDecimal("101.25"), 1L)),
                Set.copyOf(fixture.parameters(INSERT_ENTRY)));
        assertEquals(Set.of(List.of(SNAPSHOT, 5L, FIRST.value(), 4L, FIRST_DECISION, CAPTURED_AT, INFY.value(), "buy-5", DATE),
                List.of(SNAPSHOT, 2L, SECOND.value(), 7L, SECOND_DECISION, CAPTURED_AT, TCS.value(), "buy-6", DATE)),
                Set.copyOf(fixture.parameters(INSERT_PIN)));
        verify(fixture.dataSource).getConnection();
        var order = inOrder(fixture.connection);
        order.verify(fixture.connection).setTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED);
        order.verify(fixture.connection).setAutoCommit(false);
        order.verify(fixture.connection, times(5)).prepareStatement(anyString());
        order.verify(fixture.connection).commit();
        order.verify(fixture.connection).close();
        verify(fixture.connection).setTransactionIsolation(Connection.TRANSACTION_SERIALIZABLE);
        verify(fixture.connection).setAutoCommit(true);
        verify(fixture.connection, never()).rollback();
    }

    @Test
    void verifiesTheProducerConnectionBeforeEveryPublicationAndReplay() throws SQLException {
        var fixture = new Fixture(GRANTS);

        assertEquals(PUBLISHED, fixture.publisher.publish(SCOPE, APPROVAL));

        assertEquals(List.of(TARGET, SCHEMA, PRIVILEGES, INSERT_HEADER, INSERT_ENTRY, INSERT_ENTRY,
                INSERT_PIN, INSERT_PIN), fixture.markers());
        assertEquals(List.of(GRANTS.database(), GRANTS.port(), GRANTS.producer(), false),
                fixture.parameters(TARGET).getFirst());
        for (var check : List.of(SCHEMA, PRIVILEGES)) {
            assertEquals(List.of(GRANTS.owner(), GRANTS.producer(), GRANTS.reader()), fixture.parameters(check).getFirst());
        }
        var order = inOrder(fixture.connection);
        order.verify(fixture.connection).setAutoCommit(false);
        order.verify(fixture.connection, times(8)).prepareStatement(anyString());
        order.verify(fixture.connection).commit();
        verify(fixture.dataSource).getConnection();

        fixture.calls.clear();
        fixture.headerCount = 0;
        assertEquals(REPLAYED, fixture.publisher.publish(SCOPE, APPROVAL));
        assertEquals(List.of(TARGET, SCHEMA, PRIVILEGES, INSERT_HEADER, READ_HEADER, READ_ENTRIES, READ_PINS),
                fixture.markers());

        fixture.calls.clear();
        fixture.catalog.put(PRIVILEGES, CatalogResult.FALSE);
        assertEquals(REJECTED, fixture.publisher.publish(SCOPE, APPROVAL));
        assertEquals(ROLE_CHECKS, fixture.markers());
        verify(fixture.dataSource, times(3)).getConnection();
        verify(fixture.connection, times(2)).commit();
        verify(fixture.connection).rollback();
    }

    @Test
    void rejectsWrongProducerTargetSchemaOrUnverifiedPrivilegesBeforeOwnershipSql() throws SQLException {
        for (var check : ROLE_CHECKS) {
            var fixture = new Fixture(GRANTS);
            fixture.catalog.put(check, CatalogResult.FALSE);

            assertEquals(REJECTED, fixture.publisher.publish(SCOPE, APPROVAL));

            assertEquals(ROLE_CHECKS.subList(0, ROLE_CHECKS.indexOf(check) + 1), fixture.markers());
            verify(fixture.connection).rollback();
            verify(fixture.connection, never()).commit();
            verify(fixture.connection).close();
        }
    }

    @Test
    void rejectsMissingNullDuplicateOrFailedPrivilegeReadbackBeforeOwnershipSql() throws SQLException {
        for (var result : List.of(CatalogResult.MISSING, CatalogResult.NULL, CatalogResult.DUPLICATE, CatalogResult.ERROR)) {
            var fixture = new Fixture(GRANTS);
            fixture.catalog.put(PRIVILEGES, result);

            assertEquals(REJECTED, fixture.publisher.publish(SCOPE, APPROVAL));

            assertEquals(ROLE_CHECKS, fixture.markers());
            verify(fixture.connection).rollback();
            verify(fixture.connection, never()).commit();
            verify(fixture.connection).close();
        }
    }

    @Test
    void rejectsForeignRequestedAndCandidateScopesWithoutOpeningJdbc() throws SQLException {
        var fixture = new Fixture();
        var scopes = List.of(new CloseScope(FOREIGN, SESSION, DATE), new CloseScope(ACCOUNT, FOREIGN, DATE),
                new CloseScope(ACCOUNT, SESSION, DATE.plusDays(1)));
        for (var foreign : scopes) {
            assertEquals(REJECTED, fixture.publisher.publish(SCOPE, approval(foreign, 2, List.of(FIRST_PIN, SECOND_PIN))));
            assertEquals(REJECTED, fixture.publisher.publish(foreign, APPROVAL));
        }
        for (var foreign : scopes.subList(0, 2)) {
            var wrongCandidate = pin(foreign, FIRST, INFY, OrderSide.BUY, 1, 4, FIRST_DECISION, 5);
            assertEquals(REJECTED, fixture.publisher.publish(SCOPE, approval(SCOPE, 2, List.of(wrongCandidate, SECOND_PIN))));
        }
        verifyNoInteractions(fixture.dataSource);
    }

    @Test
    void malformedApprovalCountTermsAndPinsAreRejectedBeforeJdbc() throws SQLException {
        var fixture = new Fixture();
        for (var invalid : List.of(
                approval(SCOPE, 0, List.of()),
                approval(SCOPE, 2, List.of(FIRST_PIN)),
                approval(SCOPE, 2, List.of(FIRST_PIN, FIRST_PIN)),
                approval(SCOPE, 2, List.of(FIRST_PIN, pin(SCOPE, SECOND, INFY, OrderSide.BUY, 1, 7, SECOND_DECISION, 2))),
                approval(SCOPE, 2, List.of(FIRST_PIN, pin(SCOPE, SECOND, TCS, OrderSide.BUY, 1, 7, FIRST_DECISION, 2))),
                approval(SCOPE, 2, List.of(FIRST_PIN, pin(SCOPE, SECOND, TCS, OrderSide.SELL, 1, 7, SECOND_DECISION, 2))),
                approval(SCOPE, 2, List.of(FIRST_PIN, pin(SCOPE, SECOND, TCS, OrderSide.BUY, 4, 7, SECOND_DECISION, 2))),
                approval(SCOPE, 2, List.of(FIRST_PIN, pin(SCOPE, SECOND, TCS, OrderSide.BUY, 1, -1, SECOND_DECISION, 2))),
                approval(SCOPE, 2, List.of(FIRST_PIN, pin(SCOPE, SECOND, TCS, OrderSide.BUY, 1, 7, SECOND_DECISION, 0))),
                new Approval(SNAPSHOT, APPROVED_AT.toInstant(),
                        new OwnershipSnapshot(SCOPE, "bad-fingerprint", CAPTURED_AT.toInstant(), 2, List.of(FIRST_PIN, SECOND_PIN))),
                new Approval(SNAPSHOT, APPROVED_AT.toInstant(),
                        new OwnershipSnapshot(SCOPE, FINGERPRINT, CAPTURED_AT.toInstant().plusNanos(1), 2,
                                List.of(FIRST_PIN, SECOND_PIN))),
                new Approval(SNAPSHOT, APPROVED_AT.toInstant().plusNanos(1), APPROVAL.ownership()),
                new Approval(SNAPSHOT, CAPTURED_AT.minusSeconds(1).toInstant(), APPROVAL.ownership()),
                new Approval(SNAPSHOT, CLOCK.instant().plusSeconds(1), APPROVAL.ownership()))) {
            assertEquals(REJECTED, fixture.publisher.publish(SCOPE, invalid));
        }
        verifyNoInteractions(fixture.dataSource);
    }

    @Test
    void zeroGuardedPinRollsBackEarlierWrites() throws SQLException {
        var fixture = new Fixture();
        fixture.zeroPin = SECOND.value();

        assertEquals(REJECTED, fixture.publisher.publish(SCOPE, APPROVAL));

        assertEquals(List.of(INSERT_HEADER, INSERT_ENTRY, INSERT_ENTRY, INSERT_PIN, INSERT_PIN), fixture.markers());
        var order = inOrder(fixture.connection);
        order.verify(fixture.connection, times(5)).prepareStatement(anyString());
        order.verify(fixture.connection).rollback();
        order.verify(fixture.connection).close();
        verify(fixture.connection, never()).commit();
    }

    @Test
    void unexpectedHeaderCountDoesNotWriteInventoryOrPins() throws SQLException {
        var fixture = new Fixture();
        fixture.headerCount = 2;

        assertEquals(REJECTED, fixture.publisher.publish(SCOPE, APPROVAL));

        assertEquals(List.of(INSERT_HEADER), fixture.markers());
        verify(fixture.connection).rollback();
        verify(fixture.connection, never()).commit();
    }

    @Test
    void exceptionAfterFirstInventoryWriteRollsBackAndDoesNotWritePins() throws SQLException {
        var fixture = new Fixture();
        fixture.badEntry = SECOND.value();

        assertEquals(REJECTED, fixture.publisher.publish(SCOPE, APPROVAL));

        assertEquals(List.of(INSERT_HEADER, INSERT_ENTRY, INSERT_ENTRY), fixture.markers());
        verify(fixture.connection).rollback();
        verify(fixture.connection, never()).commit();
        verify(fixture.connection).close();
    }

    @Test
    void commitFailureNeverReportsPublished() throws SQLException {
        var fixture = new Fixture();
        doThrow(new SQLException("simulated commit failure", "08006")).when(fixture.connection).commit();

        assertEquals(REJECTED, fixture.publisher.publish(SCOPE, APPROVAL));

        assertEquals(List.of(INSERT_HEADER, INSERT_ENTRY, INSERT_ENTRY, INSERT_PIN, INSERT_PIN), fixture.markers());
        var order = inOrder(fixture.connection);
        order.verify(fixture.connection).commit();
        order.verify(fixture.connection).rollback();
        order.verify(fixture.connection).close();
    }

    @Test
    void exactReorderedReplayReadsExistingApprovalOnTheSameConnectionWithoutWritingChildren() throws SQLException {
        var fixture = new Fixture();
        assertEquals(PUBLISHED, fixture.publisher.publish(SCOPE, APPROVAL));
        fixture.headerCount = 0;
        fixture.calls.clear();

        var reordered = approval(SCOPE, 2, List.of(SECOND_PIN, FIRST_PIN));
        assertEquals(REPLAYED, fixture.publisher.publish(SCOPE, reordered));

        assertEquals(List.of(INSERT_HEADER, READ_HEADER, READ_ENTRIES, READ_PINS), fixture.markers());
        assertEquals(List.of(ACCOUNT, SESSION, DATE), fixture.parameters(READ_HEADER).getFirst());
        assertEquals(List.of(SNAPSHOT), fixture.parameters(READ_ENTRIES).getFirst());
        assertEquals(List.of(SNAPSHOT), fixture.parameters(READ_PINS).getFirst());
        verify(fixture.dataSource, times(2)).getConnection();
        verify(fixture.connection, times(2)).commit();
        verify(fixture.connection, never()).rollback();
    }

    @Test
    void conflictingOrPartialReplayCannotReplaceAnImmutableApproval() throws SQLException {
        var fixture = new Fixture();
        fixture.headerCount = 0;
        var updatedPin = new OwnedEntry(FIRST_PIN.candidate(), 9, FIRST_DECISION, 5);
        var updatedTerms = pin(SCOPE, FIRST, INFY, OrderSide.BUY, 2, 4, FIRST_DECISION, 5);
        for (var conflicting : List.of(
                new Approval(FOREIGN, APPROVED_AT.toInstant(), APPROVAL.ownership()),
                new Approval(SNAPSHOT, APPROVED_AT.plusSeconds(1).toInstant(), APPROVAL.ownership()),
                new Approval(SNAPSHOT, APPROVED_AT.toInstant(),
                        new OwnershipSnapshot(SCOPE, "b".repeat(64), CAPTURED_AT.toInstant(), 2, List.of(FIRST_PIN, SECOND_PIN))),
                new Approval(SNAPSHOT, APPROVED_AT.toInstant(),
                        new OwnershipSnapshot(SCOPE, FINGERPRINT, CAPTURED_AT.plusSeconds(1).toInstant(), 2,
                                List.of(FIRST_PIN, SECOND_PIN))),
                approval(SCOPE, 2, List.of(updatedPin, SECOND_PIN)),
                approval(SCOPE, 2, List.of(updatedTerms, SECOND_PIN)))) {
            fixture.calls.clear();
            assertEquals(REJECTED, fixture.publisher.publish(SCOPE, conflicting));
            assertTrue(fixture.parameters(INSERT_ENTRY).isEmpty());
            assertTrue(fixture.parameters(INSERT_PIN).isEmpty());
        }

        fixture.calls.clear();
        fixture.rows.put(READ_PINS, List.of(Fixture.pinRow(FIRST_PIN)));
        assertEquals(REJECTED, fixture.publisher.publish(SCOPE, APPROVAL));
        assertEquals(List.of(INSERT_HEADER, READ_HEADER, READ_ENTRIES, READ_PINS), fixture.markers());
        verify(fixture.connection, times(7)).rollback();
        verify(fixture.connection, never()).commit();
    }

    private static UUID id(long value) {
        return new UUID(0, value);
    }

    private static Approval approval(CloseScope scope, int count, List<OwnedEntry> entries) {
        return new Approval(SNAPSHOT, APPROVED_AT.toInstant(),
                new OwnershipSnapshot(scope, FINGERPRINT, CAPTURED_AT.toInstant(), count, entries));
    }

    private static OwnedEntry pin(CloseScope scope, OrderId order, InstrumentId instrument, OrderSide side, long disclosed,
                                  long version, UUID decision, long filledUnits) {
        var terms = new PlaceOrder("buy-" + order.value().getLeastSignificantBits(), instrument, side, 3L,
                OrderType.LIMIT, OrderProduct.INTRADAY, OrderValidity.DAY, Optional.of(new BigDecimal("101.2500")),
                Optional.empty(), disclosed, OrderVariety.REGULAR);
        return new OwnedEntry(new Candidate(scope.accountId(), scope.sessionId(), order, terms), version, decision, filledUnits);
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

    private record SqlCall(String marker, List<Object> parameters) {}

    private enum CatalogResult { TRUE, FALSE, MISSING, NULL, DUPLICATE, ERROR }

    private static final class Fixture {
        private final DataSource dataSource = mock(DataSource.class);
        private final Connection connection = mock(Connection.class);
        private final PostgresEodOwnershipPublisher publisher;
        private final List<SqlCall> calls = new ArrayList<>();
        private final Map<String, CatalogResult> catalog = new HashMap<>();
        private final Map<String, List<Map<String, Object>>> rows = new HashMap<>(Map.of(
                READ_HEADER, List.of(Map.of("snapshot_id", SNAPSHOT, "account_id", ACCOUNT, "session_id", SESSION,
                        "trading_date", DATE, "calendar_fingerprint", FINGERPRINT, "captured_at", CAPTURED_AT,
                        "approved_at", APPROVED_AT, "owned_entry_count", 2)),
                READ_ENTRIES, List.of(entryRow(FIRST_PIN), entryRow(SECOND_PIN)),
                READ_PINS, List.of(pinRow(FIRST_PIN), pinRow(SECOND_PIN))));
        private int headerCount = 1;
        private UUID zeroPin;
        private UUID badEntry;

        private Fixture() throws SQLException {
            this(null);
        }

        private Fixture(Scope grantScope) throws SQLException {
            when(dataSource.getConnection()).thenReturn(connection);
            when(connection.getAutoCommit()).thenReturn(true);
            when(connection.getTransactionIsolation()).thenReturn(Connection.TRANSACTION_SERIALIZABLE);
            when(connection.prepareStatement(anyString())).thenAnswer(call -> statement(call.getArgument(0, String.class)));
            var jdbc = new JdbcTemplate(dataSource);
            jdbc.setExceptionTranslator(new SQLStateSQLExceptionTranslator());
            publisher = grantScope == null ? new PostgresEodOwnershipPublisher(jdbc, CLOCK)
                    : new PostgresEodOwnershipPublisher(jdbc, CLOCK, grantScope);
        }

        private static Map<String, Object> entryRow(OwnedEntry entry) {
            var candidate = entry.candidate();
            var terms = candidate.initialTerms();
            return Map.of("snapshot_id", SNAPSHOT, "entry_order_id", candidate.orderId().value(),
                    "instrument_id", terms.instrumentId().value(), "initial_idempotency_key", terms.idempotencyKey(),
                    "initial_quantity", terms.quantity(), "initial_limit_price", terms.limitPrice().orElseThrow().setScale(4),
                    "initial_disclosed_quantity", terms.disclosedQuantity());
        }

        private static Map<String, Object> pinRow(OwnedEntry entry) {
            return Map.of("snapshot_id", SNAPSHOT, "entry_order_id", entry.candidate().orderId().value(),
                    "settled_version", entry.settledVersion(), "reconciliation_id", entry.reconciliationId(),
                    "filled_units", entry.filledUnits());
        }

        private PreparedStatement statement(String rawSql) {
            var sql = rawSql.strip().toLowerCase(Locale.ROOT);
            var compact = sql.replaceAll("\\s+", "");
            var marker = List.of(TARGET, SCHEMA, PRIVILEGES, INSERT_HEADER, INSERT_ENTRY, INSERT_PIN,
                            READ_HEADER, READ_ENTRIES, READ_PINS).stream()
                    .filter(name -> sql.contains("/* " + name + " */")).findFirst().orElseThrow();
            if (marker.equals(TARGET)) {
                assertTrue(compact.contains("current_database()=?") && compact.contains("inet_server_port()=?")
                        && compact.contains("current_user=?") && compact.contains("session_user=current_user")
                        && compact.contains("inet_server_addr()") && compact.contains("'transaction_read_only'"));
            }
            if (ROLE_CHECKS.contains(marker)) {
                assertTrue(compact.contains("pg_catalog.") && !compact.contains("flyway_schema_history"));
            }
            if (marker.equals(INSERT_HEADER)) {
                assertTrue(compact.contains("onconflict(account_id,session_id,trading_date)donothing"));
            }
            if (marker.equals(INSERT_PIN)) {
                assertTrue(compact.contains("trading.orders") && compact.contains("trading.reconciliation_decisions"));
                assertTrue(compact.contains(".order_id=") && compact.contains(".version=")
                        && compact.contains(".reconciliation_id=") && compact.contains(".instrument_id=")
                        && compact.contains(".idempotency_key=") && compact.contains("::date=?"));
            }
            var parameters = new TreeMap<Integer, Object>();
            return mock(PreparedStatement.class, call -> {
                var method = call.getMethod().getName();
                if (method.startsWith("set") && call.getArguments().length >= 2) {
                    parameters.put(call.getArgument(0, Integer.class), call.getArgument(1));
                    return null;
                }
                if (method.equals("executeUpdate")) {
                    assertTrue(marker.contains("_insert_"));
                    calls.add(new SqlCall(marker, List.copyOf(parameters.values())));
                    if (marker.equals(INSERT_HEADER)) return headerCount;
                    if (marker.equals(INSERT_ENTRY) && parameters.get(2).equals(badEntry)) {
                        throw new SQLException("simulated inventory write failure", "23503");
                    }
                    if (marker.equals(INSERT_PIN) && parameters.get(3).equals(zeroPin)) return 0;
                    return 1;
                }
                if (method.equals("executeQuery")) {
                    calls.add(new SqlCall(marker, List.copyOf(parameters.values())));
                    if (ROLE_CHECKS.contains(marker)) return catalogRows(catalog.getOrDefault(marker, CatalogResult.TRUE));
                    assertTrue(rows.containsKey(marker));
                    return resultSet(rows.get(marker));
                }
                return Answers.RETURNS_DEFAULTS.answer(call);
            });
        }

        private static ResultSet catalogRows(CatalogResult result) throws SQLException {
            if (result == CatalogResult.ERROR) throw new SQLException("mocked catalog query failure", "42501");
            var rows = mock(ResultSet.class);
            when(rows.next()).thenReturn(result != CatalogResult.MISSING, result == CatalogResult.DUPLICATE, false);
            when(rows.getObject(1, Boolean.class)).thenReturn(result == CatalogResult.NULL ? null : result != CatalogResult.FALSE);
            return rows;
        }

        private List<String> markers() {
            return calls.stream().map(SqlCall::marker).toList();
        }

        private List<List<Object>> parameters(String marker) {
            return calls.stream().filter(call -> call.marker().equals(marker)).map(SqlCall::parameters).toList();
        }
    }
}
