package com.kitehybrid.platform.paper.domain;

import java.util.Objects;

/** Account and operation namespace are part of the identity, never a global order-key claim. */
public record PaperCommandReceipt(Key key, String payloadSha256, String resultIdentity) {
    public enum Operation { RESERVE, RECORD_FILL, CANCEL_RESERVATION }
    public record Key(PaperAccount.Id accountId, Operation operation, String value) {
        public Key {
            Objects.requireNonNull(accountId); Objects.requireNonNull(operation); value = PaperValues.key(value);
        }
    }
    public PaperCommandReceipt {
        Objects.requireNonNull(key); Objects.requireNonNull(resultIdentity);
        if (payloadSha256 == null || !payloadSha256.matches("[0-9a-f]{64}"))
            throw new IllegalArgumentException("Invalid paper payload digest");
    }
    public void requireSamePayload(String digest) {
        if (!payloadSha256.equals(digest)) throw new IllegalArgumentException("PAPER_IDEMPOTENCY_CONFLICT");
    }
}
