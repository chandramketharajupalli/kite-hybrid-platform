package com.kitehybrid.platform.paper;

import com.kitehybrid.platform.broker.application.auth.KiteAuthenticationSession;
import com.kitehybrid.platform.broker.application.read.BrokerHoldingsProvider;
import com.kitehybrid.platform.broker.application.read.BrokerMarginsProvider;
import com.kitehybrid.platform.broker.application.read.BrokerOrdersProvider;
import com.kitehybrid.platform.broker.application.read.BrokerPositionsProvider;
import com.kitehybrid.platform.broker.application.read.OrderMarginEstimator;
import com.kitehybrid.platform.broker.domain.read.OrderMarginQuote;
import com.kitehybrid.platform.broker.domain.read.TradingReadTypes;
import com.kitehybrid.platform.config.TradingProperties;
import com.kitehybrid.platform.instrument.application.InstrumentRegistry;
import com.kitehybrid.platform.marketdata.application.LatestMarketDataStore;
import com.kitehybrid.platform.marketdata.application.MarketDataGateway;
import com.kitehybrid.platform.order.application.AccountExecutionChecks;
import com.kitehybrid.platform.order.application.AdditionalExecutionChecks;
import com.kitehybrid.platform.order.application.ExecutionDenialReason;
import com.kitehybrid.platform.order.application.OrderExecutionProperties;
import com.kitehybrid.platform.order.application.ScopedLimitFundingChecks.AccountSnapshot;
import com.kitehybrid.platform.order.application.ScopedLimitFundingChecks.Ports;
import com.kitehybrid.platform.order.application.ScopedLimitFundingChecks.Provider;
import com.kitehybrid.platform.order.application.ScopedLimitFundingChecks.Request;
import com.kitehybrid.platform.order.application.ScopedLimitFundingChecks.Scope;
import com.kitehybrid.platform.order.application.ScopedLimitFundingChecks.ScopedQuote;
import com.kitehybrid.platform.order.domain.ConservativeOrderValuation;
import com.kitehybrid.platform.order.domain.OrderRecord;
import com.kitehybrid.platform.order.domain.OrderState;
import com.kitehybrid.platform.order.domain.command.OrderProduct;
import com.kitehybrid.platform.order.domain.command.OrderSide;
import com.kitehybrid.platform.order.domain.command.OrderType;
import com.kitehybrid.platform.order.domain.command.OrderValidity;
import com.kitehybrid.platform.order.domain.command.OrderVariety;
import com.kitehybrid.platform.order.domain.command.PlaceOrder;
import com.kitehybrid.platform.order.infrastructure.OrderConfiguration;
import com.kitehybrid.platform.paper.application.PaperSignalUniverse;
import com.kitehybrid.platform.risk.application.RiskDecisionStore;
import com.kitehybrid.platform.risk.domain.RiskLimits;
import com.kitehybrid.platform.shared.domain.BrokerCorrelationId;
import com.kitehybrid.platform.shared.domain.Identifiers.OrderId;
import com.kitehybrid.platform.shared.domain.TradingMode;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.assertj.AssertableApplicationContext;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.jdbc.core.JdbcTemplate;

