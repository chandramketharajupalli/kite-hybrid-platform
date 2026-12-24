package com.kitehybrid.platform.orb.application;

import com.kitehybrid.platform.instrument.domain.BrokerInstrumentId;
import com.kitehybrid.platform.instrument.domain.Instrument;
import com.kitehybrid.platform.orb.application.NiftyOrbReleaseAuthorization.Approval;
import com.kitehybrid.platform.orb.application.NiftyOrbReleaseAuthorization.Checks;
import com.kitehybrid.platform.orb.application.NiftyOrbReleaseAuthorization.Request;
import com.kitehybrid.platform.orb.application.NiftyOrbReleaseAuthorization.Source;
import com.kitehybrid.platform.orb.application.NiftyOrbRuntimeTest.MutableClock;
import com.kitehybrid.platform.orb.domain.NiftyOrbEntryRisk.Scope;
import com.kitehybrid.platform.shared.application.ExecutionSession;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Stream;

import static com.kitehybrid.platform.orb.application.NiftyOrbRuntimeTest.CALL;
import static com.kitehybrid.platform.orb.application.NiftyOrbRuntimeTest.DAY;
import static com.kitehybrid.platform.orb.application.NiftyOrbRuntimeTest.PUT;
import static com.kitehybrid.platform.orb.application.NiftyOrbRuntimeTest.SCOPE;
import static com.kitehybrid.platform.orb.application.NiftyOrbRuntimeTest.bd;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class NiftyOrbReleaseAuthorizationTest {
    private static final Instant START = Instant.parse("2026-12-28T04:05:00Z");
    private static final Instant EXPIRY = START.plusSeconds(5);
    private static final UUID OTHER_SESSION = new UUID(0, 2);
    private static final Request EXACT = new Request(SCOPE, CALL);
    private static final Checks READY = new Checks(true, true, true, true);
    private static final Approval RELEASE = approval(EXACT, 1, READY, false);

    private final MutableClock clock = new MutableClock();
    private final AtomicBoolean enabled = new AtomicBoolean(true);
    private final ExecutionSession session = mock(ExecutionSession.class);
    private final Source source = mock(Source.class);
    private final NiftyOrbReleaseAuthorization authorization = new NiftyOrbReleaseAuthorization(
            session, SCOPE.accountId(), enabled::get, source, clock);

    @BeforeEach
    void configureMockSession() {
        clock.now = START;
        when(session.enabled()).thenReturn(true);
        when(session.authenticated()).thenReturn(true);
        when(session.tokenAvailable()).thenReturn(true);
        when(session.executionIdentity()).thenReturn(Optional.of(SCOPE.sessionId()));
    }

    @Test
    void acceptsExactReleaseOnCurrentSession() {
        when(source.current(EXACT)).thenReturn(Optional.of(RELEASE));

        var guard = authorization.bind(SCOPE, CALL).orElseThrow();

        verify(source).current(EXACT);
        assertTrue(guard.getAsBoolean());
        assertTrue(authorization.allows(SCOPE, CALL));
    }

    @Test
    void holdsBeforeReadingApprovalsWhenExecutionIsDisabled() {
        enabled.set(false);

        assertHeld(SCOPE, CALL);

        verifyNoInteractions(source);
    }

    @Test
    void rejectsDifferentAccountSessionDateAndContractEvenIfSourceReturnsReadyApproval() {
        when(source.current(any())).thenReturn(Optional.of(RELEASE));
        var changedTerms = Instrument.create(new BrokerInstrumentId("ZERODHA", "303"), CALL.tradingSymbol(),
                CALL.exchange(), CALL.segment(), CALL.type(), CALL.expiry(), CALL.strike(), bd("0.10"), 130);
        assertEquals(CALL.id(), changedTerms.id());

        assertHeld(new Scope("other-account", SCOPE.sessionId(), DAY), CALL);
        assertHeld(new Scope(SCOPE.accountId(), OTHER_SESSION, DAY), CALL);
        assertHeld(new Scope(SCOPE.accountId(), SCOPE.sessionId(), DAY.minusDays(1)), CALL);
        assertHeld(SCOPE, PUT);
        assertHeld(SCOPE, changedTerms);
    }

    @Test
    void rejectsApprovalWithDifferentScopeEvenWhenRequestedScopeIsCurrent() {
        for (Request wrong : List.of(
                new Request(new Scope("other-account", SCOPE.sessionId(), DAY), CALL),
                new Request(new Scope(SCOPE.accountId(), OTHER_SESSION, DAY), CALL),
                new Request(new Scope(SCOPE.accountId(), SCOPE.sessionId(), DAY.minusDays(1)), CALL),
                new Request(SCOPE, PUT))) {
            when(source.current(EXACT)).thenReturn(Optional.of(approval(wrong, 1, READY, false)));

            assertHeld(SCOPE, CALL);
        }
    }

    @Test
    void acceptsAtStartAndHoldsAtExpiryIncludingAlreadyBoundRelease() {
        when(source.current(EXACT)).thenReturn(Optional.of(RELEASE));
        clock.now = START.minusNanos(1);
        assertHeld(SCOPE, CALL);

        clock.now = START;
        var guard = authorization.bind(SCOPE, CALL).orElseThrow();
        assertTrue(guard.getAsBoolean());

        clock.now = EXPIRY.minusNanos(1);
        assertTrue(guard.getAsBoolean());

        clock.now = EXPIRY;
        assertFalse(guard.getAsBoolean());
        assertHeld(SCOPE, CALL);
    }

    @Test
    void sourceReadThatFinishesAtExpiryCannotAuthorizeDispatch() {
        when(source.current(EXACT)).thenReturn(Optional.of(RELEASE));
        var guard = authorization.bind(SCOPE, CALL).orElseThrow();
        when(source.current(EXACT)).thenAnswer(invocation -> {
            clock.now = EXPIRY;
            return Optional.of(RELEASE);
        });

        assertFalse(guard.getAsBoolean());
        clock.now = START;
        assertTrue(authorization.bind(SCOPE, CALL).isEmpty());
    }

    @ParameterizedTest
    @MethodSource("missingReleaseChecks")
    void everyReleaseCheckMustPass(Checks checks) {
        when(source.current(EXACT)).thenReturn(Optional.of(approval(EXACT, 1, checks, false)));

        assertHeld(SCOPE, CALL);
    }

    static Stream<Checks> missingReleaseChecks() {
        return Stream.of(new Checks(false, true, true, true), new Checks(true, false, true, true),
                new Checks(true, true, false, true), new Checks(true, true, true, false));
    }

    @Test
    void withdrawnReleaseInvalidatesBindingAndReplacementRequiresNewBinding() {
        when(source.current(EXACT)).thenReturn(Optional.of(RELEASE));
        var originalGuard = authorization.bind(SCOPE, CALL).orElseThrow();

        when(source.current(EXACT)).thenReturn(Optional.of(approval(EXACT, 1, READY, true)));
        assertFalse(originalGuard.getAsBoolean());
        assertHeld(SCOPE, CALL);

        when(source.current(EXACT)).thenReturn(Optional.of(approval(EXACT, 2, READY, false)));
        assertFalse(originalGuard.getAsBoolean());
        assertTrue(authorization.bind(SCOPE, CALL).orElseThrow().getAsBoolean());
    }

    @Test
    void missingOrUnavailableSourceFailsClosedBeforeAndAfterBinding() {
        when(source.current(EXACT)).thenReturn(Optional.of(RELEASE));
        var guard = authorization.bind(SCOPE, CALL).orElseThrow();

        when(source.current(EXACT)).thenReturn(Optional.empty());
        assertFalse(guard.getAsBoolean());
        assertHeld(SCOPE, CALL);

        when(source.current(EXACT)).thenThrow(new IllegalStateException("mock source unavailable"));
        assertFalse(guard.getAsBoolean());
        assertHeld(SCOPE, CALL);
    }

    @Test
    void sessionRotationAndLossInvalidateExistingBinding() {
        when(source.current(EXACT)).thenReturn(Optional.of(RELEASE));
        var guard = authorization.bind(SCOPE, CALL).orElseThrow();

        when(session.executionIdentity()).thenReturn(Optional.of(OTHER_SESSION));
        assertFalse(guard.getAsBoolean());
        assertHeld(SCOPE, CALL);

        when(session.executionIdentity()).thenReturn(Optional.empty());
        assertFalse(guard.getAsBoolean());
        assertHeld(SCOPE, CALL);
    }

    @Test
    void requiresEnabledAuthenticatedSessionWithAvailableToken() {
        when(source.current(EXACT)).thenReturn(Optional.of(RELEASE));

        when(session.enabled()).thenReturn(false);
        assertHeld(SCOPE, CALL);
        when(session.enabled()).thenReturn(true);

        when(session.authenticated()).thenReturn(false);
        assertHeld(SCOPE, CALL);
        when(session.authenticated()).thenReturn(true);

        when(session.tokenAvailable()).thenReturn(false);
        assertHeld(SCOPE, CALL);
    }

    private void assertHeld(Scope scope, Instrument contract) {
        assertFalse(authorization.allows(scope, contract));
        assertTrue(authorization.bind(scope, contract).isEmpty());
    }

    private static Approval approval(Request request, long revision, Checks checks, boolean withdrawn) {
        return new Approval(request, revision, START, EXPIRY, checks, withdrawn);
    }
}
