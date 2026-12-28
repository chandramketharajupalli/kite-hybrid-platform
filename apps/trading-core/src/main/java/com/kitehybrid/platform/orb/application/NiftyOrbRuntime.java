package com.kitehybrid.platform.orb.application;

import com.kitehybrid.platform.historical.domain.TradingCalendar;
import com.kitehybrid.platform.instrument.domain.Instrument;
import com.kitehybrid.platform.instrument.domain.InstrumentSnapshot;
import com.kitehybrid.platform.marketdata.domain.Tick;
import com.kitehybrid.platform.orb.domain.NiftyOrbContractSelector;
import com.kitehybrid.platform.orb.domain.NiftyOrbEntryRisk;
import com.kitehybrid.platform.orb.domain.NiftyOrbEntryRisk.Funding;
import com.kitehybrid.platform.orb.domain.NiftyOrbEntryRisk.FundingRequest;
import com.kitehybrid.platform.orb.domain.NiftyOrbEntryRisk.Limits;
import com.kitehybrid.platform.orb.domain.NiftyOrbEntryRisk.Scope;
import com.kitehybrid.platform.orb.domain.NiftyOrbStrategy;
import com.kitehybrid.platform.orb.domain.NiftyOrbStrategy.Bar;
import com.kitehybrid.platform.orb.domain.NiftyOrbStrategy.Range;
import com.kitehybrid.platform.order.application.OrderExecutionException;
import com.kitehybrid.platform.order.domain.command.*;
import com.kitehybrid.platform.shared.application.RuntimeTradingHalt;
import com.kitehybrid.platform.shared.domain.BrokerCorrelationId;
import com.kitehybrid.platform.shared.domain.Identifiers.OrderId;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.*;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

import static com.kitehybrid.platform.orb.application.NiftyOrbSession.*;
import static com.kitehybrid.platform.orb.domain.NiftyOrbStrategy.*;

/** Java-owned ORB lifecycle. Claims commit before any broker action. */
public final class NiftyOrbRuntime {
    public enum Outcome {
        HELD, CLAIM_LOST, ENTRY_CLAIMED, STOP_CLAIMED, CANCEL_CLAIMED, EXIT_CLAIMED,
        RECONCILIATION_REQUIRED, FLAT, FLAT_TARGET_MISSED, ESCALATION_REQUIRED
    }

    public record Settings(boolean paperEnabled, Duration entryTimeout, Duration reviewMaxAge,
                           Duration quoteMaxAge, BigDecimal maxSpread, BigDecimal stopLoss,
                           BigDecimal targetGain, int stopLimitOffsetTicks, ExitTimes exits) {
        public Settings {
            Objects.requireNonNull(exits);
            if (entryTimeout.isZero() || entryTimeout.isNegative() || reviewMaxAge.isNegative()
                    || quoteMaxAge.isNegative() || maxSpread.signum() <= 0
                    || stopLoss.signum() <= 0 || stopLoss.compareTo(BigDecimal.ONE) >= 0
                    || targetGain.signum() <= 0 || stopLimitOffsetTicks < 1) {
                throw new IllegalArgumentException("Invalid ORB rehearsal settings");
            }
        }
        public Settings(boolean paperEnabled, Duration entryTimeout, Duration reviewMaxAge,
                        Duration quoteMaxAge, BigDecimal maxSpread, BigDecimal stopLoss,
                        BigDecimal targetGain, int stopLimitOffsetTicks) {
            this(paperEnabled, entryTimeout, reviewMaxAge, quoteMaxAge, maxSpread, stopLoss, targetGain,
                    stopLimitOffsetTicks, new ExitTimes(EOD_EXIT, FLAT_TARGET, ESCALATE));
        }
        public static Settings disabled() {
            return new Settings(false, Duration.ofSeconds(30), Duration.ofSeconds(5), Duration.ofSeconds(5),
                    BigDecimal.ONE, new BigDecimal("0.20"), new BigDecimal("0.30"), 1);
        }
    }

    public record ExitTimes(LocalTime start, LocalTime flatBy, LocalTime escalateAt) {
        public ExitTimes {
            if (!start.isAfter(LAST_ENTRY) || !start.isBefore(flatBy) || !flatBy.isBefore(escalateAt)
                    || start.isAfter(EOD_EXIT) || flatBy.isAfter(FLAT_TARGET) || escalateAt.isAfter(ESCALATE)) {
                throw new IllegalArgumentException("Invalid ORB exit deadlines");
            }
        }
    }

