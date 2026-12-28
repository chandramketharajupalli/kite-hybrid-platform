package com.kitehybrid.platform.orb.infrastructure;

import com.kitehybrid.platform.historical.domain.TradingCalendar;
import com.kitehybrid.platform.instrument.domain.Instrument;
import com.kitehybrid.platform.instrument.domain.InstrumentSnapshot;
import com.kitehybrid.platform.orb.application.NiftyOrbAccountCapture.Capture;
import com.kitehybrid.platform.orb.application.NiftyOrbAccountCapture.Entitlement;
import com.kitehybrid.platform.orb.application.NiftyOrbFullFeed;
import com.kitehybrid.platform.orb.application.NiftyOrbMarketCapture;
import com.kitehybrid.platform.orb.application.NiftyOrbPaperExecution;
import com.kitehybrid.platform.orb.application.NiftyOrbPaperWorkflow;
import com.kitehybrid.platform.orb.application.NiftyOrbPaperWorkflow.Evidence;
import com.kitehybrid.platform.orb.application.NiftyOrbRuntime.Outcome;
import com.kitehybrid.platform.orb.application.NiftyOrbSession;
import com.kitehybrid.platform.orb.application.NiftyOrbSessionStore;
import com.kitehybrid.platform.orb.domain.NiftyOrbEntryRisk.FundingRequest;
import com.kitehybrid.platform.orb.domain.NiftyOrbEntryRisk.Limits;
import com.kitehybrid.platform.orb.domain.NiftyOrbEntryRisk.Scope;
import com.kitehybrid.platform.orb.domain.NiftyOrbStrategy;
import com.kitehybrid.platform.shared.application.RuntimeTradingHalt;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/** Runs the existing ORB workflow from an explicitly supplied, scoped PAPER market session. */
public final class NiftyOrbOperationalPaperScheduler {
    private static final Duration FUNDING_REVIEW_WINDOW = Duration.ofSeconds(5);

    /** Exact proposal for an independent PAPER funding reviewer. This value cannot approve or dispatch an order. */
    public record FundingDraft(FundingRequest request, Instant accountReviewedAt, Instant expiresAt) {}

    public record Session(Scope scope, TradingCalendar calendar, InstrumentSnapshot master, long streamGeneration,
                          Optional<Entitlement> entitlement) {
        public Session {
            Objects.requireNonNull(scope);
            Objects.requireNonNull(calendar);
            Objects.requireNonNull(master);
            Objects.requireNonNull(entitlement);
            if (scope.sessionId() == null || scope.tradingDay() == null || streamGeneration <= 0) {
                throw new IllegalArgumentException("ORB_PAPER_SESSION_SCOPE_INVALID");
            }
        }
    }

    /** An authorized market-data owner may request FULL quotes for the exact selected contract. */
    @FunctionalInterface
    public interface OptionSubscription {
        void select(Session session, Instrument contract);
    }

    public record Inputs(String accountId, Instrument index, Limits limits, Supplier<Optional<Session>> current,
                         OptionSubscription options) {
        public Inputs {
            if (accountId == null || accountId.isBlank() || accountId.length() > 128
                    || !accountId.equals(accountId.strip()) || accountId.chars().anyMatch(Character::isISOControl)) {
                throw new IllegalArgumentException("ORB_PAPER_ACCOUNT_INVALID");
            }
            Objects.requireNonNull(index);
            Objects.requireNonNull(limits);
            Objects.requireNonNull(current);
            Objects.requireNonNull(options);
        }

        Optional<Session> currentFor(Scope scope, Instrument contract) {
            return current.get().filter(session -> session.scope().equals(scope) && accountId.equals(scope.accountId())
                    && contract.equals(session.master().byId().get(contract.id())));
        }
    }

    private final Inputs inputs;
    private final NiftyOrbMarketCapture market;
    private final NiftyOrbFullFeed feed;
    private final NiftyOrbSessionStore sessions;
    private final NiftyOrbPaperExecution execution;
    private final NiftyOrbPaperWorkflow workflow;
    private final RuntimeTradingHalt halt;
    private final Clock clock;
    private volatile Outcome latest = Outcome.HELD;
    private PendingFunding pendingFunding;

    NiftyOrbOperationalPaperScheduler(Inputs inputs, NiftyOrbMarketCapture market, NiftyOrbFullFeed feed,
                                      NiftyOrbSessionStore sessions, NiftyOrbPaperExecution execution,
                                      NiftyOrbPaperWorkflow workflow, RuntimeTradingHalt halt, Clock clock) {
        this.inputs = inputs;
        this.market = market;
        this.feed = feed;
        this.sessions = sessions;
        this.execution = execution;
        this.workflow = workflow;
        this.halt = halt;
        this.clock = clock;
    }

    @Scheduled(initialDelay = 1_000, fixedDelay = 1_000)
    public synchronized void scheduledTick() {
        Outcome outcome;
        try {
            outcome = cycle();
        } catch (RuntimeException unavailable) {
            pendingFunding = null;
            halt.halt();
            outcome = Outcome.RECONCILIATION_REQUIRED;
        }
        if (outcome != latest) {
            latest = outcome;
            LoggerFactory.getLogger(NiftyOrbOperationalPaperScheduler.class).info("ORB PAPER outcome={}", outcome);
        }
    }

