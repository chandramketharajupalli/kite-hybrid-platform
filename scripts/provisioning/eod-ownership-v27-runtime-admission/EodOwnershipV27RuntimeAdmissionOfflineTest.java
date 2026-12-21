import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Exercises the admission's actual password, HBA, and JDBC transaction gates without a database. */
class EodOwnershipV27RuntimeAdmissionOfflineTest {
    private static final String EXPECTED_HBA = """
            host postgres eod_ownership_v27_bootstrap 127.0.0.1/32 scram-sha-256
            host eod_ownership_v27_baseline eod_ownership_v27_bootstrap 127.0.0.1/32 scram-sha-256
            host eod_ownership_v27_baseline eod_ownership_v27_producer 127.0.0.1/32 scram-sha-256
            host eod_ownership_v27_baseline eod_ownership_v27_reader 127.0.0.1/32 scram-sha-256
            host all all 0.0.0.0/0 reject
            host all all ::/0 reject
            """;

    public static void main(String[] args) throws Exception {
        require(args.length == 1);
        var window = Files.createTempDirectory(Path.of(args[0]).toAbsolutePath(), "v27-admission-hba-");
        Path hba = window.resolve("pg_hba.runtime-admission.conf");
        try {
            write(hba, EXPECTED_HBA);
            var sealed = EodOwnershipV27RuntimeAdmissionOwner55446.AdmissionHba.open(hba);
            sealed.verify();
            activeRules(sealed);
            for (var invalid : List.of(EXPECTED_HBA.replace("127.0.0.1/32", "127.0.0.0/24"),
                    EXPECTED_HBA.replace("scram-sha-256", "trust"),
                    EXPECTED_HBA.replace("host all all ::/0 reject\n", ""),
                    EXPECTED_HBA + "host all all 127.0.0.1/32 scram-sha-256\n")) {
                write(hba, invalid);
                try {
                    EodOwnershipV27RuntimeAdmissionOwner55446.AdmissionHba.open(hba);
                    throw new AssertionError("Unexpected HBA acceptance");
                } catch (SQLException expected) {
                    // Fixed failure with no native or JDBC activity.
                }
            }
        } finally {
            Files.deleteIfExists(hba);
            Files.delete(window);
        }

        credentials();
        transaction();
        System.out.println("EOD_OWNERSHIP_V27_ADMISSION_JAVA_OFFLINE_TESTS_PASSED Cases=20 StartupAttempts=0");
    }

    private static void activeRules(EodOwnershipV27RuntimeAdmissionOwner55446.AdmissionHba sealed) throws Exception {
        var rows = new ArrayList<Object[]>();
        for (var text : EXPECTED_HBA.lines().toList()) {
            var fields = text.split(" ");
            var network = fields[3].split("/");
            String mask = fields[3].startsWith("127.") ? "255.255.255.255" : network[0];
            int line = rows.size() + 1;
            rows.add(new Object[] {line, sealed.serverPath(), line, fields[0], fields[1], fields[2],
                    network[0], mask, fields[4], 0, null});
        }
        sealed.verifyActiveRules(ruleConnection(rows));
        var extra = new ArrayList<>(rows);
        extra.add(rows.getLast());
        rejectRules(sealed, extra);
        var wrongPath = new ArrayList<>(rows);
        wrongPath.set(0, rows.getFirst().clone());
        wrongPath.getFirst()[1] += ".wrong";
        rejectRules(sealed, wrongPath);
        var wrongRole = new ArrayList<>(rows);
        wrongRole.set(2, rows.get(2).clone());
        wrongRole.get(2)[5] = "all";
        rejectRules(sealed, wrongRole);
    }

    private static void rejectRules(EodOwnershipV27RuntimeAdmissionOwner55446.AdmissionHba sealed,
                                    List<Object[]> rows) throws Exception {
        try {
            sealed.verifyActiveRules(ruleConnection(rows));
            throw new AssertionError("Unexpected active HBA acceptance");
        } catch (SQLException expected) {
            // Active server evidence did not match the sealed scope.
        }
    }

