package com.kitehybrid.platform.operator.infrastructure;

import com.kitehybrid.platform.config.TradingProperties;
import com.kitehybrid.platform.historical.domain.TradingCalendar;
import com.kitehybrid.platform.historical.domain.TradingCalendar.Day;
import com.kitehybrid.platform.historical.domain.TradingCalendar.Session;
import com.kitehybrid.platform.historical.domain.TradingCalendar.Status;
import com.kitehybrid.platform.operator.application.CandidateOrderLifecycle.Candidate;
import com.kitehybrid.platform.operator.application.GuardedAccountEodReadiness;
import com.kitehybrid.platform.operator.application.GuardedAccountEodReadiness.CloseScope;
import com.kitehybrid.platform.operator.application.GuardedAccountEodReadiness.EntryBasis;
import com.kitehybrid.platform.operator.application.GuardedProtectiveExitLifecycle.EodReadiness;
import com.kitehybrid.platform.operator.application.IntradayProtectiveExitService.PositionKey;
import com.kitehybrid.platform.operator.application.JavaOwnedEodRosterSource.AccountEvidence;
import com.kitehybrid.platform.operator.application.JavaOwnedEodRosterSource.Position;
import com.kitehybrid.platform.operator.infrastructure.EodAccountCaptureConfiguration.PublisherPorts;
import com.kitehybrid.platform.operator.infrastructure.EodAccountCaptureConfiguration.ReaderPorts;
import com.kitehybrid.platform.operator.infrastructure.PostgresEodAccountCaptureGrantProvisioner.Scope;
import com.kitehybrid.platform.order.application.OrderExecutionProperties;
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
import com.kitehybrid.platform.shared.domain.TradingMode;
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
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.jdbc.core.JdbcTemplate;

