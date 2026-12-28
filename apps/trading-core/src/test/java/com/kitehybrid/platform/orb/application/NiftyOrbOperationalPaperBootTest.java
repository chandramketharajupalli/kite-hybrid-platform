package com.kitehybrid.platform.orb.application;

import com.kitehybrid.platform.instrument.domain.Instrument;
import com.kitehybrid.platform.marketdata.application.AcceptedMarketDataObserver.Observation;
import com.kitehybrid.platform.marketdata.application.PublicationPermit;
import com.kitehybrid.platform.marketdata.domain.StreamMode;
import com.kitehybrid.platform.marketdata.domain.Tick;
import com.kitehybrid.platform.orb.application.NiftyOrbAccountCapture.Entitlement;
import com.kitehybrid.platform.orb.application.NiftyOrbRuntime.Outcome;
import com.kitehybrid.platform.orb.application.NiftyOrbRuntimeTest.Fixture;
import com.kitehybrid.platform.orb.infrastructure.NiftyOrbOperationalPaperScheduler;
import com.kitehybrid.platform.orb.infrastructure.NiftyOrbOperationalPaperScheduler.Inputs;
import com.kitehybrid.platform.orb.infrastructure.NiftyOrbOperationalPaperScheduler.Session;
import com.kitehybrid.platform.order.application.OrderExecutionGateway;
import com.kitehybrid.platform.order.domain.command.OrderSide;
import com.kitehybrid.platform.order.domain.command.OrderType;
import com.kitehybrid.platform.paper.infrastructure.runtime.PaperRuntimeApplication;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.web.context.support.StandardServletEnvironment;

