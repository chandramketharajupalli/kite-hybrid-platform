package com.kitehybrid.platform.paper;

import com.kitehybrid.platform.order.domain.command.OrderSide;
import com.kitehybrid.platform.paper.domain.*;
import com.kitehybrid.platform.shared.domain.Identifiers.InstrumentId;
import com.kitehybrid.platform.shared.domain.Identifiers.OrderId;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PaperLedgerDomainTest {
    private static final Instant NOW = Instant.parse("2026-11-28T04:00:00Z");
    private static final PaperAccount.Id ACCOUNT = new PaperAccount.Id(UUID.fromString("00000000-0000-0000-0000-000000000001"));
    private static final InstrumentId INSTRUMENT = new InstrumentId(UUID.fromString("00000000-0000-0000-0000-000000000002"));
    private static final AtomicLong IDENTITIES = new AtomicLong(100);

    @Test void cashBasisRealizedUnrealizedAndEquityConserveCapitalIncludingCharges() {
        var ledger = bought(10, "100", "1");
        amount("98999", ledger.account().cash()); amount("1001", position(ledger).inventoryCost());
        var sell = order(ACCOUNT, OrderSide.SELL, 4);
        var reserved = ledger.reserve("exit", sell, BigDecimal.ZERO);
        amount("98999", reserved.account().cash()); assertEquals(4, position(reserved).reservedSellUnits());
        var result = reserved.recordSyntheticFill("exit-fill", fill(sell, "110", "0.40", "exit-event"));
        amount("99438.60", result.account().cash()); amount("600.60", position(result).inventoryCost());
        amount("39.20", result.account().realizedNetPnl()); assertEquals(6, position(result).quantity());
        assertEquals(0, position(result).reservedSellUnits()); assertTrue(result.reservations().isEmpty());
        var value = result.valueAtSuppliedMarks(Map.of(INSTRUMENT, d("105")));
        amount("29.40", value.unrealizedNetOfEntryCharges().orElseThrow());
        amount("100068.60", value.equity().orElseThrow());
        amount("68.60", value.equity().orElseThrow().subtract(result.account().contributedCapital()));
        amount("68.60", result.account().realizedNetPnl().add(value.unrealizedNetOfEntryCharges().orElseThrow()));
        amount("1001", position(ledger).inventoryCost()); // original immutable snapshot survives the exit
    }

    @Test void finalCloseAssignsDecimal128ResidualWithoutInventingOrLosingBasis() {
        var ledger = bought(3, "3", "1");
        var first = order(ACCOUNT, OrderSide.SELL, 1);
        ledger = ledger.reserve("first", first, BigDecimal.ZERO)
                .recordSyntheticFill("first-fill", fill(first, "4", "0", "first-event"));
        assertTrue(position(ledger).inventoryCost().scale() > 18); // internal allocation is not rounded to paise
        var last = order(ACCOUNT, OrderSide.SELL, 2);
        ledger = ledger.reserve("last", last, BigDecimal.ZERO)
                .recordSyntheticFill("last-fill", fill(last, "4", "0", "last-event"));
        amount("0", position(ledger).inventoryCost()); assertEquals(0, position(ledger).quantity());
        amount("2", ledger.account().realizedNetPnl()); amount("100002", ledger.account().cash());
        amount("0", ledger.valueAtSuppliedMarks(Map.of()).unrealizedNetOfEntryCharges().orElseThrow());
    }

    @Test void multipleBuysUseWeightedInventoryCostIncludingEachEntryCharge() {
        var ledger = bought(2, "100", "1");
        var buy = order(ACCOUNT, OrderSide.BUY, 2);
        ledger = ledger.reserve("buy2", buy, d("500"))
                .recordSyntheticFill("buy2-fill", fill(buy, "200", "3", "buy2-event"));
        amount("604", position(ledger).inventoryCost());
        var sell = order(ACCOUNT, OrderSide.SELL, 1);
        ledger = ledger.reserve("sell", sell, BigDecimal.ZERO)
                .recordSyntheticFill("sell-fill", fill(sell, "160", "1", "sell-event"));
        amount("453", position(ledger).inventoryCost()); amount("8", ledger.account().realizedNetPnl());
    }

    @Test void scopedCommandAndFillReplaysDoNotDuplicateCashUnitsOrReceipts() {
        var order = order(ACCOUNT, OrderSide.BUY, 10);
        var ledger = funded().reserve("same", order, d("1100"));
        assertSame(ledger, ledger.reserve("same", order, d("1100.00")));
        var observation = fill(order, "100", "1", "one-event");
        ledger = ledger.recordSyntheticFill("same", observation); // same text, different operation
        assertSame(ledger, ledger.recordSyntheticFill("same", observation));
        ledger = ledger.recordSyntheticFill("different-command-key", observation);
        assertSame(ledger, ledger.recordSyntheticFill("different-command-key", observation));
        var aliasBound = ledger;
        var changed = new PaperFill(observation.id(), ACCOUNT, order.id(), INSTRUMENT, OrderSide.BUY, 10,
                d("101"), d("1"), "one-event", "SyntheticExplicitFill.v1", NOW);
        assertThrows(IllegalArgumentException.class, () -> aliasBound.recordSyntheticFill("different-command-key", changed));
        assertEquals(3, ledger.receipts().size()); assertEquals(1, ledger.fills().size());
        assertEquals(3, ledger.account().revision());
        assertEquals(10, position(ledger).quantity()); amount("98999", ledger.account().cash());
    }

    @Test void sameIdempotencyTextIsIndependentAcrossAccounts() {
        var other = new PaperAccount.Id(identity());
        var firstOrder = order(ACCOUNT, OrderSide.BUY, 1); var otherOrder = order(other, OrderSide.BUY, 1);
        var first = funded().reserve("common", firstOrder, d("100"));
        var second = PaperLedger.funded(other, d("1000")).reserve("common", otherOrder, d("100"));
        assertNotEquals(first.receipts().keySet(), second.receipts().keySet());
        assertThrows(IllegalArgumentException.class, () -> first.reserve("other", otherOrder, d("100")));
    }

    @Test void changedPayloadUnderExistingKeyRejectsWithoutAlteringSnapshot() {
        var order = order(ACCOUNT, OrderSide.BUY, 1);
        var ledger = funded().reserve("same", order, d("200"));
        assertThrows(IllegalArgumentException.class, () -> ledger.reserve("same", order, d("201")));
        amount("200", ledger.account().reservedCash()); assertEquals(1, ledger.account().revision());
    }

    @Test void reservationsCannotSpendCashTwiceAndDoNotChangeCashOrPnl() {
        var ledger = funded().reserve("first", order(ACCOUNT, OrderSide.BUY, 1), d("90000"));
        assertThrows(IllegalArgumentException.class, () -> ledger.reserve("second", order(ACCOUNT, OrderSide.BUY, 1), d("10001")));
        amount("100000", ledger.account().cash()); amount("10000", ledger.account().availableCash());
        amount("0", ledger.account().realizedNetPnl());
        assertThrows(UnsupportedOperationException.class, () -> ledger.reservations().clear());
    }

    @Test void sellRequiresOwnedUnitsAndCannotReserveUnitsTwice() {
        assertThrows(IllegalArgumentException.class, () -> funded().reserve("short", order(ACCOUNT, OrderSide.SELL, 1), BigDecimal.ZERO));
        var ledger = bought(10, "100", "0").reserve("first-exit", order(ACCOUNT, OrderSide.SELL, 7), BigDecimal.ZERO);
        assertThrows(IllegalArgumentException.class, () -> ledger.reserve("second-exit", order(ACCOUNT, OrderSide.SELL, 4), BigDecimal.ZERO));
        assertThrows(IllegalArgumentException.class, () -> ledger.reserve("cash-exit", order(ACCOUNT, OrderSide.SELL, 1), BigDecimal.ONE));
        assertEquals(3, position(ledger).availableUnits());
    }

    @Test void gapBeyondOwnReservationRejectsEvenWhenOtherAccountCashExists() {
        var order = order(ACCOUNT, OrderSide.BUY, 10);
        var ledger = funded().reserve("entry", order, d("1000"));
        assertThrows(IllegalArgumentException.class, () -> ledger.recordSyntheticFill("fill", fill(order, "101", "0", "event")));
        amount("100000", ledger.account().cash()); amount("1000", ledger.account().reservedCash());
        assertTrue(ledger.positions().isEmpty()); assertTrue(ledger.fills().isEmpty());
    }

    @Test void partialFillAndWrongInstrumentSideOrTimeRejectAtomically() {
        var order = order(ACCOUNT, OrderSide.BUY, 10);
        var ledger = funded().reserve("entry", order, d("1100"));
        for (PaperFill bad : new PaperFill[] {
                new PaperFill(identity(), ACCOUNT, order.id(), INSTRUMENT, OrderSide.BUY, 9, d("100"), d("1"), "p", "v1", NOW),
                new PaperFill(identity(), ACCOUNT, order.id(), new InstrumentId(identity()), OrderSide.BUY, 10, d("100"), d("1"), "i", "v1", NOW),
                new PaperFill(identity(), ACCOUNT, order.id(), INSTRUMENT, OrderSide.SELL, 10, d("100"), d("1"), "s", "v1", NOW),
                new PaperFill(identity(), ACCOUNT, order.id(), INSTRUMENT, OrderSide.BUY, 10, d("100"), d("1"), "t", "v1", NOW.minusSeconds(1)) }) {
            assertThrows(IllegalArgumentException.class, () -> ledger.recordSyntheticFill("bad", bad));
        }
        assertEquals(1, ledger.receipts().size()); assertEquals(PaperOrder.State.RESERVED, ledger.orders().get(order.id()).state());
    }

    @Test void changedFillIdentityOrReusedSourceEventRejects() {
        var order = order(ACCOUNT, OrderSide.BUY, 1);
        var observation = fill(order, "100", "0", "source");
        var ledger = funded().reserve("entry", order, d("200")).recordSyntheticFill("fill", observation);
        var changed = new PaperFill(observation.id(), ACCOUNT, order.id(), INSTRUMENT, OrderSide.BUY, 1,
                d("101"), d("0"), "source", "v1", NOW);
        assertThrows(IllegalArgumentException.class, () -> ledger.recordSyntheticFill("fill", changed));
        assertThrows(IllegalArgumentException.class, () -> ledger.recordSyntheticFill("new-key", changed));
        var duplicateSource = new PaperFill(identity(), ACCOUNT, order.id(), INSTRUMENT, OrderSide.BUY, 1,
                d("100"), d("0"), "source", "v1", NOW);
        assertThrows(IllegalArgumentException.class, () -> ledger.recordSyntheticFill("other-fill", duplicateSource));
        assertEquals(1, ledger.fills().size());
    }

    @Test void earlierFillCannotReinterpretInventoryCostFromALaterObservation() {
        var first = order(ACCOUNT, OrderSide.BUY, 1);
        var later = new PaperFill(identity(), ACCOUNT, first.id(), INSTRUMENT, OrderSide.BUY, 1,
                d("100"), BigDecimal.ZERO, "later", "v1", NOW.plusSeconds(60));
        var ledger = funded().reserve("first", first, d("100")).recordSyntheticFill("first-fill", later);
        var second = order(ACCOUNT, OrderSide.BUY, 1);
        var reserved = ledger.reserve("second", second, d("100"));
        assertThrows(IllegalArgumentException.class,
                () -> reserved.recordSyntheticFill("second-fill", fill(second, "100", "0", "earlier")));
        assertEquals(1, reserved.fills().size()); assertEquals(1, position(reserved).quantity());
    }

    @Test void absentMarkMeansUnavailableAndInvalidMarkIsRejected() {
        var ledger = bought(1, "100", "0");
        var unavailable = ledger.valueAtSuppliedMarks(Map.of());
        assertTrue(unavailable.equity().isEmpty()); assertTrue(unavailable.unrealizedNetOfEntryCharges().isEmpty());
        assertThrows(IllegalArgumentException.class, () -> ledger.valueAtSuppliedMarks(Map.of(INSTRUMENT, BigDecimal.ZERO)));
        assertEquals("INR", ledger.account().currency()); assertEquals("SYNTHETIC_ONLY", ledger.scope());
    }

    @Test void invalidAmountsNeverRoundIntoAcceptedValues() {
        var order = order(ACCOUNT, OrderSide.BUY, 1);
        assertThrows(IllegalArgumentException.class, () -> fill(order, "0.0000000000000000001", "0", "event"));
        assertThrows(IllegalArgumentException.class, () -> fill(order, "100", "-1", "event"));
        assertThrows(IllegalArgumentException.class, () -> fill(order, "0", "0", "event"));
        assertThrows(IllegalArgumentException.class, () -> PaperLedger.funded(ACCOUNT, BigDecimal.ZERO));
        assertThrows(IllegalArgumentException.class, () -> new CapitalReservation(ACCOUNT, order.id(), BigDecimal.ZERO, 0));
    }

    @Test void oversizedIntegralPositionCannotOverflowIntoAShort() {
        var order = order(ACCOUNT, OrderSide.BUY, Long.MAX_VALUE);
        var ledger = PaperLedger.funded(ACCOUNT, d("100000000000000000000"))
                .reserve("huge", order, d("10000000000000000000"))
                .recordSyntheticFill("huge-fill", fill(order, "1", "0", "huge-source"));
        var extra = order(ACCOUNT, OrderSide.BUY, 1);
        var reserved = ledger.reserve("extra", extra, BigDecimal.ONE);
        assertThrows(ArithmeticException.class, () -> reserved.recordSyntheticFill("extra-fill", fill(extra, "1", "0", "extra-source")));
        assertEquals(Long.MAX_VALUE, position(reserved).quantity());
    }

    private static PaperLedger funded() { return PaperLedger.funded(ACCOUNT, d("100000")); }
    private static PaperLedger bought(long quantity, String price, String charges) {
        var order = order(ACCOUNT, OrderSide.BUY, quantity);
        return funded().reserve("entry", order, d(price).multiply(BigDecimal.valueOf(quantity)).add(d(charges)))
                .recordSyntheticFill("entry-fill", fill(order, price, charges, "entry-event"));
    }
    private static PaperOrder order(PaperAccount.Id account, OrderSide side, long quantity) {
        return new PaperOrder(account, new OrderId(identity()), INSTRUMENT, side, quantity, NOW, PaperOrder.State.RECORDED);
    }
    private static PaperFill fill(PaperOrder order, String price, String charges, String event) {
        return new PaperFill(identity(), order.accountId(), order.id(), order.instrumentId(), order.side(),
                order.quantity(), d(price), d(charges), event, "SyntheticExplicitFill.v1", NOW);
    }
    private static PaperPosition position(PaperLedger ledger) { return ledger.positions().get(INSTRUMENT); }
    private static BigDecimal d(String value) { return new BigDecimal(value); }
    private static UUID identity() { return new UUID(0, IDENTITIES.incrementAndGet()); }
    private static void amount(String expected, BigDecimal actual) { assertEquals(0, d(expected).compareTo(actual)); }
}
