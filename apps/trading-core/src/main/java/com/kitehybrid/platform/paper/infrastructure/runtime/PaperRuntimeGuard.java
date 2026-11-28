package com.kitehybrid.platform.paper.infrastructure.runtime;

import java.util.*;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.core.env.ConfigurableEnvironment;

/** Configuration-only fence: rejects before constructing a datasource and never prints bound values. */
public final class PaperRuntimeGuard{
    public static final String URL="jdbc:postgresql://127.0.0.1:55438/paper_runtime_1460f";
    public static final String USER="paper_runtime_app";
    public static final String APPROVAL="PHASE-14.60F-PAPER-DEPLOYMENT-01";
    public static final String MARKER="PRIVATE-PAPER-14.60F-01";
    public static final UUID ACCOUNT=UUID.fromString("f1460f00-0000-4000-8000-000000000001");
    private PaperRuntimeGuard(){}
    public static void validate(ConfigurableEnvironment environment){
        try{check(environment,Binder.get(environment));}
        catch(RuntimeException failure){if(failure instanceof Rejected rejected)throw rejected;throw new Rejected("binding");}
    }
    private static void check(ConfigurableEnvironment environment,Binder binder){
        var profiles=Set.copyOf(Arrays.asList(environment.getActiveProfiles()));
        if(!profiles.contains("paper")||!Set.of("paper","development","entra-development").containsAll(profiles))reject("profiles");
        if(!"PAPER".equals(value(binder,"trading.mode","PAPER"))||!bool(binder,"trading.emergency-stop",true))reject("trading-safety");
        for(String key:Set.of("trading.enable-live-trading","kite.rest-enabled","kite.market-data.enabled",
                "kite.market-data.diagnostic-enabled","kite.trading-read.enabled","kite.trading-read.diagnostic-enabled",
                "kite.order-execution.enabled","kite.operator-control.enabled","kite.live-test.enabled","risk.enabled",
                "trading.foundation-api.enabled","universe.diagnostic.enabled","spring.flyway.enabled","paper.runtime.auto-initialize-account"))
            if(bool(binder,key,false))reject("capability");
        if(!"never".equals(value(binder,"spring.sql.init.mode","never")))reject("sql-initialization");
        if(!value(binder,"spring.datasource.url","").isBlank()||!value(binder,"spring.datasource.username","").isBlank()
                ||!value(binder,"spring.datasource.password","").isBlank())reject("shared-datasource");
        if(!value(binder,"spring.flyway.url","").isBlank()||!value(binder,"spring.flyway.user","").isBlank()
                ||!value(binder,"spring.flyway.password","").isBlank())reject("migration-options");
        boolean enabled=bool(binder,"paper.runtime.enabled",false);
        if(!enabled){
            if(bool(binder,"paper.control.enabled",false))reject("control-without-runtime");
            if(bool(binder,"paper.monitoring.enabled",false))reject("monitoring-without-runtime");
            if(bool(binder,"paper.runtime.scheduler-enabled",false))reject("scheduler-without-runtime");
            return;
        }
        if(bool(binder,"paper.control.enabled",false) && !bool(binder,"paper.monitoring.enabled",false))reject("control-without-monitoring");
        var properties=binder.bind("paper.runtime",PaperRuntimeProperties.class).orElseThrow(()->new IllegalArgumentException("Paper runtime properties required"));
        if(!APPROVAL.equals(properties.deploymentApproval())||!URL.equals(properties.jdbcUrl())||!USER.equals(properties.databaseUser()))reject("deployment-binding");
        if(properties.databasePassword()==null||properties.databasePassword().isBlank()||properties.databasePassword().contains("${"))reject("credential");
        if(!properties.expectedSystemIdentifier().matches("[0-9]{15,20}")||"7703302551191064340".equals(properties.expectedSystemIdentifier()))reject("system-identity");
        if(!ACCOUNT.equals(UUID.fromString(properties.accountId())))reject("account-binding");
        var calendar=java.nio.file.Path.of(properties.calendarPath());
        if(!calendar.isAbsolute()||properties.calendarPath().startsWith("\\\\")||properties.calendarPath().startsWith("//")
                ||!calendar.normalize().equals(calendar)||!properties.calendarSha256().matches("[0-9a-fA-F]{64}"))reject("calendar-binding");
        java.time.LocalDate.parse(properties.sessionDate());
        if(bool(binder,"paper.monitoring.enabled",false)){
            if(!properties.accountId().equals(value(binder,"paper.monitoring.account-id",""))
                    ||value(binder,"paper.monitoring.operator-account","").isBlank())reject("monitoring-account");
        }
    }
    private static boolean bool(Binder binder,String key,boolean fallback){return binder.bind(key,Boolean.class).orElse(fallback);}
    private static String value(Binder binder,String key,String fallback){return binder.bind(key,String.class).orElse(fallback);}
    private static void reject(String reason){throw new Rejected(reason);}
    private static final class Rejected extends IllegalArgumentException{Rejected(String reason){super("Paper runtime configuration rejected: "+reason);}}
}
