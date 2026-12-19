package com.kitehybrid.platform.order.application;

import com.kitehybrid.platform.broker.domain.read.BrokerHolding;
import com.kitehybrid.platform.broker.domain.read.BrokerMargins;
import com.kitehybrid.platform.broker.domain.read.BrokerOrder;
import com.kitehybrid.platform.broker.domain.read.BrokerPositions;
import com.kitehybrid.platform.broker.domain.read.OrderMarginQuote;
import com.kitehybrid.platform.instrument.application.InstrumentRegistry;
import com.kitehybrid.platform.instrument.domain.InstrumentSnapshot;
import com.kitehybrid.platform.marketdata.application.LatestMarketDataStore;
import com.kitehybrid.platform.order.domain.ConservativeOrderValuation;
import com.kitehybrid.platform.order.domain.OrderRecord;
import com.kitehybrid.platform.order.domain.OrderState;
import com.kitehybrid.platform.order.domain.command.OrderProduct;
import com.kitehybrid.platform.order.domain.command.OrderType;
import com.kitehybrid.platform.risk.domain.CashAccountCapacity;
import com.kitehybrid.platform.risk.domain.IntradayAccountCapacity;
import com.kitehybrid.platform.risk.domain.OrderRiskInput;
import com.kitehybrid.platform.risk.domain.RiskLimits;
import com.kitehybrid.platform.shared.application.ExecutionSession;
import com.kitehybrid.platform.shared.domain.Identifiers.OrderId;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

import static com.kitehybrid.platform.order.application.ExecutionDenialReason.*;

/** Transient exact-price funding evidence for a reviewed intraday LIMIT placement. */
public final class ScopedLimitFundingChecks implements AccountExecutionChecks {
    public record Scope(UUID accountId, UUID sessionId, OrderId orderId, long orderVersion) {
        public Scope {
            Objects.requireNonNull(accountId);
            Objects.requireNonNull(sessionId);
            Objects.requireNonNull(orderId);
            if (orderVersion < 0) throw new IllegalArgumentException("Invalid order version");
        }
    }

    public record Request(Scope scope, OrderMarginQuote.Request exactQuote) {
        public Request {
            Objects.requireNonNull(scope);
            Objects.requireNonNull(exactQuote);
        }
    }

    public record AccountSnapshot(Request request, Instant observedAt, Instant expiresAt, BrokerPositions positions,
                                  List<BrokerHolding> holdings, BrokerMargins margins, List<BrokerOrder> orders) {
        public AccountSnapshot {
            Objects.requireNonNull(request);
            Objects.requireNonNull(observedAt);
            Objects.requireNonNull(expiresAt);
            Objects.requireNonNull(positions);
            holdings = List.copyOf(holdings);
            Objects.requireNonNull(margins);
            orders = List.copyOf(orders);
        }
    }

    public record ScopedQuote(Request request, OrderMarginQuote quote) {
        public ScopedQuote {
            Objects.requireNonNull(request);
            Objects.requireNonNull(quote);
        }
    }

    /** Explicit Java authority for reviewed order scope and account-bound observations. */
    public interface Provider {
        /** Local lookup only. Verify the exact funded order and current reviewed account/session, including withdrawal. */
        Optional<Scope> currentScope(OrderRecord order, UUID sessionId);

        /** Observe the account and report the request the data was actually collected for. */
        Optional<AccountSnapshot> readAccount(Request request);

        /** Calculate margin at the exact price and report the request the quote actually belongs to. */
        Optional<ScopedQuote> estimateLimit(Request request);
    }

    public record Ports(UUID accountId, Provider provider) {
        public Ports {
            Objects.requireNonNull(accountId);
            Objects.requireNonNull(provider);
        }
    }

    private final Ports ports;
    private final ExecutionSession session;
    private final InstrumentRegistry instruments;
    private final LatestMarketDataStore market;
    private final RiskLimits limits;
    private final Clock clock;

    public ScopedLimitFundingChecks(Ports ports, ExecutionSession session, InstrumentRegistry instruments,
                                    LatestMarketDataStore market, RiskLimits limits, Clock clock) {
        this.ports = Objects.requireNonNull(ports);
        this.session = Objects.requireNonNull(session);
        this.instruments = Objects.requireNonNull(instruments);
        this.market = Objects.requireNonNull(market);
        this.limits = Objects.requireNonNull(limits);
        this.clock = Objects.requireNonNull(clock);
    }

    public static boolean appliesTo(OrderRecord order) {
        return order.command().product() == OrderProduct.INTRADAY && order.command().orderType() == OrderType.LIMIT;
    }

