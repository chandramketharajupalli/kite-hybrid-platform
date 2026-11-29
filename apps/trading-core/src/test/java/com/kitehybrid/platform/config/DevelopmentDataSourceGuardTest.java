package com.kitehybrid.platform.config;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Properties;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.PropertiesPropertySource;
import org.springframework.core.env.SimpleCommandLinePropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.env.SystemEnvironmentPropertySource;

import static org.junit.jupiter.api.Assertions.*;

/** Synthetic property binding only: never starts the application, reads secrets or opens JDBC. */
class DevelopmentDataSourceGuardTest {
    private static final String PRIMARY = "jdbc:postgresql://127.0.0.1:55434/phase1447o_app_dev";
    private static final String REGISTRY = "jdbc:postgresql://127.0.0.1:55434/phase1447o_registry_dev";
    private static final String PRIMARY_USER = "phase1447o_app_runtime";
    private static final String REGISTRY_USER = "phase1447o_registry_runtime";
    private static final String REGISTRY_FILE = Path.of("target", "synthetic-registry-secret-not-read")
            .toAbsolutePath().toString();
    private static final String SECRET = "synthetic-secret-do-not-disclose";

    private static Map<String, Object> approved() {
        var values = new LinkedHashMap<String, Object>();
        values.put("spring.datasource.url", PRIMARY);
        values.put("spring.datasource.username", PRIMARY_USER);
        values.put("spring.datasource.password", SECRET);
        values.put("spring.flyway.enabled", "false");
        values.put("spring.sql.init.mode", "never");
        values.put("trading.mode", "PAPER");
        values.put("trading.emergency-stop", "true");
        values.put("trading.enable-live-trading", "false");
        values.put("risk.enabled", "false");
        values.put("kite.rest-enabled", "false");
        values.put("kite.order-execution.enabled", "false");
        values.put("operator.entra-development.enabled", "true");
        values.put("operator.entra-development.database-url", REGISTRY);
        values.put("operator.entra-development.database-user", REGISTRY_USER);
        values.put("operator.entra-development.database-password-file", REGISTRY_FILE);
        return values;
    }

    private static StandardEnvironment environment(Map<String, Object> values) {
        var environment = new StandardEnvironment();
        // No inherited credentials, JVM flags, or host environment participates in these tests.
        environment.getPropertySources().remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
        environment.getPropertySources().remove(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME);
        environment.getPropertySources().addLast(new MapPropertySource("approved-file", values));
        environment.setActiveProfiles("development", "entra-development");
        return environment;
    }

    private static IllegalArgumentException rejected(StandardEnvironment environment) {
        var failure = assertThrows(IllegalArgumentException.class,
                () -> DevelopmentDataSourceGuard.validate(environment));
        assertTrue(failure.getMessage().startsWith("Development datasource configuration rejected:"));
        assertFalse(failure.getMessage().contains(SECRET));
        assertNull(failure.getCause(), "Binding/parser causes can expose original secret-bearing values");
        return failure;
    }

    @Test void approvedIndependentTargetsAndIdentitiesAreAcceptedWithoutReadingCredentials() {
        assertDoesNotThrow(() -> DevelopmentDataSourceGuard.validate(environment(approved())));
        assertDoesNotThrow(() -> DevelopmentDataSourceGuard.validateRegistry(REGISTRY, REGISTRY_USER, REGISTRY_FILE));
    }

    @Test void retired55432TargetsAreRejectedForBothDatasources() {
        var values = approved();
        values.put("spring.datasource.url", PRIMARY.replace(":55434/", ":55432/"));
        assertEquals("Development datasource configuration rejected: primary-target",
                rejected(environment(values)).getMessage());
        var registryFailure = assertThrows(IllegalArgumentException.class,
                () -> DevelopmentDataSourceGuard.validateRegistry(
                        REGISTRY.replace(":55434/", ":55432/"), REGISTRY_USER, REGISTRY_FILE));
        assertEquals("Development datasource configuration rejected: registry-target",
                registryFailure.getMessage());
    }

