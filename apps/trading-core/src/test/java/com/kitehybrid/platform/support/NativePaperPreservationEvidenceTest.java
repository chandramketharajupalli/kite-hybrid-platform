package com.kitehybrid.platform.support;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class NativePaperPreservationEvidenceTest {
    @TempDir Path directory;
    private static final Map<String,String> SNAPSHOT = Map.of("service.5432", "RUNNING", "cluster.55434", "STOPPED");

    @Test void successPersistsSeparateFingerprintedObservationsAndComparison() throws Exception {
        NativePaperPreservationEvidence.execute(directory, () -> SNAPSHOT, () -> {});
        assertEquals("MATCH\n", Files.readString(directory.resolve("protected-comparison.txt")));
        assertEquals(64, Files.readString(directory.resolve("protected-before.txt.sha256")).trim().length());
        assertTrue(Files.exists(directory.resolve("protected-after.txt.sha256")));
    }
    @Test void failedOperationStillPersistsAfterSnapshotAndPreservesOriginalFailure() throws Exception {
        var error = assertThrows(IllegalStateException.class, () -> NativePaperPreservationEvidence.execute(directory,
                () -> SNAPSHOT, () -> { throw new IllegalStateException("operation"); }));
        assertEquals("operation", error.getMessage());
        assertEquals("MATCH\n", Files.readString(directory.resolve("protected-comparison.txt")));
    }
    @Test void changedOrUnavailableAfterSnapshotFailsClosed() throws Exception {
        var count = new AtomicInteger();
        assertThrows(IllegalStateException.class, () -> NativePaperPreservationEvidence.execute(directory,
                () -> count.getAndIncrement() == 0 ? SNAPSHOT : Map.of("service.5432", "STOPPED"), () -> {}));
        assertEquals("MISMATCH\n", Files.readString(directory.resolve("protected-comparison.txt")));
    }
    @Test void unavailableBeforePreventsOperation() {
        var ran = new AtomicInteger();
        assertThrows(IllegalStateException.class, () -> NativePaperPreservationEvidence.execute(directory,
                () -> Map.of("service.5432", "UNKNOWN"), ran::incrementAndGet));
        assertEquals(0, ran.get());
    }
    @Test void unavailableAfterIsRecordedAndDoesNotHideOperationFailure() throws Exception {
        var count = new AtomicInteger();
        var error = assertThrows(IllegalStateException.class, () -> NativePaperPreservationEvidence.execute(directory,
                () -> count.getAndIncrement() == 0 ? SNAPSHOT : Map.of(), () -> { throw new IllegalStateException("operation"); }));
        assertEquals("operation", error.getMessage());
        assertEquals(1, error.getSuppressed().length);
        assertEquals("UNAVAILABLE\n", Files.readString(directory.resolve("protected-comparison.txt")));
    }
}
