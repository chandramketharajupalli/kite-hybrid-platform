package com.kitehybrid.platform.orb.application;

import com.kitehybrid.platform.orb.application.NiftyOrbReleaseAuthorization.Approval;
import com.kitehybrid.platform.orb.application.NiftyOrbReleaseAuthorization.Checks;
import com.kitehybrid.platform.orb.application.NiftyOrbReleaseAuthorization.Request;
import com.kitehybrid.platform.orb.application.NiftyOrbReleaseAuthorization.Source;
import com.kitehybrid.platform.orb.domain.NiftyOrbContractSelector;
import com.kitehybrid.platform.orb.domain.NiftyOrbStrategy;

import java.time.Clock;
import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Projects a committed Java control-plane review into the bridge's scoped release approval. */
public final class NiftyOrbReleaseEvidence implements Source {
    public enum Requirement { OWNER_AUTHORIZATION, STATIC_IP, OWNER_RISK, BROKER_RELEASE }

    public record Attestation(Requirement requirement, Request request, Instant reviewedAt, Instant expiresAt,
                              boolean verified) {}

    public record Review(Request request, long revision, Instant publishedAt, Optional<Instant> withdrawnAt,
                         List<Attestation> attestations) {
        public Review {
            attestations = List.copyOf(attestations);
        }
    }

    @FunctionalInterface
    public interface Repository {
        /**
         * Read one atomically committed current review from Java-owned storage, including any withdrawal.
         * An attestation change requires a new revision. Report unavailable or uncertain state by throwing.
         * Reads must neither use a cached prior review nor acquire the Kite session lock.
         */
        Optional<Review> findCurrent(Request request);
    }

    private static final Checks VERIFIED_CHECKS = new Checks(true, true, true, true);

    private final Repository repository;
    private final Clock clock;

    public NiftyOrbReleaseEvidence(Repository repository, Clock clock) {
        this.repository = Objects.requireNonNull(repository);
        this.clock = Objects.requireNonNull(clock);
    }

    @Override public Optional<Approval> current(Request request) {
        try {
            var startedAt = clock.instant();
            if (!validScope(request, startedAt)) return Optional.empty();
            var review = repository.findCurrent(request);
            var now = clock.instant();
            if (now.isBefore(startedAt) || !validScope(request, now)) return Optional.empty();
            return review.flatMap(value -> evidenceExpiry(request, value, now)
                    .filter(expiry -> value.attestations().stream().allMatch(Attestation::verified))
                    .map(expiry -> new Approval(request, value.revision(), value.publishedAt(), expiry,
                            VERIFIED_CHECKS, false)));
        } catch (RuntimeException unavailable) {
            return Optional.empty();
        }
    }

    /** A complete review can be recorded with a held attestation, which denies release. */
    public static boolean validForPublication(Request request, Review review, Instant now) {
        return review != null && now != null && validScope(request, now) && evidenceExpiry(request, review, now).isPresent();
    }

    private static Optional<Instant> evidenceExpiry(Request request, Review review, Instant now) {
        var day = request.scope().tradingDay();
        var publishedAt = review.publishedAt();
        if (!request.equals(review.request()) || review.revision() <= 0
                || review.withdrawnAt() == null || review.withdrawnAt().isPresent()
                || publishedAt == null || publishedAt.isAfter(now) || !day.equals(NiftyOrbStrategy.date(publishedAt))) {
            return Optional.empty();
        }

        var outstanding = EnumSet.allOf(Requirement.class);
        var expiresAt = Instant.MAX;
        for (var attestation : review.attestations()) {
            var reviewedAt = attestation.reviewedAt();
            var expiry = attestation.expiresAt();
            if (!outstanding.remove(attestation.requirement())
                    || !request.equals(attestation.request()) || reviewedAt == null || reviewedAt.isAfter(publishedAt)
                    || !day.equals(NiftyOrbStrategy.date(reviewedAt)) || expiry == null || !now.isBefore(expiry)) {
                return Optional.empty();
            }
            if (expiry.isBefore(expiresAt)) expiresAt = expiry;
        }
        return outstanding.isEmpty() ? Optional.of(expiresAt) : Optional.empty();
    }

    private static boolean validScope(Request request, Instant now) {
        if (request == null || request.scope() == null || !NiftyOrbContractSelector.isNiftyOption(request.contract())) {
            return false;
        }
        var scope = request.scope();
        var account = scope.accountId();
        return account != null && !account.isBlank() && account.equals(account.strip()) && scope.sessionId() != null
                && NiftyOrbStrategy.date(now).equals(scope.tradingDay())
                && !request.contract().expiry().orElseThrow().isBefore(scope.tradingDay());
    }
}
