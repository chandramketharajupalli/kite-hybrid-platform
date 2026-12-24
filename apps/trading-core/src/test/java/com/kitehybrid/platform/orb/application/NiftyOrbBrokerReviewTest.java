package com.kitehybrid.platform.orb.application;

import com.kitehybrid.platform.broker.domain.read.BrokerOrder;
import com.kitehybrid.platform.broker.domain.read.BrokerPosition;
import com.kitehybrid.platform.broker.domain.read.BrokerPositions;
import com.kitehybrid.platform.broker.domain.read.BrokerTrade;
import com.kitehybrid.platform.broker.domain.read.TradingReadTypes;
import com.kitehybrid.platform.instrument.domain.BrokerInstrumentId;
import com.kitehybrid.platform.instrument.domain.Instrument;
import com.kitehybrid.platform.instrument.domain.InstrumentSnapshot;
import com.kitehybrid.platform.instrument.domain.InstrumentType;
import com.kitehybrid.platform.orb.domain.NiftyOrbEntryRisk.Scope;
import com.kitehybrid.platform.orb.domain.NiftyOrbStrategy.Range;
import com.kitehybrid.platform.order.domain.command.OrderProduct;
import com.kitehybrid.platform.order.domain.command.OrderSide;
import com.kitehybrid.platform.order.domain.command.OrderType;
import com.kitehybrid.platform.order.domain.command.OrderValidity;
import com.kitehybrid.platform.order.domain.command.OrderVariety;
import com.kitehybrid.platform.order.domain.command.PlaceOrder;
import com.kitehybrid.platform.shared.domain.BrokerCorrelationId;
import com.kitehybrid.platform.shared.domain.Identifiers.InstrumentId;
import com.kitehybrid.platform.shared.domain.Identifiers.OrderId;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class NiftyOrbBrokerReviewTest {
    private static final Instant CLAIMED = Instant.parse("2026-12-21T04:05:00Z");
    private static final Instant UPDATED = CLAIMED.plusSeconds(2);
    private static final Instant NOW = CLAIMED.plusSeconds(7);
    private static final LocalDate DAY = LocalDate.of(2026, 12, 21);
    private static final UUID SESSION_ID = UUID.fromString("3bc9bf46-456c-4b6e-9ca8-0777fc90a160");
    private static final Scope SCOPE = new Scope("mock-owner", SESSION_ID, DAY);
    private static final OrderId ORDER_ID = new OrderId(UUID.fromString("34ff4b2d-f0aa-4bd2-9326-199caeeeade1"));
    private static final InstrumentId INDEX_ID = new InstrumentId(UUID.fromString("72f9d477-2838-4752-8a27-8075d4d2dd6f"));
    private static final BrokerCorrelationId TAG = new BrokerCorrelationId("aaaaaaaaaaaaaaaaaaaa");
    private static final BrokerCorrelationId FOREIGN_TAG = new BrokerCorrelationId("bbbbbbbbbbbbbbbbbbbb");
    private static final BigDecimal PREMIUM = BigDecimal.valueOf(100);
    private static final BigDecimal ZERO = BigDecimal.ZERO;
    private static final Instrument OPTION = option("26000", "1001");
    private static final Instrument OTHER = option("26100", "1002");
    private static final int LOT = 65;
    private static final InstrumentSnapshot MASTER = InstrumentSnapshot.validated(List.of(OPTION, OTHER), 1,
            CLAIMED.minusSeconds(60));
    private static final NiftyOrbBrokerReview MAPPER = new NiftyOrbBrokerReview(Clock.fixed(NOW, ZoneOffset.UTC),
            Duration.ofSeconds(5));

    @Test
    void matchesDurableTagAndExactCommandBeforeCountingDeduplicatedFills() {
        var order = brokerOrder(OPTION, TAG, PREMIUM);
        var trade = fill(PREMIUM);
        var positions = positions(position(OPTION));
        var result = map(capture(SCOPE, true, List.of(order), List.of(trade, trade), positions)).orElseThrow();

        assertThat(result.scope()).isEqualTo(SCOPE);
        assertThat(result.observedAt()).isEqualTo(NOW.minusSeconds(1));
        assertThat(result.ownedUnits()).isEqualTo(LOT);
        assertThat(result.otherExposureOrOrders()).isFalse();
        assertThat(result.orders()).containsOnlyKeys(ORDER_ID);
        assertThat(result.orders().get(ORDER_ID).brokerId()).isEqualTo("broker-order");
        assertThat(result.orders().get(ORDER_ID).fills()).hasSize(1);
    }

    @Test
    void rejectsWrongTagWrongCommandConflictingTradesAndMissingPosition() {
        var order = brokerOrder(OPTION, TAG, PREMIUM);
        var trade = fill(PREMIUM);
        var position = position(OPTION);
        for (var invalid : List.of(
                capture(SCOPE, true, List.of(brokerOrder(OPTION, FOREIGN_TAG, PREMIUM)), List.of(trade), positions(position)),
                capture(SCOPE, true, List.of(brokerOrder(OPTION, TAG, PREMIUM.subtract(BigDecimal.ONE))),
                        List.of(trade), positions(position)),
                capture(SCOPE, true, List.of(brokerOrder(OTHER, TAG, PREMIUM)), List.of(trade), positions(position)),
                capture(SCOPE, true, List.of(order), List.of(trade, fill(PREMIUM.subtract(BigDecimal.ONE))),
                        positions(position)),
                capture(SCOPE, true, List.of(order), List.of(), positions(position)),
                capture(SCOPE, true, List.of(order), List.of(trade), new BrokerPositions(List.of(position), List.of())))) {
            assertThat(map(invalid)).isEmpty();
        }
    }

    @Test
    void holdsUnownedExposureAndRejectsIncompleteOrReplacedSessionEvidence() {
        var order = brokerOrder(OPTION, TAG, PREMIUM);
        var trade = fill(PREMIUM);
        var exposures = positions(position(OPTION), position(OTHER));
        var capture = capture(SCOPE, true, List.of(order), List.of(trade), exposures);
        assertThat(map(capture).orElseThrow().otherExposureOrOrders()).isTrue();

        var replaced = new Scope(SCOPE.accountId(), UUID.fromString("e77ae07b-5318-4e94-8274-84c185019101"), DAY);
        var differentAccount = new Scope("other-owner", SESSION_ID, DAY);
        assertThat(map(capture(replaced, true, List.of(order), List.of(trade), exposures))).isEmpty();
        assertThat(map(capture(differentAccount, true, List.of(order), List.of(trade), exposures))).isEmpty();
        assertThat(map(capture(SCOPE, false, List.of(order), List.of(trade), exposures))).isEmpty();

        var older = new NiftyOrbBrokerReview(Clock.fixed(NOW.plusSeconds(10), ZoneOffset.UTC), Duration.ofSeconds(5));
        assertThat(older.map(SCOPE, Optional.of(session()), MASTER, capture)).isEmpty();
    }

    @Test
    void acceptsExactTriggerPendingStopWithoutExchangeAcknowledgement() {
        var open = session();
        var stopId = new OrderId(UUID.fromString("cdc33c18-f865-493f-9474-64fcc6e302d2"));
        var trigger = BigDecimal.valueOf(80);
        var limit = new BigDecimal("79.95");
        var command = new PlaceOrder("nifty-orb-mock-stop", OPTION.id(), OrderSide.SELL, LOT, OrderType.STOP_LIMIT,
                OrderProduct.INTRADAY, OrderValidity.DAY, Optional.of(limit), Optional.of(trigger), 0, OrderVariety.REGULAR);
        var stop = new NiftyOrbSession.Order(stopId, command, UPDATED, FOREIGN_TAG, Optional.empty(),
                NiftyOrbSession.Status.AWAITING_ACK, List.of());
        var withStop = new NiftyOrbSession(2, SCOPE, open.range(), OPTION, open.entryTimeout(),
                Map.of(NiftyOrbSession.Leg.ENTRY, open.orders().get(NiftyOrbSession.Leg.ENTRY),
                        NiftyOrbSession.Leg.STOP, stop), Set.of(), Optional.empty(), UPDATED, false);
        var brokerStop = new BrokerOrder("broker-stop", Optional.empty(), Optional.empty(), OPTION.id(),
                TradingReadTypes.Side.SELL, TradingReadTypes.OrderType.STOP_LIMIT, TradingReadTypes.Product.INTRADAY,
                TradingReadTypes.Validity.DAY, TradingReadTypes.Variety.REGULAR, TradingReadTypes.OrderStatus.TRIGGER_PENDING,
                LOT, 0, LOT, 0, 0, limit, trigger, ZERO, UPDATED.plusSeconds(1), Optional.empty(),
                Optional.of(FOREIGN_TAG), Optional.empty());
        var evidence = capture(SCOPE, true, List.of(brokerOrder(OPTION, TAG, PREMIUM), brokerStop),
                List.of(fill(PREMIUM)), positions(position(OPTION)));
        var report = MAPPER.map(SCOPE, Optional.of(withStop), MASTER, evidence).orElseThrow();

        assertThat(report.ownedUnits()).isEqualTo(LOT);
        assertThat(report.orders().get(stopId).status()).isEqualTo(NiftyOrbSession.Status.WORKING);
        assertThat(report.orders().get(stopId).fills()).isEmpty();
    }

    @Test
    void nextDayFlatCaptureAcceptsOnlyAnEarlierClosedSameAccountSession() {
        var original = session();
        var priorDay = DAY.minusDays(1);
        var priorScope = new Scope(SCOPE.accountId(), UUID.fromString("e77ae07b-5318-4e94-8274-84c185019101"), priorDay);
        var range = new Range(INDEX_ID, priorDay, original.range().high(), original.range().low());
        var before = original.orders().get(NiftyOrbSession.Leg.ENTRY);
        var terminal = new NiftyOrbSession.Order(before.id(), before.command(), CLAIMED.minusSeconds(86400),
                before.correlationId(), Optional.of("previous"), NiftyOrbSession.Status.REJECTED, List.of());
        var orders = Map.of(NiftyOrbSession.Leg.ENTRY, terminal);
        var prior = new NiftyOrbSession(2, priorScope, range, OPTION, CLAIMED.minusSeconds(86370), orders,
                Set.of(), Optional.empty(), CLAIMED.minusSeconds(86360), true);
        var empty = capture(SCOPE, true, List.of(), List.of(), new BrokerPositions(List.of(), List.of()));
        assertThat(MAPPER.map(SCOPE, Optional.of(prior), MASTER, empty).orElseThrow().orders()).isEmpty();
        var open = new NiftyOrbSession(2, priorScope, range, OPTION, prior.entryTimeout(), orders,
                Set.of(), Optional.empty(), prior.lastReview(), false);
        assertThat(MAPPER.map(SCOPE, Optional.of(open), MASTER, empty)).isEmpty();
    }

    @Test
    void brokerSecondPrecisionRequiresAnExactTagAndDoesNotAdmitAnEarlierSecond() {
        var original = session();
        var before = original.orders().get(NiftyOrbSession.Leg.ENTRY);
        var capture = capture(SCOPE, true, List.of(brokerOrder(OPTION, TAG, PREMIUM)), List.of(fill(PREMIUM)),
                positions(position(OPTION)));
        var withinSecond = new NiftyOrbSession.Order(before.id(), before.command(),
                CLAIMED.plusMillis(1200), before.correlationId(), Optional.empty(), before.status(), List.of());
        var afterSecond = new NiftyOrbSession.Order(before.id(), before.command(),
                CLAIMED.plusSeconds(2), before.correlationId(), Optional.empty(), before.status(), List.of());
        assertThat(MAPPER.map(SCOPE, Optional.of(withEntry(original, withinSecond)), MASTER, capture)).isPresent();
        assertThat(MAPPER.map(SCOPE, Optional.of(withEntry(original, afterSecond)), MASTER, capture)).isEmpty();
    }

    private static NiftyOrbSession withEntry(NiftyOrbSession original, NiftyOrbSession.Order entry) {
        return new NiftyOrbSession(original.version(), SCOPE, original.range(), OPTION, original.entryTimeout(),
                Map.of(NiftyOrbSession.Leg.ENTRY, entry), Set.of(), Optional.empty(), original.lastReview(), false);
    }

    private static Optional<NiftyOrbRuntime.Review> map(NiftyOrbBrokerReview.Capture capture) {
        return MAPPER.map(SCOPE, Optional.of(session()), MASTER, capture);
    }

    private static NiftyOrbSession session() {
        var order = new PlaceOrder("nifty-orb-mock-entry", OPTION.id(), OrderSide.BUY, LOT, OrderType.LIMIT,
                OrderProduct.INTRADAY, OrderValidity.DAY, Optional.of(PREMIUM), Optional.empty(), 0, OrderVariety.REGULAR);
        var pending = new NiftyOrbSession.Order(ORDER_ID, order, CLAIMED, TAG, Optional.empty(),
                NiftyOrbSession.Status.AWAITING_ACK, List.of());
        var range = new Range(INDEX_ID, DAY, BigDecimal.valueOf(26005), BigDecimal.valueOf(25995));
        return new NiftyOrbSession(1, SCOPE, range, OPTION, CLAIMED.plusSeconds(30),
                Map.of(NiftyOrbSession.Leg.ENTRY, pending), Set.of(), Optional.empty(), CLAIMED, false);
    }

    private static BrokerOrder brokerOrder(Instrument instrument, BrokerCorrelationId tag, BigDecimal price) {
        return new BrokerOrder("broker-order", Optional.of("exchange-order"), Optional.empty(), instrument.id(),
                TradingReadTypes.Side.BUY, TradingReadTypes.OrderType.LIMIT, TradingReadTypes.Product.INTRADAY,
                TradingReadTypes.Validity.DAY, TradingReadTypes.Variety.REGULAR, TradingReadTypes.OrderStatus.FILLED,
                LOT, LOT, 0, 0, 0, price, ZERO, PREMIUM, CLAIMED.plusSeconds(1), Optional.of(UPDATED),
                Optional.of(tag), Optional.of(UPDATED));
    }

    private static BrokerTrade fill(BigDecimal price) {
        return new BrokerTrade("broker-fill", "broker-order", Optional.of("exchange-order"), OPTION.id(),
                TradingReadTypes.Side.BUY, TradingReadTypes.Product.INTRADAY, LOT, price, UPDATED, Optional.of(UPDATED));
    }

    private static BrokerPosition position(Instrument option) {
        var buy = new BrokerPosition.SideTotals(LOT, PREMIUM, PREMIUM.multiply(BigDecimal.valueOf(LOT)));
        var sell = new BrokerPosition.SideTotals(0, ZERO, ZERO);
        return new BrokerPosition(option.id(), TradingReadTypes.Product.INTRADAY, LOT, 0, BigDecimal.ONE,
                PREMIUM, PREMIUM, PREMIUM, buy.value(), ZERO, ZERO, ZERO, ZERO, buy, sell, buy, sell);
    }

    private static BrokerPositions positions(BrokerPosition... rows) {
        return new BrokerPositions(List.of(rows), List.of(rows));
    }

    private static NiftyOrbBrokerReview.Capture capture(Scope scopeAtEnd, boolean complete, List<BrokerOrder> orders,
                                                       List<BrokerTrade> trades, BrokerPositions positions) {
        return new NiftyOrbBrokerReview.Capture(SCOPE, scopeAtEnd, complete, CLAIMED.plusSeconds(3),
                CLAIMED.plusSeconds(4), CLAIMED.plusSeconds(5), CLAIMED.plusSeconds(6), orders, trades, positions);
    }

    private static Instrument option(String strike, String token) {
        return Instrument.create(new BrokerInstrumentId("ZERODHA", token), "NIFTY26DEC" + strike + "CE", "NFO",
                "OPTIONS", InstrumentType.CALL_OPTION, Optional.of(LocalDate.of(2026, 12, 29)),
                Optional.of(new BigDecimal(strike)), new BigDecimal("0.05"), LOT);
    }
}
