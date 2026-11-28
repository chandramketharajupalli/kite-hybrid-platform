package com.kitehybrid.platform.paper.domain;

import com.kitehybrid.platform.order.domain.command.OrderSide;
import com.kitehybrid.platform.shared.domain.Identifiers.InstrumentId;
import com.kitehybrid.platform.shared.domain.Identifiers.OrderId;
import java.time.Instant;
import java.util.Objects;

/** All-or-none synthetic order identity. No broker submission state or execution authority. */
public record PaperOrder(PaperAccount.Id accountId, OrderId id, InstrumentId instrumentId,
                         OrderSide side, long quantity, Instant recordedAt, State state) {
    public enum State { RECORDED, RESERVED, FILLED, CANCELLED }
    public PaperOrder {
        Objects.requireNonNull(accountId); Objects.requireNonNull(id); Objects.requireNonNull(instrumentId);
        Objects.requireNonNull(side); Objects.requireNonNull(recordedAt); Objects.requireNonNull(state);
        if (quantity <= 0) throw new IllegalArgumentException("Invalid paper units");
    }
    public PaperOrder reserved() {
        if (state != State.RECORDED) throw new IllegalStateException("Paper order already admitted");
        return new PaperOrder(accountId, id, instrumentId, side, quantity, recordedAt, State.RESERVED);
    }
    public PaperOrder filled() {
        if (state != State.RESERVED) throw new IllegalStateException("Paper order is not reserved");
        return new PaperOrder(accountId, id, instrumentId, side, quantity, recordedAt, State.FILLED);
    }
    public PaperOrder cancelled() {
        if (state != State.RESERVED) throw new IllegalStateException("Paper order is not reserved");
        return new PaperOrder(accountId, id, instrumentId, side, quantity, recordedAt, State.CANCELLED);
    }
}