    public record ReportedOrder(String brokerId, Status status, List<Fill> fills) {
        public ReportedOrder {
            if (brokerId == null || brokerId.isBlank() || status == Status.AWAITING_ACK) {
                throw new IllegalArgumentException("Invalid order evidence");
            }
            Objects.requireNonNull(status);
            fills = List.copyOf(fills);
        }
    }

    /** A complete, scoped reconciliation capture. The producer must include all account NFO exposure. */
    public record Review(Scope scope, Instant observedAt, long ownedUnits, boolean complete,
                         boolean otherExposureOrOrders, Map<OrderId, ReportedOrder> orders) {
        public Review { orders = Map.copyOf(orders); }
    }

    public interface PaperBroker {
        /** Report BROKER_REJECTED only for a definitive refusal that created no broker order. */
        void place(Scope scope, OrderId orderId, BrokerCorrelationId correlation,
                   Instrument contract, PlaceOrder order);
        void cancel(Scope scope, String brokerId, CancelOrder command);
    }

    interface GuardedPaperBroker extends PaperBroker {
        void place(Dispatch dispatch);
        void cancel(Dispatch dispatch);

        @Override default void place(Scope scope, OrderId id, BrokerCorrelationId correlation,
                                     Instrument contract, PlaceOrder order) {
            throw dispatchDenied();
        }

        @Override default void cancel(Scope scope, String brokerId, CancelOrder command) {
            throw dispatchDenied();
        }
    }

    /** A synchronous transport authorization that only the committing runtime can mint. */
    static final class Dispatch implements AutoCloseable {
        private final NiftyOrbSession claimed;
        private final Optional<NiftyOrbSession> reconciled;
        private final Leg leg;
        private final CancelOrder cancellation;
        private final BooleanSupplier current;
        private final Thread owner = Thread.currentThread();
        private boolean open = true;
        private boolean issued;
        private boolean validated;
        private boolean approved;

        private Dispatch(NiftyOrbSession claimed, Optional<NiftyOrbSession> reconciled, Leg leg,
                         CancelOrder cancellation, BooleanSupplier current) {
            this.claimed = claimed;
            this.reconciled = reconciled;
            this.leg = leg;
            this.cancellation = cancellation;
            this.current = current;
        }

        NiftyOrbSession claimed() { return claimed; }
        Optional<NiftyOrbSession> reconciled() { return reconciled; }
        Order order() { return claimed.orders().get(leg); }
        CancelOrder cancellation() { return cancellation; }

        Runnable finalCheck(Supplier<Runnable> captureEvidence) {
            if (owner != Thread.currentThread() || !open || issued) throw dispatchDenied();
            issued = true;
            return () -> {
                if (owner != Thread.currentThread() || !open || validated) throw dispatchDenied();
                validated = true;
                var validateEvidence = captureEvidence.get();
                if (!current.getAsBoolean()) throw dispatchDenied();
                validateEvidence.run();
                approved = true;
            };
        }

        void requireValidated() { if (!approved) throw dispatchDenied(); }

        @Override public void close() { open = false; }
    }

    static OrderCommandValidationException dispatchDenied() {
        return new OrderCommandValidationException("ORB_DISPATCH_NOT_AUTHORIZED");
    }

    @FunctionalInterface
    interface EntryFundingGate {
        boolean allows(Instrument contract, PlaceOrder order, Funding funding);
    }

    @FunctionalInterface
    interface ProtectiveReview {
        Optional<Review> current(NiftyOrbSession position, Instant requestedAt);
    }

    private final NiftyOrbStrategy strategy;
    private final NiftyOrbSessionStore sessions;
    private final PaperBroker broker;
    private final NiftyOrbFundingProvider funding;
    private final Clock clock;
    private final Settings settings;
    private final RuntimeTradingHalt tradingHalt;

    public NiftyOrbRuntime(NiftyOrbStrategy strategy, NiftyOrbSessionStore sessions,
                           PaperBroker broker, NiftyOrbFundingProvider funding, Clock clock,
                           Settings settings, RuntimeTradingHalt tradingHalt) {
        this.strategy = Objects.requireNonNull(strategy);
        this.sessions = Objects.requireNonNull(sessions);
        this.broker = Objects.requireNonNull(broker);
        this.funding = Objects.requireNonNull(funding);
        this.clock = Objects.requireNonNull(clock);
        this.settings = Objects.requireNonNull(settings);
        this.tradingHalt = Objects.requireNonNull(tradingHalt);
    }

