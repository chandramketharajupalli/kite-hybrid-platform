package com.kitehybrid.platform.paper.application;

import com.kitehybrid.platform.paper.domain.*;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Comparator;
import java.util.HexFormat;

/** Complete deterministic projection binding, not proof against privileged rollback. */
public final class PaperLedgerFingerprint {
    private PaperLedgerFingerprint() { }

    public static String of(PaperLedger ledger) {
        var b = new StringBuilder();
        var a = ledger.account();
        part(b, ledger.scope(), a.currency(), a.id().value(), a.contributedCapital(), a.cash(),
                a.reservedCash(), a.realizedNetPnl(), a.revision());
        part(b, "orders", ledger.orders().size());
        ledger.orders().entrySet().stream().sorted(Comparator.comparing(e -> e.getKey().value())).forEach(e -> {
            var v = e.getValue(); part(b, e.getKey().value(), v.accountId().value(), v.id().value(),
                    v.instrumentId().value(), v.side(), v.quantity(), v.recordedAt(), v.state());
        });
        part(b, "reservations", ledger.reservations().size());
        ledger.reservations().entrySet().stream().sorted(Comparator.comparing(e -> e.getKey().value())).forEach(e -> {
            var v = e.getValue(); part(b, e.getKey().value(), v.accountId().value(), v.orderId().value(), v.cash(), v.sellUnits());
        });
        part(b, "positions", ledger.positions().size());
        ledger.positions().entrySet().stream().sorted(Comparator.comparing(e -> e.getKey().value())).forEach(e -> {
            var v = e.getValue(); part(b, e.getKey().value(), v.accountId().value(), v.instrumentId().value(),
                    v.quantity(), v.inventoryCost(), v.reservedSellUnits());
        });
        part(b, "fills", ledger.fills().size());
        ledger.fills().entrySet().stream().sorted(java.util.Map.Entry.comparingByKey()).forEach(e -> {
            var v = e.getValue(); part(b, e.getKey(), v.id(), v.accountId().value(), v.orderId().value(),
                    v.instrumentId().value(), v.side(), v.quantity(), v.price(), v.syntheticCharges(),
                    v.sourceEventKey(), v.modelVersion(), v.filledAt());
        });
        part(b, "receipts", ledger.receipts().size());
        ledger.receipts().entrySet().stream().sorted(Comparator.comparing(e ->
                e.getKey().operation().name() + ":" + e.getKey().value())).forEach(e -> {
            var k = e.getKey(); var v = e.getValue();
            part(b, k.accountId().value(), k.operation(), k.value(), v.key().accountId().value(),
                    v.key().operation(), v.key().value(), v.payloadSha256(), v.resultIdentity());
        });
        return hash("PaperSnapshot.v1", b.toString());
    }

    static String hash(Object... parts) {
        var b = new StringBuilder(); part(b, parts);
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(b.toString().getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException("SHA-256 unavailable", impossible); }
    }

    private static void part(StringBuilder builder, Object... parts) {
        for (Object part : parts) {
            String text = part instanceof BigDecimal number ? number.stripTrailingZeros().toPlainString() : part.toString();
            builder.append(text.length()).append(':').append(text);
        }
    }
}