    @Test void successfulBootstrapLoginCannotBecomeAnApplicationOrRegistryIdentity() {
        var values = approved();
        values.put("spring.datasource.url", "jdbc:postgresql://127.0.0.1:55434/postgres");
        values.put("spring.datasource.username", "phase1456_cluster_admin");
        assertEquals("Development datasource configuration rejected: primary-target",
                rejected(environment(values)).getMessage());
        values.put("spring.datasource.url", PRIMARY);
        assertEquals("Development datasource configuration rejected: primary-identity",
                rejected(environment(values)).getMessage());
        var registryFailure = assertThrows(IllegalArgumentException.class,
                () -> DevelopmentDataSourceGuard.validateRegistry(REGISTRY,
                        "phase1456_cluster_admin", REGISTRY_FILE));
        assertEquals("Development datasource configuration rejected: registry-identity",
                registryFailure.getMessage());
    }

    @Test void primaryGuardAlsoAppliesWithoutTheEntraProfileOrRegistry() {
        var values = approved();
        values.keySet().removeIf(name -> name.startsWith("operator.entra-development."));
        var environment = environment(values);
        environment.setActiveProfiles("development");
        assertDoesNotThrow(() -> DevelopmentDataSourceGuard.validate(environment));
        values.put("spring.datasource.url", "jdbc:postgresql://127.0.0.1:5432/phase1447o_app_dev");
        rejected(environment);
    }

    static Stream<String> unsafePrimaryUrls() {
        return Stream.of(
                "", " ", "${MISSING_DATABASE_URL}",
                "jdbc:postgresql://localhost:55434/phase1447o_app_dev",
                "jdbc:postgresql://127.0.0.2:55434/phase1447o_app_dev",
                "jdbc:postgresql://database.example.invalid:55434/phase1447o_app_dev",
                "jdbc:postgresql://127.0.0.1:5432/phase1447o_app_dev",
                "jdbc:postgresql://127.0.0.1:55433/phase1447o_app_dev",
                "jdbc:postgresql://127.0.0.1/phase1447o_app_dev",
                "jdbc:postgresql:phase1447o_app_dev",
                "jdbc:postgresql://127.0.0.1:55434/phase1447o_registry_dev",
                "jdbc:postgresql://127.0.0.1:55434/phase1447o_fixture",
                "jdbc:postgresql://127.0.0.1:55434/migration_evidence",
                "jdbc:postgresql://127.0.0.1:55434/production",
                "jdbc:mysql://127.0.0.1:55434/phase1447o_app_dev",
                PRIMARY + "?user=postgres", PRIMARY + "?password=" + SECRET,
                PRIMARY + "?socketFactory=untrusted.Factory", PRIMARY + "#fragment",
                PRIMARY + "/", PRIMARY + ";user=postgres", PRIMARY + "\n",
                " " + PRIMARY, PRIMARY.replace("app_dev", "app%5fdev"),
                "jdbc:postgresql://postgres:" + SECRET + "@127.0.0.1:55434/phase1447o_app_dev",
                "jdbc:postgresql://127.0.0.1:55434,remote.invalid:5432/phase1447o_app_dev",
                "jdbc:postgresql://[::1]:55434/phase1447o_app_dev",
                "jdbc:postgresql://127.0.0.1:not-a-port/phase1447o_app_dev");
    }

    @ParameterizedTest @MethodSource("unsafePrimaryUrls")
    void rejectsNonCanonicalPrimaryUrls(String url) {
        var values = approved();
        values.put("spring.datasource.url", url);
        rejected(environment(values));
    }

    @ParameterizedTest @ValueSource(strings = {"postgres", "trading", "evidence_fixture_admin",
            "phase1447o_migrator", "phase1447o_registry_runtime", "fixture_user", "", "PHASE1447O_APP_RUNTIME"})
    void rejectsUnapprovedPrimaryIdentities(String username) {
        var values = approved();
        values.put("spring.datasource.username", username);
        rejected(environment(values));
    }

