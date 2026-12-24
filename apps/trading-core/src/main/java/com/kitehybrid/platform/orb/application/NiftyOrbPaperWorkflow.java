package com.kitehybrid.platform.orb.application;

import com.kitehybrid.platform.historical.domain.TradingCalendar;
import com.kitehybrid.platform.instrument.domain.Instrument;
import com.kitehybrid.platform.instrument.domain.InstrumentSnapshot;
import com.kitehybrid.platform.orb.application.NiftyOrbFullFeed.IndexCapture;
import com.kitehybrid.platform.orb.application.NiftyOrbFullFeed.OptionCapture;
import com.kitehybrid.platform.orb.application.NiftyOrbRuntime.Outcome;
import com.kitehybrid.platform.orb.domain.NiftyOrbEntryRisk.Limits;
import com.kitehybrid.platform.orb.domain.NiftyOrbEntryRisk.Scope;

import java.util.Objects;
import java.util.Optional;

/** Explicit PAPER entry point for reviewed market and account observations. */
public final class NiftyOrbPaperWorkflow {
    /** One freshly acquired, complete account capture for the scoped PAPER protective SELL. */
    @FunctionalInterface
    public interface ProtectiveSellCapture {
        Optional<NiftyOrbAccountCapture.Capture> capture(Scope scope, Instrument contract);
    }

    public record Evidence(Optional<IndexCapture> index, Optional<OptionCapture> option,
                           Optional<NiftyOrbAccountCapture.Capture> account) {
        public Evidence {
            Objects.requireNonNull(index);
            Objects.requireNonNull(option);
            Objects.requireNonNull(account);
        }
    }

    private final NiftyOrbRuntime runtime;
    private final NiftyOrbFullFeed feed;
    private final NiftyOrbAccountCapture accounts;
    private final Optional<ProtectiveSellCapture> protectiveSellCapture;

    public NiftyOrbPaperWorkflow(NiftyOrbRuntime runtime, NiftyOrbFullFeed feed, NiftyOrbAccountCapture accounts,
                                 Optional<ProtectiveSellCapture> protectiveSellCapture) {
        this.runtime = Objects.requireNonNull(runtime);
        this.feed = Objects.requireNonNull(feed);
        this.accounts = Objects.requireNonNull(accounts);
        this.protectiveSellCapture = Objects.requireNonNull(protectiveSellCapture);
    }

    public Outcome enter(Scope scope, TradingCalendar calendar, InstrumentSnapshot master, Evidence evidence,
                         Limits ownerLimits) {
        if (protectiveSellCapture.isEmpty() || calendar == null || evidence == null
                || evidence.index().isEmpty() || evidence.option().isEmpty()
                || evidence.account().isEmpty()
                || ownerLimits == null) return Outcome.HELD;
        var index = evidence.index().orElseThrow();
        var option = evidence.option().orElseThrow();
        var account = evidence.account().orElseThrow();
        if (option.tick() == null || master == null || !accounts.entryEligible(scope, account)) return Outcome.HELD;
        var bars = feed.entryBars(scope, master, index);
        var contract = master.byId().get(option.tick().instrumentId());
        var quote = feed.optionQuote(scope, master, contract, option);
        if (bars.isEmpty() || quote.isEmpty()) return Outcome.HELD;
        var review = accounts.review(scope, runtime.session(scope), master, account);
        if (review.isEmpty()) return Outcome.HELD;
        var entry = bars.orElseThrow();
        return runtime.enter(scope, calendar, master, entry.opening(), entry.signal(), quote.orElseThrow(),
                review.orElseThrow(), ownerLimits,
                () -> !feed.current(scope, master, index) || feed.optionQuote(scope, master, contract, option).isEmpty()
                        || !accounts.entryEligible(scope, account),
                (selected, order, funding) -> accounts.entryFunding(scope, account, selected, order, funding).isPresent());
    }

    /** Advance an existing account session before considering any new entry. */
    public Outcome cycle(Scope scope, TradingCalendar calendar, InstrumentSnapshot master, Evidence evidence,
                         Limits ownerLimits) {
        if (scope == null || scope.accountId() == null || scope.sessionId() == null || scope.tradingDay() == null) {
            return Outcome.HELD;
        }
        if (runtime.session(scope).filter(previous -> !previous.closed()
                || !previous.scope().tradingDay().isBefore(scope.tradingDay())).isPresent()) {
            return advance(scope, master, evidence);
        }
        return enter(scope, calendar, master, evidence, ownerLimits);
    }

    public Outcome advance(Scope scope, InstrumentSnapshot master, Evidence evidence) {
        var current = runtime.session(scope);
        if (current.isEmpty()) return Outcome.HELD;
        if (evidence == null) return runtime.missingReview(scope);
        var review = evidence.account().flatMap(capture -> accounts.review(scope, current, master, capture));
        if (review.isEmpty()) return runtime.missingReview(scope);
        var quote = evidence.option().flatMap(capture -> feed.optionQuote(scope, master,
                current.orElseThrow().contract(), capture));
        var bar = evidence.index().flatMap(capture -> feed.latestBar(scope, master, capture));
        Optional<NiftyOrbRuntime.ProtectiveReview> refresh = protectiveSellCapture.map(source -> (position, requestedAt) ->
                source.capture(scope, position.contract())
                    .filter(capture -> capture.broker() != null && capture.broker().startedAt() != null
                            && !capture.broker().startedAt().isBefore(requestedAt))
                    // The new claim has not reached the broker. Reconcile against the pre-dispatch legs.
                    .flatMap(capture -> accounts.review(scope, Optional.of(position), master, capture)));
        return runtime.advance(scope, review.orElseThrow(), bar, quote, false, refresh);
    }

    public boolean nextSessionReady(Scope scope, InstrumentSnapshot master, NiftyOrbAccountCapture.Capture account) {
        return accounts.entryEligible(scope, account)
                && accounts.review(scope, runtime.session(scope), master, account)
                    .filter(review -> runtime.nextSessionReady(scope, review, false)).isPresent();
    }
}
