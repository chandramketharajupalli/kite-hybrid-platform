package com.kitehybrid.platform.support;

import java.util.Map;
import java.util.Objects;

/** Test infrastructure only. Returns finite mismatch codes without raw values or credentials. */
public final class NativePaperDatabaseIdentity {
    private NativePaperDatabaseIdentity() { }
    public enum Mismatch { SYSTEM_ID, DATA_DIRECTORY, VERSION, DATABASE, ROLE, PORT, ADDRESS,
        RECOVERY, FSYNC, SYNCHRONOUS_COMMIT, CHECKSUM, MARKER }
    public record Expected(String systemId, String dataDirectory, String database, String role, int port, String marker) {
        public Expected {
            if(systemId==null || !systemId.matches("[0-9]{15,20}") || "7703302551191064340".equals(systemId)
                    || port!=55436 || dataDirectory==null || database==null || role==null)
                throw new IllegalArgumentException("Explicit disposable identity required");
        }
    }
    public static void require(Map<String,Object> actual, Expected expected) {
        mismatch(Objects.equals(expected.systemId(),actual.get("system_identifier")),Mismatch.SYSTEM_ID);
        Object directory=actual.get("data_directory");
        mismatch(directory instanceof String path && expected.dataDirectory().equals(path.replace('\\','/')),Mismatch.DATA_DIRECTORY);
        mismatch("180006".equals(actual.get("version")),Mismatch.VERSION);
        mismatch(expected.database().equals(actual.get("database")),Mismatch.DATABASE);
        mismatch(expected.role().equals(actual.get("username")),Mismatch.ROLE);
        mismatch(Integer.valueOf(expected.port()).equals(actual.get("port")),Mismatch.PORT);
        // Query uses host(inet_server_addr()); accepting arbitrary network masks would weaken the gate.
        mismatch("127.0.0.1".equals(actual.get("address")),Mismatch.ADDRESS);
        mismatch(Boolean.FALSE.equals(actual.get("recovery")),Mismatch.RECOVERY);
        mismatch("on".equals(actual.get("fsync")),Mismatch.FSYNC);
        mismatch("on".equals(actual.get("synchronous_commit")),Mismatch.SYNCHRONOUS_COMMIT);
        mismatch("on".equals(actual.get("data_checksums")),Mismatch.CHECKSUM);
        if(expected.marker()!=null) mismatch(expected.marker().equals(actual.get("marker")),Mismatch.MARKER);
    }
    private static void mismatch(boolean matches, Mismatch reason) {
        if(!matches) throw new IllegalStateException("PAPER_FIXTURE_IDENTITY_"+reason.name());
    }
}
