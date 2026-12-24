package com.kitehybrid.platform.broker.infrastructure.kite;

import com.kitehybrid.platform.broker.application.auth.KiteAccessToken;
import com.kitehybrid.platform.instrument.domain.BrokerInstrumentId;
import com.kitehybrid.platform.instrument.domain.Instrument;
import com.kitehybrid.platform.instrument.domain.InstrumentType;
import com.kitehybrid.platform.instrument.infrastructure.InMemoryInstrumentRegistry;
import com.kitehybrid.platform.orb.application.NiftyOrbAccountCapture;
import com.kitehybrid.platform.orb.application.NiftyOrbKiteExecutionBridge;
import com.kitehybrid.platform.orb.application.NiftyOrbReleaseAuthorization;
import com.kitehybrid.platform.orb.application.NiftyOrbReleaseAuthorization.Request;
import com.kitehybrid.platform.orb.application.NiftyOrbReleaseEvidence;
import com.kitehybrid.platform.orb.application.NiftyOrbReleaseEvidence.Attestation;
import com.kitehybrid.platform.orb.application.NiftyOrbReleaseEvidence.Requirement;
import com.kitehybrid.platform.orb.application.NiftyOrbReleaseEvidence.Review;
import com.kitehybrid.platform.orb.domain.NiftyOrbEntryRisk.Scope;
import com.kitehybrid.platform.order.application.OrderExecutionGateway;
import com.kitehybrid.platform.order.application.OrderExecutionProperties;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static com.kitehybrid.platform.broker.infrastructure.kite.KiteTradingReadFixtures.ORDER;
import static com.kitehybrid.platform.broker.infrastructure.kite.KiteTradingReadFixtures.POSITION;
import static com.kitehybrid.platform.broker.infrastructure.kite.KiteTradingReadFixtures.TRADE;
import static com.kitehybrid.platform.broker.infrastructure.kite.KiteTradingReadFixtures.envelope;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/** All exchanges are intercepted by the in-process mock server. */
class KiteNiftyOrbEvidenceProviderTest {
    private static final String BASE = "http://127.0.0.1";
    private static final String OWNER = "MOCKOWNER";
    private static final String KEY = "syntheticOrbKey";
    private static final String TOKEN = "syntheticOrbToken";
    private static final LocalDate DAY = LocalDate.of(2026, 12, 28);
    private static final Instant NOW = Instant.parse("2026-12-28T04:05:00Z");
    private static final Duration MAXIMUM_AGE = Duration.ofSeconds(5);
    private static final Instrument NIFTY = option(65);
    private static final Instrument CASH = Instrument.create(new BrokerInstrumentId("ZERODHA", "256265"),
            "INFY", "NSE", "CASH", InstrumentType.CASH, Optional.empty(), Optional.empty(),
            new BigDecimal("0.05"), 1);
    private static final String PROFILE = envelope("""
            {"broker":"ZERODHA","user_id":"MOCKOWNER","exchanges":["NFO","NSE"],
             "products":["MIS","CNC"],"order_types":["LIMIT","SL"]}
            """);
    private static final String EMPTY_ROWS = envelope("[]");
    private static final String EMPTY_POSITIONS = envelope("{\"net\":[],\"day\":[]}");

    @Test
    void capturesTheWholeBookWithExactOwnerSessionPinnedMasterAndReadTimestamps() {
        var f = new Fixture();
        var master = f.instruments.snapshot();
        f.expect("/user/profile", PROFILE);
        f.expect("/orders", envelope("[" + onTradingDay(ORDER) + "]"));
        f.expect("/trades", envelope("[" + onTradingDay(TRADE) + "]"));
        f.expect("/portfolio/positions", envelope("{\"net\":[" + POSITION + "],\"day\":[" + POSITION + "]}"));
        f.expect("/user/profile", PROFILE);

        var observation = f.provider.capture(f.scope, NIFTY).orElseThrow();
        var capture = observation.capture();
        var broker = capture.broker();

        assertSame(master, observation.master());
        assertEquals(f.scope, broker.scopeAtStart());
        assertEquals(f.scope, broker.scopeAtEnd());
        assertTrue(broker.complete());
        assertEquals(NOW, broker.startedAt());
        assertEquals(NOW.plusMillis(2), broker.ordersReceivedAt());
        assertEquals(NOW.plusMillis(3), broker.tradesReceivedAt());
        assertEquals(NOW.plusMillis(4), broker.positionsReceivedAt());
        assertEquals(List.of(CASH.id()), broker.orders().stream().map(order -> order.instrumentId()).toList());
        assertEquals(List.of(CASH.id()), broker.trades().stream().map(trade -> trade.instrumentId()).toList());
        assertEquals(CASH.id(), broker.positions().net().getFirst().instrumentId());
        assertEquals(CASH.id(), broker.positions().day().getFirst().instrumentId());
        assertTrue(new NiftyOrbAccountCapture(f.clock, MAXIMUM_AGE).entryEligible(f.scope, capture));
        f.server.verify();
    }

