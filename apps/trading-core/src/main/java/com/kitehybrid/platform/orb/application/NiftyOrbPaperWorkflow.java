package com.kitehybrid.platform.orb.application;

import com.kitehybrid.platform.historical.domain.TradingCalendar;
import com.kitehybrid.platform.instrument.domain.Instrument;
import com.kitehybrid.platform.instrument.domain.InstrumentSnapshot;
import com.kitehybrid.platform.marketdata.domain.Tick;
import com.kitehybrid.platform.orb.application.NiftyOrbAccountCapture.Capture;
import com.kitehybrid.platform.orb.application.NiftyOrbFullFeed.EntryBars;
import com.kitehybrid.platform.orb.application.NiftyOrbFullFeed.IndexCapture;
import com.kitehybrid.platform.orb.application.NiftyOrbFullFeed.OptionCapture;
import com.kitehybrid.platform.orb.application.NiftyOrbRuntime.Outcome;
import com.kitehybrid.platform.orb.domain.NiftyOrbEntryRisk.FundingRequest;
import com.kitehybrid.platform.orb.domain.NiftyOrbEntryRisk.Limits;
import com.kitehybrid.platform.orb.domain.NiftyOrbEntryRisk.Scope;

import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;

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

    private record EntryEvidence(IndexCapture index, OptionCapture option, Capture account, Instrument contract,
                                 EntryBars bars, Tick quote) {}

    public NiftyOrbPaperWorkflow(NiftyOrbRuntime runtime, NiftyOrbFullFeed feed, NiftyOrbAccountCapture accounts,
                                 Optional<ProtectiveSellCapture> protectiveSellCapture) {
        this.runtime = Objects.requireNonNull(runtime);
        this.feed = Objects.requireNonNull(feed);
        this.accounts = Objects.requireNonNull(accounts);
        this.protectiveSellCapture = Objects.requireNonNull(protectiveSellCapture);
    }

    public Outcome enter(Scope scope, TradingCalendar calendar, InstrumentSnapshot master, Evidence evidence,
                         Limits ownerLimits) {
        return enter(scope, calendar, master, evidence, ownerLimits, OptionalLong.empty());
    }

    private Outcome enter(Scope scope, TradingCalendar calendar, InstrumentSnapshot master, Evidence evidence,
                          Limits ownerLimits, OptionalLong expectedEntryVersion) {
        if (calendar == null || ownerLimits == null) return Outcome.HELD;
        var prepared = entryEvidence(scope, master, evidence);
        if (prepared.isEmpty()) return Outcome.HELD;
        var entry = prepared.orElseThrow();
        var review = accounts.review(scope, runtime.session(scope), master, entry.account());
        if (review.isEmpty()) return Outcome.HELD;
        return runtime.enter(scope, calendar, master, entry.bars().opening(), entry.bars().signal(), entry.quote(),
                review.orElseThrow(), ownerLimits,
                () -> !feed.current(scope, master, entry.index())
                        || feed.optionQuote(scope, master, entry.contract(), entry.option()).isEmpty()
                        || !accounts.entryEligible(scope, entry.account()),
                (selected, order, funding) ->
                        accounts.entryFunding(scope, entry.account(), selected, order, funding).isPresent(), expectedEntryVersion);
    }

    /** Select the contract to observe. The order path rechecks selection, quote, funding and risk. */
    public Optional<Instrument> entryContract(Scope scope, TradingCalendar calendar, InstrumentSnapshot master,
                                              IndexCapture index) {
        if (calendar == null || scope == null || master == null) return Optional.empty();
        return feed.entryBars(scope, master, index).flatMap(bars ->
                runtime.entryContract(scope, calendar, master, bars.opening(), bars.signal()));
    }

    /** Derive the exact market terms for independent V30 review without accessing either store. */
    public Optional<FundingRequest> prepareFundingRequest(Scope scope, TradingCalendar calendar,
                                                          InstrumentSnapshot master, Evidence evidence) {
        if (calendar == null) return Optional.empty();
        return entryEvidence(scope, master, evidence).flatMap(entry ->
                accounts.review(scope, Optional.empty(), master, entry.account()).flatMap(review ->
                        runtime.prepareFundingRequest(scope, calendar, master, entry.bars().opening(),
                                entry.bars().signal(), entry.quote(), review)));
    }

    private Optional<EntryEvidence> entryEvidence(Scope scope, InstrumentSnapshot master, Evidence evidence) {
        if (protectiveSellCapture.isEmpty() || evidence == null || evidence.index().isEmpty()
                || evidence.option().isEmpty() || evidence.account().isEmpty()) return Optional.empty();
        var index = evidence.index().orElseThrow();
        var option = evidence.option().orElseThrow();
        var account = evidence.account().orElseThrow();
        if (option.tick() == null || master == null || !accounts.entryEligible(scope, account)) return Optional.empty();
        var bars = feed.entryBars(scope, master, index);
        var contract = master.byId().get(option.tick().instrumentId());
        return bars.flatMap(entryBars -> feed.optionQuote(scope, master, contract, option).map(quote ->
                new EntryEvidence(index, option, account, contract, entryBars, quote)));
    }

    /** Advance an existing account session before considering any new entry. */
    public Outcome cycle(Scope scope, TradingCalendar calendar, InstrumentSnapshot master, Evidence evidence,
                         Limits ownerLimits) {
        return cycle(scope, calendar, master, evidence, ownerLimits, OptionalLong.empty());
    }

    /** A reviewed PAPER entry may claim only against the journal version it observed. */
    public Outcome cycle(Scope scope, TradingCalendar calendar, InstrumentSnapshot master, Evidence evidence,
                         Limits ownerLimits, long expectedEntryVersion) {
        return cycle(scope, calendar, master, evidence, ownerLimits, OptionalLong.of(expectedEntryVersion));
    }

    private Outcome cycle(Scope scope, TradingCalendar calendar, InstrumentSnapshot master, Evidence evidence,
                          Limits ownerLimits, OptionalLong expectedEntryVersion) {
        if (scope == null || scope.accountId() == null || scope.sessionId() == null || scope.tradingDay() == null) {
            return Outcome.HELD;
        }
        if (runtime.session(scope).filter(previous -> !previous.closed()
                || !previous.scope().tradingDay().isBefore(scope.tradingDay())).isPresent()) {
            return advance(scope, master, evidence);
        }
        return enter(scope, calendar, master, evidence, ownerLimits, expectedEntryVersion);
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