    private static Connection ruleConnection(List<Object[]> rows) {
        return Connection.class.cast(Proxy.newProxyInstance(Connection.class.getClassLoader(),
                new Class<?>[] {Connection.class}, (connection, operation, parameters) -> {
                    require(operation.getName().equals("createStatement"));
                    return Statement.class.cast(Proxy.newProxyInstance(Statement.class.getClassLoader(),
                            new Class<?>[] {Statement.class}, (statement, method, args) -> switch (method.getName()) {
                                case "close", "setQueryTimeout" -> null;
                                case "executeQuery" -> {
                                    require(((String) args[0]).contains("pg_catalog.pg_hba_file_rules"));
                                    yield resultSet(rows);
                                }
                                default -> throw new AssertionError("Unexpected HBA statement operation");
                            }));
                }));
    }

    private static ResultSet resultSet(List<Object[]> rows) {
        int[] cursor = {-1};
        return ResultSet.class.cast(Proxy.newProxyInstance(ResultSet.class.getClassLoader(),
                new Class<?>[] {ResultSet.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "close" -> null;
                    case "next" -> ++cursor[0] < rows.size();
                    case "getInt", "getString" -> rows.get(cursor[0])[(Integer) args[0] - 1];
                    default -> throw new AssertionError("Unexpected HBA row operation");
                }));
    }

    private static void credentials() throws Exception {
        var success = inputs("admin", "producer", "producer", "reader", "reader");
        try (var accepted = EodOwnershipV27RuntimeAdmissionOwner55446.readCredentials(sequence(success))) {
            require(accepted.administrator() == success.get(0) && accepted.producer() == success.get(1)
                    && accepted.reader() == success.get(3));
            require(scrubbed(success.get(2)) && scrubbed(success.get(4)));
        }
        require(success.stream().allMatch(EodOwnershipV27RuntimeAdmissionOfflineTest::scrubbed));
        reject("ADMIN_MISSING", List.of());
        reject("ADMIN_LENGTH_INVALID", List.of(new char[19]));
        reject("PRODUCER_MATCHES_ADMIN", inputs("admin", "admin", "admin"));
        reject("PRODUCER_CONFIRMATION_MISMATCH", inputs("admin", "producer", "reader"));
        reject("READER_CONFIRMATION_MISMATCH", inputs("admin", "producer", "producer", "reader", "admin"));
        reject("READER_MATCHES_ADMIN", inputs("admin", "producer", "producer", "admin", "admin"));
        reject("READER_MATCHES_PRODUCER", inputs("admin", "producer", "producer", "producer", "producer"));
    }

    private static void reject(String code, List<char[]> values) throws Exception {
        try {
            EodOwnershipV27RuntimeAdmissionOwner55446.readCredentials(sequence(values));
            throw new AssertionError("Unexpected password acceptance");
        } catch (EodOwnershipV27RuntimeAdmissionOwner55446.CredentialFailure failure) {
            require(failure.getMessage().equals(code));
            require(values.stream().allMatch(EodOwnershipV27RuntimeAdmissionOfflineTest::scrubbed));
        }
    }

    private static EodOwnershipV27RuntimeAdmissionOwner55446.PasswordReader sequence(List<char[]> values) {
        var console = new ArrayDeque<>(values);
        return ignored -> console.pollFirst();
    }

    private static List<char[]> inputs(String... labels) {
        return Arrays.stream(labels).map(label -> label.repeat(20 / label.length() + 1).toCharArray()).toList();
    }

    private static boolean scrubbed(char[] value) {
        return Arrays.equals(value, new char[value.length]);
    }

