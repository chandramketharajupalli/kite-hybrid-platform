package com.kitehybrid.platform.paper.infrastructure.runtime;

import javax.sql.DataSource;
import java.sql.*;
import java.io.PrintWriter;
import java.util.logging.Logger;
import java.util.Objects;

/** Rechecks the exact private identity and installed schema before handing out each application connection. */
final class VerifiedPaperDataSource implements DataSource{
    private final DataSource delegate;private final String systemId;
    VerifiedPaperDataSource(DataSource delegate,String systemId){this.delegate=Objects.requireNonNull(delegate);this.systemId=Objects.requireNonNull(systemId);}
    @Override public Connection getConnection() throws SQLException{
        Connection connection;
        try{connection=delegate.getConnection();}
        catch(SQLException|RuntimeException failure){throw new Rejected("connection-open");}
        try{
            require(connection.getAutoCommit(),"transaction-mode");
            connection.setReadOnly(true);
            try(var statement=connection.prepareStatement("SELECT system_identifier::text AS system_identifier,current_database() AS database,current_user AS username,"
                    +"inet_server_port() AS port,host(inet_server_addr()) AS address,pg_is_in_recovery() AS recovery,"
                    +"current_setting('fsync') AS fsync,current_setting('synchronous_commit') AS synchronous_commit,"
                    +"current_setting('server_version_num') AS server_version,current_setting('data_checksums') AS data_checksums,"
                    +"r.rolsuper,r.rolcreatedb,r.rolcreaterole,r.rolreplication,r.rolbypassrls,has_schema_privilege(current_user,'public','CREATE') AS schema_create,"
                    +"has_database_privilege(current_user,current_database(),'CREATE') AS database_create,"
                    +"pg_has_role(current_user,'paper_runtime_owner','MEMBER') AS owner_membership,"
                    +"shobj_description((SELECT oid FROM pg_database WHERE datname=current_database()),'pg_database') AS marker "
                    +"FROM pg_control_system(),pg_roles r WHERE r.rolname=current_user")){
                statement.setQueryTimeout(5);
                try(var rows=statement.executeQuery()){
                    require(rows.next(),"identity-row");require(systemId.equals(rows.getString("system_identifier")),"system-identifier");
                    require("paper_runtime_1460f".equals(rows.getString("database")),"database");require(PaperRuntimeGuard.USER.equals(rows.getString("username")),"role");
                    require(rows.getInt("port")==55438,"port");require("127.0.0.1".equals(rows.getString("address")),"address");
                    require(!rows.getBoolean("recovery"),"recovery");require("180006".equals(rows.getString("server_version")),"server-version");
                    require("on".equals(rows.getString("fsync")),"fsync");require("on".equals(rows.getString("synchronous_commit")),"synchronous-commit");
                    require("on".equals(rows.getString("data_checksums")),"data-checksums");
                    require(!rows.getBoolean("rolsuper")&&!rows.getBoolean("rolcreatedb")&&!rows.getBoolean("rolcreaterole")
                            &&!rows.getBoolean("rolreplication")&&!rows.getBoolean("rolbypassrls"),"role-privileges");
                    require(!rows.getBoolean("schema_create")&&!rows.getBoolean("database_create")&&!rows.getBoolean("owner_membership"),"ddl-privileges");
                    require(PaperRuntimeGuard.MARKER.equals(rows.getString("marker")),"database-marker");
                }
            }
            try(var statement=connection.prepareStatement("SELECT count(*) AS total,count(*) FILTER(WHERE NOT success OR version IS NULL OR version NOT IN "
                    +"('1','2','3','4','5','6','7','8','9','10','11','12','13')) AS invalid FROM flyway_schema_history")){
                statement.setQueryTimeout(5);try(var rows=statement.executeQuery()){
                    require(rows.next()&&rows.getInt("total")==13&&rows.getInt("invalid")==0,"migration-history");
                }
            }
            // Validate exact classpath migration names/checksums without migration/repair/clean or a second connection.
            org.flywaydb.core.Flyway.configure().dataSource(new org.springframework.jdbc.datasource.SingleConnectionDataSource(connection,true))
                    .locations("classpath:db/migration","classpath:db/paper").load().validate();
            connection.setReadOnly(false);return connection;
        }catch(SQLException|RuntimeException failure){try{connection.close();}catch(SQLException ignored){/* Do not expose driver values. */}
            if(failure instanceof Rejected rejected)throw rejected;throw new Rejected("read-only-preflight");}
    }
    private static void require(boolean condition,String field)throws SQLException{if(!condition)throw new Rejected(field);}
    private static final class Rejected extends SQLException{Rejected(String field){super("Paper database verification rejected: "+field);}}
    @Override public Connection getConnection(String username,String password)throws SQLException{throw new SQLException("Paper datasource credential override rejected");}
    @Override public PrintWriter getLogWriter()throws SQLException{return delegate.getLogWriter();}
    @Override public void setLogWriter(PrintWriter writer)throws SQLException{delegate.setLogWriter(writer);}
    @Override public void setLoginTimeout(int seconds)throws SQLException{delegate.setLoginTimeout(seconds);}
    @Override public int getLoginTimeout()throws SQLException{return delegate.getLoginTimeout();}
    @Override public Logger getParentLogger(){return Logger.getLogger("paper-runtime");}
    @Override public <T>T unwrap(Class<T> type)throws SQLException{if(type.isInstance(this))return type.cast(this);throw new SQLException("Paper datasource unwrap rejected");}
    @Override public boolean isWrapperFor(Class<?> type){return type.isInstance(this);}
}
