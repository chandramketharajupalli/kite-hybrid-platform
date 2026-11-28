import java.io.Console;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TimeZone;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/** Owner-operated Stage A only. Every SQL string is a fixed read-only query. */
public final class NativeStageA {
    static final String HOST = "127.0.0.1";
    static final String PORT = "55432";
    static final String CLUSTER = "7702826009631100992";
    static final String DATA = "D:/Yogendra/pg18-test-cluster/data";
    static final String ADMIN = "evidence_fixture_admin";
    static final Set<String> CONNECT_DATABASES = Set.of("postgres", "evidence_fixture_flyway13", "evidence_fixture_flyway14");
    static final Set<String> NEW_DATABASES = Set.of("phase1447o_app_dev", "phase1447o_registry_dev");
    static final Set<String> NEW_ROLES = Set.of("phase1447o_migrator", "phase1447o_app_runtime", "phase1447o_registry_runtime");
    static final Map<String, Long> PROTECTED_OIDS = Map.of("evidence_fixture_pg18a", 16388L,
            "evidence_fixture_flyway13", 16389L, "evidence_fixture_flyway14", 16902L);
    static final int[] CHECKSUMS = {1126476710, 2086892986, -364876331, 150280887, 2140640158,
            -1994852529, -1075609537, -1667990278, 1781249265, -36485582,
            -419451093, -55568919, 491932035, 1832809308};
    static final String[] SCRIPTS = {"V1__platform_baseline.sql", "V2__kite_access_tokens.sql",
            "V3__kite_login_attempts.sql", "V4__orders.sql", "V5__risk_decisions.sql",
            "V6__reconciliation_audit.sql", "V7__order_broker_correlation.sql", "V8__strategy_evaluations.sql",
            "V9__execution_authorization_audit.sql", "V10__unique_broker_order_identity.sql",
            "V11__historical_market_data.sql", "V12__five_minute_research.sql", "V13__evidence_snapshots.sql",
            "V14__operator_sessions.sql"};
    static final String IDENTITY = """
            SELECT current_database() AS database_name, current_user AS user_name,
              host(inet_server_addr()) AS address, inet_server_port() AS port,
              current_setting('server_version') AS version, current_setting('TimeZone') AS timezone,
              replace(current_setting('data_directory'), chr(92), '/') AS data_directory,
              (SELECT system_identifier::text FROM pg_control_system()) AS system_identifier,
              current_setting('transaction_read_only') AS transaction_read_only,
              current_setting('default_transaction_read_only') AS default_transaction_read_only
            """;
    static final String DATABASES = """
            SELECT d.datname, d.oid::bigint AS oid, pg_get_userbyid(d.datdba) AS owner,
              d.datallowconn, EXISTS (SELECT 1 FROM aclexplode(coalesce(d.datacl, acldefault('d', d.datdba))) a
                WHERE a.grantee = 0 AND a.privilege_type = 'CONNECT') AS public_connect,
              EXISTS (SELECT 1 FROM aclexplode(coalesce(d.datacl, acldefault('d', d.datdba))) a
                WHERE a.grantee = 0 AND a.privilege_type = 'TEMPORARY') AS public_temp
            FROM pg_database d ORDER BY d.datname
            """;
    static final String ROLES = """
            SELECT r.rolname, r.oid::bigint AS oid, r.rolsuper, r.rolcreatedb, r.rolcreaterole,
              r.rolreplication, r.rolbypassrls, r.rolcanlogin
            FROM pg_roles r WHERE r.rolname IN
              ('phase1447o_migrator','phase1447o_app_runtime','phase1447o_registry_runtime') ORDER BY r.rolname
            """;
    static final String ADMIN_SCRAM = """
            SELECT rolname, rolcanlogin, rolsuper,
              coalesce(rolpassword LIKE 'SCRAM-SHA-256$%', false) AS scram
            FROM pg_authid WHERE rolname = current_user
            """;
    static final String HBA = """
            SELECT rule_number, type, database, user_name, address, netmask, auth_method,
              error IS NOT NULL AS invalid_rule FROM pg_hba_file_rules ORDER BY rule_number
            """;
    static final String HBA_FRESHNESS = """
            SELECT pg_conf_load_time() AS loaded_at,
              max((pg_stat_file(files.file_name)).modification) AS modified_at
            FROM (SELECT current_setting('hba_file') AS file_name
              UNION SELECT file_name FROM pg_hba_file_rules) files
            """;
    static final String MEMBERSHIPS = """
            SELECT member.rolname AS member_name, granted.rolname AS granted_name, m.admin_option
            FROM pg_auth_members m JOIN pg_roles member ON member.oid=m.member
            JOIN pg_roles granted ON granted.oid=m.roleid
            WHERE member.rolname IN ('phase1447o_migrator','phase1447o_app_runtime','phase1447o_registry_runtime')
              OR granted.rolname IN ('phase1447o_migrator','phase1447o_app_runtime','phase1447o_registry_runtime')
            """;
    static final String SESSIONS = """
            SELECT datname, count(*) AS count FROM pg_stat_activity
            WHERE pid <> pg_backend_pid() AND backend_type = 'client backend'
              AND datname IN ('phase1447o_app_dev','phase1447o_registry_dev','evidence_fixture_pg18a',
                'evidence_fixture_flyway13','evidence_fixture_flyway14','kite_hybrid_dev')
            GROUP BY datname ORDER BY datname
            """;
    static final String PREPARED = """
            SELECT database, count(*) AS count FROM pg_prepared_xacts
            WHERE database IN ('phase1447o_app_dev','phase1447o_registry_dev','evidence_fixture_pg18a',
              'evidence_fixture_flyway13','evidence_fixture_flyway14','kite_hybrid_dev')
            GROUP BY database ORDER BY database
            """;
    static final String HISTORY = """
            SELECT installed_rank, version, script, checksum, success, type
            FROM public.flyway_schema_history ORDER BY installed_rank
            """;
    static final Map<String, String> QUERIES;
    static {
        var queries = new LinkedHashMap<String, String>();
        queries.put("identity", IDENTITY); queries.put("databases", DATABASES); queries.put("roles", ROLES);
        queries.put("administrator_scram_boolean", ADMIN_SCRAM); queries.put("hba_rules_without_options", HBA);
        queries.put("hba_source_freshness", HBA_FRESHNESS);
        queries.put("memberships", MEMBERSHIPS); queries.put("sessions_counts", SESSIONS);
        queries.put("prepared_transactions_counts", PREPARED); queries.put("flyway_history", HISTORY);
        QUERIES = java.util.Collections.unmodifiableMap(queries);
    }