    private static void transaction() throws Exception {
        var accepted = new MockJdbc(false);
        var acceptedConnection = accepted.connection();
        require("fingerprint".equals(EodOwnershipV27RuntimeAdmissionOwner55446.inAdmissionTransaction(acceptedConnection,
                () -> changePair(acceptedConnection))));
        require(accepted.events.equals(List.of("begin", "producer", "reader", "commit")));

        var secondRoleDenied = new MockJdbc(true);
        var deniedConnection = secondRoleDenied.connection();
        try {
            EodOwnershipV27RuntimeAdmissionOwner55446.inAdmissionTransaction(deniedConnection,
                    () -> changePair(deniedConnection));
            throw new AssertionError("Expected reader update failure");
        } catch (SQLException expected) {
            require(secondRoleDenied.events.equals(List.of("begin", "producer", "reader", "rollback")));
        }

        var catalogMismatch = new MockJdbc(false);
        var mismatchConnection = catalogMismatch.connection();
        try {
            EodOwnershipV27RuntimeAdmissionOwner55446.inAdmissionTransaction(mismatchConnection, () -> {
                changePair(mismatchConnection);
                throw new SQLException("MOCK_POST_CHECK_MISMATCH");
            });
            throw new AssertionError("Expected post-check failure");
        } catch (SQLException expected) {
            require(catalogMismatch.events.equals(List.of("begin", "producer", "reader", "rollback")));
        }
    }

    private static String changePair(Connection connection) throws SQLException {
        var values = inputs("producer", "reader");
        try {
            EodOwnershipV27RuntimeAdmissionOwner55446.alterLogins(connection, values.get(0), values.get(1));
        } finally {
            values.forEach(value -> Arrays.fill(value, '\0'));
        }
        return "fingerprint";
    }

    private static final class MockJdbc {
        private final List<String> events = new ArrayList<>();
        private final boolean rejectReader;
        private boolean autoCommit = true;

        MockJdbc(boolean rejectReader) { this.rejectReader = rejectReader; }

        Connection connection() {
            return Connection.class.cast(Proxy.newProxyInstance(Connection.class.getClassLoader(),
                    new Class<?>[] {Connection.class}, (proxy, method, args) -> switch (method.getName()) {
                        case "getAutoCommit" -> autoCommit;
                        case "isReadOnly" -> false;
                        case "setAutoCommit" -> {
                            require(autoCommit && Boolean.FALSE.equals(args[0]));
                            autoCommit = false;
                            events.add("begin");
                            yield null;
                        }
                        case "commit", "rollback" -> {
                            require(!autoCommit);
                            events.add(method.getName());
                            yield null;
                        }
                        case "createStatement" -> statement();
                        default -> throw new AssertionError("Unexpected connection operation");
                    }));
        }

        private Statement statement() {
            return Statement.class.cast(Proxy.newProxyInstance(Statement.class.getClassLoader(),
                    new Class<?>[] {Statement.class}, (proxy, method, args) -> switch (method.getName()) {
                        case "close", "setQueryTimeout" -> null;
                        case "execute" -> {
                            require(!autoCommit);
                            String sql = (String) args[0];
                            if (sql.matches("ALTER ROLE eod_ownership_v27_producer LOGIN PASSWORD 'SCRAM-SHA-256\\$[^']+'")) {
                                events.add("producer");
                            } else if (sql.matches("ALTER ROLE eod_ownership_v27_reader LOGIN PASSWORD 'SCRAM-SHA-256\\$[^']+'")) {
                                events.add("reader");
                                if (rejectReader) throw new SQLException("MOCK_SECOND_ROLE_DENIED");
                            } else {
                                throw new AssertionError("Unexpected SQL shape");
                            }
                            yield false;
                        }
                        default -> throw new AssertionError("Unexpected statement operation");
                    }));
        }
    }

    private static void write(Path path, String value) throws Exception {
        Files.writeString(path, value, StandardCharsets.UTF_8);
    }

    private static void require(boolean condition) {
        if (!condition) throw new AssertionError("Offline admission check failed");
    }
}
