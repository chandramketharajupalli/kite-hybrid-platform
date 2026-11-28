package com.kitehybrid.platform.support;

import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

/** Operates only on a previously retained owned child process; it does not spawn a process or identify a server. */
public final class NativePaperBoundedProcess {
    private NativePaperBoundedProcess() { }
    public static int awaitOwnedChild(Process child, Duration deadline) throws InterruptedException {
        Objects.requireNonNull(child); Objects.requireNonNull(deadline);
        if (deadline.isZero() || deadline.isNegative() || deadline.compareTo(Duration.ofMinutes(20)) > 0)
            throw new IllegalArgumentException("Invalid bounded child deadline");
        boolean completed;
        try { completed = child.waitFor(deadline.toMillis(), TimeUnit.MILLISECONDS); }
        catch (InterruptedException interrupted) {
            child.destroyForcibly();
            Thread.currentThread().interrupt();
            throw interrupted;
        }
        if (!completed) {
            child.destroyForcibly();
            if (!child.waitFor(5, TimeUnit.SECONDS)) throw new IllegalStateException("OWNED_CHILD_TERMINATION_UNCONFIRMED");
            throw new IllegalStateException("OWNED_CHILD_TIMEOUT");
        }
        return child.exitValue();
    }
}
