package com.kitehybrid.platform.orb.application;

import com.kitehybrid.platform.broker.domain.read.BrokerOrder;
import com.kitehybrid.platform.broker.domain.read.BrokerPosition;
import com.kitehybrid.platform.broker.domain.read.BrokerPositions;
import com.kitehybrid.platform.broker.domain.read.BrokerTrade;
import com.kitehybrid.platform.broker.domain.read.TradingReadTypes;
import com.kitehybrid.platform.instrument.domain.Instrument;
import com.kitehybrid.platform.instrument.domain.InstrumentSnapshot;
import com.kitehybrid.platform.marketdata.domain.StreamMode;
import com.kitehybrid.platform.marketdata.domain.Tick;
import com.kitehybrid.platform.orb.application.NiftyOrbAccountCapture.Capture;
import com.kitehybrid.platform.orb.application.NiftyOrbAccountCapture.Entitlement;
import com.kitehybrid.platform.orb.application.NiftyOrbFullFeed.IndexCapture;
import com.kitehybrid.platform.orb.application.NiftyOrbFullFeed.OptionCapture;
import com.kitehybrid.platform.orb.application.NiftyOrbPaperWorkflow.Evidence;
import com.kitehybrid.platform.orb.domain.NiftyOrbEntryRisk.Scope;
import com.kitehybrid.platform.order.domain.command.OrderSide;
import com.kitehybrid.platform.order.domain.command.OrderType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import static com.kitehybrid.platform.broker.domain.read.TradingReadTypes.OrderStatus.*;
import static com.kitehybrid.platform.orb.application.NiftyOrbRuntime.Outcome.*;
import static com.kitehybrid.platform.orb.application.NiftyOrbRuntimeTest.*;
import static com.kitehybrid.platform.orb.application.NiftyOrbSession.Leg.*;
import static com.kitehybrid.platform.orb.application.NiftyOrbSession.ExitReason.FALSE_BREAKOUT;
import static com.kitehybrid.platform.orb.application.NiftyOrbSession.ExitReason.HALT;
import static com.kitehybrid.platform.orb.domain.NiftyOrbStrategy.at;
import static org.junit.jupiter.api.Assertions.*;

class NiftyOrbPaperWorkflowTest {
    @Test
    void definitiveEntryRejectionNeedsAFlatCaptureAndNeverReentersAfterRestart() {
        var run = new Rehearsal();
        var f = run.fixture;
        f.broker.rejectedOrderType = OrderType.LIMIT;
        assertEquals(RECONCILIATION_REQUIRED, run.enter(run.entryEvidence(CALL, "25007")));
        var entry = f.order(ENTRY);
        assertTrue(entry.rejectedWithoutBrokerId());
        assertFalse(f.state().closed());

        f.tick("09:35:01");
        var restarted = new Rehearsal(f, Optional.of(f.newRuntime()));
        var contradiction = run.order(entry, "unexpected-entry", OPEN, "0");
        assertEquals(RECONCILIATION_REQUIRED, restarted.advance(CALL, "98", "100", true,
                List.of(contradiction), List.of(), run.position(CALL, 0, 0)));
        assertFalse(f.state().closed());
        assertEquals(HELD, restarted.enter(restarted.entryEvidence(CALL, "25007")));

        var flat = restarted.account(SCOPE, f.now(), true, List.of(), List.of(), List.of());
        var evidence = new Evidence(Optional.empty(), Optional.empty(), Optional.of(flat));
        assertEquals(FLAT, restarted.workflow.advance(SCOPE, f.master, evidence));
        var closed = f.state();
        assertTrue(closed.closed());
        assertEquals(FLAT, restarted.workflow.advance(SCOPE, f.master, evidence));
        assertEquals(HELD, restarted.enter(restarted.entryEvidence(CALL, "25007")));
        assertEquals(closed, f.state());
        assertEquals(List.of(entry.command()), f.broker.placements);
    }

