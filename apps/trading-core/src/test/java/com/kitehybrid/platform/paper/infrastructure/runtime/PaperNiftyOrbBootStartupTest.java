package com.kitehybrid.platform.paper.infrastructure.runtime;

import com.kitehybrid.platform.broker.infrastructure.kite.KiteSession;
import com.kitehybrid.platform.orb.application.NiftyOrbKiteExecutionBridge;
import com.kitehybrid.platform.orb.application.NiftyOrbPaperWorkflow;
import com.kitehybrid.platform.orb.infrastructure.NiftyOrbSyntheticPaperScheduler;
import com.kitehybrid.platform.order.application.OrderExecutionGateway;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.actuate.health.HealthEndpointGroups;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.web.context.support.StandardServletEnvironment;

import javax.sql.DataSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PaperNiftyOrbBootStartupTest {
    @Test
    void dedicatedPaperApplicationBootsWithTradingAndOrbDisabled() {
        try (var context = startPaper()) {
            var environment = context.getEnvironment();
            assertThat(environment.getActiveProfiles()).containsExactly("paper");
            assertThat(environment.getProperty("trading.mode")).isEqualTo("PAPER");
            assertThat(environment.getProperty("trading.enable-live-trading", Boolean.class)).isFalse();
            assertThat(environment.getProperty("trading.emergency-stop", Boolean.class)).isTrue();
            assertThat(environment.getProperty("paper.runtime.enabled", Boolean.class)).isFalse();
            assertThat(environment.getProperty("paper.runtime.scheduler-enabled", Boolean.class)).isFalse();
            assertThat(environment.getProperty("spring.flyway.enabled", Boolean.class)).isFalse();
            assertThat(environment.getProperty("spring.sql.init.mode")).isEqualTo("never");

            assertThat(context).isInstanceOfSatisfying(ServletWebServerApplicationContext.class, web ->
                    assertThat(web.getWebServer().getPort()).isNegative());
            assertThat(context.getBeansOfType(PaperRuntimeApplication.class)).hasSize(1);
            assertThat(context.getBeansOfType(NiftyOrbPaperWorkflow.class)).isEmpty();
            assertThat(context.getBeansOfType(NiftyOrbSyntheticPaperScheduler.class)).isEmpty();
            assertThat(context.getBeansOfType(NiftyOrbKiteExecutionBridge.class)).isEmpty();
            assertThat(context.getBeansOfType(OrderExecutionGateway.class)).isEmpty();
            assertThat(context.getBeansOfType(KiteSession.class)).isEmpty();
            assertThat(context.getBeansOfType(DataSource.class)).isEmpty();
            assertThat(context.getBeansOfType(Flyway.class)).isEmpty();
            var readiness = context.getBean(HealthEndpointGroups.class).get("readiness");
            assertThat(readiness.isMember("readinessState")).isTrue();
            assertThat(readiness.isMember("db")).isFalse();
        }
    }

    @ParameterizedTest
    @CsvSource({
            "--trading.emergency-stop=false, trading-safety",
            "--kite.order-execution.enabled=true, capability"
    })
    void dedicatedPaperApplicationRejectsUnsafeOverrides(String override, String reason) {
        assertThatThrownBy(() -> {
            try (var context = startPaper(override)) {
                throw new AssertionError("PAPER startup accepted " + override);
            }
        }).hasStackTraceContaining("Paper runtime configuration rejected: " + reason);
    }

    private static ConfigurableApplicationContext startPaper(String... overrides) {
        var environment = new StandardServletEnvironment();
        environment.getPropertySources().remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
        environment.getPropertySources().remove(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME);
        String[] arguments = new String[4 + overrides.length];
        arguments[0] = "--spring.config.location=classpath:/";
        arguments[1] = "--server.port=-1";
        arguments[2] = "--management.server.port=-1";
        arguments[3] = "--logging.level.root=OFF";
        System.arraycopy(overrides, 0, arguments, 4, overrides.length);
        return new SpringApplicationBuilder(PaperRuntimeApplication.class)
                .environment(environment)
                .profiles("paper")
                .web(WebApplicationType.SERVLET)
                .run(arguments);
    }
}
