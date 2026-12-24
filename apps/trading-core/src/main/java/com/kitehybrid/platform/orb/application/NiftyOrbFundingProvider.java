package com.kitehybrid.platform.orb.application;

import com.kitehybrid.platform.orb.domain.NiftyOrbEntryRisk;
import com.kitehybrid.platform.orb.domain.NiftyOrbEntryRisk.Funding;
import com.kitehybrid.platform.orb.domain.NiftyOrbEntryRisk.FundingRequest;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Supplier;

/** Java-owned funding authority for the opt-in PAPER entry path. */
public final class NiftyOrbFundingProvider {
    public record Approval(long revision, Funding funding) {
        @Override public String toString() { return "Approval[withheld]"; }
    }

    /**
     * Lookup of independently approved evidence. In-process sources publish and withdraw under the source's monitor.
     * Each replacement or reinstatement for a request uses a new revision.
     */
    @FunctionalInterface
    public interface Source {
        Optional<Approval> current(FundingRequest request);

        /** Durable sources hold their approval guard throughout the action. */
        default <T> Optional<T> whileCurrent(FundingRequest request, Function<Approval, Optional<T>> action) {
            return current(request).flatMap(action);
        }
    }

    record Captured(FundingRequest request, Approval approval) {
        Funding funding() { return approval.funding(); }
    }

    private final Clock clock;
    private final Source source;

    public NiftyOrbFundingProvider(Clock clock, Source source) {
        this.clock = Objects.requireNonNull(clock);
        this.source = Objects.requireNonNull(source);
    }

    Optional<Captured> capture(FundingRequest request, Duration maximumAge, Instant notBefore) {
        synchronized (source) {
            return approved(request, maximumAge, notBefore).map(approval -> new Captured(request, approval));
        }
    }

    boolean current(Captured captured, Duration maximumAge, Instant notBefore) {
        synchronized (source) {
            return unchanged(captured, maximumAge, notBefore);
        }
    }

    /** Serialize the final PAPER dispatch decision with approval withdrawal. */
    <T> Optional<T> whileCurrent(Captured captured, Duration maximumAge, Instant notBefore, Supplier<T> dispatch) {
        synchronized (source) {
            if (captured == null) return Optional.empty();
            try {
                return source.whileCurrent(captured.request(), approval -> captured.approval().equals(approval)
                        && eligible(approval, captured.request(), maximumAge, notBefore)
                        ? Optional.of(dispatch.get()) : Optional.empty());
            } catch (RuntimeException unavailable) {
                // The durable entry claim is already present. A lost outcome requires reconciliation.
                return Optional.empty();
            }
        }
    }

    private boolean unchanged(Captured captured, Duration maximumAge, Instant notBefore) {
        return captured != null && approved(captured.request(), maximumAge, notBefore)
                .filter(captured.approval()::equals).isPresent();
    }

    private Optional<Approval> approved(FundingRequest request, Duration maximumAge, Instant notBefore) {
        if (request == null) return Optional.empty();
        try {
            return source.current(request).filter(approval -> eligible(approval, request, maximumAge, notBefore));
        } catch (RuntimeException unavailable) {
            return Optional.empty();
        }
    }

    private boolean eligible(Approval approval, FundingRequest request, Duration maximumAge, Instant notBefore) {
        return approval.revision() > 0
                && NiftyOrbEntryRisk.hasCurrentFunding(approval.funding(), request, maximumAge, notBefore, clock.instant())
                && approval.funding().eligibleFunds().allowsEntry();
    }
}
