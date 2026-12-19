package com.kitehybrid.platform.order.infrastructure;

import com.kitehybrid.platform.shared.application.RuntimeTradingHalt;

import com.kitehybrid.platform.instrument.application.InstrumentRegistry;
import com.kitehybrid.platform.order.application.*;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Profile;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import com.kitehybrid.platform.broker.application.auth.KiteAuthenticationSession;
import com.kitehybrid.platform.config.TradingProperties;
import com.kitehybrid.platform.marketdata.application.*;
import com.kitehybrid.platform.risk.application.RiskDecisionStore;
import com.kitehybrid.platform.risk.domain.RiskLimits;
import java.util.UUID;

@Configuration(proxyBeanMethods = false)
@org.springframework.context.annotation.Import(com.kitehybrid.platform.config.RuntimeTradingHaltConfiguration.class)
@EnableConfigurationProperties(OrderExecutionConfigurationProperties.class)
public class OrderConfiguration {
    @Bean
    OrderExecutionProperties orderExecutionProperties(OrderExecutionConfigurationProperties properties,
            org.springframework.beans.factory.ObjectProvider<com.kitehybrid.platform.risk.domain.RiskLimits> limits) {
        var ids = properties.getAllowedInstruments().stream().map(com.kitehybrid.platform.shared.domain.Identifiers.InstrumentId::new).collect(java.util.stream.Collectors.toSet());
        var policyVersion = properties.isExactPriceLimitFundingEnabled()
                ? "phase106-conservative-scoped-limit" : "phase106-conservative";
        return new OrderExecutionProperties(properties.isEnabled(), ids, properties.getMaxQuantity(), properties.getMaxNotional(), properties.getRiskDecisionMaxAge(), properties.getMarketDataMaxAge(), limits.getIfAvailable(), policyVersion);
    }

    @Bean RuntimeExecutionArming runtimeExecutionArming(MeterRegistry metrics, KiteAuthenticationSession session, RuntimeTradingHalt halt) { return new RuntimeExecutionArming(metrics, session::executionIdentity, halt); }

    @Bean @Profile("!test")
    ExecutionAuthorizationAuditStore executionAuthorizationAuditStore(JdbcTemplate jdbc) {
        return new PostgresExecutionAuthorizationAuditStore(jdbc);
    }

    @Bean @Profile("!test")
    ExecutionSafetyPolicy executionSafetyPolicy(OrderExecutionProperties properties, RuntimeExecutionArming arm,
            RuntimeTradingHalt halt, KiteAuthenticationSession session, RiskDecisionStore risks, InstrumentRegistry instruments,
            LatestMarketDataStore market, MarketDataGateway gateway, OrderRepository orders, Clock clock, MeterRegistry metrics,
            ExecutionAuthorizationAuditStore audit, AdditionalExecutionChecks additional, AccountExecutionChecks accounts,
            org.springframework.beans.factory.ObjectProvider<com.kitehybrid.platform.shared.application.ExecutionInitialization> initialization) {
        return new ExecutionSafetyPolicy(properties, arm, halt, session, risks, instruments, market,
                gateway::health, orders, clock, metrics, audit, additional, accounts,
                () -> initialization.getIfAvailable(() -> () -> false).initializationReady());
    }

    @Bean @Profile("!test")
    AccountExecutionChecks accountExecutionChecks(
            org.springframework.beans.factory.ObjectProvider<com.kitehybrid.platform.broker.application.read.BrokerPositionsProvider> positions,
            org.springframework.beans.factory.ObjectProvider<com.kitehybrid.platform.broker.application.read.BrokerHoldingsProvider> holdings,
            org.springframework.beans.factory.ObjectProvider<com.kitehybrid.platform.broker.application.read.BrokerMarginsProvider> margins,
            org.springframework.beans.factory.ObjectProvider<com.kitehybrid.platform.broker.application.read.BrokerOrdersProvider> orders,
            InstrumentRegistry instruments, LatestMarketDataStore market, OrderExecutionProperties properties, Clock clock,
            org.springframework.beans.factory.ObjectProvider<com.kitehybrid.platform.broker.application.read.OrderMarginEstimator> estimator,
            OrderExecutionConfigurationProperties settings, KiteAuthenticationSession session,
            ObjectProvider<ScopedLimitFundingChecks.Ports> limitPorts) {
        var p=positions.getIfAvailable(); var h=holdings.getIfAvailable(); var m=margins.getIfAvailable(); var o=orders.getIfAvailable();
        var limits = properties.riskLimits();
        AccountExecutionChecks standard = p == null || h == null || m == null || o == null || limits == null
                ? AccountExecutionChecks.UNAVAILABLE
                : new CurrentAccountExecutionChecks(p, h, m, o, instruments, market, limits, clock,
                        estimator.getIfAvailable(() -> com.kitehybrid.platform.broker.application.read.OrderMarginEstimator.UNAVAILABLE));
        if (!settings.isExactPriceLimitFundingEnabled() || limits == null || !limits.enabled() || !limits.configured())
            return standard;

        var ports = limitPorts.stream().limit(2).toList();
        if (ports.size() != 1) return standard;
        var scopedLimit = new ScopedLimitFundingChecks(ports.getFirst(), session, instruments, market, limits, clock);
        return order -> ScopedLimitFundingChecks.appliesTo(order) ? scopedLimit.prepare(order) : standard.prepare(order);
    }

    @Bean @Profile("!test")
    OrderRepository orderRepository(JdbcTemplate jdbc) { return new PostgresOrderRepository(jdbc); }

    @Bean @ConditionalOnProperty(prefix = "kite.order-execution", name = "enabled", havingValue = "false", matchIfMissing = true)
    OrderExecutionGateway disabledOrderExecutionGateway() { return new DisabledOrderExecutionGateway(); }

    @Bean @Profile("!test")
    OrderApplicationService orderApplicationService(OrderRepository repository, InstrumentRegistry instruments,
            OrderExecutionGateway gateway, OrderExecutionProperties properties, Clock clock, MeterRegistry metrics,
            ExecutionSafetyPolicy safety) {
        return new OrderApplicationService(repository, new OrderCommandValidator(instruments), gateway,
                properties, clock, metrics, safety);
    }
}
