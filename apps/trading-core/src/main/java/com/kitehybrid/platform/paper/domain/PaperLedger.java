package com.kitehybrid.platform.paper.domain;

import com.kitehybrid.platform.order.domain.command.OrderSide;
import com.kitehybrid.platform.shared.domain.Identifiers.InstrumentId;
import com.kitehybrid.platform.shared.domain.Identifiers.OrderId;
import java.math.BigDecimal;
import java.math.MathContext;
import java.time.Instant;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Immutable synthetic accounting calculations. No persistence, risk admission, market subscription,
 * fill generation, runtime activation or execution authority. An operational service must independently
 * approve risk and halt/EOD policy before recording simulated activity through the transaction port.
 */
public final class PaperLedger {
    private final PaperAccount account;
    private final Map<OrderId, PaperOrder> orders;
    private final Map<OrderId, CapitalReservation> reservations;
    private final Map<InstrumentId, PaperPosition> positions;
    private final Map<UUID, PaperFill> fills;
    private final Map<PaperCommandReceipt.Key, PaperCommandReceipt> receipts;

    private PaperLedger(PaperAccount account, Map<OrderId, PaperOrder> orders,
                        Map<OrderId, CapitalReservation> reservations, Map<InstrumentId, PaperPosition> positions,
                        Map<UUID, PaperFill> fills, Map<PaperCommandReceipt.Key, PaperCommandReceipt> receipts) {
        this.account = Objects.requireNonNull(account);
        this.orders = Map.copyOf(orders); this.reservations = Map.copyOf(reservations);
        this.positions = Map.copyOf(positions); this.fills = Map.copyOf(fills); this.receipts = Map.copyOf(receipts);
    }

    public static PaperLedger funded(PaperAccount.Id accountId, BigDecimal capital) {
        return new PaperLedger(PaperAccount.funded(accountId, capital), Map.of(), Map.of(), Map.of(), Map.of(), Map.of());
    }

    /** Reconstitutes durable projections; callers must reconcile the complete journal before use. */
    public static PaperLedger restore(PaperAccount account, Map<OrderId, PaperOrder> orders,
            Map<OrderId, CapitalReservation> reservations, Map<InstrumentId, PaperPosition> positions,
            Map<UUID, PaperFill> fills, Map<PaperCommandReceipt.Key, PaperCommandReceipt> receipts) {
        Objects.requireNonNull(account);
        orders.forEach((key, value) -> {
            if (!key.equals(value.id()) || !account.id().equals(value.accountId())) throw new IllegalArgumentException("Paper order scope mismatch");
        });
        reservations.forEach((key, value) -> {
            if (!key.equals(value.orderId()) || !account.id().equals(value.accountId())) throw new IllegalArgumentException("Paper reservation scope mismatch");
        });
        positions.forEach((key, value) -> {
            if (!key.equals(value.instrumentId()) || !account.id().equals(value.accountId())) throw new IllegalArgumentException("Paper position scope mismatch");
        });
        fills.forEach((key, value) -> {
            if (!key.equals(value.id()) || !account.id().equals(value.accountId())) throw new IllegalArgumentException("Paper fill scope mismatch");
        });
        receipts.forEach((key, value) -> {
            if (!key.equals(value.key()) || !account.id().equals(key.accountId())) throw new IllegalArgumentException("Paper receipt scope mismatch");
        });
        return new PaperLedger(account, orders, reservations, positions, fills, receipts);
    }

