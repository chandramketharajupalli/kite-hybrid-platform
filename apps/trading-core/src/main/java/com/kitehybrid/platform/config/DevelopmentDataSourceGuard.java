package com.kitehybrid.platform.config;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.Map;
import java.util.Locale;
import java.util.Set;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.core.env.ConfigurableEnvironment;

/** Local configuration policy only: never opens a JDBC connection or verifies database privileges. */
public final class DevelopmentDataSourceGuard {
    private static final String PRIMARY_URL = "jdbc:postgresql://127.0.0.1:55432/phase1447o_app_dev";
    private static final String REGISTRY_URL = "jdbc:postgresql://127.0.0.1:55432/phase1447o_registry_dev";
    private static final String REGISTRY = "operator.entra-development.";
    private static final Set<String> PROFILES = Set.of("development", "entra-development");
    private static final Set<String> DATASOURCE_KEYS = Set.of("url", "username", "password");

    private DevelopmentDataSourceGuard() { }

    public static void validate(ConfigurableEnvironment environment) {
        // Discard binding/placeholder causes: they may include URLs, passwords or secret-file paths.
        try {
            validateBound(environment, Binder.get(environment));
        } catch (RuntimeException failure) {
            if (failure instanceof Rejected rejected) throw rejected;
            throw rejected("binding");
        }
    }

    private static void validateBound(ConfigurableEnvironment environment, Binder binder) {
        var profiles = Set.copyOf(Arrays.asList(environment.getActiveProfiles()));
        if (!profiles.contains("development") || !PROFILES.containsAll(profiles)) throw rejected("profiles");

        Map<String, String> datasource = binder.bind("spring.datasource", Bindable.mapOf(String.class, String.class))
                .orElse(Map.of());
        if (!DATASOURCE_KEYS.containsAll(datasource.keySet())) throw rejected("primary-options");
        if (!PRIMARY_URL.equals(value(binder, "spring.datasource.url"))) throw rejected("primary-target");
        if (!"phase1447o_app_runtime".equals(value(binder, "spring.datasource.username")))
            throw rejected("primary-identity");
        if (!explicit(value(binder, "spring.datasource.password"))) throw rejected("primary-credential");

        // Runtime identities have no DDL authority. Migration and SQL initialization are owner operations.
        if (!"false".equals(value(binder, "spring.flyway.enabled"))) throw rejected("migration-disabled");
        if (!"never".equals(value(binder, "spring.sql.init.mode"))) throw rejected("sql-initialization-disabled");
        Map<String, String> flyway = binder.bind("spring.flyway", Bindable.mapOf(String.class, String.class)).orElse(Map.of());
        for (String key : flyway.keySet()) {
            String normalized = key.replace("-", "").replace("_", "").toLowerCase(Locale.ROOT);
            for (String forbidden : Set.of("url", "user", "password", "driver-class-name", "jdbc-properties", "init-sqls"))
                if (normalized.equals(forbidden.replace("-", ""))
                        || normalized.startsWith(forbidden.replace("-", "") + ".")
                        || normalized.startsWith(forbidden.replace("-", "") + "["))
                    throw rejected("migration-options");
        }
        for (String key : Set.of("username", "password")) {
            if (value(binder, "spring.sql.init." + key) != null) throw rejected("sql-initialization-options");
        }
        if (!"PAPER".equals(binder.bind("trading.mode", String.class).orElse("PAPER"))
                || !binder.bind("trading.emergency-stop", Boolean.class).orElse(true)) throw rejected("trading-safety");
        for (String key : Set.of("trading.enable-live-trading", "kite.rest-enabled", "kite.market-data.enabled",
                "kite.market-data.diagnostic-enabled", "kite.trading-read.enabled", "kite.trading-read.diagnostic-enabled",
                "kite.order-execution.enabled", "kite.operator-control.enabled", "kite.live-test.enabled", "risk.enabled",
                "universe.diagnostic.enabled", "trading.foundation-api.enabled")) {
            if (binder.bind(key, Boolean.class).orElse(false)) throw rejected("trading-safety");
        }

        boolean enabled = binder.bind(REGISTRY + "enabled", Boolean.class).orElse(false);
        String url = value(binder, REGISTRY + "database-url");
        String user = value(binder, REGISTRY + "database-user");
        String passwordFile = value(binder, REGISTRY + "database-password-file");
        if (enabled || url != null || user != null || passwordFile != null) {
            if (!profiles.contains("entra-development")) throw rejected("registry-profile");
            validateRegistry(url, user, passwordFile);
        }
    }

    /** Also called at the internal registry factory, before reading credentials or constructing its datasource. */
    public static void validateRegistry(String url, String username, String passwordFile) {
        if (!REGISTRY_URL.equals(url)) throw rejected("registry-target");
        if (!"phase1447o_registry_runtime".equals(username)) throw rejected("registry-identity");
        if (!explicit(passwordFile)) throw rejected("registry-credential-reference");
        try {
            Path path = Path.of(passwordFile);
            if (!path.isAbsolute() || passwordFile.startsWith("\\\\") || passwordFile.startsWith("//")
                    || !path.normalize().equals(path)) throw rejected("registry-credential-reference");
        } catch (RuntimeException failure) {
            throw rejected("registry-credential-reference");
        }
    }

    private static String value(Binder binder, String key) {
        return binder.bind(key, String.class).orElse(null);
    }

    private static boolean explicit(String value) {
        return value != null && !value.isBlank() && !value.contains("${")
                && value.codePoints().noneMatch(Character::isISOControl);
    }

    private static Rejected rejected(String reason) { return new Rejected(reason); }

    private static final class Rejected extends IllegalArgumentException {
        private Rejected(String reason) {
            super("Development datasource configuration rejected: " + reason);
        }
    }
}