    @Test
    void definitivelyRejectedProtectiveStopCanOnlyCloseWithOneFreshExactSell() {
        var run = new Rehearsal();
        var f = run.fixture;
        assertEquals(ENTRY_CLAIMED, run.enter(run.entryEvidence(PUT, "24993")));
        f.tick("09:35:01");
        var entry = f.order(ENTRY);
        var buy = run.order(entry, "put-entry", FILLED, "99");
        var buyFill = run.fill(buy, "put-buy", "99");
        var owned = run.position(PUT, PUT.lotSize(), 0);

        f.broker.rejectedOrderType = OrderType.STOP_LIMIT;
        assertEquals(RECONCILIATION_REQUIRED, run.advance(PUT, "98", "100", true,
                List.of(buy), List.of(buyFill), owned));
        var stop = f.order(STOP);
        assertTrue(stop.rejectedWithoutBrokerId());
        assertEquals(PUT.lotSize(), f.state().ownedUnits());

        f.tick("09:35:02");
        var restarted = new Rehearsal(f, Optional.of(f.newRuntime()));
        assertEquals(EXIT_CLAIMED, restarted.advance(PUT, "79", "80", true,
                List.of(buy), List.of(buyFill), owned));
        var exit = f.order(EXIT);
        assertEquals(PUT.lotSize(), exit.command().quantity());
        assertEquals(OrderSide.SELL, exit.command().side());
        assertEquals(OrderType.LIMIT, exit.command().orderType());
        assertEquals(RECONCILIATION_REQUIRED, restarted.advance(PUT, "79", "80", true,
                List.of(buy), List.of(buyFill), owned));

        f.tick("09:35:03");
        var sell = run.order(exit, "put-exit", FILLED, "79");
        var sellFill = run.fill(sell, "put-sell", "79");
        var flat = run.position(PUT, PUT.lotSize(), PUT.lotSize());
        assertEquals(FLAT, restarted.advance(PUT, "79", "80", true,
                List.of(buy, sell), List.of(buyFill, sellFill), flat));
        assertEquals(FLAT, restarted.advance(PUT, "79", "80", true,
                List.of(buy, sell), List.of(buyFill, sellFill), flat));
        assertEquals(0, f.state().ownedUnits());
        assertEquals(List.of(entry.command(), stop.command(), exit.command()), f.broker.placements);
        assertTrue(f.broker.cancellations.isEmpty());
    }

    @Test
    void missingStaleDisconnectedOrWrongScopeEvidenceNeverRequestsFundingOrClaimsEntry() {
        var run = new Rehearsal();
        var good = run.entryEvidence(CALL, "25007");
        var index = good.index().orElseThrow();
        var option = good.option().orElseThrow();
        var account = good.account().orElseThrow();
        Instant stale = run.fixture.now().minusSeconds(3);
        var wrongSession = new Scope(SCOPE.accountId(), new UUID(0, 9), SCOPE.tradingDay());
        var coverage = index.coverage();
        var disconnected = new NiftyOrbIndexFeed.Coverage(INDEX.id(), coverage.fromInclusive(),
                coverage.observedThrough(), false);
        for (var evidence : List.of(
                new Evidence(Optional.empty(), good.option(), good.account()),
                new Evidence(good.index(), Optional.empty(), good.account()),
                new Evidence(good.index(), good.option(), Optional.empty()),
                new Evidence(good.index(), Optional.of(new OptionCapture(SCOPE, 1, StreamMode.FULL, null)), good.account()),
                new Evidence(Optional.of(new IndexCapture(SCOPE, 1, StreamMode.FULL, index.capturedAt(),
                        disconnected, index.bars())), good.option(), good.account()),
                new Evidence(Optional.of(new IndexCapture(SCOPE, 1, StreamMode.QUOTE, index.capturedAt(),
                        coverage, index.bars())), good.option(), good.account()),
                new Evidence(good.index(), Optional.of(new OptionCapture(wrongSession, 1, StreamMode.FULL,
                        option.tick())), good.account()),
                new Evidence(good.index(), Optional.of(run.option(PUT, "98", "100")), good.account()),
                new Evidence(good.index(), Optional.of(new OptionCapture(SCOPE, 1, StreamMode.FULL,
                        new Tick(CALL.id(), bd("99"), stale, Optional.of(stale), Optional.empty(), option.tick().depth()))),
                        good.account()),
                new Evidence(good.index(), good.option(), Optional.of(new Capture(account.broker(), null))),
                new Evidence(good.index(), good.option(), Optional.of(run.account(wrongSession, run.fixture.now(),
                        true, List.of(), List.of(), List.of()))),
                new Evidence(good.index(), good.option(), Optional.of(run.account(SCOPE, stale, true,
                        List.of(), List.of(), List.of()))))) {
            assertEquals(HELD, run.enter(evidence));
            assertEquals(0, run.fixture.fundingSource.captures);
            assertTrue(run.fixture.store.find(SCOPE.accountId()).isEmpty());
        }
        assertTrue(run.fixture.broker.placements.isEmpty());
        assertEquals(ENTRY_CLAIMED, run.enter(good));
        assertEquals(HELD, run.enter(good));
        assertEquals(1, run.fixture.broker.placements.size());
    }