import static com.kitehybrid.platform.order.application.ExecutionDenialReason.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ScopedLimitFundingWiringTest {
    static final String ENABLE_FUNDING = "kite.order-execution.exact-price-limit-funding-enabled=true";
    private static final BigDecimal PRICE = new BigDecimal("120");
    private static final Instant CURRENT = Instant.parse("2026-01-01T09:00:05Z");

    @Test
    void defaultDeniesEvenWithAnExplicitProviderAndNoFallbackReads() {
        var fixture = new Fixture();
        fixture.withProvider().run(context -> {
            assertEquals(MARGIN_ESTIMATE_UNAVAILABLE, fixture.check(context));
            verifyNoInteractions(fixture.provider);
            fixture.verifyNoFallbackReads();
        });
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void optInWithoutExactlyOneProviderStillDenies(boolean ambiguous) {
        var fixture = new Fixture();
        var runner = fixture.runner.withPropertyValues(ENABLE_FUNDING);
        if (ambiguous) runner = fixture.withProvider().withPropertyValues(ENABLE_FUNDING)
                .withBean("anotherFundingScope", Ports.class, () -> new Ports(UUID.randomUUID(), mock(Provider.class)));
        runner.run(context -> {
            assertEquals(MARGIN_ESTIMATE_UNAVAILABLE, fixture.check(context));
            verifyNoInteractions(fixture.provider);
            fixture.verifyNoFallbackReads();
        });
    }

    @Test
    void enabledWiringUsesOneFreshExactPriceQuotePerCheckWithoutEnablingExecution() {
        var fixture = new Fixture();
        fixture.enabled().run(context -> {
            assertEquals(NONE, fixture.check(context));
            fixture.now = CURRENT.plusSeconds(1);
            assertEquals(NONE, fixture.check(context));
            verify(fixture.provider, times(2)).readAccount(fixture.request);
            verify(fixture.provider, times(2)).estimateLimit(fixture.request);
            var execution = context.getBean(OrderExecutionProperties.class);
            assertFalse(execution.enabled());
            assertEquals("phase106-conservative-scoped-limit", execution.policyVersion());
            fixture.verifyNoFallbackReads();
        });
    }

    private enum InvalidScope { FOREIGN_ACCOUNT, FOREIGN_SESSION, WRONG_ORDER, WRONG_VERSION, WITHDRAWN }

    @ParameterizedTest
    @EnumSource(InvalidScope.class)
    void rejectsScopeBeforeRequestingFunding(InvalidScope invalid) {
        var fixture = new Fixture();
        var scope = fixture.scope;
        var returned = switch (invalid) {
            case FOREIGN_ACCOUNT -> new Scope(UUID.randomUUID(), scope.sessionId(), scope.orderId(), scope.orderVersion());
            case FOREIGN_SESSION -> new Scope(scope.accountId(), UUID.randomUUID(), scope.orderId(), scope.orderVersion());
            case WRONG_ORDER -> new Scope(scope.accountId(), scope.sessionId(), new OrderId(UUID.randomUUID()), scope.orderVersion());
            case WRONG_VERSION -> new Scope(scope.accountId(), scope.sessionId(), scope.orderId(), scope.orderVersion() + 1);
            case WITHDRAWN -> null;
        };
        when(fixture.provider.currentScope(fixture.order, scope.sessionId())).thenReturn(Optional.ofNullable(returned));
        fixture.enabled().run(context -> {
            assertEquals(ACCOUNT_EVIDENCE_UNAVAILABLE, fixture.check(context));
            verify(fixture.provider, never()).readAccount(any());
            verify(fixture.provider, never()).estimateLimit(any());
            fixture.verifyNoFallbackReads();
        });
    }

    @Test
    void aDifferentAccountsSnapshotCannotSupplyTheFunds() {
        var fixture = new Fixture();
        when(fixture.provider.readAccount(fixture.request)).thenAnswer(call -> Optional.of(fixture.account(fixture.foreignAccount)));
        fixture.enabled().run(context -> {
            assertEquals(ACCOUNT_EVIDENCE_UNAVAILABLE, fixture.check(context));
            verify(fixture.provider, never()).estimateLimit(any());
            fixture.verifyNoFallbackReads();
        });
    }

    private enum InvalidQuote { BEFORE_REQUEST, FUTURE, WRONG_PRICE, FOREIGN_ACCOUNT, FOREIGN_SESSION, INSUFFICIENT_CASH }

    @ParameterizedTest
    @EnumSource(InvalidQuote.class)
    void rejectsIncorrectOrUnfundedLimitQuotes(InvalidQuote invalid) {
        var fixture = new Fixture();
        when(fixture.provider.estimateLimit(fixture.request)).thenAnswer(call -> Optional.of(switch (invalid) {
            case BEFORE_REQUEST -> fixture.quote(fixture.request, PRICE, CURRENT.minusMillis(1), "25");
            case FUTURE -> fixture.quote(fixture.request, PRICE, CURRENT.plusMillis(1), "25");
            case WRONG_PRICE -> fixture.quote(fixture.request, new BigDecimal("120.05"), CURRENT, "25");
            case FOREIGN_ACCOUNT -> fixture.quote(fixture.foreignAccount, PRICE, CURRENT, "25");
            case FOREIGN_SESSION -> fixture.quote(fixture.foreignSession, PRICE, CURRENT, "25");
            case INSUFFICIENT_CASH -> fixture.quote(fixture.request, PRICE, CURRENT, "100000");
        }));
        fixture.enabled().run(context -> {
            var expected = invalid == InvalidQuote.INSUFFICIENT_CASH ? MIS_MARGIN_INSUFFICIENT : MARGIN_ESTIMATE_UNAVAILABLE;
            assertEquals(expected, fixture.check(context));
            verify(fixture.provider).estimateLimit(fixture.request);
            fixture.verifyNoFallbackReads();
        });
    }

    @Test
    void sessionReplacementDuringTheQuoteDiscardsValidFunding() {
        var fixture = new Fixture();
        when(fixture.provider.estimateLimit(fixture.request)).thenAnswer(call -> {
            fixture.activeSession = UUID.randomUUID();
            return Optional.of(fixture.quote(fixture.request, PRICE, fixture.now, "25"));
        });
        fixture.enabled().run(context -> {
            assertEquals(ACCOUNT_EVIDENCE_UNAVAILABLE, fixture.check(context));
            verify(fixture.provider).estimateLimit(fixture.request);
            fixture.verifyNoFallbackReads();
        });
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void finalCheckRejectsExpiredEvidenceOrWithdrawnScope(boolean withdrawn) {
        var fixture = new Fixture();
        fixture.enabled().run(context -> {
            var check = fixture.checks(context).prepare(fixture.order);
            if (withdrawn) fixture.currentScope = Optional.empty();
            else fixture.now = CURRENT.plusSeconds(3);
            assertEquals(ACCOUNT_EVIDENCE_UNAVAILABLE, check.apply(fixture.valuation));
            verify(fixture.provider).readAccount(fixture.request);
            verify(fixture.provider).estimateLimit(fixture.request);
            fixture.verifyNoFallbackReads();
        });
    }

    static ApplicationContextRunner runtimeContext(Clock clock, KiteAuthenticationSession session,
                                                   SignedProposalRiskFixture trades, JdbcTemplate jdbc) {
        return new ApplicationContextRunner().withUserConfiguration(OrderConfiguration.class)
                .withBean(TradingProperties.class, () -> new TradingProperties(TradingMode.PAPER, false, true))
                .withBean(Clock.class, () -> clock).withBean(MeterRegistry.class, SimpleMeterRegistry::new)
                .withBean(KiteAuthenticationSession.class, () -> session).withBean(JdbcTemplate.class, () -> jdbc)
                .withBean(MarketDataGateway.class, () -> mock(MarketDataGateway.class))
                .withBean(RiskDecisionStore.class, () -> mock(RiskDecisionStore.class))
                .withBean(AdditionalExecutionChecks.class, () -> order -> value -> Map.of())
                .withBean(RiskLimits.class, trades::limits)
                .withBean(InstrumentRegistry.class, trades::instruments)
                .withBean(LatestMarketDataStore.class, trades::market);
    }

    private static final class Fixture {
        final Clock clock = mock(Clock.class);
        final Provider provider = mock(Provider.class);
        final KiteAuthenticationSession session = mock(KiteAuthenticationSession.class);
        final DataSource dataSource = mock(DataSource.class);
        final JdbcTemplate jdbc = mock(JdbcTemplate.class);
        final BrokerPositionsProvider positions = mock(BrokerPositionsProvider.class);
        final BrokerHoldingsProvider holdings = mock(BrokerHoldingsProvider.class);
        final BrokerMarginsProvider margins = mock(BrokerMarginsProvider.class);
        final BrokerOrdersProvider orders = mock(BrokerOrdersProvider.class);
        final OrderMarginEstimator genericEstimator = mock(OrderMarginEstimator.class);
        final OrderRecord order;
        final Scope scope;
        final Request request;
        final Request foreignAccount;
        final Request foreignSession;
        final Optional<ConservativeOrderValuation> valuation;
        final ApplicationContextRunner runner;
        Instant now = CURRENT;
        UUID activeSession = UUID.randomUUID();
        Optional<Scope> currentScope;

        Fixture() {
            var instrument = PaperSignalUniverse.syntheticInstrument("INFY");
            var trades = new SignedProposalRiskFixture(instrument, clock);
            var command = new PlaceOrder("mock-approved-limit", instrument, OrderSide.BUY, 1, OrderType.LIMIT,
                    OrderProduct.INTRADAY, OrderValidity.DAY, Optional.of(PRICE), Optional.empty(), 0, OrderVariety.REGULAR);
            order = new OrderRecord(new OrderId(UUID.randomUUID()), command, OrderState.RISK_APPROVED, Optional.empty(),
                    Optional.of(new BrokerCorrelationId("MockScopedLimit00001")), Optional.empty(),
                    CURRENT.minusSeconds(2), CURRENT.minusSeconds(1), 2);
            scope = new Scope(UUID.randomUUID(), activeSession, order.id(), order.version());
            request = new Request(scope, priceRequest(PRICE));
            foreignAccount = new Request(new Scope(UUID.randomUUID(), activeSession, order.id(), order.version()), request.exactQuote());
            foreignSession = new Request(new Scope(scope.accountId(), UUID.randomUUID(), order.id(), order.version()), request.exactQuote());
            currentScope = Optional.of(scope);
            valuation = Optional.of(ConservativeOrderValuation.evaluate(OrderType.LIMIT, 1, PRICE,
                    command.limitPrice(), trades.limits().priceBuffer()));

            when(clock.instant()).thenAnswer(call -> now);
            when(session.executionIdentity()).thenAnswer(call -> Optional.of(activeSession));
            when(jdbc.getDataSource()).thenReturn(dataSource);
            when(provider.currentScope(order, activeSession)).thenAnswer(call -> currentScope);
            when(provider.readAccount(request)).thenAnswer(call -> Optional.of(account(request)));
            when(provider.estimateLimit(request)).thenAnswer(call -> Optional.of(quote(request, PRICE, now, "25")));

            runner = runtimeContext(clock, session, trades, jdbc)
                    .withBean(BrokerPositionsProvider.class, () -> positions).withBean(BrokerHoldingsProvider.class, () -> holdings)
                    .withBean(BrokerMarginsProvider.class, () -> margins).withBean(BrokerOrdersProvider.class, () -> orders)
                    .withBean(OrderMarginEstimator.class, () -> genericEstimator);
        }

        ApplicationContextRunner withProvider() {
            return runner.withBean("reviewedLimitFunding", Ports.class, () -> new Ports(scope.accountId(), provider));
        }

        ApplicationContextRunner enabled() {
            return withProvider().withPropertyValues(ENABLE_FUNDING);
        }

        AccountExecutionChecks checks(AssertableApplicationContext context) {
            assertNull(context.getStartupFailure());
            return context.getBean(AccountExecutionChecks.class);
        }

        ExecutionDenialReason check(AssertableApplicationContext context) {
            return checks(context).prepare(order).apply(valuation);
        }

        AccountSnapshot account(Request request) {
            return new AccountSnapshot(request, now, now.plusSeconds(3), SignedProposalRiskFixture.flatPositions(),
                    List.of(), SignedProposalRiskFixture.margins(), List.of());
        }

        ScopedQuote quote(Request request, BigDecimal price, Instant receivedAt, String margin) {
            return new ScopedQuote(request, new OrderMarginQuote(priceRequest(price), new BigDecimal(margin),
                    BigDecimal.ONE, Optional.empty(), receivedAt));
        }

        OrderMarginQuote.Request priceRequest(BigDecimal price) {
            return new OrderMarginQuote.Request(order.command().instrumentId(), "NSE", "INFY", TradingReadTypes.Side.BUY,
                    TradingReadTypes.OrderType.LIMIT, TradingReadTypes.Product.INTRADAY, TradingReadTypes.Validity.DAY,
                    TradingReadTypes.Variety.REGULAR, 1, Optional.of(price));
        }

        void verifyNoFallbackReads() {
            verifyNoInteractions(positions, holdings, margins, orders, genericEstimator, dataSource);
        }
    }
}
