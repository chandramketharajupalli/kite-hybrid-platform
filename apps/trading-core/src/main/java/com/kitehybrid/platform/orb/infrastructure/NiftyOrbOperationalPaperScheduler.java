package com.kitehybrid.platform.orb.infrastructure;

import com.kitehybrid.platform.historical.domain.TradingCalendar;
import com.kitehybrid.platform.instrument.domain.Instrument;
import com.kitehybrid.platform.instrument.domain.InstrumentSnapshot;
import com.kitehybrid.platform.orb.application.NiftyOrbAccountCapture.Entitlement;
import com.kitehybrid.platform.orb.application.NiftyOrbFullFeed;
import com.kitehybrid.platform.orb.application.NiftyOrbMarketCapture;
import com.kitehybrid.platform.orb.application.NiftyOrbPaperExecution;
import com.kitehybrid.platform.orb.application.NiftyOrbPaperWorkflow;
import com.kitehybrid.platform.orb.application.NiftyOrbPaperWorkflow.Evidence;
import com.kitehybrid.platform.orb.application.NiftyOrbRuntime.Outcome;
import com.kitehybrid.platform.orb.application.NiftyOrbSession;
import com.kitehybrid.platform.orb.application.NiftyOrbSessionStore;
import com.kitehybrid.platform.orb.domain.NiftyOrbEntryRisk.Limits;
import com.kitehybrid.platform.orb.domain.NiftyOrbEntryRisk.Scope;
import com.kitehybrid.platform.orb.domain.NiftyOrbStrategy;
import com.kitehybrid.platform.shared.application.RuntimeTradingHalt;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;

import java.time.Clock;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/** Runs the existing ORB workflow from an explicitly supplied, scoped PAPER market session. */
public final class NiftyOrbOperationalPaperScheduler {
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
        return workflow.cycle(scope, frame.calendar(), master, new Evidence(index, option, account), inputs.limits());
    }

    private boolean validSession(Session session) {
        return inputs.accountId().equals(session.scope().accountId())
                && NiftyOrbStrategy.date(clock.instant()).equals(session.scope().tradingDay())
                && inputs.index().equals(session.master().byId().get(inputs.index().id()));
    }

    public Outcome latest() { return latest; }
}