    Outcome enter(Scope scope, TradingCalendar calendar, InstrumentSnapshot master, List<Bar> opening,
                  Bar signal, Tick quote, Review review, Limits limits, BooleanSupplier halt,
                  EntryFundingGate fundingEligible) {
        return enter(scope, calendar, master, opening, signal, quote, review, limits, halt, fundingEligible,
                OptionalLong.empty());
    }

    Outcome enter(Scope scope, TradingCalendar calendar, InstrumentSnapshot master, List<Bar> opening,
                  Bar signal, Tick quote, Review review, Limits limits, BooleanSupplier halt,
                  EntryFundingGate fundingEligible, OptionalLong expectedEntryVersion) {
        if (!settings.paperEnabled() || scope == null || limits == null) return Outcome.HELD;
        if (!(broker instanceof GuardedPaperBroker) && expectedEntryVersion.isEmpty()) {
            return enterOwned(scope, calendar, master, opening, signal, quote, review, limits, halt, fundingEligible,
                    expectedEntryVersion);
        }
        try {
            return sessions.tryWithAccount(scope.accountId(), () -> enterOwned(scope, calendar, master, opening, signal,
                    quote, review, limits, halt, fundingEligible, expectedEntryVersion)).orElse(Outcome.CLAIM_LOST);
        } catch (RuntimeException unavailable) {
            return Outcome.RECONCILIATION_REQUIRED;
        }
    }

    private Outcome enterOwned(Scope scope, TradingCalendar calendar, InstrumentSnapshot master, List<Bar> opening,
                               Bar signal, Tick quote, Review review, Limits limits, BooleanSupplier halt,
                               EntryFundingGate fundingEligible, OptionalLong expectedEntryVersion) {
        Instant now = clock.instant();
        var dispatchEpoch = tradingHalt.epoch();
        if (!tradingHalt.runningAt(dispatchEpoch) || halt.getAsBoolean() || !validReview(scope, review, now)
                || review.ownedUnits() != 0 || !review.orders().isEmpty()) return Outcome.HELD;
        var previous = sessions.find(scope.accountId());
        long version = previous.map(NiftyOrbSession::version).orElse(0L);
        if (expectedEntryVersion.isPresent() && expectedEntryVersion.getAsLong() != version) return Outcome.CLAIM_LOST;
        if (previous.isPresent() && (!previous.orElseThrow().closed()
                || !previous.orElseThrow().scope().tradingDay().isBefore(scope.tradingDay()))) return Outcome.HELD;
        var proposed = entryTerms(scope, calendar, master, opening, signal, quote, now);
        if (proposed.isEmpty()) return Outcome.HELD;
        var terms = proposed.orElseThrow();
        var request = terms.request();
        Instrument option = request.contract();
        PlaceOrder order = request.order();
        var fundingAge = limits.fundingMaxAge();
        var reviewedAt = review.observedAt();
        var captured = funding.capture(request, fundingAge, reviewedAt).orElse(null);
        if (captured == null || !funding.current(captured, fundingAge, reviewedAt)
                || !fundingEligible.allows(option, order, captured.funding())) return Outcome.HELD;
        Funding acceptedFunding = captured.funding();
        Instant claimAt = clock.instant();
        if (prices(option, quote, claimAt).isEmpty()
                || !validReview(scope, review, claimAt) || strategy.breakout(terms.range(), signal, claimAt).isEmpty()
                || !NiftyOrbEntryRisk.assess(option, order, scope, quote, acceptedFunding, limits, claimAt,
                        halt.getAsBoolean() || !tradingHalt.runningAt(dispatchEpoch))
                        .approved()) return Outcome.HELD;
        Order entry = claim(order, claimAt);
        var next = new NiftyOrbSession(Math.incrementExact(version), scope, terms.range(), option,
                claimAt.plus(settings.entryTimeout()), Map.of(Leg.ENTRY, entry), Set.of(),
                Optional.empty(), review.observedAt(), false);
        if (!sessions.compareAndSet(scope.accountId(), version, next)) return Outcome.CLAIM_LOST;
        BooleanSupplier entryCurrent = () -> {
            Instant dispatchAt = clock.instant();
            return fundingEligible.allows(option, order, acceptedFunding) && !halt.getAsBoolean()
                    && strategy.breakout(terms.range(), signal, dispatchAt).isPresent()
                    && prices(option, quote, dispatchAt).isPresent() && validReview(scope, review, dispatchAt)
                    && NiftyOrbEntryRisk.assess(option, order, scope, quote, acceptedFunding, limits, dispatchAt,
                            !tradingHalt.runningAt(dispatchEpoch)).approved();
        };
        return funding.whileCurrent(captured, fundingAge, reviewedAt, () -> {
            if (!entryCurrent.getAsBoolean()) {
                return Outcome.RECONCILIATION_REQUIRED;
            }
            return place(next, Optional.empty(), Leg.ENTRY, Outcome.ENTRY_CLAIMED, entryCurrent);
        }).orElse(Outcome.RECONCILIATION_REQUIRED);
    }

