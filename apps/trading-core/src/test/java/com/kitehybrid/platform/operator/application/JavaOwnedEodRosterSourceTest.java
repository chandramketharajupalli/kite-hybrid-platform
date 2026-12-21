package com.kitehybrid.platform.operator.application;

import com.kitehybrid.platform.historical.domain.TradingCalendar;
import com.kitehybrid.platform.operator.application.CandidateOrderLifecycle.Candidate;
import com.kitehybrid.platform.operator.application.GuardedAccountEodReadiness.CloseScope;
import com.kitehybrid.platform.operator.application.GuardedAccountEodReadiness.EntryBasis;
import com.kitehybrid.platform.operator.application.GuardedAccountEodReadiness.Roster;
import com.kitehybrid.platform.operator.application.GuardedProtectiveExitLifecycle.EodReadiness;
import com.kitehybrid.platform.operator.application.IntradayProtectiveExitService.PositionKey;
import com.kitehybrid.platform.operator.application.JavaOwnedEodRosterSource.AccountEvidence;
import com.kitehybrid.platform.operator.application.JavaOwnedEodRosterSource.EvidenceSource;
import com.kitehybrid.platform.operator.application.JavaOwnedEodRosterSource.Position;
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
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class JavaOwnedEodRosterSourceTest {
    private static final LocalDate DATE = LocalDate.of(2026, 12, 18);
    private static final Instant ENTRY_AT = Instant.parse("2026-12-18T04:30:00Z");
    private static final Instant CLOSE = Instant.parse("2026-12-18T10:00:00Z");
    private static final Instant CAPTURED_AT = CLOSE.plusSeconds(1);
    private static final Instant NOW = CLOSE.plusSeconds(2);
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
    private static final TradingCalendar CALENDAR = new TradingCalendar("owned-roster-fixture", "mock NSE schedule",
            Map.of(DATE, new TradingCalendar.Day(TradingCalendar.Status.EXPECTED_SESSION,
                    List.of(new TradingCalendar.Session(LocalTime.of(9, 15), LocalTime.of(15, 30))))));
    private static final UUID ACCOUNT = new UUID(0, 1);
    private static final UUID SESSION = new UUID(0, 2);
    private static final UUID FOREIGN = new UUID(0, 3);
    private static final CloseScope SCOPE = new CloseScope(ACCOUNT, SESSION, DATE);
    private static final Candidate FIRST = candidate(4, 5, 3);
    private static final Candidate SECOND = candidate(6, 7, 5);
    private static final EntryBasis FIRST_BASIS = new EntryBasis(8, 3);
    private static final EntryBasis SECOND_BASIS = new EntryBasis(12, 2);
    private static final Position FIRST_POSITION = position(FIRST, FIRST_BASIS);
    private static final Position SECOND_POSITION = position(SECOND, SECOND_BASIS);
    private static final Set<OrderId> OWNED = Set.of(FIRST.orderId(), SECOND.orderId());
    private static final List<Position> POSITIONS = List.of(FIRST_POSITION, SECOND_POSITION);
    private static final OrderRecord FIRST_ORDER = order(FIRST, FIRST.initialTerms(), OrderState.FILLED, 8);
    private static final OrderRecord SECOND_ORDER = order(SECOND,
            terms(SECOND.initialTerms().idempotencyKey(), SECOND.initialTerms().instrumentId(), 4, "102.00"),
            OrderState.CANCELLED, 12);

    @Test
    void exactCaptureSuppliesBothCommittedEntriesToReadiness() {
        var fixture = new Fixture();
        var source = fixture.source();
        assertEquals(Optional.of(new Roster(SCOPE, CALENDAR.fingerprint(), CAPTURED_AT,
                Map.of(FIRST, FIRST_BASIS, SECOND, SECOND_BASIS))), source.read(SCOPE));

        var first = lifecycle(FIRST, FIRST_BASIS);
        var second = lifecycle(SECOND, SECOND_BASIS);
        var readiness = new GuardedAccountEodReadiness(CLOCK, source);
        assertEquals(EodReadiness.FLAT_RECONCILED, readiness.assess(SCOPE, CALENDAR, List.of(first, second)));
        assertEquals(EodReadiness.UNVERIFIED, readiness.assess(SCOPE, CALENDAR, List.of(first)));

        verify(fixture.evidence, times(3)).read(SCOPE);
        verify(fixture.orders, times(3)).find(FIRST.orderId());
        verify(fixture.orders, times(3)).find(SECOND.orderId());
        verifyNoMoreInteractions(fixture.evidence, fixture.orders);
    }

    @Test
    void captureMustMatchTheAccountSessionDateCalendarAndCloseTime() {
        var fixture = new Fixture();
        var fingerprint = CALENDAR.fingerprint();
        for (var invalid : List.of(
                new AccountEvidence(new CloseScope(FOREIGN, SESSION, DATE), fingerprint, CAPTURED_AT, OWNED, POSITIONS),
                new AccountEvidence(new CloseScope(ACCOUNT, FOREIGN, DATE), fingerprint, CAPTURED_AT, OWNED, POSITIONS),
                new AccountEvidence(new CloseScope(ACCOUNT, SESSION, DATE.minusDays(1)), fingerprint, CAPTURED_AT, OWNED, POSITIONS),
                new AccountEvidence(SCOPE, "0".repeat(64), CAPTURED_AT, OWNED, POSITIONS),
                new AccountEvidence(SCOPE, fingerprint, CLOSE.minusNanos(1), OWNED, POSITIONS),
                new AccountEvidence(SCOPE, fingerprint, NOW.plusNanos(1), OWNED, POSITIONS))) {
            fixture.setCapture(invalid);
            assertTrue(fixture.source().read(SCOPE).isEmpty());
        }
        assertTrue(fixture.source().read(new CloseScope(ACCOUNT, SESSION, DATE.plusDays(1))).isEmpty());
        verifyNoInteractions(fixture.orders);
    }

    @Test
    void absentCaptureOrMissingPositionCannotClearTheAccount() {
        var fixture = new Fixture();
        when(fixture.evidence.read(SCOPE)).thenReturn(Optional.empty());
        assertTrue(fixture.source().read(SCOPE).isEmpty());

        fixture.setCapture(capture(OWNED, List.of(FIRST_POSITION)));
        var readiness = new GuardedAccountEodReadiness(CLOCK, fixture.source());
        assertEquals(EodReadiness.UNVERIFIED, readiness.assess(SCOPE, CALENDAR,
                List.of(lifecycle(FIRST, FIRST_BASIS), lifecycle(SECOND, SECOND_BASIS))));

        fixture.setCapture(capture(Set.of(FIRST.orderId()), POSITIONS));
        assertTrue(fixture.source().read(SCOPE).isEmpty());
    }

    @Test
    void extraDuplicateOrForeignPositionRowsCannotSupplyTheRoster() {
        var fixture = new Fixture();
        var foreignEntry = new Candidate(FOREIGN, SESSION, SECOND.orderId(), SECOND.initialTerms());
        var foreignSession = new Candidate(ACCOUNT, FOREIGN, SECOND.orderId(), SECOND.initialTerms());
        var instrument = SECOND.initialTerms().instrumentId();
        for (var invalid : List.of(
                FIRST_POSITION,
                position(candidate(9, 10, 2), SECOND_BASIS),
                position(foreignEntry, SECOND_BASIS),
                position(foreignSession, SECOND_BASIS),
                new Position(new PositionKey(FOREIGN, instrument, DATE), SECOND, SECOND_BASIS),
                new Position(new PositionKey(ACCOUNT, instrument, DATE.minusDays(1)), SECOND, SECOND_BASIS),
                new Position(new PositionKey(ACCOUNT, FIRST.initialTerms().instrumentId(), DATE), SECOND, SECOND_BASIS))) {
            fixture.setCapture(capture(OWNED, List.of(FIRST_POSITION, invalid)));
            assertTrue(fixture.source().read(SCOPE).isEmpty());
        }
        var sameInstrument = candidate(11, 5, 2);
        fixture.setCapture(capture(Set.of(FIRST.orderId(), sameInstrument.orderId()),
                List.of(FIRST_POSITION, position(sameInstrument, SECOND_BASIS))));
        when(fixture.orders.find(sameInstrument.orderId())).thenReturn(Optional.of(
                order(sameInstrument, sameInstrument.initialTerms(), OrderState.FILLED, SECOND_BASIS.entryVersion())));
        assertTrue(fixture.source().read(SCOPE).isEmpty());
    }

    @Test
    void unavailableOrDifferentCommittedEntryKeepsTheRosterUnverified() {
        var fixture = new Fixture();
        when(fixture.orders.find(SECOND.orderId())).thenReturn(Optional.empty());
        assertTrue(fixture.source().read(SCOPE).isEmpty());

        var alteredKey = terms("different-entry-key", SECOND.initialTerms().instrumentId(), 4, "102.00");
        var duplicateBrokerOrder = new OrderRecord(SECOND.orderId(), SECOND_ORDER.command(), SECOND_ORDER.state(),
                FIRST_ORDER.brokerOrderId(), SECOND_ORDER.brokerCorrelationId(), Optional.empty(),
                ENTRY_AT, ENTRY_AT.plusSeconds(1), SECOND_BASIS.entryVersion());
        var unsettledAtCapture = new OrderRecord(SECOND.orderId(), SECOND_ORDER.command(), SECOND_ORDER.state(),
                SECOND_ORDER.brokerOrderId(), SECOND_ORDER.brokerCorrelationId(), Optional.empty(),
                ENTRY_AT, NOW, SECOND_BASIS.entryVersion());
        for (var invalid : List.of(
                FIRST_ORDER,
                duplicateBrokerOrder,
                unsettledAtCapture,
                order(SECOND, alteredKey, OrderState.CANCELLED, SECOND_BASIS.entryVersion()),
                order(SECOND, SECOND_ORDER.command(), OrderState.CANCELLED, SECOND_BASIS.entryVersion() + 1),
                order(SECOND, SECOND_ORDER.command(), OrderState.PARTIALLY_FILLED, SECOND_BASIS.entryVersion()))) {
            when(fixture.orders.find(SECOND.orderId())).thenReturn(Optional.of(invalid));
            assertTrue(fixture.source().read(SCOPE).isEmpty());
        }
    }

    @Test
    void capturedUnitsMustAgreeWithTheCommittedEntryQuantityAndSettlement() {
        var fixture = new Fixture();
        fixture.setCapture(capture(OWNED, List.of(
                position(FIRST, new EntryBasis(FIRST_BASIS.entryVersion(), 2)), SECOND_POSITION)));
        assertTrue(fixture.source().read(SCOPE).isEmpty());

        fixture.setCapture(capture(OWNED, List.of(
                FIRST_POSITION, position(SECOND, new EntryBasis(SECOND_BASIS.entryVersion(), 5)))));
        assertTrue(fixture.source().read(SCOPE).isEmpty());
    }

    @Test
    void absentOrChangingExecutionSessionKeepsTheRosterUnverified() {
        var fixture = new Fixture();
        when(fixture.session.executionIdentity()).thenReturn(Optional.empty());
        assertTrue(fixture.source().read(SCOPE).isEmpty());
        verifyNoInteractions(fixture.evidence, fixture.orders);

        when(fixture.session.executionIdentity()).thenReturn(Optional.of(SESSION), Optional.of(FOREIGN));
        assertTrue(fixture.source().read(SCOPE).isEmpty());
        verify(fixture.evidence).read(SCOPE);
    }

    private static AccountEvidence capture(Set<OrderId> owned, List<Position> positions) {
        return new AccountEvidence(SCOPE, CALENDAR.fingerprint(), CAPTURED_AT, owned, positions);
    }

    private static Position position(Candidate candidate, EntryBasis basis) {
        return new Position(new PositionKey(ACCOUNT, candidate.initialTerms().instrumentId(), DATE), candidate, basis);
    }

    private static GuardedProtectiveExitLifecycle lifecycle(Candidate candidate, EntryBasis basis) {
        var lifecycle = mock(GuardedProtectiveExitLifecycle.class);
        when(lifecycle.candidate()).thenReturn(candidate);
        when(lifecycle.eodReadiness(DATE, CALENDAR, basis.entryVersion(), basis.openedUnits()))
                .thenReturn(EodReadiness.FLAT_RECONCILED);
        return lifecycle;
    }

    private static Candidate candidate(long order, long instrument, long quantity) {
        return new Candidate(ACCOUNT, SESSION, new OrderId(new UUID(0, order)),
                terms("roster-entry-" + order, new InstrumentId(new UUID(0, instrument)), quantity, "100.00"));
    }

    private static PlaceOrder terms(String key, InstrumentId instrument, long quantity, String price) {
        return new PlaceOrder(key, instrument, OrderSide.BUY, quantity, OrderType.LIMIT, OrderProduct.INTRADAY,
                OrderValidity.DAY, Optional.of(new BigDecimal(price)), Optional.empty(), 0, OrderVariety.REGULAR);
    }

    private static OrderRecord order(Candidate candidate, PlaceOrder terms, OrderState state, long version) {
        var orderNumber = candidate.orderId().value().getLeastSignificantBits();
        return new OrderRecord(candidate.orderId(), terms, state, Optional.of("mock-entry-" + orderNumber),
                Optional.of(new BrokerCorrelationId("%020x".formatted(orderNumber))),
                Optional.empty(), ENTRY_AT, ENTRY_AT.plusSeconds(1), version);
    }

    private static final class Fixture {
        private final EvidenceSource evidence = mock(EvidenceSource.class);
        private final OrderRepository orders = mock(OrderRepository.class);
        private final ExecutionSession session = mock(ExecutionSession.class);

        private Fixture() {
            setCapture(capture(OWNED, POSITIONS));
            when(orders.find(FIRST.orderId())).thenReturn(Optional.of(FIRST_ORDER));
            when(orders.find(SECOND.orderId())).thenReturn(Optional.of(SECOND_ORDER));
            when(session.executionIdentity()).thenReturn(Optional.of(SESSION));
        }

        private void setCapture(AccountEvidence snapshot) {
            when(evidence.read(SCOPE)).thenReturn(Optional.of(snapshot));
        }

        private JavaOwnedEodRosterSource source() {
            return new JavaOwnedEodRosterSource(evidence, orders, session, CALENDAR, CLOCK);
        }
    }
}
