package com.kitehybrid.platform.operator.application;

import com.kitehybrid.platform.historical.domain.TradingCalendar;
import com.kitehybrid.platform.operator.application.GuardedAccountEodReadiness.CloseScope;
import com.kitehybrid.platform.operator.application.GuardedAccountEodReadiness.Roster;
import com.kitehybrid.platform.operator.application.GuardedProtectiveExitLifecycle.EodReadiness;
import com.kitehybrid.platform.operator.application.JavaOwnedEodRosterSource.AccountEvidence;
import com.kitehybrid.platform.operator.application.JavaOwnedEodRosterSource.EvidenceSource;
import java.time.Clock;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Explicitly publishes a frozen account capture before assessing its reconciled positions. */
public final class GuardedEodCaptureHandoff {
    @FunctionalInterface
    public interface Publication {
        /** Returns true for a committed publication or an exact replay of the committed capture. */
        boolean publish(CloseScope scope, AccountEvidence capture);
    }

    private final EvidenceSource frozenLedger;
    private final Publication publication;
    private final JavaOwnedEodRosterSource durableRoster;
    private final TradingCalendar calendar;
    private final GuardedAccountEodReadiness readiness;

    public GuardedEodCaptureHandoff(EvidenceSource frozenLedger, Publication publication,
                                   JavaOwnedEodRosterSource durableRoster, TradingCalendar calendar, Clock clock) {
        this.frozenLedger = Objects.requireNonNull(frozenLedger);
        this.publication = Objects.requireNonNull(publication);
        this.durableRoster = Objects.requireNonNull(durableRoster);
        this.calendar = Objects.requireNonNull(calendar);
        this.readiness = new GuardedAccountEodReadiness(clock, this::publishAndRead);
    }

    public EodReadiness assess(CloseScope scope, List<GuardedProtectiveExitLifecycle> exits) {
        return readiness.assess(scope, calendar, exits);
    }

    private Optional<Roster> publishAndRead(CloseScope scope) {
        var verified = durableRoster.verifyCapture(scope, frozenLedger).orElse(null);
        if (verified == null || !publication.publish(scope, verified.capture())) return Optional.empty();
        return durableRoster.read(scope).filter(verified.roster()::equals);
    }
}
