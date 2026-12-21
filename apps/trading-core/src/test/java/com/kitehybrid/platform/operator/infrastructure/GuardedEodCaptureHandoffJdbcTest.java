package com.kitehybrid.platform.operator.infrastructure;

import com.kitehybrid.platform.broker.domain.read.BrokerTrade;
import com.kitehybrid.platform.broker.domain.read.TradingReadTypes;
import com.kitehybrid.platform.config.TradingProperties;
import com.kitehybrid.platform.historical.domain.TradingCalendar;
import com.kitehybrid.platform.operator.application.ApprovedEodLedgerSource;
import com.kitehybrid.platform.operator.application.ApprovedEodLedgerSource.Ledger;
import com.kitehybrid.platform.operator.application.CandidateOrderLifecycle.AccountApproval;
import com.kitehybrid.platform.operator.application.CandidateOrderLifecycle.AccountApprovals;
import com.kitehybrid.platform.operator.application.CandidateOrderLifecycle.AccountRequest;
import com.kitehybrid.platform.operator.application.CandidateOrderLifecycle.Candidate;
import com.kitehybrid.platform.operator.application.GuardedAccountEodReadiness.CloseScope;
import com.kitehybrid.platform.operator.application.GuardedAccountEodReadiness.EntryBasis;
import com.kitehybrid.platform.operator.application.GuardedEodCaptureHandoff;
import com.kitehybrid.platform.operator.application.GuardedProtectiveExitLifecycle;
import com.kitehybrid.platform.operator.application.GuardedProtectiveExitStore;
import com.kitehybrid.platform.operator.application.GuardedProtectiveExitStore.Link;
import com.kitehybrid.platform.operator.application.GuardedProtectiveExitStore.Snapshot;
import com.kitehybrid.platform.operator.application.IntradayProtectiveExitReview.Status;
import com.kitehybrid.platform.operator.application.IntradayProtectiveExitReview.Window;
import com.kitehybrid.platform.operator.application.IntradayProtectiveExitService.PositionKey;
import com.kitehybrid.platform.operator.application.IntradayProtectiveExitService.Reduction;
import com.kitehybrid.platform.operator.application.JavaOwnedEodRosterSource.AccountEvidence;
import com.kitehybrid.platform.operator.application.JavaOwnedEodRosterSource.Position;
import com.kitehybrid.platform.operator.application.ProtectiveExitStore.Attempt;
import com.kitehybrid.platform.operator.application.ProtectiveExitStore.ConfirmedFills;
import com.kitehybrid.platform.operator.application.ProtectiveExitStore.Fill;
import com.kitehybrid.platform.operator.application.ReconciledEodInventory;
import com.kitehybrid.platform.operator.application.ReconciledEodInventory.FrozenInventory;
import com.kitehybrid.platform.operator.application.ReconciledEodInventory.ReconciledEntry;
import com.kitehybrid.platform.operator.infrastructure.EodAccountCaptureConfiguration.FrozenLedgerPort;
import com.kitehybrid.platform.operator.infrastructure.EodAccountCaptureConfiguration.PublisherPorts;
import com.kitehybrid.platform.operator.infrastructure.EodAccountCaptureConfiguration.ReaderPorts;
import com.kitehybrid.platform.operator.infrastructure.PostgresEodAccountCaptureGrantProvisioner.Scope;
import com.kitehybrid.platform.order.application.OrderExecutionProperties;
import com.kitehybrid.platform.order.application.OrderRepository;
import com.kitehybrid.platform.order.domain.OrderRecord;
import com.kitehybrid.platform.order.domain.OrderState;
import com.kitehybrid.platform.order.domain.command.OrderProduct;
import com.kitehybrid.platform.order.domain.command.OrderSide;
import com.kitehybrid.platform.order.domain.command.OrderType;
import com.kitehybrid.platform.order.domain.command.OrderValidity;
import com.kitehybrid.platform.order.domain.command.OrderVariety;
import com.kitehybrid.platform.order.domain.command.PlaceOrder;
import com.kitehybrid.platform.shared.application.ExecutionSession;
import com.kitehybrid.platform.shared.domain.BrokerCorrelationId;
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
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.jdbc.core.JdbcTemplate;