    Optional<FundingRequest> prepareFundingRequest(Scope scope, TradingCalendar calendar, InstrumentSnapshot master,
                                                  List<Bar> opening, Bar signal, Tick quote, Review review) {
        Instant now = clock.instant();
        if (!settings.paperEnabled() || !validReview(scope, review, now)
                || review.ownedUnits() != 0 || !review.orders().isEmpty()) return Optional.empty();
        return entryTerms(scope, calendar, master, opening, signal, quote, now).map(EntryTerms::request);
    }

    private record EntryTerms(Range range, FundingRequest request) {}
    private record EntrySelection(Range range, Instrument contract) {}

    Optional<Instrument> entryContract(Scope scope, TradingCalendar calendar, InstrumentSnapshot master,
                                       List<Bar> opening, Bar signal) {
        return entrySelection(scope, calendar, master, opening, signal, clock.instant()).map(EntrySelection::contract);
    }

    private Optional<EntrySelection> entrySelection(Scope scope, TradingCalendar calendar, InstrumentSnapshot master,
                                                    List<Bar> opening, Bar signal, Instant now) {
        return strategy.openingRange(calendar, scope.tradingDay(), opening, now).flatMap(range ->
                strategy.breakout(range, signal, now).flatMap(breakout ->
                        NiftyOrbContractSelector.select(master, calendar, breakout.type(), breakout.underlyingClose(), now)
                                .map(option -> new EntrySelection(range, option))));
    }

    private Optional<EntryTerms> entryTerms(Scope scope, TradingCalendar calendar, InstrumentSnapshot master,
                                            List<Bar> opening, Bar signal, Tick quote, Instant now) {
        return entrySelection(scope, calendar, master, opening, signal, now).flatMap(selection -> {
            var option = selection.contract();
            if (quote.receivedAt().isBefore(master.refreshedAt())) return Optional.empty();
            return prices(option, quote, now).map(market -> new EntryTerms(selection.range(),
                    new FundingRequest(scope, option, command(scope, option, Leg.ENTRY, option.lotSize(), market.ask(), null))));
        });
    }

    Optional<NiftyOrbSession> session(Scope scope) {
        return sessions.find(scope.accountId());
    }

    Outcome missingReview(Scope scope) {
        var current = session(scope);
        return current.map(known -> unresolved(known, clock.instant(), Outcome.RECONCILIATION_REQUIRED))
                .orElse(Outcome.HELD);
    }

    boolean nextSessionReady(Scope scope, Review review, boolean halt) {
        return settings.paperEnabled() && !halt && !tradingHalt.getAsBoolean() && validReview(scope, review, clock.instant())
                && review.ownedUnits() == 0 && review.orders().isEmpty()
                && sessions.find(scope.accountId()).filter(previous -> previous.closed()
                    && previous.scope().tradingDay().isBefore(scope.tradingDay())).isPresent();
    }

    Outcome advance(Scope scope, Review review, Optional<Bar> completedIndexBar, Optional<Tick> quote,
                    boolean halt, Optional<ProtectiveReview> protectiveReview) {
        try {
            return sessions.tryWithAccount(scope.accountId(),
                    () -> advanceOwned(scope, review, completedIndexBar, quote, halt, protectiveReview))
                    .orElseGet(() -> unresolved(scope.tradingDay(), clock.instant(), Outcome.RECONCILIATION_REQUIRED));
        } catch (RuntimeException unavailable) {
            // Claims may already have committed. Recovery must reconcile before dispatching anything else.
            return unresolved(scope.tradingDay(), clock.instant(), Outcome.RECONCILIATION_REQUIRED);
        }
    }