    @Override
    public Function<Optional<ConservativeOrderValuation>, ExecutionDenialReason> prepare(OrderRecord order) {
        if (!appliesTo(order) || order.state() != OrderState.RISK_APPROVED || order.brokerOrderId().isPresent()
                || !limits.enabled() || !limits.configured()) return deny(MARGIN_ESTIMATE_UNAVAILABLE);
        try {
            var sessionId = session.executionIdentity();
            if (sessionId.isEmpty()) return deny(ACCOUNT_EVIDENCE_UNAVAILABLE);
            var scope = ports.provider().currentScope(order, sessionId.orElseThrow()).orElse(null);
            if (scope == null || !ports.accountId().equals(scope.accountId())
                    || !sessionId.equals(Optional.of(scope.sessionId())) || !scope.orderId().equals(order.id())
                    || scope.orderVersion() != order.version() || !session.executionIdentity().equals(sessionId))
                return deny(ACCOUNT_EVIDENCE_UNAVAILABLE);

            var reference = instruments.snapshot();
            var instrument = reference.byId().get(order.command().instrumentId());
            if (instrument == null) return deny(INSTRUMENT_NOT_ALLOWED);
            var request = new Request(scope, IntradayAccountCapacity.request(order.command(), instrument));
            var startedAt = clock.instant();
            if (startedAt.isBefore(order.updatedAt())) return deny(ACCOUNT_EVIDENCE_UNAVAILABLE);
            var account = ports.provider().readAccount(request).orElse(null);
            if (account == null || !request.equals(account.request()) || account.observedAt().isBefore(startedAt)
                    || !scopeCurrent(order, scope)) return deny(ACCOUNT_EVIDENCE_UNAVAILABLE);
            var quoteRequestedAt = clock.instant();
            if (!accountCurrent(account, quoteRequestedAt)) return deny(ACCOUNT_EVIDENCE_UNAVAILABLE);

            var quoted = exactQuote(request).orElse(null);
            if (!scopeCurrent(order, scope)) return deny(ACCOUNT_EVIDENCE_UNAVAILABLE);
            var now = clock.instant();
            if (!accountCurrent(account, now)) return deny(ACCOUNT_EVIDENCE_UNAVAILABLE);
            if (quoted == null || !quoted.receivedAt().isAfter(order.updatedAt())
                    || quoted.receivedAt().isBefore(quoteRequestedAt) || !fresh(quoted.receivedAt(), now, limits.marketDataMaxAge()))
                return deny(MARGIN_ESTIMATE_UNAVAILABLE);

            return valuation -> evaluate(order, reference, account, quoted, valuation);
        } catch (RuntimeException invalid) {
            return deny(ACCOUNT_EVIDENCE_UNAVAILABLE);
        }
    }

    private Optional<OrderMarginQuote> exactQuote(Request request) {
        try {
            return ports.provider().estimateLimit(request).filter(result -> request.equals(result.request()))
                    .map(ScopedQuote::quote).filter(quote -> request.exactQuote().equals(quote.request()));
        } catch (RuntimeException unavailable) {
            return Optional.empty();
        }
    }

    private ExecutionDenialReason evaluate(OrderRecord order, InstrumentSnapshot reference, AccountSnapshot account,
                                           OrderMarginQuote quote, Optional<ConservativeOrderValuation> valuation) {
        try {
            if (valuation.isEmpty()) return NOTIONAL_CAP_EXCEEDED;
            var instrumentId = order.command().instrumentId();
            var ids = new HashSet<>(Set.of(instrumentId));
            account.positions().net().forEach(row -> ids.add(row.instrumentId()));
            account.holdings().forEach(row -> ids.add(row.instrumentId()));
            var ticks = market.snapshot(ids);
            if (!scopeCurrent(order, account.request().scope())) return ACCOUNT_EVIDENCE_UNAVAILABLE;
            var now = clock.instant();
            if (!accountCurrent(account, now)) return ACCOUNT_EVIDENCE_UNAVAILABLE;
            if (instruments.snapshot().version() != reference.version()
                    || !fresh(reference.refreshedAt(), now, limits.registryMaxAge())) return INSTRUMENT_NOT_ALLOWED;
            var input = new OrderRiskInput(reference, ticks, true, account.positions(), account.holdings(),
                    account.margins(), account.orders(), Optional.of(quote));
            var capacity = CashAccountCapacity.inspectIntraday(input, limits, instrumentId, now);
            return CurrentAccountExecutionChecks.map(IntradayAccountCapacity.check(
                    order.command(), input, capacity, valuation.orElseThrow(), limits, now));
        } catch (CashAccountCapacity.Denied denied) {
            return CurrentAccountExecutionChecks.map(denied.reason());
        } catch (RuntimeException invalid) {
            return ACCOUNT_EVIDENCE_UNAVAILABLE;
        }
    }

    private boolean scopeCurrent(OrderRecord order, Scope scope) {
        var identity = Optional.of(scope.sessionId());
        return session.executionIdentity().equals(identity)
                && ports.provider().currentScope(order, scope.sessionId()).equals(Optional.of(scope))
                && session.executionIdentity().equals(identity);
    }

    private boolean accountCurrent(AccountSnapshot account, Instant now) {
        return now.isBefore(account.expiresAt()) && fresh(account.observedAt(), now, limits.marketDataMaxAge());
    }

    private static boolean fresh(Instant observed, Instant now, Duration age) {
        return !observed.isAfter(now) && Duration.between(observed, now).compareTo(age) < 0;
    }

    private static Function<Optional<ConservativeOrderValuation>, ExecutionDenialReason> deny(ExecutionDenialReason reason) {
        return ignored -> reason;
    }
}
