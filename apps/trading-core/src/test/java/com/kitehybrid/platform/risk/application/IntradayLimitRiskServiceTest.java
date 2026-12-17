package com.kitehybrid.platform.risk.application;

import com.kitehybrid.platform.broker.application.read.BrokerHoldingsProvider;
import com.kitehybrid.platform.broker.application.read.BrokerMarginsProvider;
import com.kitehybrid.platform.broker.application.read.BrokerOrdersProvider;
import com.kitehybrid.platform.broker.application.read.BrokerPositionsProvider;
import com.kitehybrid.platform.broker.application.read.OrderMarginEstimator;
import com.kitehybrid.platform.broker.domain.read.BrokerMargins;
import com.kitehybrid.platform.broker.domain.read.BrokerPositions;
import com.kitehybrid.platform.broker.domain.read.OrderMarginQuote;
import com.kitehybrid.platform.broker.domain.read.OrderMarginQuote.Request;
import com.kitehybrid.platform.broker.domain.read.TradingReadTypes;
import com.kitehybrid.platform.instrument.application.InstrumentRegistry;
import com.kitehybrid.platform.instrument.domain.BrokerInstrumentId;
import com.kitehybrid.platform.instrument.domain.Instrument;
import com.kitehybrid.platform.instrument.domain.InstrumentSnapshot;
import com.kitehybrid.platform.instrument.domain.InstrumentType;
import com.kitehybrid.platform.marketdata.application.LatestMarketDataStore;
import com.kitehybrid.platform.marketdata.application.MarketDataGateway;
import com.kitehybrid.platform.marketdata.application.MarketDataHealth;
import com.kitehybrid.platform.marketdata.domain.Tick;
import com.kitehybrid.platform.order.application.CurrentAccountExecutionChecks;
import com.kitehybrid.platform.order.application.ExecutionDenialReason;
import com.kitehybrid.platform.order.domain.OrderRecord;
import com.kitehybrid.platform.order.domain.OrderState;
import com.kitehybrid.platform.order.domain.command.OrderProduct;
import com.kitehybrid.platform.order.domain.command.OrderSide;
import com.kitehybrid.platform.order.domain.command.OrderType;
import com.kitehybrid.platform.order.domain.command.OrderValidity;
import com.kitehybrid.platform.order.domain.command.OrderVariety;
import com.kitehybrid.platform.order.domain.command.PlaceOrder;
import com.kitehybrid.platform.risk.domain.PositiveReferencePriceRiskRule;
import com.kitehybrid.platform.risk.domain.RiskDecision;
import com.kitehybrid.platform.risk.domain.RiskEngine;
import com.kitehybrid.platform.risk.domain.RiskLimits;
import com.kitehybrid.platform.risk.domain.RiskReason;
import com.kitehybrid.platform.shared.domain.Identifiers.InstrumentId;
import com.kitehybrid.platform.shared.domain.Identifiers.OrderId;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import static com.kitehybrid.platform.risk.domain.RiskReason.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class IntradayLimitRiskServiceTest {
    private static final Instant NOW = Instant.parse("2026-12-17T06:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
    private static final Duration MAX_AGE = Duration.ofSeconds(5);
    private static final BigDecimal LIMIT_PRICE = new BigDecimal("125.15");
    private static final BigDecimal ZERO = BigDecimal.ZERO;
    private static final long QUANTITY = 10;
    private static final Instrument INFY = Instrument.create(
            new BrokerInstrumentId("SYNTHETIC", "MOCK-INFY"), "INFY", "NSE", "CASH", InstrumentType.CASH,
            Optional.empty(), Optional.empty(), new BigDecimal("0.05"), 1);

    private final OrderRecord order = new OrderRecord(new OrderId(UUID.randomUUID()),
            new PlaceOrder("synthetic-nse-limit", INFY.id(), OrderSide.BUY, QUANTITY, OrderType.LIMIT,
                    OrderProduct.INTRADAY, OrderValidity.DAY, Optional.of(LIMIT_PRICE), Optional.empty(),
                    0, OrderVariety.REGULAR),
            OrderState.VALIDATED, Optional.empty(), Optional.empty(), NOW, NOW, 1);
    private final RiskDecisionStore decisions = mock(RiskDecisionStore.class);
    private final AtomicBoolean halted = new AtomicBoolean();
    private final InstrumentRegistry instruments = mock(InstrumentRegistry.class);
    private final LatestMarketDataStore market = mock(LatestMarketDataStore.class);
    private final BrokerPositionsProvider positions = mock(BrokerPositionsProvider.class);
    private final BrokerHoldingsProvider holdings = mock(BrokerHoldingsProvider.class);
    private final BrokerMarginsProvider margins = mock(BrokerMarginsProvider.class);
    private final BrokerOrdersProvider orders = mock(BrokerOrdersProvider.class);
    private final OrderMarginEstimator estimator = mock(OrderMarginEstimator.class);

    IntradayLimitRiskServiceTest() {
        when(decisions.evaluate(eq(order.id()), any())).thenAnswer(call ->
                call.<Function<OrderRecord, RiskDecision>>getArgument(1).apply(order));
        when(instruments.snapshot()).thenReturn(InstrumentSnapshot.validated(List.of(INFY), 1, NOW));
        when(positions.positions()).thenReturn(new BrokerPositions(List.of(), List.of()));
        when(holdings.holdings()).thenReturn(List.of());
        when(orders.orders()).thenReturn(List.of());
        setAvailableEquityCash("203.25");
        setMark("130");
    }

    @Test
    void exactLimitQuoteAcceptsEquivalentDecimalScaleAndFundsAtTheCashBoundary() {
        when(estimator.estimateLimit(expectedRequest())).thenReturn(quote(
                request(INFY.id(), "INFY", QUANTITY, new BigDecimal("125.1500")), NOW));

        var decision = service(estimator, "1430").evaluate(order.id());

        assertTrue(decision.approved());
        assertEquals(order.id(), decision.orderId());
        assertEquals(order.version(), decision.orderVersion());
        assertEquals(APPROVED, decision.reason());
        verifyOnlyExactLimitRequest();
    }

    private enum QuoteMismatch { INSTRUMENT, SYMBOL, QUANTITY, PRICE, MARKET }

    private enum UnsupportedRequest { MISSING_PRICE, PRICED_MARKET, ZERO_PRICE, EXCHANGE, SIDE, PRODUCT, VALIDITY, VARIETY }

    @ParameterizedTest
    @EnumSource(UnsupportedRequest.class)
    void marginRequestRejectsUnsupportedScopeAndPrice(UnsupportedRequest fault) {
        var price = switch (fault) {
            case MISSING_PRICE -> Optional.<BigDecimal>empty();
            case ZERO_PRICE -> Optional.of(ZERO);
            default -> Optional.of(LIMIT_PRICE);
        };
        assertThrows(IllegalArgumentException.class, () -> new Request(INFY.id(),
                fault == UnsupportedRequest.EXCHANGE ? "BSE" : "NSE", "INFY",
                fault == UnsupportedRequest.SIDE ? TradingReadTypes.Side.SELL : TradingReadTypes.Side.BUY,
                fault == UnsupportedRequest.PRICED_MARKET ? TradingReadTypes.OrderType.MARKET : TradingReadTypes.OrderType.LIMIT,
                fault == UnsupportedRequest.PRODUCT ? TradingReadTypes.Product.DELIVERY : TradingReadTypes.Product.INTRADAY,
                fault == UnsupportedRequest.VALIDITY ? TradingReadTypes.Validity.IMMEDIATE_OR_CANCEL : TradingReadTypes.Validity.DAY,
                fault == UnsupportedRequest.VARIETY ? TradingReadTypes.Variety.AFTER_MARKET : TradingReadTypes.Variety.REGULAR,
                QUANTITY, price));
    }

    @ParameterizedTest
    @EnumSource(QuoteMismatch.class)
    void quoteMustBelongToTheExactLimitRequest(QuoteMismatch mismatch) {
        var quoted = switch (mismatch) {
            case INSTRUMENT -> request(new InstrumentId(UUID.randomUUID()), "INFY", QUANTITY, LIMIT_PRICE);
            case SYMBOL -> request(INFY.id(), "SBIN", QUANTITY, LIMIT_PRICE);
            case QUANTITY -> request(INFY.id(), "INFY", QUANTITY + 1, LIMIT_PRICE);
            case PRICE -> request(INFY.id(), "INFY", QUANTITY, new BigDecimal("125.10"));
            case MARKET -> new Request(INFY.id(), "NSE", "INFY", TradingReadTypes.Side.BUY,
                    TradingReadTypes.OrderType.MARKET, TradingReadTypes.Product.INTRADAY,
                    TradingReadTypes.Validity.DAY, TradingReadTypes.Variety.REGULAR, QUANTITY);
        };
        when(estimator.estimateLimit(expectedRequest())).thenReturn(quote(quoted, NOW));

        assertReason(MARGIN_ESTIMATE_UNAVAILABLE);
        verifyOnlyExactLimitRequest();
    }

    @ParameterizedTest
    @CsvSource({"-5000000001, MARGIN_ESTIMATE_UNAVAILABLE", "-5000000000, MARGIN_ESTIMATE_UNAVAILABLE",
            "-4999999999, APPROVED", "1, MARGIN_ESTIMATE_UNAVAILABLE"})
    void quoteHasStrictFreshnessWindow(long receiptOffsetNanos, RiskReason expected) {
        when(estimator.estimateLimit(expectedRequest())).thenReturn(
                quote(expectedRequest(), NOW.plusNanos(receiptOffsetNanos)));

        assertReason(expected);
        verifyOnlyExactLimitRequest();
    }

    @Test
    void onePaisaBelowMarginChargesAndReserveIsInsufficient() {
        setAvailableEquityCash("203.24");
        when(estimator.estimateLimit(expectedRequest())).thenReturn(quote(expectedRequest(), NOW));

        assertReason(MIS_MARGIN_INSUFFICIENT);
        verifyOnlyExactLimitRequest();
    }

    @Test
    void equityNetCanTightenTheCashBound() {
        setEquityFunds("203.25", "203.24", "0");
        when(estimator.estimateLimit(expectedRequest())).thenReturn(quote(expectedRequest(), NOW));

        assertReason(MIS_MARGIN_INSUFFICIENT);
    }

    @Test
    void limitFundingCannotDrawOnCollateralEvenWithTermsInTheQuote() {
        setEquityFunds("3.25", "503.25", "500");
        var creditTerms = new OrderMarginQuote.CollateralTerms(new BigDecimal("500"), ZERO);
        when(estimator.estimateLimit(expectedRequest())).thenReturn(new OrderMarginQuote(expectedRequest(),
                new BigDecimal("200"), new BigDecimal("1.25"), Optional.of(creditTerms), NOW));

        assertReason(COLLATERAL_UNSUPPORTED);
    }

    @ParameterizedTest
    @CsvSource({"125, 1376.64", "130, 1429.99"})
    void fullNotionalCapUsesGreaterOfLimitAndMarketPlusBuffer(String mark, String cap) {
        setMark(mark);
        when(estimator.estimateLimit(expectedRequest())).thenReturn(quote(expectedRequest(), NOW));

        assertEquals(ORDER_VALUE_LIMIT, service(estimator, cap).evaluate(order.id()).reason());
    }

    @Test
    void marketOnlyEstimatorCannotSupplyALimitQuote() {
        OrderMarginEstimator marketOnly = request -> {
            throw new AssertionError("LIMIT reached the MARKET calculator");
        };

        assertEquals(MARGIN_ESTIMATE_UNAVAILABLE, service(marketOnly, "1430").evaluate(order.id()).reason());
    }

    @Test
    void alreadyHaltedStopsBeforeAnyAccountMarketOrQuoteRead() {
        halted.set(true);

        assertReason(TRADING_HALTED);
        verifyNoInteractions(instruments, market, positions, holdings, margins, orders, estimator);
    }

    @Test
    void executionAccountChecksDenyRiskApprovedLimitBeforeAnyRead() {
        var checks = new CurrentAccountExecutionChecks(positions, holdings, margins, orders, instruments, market,
                limits("1430"), CLOCK, estimator);
        var approved = order.transitionTo(OrderState.RISK_APPROVED, NOW);

        assertEquals(ExecutionDenialReason.MARGIN_ESTIMATE_UNAVAILABLE, checks.prepare(approved).apply(Optional.empty()));
        verifyNoInteractions(instruments, market, positions, holdings, margins, orders, estimator);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void haltDuringQuoteFailsClosed(boolean quoteReturned) {
        when(estimator.estimateLimit(expectedRequest())).thenAnswer(call -> {
            halted.set(true);
            if (!quoteReturned) throw new IllegalStateException("SYNTHETIC_MARGIN_UNAVAILABLE");
            return quote(call.getArgument(0), NOW);
        });

        assertReason(TRADING_HALTED);
        verifyOnlyExactLimitRequest();
    }

    private void assertReason(RiskReason expected) {
        var decision = service(estimator, "1430").evaluate(order.id());
        assertEquals(expected, decision.reason());
        assertEquals(expected == APPROVED, decision.approved());
    }

    private void verifyOnlyExactLimitRequest() {
        verify(estimator).estimateLimit(expectedRequest());
        verifyNoMoreInteractions(estimator);
    }

    private RiskService service(OrderMarginEstimator quoteSource, String notionalCeiling) {
        var engine = new RiskEngine(List.of(new PositiveReferencePriceRiskRule()), CLOCK);
        return new RiskService(decisions, engine, limits(notionalCeiling), halted::get, instruments, market,
                IntradayLimitRiskServiceTest::freshHealth, positions, holdings, margins, orders,
                CLOCK, new SimpleMeterRegistry(), quoteSource);
    }

    private static RiskLimits limits(String notionalCeiling) {
        return new RiskLimits(true, 20, new BigDecimal(notionalCeiling), 50, new BigDecimal("2000"),
                MAX_AGE, Duration.ofMinutes(1), new BigDecimal("1.1"), new BigDecimal("2"));
    }

    private void setAvailableEquityCash(String amount) {
        setEquityFunds(amount, amount, "0");
    }

    private void setEquityFunds(String amount, String net, String collateral) {
        var cash = new BigDecimal(amount);
        var available = new BrokerMargins.AvailableMargin(ZERO, cash, cash, cash, new BigDecimal(collateral), ZERO);
        var used = new BrokerMargins.UtilisedMargin(ZERO, ZERO, ZERO, ZERO, ZERO, ZERO, ZERO,
                ZERO, ZERO, ZERO, ZERO, ZERO);
        var equity = new BrokerMargins.SegmentMargin(true, new BigDecimal(net), available, used);
        var commodity = new BrokerMargins.SegmentMargin(false, ZERO,
                new BrokerMargins.AvailableMargin(ZERO, ZERO, ZERO, ZERO, ZERO, ZERO), used);
        var balances = new BrokerMargins(Map.of(TradingReadTypes.MarginSegment.EQUITY, equity,
                TradingReadTypes.MarginSegment.COMMODITY, commodity));
        when(margins.margins()).thenReturn(balances);
    }

    private void setMark(String price) {
        when(market.snapshot(Set.of(INFY.id()))).thenReturn(Map.of(INFY.id(), new Tick(INFY.id(), new BigDecimal(price), NOW)));
    }

    private static MarketDataHealth freshHealth() {
        return new MarketDataHealth(MarketDataGateway.State.CONNECTED, MarketDataHealth.Status.FRESH,
                MarketDataHealth.Reason.NONE, Optional.of(NOW), Optional.of(NOW), Optional.of(NOW),
                1, 1, 0, 1, 1, 0, 0, 0, 0);
    }

    private static Request expectedRequest() {
        return request(INFY.id(), "INFY", QUANTITY, LIMIT_PRICE);
    }

    private static Request request(InstrumentId instrument, String symbol, long quantity, BigDecimal price) {
        return new Request(instrument, "NSE", symbol, TradingReadTypes.Side.BUY,
                TradingReadTypes.OrderType.LIMIT, TradingReadTypes.Product.INTRADAY,
                TradingReadTypes.Validity.DAY, TradingReadTypes.Variety.REGULAR, quantity, Optional.of(price));
    }

    private static OrderMarginQuote quote(Request request, Instant receivedAt) {
        return new OrderMarginQuote(request, new BigDecimal("200"), new BigDecimal("1.25"), Optional.empty(), receivedAt);
    }
}