    @Test
    void rejectsTransportBoundToAnotherKiteSession() {
        var f = new Fixture();
        var differentSession = new KiteSession(new KiteProperties(KEY, "", "", true), f.clock);

        assertThrows(IllegalArgumentException.class, () -> new KiteNiftyOrbEvidenceProvider(f.transport, differentSession,
                f.instruments, OWNER, (scope, contract) -> true, f.clock, MAXIMUM_AGE));
        assertThrows(IllegalArgumentException.class, () -> KiteOrderConfiguration.bindOrbBridge(f.transport,
                differentSession, f.instruments, new OrderExecutionProperties(true), OWNER,
                request -> Optional.empty(), f.clock, MAXIMUM_AGE));
        f.server.verify();
    }

    @Test
    void orderConfigurationDoesNotExposeAnOrbBridgeOrGatewayByDefault() {
        new ApplicationContextRunner().withUserConfiguration(KiteOrderConfiguration.class).run(context ->
                assertThat(context).hasNotFailed().doesNotHaveBean(NiftyOrbKiteExecutionBridge.class)
                        .doesNotHaveBean(OrderExecutionGateway.class));
    }

    @Test
    void refusesWrongAccountSessionDayOrContractBeforeAnyGet() {
        var f = new Fixture();
        assertTrue(f.provider.capture(new Scope("OTHEROWNER", f.scope.sessionId(), DAY), NIFTY).isEmpty());
        assertTrue(f.provider.capture(new Scope(OWNER, new UUID(0, 19), DAY), NIFTY).isEmpty());
        assertTrue(f.provider.capture(new Scope(OWNER, f.scope.sessionId(), DAY.plusDays(1)), NIFTY).isEmpty());
        assertTrue(f.provider.capture(f.scope, option(1)).isEmpty());
        f.server.verify();
    }

    @Test
    void refusesAProfileFromAnotherOwnerBeforeReadingTheBook() {
        var f = new Fixture();
        f.expect("/user/profile", PROFILE.replace(OWNER, "OTHEROWNER"));
        assertTrue(f.provider.capture(f.scope, NIFTY).isEmpty());
        f.server.verify();
    }

    @Test
    void refusesCapabilityDriftAtTheClosingProfile() {
        var f = new Fixture();
        f.expectEmptyBook();
        f.expect("/user/profile", PROFILE.replace("\"LIMIT\",\"SL\"", "\"LIMIT\""));
        assertTrue(f.provider.capture(f.scope, NIFTY).isEmpty());
        f.server.verify();
    }

    @Test
    void validProfileWithMissingStopPermissionReportsItWithoutGrantingEntry() {
        var f = new Fixture();
        var withoutStop = PROFILE.replace("\"LIMIT\",\"SL\"", "\"LIMIT\"");
        f.expect("/user/profile", withoutStop);
        f.expect("/orders", EMPTY_ROWS);
        f.expect("/trades", EMPTY_ROWS);
        f.expect("/portfolio/positions", EMPTY_POSITIONS);
        f.expect("/user/profile", withoutStop);

        var capture = f.provider.capture(f.scope, NIFTY).orElseThrow().capture();
        assertTrue(capture.broker().complete());
        assertFalse(capture.entitlement().stopLimitAllowed());
        assertFalse(new NiftyOrbAccountCapture(f.clock, MAXIMUM_AGE).entryEligible(f.scope, capture));
        f.server.verify();
    }

    @Test
    void refusesTheSameAccountWhenTheSessionRotatesDuringARead() {
        var f = new Fixture();
        f.expect("/user/profile", PROFILE);
        f.expect("/orders", EMPTY_ROWS, () -> f.install("syntheticReplacementToken"));
        assertTrue(f.provider.capture(f.scope, NIFTY).isEmpty());
        assertNotEquals(f.scope.sessionId(), f.session.executionIdentity().orElseThrow());
        f.server.verify();
    }

    @Test
    void anAbsentReleaseDeniesBeforeHttpAndWithdrawalStopsTheSequence() {
        var f = new Fixture();
        var approved = f.review;
        f.review = null;
        assertTrue(f.provider.capture(f.scope, NIFTY).isEmpty());
        f.server.verify();

        f.review = approved;
        f.expect("/user/profile", PROFILE);
        f.expect("/orders", EMPTY_ROWS, () -> f.review = new Review(approved.request(), approved.revision(),
                approved.publishedAt(), Optional.of(f.clock.instant()), approved.attestations()));
        assertTrue(f.provider.capture(f.scope, NIFTY).isEmpty());
        f.server.verify();
    }

    @Test
    void aReleaseLookupFailureProducesNoCaptureOrHttpRequest() {
        var f = new Fixture();
        f.releaseUnavailable = true;
        assertTrue(f.provider.capture(f.scope, NIFTY).isEmpty());
        f.server.verify();
    }