    /** Records accounting availability only; cashBound is supplied explicitly, not a risk/slippage default. */
    public PaperLedger reserve(String idempotencyKey, PaperOrder order, BigDecimal cashBound) {
        Objects.requireNonNull(order); requireAccount(order.accountId());
        cashBound = PaperValues.input(cashBound, false);
        var key = new PaperCommandReceipt.Key(account.id(), PaperCommandReceipt.Operation.RESERVE, idempotencyKey);
        String digest = digest(order.id().value(), order.instrumentId().value(), order.side(), order.quantity(),
                order.recordedAt(), cashBound.toPlainString());
        if (replayed(key, digest)) return this;
        if (order.state() != PaperOrder.State.RECORDED || orders.containsKey(order.id()))
            throw new IllegalStateException("Paper order identity already recorded");

        var newPositions = new HashMap<>(positions);
        CapitalReservation reservation;
        BigDecimal newReservedCash = account.reservedCash();
        if (order.side() == OrderSide.BUY) {
            if (cashBound.signum() <= 0 || cashBound.compareTo(account.availableCash()) > 0)
                throw new IllegalArgumentException("Insufficient paper cash");
            newReservedCash = newReservedCash.add(cashBound);
            reservation = new CapitalReservation(account.id(), order.id(), cashBound, 0);
        } else {
            if (cashBound.signum() != 0) throw new IllegalArgumentException("SELL requires units, not cash reservation");
            var position = positions.get(order.instrumentId());
            if (position == null || position.availableUnits() < order.quantity())
                throw new IllegalArgumentException("Insufficient owned paper units");
            newPositions.put(order.instrumentId(), new PaperPosition(account.id(), order.instrumentId(),
                    position.quantity(), position.inventoryCost(), Math.addExact(position.reservedSellUnits(), order.quantity())));
            reservation = new CapitalReservation(account.id(), order.id(), BigDecimal.ZERO, order.quantity());
        }
        var newOrders = new HashMap<>(orders); newOrders.put(order.id(), order.reserved());
        var newReservations = new HashMap<>(reservations); newReservations.put(order.id(), reservation);
        var newReceipts = new HashMap<>(receipts);
        newReceipts.put(key, new PaperCommandReceipt(key, digest, order.id().value().toString()));
        var changedAccount = new PaperAccount(account.id(), account.contributedCapital(), account.cash(),
                newReservedCash, account.realizedNetPnl(), Math.incrementExact(account.revision()));
        return new PaperLedger(changedAccount, newOrders, newReservations, newPositions, fills, newReceipts);
    }

