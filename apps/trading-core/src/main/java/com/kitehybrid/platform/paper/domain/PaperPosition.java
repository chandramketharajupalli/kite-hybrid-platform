package com.kitehybrid.platform.paper.domain;

import com.kitehybrid.platform.shared.domain.Identifiers.InstrumentId;
import java.math.BigDecimal;
import java.util.Objects;

/** Fully funded LONG inventory. Basis includes entry charges; reserved units cannot be sold twice. */
public record PaperPosition(PaperAccount.Id accountId, InstrumentId instrumentId, long quantity,
                            BigDecimal inventoryCost, long reservedSellUnits) {
    public PaperPosition {
        Objects.requireNonNull(accountId); Objects.requireNonNull(instrumentId);
        inventoryCost = PaperValues.nonnegative(inventoryCost);
        if (quantity < 0 || reservedSellUnits < 0 || reservedSellUnits > quantity
                || (quantity == 0 && inventoryCost.signum() != 0))
            throw new IllegalArgumentException("Invalid paper position");
    }
    public static PaperPosition empty(PaperAccount.Id account, InstrumentId instrument) {
        return new PaperPosition(account, instrument, 0, BigDecimal.ZERO, 0);
    }
    public long availableUnits() { return quantity - reservedSellUnits; }
}
