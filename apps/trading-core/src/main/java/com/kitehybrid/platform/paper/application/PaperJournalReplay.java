package com.kitehybrid.platform.paper.application;

import com.kitehybrid.platform.paper.domain.*;
import com.kitehybrid.platform.order.domain.command.OrderSide;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;

/** Recomputes accounting from original funding and committed commands; never repairs projections. */
public final class PaperJournalReplay {
    private PaperJournalReplay() { }
    public static final int MAX_ENTRIES = 100_000;

    public record Reconciliation(long sequence, long revision, String journalHash, String stateHash) { }

    public static PaperLedger replay(PaperLedger genesis, List<PaperJournalEntry> entries) {
        Objects.requireNonNull(genesis); entries = List.copyOf(entries);
        if (genesis.account().revision() != 0 || !genesis.orders().isEmpty() || !genesis.reservations().isEmpty()
                || !genesis.positions().isEmpty() || !genesis.fills().isEmpty() || !genesis.receipts().isEmpty()
                || entries.size() > MAX_ENTRIES) throw corrupt();
        verifyAccounting(genesis);
        PaperLedger state = genesis;
        String previous = PaperJournalEntry.ROOT;
        long sequence = 0;
        Instant previousAt = Instant.MIN;
        var commands = new HashSet<PaperCommandReceipt.Key>();
        for (var entry : entries) {
            entry.verify();
            if (entry.sequence() != ++sequence || !entry.accountId().equals(genesis.account().id())
                    || !entry.previousHash().equals(previous) || !entry.beforeStateHash().equals(PaperLedgerFingerprint.of(state))
                    || entry.recordedAt().isBefore(previousAt) || effectiveAt(entry.command()).isAfter(entry.recordedAt())
                    || !commands.add(entry.command().receiptKey())) throw corrupt();
            long revision = state.account().revision();
            state = entry.command().apply(state);
            if (state.account().revision() != Math.incrementExact(revision)
                    || !entry.afterStateHash().equals(PaperLedgerFingerprint.of(state))) throw corrupt();
            verifyAccounting(state);
            previous = entry.hash(); previousAt = entry.recordedAt();
        }
        return state;
    }

    public static Reconciliation reconcile(PaperLedger genesis, List<PaperJournalEntry> entries, PaperLedger projection) {
        Objects.requireNonNull(projection);
        entries = List.copyOf(entries);
        var reconstructed = replay(genesis, entries);
        String fingerprint = PaperLedgerFingerprint.of(reconstructed);
        if (!fingerprint.equals(PaperLedgerFingerprint.of(projection))) throw corrupt();
        return new Reconciliation(entries.size(), projection.account().revision(),
                entries.isEmpty() ? PaperJournalEntry.ROOT : entries.getLast().hash(), fingerprint);
    }

    static Instant effectiveAt(PaperJournalCommand command) {
        if (command instanceof PaperJournalCommand.Reserve reserve) return reserve.order().recordedAt();
        if (command instanceof PaperJournalCommand.Fill fill) return fill.fill().filledAt();
        if (command instanceof PaperJournalCommand.Cancel cancel) return cancel.cancelledAt();
        throw corrupt();
    }

    static void verifyAccounting(PaperLedger state) {
        var account = state.account();
        BigDecimal cashReservations = BigDecimal.ZERO, basis = BigDecimal.ZERO;
        for (var position : state.positions().values()) {
            if (!position.accountId().equals(account.id())) throw corrupt();
            basis = basis.add(position.inventoryCost());
            long reservedUnits = 0;
            for (var reservation : state.reservations().values()) {
                var order = state.orders().get(reservation.orderId());
                if (order != null && order.instrumentId().equals(position.instrumentId()))
                    reservedUnits = Math.addExact(reservedUnits, reservation.sellUnits());
            }
            if (reservedUnits != position.reservedSellUnits()) throw corrupt();
        }
        for (var reservation : state.reservations().values()) {
            var order = state.orders().get(reservation.orderId());
            if (!reservation.accountId().equals(account.id()) || order == null || order.state() != PaperOrder.State.RESERVED
                    || (order.side() == OrderSide.BUY) != (reservation.cash().signum() > 0)) throw corrupt();
            cashReservations = cashReservations.add(reservation.cash());
        }
        for (var order : state.orders().values()) {
            if (!order.accountId().equals(account.id())
                    || (order.state() == PaperOrder.State.RESERVED) != state.reservations().containsKey(order.id())) throw corrupt();
        }
        if (cashReservations.compareTo(account.reservedCash()) != 0
                || account.cash().add(basis).compareTo(account.contributedCapital().add(account.realizedNetPnl())) != 0)
            throw corrupt();
    }
    private static IllegalStateException corrupt() { return new IllegalStateException("PAPER_RECONCILIATION_REQUIRED"); }
}