import static com.kitehybrid.platform.operator.application.GuardedProtectiveExitLifecycle.EodReadiness.EXPOSURE_REMAINS;
import static com.kitehybrid.platform.operator.application.GuardedProtectiveExitLifecycle.EodReadiness.FLAT_RECONCILED;
import static com.kitehybrid.platform.operator.application.GuardedProtectiveExitLifecycle.EodReadiness.UNVERIFIED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class GuardedEodCaptureHandoffJdbcTest {
    private static final String READER = "kite.operator-control.eod-capture.reader.enabled=true";
    private static final String PUBLISHER = "kite.operator-control.eod-capture.publisher.enabled=true";
    private static final LocalDate DATE = LocalDate.of(2027, 1, 15);
    private static final Instant MARKET_CLOSE = Instant.parse("2027-01-15T10:00:00Z");
    private static final Instant CAPTURED_AT = MARKET_CLOSE.plusSeconds(1);
    private static final Instant NOW = MARKET_CLOSE.plusSeconds(3);
    private static final Instant STARTED_AT = MARKET_CLOSE.minusSeconds(90);
    private static final Instant FILLED_AT = STARTED_AT.plusSeconds(1);
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
    private static final UUID ACCOUNT = new UUID(0, 1);
    private static final UUID SESSION = new UUID(0, 2);
    private static final CloseScope CLOSE = new CloseScope(ACCOUNT, SESSION, DATE);
    private static final TradingCalendar CALENDAR = new TradingCalendar("v26-handoff", "mock calendar",
            Map.of(DATE, new TradingCalendar.Day(TradingCalendar.Status.EXPECTED_SESSION,
                    List.of(new TradingCalendar.Session(LocalTime.of(9, 15), LocalTime.of(15, 30))))));
    private static final Scope GRANTS = new Scope("mock_handoff", 55446, "capture_owner", "capture_publisher", "capture_reader");
    private static final BigDecimal BUY_PRICE = new BigDecimal("101.25");
    private static final BigDecimal SELL_PRICE = new BigDecimal("98.25");

    @Test
    void publishesBothPositionsThenExactReplayKeepsTheSameRowsAndOnlyReadsTheProtectiveExits() throws SQLException {
        var fixture = new Fixture();
        fixture.both().run(context -> {
            assertThat(context).hasNotFailed().hasSingleBean(GuardedEodCaptureHandoff.class);
            var handoff = context.getBean(GuardedEodCaptureHandoff.class);
            assertEquals(FLAT_RECONCILED, handoff.assess(CLOSE, fixture.exits()));
            fixture.database.assertCommittedCounts(1, 2, 2);
            assertEquals(1, fixture.database.writerCommits);
            assertEquals(3, fixture.database.readerQueries);

            fixture.capture = fixture.evidence(CAPTURED_AT, List.of(fixture.second.position, fixture.first.position));
            assertEquals(FLAT_RECONCILED, handoff.assess(CLOSE, fixture.exits().reversed()));
            fixture.database.assertCommittedCounts(1, 2, 2);
            assertEquals(2, fixture.database.headerAttempts);
            assertEquals(4, fixture.database.childWrites);
            assertEquals(6, fixture.database.readerQueries);
            verify(fixture.ledger, times(2)).readApproved(CLOSE);
            verify(fixture.exitStore, times(4)).readGuarded(any());
            verifyNoMoreInteractions(fixture.exitStore);
            verifyNoInteractions(fixture.primary);
        });
    }

    @Test
    void sameFrozenCaptureKeepsExposureVisibleUntilTheOtherCommittedExitIsFlat() throws SQLException {
        var fixture = new Fixture();
        fixture.secondFlat = false;
        fixture.both().run(context -> {
            assertThat(context).hasNotFailed();
            var handoff = context.getBean(GuardedEodCaptureHandoff.class);
            assertEquals(EXPOSURE_REMAINS, handoff.assess(CLOSE, fixture.exits()));
            fixture.secondFlat = true;
            assertEquals(FLAT_RECONCILED, handoff.assess(CLOSE, fixture.exits()));
            fixture.database.assertCommittedCounts(1, 2, 2);
            assertEquals(4, fixture.database.childWrites);
            verify(fixture.exitStore, times(4)).readGuarded(any());
            verifyNoMoreInteractions(fixture.exitStore);
        });
    }

    @Test
    void conflictingCaptureCannotFallBackToThePreviouslyFlatRoster() throws SQLException {
        var fixture = new Fixture();
        fixture.both().run(context -> {
            assertThat(context).hasNotFailed();
            var handoff = context.getBean(GuardedEodCaptureHandoff.class);
            assertEquals(FLAT_RECONCILED, handoff.assess(CLOSE, fixture.exits()));

            fixture.capture = fixture.evidence(CAPTURED_AT.plusSeconds(1),
                    List.of(fixture.first.position, fixture.second.position));
            assertEquals(UNVERIFIED, handoff.assess(CLOSE, fixture.exits()));
            fixture.database.assertCommittedCounts(1, 2, 2);
            assertEquals(1, fixture.database.writerCommits);
            assertEquals(1, fixture.database.writerRollbacks);
            assertEquals(3, fixture.database.readerQueries);
            verify(fixture.exitStore, times(2)).readGuarded(any());
            verifyNoMoreInteractions(fixture.exitStore);
        });
    }

    @Test
    void missingPositionOnReadbackHoldsAfterSuccessfulPublication() throws SQLException {
        var fixture = new Fixture();
        fixture.database.omitPositionOnReadback = true;
        fixture.both().run(context -> {
            assertThat(context).hasNotFailed();
            assertEquals(UNVERIFIED, context.getBean(GuardedEodCaptureHandoff.class).assess(CLOSE, fixture.exits()));
            fixture.database.assertCommittedCounts(1, 2, 2);
            assertEquals(1, fixture.database.writerCommits);
            assertEquals(3, fixture.database.readerQueries);
            verifyNoInteractions(fixture.exitStore);
        });
    }

    @Test
    void handoffRequiresBothOptInsAndTheExplicitLedgerPort() throws SQLException {
        var fixture = new Fixture();
        for (var optIn : List.of(READER, PUBLISHER)) {
            fixture.context().withPropertyValues(optIn).withBean(FrozenLedgerPort.class, () -> new FrozenLedgerPort(fixture.ledger))
                    .run(context -> assertThat(context).hasNotFailed().doesNotHaveBean(GuardedEodCaptureHandoff.class));
        }
        fixture.context().withPropertyValues(READER, PUBLISHER).run(context -> {
            assertThat(context).hasNotFailed().hasSingleBean(GuardedEodCaptureHandoff.class);
            assertEquals(UNVERIFIED, context.getBean(GuardedEodCaptureHandoff.class).assess(CLOSE, fixture.exits()));
        });
        verifyNoInteractions(fixture.ledger, fixture.database.reader, fixture.database.writer, fixture.primary);
    }

    @Test
    void selectedV27ReaderDeniesTheHandoffWithoutUsingThePrimaryLegacyLedger() throws SQLException {
        var fixture = new Fixture();
        var reader = mock(DataSource.class);
        var connection = mock(Connection.class);
        var transaction = mock(Statement.class);
        var target = mock(PreparedStatement.class);
        var result = mock(ResultSet.class);
        when(reader.getConnection()).thenReturn(connection);
        when(connection.getAutoCommit()).thenReturn(true);
        when(connection.createStatement()).thenReturn(transaction);
        when(connection.prepareStatement(anyString())).thenAnswer(invocation -> {
            assertTrue(invocation.getArgument(0, String.class).startsWith("/* EOD_OWNERSHIP_RUNTIME_TARGET */"));
            return target;
        });
        when(target.executeQuery()).thenReturn(result);
        when(result.next()).thenReturn(true);
        when(result.getObject(1, Boolean.class)).thenReturn(false);
        var v27Scope = new PostgresEodOwnershipGrantProvisioner.Scope("mock_ownership", 55447,
                "ownership_owner", "ownership_producer", "ownership_reader");

        fixture.context().withUserConfiguration(EodOwnershipConfiguration.class)
                .withPropertyValues(READER, PUBLISHER, EodOwnershipConfiguration.READER + ".enabled=true")
                .withBean(EodOwnershipConfiguration.ReaderPorts.class,
                        () -> new EodOwnershipConfiguration.ReaderPorts(reader, v27Scope, CALENDAR))
                .withBean("legacyFrozenLedger", FrozenLedgerPort.class, () -> new FrozenLedgerPort(fixture.ledger),
                        definition -> definition.setPrimary(true))
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    verifyNoInteractions(reader);
                    assertEquals(UNVERIFIED, context.getBean(GuardedEodCaptureHandoff.class).assess(CLOSE, fixture.exits()));
                });

        verify(target).setObject(3, v27Scope.reader());
        verify(connection).rollback();
        verifyNoInteractions(fixture.ledger);
        fixture.assertNoCaptureOrExitReads();
    }

    @Test
    void foreignApprovedAccountSessionOrTradingDateHoldsBeforeV26Access() throws SQLException {
        var fixture = new Fixture();
        var foreignId = new UUID(0, 9);
        var foreignScopes = List.of(new CloseScope(foreignId, SESSION, DATE),
                new CloseScope(ACCOUNT, foreignId, DATE), new CloseScope(ACCOUNT, SESSION, DATE.minusDays(1)));
        fixture.both().run(context -> {
            assertThat(context).hasNotFailed();
            var handoff = context.getBean(GuardedEodCaptureHandoff.class);
            for (var foreign : foreignScopes) {
                fixture.capture = new AccountEvidence(foreign, CALENDAR.fingerprint(), CAPTURED_AT,
                        fixture.capture.ownedEntryOrders(), fixture.capture.positions());
                assertEquals(UNVERIFIED, handoff.assess(CLOSE, fixture.exits()));
            }
        });
        verify(fixture.ledger, times(foreignScopes.size())).readApproved(CLOSE);
        verifyNoMoreInteractions(fixture.ledger);
        fixture.assertNoCaptureOrExitReads();
    }

    @Test
    void independentlyApprovedCountDetectsJointlyTruncatedInventoryAndPositions() throws SQLException {
        var fixture = new Fixture();
        fixture.capture = new AccountEvidence(CLOSE, CALENDAR.fingerprint(), CAPTURED_AT,
                Set.of(fixture.first.entry.id()), List.of(fixture.first.position));
        fixture.both().run(context -> {
            assertThat(context).hasNotFailed();
            var handoff = context.getBean(GuardedEodCaptureHandoff.class);
            assertEquals(UNVERIFIED, handoff.assess(CLOSE, fixture.exits()));
        });
        verify(fixture.ledger).readApproved(CLOSE);
        fixture.assertNoCaptureOrExitReads();
    }

    @Test
    void matchingCountsCannotHideASubstitutedOrDuplicatePosition() throws SQLException {
        var fixture = new Fixture();
        var unrelatedPosition = OwnedPosition.of(3, 1).position();
        fixture.both().run(context -> {
            assertThat(context).hasNotFailed();
            var handoff = context.getBean(GuardedEodCaptureHandoff.class);
            for (var invalid : List.of(unrelatedPosition, fixture.first.position)) {
                fixture.capture = fixture.evidence(CAPTURED_AT, List.of(fixture.first.position, invalid));
                assertEquals(UNVERIFIED, handoff.assess(CLOSE, fixture.exits()));
            }
        });
        verify(fixture.ledger, times(2)).readApproved(CLOSE);
        fixture.assertNoCaptureOrExitReads();
    }

    @Test
    void absentApprovalOrUnavailableLedgerHoldsWithoutV26Access() throws SQLException {
        var fixture = new Fixture();
        when(fixture.ledger.readApproved(CLOSE)).thenReturn(Optional.empty())
                .thenThrow(new IllegalStateException("Mock ledger unavailable"));
        fixture.both().run(context -> {
            assertThat(context).hasNotFailed();
            var handoff = context.getBean(GuardedEodCaptureHandoff.class);
            assertEquals(UNVERIFIED, handoff.assess(CLOSE, fixture.exits()));
            assertEquals(UNVERIFIED, handoff.assess(CLOSE, fixture.exits()));
        });
        verify(fixture.ledger, times(2)).readApproved(CLOSE);
        fixture.assertNoCaptureOrExitReads();
    }

    @Test
    void reconciledOwnershipPublishesAnUnclaimedPositionAndReplaysAfterItsExactExitIsAvailable() throws SQLException {
        var fixture = new Fixture();
        var source = mock(ReconciledEodInventory.Source.class);
        when(source.readApproved(CLOSE)).thenReturn(Optional.of(
                fixture.inventory(List.of(fixture.first.reconciled(), fixture.second.reconciled()))));
        var inventory = new ReconciledEodInventory(source, CALENDAR, CLOCK);
        var second = fixture.second;
        when(fixture.exitStore.boundExitOrder(second.position.position(), second.entry.id(), second.entry.version(), SESSION))
                .thenReturn(Optional.empty(), Optional.of(second.exit));
        var exits = List.of(fixture.lifecycle(fixture.first),
                new GuardedProtectiveExitLifecycle(second.position.entry(), fixture.orders, fixture.session,
                        fixture.approvals, fixture.exitStore, CLOCK, Duration.ofSeconds(10)));

        fixture.both(inventory).run(context -> {
            assertThat(context).hasNotFailed();
            var handoff = context.getBean(GuardedEodCaptureHandoff.class);

            assertEquals(UNVERIFIED, handoff.assess(CLOSE, exits));
            fixture.database.assertCommittedCounts(1, 2, 2);
            assertEquals(1, fixture.database.writerCommits);
            assertEquals(3, fixture.database.readerQueries);

            assertEquals(FLAT_RECONCILED, handoff.assess(CLOSE, exits));
            fixture.database.assertCommittedCounts(1, 2, 2);
            assertEquals(2, fixture.database.headerAttempts);
            assertEquals(4, fixture.database.childWrites);
            assertEquals(6, fixture.database.readerQueries);
        });

        verify(source, times(2)).readApproved(CLOSE);
        verify(fixture.exitStore, times(2))
                .boundExitOrder(second.position.position(), second.entry.id(), second.entry.version(), SESSION);
        verify(fixture.exitStore, times(3)).readGuarded(any());
        verifyNoMoreInteractions(fixture.exitStore);
        verifyNoInteractions(fixture.primary);
    }

    @Test
    void fillForAnotherOwnedEntryHoldsBeforeAnyCaptureOrExitAccess() throws SQLException {
        var fixture = new Fixture();
        var source = mock(ReconciledEodInventory.Source.class);
        var second = fixture.second.reconciled();
        var mismatched = new ReconciledEntry(CLOSE, second.order(), second.reconciledAt(), second.filledUnits(),
                fixture.first.reconciled().fills());
        when(source.readApproved(CLOSE)).thenReturn(Optional.of(
                fixture.inventory(List.of(fixture.first.reconciled(), mismatched))));
        var inventory = new ReconciledEodInventory(source, CALENDAR, CLOCK);

        fixture.both(inventory).run(context -> {
            assertThat(context).hasNotFailed();
            assertEquals(UNVERIFIED, context.getBean(GuardedEodCaptureHandoff.class).assess(CLOSE, fixture.exits()));
        });

        verify(source).readApproved(CLOSE);
        fixture.assertNoCaptureOrExitReads();
    }

    private record OwnedPosition(Position position, OrderRecord entry, OrderId exit, BrokerCorrelationId exitCorrelation) {
        static OwnedPosition of(int id, long units) {
            var instrument = new InstrumentId(new UUID(1, id));
            var entryId = new OrderId(new UUID(2, id));
            var buy = order("entry-" + id, instrument, OrderSide.BUY, units, BUY_PRICE);
            var candidate = new Candidate(ACCOUNT, SESSION, entryId, buy);
            var entry = new OrderRecord(entryId, buy, OrderState.FILLED, Optional.of("broker-buy-" + id),
                    Optional.of(correlation(10 + id)), Optional.empty(),
                    STARTED_AT.minusSeconds(10), STARTED_AT.minusSeconds(5), 4);
            return new OwnedPosition(new Position(new PositionKey(ACCOUNT, instrument, DATE), candidate,
                    new EntryBasis(entry.version(), units)), entry, new OrderId(new UUID(3, id)), correlation(20 + id));
        }

        ReconciledEntry reconciled() {
            long units = position.basis().openedUnits();
            var fill = new BrokerTrade("entry-fill", entry.brokerOrderId().orElseThrow(), Optional.empty(),
                    entry.command().instrumentId(), TradingReadTypes.Side.BUY, TradingReadTypes.Product.INTRADAY,
                    units, BUY_PRICE, entry.updatedAt().minusSeconds(1), Optional.empty());
            return new ReconciledEntry(CLOSE, entry, entry.updatedAt(), units, List.of(fill));
        }

        Snapshot snapshot(Link link, boolean flat) {
            assertEquals(entry, link.entry());
            assertEquals(position.position(), link.position());
            assertEquals(SESSION, link.sessionId());
            assertEquals(exit, link.exitOrderId());
            long units = position.basis().openedUnits();
            var terms = order("exit-" + exit.value(), position.position().instrumentId(), OrderSide.SELL, units, SELL_PRICE);
            var reduction = new Reduction(link.position(), entry.id(), entry.version(), SESSION, units, Status.STOP_LOSS,
                    new Window(DATE, CALENDAR.fingerprint(), MARKET_CLOSE.minusSeconds(20), MARKET_CLOSE.minusSeconds(10)));
            var brokerId = "broker-sell-" + exit.value();
            var attempt = new Attempt(reduction, exitCorrelation, STARTED_AT, flat
                    ? Optional.of(new ConfirmedFills(brokerId, FILLED_AT, List.of(new Fill("trade-" + exit.value(), units,
                            SELL_PRICE, FILLED_AT)))) : Optional.empty());
            return new Snapshot(link, attempt, new OrderRecord(exit, terms, flat ? OrderState.FILLED : OrderState.SUBMITTING,
                    flat ? Optional.of(brokerId) : Optional.empty(), Optional.of(exitCorrelation), Optional.empty(),
                    STARTED_AT, flat ? FILLED_AT : STARTED_AT, 2));
        }
    }

    private static BrokerCorrelationId correlation(int id) {
        return new BrokerCorrelationId("0".repeat(18) + id);
    }

    private static PlaceOrder order(String key, InstrumentId instrument, OrderSide side, long units, BigDecimal price) {
        return new PlaceOrder(key, instrument, side, units, OrderType.LIMIT, OrderProduct.INTRADAY,
                OrderValidity.DAY, Optional.of(price), Optional.empty(), 0, OrderVariety.REGULAR);
    }

    private static final class Fixture {
        final OwnedPosition first = OwnedPosition.of(1, 3);
        final OwnedPosition second = OwnedPosition.of(2, 2);
        final CaptureJdbc database = new CaptureJdbc();
        final DataSource primary = mock(DataSource.class);
        final OrderRepository orders = mock(OrderRepository.class);
        final ExecutionSession session = mock(ExecutionSession.class);
        final AccountApprovals approvals = mock(AccountApprovals.class);
        final GuardedProtectiveExitStore exitStore = mock(GuardedProtectiveExitStore.class);
        final Ledger ledger = mock(Ledger.class);
        AccountEvidence capture = evidence(CAPTURED_AT, List.of(first.position, second.position));
        boolean secondFlat = true;

        Fixture() throws SQLException {
            database.bind(database.reader, true);
            database.bind(database.writer, false);
            when(orders.find(first.entry.id())).thenReturn(Optional.of(first.entry));
            when(orders.find(second.entry.id())).thenReturn(Optional.of(second.entry));
            when(session.executionIdentity()).thenReturn(Optional.of(SESSION));
            when(approvals.approve(any())).thenAnswer(call -> Optional.of(new AccountApproval(
                    call.getArgument(0, AccountRequest.class), CAPTURED_AT, NOW.plusSeconds(10))));
            when(exitStore.readGuarded(any())).thenAnswer(call -> {
                var link = call.getArgument(0, Link.class);
                return Optional.of(first.exit.equals(link.exitOrderId()) ? first.snapshot(link, true)
                        : second.snapshot(link, secondFlat));
            });
            when(ledger.readApproved(CLOSE)).thenAnswer(call -> Optional.of(new ApprovedEodLedgerSource.Snapshot(capture, 2)));
        }

        void assertNoCaptureOrExitReads() {
            database.assertCommittedCounts(0, 0, 0);
            verifyNoInteractions(database.reader, database.writer, primary, orders, approvals, exitStore);
        }

        AccountEvidence evidence(Instant capturedAt, List<Position> positions) {
            return new AccountEvidence(CLOSE, CALENDAR.fingerprint(), capturedAt,
                    Set.of(first.entry.id(), second.entry.id()), positions);
        }

        ApplicationContextRunner context() {
            return new ApplicationContextRunner().withUserConfiguration(EodAccountCaptureConfiguration.class)
                    .withPropertyValues("kite.operator-control.enabled=true")
                    .withBean(JdbcTemplate.class, () -> new JdbcTemplate(primary))
                    .withBean(OrderExecutionProperties.class, () -> new OrderExecutionProperties(false))
                    .withBean(TradingProperties.class, () -> new TradingProperties(TradingMode.PAPER, false, true))
                    .withBean(ReaderPorts.class, () -> new ReaderPorts(database.reader, GRANTS, CALENDAR))
                    .withBean(PublisherPorts.class, () -> new PublisherPorts(database.writer, GRANTS))
                    .withBean(OrderRepository.class, () -> orders)
                    .withBean(ExecutionSession.class, () -> session)
                    .withBean(Clock.class, () -> CLOCK);
        }

        ApplicationContextRunner both() {
            return both(ledger);
        }

        ApplicationContextRunner both(Ledger approvedLedger) {
            return context().withPropertyValues(READER, PUBLISHER)
                    .withBean(FrozenLedgerPort.class, () -> new FrozenLedgerPort(approvedLedger));
        }

        FrozenInventory inventory(List<ReconciledEntry> entries) {
            return new FrozenInventory(CLOSE, CALENDAR.fingerprint(), CAPTURED_AT, 2,
                    List.of(first.position.entry(), second.position.entry()), entries);
        }

        List<GuardedProtectiveExitLifecycle> exits() {
            return List.of(lifecycle(first), lifecycle(second));
        }

        private GuardedProtectiveExitLifecycle lifecycle(OwnedPosition position) {
            return new GuardedProtectiveExitLifecycle(position.position.entry(), position.exit, orders, session,
                    approvals, exitStore, CLOCK, Duration.ofSeconds(10));
        }
    }

    private enum Table {
        HEADER("eod_account_captures", List.of("calendar_fingerprint", "captured_at", "owned_entry_count")),
        OWNED("eod_account_owned_entries", List.of("entry_order_id")),
        POSITION("eod_account_positions", List.of("entry_order_id", "instrument_id", "entry_version", "opened_units",
                "initial_idempotency_key", "initial_quantity", "initial_limit_price", "initial_disclosed_quantity"));

        final String name;
        final List<String> columns;

        Table(String name, List<String> detailColumns) {
            this.name = name;
            var columns = new ArrayList<>(List.of("account_id", "session_id", "trading_date"));
            columns.addAll(detailColumns);
            this.columns = List.copyOf(columns);
        }
    }

    /** Statements only expose writer rows to the reader after the writer's JDBC commit. */
    private static final class CaptureJdbc {
        final DataSource reader = mock(DataSource.class);
        final DataSource writer = mock(DataSource.class);
        final Map<Table, List<Map<String, Object>>> pending = new EnumMap<>(Table.class);
        final Map<Table, List<Map<String, Object>>> committed = new EnumMap<>(Table.class);
        boolean omitPositionOnReadback;
        int writerCommits;
        int writerRollbacks;
        int headerAttempts;
        int childWrites;
        int readerQueries;

        void bind(DataSource dataSource, boolean readOnly) throws SQLException {
            var connection = mock(Connection.class);
            when(dataSource.getConnection()).thenReturn(connection);
            when(connection.getAutoCommit()).thenReturn(true);
            when(connection.getTransactionIsolation()).thenReturn(Connection.TRANSACTION_READ_COMMITTED);
            when(connection.createStatement()).thenReturn(mock(Statement.class));
            when(connection.prepareStatement(anyString())).thenAnswer(call -> statement(call.getArgument(0), readOnly));
            if (!readOnly) {
                doAnswer(call -> {
                    pending.forEach((table, rows) -> committed.put(table, List.copyOf(rows)));
                    pending.clear();
                    writerCommits++;
                    return null;
                }).when(connection).commit();
                doAnswer(call -> {
                    pending.clear();
                    writerRollbacks++;
                    return null;
                }).when(connection).rollback();
            }
        }

        void assertCommittedCounts(int headers, int owned, int positions) {
            assertEquals(headers, committed.getOrDefault(Table.HEADER, List.of()).size());
            assertEquals(owned, committed.getOrDefault(Table.OWNED, List.of()).size());
            assertEquals(positions, committed.getOrDefault(Table.POSITION, List.of()).size());
        }

        private PreparedStatement statement(String rawSql, boolean readOnly) {
            var sql = rawSql.strip().replaceAll("\\s+", " ");
            var args = new HashMap<Integer, Object>();
            return mock(PreparedStatement.class, call -> {
                var method = call.getMethod().getName();
                if (method.startsWith("set") && call.getArguments().length >= 2) {
                    args.put(call.getArgument(0, Integer.class), call.getArgument(1));
                    return null;
                }
                return switch (method) {
                    case "executeQuery" -> query(sql, args, readOnly);
                    case "executeUpdate" -> insert(sql, args, readOnly);
                    default -> org.mockito.Answers.RETURNS_DEFAULTS.answer(call);
                };
            });
        }

        private ResultSet query(String sql, Map<Integer, Object> args, boolean readOnly) {
            if (sql.startsWith("/* EOD_CAPTURE_")) {
                if (sql.startsWith("/* EOD_CAPTURE_RUNTIME_TARGET */")) {
                    assertEquals(Map.of(1, GRANTS.database(), 2, GRANTS.port(),
                            3, readOnly ? GRANTS.reader() : GRANTS.publisher(), 4, readOnly), args);
                } else {
                    assertTrue(sql.startsWith("/* EOD_CAPTURE_RUNTIME_SCHEMA */")
                            || sql.startsWith("/* EOD_CAPTURE_PRIVILEGES */"), sql);
                    assertEquals(Map.of(1, GRANTS.owner(), 2, GRANTS.publisher(), 3, GRANTS.reader()), args);
                }
                return rows(List.of(Map.of("1", true)));
            }
            assertScope(args);
            assertEquals(3, args.size());
            for (var table : Table.values()) {
                if (sql.startsWith("SELECT " + String.join(", ", table.columns) + " FROM trading." + table.name + " ")) {
                    assertTrue(sql.contains("WHERE account_id=? AND session_id=? AND trading_date=?"));
                    if (readOnly) readerQueries++;
                    var found = committed.getOrDefault(table, List.of());
                    if (readOnly && omitPositionOnReadback && table == Table.POSITION) {
                        found = found.stream().limit(1).toList();
                    }
                    return rows(found);
                }
            }
            throw new AssertionError("Unexpected V26 read: " + sql);
        }

        private int insert(String sql, Map<Integer, Object> args, boolean readOnly) {
            assertFalse(readOnly);
            assertScope(args);
            for (var table : Table.values()) {
                if (sql.startsWith("INSERT INTO trading." + table.name + " (" + String.join(", ", table.columns) + ") ")) {
                    assertEquals(table.columns.size(), args.size());
                    if (table == Table.HEADER) {
                        assertTrue(sql.endsWith("ON CONFLICT (account_id, session_id, trading_date) DO NOTHING"));
                        headerAttempts++;
                        if (committed.containsKey(table)) return 0;
                    } else {
                        childWrites++;
                    }
                    var row = new HashMap<String, Object>();
                    for (int i = 0; i < table.columns.size(); i++) row.put(table.columns.get(i), args.get(i + 1));
                    pending.computeIfAbsent(table, ignored -> new ArrayList<>()).add(Map.copyOf(row));
                    return 1;
                }
            }
            throw new AssertionError("Unexpected V26 write: " + sql);
        }

        private static void assertScope(Map<Integer, Object> args) {
            assertEquals(ACCOUNT, args.get(1));
            assertEquals(SESSION, args.get(2));
            assertEquals(DATE, args.get(3));
        }

        private static ResultSet rows(List<Map<String, Object>> rows) {
            var iterator = rows.iterator();
            var current = new HashMap<String, Object>();
            return mock(ResultSet.class, call -> switch (call.getMethod().getName()) {
                case "next" -> {
                    if (!iterator.hasNext()) yield false;
                    current.clear();
                    current.putAll(iterator.next());
                    yield true;
                }
                case "getObject", "getString", "getBigDecimal" -> current.get(String.valueOf((Object) call.getArgument(0)));
                default -> org.mockito.Answers.RETURNS_DEFAULTS.answer(call);
            });
        }
    }
}