    private Outcome cycle() {
        var previous = sessions.find(inputs.accountId());
        var session = inputs.current().get().filter(this::validSession);
        if (session.isEmpty()) {
            pendingFunding = null;
            return previous.filter(state -> !state.closed())
                    .map(state -> workflow.advance(state.scope(), null, null)).orElse(Outcome.HELD);
        }
        var frame = session.orElseThrow();
        var scope = frame.scope();
        var master = frame.master();
        var active = previous.filter(state -> !state.closed()
                || !state.scope().tradingDay().isBefore(scope.tradingDay()));
        boolean bound = market.bind(scope, master, frame.streamGeneration());
        var index = bound ? market.indexCapture(scope, master) : Optional.<NiftyOrbFullFeed.IndexCapture>empty();
        var contract = active.map(NiftyOrbSession::contract).or(() ->
                index.flatMap(capture -> workflow.entryContract(scope, frame.calendar(), master, capture)));
        var option = contract.filter(instrument -> bound && market.selectOption(scope, master, instrument))
                .flatMap(instrument -> {
                    inputs.options().select(frame, instrument);
                    return market.optionCapture(scope, master, instrument);
                });
        var quote = contract.flatMap(instrument -> option.flatMap(capture ->
                feed.optionQuote(scope, master, instrument, capture)));
        var account = execution.capture(scope, master, quote, frame.entitlement().orElse(null));
        var observed = new Evidence(index, option, account);
        if (active.isPresent()) {
            pendingFunding = null;
            return workflow.cycle(scope, frame.calendar(), master, observed, inputs.limits());
        }
        return enterWithFundingDraft(frame, previous.map(NiftyOrbSession::version).orElse(0L), observed);
    }

    private Outcome enterWithFundingDraft(Session frame, long journalVersion, Evidence observed) {
        var haltEpoch = halt.epoch();
        var proposed = halt.runningAt(haltEpoch) ? workflow.prepareFundingRequest(frame.scope(), frame.calendar(),
                frame.master(), observed) : Optional.<FundingRequest>empty();
        if (proposed.isEmpty()) {
            pendingFunding = null;
            return Outcome.HELD;
        }

        var request = proposed.orElseThrow();
        var account = observed.account().orElseThrow();
        var retained = pendingFunding;
        if (retained == null || !retained.current(clock.instant(), halt) || !sameBinding(retained.frame(), frame)
                || retained.journalVersion() != journalVersion || !retained.draft().request().equals(request)
                || !sameBook(retained.account(), account)) {
            Instant accountExpiry = account.broker().startedAt().plus(FUNDING_REVIEW_WINDOW);
            Instant entitlementExpiry = account.entitlement().observedAt().plus(FUNDING_REVIEW_WINDOW);
            Instant expiresAt = accountExpiry.isBefore(entitlementExpiry) ? accountExpiry : entitlementExpiry;
            var draft = new FundingDraft(request, account.broker().positionsReceivedAt(), expiresAt);
            retained = new PendingFunding(frame, journalVersion, haltEpoch, draft, account, observed);
        } else {
            retained = new PendingFunding(frame, journalVersion, haltEpoch, retained.draft(), retained.account(), observed);
        }
        if (!retained.current(clock.instant(), halt)) {
            pendingFunding = null;
            return Outcome.HELD;
        }
        pendingFunding = retained;
        var reviewed = new Evidence(observed.index(), observed.option(), Optional.of(retained.account()));
        var outcome = workflow.cycle(frame.scope(), frame.calendar(), frame.master(), reviewed, inputs.limits(),
                journalVersion);
        if (outcome != Outcome.HELD || !retained.current(clock.instant(), halt)) pendingFunding = null;
        return outcome;
    }

    /** Only a recent, source-current draft may be handed to the separately scoped reviewer. */
    public synchronized Optional<FundingDraft> fundingDraft() {
        var retained = pendingFunding;
        if (retained == null || !retained.current(clock.instant(), halt)) return Optional.empty();
        var frame = retained.frame();
        var observed = retained.observed();
        var reviewed = new Evidence(observed.index(), observed.option(), Optional.of(retained.account()));
        return workflow.prepareFundingRequest(frame.scope(), frame.calendar(), frame.master(), reviewed)
                .filter(retained.draft().request()::equals).map(ignored -> retained.draft());
    }

    private static boolean sameBook(Capture left, Capture right) {
        var previous = left.entitlement();
        var current = right.entitlement();
        return previous.scope().equals(current.scope()) && previous.nfoEnabled() == current.nfoEnabled()
                && previous.misAllowed() == current.misAllowed() && previous.limitAllowed() == current.limitAllowed()
                && previous.stopLimitAllowed() == current.stopLimitAllowed()
                && left.broker().orders().equals(right.broker().orders())
                && left.broker().trades().equals(right.broker().trades())
                && left.broker().positions().equals(right.broker().positions());
    }

    private static boolean sameBinding(Session previous, Session current) {
        return previous.scope().equals(current.scope()) && previous.calendar().equals(current.calendar())
                && previous.master() == current.master() && previous.streamGeneration() == current.streamGeneration();
    }

    private record PendingFunding(Session frame, long journalVersion, RuntimeTradingHalt.Epoch haltEpoch,
                                  FundingDraft draft, Capture account, Evidence observed) {
        boolean current(Instant now, RuntimeTradingHalt halt) {
            if (!halt.runningAt(haltEpoch) || now.isBefore(draft.accountReviewedAt())
                    || !now.isBefore(draft.expiresAt())) return false;
            try {
                return observed.index().orElseThrow().sourceCurrent().getAsBoolean()
                        && observed.option().orElseThrow().sourceCurrent().getAsBoolean();
            } catch (RuntimeException unavailable) {
                return false;
            }
        }
    }

    private boolean validSession(Session session) {
        return inputs.accountId().equals(session.scope().accountId())
                && NiftyOrbStrategy.date(clock.instant()).equals(session.scope().tradingDay())
                && inputs.index().equals(session.master().byId().get(inputs.index().id()));
    }

    public Outcome latest() { return latest; }
}
