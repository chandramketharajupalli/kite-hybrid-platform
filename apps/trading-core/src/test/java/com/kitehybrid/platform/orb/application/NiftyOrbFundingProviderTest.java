package com.kitehybrid.platform.orb.application;

import com.kitehybrid.platform.instrument.domain.BrokerInstrumentId;
import com.kitehybrid.platform.instrument.domain.Instrument;
import com.kitehybrid.platform.orb.application.NiftyOrbFundingProvider.Approval;
import com.kitehybrid.platform.orb.application.NiftyOrbFundingProvider.Source;
import com.kitehybrid.platform.orb.application.NiftyOrbRuntimeTest.MutableClock;
import com.kitehybrid.platform.orb.domain.NiftyOrbEntryRisk.EligibleFunds;
import com.kitehybrid.platform.orb.domain.NiftyOrbEntryRisk.EvidenceWindow;
import com.kitehybrid.platform.orb.domain.NiftyOrbEntryRisk.Funding;
import com.kitehybrid.platform.orb.domain.NiftyOrbEntryRisk.FundingRequest;
import com.kitehybrid.platform.orb.domain.NiftyOrbEntryRisk.Scope;
import com.kitehybrid.platform.order.domain.command.OrderProduct;
import com.kitehybrid.platform.order.domain.command.OrderSide;
import com.kitehybrid.platform.order.domain.command.OrderType;
import com.kitehybrid.platform.order.domain.command.OrderValidity;
import com.kitehybrid.platform.order.domain.command.OrderVariety;
import com.kitehybrid.platform.order.domain.command.PlaceOrder;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static com.kitehybrid.platform.orb.application.NiftyOrbRuntimeTest.CALL;
import static com.kitehybrid.platform.orb.application.NiftyOrbRuntimeTest.SCOPE;
import static com.kitehybrid.platform.orb.application.NiftyOrbRuntimeTest.bd;
import static com.kitehybrid.platform.orb.application.NiftyOrbRuntimeTest.fundingEvidence;
import static org.assertj.core.api.Assertions.assertThat;

class NiftyOrbFundingProviderTest {
    private static final Instant NOW = Instant.parse("2026-12-28T04:05:00Z");
    private static final Instant NOT_BEFORE = NOW.minusSeconds(2);
    private static final Duration MAXIMUM_AGE = Duration.ofSeconds(3);
    private static final PlaceOrder ORDER = order("mock-orb-entry", "100");
    private static final FundingRequest REQUEST = new FundingRequest(SCOPE, CALL, ORDER);

    @Test
    void everyLookupUsesTheExactRequestAndDispatchRunsUnderTheApprovalGuard() {
        var fixture = new Fixture();
        var captured = fixture.provider.capture(REQUEST, MAXIMUM_AGE, NOT_BEFORE).orElseThrow();

        assertThat(fixture.provider.current(captured, MAXIMUM_AGE, NOT_BEFORE)).isTrue();
        assertThat(fixture.provider.whileCurrent(captured, MAXIMUM_AGE, NOT_BEFORE, () -> {
            assertThat(Thread.holdsLock(fixture.source)).isTrue();
            return "mock dispatch";
        })).contains("mock dispatch");
        assertThat(fixture.source.requests).containsExactly(REQUEST, REQUEST, REQUEST);
    }

    @Test
    void captureRejectsEvidenceForAnotherAccountSessionDayInstrumentOrCommand() {
        var fixture = new Fixture();
        var remapped = Instrument.create(new BrokerInstrumentId("ZERODHA", "999"), CALL.tradingSymbol(),
                CALL.exchange(), CALL.segment(), CALL.type(), CALL.expiry(), CALL.strike(), CALL.tickSize(), CALL.lotSize());
        assertThat(remapped.id()).isEqualTo(CALL.id());
        for (var mismatch : List.of(
                new FundingRequest(new Scope("other-mock-account", SCOPE.sessionId(), SCOPE.tradingDay()), CALL, ORDER),
                new FundingRequest(new Scope(SCOPE.accountId(), new UUID(0, 9), SCOPE.tradingDay()), CALL, ORDER),
                new FundingRequest(new Scope(SCOPE.accountId(), SCOPE.sessionId(), SCOPE.tradingDay().minusDays(1)), CALL, ORDER),
                new FundingRequest(SCOPE, remapped, ORDER),
                new FundingRequest(SCOPE, CALL, order("different-mock-entry", "100")),
                new FundingRequest(SCOPE, CALL, order("mock-orb-entry", "100.05")))) {
            fixture.source.publish(new Approval(1, evidence(mismatch, NOW, NOW.plusSeconds(5))));

            assertThat(fixture.provider.capture(REQUEST, MAXIMUM_AGE, NOT_BEFORE)).isEmpty();
        }
        assertThat(fixture.source.requests).allSatisfy(request -> assertThat(request).isEqualTo(REQUEST));
    }

