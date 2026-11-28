import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Standard-JDK synthetic checks. No driver, socket, database or application is used. */
public final class NativeStageBTest {
    static int passed;
    static void check(boolean condition) { if (!condition) throw new AssertionError("Synthetic assertion failed"); }
    static void pass(String name, Runnable action) { action.run(); passed++; System.out.println("PASS " + name); }
    static void deny(String name, NativeStageB.Reason reason, Runnable action) {
        try { action.run(); throw new AssertionError("Expected rejection: " + name); }
        catch (NativeStageB.Rejected failure) {
            check(failure.reason == reason && failure.getCause() == null && !failure.getMessage().contains("SENSITIVE_SENTINEL"));
            check(failure.getMessage().equals("STAGE_B_REJECTED code=" + reason + "; noRetry=true; operationalReadiness=NO_GO"));
            passed++; System.out.println("PASS " + name);
        }
    }
    static NativeStageB.Identity identity() { return new NativeStageB.Identity("127.0.0.1",55432,"18.6","7702826009631100992","D:/Yogendra/pg18-test-cluster/data","UTC",NativeStageB.ADMIN,"scram-sha-256"); }
    static List<NativeStageB.Database> protectedDatabases() {
        var rows=new ArrayList<NativeStageB.Database>();
        NativeStageB.PROTECTED.forEach((name,oid)->rows.add(new NativeStageB.Database(name,oid,NativeStageB.ADMIN,true,false,false,false)));
        rows.add(new NativeStageB.Database("postgres",5,NativeStageB.ADMIN,true,false,false,false));
        rows.add(new NativeStageB.Database("template1",1,NativeStageB.ADMIN,true,false,false,false));
        return rows;
    }
    static NativeStageB.Role role(String name, long oid) { return new NativeStageB.Role(name,oid,false,false,false,false,false,false,false,false,Set.of()); }
    static NativeStageB.Snapshot snapshot(NativeStageB.Identity identity, List<NativeStageB.Role> roles, List<NativeStageB.Database> databases, int sessions, int prepared, int memberships, boolean complete) {
        return new NativeStageB.Snapshot(identity,roles,databases,sessions,prepared,memberships,complete);
    }
    static NativeStageB.Snapshot clean() { return snapshot(identity(),List.of(),protectedDatabases(),0,0,0,true); }
    static void guard(NativeStageB.Snapshot snapshot) { NativeStageB.guard(snapshot,Map.of(),Set.of()); }
    static final class Once implements NativeStageB.Attempt {
        boolean claimed;
        public void claim() { if(claimed) throw new NativeStageB.Rejected(NativeStageB.Reason.DUPLICATE_ATTEMPT); claimed=true; }
    }
    static class Fake implements NativeStageB.Backend {
        final List<NativeStageB.Role> roles=new ArrayList<>();
        final List<NativeStageB.Database> databases=protectedDatabases();
        final List<NativeStageB.Created> records=new ArrayList<>();
        int executes, inspections, failAt=-1, recordFailAt=-1;
        boolean failAfterCreation, wrongOwner, wrongOid;
        public NativeStageB.Snapshot inspect() { inspections++; return snapshot(identity(),roles,databases,0,0,0,true); }
        public long execute(NativeStageB.Operation operation) {
            executes++;
            if (executes == failAt && !failAfterCreation) throw new IllegalStateException("SENSITIVE_SENTINEL");
            long oid=20000+executes;
            switch(operation.kind()) {
                case ROLE -> roles.add(role(operation.name(),oid));
                case DATABASE -> databases.add(new NativeStageB.Database(operation.name(),oid,wrongOwner?NativeStageB.ADMIN:NativeStageB.MIGRATOR,false,true,true,false));
                case REVOKE_PUBLIC -> {
                    for(int i=0;i<databases.size();i++) if(databases.get(i).name().equals(operation.name())) {
                        var db=databases.get(i); oid=db.oid(); databases.set(i,new NativeStageB.Database(db.name(),oid,db.owner(),false,false,false,false));
                    }
                }
            }
            if (executes == failAt && failAfterCreation) throw new IllegalStateException("SENSITIVE_SENTINEL");
            return wrongOid?oid+1:oid;
        }
        public void record(NativeStageB.Created event) {
            if(executes == recordFailAt) throw new IllegalStateException("SENSITIVE_SENTINEL");
            records.add(event);
        }
    }
    static char[] secret(char c) { char[] value=new char[24]; Arrays.fill(value,c); return value; }
    static List<char[]> secrets() { return new ArrayList<>(List.of(secret('A'),secret('B'),secret('C'),secret('D'))); }
    static void credentials(List<char[]> values, NativeStageB.CredentialConsumer consumer) {
        int[] index={0}; NativeStageB.withCredentials(name->values.get(index[0]++),consumer);
    }
    static boolean cleared(char[] value) { if(value==null)return true; for(char c:value)if(c!='\0')return false; return true; }
    public static void main(String[] args) throws Exception {
        check(args.length==1); Path work=Path.of(args[0]); Files.createDirectories(work);
        pass("exact dormant proposal matches reviewed SQL",()->{
            try {
                var sql=Files.readAllLines(Path.of("scripts/provisioning/stages/B-create-proposed.sql")).stream().filter(line->!line.isBlank()&&!line.startsWith("--")).toList();
                check(sql.equals(NativeStageB.plan().stream().map(NativeStageB.Operation::sql).toList()));
                check(sql.size()==7 && sql.stream().noneMatch(line->line.startsWith("GRANT")||line.startsWith("ALTER")||line.startsWith("DROP")));
            } catch(Exception failure) { throw new AssertionError(failure); }
        });
        pass("hypothetical isolated snapshot",()->guard(clean()));
        var wrong=List.of(
            new NativeStageB.Identity("localhost",55432,"18.6","7702826009631100992","D:/Yogendra/pg18-test-cluster/data","UTC",NativeStageB.ADMIN,"scram-sha-256"),
            new NativeStageB.Identity("127.0.0.1",5432,"18.6","7702826009631100992","D:/Yogendra/pg18-test-cluster/data","UTC",NativeStageB.ADMIN,"scram-sha-256"),
            new NativeStageB.Identity("127.0.0.1",55432,"18.5","7702826009631100992","D:/Yogendra/pg18-test-cluster/data","UTC",NativeStageB.ADMIN,"scram-sha-256"),
            new NativeStageB.Identity("127.0.0.1",55432,"18.6","0","D:/Yogendra/pg18-test-cluster/data","UTC",NativeStageB.ADMIN,"scram-sha-256"),
            new NativeStageB.Identity("127.0.0.1",55432,"18.6","7702826009631100992","C:/other","UTC",NativeStageB.ADMIN,"scram-sha-256"),
            new NativeStageB.Identity("127.0.0.1",55432,"18.6","7702826009631100992","D:/Yogendra/pg18-test-cluster/data","Asia/Calcutta",NativeStageB.ADMIN,"scram-sha-256"),
            new NativeStageB.Identity("127.0.0.1",55432,"18.6","7702826009631100992","D:/Yogendra/pg18-test-cluster/data","UTC","postgres","scram-sha-256"),
            new NativeStageB.Identity("127.0.0.1",55432,"18.6","7702826009631100992","D:/Yogendra/pg18-test-cluster/data","UTC",NativeStageB.ADMIN,"trust"));
        for(int i=0;i<wrong.size();i++) { var id=wrong.get(i); deny("identity component "+i,NativeStageB.Reason.IDENTITY,()->guard(snapshot(id,List.of(),protectedDatabases(),0,0,0,true))); }
        deny("missing catalog visibility",NativeStageB.Reason.INCOMPLETE,()->guard(snapshot(identity(),List.of(),protectedDatabases(),0,0,0,false)));
        for(String name:NativeStageB.ROLES) deny("existing role "+name,NativeStageB.Reason.COLLISION,()->guard(snapshot(identity(),List.of(role(name,99)),protectedDatabases(),0,0,0,true)));
        for(String name:NativeStageB.DATABASES) {
            var dbs=protectedDatabases(); dbs.add(new NativeStageB.Database(name,99,NativeStageB.MIGRATOR,false,false,false,false));
            deny("existing database "+name,NativeStageB.Reason.COLLISION,()->guard(snapshot(identity(),List.of(),dbs,0,0,0,true)));
        }
        for(int flag=0;flag<8;flag++) {
            String name=NativeStageB.ROLES.get(1); var r=new NativeStageB.Role(name,99,flag==0,flag==1,flag==2,flag==3,flag==4,flag==5,flag==6,flag==7,Set.of());
            deny("unsafe role attribute "+flag,NativeStageB.Reason.UNSAFE_ROLE,()->NativeStageB.guard(snapshot(identity(),List.of(r),protectedDatabases(),0,0,0,true),Map.of(name,new NativeStageB.Created(NativeStageB.Kind.ROLE,name,99)),Set.of()));
        }
        String name=NativeStageB.ROLES.get(1);
        var member=new NativeStageB.Role(name,99,false,false,false,false,false,false,false,false,Set.of("pg_read_all_data"));
        deny("unexpected role membership",NativeStageB.Reason.MEMBERSHIP,()->NativeStageB.guard(snapshot(identity(),List.of(member),protectedDatabases(),0,0,0,true),Map.of(name,new NativeStageB.Created(NativeStageB.Kind.ROLE,name,99)),Set.of()));
        deny("proposed membership count",NativeStageB.Reason.MEMBERSHIP,()->guard(snapshot(identity(),List.of(),protectedDatabases(),0,0,1,true)));
        for(int flag=0;flag<3;flag++) {
            var dbs=protectedDatabases(); var first=dbs.getFirst(); dbs.set(0,new NativeStageB.Database(first.name(),first.oid(),first.owner(),true,flag==0,flag==1,flag==2));
            var exposed=snapshot(identity(),List.of(),dbs,0,0,0,true); var fake=new Fake(); var once=new Once();
            deny("PUBLIC privilege exposure "+flag,NativeStageB.Reason.PUBLIC_ISOLATION,()->NativeStageB.coordinate(exposed,once,fake));
            pass("PUBLIC exposure rejected before attempt/backend "+flag,()->check(!once.claimed&&fake.inspections==0&&fake.executes==0));
        }
        for(String target:List.of("postgres","evidence_fixture_pg18a","phase1447o_app_dev; DROP DATABASE postgres","SENSITIVE_SENTINEL"))
            deny("unauthorized target",NativeStageB.Reason.TARGET,()->new NativeStageB.Operation(NativeStageB.Kind.DATABASE,target));
        deny("active sessions",NativeStageB.Reason.ACTIVE_SESSION,()->guard(snapshot(identity(),List.of(),protectedDatabases(),1,0,0,true)));
        deny("prepared transaction",NativeStageB.Reason.ACTIVE_SESSION,()->guard(snapshot(identity(),List.of(),protectedDatabases(),0,1,0,true)));
        for(boolean owner:List.of(false,true)) {
            var dbs=protectedDatabases(); var d=dbs.getFirst(); dbs.set(0,new NativeStageB.Database(d.name(),owner?d.oid():999,owner?"other":d.owner(),true,false,false,false));
            deny("protected owner/OID drift",NativeStageB.Reason.OWNERSHIP,()->guard(snapshot(identity(),List.of(),dbs,0,0,0,true)));
        }
        var good=new Fake(); var once=new Once();
        pass("seven synthetic operations verified and recorded",()->check(NativeStageB.coordinate(clean(),once,good).size()==7&&good.executes==7&&good.records.size()==7&&good.inspections==14));
        deny("duplicate execution no further work",NativeStageB.Reason.DUPLICATE_ATTEMPT,()->NativeStageB.coordinate(clean(),once,good));
        pass("duplicate did not inspect or mutate",()->check(good.executes==7&&good.inspections==14));
        var marker=new NativeStageB.AttemptFile(work.resolve("attempt-"+java.util.UUID.randomUUID()+".marker")); marker.claim();
        deny("atomic CREATE_NEW attempt marker",NativeStageB.Reason.DUPLICATE_ATTEMPT,marker::claim);
        for(int failure=1;failure<=7;failure++) {
            var fake=new Fake(); fake.failAt=failure;
            deny("first failure at operation "+failure,NativeStageB.Reason.OPERATION_FAILED,()->NativeStageB.coordinate(clean(),new Once(),fake));
            int stop=failure; pass("partial progress retained "+failure,()->check(fake.executes==stop&&fake.records.size()==stop-1));
        }
        var uncertain=new Fake(); uncertain.failAt=2; uncertain.failAfterCreation=true;
        deny("uncertain creation not retried",NativeStageB.Reason.OPERATION_FAILED,()->NativeStageB.coordinate(clean(),new Once(),uncertain));
        pass("uncertain resources retained without cleanup",()->check(uncertain.roles.size()==2&&uncertain.records.size()==1&&uncertain.executes==2));
        var evidenceFailure=new Fake(); evidenceFailure.recordFailAt=1;
        deny("evidence failure stops after first creation",NativeStageB.Reason.OPERATION_FAILED,()->NativeStageB.coordinate(clean(),new Once(),evidenceFailure));
        pass("evidence failure preserves partial resource",()->check(evidenceFailure.roles.size()==1&&evidenceFailure.executes==1));
        var ownerFailure=new Fake(); ownerFailure.wrongOwner=true;
        deny("created database ownership mismatch",NativeStageB.Reason.OWNERSHIP,()->NativeStageB.coordinate(clean(),new Once(),ownerFailure));
        pass("ownership failure retains unverified returned OID",()->check(ownerFailure.executes==4&&ownerFailure.records.size()==4&&ownerFailure.records.getLast().kind()==NativeStageB.Kind.DATABASE&&ownerFailure.records.getLast().oid()==20004));
        var oidFailure=new Fake(); oidFailure.wrongOid=true;
        deny("created OID mismatch",NativeStageB.Reason.OWNERSHIP,()->NativeStageB.coordinate(clean(),new Once(),oidFailure));
        pass("OID mismatch retains unverified receipt and stops",()->check(oidFailure.executes==1&&oidFailure.records.size()==1&&oidFailure.records.getFirst().oid()==20002));
        var drift=new Fake() { public NativeStageB.Snapshot inspect() { var s=super.inspect(); return inspections==3?snapshot(identity(),s.roles(),s.databases(),1,0,0,true):s; } };
        deny("fresh guard before next operation",NativeStageB.Reason.ACTIVE_SESSION,()->NativeStageB.coordinate(clean(),new Once(),drift));
        pass("fresh guard prevented second creation",()->check(drift.executes==1));
        var values=secrets(); pass("four distinct credentials validated",()->credentials(values,map->check(map.size()==4)));
        pass("successful credential buffers cleared",()->check(values.stream().allMatch(NativeStageBTest::cleared)));
        for(int bad=0;bad<5;bad++) {
            var inputs=secrets(); if(bad==0)inputs.set(1,null); if(bad==1)inputs.set(1,new char[0]); if(bad==2)inputs.set(1,new char[]{'x'}); if(bad==3)inputs.set(1,inputs.getFirst().clone()); if(bad==4)inputs.set(2,inputs.get(1).clone());
            deny("credential failure "+bad,NativeStageB.Reason.CREDENTIALS,()->credentials(inputs,map->{throw new AssertionError("Credential consumer reached");}));
        }
        var consumerFailure=secrets(); deny("credential consumer secret redaction",NativeStageB.Reason.CREDENTIALS,()->credentials(consumerFailure,map->{throw new Exception("SENSITIVE_SENTINEL");}));
        pass("failed credential buffers cleared",()->check(consumerFailure.stream().allMatch(NativeStageBTest::cleared)));
        for(String[] arguments:List.of(new String[]{"--execute"},new String[]{"--execute","approved"},new String[]{"SENSITIVE_SENTINEL"},new String[]{})) {
            pass("CLI cannot authorize execution or echo input",()->{ var output=new ByteArrayOutputStream(); check(NativeStageB.command(arguments,new PrintStream(output, true, StandardCharsets.UTF_8))==20); check(!output.toString(StandardCharsets.UTF_8).contains("SENSITIVE_SENTINEL")); });
        }
        System.out.println("STAGE_B_OFFLINE_CHECKS="+passed+"; databaseConnections=0; credentialPrompts=0; realMutations=0; cleanup=0; operationalReadiness=NO_GO");
    }
}
