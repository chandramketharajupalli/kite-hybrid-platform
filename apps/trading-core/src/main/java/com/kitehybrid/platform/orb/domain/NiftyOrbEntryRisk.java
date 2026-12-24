package com.kitehybrid.platform.orb.domain;

import com.kitehybrid.platform.instrument.domain.Instrument;
import com.kitehybrid.platform.marketdata.domain.Tick;
import com.kitehybrid.platform.order.domain.command.OrderProduct;
import com.kitehybrid.platform.order.domain.command.OrderSide;
import com.kitehybrid.platform.order.domain.command.OrderType;
import com.kitehybrid.platform.order.domain.command.OrderValidity;
import com.kitehybrid.platform.order.domain.command.OrderVariety;
import com.kitehybrid.platform.order.domain.command.PlaceOrder;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Optional;
import java.util.UUID;

/** Pure pre-claim risk check for the one-lot NIFTY ORB entry. A pass does not arm or submit an order. */
public final class NiftyOrbEntryRisk {
    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");

    private NiftyOrbEntryRisk() {}

    public record Scope(String accountId, UUID sessionId, LocalDate tradingDay) {
        @Override public String toString() { return "Scope[withheld]"; }
    }

    public record FundingRequest(Scope scope, Instrument contract, PlaceOrder order) {
        @Override public String toString() { return "FundingRequest[withheld]"; }
    }

    public record EvidenceWindow(FundingRequest request, Instant observedAt, Instant expiresAt) {}

    /** Usable NFO funds and committed risk from the approved account evidence provider. */
    public record EligibleFunds(EvidenceWindow evidence, boolean nfoEligible, boolean nfoEnabled,
                                boolean misAllowed, boolean limitAllowed, boolean stopLimitAllowed,
                                BigDecimal availableCash, BigDecimal availableMargin, BigDecimal committedDailyRisk) {
        public boolean allowsEntry() {
            return nfoEligible && nfoEnabled && misAllowed && limitAllowed && stopLimitAllowed;
        }

        @Override public String toString() { return "EligibleFunds[withheld]"; }
    }

    /** Exact margin calculation and illustrative charges for the bound request. */
    public record MarginAndChargeSample(EvidenceWindow evidence, BigDecimal requiredMargin,
                                        BigDecimal estimatedEntryCharges, BigDecimal sampledEntryCharges,
                                        BigDecimal sampledExitCharges) {
        @Override public String toString() { return "MarginAndChargeSample[withheld]"; }
    }

    /** A separate review covers the entry and aggregate charges across all allowed exit legs. */
    public record ReviewedChargeBound(EvidenceWindow evidence, boolean reviewed, BigDecimal maximumEntryCharges,
                                      BigDecimal maximumAggregateExitCharges) {
        @Override public String toString() { return "ReviewedChargeBound[withheld]"; }
    }

    public record Funding(EligibleFunds eligibleFunds, MarginAndChargeSample calculation, ReviewedChargeBound chargeBound) {
        @Override public String toString() { return "Funding[withheld]"; }
    }

    public record Limits(Duration quoteMaxAge, Duration fundingMaxAge, BigDecimal maximumSpread,
                         BigDecimal maximumPremiumCommitment, BigDecimal dailyRiskBudget) {}

    public record Exposure(BigDecimal premiumCommitment, BigDecimal fullLossWithCosts, BigDecimal dailyRiskAfterOrder) {}

    public enum Status {
        APPROVED, HALTED, LIMITS_UNAVAILABLE, INVALID_SCOPE, UNSUPPORTED_ENTRY, INVALID_QUOTE,
        SPREAD_LIMIT, PRICE_MISMATCH, INVALID_FUNDING, ENTITLEMENT_DENIED, PREMIUM_LIMIT, DAILY_RISK_LIMIT,
        INSUFFICIENT_CASH, INSUFFICIENT_MARGIN
    }

    public record Decision(Status status, Optional<Exposure> exposure) {
        public boolean approved() { return status == Status.APPROVED; }
    }

