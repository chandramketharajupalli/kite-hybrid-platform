package com.kitehybrid.platform.paper.infrastructure.runtime;

import java.sql.*;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class VerifiedPaperDataSourceTest{
    static final String SYSTEM="7703302551191064001";
    static final class Fixture{
        final DataSource delegate=mock(DataSource.class);final Connection connection=mock(Connection.class);
        final ResultSet identity=mock(ResultSet.class),history=mock(ResultSet.class);
        final VerifiedPaperDataSource source=new VerifiedPaperDataSource(delegate,SYSTEM);
        Fixture()throws Exception{
            when(delegate.getConnection()).thenReturn(connection);when(connection.getAutoCommit()).thenReturn(true);
            when(connection.prepareStatement(anyString())).thenAnswer(call->{var query=mock(PreparedStatement.class);
                when(query.executeQuery()).thenReturn(((String)call.getArgument(0)).contains("pg_control_system")?identity:history);return query;});
            when(identity.next()).thenReturn(true);when(identity.getString("system_identifier")).thenReturn(SYSTEM);
            when(identity.getString("database")).thenReturn("paper_runtime_1460f");when(identity.getString("username")).thenReturn(PaperRuntimeGuard.USER);
            when(identity.getInt("port")).thenReturn(55438);when(identity.getString("address")).thenReturn("127.0.0.1");
            when(identity.getString("server_version")).thenReturn("180006");when(identity.getString("fsync")).thenReturn("on");
            when(identity.getString("synchronous_commit")).thenReturn("on");when(identity.getString("data_checksums")).thenReturn("on");
            when(identity.getString("marker")).thenReturn(PaperRuntimeGuard.MARKER);
            when(history.next()).thenReturn(true);when(history.getInt("total")).thenReturn(13);when(history.getInt("invalid")).thenReturn(0);
        }
        void rejected(String field)throws Exception{
            var failure=assertThrows(SQLException.class,source::getConnection);assertEquals("Paper database verification rejected: "+field,failure.getMessage());
            verify(connection).close();verify(connection,never()).setReadOnly(false);verify(connection,never()).commit();
        }
    }
    @Test void wrongSystemIdentifierFailsBeforeReleasingAnyConnection()throws Exception{var f=new Fixture();when(f.identity.getString("system_identifier")).thenReturn("other-private-identity");f.rejected("system-identifier");}
    @Test void privilegedOrOwnerRoleIsRejectedBeforeApplicationWork()throws Exception{var f=new Fixture();when(f.identity.getBoolean("rolsuper")).thenReturn(true);f.rejected("role-privileges");
        var owner=new Fixture();when(owner.identity.getBoolean("owner_membership")).thenReturn(true);owner.rejected("ddl-privileges");
        var replication=new Fixture();when(replication.identity.getBoolean("rolreplication")).thenReturn(true);replication.rejected("role-privileges");}
    @Test void AddressMismatchHasFiniteCodeWithoutEchoingDriverOrAddressValues()throws Exception{var f=new Fixture();when(f.identity.getString("address")).thenReturn("127.0.0.1/32");f.rejected("address");}
    @Test void failedOrUnknownMigrationHistoryRejectsBeforeFlywayValidation()throws Exception{var f=new Fixture();when(f.history.getInt("invalid")).thenReturn(1);f.rejected("migration-history");
        verify(f.connection,times(2)).prepareStatement(anyString());}
    @Test void connectionCredentialOverridesAreNeverForwarded()throws Exception{var f=new Fixture();assertThrows(SQLException.class,()->f.source.getConnection("other","synthetic-private"));verifyNoInteractions(f.delegate);}
    @Test void connectionOpenFailureReportsOnlyFiniteCodeWithoutDriverDetails()throws Exception{var f=new Fixture();
        when(f.delegate.getConnection()).thenThrow(new SQLException("synthetic-private-driver-detail"));
        var failure=assertThrows(SQLException.class,f.source::getConnection);assertEquals("Paper database verification rejected: connection-open",failure.getMessage());assertNull(failure.getCause());verifyNoInteractions(f.connection);}
}
