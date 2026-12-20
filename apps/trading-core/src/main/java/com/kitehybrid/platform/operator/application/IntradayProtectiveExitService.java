package com.kitehybrid.platform.operator.application;

import com.kitehybrid.platform.historical.domain.TradingCalendar;
import com.kitehybrid.platform.instrument.domain.Instrument;
import com.kitehybrid.platform.operator.application.CandidateOrderLifecycle.Candidate;
import com.kitehybrid.platform.operator.application.IntradayProtectiveExitReview.Decision;
import com.kitehybrid.platform.operator.application.IntradayProtectiveExitReview.Observation;
import com.kitehybrid.platform.operator.application.IntradayProtectiveExitReview.Status;
import com.kitehybrid.platform.operator.application.IntradayProtectiveExitReview.Window;
import com.kitehybrid.platform.order.domain.OrderRecord;
import com.kitehybrid.platform.order.domain.command.OrderSide;
import com.kitehybrid.platform.shared.application.RuntimeTradingHalt;
import com.kitehybrid.platform.shared.domain.Identifiers.InstrumentId;
import com.kitehybrid.platform.shared.domain.Identifiers.OrderId;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** In-process reducing-only workflow exercised with mock ports. No runtime or broker adapter is wired. */
public final class IntradayProtectiveExitService {
    public enum Outcome {
        NO_ACTION, SQUARE_OFF_TARGET_MISSED, SESSION_CLOSED_WITH_EXPOSURE,
        DENIED, ALREADY_CLAIMED, DISPATCHED, DISPATCH_UNCERTAIN
    }

    public record Scope(Candidate entry, Instrument instrument, TradingCalendar calendar, Window window) {
        public Scope {
            Objects.requireNonNull(entry);
            Objects.requireNonNull(instrument);
            Objects.requireNonNull(calendar);
            Objects.requireNonNull(window);
            if (!entry.initialTerms().instrumentId().equals(instrument.id())
                    || !window.calendarFingerprint().equals(calendar.fingerprint())) {
                throw new IllegalArgumentException("Protective scope mismatch");
            }
        }

        private PositionKey position() {
            return new PositionKey(entry.accountId(), instrument.id(), window.date());
        }
    }

    public record Snapshot(OrderRecord reconciled, Observation observation) {
        public Snapshot {
            Objects.requireNonNull(reconciled);
            Objects.requireNonNull(observation);
        }
    }

    /** One reviewed position per account, instrument and trading date across all triggers and reconnects. */
    public record PositionKey(UUID accountId, InstrumentId instrumentId, LocalDate tradingDate) {
        public PositionKey {
            Objects.requireNonNull(accountId);
            Objects.requireNonNull(instrumentId);
            Objects.requireNonNull(tradingDate);
        }
    }

    public record Reduction(PositionKey position, OrderId entryOrderId, long entryVersion,
                            UUID sessionId, long quantity, Status trigger, Window window) {
        public Reduction {
            Objects.requireNonNull(position);
            Objects.requireNonNull(entryOrderId);
            Objects.requireNonNull(sessionId);
            Objects.requireNonNull(trigger);
            Objects.requireNonNull(window);
            if (entryVersion < 0 || quantity <= 0 || !isTrigger(trigger)
                    || !position.tradingDate().equals(window.date())) {
                throw new IllegalArgumentException("Invalid reducing intent");
            }
        }

        public OrderSide side() { return OrderSide.SELL; }
    }

    public record Approval(Reduction reduction, Instant observedAt, Instant expiresAt) {
        public Approval {
            Objects.requireNonNull(reduction);
            Objects.requireNonNull(observedAt);
            Objects.requireNonNull(expiresAt);
            if (!observedAt.isBefore(expiresAt)) throw new IllegalArgumentException("Invalid approval interval");
        }
    }

    @FunctionalInterface
    public interface Evidence {
        Optional<Snapshot> latest(Scope scope);
    }

    @FunctionalInterface
    public interface Approvals {
        Optional<Approval> current(Reduction reduction);
    }

    public interface Claims {
        boolean isClaimed(PositionKey position);

        /** Atomically commit the first claim for the position. Keep it even if dispatch fails or is uncertain. */
        boolean tryClaim(Reduction reduction);
    }

