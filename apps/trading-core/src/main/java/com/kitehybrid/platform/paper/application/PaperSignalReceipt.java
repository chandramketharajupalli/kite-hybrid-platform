package com.kitehybrid.platform.paper.application;

import com.kitehybrid.platform.paper.domain.PaperAccount;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** Durable synthetic signal outcome; acceptedAt records the receipt, including a rejected request. */
public record PaperSignalReceipt(String version, PaperAccount.Id accountId, UUID signalId,
        String key, String fingerprint, Reason reason, PaperRiskReceipt admission, Instant acceptedAt, PaperSignalRequest request) {
    public static final String VERSION = "PaperSignalReceipt.v1";
    public enum Reason {
        SYNTHETIC_PAPER_ONLY, RISK_REJECTED, UNSUPPORTED_VERSION, INVALID_SIGNAL,
        UNKNOWN_INSTRUMENT, FUTURE_SIGNAL, EXPIRED_SIGNAL, STALE_SIGNAL,
        QUALIFICATION_MISMATCH, QUALIFICATION_EXPIRED, QUALIFICATION_REJECTED, METHODOLOGY_MISMATCH
    }
    public PaperSignalReceipt {
        Objects.requireNonNull(accountId); Objects.requireNonNull(signalId);
        Objects.requireNonNull(reason); Objects.requireNonNull(acceptedAt);
        Objects.requireNonNull(request);
        if (!VERSION.equals(version) || !keyFor(signalId).equals(key)
                || fingerprint == null || !fingerprint.matches("[0-9a-f]{64}")
                || !fingerprint.equals(request.fingerprint()) || !accountId.equals(request.accountId())
                || !signalId.equals(request.signal().id().value()) || !key.equals(request.key()))
            throw new IllegalArgumentException("Invalid durable paper signal receipt");
        boolean riskEvaluated = reason == Reason.SYNTHETIC_PAPER_ONLY || reason == Reason.RISK_REJECTED;
        if (riskEvaluated != (admission != null)
                || (admission != null && (!accountId.equals(admission.accountId()) || !key.equals(admission.commandKey())
                    || !admission.request().order().id().equals(request.orderId())
                    || (reason == Reason.SYNTHETIC_PAPER_ONLY) != admission.approved())))
            throw new IllegalArgumentException("Paper signal admission receipt mismatch");
    }
    public static String keyFor(UUID signalId) { return "signal:" + Objects.requireNonNull(signalId); }
    public boolean paperEligible() { return reason == Reason.SYNTHETIC_PAPER_ONLY; }
    public boolean genuineQualification() { return false; }
}
