package com.kitehybrid.platform.reconciliation.infrastructure;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.fail;

import com.kitehybrid.platform.reconciliation.infrastructure.PostgresReconciliationBaselineProvisioner.Target;
import com.kitehybrid.platform.reconciliation.infrastructure.PostgresReconciliationResolutionProvisioner.Scope;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

class PostgresReconciliationBaselineOwnerTest {
    private static final Target TARGET = new Target(new Scope("resolution_fixture", 55434,
            "fixture_owner", "fixture_reader", "fixture_writer"), "fixture_administrator",
            "7703302551191064341", 18, "C:/Fixture User/data");

    @Test
    void dispatchesOneExactNonpooledBaselineAndClearsThePassword() {
        var output = new Output();
        var password = "example password".toCharArray();
        var prompts = new AtomicInteger();
        var sources = new ArrayList<DriverManagerDataSource>();
        int result = PostgresReconciliationBaselineOwner.run(arguments(), () -> {
            prompts.incrementAndGet();
            return password;
        }, (cluster, database, target) -> {
            assertEquals(TARGET, target);
            assertEquals("jdbc:postgresql://127.0.0.1:55434/postgres", cluster.getUrl());
            assertEquals("jdbc:postgresql://127.0.0.1:55434/resolution_fixture", database.getUrl());
            for (var source : List.of(cluster, database)) {
                assertEquals("fixture_administrator", source.getUsername());
                assertEquals("example password", source.getPassword());
                assertEquals("5", source.getConnectionProperties().getProperty("connectTimeout"));
                assertEquals("35", source.getConnectionProperties().getProperty("socketTimeout"));
                sources.add(source);
            }
            assertArrayEquals(new char[password.length], password);
        }, output.stream());
        assertEquals(0, result);
        assertEquals("V23_BASELINE_OWNER_VERIFIED", output.text());
        assertEquals(1, prompts.get());
        assertEquals(2, sources.size());
        sources.forEach(source -> assertNull(source.getPassword()));
    }

    @ParameterizedTest
    @MethodSource("invalidArguments")
    void rejectsInvalidArgumentsBeforePasswordOrProvisioning(String[] arguments) {
        var output = new Output();
        assertEquals(2, PostgresReconciliationBaselineOwner.run(arguments,
                () -> fail("Unexpected prompt"), forbiddenProvisioning(), output.stream()));
        assertEquals("V23_BASELINE_OWNER_STOPPED phase=ARGUMENTS", output.text());
    }

    @Test
    void requiresAnOwnerConsoleAndDoesNotPrintPasswordReadErrors() {
        var output = new Output();
        assertEquals(2, PostgresReconciliationBaselineOwner.run(arguments(),
                null, forbiddenProvisioning(), output.stream()));
        assertEquals("V23_BASELINE_OWNER_STOPPED phase=CONSOLE", output.text());
        output = new Output();
        assertEquals(2, PostgresReconciliationBaselineOwner.run(arguments(),
                () -> { throw new IllegalStateException("private console details"); },
                forbiddenProvisioning(), output.stream()));
        assertEquals("V23_BASELINE_OWNER_STOPPED phase=PASSWORD", output.text());
        output = new Output();
        assertEquals(2, PostgresReconciliationBaselineOwner.run(arguments(),
                () -> new char[0], forbiddenProvisioning(), output.stream()));
        assertEquals("V23_BASELINE_OWNER_STOPPED phase=PASSWORD", output.text());
    }

    @Test
    void reportsOnlyTheProvisioningPhaseAndClearsBothSourcesOnFailure() {
        var output = new Output();
        var password = "example password".toCharArray();
        var sources = new ArrayList<DriverManagerDataSource>();
        int result = PostgresReconciliationBaselineOwner.run(arguments(), () -> password,
                (cluster, database, target) -> {
                    sources.add(cluster);
                    sources.add(database);
                    throw new SQLException("private detail: " + cluster.getPassword());
                }, output.stream());
        assertEquals(2, result);
        assertEquals("V23_BASELINE_OWNER_STOPPED phase=PROVISION", output.text());
        assertEquals(2, sources.size());
        sources.forEach(source -> assertNull(source.getPassword()));
        assertArrayEquals(new char[password.length], password);
    }

    private static Stream<Arguments> invalidArguments() {
        return Stream.of(new String[0], Arrays.copyOf(arguments(), 11), altered(0, "--execute"),
                altered(1, "invalid-identifier"), altered(2, "C:/data/../external"), altered(2, "C:/data\nexternal"),
                altered(3, "018"), altered(4, "5432"), altered(4, "55442"), altered(4, "65536"),
                altered(5, "postgres"), altered(5, "template0"), altered(5, "database?host=example"),
                altered(6, "fixture_owner"), altered(8, "fixture_writer"))
                .map(arguments -> Arguments.of((Object) arguments));
    }

    private static String[] altered(int index, String value) {
        var arguments = arguments();
        arguments[index] = value;
        return arguments;
    }

    private static String[] arguments() {
        return new String[]{"--execute-authorized-baseline", TARGET.systemIdentifier(), TARGET.dataDirectory(), "18", "55434",
                TARGET.scope().database(), TARGET.administrator(), TARGET.scope().owner(),
                TARGET.scope().runtimeReader(), TARGET.scope().resolutionWriter()};
    }

    private static PostgresReconciliationBaselineOwner.Provisioning forbiddenProvisioning() {
        return (cluster, database, target) -> fail("Unexpected provisioning");
    }

    private static final class Output {
        private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();

        PrintStream stream() {
            return new PrintStream(bytes, true, StandardCharsets.UTF_8);
        }

        String text() {
            return bytes.toString(StandardCharsets.UTF_8).strip();
        }
    }
}
