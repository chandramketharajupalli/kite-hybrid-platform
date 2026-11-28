package com.kitehybrid.platform.support;

import java.util.Map;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Test infrastructure only. Returns finite mismatch codes without raw values or credentials. */
public final class NativePaperDatabaseIdentityH {
    private NativePaperDatabaseIdentityH() { }
    public enum Mismatch { SYSTEM_ID, DATA_DIRECTORY, VERSION, DATABASE, ROLE, PORT, ADDRESS,
        RECOVERY, FSYNC, SYNCHRONOUS_COMMIT, CHECKSUM, MARKER }
    public record Expected(String systemId, String dataDirectory, String database, String role, int port, String marker) {
        public Expected {
            if(systemId==null || !systemId.matches("[0-9]{15,20}") || ("7703302551191064340".equals(systemId) || "7713151317417665228".equals(systemId))
                    || port!=55437 || dataDirectory==null || database==null || role==null)
                throw new IllegalArgumentException("Explicit disposable identity required");
        }
    }
    public static void require(Map<String,Object> actual, Expected expected) {
        var mismatches = new ArrayList<Mismatch>();
        mismatch(mismatches,Objects.equals(expected.systemId(),actual.get("system_identifier")),Mismatch.SYSTEM_ID);
        Object directory=actual.get("data_directory");
        mismatch(mismatches,directory instanceof String path && expected.dataDirectory().equals(path.replace('\\','/')),Mismatch.DATA_DIRECTORY);
        mismatch(mismatches,"180006".equals(actual.get("version")),Mismatch.VERSION);
        mismatch(mismatches,expected.database().equals(actual.get("database")),Mismatch.DATABASE);
        mismatch(mismatches,expected.role().equals(actual.get("username")),Mismatch.ROLE);
        mismatch(mismatches,Integer.valueOf(expected.port()).equals(actual.get("port")),Mismatch.PORT);
        // Query uses host(inet_server_addr()); accepting arbitrary network masks would weaken the gate.
        mismatch(mismatches,"127.0.0.1".equals(actual.get("address")),Mismatch.ADDRESS);
        mismatch(mismatches,Boolean.FALSE.equals(actual.get("recovery")),Mismatch.RECOVERY);
        mismatch(mismatches,"on".equals(actual.get("fsync")),Mismatch.FSYNC);
        mismatch(mismatches,"on".equals(actual.get("synchronous_commit")),Mismatch.SYNCHRONOUS_COMMIT);
        mismatch(mismatches,"on".equals(actual.get("data_checksums")),Mismatch.CHECKSUM);
        if(expected.marker()!=null) mismatch(mismatches,expected.marker().equals(actual.get("marker")),Mismatch.MARKER);
        if (!mismatches.isEmpty()) throw new IllegalStateException("PAPER_FIXTURE_IDENTITY_" + String.join(",", mismatches.stream().map(Enum::name).toList()));
    }
    private static void mismatch(List<Mismatch> mismatches, boolean matches, Mismatch reason) {
        if (!matches) mismatches.add(reason);
    }
}
