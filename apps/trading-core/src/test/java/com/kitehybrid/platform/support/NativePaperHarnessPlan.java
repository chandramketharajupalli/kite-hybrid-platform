package com.kitehybrid.platform.support;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;

/** Testable sequencing only. No production process launcher or operating-system inventory is supplied. */
public final class NativePaperHarnessPlan {
    private NativePaperHarnessPlan() { }
    public interface Operations {
        Map<String,String> protectedSnapshot();
        void createTemporaryCredential();
        void initialize(Duration deadline);
        void removeTemporaryCredential();
        void start(Duration deadline);
        void runTests(Duration deadline);
        boolean exactOwnedServerIdentity();
        void stop(Duration deadline);
        void verifyStopped();
    }
    public static void execute(Path evidence, Operations operations) throws IOException {
        NativePaperPreservationEvidence.execute(evidence, operations::protectedSnapshot, () -> run(operations));
    }
    private static void run(Operations op) {
        boolean startAttempted = false;
        Throwable operationFailure = null;
        try {
            try {
                op.createTemporaryCredential();
                op.initialize(Duration.ofSeconds(120));
            } finally {
                op.removeTemporaryCredential();
            }
            startAttempted = true;
            op.start(Duration.ofSeconds(60));
            if (!op.exactOwnedServerIdentity()) throw new IllegalStateException("PAPER_SERVER_IDENTITY_UNAVAILABLE");
            op.runTests(Duration.ofMinutes(20));
        } catch (RuntimeException | Error failure) {
            operationFailure = failure;
            throw failure;
        } finally {
            if (startAttempted) {
                try {
                    if (!op.exactOwnedServerIdentity()) throw new IllegalStateException("PAPER_SHUTDOWN_IDENTITY_UNAVAILABLE");
                    op.stop(Duration.ofSeconds(60));
                    op.verifyStopped();
                } catch (RuntimeException | Error failure) {
                    if (operationFailure != null) operationFailure.addSuppressed(failure);
                    else throw failure;
                }
            }
        }
    }
}
