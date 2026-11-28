package com.kitehybrid.platform.support;

import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import static org.junit.jupiter.api.Assertions.*;

class NativePaperDatabaseIdentityHTest {
    static final NativePaperDatabaseIdentityH.Expected EXPECTED=new NativePaperDatabaseIdentityH.Expected(
            "7713151317417665229","C:/private/fixture/data","paper_fixture_1460h","paper_fixture_admin",55437,"DISPOSABLE-PAPER-14.60H-01");
    static Map<String,Object> valid() {
        var values=new HashMap<String,Object>();values.put("system_identifier",EXPECTED.systemId());values.put("data_directory",EXPECTED.dataDirectory());
        values.put("version","180006");values.put("database",EXPECTED.database());values.put("username",EXPECTED.role());values.put("port",55437);
        values.put("address","127.0.0.1");values.put("recovery",false);values.put("fsync","on");values.put("synchronous_commit","on");
        values.put("data_checksums","on");values.put("marker",EXPECTED.marker());return values;
    }
    @Test void exactIdentityPassesIncludingWindowsPathSeparators() {
        var values=valid();values.put("data_directory","C:\\private\\fixture\\data");
        assertDoesNotThrow(()->NativePaperDatabaseIdentityH.require(values,EXPECTED));
    }
    @ParameterizedTest @CsvSource({"system_identifier,SYSTEM_ID","data_directory,DATA_DIRECTORY","version,VERSION","database,DATABASE",
            "username,ROLE","port,PORT","address,ADDRESS","recovery,RECOVERY","fsync,FSYNC","synchronous_commit,SYNCHRONOUS_COMMIT",
            "data_checksums,CHECKSUM","marker,MARKER"})
    void missingOrWrongFieldsFailWithExactSanitizedCode(String field,String code) {
        var values=valid();values.remove(field);
        assertEquals("PAPER_FIXTURE_IDENTITY_"+code,assertThrows(IllegalStateException.class,()->NativePaperDatabaseIdentityH.require(values,EXPECTED)).getMessage());
        values.put(field,"untrusted-value-never-echoed");
        assertEquals("PAPER_FIXTURE_IDENTITY_"+code,assertThrows(IllegalStateException.class,()->NativePaperDatabaseIdentityH.require(values,EXPECTED)).getMessage());
    }
    @Test void maskedAndNonLoopbackAddressesAreNotSilentlyAccepted() {
        for(String address:List.of("127.0.0.1/32","127.0.0.1/8","192.0.2.1","::1")) {
            var values=valid();values.put("address",address);
            assertEquals("PAPER_FIXTURE_IDENTITY_ADDRESS",assertThrows(IllegalStateException.class,()->NativePaperDatabaseIdentityH.require(values,EXPECTED)).getMessage());
        }
    }
    @Test void operationalSystemIdentityCannotBecomeAnExpectedFixture() {
        assertThrows(IllegalArgumentException.class,()->new NativePaperDatabaseIdentityH.Expected("7703302551191064340","C:/private/fixture/data",
                "paper_fixture_1460h","paper_fixture_admin",55437,null));
    }
    @Test void allMismatchesAreReportedWithoutUntrustedValues() {
        var values=valid(); values.put("version","bad-secret-value"); values.put("address","127.0.0.1/32"); values.remove("marker");
        var message=assertThrows(IllegalStateException.class,()->NativePaperDatabaseIdentityH.require(values,EXPECTED)).getMessage();
        assertEquals("PAPER_FIXTURE_IDENTITY_VERSION,ADDRESS,MARKER",message);
    }
    @Test void priorDisposableIdentityCannotBecomeAnExpectedFixture() {
        assertThrows(IllegalArgumentException.class,()->new NativePaperDatabaseIdentityH.Expected("7713151317417665228","C:/private/fixture/data",
                "paper_fixture_1460h","paper_fixture_admin",55437,null));
    }}
