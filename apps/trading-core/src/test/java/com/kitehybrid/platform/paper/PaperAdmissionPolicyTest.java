package com.kitehybrid.platform.paper;

import com.kitehybrid.platform.order.domain.command.OrderSide;
import com.kitehybrid.platform.paper.application.PaperAdmissionPolicy;
import com.kitehybrid.platform.paper.application.PaperAdmissionPolicy.*;
import com.kitehybrid.platform.paper.domain.*;
import com.kitehybrid.platform.risk.domain.RiskLimits;
import com.kitehybrid.platform.shared.domain.Identifiers.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PaperAdmissionPolicyTest {
    static final Instant NOW = Instant.parse("2026-11-28T05:00:00Z");
    static final PaperAccount.Id ACCOUNT = new PaperAccount.Id(UUID.randomUUID());
    static final InstrumentId INSTRUMENT = new InstrumentId(UUID.randomUUID());
    static final Session SESSION = new Session(NOW.minusSeconds(100), NOW.plusSeconds(100), NOW.plusSeconds(200), d("10000"));
    static BigDecimal d(String s) { return new BigDecimal(s); }
    static Policy policy(long qty, String value, long position, String exposure, int concurrent, String loss) {
        return new Policy("SYNTHETIC-TEST-ONLY", new RiskLimits(true, qty, d(value), position, d(exposure),
                Duration.ofSeconds(10), Duration.ofSeconds(10), BigDecimal.ONE, BigDecimal.ONE), concurrent, d(loss));
    }
    static final Policy POLICY = policy(10, "1000", 20, "2000", 2, "100");
    static PaperOrder order(InstrumentId id, OrderSide side, long qty) {
        return new PaperOrder(ACCOUNT, new OrderId(UUID.randomUUID()), id, side, qty, NOW, PaperOrder.State.RECORDED);
    }
    static PaperLedger funded() { return PaperLedger.funded(ACCOUNT, d("10000")); }
    static Map<InstrumentId, Mark> marks() { return Map.of(INSTRUMENT, new Mark(d("100"), NOW)); }
    static PaperAdmissionPolicy evaluator(Instant time) { return new PaperAdmissionPolicy(Clock.fixed(time, ZoneOffset.UTC)); }
    static Reason check(Policy p, PaperLedger ledger, PaperOrder order, String bound) {
        return evaluator(NOW).evaluate(Optional.of(p), ledger, order, d(bound), marks(), SESSION, false, true, false).reason();
    }
    static PaperLedger bought() {
        var order = order(INSTRUMENT, OrderSide.BUY, 5);
        return funded().reserve("buy", order, d("500")).recordSyntheticFill("fill", new PaperFill(
                UUID.randomUUID(), ACCOUNT, order.id(), INSTRUMENT, OrderSide.BUY, 5, d("100"), BigDecimal.ZERO,
                "synthetic-event", "synthetic-v1", NOW));
    }
    @Test void absenceHaltRecoveryAndUnresolvedFailClosed() {
        var e = evaluator(NOW); var order = order(INSTRUMENT, OrderSide.BUY, 1);
        assertEquals(Reason.POLICY_UNAPPROVED, e.evaluate(Optional.empty(), funded(), order, d("100"), marks(), SESSION, false, true, false).reason());
        assertEquals(Reason.HALTED, e.evaluate(Optional.of(POLICY), funded(), order, d("100"), marks(), SESSION, true, true, false).reason());
        assertEquals(Reason.RECOVERY_REQUIRED, e.evaluate(Optional.of(POLICY), funded(), order, d("100"), marks(), SESSION, false, false, false).reason());
        assertEquals(Reason.UNRESOLVED_EOD, e.evaluate(Optional.of(POLICY), funded(), order, d("100"), marks(), SESSION, false, true, true).reason());
    }
    @Test void quantityValueExposureAndCapitalAreIndependentBounds() {
        assertEquals(Reason.APPROVED, check(POLICY, funded(), order(INSTRUMENT, OrderSide.BUY, 10), "1000"));
        assertEquals(Reason.QUANTITY_LIMIT, check(POLICY, funded(), order(INSTRUMENT, OrderSide.BUY, 11), "1100"));
        assertEquals(Reason.VALUE_LIMIT, check(policy(10,"999",20,"2000",2,"100"), funded(),order(INSTRUMENT,OrderSide.BUY,10),"1000"));
        assertEquals(Reason.EXPOSURE_LIMIT, check(policy(10,"1000",9,"2000",2,"100"),funded(),order(INSTRUMENT,OrderSide.BUY,10),"1000"));
        assertEquals(Reason.EXPOSURE_LIMIT, check(policy(10,"1000",20,"999",2,"100"),funded(),order(INSTRUMENT,OrderSide.BUY,10),"1000"));
        assertEquals(Reason.CAPITAL_UNAVAILABLE, check(POLICY,funded(),order(INSTRUMENT,OrderSide.BUY,1),"99"));
        assertEquals(Reason.CAPITAL_UNAVAILABLE, check(POLICY,funded(),order(INSTRUMENT,OrderSide.BUY,1),"10000"));
    }
    @Test void pendingBuysConsumeExposureAndDistinctPositionCapacity() {
        var reserved = funded().reserve("pending", order(INSTRUMENT,OrderSide.BUY,10),d("1000"));
        assertEquals(Reason.EXPOSURE_LIMIT,check(policy(10,"1000",15,"5000",2,"100"),reserved,order(INSTRUMENT,OrderSide.BUY,10),"1000"));
        var second = new InstrumentId(UUID.randomUUID());
        var result = evaluator(NOW).evaluate(Optional.of(policy(10,"1000",20,"5000",1,"100")),reserved,
                order(second,OrderSide.BUY,1),d("100"),Map.of(INSTRUMENT,new Mark(d("100"),NOW),second,new Mark(d("100"),NOW)),SESSION,false,true,false);
        assertEquals(Reason.CONCURRENT_POSITION_LIMIT,result.reason());
    }
    @Test void staleFutureAndMissingMarksRejectIncludingUnrelatedOpenInventory() {
        var order=order(INSTRUMENT,OrderSide.BUY,1);
        for(var marks:List.of(Map.<InstrumentId,Mark>of(),Map.of(INSTRUMENT,new Mark(d("100"),NOW.minusSeconds(11))),
                Map.of(INSTRUMENT,new Mark(d("100"),NOW.plusNanos(1))))) {
            assertEquals(Reason.STALE_MARK,evaluator(NOW).evaluate(Optional.of(POLICY),funded(),order,d("100"),marks,SESSION,false,true,false).reason());
        }
        assertEquals(Reason.APPROVED,evaluator(NOW).evaluate(Optional.of(POLICY),funded(),order,d("100"),
                Map.of(INSTRUMENT,new Mark(d("100"),NOW.minusSeconds(10))),SESSION,false,true,false).reason());
    }
    @Test void exactCutoffPermitsOnlyOwnedUnitReductionAndDeadlineBlocksAll() {
        var cutoff=evaluator(SESSION.entryCutoff()); var ledger=bought();
        var fresh=Map.of(INSTRUMENT,new Mark(d("100"),SESSION.entryCutoff()));
        assertEquals(Reason.ENTRY_CUTOFF,cutoff.evaluate(Optional.of(POLICY),ledger,order(INSTRUMENT,OrderSide.BUY,1),d("100"),fresh,SESSION,false,true,false).reason());
        assertTrue(cutoff.evaluate(Optional.of(POLICY),ledger,order(INSTRUMENT,OrderSide.SELL,5),BigDecimal.ZERO,fresh,SESSION,false,true,false).approved());
        assertEquals(Reason.OWNED_UNITS_UNAVAILABLE,check(POLICY,ledger,order(INSTRUMENT,OrderSide.SELL,6),"0"));
        assertEquals(Reason.SESSION_CLOSED,evaluator(SESSION.exitDeadline()).evaluate(Optional.of(POLICY),ledger,
                order(INSTRUMENT,OrderSide.SELL,5),BigDecimal.ZERO,marks(),SESSION,false,true,false).reason());
    }
    @Test void dailyLossIncludesUnrealizedLossAndAllowsBoundedReduction() {
        var ledger=bought(); var low=Map.of(INSTRUMENT,new Mark(d("80"),NOW));
        assertEquals(Reason.DAILY_LOSS_LIMIT,evaluator(NOW).evaluate(Optional.of(POLICY),ledger,order(INSTRUMENT,OrderSide.BUY,1),d("100"),low,SESSION,false,true,false).reason());
        assertTrue(evaluator(NOW).evaluate(Optional.of(POLICY),ledger,order(INSTRUMENT,OrderSide.SELL,5),BigDecimal.ZERO,low,SESSION,false,true,false).approved());
    }
    @Test void eodPlansNeverErasePositionsOrManufactureFills() {
        var ledger=bought(); var entry=order(INSTRUMENT,OrderSide.BUY,1); var exit=order(INSTRUMENT,OrderSide.SELL,1);
        ledger=ledger.reserve("pending-entry",entry,d("100")).reserve("pending-exit",exit,BigDecimal.ZERO);
        var cutoff=evaluator(SESSION.entryCutoff()).planEod(ledger,SESSION,false);
        assertEquals(Set.of(entry.id()),cutoff.cancelReservations()); assertTrue(cutoff.reducingOnly());
        var deadline=evaluator(SESSION.exitDeadline()).planEod(ledger,SESSION,false);
        assertEquals(Set.of(entry.id(),exit.id()),deadline.cancelReservations());
        assertEquals(Set.of(INSTRUMENT),deadline.unresolvedPositions()); assertTrue(deadline.blockNextSession());
        assertEquals(5,ledger.positions().get(INSTRUMENT).quantity()); assertEquals(1,ledger.fills().size());
        assertEquals(Set.of(entry.id(),exit.id()),evaluator(NOW).planEod(ledger,SESSION,true).cancelReservations());
    }
}
