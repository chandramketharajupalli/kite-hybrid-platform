import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Blocked preparation release: no JDBC transport, credential prompt or live execution path. */
public final class NativeStageB {
    static final String ADMIN = "evidence_fixture_admin";
    static final String MIGRATOR = "phase1447o_migrator";
    static final List<String> ROLES = List.of(MIGRATOR, "phase1447o_app_runtime", "phase1447o_registry_runtime");
    static final List<String> DATABASES = List.of("phase1447o_app_dev", "phase1447o_registry_dev");
    static final Map<String, Long> PROTECTED = Map.of("evidence_fixture_pg18a", 16388L,
            "evidence_fixture_flyway13", 16389L, "evidence_fixture_flyway14", 16902L);
    enum Reason { PUBLIC_ISOLATION, IDENTITY, INCOMPLETE, COLLISION, OWNERSHIP, UNSAFE_ROLE,
        MEMBERSHIP, ACTIVE_SESSION, TARGET, CREDENTIALS, DUPLICATE_ATTEMPT, OPERATION_FAILED, ARGUMENTS }
    static final class Rejected extends RuntimeException {
        final Reason reason;
        Rejected(Reason reason) { super("STAGE_B_REJECTED code=" + reason + "; noRetry=true; operationalReadiness=NO_GO"); this.reason=reason; }
    }
    enum Kind { ROLE, DATABASE, REVOKE_PUBLIC }
    record Operation(Kind kind, String name) {
        Operation {
            if (kind == null || name == null || !(kind == Kind.ROLE ? ROLES : DATABASES).contains(name)) throw new Rejected(Reason.TARGET);
        }
        String sql() {
            return switch (kind) {
                case ROLE -> "CREATE ROLE " + name + " WITH NOLOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS NOINHERIT PASSWORD NULL;";
                case DATABASE -> "CREATE DATABASE " + name + " WITH OWNER = " + MIGRATOR + " TEMPLATE = template0 ENCODING = 'UTF8' ALLOW_CONNECTIONS = false;";
                case REVOKE_PUBLIC -> "REVOKE ALL PRIVILEGES ON DATABASE " + name + " FROM PUBLIC;";
            };
        }
    }
    static List<Operation> plan() {
        var operations = new ArrayList<Operation>();
        ROLES.forEach(name -> operations.add(new Operation(Kind.ROLE, name)));
        DATABASES.forEach(name -> operations.add(new Operation(Kind.DATABASE, name)));
        DATABASES.forEach(name -> operations.add(new Operation(Kind.REVOKE_PUBLIC, name)));
        return List.copyOf(operations);
    }
    record Identity(String host, int port, String version, String cluster, String data,
                    String timezone, String user, String authentication) { }
    record Role(String name, long oid, boolean login, boolean superuser, boolean createdb,
                boolean createrole, boolean replication, boolean bypassrls, boolean inherit,
                boolean hasPassword, Set<String> memberships) {
        Role { memberships=Set.copyOf(memberships); }
    }
    record Database(String name, long oid, String owner, boolean allowConnections,
                    boolean publicConnect, boolean publicTemporary, boolean publicCreate) { }
    /** Catalog completeness and authentication must eventually come from a separately reviewed live collector. */
    record Snapshot(Identity identity, List<Role> roles, List<Database> databases,
                    int sessions, int preparedTransactions, int proposedMemberships, boolean complete) {
        Snapshot { roles=List.copyOf(roles); databases=List.copyOf(databases); }
    }
    /** Returned-OID receipt, not proof of ownership or successful post-operation verification. */
    record Created(Kind kind, String name, long oid) { }
    interface Backend {
        Snapshot inspect() throws Exception;
        long execute(Operation operation) throws Exception;
        void record(Created created) throws Exception;
    }
    interface Attempt { void claim() throws Exception; }
    static final class AttemptFile implements Attempt {
        private final Path path;
        AttemptFile(Path path) { this.path=path; }
        public void claim() {
            try { Files.writeString(path, "ONE_ATTEMPT_STAGE_B; NO_RETRY\n", StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW); }
            catch (Exception ignored) { throw new Rejected(Reason.DUPLICATE_ATTEMPT); }
        }
    }
    private static void identity(Identity i) {
        if (i == null || !"127.0.0.1".equals(i.host) || i.port != 55432 || !"18.6".equals(i.version)
                || !"7702826009631100992".equals(i.cluster) || !"D:/Yogendra/pg18-test-cluster/data".equals(i.data)
                || !"UTC".equals(i.timezone) || !ADMIN.equals(i.user) || !"scram-sha-256".equals(i.authentication))
            throw new Rejected(Reason.IDENTITY);
    }
    static void guard(Snapshot snapshot, Map<String, Created> created, Set<String> revoked) {
        if (snapshot == null || !snapshot.complete) throw new Rejected(Reason.INCOMPLETE);
        identity(snapshot.identity);
        if (snapshot.sessions != 0 || snapshot.preparedTransactions != 0) throw new Rejected(Reason.ACTIVE_SESSION);
        if (snapshot.proposedMemberships != 0) throw new Rejected(Reason.MEMBERSHIP);
        var foundRoles = new HashSet<String>();
        var foundDatabases = new HashMap<String, Database>();
        for (Role role : snapshot.roles) {
            if (!ROLES.contains(role.name) || !foundRoles.add(role.name)) throw new Rejected(Reason.TARGET);
            Created expected=created.get(role.name);
            if (expected == null) throw new Rejected(Reason.COLLISION);
            if (expected.kind != Kind.ROLE || role.oid <= 0 || role.oid != expected.oid) throw new Rejected(Reason.OWNERSHIP);
            if (role.login || role.superuser || role.createdb || role.createrole || role.replication
                    || role.bypassrls || role.inherit || role.hasPassword) throw new Rejected(Reason.UNSAFE_ROLE);
            if (!role.memberships.isEmpty()) throw new Rejected(Reason.MEMBERSHIP);
        }
        for (Database db : snapshot.databases) {
            if (foundDatabases.put(db.name, db) != null || db.oid <= 0) throw new Rejected(Reason.INCOMPLETE);
            if (DATABASES.contains(db.name)) {
                Created expected=created.get(db.name);
                if (expected == null) throw new Rejected(Reason.COLLISION);
                if (expected.kind != Kind.DATABASE || db.oid != expected.oid || !MIGRATOR.equals(db.owner)) throw new Rejected(Reason.OWNERSHIP);
                if (db.allowConnections) throw new Rejected(Reason.PUBLIC_ISOLATION);
                if (revoked.contains(db.name) && (db.publicConnect || db.publicTemporary || db.publicCreate)) throw new Rejected(Reason.PUBLIC_ISOLATION);
            } else if (db.allowConnections && (db.publicConnect || db.publicTemporary || db.publicCreate)) {
                // Explicit grants/NOINHERIT cannot deny PUBLIC. NOLOGIN is not an isolation remedy.
                throw new Rejected(Reason.PUBLIC_ISOLATION);
            }
        }
        for (var entry : PROTECTED.entrySet()) {
            Database db=foundDatabases.get(entry.getKey());
            if (db == null || db.oid != entry.getValue() || !ADMIN.equals(db.owner) || !db.allowConnections) throw new Rejected(Reason.OWNERSHIP);
        }
        for (Created item : created.values()) {
            if (item.kind == Kind.ROLE ? !foundRoles.contains(item.name) : !foundDatabases.containsKey(item.name)) throw new Rejected(Reason.OWNERSHIP);
        }
    }
    /** Synthetic coordinator only. The blocked release supplies no live Backend implementation. */
    static List<Created> coordinate(Snapshot baseline, Attempt attempt, Backend backend) {
        var created = new LinkedHashMap<String, Created>();
        var revoked = new HashSet<String>();
        var journal = new ArrayList<Created>();
        guard(baseline, created, revoked); // Reject observed PUBLIC exposure before touching any backend or marker.
        try {
            attempt.claim();
            for (Operation operation : plan()) {
                guard(backend.inspect(), created, revoked); // Fresh checks before every individual operation.
                long oid=backend.execute(operation);
                if (oid <= 0) throw new Rejected(Reason.OWNERSHIP);
                if (operation.kind == Kind.REVOKE_PUBLIC) {
                    if (oid != created.get(operation.name).oid) throw new Rejected(Reason.OWNERSHIP);
                    revoked.add(operation.name);
                } else created.put(operation.name, new Created(operation.kind, operation.name, oid));
                Created event=new Created(operation.kind, operation.name, oid);
                backend.record(event); // Preserve the UNVERIFIED returned OID even if the subsequent check fails.
                guard(backend.inspect(), created, revoked);
                journal.add(event);
            }
            return List.copyOf(journal);
        } catch (Rejected failure) { throw failure; }
        catch (Exception ignored) { throw new Rejected(Reason.OPERATION_FAILED); }
    }
    interface MaskedInput { char[] read(String approvedIdentity) throws Exception; }
    interface CredentialConsumer { void accept(Map<String, char[]> credentials) throws Exception; }
    /** Offline tested custody primitive only; no credential assignment or SCRAM verifier generation in this release. */
    static void withCredentials(MaskedInput input, CredentialConsumer consumer) {
        var credentials = new LinkedHashMap<String, char[]>();
        try {
            var names=new ArrayList<String>(); names.add(ADMIN); names.addAll(ROLES);
            for (String name : names) {
                char[] secret=input.read(name);
                credentials.put(name, secret);
                if (secret == null || secret.length == 0 || secret.length > 1024) throw new Rejected(Reason.CREDENTIALS);
                boolean blank=true; for (char c : secret) blank &= Character.isWhitespace(c);
                if (blank) throw new Rejected(Reason.CREDENTIALS);
                if (!ADMIN.equals(name)) {
                    if (secret.length < 20 || secret.length > 128) throw new Rejected(Reason.CREDENTIALS);
                    for (char c : secret) if (c < 33 || c > 126) throw new Rejected(Reason.CREDENTIALS);
                }
                for (var previous : credentials.entrySet()) {
                    if (!previous.getKey().equals(name) && Arrays.equals(previous.getValue(), secret)) throw new Rejected(Reason.CREDENTIALS);
                }
            }
            consumer.accept(Map.copyOf(credentials));
        } catch (Exception ignored) { throw new Rejected(Reason.CREDENTIALS); }
        finally { credentials.values().forEach(secret -> { if (secret != null) Arrays.fill(secret, '\0'); }); credentials.clear(); }
    }
    static int command(String[] args, PrintStream out) {
        if (args.length == 1 && "--plan".equals(args[0])) { plan().forEach(op -> out.println(op.sql())); return 0; }
        Reason reason=args.length == 1 && "--execute".equals(args[0]) ? Reason.PUBLIC_ISOLATION : Reason.ARGUMENTS;
        out.println(new Rejected(reason).getMessage());
        return 20;
    }
    public static void main(String[] args) { System.exit(command(args, System.out)); }
}
