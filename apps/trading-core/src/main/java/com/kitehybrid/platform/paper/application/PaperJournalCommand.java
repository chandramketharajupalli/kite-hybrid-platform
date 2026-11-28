package com.kitehybrid.platform.paper.application;

import com.kitehybrid.platform.paper.domain.*;
import com.kitehybrid.platform.shared.domain.Identifiers.OrderId;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

/** Replayable synthetic accounting input. It grants no operational execution/risk authority. */
public sealed interface PaperJournalCommand permits PaperJournalCommand.Reserve, PaperJournalCommand.Fill,
        PaperJournalCommand.Cancel {
    record SyntheticContext(String scenario) {
        public SyntheticContext { scenario = key(scenario); }
        public String scope() { return "SYNTHETIC_ONLY"; }
    }
    PaperAccount.Id accountId();
    SyntheticContext context();
    String idempotencyKey();
    PaperCommandReceipt.Operation operation();
    String payloadHash();
    PaperLedger apply(PaperLedger before);

    default PaperCommandReceipt.Key receiptKey() {
        return new PaperCommandReceipt.Key(accountId(), operation(), idempotencyKey());
    }

    record Reserve(SyntheticContext context, String idempotencyKey, PaperOrder order, BigDecimal cashBound)
            implements PaperJournalCommand {
        public Reserve {
            Objects.requireNonNull(context); Objects.requireNonNull(order); Objects.requireNonNull(cashBound);
            idempotencyKey = key(idempotencyKey);
            if (cashBound.precision() > 36 || Math.abs((long) cashBound.scale()) > 18 || cashBound.signum() < 0)
                throw new IllegalArgumentException("Invalid synthetic reservation amount");
            cashBound = cashBound.stripTrailingZeros();
        }
        @Override public PaperAccount.Id accountId() { return order.accountId(); }
        @Override public PaperCommandReceipt.Operation operation() { return PaperCommandReceipt.Operation.RESERVE; }
        @Override public String payloadHash() {
            return PaperLedgerFingerprint.hash("PaperReserve.v1", context.scenario(), accountId().value(),
                    order.id().value(), order.instrumentId().value(), order.side(), order.quantity(),
                    order.recordedAt(), order.state(), cashBound);
        }
        @Override public PaperLedger apply(PaperLedger before) { return before.reserve(idempotencyKey, order, cashBound); }
    }
    record Fill(SyntheticContext context, String idempotencyKey, PaperFill fill) implements PaperJournalCommand {
        public Fill { Objects.requireNonNull(context); Objects.requireNonNull(fill); idempotencyKey = key(idempotencyKey); }
        @Override public PaperAccount.Id accountId() { return fill.accountId(); }
        @Override public PaperCommandReceipt.Operation operation() { return PaperCommandReceipt.Operation.RECORD_FILL; }
        @Override public String payloadHash() {
            return PaperLedgerFingerprint.hash("PaperFill.v1", context.scenario(), accountId().value(), fill.id(),
                    fill.orderId().value(), fill.instrumentId().value(), fill.side(), fill.quantity(), fill.price(),
                    fill.syntheticCharges(), fill.sourceEventKey(), fill.modelVersion(), fill.filledAt());
        }
        @Override public PaperLedger apply(PaperLedger before) { return before.recordSyntheticFill(idempotencyKey, fill); }
    }
    record Cancel(SyntheticContext context, String idempotencyKey, PaperAccount.Id accountId,
                  OrderId orderId, Instant cancelledAt) implements PaperJournalCommand {
        public Cancel {
            Objects.requireNonNull(context); Objects.requireNonNull(accountId); Objects.requireNonNull(orderId);
            Objects.requireNonNull(cancelledAt); idempotencyKey = key(idempotencyKey);
        }
        @Override public PaperCommandReceipt.Operation operation() { return PaperCommandReceipt.Operation.CANCEL_RESERVATION; }
        @Override public String payloadHash() {
            return PaperLedgerFingerprint.hash("PaperCancel.v1", context.scenario(), accountId.value(), orderId.value(), cancelledAt);
        }
        @Override public PaperLedger apply(PaperLedger before) {
            if (!before.account().id().equals(accountId)) throw new IllegalArgumentException("Paper account mismatch");
            return before.cancelReservation(idempotencyKey, orderId, cancelledAt);
        }
    }
    private static String key(String value) {
        if (value == null || !value.matches("[A-Za-z0-9][A-Za-z0-9_.:-]{0,127}"))
            throw new IllegalArgumentException("Invalid synthetic command key");
        return value;
    }
}
