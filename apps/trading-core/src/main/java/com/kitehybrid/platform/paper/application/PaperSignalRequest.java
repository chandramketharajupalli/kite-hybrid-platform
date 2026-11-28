package com.kitehybrid.platform.paper.application;

import com.kitehybrid.platform.order.domain.Signal;
import com.kitehybrid.platform.paper.domain.PaperAccount;
import com.kitehybrid.platform.shared.domain.Identifiers.OrderId;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.*;

/** Transport-independent synthetic wrapper around the preserved SignalEvent.v1 meaning. */
public record PaperSignalRequest(String version, PaperAccount.Id accountId, PaperJournalCommand.SyntheticContext context,
        UUID eventId, int envelopeVersion, String eventType, Optional<UUID> correlationId, Signal signal,
        Instant expiresAt, BigDecimal cashBound, boolean indicatorWarmupComplete, PaperSignalQualification qualification) {
    public static final String VERSION="PaperSignalRequest.v1";
    public PaperSignalRequest {
        Objects.requireNonNull(version); Objects.requireNonNull(accountId); Objects.requireNonNull(context);
        Objects.requireNonNull(eventId); Objects.requireNonNull(eventType); Objects.requireNonNull(correlationId);
        Objects.requireNonNull(signal); Objects.requireNonNull(expiresAt); Objects.requireNonNull(cashBound);
        Objects.requireNonNull(qualification);
        if (cashBound.signum()<0 || cashBound.precision()>36 || Math.abs((long)cashBound.scale())>18)
            throw new IllegalArgumentException("Invalid paper signal reservation bound");
        cashBound=cashBound.stripTrailingZeros();
    }
    public String key() { return PaperSignalReceipt.keyFor(signal.id().value()); }
    public OrderId orderId() { return new OrderId(UUID.nameUUIDFromBytes(("PaperSignalOrder.v1|"+accountId.value()+"|"+signal.id().value()).getBytes(StandardCharsets.UTF_8))); }
    public String fingerprint() {
        return PaperLedgerFingerprint.hash(VERSION,version,accountId.value(),context.scenario(),eventId,envelopeVersion,eventType,
                correlationId.map(UUID::toString).orElse("NONE"),signal.id().value(),signal.strategyId().value(),
                signal.strategyVersion(),signal.instrumentId().value(),signal.side(),signal.quantity(),signal.referencePrice(),
                signal.timestamp(),signal.reason(),expiresAt,cashBound,indicatorWarmupComplete,qualification.fingerprint());
    }
}
