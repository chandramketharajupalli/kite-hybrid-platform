package com.kitehybrid.platform.paper.infrastructure.runtime;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import static org.junit.jupiter.api.Assertions.*;
import static org.assertj.core.api.Assertions.assertThat;

class PaperRuntimeGuardTest{
    static MockEnvironment environment(){var env=new MockEnvironment();env.setActiveProfiles("paper");return env;}
    static MockEnvironment enabled(){return environment().withProperty("paper.runtime.enabled","true")
            .withProperty("paper.runtime.deployment-approval",PaperRuntimeGuard.APPROVAL).withProperty("paper.runtime.jdbc-url",PaperRuntimeGuard.URL)
            .withProperty("paper.runtime.database-user",PaperRuntimeGuard.USER).withProperty("paper.runtime.database-password","synthetic-placeholder")
            .withProperty("paper.runtime.expected-system-identifier","7703302551191064001").withProperty("paper.runtime.account-id","f1460f00-0000-4000-8000-000000000001")
            .withProperty("paper.runtime.calendar-path","D:/Yogendra/kite-hybrid-platform/synthetic-calendar.json").withProperty("paper.runtime.calendar-sha256","a".repeat(64))
            .withProperty("paper.runtime.session-date","2026-11-27");}
    @Test void disabledProfileCreatesNoDatasourceRepositoryOrStartupRunner(){
        new ApplicationContextRunner().withUserConfiguration(PaperRuntimeConfiguration.class)
                .withInitializer(context->context.getEnvironment().setActiveProfiles("paper")).run(context->{
                    assertThat(context).hasNotFailed().doesNotHaveBean(javax.sql.DataSource.class)
                            .doesNotHaveBean(com.kitehybrid.platform.paper.application.PaperLedgerRepository.class)
                            .doesNotHaveBean(org.springframework.boot.ApplicationRunner.class);
                });
    }
    @Test void disabledRuntimeStillRejectsUnsafeCapabilitiesAndAutomaticStateChanges(){
        for(String key:java.util.List.of("trading.enable-live-trading","kite.rest-enabled","kite.market-data.enabled","kite.order-execution.enabled",
                "spring.flyway.enabled","paper.runtime.auto-initialize-account"))
            assertThrows(IllegalArgumentException.class,()->PaperRuntimeGuard.validate(environment().withProperty(key,"true")));
        assertThrows(IllegalArgumentException.class,()->PaperRuntimeGuard.validate(environment().withProperty("trading.emergency-stop","false")));
        assertThrows(IllegalArgumentException.class,()->PaperRuntimeGuard.validate(environment().withProperty("spring.sql.init.mode","always")));
    }
    @Test void dedicatedBindingAcceptsOnlyExplicitApprovedPrivateTarget(){
        assertDoesNotThrow(()->PaperRuntimeGuard.validate(enabled()));
        for(String key:java.util.List.of("paper.runtime.jdbc-url","paper.runtime.database-user","paper.runtime.deployment-approval","paper.runtime.expected-system-identifier","paper.runtime.account-id"))
            assertThrows(IllegalArgumentException.class,()->PaperRuntimeGuard.validate(enabled().withProperty(key,"unapproved")));
        assertThrows(IllegalArgumentException.class,()->PaperRuntimeGuard.validate(enabled().withProperty("spring.datasource.url","jdbc:postgresql://127.0.0.1:55434/postgres")));
    }
    @Test void unexpectedProfilesAndUnboundMonitoringFailClosed(){
        var env=enabled();env.setActiveProfiles("paper","production");assertThrows(IllegalArgumentException.class,()->PaperRuntimeGuard.validate(env));
        assertThrows(IllegalArgumentException.class,()->PaperRuntimeGuard.validate(environment().withProperty("paper.monitoring.enabled","true")));
        assertThrows(IllegalArgumentException.class,()->PaperRuntimeGuard.validate(environment().withProperty("paper.runtime.scheduler-enabled","true")));
        assertThrows(IllegalArgumentException.class,()->PaperRuntimeGuard.validate(enabled().withProperty("paper.monitoring.enabled","true")
                .withProperty("paper.monitoring.account-id","00000000-0000-0000-0000-000000000000")));
    }
    @Test void rejectionAndPropertiesNeverEchoCredentials(){
        var env=enabled().withProperty("paper.runtime.database-password","secret-synthetic-value").withProperty("paper.runtime.jdbc-url","wrong-secret-target");
        var failure=assertThrows(IllegalArgumentException.class,()->PaperRuntimeGuard.validate(env));
        assertFalse(failure.toString().contains("secret"));assertNull(failure.getCause());
        var properties=new PaperRuntimeProperties(false,"","","","secret-synthetic-value","","",false);
        assertFalse(properties.toString().contains("secret"));
    }
}
