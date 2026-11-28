package com.kitehybrid.platform.broker.infrastructure.kite;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

class KiteDiagnosticGuardedDataSourceTest {
    @Test void releasesOnlyTheBoundLoopbackDatabaseAndLeastPrivilegeRole() throws Exception {
        var raw=mock(DataSource.class);var connection=mock(Connection.class);
        var statement=mock(Statement.class);var row=mock(ResultSet.class);
        when(raw.getConnection()).thenReturn(connection);when(connection.createStatement()).thenReturn(statement);
        when(statement.executeQuery(anyString())).thenReturn(row);when(row.next()).thenReturn(true,false);
        when(row.getString(1)).thenReturn("kite_auth_diagnostic");when(row.getString(2)).thenReturn("kite_auth_diagnostic_app");
        when(row.getString(3)).thenReturn("127.0.0.1");when(row.getInt(4)).thenReturn(55439);
        when(row.getString(5)).thenReturn("7711111111111111111");
        var guarded=new KiteDiagnosticGuardedDataSource(raw,"7711111111111111111");
        assertThat(guarded.getConnection()).isSameAs(connection);
        verify(statement).executeQuery(contains("host(inet_server_addr())"));
        verify(connection,never()).close();
    }
    @Test void mismatchedIdentityClosesConnectionAndSanitizesErrors() throws Exception {
        var raw=mock(DataSource.class);var connection=mock(Connection.class);
        var statement=mock(Statement.class);var row=mock(ResultSet.class);
        when(raw.getConnection()).thenReturn(connection);when(connection.createStatement()).thenReturn(statement);
        when(statement.executeQuery(anyString())).thenReturn(row);when(row.next()).thenReturn(true);
        when(row.getString(1)).thenReturn("wrong");
        var guarded=new KiteDiagnosticGuardedDataSource(raw,"7711111111111111111");
        var failure=assertThrows(SQLException.class,guarded::getConnection);
        assertThat(failure.getCause()).isNull();verify(connection).close();
        assertThrows(IllegalArgumentException.class,()->new KiteDiagnosticGuardedDataSource(raw,"7703302551191064340"));
    }
}
