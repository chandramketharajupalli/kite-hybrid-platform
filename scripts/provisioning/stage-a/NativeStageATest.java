import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Standard-library offline checks. No driver is loaded and no database is opened. */
public final class NativeStageATest {
    private static int passed;
    private static void pass(String name, Runnable action) {
        action.run(); passed++; System.out.println("PASS " + name);
    }
    private static void deny(String name, int code, Runnable action) {
        try { action.run(); throw new AssertionError("Expected guarded failure: " + name); }
        catch(NativeStageA.Failure failure) {
            if(failure.status!=code || !failure.getMessage().equals("Stage A rejected; sanitized reason code " + code))
                throw new AssertionError("Incorrect sanitized failure: " + name);
            passed++; System.out.println("PASS " + name);
        }
    }
    private static NativeStageA.Identity identity() {
        return new NativeStageA.Identity("postgres",NativeStageA.ADMIN,"127.0.0.1",55432,"18.6","UTC",
                NativeStageA.CLUSTER,NativeStageA.DATA,true,true);
    }
    private static List<NativeStageA.Database> databases() {
        var rows=new ArrayList<NativeStageA.Database>();
        NativeStageA.PROTECTED_OIDS.forEach((name,oid)->rows.add(new NativeStageA.Database(name,oid,NativeStageA.ADMIN,true,true,true)));
        rows.add(new NativeStageA.Database("postgres",5,"postgres",true,true,true));
        return rows;
    }
    private static List<NativeStageA.Hba> hba() {
        return List.of(new NativeStageA.Hba(1,"local",List.of("all"),List.of("all"),null,null,"trust",false),
                new NativeStageA.Hba(2,"host",List.of("all"),List.of("all"),"127.0.0.1","255.255.255.255","scram-sha-256",false));
    }
    private static List<NativeStageA.History> history(int count) {
        var rows=new ArrayList<NativeStageA.History>();
        for(int i=0;i<count;i++) rows.add(new NativeStageA.History(i+1,Integer.toString(i+1),NativeStageA.SCRIPTS[i],NativeStageA.CHECKSUMS[i],true,"SQL"));
        return rows;
    }
    public static void main(String[] args) {
        pass("exact owner invocation",()->NativeStageA.checkArguments(new String[]{"--live","127.0.0.1","55432",NativeStageA.CLUSTER,NativeStageA.DATA,"C:/synthetic/evidence",NativeStageA.ADMIN}));
        for(String stage:List.of("B","C","D","E","--execute","--sql"))
            deny("no other execution stage",10,()->NativeStageA.checkArguments(new String[]{stage,"127.0.0.1","55432",NativeStageA.CLUSTER,NativeStageA.DATA,"C:/synthetic",NativeStageA.ADMIN}));
        deny("unauthorized port",10,()->NativeStageA.checkArguments(new String[]{"--live","127.0.0.1","5432",NativeStageA.CLUSTER,NativeStageA.DATA,"C:/synthetic",NativeStageA.ADMIN}));
        deny("remote target",10,()->NativeStageA.checkArguments(new String[]{"--live","remote.invalid","55432",NativeStageA.CLUSTER,NativeStageA.DATA,"C:/synthetic",NativeStageA.ADMIN}));
        deny("unapproved administrator",10,()->NativeStageA.checkArguments(new String[]{"--live","127.0.0.1","55432",NativeStageA.CLUSTER,NativeStageA.DATA,"C:/synthetic","postgres"}));
        pass("exact cluster identity",()->NativeStageA.checkIdentity(identity(),"postgres"));
        var i=identity();
        deny("wrong identity port",11,()->NativeStageA.checkIdentity(new NativeStageA.Identity(i.database(),i.user(),i.address(),5432,i.version(),i.timezone(),i.cluster(),i.data(),true,true),"postgres"));
        deny("wrong identity cluster",11,()->NativeStageA.checkIdentity(new NativeStageA.Identity(i.database(),i.user(),i.address(),i.port(),i.version(),i.timezone(),"wrong",i.data(),true,true),"postgres"));
        deny("wrong version",11,()->NativeStageA.checkIdentity(new NativeStageA.Identity(i.database(),i.user(),i.address(),i.port(),"18.5",i.timezone(),i.cluster(),i.data(),true,true),"postgres"));
        deny("wrong timezone",11,()->NativeStageA.checkIdentity(new NativeStageA.Identity(i.database(),i.user(),i.address(),i.port(),i.version(),"Asia/Kolkata",i.cluster(),i.data(),true,true),"postgres"));
        deny("wrong directory",11,()->NativeStageA.checkIdentity(new NativeStageA.Identity(i.database(),i.user(),i.address(),i.port(),i.version(),i.timezone(),i.cluster(),"D:/wrong",true,true),"postgres"));
        deny("write-enabled transaction",11,()->NativeStageA.checkIdentity(new NativeStageA.Identity(i.database(),i.user(),i.address(),i.port(),i.version(),i.timezone(),i.cluster(),i.data(),false,true),"postgres"));
        for(String database:List.of("kite_hybrid_dev","trading","evidence_fixture_pg18a","phase1447o_app_dev","phase1447o_registry_dev"))
            deny("unauthorized connection database",11,()->NativeStageA.checkIdentity(identity(),database));
        pass("absent resources and protected OIDs",()->NativeStageA.checkResources(databases(),Set.of(),0,0,0));
        for(String name:NativeStageA.NEW_DATABASES) deny("database collision",12,()->{
            var rows=databases();rows.add(new NativeStageA.Database(name,123,NativeStageA.ADMIN,true,false,false));NativeStageA.checkResources(rows,Set.of(),0,0,0);
        });
        for(String name:NativeStageA.NEW_ROLES) deny("role collision",12,()->NativeStageA.checkResources(databases(),Set.of(name),0,0,0));
        deny("unexpected active sessions",12,()->NativeStageA.checkResources(databases(),Set.of(),1,0,0));
        deny("prepared transaction",12,()->NativeStageA.checkResources(databases(),Set.of(),0,1,0));
        deny("unexpected membership",12,()->NativeStageA.checkResources(databases(),Set.of(),0,0,1));
        deny("missing protected resource",12,()->NativeStageA.checkResources(List.of(),Set.of(),0,0,0));
        deny("wrong protected OID",12,()->{
            var rows=databases(); var first=rows.removeFirst();rows.add(new NativeStageA.Database(first.name(),999,first.owner(),true,true,true));NativeStageA.checkResources(rows,Set.of(),0,0,0);
        });
        deny("wrong protected owner",12,()->{
            var rows=databases();var first=rows.removeFirst();rows.add(new NativeStageA.Database(first.name(),first.oid(),"unknown",true,true,true));NativeStageA.checkResources(rows,Set.of(),0,0,0);
        });
        pass("simple first matching SCRAM HBA",()->{if(NativeStageA.matchingScramRule(hba(),"postgres")!=2)throw new AssertionError();});
        deny("trust before SCRAM",13,()->NativeStageA.matchingScramRule(List.of(new NativeStageA.Hba(1,"host",List.of("all"),List.of("all"),"127.0.0.1","255.255.255.255","trust",false)),"postgres"));
        deny("complex membership selector",13,()->NativeStageA.matchingScramRule(List.of(new NativeStageA.Hba(1,"host",List.of("all"),List.of("+admins"),"127.0.0.1","255.255.255.255","scram-sha-256",false)),"postgres"));
        deny("hostname address unresolved",13,()->NativeStageA.matchingScramRule(List.of(new NativeStageA.Hba(1,"host",List.of("all"),List.of("all"),"localhost",null,"scram-sha-256",false)),"postgres"));
        deny("HBA parse errors",13,()->NativeStageA.matchingScramRule(List.of(new NativeStageA.Hba(1,"host",List.of("all"),List.of("all"),"127.0.0.1","255.255.255.255","scram-sha-256",true)),"postgres"));
        deny("missing HBA match",13,()->NativeStageA.matchingScramRule(List.of(),"postgres"));
        pass("HBA file not newer than load",()->NativeStageA.checkHbaFreshness(Instant.ofEpochSecond(20),Instant.ofEpochSecond(10)));
        deny("HBA modified after config load",13,()->NativeStageA.checkHbaFreshness(Instant.ofEpochSecond(10),Instant.ofEpochSecond(20)));
        deny("HBA stat unavailable",13,()->NativeStageA.checkHbaFreshness(Instant.ofEpochSecond(10),null));
        for(int count:new int[]{13,14}) pass("retained exact Flyway history",()->NativeStageA.checkHistory(history(count),count));
        deny("wrong history checksum",14,()->{
            var rows=history(14);var h=rows.removeFirst();rows.addFirst(new NativeStageA.History(h.rank(),h.version(),h.script(),0,true,"SQL"));NativeStageA.checkHistory(rows,14);
        });
        deny("failed history row",14,()->{
            var rows=history(14);var h=rows.removeFirst();rows.addFirst(new NativeStageA.History(h.rank(),h.version(),h.script(),h.checksum(),false,"SQL"));NativeStageA.checkHistory(rows,14);
        });
        deny("missing history version",14,()->NativeStageA.checkHistory(history(13),14));
        deny("wrong history script",14,()->{
            var rows=history(14);var h=rows.removeFirst();rows.addFirst(new NativeStageA.History(h.rank(),h.version(),"unknown.sql",h.checksum(),true,"SQL"));NativeStageA.checkHistory(rows,14);
        });
        for(String sql:NativeStageA.QUERIES.values()) pass("fixed readonly query accepted",()->NativeStageA.checkSql(sql));
        for(String sql:List.of("DROP DATABASE phase1447o_app_dev","CREATE ROLE arbitrary","SELECT 1; DROP TABLE x","SELECT pg_terminate_backend(1)","GRANT ALL ON SCHEMA public TO PUBLIC","SET default_transaction_read_only=off"))
            deny("unsafe SQL is not executable",10,()->NativeStageA.checkSql(sql));
        pass("sensitive identifier redacted",()->{if(!"[REDACTED_IDENTIFIER]".equals(NativeStageA.safeIdentifier("password=synthetic-secret")))throw new AssertionError();});
        pass("failure output cannot contain underlying exception",()->{if(!"STAGE_A_REJECTED code=15".equals(NativeStageA.sanitizedFailure(-999)))throw new AssertionError();});
        System.out.println("Native Stage A Java synthetic tests: "+passed+" passed; databaseConnections=0; driverLoaded=false; mutations=0");
    }
}