    @ParameterizedTest @ValueSource(strings = {"spring.datasource.url", "spring.datasource.username", "spring.datasource.password"})
    void requiresEveryPrimaryCredentialPropertyExplicitly(String key) {
        var values = approved();
        values.remove(key);
        rejected(environment(values));
    }

    @ParameterizedTest @ValueSource(strings = {"", " ", "\t", "${MISSING_DATABASE_PASSWORD}", "invalid\npassword", "invalid\rpassword"})
    void rejectsMissingUnresolvedOrControlCharacterPasswords(String password) {
        var values = approved();
        values.put("spring.datasource.password", password);
        rejected(environment(values));
    }

    static Stream<Arguments> unsafeRegistryValues() {
        return Stream.of(
                Arguments.of(null, REGISTRY_USER, REGISTRY_FILE),
                Arguments.of(REGISTRY, null, REGISTRY_FILE),
                Arguments.of(REGISTRY, REGISTRY_USER, null),
                Arguments.of(PRIMARY, REGISTRY_USER, REGISTRY_FILE),
                Arguments.of(REGISTRY.replace("55434", "5432"), REGISTRY_USER, REGISTRY_FILE),
                Arguments.of(REGISTRY.replace("55434", "55433"), REGISTRY_USER, REGISTRY_FILE),
                Arguments.of(REGISTRY.replace("127.0.0.1", "localhost"), REGISTRY_USER, REGISTRY_FILE),
                Arguments.of(REGISTRY.replace("registry_dev", "fixture"), REGISTRY_USER, REGISTRY_FILE),
                Arguments.of(REGISTRY.replace("phase1447o_registry_dev", "migration_evidence"), REGISTRY_USER, REGISTRY_FILE),
                Arguments.of(REGISTRY + "?user=postgres", REGISTRY_USER, REGISTRY_FILE),
                Arguments.of(REGISTRY + "?password=" + SECRET, REGISTRY_USER, REGISTRY_FILE),
                Arguments.of("jdbc:postgresql:phase1447o_registry_dev", REGISTRY_USER, REGISTRY_FILE),
                Arguments.of(REGISTRY, PRIMARY_USER, REGISTRY_FILE),
                Arguments.of(REGISTRY, "postgres", REGISTRY_FILE),
                Arguments.of(REGISTRY, "evidence_fixture_admin", REGISTRY_FILE),
                Arguments.of(REGISTRY, "phase1447o_migrator", REGISTRY_FILE),
                Arguments.of(REGISTRY, "fixture_user", REGISTRY_FILE),
                Arguments.of(REGISTRY, REGISTRY_USER, ""),
                Arguments.of(REGISTRY, REGISTRY_USER, "relative-secret.txt"),
                Arguments.of(REGISTRY, REGISTRY_USER, "${MISSING_REGISTRY_REFERENCE}"),
                Arguments.of(REGISTRY, REGISTRY_USER, "\\\\remote.invalid\\share\\secret.txt"),
                Arguments.of(REGISTRY, REGISTRY_USER, "//remote.invalid/share/secret.txt"),
                Arguments.of(REGISTRY, REGISTRY_USER, Path.of(REGISTRY_FILE).getParent().resolve("..")
                        .resolve("synthetic-secret.txt").toString()),
                Arguments.of(REGISTRY, REGISTRY_USER, REGISTRY_FILE + "\n"));
    }

    @ParameterizedTest @MethodSource("unsafeRegistryValues")
    void independentlyRejectsUnsafeRegistryTargetsAndReferences(String url, String username, String reference) {
        var failure = assertThrows(IllegalArgumentException.class,
                () -> DevelopmentDataSourceGuard.validateRegistry(url, username, reference));
        assertFalse(failure.getMessage().contains(SECRET));
        assertNull(failure.getCause());
    }

    @ParameterizedTest @ValueSource(strings = {"database-url", "database-user", "database-password-file"})
    void registryNeverFallsBackToPrimaryConfiguration(String suffix) {
        var values = approved();
        values.remove("operator.entra-development." + suffix);
        rejected(environment(values));
    }

