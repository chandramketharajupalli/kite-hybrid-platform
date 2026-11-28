package com.kitehybrid.platform.paper.infrastructure.runtime;

import com.kitehybrid.platform.paper.application.*;
import com.kitehybrid.platform.paper.infrastructure.PostgresPaperLedgerRepository;
import java.time.*;
import java.util.*;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.core.env.*;

/** Separate owner-invoked write command; never called by the application or a normal test lifecycle. */
public final class PaperRuntimeAccountInitializer{
    public static final String APPROVAL="PHASE-14.60F-PAPER-ACCOUNT-INIT-01";
    private PaperRuntimeAccountInitializer(){}
    public static void main(String[]args){
        if(args.length!=1||!APPROVAL.equals(args[0]))throw new IllegalArgumentException("Explicit paper account initialization approval required");
        try{
            var environment=new StandardEnvironment();environment.setActiveProfiles("paper");
            var bindings=new LinkedHashMap<String,Object>();
            var names=Map.ofEntries(Map.entry("enabled","PAPER_RUNTIME_ENABLED"),Map.entry("deployment-approval","PAPER_DEPLOYMENT_APPROVAL"),
                    Map.entry("jdbc-url","PAPER_DB_URL"),Map.entry("database-user","PAPER_DB_USER"),Map.entry("database-password","PAPER_DB_PASSWORD"),
                    Map.entry("expected-system-identifier","PAPER_DB_SYSTEM_IDENTIFIER"),Map.entry("account-id","PAPER_ACCOUNT_ID"),
                    Map.entry("calendar-path","PAPER_CALENDAR_PATH"),Map.entry("calendar-sha256","PAPER_CALENDAR_SHA256"),Map.entry("session-date","PAPER_SESSION_DATE"));
            names.forEach((property,name)->bindings.put("paper.runtime."+property,System.getenv().getOrDefault(name,property.equals("enabled")?"false":"")));
            environment.getPropertySources().addFirst(new MapPropertySource("explicit-paper-initialization",bindings));
            PaperRuntimeGuard.validate(environment);
            var properties=Binder.get(environment).bind("paper.runtime",PaperRuntimeProperties.class).orElseThrow(()->new IllegalArgumentException());
            if(!properties.enabled())throw new IllegalArgumentException();
            var calendar=PaperRuntimeCalendar.load(properties);var date=LocalDate.parse(properties.sessionDate());
            var schedule=PaperSessionSchedule.normal(calendar,calendar.fingerprint(),PaperApprovedPolicy.REFERENCE,date,PaperApprovedPolicy.INITIAL_CAPITAL);
            var source=new PaperRuntimeConfiguration.Enabled().paperLedgerDataSource(properties);
            var repository=new PostgresPaperLedgerRepository(source);var account=new com.kitehybrid.platform.paper.domain.PaperAccount.Id(PaperRuntimeGuard.ACCOUNT);
            repository.createSyntheticAccount(account,PaperApprovedPolicy.INITIAL_CAPITAL);
            new PaperAccountInitialization(repository,Clock.systemUTC()).initialize(new PaperJournalCommand.SyntheticContext("paper-runtime-fixture"),account,schedule,APPROVAL);
        }catch(RuntimeException rejected){throw new IllegalStateException("Paper account initialization stopped; preserve evidence before any new attempt");}
    }
}