    @Test
    void exactMarginAndSampleWithoutReviewedChargeBoundCannotClaimOrPlace() {
        var run = new Rehearsal();
        var entry = run.entryEvidence(CALL, "25007");
        var fixture = run.fixture;
        var claims = new AtomicInteger();
        fixture.store.afterAppend = claims::incrementAndGet;
        fixture.fundingSource.setChargeBoundReviewed(false);

        assertEquals(HELD, run.enter(entry));
        assertEquals(1, fixture.fundingSource.captures);
        assertEquals(0, claims.get());
        assertTrue(fixture.store.find(SCOPE.accountId()).isEmpty());
        assertTrue(fixture.broker.placements.isEmpty());

        fixture.fundingSource.setChargeBoundReviewed(true);
        assertEquals(ENTRY_CLAIMED, run.enter(entry));
        assertEquals(HELD, run.enter(entry));
        assertEquals(1, claims.get());
        assertEquals(1, fixture.broker.placements.size());
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void callAndPutPartialFillsSettleFlatByEodWithoutAnExtraSell(boolean call) {
        var run = new Rehearsal();
        var f = run.fixture;
        var option = call ? CALL : PUT;
        int lot = option.lotSize();
        var evidence = run.entryEvidence(option, call ? "25007" : "24993");
        var wrongSession = new Scope(SCOPE.accountId(), new UUID(0, 9), SCOPE.tradingDay());
        var wrongAccountScope = run.account(wrongSession, f.now(), true, List.of(), List.of(), List.of());
        var staleAccount = run.account(SCOPE, f.now().minusSeconds(3), true, List.of(), List.of(), List.of());

        assertEquals(HELD, run.enter(new Evidence(evidence.index(), evidence.option(), Optional.of(wrongAccountScope))));
        assertEquals(HELD, run.enter(new Evidence(evidence.index(), evidence.option(), Optional.of(staleAccount))));
        assertEquals(0, f.fundingSource.captures);
        assertTrue(f.broker.placements.isEmpty());
        assertTrue(f.store.find(SCOPE.accountId()).isEmpty());
        assertEquals(ENTRY_CLAIMED, run.enter(evidence));
        var entry = f.order(ENTRY);
        assertEquals(option.id(), entry.command().instrumentId());

        f.tick("09:35:01");
        var partialBuy = run.order(entry, "entry", PARTIALLY_FILLED, "100", lot - 1);
        var firstBuyFill = run.fill(partialBuy, "buy-partial", "100", lot - 1);
        var partialPosition = run.position(option, lot - 1, 0);
        assertEquals(CANCEL_CLAIMED, run.advance(option, "98", "100", true,
                List.of(partialBuy), List.of(firstBuyFill), partialPosition));
        assertEquals(RECONCILIATION_REQUIRED, run.advance(option, "98", "100", true,
                List.of(partialBuy), List.of(firstBuyFill), partialPosition));
        assertEquals(lot - 1, f.state().ownedUnits());
        assertEquals(List.of(entry.command()), f.broker.placements);

        f.tick("09:35:02");
        var buy = run.order(entry, "entry", FILLED, "100");
        var buyFills = List.of(firstBuyFill, run.fill(buy, "buy-final", "100", 1));
        assertEquals(STOP_CLAIMED, run.advance(option, "98", "100", true,
                List.of(buy), buyFills, run.position(option, lot, 0)));
        var stop = f.order(STOP);
        assertEquals(option.id(), stop.command().instrumentId());
        assertEquals(OrderSide.SELL, stop.command().side());
        assertEquals(OrderType.STOP_LIMIT, stop.command().orderType());
        assertEquals(lot, stop.command().quantity());

        f.tick("15:05:00");
        var workingStop = run.order(stop, "stop", TRIGGER_PENDING, "0");
        assertEquals(CANCEL_CLAIMED, run.advance(option, "98", "100", true,
                List.of(buy, workingStop), buyFills, run.position(option, lot, 0)));
        assertEquals(NiftyOrbSession.ExitReason.EOD, f.state().exitReason().orElseThrow());

        f.tick("15:05:01");
        var partialStop = run.order(stop, "stop", CANCEL_PENDING, "80", lot - 1);
        var firstSellFill = run.fill(partialStop, "stop-partial", "80", lot - 1);
        assertEquals(RECONCILIATION_REQUIRED, run.advance(option, "79", "80", true,
                List.of(buy, partialStop), List.of(buyFills.getFirst(), buyFills.getLast(), firstSellFill),
                run.position(option, lot, lot - 1)));
        assertEquals(1, f.state().ownedUnits());
        assertFalse(f.state().orders().containsKey(EXIT));

        f.tick("15:14:59");
        var filledStop = run.order(stop, "stop", FILLED, "80");
        var finalSellFill = run.fill(filledStop, "stop-final", "80", 1);
        var settledOrders = List.of(buy, filledStop);
        var settledTrades = List.of(buyFills.getFirst(), buyFills.getLast(), firstSellFill, finalSellFill, finalSellFill);
        var flatPosition = run.position(option, lot, lot);
        assertEquals(FLAT, run.advance(option, "79", "80", true, settledOrders, settledTrades, flatPosition));
        var closed = f.state();
        assertTrue(closed.closed());
        assertEquals(0, closed.ownedUnits());
        assertEquals(2, closed.orders().get(STOP).fills().size());
        assertEquals(FLAT, run.advance(option, "79", "80", true, settledOrders, settledTrades, flatPosition));
        assertEquals(closed, f.state());
        assertEquals(List.of(entry.command(), stop.command()), f.broker.placements);
        assertEquals(List.of(entry.id(), stop.id()), f.broker.cancellations.stream().map(c -> c.orderId()).toList());
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void withdrawnOrExpiredChargeBoundAfterClaimBlocksDispatchAndReplay(boolean withdraw) {
        var run = new Rehearsal();
        var entry = run.entryEvidence(CALL, "25007");
        var fixture = run.fixture;
        fixture.fundingSource.chargeBoundLifetime = Duration.ofSeconds(1);
        fixture.store.afterAppend = withdraw ? fixture.fundingSource::withdraw : () -> fixture.tick("09:35:01");

        assertEquals(RECONCILIATION_REQUIRED, run.enter(entry));
        var claim = fixture.order(ENTRY);
        assertTrue(claim.brokerId().isEmpty());
        assertEquals(1, fixture.state().version());
        assertTrue(fixture.broker.placements.isEmpty());
        assertTrue(run.accounts.entryEligible(SCOPE, entry.account().orElseThrow()));
        assertTrue(run.feed.optionQuote(SCOPE, fixture.master, CALL, entry.option().orElseThrow()).isPresent());

        assertEquals(HELD, run.enter(run.entryEvidence(CALL, "25007")));
        assertEquals(claim, fixture.order(ENTRY));
        assertEquals(1, fixture.state().version());
        assertEquals(1, fixture.fundingSource.captures);
        assertTrue(fixture.broker.placements.isEmpty());
    }

    @Test
    void staleCaptureDuringFundingBlocksTheClaimAndExpiryAfterClaimBlocksDispatch() {
        var slowFunding = new Rehearsal();
        var initial = slowFunding.entryEvidence(CALL, "25007");
        slowFunding.fixture.fundingSource.afterCapture = () -> slowFunding.fixture.tick("09:35:03");
        assertEquals(HELD, slowFunding.enter(initial));
        assertEquals(1, slowFunding.fixture.fundingSource.captures);
        assertTrue(slowFunding.fixture.store.find(SCOPE.accountId()).isEmpty());
        assertTrue(slowFunding.fixture.broker.placements.isEmpty());

        var slowClaim = new Rehearsal();
        var evidence = slowClaim.entryEvidence(CALL, "25007");
        slowClaim.fixture.store.afterAppend = () -> slowClaim.fixture.tick("09:35:03");
        assertEquals(RECONCILIATION_REQUIRED, slowClaim.enter(evidence));
        assertTrue(slowClaim.fixture.store.find(SCOPE.accountId()).isPresent());
        assertTrue(slowClaim.fixture.broker.placements.isEmpty());
        assertEquals(HELD, slowClaim.enter(slowClaim.entryEvidence(CALL, "25007")));
        assertTrue(slowClaim.fixture.broker.placements.isEmpty());
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void missingExitQuoteCannotDispatchAndFreshEvidenceHonorsHaltOrFalseBreakout(boolean halt) {
        var run = new Rehearsal();
        var f = run.fixture;
        assertEquals(ENTRY_CLAIMED, run.enter(run.entryEvidence(CALL, "25007")));
        f.tick("09:35:01");
        var buy = run.order(f.order(ENTRY), "entry", FILLED, "100");
        var bought = run.fill(buy, "buy-fill", "100");
        var owned = run.position(CALL, CALL.lotSize(), 0);
        var noQuote = run.account(SCOPE, f.now(), true, List.of(buy), List.of(bought), List.of(owned));
        assertEquals(RECONCILIATION_REQUIRED, run.workflow.advance(SCOPE, f.master,
                new Evidence(Optional.empty(), Optional.empty(), Optional.of(noQuote))));
        assertEquals(1, f.broker.placements.size());
        assertEquals(STOP_CLAIMED, run.advance(CALL, "98", "100", true, List.of(buy), List.of(bought), owned));

        f.tick("09:40:00");
        if (halt) assertTrue(f.halt.halt());
        var stop = run.order(f.order(STOP), "stop", TRIGGER_PENDING, "0");
        var account = run.account(SCOPE, f.now(), true, List.of(buy, stop), List.of(bought), List.of(owned));
        var reversal = f.bar("09:40", "25000", true);
        var coverage = new NiftyOrbIndexFeed.Coverage(INDEX.id(), reversal.start(), f.now(), true);
        var index = new IndexCapture(SCOPE, f.master.version(), StreamMode.FULL, f.now(), coverage,
                Map.of(reversal.start(), f.syntheticTicks(reversal)));
        var evidence = new Evidence(Optional.of(index), Optional.of(run.option(CALL, "98", "100")),
                Optional.of(account));
        assertEquals(CANCEL_CLAIMED, run.workflow.advance(SCOPE, f.master, evidence));
        assertEquals(halt ? HALT : FALSE_BREAKOUT, f.state().exitReason().orElseThrow());
        assertEquals(2, f.broker.placements.size());
        assertEquals(1, f.broker.cancellations.size());
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void resolvedCallAndPutPositionsCloseThroughTheScopedPaperEntryPoint(boolean call) {
        var run = new Rehearsal();
        var f = run.fixture;
        var option = call ? CALL : PUT;
        assertEquals(ENTRY_CLAIMED, run.enter(run.entryEvidence(option, call ? "25007" : "24993")));
        var entry = f.order(ENTRY);
        f.tick("09:35:01");
        var buy = run.order(entry, "entry", FILLED, "100");
        var buyFill = run.fill(buy, "buy-fill", "100");
        var owned = run.position(option, option.lotSize(), 0);
        assertEquals(STOP_CLAIMED, run.advance(option, "98", "100", false, List.of(buy), List.of(buyFill), owned));
        assertEquals(option.lotSize(), f.order(STOP).command().quantity());
        assertEquals(OrderType.STOP_LIMIT, f.order(STOP).command().orderType());

        f.tick(call ? "09:40:00" : "15:05:00");
        var stopWorking = run.order(f.order(STOP), "stop", TRIGGER_PENDING, "0");
        var account = run.account(SCOPE, f.now(), false, List.of(buy, stopWorking), List.of(buyFill), List.of(owned));
        assertEquals(call ? HELD : RECONCILIATION_REQUIRED, run.workflow.advance(SCOPE, f.master,
                new Evidence(Optional.empty(), Optional.empty(), Optional.of(account))));
        assertTrue(f.broker.cancellations.isEmpty());
        f.tick(call ? "09:40:01" : "15:05:01");
        String bid = call ? "130" : "98";
        String ask = call ? "131" : "100";
        assertEquals(CANCEL_CLAIMED, run.advance(option, bid, ask, false,
                List.of(buy, stopWorking), List.of(buyFill), owned));
        assertEquals(RECONCILIATION_REQUIRED, run.advance(option, bid, ask, false,
                List.of(buy, stopWorking), List.of(buyFill), owned));
        assertEquals(1, f.broker.cancellations.size());

        f.tick(call ? "09:40:02" : "15:05:02");
        var stopCancelled = run.order(f.order(STOP), "stop", CANCELLED, "0");
        assertEquals(EXIT_CLAIMED, run.advance(option, bid, ask, false,
                List.of(buy, stopCancelled), List.of(buyFill), owned));
        assertEquals(option.lotSize(), f.order(EXIT).command().quantity());
        assertEquals(OrderSide.SELL, f.order(EXIT).command().side());

        f.tick(call ? "09:40:03" : "15:05:03");
        var sell = run.order(f.order(EXIT), "exit", FILLED, bid);
        var sellFill = run.fill(sell, "sell-fill", bid);
        var flat = run.position(option, option.lotSize(), option.lotSize());
        assertEquals(FLAT, run.advance(option, bid, ask, false, List.of(buy, stopCancelled, sell),
                List.of(buyFill, sellFill), flat));
        assertEquals(0, f.state().ownedUnits());
        assertEquals(3, f.broker.placements.size());

        var next = new Scope(SCOPE.accountId(), new UUID(0, 2), DAY.plusDays(1));
        f.clock.now = at(next.tradingDay(), LocalTime.of(9, 15));
        var master = InstrumentSnapshot.validated(List.of(INDEX, CALL, PUT), 2, f.now().minusSeconds(1));
        assertTrue(run.workflow.nextSessionReady(next, master,
                run.account(next, f.now(), true, List.of(), List.of(), List.of())));
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void ambiguousEodCancelWithASubLotResidualEscalatesUntilTheOriginalStopProvesFlat(boolean stopCancelled) {
        var run = new Rehearsal();
        var f = run.fixture;
        int lot = CALL.lotSize();
        assertEquals(ENTRY_CLAIMED, run.enter(run.entryEvidence(CALL, "25007")));
        var entry = f.order(ENTRY);
        f.tick("09:35:01");
        var buy = run.order(entry, "entry", FILLED, "100");
        var buyFill = run.fill(buy, "buy-fill", "100");
        assertEquals(STOP_CLAIMED, run.advance(CALL, "98", "100", true, List.of(buy), List.of(buyFill),
                run.position(CALL, lot, 0)));
        var stop = f.order(STOP);
        assertEquals(lot, stop.command().quantity());
        assertEquals(OrderSide.SELL, stop.command().side());

        f.tick("15:05:00");
        f.broker.loseCancelAck = true;
        var stopPending = run.order(stop, "stop", TRIGGER_PENDING, "0");
        assertEquals(RECONCILIATION_REQUIRED, run.advance(CALL, "98", "100", false,
                List.of(buy, stopPending), List.of(buyFill), run.position(CALL, lot, 0)));
        assertEquals(java.util.Set.of(STOP), f.state().cancelClaims());
        assertEquals(NiftyOrbSession.ExitReason.EOD, f.state().exitReason().orElseThrow());

        f.tick("15:05:01");
        var stopStatus = stopCancelled ? CANCELLED : CANCEL_PENDING;
        var partialStop = run.order(stop, "stop", stopStatus, "80", lot - 1);
        var partialFill = run.fill(partialStop, "stop-partial", "80", lot - 1);
        var residualOrders = List.of(buy, partialStop);
        var residualTrades = List.of(buyFill, partialFill);
        var residualPosition = run.position(CALL, lot, lot - 1);
        assertEquals(RECONCILIATION_REQUIRED, run.advance(CALL, "79", "80", false,
                residualOrders, residualTrades, residualPosition));
        assertEquals(1, f.state().ownedUnits());
        assertFalse(f.state().orders().containsKey(EXIT));
        var residual = f.state();

        f.tick("15:15:00");
        assertEquals(FLAT_TARGET_MISSED, run.advance(CALL, "79", "80", false,
                residualOrders, residualTrades, residualPosition));
        f.tick("15:20:00");
        assertEquals(ESCALATION_REQUIRED, run.advance(CALL, "79", "80", false,
                residualOrders, residualTrades, residualPosition));
        assertEquals(ESCALATION_REQUIRED, run.advance(CALL, "79", "80", false,
                residualOrders, residualTrades, run.position(CALL, lot, lot)));
        assertEquals(residual, f.state());
        assertFalse(f.state().closed());

        if (!stopCancelled) {
            f.tick("15:20:01");
            var settledStop = run.order(stop, "stop", FILLED, "80");
            var lastFill = run.fill(settledStop, "stop-final", "80", 1);
            var settledOrders = List.of(buy, settledStop);
            var settledTrades = List.of(buyFill, partialFill, lastFill, lastFill);
            var flatPosition = run.position(CALL, lot, lot);
            assertEquals(FLAT, run.advance(CALL, "79", "80", false, settledOrders, settledTrades, flatPosition));
            var closed = f.state();
            assertTrue(closed.confirmsFlat());
            assertTrue(closed.closed());
            assertEquals(2, closed.orders().get(STOP).fills().size());
            assertEquals(lot, closed.orders().get(STOP).filled());
            assertEquals(FLAT, run.advance(CALL, "79", "80", false, settledOrders, settledTrades, flatPosition));

            var unownedExposure = run.account(SCOPE, f.now(), false, settledOrders, settledTrades,
                    List.of(flatPosition, run.position(PUT, lot, 0)));
            assertEquals(ESCALATION_REQUIRED, run.workflow.advance(SCOPE, f.master,
                    new Evidence(Optional.empty(), Optional.empty(), Optional.of(unownedExposure))));
            assertEquals(closed, f.state());
        }
        assertEquals(List.of(entry.command(), stop.command()), f.broker.placements);
        assertEquals(1, f.broker.cancellations.size());
        assertEquals(stop.id(), f.broker.cancellations.getFirst().orderId());
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void protectiveCaptureMustStartAfterClaimEvenIfInitialEvidenceIsStillFresh(boolean fresh) {
        var run = new Rehearsal();
        var f = run.fixture;
        assertEquals(ENTRY_CLAIMED, run.enter(run.entryEvidence(CALL, "25007")));
        f.tick("09:35:01");
        var buy = run.order(f.order(ENTRY), "entry", FILLED, "100");
        var orders = List.of(buy);
        var trades = List.of(run.fill(buy, "buy-fill", "100"));
        var positions = List.of(run.position(CALL, CALL.lotSize(), 0));
        var initial = run.account(SCOPE, f.now(), true, orders, trades, positions);
        var evidence = new Evidence(Optional.empty(), Optional.of(run.option(CALL, "98", "100")), Optional.of(initial));
        var reads = new AtomicInteger();
        f.store.afterAppend = () -> f.tick("09:35:02");
        var workflow = new NiftyOrbPaperWorkflow(f.runtime, run.feed, run.accounts, Optional.of((scope, contract) -> {
            assertEquals(SCOPE, scope);
            assertEquals(CALL, contract);
            assertEquals(NiftyOrbSession.Status.AWAITING_ACK, f.order(STOP).status());
            reads.incrementAndGet();
            return Optional.of(fresh ? run.account(scope, f.now(), true, orders, trades, positions) : initial);
        }));

        assertEquals(fresh ? STOP_CLAIMED : RECONCILIATION_REQUIRED, workflow.advance(SCOPE, f.master, evidence));
        var claimed = f.state();
        assertEquals(CALL.lotSize(), claimed.orders().get(STOP).command().quantity());
        assertEquals(RECONCILIATION_REQUIRED, workflow.advance(SCOPE, f.master, evidence));
        assertEquals(1, reads.get());
        assertEquals(fresh ? 2 : 1, f.broker.placements.size());
        assertEquals(claimed, f.state());
    }

    static final class Rehearsal {
        final Fixture fixture;
        final Scope scope;
        final NiftyOrbFullFeed feed;
        final NiftyOrbAccountCapture accounts;
        private Supplier<Optional<Capture>> protectiveEvidence = Optional::empty;
        final NiftyOrbPaperWorkflow workflow;

        Rehearsal() {
            this(new Fixture(true), Optional.empty());
        }

        Rehearsal(Fixture fixture, Optional<NiftyOrbRuntime> runtime) {
            this(fixture, runtime, SCOPE);
        }

        Rehearsal(Fixture fixture, Optional<NiftyOrbRuntime> runtime, Scope scope) {
            this.fixture = fixture;
            this.scope = scope;
            feed = new NiftyOrbFullFeed(fixture.clock, Duration.ofSeconds(1),
                    Duration.ofSeconds(35), Duration.ofSeconds(2), Duration.ofSeconds(2));
            accounts = new NiftyOrbAccountCapture(fixture.clock, Duration.ofSeconds(2));
            workflow = new NiftyOrbPaperWorkflow(runtime.orElse(fixture.runtime), feed, accounts,
                    Optional.of((requestedScope, contract) -> protectiveEvidence.get()));
        }

        NiftyOrbRuntime.Outcome enter(Evidence evidence) {
            return workflow.enter(scope, fixture.calendar, fixture.master, evidence, LIMITS);
        }

        NiftyOrbRuntime.Outcome advance(Instrument option, String bid, String ask, boolean entitled,
                                       List<BrokerOrder> orders, List<BrokerTrade> trades, BrokerPosition position) {
            var capture = account(scope, fixture.now(), entitled, orders, trades, List.of(position));
            protectiveEvidence = () -> Optional.of(account(scope, fixture.now(), entitled, orders, trades, List.of(position)));
            return workflow.advance(scope, fixture.master, new Evidence(Optional.empty(),
                    Optional.of(option(option, bid, ask)), Optional.of(capture)));
        }

        Evidence entryEvidence(Instrument option, String close) {
            var bars = new HashMap<Instant, List<Tick>>();
            fixture.opening().forEach(bar -> bars.put(bar.start(), fixture.syntheticTicks(bar)));
            var signal = fixture.bar("09:35", close, true);
            bars.put(signal.start(), fixture.syntheticTicks(signal));
            var coverage = new NiftyOrbIndexFeed.Coverage(INDEX.id(),
                    at(fixture.tradingDay, LocalTime.of(9, 15)), fixture.now(), true);
            var index = new IndexCapture(scope, fixture.master.version(), StreamMode.FULL, fixture.now(), coverage, bars);
            return new Evidence(Optional.of(index), Optional.of(option(option, "98", "100")),
                    Optional.of(account(scope, fixture.now(), true, List.of(), List.of(), List.of())));
        }

        OptionCapture option(Instrument option, String bid, String ask) {
            return new OptionCapture(scope, fixture.master.version(), StreamMode.FULL, fixture.quote(option, bid, ask));
        }

        Capture account(Scope scope, Instant observed, boolean entitled, List<BrokerOrder> orders,
                        List<BrokerTrade> trades, List<BrokerPosition> positions) {
            var broker = new NiftyOrbBrokerReview.Capture(scope, scope, true, observed, observed, observed, observed,
                    orders, trades, new BrokerPositions(positions, positions));
            return new Capture(broker, new Entitlement(scope, observed, entitled, entitled, entitled, entitled));
        }

        BrokerOrder order(NiftyOrbSession.Order order, String id, TradingReadTypes.OrderStatus status, String price) {
            return order(order, id, status, price, status == FILLED ? order.command().quantity() : 0);
        }

        BrokerOrder order(NiftyOrbSession.Order order, String id, TradingReadTypes.OrderStatus status, String price,
                          long filled) {
            var command = order.command();
            long quantity = command.quantity();
            long remaining = quantity - filled;
            boolean stop = command.orderType() == OrderType.STOP_LIMIT;
            return new BrokerOrder(id, Optional.of(id + "-exchange"), Optional.empty(), command.instrumentId(),
                    command.side() == OrderSide.BUY ? TradingReadTypes.Side.BUY : TradingReadTypes.Side.SELL,
                    stop ? TradingReadTypes.OrderType.STOP_LIMIT : TradingReadTypes.OrderType.LIMIT,
                    TradingReadTypes.Product.INTRADAY, TradingReadTypes.Validity.DAY, TradingReadTypes.Variety.REGULAR,
                    status, quantity, filled, switch (status) {
                        case OPEN, PARTIALLY_FILLED, TRIGGER_PENDING, CANCEL_PENDING -> remaining;
                        default -> 0;
                    },
                    status == CANCELLED ? remaining : 0, 0, command.limitPrice().orElseThrow(),
                    command.triggerPrice().orElse(BigDecimal.ZERO), bd(price), order.claimedAt(),
                    Optional.of(order.claimedAt()), Optional.of(order.correlationId()), Optional.of(fixture.now()));
        }

        BrokerTrade fill(BrokerOrder order, String trade, String price) {
            return fill(order, trade, price, order.quantity());
        }

        BrokerTrade fill(BrokerOrder order, String trade, String price, long units) {
            return new BrokerTrade(trade, order.brokerOrderId(), order.exchangeOrderId(), order.instrumentId(),
                    order.side(), order.product(), units, bd(price), fixture.now(), Optional.of(fixture.now()));
        }

        BrokerPosition position(Instrument option, long bought, long sold) {
            var buy = new BrokerPosition.SideTotals(bought, BigDecimal.ZERO, BigDecimal.ZERO);
            var sell = new BrokerPosition.SideTotals(sold, BigDecimal.ZERO, BigDecimal.ZERO);
            var zero = BigDecimal.ZERO;
            return new BrokerPosition(option.id(), TradingReadTypes.Product.INTRADAY, bought - sold, 0,
                    BigDecimal.ONE, zero, zero, zero, zero, zero, zero, zero, zero, buy, sell, buy, sell);
        }
    }
}
