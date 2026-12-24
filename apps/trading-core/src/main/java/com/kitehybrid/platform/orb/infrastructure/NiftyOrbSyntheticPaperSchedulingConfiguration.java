package com.kitehybrid.platform.orb.infrastructure;

import com.kitehybrid.platform.orb.domain.NiftyOrbEntryRisk.Limits;
import com.kitehybrid.platform.orb.infrastructure.NiftyOrbSyntheticPaperScheduler.FixtureCycle;
import com.kitehybrid.platform.shared.application.RuntimeTradingHalt;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.EnableScheduling;

@Configuration(proxyBeanMethods = false)
@Profile("paper")
@ConditionalOnProperty(prefix = "kite.nifty-orb.paper", havingValue = "true", name = {
        "enabled", "isolated.enabled", "funding.reader.enabled", "synthetic.enabled", "synthetic.scheduler-enabled"
})
@EnableScheduling
public class NiftyOrbSyntheticPaperSchedulingConfiguration {
    @Bean
    NiftyOrbSyntheticPaperScheduler niftyOrbSyntheticPaperScheduler(FixtureCycle fixture,
                                                                   Limits limits, RuntimeTradingHalt halt) {
        return new NiftyOrbSyntheticPaperScheduler(fixture, limits, halt);
    }
}
