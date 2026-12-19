package com.kitehybrid.platform.paper;

import com.kitehybrid.platform.broker.application.read.OrderMarginEstimator;
import com.kitehybrid.platform.broker.domain.read.BrokerMargins;
import com.kitehybrid.platform.broker.domain.read.BrokerOrder;
import com.kitehybrid.platform.broker.domain.read.BrokerPositions;
import com.kitehybrid.platform.broker.domain.read.OrderMarginQuote;
import com.kitehybrid.platform.broker.domain.read.TradingReadTypes.MarginSegment;
import com.kitehybrid.platform.instrument.application.InstrumentRegistry;
import com.kitehybrid.platform.instrument.domain.BrokerInstrumentId;
import com.kitehybrid.platform.instrument.domain.Instrument;
import com.kitehybrid.platform.instrument.domain.InstrumentSnapshot;
import com.kitehybrid.platform.instrument.domain.InstrumentType;
import com.kitehybrid.platform.marketdata.application.LatestMarketDataStore;
import com.kitehybrid.platform.marketdata.application.MarketDataGateway;
import com.kitehybrid.platform.marketdata.application.MarketDataHealth;
import com.kitehybrid.platform.marketdata.domain.Tick;
import com.kitehybrid.platform.order.application.AccountExecutionChecks;
import com.kitehybrid.platform.order.application.CurrentAccountExecutionChecks;
import com.kitehybrid.platform.order.application.ExecutionDenialReason;
import com.kitehybrid.platform.order.domain.command.OrderType;
import com.kitehybrid.platform.risk.application.RiskDecisionStore;
import com.kitehybrid.platform.risk.application.RiskService;
import com.kitehybrid.platform.risk.domain.CashAccountCapacity;
import com.kitehybrid.platform.risk.domain.EmergencyStopRiskRule;
import com.kitehybrid.platform.risk.domain.IntradayAccountCapacity;
import com.kitehybrid.platform.risk.domain.OrderRiskInput;
import com.kitehybrid.platform.risk.domain.PositiveReferencePriceRiskRule;
import com.kitehybrid.platform.risk.domain.RiskEngine;
import com.kitehybrid.platform.risk.domain.RiskLimits;
import com.kitehybrid.platform.risk.domain.RiskReason;
import com.kitehybrid.platform.shared.domain.Identifiers.InstrumentId;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.BooleanSupplier;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Fabricated read-side inputs for real Java order-risk evaluation in the signed PAPER test. */
final class SignedProposalRiskFixture {
    private static final BigDecimal ZERO = BigDecimal.ZERO;
    private static final BigDecimal MARK = new BigDecimal("120");
    private static final RiskLimits LIMITS = new RiskLimits(true, 10, new BigDecimal("10000"), 20,
            new BigDecimal("20000"), Duration.ofSeconds(5), Duration.ofMinutes(1),
            new BigDecimal("1.005"), BigDecimal.ONE);

    private final Clock clock;
    private final InstrumentRegistry instruments = mock(InstrumentRegistry.class);
    private final LatestMarketDataStore market = mock(LatestMarketDataStore.class);
    private boolean marginAvailable = true;
    private int marginRequests;

    SignedProposalRiskFixture(InstrumentId syntheticInstrument, Clock clock) {
        this.clock = clock;
        // The frozen paper UUID is deliberately not a real broker-backed Instrument identity.
        var instrument = mock(Instrument.class);
        when(instrument.id()).thenReturn(syntheticInstrument);
        when(instrument.brokerId()).thenReturn(new BrokerInstrumentId("SYNTHETIC", "MOCK-INFY"));
        when(instrument.exchange()).thenReturn("NSE");
        when(instrument.tradingSymbol()).thenReturn("INFY");
        when(instrument.type()).thenReturn(InstrumentType.CASH);
        when(instrument.tickSize()).thenReturn(new BigDecimal("0.05"));
        when(instrument.lotSize()).thenReturn(1);
        when(instruments.snapshot()).thenAnswer(ignored ->
                InstrumentSnapshot.validated(List.of(instrument), 1, clock.instant()));
        when(instruments.findById(syntheticInstrument)).thenReturn(Optional.of(instrument));
        when(market.latest(syntheticInstrument)).thenAnswer(ignored ->
                Optional.of(new Tick(syntheticInstrument, MARK, clock.instant())));
        when(market.snapshot(Set.of(syntheticInstrument))).thenAnswer(ignored ->
                Map.of(syntheticInstrument, new Tick(syntheticInstrument, MARK, clock.instant())));
    }

    InstrumentRegistry instruments() {
        return instruments;
    }

    LatestMarketDataStore market() {
        return market;
    }

    RiskLimits limits() {
        return LIMITS;
    }

    RiskService service(RiskDecisionStore decisions, BooleanSupplier halt) {
        return service(decisions, halt, this::estimateMargin);
    }

    RiskService service(RiskDecisionStore decisions, BooleanSupplier halt, OrderMarginEstimator estimator) {
        var engine = new RiskEngine(List.of(new EmergencyStopRiskRule(halt), new PositiveReferencePriceRiskRule()), clock);
        return new RiskService(decisions, engine, LIMITS, halt, instruments, market, this::health,
                SignedProposalRiskFixture::flatPositions, List::of, SignedProposalRiskFixture::margins,
                List::of, clock, new SimpleMeterRegistry(), estimator);
    }

