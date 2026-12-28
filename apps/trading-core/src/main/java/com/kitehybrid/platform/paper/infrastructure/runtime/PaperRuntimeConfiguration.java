package com.kitehybrid.platform.paper.infrastructure.runtime;

import com.kitehybrid.platform.paper.application.*;
import com.kitehybrid.platform.paper.domain.PaperAccount;
import com.kitehybrid.platform.paper.infrastructure.PostgresPaperLedgerRepository;
import com.kitehybrid.platform.historical.domain.TradingCalendar;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.*;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

@Configuration(proxyBeanMethods=false) @Profile("paper")
@EnableConfigurationProperties(PaperRuntimeProperties.class)
public class PaperRuntimeConfiguration{
    private static final String READINESS_INCLUDE = "management.endpoint.health.group.readiness.include";

    @Bean static BeanFactoryPostProcessor paperRuntimeGuard(ConfigurableEnvironment environment){return factory->{
        PaperRuntimeGuard.validate(environment);
        configureDisabledRuntimeReadiness(environment);
        for(String name:factory.getBeanNamesForType(DataSource.class,true,false))
            if(!name.equals("paperLedgerDataSource")&&!name.equals("operatorSessionRegistryDataSource"))
                throw new IllegalArgumentException("Unexpected datasource in paper runtime");
    };}

    private static void configureDisabledRuntimeReadiness(ConfigurableEnvironment environment) {
        var binder = Binder.get(environment);
        if (binder.bind("paper.runtime.enabled", Boolean.class).orElse(false)) return;

        // Actuator validates readiness membership even when the PAPER ledger is disabled.
        var members = binder.bind(READINESS_INCLUDE, Bindable.listOf(String.class)).orElse(List.of());
        var available = members.stream().filter(name -> !name.equals("db") && !name.startsWith("db/")).toList();
        if (available.equals(members)) return;

        String include = available.isEmpty() ? "readinessState" : String.join(",", available);
        environment.getPropertySources().addFirst(new MapPropertySource("disabledPaperReadiness",
                Map.of(READINESS_INCLUDE, include)));
    }

