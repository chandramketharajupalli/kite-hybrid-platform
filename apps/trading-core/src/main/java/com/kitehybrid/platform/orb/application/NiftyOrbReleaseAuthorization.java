package com.kitehybrid.platform.orb.application;

import com.kitehybrid.platform.instrument.domain.Instrument;
import com.kitehybrid.platform.orb.application.NiftyOrbKiteExecutionBridge.ReleaseGate;
import com.kitehybrid.platform.orb.domain.NiftyOrbContractSelector;
import com.kitehybrid.platform.orb.domain.NiftyOrbEntryRisk.Scope;
import com.kitehybrid.platform.orb.domain.NiftyOrbStrategy;
import com.kitehybrid.platform.shared.application.ExecutionSession;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BooleanSupplier;

/** Binds one ORB dispatch to the current Java-owned release for the exact scope. */
public final class NiftyOrbReleaseAuthorization implements ReleaseGate {
    public record Request(Scope scope, Instrument contract) {}

    public record Checks(boolean ownerAuthorized, boolean staticIpVerified, boolean ownerRiskApproved,
                         boolean brokerReleaseVerified) {
        boolean approved() {
            return ownerAuthorized && staticIpVerified && ownerRiskApproved && brokerReleaseVerified;
        }
    }

    public record Approval(Request request, long revision, Instant validFrom, Instant expiresAt,
                           Checks checks, boolean withdrawn) {}

    @FunctionalInterface
    public interface Source {
        /** Read the authoritative current revision, including withdrawals, without taking a Kite session lock. */
        Optional<Approval> current(Request request);
    }

    private record Current(Approval approval, Instant observedAt) {}

    private final ExecutionSession session;
    private final String approvedAccount;
    private final BooleanSupplier enabled;
    private final Source source;
    private final Clock clock;

    public NiftyOrbReleaseAuthorization(ExecutionSession session, String approvedAccount, BooleanSupplier enabled,
                                        Source source, Clock clock) {
        this.session = Objects.requireNonNull(session);
        this.enabled = Objects.requireNonNull(enabled);
        this.source = Objects.requireNonNull(source);
        this.clock = Objects.requireNonNull(clock);
        if (approvedAccount == null || approvedAccount.isBlank() || !approvedAccount.equals(approvedAccount.strip())) {
            throw new IllegalArgumentException("ORB_RELEASE_ACCOUNT_REQUIRED");
        }
        this.approvedAccount = approvedAccount;
    }

    @Override public boolean allows(Scope scope, Instrument contract) {
        return current(new Request(scope, contract)).isPresent();
    }

    @Override public Optional<BooleanSupplier> bind(Scope scope, Instrument contract) {
        var request = new Request(scope, contract);
        return current(request).map(pinned -> () -> current(request)
                .filter(latest -> !latest.observedAt().isBefore(pinned.observedAt())
                        && pinned.approval().equals(latest.approval())).isPresent());
    }

    private Optional<Current> current(Request request) {
        try {
            var startedAt = clock.instant();
            if (!eligible(request, startedAt)) return Optional.empty();
            var approval = source.current(request);
            var now = clock.instant();
            if (now.isBefore(startedAt) || !eligible(request, now)) return Optional.empty();
            return approval.filter(value -> validApproval(request, value, now)).map(value -> new Current(value, now));
        } catch (RuntimeException unavailable) {
            return Optional.empty();
        }
    }

    private boolean eligible(Request request, Instant now) {
        var scope = request.scope();
        var contract = request.contract();
        return scope != null && approvedAccount.equals(scope.accountId()) && scope.sessionId() != null
                && NiftyOrbStrategy.date(now).equals(scope.tradingDay()) && NiftyOrbContractSelector.isNiftyOption(contract)
                && !contract.expiry().orElseThrow().isBefore(scope.tradingDay()) && enabled.getAsBoolean()
                && session.enabled() && session.authenticated() && session.tokenAvailable()
                && session.executionIdentity().filter(scope.sessionId()::equals).isPresent();
    }

    private static boolean validApproval(Request request, Approval value, Instant now) {
        return request.equals(value.request()) && value.revision() > 0 && !value.withdrawn()
                && value.checks() != null && value.checks().approved()
                && value.validFrom() != null && value.expiresAt() != null
                && !now.isBefore(value.validFrom()) && now.isBefore(value.expiresAt());
    }
}