    @Test
    void refusesAnOverAgeCaptureEvenWhenAllBrokerRepliesAreValid() {
        var f = new Fixture();
        f.expectEmptyBook();
        f.expect("/user/profile", PROFILE, () -> f.clock.now = NOW.plus(MAXIMUM_AGE).plusMillis(1));
        assertTrue(f.provider.capture(f.scope, NIFTY).isEmpty());
        f.server.verify();
    }

    @Test
    void refusesANonMonotonicCaptureClock() {
        var f = new Fixture();
        f.expect("/user/profile", PROFILE, () -> f.clock.now = NOW.minusMillis(1));
        assertTrue(f.provider.capture(f.scope, NIFTY).isEmpty());
        f.server.verify();
    }

    @Test
    void refusesAPartialPositionPayloadWithoutRetry() {
        var f = new Fixture();
        f.expect("/user/profile", PROFILE);
        f.expect("/orders", EMPTY_ROWS);
        f.expect("/trades", EMPTY_ROWS);
        f.expect("/portfolio/positions", envelope("{\"net\":[]}"));
        assertTrue(f.provider.capture(f.scope, NIFTY).isEmpty());
        f.server.verify();
    }

    @Test
    void refusesAMasterRefreshWhileCapturingEvenWhenTheSelectedContractIsUnchanged() {
        var f = new Fixture();
        f.expectEmptyBook();
        f.expect("/user/profile", PROFILE, () -> f.instruments.replace(List.of(NIFTY, CASH), f.clock.instant()));
        assertTrue(f.provider.capture(f.scope, NIFTY).isEmpty());
        f.server.verify();
    }

    private static Instrument option(int lot) {
        return Instrument.create(new BrokerInstrumentId("ZERODHA", "301"), "NIFTY26D3025000CE",
                "NFO", "OPTIONS", InstrumentType.CALL_OPTION, Optional.of(DAY.plusDays(2)),
                Optional.of(new BigDecimal("25000")), new BigDecimal("0.05"), lot);
    }

    private static String onTradingDay(String body) {
        return body.replace("2026-09-18", DAY.toString());
    }

    private static final class Fixture {
        final TestClock clock = new TestClock();
        final KiteSession session = new KiteSession(new KiteProperties(KEY, "", "", true), clock);
        final RestClient.Builder client = RestClient.builder().baseUrl(BASE);
        final MockRestServiceServer server = MockRestServiceServer.bindTo(client).build();
        final KiteRestTransport transport = new KiteRestTransport(client.build(), session);
        final InMemoryInstrumentRegistry instruments = new InMemoryInstrumentRegistry();
        final Scope scope;
        final KiteNiftyOrbEvidenceProvider provider;
        Review review;
        boolean releaseUnavailable;

        Fixture() {
            install(TOKEN);
            scope = new Scope(OWNER, session.executionIdentity().orElseThrow(), DAY);
            instruments.replace(List.of(NIFTY, CASH), NOW.minusSeconds(1));
            var request = new Request(scope, NIFTY);
            review = new Review(request, 1, NOW, Optional.empty(), Arrays.stream(Requirement.values())
                    .map(requirement -> new Attestation(requirement, request, NOW, NOW.plusSeconds(10), true)).toList());
            var approvals = new NiftyOrbReleaseEvidence(requested -> {
                if (releaseUnavailable) throw new IllegalStateException("synthetic review unavailable");
                return Optional.ofNullable(review);
            }, clock);
            provider = new KiteNiftyOrbEvidenceProvider(transport, session, instruments, OWNER,
                    new NiftyOrbReleaseAuthorization(session, OWNER, () -> true, approvals, clock), clock, MAXIMUM_AGE);
        }

        void install(String token) {
            session.install(new KiteAccessToken(token, clock.instant().minusSeconds(60), clock.instant().plusSeconds(900)));
            session.profileValidated();
        }

        void expectEmptyBook() {
            expect("/user/profile", PROFILE);
            expect("/orders", EMPTY_ROWS);
            expect("/trades", EMPTY_ROWS);
            expect("/portfolio/positions", EMPTY_POSITIONS);
        }

        void expect(String route, String body) {
            expect(route, body, () -> clock.now = clock.now.plusMillis(1));
        }

        void expect(String route, String body, Runnable beforeResponse) {
            server.expect(requestTo(BASE + route)).andExpect(method(HttpMethod.GET))
                    .andExpect(header("Authorization", "token " + KEY + ":" + TOKEN))
                    .andRespond(request -> {
                        beforeResponse.run();
                        return withSuccess(body, MediaType.APPLICATION_JSON).createResponse(request);
                    });
        }
    }

    private static final class TestClock extends Clock {
        Instant now = NOW;

        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return Clock.fixed(now, zone); }
        @Override public Instant instant() { return now; }
    }
}
