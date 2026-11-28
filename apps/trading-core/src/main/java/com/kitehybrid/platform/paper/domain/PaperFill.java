package com.kitehybrid.platform.paper.domain;

import com.kitehybrid.platform.order.domain.command.OrderSide;
import com.kitehybrid.platform.shared.domain.Identifiers.InstrumentId;
import com.kitehybrid.platform.shared.domain.Identifiers.OrderId;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** Explicitly supplied synthetic observation, with an explicit charge amount; no tariff or fill generator. */
public record PaperFill(UUID id, PaperAccount.Id accountId, OrderId orderId, InstrumentId instrumentId,
                        OrderSide side, long quantity, BigDecimal price, BigDecimal syntheticCharges,
                        String sourceEventKey, String modelVersion, Instant filledAt) {
    public PaperFill {
        Objects.requireNonNull(id); Objects.requireNonNull(accountId); Objects.requireNonNull(orderId);
        Objects.requireNonNull(instrumentId); Objects.requireNonNull(side); Objects.requireNonNull(filledAt);
        if (quantity <= 0) throw new IllegalArgumentException("Invalid paper fill units");
        price = PaperValues.input(price, true);
        syntheticCharges = PaperValues.input(syntheticCharges, false);
        sourceEventKey = PaperValues.key(sourceEventKey); modelVersion = PaperValues.key(modelVersion);
    }
    public String scope() { return "SYNTHETIC_ONLY"; }
    public BigDecimal notional() { return price.multiply(BigDecimal.valueOf(quantity)); }
}