    @Test void disabledRegistryCannotCarryAnUnsafeFutureTarget() {
        var values = approved();
        values.put("operator.entra-development.enabled", "false");
        values.put("operator.entra-development.database-url", PRIMARY);
        rejected(environment(values));
    }

    static Stream<Arguments> unsafeProfiles() {
        return Stream.of(new String[0], new String[]{"production"}, new String[]{"test"},
                new String[]{"entra-development"}, new String[]{"development", "production"},
                new String[]{"development", "test"}, new String[]{"development", "entra-development", "production"},
                new String[]{"development", "entra-development", "unreviewed"})
                .map(profiles -> Arguments.of((Object) profiles));
    }

    @ParameterizedTest @MethodSource("unsafeProfiles")
    void rejectsUnsafeOrMissingActiveProfiles(String[] profiles) {
        var environment = environment(approved());
        environment.setActiveProfiles(profiles);
        rejected(environment);
    }

    @Test void enabledRegistryRequiresTheExplicitEntraProfile() {
        var environment = environment(approved());
        environment.setActiveProfiles("development");
        rejected(environment);
    }

    @ParameterizedTest @ValueSource(strings = {"trading.enable-live-trading", "risk.enabled", "kite.rest-enabled",
            "kite.order-execution.enabled", "kite.market-data.enabled", "kite.trading-read.enabled",
            "kite.operator-control.enabled", "kite.live-test.enabled"})
    void rejectsTradingAndBrokerActivation(String property) {
        var values = approved();
        values.put(property, "true");
        rejected(environment(values));
    }

    @Test void paperModeAndEmergencyStopRemainMandatory() {
        var values = approved();
        values.put("trading.mode", "LIVE");
        rejected(environment(values));
        values.put("trading.mode", "PAPER");
        values.put("trading.emergency-stop", "false");
        rejected(environment(values));
    }

    static Stream<Arguments> alternateConnectionRoutes() {
        return Stream.of(
                Arguments.of("spring.datasource.hikari.jdbc-url", REGISTRY),
                Arguments.of("spring.datasource.hikari.username", "postgres"),
                Arguments.of("spring.datasource.hikari.password", SECRET),
                Arguments.of("spring.datasource.hikari.data-source-properties.user", "postgres"),
                Arguments.of("spring.datasource.hikari.data-source-properties.serverName", "remote.invalid"),
                Arguments.of("spring.datasource.hikari.connection-init-sql", "select 1"),
                Arguments.of("spring.datasource.jndi-name", "java:comp/env/jdbc/unsafe"),
                Arguments.of("spring.datasource.type", "org.springframework.jdbc.datasource.DriverManagerDataSource"),
                Arguments.of("spring.datasource.driver-class-name", "untrusted.Driver"),
                Arguments.of("spring.datasource.tomcat.url", REGISTRY),
                Arguments.of("spring.datasource.dbcp2.url", REGISTRY),
                Arguments.of("spring.datasource.xa.data-source-class-name", "untrusted.DataSource"),
                Arguments.of("spring.flyway.enabled", "true"),
                Arguments.of("spring.flyway.url", REGISTRY),
                Arguments.of("spring.flyway.user", "postgres"),
                Arguments.of("spring.flyway.password", SECRET),
                Arguments.of("spring.flyway.driver-class-name", "untrusted.Driver"),
                Arguments.of("spring.flyway.jdbc-properties.user", "postgres"),
                Arguments.of("spring.flyway.jdbc-properties[password]", SECRET),
                Arguments.of("spring.flyway.init-sqls[0]", "select 1"),
                Arguments.of("spring.sql.init.username", "postgres"),
                Arguments.of("spring.sql.init.password", SECRET),
                Arguments.of("spring.sql.init.mode", "always"));
    }

    @ParameterizedTest @MethodSource("alternateConnectionRoutes")
    void rejectsAlternatePoolsAndInitializationConnections(String key, String value) {
        var values = approved();
        values.put(key, value);
        rejected(environment(values));
    }

