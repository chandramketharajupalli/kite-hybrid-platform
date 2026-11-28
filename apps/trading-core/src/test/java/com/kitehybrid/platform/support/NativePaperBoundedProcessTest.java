package com.kitehybrid.platform.support;

import java.io.*;
import java.time.Duration;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class NativePaperBoundedProcessTest {
    static final class Fake extends Process {
        boolean completed, killed, confirm = true; long initialMillis;
        public OutputStream getOutputStream() { return OutputStream.nullOutputStream(); }
        public InputStream getInputStream() { return InputStream.nullInputStream(); }
        public InputStream getErrorStream() { return InputStream.nullInputStream(); }
        public int waitFor() { throw new AssertionError("unbounded wait"); }
        public boolean waitFor(long timeout,TimeUnit unit) { if (!killed) { initialMillis=unit.toMillis(timeout); return completed; } return confirm; }
        public int exitValue() { return 7; }
        public void destroy() { throw new AssertionError("unexpected termination"); }
        public Process destroyForcibly() { killed=true; return this; }
    }
    @Test void normalCompletionReturnsExitAndNeverKills() throws Exception {
        var child=new Fake();child.completed=true;
        assertEquals(7,NativePaperBoundedProcess.awaitOwnedChild(child,Duration.ofSeconds(3)));
        assertEquals(3000,child.initialMillis);assertFalse(child.killed);
    }
    @Test void timeoutKillsOnlyRetainedHandleAndRequiresConfirmation() {
        var child=new Fake();
        assertEquals("OWNED_CHILD_TIMEOUT",assertThrows(IllegalStateException.class,
                ()->NativePaperBoundedProcess.awaitOwnedChild(child,Duration.ofSeconds(1))).getMessage());
        assertTrue(child.killed);
        var stuck=new Fake();stuck.confirm=false;
        assertEquals("OWNED_CHILD_TERMINATION_UNCONFIRMED",assertThrows(IllegalStateException.class,
                ()->NativePaperBoundedProcess.awaitOwnedChild(stuck,Duration.ofSeconds(1))).getMessage());
    }
    @Test void invalidDeadlineNeverTouchesProcess() {
        var child=new Fake();
        assertThrows(IllegalArgumentException.class,()->NativePaperBoundedProcess.awaitOwnedChild(child,Duration.ZERO));
        assertFalse(child.killed);assertEquals(0,child.initialMillis);
    }
}
