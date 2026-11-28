package com.kitehybrid.platform.paper.application;

import com.kitehybrid.platform.paper.domain.PaperAccount;
import java.time.Instant;
import java.util.Objects;

/** Immutable command evidence. Hash linkage detects mismatches, not independently anchored rollback. */
public record PaperJournalEntry(String version, PaperAccount.Id accountId, long sequence,
                                String previousHash, String beforeStateHash, String afterStateHash,
                                PaperJournalCommand command, Instant recordedAt, String hash) {
    public static final String VERSION = "PaperJournal.v1";
    public static final String ROOT = "0".repeat(64);
    public PaperJournalEntry {
        Objects.requireNonNull(version); Objects.requireNonNull(accountId); Objects.requireNonNull(command);
        Objects.requireNonNull(recordedAt);
        if (sequence <= 0 || !digest(previousHash) || !digest(beforeStateHash) || !digest(afterStateHash) || !digest(hash))
            throw new IllegalArgumentException("Invalid paper journal envelope");
    }
    public static PaperJournalEntry create(long sequence, String previousHash, String beforeStateHash,
                                          String afterStateHash, PaperJournalCommand command, Instant recordedAt) {
        return new PaperJournalEntry(VERSION, command.accountId(), sequence, previousHash, beforeStateHash,
                afterStateHash, command, recordedAt, calculate(VERSION, command.accountId(), sequence,
                previousHash, beforeStateHash, afterStateHash, command, recordedAt));
    }
    public void verify() {
        if (!VERSION.equals(version) || !accountId.equals(command.accountId()) || !hash.equals(calculate(version,
                accountId, sequence, previousHash, beforeStateHash, afterStateHash, command, recordedAt)))
            throw new IllegalStateException("PAPER_JOURNAL_INTEGRITY_FAILURE");
    }
    private static String calculate(String version, PaperAccount.Id accountId, long sequence, String previous,
                                    String before, String after, PaperJournalCommand command, Instant at) {
        return PaperLedgerFingerprint.hash(version, accountId.value(), sequence, previous, before, after,
                command.operation(), command.idempotencyKey(), command.payloadHash(), at);
    }
    private static boolean digest(String value) { return value != null && value.matches("[0-9a-f]{64}"); }
}
