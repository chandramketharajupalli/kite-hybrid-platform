package com.kitehybrid.platform.orb.application;

import com.kitehybrid.platform.instrument.domain.Instrument;
import com.kitehybrid.platform.instrument.domain.InstrumentSnapshot;
import com.kitehybrid.platform.orb.domain.NiftyOrbEntryRisk;
import com.kitehybrid.platform.orb.domain.NiftyOrbEntryRisk.Funding;
import com.kitehybrid.platform.orb.domain.NiftyOrbEntryRisk.FundingRequest;
import com.kitehybrid.platform.orb.domain.NiftyOrbEntryRisk.Scope;
import com.kitehybrid.platform.orb.domain.NiftyOrbStrategy;
import com.kitehybrid.platform.order.domain.command.PlaceOrder;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/** Validates the account evidence supplied to a PAPER session without acquiring it. */
public final class NiftyOrbAccountCapture {
    public record Entitlement(Scope scope, Instant observedAt, boolean nfoEnabled, boolean misAllowed,
                              boolean limitAllowed, boolean stopLimitAllowed) {
        boolean allowsEntry() { return nfoEnabled && misAllowed && limitAllowed && stopLimitAllowed; }
    }

    public record Capture(NiftyOrbBrokerReview.Capture broker, Entitlement entitlement) {}

    private final Clock clock;
    private final Duration maximumAge;
    private final NiftyOrbBrokerReview brokerReview;

    public NiftyOrbAccountCapture(Clock clock, Duration maximumAge) {
        this.clock = Objects.requireNonNull(clock);
        this.maximumAge = Objects.requireNonNull(maximumAge);
        this.brokerReview = new NiftyOrbBrokerReview(clock, maximumAge);
    }

    /** An authenticated reconciliation capture remains usable to reduce exposure after entry permission lapses. */
    public Optional<NiftyOrbRuntime.Review> review(Scope scope, Optional<NiftyOrbSession> current,
                                                   InstrumentSnapshot master, Capture capture) {
        return capture == null ? Optional.empty() : brokerReview.map(scope, current, master, capture.broker());
    }

    public boolean entryEligible(Scope scope, Capture capture) {
        return entryEligibleAt(scope, capture, clock.instant());
    }

    /** Funding is tied to the same account capture and exact command. Risk assessment remains mandatory. */
    public Optional<Funding> entryFunding(Scope scope, Capture capture, Instrument contract, PlaceOrder order,
                                          Funding evidence) {
        Instant now = clock.instant();
        if (!entryEligibleAt(scope, capture, now)
                || !NiftyOrbEntryRisk.hasCurrentFunding(evidence, new FundingRequest(scope, contract, order),
                        maximumAge, capture.broker().positionsReceivedAt(), now)
                || !evidence.eligibleFunds().allowsEntry()) return Optional.empty();
        return Optional.of(evidence);
    }

    private boolean entryEligibleAt(Scope scope, Capture capture, Instant now) {
        if (scope == null || scope.accountId() == null || scope.accountId().isBlank()
                || !scope.accountId().equals(scope.accountId().strip()) || scope.sessionId() == null
                || !NiftyOrbStrategy.date(now).equals(scope.tradingDay()) || capture == null
                || capture.broker() == null || capture.entitlement() == null) return false;
        var broker = capture.broker();
        var entitlement = capture.entitlement();
        return broker.complete() && scope.equals(broker.scopeAtStart()) && scope.equals(broker.scopeAtEnd())
                && scope.equals(entitlement.scope()) && entitlement.allowsEntry()
                && fresh(broker.startedAt(), now) && fresh(entitlement.observedAt(), now)
                && scope.tradingDay().equals(NiftyOrbStrategy.date(broker.startedAt()))
                && scope.tradingDay().equals(NiftyOrbStrategy.date(entitlement.observedAt()))
                && atOrAfter(broker.ordersReceivedAt(), broker.startedAt())
                && atOrAfter(broker.tradesReceivedAt(), broker.ordersReceivedAt())
                && atOrAfter(broker.positionsReceivedAt(), broker.tradesReceivedAt())
                && !broker.positionsReceivedAt().isAfter(now)
                && !entitlement.observedAt().isAfter(broker.positionsReceivedAt());
    }

    private boolean fresh(Instant at, Instant now) {
        return at != null && !at.isAfter(now) && Duration.between(at, now).compareTo(maximumAge) <= 0;
    }

    private static boolean atOrAfter(Instant at, Instant earliest) {
        return at != null && !at.isBefore(earliest);
    }
}
