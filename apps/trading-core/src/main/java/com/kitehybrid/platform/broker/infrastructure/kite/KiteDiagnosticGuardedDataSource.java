package com.kitehybrid.platform.broker.infrastructure.kite;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.Set;
import javax.sql.DataSource;
import org.springframework.jdbc.datasource.AbstractDataSource;

/** Every acquired connection is identified before a diagnostic store can issue SQL. */
final class KiteDiagnosticGuardedDataSource extends AbstractDataSource {
    private static final Set<String> EXCLUDED = Set.of("7703302551191064340", "7713151317417665228");
    private final DataSource delegate;
    private final String expectedIdentifier;

    KiteDiagnosticGuardedDataSource(DataSource delegate, String expectedIdentifier) {
        if (delegate == null || expectedIdentifier == null || !expectedIdentifier.matches("[0-9]{19,20}")
                || EXCLUDED.contains(expectedIdentifier)) throw new IllegalArgumentException("Invalid diagnostic target");
        this.delegate = delegate;
        this.expectedIdentifier = expectedIdentifier;
    }
    @Override public Connection getConnection() throws SQLException { return check(delegate.getConnection()); }
    @Override public Connection getConnection(String username, String password) throws SQLException {
        throw new SQLException("Alternate diagnostic credentials prohibited");
    }
    private Connection check(Connection connection) throws SQLException {
        try (var statement = connection.createStatement(); var row = statement.executeQuery("""
                SELECT current_database(), current_user, host(inet_server_addr()), inet_server_port(),
                    (pg_control_system()).system_identifier::text,
                    rolsuper OR rolcreatedb OR rolcreaterole OR rolreplication OR rolbypassrls
                FROM pg_roles WHERE rolname = current_user
                """)) {
            if (!row.next() || !"kite_auth_diagnostic".equals(row.getString(1))
                    || !"kite_auth_diagnostic_app".equals(row.getString(2))
                    || !"127.0.0.1".equals(row.getString(3)) || row.getInt(4) != 55439
                    || !expectedIdentifier.equals(row.getString(5)) || row.getBoolean(6) || row.next())
                throw new SQLException("Diagnostic target identity rejected");
            return connection;
        } catch (SQLException | RuntimeException failure) {
            try { connection.close(); } catch (SQLException ignored) { }
            throw new SQLException("Diagnostic target identity rejected");
        }
    }
}