    /**
     * Applies an already supplied SYNTHETIC fill all-or-none. No method sends or simulates an order.
     * Inputs include explicit costs; weighted-average basis allocation uses DECIMAL128 for partial exits,
     * while final close assigns all remaining cost, retaining exact cash and inventory conservation.
     */
    public PaperLedger recordSyntheticFill(String idempotencyKey, PaperFill fill) {
        Objects.requireNonNull(fill); requireAccount(fill.accountId());
        var key = new PaperCommandReceipt.Key(account.id(), PaperCommandReceipt.Operation.RECORD_FILL, idempotencyKey);
        String digest = fillDigest(fill);
        if (replayed(key, digest)) return this;
        var existing = fills.get(fill.id());
        if (existing != null) {
            if (!fillDigest(existing).equals(digest)) throw new IllegalArgumentException("PAPER_FILL_IDENTITY_CONFLICT");
            // A successful alternate command key must itself be bound, even though money/units do not move.
            var newReceipts = new HashMap<>(receipts);
            newReceipts.put(key, new PaperCommandReceipt(key, digest, fill.id().toString()));
            var changedAccount = new PaperAccount(account.id(), account.contributedCapital(), account.cash(),
                    account.reservedCash(), account.realizedNetPnl(), Math.incrementExact(account.revision()));
            return new PaperLedger(changedAccount, orders, reservations, positions, fills, newReceipts);
        }
        if (fills.values().stream().anyMatch(value -> value.sourceEventKey().equals(fill.sourceEventKey())))
            throw new IllegalArgumentException("PAPER_SOURCE_EVENT_CONFLICT");
        var order = orders.get(fill.orderId());
        var reservation = reservations.get(fill.orderId());
        if (order == null || reservation == null || order.state() != PaperOrder.State.RESERVED
                || !order.instrumentId().equals(fill.instrumentId()) || order.side() != fill.side()
                || order.quantity() != fill.quantity() || fill.filledAt().isBefore(order.recordedAt()))
            throw new IllegalArgumentException("Fill must match the entire reserved paper order");
        if (fills.values().stream().anyMatch(value -> value.instrumentId().equals(fill.instrumentId())
                && value.filledAt().isAfter(fill.filledAt())))
            throw new IllegalArgumentException("Out-of-order paper accounting observation");

        var position = positions.getOrDefault(fill.instrumentId(), PaperPosition.empty(account.id(), fill.instrumentId()));
        BigDecimal cash = account.cash(), reservedCash = account.reservedCash(), realized = account.realizedNetPnl();
        PaperPosition changedPosition;
        if (fill.side() == OrderSide.BUY) {
            var debit = fill.notional().add(fill.syntheticCharges());
            if (reservation.cash().signum() <= 0 || debit.compareTo(reservation.cash()) > 0)
                throw new IllegalArgumentException("Synthetic fill exceeds its cash reservation");
            cash = cash.subtract(debit); reservedCash = reservedCash.subtract(reservation.cash());
            changedPosition = new PaperPosition(account.id(), fill.instrumentId(),
                    Math.addExact(position.quantity(), fill.quantity()), position.inventoryCost().add(debit),
                    position.reservedSellUnits());
        } else {
            if (reservation.sellUnits() != fill.quantity() || position.reservedSellUnits() < fill.quantity())
                throw new IllegalArgumentException("Synthetic exit lacks owned-unit reservation");
            var proceeds = fill.notional().subtract(fill.syntheticCharges());
            if (proceeds.signum() < 0) throw new IllegalArgumentException("Synthetic exit charges exceed proceeds");
            var cost = position.quantity() == fill.quantity() ? position.inventoryCost()
                    : position.inventoryCost().multiply(BigDecimal.valueOf(fill.quantity()))
                            .divide(BigDecimal.valueOf(position.quantity()), MathContext.DECIMAL128);
            cash = cash.add(proceeds); realized = realized.add(proceeds.subtract(cost));
            changedPosition = new PaperPosition(account.id(), fill.instrumentId(), position.quantity() - fill.quantity(),
                    position.inventoryCost().subtract(cost), position.reservedSellUnits() - fill.quantity());
        }
        var newPositions = new HashMap<>(positions); newPositions.put(fill.instrumentId(), changedPosition);
        var newOrders = new HashMap<>(orders); newOrders.put(fill.orderId(), order.filled());
        var newReservations = new HashMap<>(reservations); newReservations.remove(fill.orderId());
        var newFills = new HashMap<>(fills); newFills.put(fill.id(), fill);
        var newReceipts = new HashMap<>(receipts);
        newReceipts.put(key, new PaperCommandReceipt(key, digest, fill.id().toString()));
        var changedAccount = new PaperAccount(account.id(), account.contributedCapital(), cash, reservedCash,
                realized, Math.incrementExact(account.revision()));
        return new PaperLedger(changedAccount, newOrders, newReservations, newPositions, newFills, newReceipts);
    }

