package com.kitehybrid.platform.paper.infrastructure.runtime;

import com.kitehybrid.platform.historical.domain.TradingCalendar;
import com.kitehybrid.platform.paper.application.*;
import com.kitehybrid.platform.paper.domain.PaperAccount;
import java.time.Clock;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.*;
import org.springframework.scheduling.annotation.EnableScheduling;

@Configuration(proxyBeanMethods=false) @Profile("paper") @EnableScheduling
@ConditionalOnProperty(prefix="paper.runtime",name={"enabled","scheduler-enabled"},havingValue="true")
public class PaperRuntimeSchedulingConfiguration {
    @Bean PaperRuntimeScheduler paperRuntimeScheduler(@Qualifier("paperLedgerRepository")PaperLedgerRepository repository,
            @Qualifier("paperRiskAdmissionCoordinator")PaperRiskAdmissionCoordinator risk,
            @Qualifier("paperAutomatedWorkflow")PaperAutomatedWorkflow workflow,@Qualifier("paperFixtureBook")PaperAutomatedFixtureBook marks,
            @Qualifier("paperSessionLifecycle")PaperSessionLifecycle lifecycle,@Qualifier("paperTradingCalendar")TradingCalendar calendar,
            @Qualifier("paperClock")Clock clock,PaperRuntimeProperties settings){
        return new PaperRuntimeScheduler(repository,risk,workflow,marks,lifecycle,calendar,clock,new PaperAccount.Id(UUID.fromString(settings.accountId())));
    }
}
