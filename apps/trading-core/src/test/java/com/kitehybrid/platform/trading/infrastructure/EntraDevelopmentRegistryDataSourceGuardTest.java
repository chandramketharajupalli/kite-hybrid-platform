package com.kitehybrid.platform.trading.infrastructure;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Calls only the isolated factory; constructor interception makes any JDBC regression inert. */
class EntraDevelopmentRegistryDataSourceGuardTest {
    private static final String URL = "jdbc:postgresql://127.0.0.1:55434/phase1447o_registry_dev";
    private static final String USER = "phase1447o_registry_runtime";
    private static final String SECRET = "synthetic-registry-password-not-for-disclosure";
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-11-01T00:00:00Z"), ZoneOffset.UTC);
    @TempDir Path directory;

    private static EntraDevelopmentAuthenticationProperties settings(String url, String username, String reference) {
        return new EntraDevelopmentAuthenticationProperties(true, null, null, null, null,
                null, null, null, null, url, username, reference, null, null, Set.of(), Set.of(),
                Duration.ofMinutes(30), Duration.ofMinutes(10), Duration.ofMinutes(5));
    }

    static Stream<Arguments> unsafeTargets() {
        return Stream.of(
                Arguments.of(null, USER),
                Arguments.of("", USER),
                Arguments.of(URL.replace("127.0.0.1", "localhost"), USER),
                Arguments.of(URL.replace("55434", "5432"), USER),
                Arguments.of(URL.replace("55434", "55432"), USER),
                Arguments.of(URL, "phase1456_cluster_admin"),
                Arguments.of(URL.replace("registry_dev", "app_dev"), USER),
                Arguments.of(URL.replace("registry_dev", "fixture"), USER),
                Arguments.of(URL + "?password=" + SECRET, USER),
                Arguments.of(URL, null),
                Arguments.of(URL, "postgres"),
                Arguments.of(URL, "evidence_fixture_admin"),
                Arguments.of(URL, "phase1447o_migrator"),
                Arguments.of(URL, "phase1447o_app_runtime"));
    }

    @ParameterizedTest @MethodSource("unsafeTargets")
    void rejectsUnsafeTargetBeforeReadingAnyCredentialOrConstructingDataSource(String url, String username) {
        String unreadReference = directory.resolve("must-not-be-read.txt").toString();
        try (var secrets = mockStatic(EntraDevelopmentAuthenticationProperties.class);
                var datasources = mockConstruction(DriverManagerDataSource.class)) {
            var failure = assertThrows(IllegalArgumentException.class,
                    () -> new EntraDevelopmentAuthenticationConfiguration().registry(
                            settings(url, username, unreadReference), CLOCK));
            assertTrue(failure.getMessage().startsWith("Development datasource configuration rejected:"));
            assertFalse(failure.getMessage().contains(SECRET));
            assertFalse(failure.getMessage().contains(unreadReference));
            assertNull(failure.getCause());
            secrets.verifyNoInteractions();
            assertTrue(datasources.constructed().isEmpty());
        }
    }

    @ParameterizedTest @ValueSource(strings = {"", "relative.txt", "${MISSING_REFERENCE}", "\\\\remote.invalid\\share\\secret.txt"})
    void rejectsUnsafeReferenceBeforeReadingCredentialsOrConstructingDataSource(String reference) {
        try (var secrets = mockStatic(EntraDevelopmentAuthenticationProperties.class);
                var datasources = mockConstruction(DriverManagerDataSource.class)) {
            assertThrows(IllegalArgumentException.class,
                    () -> new EntraDevelopmentAuthenticationConfiguration().registry(settings(URL, USER, reference), CLOCK));
            secrets.verifyNoInteractions();
            assertTrue(datasources.constructed().isEmpty());
        }
    }

    @Test void validSyntheticCredentialConstructsOnlyAnInactiveInternalDatasource() throws Exception {
        Path secret = directory.resolve("synthetic-registry-secret.txt");
        Files.writeString(secret, SECRET);
        var constructorArguments = new ArrayList<List<?>>();
        try (var datasources = mockConstruction(DriverManagerDataSource.class,
                (mock, context) -> constructorArguments.add(context.arguments()))) {
            var registry = new EntraDevelopmentAuthenticationConfiguration().registry(
                    settings(URL, USER, secret.toString()), CLOCK);
            assertInstanceOf(PostgresOperatorSessionRegistry.class, registry);
            assertEquals(1, datasources.constructed().size());
            assertEquals(List.of(URL, USER, SECRET), constructorArguments.getFirst());
            verifyNoInteractions(datasources.constructed().getFirst());
        }
    }

    @ParameterizedTest @ValueSource(strings = {"missing", "empty", "blank", "control"})
    void invalidCredentialFilesFailRedactedBeforeDatasourceConstruction(String kind) throws Exception {
        Path secret = directory.resolve("synthetic-" + kind + "-secret.txt");
        switch (kind) {
            case "empty" -> Files.writeString(secret, "");
            case "blank" -> Files.writeString(secret, "   ");
            case "control" -> Files.writeString(secret, SECRET + "\nembedded-control");
            default -> { }
        }
        try (var datasources = mockConstruction(DriverManagerDataSource.class)) {
            var failure = assertThrows(IllegalArgumentException.class,
                    () -> new EntraDevelopmentAuthenticationConfiguration().registry(
                            settings(URL, USER, secret.toString()), CLOCK));
            assertEquals("Development authentication configuration unavailable", failure.getMessage());
            assertFalse(failure.getMessage().contains(SECRET));
            assertFalse(failure.getMessage().contains(secret.toString()));
            assertNull(failure.getCause());
            assertTrue(datasources.constructed().isEmpty());
        }
    }
}
