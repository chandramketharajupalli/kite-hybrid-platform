package com.kitehybrid.platform.paper.domain;

import com.kitehybrid.platform.shared.domain.Identifiers.OrderId;
import java.math.BigDecimal;
import java.util.Objects;

/** Exactly one cash or owned-unit reservation; it changes availability, not P&L. */
public record CapitalReservation(PaperAccount.Id accountId, OrderId orderId,
                                 BigDecimal cash, long sellUnits) {
    public CapitalReservation {
        Objects.requireNonNull(accountId); Objects.requireNonNull(orderId);
        cash = PaperValues.nonnegative(cash);
        if (sellUnits < 0 || (cash.signum() > 0) == (sellUnits > 0))
            throw new IllegalArgumentException("Invalid paper reservation");
    }
}