    AccountExecutionChecks defaultExecutionChecks(OrderMarginEstimator estimator) {
        return new CurrentAccountExecutionChecks(SignedProposalRiskFixture::flatPositions, List::of,
                SignedProposalRiskFixture::margins, List::of, instruments, market, LIMITS, clock, estimator);
    }

    OrderRiskInput amendmentInput(BrokerOrder brokerOrder) {
        return new OrderRiskInput(instruments.snapshot(), market.snapshot(Set.of(brokerOrder.instrumentId())),
                true, flatPositions(), List.of(), margins(), List.of(brokerOrder));
    }

    /** Test-only admission composition for independently quoted LIMIT checkpoints. */
    AccountExecutionChecks limitExecutionChecks(OrderMarginEstimator estimator, Instant fundedAt) {
        return order -> {
            var command = order.command();
            if (command.orderType() != OrderType.LIMIT)
                return valuation -> ExecutionDenialReason.MARGIN_ESTIMATE_UNAVAILABLE;
            var instrumentId = command.instrumentId();
            final InstrumentSnapshot reference;
            final OrderMarginQuote quote;
            final Instant requestedAt;
            try {
                reference = instruments.snapshot();
                var request = IntradayAccountCapacity.request(command, reference.byId().get(instrumentId));
                requestedAt = clock.instant();
                quote = estimator.estimateLimit(request);
            } catch (RuntimeException unavailable) {
                return valuation -> ExecutionDenialReason.MARGIN_ESTIMATE_UNAVAILABLE;
            }
            var balances = margins();
            return valuation -> {
                if (valuation.isEmpty()) return ExecutionDenialReason.NOTIONAL_CAP_EXCEEDED;
                if (quote == null || !quote.receivedAt().isAfter(fundedAt) || quote.receivedAt().isBefore(requestedAt))
                    return ExecutionDenialReason.MARGIN_ESTIMATE_UNAVAILABLE;
                try {
                    var ticks = market.snapshot(Set.of(instrumentId));
                    var now = clock.instant();
                    var account = new OrderRiskInput(reference, ticks, true, flatPositions(), List.of(), balances,
                            List.of(), Optional.of(quote));
                    var capacity = CashAccountCapacity.inspectIntraday(account, LIMITS, instrumentId, now);
                    return fundingResult(IntradayAccountCapacity.check(command, account, capacity,
                            valuation.orElseThrow(), LIMITS, now));
                } catch (CashAccountCapacity.Denied denied) {
                    return fundingResult(denied.reason());
                } catch (RuntimeException unavailable) {
                    return ExecutionDenialReason.ACCOUNT_EVIDENCE_UNAVAILABLE;
                }
            };
        };
    }

    private static ExecutionDenialReason fundingResult(RiskReason reason) {
        return switch (reason) {
            case APPROVED -> ExecutionDenialReason.NONE;
            case MARGIN_ESTIMATE_UNAVAILABLE -> ExecutionDenialReason.MARGIN_ESTIMATE_UNAVAILABLE;
            case MIS_MARGIN_UNAVAILABLE -> ExecutionDenialReason.MIS_MARGIN_UNAVAILABLE;
            case MIS_MARGIN_INSUFFICIENT -> ExecutionDenialReason.MIS_MARGIN_INSUFFICIENT;
            case COLLATERAL_UNSUPPORTED -> ExecutionDenialReason.COLLATERAL_UNSUPPORTED;
            case POSITION_LIMIT -> ExecutionDenialReason.ACCOUNT_POSITION_LIMIT;
            case EXPOSURE_LIMIT -> ExecutionDenialReason.ACCOUNT_EXPOSURE_LIMIT;
            default -> ExecutionDenialReason.ACCOUNT_EVIDENCE_UNAVAILABLE;
        };
    }

    void setMarginAvailable(boolean available) {
        marginAvailable = available;
    }

    int marginRequests() {
        return marginRequests;
    }

    private OrderMarginQuote estimateMargin(OrderMarginQuote.Request request) {
        marginRequests++;
        if (!marginAvailable) throw new IllegalStateException("MOCK_MARGIN_UNAVAILABLE");
        return new OrderMarginQuote(request, MARK, BigDecimal.ONE, Optional.empty(), clock.instant());
    }

    MarketDataHealth health() {
        var now = Optional.of(clock.instant());
        return new MarketDataHealth(MarketDataGateway.State.CONNECTED, MarketDataHealth.Status.FRESH,
                MarketDataHealth.Reason.NONE, now, now, now, 1, 1, 0, 1, 1, 0, 0, 0, 0);
    }

    static BrokerPositions flatPositions() {
        return new BrokerPositions(List.of(), List.of());
    }

    static BrokerMargins margins() {
        var cash = new BigDecimal("100000");
        var unused = new BrokerMargins.UtilisedMargin(ZERO, ZERO, ZERO, ZERO, ZERO, ZERO,
                ZERO, ZERO, ZERO, ZERO, ZERO, ZERO);
        var equity = new BrokerMargins.SegmentMargin(true, cash,
                new BrokerMargins.AvailableMargin(ZERO, cash, cash, cash, ZERO, ZERO), unused);
        var commodity = new BrokerMargins.SegmentMargin(false, ZERO,
                new BrokerMargins.AvailableMargin(ZERO, ZERO, ZERO, ZERO, ZERO, ZERO), unused);
        return new BrokerMargins(Map.of(MarginSegment.EQUITY, equity, MarginSegment.COMMODITY, commodity));
    }
}
