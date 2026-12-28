package com.kitehybrid.platform.broker.infrastructure.kite;

import com.kitehybrid.platform.historical.domain.TradingCalendar;
import com.kitehybrid.platform.instrument.domain.BrokerInstrumentId;
import com.kitehybrid.platform.instrument.domain.Instrument;
import com.kitehybrid.platform.instrument.domain.InstrumentType;
import com.kitehybrid.platform.orb.domain.NiftyOrbEntryRisk.Limits;
import com.kitehybrid.platform.orb.domain.NiftyOrbEntryRisk.Scope;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class KiteNiftyOrbPaperInputsTest {
    private static final LocalDate DAY = LocalDate.of(2026, 9, 20);
    private static final TradingCalendar CALENDAR = new TradingCalendar("paper-test", "review fixture", Map.of());
    private static final Instrument INDEX = Instrument.create(new BrokerInstrumentId("ZERODHA", "256265"),
            "NIFTY 50", "NSE", "INDICES", InstrumentType.INDEX, Optional.empty(), Optional.empty(), BigDecimal.ZERO, 0);
    private static final Instrument PUT = Instrument.create(new BrokerInstrumentId("ZERODHA", "12345"),
            "NIFTY26SEP25000PE", "NFO", "OPTIONS", InstrumentType.PUT_OPTION, Optional.of(DAY.plusDays(2)),
            Optional.of(new BigDecimal("25000")), new BigDecimal("0.05"), 65);
    private static final Limits LIMITS = new Limits(Duration.ofSeconds(5), Duration.ofSeconds(5), BigDecimal.ONE,
            new BigDecimal("10000"), new BigDecimal("12000"));

    @Test
    void stagesFullSubscriptionsOnlyForTheReviewedExistingSessionAndNeverStartsIt() {
        try (var rig = new KiteMarketDataTestSupport.TestRig()) {
            rig.registry.replace(List.of(INDEX, PUT), rig.clock.instant());
            var scope = new Scope("paper-account", UUID.randomUUID(), DAY);
            var reviews = new AtomicReference<Optional<KiteNiftyOrbPaperInputs.MarketReview>>(Optional.empty());
            var inputs = KiteNiftyOrbPaperInputs.bind(scope.accountId(), INDEX, CALENDAR, rig.session, rig.registry,
                    rig.gateway, rig.clock, LIMITS, reviews::get);
            assertThat(inputs.current().get()).isEmpty();

            reviews.set(Optional.of(new KiteNiftyOrbPaperInputs.MarketReview(scope,
                    rig.session.executionIdentity().orElseThrow(), rig.clock.instant(),
                    rig.clock.instant().plusSeconds(10), Optional.empty())));
            var frame = inputs.current().get().orElseThrow();
            assertThat(frame.scope()).isEqualTo(scope);
            assertThat(frame.master()).isSameAs(rig.registry.snapshot());
            inputs.options().select(frame, PUT);
            assertThat(rig.gateway.health().desiredSubscriptions()).isEqualTo(2);
            assertThat(rig.transport.attempts).isEmpty();

            rig.authenticate("new-session");
            assertThat(inputs.current().get()).isEmpty();
            assertThatThrownBy(() -> inputs.options().select(frame, PUT))
                    .hasMessage("ORB_KITE_MARKET_SELECTION_HELD");
            assertThat(rig.transport.attempts).isEmpty();
        }
    }

    @Test
    void mismatchedSessionAndRegistryCannotSupplyPaperInputs() {
        try (var rig = new KiteMarketDataTestSupport.TestRig(); var other = new KiteMarketDataTestSupport.TestRig()) {
            assertThatThrownBy(() -> KiteNiftyOrbPaperInputs.bind("paper-account", INDEX, CALENDAR, other.session,
                    rig.registry, rig.gateway, rig.clock, LIMITS, Optional::empty))
                    .hasMessage("ORB_KITE_MARKET_SOURCE_SCOPE_INVALID");
            assertThatThrownBy(() -> KiteNiftyOrbPaperInputs.bind("paper-account", INDEX, CALENDAR, rig.session,
                    other.registry, rig.gateway, rig.clock, LIMITS, Optional::empty))
                    .hasMessage("ORB_KITE_MARKET_SOURCE_SCOPE_INVALID");
        }
    }
}