    /** Releases an unfilled synthetic reservation only; no broker cancel or halt/EOD policy. */
    public PaperLedger cancelReservation(String idempotencyKey, OrderId orderId, Instant cancelledAt) {
        Objects.requireNonNull(orderId); Objects.requireNonNull(cancelledAt);
        var key = new PaperCommandReceipt.Key(account.id(), PaperCommandReceipt.Operation.CANCEL_RESERVATION, idempotencyKey);
        String payload = digest(orderId.value(), cancelledAt);
        if (replayed(key, payload)) return this;
        var order = orders.get(orderId);
        var reservation = reservations.get(orderId);
        if (order == null || reservation == null || order.state() != PaperOrder.State.RESERVED
                || cancelledAt.isBefore(order.recordedAt()))
            throw new IllegalArgumentException("Only an unfilled paper reservation can be cancelled");
        var newPositions = new HashMap<>(positions);
        if (reservation.sellUnits() > 0) {
            var position = positions.get(order.instrumentId());
            if (position == null || position.reservedSellUnits() < reservation.sellUnits())
                throw new IllegalStateException("Paper reservation mismatch");
            newPositions.put(order.instrumentId(), new PaperPosition(account.id(), order.instrumentId(),
                    position.quantity(), position.inventoryCost(), position.reservedSellUnits() - reservation.sellUnits()));
        }
        var newOrders = new HashMap<>(orders); newOrders.put(orderId, order.cancelled());
        var newReservations = new HashMap<>(reservations); newReservations.remove(orderId);
        var newReceipts = new HashMap<>(receipts);
        newReceipts.put(key, new PaperCommandReceipt(key, payload, orderId.value().toString()));
        var changedAccount = new PaperAccount(account.id(), account.contributedCapital(), account.cash(),
                account.reservedCash().subtract(reservation.cash()), account.realizedNetPnl(),
                Math.incrementExact(account.revision()));
        return new PaperLedger(changedAccount, newOrders, newReservations, newPositions, fills, newReceipts);
    }

    /** Supplied synthetic marks only. No freshness/risk policy or current-market assertion is inferred. */
    public Valuation valueAtSuppliedMarks(Map<InstrumentId, BigDecimal> marks) {
        Objects.requireNonNull(marks);
        BigDecimal marketValue = BigDecimal.ZERO, cost = BigDecimal.ZERO;
        for (var position : positions.values()) {
            if (position.quantity() == 0) continue;
            if (!marks.containsKey(position.instrumentId())) return new Valuation(Optional.empty(), Optional.empty());
            var price = PaperValues.input(marks.get(position.instrumentId()), true);
            marketValue = marketValue.add(price.multiply(BigDecimal.valueOf(position.quantity())));
            cost = cost.add(position.inventoryCost());
        }
        return new Valuation(Optional.of(marketValue.subtract(cost)), Optional.of(account.cash().add(marketValue)));
    }

    public record Valuation(Optional<BigDecimal> unrealizedNetOfEntryCharges, Optional<BigDecimal> equity) {
        public Valuation { Objects.requireNonNull(unrealizedNetOfEntryCharges); Objects.requireNonNull(equity); }
    }

    private void requireAccount(PaperAccount.Id id) {
        if (!account.id().equals(id)) throw new IllegalArgumentException("Paper account scope mismatch");
    }
    private boolean replayed(PaperCommandReceipt.Key key, String digest) {
        var receipt = receipts.get(key);
        if (receipt == null) return false;
        receipt.requireSamePayload(digest); return true;
    }
    private static String fillDigest(PaperFill fill) {
        return digest(fill.id(), fill.orderId().value(), fill.instrumentId().value(), fill.side(), fill.quantity(),
                fill.price().toPlainString(), fill.syntheticCharges().toPlainString(), fill.sourceEventKey(),
                fill.modelVersion(), fill.filledAt());
    }
    private static String digest(Object... parts) {
        StringBuilder canonical = new StringBuilder("PaperAccounting.v1:");
        for (Object part : parts) { String text = part.toString(); canonical.append(text.length()).append(':').append(text); }
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(canonical.toString().getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException("SHA-256 unavailable", impossible); }
    }

    public String scope() { return "SYNTHETIC_ONLY"; }
    public PaperAccount account() { return account; }
    public Map<OrderId, PaperOrder> orders() { return orders; }
    public Map<OrderId, CapitalReservation> reservations() { return reservations; }
    public Map<InstrumentId, PaperPosition> positions() { return positions; }
    public Map<UUID, PaperFill> fills() { return fills; }
    public Map<PaperCommandReceipt.Key, PaperCommandReceipt> receipts() { return receipts; }
}
