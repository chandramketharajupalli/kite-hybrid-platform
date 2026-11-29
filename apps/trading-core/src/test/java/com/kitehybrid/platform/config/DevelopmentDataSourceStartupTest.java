package com.kitehybrid.platform.config;

import com.kitehybrid.platform.bootstrap.TradingCoreApplication;
import com.zaxxer.hikari.HikariDataSource;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.flyway.FlywayAutoConfiguration;
import org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration;
import org.springframework.boot.autoconfigure.sql.init.SqlInitializationAutoConfiguration;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.PropertySource;
import org.springframework.core.env.StandardEnvironment;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

/** Bean-factory tests only. Never runs the application, a server, a migration or a real JDBC connection. */
class DevelopmentDataSourceStartupTest {
    @TempDir Path directory;

    private ApplicationContextRunner runner() {
        return new ApplicationContextRunner()
                .withInitializer(context -> {
                    var environment = context.getEnvironment();
                    environment.getPropertySources().remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
                    environment.getPropertySources().remove(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME);
                    environment.setActiveProfiles("development", "entra-development");
                })
                .withUserConfiguration(DevelopmentDataSourceConfiguration.class)
                .withPropertyValues("spring.datasource.url=jdbc:postgresql://127.0.0.1:55434/phase1447o_app_dev",
                        "spring.datasource.username=phase1447o_app_runtime", "spring.datasource.password=synthetic-only",
                        "spring.flyway.enabled=false", "spring.sql.init.mode=never");
    }

    @Test void mainApplicationUnconditionallyImportsGuard() {
        assertThat(TradingCoreApplication.class.getAnnotation(Import.class).value())
                .contains(DevelopmentDataSourceConfiguration.class);
        assertThat(DevelopmentDataSourceConfiguration.class.getAnnotations())
                .noneMatch(annotation -> annotation.annotationType().getSimpleName().startsWith("Conditional")
                        || annotation.annotationType().getSimpleName().equals("Profile"));
    }

    @Test void approvedBootDatasourceBindingDoesNotStartAPoolOrConnect() {
        var connections = new AtomicInteger();
        try (var pools = mockConstruction(HikariDataSource.class, (mock, context) ->
                when(mock.getConnection()).thenAnswer(invocation -> {
                    connections.incrementAndGet();
                    throw new AssertionError("JDBC attempted by offline context");
                }))) {
            runner().withConfiguration(AutoConfigurations.of(DataSourceAutoConfiguration.class,
                    FlywayAutoConfiguration.class, SqlInitializationAutoConfiguration.class))
                    .run(context -> {
                        assertThat(context).hasNotFailed().hasSingleBean(DataSource.class).doesNotHaveBean(Flyway.class);
                        assertThat(pools.constructed()).hasSize(1);
                        var pool = pools.constructed().getFirst();
                        verify(pool).setJdbcUrl("jdbc:postgresql://127.0.0.1:55434/phase1447o_app_dev");
                        verify(pool).setUsername("phase1447o_app_runtime");
                        verify(pool, never()).getConnection();
                    });
            assertThat(connections).hasValue(0);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "spring.datasource.url=jdbc:postgresql://127.0.0.1:5432/phase1447o_app_dev",
            "spring.datasource.url=jdbc:postgresql://127.0.0.1:55432/phase1447o_app_dev",
            "spring.datasource.url=jdbc:postgresql://127.0.0.1:55434/postgres",
            "spring.datasource.username=postgres",
            "spring.datasource.username=phase1456_cluster_admin",
            "spring.datasource.hikari.jdbc-url=jdbc:postgresql://127.0.0.1:55434/phase1447o_fixture",
            "spring.flyway.enabled=true", "spring.sql.init.mode=always",
            "operator.entra-development.enabled=true", "trading.emergency-stop=false",
            "operator.entra-development.database-url=jdbc:postgresql://127.0.0.1:55434/phase1447o_app_dev",
            "spring.main.lazy-initialization=true"
    })
    void directStartupRejectsBeforePoolOrMigrationConstruction(String override) {
        try (var pools = mockConstruction(HikariDataSource.class); var migrations = mockConstruction(Flyway.class)) {
            var attempt = runner().withPropertyValues(override);
            // Lazy initialization must not defer rejection of missing credentials.
            if (override.startsWith("spring.main.lazy-initialization="))
                attempt = attempt.withPropertyValues("spring.datasource.password=");
            attempt
                    .withConfiguration(AutoConfigurations.of(DataSourceAutoConfiguration.class,
                            FlywayAutoConfiguration.class, SqlInitializationAutoConfiguration.class))
                    .run(context -> {
                        assertThat(context).hasFailed();
                        assertThat(context.getStartupFailure()).hasMessageContaining("Development datasource configuration rejected");
                    });
            assertThat(pools.constructed()).isEmpty();
            assertThat(migrations.constructed()).isEmpty();
        }
    }

