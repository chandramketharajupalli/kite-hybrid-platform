package com.kitehybrid.platform.orb.infrastructure;

import com.kitehybrid.platform.orb.application.NiftyOrbAccountCapture;
import com.kitehybrid.platform.orb.application.NiftyOrbFullFeed;
import com.kitehybrid.platform.orb.application.NiftyOrbFundingProvider;
import com.kitehybrid.platform.orb.application.NiftyOrbPaperWorkflow;
import com.kitehybrid.platform.orb.application.NiftyOrbRuntime;
import com.kitehybrid.platform.orb.application.NiftyOrbSessionStore;
import com.kitehybrid.platform.orb.domain.NiftyOrbStrategy;
import com.kitehybrid.platform.shared.application.RuntimeTradingHalt;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;
import java.util.Optional;

/** Explicit rehearsal wiring. No default market-data source, credentials, or execution adapter. */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "kite.nifty-orb.paper", name = "enabled", havingValue = "true")
public class NiftyOrbPaperConfiguration {
    @Bean
    NiftyOrbPaperWorkflow niftyOrbPaperWorkflow(NiftyOrbStrategy strategy, NiftyOrbSessionStore sessions,
                                               NiftyOrbRuntime.PaperBroker broker, NiftyOrbFundingProvider funding, Clock clock,
                                               NiftyOrbRuntime.Settings settings, RuntimeTradingHalt halt,
                                               NiftyOrbFullFeed feed, NiftyOrbAccountCapture accounts,
                                               Optional<NiftyOrbPaperWorkflow.ProtectiveSellCapture> protectiveSellCapture) {
        if (!settings.paperEnabled()) throw new IllegalStateException("NIFTY ORB rehearsal is disabled");
        return new NiftyOrbPaperWorkflow(new NiftyOrbRuntime(strategy, sessions, broker, funding, clock, settings, halt),
                feed, accounts, protectiveSellCapture);
    }
}
