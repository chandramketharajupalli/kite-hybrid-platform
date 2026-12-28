package com.kitehybrid.platform.orb.application;

import com.kitehybrid.platform.instrument.domain.InstrumentSnapshot;
import com.kitehybrid.platform.marketdata.domain.Tick;
import com.kitehybrid.platform.orb.application.NiftyOrbAccountCapture.Capture;
import com.kitehybrid.platform.orb.application.NiftyOrbAccountCapture.Entitlement;
import com.kitehybrid.platform.orb.application.NiftyOrbRuntime.Outcome;
import com.kitehybrid.platform.orb.application.NiftyOrbRuntime.Review;
import com.kitehybrid.platform.orb.application.NiftyOrbSession.Leg;
import com.kitehybrid.platform.orb.application.NiftyOrbSession.Status;
import com.kitehybrid.platform.orb.domain.NiftyOrbEntryRisk.Scope;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static com.kitehybrid.platform.orb.application.NiftyOrbRuntimeTest.*;
import static com.kitehybrid.platform.orb.domain.NiftyOrbStrategy.at;
import static org.junit.jupiter.api.Assertions.*;

class NiftyOrbPaperExecutionTest {
    @Test
    void guardedEntryAndEodSellReconcileFromTheJournalAcrossReplacement() {
        var run = new Run();
        assertEquals(Outcome.ENTRY_CLAIMED, run.enter());
        var acknowledged = run.fixture.order(Leg.ENTRY);
        assertEquals(Status.WORKING, acknowledged.status());
        assertTrue(acknowledged.brokerId().isPresent());
        assertTrue(run.capture(run.quote("98", "100")).broker().trades().isEmpty());

        run.fixture.tick("09:35:02");
        assertTrue(run.capture(run.quote("99", "101")).broker().trades().isEmpty());
        assertTrue(run.capture(run.quote("98", "100", CALL.lotSize() - 1)).broker().trades().isEmpty());
        var quote = run.quote("98", "100");
        var bought = run.capture(quote);
        assertEquals(CALL.lotSize(), bought.broker().positions().net().getFirst().quantity());
        assertEquals(1, bought.broker().trades().size());
        long fillVersion = run.fixture.state().version();
        run.replace();
        assertEquals(bought.broker().trades(), run.capture(quote).broker().trades());
        assertEquals(fillVersion, run.fixture.state().version());
        assertEquals(Outcome.STOP_CLAIMED, run.advance(quote));
        assertEquals(Status.WORKING, run.fixture.order(Leg.STOP).status());

        run.fixture.tick("15:05:00");
        assertEquals(Outcome.CANCEL_CLAIMED, run.advance(run.quote("98", "100")));
        assertEquals(Status.CANCELLED, run.fixture.order(Leg.STOP).status());
        run.fixture.tick("15:05:01");
        assertEquals(Outcome.EXIT_CLAIMED, run.advance(run.quote("98", "100")));
        assertEquals(CALL.lotSize(), run.fixture.order(Leg.EXIT).command().quantity());
        run.fixture.tick("15:05:02");
        var exitQuote = run.quote("98", "100");
        assertEquals(Outcome.FLAT, run.advance(exitQuote));

        var closed = run.fixture.state();
        assertTrue(closed.closed());
        assertTrue(closed.confirmsFlat());
        assertEquals(List.of(Status.FILLED, Status.CANCELLED, Status.FILLED),
                List.of(closed.orders().get(Leg.ENTRY).status(), closed.orders().get(Leg.STOP).status(),
                        closed.orders().get(Leg.EXIT).status()));
        var closedCapture = run.capture(exitQuote);
        assertEquals(2, closedCapture.broker().trades().size());
        assertEquals(0, closedCapture.broker().positions().net().getFirst().quantity());
        run.replace();
        assertEquals(Outcome.FLAT, run.advance(exitQuote));
        assertEquals(closed, run.fixture.state());
        assertEquals(closedCapture.broker().trades(), run.capture(exitQuote).broker().trades());

        var next = new Scope(SCOPE.accountId(), new UUID(0, 2), DAY.plusDays(1));
        run.fixture.clock.now = at(next.tradingDay(), LocalTime.of(9, 16));
        var master = InstrumentSnapshot.validated(List.of(INDEX, CALL, PUT), 2,
                at(next.tradingDay(), LocalTime.of(8, 0)));
        var fresh = run.paper.capture(next, master, Optional.empty(), run.entitlement(next)).orElseThrow();
        var review = run.accounts.review(next, run.runtime.session(next), master, fresh).orElseThrow();
        assertTrue(run.runtime.nextSessionReady(next, review, false));
        assertEquals(closed, run.fixture.state());
    }

    @Test
    void stopLimitFillsOnlyOnAnObservedTriggerAndExecutableBid() {
        var run = new Run();
        assertEquals(Outcome.ENTRY_CLAIMED, run.enter());
        run.fixture.tick("09:35:01");
        assertEquals(Outcome.STOP_CLAIMED, run.advance(run.quote("98", "100")));

        run.fixture.tick("09:36:00");
        assertEquals(1, run.capture(run.quote("80.05", "81")).broker().trades().size());
        run.fixture.tick("09:36:01");
        assertEquals(1, run.capture(run.quote("79", "80")).broker().trades().size());
        run.fixture.tick("09:36:02");
        var trigger = run.quote("79.95", "80");
        assertEquals(Outcome.FLAT, run.advance(trigger));
        assertEquals(Status.FILLED, run.fixture.order(Leg.STOP).status());
        assertFalse(run.fixture.state().orders().containsKey(Leg.EXIT));
        assertEquals(2, run.capture(trigger).broker().trades().size());
    }

