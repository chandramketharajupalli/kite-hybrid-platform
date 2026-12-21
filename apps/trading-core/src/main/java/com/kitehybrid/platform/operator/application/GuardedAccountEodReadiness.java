package com.kitehybrid.platform.operator.application;

import com.kitehybrid.platform.historical.domain.TradingCalendar;
import com.kitehybrid.platform.operator.application.CandidateOrderLifecycle.Candidate;
import com.kitehybrid.platform.operator.application.GuardedProtectiveExitLifecycle.EodReadiness;
import com.kitehybrid.platform.shared.domain.Identifiers.InstrumentId;
import com.kitehybrid.platform.shared.domain.Identifiers.OrderId;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** Read-only aggregation of guarded position evidence for a dated account close. */
public final class GuardedAccountEodReadiness {
    public record CloseScope(UUID accountId, UUID sessionId, LocalDate tradingDate) {
        public CloseScope {
            Objects.requireNonNull(accountId);
            Objects.requireNonNull(sessionId);
            Objects.requireNonNull(tradingDate);
        }
    }

    /** The committed entry version and its total reconciled BUY units in the close inventory. */
    public record EntryBasis(long entryVersion, long openedUnits) {
        public EntryBasis {
            if (entryVersion < 0 || openedUnits <= 0) throw new IllegalArgumentException("Invalid close entry basis");
        }
    }

    public record Roster(CloseScope scope, String calendarFingerprint, Instant capturedAt, Map<Candidate, EntryBasis> entries) {
        public Roster {
            Objects.requireNonNull(scope);
            Objects.requireNonNull(calendarFingerprint);
            Objects.requireNonNull(capturedAt);
            entries = Map.copyOf(entries);
        }
    }

    @FunctionalInterface
    public interface RosterSource {
        /**
         * Read the complete, frozen close inventory from independent account evidence.
         * Include entries that are already flat and entries still awaiting a protective SELL.
         * Return an empty result when the inventory cannot be verified.
         */
        Optional<Roster> read(CloseScope scope);
    }

    private final Clock clock;
    private final RosterSource rosters;

    public GuardedAccountEodReadiness(Clock clock, RosterSource rosters) {
        this.clock = Objects.requireNonNull(clock);
        this.rosters = Objects.requireNonNull(rosters);
    }

    public EodReadiness assess(CloseScope scope, TradingCalendar calendar, List<GuardedProtectiveExitLifecycle> exits) {
        try {
            var sessions = calendar.day(scope.tradingDate()).sessions();
            if (sessions.size() != 1) return EodReadiness.UNVERIFIED;
            var close = scope.tradingDate().atTime(sessions.getFirst().close())
                    .atZone(TradingCalendar.NSE_ZONE).toInstant();
            if (clock.instant().isBefore(close)) return EodReadiness.BEFORE_CLOSE;

            var roster = rosters.read(scope).orElse(null);
            if (roster == null || !scope.equals(roster.scope()) || !calendar.fingerprint().equals(roster.calendarFingerprint())
                    || roster.capturedAt().isBefore(close) || roster.capturedAt().isAfter(clock.instant())
                    || roster.entries().isEmpty()) {
                return EodReadiness.UNVERIFIED;
            }

            var lifecycles = List.copyOf(exits);
            var unmatched = new HashSet<>(roster.entries().keySet());
            var instruments = new HashSet<InstrumentId>();
            var entryOrders = new HashSet<OrderId>();
            for (var lifecycle : lifecycles) {
                var candidate = lifecycle.candidate();
                if (!scope.accountId().equals(candidate.accountId()) || !scope.sessionId().equals(candidate.sessionId())
                        || !unmatched.remove(candidate) || !instruments.add(candidate.initialTerms().instrumentId())
                        || !entryOrders.add(candidate.orderId())) {
                    return EodReadiness.UNVERIFIED;
                }
            }
            if (!unmatched.isEmpty()) return EodReadiness.UNVERIFIED;

            var result = EodReadiness.FLAT_RECONCILED;
            for (var lifecycle : lifecycles) {
                var basis = roster.entries().get(lifecycle.candidate());
                var position = lifecycle.eodReadiness(scope.tradingDate(), calendar, basis.entryVersion(), basis.openedUnits());
                if (position == EodReadiness.EXPOSURE_REMAINS) {
                    result = EodReadiness.EXPOSURE_REMAINS;
                } else if (position != EodReadiness.FLAT_RECONCILED) {
                    return EodReadiness.UNVERIFIED;
                }
            }
            return result;
        } catch (RuntimeException unavailable) {
            return EodReadiness.UNVERIFIED;
        }
    }
}
