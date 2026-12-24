package com.kitehybrid.platform.orb.application;

import com.kitehybrid.platform.orb.application.NiftyOrbRuntime;
import com.kitehybrid.platform.orb.application.NiftyOrbSessionStore;
import com.kitehybrid.platform.orb.domain.NiftyOrbStrategy;
import com.kitehybrid.platform.orb.infrastructure.NiftyOrbPaperConfiguration;
import com.kitehybrid.platform.shared.application.RuntimeTradingHalt;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.time.Clock;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class NiftyOrbPaperConfigurationTest {
    private final ApplicationContextRunner context = new ApplicationContextRunner()
            .withUserConfiguration(NiftyOrbPaperConfiguration.class);

    @Test
    void disabledByDefaultAndExplicitOptInNeedsAllPorts() {
        context.run(started -> assertThat(started).doesNotHaveBean(NiftyOrbPaperWorkflow.class));
        context.withPropertyValues("kite.nifty-orb.paper.enabled=true")
                .run(started -> assertThat(started).hasFailed());
    }

    @Test
    void optInRequiresExplicitFundingProviderAndDispatchesOnlyOnAnExplicitCall() {
        var rehearsal = new NiftyOrbPaperWorkflowTest.Rehearsal();
        var fixture = rehearsal.fixture;
        var configured = context.withPropertyValues("kite.nifty-orb.paper.enabled=true")
                .withBean(NiftyOrbStrategy.class, () -> fixture.strategy)
                .withBean(NiftyOrbSessionStore.class, () -> fixture.store)
                .withBean(NiftyOrbRuntime.PaperBroker.class, () -> fixture.broker)
                .withBean(NiftyOrbRuntime.Settings.class, () -> fixture.settings)
                .withBean(NiftyOrbFullFeed.class, () -> rehearsal.feed)
                .withBean(NiftyOrbAccountCapture.class, () -> rehearsal.accounts)
                .withBean(RuntimeTradingHalt.class, () -> fixture.halt)
                .withBean(Clock.class, () -> fixture.clock);
        configured.run(started -> assertThat(started).hasFailed());

        var withFunding = configured.withBean(NiftyOrbFundingProvider.class, () -> fixture.fundingProvider);
        withFunding.run(started -> {
            var workflow = started.getBean(NiftyOrbPaperWorkflow.class);
            assertThat(workflow.enter(NiftyOrbRuntimeTest.SCOPE, fixture.calendar, fixture.master,
                    rehearsal.entryEvidence(NiftyOrbRuntimeTest.CALL, "25007"), NiftyOrbRuntimeTest.LIMITS))
                    .isEqualTo(NiftyOrbRuntime.Outcome.HELD);
            assertThat(fixture.fundingSource.captures).isZero();
            assertThat(fixture.broker.placements).isEmpty();
        });

        withFunding.withBean(NiftyOrbPaperWorkflow.ProtectiveSellCapture.class,
                        () -> (scope, contract) -> Optional.empty())
                .run(started -> {
                    assertThat(started).hasSingleBean(NiftyOrbPaperWorkflow.class);
                    assertThat(started).doesNotHaveBean(NiftyOrbRuntime.class);
                    assertThat(fixture.fundingSource.captures).isZero();
                    assertThat(fixture.broker.placements).isEmpty();
                    var workflow = started.getBean(NiftyOrbPaperWorkflow.class);
                    var option = NiftyOrbRuntimeTest.CALL;
                    var outcome = workflow.enter(NiftyOrbRuntimeTest.SCOPE, fixture.calendar, fixture.master,
                            rehearsal.entryEvidence(option, "25007"), NiftyOrbRuntimeTest.LIMITS);
                    assertThat(outcome).isEqualTo(NiftyOrbRuntime.Outcome.ENTRY_CLAIMED);
                    assertThat(fixture.fundingSource.captures).isEqualTo(1);
                    assertThat(fixture.broker.placements).hasSize(1);
                });
    }
}