    @ParameterizedTest @ValueSource(strings = {"spring.flyway.enabled", "spring.sql.init.mode"})
    void migrationAndInitializationMustBeExplicitlyDisabled(String key) {
        var values = approved();
        values.remove(key);
        rejected(environment(values));
    }

    @Test void environmentOverrideUsesSpringRelaxedBindingAndCannotRedirectEitherDatasource() {
        for (Map<String, Object> override : java.util.List.<Map<String, Object>>of(
                Map.of("SPRING_DATASOURCE_URL", REGISTRY),
                Map.of("SPRING_DATASOURCE_USERNAME", "postgres"),
                Map.of("SPRING_DATASOURCE_HIKARI_JDBCURL", REGISTRY),
                Map.of("SPRING_FLYWAY_JDBCPROPERTIES_SERVERNAME", "remote.invalid"),
                Map.of("SPRING_FLYWAY_INITSQLS_0", "select 1"),
                Map.of("SPRING_FLYWAY_DRIVERCLASSNAME", "untrusted.Driver"),
                Map.of("OPERATOR_ENTRADEVELOPMENT_DATABASEURL", PRIMARY),
                Map.of("OPERATOR_ENTRADEVELOPMENT_DATABASEUSER", "postgres"))) {
            var environment = environment(approved());
            environment.getPropertySources().addFirst(new SystemEnvironmentPropertySource(
                    StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME, override));
            rejected(environment);
        }
    }

    @Test void unresolvedAndUnsafeDbEnvironmentAliasesCannotRestoreTheOldFallback() {
        var values = approved();
        values.put("spring.datasource.url", "${DB_URL}");
        var environment = environment(values);
        rejected(environment);
        environment.getPropertySources().addFirst(new SystemEnvironmentPropertySource(
                StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME,
                Map.of("DB_URL", "jdbc:postgresql://127.0.0.1:5432/trading")));
        rejected(environment);
    }

    @Test void jvmPropertiesAndCommandLineArgumentsCannotBypassTheGuard() {
        var environment = environment(approved());
        var properties = new Properties();
        properties.setProperty("spring.datasource.username", "postgres");
        environment.getPropertySources().addFirst(new PropertiesPropertySource("synthetic-jvm-properties", properties));
        rejected(environment);
        environment.getPropertySources().remove("synthetic-jvm-properties");
        environment.getPropertySources().addFirst(new SimpleCommandLinePropertySource(
                "--spring.datasource.url=" + REGISTRY));
        rejected(environment);
    }

    @ParameterizedTest @ValueSource(strings = {"application-development.yml", "application-entra-development.yml",
            "imported-owner-config.properties", "late-property-source"})
    void rejectsUnsafeEffectiveProfileImportedAndLatePropertySources(String sourceName) {
        var environment = environment(approved());
        environment.getPropertySources().addFirst(new MapPropertySource(sourceName,
                Map.of("operator.entra-development.database-url", PRIMARY)));
        rejected(environment);
    }

    @Test void approvedCommandLineValueWinsAccordingToSpringPrecedence() {
        var environment = environment(approved());
        environment.getPropertySources().addFirst(new SystemEnvironmentPropertySource(
                StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME,
                Map.of("SPRING_DATASOURCE_URL", REGISTRY)));
        environment.getPropertySources().addFirst(new SimpleCommandLinePropertySource(
                "--spring.datasource.url=" + PRIMARY));
        assertDoesNotThrow(() -> DevelopmentDataSourceGuard.validate(environment));
    }

    @Test void bindingAndUrlFailuresNeverRetainSecretValuesOrUnderlyingCauses() {
        var values = approved();
        values.put("spring.datasource.url", PRIMARY + "?password=" + SECRET);
        var failure = rejected(environment(values));
        assertFalse(failure.getMessage().contains(PRIMARY));
        values.put("spring.datasource.url", PRIMARY);
        values.put("spring.flyway.enabled", SECRET);
        rejected(environment(values));
    }
}