import static com.kitehybrid.platform.operator.infrastructure.PostgresEodAccountCapturePublisher.PublishResult.PUBLISHED;
import static com.kitehybrid.platform.operator.infrastructure.PostgresEodAccountCapturePublisher.PublishResult.REJECTED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class EodAccountCaptureConfigurationTest {
    private static final String OPERATOR = "kite.operator-control.enabled=true";
    private static final String READER = "kite.operator-control.eod-capture.reader.enabled=true";
    private static final String PUBLISHER = "kite.operator-control.eod-capture.publisher.enabled=true";
    private static final LocalDate DATE = LocalDate.of(2027, 1, 15);
    private static final OffsetDateTime CAPTURED_AT = OffsetDateTime.parse("2027-01-15T10:00:01.123456Z");
    private static final Clock CLOCK = Clock.fixed(CAPTURED_AT.toInstant().plusSeconds(1), ZoneOffset.UTC);
    private static final UUID ACCOUNT = new UUID(0, 1);
    private static final UUID SESSION = new UUID(0, 2);
    private static final CloseScope CLOSE = new CloseScope(ACCOUNT, SESSION, DATE);
    private static final TradingCalendar CALENDAR = new TradingCalendar("v26-mock", "mock calendar",
            Map.of(DATE, new Day(Status.EXPECTED_SESSION,
                    List.of(new Session(LocalTime.of(9, 15), LocalTime.of(15, 30))))));
    private static final Scope GRANTS = new Scope("mock_eod_capture", 55446, "capture_owner", "capture_publisher", "capture_reader");
    private static final OrderId ORDER = new OrderId(new UUID(0, 3));
    private static final InstrumentId INSTRUMENT = new InstrumentId(new UUID(0, 4));
    private static final PlaceOrder TERMS = new PlaceOrder("entry", INSTRUMENT, OrderSide.BUY, 3,
            OrderType.LIMIT, OrderProduct.INTRADAY, OrderValidity.DAY, Optional.of(new BigDecimal("101.25")),
            Optional.empty(), 0, OrderVariety.REGULAR);
    private static final AccountEvidence CAPTURE = new AccountEvidence(CLOSE, CALENDAR.fingerprint(),
            CAPTURED_AT.toInstant(), Set.of(ORDER), List.of(new Position(new PositionKey(ACCOUNT, INSTRUMENT, DATE),
                    new Candidate(ACCOUNT, SESSION, ORDER, TERMS), new EntryBasis(4, 3))));

    @Test
    void defaultsAndInactiveParentRequireNoPorts() {
        for (var properties : List.of(new String[0], new String[] {OPERATOR}, new String[] {READER, PUBLISHER})) {
            runner().withPropertyValues(properties).run(context -> assertThat(context).hasNotFailed()
                    .doesNotHaveBean(PostgresEodAccountCaptureSource.class)
                    .doesNotHaveBean(GuardedAccountEodReadiness.class)
                    .doesNotHaveBean(PostgresEodAccountCapturePublisher.class));
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {READER, PUBLISHER})
    void enabledAdapterRequiresItsOwnExplicitPorts(String optIn) {
        var fixture = new Fixture();
        fixture.context(false).withPropertyValues(OPERATOR, optIn).run(context -> {
            assertThat(context).hasFailed();
            fixture.noJdbc();
        });
    }

    @Test
    void readerAloneVerifiesItsRoleBeforeReadingOnTheSameConnection() {
        var fixture = new Fixture();
        fixture.context(false).withPropertyValues(OPERATOR, READER)
                .withBean(ReaderPorts.class, () -> fixture.readerPorts(fixture.reader.source))
                .run(context -> {
                    assertThat(context).hasNotFailed().hasSingleBean(PostgresEodAccountCaptureSource.class)
                            .hasSingleBean(GuardedAccountEodReadiness.class)
                            .doesNotHaveBean(PostgresEodAccountCapturePublisher.class);
                    fixture.noJdbc();

                    var source = context.getBean(PostgresEodAccountCaptureSource.class);
                    assertEquals(Optional.of(CAPTURE), source.read(CLOSE));
                    fixture.reader.expectRole(GRANTS.reader(), true);
                    assertEquals(List.of(Access.TARGET, Access.SCHEMA, Access.PRIVILEGES,
                            Access.HEADER, Access.OWNED, Access.POSITIONS), fixture.reader.calls);
                    verify(fixture.reader.source).getConnection();
                    var order = inOrder(fixture.reader.connection, fixture.reader.control);
                    order.verify(fixture.reader.connection).setAutoCommit(false);
                    order.verify(fixture.reader.control).executeUpdate("SET TRANSACTION READ ONLY");
                    order.verify(fixture.reader.connection, times(6)).prepareStatement(anyString());
                    order.verify(fixture.reader.connection).commit();
                    order.verify(fixture.reader.connection).close();
                    verifyNoInteractions(fixture.orders, fixture.main, fixture.publisher.source);
                });
    }

    @Test
    void publisherAlonePublishesAndRechecksPrivilegesBeforeTheNextWrite() {
        var fixture = new Fixture();
        fixture.context(false).withPropertyValues(OPERATOR, PUBLISHER)
                .withBean(PublisherPorts.class, () -> new PublisherPorts(fixture.publisher.source, GRANTS))
                .run(context -> {
                    assertThat(context).hasNotFailed().hasSingleBean(PostgresEodAccountCapturePublisher.class)
                            .doesNotHaveBean(PostgresEodAccountCaptureSource.class)
                            .doesNotHaveBean(GuardedAccountEodReadiness.class);
                    fixture.noJdbc();

                    var publisher = context.getBean(PostgresEodAccountCapturePublisher.class);
                    assertEquals(PUBLISHED, publisher.publish(CLOSE, CAPTURE));
                    fixture.publisher.expectRole(GRANTS.publisher(), false);
                    assertEquals(List.of(Access.TARGET, Access.SCHEMA, Access.PRIVILEGES,
                            Access.INSERT_HEADER, Access.INSERT_OWNED, Access.INSERT_POSITION), fixture.publisher.calls);
                    var order = inOrder(fixture.publisher.connection);
                    order.verify(fixture.publisher.connection).setAutoCommit(false);
                    order.verify(fixture.publisher.connection, times(6)).prepareStatement(anyString());
                    order.verify(fixture.publisher.connection).commit();
                    order.verify(fixture.publisher.connection).close();

                    fixture.publisher.calls.clear();
                    fixture.publisher.verdicts.put(Access.PRIVILEGES, Verdict.DENIED);
                    assertEquals(REJECTED, publisher.publish(CLOSE, CAPTURE));
                    assertEquals(List.of(Access.TARGET, Access.SCHEMA, Access.PRIVILEGES), fixture.publisher.calls);
                    verify(fixture.publisher.connection).rollback();
                    verify(fixture.publisher.source, times(2)).getConnection();
                    verifyNoInteractions(fixture.orders, fixture.main, fixture.reader.source);
                });
    }

    @ParameterizedTest
    @EnumSource(Rejection.class)
    void roleOrPrivilegeFailureHoldsReadinessAndRejectsPublicationWithoutCaptureAccess(Rejection rejection) {
        var fixture = new Fixture();
        when(fixture.session.executionIdentity()).thenReturn(Optional.of(SESSION));
        for (var access : List.of(fixture.reader, fixture.publisher)) {
            access.verdicts.put(rejection.access, rejection.verdict);
        }
        fixture.both(fixture.reader.source, fixture.publisher.source, GRANTS).run(context -> {
            assertThat(context).hasNotFailed();
            fixture.noJdbc();

            assertEquals(EodReadiness.UNVERIFIED,
                    context.getBean(GuardedAccountEodReadiness.class).assess(CLOSE, CALENDAR, List.of()));
            assertEquals(REJECTED, context.getBean(PostgresEodAccountCapturePublisher.class).publish(CLOSE, CAPTURE));

            for (var access : List.of(fixture.reader, fixture.publisher)) {
                assertEquals(rejection.executedChecks(), access.calls);
                verify(access.source).getConnection();
                verify(access.connection).rollback();
                verify(access.connection, never()).commit();
                verify(access.connection).close();
            }
            verify(fixture.reader.statements.get(Access.TARGET)).setObject(3, GRANTS.reader());
            verify(fixture.publisher.statements.get(Access.TARGET)).setObject(3, GRANTS.publisher());
            verifyNoInteractions(fixture.orders, fixture.main);
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {READER, PUBLISHER})
    void adapterCannotUseTheMainDataSource(String optIn) {
        var fixture = new Fixture();
        fixture.context(false).withPropertyValues(OPERATOR, optIn)
                .withBean(ReaderPorts.class, () -> fixture.readerPorts(fixture.main))
                .withBean(PublisherPorts.class, () -> new PublisherPorts(fixture.main, GRANTS))
                .run(context -> {
                    assertThat(context).hasFailed();
                    fixture.noJdbc();
                });
    }

    @Test
    void bothAdaptersRequireDistinctDataSourcesForTheSameGrantScope() {
        var fixture = new Fixture();
        fixture.both(fixture.reader.source, fixture.reader.source, GRANTS).run(context -> {
            assertThat(context).hasFailed();
            fixture.noJdbc();
        });

        var differentScope = new Scope("foreign_capture", GRANTS.port(), GRANTS.owner(), GRANTS.publisher(), GRANTS.reader());
        fixture.both(fixture.reader.source, fixture.publisher.source, differentScope).run(context -> {
            assertThat(context).hasFailed();
            fixture.noJdbc();
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {READER, PUBLISHER})
    void adapterDoesNotStartWhenOrderExecutionIsEnabled(String optIn) {
        var fixture = new Fixture();
        fixture.context(true).withPropertyValues(OPERATOR, optIn)
                .withBean(ReaderPorts.class, () -> fixture.readerPorts(fixture.reader.source))
                .withBean(PublisherPorts.class, () -> new PublisherPorts(fixture.publisher.source, GRANTS))
                .run(context -> {
                    assertThat(context).hasFailed();
                    fixture.noJdbc();
                });
    }

    private static ApplicationContextRunner runner() {
        return new ApplicationContextRunner().withUserConfiguration(EodAccountCaptureConfiguration.class);
    }

    private enum Access {
        TARGET("/* EOD_CAPTURE_RUNTIME_TARGET */"), SCHEMA("/* EOD_CAPTURE_RUNTIME_SCHEMA */"),
        PRIVILEGES("/* EOD_CAPTURE_PRIVILEGES */"), HEADER("FROM trading.eod_account_captures"),
        OWNED("FROM trading.eod_account_owned_entries"), POSITIONS("FROM trading.eod_account_positions"),
        INSERT_HEADER("INSERT INTO trading.eod_account_captures"),
        INSERT_OWNED("INSERT INTO trading.eod_account_owned_entries"),
        INSERT_POSITION("INSERT INTO trading.eod_account_positions");

        final String sql;

        Access(String sql) {
            this.sql = sql;
        }
    }

    private enum Verdict { ALLOWED, DENIED, MISSING, UNAVAILABLE }

    private enum Rejection {
        WRONG_ROLE(Access.TARGET, Verdict.DENIED), MISSING_ROLE(Access.TARGET, Verdict.MISSING),
        MISSING_SCHEMA(Access.SCHEMA, Verdict.MISSING), EXTRA_PRIVILEGE(Access.PRIVILEGES, Verdict.DENIED),
        CATALOG_UNAVAILABLE(Access.PRIVILEGES, Verdict.UNAVAILABLE);

        final Access access;
        final Verdict verdict;

        Rejection(Access access, Verdict verdict) {
            this.access = access;
            this.verdict = verdict;
        }

        List<Access> executedChecks() {
            var checks = List.of(Access.TARGET, Access.SCHEMA, Access.PRIVILEGES);
            return checks.subList(0, checks.indexOf(access) + 1);
        }
    }

    private static final class Fixture {
        final JdbcAccess reader = new JdbcAccess();
        final JdbcAccess publisher = new JdbcAccess();
        final DataSource main = mock(DataSource.class);
        final OrderRepository orders = mock(OrderRepository.class);
        final ExecutionSession session = mock(ExecutionSession.class);

        ApplicationContextRunner context(boolean executionEnabled) {
            return runner()
                    .withBean(JdbcTemplate.class, () -> new JdbcTemplate(main))
                    .withBean(TradingProperties.class, () -> new TradingProperties(TradingMode.PAPER, false, true))
                    .withBean(OrderExecutionProperties.class, () -> new OrderExecutionProperties(executionEnabled))
                    .withBean(OrderRepository.class, () -> orders)
                    .withBean(ExecutionSession.class, () -> session)
                    .withBean(Clock.class, () -> CLOCK);
        }

        ReaderPorts readerPorts(DataSource dataSource) {
            return new ReaderPorts(dataSource, GRANTS, CALENDAR);
        }

        ApplicationContextRunner both(DataSource readerSource, DataSource publisherSource, Scope publisherScope) {
            return context(false).withPropertyValues(OPERATOR, READER, PUBLISHER)
                    .withBean(ReaderPorts.class, () -> readerPorts(readerSource))
                    .withBean(PublisherPorts.class, () -> new PublisherPorts(publisherSource, publisherScope));
        }

        void noJdbc() {
            verifyNoInteractions(main, reader.source, publisher.source);
        }
    }

    private static final class JdbcAccess {
        final DataSource source = mock(DataSource.class);
        final Connection connection = mock(Connection.class);
        final Statement control = mock(Statement.class);
        final Map<Access, PreparedStatement> statements = new EnumMap<>(Access.class);
        final Map<Access, Verdict> verdicts = new EnumMap<>(Access.class);
        final List<Access> calls = new ArrayList<>();

        JdbcAccess() {
            try {
                when(source.getConnection()).thenReturn(connection);
                when(connection.getAutoCommit()).thenReturn(true);
                when(connection.getTransactionIsolation()).thenReturn(Connection.TRANSACTION_READ_COMMITTED);
                when(connection.createStatement()).thenReturn(control);
                when(connection.prepareStatement(anyString())).thenAnswer(invocation -> {
                    var sql = invocation.getArgument(0, String.class);
                    for (var access : Access.values()) {
                        if (sql.contains(access.sql)) {
                            calls.add(access);
                            return statements.get(access);
                        }
                    }
                    throw new AssertionError("Unexpected capture SQL: " + sql);
                });
                for (var access : Access.values()) {
                    var statement = mock(PreparedStatement.class);
                    switch (access) {
                        case TARGET, SCHEMA, PRIVILEGES -> when(statement.executeQuery()).thenAnswer(call -> roleRows(access));
                        case HEADER, OWNED, POSITIONS -> when(statement.executeQuery()).thenAnswer(call -> captureRows(access));
                        case INSERT_HEADER, INSERT_OWNED, INSERT_POSITION -> when(statement.executeUpdate()).thenReturn(1);
                    }
                    statements.put(access, statement);
                }
            } catch (SQLException setup) {
                throw new AssertionError(setup);
            }
        }

        void expectRole(String role, boolean readOnly) throws SQLException {
            var target = statements.get(Access.TARGET);
            verify(target).setObject(1, GRANTS.database());
            verify(target).setObject(2, GRANTS.port());
            verify(target).setObject(3, role);
            verify(target).setObject(4, readOnly);
            for (var access : List.of(Access.SCHEMA, Access.PRIVILEGES)) {
                var statement = statements.get(access);
                verify(statement).setObject(1, GRANTS.owner());
                verify(statement).setObject(2, GRANTS.publisher());
                verify(statement).setObject(3, GRANTS.reader());
            }
        }

        private ResultSet roleRows(Access access) throws SQLException {
            var verdict = verdicts.getOrDefault(access, Verdict.ALLOWED);
            if (verdict == Verdict.UNAVAILABLE) throw new SQLException("mock catalog unavailable", "08006");
            var rows = mock(ResultSet.class);
            if (verdict != Verdict.MISSING) {
                when(rows.next()).thenReturn(true, false);
                when(rows.getObject(1, Boolean.class)).thenReturn(verdict == Verdict.ALLOWED);
            }
            return rows;
        }

        private static ResultSet captureRows(Access access) throws SQLException {
            var rows = mock(ResultSet.class);
            when(rows.next()).thenReturn(true, false);
            when(rows.getObject("account_id", UUID.class)).thenReturn(ACCOUNT);
            when(rows.getObject("session_id", UUID.class)).thenReturn(SESSION);
            when(rows.getObject("trading_date", LocalDate.class)).thenReturn(DATE);
            switch (access) {
                case HEADER -> {
                    when(rows.getString("calendar_fingerprint")).thenReturn(CALENDAR.fingerprint());
                    when(rows.getObject("captured_at", OffsetDateTime.class)).thenReturn(CAPTURED_AT);
                    when(rows.getObject("owned_entry_count", Integer.class)).thenReturn(1);
                }
                case OWNED -> when(rows.getObject("entry_order_id", UUID.class)).thenReturn(ORDER.value());
                case POSITIONS -> {
                    when(rows.getObject("entry_order_id", UUID.class)).thenReturn(ORDER.value());
                    when(rows.getObject("instrument_id", UUID.class)).thenReturn(INSTRUMENT.value());
                    when(rows.getObject("entry_version", Long.class)).thenReturn(4L);
                    when(rows.getObject("opened_units", Long.class)).thenReturn(3L);
                    when(rows.getString("initial_idempotency_key")).thenReturn("entry");
                    when(rows.getObject("initial_quantity", Long.class)).thenReturn(3L);
                    when(rows.getBigDecimal("initial_limit_price")).thenReturn(new BigDecimal("101.2500"));
                    when(rows.getObject("initial_disclosed_quantity", Long.class)).thenReturn(0L);
                }
                default -> throw new AssertionError(access);
            }
            return rows;
        }
    }
}