    @Test
    void retainedApprovalMustStillSatisfyObservationAgeExpiryAndCaptureCutoff() {
        var fixture = new Fixture();
        var captured = fixture.provider.capture(REQUEST, MAXIMUM_AGE, NOT_BEFORE).orElseThrow();
        var dispatches = new AtomicInteger();

        fixture.clock.now = NOW.plusSeconds(4);
        assertThat(fixture.provider.current(captured, MAXIMUM_AGE, NOT_BEFORE)).isFalse();
        assertThat(fixture.provider.whileCurrent(captured, MAXIMUM_AGE, NOT_BEFORE, dispatches::incrementAndGet)).isEmpty();

        fixture.clock.now = NOW;
        fixture.source.publish(new Approval(2, evidence(REQUEST, NOW, NOW.plusSeconds(1))));
        var expiring = fixture.provider.capture(REQUEST, MAXIMUM_AGE, NOT_BEFORE).orElseThrow();
        fixture.clock.now = NOW.plusSeconds(1);
        assertThat(fixture.provider.current(expiring, MAXIMUM_AGE, NOT_BEFORE)).isFalse();
        assertThat(fixture.provider.whileCurrent(expiring, MAXIMUM_AGE, NOT_BEFORE, dispatches::incrementAndGet)).isEmpty();

        fixture.source.publish(new Approval(3, evidence(REQUEST, NOW, NOW.plusSeconds(5))));
        assertThat(fixture.provider.capture(REQUEST, MAXIMUM_AGE, NOW.plusNanos(1))).isEmpty();
        assertThat(dispatches.get()).isZero();
    }

    @Test
    void withdrawalOrReviewReplacementCannotReleaseTheOldCapture() {
        var fixture = new Fixture();
        var captured = fixture.provider.capture(REQUEST, MAXIMUM_AGE, NOT_BEFORE).orElseThrow();
        var approved = fixture.source.approval.orElseThrow();
        var dispatches = new AtomicInteger();

        fixture.source.withdraw();
        assertThat(fixture.provider.current(captured, MAXIMUM_AGE, NOT_BEFORE)).isFalse();
        assertThat(fixture.provider.whileCurrent(captured, MAXIMUM_AGE, NOT_BEFORE, dispatches::incrementAndGet)).isEmpty();

        fixture.source.publish(new Approval(approved.revision() + 1, approved.funding()));
        assertThat(fixture.provider.current(captured, MAXIMUM_AGE, NOT_BEFORE)).isFalse();
        assertThat(fixture.provider.whileCurrent(captured, MAXIMUM_AGE, NOT_BEFORE, dispatches::incrementAndGet)).isEmpty();
        assertThat(fixture.provider.capture(REQUEST, MAXIMUM_AGE, NOT_BEFORE)).isPresent();

        var differentEvidence = evidence(REQUEST, NOW.minusSeconds(1), NOW.plusSeconds(5));
        fixture.source.publish(new Approval(approved.revision(), differentEvidence));
        assertThat(fixture.provider.current(captured, MAXIMUM_AGE, NOT_BEFORE)).isFalse();
        assertThat(fixture.provider.whileCurrent(captured, MAXIMUM_AGE, NOT_BEFORE, dispatches::incrementAndGet)).isEmpty();
        assertThat(dispatches.get()).isZero();
    }

    @Test
    void unavailableInvalidAndIneligibleApprovalsFailClosed() {
        var fixture = new Fixture();
        var captured = fixture.provider.capture(REQUEST, MAXIMUM_AGE, NOT_BEFORE).orElseThrow();
        var funding = fixture.source.approval.orElseThrow().funding();
        var funds = funding.eligibleFunds();
        var ineligible = new Funding(new EligibleFunds(funds.evidence(), false, true, true, true, true,
                funds.availableCash(), funds.availableMargin(), funds.committedDailyRisk()),
                funding.calculation(), funding.chargeBound());
        for (Source source : List.<Source>of(request -> Optional.empty(), request -> null,
                request -> Optional.of(new Approval(0, funding)),
                request -> Optional.of(new Approval(1, ineligible)),
                request -> { throw new IllegalStateException("synthetic lookup failure"); })) {
            assertThat(new NiftyOrbFundingProvider(fixture.clock, source).capture(REQUEST, MAXIMUM_AGE, NOT_BEFORE)).isEmpty();
        }

        fixture.source.unavailable = true;
        var dispatches = new AtomicInteger();
        assertThat(fixture.provider.current(captured, MAXIMUM_AGE, NOT_BEFORE)).isFalse();
        assertThat(fixture.provider.whileCurrent(captured, MAXIMUM_AGE, NOT_BEFORE, dispatches::incrementAndGet)).isEmpty();
        assertThat(dispatches.get()).isZero();
    }

    private static PlaceOrder order(String key, String price) {
        return new PlaceOrder(key, CALL.id(), OrderSide.BUY, CALL.lotSize(), OrderType.LIMIT,
                OrderProduct.INTRADAY, OrderValidity.DAY, Optional.of(bd(price)), Optional.empty(), 0, OrderVariety.REGULAR);
    }

    private static Funding evidence(FundingRequest request, Instant observedAt, Instant expiresAt) {
        var window = new EvidenceWindow(request, observedAt, expiresAt);
        return fundingEvidence(window, window, bd("10000"), true);
    }

    private static final class Fixture {
        final MutableClock clock = new MutableClock();
        final LocalSource source = new LocalSource();
        final NiftyOrbFundingProvider provider = new NiftyOrbFundingProvider(clock, source);

        Fixture() { clock.now = NOW; }
    }

    private static final class LocalSource implements Source {
        final List<FundingRequest> requests = new ArrayList<>();
        Optional<Approval> approval = Optional.of(new Approval(1, evidence(REQUEST, NOW, NOW.plusSeconds(5))));
        boolean unavailable;

        synchronized void publish(Approval replacement) { approval = Optional.of(replacement); }

        synchronized void withdraw() { approval = Optional.empty(); }

        @Override
        public Optional<Approval> current(FundingRequest request) {
            requests.add(request);
            if (unavailable) throw new IllegalStateException("synthetic lookup failure");
            return approval;
        }
    }
}