    /** The quote provider must normalize the tick from the same reference generation as the selected contract. */
    public static Decision assess(Instrument contract, PlaceOrder order, Scope scope, Tick quote, Funding funding,
                                  Limits limits, Instant now, boolean emergencyStop) {
        if (emergencyStop) return denied(Status.HALTED);
        if (!validLimits(limits)) return denied(Status.LIMITS_UNAVAILABLE);
        if (!validScope(scope, now)) return denied(Status.INVALID_SCOPE);
        if (!validEntry(contract, order, scope.tradingDay())) return denied(Status.UNSUPPORTED_ENTRY);
        var price = order.limitPrice().orElseThrow();

        if (!freshQuote(quote, contract, limits.quoteMaxAge(), now)) return denied(Status.INVALID_QUOTE);
        var depth = quote.depth().orElseThrow();
        var bid = depth.bids().getFirst();
        var ask = depth.asks().getFirst();
        if (!validLevel(bid, contract.tickSize()) || !validLevel(ask, contract.tickSize())
                || bid.price().compareTo(ask.price()) > 0 || ask.quantity() < order.quantity()) {
            return denied(Status.INVALID_QUOTE);
        }
        if (ask.price().subtract(bid.price()).compareTo(limits.maximumSpread()) > 0) return denied(Status.SPREAD_LIMIT);
        if (price.compareTo(ask.price()) != 0) return denied(Status.PRICE_MISMATCH);

        var request = new FundingRequest(scope, contract, order);
        if (!hasCurrentFunding(funding, request, limits.fundingMaxAge(), scope.tradingDay().atStartOfDay(IST).toInstant(), now)) {
            return denied(Status.INVALID_FUNDING);
        }
        var funds = funding.eligibleFunds();
        if (!funds.allowsEntry()) return denied(Status.ENTITLEMENT_DENIED);

        var premium = price.multiply(BigDecimal.valueOf(order.quantity()));
        var bound = funding.chargeBound();
        var maximumCosts = bound.maximumEntryCharges().add(bound.maximumAggregateExitCharges());
        var fullLoss = premium.add(maximumCosts);
        var dailyRisk = funds.committedDailyRisk().add(fullLoss);
        if (premium.compareTo(limits.maximumPremiumCommitment()) > 0) return denied(Status.PREMIUM_LIMIT);
        if (dailyRisk.compareTo(limits.dailyRiskBudget()) > 0) return denied(Status.DAILY_RISK_LIMIT);
        var marginAndCosts = funding.calculation().requiredMargin().add(maximumCosts);
        if (funds.availableCash().compareTo(fullLoss.max(marginAndCosts)) < 0) return denied(Status.INSUFFICIENT_CASH);
        if (funds.availableMargin().compareTo(marginAndCosts) < 0) return denied(Status.INSUFFICIENT_MARGIN);
        return new Decision(Status.APPROVED, Optional.of(new Exposure(premium, fullLoss, dailyRisk)));
    }

    private static boolean validLimits(Limits limits) {
        return limits != null && positive(limits.quoteMaxAge()) && positive(limits.fundingMaxAge())
                && nonnegative(limits.maximumSpread()) && positive(limits.maximumPremiumCommitment())
                && positive(limits.dailyRiskBudget());
    }

    private static boolean validScope(Scope scope, Instant now) {
        return scope != null && scope.accountId() != null && !scope.accountId().isBlank()
                && scope.accountId().equals(scope.accountId().strip()) && scope.sessionId() != null
                && now != null && now.atZone(IST).toLocalDate().equals(scope.tradingDay());
    }

    private static boolean validEntry(Instrument contract, PlaceOrder order, LocalDate tradingDay) {
        if (order == null || !NiftyOrbContractSelector.isNiftyOption(contract)
                || contract.expiry().filter(expiry -> expiry.isAfter(tradingDay)).isEmpty()) return false;
        return contract.id().equals(order.instrumentId()) && order.side() == OrderSide.BUY
                && order.orderType() == OrderType.LIMIT && order.product() == OrderProduct.INTRADAY
                && order.validity() == OrderValidity.DAY && order.variety() == OrderVariety.REGULAR
                && order.quantity() == contract.lotSize() && order.disclosedQuantity() == 0
                && order.triggerPrice().isEmpty()
                && order.limitPrice().filter(price -> positive(price) && onTick(price, contract.tickSize())).isPresent();
    }

