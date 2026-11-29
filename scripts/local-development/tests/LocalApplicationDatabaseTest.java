import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** JDK-only executable tests. All JDBC objects are fakes; no socket/driver is used. */
public final class LocalApplicationDatabaseTest {
    private static final char[] ADMIN_SECRET = "synthetic-admin-password".toCharArray();
    private static final char[] RUNTIME_SECRET = "synthetic-runtime-password".toCharArray();
    private static int passed;

    public static void main(String[] arguments) throws Exception {
        test("all identity mismatches stop before mutation", () -> {
            for (String field : List.of("username", "database_name", "address", "port", "system_id", "version_number", "is_admin")) {
                Server server = new Server();
                server.identity.put(field, switch (field) {
                    case "port" -> 5432;
                    case "version_number" -> 170006;
                    case "is_admin" -> false;
                    default -> "incorrect";
                });
                expect(server, LocalApplicationDatabase.Mode.PREPARE, LocalApplicationDatabase.Code.IDENTITY_MISMATCH,
                        LocalApplicationDatabase.Stage.IDENTITY);
                check(server.mutations.isEmpty() && server.passwordChanges == 0 && server.runtimeConnections == 0);
            }
        });
        test("unsafe roles and memberships rejected", () -> {
            for (String field : List.of("rolsuper", "rolcreatedb", "rolcreaterole", "rolreplication", "rolbypassrls", "rolinherit", "memberships")) {
                Server server = Server.complete(false);
                server.runtime.put(field, true);
                expect(server, LocalApplicationDatabase.Mode.PREPARE, LocalApplicationDatabase.Code.UNSAFE_ROLE,
                        LocalApplicationDatabase.Stage.CATALOG);
                check(server.mutations.isEmpty() && server.passwordChanges == 0);
            }
            Server server = Server.complete(false);
            server.owner.put("rolcanlogin", true);
            expect(server, LocalApplicationDatabase.Mode.PREPARE, LocalApplicationDatabase.Code.UNSAFE_ROLE,
                    LocalApplicationDatabase.Stage.CATALOG);
            server = Server.complete(false);
            server.runtime.put("has_scram", false);
            expect(server, LocalApplicationDatabase.Mode.PREPARE, LocalApplicationDatabase.Code.UNSAFE_ROLE,
                    LocalApplicationDatabase.Stage.CATALOG);
        });
        test("database ownership collision rejected", () -> {
            Server server = Server.complete(true);
            server.database.put("owner_oid", 999L);
            expect(server, LocalApplicationDatabase.Mode.PREPARE, LocalApplicationDatabase.Code.DATABASE_COLLISION,
                    LocalApplicationDatabase.Stage.CATALOG);
            check(server.mutations.isEmpty());
        });
        test("unmarked partial resources never adopted", () -> {
            Server server = new Server();
            server.owner = role(false, false);
            expect(server, LocalApplicationDatabase.Mode.PREPARE, LocalApplicationDatabase.Code.UNMARKED_PARTIAL,
                    LocalApplicationDatabase.Stage.CATALOG);
            check(server.mutations.isEmpty());
        });
        test("empty target creates restricted resources then verifies fresh runtime login", () -> {
            Server server = new Server();
            LocalApplicationDatabase.Result result = server.run(LocalApplicationDatabase.Mode.PREPARE);
            check(result.runtimeVerified() && result.changed() && result.status().equals("PREPARED"));
            check(server.passwordChanges == 1 && server.commits == 2 && server.rollbacks == 0);
            check(server.runtimeConnections == 1 && server.adminClosed && server.runtimeClosed);
            check(server.database.get("datallowconn").equals(true));
            check(server.mutations.get(0).startsWith("CREATE ROLE " + LocalApplicationDatabase.OWNER + " NOLOGIN"));
            check(server.mutations.stream().anyMatch(sql -> sql.contains("ALLOW_CONNECTIONS false")));
            check(server.mutations.stream().anyMatch(sql -> sql.startsWith("REVOKE ALL ON DATABASE")));
            check(server.mutations.stream().noneMatch(sql -> sql.contains("synthetic-") || sql.contains("PASSWORD")));
            check(allZero(server.lastPasswordArray));
            check(Arrays.equals(RUNTIME_SECRET, "synthetic-runtime-password".toCharArray()));
        });
        test("complete unmarked resources use read-only reuse and never reset password", () -> {
            Server server = Server.complete(false);
            LocalApplicationDatabase.Result result = server.run(LocalApplicationDatabase.Mode.PREPARE);
            check(result.runtimeVerified() && !result.changed());
            check(server.mutations.isEmpty() && server.passwordChanges == 0 && server.commits == 0);
            check(server.runtimeConnections == 1);
        });
        test("password failure rolls back both newly created roles", () -> {
            Server server = new Server();
            server.passwordFailure = true;
            expect(server, LocalApplicationDatabase.Mode.PREPARE, LocalApplicationDatabase.Code.SQL_ERROR,
                    LocalApplicationDatabase.Stage.ROLES);
            check(server.owner == null && server.runtime == null && server.database == null);
            check(server.rollbacks == 1 && server.commits == 0 && server.runtimeConnections == 0);
            check(allZero(server.lastPasswordArray));
        });
        test("database creation failure preserves committed roles and permits marked retry", () -> {
            Server server = new Server();
            server.failPrefix = "CREATE DATABASE";
            expect(server, LocalApplicationDatabase.Mode.PREPARE, LocalApplicationDatabase.Code.SQL_ERROR,
                    LocalApplicationDatabase.Stage.DATABASE_CREATE);
            check(server.owner != null && server.runtime != null && server.database == null);
            check(server.commits == 1 && server.passwordChanges == 1);
            server.failPrefix = null;
            check(server.run(LocalApplicationDatabase.Mode.INSPECT).catalog().state() == LocalApplicationDatabase.State.MANAGED_PARTIAL);
            check(server.run(LocalApplicationDatabase.Mode.PREPARE).runtimeVerified());
            check(server.passwordChanges == 1);
        });
        test("runtime authentication failure never returns setup success", () -> {
            Server server = new Server();
            server.runtimeAuthenticationFailure = true;
            LocalApplicationDatabase.Failure failure = expect(server, LocalApplicationDatabase.Mode.PREPARE,
                    LocalApplicationDatabase.Code.SQL_ERROR, LocalApplicationDatabase.Stage.RUNTIME_CONNECT);
            check(failure.sqlState.equals("28P01"));
            check(server.database != null && server.owner != null && server.runtime != null);
            check(server.adminClosed);
        });
        test("runtime CREATE TEMP schema ownership and CONNECT privileges checked", () -> {
            for (String field : List.of("can_create", "can_temp", "can_create_public", "owns_objects", "can_connect")) {
                Server server = Server.complete(false);
                server.runtimeIdentity.put(field, !field.equals("can_connect"));
                expect(server, LocalApplicationDatabase.Mode.VERIFY, LocalApplicationDatabase.Code.RUNTIME_PRIVILEGES,
                        LocalApplicationDatabase.Stage.RUNTIME_VERIFY);
                check(server.mutations.isEmpty());
            }
        });
        test("runtime endpoint and account are independently verified", () -> {
            Server server = Server.complete(false);
            server.runtimeIdentity.put("username", LocalApplicationDatabase.ADMIN);
            expect(server, LocalApplicationDatabase.Mode.VERIFY, LocalApplicationDatabase.Code.RUNTIME_IDENTITY,
                    LocalApplicationDatabase.Stage.RUNTIME_VERIFY);
            check(server.mutations.isEmpty());
        });
        test("verify never provisions an empty target", () -> {
            Server server = new Server();
            expect(server, LocalApplicationDatabase.Mode.VERIFY, LocalApplicationDatabase.Code.INCOMPLETE,
                    LocalApplicationDatabase.Stage.CATALOG);
            check(server.mutations.isEmpty() && server.runtimeConnections == 0);
        });
        test("busy setup lock has no retry or mutations", () -> {
            Server server = new Server();
            server.lockAvailable = false;
            expect(server, LocalApplicationDatabase.Mode.PREPARE, LocalApplicationDatabase.Code.BUSY,
                    LocalApplicationDatabase.Stage.LOCK);
            check(server.mutations.isEmpty() && server.adminConnections == 1 && server.adminClosed);
        });
        test("Windows CRLF inspect protocol permits empty runtime secret", () -> {
            Server server = new Server();
            Invocation invocation = invoke(server, "inspect", encode(ADMIN_SECRET) + "\r\n\r\n");
            check(invocation.code == 0 && invocation.output.contains("\"state\":\"empty\""));
            check(invocation.output.contains("\"runtimeVerified\":false") && server.runtimeConnections == 0);
            check(invocation.output.lines().count() == 1);
        });
        test("invalid input and trailing data fail without opening any connection", () -> {
            for (String input : List.of("not base64\n\n", encode(ADMIN_SECRET) + "\n\nextra", "\n\n",
                    encode(ADMIN_SECRET) + "\n", "wyg=\n\n", "YQ0KYg==\n\n")) {
                Server server = new Server();
                Invocation invocation = invoke(server, "inspect", input);
                check(invocation.code == 1 && server.adminConnections == 0);
                check(invocation.output.contains("INVALID_INPUT") && invocation.output.lines().count() == 1);
            }
        });
        test("failure output excludes SQL text credentials and exception messages", () -> {
            Server server = Server.complete(false);
            server.runtimeAuthenticationFailure = true;
            Invocation invocation = invoke(server, "verify", encode(ADMIN_SECRET) + "\n" + encode(RUNTIME_SECRET) + "\n");
            check(invocation.code == 1 && invocation.output.contains("\"sqlState\":\"28P01\""));
            check(!invocation.output.contains("synthetic-") && !invocation.output.contains("private failure"));
            check(!invocation.output.contains("Exception") && invocation.output.lines().count() == 1);
            LocalApplicationDatabase.Failure malicious = new LocalApplicationDatabase.Failure(
                    LocalApplicationDatabase.Stage.ROLES, LocalApplicationDatabase.Code.SQL_ERROR, "secret\"value");
            check(malicious.sqlState.isEmpty());
        });
        test("failed privilege transaction leaves a marked closed database for retry", () -> {
            Server server = new Server();
            server.failPrefix = "GRANT CONNECT";
            expect(server, LocalApplicationDatabase.Mode.PREPARE, LocalApplicationDatabase.Code.SQL_ERROR,
                    LocalApplicationDatabase.Stage.DATABASE_PRIVILEGES);
            check(server.database != null && server.database.get("datallowconn").equals(false));
            check(server.database.get("marker").equals(LocalApplicationDatabase.MARKER + "database"));
            server.failPrefix = null;
            check(server.run(LocalApplicationDatabase.Mode.PREPARE).runtimeVerified());
            check(server.passwordChanges == 1);
        });
        test("failed database comment leaves closed unmarked resource that retry rejects", () -> {
            Server server = new Server();
            server.failPrefix = "COMMENT ON DATABASE";
            expect(server, LocalApplicationDatabase.Mode.PREPARE, LocalApplicationDatabase.Code.SQL_ERROR,
                    LocalApplicationDatabase.Stage.DATABASE_MARK);
            check(server.database != null && server.database.get("datallowconn").equals(false));
            server.failPrefix = null;
            expect(server, LocalApplicationDatabase.Mode.PREPARE, LocalApplicationDatabase.Code.UNMARKED_PARTIAL,
                    LocalApplicationDatabase.Stage.CATALOG);
            check(server.passwordChanges == 1);
        });
        test("rollback failure never enables autocommit and accidentally commits", () -> {
            Server server = new Server();
            server.passwordFailure = true;
            server.rollbackFailure = true;
            expect(server, LocalApplicationDatabase.Mode.PREPARE, LocalApplicationDatabase.Code.SQL_ERROR,
                    LocalApplicationDatabase.Stage.ROLES);
            check(server.commits == 0 && !server.autocommitEnabledAfterFailedRollback && server.adminClosed);
            check(server.owner == null && server.runtime == null);
        });
        test("successful verify is entirely read-only", () -> {
            Server server = Server.complete(false);
            LocalApplicationDatabase.Result result = server.run(LocalApplicationDatabase.Mode.VERIFY);
            check(result.status().equals("VERIFIED") && result.runtimeVerified() && !result.changed());
            check(server.adminReadOnly && server.runtimeReadOnly && server.mutations.isEmpty());
        });
        System.out.println("PASS: " + passed + " JDK-only local database helper tests; no database connections attempted.");
    }

