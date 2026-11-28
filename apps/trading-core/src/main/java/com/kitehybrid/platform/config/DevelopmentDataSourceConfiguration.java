package com.kitehybrid.platform.config;

import java.util.Arrays;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.boot.autoconfigure.jdbc.JdbcConnectionDetails;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.ConfigurableEnvironment;

/** Unconditional startup fence, after configuration parsing but before connection-pool/Flyway creation. */
@Configuration(proxyBeanMethods = false)
public class DevelopmentDataSourceConfiguration {
    @Bean
    static BeanFactoryPostProcessor developmentDataSourceGuard(ConfigurableEnvironment environment) {
        return factory -> {
            // Existing offline application tests exclude all database infrastructure. A profile alone is no exemption.
            boolean inertTest = Arrays.equals(environment.getActiveProfiles(), new String[] {"test"})
                    && factory.getBeanNamesForType(DataSource.class, true, false).length == 0
                    && factory.getBeanNamesForType(Flyway.class, true, false).length == 0
                    && factory.getBeanNamesForType(JdbcConnectionDetails.class, true, false).length == 0;
            if (inertTest) {
                try {
                    if (!Binder.get(environment).bind("operator.entra-development.enabled", Boolean.class).orElse(false))
                        return;
                } catch (RuntimeException failure) {
                    throw new IllegalArgumentException("Development datasource configuration rejected: binding");
                }
            }
            DevelopmentDataSourceGuard.validate(environment);
        };
    }
}
