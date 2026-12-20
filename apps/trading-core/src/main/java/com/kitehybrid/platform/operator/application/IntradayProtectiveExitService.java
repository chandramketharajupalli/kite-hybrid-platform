package com.kitehybrid.platform.operator.application;

import com.kitehybrid.platform.historical.domain.TradingCalendar;
import com.kitehybrid.platform.instrument.domain.Instrument;
import com.kitehybrid.platform.operator.application.CandidateOrderLifecycle.Candidate;
import com.kitehybrid.platform.operator.application.IntradayProtectiveExitReview.Decision;
import com.kitehybrid.platform.operator.application.IntradayProtectiveExitReview.Observation;
import com.kitehybrid.platform.operator.application.IntradayProtectiveExitReview.Status;
import com.kitehybrid.platform.operator.application.IntradayProtectiveExitReview.Window;
import com.kitehybrid.platform.order.domain.OrderRecord;
import com.kitehybrid.platform.order.domain.OrderState;
import com.kitehybrid.platform.order.domain.command.OrderProduct;
import com.kitehybrid.platform.order.domain.command.OrderSide;
import com.kitehybrid.platform.order.domain.command.OrderType;
import com.kitehybrid.platform.order.domain.command.OrderValidity;
import com.kitehybrid.platform.order.domain.command.OrderVariety;
import com.kitehybrid.platform.order.domain.command.PlaceOrder;
import com.kitehybrid.platform.shared.application.RuntimeTradingHalt;
import com.kitehybrid.platform.shared.application.RuntimeTradingHalt.Epoch;
import com.kitehybrid.platform.shared.domain.BrokerCorrelationId;
import com.kitehybrid.platform.shared.domain.Identifiers.InstrumentId;
import com.kitehybrid.platform.shared.domain.Identifiers.OrderId;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** In-process reducing-only workflow. The production broker entry points do not use this service. */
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

    /** Price terms are provided by the Java approval source for the exact reviewed reduction. */
    public record SellTerms(OrderType type, Optional<BigDecimal> limitPrice) {
        public SellTerms {
            Objects.requireNonNull(type);
            limitPrice = limitPrice.map(BigDecimal::stripTrailingZeros);
            var valid = switch (type) {
                case MARKET -> limitPrice.isEmpty();
                case LIMIT -> limitPrice.filter(price -> price.signum() > 0 && price.scale() <= 18
                        && (long) price.precision() - price.scale() <= 18).isPresent();
                default -> false;
            };
            if (!valid) throw new IllegalArgumentException("Invalid protective sell terms");
        }
    }

    public record Approval(Reduction reduction, Instant observedAt, Instant expiresAt, Optional<SellTerms> sellTerms) {
        public Approval {
            Objects.requireNonNull(reduction);
            Objects.requireNonNull(observedAt);
            Objects.requireNonNull(expiresAt);
            Objects.requireNonNull(sellTerms);
            if (!observedAt.isBefore(expiresAt)) throw new IllegalArgumentException("Invalid approval interval");
        }

        public Approval(Reduction reduction, Instant observedAt, Instant expiresAt) {
            this(reduction, observedAt, expiresAt, Optional.empty());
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

    @FunctionalInterface
    public interface Dispatch {
        /** Synchronous, single reducing attempt. Success indicates submission only and never a fill. */
        void send(Reduction reduction, BrokerCorrelationId correlation);
    }

    @FunctionalInterface
    public interface GuardedDispatch {
        /** Receive the exact committed attempt for one reducing-only dispatch. */
        void send(Reduction reduction, OrderRecord sell);
    }

    @FunctionalInterface
    private interface DispatchBinding {
        Optional<Runnable> commit(Reduction reduction, OrderRecord entry, Optional<SellTerms> terms, Instant at);
    }

    private final IntradayProtectiveExitReview review;
    private final Clock clock;
    private final RuntimeTradingHalt halt;
    private final Evidence evidence;
    private final Approvals approvals;
    private final ProtectiveExitStore claims;
    private final boolean guarded;
    private final DispatchBinding binding;

    public IntradayProtectiveExitService(IntradayProtectiveExitReview review, Clock clock,
            RuntimeTradingHalt halt, Evidence evidence, Approvals approvals, ProtectiveExitStore claims, Dispatch dispatch) {
        this(review, clock, halt, evidence, approvals, claims, false, legacyBinding(claims, dispatch));
    }

    public static IntradayProtectiveExitService forGuardedOrders(IntradayProtectiveExitReview review, Clock clock,
            RuntimeTradingHalt halt, Evidence evidence, Approvals approvals, GuardedProtectiveExitStore claims,
            GuardedDispatch dispatch) {
        Objects.requireNonNull(dispatch);
        return new IntradayProtectiveExitService(review, clock, halt, evidence, approvals, claims, true,
                (reduction, entry, terms, at) -> {
                    var correlation = BrokerCorrelationId.generate();
                    var price = terms.orElseThrow();
                    var command = new PlaceOrder(GuardedProtectiveExitStore.orderKey(correlation),
                            reduction.position().instrumentId(), reduction.side(), reduction.quantity(), price.type(),
                            OrderProduct.INTRADAY, OrderValidity.DAY, price.limitPrice(), Optional.empty(),
                            0, OrderVariety.REGULAR);
                    var order = new OrderRecord(new OrderId(UUID.randomUUID()), command, OrderState.SUBMITTING,
                            Optional.empty(), Optional.of(correlation), Optional.empty(), at, at, 0);
                    return claims.beginGuardedDispatch(reduction, entry, order)
                            ? Optional.of(() -> dispatch.send(reduction, order)) : Optional.empty();
                });
    }

    private IntradayProtectiveExitService(IntradayProtectiveExitReview review, Clock clock, RuntimeTradingHalt halt,
            Evidence evidence, Approvals approvals, ProtectiveExitStore claims, boolean guarded, DispatchBinding binding) {
        this.review = Objects.requireNonNull(review);
        this.clock = Objects.requireNonNull(clock);
        this.halt = Objects.requireNonNull(halt);
        this.evidence = Objects.requireNonNull(evidence);
        this.approvals = Objects.requireNonNull(approvals);
        this.claims = Objects.requireNonNull(claims);
        this.guarded = guarded;
        this.binding = binding;
    }

    public Outcome execute(Scope scope) {
        Objects.requireNonNull(scope);
        var epoch = halt.epoch();
        Runnable send;
        try {
            if (!halt.runningAt(epoch)) return Outcome.DENIED;
            if (claims.isClaimed(scope.position())) return Outcome.ALREADY_CLAIMED;

            var first = evidence.latest(scope).orElseThrow();
            var decision = assess(scope, first);
            Reduction reduction;
            switch (decision.status()) {
                case UNVERIFIED -> { return Outcome.DENIED; }
                case HOLD -> { return Outcome.NO_ACTION; }
                case SQUARE_OFF_TARGET_MISSED -> { return Outcome.SQUARE_OFF_TARGET_MISSED; }
                case SESSION_CLOSED_WITH_EXPOSURE -> { return Outcome.SESSION_CLOSED_WITH_EXPOSURE; }
                case STOP_LOSS, TARGET, SQUARE_OFF_REQUIRED -> reduction = reductionFor(scope, first, decision);
                default -> throw new IllegalStateException("Unknown protective review status");
            }
            var approval = approvalFor(reduction, first).orElseThrow();
            var terms = approval.sellTerms();
            if (terms.isPresent() != guarded || !halt.runningAt(epoch)
                    || terms.flatMap(SellTerms::limitPrice)
                            .filter(price -> price.remainder(scope.instrument().tickSize()).signum() != 0).isPresent()) {
                return Outcome.DENIED;
            }
            if (!claims.tryClaim(reduction)) {
                return claims.isClaimed(scope.position()) ? Outcome.ALREADY_CLAIMED : Outcome.DENIED;
            }

            var latest = recheck(scope, reduction, first, terms, epoch);
            if (latest.isEmpty()) return Outcome.DENIED;
            var bound = latest.orElseThrow();
            var startedAt = clock.instant().truncatedTo(ChronoUnit.MICROS);
            var dispatch = binding.commit(reduction, bound.reconciled(), terms, startedAt);
            if (dispatch.isEmpty() || recheck(scope, reduction, bound, terms, epoch).isEmpty()) return Outcome.DENIED;
            send = dispatch.orElseThrow();
        } catch (RuntimeException unavailable) {
            return Outcome.DENIED;
        }

        try {
            send.run();
            return Outcome.DISPATCHED;
        } catch (RuntimeException uncertain) {
            return Outcome.DISPATCH_UNCERTAIN;
        }
    }

    private Optional<Snapshot> recheck(Scope scope, Reduction reduction, Snapshot previous,
                                       Optional<SellTerms> terms, Epoch epoch) {
        if (!halt.runningAt(epoch)) return Optional.empty();
        var latest = evidence.latest(scope).orElseThrow();
        var observedAt = latest.observation().observedAt();
        if (observedAt.isBefore(previous.observation().observedAt())
                || !latest.reconciled().equals(previous.reconciled())) return Optional.empty();
        var approval = approvalFor(reduction, latest).orElseThrow();
        var decision = assess(scope, latest);
        if (!approval.sellTerms().equals(terms) || !isTrigger(decision.status()) || !reductionFor(scope, latest, decision).equals(reduction)
                || !clock.instant().isBefore(approval.expiresAt()) || !halt.runningAt(epoch)) return Optional.empty();
        return Optional.of(latest);
    }

    private static DispatchBinding legacyBinding(ProtectiveExitStore claims, Dispatch dispatch) {
        Objects.requireNonNull(dispatch);
        return (reduction, entry, terms, at) -> {
            var correlation = BrokerCorrelationId.generate();
            return claims.beginDispatch(reduction, correlation, at)
                    ? Optional.of(() -> dispatch.send(reduction, correlation)) : Optional.empty();
        };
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
