package com.kitehybrid.platform.orb.application;

import com.kitehybrid.platform.broker.infrastructure.kite.MockKiteOrderTransport;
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
import com.kitehybrid.platform.orb.domain.NiftyOrbEntryRisk.Limits;
import com.kitehybrid.platform.orb.domain.NiftyOrbEntryRisk.Scope;
import com.kitehybrid.platform.orb.infrastructure.NiftyOrbSyntheticPaperScheduler;
import com.kitehybrid.platform.orb.infrastructure.NiftyOrbSyntheticPaperScheduler.FixtureCycle;
import com.kitehybrid.platform.orb.infrastructure.NiftyOrbSyntheticPaperSchedulingConfiguration;
import com.kitehybrid.platform.order.application.OrderExecutionGateway;
import com.kitehybrid.platform.shared.application.RuntimeTradingHalt;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.test.context.assertj.AssertableApplicationContext;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.http.HttpMethod;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.util.LinkedMultiValueMap;

import javax.sql.DataSource;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static com.kitehybrid.platform.broker.domain.read.TradingReadTypes.OrderStatus.OPEN;
import static com.kitehybrid.platform.orb.application.NiftyOrbRuntime.Outcome.HELD;
import static com.kitehybrid.platform.orb.application.NiftyOrbRuntime.Outcome.RECONCILIATION_REQUIRED;
import static com.kitehybrid.platform.orb.application.NiftyOrbRuntimeTest.CALL;
import static com.kitehybrid.platform.orb.application.NiftyOrbRuntimeTest.LIMITS;
import static com.kitehybrid.platform.orb.application.NiftyOrbRuntimeTest.SCOPE;
import static com.kitehybrid.platform.orb.application.NiftyOrbSession.Leg.ENTRY;
import static com.kitehybrid.platform.orb.application.NiftyOrbSession.Status.AWAITING_ACK;
import static com.kitehybrid.platform.orb.application.NiftyOrbSession.Status.WORKING;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;

class NiftyOrbScheduledKiteBridgeTest {
    private static final String[] OPT_INS = {
            "kite.nifty-orb.paper.enabled=true",
            "kite.nifty-orb.paper.isolated.enabled=true",
            "kite.nifty-orb.paper.funding.reader.enabled=true",
            "kite.nifty-orb.paper.synthetic.enabled=true",
            "kite.nifty-orb.paper.synthetic.scheduler-enabled=true"
    };

    private enum ReleaseState { MISSING, WITHDRAWN, WITHDRAWN_DURING_CAPTURE, APPROVED }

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
        var attestations = Arrays.stream(Requirement.values())
                .map(requirement -> new Attestation(requirement, request, now, now.plusSeconds(30), true)).toList();
        var approved = new Review(request, 1, now, Optional.empty(), attestations);
        var withdrawn = new Review(request, 1, now, Optional.of(now), attestations);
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
            wire.server().expect(requestTo(MockKiteOrderTransport.BASE + "/orders/regular"))
                    .andExpect(method(HttpMethod.POST))
                    .andExpect(http -> {
                        var claim = fixture.order(ENTRY);
                        assertThat(claim.status()).isEqualTo(AWAITING_ACK);
                        assertThat(writes).hasValue(1);
                        var form = new LinkedMultiValueMap<String, String>();
                        form.setAll(Map.of("exchange", "NFO", "tradingsymbol", CALL.tradingSymbol(),
                                "transaction_type", "BUY", "order_type", "LIMIT", "price", "100",
                                "quantity", Integer.toString(CALL.lotSize()), "product", "MIS", "validity", "DAY",
                                "tag", claim.correlationId().value()));
                        content().formData(form).match(http);
                        sends.incrementAndGet();
                    })
                    .andRespond(withServerError());
        }

        var runner = new ApplicationContextRunner().withUserConfiguration(NiftyOrbSyntheticPaperSchedulingConfiguration.class)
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
                    var run = new Rehearsal(fixture, Optional.of(runtime), scope);
                    return limits -> run.workflow.cycle(scope, fixture.calendar, fixture.master, market.get(), limits);
                });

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
                current.set(new Review(request, 2, now, Optional.empty(), attestations));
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
