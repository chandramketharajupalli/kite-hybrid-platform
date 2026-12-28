package com.kitehybrid.platform.broker.infrastructure.kite;

import com.kitehybrid.platform.historical.domain.TradingCalendar;
import com.kitehybrid.platform.instrument.application.InstrumentRegistry;
import com.kitehybrid.platform.instrument.domain.Instrument;
import com.kitehybrid.platform.marketdata.domain.StreamMode;
import com.kitehybrid.platform.orb.application.NiftyOrbAccountCapture.Entitlement;
import com.kitehybrid.platform.orb.domain.NiftyOrbContractSelector;
import com.kitehybrid.platform.orb.domain.NiftyOrbEntryRisk.Limits;
import com.kitehybrid.platform.orb.domain.NiftyOrbEntryRisk.Scope;
import com.kitehybrid.platform.orb.domain.NiftyOrbStrategy;
import com.kitehybrid.platform.orb.infrastructure.NiftyOrbOperationalPaperScheduler.Inputs;
import com.kitehybrid.platform.orb.infrastructure.NiftyOrbOperationalPaperScheduler.Session;
import com.kitehybrid.platform.shared.domain.Identifiers.InstrumentId;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

/** Adapts an already authorized Kite market-data session to the local PAPER scheduler. */
public final class KiteNiftyOrbPaperInputs {
    /** Issued by the Java owner of the account and stream review, never derived from a quote. */
    public record MarketReview(Scope paperScope, UUID kiteIdentity, Instant reviewedAt, Instant expiresAt,
                               Optional<Entitlement> entitlement) {
        public MarketReview {
            Objects.requireNonNull(paperScope);
            Objects.requireNonNull(kiteIdentity);
            Objects.requireNonNull(reviewedAt);
            Objects.requireNonNull(expiresAt);
            Objects.requireNonNull(entitlement);
            if (!reviewedAt.isBefore(expiresAt) || entitlement.filter(e -> !paperScope.equals(e.scope())).isPresent()) {
                throw new IllegalArgumentException("ORB_KITE_MARKET_REVIEW_SCOPE_INVALID");
            }
        }
    }

    private final String account;
    private final Instrument index;
    private final TradingCalendar calendar;
    private final KiteSession kite;
    private final InstrumentRegistry instruments;
    private final KiteMarketDataAdapter market;
    private final Clock clock;
    private final Supplier<Optional<MarketReview>> reviews;
    private InstrumentId selected;

    private KiteNiftyOrbPaperInputs(String account, Instrument index, TradingCalendar calendar, KiteSession kite,
                                    InstrumentRegistry instruments, KiteMarketDataAdapter market, Clock clock,
                                    Supplier<Optional<MarketReview>> reviews) {
        this.account = account;
        this.index = Objects.requireNonNull(index);
        this.calendar = Objects.requireNonNull(calendar);
        this.kite = Objects.requireNonNull(kite);
        this.instruments = Objects.requireNonNull(instruments);
        this.market = Objects.requireNonNull(market);
        this.clock = Objects.requireNonNull(clock);
        this.reviews = Objects.requireNonNull(reviews);
        if (!market.uses(kite, instruments)) throw new IllegalArgumentException("ORB_KITE_MARKET_SOURCE_SCOPE_INVALID");
    }

    /** The caller supplies the exact reviewed PAPER account, stream, calendar, and monetary limits. */
    public static Inputs bind(String paperAccount, Instrument index, TradingCalendar calendar, KiteSession kite,
                              InstrumentRegistry instruments, KiteMarketDataAdapter market, Clock clock, Limits limits,
                              Supplier<Optional<MarketReview>> reviews) {
        var adapter = new KiteNiftyOrbPaperInputs(paperAccount, index, calendar, kite, instruments, market, clock, reviews);
        return new Inputs(paperAccount, index, limits, adapter::current, adapter::select);
    }

    private synchronized Optional<Session> current() {
        var frame = reviewedFrame();
        frame.ifPresent(session -> market.subscribe(Set.of(index.id()), StreamMode.FULL));
        return frame;
    }

    private Optional<Session> reviewedFrame() {
        var status = kite.marketDataStatus();
        if (!status.authenticated()) return Optional.empty();
        var master = instruments.snapshot();
        var now = clock.instant();
        return reviews.get().filter(review -> account.equals(review.paperScope().accountId())
                && kite.executionIdentity().filter(review.kiteIdentity()::equals).isPresent()
                && kite.marketDataStatus().equals(status) && !review.reviewedAt().isAfter(now)
                && now.isBefore(review.expiresAt()) && !review.expiresAt().isAfter(status.expiresAt())
                && NiftyOrbStrategy.date(now).equals(review.paperScope().tradingDay())
                && master.version() > 0 && index.equals(master.byId().get(index.id())))
                .map(review -> new Session(review.paperScope(), calendar, master, status.generation(), review.entitlement()));
    }

    private synchronized void select(Session frame, Instrument option) {
        if (!NiftyOrbContractSelector.isNiftyOption(option)
                || !option.equals(frame.master().byId().get(option.id()))
                || reviewedFrame().filter(review -> review.scope().equals(frame.scope())
                        && review.master() == frame.master() && review.streamGeneration() == frame.streamGeneration()).isEmpty()) {
            throw new IllegalStateException("ORB_KITE_MARKET_SELECTION_HELD");
        }
        if (selected != null && !selected.equals(option.id())) market.unsubscribe(Set.of(selected));
        market.subscribe(Set.of(option.id()), StreamMode.FULL);
        selected = option.id();
    }
}
