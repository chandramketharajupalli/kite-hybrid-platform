package com.kitehybrid.platform.paper.domain;

import java.math.BigDecimal;
import java.util.Objects;
import java.util.UUID;

/** INR accounting snapshot only. Creating one does not open or activate an operational account. */
public record PaperAccount(Id id, BigDecimal contributedCapital, BigDecimal cash,
                           BigDecimal reservedCash, BigDecimal realizedNetPnl, long revision) {
    public record Id(UUID value) { public Id { Objects.requireNonNull(value); } }

    public PaperAccount {
        Objects.requireNonNull(id);
        contributedCapital = PaperValues.nonnegative(contributedCapital);
        cash = PaperValues.nonnegative(cash);
        reservedCash = PaperValues.nonnegative(reservedCash);
        Objects.requireNonNull(realizedNetPnl);
        realizedNetPnl = realizedNetPnl.stripTrailingZeros();
        if (reservedCash.compareTo(cash) > 0 || revision < 0)
            throw new IllegalArgumentException("Invalid paper account snapshot");
    }

    public static PaperAccount funded(Id id, BigDecimal capital) {
        return new PaperAccount(id, PaperValues.input(capital, true), capital,
                BigDecimal.ZERO, BigDecimal.ZERO, 0);
    }

    public String currency() { return "INR"; }
    public BigDecimal availableCash() { return cash.subtract(reservedCash); }
}