    private Outcome advanceOwned(Scope scope, Review review, Optional<Bar> completedIndexBar, Optional<Tick> quote,
                                 boolean halt, Optional<ProtectiveReview> protectiveReview) {
        Instant now = clock.instant();
        var current = sessions.find(scope.accountId());
        if (current.isEmpty()) return Outcome.HELD;
        var before = current.orElseThrow();
        if (!before.scope().equals(scope)) return unresolved(before, now, Outcome.RECONCILIATION_REQUIRED);
        if (!validReview(scope, review, now)
                || review.observedAt().isBefore(before.lastReview())) return unresolved(before, now, Outcome.RECONCILIATION_REQUIRED);
        var reconciled = reconcile(before, review);
        if (reconciled.isEmpty()) return unresolved(before, now, Outcome.RECONCILIATION_REQUIRED);
        var state = reconciled.orElseThrow();
        if (before.closed()) {
            return state.confirmsFlat() ? Outcome.FLAT : unresolved(before, now, Outcome.RECONCILIATION_REQUIRED);
        }
        if (state.confirmsFlat()) {
            var flat = copy(state, state.orders(), state.cancelClaims(), state.exitReason(), review.observedAt(), true);
            return persist(before, flat) ? Outcome.FLAT : Outcome.CLAIM_LOST;
        }
        var market = quote.flatMap(tick -> prices(state.contract(), tick, now));
        var reason = chooseExit(state, now, market, completedIndexBar, halt || tradingHalt.getAsBoolean());
        if (!settings.paperEnabled() || !time(now).isBefore(settings.exits().escalateAt())) {
            return retain(before, state, reason, now);
        }
        Order entry = state.orders().get(Leg.ENTRY);
        if (!entry.status().terminal() && (entry.filled() > 0 || !now.isBefore(state.entryTimeout())
                || reason.isPresent())) return cancel(before, state, Leg.ENTRY, reason, now);
        if (!entry.status().terminal()) return retain(before, state, reason, now);

        Order stop = state.orders().get(Leg.STOP);
        Order exit = state.orders().get(Leg.EXIT);
        if (exit != null) return retain(before, state, reason, now);
        if (reason.isPresent() && stop != null && !stop.status().terminal()) {
            if (market.isEmpty()) return awaitResolution(before, state, reason, now);
            return cancel(before, state, Leg.STOP, reason, now);
        }
        if (reason.isPresent() || (stop != null && stop.status().terminal())) {
            var exitReason = reason.or(() -> Optional.of(ExitReason.STOP));
            if (market.isEmpty()) return retain(before, state, exitReason, now);
            return submit(before, state, Leg.EXIT, market.orElseThrow().bid(), null, exitReason, now, quote,
                    protectiveReview);
        }
        if (stop != null) return retain(before, state, reason, now);
        BigDecimal trigger = stopTrigger(state, entry);
        BigDecimal limit = trigger.subtract(state.contract().tickSize()
                .multiply(BigDecimal.valueOf(settings.stopLimitOffsetTicks())));
        if (limit.signum() <= 0 || market.isEmpty()) return awaitResolution(before, state, reason, now);
        // A gap can put the market through the trigger before it is sent. Use a bounded LIMIT exit.
        if (market.orElseThrow().bid().compareTo(trigger) <= 0 || market.orElseThrow().last().compareTo(trigger) <= 0) {
            return submit(before, state, Leg.EXIT, market.orElseThrow().bid(), null, Optional.of(ExitReason.STOP), now,
                    quote, protectiveReview);
        }
        BigDecimal allowedGap = trigger.compareTo(BigDecimal.valueOf(50)) <= 0
                ? BigDecimal.TEN : trigger.multiply(new BigDecimal("0.20"));
        if (trigger.subtract(limit).compareTo(allowedGap) > 0) {
            return retain(before, state, Optional.of(ExitReason.STOP), now);
        }
        return submit(before, state, Leg.STOP, limit, trigger, reason, now, quote, protectiveReview);
    }

    private Optional<ExitReason> chooseExit(NiftyOrbSession state, Instant now, Optional<Prices> market,
                                             Optional<Bar> bar, boolean halt) {
        if (state.exitReason().isPresent()) return state.exitReason();
        if (halt) return Optional.of(ExitReason.HALT);
        if (!time(now).isBefore(settings.exits().start())) return Optional.of(ExitReason.EOD);
        if (bar.filter(value -> strategy.backInside(state.range(), value, now)).isPresent()) {
            return Optional.of(ExitReason.FALSE_BREAKOUT);
        }
        Order entry = state.orders().get(Leg.ENTRY);
        if (entry.filled() > 0 && market.isPresent()) {
            BigDecimal premium = market.orElseThrow().bid();
            // A working stop already owns the SELL quantity and can fill as the trigger is crossed.
            if (!state.orders().containsKey(Leg.STOP) && premium.compareTo(stopTrigger(state, entry)) <= 0) {
                return Optional.of(ExitReason.STOP);
            }
            if (premium.multiply(BigDecimal.valueOf(entry.filled())).compareTo(
                    entry.filledValue().multiply(BigDecimal.ONE.add(settings.targetGain()))) >= 0) {
                return Optional.of(ExitReason.TARGET);
            }
        }
        return Optional.empty();
    }

