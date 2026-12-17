package com.kitehybrid.platform.operator.infrastructure;

import com.kitehybrid.platform.reconciliation.infrastructure.PostgresReconciliationResolutionProvisioner.Scope;
import java.util.Optional;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.core.env.Environment;

/** Non-secret settings for the explicitly provisioned local V23 database and roles. */
@ConfigurationProperties("kite.operator-control.reconciliation-resolution")
public record ReconciliationResolutionConfigurationProperties(@DefaultValue("false") boolean enabled,
        String database, @DefaultValue("0") int port, String owner, String reader, String writer) {
    public Optional<Scope> scope(Environment environment) {
        if (!enabled) return Optional.empty();
        try {
            var scope = new Scope(database, port, owner, reader, writer);
            if (jdbcUrl(scope).equals(environment.getProperty("spring.datasource.url"))
                    && reader.equals(environment.getProperty("spring.datasource.username"))) {
                return Optional.of(scope);
            }
        } catch (IllegalArgumentException invalid) {
            // Do not report configuration values.
        }
        return Optional.empty();
    }

    static String jdbcUrl(Scope scope) {
        return "jdbc:postgresql://127.0.0.1:" + scope.port() + "/" + scope.database();
    }
}
