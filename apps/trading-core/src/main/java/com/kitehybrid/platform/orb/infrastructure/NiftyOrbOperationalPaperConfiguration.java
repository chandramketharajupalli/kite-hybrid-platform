package com.kitehybrid.platform.orb.infrastructure;

import com.kitehybrid.platform.orb.application.NiftyOrbAccountCapture;
import com.kitehybrid.platform.orb.application.NiftyOrbFullFeed;
import com.kitehybrid.platform.orb.application.NiftyOrbMarketCapture;
import com.kitehybrid.platform.orb.application.NiftyOrbPaperExecution;
import com.kitehybrid.platform.orb.application.NiftyOrbPaperWorkflow;
import com.kitehybrid.platform.orb.application.NiftyOrbPaperWorkflow.ProtectiveSellCapture;
import com.kitehybrid.platform.orb.application.NiftyOrbRuntime.Settings;
import com.kitehybrid.platform.orb.application.NiftyOrbSessionStore;
import com.kitehybrid.platform.orb.domain.NiftyOrbStrategy;
import com.kitehybrid.platform.orb.infrastructure.NiftyOrbOperationalPaperScheduler.Inputs;
import com.kitehybrid.platform.paper.infrastructure.runtime.PaperRuntimeGuard;
import com.kitehybrid.platform.shared.application.RuntimeTradingHalt;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.util.Optional;

/** Explicit operational PAPER wiring. All orders and acknowledgements stay in the PAPER journal. */
@Configuration(proxyBeanMethods = false)
@Profile("paper")
@ConditionalOnProperty(prefix = "kite.nifty-orb.paper", name = {"enabled", "operational.enabled"}, havingValue = "true")
@Import(NiftyOrbPaperConfiguration.class)
@EnableScheduling
public class NiftyOrbOperationalPaperConfiguration {
    private static final Duration REVIEW_AGE = Duration.ofSeconds(5);
    private static final Duration INDEX_GAP = Duration.ofSeconds(35);

    @Bean @ConditionalOnMissingBean(Clock.class)
    Clock niftyOrbOperationalClock() { return Clock.systemUTC(); }

    @Bean
    NiftyOrbStrategy niftyOrbOperationalStrategy(Inputs inputs) {
        return new NiftyOrbStrategy(inputs.index(), REVIEW_AGE, new BigDecimal("20"));
    }

    @Bean
    Settings niftyOrbOperationalSettings() {
        return new Settings(true, Duration.ofSeconds(30), REVIEW_AGE, REVIEW_AGE, new BigDecimal("2"),
                new BigDecimal("0.20"), new BigDecimal("0.30"), 1);
    }

    @Bean
    RuntimeTradingHalt niftyOrbOperationalHalt(ConfigurableEnvironment environment) {
        PaperRuntimeGuard.validate(environment);
        var binder = Binder.get(environment);
        if (binder.bind("paper.runtime.enabled", Boolean.class).orElse(false)
                || binder.bind("kite.nifty-orb.paper.synthetic.enabled", Boolean.class).orElse(false)
                || binder.bind("kite.nifty-orb.paper.funding.writer.enabled", Boolean.class).orElse(false)) {
            throw new IllegalArgumentException("ORB_OPERATIONAL_PAPER_SCOPE_INVALID");
        }
        // Dedicated simulator latch. The global emergency stop remains mandatory.
        return new RuntimeTradingHalt(() -> false);
    }

    @Bean
    @ConditionalOnProperty(prefix = "kite.nifty-orb.paper.operational", name = "arm-paper", havingValue = "true")
    ApplicationRunner armNiftyOrbPaper(RuntimeTradingHalt halt) {
        return arguments -> halt.resume(halt.epoch());
    }

    @Bean
    NiftyOrbMarketCapture niftyOrbOperationalMarketCapture(Clock clock) {
        return new NiftyOrbMarketCapture(clock, INDEX_GAP, REVIEW_AGE);
    }

    @Bean
    NiftyOrbFullFeed niftyOrbOperationalFeed(Clock clock) {
        return new NiftyOrbFullFeed(clock, Duration.ofSeconds(1), INDEX_GAP, REVIEW_AGE, REVIEW_AGE);
    }

    @Bean
    NiftyOrbAccountCapture niftyOrbOperationalAccountCapture(Clock clock) {
        return new NiftyOrbAccountCapture(clock, REVIEW_AGE);
    }

    @Bean
    NiftyOrbPaperExecution niftyOrbOperationalExecution(NiftyOrbSessionStore sessions, Clock clock, Inputs inputs) {
        return new NiftyOrbPaperExecution(sessions, clock, inputs.accountId(), REVIEW_AGE);
    }

    @Bean
    ProtectiveSellCapture niftyOrbOperationalProtectiveCapture(Inputs inputs, NiftyOrbPaperExecution execution) {
        return (scope, contract) -> inputs.currentFor(scope, contract).flatMap(session ->
                execution.capture(scope, session.master(), Optional.empty(), session.entitlement().orElse(null)));
    }

    @Bean
    NiftyOrbOperationalPaperScheduler niftyOrbOperationalScheduler(Inputs inputs, NiftyOrbMarketCapture market,
            NiftyOrbFullFeed feed, NiftyOrbSessionStore sessions, NiftyOrbPaperExecution execution,
            NiftyOrbPaperWorkflow workflow, RuntimeTradingHalt halt, Clock clock) {
        return new NiftyOrbOperationalPaperScheduler(inputs, market, feed, sessions, execution, workflow, halt, clock);
    }
}
