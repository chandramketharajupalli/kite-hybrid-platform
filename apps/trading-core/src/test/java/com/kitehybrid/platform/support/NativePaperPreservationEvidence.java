package com.kitehybrid.platform.support;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Supplier;

/** Inert evidence writer; callers remain responsible for owner-only ACLs and actual observations. */
public final class NativePaperPreservationEvidence {
    private NativePaperPreservationEvidence() { }

    public static void execute(Path directory, Supplier<Map<String,String>> observe, Runnable boundedOperation) throws IOException {
        var before = validated(observe.get());
        write(directory.resolve("protected-before.txt"), before);
        Throwable operationFailure = null;
        try {
            boundedOperation.run();
        } catch (RuntimeException | Error failure) {
            operationFailure = failure;
            throw failure;
        } finally {
            try {
                var after = validated(observe.get());
                write(directory.resolve("protected-after.txt"), after);
                write(directory.resolve("protected-comparison.txt"), before.equals(after) ? "MATCH\n" : "MISMATCH\n");
                if (!before.equals(after)) throw new IllegalStateException("PROTECTED_INSTANCE_MISMATCH");
            } catch (RuntimeException | IOException failure) {
                if (!Files.exists(directory.resolve("protected-comparison.txt"))) {
                    try { write(directory.resolve("protected-comparison.txt"), "UNAVAILABLE\n"); }
                    catch (RuntimeException | IOException evidenceFailure) { failure.addSuppressed(evidenceFailure); }
                }
                if (operationFailure != null) operationFailure.addSuppressed(failure);
                else throw failure;
            }
        }
    }

    private static String validated(Map<String,String> values) {
        if (values == null || values.isEmpty()) throw new IllegalStateException("PROTECTED_OBSERVATION_UNAVAILABLE");
        var ordered = new TreeMap<>(values);
        var result = new StringBuilder();
        ordered.forEach((key, value) -> {
            if (key == null || !key.matches("[a-z0-9_.-]{1,80}") || value == null
                    || !value.matches("[A-Za-z0-9_.:-]{1,128}") || "UNKNOWN".equalsIgnoreCase(value))
                throw new IllegalStateException("PROTECTED_OBSERVATION_UNAVAILABLE");
            result.append(key).append('=').append(value).append('\n');
        });
        return result.toString();
    }

    private static void write(Path path, String value) throws IOException {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        Files.write(path, bytes, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
        try {
            String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
            Files.writeString(path.resolveSibling(path.getFileName() + ".sha256"), hash + "\n", StandardCharsets.US_ASCII,
                    StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
        } catch (java.security.NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }
}