    private static boolean freshQuote(Tick quote, Instrument contract, Duration maxAge, Instant now) {
        return quote != null && quote.instrumentId().equals(contract.id()) && positive(quote.lastPrice())
                && fresh(quote.receivedAt(), maxAge, now)
                && quote.exchangeTimestamp().filter(at -> !at.isAfter(quote.receivedAt()) && fresh(at, maxAge, now)).isPresent()
                && quote.depth().filter(depth -> !depth.bids().isEmpty() && !depth.asks().isEmpty()).isPresent();
    }

    private static boolean validLevel(Tick.Level level, BigDecimal tickSize) {
        return positive(level.price()) && onTick(level.price(), tickSize) && level.quantity() > 0 && level.orders() > 0;
    }

    /** Verifies each constituent at its own observation time and expiry. */
    public static boolean hasCurrentFunding(Funding funding, FundingRequest request, Duration maxAge,
                                            Instant notBefore, Instant now) {
        if (funding == null || request == null || notBefore == null || !positive(maxAge)
                || !validScope(request.scope(), now)
                || !validEntry(request.contract(), request.order(), request.scope().tradingDay())) return false;
        var funds = funding.eligibleFunds();
        var calculation = funding.calculation();
        var bound = funding.chargeBound();
        if (funds == null || calculation == null || bound == null || !bound.reviewed()
                || !currentEvidence(funds.evidence(), request, maxAge, notBefore, now)
                || !currentEvidence(calculation.evidence(), request, maxAge, notBefore, now)
                || !currentEvidence(bound.evidence(), request, maxAge, notBefore, now)) return false;
        var order = request.order();
        var premium = order.limitPrice().orElseThrow().multiply(BigDecimal.valueOf(order.quantity()));
        return nonnegative(funds.availableCash()) && nonnegative(funds.availableMargin())
                && nonnegative(funds.committedDailyRisk()) && positive(calculation.requiredMargin())
                && calculation.requiredMargin().compareTo(premium) == 0
                && positive(calculation.estimatedEntryCharges()) && positive(calculation.sampledEntryCharges())
                && positive(calculation.sampledExitCharges())
                && positive(bound.maximumEntryCharges()) && positive(bound.maximumAggregateExitCharges())
                && bound.maximumEntryCharges().compareTo(calculation.estimatedEntryCharges()) >= 0
                && bound.maximumEntryCharges().compareTo(calculation.sampledEntryCharges()) >= 0
                && bound.maximumAggregateExitCharges().compareTo(calculation.sampledExitCharges()) >= 0;
    }

    private static boolean currentEvidence(EvidenceWindow evidence, FundingRequest request, Duration maxAge,
                                           Instant notBefore, Instant now) {
        return evidence != null && request.equals(evidence.request()) && fresh(evidence.observedAt(), maxAge, now)
                && !evidence.observedAt().isBefore(notBefore)
                && evidence.expiresAt() != null && evidence.expiresAt().isAfter(now);
    }

    private static boolean fresh(Instant observed, Duration maxAge, Instant now) {
        return observed != null && !observed.isAfter(now) && Duration.between(observed, now).compareTo(maxAge) <= 0;
    }

    private static boolean onTick(BigDecimal price, BigDecimal tickSize) {
        return price.remainder(tickSize).signum() == 0;
    }

    private static boolean positive(Duration value) { return value != null && !value.isNegative() && !value.isZero(); }
    private static boolean positive(BigDecimal value) { return value != null && value.signum() > 0; }
    private static boolean nonnegative(BigDecimal value) { return value != null && value.signum() >= 0; }
    private static Decision denied(Status status) { return new Decision(status, Optional.empty()); }
}