    private interface Test { void run() throws Exception; }
    private static void test(String name, Test test) throws Exception {
        try { test.run(); passed++; }
        catch (Throwable problem) { throw new AssertionError("Failed: " + name, problem); }
    }
    private static void check(boolean condition) { if (!condition) throw new AssertionError(); }
    private static boolean allZero(char[] values) {
        if (values == null) return false;
        for (char value : values) if (value != 0) return false;
        return true;
    }
    private static LocalApplicationDatabase.Failure expect(Server server, LocalApplicationDatabase.Mode mode,
            LocalApplicationDatabase.Code code, LocalApplicationDatabase.Stage stage) throws Exception {
        try { server.run(mode); }
        catch (LocalApplicationDatabase.Failure failure) {
            check(failure.code == code && failure.stage == stage);
            return failure;
        }
        throw new AssertionError("Expected sanitized failure: " + code);
    }
    private record Invocation(int code, String output) { }
    private static Invocation invoke(Server server, String mode, String input) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        int code = LocalApplicationDatabase.invoke(new String[] {mode},
                new ByteArrayInputStream(input.getBytes(StandardCharsets.UTF_8)),
                new PrintStream(bytes, true, StandardCharsets.UTF_8), server::open, server::changePassword);
        return new Invocation(code, bytes.toString(StandardCharsets.UTF_8));
    }
    private static String encode(char[] secret) {
        return Base64.getEncoder().encodeToString(new String(secret).getBytes(StandardCharsets.UTF_8));
    }
    private static Map<String, Object> row(Object... pairs) {
        Map<String, Object> result = new LinkedHashMap<>();
        for (int index = 0; index < pairs.length; index += 2) result.put((String) pairs[index], pairs[index + 1]);
        return result;
    }
    private static Map<String, Object> role(boolean runtime, boolean marked) {
        return row("oid", runtime ? 101L : 100L,
                "rolname", runtime ? LocalApplicationDatabase.RUNTIME : LocalApplicationDatabase.OWNER,
                "rolcanlogin", runtime, "rolsuper", false, "rolcreatedb", false, "rolcreaterole", false,
                "rolreplication", false, "rolbypassrls", false, "rolinherit", false, "memberships", false,
                "has_scram", runtime, "marker", marked ? LocalApplicationDatabase.MARKER + (runtime ? "runtime" : "owner") : null);
    }
    private static Map<String, Object> database(boolean marked, boolean allow) {
        return row("oid", 200L, "owner_oid", 100L, "owner_name", LocalApplicationDatabase.OWNER,
                "datistemplate", false, "datallowconn", allow, "encoding", "UTF8",
                "marker", marked ? LocalApplicationDatabase.MARKER + "database" : null);
    }
    @SuppressWarnings("unchecked")
    private static <T> T proxy(Class<T> type, InvocationHandler handler) {
        return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, handler);
    }

    /** Transaction-aware fake catalog driven by the helper's actual JDBC operations. */
    private static final class Server {
        Map<String, Object> owner;
        Map<String, Object> runtime;
        Map<String, Object> database;
        final Map<String, Object> identity = row("username", LocalApplicationDatabase.ADMIN, "database_name", "postgres",
                "address", "127.0.0.1", "port", 55434, "system_id", LocalApplicationDatabase.SYSTEM_ID,
                "version_number", 180006, "is_admin", true);
        final Map<String, Object> runtimeIdentity = row("username", LocalApplicationDatabase.RUNTIME,
                "database_name", LocalApplicationDatabase.DATABASE, "address", "127.0.0.1", "port", 55434,
                "version_number", 180006, "can_connect", true, "can_create", false, "can_temp", false,
                "can_create_public", false, "owns_objects", false);
        final List<String> mutations = new ArrayList<>();
        int passwordChanges;
        int commits;
        int rollbacks;
        int adminConnections;
        int runtimeConnections;
        boolean lockAvailable = true;
        boolean passwordFailure;
        boolean runtimeAuthenticationFailure;
        boolean rollbackFailure;
        boolean autocommitEnabledAfterFailedRollback;
        boolean adminClosed;
        boolean runtimeClosed;
        boolean adminReadOnly;
        boolean runtimeReadOnly;
        String failPrefix;
        char[] lastPasswordArray;

        static Server complete(boolean marked) {
            Server server = new Server();
            server.owner = role(false, marked);
            server.runtime = role(true, marked);
            server.database = database(marked, true);
            return server;
        }
        LocalApplicationDatabase.Result run(LocalApplicationDatabase.Mode mode) throws LocalApplicationDatabase.Failure {
            return new LocalApplicationDatabase.Engine(this::open, this::changePassword).run(mode, ADMIN_SECRET, RUNTIME_SECRET);
        }
        Connection open(String url, String user, char[] password) throws SQLException {
            boolean admin = user.equals(LocalApplicationDatabase.ADMIN);
            if (admin) {
                check(url.equals(LocalApplicationDatabase.ADMIN_URL) && Arrays.equals(password, ADMIN_SECRET));
                adminConnections++;
            } else {
                check(user.equals(LocalApplicationDatabase.RUNTIME) && url.equals(LocalApplicationDatabase.RUNTIME_URL));
                runtimeConnections++;
                if (runtimeAuthenticationFailure) throw new SQLException("private failure synthetic-runtime-password", "28P01");
                check(database != null && database.get("datallowconn").equals(true));
            }
            return new FakeConnection(admin).connection;
        }
        void changePassword(Connection connection, String user, char[] password) throws SQLException {
            check(user.equals(LocalApplicationDatabase.RUNTIME) && runtime != null);
            check(Arrays.equals(password, RUNTIME_SECRET));
            passwordChanges++;
            lastPasswordArray = password;
            if (passwordFailure) throw new SQLException("private failure synthetic-runtime-password", "XX000");
            runtime.put("has_scram", true);
        }

        private final class FakeConnection {
            final boolean admin;
            final Connection connection;
            boolean autocommit = true;
            boolean closed;
            boolean failedRollback;
            Map<String, Object> ownerBefore;
            Map<String, Object> runtimeBefore;
            Map<String, Object> databaseBefore;
            FakeConnection(boolean admin) {
                this.admin = admin;
                connection = proxy(Connection.class, (self, method, args) -> {
                    return switch (method.getName()) {
                        case "createStatement" -> statement(null);
                        case "prepareStatement" -> statement((String) args[0]);
                        case "setReadOnly" -> {
                            if (admin) adminReadOnly = (boolean) args[0]; else runtimeReadOnly = (boolean) args[0];
                            yield null;
                        }
                        case "setAutoCommit" -> {
                            boolean next = (boolean) args[0];
                            if (!next && autocommit) {
                                ownerBefore = copy(owner); runtimeBefore = copy(runtime); databaseBefore = copy(database);
                            }
                            if (next && failedRollback) autocommitEnabledAfterFailedRollback = true;
                            autocommit = next;
                            yield null;
                        }
                        case "getAutoCommit" -> autocommit;
                        case "commit" -> {
                            check(admin && !autocommit);
                            commits++;
                            ownerBefore = copy(owner); runtimeBefore = copy(runtime); databaseBefore = copy(database);
                            yield null;
                        }
                        case "rollback" -> {
                            rollbacks++;
                            if (rollbackFailure) { failedRollback = true; throw new SQLException("private failure", "08006"); }
                            restore();
                            yield null;
                        }
                        case "close" -> {
                            if (!closed && !autocommit && admin) restore();
                            closed = true;
                            if (admin) adminClosed = true; else runtimeClosed = true;
                            yield null;
                        }
                        case "isClosed" -> closed;
                        default -> throw new AssertionError("Unexpected Connection method: " + method.getName());
                    };
                });
            }
            void restore() { owner = copy(ownerBefore); runtime = copy(runtimeBefore); database = copy(databaseBefore); }
            Object statement(String prepared) {
                Map<Integer, String> parameters = new LinkedHashMap<>();
                Class<?> type = prepared == null ? Statement.class : PreparedStatement.class;
                return Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, (self, method, args) -> {
                    return switch (method.getName()) {
                        case "setString" -> { parameters.put((Integer) args[0], (String) args[1]); yield null; }
                        case "executeQuery" -> query(prepared == null ? (String) args[0] : prepared, parameters);
                        case "execute" -> { check(admin); mutate((String) args[0]); yield false; }
                        case "close" -> null;
                        default -> throw new AssertionError("Unexpected Statement method: " + method.getName());
                    };
                });
            }
            ResultSet query(String sql, Map<Integer, String> parameters) {
                List<Map<String, Object>> rows = new ArrayList<>();
                if (sql.equals(LocalApplicationDatabase.IDENTITY_SQL)) { check(admin); rows.add(identity); }
                else if (sql.startsWith("SELECT pg_try_advisory_lock(")) { check(admin); rows.add(row("acquired", lockAvailable)); }
                else if (sql.equals(LocalApplicationDatabase.ROLES_SQL)) {
                    check(admin && parameters.get(1).equals(LocalApplicationDatabase.OWNER)
                            && parameters.get(2).equals(LocalApplicationDatabase.RUNTIME));
                    if (owner != null) rows.add(owner);
                    if (runtime != null) rows.add(runtime);
                } else if (sql.equals(LocalApplicationDatabase.DATABASE_SQL)) {
                    check(admin && parameters.get(1).equals(LocalApplicationDatabase.DATABASE));
                    if (database != null) rows.add(database);
                } else if (sql.equals(LocalApplicationDatabase.RUNTIME_SQL)) {
                    check(!admin && runtimeReadOnly && !autocommit);
                    rows.add(runtimeIdentity);
                } else throw new AssertionError("Unexpected SQL query");
                int[] position = {-1};
                return proxy(ResultSet.class, (self, method, args) -> {
                    return switch (method.getName()) {
                        case "next" -> ++position[0] < rows.size();
                        case "getString", "getBoolean", "getInt", "getLong" -> {
                            check(position[0] >= 0 && position[0] < rows.size());
                            Map<String, Object> selected = rows.get(position[0]);
                            check(selected.containsKey((String) args[0]));
                            Object value = selected.get((String) args[0]);
                            yield switch (method.getName()) {
                                case "getInt" -> ((Number) value).intValue();
                                case "getLong" -> ((Number) value).longValue();
                                default -> value;
                            };
                        }
                        case "close" -> null;
                        default -> throw new AssertionError("Unexpected ResultSet method: " + method.getName());
                    };
                });
            }
            void mutate(String sql) throws SQLException {
                mutations.add(sql);
                if (failPrefix != null && sql.startsWith(failPrefix)) throw new SQLException("private failure", "XX000");
                if (sql.startsWith("CREATE ROLE " + LocalApplicationDatabase.OWNER + " ")) {
                    check(!autocommit && owner == null);
                    owner = role(false, false);
                } else if (sql.startsWith("CREATE ROLE " + LocalApplicationDatabase.RUNTIME + " ")) {
                    check(!autocommit && runtime == null);
                    runtime = role(true, false); runtime.put("has_scram", false);
                } else if (sql.startsWith("COMMENT ON ROLE " + LocalApplicationDatabase.OWNER + " ")) {
                    owner.put("marker", LocalApplicationDatabase.MARKER + "owner");
                } else if (sql.startsWith("COMMENT ON ROLE " + LocalApplicationDatabase.RUNTIME + " ")) {
                    runtime.put("marker", LocalApplicationDatabase.MARKER + "runtime");
                } else if (sql.startsWith("CREATE DATABASE ")) {
                    check(autocommit && database == null && owner != null && runtime != null);
                    database = database(false, false);
                } else if (sql.startsWith("COMMENT ON DATABASE ")) {
                    database.put("marker", LocalApplicationDatabase.MARKER + "database");
                } else if (sql.startsWith("REVOKE ALL ON DATABASE ") || sql.startsWith("GRANT CONNECT ON DATABASE ")) {
                    check(!autocommit && database != null);
                } else if (sql.startsWith("ALTER DATABASE ")) {
                    check(!autocommit && database != null && sql.endsWith(" ALLOW_CONNECTIONS true"));
                    database.put("datallowconn", true);
                } else throw new AssertionError("Unexpected SQL mutation");
            }
        }
        private static Map<String, Object> copy(Map<String, Object> source) {
            return source == null ? null : new LinkedHashMap<>(source);
        }
    }
}
