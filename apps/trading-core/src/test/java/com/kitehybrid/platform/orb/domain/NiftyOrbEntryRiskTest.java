package com.kitehybrid.platform.orb.domain;

import com.kitehybrid.platform.instrument.domain.BrokerInstrumentId;
import com.kitehybrid.platform.instrument.domain.Instrument;
import com.kitehybrid.platform.instrument.domain.InstrumentType;
import com.kitehybrid.platform.marketdata.domain.Tick;
import com.kitehybrid.platform.orb.domain.NiftyOrbEntryRisk.EligibleFunds;
import com.kitehybrid.platform.orb.domain.NiftyOrbEntryRisk.EvidenceWindow;
import com.kitehybrid.platform.orb.domain.NiftyOrbEntryRisk.Funding;
import com.kitehybrid.platform.orb.domain.NiftyOrbEntryRisk.FundingRequest;
import com.kitehybrid.platform.orb.domain.NiftyOrbEntryRisk.Limits;
import com.kitehybrid.platform.orb.domain.NiftyOrbEntryRisk.MarginAndChargeSample;
import com.kitehybrid.platform.orb.domain.NiftyOrbEntryRisk.ReviewedChargeBound;
import com.kitehybrid.platform.orb.domain.NiftyOrbEntryRisk.Scope;
import com.kitehybrid.platform.orb.domain.NiftyOrbEntryRisk.Status;
import com.kitehybrid.platform.order.domain.command.OrderProduct;
import com.kitehybrid.platform.order.domain.command.OrderSide;
import com.kitehybrid.platform.order.domain.command.OrderType;
import com.kitehybrid.platform.order.domain.command.OrderValidity;
import com.kitehybrid.platform.order.domain.command.OrderVariety;
import com.kitehybrid.platform.order.domain.command.PlaceOrder;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NiftyOrbEntryRiskTest {
    private static final Instant NOW = Instant.parse("2026-12-28T04:05:00Z");
    private static final LocalDate DAY = LocalDate.of(2026, 12, 28);
    private static final UUID SESSION = UUID.fromString("c52283a4-51a4-4bd5-927a-f742a3998a4e");
    private static final Scope SCOPE = new Scope("mock-account", SESSION, DAY);
    private static final int LOT = 65;
    private static final Instrument CE = option("NIFTY2710526000CE", "301", InstrumentType.CALL_OPTION);
    private static final Instrument PE = option("NIFTY2710526000PE", "302", InstrumentType.PUT_OPTION);
    private static final Instrument RESERVED_CE = Instrument.create(new BrokerInstrumentId("ZERODHA", "303"),
            "NIFTY26DEC24350CE", "NFO", "OPTIONS", InstrumentType.CALL_OPTION,
            Optional.of(LocalDate.of(2026, 12, 29)), Optional.of(money("24350")), money("0.05"), LOT);
    private static final Limits LIMITS = limits("6500", "6700");

    @Test
    void bothRightsRequireOneLotAndBudgetForFullPremiumAndCosts() {
        for (var contract : List.of(CE, PE)) {
            var order = order(contract, LOT, "100");
            var result = NiftyOrbEntryRisk.assess(contract, order, SCOPE,
                    quote(contract, NOW.minusSeconds(1), "99.95", "100"), approvedFunding(contract, order),
                    LIMITS, NOW, false);
            assertTrue(result.approved());
            var exposure = result.exposure().orElseThrow();
            assertThat(exposure.premiumCommitment()).isEqualByComparingTo("6500");
            assertThat(exposure.fullLossWithCosts()).isEqualByComparingTo("6550");
            assertThat(exposure.dailyRiskAfterOrder()).isEqualByComparingTo("6650");
        }
        var quote = validQuote();
        var order = order(CE, LOT, "100");
        var funding = approvedFunding(CE, order);
        assertEquals(Status.UNSUPPORTED_ENTRY, assess(order(CE, 1, "100"), quote, funding, LIMITS, false));
        assertEquals(Status.UNSUPPORTED_ENTRY, assess(order(CE, LOT * 2L, "100"), quote, funding, LIMITS, false));
        assertEquals(Status.UNSUPPORTED_ENTRY, assess(order(CE, LOT, "100.01"), quote, funding, LIMITS, false));
        assertEquals(Status.PREMIUM_LIMIT, assess(order, quote, funding, limits("6499", "6700"), false));
        assertEquals(Status.DAILY_RISK_LIMIT, assess(order, quote, funding, limits("6500", "6649"), false));
        assertEquals(Status.LIMITS_UNAVAILABLE, assess(order, quote, funding, limits("0", "6700"), false));
    }

    @Test
    void freshExactDepthAndAskAreRequired() {
        var order = order(CE, LOT, "100");
        var funding = approvedFunding(CE, order);
        for (var invalid : List.of(
                new Tick(CE.id(), money("100"), NOW),
                quote(PE, NOW, "99.95", "100"),
                quote(CE, NOW.minusSeconds(6), "99.95", "100"),
                quote(CE, NOW.plusSeconds(1), "99.95", "100"),
                quote(CE, NOW, "100.05", "100"),
                quote(CE, NOW, "99.99", "100"))) {
            assertEquals(Status.INVALID_QUOTE, assess(order, invalid, funding, LIMITS, false));
        }
        assertEquals(Status.SPREAD_LIMIT, assess(order, quote(CE, NOW, "99.65", "100"), funding, LIMITS, false));
        assertEquals(Status.PRICE_MISMATCH, assess(order, quote(CE, NOW, "100", "100.05"), funding, LIMITS, false));
    }

    @Test
    void exactAccountSessionInstrumentAndOrderFundingAreRequired() {
        var order = order(CE, LOT, "100");
        for (var invalid : List.of(
                funding(new Scope("other-account", SESSION, DAY), CE, order, NOW, NOW.plusSeconds(1), true, "7000", "7000"),
                funding(new Scope(SCOPE.accountId(), UUID.fromString("60c79fdd-cc2a-4f51-bfb1-832670bf466d"), DAY),
                        CE, order, NOW, NOW.plusSeconds(1), true, "7000", "7000"),
                funding(SCOPE, PE, order, NOW, NOW.plusSeconds(1), true, "7000", "7000"),
                approvedFunding(CE, order(CE, LOT, "100.05")),
                funding(SCOPE, CE, order, NOW.minusSeconds(11), NOW.plusSeconds(1), true, "7000", "7000"),
                funding(SCOPE, CE, order, NOW.plusSeconds(1), NOW.plusSeconds(2), true, "7000", "7000"),
                funding(SCOPE, CE, order, NOW.minusSeconds(1), NOW, true, "7000", "7000"))) {
            assertEquals(Status.INVALID_FUNDING, assess(order, validQuote(), invalid, LIMITS, false));
        }
    }

    @Test
    void missingPermissionCashMarginOrHaltClearanceDeniesEntry() {
        var order = order(CE, LOT, "100");
        var quote = validQuote();
        assertEquals(Status.HALTED, assess(order, quote, approvedFunding(CE, order), LIMITS, true));
        assertEquals(Status.ENTITLEMENT_DENIED, assess(order, quote,
                funding(SCOPE, CE, order, NOW, NOW.plusSeconds(1), false, "7000", "7000"), LIMITS, false));
        assertEquals(Status.INSUFFICIENT_CASH, assess(order, quote,
                funding(SCOPE, CE, order, NOW, NOW.plusSeconds(1), true, "6549", "7000"), LIMITS, false));
        assertEquals(Status.INSUFFICIENT_MARGIN, assess(order, quote,
                funding(SCOPE, CE, order, NOW, NOW.plusSeconds(1), true, "7000", "6549"), LIMITS, false));
    }

    @Test
    void completeCalculationStillRequiresIndependentEligibleFundsAndReviewedChargeCaps() {
        var order = order(RESERVED_CE, LOT, "100");
        var quote = quote(RESERVED_CE, NOW.minusSeconds(1), "99.95", "100");
        var funding = approvedFunding(RESERVED_CE, order);
        var funds = funding.eligibleFunds();
        var sample = funding.calculation();
        var bound = funding.chargeBound();
        var window = funds.evidence();

        for (var invalid : List.of(
                new Funding(null, sample, bound),
                new Funding(funds, null, bound),
                new Funding(funds, sample, null),
                new Funding(funds, sample, new ReviewedChargeBound(window, false, money("22"), money("28"))),
                new Funding(funds, sample, new ReviewedChargeBound(window, true, money("18.99"), money("28"))),
                new Funding(funds, sample, new ReviewedChargeBound(window, true, money("22"), money("20.99"))),
                new Funding(funds, new MarginAndChargeSample(window, money("6500"), money("23"), money("19"),
                        money("21")), bound),
                new Funding(funds, new MarginAndChargeSample(window, money("6499.95"), money("18"), money("19"),
                        money("21")), bound))) {
            assertEquals(Status.INVALID_FUNDING, NiftyOrbEntryRisk.assess(RESERVED_CE, order, SCOPE, quote,
                    invalid, LIMITS, NOW, false).status());
        }

        var ineligible = new Funding(eligibleFunds(window, false, true, "7000", "7000"), sample, bound);
        assertEquals(Status.ENTITLEMENT_DENIED, NiftyOrbEntryRisk.assess(RESERVED_CE, order, SCOPE, quote,
                ineligible, LIMITS, NOW, false).status());
        assertTrue(NiftyOrbEntryRisk.assess(RESERVED_CE, order, SCOPE, quote, funding, LIMITS, NOW, false).approved());
    }

    @Test
    void everyProofBindsTheExactRequestAndRemainsIndependentlyFresh() {
        var order = order(CE, LOT, "100");
        var funding = approvedFunding(CE, order);
        var request = funding.eligibleFunds().evidence().request();
        var otherOrder = new PlaceOrder("different-entry", CE.id(), OrderSide.BUY, LOT, OrderType.LIMIT,
                OrderProduct.INTRADAY, OrderValidity.DAY, order.limitPrice(), Optional.empty(), 0, OrderVariety.REGULAR);
        var otherSession = UUID.fromString("60c79fdd-cc2a-4f51-bfb1-832670bf466d");

        for (var window : List.of(
                window(new FundingRequest(new Scope("other-account", SESSION, DAY), CE, order)),
                window(new FundingRequest(new Scope(SCOPE.accountId(), otherSession, DAY), CE, order)),
                window(new FundingRequest(new Scope(SCOPE.accountId(), SESSION, DAY.minusDays(1)), CE, order)),
                window(new FundingRequest(SCOPE, PE, order)),
                window(new FundingRequest(SCOPE, CE, otherOrder)),
                window(new FundingRequest(SCOPE, CE, order(CE, LOT, "100.05"))),
                new EvidenceWindow(request, NOW.minusSeconds(11), NOW.plusSeconds(1)),
                new EvidenceWindow(request, NOW.plusSeconds(1), NOW.plusSeconds(2)),
                new EvidenceWindow(request, NOW.minusSeconds(1), NOW))) {
            for (var invalid : List.of(
                    new Funding(eligibleFunds(window, true, true, "7000", "7000"), funding.calculation(),
                            funding.chargeBound()),
                    new Funding(funding.eligibleFunds(), calculation(window), funding.chargeBound()),
                    new Funding(funding.eligibleFunds(), funding.calculation(), chargeBound(window)))) {
                assertEquals(Status.INVALID_FUNDING, assess(order, validQuote(), invalid, LIMITS, false));
            }
        }
    }

    private static NiftyOrbEntryRisk.Status assess(PlaceOrder order, Tick quote, Funding funding, Limits limits,
                                                  boolean halted) {
        return NiftyOrbEntryRisk.assess(CE, order, SCOPE, quote, funding, limits, NOW, halted).status();
    }

    private static Funding approvedFunding(Instrument instrument, PlaceOrder order) {
        return funding(SCOPE, instrument, order, NOW.minusSeconds(1), NOW.plusSeconds(1), true, "7000", "7000");
    }

    private static Funding funding(Scope scope, Instrument instrument, PlaceOrder order, Instant seen, Instant expiry,
                                   boolean sl, String cash, String margin) {
        var window = new EvidenceWindow(new FundingRequest(scope, instrument, order), seen, expiry);
        return new Funding(eligibleFunds(window, true, sl, cash, margin), calculation(window), chargeBound(window));
    }

    private static EvidenceWindow window(FundingRequest request) {
        return new EvidenceWindow(request, NOW.minusSeconds(1), NOW.plusSeconds(1));
    }

    private static EligibleFunds eligibleFunds(EvidenceWindow window, boolean eligible, boolean sl, String cash,
                                                String margin) {
        return new EligibleFunds(window, eligible, true, true, true, sl, money(cash), money(margin), money("100"));
    }

    private static MarginAndChargeSample calculation(EvidenceWindow window) {
        return new MarginAndChargeSample(window, money("6500"), money("18"), money("19"), money("21"));
    }

    private static ReviewedChargeBound chargeBound(EvidenceWindow window) {
        return new ReviewedChargeBound(window, true, money("22"), money("28"));
    }

    private static PlaceOrder order(Instrument contract, long quantity, String price) {
        return new PlaceOrder("orb-entry", contract.id(), OrderSide.BUY, quantity, OrderType.LIMIT,
                OrderProduct.INTRADAY, OrderValidity.DAY, Optional.of(money(price)), Optional.empty(), 0,
                OrderVariety.REGULAR);
    }

    private static Tick validQuote() { return quote(CE, NOW.minusSeconds(1), "99.95", "100"); }

    private static Tick quote(Instrument contract, Instant seen, String bid, String ask) {
        return new Tick(contract.id(), money("100"), seen, Optional.of(seen), Optional.empty(),
                Optional.of(new Tick.Depth(List.of(new Tick.Level(money(bid), LOT, 1)),
                        List.of(new Tick.Level(money(ask), LOT, 1)))));
    }

    private static Instrument option(String symbol, String token, InstrumentType type) {
        return Instrument.create(new BrokerInstrumentId("ZERODHA", token), symbol, "NFO", "OPTIONS", type,
                Optional.of(LocalDate.of(2027, 1, 5)), Optional.of(money("26000")), money("0.05"), LOT);
    }

    private static Limits limits(String premium, String daily) {
        return new Limits(Duration.ofSeconds(5), Duration.ofSeconds(10), money("0.15"), money(premium), money(daily));
    }

    private static BigDecimal money(String amount) { return new BigDecimal(amount); }
}