    @Test
    void ambiguousClaimProvidesNoSyntheticAcknowledgementOrFill() {
        var run = new Run();
        run.fixture.store.afterAppend = () -> { throw new IllegalStateException("mock uncertain claim outcome"); };
        assertEquals(Outcome.RECONCILIATION_REQUIRED, run.enter());
        var claimed = run.fixture.state();
        assertEquals(Status.AWAITING_ACK, claimed.orders().get(Leg.ENTRY).status());

        run.fixture.store.afterAppend = () -> {};
        run.fixture.tick("09:35:01");
        var quote = run.quote("98", "100");
        run.replace();
        var capture = run.capture(quote);
        assertTrue(capture.broker().orders().isEmpty());
        assertTrue(capture.broker().trades().isEmpty());
        assertTrue(run.accounts.review(SCOPE, Optional.of(claimed), run.fixture.master, capture).isEmpty());
        assertEquals(claimed, run.fixture.state());
    }

    @Test
    void staleForeignAndContendedMatchingLeaveTheBookUntouched() {
        var run = new Run();
        assertEquals(Outcome.ENTRY_CLAIMED, run.enter());
        run.fixture.tick("09:35:01");
        var stale = run.quote("98", "100");
        run.fixture.tick("09:35:10");
        var active = run.fixture.state();
        assertTrue(run.paper.capture(SCOPE, run.fixture.master, Optional.of(stale), run.entitlement(SCOPE)).isEmpty());
        var foreign = new Scope("other-paper", SCOPE.sessionId(), DAY);
        assertTrue(run.paper.capture(foreign, run.fixture.master, Optional.empty(), run.entitlement(foreign)).isEmpty());
        var otherSession = new Scope(SCOPE.accountId(), new UUID(0, 9), DAY);
        assertTrue(run.paper.capture(otherSession, run.fixture.master, Optional.empty(), run.entitlement(otherSession)).isEmpty());
        var quote = run.quote("98", "100");
        assertEquals(Optional.of(true), run.fixture.store.tryWithAccount(SCOPE.accountId(), () -> {
            assertTrue(run.paper.capture(SCOPE, run.fixture.master, Optional.of(quote), run.entitlement(SCOPE)).isEmpty());
            assertEquals(1, run.paper.capture(SCOPE, run.fixture.master, Optional.empty(), run.entitlement(SCOPE))
                    .orElseThrow().broker().orders().size());
            return true;
        }));
        assertEquals(active, run.fixture.state());
    }

    private static final class Run {
        final Fixture fixture = new Fixture(true);
        final NiftyOrbAccountCapture accounts = new NiftyOrbAccountCapture(fixture.clock, Duration.ofSeconds(4));
        NiftyOrbPaperExecution paper;
        NiftyOrbRuntime runtime;

        Run() { replace(); }

        void replace() {
            paper = new NiftyOrbPaperExecution(fixture.store, fixture.clock, SCOPE.accountId(), Duration.ofSeconds(4));
            runtime = new NiftyOrbRuntime(fixture.strategy, fixture.store, paper, fixture.fundingProvider, fixture.clock,
                    fixture.settings, fixture.halt);
        }

        Entitlement entitlement(Scope scope) {
            return new Entitlement(scope, fixture.now(), true, true, true, true);
        }

        Tick quote(String bid, String ask) { return quote(bid, ask, CALL.lotSize()); }

        Tick quote(String bid, String ask, long depth) {
            var now = fixture.now();
            return new Tick(CALL.id(), bd(bid), now, Optional.of(now), Optional.empty(),
                    Optional.of(new Tick.Depth(List.of(new Tick.Level(bd(bid), depth, 1)),
                            List.of(new Tick.Level(bd(ask), depth, 1)))));
        }

        Capture capture(Tick quote) {
            return paper.capture(SCOPE, fixture.master, Optional.ofNullable(quote), entitlement(SCOPE)).orElseThrow();
        }

        Review review(Tick quote) {
            return accounts.review(SCOPE, runtime.session(SCOPE), fixture.master, capture(quote)).orElseThrow();
        }

        Outcome enter() {
            return runtime.enter(SCOPE, fixture.calendar, fixture.master,
                    fixture.opening().stream().map(fixture::capture).toList(),
                    fixture.capture(fixture.bar("09:35", "25007", true)), quote("98", "100"), review(null),
                    LIMITS, () -> false, (instrument, command, funding) -> true);
        }

        Outcome advance(Tick quote) {
            return runtime.advance(SCOPE, review(quote), Optional.empty(), Optional.of(quote), false, Optional.of(
                    (prior, requestedAt) -> accounts.review(SCOPE, Optional.of(prior), fixture.master, capture(null))));
        }
    }
}
