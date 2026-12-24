package com.kitehybrid.platform.orb.application;

import com.kitehybrid.platform.broker.domain.read.BrokerPositions;
import com.kitehybrid.platform.instrument.domain.BrokerInstrumentId;
import com.kitehybrid.platform.instrument.domain.Instrument;
import com.kitehybrid.platform.instrument.domain.InstrumentSnapshot;
import com.kitehybrid.platform.instrument.domain.InstrumentType;
import com.kitehybrid.platform.orb.application.NiftyOrbAccountCapture.Capture;
import com.kitehybrid.platform.orb.application.NiftyOrbAccountCapture.Entitlement;
import com.kitehybrid.platform.orb.domain.NiftyOrbEntryRisk.EligibleFunds;
import com.kitehybrid.platform.orb.domain.NiftyOrbEntryRisk.EvidenceWindow;
import com.kitehybrid.platform.orb.domain.NiftyOrbEntryRisk.Funding;
import com.kitehybrid.platform.orb.domain.NiftyOrbEntryRisk.FundingRequest;
import com.kitehybrid.platform.orb.domain.NiftyOrbEntryRisk.MarginAndChargeSample;
import com.kitehybrid.platform.orb.domain.NiftyOrbEntryRisk.ReviewedChargeBound;
import com.kitehybrid.platform.orb.domain.NiftyOrbEntryRisk.Scope;
import com.kitehybrid.platform.order.domain.command.OrderProduct;
import com.kitehybrid.platform.order.domain.command.OrderSide;
import com.kitehybrid.platform.order.domain.command.OrderType;
import com.kitehybrid.platform.order.domain.command.OrderValidity;
import com.kitehybrid.platform.order.domain.command.OrderVariety;
import com.kitehybrid.platform.order.domain.command.PlaceOrder;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class NiftyOrbAccountCaptureTest {
    private static final Instant NOW = Instant.parse("2026-12-23T04:05:00Z");
    private static final Scope SCOPE = new Scope("mock-orb-owner", new UUID(0, 1), LocalDate.of(2026, 12, 23));
    private static final Scope OTHER_SESSION = new Scope(SCOPE.accountId(), new UUID(0, 2), SCOPE.tradingDay());
    private static final Scope OTHER_ACCOUNT = new Scope("different-mock-owner", SCOPE.sessionId(), SCOPE.tradingDay());
    private static final Instrument CALL = Instrument.create(new BrokerInstrumentId("ZERODHA", "35"),
            "NIFTY26DEC26000CE", "NFO", "OPTIONS", InstrumentType.CALL_OPTION,
            Optional.of(LocalDate.of(2026, 12, 29)), Optional.of(BigDecimal.valueOf(26000)), new BigDecimal("0.05"), 65);
    private static final Instrument REMAPPED_CALL = Instrument.create(new BrokerInstrumentId("ZERODHA", "36"),
            CALL.tradingSymbol(), CALL.exchange(), CALL.segment(), CALL.type(),
            CALL.expiry(), CALL.strike(), CALL.tickSize(), CALL.lotSize());
    private static final InstrumentSnapshot MASTER = InstrumentSnapshot.validated(List.of(CALL), 1, NOW.minusSeconds(60));

    private final NiftyOrbAccountCapture account = new NiftyOrbAccountCapture(
            Clock.fixed(NOW, ZoneOffset.UTC), Duration.ofSeconds(5));

    @Test
    void freshAuthenticatedCaptureProducesScopedFlatReview() {
        var capture = new Capture(broker(SCOPE, true, NOW.minusSeconds(4)), entitlement(SCOPE, NOW.minusSeconds(4), true));
        var review = account.review(SCOPE, Optional.empty(), MASTER, capture).orElseThrow();

        assertThat(review.scope()).isEqualTo(SCOPE);
        assertThat(review.ownedUnits()).isZero();
        assertThat(review.otherExposureOrOrders()).isFalse();
        assertThat(review.orders()).isEmpty();
        assertThat(account.entryEligible(SCOPE, capture)).isTrue();
    }

    @Test
    void missingStaleOrMismatchedEntitlementBlocksEntryButPreservesFreshReconciliation() {
        var broker = broker(SCOPE, true, NOW.minusSeconds(4));
        assertThat(account.entryEligible(SCOPE, null)).isFalse();
        assertThat(account.review(SCOPE, Optional.empty(), MASTER, null)).isEmpty();
        assertThat(account.entryEligible(SCOPE, new Capture(broker, null))).isFalse();
        assertThat(account.review(SCOPE, Optional.empty(), MASTER, new Capture(broker, null))).isPresent();

        for (var rejected : List.of(
                entitlement(OTHER_SESSION, NOW.minusSeconds(4), true),
                entitlement(OTHER_ACCOUNT, NOW.minusSeconds(4), true),
                entitlement(SCOPE, NOW.minusSeconds(6), true),
                entitlement(SCOPE, NOW, true),
                entitlement(SCOPE, NOW.plusSeconds(1), true),
                entitlement(SCOPE, NOW.minusSeconds(4), false))) {
            var capture = new Capture(broker, rejected);
            assertThat(account.entryEligible(SCOPE, capture)).isFalse();
            assertThat(account.review(SCOPE, Optional.empty(), MASTER, capture)).isPresent();
        }
    }

    @Test
    void incompleteStaleOrReplacedBrokerCaptureDeniesEntryAndReconciliation() {
        var permission = entitlement(SCOPE, NOW.minusSeconds(4), true);
        for (var rejected : List.of(
                broker(OTHER_SESSION, true, NOW.minusSeconds(4)),
                broker(SCOPE, false, NOW.minusSeconds(4)),
                broker(SCOPE, true, NOW.minusSeconds(6)))) {
            var capture = new Capture(rejected, permission);
            assertThat(account.entryEligible(SCOPE, capture)).isFalse();
            assertThat(account.review(SCOPE, Optional.empty(), MASTER, capture)).isEmpty();
        }
    }

    @Test
    void fundingRequiresExactContractMappingCommandScopeAndChronology() {
        var capture = new Capture(broker(SCOPE, true, NOW.minusSeconds(4)), entitlement(SCOPE, NOW.minusSeconds(4), true));
        var order = order("100");
        var valid = funding(SCOPE, CALL, order, NOW, NOW.plusSeconds(1));
        assertThat(account.entryFunding(SCOPE, capture, CALL, order, valid)).contains(valid);
        assertThat(account.entryFunding(SCOPE, capture, CALL, order, null)).isEmpty();

        for (var rejected : List.of(
                funding(OTHER_ACCOUNT, CALL, order, NOW, NOW.plusSeconds(1)),
                funding(OTHER_SESSION, CALL, order, NOW, NOW.plusSeconds(1)),
                funding(SCOPE, REMAPPED_CALL, order, NOW, NOW.plusSeconds(1)),
                funding(SCOPE, CALL, order("100.05"), NOW, NOW.plusSeconds(1)),
                funding(SCOPE, CALL, order, NOW.minusSeconds(2), NOW.plusSeconds(1)),
                funding(SCOPE, CALL, order, NOW.plusSeconds(1), NOW.plusSeconds(2)),
                funding(SCOPE, CALL, order, NOW, NOW))) {
            assertThat(account.entryFunding(SCOPE, capture, CALL, order, rejected)).isEmpty();
        }
    }

    @Test
    void eachFundingConstituentMustFollowTheScopedPositionsCapture() {
        var capture = new Capture(broker(SCOPE, true, NOW.minusSeconds(4)), entitlement(SCOPE, NOW.minusSeconds(4), true));
        var order = order("100");
        var current = funding(SCOPE, CALL, order, NOW, NOW.plusSeconds(1));
        var older = funding(SCOPE, CALL, order, NOW.minusSeconds(2), NOW.plusSeconds(1));

        for (var rejected : List.of(
                new Funding(older.eligibleFunds(), current.calculation(), current.chargeBound()),
                new Funding(current.eligibleFunds(), older.calculation(), current.chargeBound()),
                new Funding(current.eligibleFunds(), current.calculation(), older.chargeBound()),
                new Funding(null, current.calculation(), null))) {
            assertThat(account.entryFunding(SCOPE, capture, CALL, order, rejected)).isEmpty();
        }
        assertThat(account.entryFunding(SCOPE, capture, CALL, order, current)).contains(current);
    }

    private static NiftyOrbBrokerReview.Capture broker(Scope end, boolean complete, Instant startedAt) {
        return new NiftyOrbBrokerReview.Capture(SCOPE, end, complete, startedAt, NOW.minusSeconds(3),
                NOW.minusSeconds(2), NOW.minusSeconds(1), List.of(), List.of(), new BrokerPositions(List.of(), List.of()));
    }

    private static Entitlement entitlement(Scope scope, Instant observedAt, boolean misAllowed) {
        return new Entitlement(scope, observedAt, true, misAllowed, true, true);
    }

    private static PlaceOrder order(String price) {
        return new PlaceOrder("mock-orb-entry", CALL.id(), OrderSide.BUY, CALL.lotSize(), OrderType.LIMIT,
                OrderProduct.INTRADAY, OrderValidity.DAY, Optional.of(new BigDecimal(price)), Optional.empty(),
                0, OrderVariety.REGULAR);
    }

    private static Funding funding(Scope scope, Instrument contract, PlaceOrder order, Instant at, Instant expiry) {
        var evidence = new EvidenceWindow(new FundingRequest(scope, contract, order), at, expiry);
        var premium = order.limitPrice().orElseThrow().multiply(BigDecimal.valueOf(order.quantity()));
        return new Funding(new EligibleFunds(evidence, true, true, true, true, true,
                BigDecimal.valueOf(10000), BigDecimal.valueOf(10000), BigDecimal.ZERO),
                new MarginAndChargeSample(evidence, premium, BigDecimal.TEN, BigDecimal.TEN, BigDecimal.TEN),
                new ReviewedChargeBound(evidence, true, BigDecimal.valueOf(20), BigDecimal.valueOf(25)));
    }
}