    private BigDecimal stopTrigger(NiftyOrbSession state, Order entry) {
        BigDecimal tick = state.contract().tickSize();
        return entry.filledValue().multiply(BigDecimal.ONE.subtract(settings.stopLoss()))
                .divide(BigDecimal.valueOf(entry.filled()).multiply(tick), 0, RoundingMode.FLOOR).multiply(tick);
    }

    private Optional<NiftyOrbSession> reconcile(NiftyOrbSession state, Review review) {
        long expectedReports = state.orders().values().stream().filter(order -> !order.rejectedWithoutBrokerId()).count();
        if (review.orders().size() != expectedReports) return Optional.empty();
        var updated = new EnumMap<Leg, Order>(Leg.class);
        for (var item : state.orders().entrySet()) {
            Order previous = item.getValue();
            ReportedOrder evidence = review.orders().get(previous.id());
            if (previous.rejectedWithoutBrokerId()) {
                if (evidence != null) return Optional.empty();
                updated.put(item.getKey(), previous);
                continue;
            }
            if (evidence == null || !validOrder(previous, evidence, review.observedAt(), state.contract())) {
                return Optional.empty();
            }
            updated.put(item.getKey(), new Order(previous.id(), previous.command(), previous.claimedAt(), previous.correlationId(),
                    Optional.of(evidence.brokerId()), evidence.status(), evidence.fills()));
        }
        var result = new NiftyOrbSession(state.version(), state.scope(), state.range(), state.contract(),
                state.entryTimeout(), updated, state.cancelClaims(), state.exitReason(), review.observedAt(), false);
        if (!result.distinctEvidenceIds() || result.ownedUnits() < 0 || result.ownedUnits() != review.ownedUnits()) {
            return Optional.empty();
        }
        return Optional.of(result);
    }

    private static boolean validOrder(Order order, ReportedOrder evidence, Instant at, Instrument contract) {
        if (at.isBefore(order.claimedAt()) || order.brokerId().filter(id -> !id.equals(evidence.brokerId())).isPresent()
                || (order.status().terminal() && (order.status() != evidence.status()
                    || evidence.fills().size() != order.fills().size()))
                || !evidence.fills().containsAll(order.fills())) return false;
        long units = 0;
        BigDecimal limit = order.command().limitPrice().orElseThrow();
        for (Fill fill : evidence.fills()) {
            if (fill.units() > order.command().quantity() - units || !order.matchesBrokerTime(fill.executedAt())
                    || fill.executedAt().isAfter(at) || fill.price().remainder(contract.tickSize()).signum() != 0
                    || (order.command().side() == OrderSide.BUY && fill.price().compareTo(limit) > 0)
                    || (order.command().side() == OrderSide.SELL && fill.price().compareTo(limit) < 0)) return false;
            units += fill.units();
        }
        return switch (evidence.status()) {
            case FILLED -> units == order.command().quantity();
            case REJECTED -> units == 0;
            case WORKING, CANCELLED -> units < order.command().quantity();
            case AWAITING_ACK -> false;
        };
    }

    private Outcome cancel(NiftyOrbSession before, NiftyOrbSession state, Leg leg, Optional<ExitReason> reason,
                           Instant now) {
        if (state.cancelClaims().contains(leg)) return awaitResolution(before, state, reason, now);
        Order order = state.orders().get(leg);
        var claims = EnumSet.noneOf(Leg.class);
        claims.addAll(state.cancelClaims());
        claims.add(leg);
        var next = copy(state, state.orders(), claims, reason, state.lastReview(), false);
        if (!persist(before, next)) return Outcome.CLAIM_LOST;
        var command = new CancelOrder(order.command().idempotencyKey() + "-cancel", order.id());
        try {
            if (broker instanceof GuardedPaperBroker guarded) {
                try (var dispatch = dispatch(next, Optional.of(state), leg, command, () -> currentExitWindow(state))) {
                    guarded.cancel(dispatch);
                }
            } else {
                broker.cancel(state.scope(), order.brokerId().orElseThrow(), command);
            }
            return unresolved(next, now, Outcome.CANCEL_CLAIMED);
        } catch (RuntimeException uncertain) {
            return unresolved(state, now, Outcome.RECONCILIATION_REQUIRED);
        }
    }