import javax.sql.DataSource;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static com.kitehybrid.platform.orb.application.NiftyOrbRuntime.Outcome.*;
import static com.kitehybrid.platform.orb.application.NiftyOrbRuntimeTest.*;
import static com.kitehybrid.platform.orb.application.NiftyOrbSession.Leg.*;
import static com.kitehybrid.platform.orb.application.NiftyOrbSession.Status.*;
import static com.kitehybrid.platform.orb.domain.NiftyOrbStrategy.at;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class NiftyOrbOperationalPaperBootTest {
    private static final long STREAM_GENERATION = 1;

    @Test
    void startsDedicatedPaperApplicationAndTakesOneLongPutThroughEod() throws Exception {
        var fixture = new Fixture(true);
        fixture.tick("09:14:59");
        var store = fixture.store;
        var writes = new AtomicInteger();
        store.afterAppend = writes::incrementAndGet;
        var approved = new AtomicReference<NiftyOrbFundingProvider.Approval>();
        var funding = new NiftyOrbFundingProvider(fixture.clock, request -> Optional.ofNullable(approved.get())
                .filter(approval -> request.equals(approval.funding().eligibleFunds().evidence().request())));
        var taskScheduler = mock(TaskScheduler.class);
        when(taskScheduler.getClock()).thenReturn(fixture.clock);
        var selected = new ArrayList<Instrument>();
        var reviewedEntitlement = new AtomicReference<>(entitlement(fixture.now()));
        var inputs = new Inputs(SCOPE.accountId(), INDEX, LIMITS,
                () -> Optional.of(new Session(SCOPE, fixture.calendar, fixture.master, STREAM_GENERATION,
                        Optional.ofNullable(reviewedEntitlement.get()))),
                (session, option) -> {
                    assertThat(session.scope()).isEqualTo(SCOPE);
                    selected.add(option);
                });

        var environment = new StandardServletEnvironment();
        environment.getPropertySources().remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
        environment.getPropertySources().remove(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME);
        try (var context = new SpringApplicationBuilder(PaperRuntimeApplication.class)
                .web(WebApplicationType.SERVLET).profiles("paper").environment(environment)
                .initializers(application -> {
                    var beans = (GenericApplicationContext) application;
                    beans.registerBean(Clock.class, () -> fixture.clock);
                    beans.registerBean(Inputs.class, () -> inputs);
                    beans.registerBean(NiftyOrbSessionStore.class, () -> store);
                    beans.registerBean(NiftyOrbFundingProvider.class, () -> funding);
                    beans.registerBean("taskScheduler", TaskScheduler.class, () -> taskScheduler);
                })
                .run("--spring.config.location=classpath:/", "--server.port=-1", "--management.server.port=-1",
                        "--logging.level.root=OFF", "--kite.nifty-orb.paper.enabled=true",
                        "--kite.nifty-orb.paper.operational.enabled=true",
                        "--kite.nifty-orb.paper.operational.arm-paper=true")) {
            assertThat(context).isInstanceOfSatisfying(ServletWebServerApplicationContext.class, web ->
                    assertThat(web.getWebServer().getPort()).isNegative());
            assertThat(context.getEnvironment().getProperty("trading.emergency-stop", Boolean.class)).isTrue();
            assertThat(context.getEnvironment().getProperty("trading.enable-live-trading", Boolean.class)).isFalse();
            assertThat(context.getBeansOfType(DataSource.class)).isEmpty();
            assertThat(context.getBeansOfType(OrderExecutionGateway.class)).isEmpty();
            assertThat(context.getBeansOfType(NiftyOrbKiteExecutionBridge.class)).isEmpty();
            assertThat(context.getBean(NiftyOrbSessionStore.class)).isSameAs(store);

            var scheduler = context.getBean(NiftyOrbOperationalPaperScheduler.class);
            var callback = ArgumentCaptor.forClass(Runnable.class);
            verify(taskScheduler).scheduleWithFixedDelay(callback.capture(), any(Instant.class), any(Duration.class));
            var tick = callback.getValue();
            var market = context.getBean(NiftyOrbMarketCapture.class);
            assertThat(run(tick, scheduler)).isEqualTo(HELD);
            assertThat(store.find(SCOPE.accountId())).isEmpty();
            assertThat(scheduler.fundingDraft()).isEmpty();

            var opened = at(SCOPE.tradingDay(), LocalTime.of(9, 15));
            var continuity = new PublicationPermit();
            publishBreakout(fixture, market, opened, continuity);
            assertThat(run(tick, scheduler)).isEqualTo(HELD);
            assertThat(selected).containsExactly(PUT);
            assertThat(writes.get()).isZero();
            assertThat(scheduler.fundingDraft()).isEmpty();

            var optionSubscription = new PublicationPermit();
            fixture.tick("09:35:00.200");
            reviewedEntitlement.set(entitlement(fixture.now()));
            publish(market, fixture, fixture.quote(PUT, "99", "101"), opened, optionSubscription, continuity);
            assertThat(run(tick, scheduler)).isEqualTo(HELD);
            var originalDraft = scheduler.fundingDraft().orElseThrow();
            assertThat(originalDraft.request().order().limitPrice()).hasValueSatisfying(price ->
                    assertThat(price).isEqualByComparingTo("101"));

            fixture.tick("09:35:00.400");
            publish(market, fixture, fixture.quote(PUT, "98", "100"), opened, optionSubscription, continuity);
            assertThat(run(tick, scheduler)).isEqualTo(HELD);
            var repricedDraft = scheduler.fundingDraft().orElseThrow();
            assertThat(repricedDraft.accountReviewedAt()).isAfter(originalDraft.accountReviewedAt());
            assertThat(repricedDraft.request().order().limitPrice()).hasValueSatisfying(price ->
                    assertThat(price).isEqualByComparingTo("100"));

            fixture.tick("09:35:00.600");
            reviewedEntitlement.set(null);
            assertThat(run(tick, scheduler)).isEqualTo(HELD);
            assertThat(scheduler.fundingDraft()).isEmpty();

            fixture.tick("09:35:01");
            reviewedEntitlement.set(entitlement(fixture.now()));
            publish(market, fixture, fixture.quote(PUT, "98", "100"), opened, optionSubscription, continuity);
            assertThat(run(tick, scheduler)).isEqualTo(HELD);
            assertThat(writes.get()).isZero();
            var draft = scheduler.fundingDraft().orElseThrow();
            assertThat(draft.accountReviewedAt()).isEqualTo(fixture.now()).isAfter(repricedDraft.accountReviewedAt());
            assertThat(draft.expiresAt()).isEqualTo(draft.accountReviewedAt().plusSeconds(5));
            var request = draft.request();
            assertThat(request.scope()).isEqualTo(SCOPE);
            assertThat(request.contract()).isEqualTo(PUT);
            assertThat(request.order().side()).isEqualTo(OrderSide.BUY);
            assertThat(request.order().quantity()).isEqualTo(PUT.lotSize());
            assertThat(request.order().limitPrice()).hasValueSatisfying(price ->
                    assertThat(price).isEqualByComparingTo("100"));
            fixture.tick("09:35:02");
            assertThat(fixture.now()).isAfter(draft.accountReviewedAt());
            approved.set(fixture.fundingSource.current(request).orElseThrow());

            fixture.tick("09:35:03");
            reviewedEntitlement.set(entitlement(fixture.now()));
            publish(market, fixture, fixture.quote(PUT, "98", "100"), opened, optionSubscription, continuity);
            assertThat(run(tick, scheduler)).isEqualTo(ENTRY_CLAIMED);
            assertThat(scheduler.fundingDraft()).isEmpty();
            var entry = state(store);
            assertThat(entry.scope()).isEqualTo(SCOPE);
            assertThat(entry.contract()).isEqualTo(PUT);
            assertThat(entry.orders()).containsOnlyKeys(ENTRY);
            assertThat(entry.orders().get(ENTRY).command()).isEqualTo(request.order());
            assertThat(entry.orders().get(ENTRY).status()).isEqualTo(WORKING);
            assertThat(entry.orders().get(ENTRY).brokerId()).hasValueSatisfying(id ->
                    assertThat(id).startsWith("orb-paper-order-"));
            assertThat(writes.get()).isEqualTo(2);
            assertThat(run(tick, scheduler)).isEqualTo(HELD);
            assertThat(state(store)).isEqualTo(entry);
            assertThat(writes.get()).isEqualTo(2);

            fixture.tick("09:35:04");
            publish(market, fixture, fixture.quote(PUT, "98", "100"), opened, optionSubscription, continuity);
            assertThat(run(tick, scheduler)).isEqualTo(STOP_CLAIMED);
            var protectedPosition = state(store);
            assertThat(protectedPosition.ownedUnits()).isEqualTo(PUT.lotSize());
            assertThat(protectedPosition.orders().get(ENTRY).fills()).singleElement().satisfies(fill -> {
                assertThat(fill.units()).isEqualTo(PUT.lotSize());
                assertThat(fill.price()).isEqualByComparingTo("100");
            });
            var stop = protectedPosition.orders().get(STOP);
            assertThat(stop.status()).isEqualTo(WORKING);
            assertThat(stop.command().quantity()).isEqualTo(PUT.lotSize());
            assertThat(stop.command().orderType()).isEqualTo(OrderType.STOP_LIMIT);
            assertThat(stop.command().triggerPrice()).hasValueSatisfying(price ->
                    assertThat(price).isEqualByComparingTo("80"));
            assertThat(stop.command().limitPrice()).hasValueSatisfying(price ->
                    assertThat(price).isEqualByComparingTo("79.95"));
            assertThat(writes.get()).isEqualTo(5);
            assertThat(run(tick, scheduler)).isEqualTo(HELD);
            assertThat(state(store)).isEqualTo(protectedPosition);
            assertThat(writes.get()).isEqualTo(5);

            fixture.tick("15:05:00");
            reviewedEntitlement.set(entitlement(fixture.now()));
            publish(market, fixture, fixture.quote(PUT, "98", "100"), opened, optionSubscription, continuity);
            assertThat(run(tick, scheduler)).isEqualTo(CANCEL_CLAIMED);
            assertThat(state(store).cancelClaims()).containsExactly(STOP);
            assertThat(state(store).orders().get(STOP).status()).isEqualTo(CANCELLED);
            assertThat(state(store).orders()).containsOnlyKeys(ENTRY, STOP);
            assertThat(writes.get()).isEqualTo(7);

            fixture.tick("15:05:01");
            publish(market, fixture, fixture.quote(PUT, "98", "100"), opened, optionSubscription, continuity);
            assertThat(run(tick, scheduler)).isEqualTo(EXIT_CLAIMED);
            var closing = state(store);
            assertThat(closing.ownedUnits()).isEqualTo(PUT.lotSize());
            assertThat(closing.orders().get(EXIT).command().side()).isEqualTo(OrderSide.SELL);
            assertThat(closing.orders().get(EXIT).command().quantity()).isEqualTo(PUT.lotSize());
            assertThat(closing.orders().get(EXIT).status()).isEqualTo(WORKING);
            assertThat(writes.get()).isEqualTo(9);
            assertThat(run(tick, scheduler)).isEqualTo(RECONCILIATION_REQUIRED);
            assertThat(state(store)).isEqualTo(closing);
            assertThat(writes.get()).isEqualTo(9);

            fixture.tick("15:05:02");
            publish(market, fixture, fixture.quote(PUT, "98", "100"), opened, optionSubscription, continuity);
            assertThat(run(tick, scheduler)).isEqualTo(FLAT);
            var flat = state(store);
            assertThat(flat.closed()).isTrue();
            assertThat(flat.confirmsFlat()).isTrue();
            assertThat(flat.ownedUnits()).isZero();
            assertThat(flat.exitReason()).contains(NiftyOrbSession.ExitReason.EOD);
            assertThat(flat.orders().get(STOP).fills()).isEmpty();
            assertThat(flat.orders().get(EXIT).fills()).singleElement().satisfies(fill -> {
                assertThat(fill.units()).isEqualTo(PUT.lotSize());
                assertThat(fill.price()).isEqualByComparingTo("98");
            });
            assertThat(flat.orders().values()).extracting(NiftyOrbSession.Order::brokerId).doesNotHaveDuplicates();
            assertThat(writes.get()).isEqualTo(11);
            assertThat(run(tick, scheduler)).isEqualTo(FLAT);
            assertThat(state(store)).isEqualTo(flat);
            assertThat(writes.get()).isEqualTo(11);
        }
    }

    private static void publishBreakout(Fixture fixture, NiftyOrbMarketCapture market, Instant opened,
                                        PublicationPermit continuity) {
        var subscription = new PublicationPermit();
        var bars = new ArrayList<>(fixture.opening());
        bars.add(fixture.bar("09:35", "24993", true));
        for (var bar : bars) {
            for (var tick : fixture.syntheticTicks(bar)) {
                fixture.clock.now = tick.receivedAt();
                publish(market, fixture, tick, opened, subscription, continuity);
            }
        }
        fixture.tick("09:35:00");
        var now = fixture.now();
        publish(market, fixture, new Tick(INDEX.id(), bd("24993"), now, Optional.of(now), Optional.empty(), Optional.empty()),
                opened, subscription, continuity);
    }

    private static Entitlement entitlement(Instant now) {
        return new Entitlement(SCOPE, now, true, true, true, true);
    }

    private static void publish(NiftyOrbMarketCapture market, Fixture fixture, Tick tick, Instant opened,
                                PublicationPermit subscription, PublicationPermit continuity) {
        market.onAccepted(new Observation(tick, StreamMode.FULL, fixture.master.version(), STREAM_GENERATION,
                opened, subscription, continuity, () -> true));
    }

    private static Outcome run(Runnable tick, NiftyOrbOperationalPaperScheduler scheduler) {
        tick.run();
        return scheduler.latest();
    }

    private static NiftyOrbSession state(NiftyOrbSessionStore store) {
        return store.find(SCOPE.accountId()).orElseThrow();
    }
}
