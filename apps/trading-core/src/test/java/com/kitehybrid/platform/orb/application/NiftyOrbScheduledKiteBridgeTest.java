package com.kitehybrid.platform.orb.application;

import com.kitehybrid.platform.broker.domain.read.BrokerOrder;
import com.kitehybrid.platform.broker.domain.read.BrokerPosition;
import com.kitehybrid.platform.broker.domain.read.BrokerTrade;
import com.kitehybrid.platform.broker.infrastructure.kite.MockKiteOrderTransport;
import com.kitehybrid.platform.instrument.domain.BrokerInstrumentId;
import com.kitehybrid.platform.instrument.domain.Instrument;
import com.kitehybrid.platform.orb.application.NiftyOrbKiteExecutionBridge.EvidenceSource;
import com.kitehybrid.platform.orb.application.NiftyOrbKiteExecutionBridge.Observation;
import com.kitehybrid.platform.orb.application.NiftyOrbPaperWorkflow.Evidence;
import com.kitehybrid.platform.orb.application.NiftyOrbPaperWorkflowTest.Rehearsal;
import com.kitehybrid.platform.orb.application.NiftyOrbReleaseAuthorization.Request;
import com.kitehybrid.platform.orb.application.NiftyOrbReleaseEvidence.Attestation;
import com.kitehybrid.platform.orb.application.NiftyOrbReleaseEvidence.Repository;
import com.kitehybrid.platform.orb.application.NiftyOrbReleaseEvidence.Requirement;
import com.kitehybrid.platform.orb.application.NiftyOrbReleaseEvidence.Review;
import com.kitehybrid.platform.orb.application.NiftyOrbRuntime.Outcome;
import com.kitehybrid.platform.orb.application.NiftyOrbRuntimeTest.Fixture;
import com.kitehybrid.platform.orb.application.NiftyOrbSession.Leg;
import com.kitehybrid.platform.orb.domain.NiftyOrbContractSelector;
import com.kitehybrid.platform.orb.domain.NiftyOrbEntryRisk.Limits;
import com.kitehybrid.platform.orb.domain.NiftyOrbEntryRisk.Scope;
import com.kitehybrid.platform.orb.infrastructure.NiftyOrbSyntheticPaperScheduler;
import com.kitehybrid.platform.orb.infrastructure.NiftyOrbSyntheticPaperScheduler.FixtureCycle;
import com.kitehybrid.platform.orb.infrastructure.NiftyOrbSyntheticPaperSchedulingConfiguration;
import com.kitehybrid.platform.order.application.OrderExecutionGateway;
import com.kitehybrid.platform.shared.application.RuntimeTradingHalt;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.test.context.assertj.AssertableApplicationContext;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.test.web.client.ResponseActions;
import org.springframework.test.web.client.ResponseCreator;
import org.springframework.util.LinkedMultiValueMap;

