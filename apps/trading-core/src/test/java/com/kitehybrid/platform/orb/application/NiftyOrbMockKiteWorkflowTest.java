package com.kitehybrid.platform.orb.application;

import com.kitehybrid.platform.broker.domain.read.BrokerOrder;
import com.kitehybrid.platform.broker.domain.read.BrokerPosition;
import com.kitehybrid.platform.broker.domain.read.BrokerTrade;
import com.kitehybrid.platform.broker.infrastructure.kite.MockKiteOrderTransport;
import com.kitehybrid.platform.instrument.domain.Instrument;
import com.kitehybrid.platform.orb.application.NiftyOrbAccountCapture.Capture;
import com.kitehybrid.platform.orb.application.NiftyOrbKiteExecutionBridge.Observation;
import com.kitehybrid.platform.orb.application.NiftyOrbPaperWorkflowTest.Rehearsal;
import com.kitehybrid.platform.orb.application.NiftyOrbRuntime.Outcome;
import com.kitehybrid.platform.orb.application.NiftyOrbSession.ExitReason;
import com.kitehybrid.platform.orb.application.NiftyOrbSession.Leg;
import com.kitehybrid.platform.orb.domain.NiftyOrbEntryRisk.Scope;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.util.LinkedMultiValueMap;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import static com.kitehybrid.platform.broker.domain.read.TradingReadTypes.OrderStatus.CANCELLED;
import static com.kitehybrid.platform.broker.domain.read.TradingReadTypes.OrderStatus.FILLED;
import static com.kitehybrid.platform.broker.domain.read.TradingReadTypes.OrderStatus.PARTIALLY_FILLED;
import static com.kitehybrid.platform.broker.domain.read.TradingReadTypes.OrderStatus.TRIGGER_PENDING;
import static com.kitehybrid.platform.orb.application.NiftyOrbRuntime.Outcome.*;
import static com.kitehybrid.platform.orb.application.NiftyOrbRuntimeTest.*;
import static com.kitehybrid.platform.orb.application.NiftyOrbSession.Leg.ENTRY;
import static com.kitehybrid.platform.orb.application.NiftyOrbSession.Leg.EXIT;
import static com.kitehybrid.platform.orb.application.NiftyOrbSession.Leg.STOP;
import static com.kitehybrid.platform.orb.application.NiftyOrbSession.Status.AWAITING_ACK;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class NiftyOrbMockKiteWorkflowTest {
    private static final String ORDER_URL = MockKiteOrderTransport.BASE + "/orders/regular";

    @ParameterizedTest
    @CsvSource({"true,STOP", "true,TARGET", "true,EOD", "false,STOP", "false,TARGET", "false,EOD"})
    void syntheticCallAndPutReachFlatThroughMockedKiteRequestMapping(boolean call, ExitReason exitReason) {
        var fixture = new Fixture(true);
        var option = call ? CALL : PUT;
        var wire = MockKiteOrderTransport.withInstruments(List.of(CALL, PUT), fixture.now());
        var scope = new Scope(SCOPE.accountId(), wire.session().executionIdentity().orElseThrow(), SCOPE.tradingDay());
        var brokerCapture = new AtomicReference<Capture>();
        var accounts = new NiftyOrbAccountCapture(fixture.clock, Duration.ofSeconds(2));
        var broker = new NiftyOrbKiteExecutionBridge(wire.gateway(), wire.session(), accounts,
                (requestedScope, contract) -> {
                    assertEquals(scope, requestedScope);
                    assertEquals(option, contract);
                    return Optional.ofNullable(brokerCapture.get()).map(capture -> new Observation(fixture.master, capture));
                }, (requestedScope, contract) -> scope.equals(requestedScope) && option.equals(contract), fixture.clock);
        var runtime = new NiftyOrbRuntime(fixture.strategy, fixture.store, broker, fixture.fundingProvider,
                fixture.clock, fixture.settings, fixture.halt);
        var run = new Rehearsal(fixture, Optional.of(runtime), scope);
        int lot = option.lotSize();
        String closingBid = exitReason == ExitReason.TARGET ? "124.55" : "98";
        String closingAsk = exitReason == ExitReason.TARGET ? "125.55" : "100";

        expectPlacement(wire, fixture, option, ENTRY, Map.of(
                "transaction_type", "BUY", "order_type", "LIMIT", "price", "100"), "entry");
        expectCancellation(wire, fixture, ENTRY, "entry");
        expectPlacement(wire, fixture, option, STOP, Map.of(
                "transaction_type", "SELL", "order_type", "SL", "price", "76.55", "trigger_price", "76.6"), "stop");
        if (exitReason != ExitReason.STOP) {
            expectCancellation(wire, fixture, STOP, "stop");
            expectPlacement(wire, fixture, option, EXIT, Map.of(
                    "transaction_type", "SELL", "order_type", "LIMIT", "price", closingBid), "exit");
        }

        var signal = run.entryEvidence(option, call ? "25007" : "24993");
        brokerCapture.set(signal.account().orElseThrow());
        assertEquals(ENTRY_CLAIMED, run.enter(signal));
        assertEquals(HELD, run.enter(signal));
        assertEquals(option, fixture.state().contract());
        assertEquals(call ? "301" : "302", fixture.state().contract().brokerId().value());
        assertEquals(bd("0.05"), fixture.state().contract().tickSize());

        var entry = fixture.order(ENTRY);
        assertTrue(entry.brokerId().isEmpty());
        fixture.tick("09:35:01");
        int partialUnits = 13;
        var partial = run.order(entry, "entry", PARTIALLY_FILLED, "99", partialUnits);
        var firstFill = run.fill(partial, "first-buy", "99", partialUnits);
        var partialPosition = run.position(option, partialUnits, 0);
        assertEquals(CANCEL_CLAIMED, advance(run, brokerCapture, option, "98", "100",
                List.of(partial), List.of(firstFill), partialPosition));
        assertEquals(RECONCILIATION_REQUIRED, advance(run, brokerCapture, option, "98", "100",
                List.of(partial), List.of(firstFill), partialPosition));
        assertEquals(partialUnits, fixture.state().ownedUnits());

        fixture.tick("09:35:02");
        var bought = run.order(entry, "entry", FILLED, "95.80");
        var buyTrades = List.of(firstFill, run.fill(bought, "last-buy", "95", lot - partialUnits));
        var owned = run.position(option, lot, 0);
        assertEquals(STOP_CLAIMED, advance(run, brokerCapture, option, "98", "100", List.of(bought), buyTrades, owned));
        // The 20% stop is based on (13 × 99 + 52 × 95) / 65 = 95.80, the actual weighted fill price.
        assertEquals(0, bd("6227").compareTo(fixture.order(ENTRY).filledValue()));
        assertEquals(lot, fixture.order(STOP).command().quantity());

        var stop = fixture.order(STOP);
        fixture.tick(exitReason == ExitReason.EOD ? "15:05:00" : "09:40:00");
        var stopWorking = run.order(stop, "stop", TRIGGER_PENDING, "0");
        if (exitReason == ExitReason.STOP) {
            assertEquals(HELD, advance(run, brokerCapture, option, "76.60", "77.60",
                    List.of(bought, stopWorking), buyTrades, owned));
        } else {
            if (exitReason == ExitReason.TARGET) {
                // A 30% gain needs at least 124.55 on the 0.05 tick grid.
                assertEquals(HELD, advance(run, brokerCapture, option, "124.50", "125.50",
                        List.of(bought, stopWorking), buyTrades, owned));
            }
            assertEquals(CANCEL_CLAIMED, advance(run, brokerCapture, option, closingBid, closingAsk,
                    List.of(bought, stopWorking), buyTrades, owned));
            assertEquals(exitReason, fixture.state().exitReason().orElseThrow());
            assertEquals(RECONCILIATION_REQUIRED, advance(run, brokerCapture, option, closingBid, closingAsk,
                    List.of(bought, stopWorking), buyTrades, owned));
        }

        fixture.tick(exitReason == ExitReason.EOD ? "15:05:01" : "09:40:01");
        var closedStop = run.order(stop, "stop",
                exitReason == ExitReason.STOP ? FILLED : CANCELLED, exitReason == ExitReason.STOP ? "76.60" : "0");
        var completedOrders = List.of(bought, closedStop);
        var closingOrder = closedStop;
        String closingFill = "76.60";
        if (exitReason != ExitReason.STOP) {
            assertEquals(EXIT_CLAIMED, advance(run, brokerCapture, option, closingBid, closingAsk,
                    completedOrders, buyTrades, owned));
            var exit = fixture.order(EXIT);
            assertEquals(lot, exit.command().quantity());
            fixture.tick(exitReason == ExitReason.EOD ? "15:05:02" : "09:40:02");
            closingOrder = run.order(exit, "exit", FILLED, closingBid);
            closingFill = closingBid;
            completedOrders = List.of(bought, closedStop, closingOrder);
        }

        var finalSell = run.fill(closingOrder, "sell-fill", closingFill);
        var completedTrades = List.of(buyTrades.getFirst(), buyTrades.getLast(), finalSell, finalSell);
        var flat = run.position(option, lot, lot);
        assertEquals(FLAT, advance(run, brokerCapture, option, closingBid, closingAsk,
                completedOrders, completedTrades, flat));
        var closed = fixture.state();
        assertEquals(0, closed.ownedUnits());
        assertEquals(1, closed.orders().get(exitReason == ExitReason.STOP ? STOP : EXIT).fills().size());
        assertEquals(FLAT, advance(run, brokerCapture, option, closingBid, closingAsk,
                completedOrders, completedTrades, flat));
        assertEquals(closed, fixture.state());
        wire.server().verify();
    }

    private static Outcome advance(Rehearsal run, AtomicReference<Capture> capture, Instrument option,
                                   String bid, String ask, List<BrokerOrder> orders, List<BrokerTrade> trades,
                                   BrokerPosition position) {
        capture.set(run.account(run.scope, run.fixture.now(), true, orders, trades, List.of(position)));
        return run.advance(option, bid, ask, true, orders, trades, position);
    }

    private static void expectPlacement(MockKiteOrderTransport wire, Fixture fixture, Instrument option, Leg leg,
                                        Map<String, String> terms, String brokerId) {
        wire.server().expect(requestTo(ORDER_URL)).andExpect(method(HttpMethod.POST))
                .andExpect(request -> {
                    var claim = fixture.order(leg);
                    assertEquals(AWAITING_ACK, claim.status());
                    var form = new LinkedMultiValueMap<String, String>();
                    form.add("exchange", "NFO");
                    form.add("tradingsymbol", option.tradingSymbol());
                    form.add("quantity", Integer.toString(option.lotSize()));
                    form.add("product", "MIS");
                    form.add("validity", "DAY");
                    form.add("tag", claim.correlationId().value());
                    terms.forEach(form::add);
                    content().formData(form).match(request);
                }).andRespond(acknowledge(brokerId));
    }

    private static void expectCancellation(MockKiteOrderTransport wire, Fixture fixture, Leg leg, String brokerId) {
        wire.server().expect(requestTo(ORDER_URL + "/" + brokerId)).andExpect(method(HttpMethod.DELETE))
                .andExpect(request -> {
                    assertTrue(fixture.state().cancelClaims().contains(leg));
                    assertEquals(Optional.of(brokerId), fixture.order(leg).brokerId());
                })
                .andRespond(acknowledge(brokerId));
    }

    private static org.springframework.test.web.client.ResponseCreator acknowledge(String brokerId) {
        return withSuccess("{\"status\":\"success\",\"data\":{\"order_id\":\"" + brokerId + "\"}}", MediaType.APPLICATION_JSON);
    }
}