    @Configuration(proxyBeanMethods=false) @ConditionalOnProperty(prefix="paper.runtime",name="enabled",havingValue="true")
    static class Enabled{
        @Bean("paperClock") Clock paperClock(){return Clock.systemUTC();}
        @Bean("paperLedgerDataSource") DataSource paperLedgerDataSource(PaperRuntimeProperties properties){
            var source=new DriverManagerDataSource(properties.jdbcUrl(),properties.databaseUser(),properties.databasePassword());
            var options=new java.util.Properties();options.setProperty("connectTimeout","5");options.setProperty("socketTimeout","35");
            options.setProperty("ApplicationName","synthetic-paper-runtime-1460f");
            options.setProperty("options","-c TimeZone=UTC -c statement_timeout=30000 -c lock_timeout=5000 -c idle_in_transaction_session_timeout=30000 -c search_path=public");
            source.setConnectionProperties(options);return new VerifiedPaperDataSource(source,properties.expectedSystemIdentifier());
        }
        @Bean("paperLedgerRepository") PostgresPaperLedgerRepository repository(@Qualifier("paperLedgerDataSource")DataSource source){return new PostgresPaperLedgerRepository(source);}
        @Bean("paperTransactionService") PaperTransactionService transactions(@Qualifier("paperLedgerRepository")PaperLedgerRepository repository,@Qualifier("paperClock")Clock clock){return new PaperTransactionService(repository,clock);}
        @Bean("paperRiskAdmissionCoordinator") PaperRiskAdmissionCoordinator risk(@Qualifier("paperLedgerRepository")PaperLedgerRepository repository,@Qualifier("paperClock")Clock clock){return new PaperRiskAdmissionCoordinator(repository,clock);}
        @Bean("paperEodService") PaperEodService eod(@Qualifier("paperLedgerRepository")PaperLedgerRepository repository,@Qualifier("paperClock")Clock clock){return new PaperEodService(repository,clock);}
        @Bean("paperSessionLifecycle") PaperSessionLifecycle lifecycle(@Qualifier("paperLedgerRepository")PaperLedgerRepository repository,@Qualifier("paperClock")Clock clock){return new PaperSessionLifecycle(repository,clock);}
        @Bean("paperSyntheticExecutionService") PaperSyntheticExecutionService execution(@Qualifier("paperLedgerRepository")PaperLedgerRepository repository,@Qualifier("paperClock")Clock clock,@Qualifier("paperRiskAdmissionCoordinator")PaperRiskAdmissionCoordinator risk){return new PaperSyntheticExecutionService(repository,clock,risk);}
        @Bean("paperAccountInitialization") PaperAccountInitialization initialization(@Qualifier("paperLedgerRepository")PaperLedgerRepository repository,@Qualifier("paperClock")Clock clock){return new PaperAccountInitialization(repository,clock);}
        @Bean("paperTradingCalendar") TradingCalendar calendar(PaperRuntimeProperties properties){
            var calendar=PaperRuntimeCalendar.load(properties);
            PaperSessionSchedule.normal(calendar,calendar.fingerprint(),PaperApprovedPolicy.REFERENCE,java.time.LocalDate.parse(properties.sessionDate()),PaperApprovedPolicy.INITIAL_CAPITAL);
            return calendar;
        }
        @Bean("paperSignalUniverse") PaperSignalUniverse universe(){
            try(var source=PaperRuntimeConfiguration.class.getResourceAsStream("/paper/frozen-universe.csv")){
                if(source==null)throw new IllegalStateException("Frozen paper universe missing");
                return PaperSignalUniverse.fromCsvBytes(source.readAllBytes());
            }catch(java.io.IOException failure){throw new IllegalStateException("Frozen paper universe unavailable");}
        }
        @Bean(name={"paperFixtureBook","paperMonitoringMarks"}) PaperAutomatedFixtureBook fixtureBook(@Qualifier("paperClock")Clock clock){return new PaperAutomatedFixtureBook(clock);}
        @Bean("paperSignalAdmissionCoordinator") PaperSignalAdmissionCoordinator signals(@Qualifier("paperLedgerRepository")PaperLedgerRepository repository,
                @Qualifier("paperRiskAdmissionCoordinator")PaperRiskAdmissionCoordinator risk,@Qualifier("paperClock")Clock clock,
                @Qualifier("paperSignalUniverse")PaperSignalUniverse universe){return new PaperSignalAdmissionCoordinator(repository,risk,clock,universe);}
        @Bean("paperAutomatedWorkflow") PaperAutomatedWorkflow workflow(@Qualifier("paperLedgerRepository")PaperLedgerRepository repository,
                @Qualifier("paperRiskAdmissionCoordinator")PaperRiskAdmissionCoordinator risk,@Qualifier("paperSignalAdmissionCoordinator")PaperSignalAdmissionCoordinator signals,
                @Qualifier("paperFixtureBook")PaperAutomatedFixtureBook fixtures,@Qualifier("paperClock")Clock clock){return new PaperAutomatedWorkflow(repository,risk,signals,fixtures,clock);}
        @Bean ApplicationRunner paperStartup(PaperRuntimeProperties properties,@Qualifier("paperLedgerRepository")PaperLedgerRepository repository,
                @Qualifier("paperClock")Clock clock,@Qualifier("paperTradingCalendar")TradingCalendar calendar){return arguments->{
            var account=new PaperAccount.Id(UUID.fromString(properties.accountId()));
            repository.inAccountTransaction(account,locked->{
                var checked=PaperJournalReplay.reconcile(locked.genesis(),locked.journal(),locked.snapshot());
                var control=locked.riskControl().orElseThrow(()->new IllegalStateException("Explicit paper account/policy initialization required"));
                PaperApprovedPolicy.require(control.policy());
                if(locked.genesis().account().contributedCapital().compareTo(PaperApprovedPolicy.INITIAL_CAPITAL)!=0)
                    throw new IllegalStateException("Approved paper account initialization binding required");
                if(!control.calendarFingerprint().equals(calendar.fingerprint()))throw new IllegalStateException("Paper runtime calendar provenance mismatch");
                locked.replaceRiskControl(control.revision(),control.transition(true,true,false,false,control.unresolvedEod(),"",checked.stateHash(),"PAPER-RUNTIME-STARTUP",clock.instant()));
                return null;
            });
        };}
    }
}
