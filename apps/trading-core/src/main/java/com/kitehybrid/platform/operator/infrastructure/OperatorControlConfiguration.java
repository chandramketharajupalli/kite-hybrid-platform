package com.kitehybrid.platform.operator.infrastructure;

import com.kitehybrid.platform.shared.application.RuntimeTradingHalt;

import com.kitehybrid.platform.broker.application.auth.KiteAuthenticationSession;
import com.kitehybrid.platform.broker.application.read.*;
import com.kitehybrid.platform.config.TradingProperties;
import com.kitehybrid.platform.operator.application.*;
import com.kitehybrid.platform.order.application.*;
import com.kitehybrid.platform.reconciliation.infrastructure.PostgresReconciliationResolutionProvisioner.Scope;
import com.kitehybrid.platform.reconciliation.infrastructure.PostgresReconciliationResolutions;
import java.time.Clock;
import java.util.Optional;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.*;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

@Configuration(proxyBeanMethods=false)
@EnableConfigurationProperties({OperatorControlConfigurationProperties.class, LiveTestConfigurationProperties.class,
        ReconciliationResolutionConfigurationProperties.class})
public class OperatorControlConfiguration {
    @Bean LiveTestProperties liveTestProperties(LiveTestConfigurationProperties properties) { return properties.domain(); }
    @Bean @Profile("!test")
    OperationalReadiness operationalReadiness(JdbcTemplate jdbc, ObjectProvider<BrokerOrdersProvider> orders,
            ObjectProvider<BrokerTradesProvider> trades, ObjectProvider<org.flywaydb.core.Flyway> flyways,
            ReconciliationResolutionConfigurationProperties resolution, Environment environment) {
        var flyway = flyways.getIfAvailable();
        String schema = null;
        String table = "flyway_schema_history";
        if (flyway != null) {
            var configuration = flyway.getConfiguration();
            // Separate Flyway credentials/datasources can resolve a different $user/search_path.
            // Do not certify the application's schema using evidence from an unverified connection.
            if (configuration.getDataSource() != jdbc.getDataSource())
                return OperatorControlConfiguration::unavailableReadiness;
            schema = configuration.getDefaultSchema();
            if ((schema == null || schema.isBlank()) && configuration.getSchemas().length > 0)
                schema = configuration.getSchemas()[0];
            table = configuration.getTable();
        }
        var scope = resolution.scope(environment);
        if (resolution.enabled()) {
            if (scope.isEmpty() || !"flyway_schema_history".equals(table)
                    || (schema != null && !schema.isBlank() && !"public".equals(schema)))
                return OperatorControlConfiguration::unavailableReadiness;
            schema = "public";
        }
        return new PostgresOperationalReadiness(jdbc, () -> orders.getIfAvailable() != null && trades.getIfAvailable() != null,
                schema, table, scope.orElse(null));
    }

    private static OperationalReadiness.Evidence unavailableReadiness() {
        return new OperationalReadiness.Evidence(false, false, false, false);
    }

    public static boolean resolutionProvisioned(OperationalReadiness readiness) {
        try {
            var evidence = readiness.inspect();
            return evidence.databaseReady() && evidence.reconciliationStoreHealthy();
        } catch (RuntimeException unavailable) {
            return false;
        }
    }

    /** Called only by the explicit terminal host. The caller clears the masked input on exit. */
    public static Optional<ReconciliationAuditResolver> interactiveResolution(Optional<Scope> scope,
            OperationalReadiness readiness, char[] password) {
        if (password == null || password.length == 0) return Optional.empty();
        return scope.map(target -> (order, version, adverse, recovery) -> {
            if (!resolutionProvisioned(readiness)) return false;
            var source = new DriverManagerDataSource(
                    ReconciliationResolutionConfigurationProperties.jdbcUrl(target) + "?connectTimeout=3&socketTimeout=7",
                    target.resolutionWriter(), new String(password));
            return new PostgresReconciliationResolutions(new JdbcTemplate(source), target)
                    .resolve(order, version, adverse, recovery);
        });
    }
    @Bean @Profile("!test")
    AdditionalExecutionChecks liveTestExecutionChecks(OperatorControlConfigurationProperties operator, LiveTestProperties live,
            RuntimeExecutionArming arm, OperationalReadiness operational, Clock clock) {
        return new LiveTestExecutionChecks(operator.enabled(), live, arm, operational, clock);
    }
    @Bean @Profile("!test")
    OperatorExecutionService operatorExecutionService(OperatorControlConfigurationProperties operator, OrderExecutionProperties execution,
            LiveTestProperties live, RuntimeExecutionArming arm, KiteAuthenticationSession session, RuntimeTradingHalt halt,
            OrderRepository orders, ExecutionSafetyPolicy policy, OrderApplicationService application, Clock clock) {
        return new OperatorExecutionService(operator.enabled(), execution, live, arm, session, halt,
                orders, policy, application, clock);
    }
}