    private Outcome submit(NiftyOrbSession before, NiftyOrbSession state, Leg leg, BigDecimal limit,
                           BigDecimal trigger, Optional<ExitReason> reason, Instant now, Optional<Tick> quote,
                           Optional<ProtectiveReview> protectiveReview) {
        long owned = state.ownedUnits();
        if (owned <= 0 || owned % state.contract().lotSize() != 0) {
            // Never round a small residual quantity up to one lot.
            return awaitResolution(before, state, reason, now);
        }
        if (protectiveReview.isEmpty()) return awaitResolution(before, state, reason, now);
        var order = claim(command(state.scope(), state.contract(), leg, owned, limit, trigger), now);
        var orders = new EnumMap<Leg, Order>(state.orders());
        orders.put(leg, order);
        var next = copy(state, orders, state.cancelClaims(), reason, state.lastReview(), false);
        if (!persist(before, next)) return Outcome.CLAIM_LOST;
        Instant requestedAt = clock.instant();
        var review = protectiveReview.orElseThrow().current(state, requestedAt);
        boolean claimCurrent = sessions.find(state.scope().accountId()).filter(next::equals).isPresent();
        Instant dispatchAt = clock.instant();
        if (!claimCurrent || !time(dispatchAt).isBefore(settings.exits().escalateAt())
                || quote.flatMap(tick -> prices(state.contract(), tick, dispatchAt)).isEmpty()
                || review.filter(proof -> validReview(state.scope(), proof, dispatchAt)
                        && !proof.observedAt().isBefore(requestedAt) && proof.ownedUnits() == order.command().quantity())
                    .flatMap(proof -> reconcile(state, proof)).isEmpty()) {
            return unresolved(next, dispatchAt, Outcome.RECONCILIATION_REQUIRED);
        }
        return place(next, Optional.of(state), leg, leg == Leg.STOP ? Outcome.STOP_CLAIMED : Outcome.EXIT_CLAIMED,
                () -> currentExitWindow(state)
                        && quote.flatMap(tick -> prices(state.contract(), tick, clock.instant())).isPresent());
    }

    private boolean currentExitWindow(NiftyOrbSession state) {
        Instant now = clock.instant();
        return date(now).equals(state.scope().tradingDay()) && time(now).isBefore(settings.exits().escalateAt())
                && fresh(state.lastReview(), now, settings.reviewMaxAge());
    }

    private Dispatch dispatch(NiftyOrbSession claimed, Optional<NiftyOrbSession> reconciled, Leg leg,
                              CancelOrder cancellation, BooleanSupplier eligible) {
        return new Dispatch(claimed, reconciled, leg, cancellation,
                () -> sessions.find(claimed.scope().accountId()).filter(claimed::equals).isPresent()
                        && eligible.getAsBoolean());
    }

    private Outcome place(NiftyOrbSession state, Optional<NiftyOrbSession> reconciled, Leg leg, Outcome success,
                          BooleanSupplier eligible) {
        Order order = state.orders().get(leg);
        try {
            if (broker instanceof GuardedPaperBroker guarded) {
                try (var dispatch = dispatch(state, reconciled, leg, null, eligible)) {
                    guarded.place(dispatch);
                }
            } else {
                broker.place(state.scope(), order.id(), order.correlationId(), state.contract(), order.command());
            }
            return unresolved(state, clock.instant(), success);
        } catch (RuntimeException failure) {
            if (failure instanceof OrderExecutionException rejection
                    && rejection.category() == OrderExecutionException.Category.BROKER_REJECTED) {
                recordRejection(state, leg, order);
            }
            return unresolved(state, clock.instant(), Outcome.RECONCILIATION_REQUIRED);
        }
    }

    private void recordRejection(NiftyOrbSession state, Leg leg, Order order) {
        var rejected = new Order(order.id(), order.command(), order.claimedAt(), order.correlationId(),
                Optional.empty(), Status.REJECTED, List.of());
        var orders = new EnumMap<Leg, Order>(state.orders());
        orders.put(leg, rejected);
        Instant rejectedAt = clock.instant();
        Instant earliestReview = rejectedAt.isAfter(state.lastReview()) ? rejectedAt : state.lastReview();
        try {
            persist(state, copy(state, orders, state.cancelClaims(), state.exitReason(), earliestReview, false));
        } catch (RuntimeException unavailable) {
            // Reconcile the original claim if storing the rejection is uncertain.
        }
    }

    private Outcome retain(NiftyOrbSession before, NiftyOrbSession state, Optional<ExitReason> reason, Instant now) {
        if (!before.orders().equals(state.orders()) || !before.exitReason().equals(reason)) {
            if (!persist(before, copy(state, state.orders(), state.cancelClaims(), reason, state.lastReview(), false))) {
                return Outcome.CLAIM_LOST;
            }
        }
        return unresolved(state, now, reason.isPresent() ? Outcome.RECONCILIATION_REQUIRED : Outcome.HELD);
    }

