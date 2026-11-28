package com.kitehybrid.platform.support;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class NativePaperHarnessPlanTest {
    @TempDir Path directory;
    static final class Fake implements NativePaperHarnessPlan.Operations {
        final List<String> calls = new ArrayList<>(); String fail = ""; boolean identity = true;
        void invoke(String step) { calls.add(step); if (fail.equals(step)) throw new IllegalStateException(step); }
        public Map<String,String> protectedSnapshot() { invoke("snapshot"); return Map.of("cluster.55434", "STOPPED", "service.5432", "RUNNING"); }
        public void createTemporaryCredential() { invoke("credential"); }
        public void initialize(Duration deadline) { assertEquals(Duration.ofSeconds(120),deadline); invoke("init"); }
        public void removeTemporaryCredential() { invoke("remove"); }
        public void start(Duration deadline) { assertEquals(Duration.ofSeconds(60),deadline); invoke("start"); }
        public void runTests(Duration deadline) { assertEquals(Duration.ofMinutes(20),deadline); invoke("tests"); }
        public boolean exactOwnedServerIdentity() { calls.add("identity"); return identity; }
        public void stop(Duration deadline) { assertEquals(Duration.ofSeconds(60),deadline); invoke("stop"); }
        public void verifyStopped() { invoke("verify"); }
    }
    @Test void successfulSequenceRemovesCredentialAndRecordsBothSnapshots() throws Exception {
        var op=new Fake(); NativePaperHarnessPlan.execute(directory,op);
        assertEquals(List.of("snapshot","credential","init","remove","start","identity","tests","identity","stop","verify","snapshot"),op.calls);
        assertEquals("MATCH\n",Files.readString(directory.resolve("protected-comparison.txt")));
    }
    @Test void initFailureRemovesCredentialWithoutStartingAndStillSnapshots() throws Exception {
        var op=new Fake();op.fail="init";
        assertThrows(IllegalStateException.class,()->NativePaperHarnessPlan.execute(directory,op));
        assertEquals(List.of("snapshot","credential","init","remove","snapshot"),op.calls);
        assertEquals("MATCH\n",Files.readString(directory.resolve("protected-comparison.txt")));
    }
    @Test void testFailureStillStopsOnceAfterVerifiedIdentity() throws Exception {
        var op=new Fake();op.fail="tests";
        assertThrows(IllegalStateException.class,()->NativePaperHarnessPlan.execute(directory,op));
        assertEquals(1,Collections.frequency(op.calls,"stop"));assertEquals("snapshot",op.calls.getLast());
        assertEquals("MATCH\n",Files.readString(directory.resolve("protected-comparison.txt")));
    }
    @Test void uncertainIdentityNeverStopsAGuessedProcess() throws Exception {
        var op=new Fake();op.identity=false;
        var failure=assertThrows(IllegalStateException.class,()->NativePaperHarnessPlan.execute(directory,op));
        assertEquals("PAPER_SERVER_IDENTITY_UNAVAILABLE",failure.getMessage());
        assertFalse(op.calls.contains("stop"));assertEquals("snapshot",op.calls.getLast());
    }
    @Test void startFailureAttemptsOnlyIdentityVerifiedShutdown() throws Exception {
        var op=new Fake();op.fail="start";
        assertThrows(IllegalStateException.class,()->NativePaperHarnessPlan.execute(directory,op));
        assertEquals(1,Collections.frequency(op.calls,"stop"));assertEquals("snapshot",op.calls.getLast());
    }
}
