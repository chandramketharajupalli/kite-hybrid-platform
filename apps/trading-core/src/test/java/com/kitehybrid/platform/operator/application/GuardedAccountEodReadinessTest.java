package com.kitehybrid.platform.operator.application;

import com.kitehybrid.platform.historical.domain.TradingCalendar;
import com.kitehybrid.platform.operator.application.CandidateOrderLifecycle.Candidate;
import com.kitehybrid.platform.operator.application.GuardedAccountEodReadiness.CloseScope;
import com.kitehybrid.platform.operator.application.GuardedAccountEodReadiness.EntryBasis;
import com.kitehybrid.platform.operator.application.GuardedAccountEodReadiness.Roster;
import com.kitehybrid.platform.operator.application.GuardedAccountEodReadiness.RosterSource;
import com.kitehybrid.platform.operator.application.GuardedProtectiveExitLifecycle.EodReadiness;
import com.kitehybrid.platform.order.domain.command.OrderProduct;
import com.kitehybrid.platform.order.domain.command.OrderSide;
import com.kitehybrid.platform.order.domain.command.OrderType;
import com.kitehybrid.platform.order.domain.command.OrderValidity;
import com.kitehybrid.platform.order.domain.command.OrderVariety;
import com.kitehybrid.platform.order.domain.command.PlaceOrder;
import com.kitehybrid.platform.shared.domain.Identifiers.InstrumentId;
import com.kitehybrid.platform.shared.domain.Identifiers.OrderId;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class GuardedAccountEodReadinessTest {
    private static final LocalDate DATE = LocalDate.of(2026, 12, 18);
    private static final Instant CLOSE = Instant.parse("2026-12-18T10:00:00Z");
    private static final Instant NOW = CLOSE.plusSeconds(1);
    private static final TradingCalendar CALENDAR = new TradingCalendar("account-eod-fixture", "mock NSE schedule",
            Map.of(DATE, new TradingCalendar.Day(TradingCalendar.Status.EXPECTED_SESSION,
                    List.of(new TradingCalendar.Session(LocalTime.of(9, 15), LocalTime.of(15, 30))))));
    private static final UUID ACCOUNT = new UUID(0, 1);
    private static final UUID SESSION = new UUID(0, 2);
    private static final CloseScope SCOPE = new CloseScope(ACCOUNT, SESSION, DATE);
    private static final Candidate FIRST = candidate(ACCOUNT, SESSION, 3, 4);
    private static final Candidate SECOND = candidate(ACCOUNT, SESSION, 5, 6);
    private static final EntryBasis FIRST_BASIS = new EntryBasis(7, 3);
    private static final EntryBasis SECOND_BASIS = new EntryBasis(8, 2);

    @Test
    void beforeCloseDoesNotReadTheRosterOrThePositions() {
        var source = mock(RosterSource.class);
        var position = mock(GuardedProtectiveExitLifecycle.class);
        var readiness = new GuardedAccountEodReadiness(Clock.fixed(CLOSE.minusNanos(1), ZoneOffset.UTC), source);

        assertEquals(EodReadiness.BEFORE_CLOSE, readiness.assess(SCOPE, CALENDAR, List.of(position)));
        verifyNoInteractions(source, position);
    }

    @Test
    void unavailableOrInvalidCloseRosterKeepsReadinessUnverified() {
        var position = mock(GuardedProtectiveExitLifecycle.class);
        var positions = List.of(position);

        assertEquals(EodReadiness.UNVERIFIED, afterClose(scope -> Optional.empty()).assess(SCOPE, CALENDAR, positions));
        var unavailable = afterClose(scope -> { throw new IllegalStateException("Mock roster unavailable"); });
        assertEquals(EodReadiness.UNVERIFIED, unavailable.assess(SCOPE, CALENDAR, positions));

        var entries = Map.of(FIRST, FIRST_BASIS);
        for (var invalid : List.of(
                new Roster(SCOPE, CALENDAR.fingerprint(), CLOSE.minusNanos(1), entries),
                new Roster(SCOPE, CALENDAR.fingerprint(), NOW.plusNanos(1), entries),
                new Roster(new CloseScope(ACCOUNT, SESSION, DATE.minusDays(1)), CALENDAR.fingerprint(), CLOSE, entries),
                new Roster(new CloseScope(new UUID(0, 7), SESSION, DATE), CALENDAR.fingerprint(), CLOSE, entries),
                new Roster(new CloseScope(ACCOUNT, new UUID(0, 7), DATE), CALENDAR.fingerprint(), CLOSE, entries),
                new Roster(SCOPE, "0".repeat(64), CLOSE, entries),
                roster())) {
            assertEquals(EodReadiness.UNVERIFIED, assess(invalid, positions));
        }
        verifyNoInteractions(position);
    }

    @Test
    void omittedExtraOrSubstitutedPositionCannotClearTheAuthoritativeRoster() {
        var first = lifecycle(FIRST, EodReadiness.FLAT_RECONCILED);
        var second = lifecycle(SECOND, EodReadiness.FLAT_RECONCILED);
        var substitution = lifecycle(candidate(ACCOUNT, SESSION, 7, 6), EodReadiness.FLAT_RECONCILED);

        assertEquals(EodReadiness.UNVERIFIED, assess(roster(FIRST, SECOND), List.of(first)));
        assertEquals(EodReadiness.UNVERIFIED, assess(roster(FIRST), List.of(first, second)));
        assertEquals(EodReadiness.UNVERIFIED, assess(roster(FIRST, SECOND), List.of(first, substitution)));
        verify(first, never()).eodReadiness(any(), any(), anyLong(), anyLong());
    }

    @Test
    void duplicateAndForeignIdentitiesCannotClearTheClose() {
        var first = lifecycle(FIRST, EodReadiness.FLAT_RECONCILED);
        var second = lifecycle(SECOND, EodReadiness.FLAT_RECONCILED);
        assertEquals(EodReadiness.UNVERIFIED, assess(roster(FIRST, SECOND), List.of(first, second, first)));

        for (var invalid : List.of(candidate(ACCOUNT, SESSION, 7, 4), candidate(ACCOUNT, SESSION, 3, 7),
                candidate(new UUID(0, 8), SESSION, 7, 8), candidate(ACCOUNT, new UUID(0, 8), 7, 8))) {
            assertEquals(EodReadiness.UNVERIFIED,
                    assess(roster(FIRST, invalid), List.of(first, lifecycle(invalid, EodReadiness.FLAT_RECONCILED))));
        }
        verify(first, never()).eodReadiness(any(), any(), anyLong(), anyLong());
    }

    @Test
    void unavailablePositionEvidenceKeepsAnOtherwiseExactRosterUnverified() {
        var first = lifecycle(FIRST, EodReadiness.FLAT_RECONCILED);
        var second = lifecycle(SECOND, EodReadiness.UNVERIFIED);

        assertEquals(EodReadiness.UNVERIFIED, assess(roster(FIRST, SECOND), List.of(first, second)));
    }

    @Test
    void readsTheExactRosterOnceAndClearsWhenEveryPositionIsReconciledFlat() {
        var source = mock(RosterSource.class);
        when(source.read(SCOPE)).thenReturn(Optional.of(roster(FIRST, SECOND)));
        var first = lifecycle(FIRST, EodReadiness.FLAT_RECONCILED);
        var second = lifecycle(SECOND, EodReadiness.FLAT_RECONCILED);

        assertEquals(EodReadiness.FLAT_RECONCILED, afterClose(source).assess(SCOPE, CALENDAR, List.of(second, first)));
        verify(source).read(SCOPE);
        verifyNoMoreInteractions(source);
        verify(first).eodReadiness(DATE, CALENDAR, FIRST_BASIS.entryVersion(), FIRST_BASIS.openedUnits());
        verify(second).eodReadiness(DATE, CALENDAR, SECOND_BASIS.entryVersion(), SECOND_BASIS.openedUnits());
    }

    private static GuardedAccountEodReadiness afterClose(RosterSource source) {
        return new GuardedAccountEodReadiness(Clock.fixed(NOW, ZoneOffset.UTC), source);
    }

    private static Roster roster(Candidate... entries) {
        var basis = new HashMap<Candidate, EntryBasis>();
        for (var entry : entries) {
            basis.put(entry, basisFor(entry));
        }
        return new Roster(SCOPE, CALENDAR.fingerprint(), CLOSE, basis);
    }

    private static EodReadiness assess(Roster roster, List<GuardedProtectiveExitLifecycle> positions) {
        return afterClose(scope -> Optional.of(roster)).assess(SCOPE, CALENDAR, positions);
    }

    private static GuardedProtectiveExitLifecycle lifecycle(Candidate candidate, EodReadiness readiness) {
        var lifecycle = mock(GuardedProtectiveExitLifecycle.class);
        when(lifecycle.candidate()).thenReturn(candidate);
        var basis = basisFor(candidate);
        when(lifecycle.eodReadiness(DATE, CALENDAR, basis.entryVersion(), basis.openedUnits())).thenReturn(readiness);
        return lifecycle;
    }

    private static EntryBasis basisFor(Candidate candidate) {
        return SECOND.equals(candidate) ? SECOND_BASIS : FIRST_BASIS;
    }

    private static Candidate candidate(UUID account, UUID session, long order, long instrument) {
        var terms = new PlaceOrder("account-eod-entry-" + order, new InstrumentId(new UUID(0, instrument)),
                OrderSide.BUY, 3, OrderType.LIMIT, OrderProduct.INTRADAY, OrderValidity.DAY,
                Optional.of(new BigDecimal("100.00")), Optional.empty(), 0, OrderVariety.REGULAR);
        return new Candidate(account, session, new OrderId(new UUID(0, order)), terms);
    }
}
