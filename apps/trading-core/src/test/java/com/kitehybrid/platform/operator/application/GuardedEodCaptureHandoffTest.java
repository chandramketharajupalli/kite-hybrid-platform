package com.kitehybrid.platform.operator.application;

import com.kitehybrid.platform.historical.domain.TradingCalendar;
import com.kitehybrid.platform.operator.application.CandidateOrderLifecycle.Candidate;
import com.kitehybrid.platform.operator.application.GuardedAccountEodReadiness.CloseScope;
import com.kitehybrid.platform.operator.application.GuardedAccountEodReadiness.EntryBasis;
import com.kitehybrid.platform.operator.application.GuardedEodCaptureHandoff.Publication;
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
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class GuardedEodCaptureHandoffTest {
    private static final LocalDate DATE = LocalDate.of(2026, 12, 18);
    private static final Instant CLOSE = Instant.parse("2026-12-18T10:00:00Z");
    private static final Instant OPEN = Instant.parse("2026-12-18T03:45:00Z");
    private static final Instant CAPTURED_AT = CLOSE.plusSeconds(1);
    private static final Instant NOW = CAPTURED_AT.plusSeconds(1);
    private static final TradingCalendar CALENDAR = new TradingCalendar("handoff-fixture", "mock NSE schedule",
            Map.of(DATE, new TradingCalendar.Day(TradingCalendar.Status.EXPECTED_SESSION,
                    List.of(new TradingCalendar.Session(LocalTime.of(9, 15), LocalTime.of(15, 30))))));
    private static final CloseScope SCOPE = new CloseScope(new UUID(0, 1), new UUID(0, 2), DATE);
    private static final CloseScope FOREIGN = new CloseScope(new UUID(0, 5), SCOPE.sessionId(), DATE);
    private static final Candidate ENTRY = new Candidate(SCOPE.accountId(), SCOPE.sessionId(),
            new OrderId(new UUID(0, 3)), new PlaceOrder("handoff-entry", new InstrumentId(new UUID(0, 4)),
                    OrderSide.BUY, 3, OrderType.LIMIT, OrderProduct.INTRADAY, OrderValidity.DAY,
                    Optional.of(new BigDecimal("100")), Optional.empty(), 0, OrderVariety.REGULAR));
    private static final EntryBasis BASIS = new EntryBasis(7, 3);
    private static final PositionKey POSITION = new PositionKey(SCOPE.accountId(), ENTRY.initialTerms().instrumentId(), DATE);
    private static final AccountEvidence CAPTURE = capture(SCOPE, CAPTURED_AT, BASIS);

    @Test
    void beforeCloseNeverReadsLedgerOrPublishes() {
        var fixture = new Fixture();
        var handoff = fixture.handoff(CLOSE.minusNanos(1));

        assertEquals(EodReadiness.BEFORE_CLOSE, handoff.assess(SCOPE, List.of(fixture.exit)));
        verifyNoInteractions(fixture.frozenLedger, fixture.durableEvidence, fixture.publication, fixture.orders, fixture.exit);
    }

    @Test
    void missingOrWrongScopedEvidenceNeverPublishes() {
        var fixture = new Fixture();
        when(fixture.frozenLedger.read(SCOPE)).thenReturn(Optional.empty(),
                Optional.of(capture(FOREIGN, CAPTURED_AT, BASIS)));

        assertEquals(EodReadiness.UNVERIFIED, fixture.assess());
        assertEquals(EodReadiness.UNVERIFIED, fixture.assess());
        verifyNoInteractions(fixture.durableEvidence, fixture.publication, fixture.orders, fixture.exit);
    }

    @Test
    void wrongCommittedVersionNeverPublishes() {
        var fixture = new Fixture();
        when(fixture.frozenLedger.read(SCOPE)).thenReturn(Optional.of(
                capture(SCOPE, CAPTURED_AT, new EntryBasis(BASIS.entryVersion() - 1, BASIS.openedUnits()))));

        assertEquals(EodReadiness.UNVERIFIED, fixture.assess());
        verify(fixture.orders).find(ENTRY.orderId());
        verifyNoInteractions(fixture.durableEvidence, fixture.publication, fixture.exit);
    }

    @Test
    void rejectedOrUnavailablePublicationCannotReuseAnOlderDurableCapture() {
        var fixture = new Fixture();
        when(fixture.publication.publish(SCOPE, CAPTURE)).thenReturn(false)
                .thenThrow(new IllegalStateException("Mock publication unavailable"));

        assertEquals(EodReadiness.UNVERIFIED, fixture.assess());
        assertEquals(EodReadiness.UNVERIFIED, fixture.assess());
        verifyNoInteractions(fixture.durableEvidence, fixture.exit);
    }

    @Test
    void verifiedButDifferentDurableCaptureDoesNotClearReadiness() {
        var fixture = new Fixture();
        when(fixture.publication.publish(SCOPE, CAPTURE)).thenReturn(true);
        when(fixture.durableEvidence.read(SCOPE)).thenReturn(Optional.of(capture(SCOPE, NOW, BASIS)));

        assertEquals(EodReadiness.UNVERIFIED, fixture.assess());
        verify(fixture.durableEvidence).read(SCOPE);
        verifyNoInteractions(fixture.exit);
    }

    @Test
    void durableReadinessFollowsPublicationAndTheExactPositionAssessment() {
        var fixture = new Fixture();
        when(fixture.publication.publish(SCOPE, CAPTURE)).thenReturn(true);
        when(fixture.exit.candidate()).thenReturn(ENTRY);
        when(fixture.exit.eodReadiness(DATE, CALENDAR, BASIS.entryVersion(), BASIS.openedUnits()))
                .thenReturn(EodReadiness.EXPOSURE_REMAINS);

        assertEquals(EodReadiness.EXPOSURE_REMAINS, fixture.assess());
        var order = inOrder(fixture.frozenLedger, fixture.orders, fixture.publication, fixture.durableEvidence, fixture.exit);
        order.verify(fixture.frozenLedger).read(SCOPE);
        order.verify(fixture.orders).find(ENTRY.orderId());
        order.verify(fixture.publication).publish(SCOPE, CAPTURE);
        order.verify(fixture.durableEvidence).read(SCOPE);
        order.verify(fixture.orders).find(ENTRY.orderId());
        order.verify(fixture.exit, atLeastOnce()).candidate();
        order.verify(fixture.exit).eodReadiness(DATE, CALENDAR, BASIS.entryVersion(), BASIS.openedUnits());
        verifyNoMoreInteractions(fixture.frozenLedger, fixture.orders, fixture.publication, fixture.durableEvidence, fixture.exit);
    }

    private static AccountEvidence capture(CloseScope scope, Instant at, EntryBasis basis) {
        return new AccountEvidence(scope, CALENDAR.fingerprint(), at, Set.of(ENTRY.orderId()),
                List.of(new Position(POSITION, ENTRY, basis)));
    }

    private static final class Fixture {
        private final EvidenceSource frozenLedger = mock(EvidenceSource.class);
        private final EvidenceSource durableEvidence = mock(EvidenceSource.class);
        private final Publication publication = mock(Publication.class);
        private final OrderRepository orders = mock(OrderRepository.class);
        private final ExecutionSession session = mock(ExecutionSession.class);
        private final GuardedProtectiveExitLifecycle exit = mock(GuardedProtectiveExitLifecycle.class);

        private Fixture() {
            when(frozenLedger.read(SCOPE)).thenReturn(Optional.of(CAPTURE));
            when(durableEvidence.read(SCOPE)).thenReturn(Optional.of(CAPTURE));
            when(orders.find(ENTRY.orderId())).thenReturn(Optional.of(new OrderRecord(ENTRY.orderId(),
                    ENTRY.initialTerms(), OrderState.FILLED, Optional.of("mock-handoff-order"),
                    Optional.of(new BrokerCorrelationId("00000000000000000001")), Optional.empty(), OPEN, OPEN.plusSeconds(1),
                    BASIS.entryVersion())));
            when(session.executionIdentity()).thenReturn(Optional.of(SCOPE.sessionId()));
        }

        private GuardedEodCaptureHandoff handoff(Instant now) {
            var clock = Clock.fixed(now, ZoneOffset.UTC);
            var roster = new JavaOwnedEodRosterSource(durableEvidence, orders, session, CALENDAR, clock);
            return new GuardedEodCaptureHandoff(frozenLedger, publication, roster, CALENDAR, clock);
        }

        private EodReadiness assess() {
            return handoff(NOW).assess(SCOPE, List.of(exit));
        }
    }
}
