package com.kitehybrid.platform.reconciliation.infrastructure;

import com.kitehybrid.platform.reconciliation.infrastructure.PostgresReconciliationBaselineProvisioner.Target;
import com.kitehybrid.platform.reconciliation.infrastructure.PostgresReconciliationResolutionProvisioner.Scope;
import java.io.PrintStream;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.Properties;
import java.util.Set;
import java.util.function.Supplier;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/** Owner-console adapter for one explicitly authorized baseline invocation on an already running cluster. */
public final class PostgresReconciliationBaselineOwner {
    private static final String EXECUTE = "--execute-authorized-baseline";
    private static final Set<String> PROTECTED_DATABASES = Set.of("postgres", "template0", "template1");

    private PostgresReconciliationBaselineOwner() {}

    public static void main(String[] args) {
        var console = System.console();
        System.exit(run(args,
                console == null ? null : () -> console.readPassword("Retained baseline administrator password (hidden): "),
                PostgresReconciliationBaselineProvisioner::provision, System.out));
    }

    @FunctionalInterface
    interface Provisioning {
        void provision(DriverManagerDataSource cluster, DriverManagerDataSource database, Target target) throws SQLException;
    }

    static int run(String[] args, Supplier<char[]> ownerPassword, Provisioning provisioning, PrintStream output) {
        Target target;
        try {
            target = target(args);
        } catch (IllegalArgumentException failure) {
            return stopped(output, "ARGUMENTS");
        }
        if (ownerPassword == null) return stopped(output, "CONSOLE");

        char[] password;
        try {
            password = ownerPassword.get();
        } catch (RuntimeException failure) {
            return stopped(output, "PASSWORD");
        }
        if (password == null || password.length == 0) return stopped(output, "PASSWORD");

        try {
            provision(target, password, provisioning);
        } catch (SQLException | RuntimeException failure) {
            return stopped(output, "PROVISION");
        } finally {
            Arrays.fill(password, '\0');
        }
        output.println("V23_BASELINE_OWNER_VERIFIED");
        return 0;
    }

    private static Target target(String[] args) {
        if (args == null || args.length != 10 || !EXECUTE.equals(args[0])
                || Arrays.stream(args).anyMatch(arg -> arg == null || arg.chars().anyMatch(Character::isISOControl))
                || !args[3].matches("[1-9][0-9]{0,3}") || !args[4].matches("[1-9][0-9]{0,4}"))
            throw new IllegalArgumentException();
        int port = Integer.parseInt(args[4]);
        if (port == 5432 || port == 55442 || PROTECTED_DATABASES.contains(args[5]))
            throw new IllegalArgumentException();
        return new Target(new Scope(args[5], port, args[7], args[8], args[9]), args[6], args[1],
                Integer.parseInt(args[3]), args[2]);
    }

    private static void provision(Target target, char[] password, Provisioning provisioning) throws SQLException {
        var cluster = source(target, "postgres");
        var database = source(target, target.scope().database());
        try {
            String credential = new String(password);
            Arrays.fill(password, '\0');
            cluster.setPassword(credential);
            database.setPassword(credential);
            provisioning.provision(cluster, database, target);
        } finally {
            cluster.setPassword(null);
            database.setPassword(null);
        }
    }

    private static DriverManagerDataSource source(Target target, String database) {
        var source = new DriverManagerDataSource("jdbc:postgresql://127.0.0.1:" + target.scope().port() + "/" + database);
        source.setUsername(target.administrator());
        var options = new Properties();
        options.setProperty("connectTimeout", "5");
        options.setProperty("socketTimeout", "35");
        options.setProperty("ApplicationName", "reconciliation-baseline-owner");
        options.setProperty("options", "-c TimeZone=UTC -c statement_timeout=30000 -c lock_timeout=5000"
                + " -c idle_in_transaction_session_timeout=30000 -c search_path=pg_catalog,public");
        source.setConnectionProperties(options);
        return source;
    }

    private static int stopped(PrintStream output, String phase) {
        output.println("V23_BASELINE_OWNER_STOPPED phase=" + phase);
        return 2;
    }
}