    @FunctionalInterface
    public interface Dispatch {
        /** Synchronous, single reducing attempt. Success indicates submission only and never a fill. */
        void send(Reduction reduction);
    }

    private final IntradayProtectiveExitReview review;
    private final Clock clock;
    private final RuntimeTradingHalt halt;
    private final Evidence evidence;
    private final Approvals approvals;
    private final Claims claims;
    private final Dispatch dispatch;

    public IntradayProtectiveExitService(IntradayProtectiveExitReview review, Clock clock,
            RuntimeTradingHalt halt, Evidence evidence, Approvals approvals, Claims claims, Dispatch dispatch) {
        this.review = Objects.requireNonNull(review);
        this.clock = Objects.requireNonNull(clock);
        this.halt = Objects.requireNonNull(halt);
        this.evidence = Objects.requireNonNull(evidence);
        this.approvals = Objects.requireNonNull(approvals);
        this.claims = Objects.requireNonNull(claims);
        this.dispatch = Objects.requireNonNull(dispatch);
    }

    public Outcome execute(Scope scope) {
        Objects.requireNonNull(scope);
        var epoch = halt.epoch();
        Reduction reduction;
        try {
            if (!halt.runningAt(epoch)) return Outcome.DENIED;
            if (claims.isClaimed(scope.position())) return Outcome.ALREADY_CLAIMED;

            var first = evidence.latest(scope).orElseThrow();
            var decision = assess(scope, first);
            switch (decision.status()) {
                case UNVERIFIED -> { return Outcome.DENIED; }
                case HOLD -> { return Outcome.NO_ACTION; }
                case SQUARE_OFF_TARGET_MISSED -> { return Outcome.SQUARE_OFF_TARGET_MISSED; }
                case SESSION_CLOSED_WITH_EXPOSURE -> { return Outcome.SESSION_CLOSED_WITH_EXPOSURE; }
                case STOP_LOSS, TARGET, SQUARE_OFF_REQUIRED -> reduction = reductionFor(scope, first, decision);
                default -> throw new IllegalStateException("Unknown protective review status");
            }
            if (approvalFor(reduction, first).isEmpty() || !halt.runningAt(epoch)) return Outcome.DENIED;
            if (!claims.tryClaim(reduction)) return Outcome.ALREADY_CLAIMED;

            if (!halt.runningAt(epoch)) return Outcome.DENIED;
            var latest = evidence.latest(scope).orElseThrow();
            if (latest.observation().observedAt().isBefore(first.observation().observedAt())) return Outcome.DENIED;
            var approval = approvalFor(reduction, latest).orElseThrow();
            var refreshed = assess(scope, latest);
            if (!isTrigger(refreshed.status()) || !reductionFor(scope, latest, refreshed).equals(reduction)
                    || !clock.instant().isBefore(approval.expiresAt())
                    || !halt.runningAt(epoch)) return Outcome.DENIED;
        } catch (RuntimeException unavailable) {
            return Outcome.DENIED;
        }

        try {
            dispatch.send(reduction);
            return Outcome.DISPATCHED;
        } catch (RuntimeException uncertain) {
            return Outcome.DISPATCH_UNCERTAIN;
        }
    }

    private Decision assess(Scope scope, Snapshot snapshot) {
        return review.assess(scope.entry(), snapshot.reconciled(), scope.instrument(),
                scope.calendar(), scope.window(), snapshot.observation());
    }

    private static Reduction reductionFor(Scope scope, Snapshot snapshot, Decision decision) {
        return new Reduction(scope.position(), scope.entry().orderId(), snapshot.reconciled().version(),
                scope.entry().sessionId(), decision.reviewedUnits(), decision.status(), scope.window());
    }

    private Optional<Approval> approvalFor(Reduction reduction, Snapshot snapshot) {
        var approval = approvals.current(reduction);
        var now = clock.instant();
        return approval.filter(current -> current.reduction().equals(reduction)
                && !current.observedAt().isBefore(snapshot.observation().observedAt())
                && !current.observedAt().isAfter(now) && now.isBefore(current.expiresAt()));
    }

    private static boolean isTrigger(Status status) {
        return status == Status.STOP_LOSS || status == Status.TARGET || status == Status.SQUARE_OFF_REQUIRED;
    }
}
