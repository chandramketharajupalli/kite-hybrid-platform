package com.kitehybrid.platform.paper.application;

import com.kitehybrid.platform.paper.domain.PaperAccount;
import java.time.Instant;
import java.util.Objects;
import java.util.List;
import java.util.Comparator;
import java.util.HashSet;
import com.kitehybrid.platform.shared.domain.Identifiers.InstrumentId;

/** Immutable durable admission outcome; rejection also binds the idempotency key. */
public record PaperRiskReceipt(String version, PaperAccount.Id accountId, String commandKey,
        String commandHash, String evidenceHash, PaperJournalCommand.Reserve request,
        List<Observation> marks, boolean indicatorWarmupComplete, long controlRevision, long ledgerRevision,
        PaperAdmissionPolicy.Reason reason, Instant evaluatedAt, PaperTransactionService.Outcome outcome) {
    public static final String VERSION = "PaperRiskReceipt.v1";
    public record Observation(InstrumentId instrumentId, PaperAdmissionPolicy.Mark mark) {
        public Observation { Objects.requireNonNull(instrumentId); Objects.requireNonNull(mark); }
    }
    public PaperRiskReceipt {
        Objects.requireNonNull(accountId); Objects.requireNonNull(reason); Objects.requireNonNull(evaluatedAt);
        Objects.requireNonNull(request); marks = List.copyOf(marks);
        if (!VERSION.equals(version) || commandKey == null || !commandKey.matches("[A-Za-z0-9][A-Za-z0-9_.:-]{0,127}")
                || commandHash == null || !commandHash.matches("[0-9a-f]{64}")
                || evidenceHash == null || !evidenceHash.matches("[0-9a-f]{64}")
                || !accountId.equals(request.accountId()) || !commandKey.equals(request.idempotencyKey())
                || !commandHash.equals(PaperLedgerFingerprint.hash("PaperRiskRequest.v1", request.payloadHash(), indicatorWarmupComplete))
                || !evidenceHash.equals(evidenceOf(marks, indicatorWarmupComplete))
                || controlRevision < -1 || ledgerRevision < 0
                || (reason == PaperAdmissionPolicy.Reason.APPROVED) != (outcome != null))
            throw new IllegalArgumentException("Invalid durable paper admission receipt");
    }
    public boolean approved() { return reason == PaperAdmissionPolicy.Reason.APPROVED; }
    public static String evidenceOf(List<Observation> marks, boolean warmupComplete) {
        var unique = new HashSet<InstrumentId>(); var evidence = new StringBuilder();
        marks.stream().sorted(Comparator.comparing(value -> value.instrumentId().value().toString())).forEach(value -> {
            if (!unique.add(value.instrumentId())) throw new IllegalArgumentException("Duplicate risk observation");
            evidence.append(PaperLedgerFingerprint.hash(value.instrumentId().value(), value.mark().price(), value.mark().observedAt()));
        });
        return PaperLedgerFingerprint.hash("PaperRiskEvidence.v1", evidence, warmupComplete);
    }
}