    static final class Failure extends RuntimeException {
        final int status;
        Failure(int status) { super("Stage A rejected; sanitized reason code " + status); this.status=status; }
    }
    record Identity(String database, String user, String address, int port, String version, String timezone,
                    String cluster, String data, boolean transactionReadOnly, boolean defaultReadOnly) { }
    record Database(String name, long oid, String owner, boolean allowConnections, boolean publicConnect, boolean publicTemp) { }
    record Hba(int number, String type, List<String> databases, List<String> users, String address,
               String netmask, String method, boolean invalid) { }
    record History(int rank, String version, String script, Integer checksum, boolean success, String type) { }

    static void checkArguments(String[] args) {
        if (args.length != 7 || !"--live".equals(args[0]) || !HOST.equals(args[1]) || !PORT.equals(args[2])
                || !CLUSTER.equals(args[3]) || !DATA.equals(args[4]) || !ADMIN.equals(args[6])) throw new Failure(10);
    }
    static void checkIdentity(Identity i, String database) {
        if (!CONNECT_DATABASES.contains(database) || !database.equals(i.database) || !ADMIN.equals(i.user)
                || !HOST.equals(i.address) || i.port != 55432 || !"18.6".equals(i.version)
                || !"UTC".equals(i.timezone) || !CLUSTER.equals(i.cluster) || !DATA.equals(i.data)
                || !i.transactionReadOnly || !i.defaultReadOnly) throw new Failure(11);
    }
    static void checkResources(List<Database> databases, Set<String> roles, int sessions, int prepared, int memberships) {
        var found = new java.util.HashMap<String, Database>();
        for (Database db : databases) {
            if (found.put(db.name, db) != null || NEW_DATABASES.contains(db.name)) throw new Failure(12);
        }
        if (!roles.isEmpty() || sessions != 0 || prepared != 0 || memberships != 0) throw new Failure(12);
        for (var protectedDb : PROTECTED_OIDS.entrySet()) {
            Database db=found.get(protectedDb.getKey());
            if (db == null || db.oid != protectedDb.getValue() || !ADMIN.equals(db.owner) || !db.allowConnections)
                throw new Failure(12);
        }
    }
    static void checkHistory(List<History> history, int expected) {
        if (expected != 13 && expected != 14 || history.size() != expected) throw new Failure(14);
        for (int i=0; i<expected; i++) {
            History h=history.get(i);
            if (h.rank != i+1 || !Integer.toString(i+1).equals(h.version) || !SCRIPTS[i].equals(h.script)
                    || h.checksum == null || h.checksum != CHECKSUMS[i] || !h.success || !"SQL".equals(h.type))
                throw new Failure(14);
        }
    }
    static void checkSql(String sql) { if (!QUERIES.containsValue(sql)) throw new Failure(10); }
    static void checkHbaFreshness(java.time.Instant loaded, java.time.Instant modified) {
        if (loaded==null || modified==null || modified.isAfter(loaded)) throw new Failure(13);
    }
    static boolean selectors(List<String> selectors, String target, boolean database, String user) {
        boolean matched=false;
        for (String selector : selectors) {
            if (selector.equals("all") || selector.equals(target)) matched=true;
            else if (database && selector.equals("sameuser")) matched |= target.equals(user);
            else if (database && selector.equals("replication")) { /* normal database connection, not replication */ }
            else if (!selector.matches("[a-zA-Z_][a-zA-Z0-9_]*") || selector.equals("samerole") || selector.equals("samegroup"))
                throw new Failure(13);
        }
        return matched;
    }
    static long ipv4(String text) {
        if (text == null || !text.matches("[0-9]{1,3}(\\.[0-9]{1,3}){3}")) throw new Failure(13);
        long value=0;
        for (String part : text.split("\\.")) {
            int octet=Integer.parseInt(part); if (octet>255) throw new Failure(13);
            value=(value<<8)|octet;
        }
        return value;
    }
    static int matchingScramRule(List<Hba> rules, String database) {
        int previous=0;
        for (Hba h : rules) {
            if (h.invalid || h.number <= previous) throw new Failure(13);
            previous=h.number;
            if (Set.of("local","hostssl","hostgssenc").contains(h.type)) continue;
            if (!Set.of("host","hostnossl","hostnogssenc").contains(h.type)) throw new Failure(13);
            if (!selectors(h.databases,database,true,ADMIN) || !selectors(h.users,ADMIN,false,ADMIN)) continue;
            boolean addressMatch;
            if ("all".equals(h.address)) addressMatch=true;
            else if (h.address != null && h.address.contains(":")) {
                // This adapter connects over IPv4 only. A literal IPv6 rule cannot match it.
                if (!h.address.matches("[a-fA-F0-9:]+")) throw new Failure(13);
                continue;
            } else {
                long mask=ipv4(h.netmask); long inverse=(~mask)&0xffffffffL;
                if ((inverse&(inverse+1))!=0) throw new Failure(13);
                addressMatch=(ipv4(h.address)&mask)==(ipv4(HOST)&mask);
            }
            if (!addressMatch) continue;
            if (!"scram-sha-256".equals(h.method)) throw new Failure(13);
            return h.number;
        }
        throw new Failure(13);
    }
    static String safeIdentifier(String value) {
        return value != null && value.matches("[A-Za-z_][A-Za-z0-9_]{0,62}") ? value : "[REDACTED_IDENTIFIER]";
    }
    static String sanitizedFailure(int code) { return "STAGE_A_REJECTED code=" + (code>=10 && code<=17 ? code : 15); }
    static ResultSet query(Connection connection, Statement statement, String sql) throws SQLException {
        checkSql(sql);
        if (!connection.isReadOnly() || connection.getAutoCommit()) throw new Failure(11);
        statement.setQueryTimeout(5);
        return statement.executeQuery(sql);
    }
    static Connection open(String database, Properties properties) throws SQLException {
        if (!CONNECT_DATABASES.contains(database)) throw new Failure(10);
        Connection c=DriverManager.getConnection("jdbc:postgresql://127.0.0.1:55432/"+database, properties);
        try { c.setReadOnly(true); c.setAutoCommit(false); return c; }
        catch (SQLException | RuntimeException failure) { c.close(); throw failure; }
    }
    static void verifyIdentity(Connection c, String database, List<String> report) throws SQLException {
        try (Statement s=c.createStatement(); ResultSet r=query(c,s,IDENTITY)) {
            if (!r.next()) throw new Failure(11);
            Identity i=new Identity(r.getString("database_name"),r.getString("user_name"),r.getString("address"),r.getInt("port"),
                    r.getString("version"),r.getString("timezone"),r.getString("system_identifier"),r.getString("data_directory"),
                    "on".equals(r.getString("transaction_read_only")),"on".equals(r.getString("default_transaction_read_only")));
            checkIdentity(i,database); if(r.next()) throw new Failure(11);
            report.add("IDENTITY_PASS database="+database+" user="+ADMIN+" address="+HOST+" port="+PORT+
                    " version=18.6 timezone=UTC cluster="+CLUSTER+" dataDirectory="+DATA+" transactionReadOnly=true");
        }
    }
    static List<String> sqlArray(ResultSet r, String column) throws SQLException {
        var array=r.getArray(column); if(array==null) throw new Failure(13);
        try { return List.of((String[])array.getArray()); } finally { array.free(); }
    }
    static int countRows(Connection c, String sql, boolean grouped) throws SQLException {
        int count=0;
        try (Statement s=c.createStatement(); ResultSet r=query(c,s,sql)) {
            while(r.next()) count=Math.addExact(count,grouped?r.getInt("count"):1);
        }
        return count;
    }
    static List<Hba> inspect(Connection c, List<String> report) throws SQLException {
        verifyIdentity(c,"postgres",report);
        List<Database> databases=new ArrayList<>();
        try (Statement s=c.createStatement(); ResultSet r=query(c,s,DATABASES)) {
            while(r.next()) {
                var db=new Database(r.getString("datname"),r.getLong("oid"),r.getString("owner"),r.getBoolean("datallowconn"),
                        r.getBoolean("public_connect"),r.getBoolean("public_temp")); databases.add(db);
                if(databases.size()>10000) throw new Failure(12);
                report.add("DATABASE name="+safeIdentifier(db.name)+" oid="+db.oid+" owner="+safeIdentifier(db.owner)+
                        " allowConnections="+db.allowConnections+" publicConnect="+db.publicConnect+" publicTemp="+db.publicTemp);
            }
        }
        Set<String> roles=new java.util.HashSet<>();
        try (Statement s=c.createStatement(); ResultSet r=query(c,s,ROLES)) {
            while(r.next()) {
                String name=r.getString("rolname"); roles.add(name);
                report.add("ROLE_COLLISION name="+safeIdentifier(name)+" oid="+r.getLong("oid")+
                        " login="+r.getBoolean("rolcanlogin")+" superuser="+r.getBoolean("rolsuper")+
                        " createdb="+r.getBoolean("rolcreatedb")+" createrole="+r.getBoolean("rolcreaterole")+
                        " replication="+r.getBoolean("rolreplication")+" bypassrls="+r.getBoolean("rolbypassrls"));
            }
        }
        int sessions=countRows(c,SESSIONS,true), prepared=countRows(c,PREPARED,true), memberships=countRows(c,MEMBERSHIPS,false);
        report.add("RESOURCE_OBSERVATION approvedDatabaseCollisions="+databases.stream().filter(d->NEW_DATABASES.contains(d.name)).count()+
                " approvedRoleCollisions="+roles.size()+" unexpectedSessions="+sessions+" preparedTransactions="+prepared+
                " proposedRoleMemberships="+memberships);
        checkResources(databases,roles,sessions,prepared,memberships);
        report.add("ABSENCE_PASS databases=phase1447o_app_dev,phase1447o_registry_dev roles=phase1447o_migrator,phase1447o_app_runtime,phase1447o_registry_runtime");
        report.add("EFFECTIVE_PROPOSED_ROLE_PRIVILEGES=NOT_APPLICABLE_ROLES_ABSENT; PUBLIC_CONNECT_EXPOSURE_RECORDED; no roles were impersonated or created");
        boolean scram=false;
        try (Statement s=c.createStatement(); ResultSet r=query(c,s,ADMIN_SCRAM)) {
            if(r.next()) scram=ADMIN.equals(r.getString("rolname")) && r.getBoolean("rolcanlogin") && r.getBoolean("scram") && r.getBoolean("rolsuper");
            if(r.next()) scram=false;
        }
        if(!scram) throw new Failure(13);
        report.add("ADMIN_INSPECTION_PASS SCRAM_verifier=true completeCatalogVisibility=true; verifierNotRecorded=true");
        try(Statement s=c.createStatement(); ResultSet r=query(c,s,HBA_FRESHNESS)) {
            if(!r.next()) throw new Failure(13);
            var loaded=r.getTimestamp("loaded_at"); var modified=r.getTimestamp("modified_at");
            checkHbaFreshness(loaded==null?null:loaded.toInstant(),modified==null?null:modified.toInstant());
            if(r.next()) throw new Failure(13);
        }
        report.add("HBA_SOURCE_FRESHNESS_PASS modifiedNotAfterConfigurationLoad=true; parsedRulesAreNotAnAtomicServerAuthenticationSnapshot");
        List<Hba> hba=new ArrayList<>();
        try (Statement s=c.createStatement(); ResultSet r=query(c,s,HBA)) {
            while(r.next()) {
                hba.add(new Hba(r.getInt("rule_number"),r.getString("type"),sqlArray(r,"database"),sqlArray(r,"user_name"),
                        r.getString("address"),r.getString("netmask"),r.getString("auth_method"),r.getBoolean("invalid_rule")));
                if(hba.size()>10000) throw new Failure(13);
            }
        }
        for(String database : List.of("postgres","evidence_fixture_flyway13","evidence_fixture_flyway14"))
            report.add("HBA_PARSED_RULE_PASS database="+database+" firstMatchingRule="+matchingScramRule(hba,database)+" method=scram-sha-256 ssl=false gssEncryption=false requireAuth=scram-sha-256");
        for(Hba rule : hba) {
            if(rule.invalid) throw new Failure(13);
            report.add("HBA_RULE number="+rule.number+" type="+safeIdentifier(rule.type)+" method="+
                    (Set.of("scram-sha-256","md5","trust","reject","peer","cert","password").contains(rule.method)?rule.method:"[REDACTED_METHOD]")+
                    " invalid=false; optionsNotRecorded=true");
        }
        return hba;
    }
    static void inspectHistory(Connection c, String database, int endpoint, List<String> report) throws SQLException {
        verifyIdentity(c,database,report);
        List<History> rows=new ArrayList<>();
        try(Statement s=c.createStatement(); ResultSet r=query(c,s,HISTORY)) {
            while(r.next()) {
                rows.add(new History(r.getInt("installed_rank"),r.getString("version"),r.getString("script"),
                        (Integer)r.getObject("checksum"),r.getBoolean("success"),r.getString("type")));
                if(rows.size()>14) throw new Failure(14);
            }
        }
        checkHistory(rows,endpoint);
        for(History h:rows) report.add("HISTORY_PASS database="+database+" schema=public rank="+h.rank+" version="+h.version+
                " script="+h.script+" checksum="+h.checksum+" success=true");
        report.add("EVIDENCE_DATABASE_PASS database="+database+" migrations="+endpoint+" writes=0");
    }
    static char[] prompt(Console console) {
        var executor=Executors.newSingleThreadExecutor(r->{Thread t=new Thread(r,"bounded-owner-prompt");t.setDaemon(true);return t;});
        var future=executor.submit(()->console.readPassword("Existing fixture administrator password (120-second limit): "));
        try {
            char[] value=future.get(120,TimeUnit.SECONDS);
            if(value==null || value.length==0) throw new Failure(16);
            return value;
        } catch(Exception failure) { future.cancel(true); throw new Failure(16); }
        finally { executor.shutdownNow(); }
    }
    static Path outputDirectory(String value) throws IOException {
        Path directory=Path.of(value);
        if(!directory.isAbsolute() || !Files.isDirectory(directory,LinkOption.NOFOLLOW_LINKS)) throw new Failure(10);
        for(Path p=directory;p!=null;p=p.getParent()) if(Files.isSymbolicLink(p)) throw new Failure(10);
        if(Files.exists(directory.resolve("stage-a-result.txt")) || Files.exists(directory.resolve("stage-a-attempt.marker"))) throw new Failure(10);
        return directory;
    }
    public static void main(String[] args) {
        if(args.length==1 && "--queries".equals(args[0])) {
            QUERIES.forEach((name,sql)->System.out.println("-- "+name+"\n"+sql+";")); return;
        }
        int status=0; Path directory=null; char[] password=null; Properties properties=new Properties();
        List<String> report=new ArrayList<>();
        try {
            checkArguments(args);
            if(Runtime.version().feature()!=21 || !"UTC".equals(TimeZone.getDefault().getID()) || System.console()==null) throw new Failure(10);
            directory=outputDirectory(args[5]);
            Files.writeString(directory.resolve("stage-a-attempt.marker"),"ONE_ATTEMPT_STAGE_A\n",StandardCharsets.UTF_8,StandardOpenOption.CREATE_NEW);
            Class.forName("org.postgresql.Driver");
            var driver=DriverManager.getDriver("jdbc:postgresql://127.0.0.1:55432/postgres");
            if(driver.getMajorVersion()!=42 || driver.getMinorVersion()!=7 ||
                    !"42.7.11".equals(driver.getClass().getPackage().getImplementationVersion())) throw new Failure(10);
            password=prompt(System.console());
            properties.setProperty("user",ADMIN); properties.setProperty("password",new String(password));
            properties.setProperty("options","-c default_transaction_read_only=on -c statement_timeout=5000 -c lock_timeout=3000 -c timezone=UTC");
            properties.setProperty("sslmode","disable"); properties.setProperty("gssEncMode","disable");
            properties.setProperty("requireAuth","scram-sha-256");
            properties.setProperty("logServerErrorDetail","false"); properties.setProperty("logUnclosedConnections","false");
            properties.setProperty("connectTimeout","5"); properties.setProperty("socketTimeout","10");
            properties.setProperty("allowEncodingChanges","false"); properties.setProperty("ApplicationName","phase1448c-stage-a");
            report.add("STAGE_A_BEGIN readonly=true retry=false driver=42.7.11");
            List<Hba> hba;
            try(Connection c=open("postgres",properties)) { hba=inspect(c,report); c.rollback(); }
            report.add("CONNECTION_CLOSED database=postgres");
            for(int endpoint : new int[]{13,14}) {
                String database="evidence_fixture_flyway"+endpoint;
                matchingScramRule(hba,database);
                try(Connection c=open(database,properties)) { inspectHistory(c,database,endpoint,report); c.rollback(); }
                report.add("CONNECTION_CLOSED database="+database);
            }
            report.add("PHASE_14_48C_STAGE_A_VALIDATED; creation=false migrations=false grants=false cleanup=false operationalReadiness=NO_GO");
        } catch(Failure failure) { status=failure.status; report.add(sanitizedFailure(status)); }
        catch(SQLException failure) {
            status=15; report.add(sanitizedFailure(status));
            String state=failure.getSQLState();
            report.add("SQLSTATE="+(state!=null && state.matches("[A-Z0-9]{5}")?state:"UNAVAILABLE")+"; exceptionMessageNotRecorded=true");
        }
        catch(Exception failure) { status=15; report.add(sanitizedFailure(status)); }
        finally {
            if(password!=null) Arrays.fill(password,'\0'); properties.clear();
            report.add("CREDENTIAL_REFERENCES_CLEARED; JDBC_STRING_ZEROIZATION_NOT_GUARANTEED; exit="+status);
            if(directory!=null) {
                try { Files.write(directory.resolve("stage-a-result.txt"),report,StandardCharsets.UTF_8,StandardOpenOption.CREATE_NEW); }
                catch(Exception failure) { status=17; }
            }
        }
        System.out.println(status==0?"STAGE_A_COMPLETED exit=0 evidenceRecorded=true":sanitizedFailure(status)+"; noRetry=true");
        System.exit(status);
    }
}