    @Test void testProfileCannotExemptARealDatasourceDefinition() {
        try (var pools = mockConstruction(HikariDataSource.class)) {
            runner().withInitializer(context -> context.getEnvironment().setActiveProfiles("test"))
                    .withConfiguration(AutoConfigurations.of(DataSourceAutoConfiguration.class))
                    .run(context -> assertThat(context).hasFailed());
            assertThat(pools.constructed()).isEmpty();
        }
    }

    @Test void inertOfflineTestContextStillWorksWithoutDatabaseInfrastructure() {
        runner().withInitializer(context -> context.getEnvironment().setActiveProfiles("test"))
                .run(context -> assertThat(context).hasNotFailed().doesNotHaveBean(DataSource.class));
    }

    @Test void latePropertySourceIsCheckedBeforeSingletonConstruction() throws Exception {
        Path file = directory.resolve("late.properties");
        Files.writeString(file, "spring.datasource.hikari.jdbc-url=jdbc:postgresql://127.0.0.1:55434/protected\n");
        try (var pools = mockConstruction(HikariDataSource.class)) {
            runner().withPropertyValues("guard.test.override=" + file.toUri())
                    .withUserConfiguration(LateConfiguration.class)
                    .withConfiguration(AutoConfigurations.of(DataSourceAutoConfiguration.class))
                    .run(context -> assertThat(context).hasFailed());
            assertThat(pools.constructed()).isEmpty();
        }
    }

    @Test void actualLocalConfigImportCannotIntroduceAnotherDatasource() throws Exception {
        Path imported = directory.resolve("imported.properties");
        Files.writeString(imported, "spring.datasource.hikari.username=postgres\n");
        Path config = directory.resolve("application.properties");
        Files.writeString(config, "spring.config.import=" + imported.toUri() + "\n");
        try (var pools = mockConstruction(HikariDataSource.class)) {
            runner().withPropertyValues("spring.config.location=" + config.toUri())
                    .withInitializer(new ConfigDataApplicationContextInitializer())
                    .withConfiguration(AutoConfigurations.of(DataSourceAutoConfiguration.class))
                    .run(context -> assertThat(context).hasFailed());
            assertThat(pools.constructed()).isEmpty();
        }
    }

    @Test void actualProfileSpecificConfigCannotIntroduceAnotherDatasource() throws Exception {
        Path config = directory.resolve("application.properties");
        Files.writeString(config, "# synthetic configuration only\n");
        Files.writeString(directory.resolve("application-development.properties"),
                "spring.datasource.hikari.data-source-properties.user=postgres\n");
        try (var pools = mockConstruction(HikariDataSource.class)) {
            runner().withPropertyValues("spring.config.location=" + config.toUri())
                    .withInitializer(new ConfigDataApplicationContextInitializer())
                    .withConfiguration(AutoConfigurations.of(DataSourceAutoConfiguration.class))
                    .run(context -> assertThat(context).hasFailed());
            assertThat(pools.constructed()).isEmpty();
        }
    }

    @Configuration(proxyBeanMethods = false)
    @PropertySource("${guard.test.override}")
    static class LateConfiguration { }
}