    private Outcome awaitResolution(NiftyOrbSession before, NiftyOrbSession state, Optional<ExitReason> reason,
                                    Instant now) {
        Outcome outcome = retain(before, state, reason, now);
        return outcome == Outcome.HELD ? Outcome.RECONCILIATION_REQUIRED : outcome;
    }

    private static NiftyOrbSession copy(NiftyOrbSession state, Map<Leg, Order> orders, Set<Leg> cancels,
                                        Optional<ExitReason> reason, Instant at, boolean closed) {
        return new NiftyOrbSession(Math.incrementExact(state.version()), state.scope(), state.range(), state.contract(),
                state.entryTimeout(), orders, cancels, reason, at, closed);
    }

    private boolean persist(NiftyOrbSession previous, NiftyOrbSession next) {
        return sessions.compareAndSet(previous.scope().accountId(), previous.version(), next);
    }

    private boolean validReview(Scope scope, Review review, Instant now) {
        return date(now).equals(scope.tradingDay()) && scope.equals(review.scope()) && review.complete()
                && !review.otherExposureOrOrders() && review.ownedUnits() >= 0
                && fresh(review.observedAt(), now, settings.reviewMaxAge());
    }

    private record Prices(BigDecimal bid, BigDecimal ask, BigDecimal last) {}

    private Optional<Prices> prices(Instrument option, Tick tick, Instant now) {
        if (!option.id().equals(tick.instrumentId()) || !fresh(tick.receivedAt(), now, settings.quoteMaxAge())
                || tick.exchangeTimestamp().filter(at -> !at.isAfter(tick.receivedAt())
                    && fresh(at, now, settings.quoteMaxAge())).isEmpty() || tick.depth().isEmpty()) return Optional.empty();
        var depth = tick.depth().orElseThrow();
        if (depth.bids().isEmpty() || depth.asks().isEmpty()) return Optional.empty();
        var bid = depth.bids().getFirst();
        var ask = depth.asks().getFirst();
        BigDecimal spread = ask.price().subtract(bid.price());
        if (bid.quantity() < option.lotSize() || ask.quantity() < option.lotSize() || bid.price().signum() <= 0
                || spread.signum() < 0 || spread.compareTo(settings.maxSpread()) > 0
                || bid.price().remainder(option.tickSize()).signum() != 0
                || ask.price().remainder(option.tickSize()).signum() != 0) return Optional.empty();
        return Optional.of(new Prices(bid.price(), ask.price(), tick.lastPrice()));
    }

    private static boolean fresh(Instant observed, Instant now, Duration maxAge) {
        return !observed.isAfter(now) && Duration.between(observed, now).compareTo(maxAge) <= 0;
    }

    private static PlaceOrder command(Scope scope, Instrument contract, Leg leg, long units,
                                      BigDecimal limit, BigDecimal trigger) {
        var key = "nifty-orb-" + UUID.nameUUIDFromBytes(
                (scope.accountId() + "|" + scope.tradingDay() + "|" + leg).getBytes(StandardCharsets.UTF_8));
        return new PlaceOrder(key, contract.id(), leg == Leg.ENTRY ? OrderSide.BUY : OrderSide.SELL,
                units, leg == Leg.STOP ? OrderType.STOP_LIMIT : OrderType.LIMIT,
                OrderProduct.INTRADAY, OrderValidity.DAY, Optional.of(limit), Optional.ofNullable(trigger),
                0, OrderVariety.REGULAR);
    }

    private static Order claim(PlaceOrder command, Instant now) {
        var id = new OrderId(UUID.nameUUIDFromBytes(command.idempotencyKey().getBytes(StandardCharsets.UTF_8)));
        return new Order(id, command, now, BrokerCorrelationId.generate(), Optional.empty(),
                Status.AWAITING_ACK, List.of());
    }

    private Outcome unresolved(NiftyOrbSession state, Instant now, Outcome otherwise) {
        return unresolved(state.scope().tradingDay(), now, otherwise);
    }

    private Outcome unresolved(LocalDate tradingDay, Instant now, Outcome otherwise) {
        if (date(now).isAfter(tradingDay)) return Outcome.ESCALATION_REQUIRED;
        LocalTime time = time(now);
        if (!time.isBefore(settings.exits().escalateAt())) return Outcome.ESCALATION_REQUIRED;
        if (!time.isBefore(settings.exits().flatBy())) return Outcome.FLAT_TARGET_MISSED;
        return otherwise;
    }
}
