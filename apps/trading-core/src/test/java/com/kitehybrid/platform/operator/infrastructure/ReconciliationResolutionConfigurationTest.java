package com.kitehybrid.platform.operator.infrastructure;

import com.kitehybrid.platform.operator.application.OperationalReadiness.Evidence;
import com.kitehybrid.platform.reconciliation.infrastructure.PostgresReconciliationResolutionProvisioner.Scope;
import com.kitehybrid.platform.shared.domain.Identifiers.OrderId;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.mock.env.MockEnvironment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReconciliationResolutionConfigurationTest {
    private static final String DATABASE = "v23_db";
    private static final String URL = "jdbc:postgresql://127.0.0.1:55437/" + DATABASE;
    private static final Scope SCOPE = new Scope(DATABASE, 55437, "db_owner", "db_reader", "db_writer");

    @Test
    void defaultApplicationContextOmitsTheResolutionCapability() {
        new ApplicationContextRunner().withUserConfiguration(OperatorControlConfiguration.class)
                .withPropertyValues("spring.profiles.active=test")
                .run(context -> {
                    assertNull(context.getStartupFailure());
                    var properties = context.getBean(ReconciliationResolutionConfigurationProperties.class);
                    assertFalse(properties.enabled());
                    assertTrue(properties.scope(readerEnvironment(URL, "db_reader")).isEmpty());
                });
    }

    @Test
    void onlyExactConfiguredLoopbackTargetAndReaderAreAccepted() {
        var properties = new ReconciliationResolutionConfigurationProperties(true,
                DATABASE, 55437, "db_owner", "db_reader", "db_writer");
        assertEquals(Optional.of(SCOPE), properties.scope(readerEnvironment(URL, "db_reader")));
        assertTrue(properties.scope(readerEnvironment(URL, "db_writer")).isEmpty());
        var sharedRole = new ReconciliationResolutionConfigurationProperties(true,
                DATABASE, 55437, "db_owner", "db_reader", "db_reader");
        assertTrue(sharedRole.scope(readerEnvironment(URL, "db_reader")).isEmpty());
    }

    @ParameterizedTest
    @ValueSource(strings = {"jdbc:postgresql://localhost:55437/v23_db",
            "jdbc:postgresql://127.0.0.1:55438/v23_db", "jdbc:postgresql://127.0.0.1:55437/other_db",
            "jdbc:postgresql://127.0.0.1:55437/v23_db?user=db_writer"})
    void foreignOrOverriddenConnectionCannotOptIn(String url) {
        var properties = new ReconciliationResolutionConfigurationProperties(true,
                DATABASE, 55437, "db_owner", "db_reader", "db_writer");
        assertTrue(properties.scope(readerEnvironment(url, "db_reader")).isEmpty());
    }

    @Test
    void missingCredentialOrUnverifiedGrantEvidencePreventsWriterUse() {
        var password = new char[]{'x'};
        assertTrue(OperatorControlConfiguration.interactiveResolution(Optional.empty(), () -> null, password).isEmpty());
        assertTrue(OperatorControlConfiguration.interactiveResolution(Optional.of(SCOPE), () -> null, null).isEmpty());
        var withdrawn = OperatorControlConfiguration.interactiveResolution(Optional.of(SCOPE),
                () -> new Evidence(true, false, true, true), password).orElseThrow();
        assertFalse(withdrawn.resolve(new OrderId(UUID.randomUUID()), 4, UUID.randomUUID(), UUID.randomUUID()));
        assertFalse(OperatorControlConfiguration.resolutionProvisioned(() -> {
            throw new IllegalStateException("fixture failure");
        }));
    }

    @Test
    void unresolvedAuditsAndUnavailableBrokerReadsDoNotPreventExplicitLocalResolution() {
        assertTrue(OperatorControlConfiguration.resolutionProvisioned(() -> new Evidence(true, true, false, false)));
        assertFalse(OperatorControlConfiguration.resolutionProvisioned(() -> new Evidence(false, true, false, false)));
    }

    private static MockEnvironment readerEnvironment(String url, String user) {
        return new MockEnvironment().withProperty("spring.datasource.url", url)
                .withProperty("spring.datasource.username", user);
    }
}
