package com.kitehybrid.platform.broker.infrastructure.kite;

import com.kitehybrid.platform.broker.application.auth.KiteIsolatedAuthenticationDiagnostic;
import java.util.Base64;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import static org.assertj.core.api.Assertions.assertThat;

class KiteDiagnosticApplicationTest {
    private static WebApplicationContextRunner context() {
        return new WebApplicationContextRunner().withUserConfiguration(KiteDiagnosticApplication.class)
                .withInitializer(c -> {
                    c.getEnvironment().setActiveProfiles("kite-isolated-diagnostic");
                    new ConfigDataApplicationContextInitializer().initialize(c);
                })
                .withPropertyValues("kite.diagnostic.enabled=true",
                        "kite.diagnostic.approval=PHASE-14.60I-KITE-DIAGNOSTIC-01",
                        "server.address=127.0.0.1", "server.port=18080",
                        "kite.auth.redirect-url=http://localhost:18080/api/broker/kite/auth/callback",
                        "kite.auth.encryption-key="+Base64.getEncoder().encodeToString(new byte[32]),
                        "kite.api-key=synthetic", "kite.api-secret=synthetic",
                        "kite.diagnostic.database-password=fixture",
                        "kite.diagnostic.system-identifier=7711111111111111111");
    }

    @Test void explicitStandaloneContextHasNoTradingSessionOrStartupDatabaseConnection() {
        context().run(c -> {
            assertThat(c).hasNotFailed();
            assertThat(c.getEnvironment().getProperty("management.endpoint.health.group.readiness.include"))
                    .isEqualTo("readinessState");
            assertThat(c).hasSingleBean(KiteIsolatedAuthenticationDiagnostic.class);
            assertThat(c).doesNotHaveBean(KiteSession.class);
            assertThat(c).doesNotHaveBean(KiteInfrastructureConfiguration.class);
        });
    }

    @Test void mismatchInCallbackPortOrUnsafeServerAddressFailsClosed() {
        context().withPropertyValues("server.port=18081").run(c -> assertThat(c).hasFailed());
        context().withPropertyValues("server.address=0.0.0.0").run(c -> assertThat(c).hasFailed());
    }
}