import javax.sql.DataSource;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static com.kitehybrid.platform.broker.domain.read.TradingReadTypes.OrderStatus.CANCELLED;
import static com.kitehybrid.platform.broker.domain.read.TradingReadTypes.OrderStatus.FILLED;
import static com.kitehybrid.platform.broker.domain.read.TradingReadTypes.OrderStatus.OPEN;
import static com.kitehybrid.platform.broker.domain.read.TradingReadTypes.OrderStatus.PARTIALLY_FILLED;
import static com.kitehybrid.platform.broker.domain.read.TradingReadTypes.OrderStatus.TRIGGER_PENDING;
import static com.kitehybrid.platform.orb.application.NiftyOrbRuntime.Outcome.CANCEL_CLAIMED;
import static com.kitehybrid.platform.orb.application.NiftyOrbRuntime.Outcome.ENTRY_CLAIMED;
import static com.kitehybrid.platform.orb.application.NiftyOrbRuntime.Outcome.ESCALATION_REQUIRED;
import static com.kitehybrid.platform.orb.application.NiftyOrbRuntime.Outcome.EXIT_CLAIMED;
import static com.kitehybrid.platform.orb.application.NiftyOrbRuntime.Outcome.FLAT;
import static com.kitehybrid.platform.orb.application.NiftyOrbRuntime.Outcome.FLAT_TARGET_MISSED;
import static com.kitehybrid.platform.orb.application.NiftyOrbRuntime.Outcome.HELD;
import static com.kitehybrid.platform.orb.application.NiftyOrbRuntime.Outcome.RECONCILIATION_REQUIRED;
import static com.kitehybrid.platform.orb.application.NiftyOrbRuntime.Outcome.STOP_CLAIMED;
import static com.kitehybrid.platform.orb.application.NiftyOrbRuntimeTest.CALL;
import static com.kitehybrid.platform.orb.application.NiftyOrbRuntimeTest.LIMITS;
import static com.kitehybrid.platform.orb.application.NiftyOrbRuntimeTest.PUT;
import static com.kitehybrid.platform.orb.application.NiftyOrbRuntimeTest.SCOPE;
import static com.kitehybrid.platform.orb.application.NiftyOrbSession.ExitReason.EOD;
import static com.kitehybrid.platform.orb.application.NiftyOrbSession.Leg.ENTRY;
import static com.kitehybrid.platform.orb.application.NiftyOrbSession.Leg.EXIT;
import static com.kitehybrid.platform.orb.application.NiftyOrbSession.Leg.STOP;
import static com.kitehybrid.platform.orb.application.NiftyOrbSession.Status.AWAITING_ACK;
import static com.kitehybrid.platform.orb.application.NiftyOrbSession.Status.WORKING;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class NiftyOrbScheduledKiteBridgeTest {
    private static final DateTimeFormatter OPTION_MONTH = DateTimeFormatter.ofPattern("uuMMM", Locale.ENGLISH);
    private static final String[] OPT_INS = {
            "kite.nifty-orb.paper.enabled=true",
            "kite.nifty-orb.paper.isolated.enabled=true",
            "kite.nifty-orb.paper.funding.reader.enabled=true",
            "kite.nifty-orb.paper.synthetic.enabled=true",
            "kite.nifty-orb.paper.synthetic.scheduler-enabled=true"
    };

    private enum ReleaseState { MISSING, WITHDRAWN, WITHDRAWN_DURING_CAPTURE, APPROVED }
    private enum OptionSide { CE, PE }
    private enum NextReview { STALE, FRESH }
    private enum RolloverAction { READINESS_ONLY, CANCELLED_REMAINDER, FILLED_REMAINDER }

    @ParameterizedTest
    @ValueSource(strings = {"paper", "test"})
    void schedulerRequiresThePaperProfileAndExplicitOptIn(String profile) {
        var runner = new ApplicationContextRunner().withUserConfiguration(NiftyOrbSyntheticPaperSchedulingConfiguration.class)
                .withPropertyValues("spring.profiles.active=" + profile);
        if (!profile.equals("paper")) runner = runner.withPropertyValues(OPT_INS);
        runner.run(context -> assertThat(context).hasNotFailed().doesNotHaveBean(NiftyOrbSyntheticPaperScheduler.class));
    }

    @ParameterizedTest
    @EnumSource(ReleaseState.class)
    void scheduledBridgeChecksCurrentReleaseAndReconcilesTheSameClaimAfterRestart(ReleaseState releaseState) {
        var fixture = new Fixture(true);
        var wire = MockKiteOrderTransport.withInstruments(List.of(CALL), fixture.now());
        var scope = new Scope(SCOPE.accountId(), wire.session().executionIdentity().orElseThrow(), SCOPE.tradingDay());
        var feed = new Rehearsal(fixture, Optional.empty(), scope);
        var market = new AtomicReference<>(feed.entryEvidence(CALL, "25007"));
        var writes = new AtomicInteger();
        fixture.store.afterAppend = writes::incrementAndGet;

        var request = new Request(scope, CALL);
        var now = fixture.now();
        var approved = approval(request, 1, now);
        var withdrawn = new Review(request, 1, now, Optional.of(now), approved.attestations());
        var current = new AtomicReference<>(switch (releaseState) {
            case MISSING -> null;
            case WITHDRAWN -> withdrawn;
            default -> approved;
        });
        var reviews = mock(Repository.class);
        when(reviews.findCurrent(request)).thenAnswer(call -> Optional.ofNullable(current.get()));
        var evidence = mock(EvidenceSource.class);
        when(evidence.capture(scope, CALL)).thenAnswer(call -> {
            if (releaseState == ReleaseState.WITHDRAWN_DURING_CAPTURE) current.set(withdrawn);
            return market.get().account().map(capture -> new Observation(fixture.master, capture));
        });

        var sends = new AtomicInteger();
        if (releaseState == ReleaseState.APPROVED) {
            expectPlacement(wire, fixture, CALL, ENTRY, Map.of(
                    "transaction_type", "BUY", "order_type", "LIMIT", "price", "100"), () -> {
                        assertThat(writes).hasValue(1);
                        sends.incrementAndGet();
                    })
                    .andRespond(withServerError());
        }

        var runner = scheduledBridge(wire, feed, CALL, market, evidence, reviews);

        var expectedSends = releaseState == ReleaseState.APPROVED ? 1 : 0;
        var claimed = new AtomicReference<NiftyOrbSession>();
        runner.run(context -> {
            assertThat(context).hasNotFailed().doesNotHaveBean(DataSource.class).doesNotHaveBean(OrderExecutionGateway.class);
            var callback = registeredCallback(context);
            assertThat(tick(context, callback)).isEqualTo(RECONCILIATION_REQUIRED);
            var state = fixture.state();
            assertThat(state.orders()).containsOnlyKeys(ENTRY);
            assertThat(fixture.order(ENTRY).status()).isEqualTo(AWAITING_ACK);
            assertThat(fixture.order(ENTRY).brokerId()).isEmpty();
            assertThat(tick(context, callback)).isEqualTo(RECONCILIATION_REQUIRED);
            assertThat(fixture.state()).isEqualTo(state);
            assertThat(writes).hasValue(1);
            assertThat(sends).hasValue(expectedSends);
            claimed.set(state);
        });

        runner.run(context -> {
            var callback = registeredCallback(context);
            assertThat(fixture.state()).isEqualTo(claimed.get());
            assertThat(tick(context, callback)).isEqualTo(RECONCILIATION_REQUIRED);
            if (releaseState == ReleaseState.APPROVED) {
                fixture.tick("09:35:01");
                var entry = claimed.get().orders().get(ENTRY);
                var reported = feed.order(entry, "mock-recovered-entry", OPEN, "0");
                market.set(new Evidence(Optional.empty(), Optional.of(feed.option(CALL, "98", "100")),
                        Optional.of(feed.account(scope, fixture.now(), true, List.of(reported), List.of(),
                                List.of(feed.position(CALL, 0, 0))))));
                assertThat(tick(context, callback)).isEqualTo(HELD);
                var reconciled = fixture.order(ENTRY);
                assertThat(reconciled.id()).isEqualTo(entry.id());
                assertThat(reconciled.correlationId()).isEqualTo(entry.correlationId());
                assertThat(reconciled.status()).isEqualTo(WORKING);
                assertThat(reconciled.brokerId()).contains("mock-recovered-entry");
                assertThat(tick(context, callback)).isEqualTo(HELD);
                assertThat(writes).hasValue(2);
            } else {
                current.set(approval(request, 2, now));
                assertThat(tick(context, callback)).isEqualTo(RECONCILIATION_REQUIRED);
                assertThat(fixture.state()).isEqualTo(claimed.get());
                assertThat(writes).hasValue(1);
            }
            assertThat(sends).hasValue(expectedSends);
        });
        verify(reviews, atLeastOnce()).findCurrent(request);
        verify(evidence, times(releaseState == ReleaseState.WITHDRAWN_DURING_CAPTURE ? 1 : expectedSends)).capture(scope, CALL);
        wire.server().verify();
    }

    @ParameterizedTest
    @CsvSource({"CE,STALE,READINESS_ONLY,READINESS_ONLY,READINESS_ONLY,READINESS_ONLY",
            "PE,STALE,READINESS_ONLY,READINESS_ONLY,READINESS_ONLY,READINESS_ONLY",
            "CE,FRESH,READINESS_ONLY,READINESS_ONLY,READINESS_ONLY,READINESS_ONLY",
            "PE,FRESH,CANCELLED_REMAINDER,READINESS_ONLY,READINESS_ONLY,READINESS_ONLY",
            "PE,FRESH,FILLED_REMAINDER,CANCELLED_REMAINDER,READINESS_ONLY,READINESS_ONLY",
            "PE,FRESH,FILLED_REMAINDER,FILLED_REMAINDER,CANCELLED_REMAINDER,READINESS_ONLY",
            "PE,FRESH,FILLED_REMAINDER,FILLED_REMAINDER,FILLED_REMAINDER,CANCELLED_REMAINDER",
            "PE,FRESH,FILLED_REMAINDER,FILLED_REMAINDER,FILLED_REMAINDER,FILLED_REMAINDER"})
    void scheduledProtectiveExitReachesFlatAndNextSessionHonorsItsReview(OptionSide side, NextReview nextReview,
                                                                         RolloverAction rolloverAction,
                                                                         RolloverAction postRolloverAction,
                                                                         RolloverAction latestRolloverAction,
                                                                         RolloverAction nextRemainderAction) {
        var fixture = new Fixture(true);
        boolean lateStopFill = side == OptionSide.CE;
        var option = lateStopFill ? CALL : PUT;
        var wire = MockKiteOrderTransport.withInstruments(List.of(option), fixture.now());
        var scope = new Scope(SCOPE.accountId(), wire.session().executionIdentity().orElseThrow(), SCOPE.tradingDay());
        var feed = new Rehearsal(fixture, Optional.empty(), scope);
        var market = new AtomicReference<>(feed.entryEvidence(option, lateStopFill ? "25007" : "24993"));
        var request = new Request(scope, option);
        var current = new AtomicReference<>(approval(request, 1, fixture.now()));
        var reviews = mock(Repository.class);
        when(reviews.findCurrent(request)).thenAnswer(call -> Optional.of(current.get()));
        var bridgeEvidence = mock(EvidenceSource.class);
        when(bridgeEvidence.capture(scope, option)).thenAnswer(call ->
                market.get().account().map(capture -> new Observation(fixture.master, capture)));
        var runner = scheduledBridge(wire, feed, option, market, bridgeEvidence, reviews);
        var sellSends = new AtomicInteger();
        var writes = new AtomicInteger();
        fixture.store.afterAppend = writes::incrementAndGet;
        int lot = option.lotSize();

        expectPlacement(wire, fixture, option, ENTRY, Map.of(
                "transaction_type", "BUY", "order_type", "LIMIT", "price", "100"), () -> { })
                .andRespond(acknowledge("entry"));
        expectCancellation(wire, fixture, ENTRY, "entry");
        expectPlacement(wire, fixture, option, STOP, Map.of(
                "transaction_type", "SELL", "order_type", "SL", "price", "76.55", "trigger_price", "76.6"),
                sellSends::incrementAndGet).andRespond(acknowledge("stop"));
        expectCancellation(wire, fixture, STOP, "stop");
        if (!lateStopFill) {
            expectPlacement(wire, fixture, option, EXIT, Map.of(
                    "transaction_type", "SELL", "order_type", "LIMIT", "price", "98"),
                    sellSends::incrementAndGet).andRespond(acknowledge("exit"));
        }

        var protectedPosition = new AtomicReference<ProtectedPosition>();
        runner.run(context -> {
            var callback = registeredCallback(context);
            assertThat(tick(context, callback)).isEqualTo(ENTRY_CLAIMED);
            var entry = fixture.order(ENTRY);
            fixture.tick("09:35:01");
            var partial = feed.order(entry, "entry", PARTIALLY_FILLED, "99", 13);
            var firstFill = feed.fill(partial, "partial-buy", "99", 13);
            market.set(observe(feed, option, List.of(partial), List.of(firstFill), feed.position(option, 13, 0)));
            assertThat(tick(context, callback)).isEqualTo(CANCEL_CLAIMED);
            assertThat(fixture.state().ownedUnits()).isEqualTo(13);
            assertThat(tick(context, callback)).isEqualTo(RECONCILIATION_REQUIRED);
            assertThat(sellSends).hasValue(0);
            assertThat(writes).hasValue(2);

            fixture.tick("09:35:02");
            var bought = feed.order(entry, "entry", FILLED, "95.80");
            var buyFills = List.of(firstFill, feed.fill(bought, "remainder-buy", "95", lot - 13));
            market.set(observe(feed, option, List.of(bought), buyFills, feed.position(option, lot, 0)));
            assertThat(tick(context, callback)).isEqualTo(STOP_CLAIMED);
            assertThat(fixture.state().ownedUnits()).isEqualTo(lot);
            assertThat(fixture.order(ENTRY).filledValue()).isEqualByComparingTo("6227");
            assertThat(fixture.order(STOP).status()).isEqualTo(AWAITING_ACK);
            assertThat(fixture.order(STOP).brokerId()).isEmpty();
            assertThat(sellSends).hasValue(1);
            assertThat(writes).hasValue(3);
            protectedPosition.set(new ProtectedPosition(fixture.state(), bought, buyFills));
        });

        var opened = protectedPosition.get();
        var cancelling = new AtomicReference<NiftyOrbSession>();
        runner.run(context -> {
            var callback = registeredCallback(context);
            assertThat(fixture.state()).isEqualTo(opened.claim());
            assertThat(tick(context, callback)).isEqualTo(RECONCILIATION_REQUIRED);
            assertThat(fixture.state()).isEqualTo(opened.claim());
            assertThat(sellSends).hasValue(1);
            assertThat(writes).hasValue(3);

            fixture.tick("15:05:00");
            current.set(approval(request, 2, fixture.now()));
            var stop = feed.order(fixture.order(STOP), "stop", TRIGGER_PENDING, "0");
            market.set(observe(feed, option, List.of(opened.buy(), stop), opened.fills(), feed.position(option, lot, 0)));
            assertThat(tick(context, callback)).isEqualTo(CANCEL_CLAIMED);
            assertThat(fixture.state().cancelClaims()).contains(STOP);
            assertThat(fixture.order(STOP).brokerId()).contains("stop");
            assertThat(sellSends).hasValue(1);
            assertThat(writes).hasValue(4);
            cancelling.set(fixture.state());
        });

        runner.run(context -> {
            var callback = registeredCallback(context);
            assertThat(fixture.state()).isEqualTo(cancelling.get());
            assertThat(tick(context, callback)).isEqualTo(RECONCILIATION_REQUIRED);
            assertThat(fixture.state()).isEqualTo(cancelling.get());
            assertThat(sellSends).hasValue(1);
            assertThat(writes).hasValue(4);

            var orders = new ArrayList<>(List.of(opened.buy()));
            if (!lateStopFill) {
                fixture.tick("15:05:01");
                orders.add(feed.order(fixture.order(STOP), "stop", CANCELLED, "0"));
                market.set(observe(feed, option, orders, opened.fills(), feed.position(option, lot, 0)));
                assertThat(tick(context, callback)).isEqualTo(EXIT_CLAIMED);
                assertThat(fixture.order(EXIT).command().quantity()).isEqualTo(lot);
                assertThat(tick(context, callback)).isEqualTo(RECONCILIATION_REQUIRED);
                assertThat(sellSends).hasValue(2);
                assertThat(writes).hasValue(5);
            }
            fixture.tick("15:14:59");
            var closeLeg = lateStopFill ? STOP : EXIT;
            String premium = lateStopFill ? "76.60" : "98";
            var filled = feed.order(fixture.order(closeLeg), lateStopFill ? "stop" : "exit", FILLED, premium);
            orders.add(filled);
            var closeFill = feed.fill(filled, "eod-sell", premium);
            var trades = new ArrayList<>(opened.fills());
            trades.add(closeFill);
            trades.add(closeFill);
            market.set(observe(feed, option, orders, trades, feed.position(option, lot, lot)));
            assertThat(tick(context, callback)).isEqualTo(FLAT);
            var flat = fixture.state();
            assertThat(flat.exitReason()).contains(EOD);
            assertThat(flat.closed()).isTrue();
            assertThat(flat.confirmsFlat()).isTrue();
            assertThat(flat.ownedUnits()).isZero();
            assertThat(flat.orders().get(closeLeg).fills()).hasSize(1);
            if (lateStopFill) assertThat(flat.orders()).doesNotContainKey(EXIT);
            assertThat(tick(context, callback)).isEqualTo(FLAT);
            assertThat(fixture.state()).isEqualTo(flat);
            assertThat(sellSends).hasValue(lateStopFill ? 1 : 2);
            assertThat(writes).hasValue(lateStopFill ? 5 : 6);
        });
        wire.server().verify();

        var flat = fixture.state();
        int closedWrites = writes.get();
        runner.run(context -> {
            var callback = registeredCallback(context);
            assertThat(fixture.state()).isEqualTo(flat);
            assertThat(tick(context, callback)).isEqualTo(FLAT);
            assertThat(fixture.state()).isEqualTo(flat);
            assertThat(writes).hasValue(closedWrites);
            assertThat(sellSends).hasValue(lateStopFill ? 1 : 2);
        });
        wire.server().verify();
        verifyNextSession(side, nextReview, rolloverAction, postRolloverAction, latestRolloverAction,
                nextRemainderAction, fixture, option, current.get(), flat, writes);
    }

    private static void verifyNextSession(OptionSide side, NextReview nextReview, RolloverAction rolloverAction,
                                          RolloverAction postRolloverAction, RolloverAction latestRolloverAction,
                                          RolloverAction nextRemainderAction, Fixture previous,
                                          Instrument previousOption, Review priorApproval, NiftyOrbSession flat,
                                          AtomicInteger writes) {
        var day = flat.scope().tradingDay().plusDays(1);
        var option = nextContract(previousOption, side, day.plusDays(2), side == OptionSide.CE ? "401" : "402");
        var fixture = new Fixture(true, day, previous.store, List.of(option));
        var wire = MockKiteOrderTransport.withInstruments(List.of(option), fixture.now());
        var scope = new Scope(flat.scope().accountId(), wire.session().executionIdentity().orElseThrow(), day);
        assertThat(scope.sessionId()).isNotEqualTo(flat.scope().sessionId());
        var feed = new Rehearsal(fixture, Optional.empty(), scope);
        var signal = feed.entryEvidence(option, side == OptionSide.CE ? "25007" : "24993");
        var market = new AtomicReference<>(signal);
        var currentAccount = signal.account().orElseThrow();
        var oldScopeAccount = feed.account(flat.scope(), fixture.now(), true, List.of(), List.of(), List.of());
        var request = new Request(scope, option);
        boolean fresh = nextReview == NextReview.FRESH;
        var freshApproval = approval(request, 2, fixture.now());
        var staleApproval = side == OptionSide.CE ? priorApproval : approval(request, 1, fixture.now().minusSeconds(30));
        var current = new AtomicReference<>(fresh ? freshApproval : staleApproval);
        var reviews = mock(Repository.class);
        when(reviews.findCurrent(request)).thenAnswer(call -> Optional.of(current.get()));
        var brokerEvidence = mock(EvidenceSource.class);
        when(brokerEvidence.capture(scope, option)).thenAnswer(call ->
                market.get().account().map(capture -> new Observation(fixture.master, capture)));
        int closedWrites = writes.get();
        var sends = new AtomicInteger();
        var protectiveSends = new AtomicInteger();
        boolean remainderFilled = side == OptionSide.PE;
        if (fresh) {
            expectPlacement(wire, fixture, option, ENTRY, Map.of(
                    "transaction_type", "BUY", "order_type", "LIMIT", "price", "100"), () -> {
                        assertThat(writes).hasValue(closedWrites + 1);
                        assertThat(fixture.state().scope()).isEqualTo(scope);
                        sends.incrementAndGet();
                    }).andRespond(acknowledge("next-entry"));
            expectCancellation(wire, fixture, ENTRY, "next-entry");
            if (remainderFilled) {
                expectPlacement(wire, fixture, option, STOP, Map.of(
                        "transaction_type", "SELL", "order_type", "SL", "price", "76.55", "trigger_price", "76.6"),
                        () -> {
                            assertThat(fixture.state().ownedUnits()).isEqualTo(fixture.order(STOP).command().quantity());
                            assertThat(fixture.order(ENTRY).status()).isEqualTo(NiftyOrbSession.Status.FILLED);
                            protectiveSends.incrementAndGet();
                        }).andRespond(acknowledge("next-stop"));
                expectCancellation(wire, fixture, STOP, "next-stop");
            }
        }
        var runner = scheduledBridge(wire, feed, option, market, brokerEvidence, reviews);
        var pending = new AtomicReference<NiftyOrbSession>();

        runner.run(context -> {
            var callback = registeredCallback(context);
            assertThat(fixture.state()).isEqualTo(flat);
            assertThat(feed.workflow.nextSessionReady(scope, fixture.master, oldScopeAccount)).isFalse();
            assertThat(feed.workflow.nextSessionReady(scope, fixture.master, currentAccount)).isTrue();
            assertThat(writes).hasValue(closedWrites);
            assertThat(tick(context, callback)).isEqualTo(fresh ? ENTRY_CLAIMED : RECONCILIATION_REQUIRED);
            var next = fixture.state();
            assertThat(next.scope()).isEqualTo(scope);
            assertThat(next.version()).isEqualTo(flat.version() + 1);
            assertThat(next.orders()).containsOnlyKeys(ENTRY);
            assertThat(next.ownedUnits()).isZero();
            assertThat(fixture.order(ENTRY).id()).isNotEqualTo(flat.orders().get(ENTRY).id());
            assertThat(fixture.order(ENTRY).correlationId()).isNotEqualTo(flat.orders().get(ENTRY).correlationId());
            assertThat(fixture.order(ENTRY).status()).isEqualTo(AWAITING_ACK);
            assertThat(fixture.order(ENTRY).brokerId()).isEmpty();
            assertThat(writes).hasValue(closedWrites + 1);
            assertThat(tick(context, callback)).isEqualTo(RECONCILIATION_REQUIRED);
            assertThat(fixture.state()).isEqualTo(next);
            assertThat(sends).hasValue(fresh ? 1 : 0);
            pending.set(next);
        });
        if (!fresh) current.set(freshApproval);
        runner.run(context -> {
            var callback = registeredCallback(context);
            assertThat(fixture.state()).isEqualTo(pending.get());
            assertThat(tick(context, callback)).isEqualTo(RECONCILIATION_REQUIRED);
            assertThat(fixture.state()).isEqualTo(pending.get());
            assertThat(writes).hasValue(closedWrites + 1);
            if (fresh) {
                fixture.tick("09:35:01");
                var claim = pending.get().orders().get(ENTRY);
                var reported = feed.order(claim, "next-entry", OPEN, "0");
                market.set(observe(feed, option, List.of(reported), List.of(), feed.position(option, 0, 0)));
                assertThat(tick(context, callback)).isEqualTo(HELD);
                var reconciled = fixture.order(ENTRY);
                assertThat(reconciled.id()).isEqualTo(claim.id());
                assertThat(reconciled.correlationId()).isEqualTo(claim.correlationId());
                assertThat(reconciled.status()).isEqualTo(WORKING);
                assertThat(reconciled.brokerId()).contains("next-entry");
                var accepted = fixture.state();
                assertThat(tick(context, callback)).isEqualTo(HELD);
                assertThat(fixture.state()).isEqualTo(accepted);
                assertThat(writes).hasValue(closedWrites + 2);
            }
            assertThat(sends).hasValue(fresh ? 1 : 0);
        });
        if (fresh) {
            verifyPartialFillProtection(runner, feed, option, market, remainderFilled, writes);
            verifyEodProtection(runner, feed, option, market,
                    remainderFilled ? Optional.of("next-stop") : Optional.empty(), current, writes);
            var rollover = verifyRollover(side, remainderFilled, rolloverAction, true, fixture, option, writes);
            if (side == OptionSide.PE) {
                boolean flatAfterRollover = rolloverAction == RolloverAction.FILLED_REMAINDER;
                var postRollover = verifyRollover(side, flatAfterRollover, postRolloverAction, true,
                        rollover, rollover.state().contract(), writes);
                if (postRolloverAction != RolloverAction.READINESS_ONLY) {
                    boolean flatAfterPostRollover = postRolloverAction == RolloverAction.FILLED_REMAINDER;
                    var latest = verifyRollover(side, flatAfterPostRollover, latestRolloverAction, true,
                            postRollover, postRollover.state().contract(), writes);
                    if (latestRolloverAction != RolloverAction.READINESS_ONLY) {
                        boolean flatAfterLatest = latestRolloverAction == RolloverAction.FILLED_REMAINDER;
                        verifyRollover(side, flatAfterLatest, nextRemainderAction, false,
                                latest, latest.state().contract(), writes);
                    }
                }
            }
            assertThat(sends).hasValue(1);
            assertThat(protectiveSends).hasValue(remainderFilled ? 1 : 0);
            verify(reviews, atLeastOnce()).findCurrent(request);
            verify(brokerEvidence, times(remainderFilled ? 4 : 2)).capture(scope, option);
        } else {
            verify(reviews).findCurrent(request);
            verifyNoInteractions(brokerEvidence);
        }
        wire.server().verify();
    }

    private static Fixture verifyRollover(OptionSide side, boolean flat, RolloverAction action, boolean throughEod,
                                          Fixture previous, Instrument previousOption, AtomicInteger writes) {
        var eod = previous.state();
        assertThat(eod.closed()).isEqualTo(flat);
        assertThat(eod.confirmsFlat()).isEqualTo(flat);
        assertThat(eod.ownedUnits()).isEqualTo(flat ? 0 : 13);
        var day = eod.scope().tradingDay().plusDays(1);
        String token = Long.toString(Long.parseLong(previousOption.brokerId().value()) + 100);
        var option = nextContract(previousOption, side, day.plusDays(2), token);
        var fixture = new Fixture(true, day, previous.store, List.of(option));
        var wire = MockKiteOrderTransport.withInstruments(List.of(option), fixture.now());
        var scope = new Scope(eod.scope().accountId(), wire.session().executionIdentity().orElseThrow(), day);
        assertThat(scope.sessionId()).isNotEqualTo(eod.scope().sessionId());
        var feed = new Rehearsal(fixture, Optional.empty(), scope);
        var breakout = feed.entryEvidence(option, side == OptionSide.PE ? "24993" : "25007");
        // Assess readiness without dispatching from the flat-session replay.
        var scheduledEvidence = flat ? feed.entryEvidence(option, "25000") : breakout;
        var market = new AtomicReference<>(scheduledEvidence);
        var request = new Request(scope, option);
        var reviews = mock(Repository.class);
        var current = new AtomicReference<>(approval(request, 1, fixture.now()));
        when(reviews.findCurrent(request)).thenAnswer(call -> Optional.of(current.get()));
        var brokerEvidence = mock(EvidenceSource.class);
        when(brokerEvidence.capture(scope, option)).thenAnswer(call ->
                market.get().account().map(capture -> new Observation(fixture.master, capture)));
        var runner = scheduledBridge(wire, feed, option, market, brokerEvidence, reviews);
        var account = scheduledEvidence.account().orElseThrow();
        int eodWrites = writes.get();

        for (int restart = 0; restart < 2; restart++) {
            runner.run(context -> {
                var callback = registeredCallback(context);
                assertThat(fixture.state()).isEqualTo(eod);
                var bars = feed.feed.entryBars(scope, fixture.master, breakout.index().orElseThrow()).orElseThrow();
                var range = fixture.strategy.openingRange(fixture.calendar, day, bars.opening(), fixture.now()).orElseThrow();
                var confirmed = fixture.strategy.breakout(range, bars.signal(), fixture.now()).orElseThrow();
                assertThat(NiftyOrbContractSelector.select(fixture.master, fixture.calendar, confirmed.type(),
                        confirmed.underlyingClose(), fixture.now())).contains(option);
                assertThat(feed.feed.optionQuote(scope, fixture.master, option, breakout.option().orElseThrow())).isPresent();
                assertThat(feed.accounts.entryEligible(scope, account)).isTrue();
                assertThat(feed.workflow.nextSessionReady(scope, fixture.master, account)).isEqualTo(flat);
                var outcome = flat ? HELD : ESCALATION_REQUIRED;
                assertThat(tick(context, callback)).isEqualTo(outcome);
                assertThat(tick(context, callback)).isEqualTo(outcome);
                assertThat(fixture.state()).isEqualTo(eod);
                assertThat(writes).hasValue(eodWrites);
                assertThat(fixture.fundingSource.captures).isZero();
            });
        }
        verifyNoInteractions(reviews, brokerEvidence);
        if (action != RolloverAction.READINESS_ONLY) {
            assertThat(flat).isTrue();
            fixture.tick("09:35:01");
            current.set(approval(request, 2, fixture.now()));
            market.set(feed.entryEvidence(option, "24993"));
            boolean remainderFilled = action == RolloverAction.FILLED_REMAINDER;
            var stopBrokerId = verifyRolloverEntryAndProtection(runner, wire, feed, option, market,
                    remainderFilled, throughEod, writes);
            int expectedCaptures = remainderFilled ? 3 : 2;
            if (throughEod) {
                verifyEodProtection(runner, feed, option, market, stopBrokerId, current, writes);
                if (remainderFilled) expectedCaptures++;
            }
            verify(reviews, atLeastOnce()).findCurrent(request);
            verify(brokerEvidence, times(expectedCaptures)).capture(scope, option);
        }
        wire.server().verify();
        return fixture;
    }

    private static Optional<String> verifyRolloverEntryAndProtection(ApplicationContextRunner runner,
            MockKiteOrderTransport wire, Rehearsal feed, Instrument option, AtomicReference<Evidence> market,
            boolean remainderFilled, boolean throughEod, AtomicInteger writes) {
        var fixture = feed.fixture;
        var eod = fixture.state();
        var sends = new AtomicInteger();
        var protectiveSends = new AtomicInteger();
        String entryBrokerId = "rollover-entry-" + option.brokerId().value();
        String stopBrokerId = "rollover-stop-" + option.brokerId().value();
        int closedWrites = writes.get();
        expectPlacement(wire, fixture, option, ENTRY, Map.of(
                "transaction_type", "BUY", "order_type", "LIMIT", "price", "100"), () -> {
                    assertThat(fixture.state().scope()).isEqualTo(feed.scope);
                    assertThat(fixture.state().version()).isEqualTo(eod.version() + 1);
                    assertThat(writes).hasValue(closedWrites + 1);
                    sends.incrementAndGet();
                }).andRespond(acknowledge(entryBrokerId));
        expectCancellation(wire, fixture, ENTRY, entryBrokerId);
        if (remainderFilled) {
            expectPlacement(wire, fixture, option, STOP, Map.of(
                    "transaction_type", "SELL", "order_type", "SL", "price", "76.55", "trigger_price", "76.6"),
                    () -> {
                        assertThat(fixture.state().ownedUnits()).isEqualTo(fixture.order(STOP).command().quantity());
                        assertThat(fixture.order(ENTRY).status()).isEqualTo(NiftyOrbSession.Status.FILLED);
                        protectiveSends.incrementAndGet();
                    }).andRespond(acknowledge(stopBrokerId));
            if (throughEod) expectCancellation(wire, fixture, STOP, stopBrokerId);
        }

        runner.run(context -> {
            var callback = registeredCallback(context);
            assertThat(fixture.state()).isEqualTo(eod);
            assertThat(tick(context, callback)).isEqualTo(ENTRY_CLAIMED);
            var pending = fixture.state();
            assertThat(pending.orders()).containsOnlyKeys(ENTRY);
            var entry = fixture.order(ENTRY);
            assertThat(entry.id()).isNotEqualTo(eod.orders().get(ENTRY).id());
            assertThat(entry.correlationId()).isNotEqualTo(eod.orders().get(ENTRY).correlationId());
            assertThat(entry.status()).isEqualTo(AWAITING_ACK);
            assertThat(entry.brokerId()).isEmpty();
            assertThat(tick(context, callback)).isEqualTo(RECONCILIATION_REQUIRED);
            assertThat(fixture.state()).isEqualTo(pending);
            assertThat(writes).hasValue(closedWrites + 1);
            assertThat(sends).hasValue(1);
        });

        var pending = fixture.state();
        runner.run(context -> {
            var callback = registeredCallback(context);
            assertThat(fixture.state()).isEqualTo(pending);
            assertThat(tick(context, callback)).isEqualTo(RECONCILIATION_REQUIRED);
            assertThat(fixture.state()).isEqualTo(pending);
            assertThat(writes).hasValue(closedWrites + 1);

            fixture.tick("09:35:02");
            var claim = pending.orders().get(ENTRY);
            var reported = feed.order(claim, entryBrokerId, OPEN, "0");
            market.set(observe(feed, option, List.of(reported), List.of(), feed.position(option, 0, 0)));
            assertThat(tick(context, callback)).isEqualTo(HELD);
            var reconciled = fixture.order(ENTRY);
            assertThat(reconciled.id()).isEqualTo(claim.id());
            assertThat(reconciled.correlationId()).isEqualTo(claim.correlationId());
            assertThat(reconciled.status()).isEqualTo(WORKING);
            assertThat(reconciled.brokerId()).contains(entryBrokerId);
            var accepted = fixture.state();
            assertThat(accepted.orders()).containsOnlyKeys(ENTRY);
            assertThat(tick(context, callback)).isEqualTo(HELD);
            assertThat(fixture.state()).isEqualTo(accepted);
            assertThat(writes).hasValue(closedWrites + 2);
            assertThat(sends).hasValue(1);
        });
        verifyPartialFillProtection(runner, feed, option, market, remainderFilled, writes);
        assertThat(sends).hasValue(1);
        assertThat(protectiveSends).hasValue(remainderFilled ? 1 : 0);
        return remainderFilled ? Optional.of(stopBrokerId) : Optional.empty();
    }

    private static Instrument nextContract(Instrument previous, OptionSide side, LocalDate expiry, String token) {
        var strike = previous.strike().orElseThrow();
        String symbol = "NIFTY" + OPTION_MONTH.format(expiry).toUpperCase(Locale.ROOT) + strike.toPlainString() + side;
        return Instrument.create(new BrokerInstrumentId("ZERODHA", token), symbol, "NFO", "OPTIONS", previous.type(),
                Optional.of(expiry), previous.strike(), previous.tickSize(), previous.lotSize());
    }

    private static void verifyPartialFillProtection(ApplicationContextRunner runner, Rehearsal feed,
                                                     Instrument option, AtomicReference<Evidence> market,
                                                     boolean remainderFilled, AtomicInteger writes) {
        var fixture = feed.fixture;
        var entry = fixture.order(ENTRY);
        String brokerId = entry.brokerId().orElseThrow();
        int entryWrites = writes.get();
        fixture.clock.now = fixture.now().plusSeconds(1);
        var partial = feed.order(entry, brokerId, PARTIALLY_FILLED, "99", 13);
        var firstFill = feed.fill(partial, brokerId + "-partial-buy", "99", 13);
        market.set(observe(feed, option, List.of(partial), List.of(firstFill), feed.position(option, 13, 0)));

        var cancelling = new AtomicReference<NiftyOrbSession>();
        runner.run(context -> {
            var callback = registeredCallback(context);
            assertThat(tick(context, callback)).isEqualTo(CANCEL_CLAIMED);
            var state = fixture.state();
            assertThat(state.cancelClaims()).containsExactly(ENTRY);
            assertThat(state.ownedUnits()).isEqualTo(13);
            assertThat(state.orders()).containsOnlyKeys(ENTRY);
            assertThat(tick(context, callback)).isEqualTo(RECONCILIATION_REQUIRED);
            assertThat(fixture.state()).isEqualTo(state);
            assertThat(writes).hasValue(entryWrites + 1);
            cancelling.set(state);
        });

        runner.run(context -> {
            var callback = registeredCallback(context);
            assertThat(fixture.state()).isEqualTo(cancelling.get());
            assertThat(tick(context, callback)).isEqualTo(RECONCILIATION_REQUIRED);
            assertThat(fixture.state()).isEqualTo(cancelling.get());
            assertThat(writes).hasValue(entryWrites + 1);

            fixture.clock.now = fixture.now().plusSeconds(1);
            if (remainderFilled) {
                int lot = option.lotSize();
                var bought = feed.order(entry, brokerId, FILLED, "95.80");
                var fills = List.of(firstFill, feed.fill(bought, brokerId + "-remainder-buy", "95", lot - 13));
                market.set(observe(feed, option, List.of(bought), fills, feed.position(option, lot, 0)));
                assertThat(tick(context, callback)).isEqualTo(STOP_CLAIMED);
                assertThat(fixture.state().ownedUnits()).isEqualTo(lot);
                assertThat(fixture.order(ENTRY).fills()).hasSize(2);
                assertThat(fixture.order(STOP).command().quantity()).isEqualTo(lot);
                assertThat(fixture.order(STOP).status()).isEqualTo(AWAITING_ACK);
                assertThat(fixture.order(STOP).brokerId()).isEmpty();
            } else {
                var cancelled = feed.order(entry, brokerId, CANCELLED, "99", 13);
                market.set(observe(feed, option, List.of(cancelled), List.of(firstFill, firstFill),
                        feed.position(option, 13, 0)));
                assertThat(tick(context, callback)).isEqualTo(RECONCILIATION_REQUIRED);
                assertThat(fixture.order(ENTRY).status()).isEqualTo(NiftyOrbSession.Status.CANCELLED);
                assertThat(fixture.order(ENTRY).fills()).hasSize(1);
                assertThat(fixture.state().ownedUnits()).isEqualTo(13);
                assertThat(fixture.state().orders()).containsOnlyKeys(ENTRY);
                assertThat(fixture.state().closed()).isFalse();
            }

            var reconciled = fixture.state();
            assertThat(tick(context, callback)).isEqualTo(RECONCILIATION_REQUIRED);
            assertThat(fixture.state()).isEqualTo(reconciled);
            assertThat(writes).hasValue(entryWrites + 2);
        });

        var reconciled = fixture.state();
        runner.run(context -> {
            var callback = registeredCallback(context);
            assertThat(fixture.state()).isEqualTo(reconciled);
            assertThat(tick(context, callback)).isEqualTo(RECONCILIATION_REQUIRED);
            assertThat(fixture.state()).isEqualTo(reconciled);
            assertThat(writes).hasValue(entryWrites + 2);
        });
    }

    private static void verifyEodProtection(ApplicationContextRunner runner, Rehearsal feed, Instrument option,
                                             AtomicReference<Evidence> market, Optional<String> stopBrokerId,
                                             AtomicReference<Review> release, AtomicInteger writes) {
        var fixture = feed.fixture;
        int beforeEodWrites = writes.get();
        var entryBook = market.get().account().orElseThrow().broker();
        var eodOrders = new ArrayList<>(entryBook.orders());
        var entryFills = entryBook.trades();
        long owned = fixture.state().ownedUnits();
        boolean protectedLot = stopBrokerId.isPresent();
        fixture.tick("15:05:00");
        if (protectedLot) {
            release.set(approval(new Request(feed.scope, option), release.get().revision() + 1, fixture.now()));
            eodOrders.add(feed.order(fixture.order(STOP), stopBrokerId.orElseThrow(), TRIGGER_PENDING, "0"));
        }
        market.set(observe(feed, option, eodOrders, entryFills, feed.position(option, owned, 0)));
        runner.run(context -> {
            var callback = registeredCallback(context);
            assertThat(tick(context, callback)).isEqualTo(protectedLot ? CANCEL_CLAIMED : RECONCILIATION_REQUIRED);
            assertThat(fixture.state().exitReason()).contains(EOD);
            assertThat(fixture.state().ownedUnits()).isEqualTo(owned);
            if (protectedLot) {
                assertThat(fixture.state().cancelClaims()).containsExactlyInAnyOrder(ENTRY, STOP);
                assertThat(fixture.order(STOP).brokerId()).isEqualTo(stopBrokerId);
            } else {
                assertThat(fixture.state().orders()).containsOnlyKeys(ENTRY);
            }
            assertThat(writes).hasValue(beforeEodWrites + 1);
        });

        var atEod = fixture.state();
        runner.run(context -> {
            var callback = registeredCallback(context);
            assertThat(fixture.state()).isEqualTo(atEod);
            assertThat(tick(context, callback)).isEqualTo(RECONCILIATION_REQUIRED);
            assertThat(fixture.state()).isEqualTo(atEod);
            assertThat(writes).hasValue(beforeEodWrites + 1);

            if (protectedLot) {
                fixture.tick("15:14:59");
                var stop = atEod.orders().get(STOP);
                String brokerId = stopBrokerId.orElseThrow();
                var filledStop = feed.order(stop, brokerId, FILLED, "76.60");
                var closeFill = feed.fill(filledStop, brokerId + "-eod-fill", "76.60", owned);
                var fills = new ArrayList<>(entryFills);
                fills.add(closeFill);
                fills.add(closeFill);
                market.set(observe(feed, option, List.of(entryBook.orders().getFirst(), filledStop), fills,
                        feed.position(option, owned, owned)));
                assertThat(tick(context, callback)).isEqualTo(FLAT);
                var flat = fixture.state();
                assertThat(flat.closed()).isTrue();
                assertThat(flat.confirmsFlat()).isTrue();
                assertThat(flat.ownedUnits()).isZero();
                assertThat(flat.exitReason()).contains(EOD);
                assertThat(flat.orders()).containsOnlyKeys(ENTRY, STOP);
                var reconciledStop = flat.orders().get(STOP);
                assertThat(reconciledStop.id()).isEqualTo(stop.id());
                assertThat(reconciledStop.correlationId()).isEqualTo(stop.correlationId());
                assertThat(reconciledStop.status()).isEqualTo(NiftyOrbSession.Status.FILLED);
                assertThat(reconciledStop.fills()).singleElement().satisfies(fill -> assertThat(fill.units()).isEqualTo(owned));
                assertThat(writes).hasValue(beforeEodWrites + 2);
            } else {
                fixture.tick("15:15:00");
                market.set(observe(feed, option, eodOrders, entryFills, feed.position(option, owned, 0)));
                assertThat(tick(context, callback)).isEqualTo(FLAT_TARGET_MISSED);
                fixture.tick("15:20:00");
                market.set(observe(feed, option, eodOrders, entryFills, feed.position(option, owned, 0)));
                assertThat(tick(context, callback)).isEqualTo(ESCALATION_REQUIRED);
                assertThat(fixture.state()).isEqualTo(atEod);
                assertThat(fixture.state().ownedUnits()).isEqualTo(13);
                assertThat(fixture.state().closed()).isFalse();
                assertThat(writes).hasValue(beforeEodWrites + 1);
            }
            var settled = fixture.state();
            assertThat(tick(context, callback)).isEqualTo(protectedLot ? FLAT : ESCALATION_REQUIRED);
            assertThat(fixture.state()).isEqualTo(settled);
            assertThat(writes).hasValue(beforeEodWrites + (protectedLot ? 2 : 1));
        });

        var finalState = fixture.state();
        runner.run(context -> {
            var callback = registeredCallback(context);
            assertThat(fixture.state()).isEqualTo(finalState);
            assertThat(tick(context, callback)).isEqualTo(protectedLot ? FLAT : ESCALATION_REQUIRED);
            assertThat(fixture.state()).isEqualTo(finalState);
            assertThat(writes).hasValue(beforeEodWrites + (protectedLot ? 2 : 1));
        });
    }

    private static ApplicationContextRunner scheduledBridge(MockKiteOrderTransport wire, Rehearsal feed,
            Instrument option, AtomicReference<Evidence> market, EvidenceSource evidence, Repository reviews) {
        var fixture = feed.fixture;
        var scope = feed.scope;
        return new ApplicationContextRunner().withUserConfiguration(NiftyOrbSyntheticPaperSchedulingConfiguration.class)
                .withPropertyValues("spring.profiles.active=paper").withPropertyValues(OPT_INS)
                .withBean(Limits.class, () -> LIMITS)
                .withBean(RuntimeTradingHalt.class, () -> fixture.halt)
                .withBean(TaskScheduler.class, () -> {
                    var scheduler = mock(TaskScheduler.class);
                    when(scheduler.getClock()).thenReturn(fixture.clock);
                    return scheduler;
                })
                .withBean(FixtureCycle.class, () -> {
                    var authority = new NiftyOrbReleaseAuthorization(wire.session(), scope.accountId(), () -> true,
                            new NiftyOrbReleaseEvidence(reviews, fixture.clock), fixture.clock);
                    var bridge = new NiftyOrbKiteExecutionBridge(wire.gateway(), wire.session(), feed.accounts,
                            evidence, authority, fixture.clock);
                    var runtime = new NiftyOrbRuntime(fixture.strategy, fixture.store, bridge,
                            fixture.fundingProvider, fixture.clock, fixture.settings, fixture.halt);
                    var workflow = new NiftyOrbPaperWorkflow(runtime, feed.feed, feed.accounts,
                            Optional.of((requested, contract) -> {
                                assertThat(requested).isEqualTo(scope);
                                assertThat(contract).isEqualTo(option);
                                return market.get().account();
                            }));
                    return limits -> workflow.cycle(scope, fixture.calendar, fixture.master, market.get(), limits);
                });
    }

    private static Review approval(Request request, long revision, Instant now) {
        var attestations = Arrays.stream(Requirement.values())
                .map(requirement -> new Attestation(requirement, request, now, now.plusSeconds(30), true)).toList();
        return new Review(request, revision, now, Optional.empty(), attestations);
    }

    private static Evidence observe(Rehearsal feed, Instrument option, List<BrokerOrder> orders,
                                    List<BrokerTrade> trades, BrokerPosition position) {
        return new Evidence(Optional.empty(), Optional.of(feed.option(option, "98", "100")),
                Optional.of(feed.account(feed.scope, feed.fixture.now(), true, orders, trades, List.of(position))));
    }

    private static ResponseActions expectPlacement(MockKiteOrderTransport wire, Fixture fixture, Instrument option,
                                                   Leg leg, Map<String, String> terms, Runnable observeSend) {
        return wire.server().expect(requestTo(MockKiteOrderTransport.BASE + "/orders/regular"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(http -> {
                    var claim = fixture.order(leg);
                    assertThat(claim.status()).isEqualTo(AWAITING_ACK);
                    assertThat(claim.command().quantity()).isEqualTo(option.lotSize());
                    var form = new LinkedMultiValueMap<String, String>();
                    form.setAll(Map.of("exchange", "NFO", "tradingsymbol", option.tradingSymbol(),
                            "quantity", Integer.toString(option.lotSize()), "product", "MIS", "validity", "DAY",
                            "tag", claim.correlationId().value()));
                    form.setAll(terms);
                    content().formData(form).match(http);
                    observeSend.run();
                });
    }

    private static void expectCancellation(MockKiteOrderTransport wire, Fixture fixture, Leg leg, String brokerId) {
        wire.server().expect(requestTo(MockKiteOrderTransport.BASE + "/orders/regular/" + brokerId))
                .andExpect(method(HttpMethod.DELETE))
                .andExpect(http -> {
                    assertThat(fixture.state().cancelClaims()).contains(leg);
                    assertThat(fixture.order(leg).brokerId()).contains(brokerId);
                })
                .andRespond(acknowledge(brokerId));
    }

    private static ResponseCreator acknowledge(String brokerId) {
        return withSuccess("{\"status\":\"success\",\"data\":{\"order_id\":\"" + brokerId + "\"}}", MediaType.APPLICATION_JSON);
    }

    private record ProtectedPosition(NiftyOrbSession claim, BrokerOrder buy, List<BrokerTrade> fills) {}

    private static Runnable registeredCallback(AssertableApplicationContext context) {
        var callback = ArgumentCaptor.forClass(Runnable.class);
        verify(context.getBean(TaskScheduler.class)).scheduleWithFixedDelay(callback.capture(), any(Instant.class),
                any(Duration.class));
        return callback.getValue();
    }

    private static Outcome tick(AssertableApplicationContext context, Runnable callback) {
        callback.run();
        return context.getBean(NiftyOrbSyntheticPaperScheduler.class).latest();
    }
}
