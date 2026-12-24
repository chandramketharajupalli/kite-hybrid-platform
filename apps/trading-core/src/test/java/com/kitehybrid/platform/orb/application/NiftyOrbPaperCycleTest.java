package com.kitehybrid.platform.orb.application;

import com.kitehybrid.platform.historical.domain.TradingCalendar;
import com.kitehybrid.platform.instrument.domain.InstrumentSnapshot;
import com.kitehybrid.platform.orb.application.NiftyOrbPaperWorkflow.Evidence;
import com.kitehybrid.platform.orb.application.NiftyOrbRuntime.Outcome;
import com.kitehybrid.platform.orb.domain.NiftyOrbEntryRisk.Limits;
import com.kitehybrid.platform.orb.domain.NiftyOrbEntryRisk.Scope;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class NiftyOrbPaperCycleTest {
    private final Scope scope = new Scope("mock-account", new UUID(0, 1), LocalDate.of(2026, 12, 28));
    private final TradingCalendar calendar = mock(TradingCalendar.class);
    private final InstrumentSnapshot master = mock(InstrumentSnapshot.class);
    private final Limits limits = mock(Limits.class);
    private final Evidence evidence = new Evidence(Optional.empty(), Optional.empty(), Optional.empty());
    private final NiftyOrbRuntime runtime = mock(NiftyOrbRuntime.class);
    private final NiftyOrbPaperWorkflow workflow = spy(new NiftyOrbPaperWorkflow(runtime, mock(NiftyOrbFullFeed.class),
            mock(NiftyOrbAccountCapture.class), Optional.empty()));

    @Test
    void heldRecoveryOfAnActiveSessionDoesNotFallBackToEntry() {
        var active = mock(NiftyOrbSession.class);
        when(runtime.session(scope)).thenReturn(Optional.of(active));
        doReturn(Outcome.HELD).when(workflow).advance(scope, master, evidence);

        assertThat(workflow.cycle(scope, calendar, master, evidence, limits)).isEqualTo(Outcome.HELD);

        verify(workflow).advance(scope, master, evidence);
        verify(workflow, never()).enter(scope, calendar, master, evidence, limits);
    }

    @Test
    void aClosedSessionFromTheSameDayContinuesReconciliationWithoutReentry() {
        var closed = closedSession(scope);
        when(runtime.session(scope)).thenReturn(Optional.of(closed));
        doReturn(Outcome.FLAT).when(workflow).advance(scope, master, evidence);

        assertThat(workflow.cycle(scope, calendar, master, evidence, limits)).isEqualTo(Outcome.FLAT);

        verify(workflow).advance(scope, master, evidence);
        verify(workflow, never()).enter(scope, calendar, master, evidence, limits);
    }

    @Test
    void aClosedEarlierSessionAllowsTheGuardedEntryPath() {
        var previous = new Scope(scope.accountId(), new UUID(0, 2), scope.tradingDay().minusDays(1));
        var closed = closedSession(previous);
        when(runtime.session(scope)).thenReturn(Optional.of(closed));
        doReturn(Outcome.ENTRY_CLAIMED).when(workflow).enter(scope, calendar, master, evidence, limits);

        assertThat(workflow.cycle(scope, calendar, master, evidence, limits)).isEqualTo(Outcome.ENTRY_CLAIMED);

        verify(workflow).enter(scope, calendar, master, evidence, limits);
        verify(workflow, never()).advance(scope, master, evidence);
    }

    @Test
    void anAccountWithoutASessionUsesTheGuardedEntryPath() {
        when(runtime.session(scope)).thenReturn(Optional.empty());
        doReturn(Outcome.ENTRY_CLAIMED).when(workflow).enter(scope, calendar, master, evidence, limits);

        assertThat(workflow.cycle(scope, calendar, master, evidence, limits)).isEqualTo(Outcome.ENTRY_CLAIMED);

        verify(workflow).enter(scope, calendar, master, evidence, limits);
        verify(workflow, never()).advance(scope, master, evidence);
    }

    @Test
    void missingScopeHoldsWithoutAccessingTheRuntime() {
        assertThat(workflow.cycle(null, calendar, master, evidence, limits)).isEqualTo(Outcome.HELD);

        verifyNoInteractions(runtime);
        verify(workflow, never()).enter(null, calendar, master, evidence, limits);
        verify(workflow, never()).advance(null, master, evidence);
    }

    private static NiftyOrbSession closedSession(Scope scope) {
        var session = mock(NiftyOrbSession.class);
        when(session.closed()).thenReturn(true);
        when(session.scope()).thenReturn(scope);
        return session;
    }
}
