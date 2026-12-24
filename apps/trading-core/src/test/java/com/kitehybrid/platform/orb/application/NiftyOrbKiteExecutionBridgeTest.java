package com.kitehybrid.platform.orb.application;

import com.kitehybrid.platform.broker.domain.read.BrokerOrder;
import com.kitehybrid.platform.broker.domain.read.BrokerPosition;
import com.kitehybrid.platform.broker.domain.read.BrokerTrade;
import com.kitehybrid.platform.orb.application.NiftyOrbAccountCapture.Capture;
import com.kitehybrid.platform.orb.application.NiftyOrbKiteExecutionBridge.Observation;
import com.kitehybrid.platform.orb.application.NiftyOrbPaperWorkflowTest.Rehearsal;
import com.kitehybrid.platform.orb.application.NiftyOrbReleaseAuthorization.Request;
import com.kitehybrid.platform.orb.application.NiftyOrbReleaseEvidence.Attestation;
import com.kitehybrid.platform.orb.application.NiftyOrbReleaseEvidence.Repository;
import com.kitehybrid.platform.orb.application.NiftyOrbReleaseEvidence.Requirement;
import com.kitehybrid.platform.orb.application.NiftyOrbReleaseEvidence.Review;
import com.kitehybrid.platform.orb.application.NiftyOrbRuntimeTest.Fixture;
import com.kitehybrid.platform.orb.domain.NiftyOrbEntryRisk.Scope;
import com.kitehybrid.platform.order.application.OrderExecutionException;
import com.kitehybrid.platform.order.application.OrderExecutionGateway;
import com.kitehybrid.platform.order.domain.OrderRecord;
import com.kitehybrid.platform.order.domain.command.CancelOrder;
import com.kitehybrid.platform.shared.application.ExecutionSession;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static com.kitehybrid.platform.broker.domain.read.TradingReadTypes.OrderStatus.CANCEL_PENDING;
import static com.kitehybrid.platform.broker.domain.read.TradingReadTypes.OrderStatus.FILLED;
import static com.kitehybrid.platform.broker.domain.read.TradingReadTypes.OrderStatus.OPEN;
import static com.kitehybrid.platform.broker.domain.read.TradingReadTypes.OrderStatus.PARTIALLY_FILLED;
import static com.kitehybrid.platform.orb.application.NiftyOrbRuntime.Outcome.CANCEL_CLAIMED;
import static com.kitehybrid.platform.orb.application.NiftyOrbRuntime.Outcome.CLAIM_LOST;
import static com.kitehybrid.platform.orb.application.NiftyOrbRuntime.Outcome.ENTRY_CLAIMED;
import static com.kitehybrid.platform.orb.application.NiftyOrbRuntime.Outcome.HELD;
import static com.kitehybrid.platform.orb.application.NiftyOrbRuntime.Outcome.RECONCILIATION_REQUIRED;
import static com.kitehybrid.platform.orb.application.NiftyOrbRuntime.Outcome.STOP_CLAIMED;
import static com.kitehybrid.platform.orb.application.NiftyOrbRuntimeTest.CALL;
import static com.kitehybrid.platform.orb.application.NiftyOrbRuntimeTest.PUT;
import static com.kitehybrid.platform.orb.application.NiftyOrbRuntimeTest.SCOPE;
import static com.kitehybrid.platform.orb.application.NiftyOrbSession.Leg.ENTRY;
import static com.kitehybrid.platform.orb.application.NiftyOrbSession.Leg.STOP;
import static com.kitehybrid.platform.orb.application.NiftyOrbSession.Status.AWAITING_ACK;
import static com.kitehybrid.platform.orb.application.NiftyOrbSession.Status.WORKING;
import static com.kitehybrid.platform.order.domain.command.OrderSide.SELL;
import static com.kitehybrid.platform.order.domain.command.OrderType.STOP_LIMIT;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class NiftyOrbKiteExecutionBridgeTest {
    @Test
    void busyAccountCannotCommitOrDispatchAGuardedEntry() {
        var h = new Harness();
        var signal = h.run.entryEvidence(CALL, "25007");

        var attempted = h.fixture.store.tryWithAccount(SCOPE.accountId(), () -> h.run.enter(signal));

        assertEquals(Optional.of(CLAIM_LOST), attempted);
        assertTrue(h.fixture.store.find(SCOPE.accountId()).isEmpty());
        verifyNoInteractions(h.gateway);
    }

    @Test
    void committedClaimsPermitOnePlacementAndCancellationAcrossReplayAndRestart() {
        var h = new Harness(true);
        var signal = h.run.entryEvidence(CALL, "25007");
        assertEquals(ENTRY_CLAIMED, h.run.enter(signal));
        var entry = h.fixture.order(ENTRY);
        assertEquals(AWAITING_ACK, entry.status());
        assertEquals(HELD, h.run.enter(signal));
        assertEquals(List.of(entry.id()), h.placements.stream().map(OrderRecord::id).toList());
        assertThrows(RuntimeException.class, h.finalPlacementCheck::run);

        h.fixture.tick("09:35:01");
        var partial = h.run.order(entry, "entry", PARTIALLY_FILLED, "99", 13);
        var firstFill = h.run.fill(partial, "first-buy", "99", 13);
        var partiallyOwned = h.run.position(CALL, 13, 0);
        assertEquals(CANCEL_CLAIMED, h.advance(List.of(partial), List.of(firstFill), partiallyOwned));
        assertEquals(RECONCILIATION_REQUIRED, h.advance(List.of(partial), List.of(firstFill), partiallyOwned));
        assertEquals(List.of("entry"), h.cancellations);
        assertThrows(RuntimeException.class, h.finalCancellationCheck::run);

        h.restart();
        assertEquals(RECONCILIATION_REQUIRED, h.advance(List.of(partial), List.of(firstFill), partiallyOwned));
        assertEquals(13, h.fixture.state().ownedUnits());
        assertEquals(List.of("entry"), h.cancellations);

        h.fixture.tick("09:35:02");
        var bought = h.run.order(entry, "entry", FILLED, "95.80");
        var fillRemainder = h.run.fill(bought, "last-buy", "95", CALL.lotSize() - 13);
        var owned = h.run.position(CALL, CALL.lotSize(), 0);
        assertEquals(STOP_CLAIMED, h.advance(List.of(bought), List.of(firstFill, fillRemainder), owned));
        var stop = h.fixture.order(STOP);
        assertEquals(STOP_LIMIT, stop.command().orderType());
        assertEquals(SELL, stop.command().side());
        assertEquals(CALL.lotSize(), stop.command().quantity());
        assertEquals(RECONCILIATION_REQUIRED, h.advance(List.of(bought), List.of(firstFill, fillRemainder), owned));
        assertEquals(List.of(entry.id(), stop.id()), h.placements.stream().map(OrderRecord::id).toList());
        assertEquals(List.of("entry"), h.cancellations);
    }

    @ParameterizedTest
    @EnumSource(InvalidEvidence.class)
    void placementHoldsWhenFreshBrokerEvidenceDoesNotOwnTheExactScope(InvalidEvidence invalid) {
        var h = new Harness();
        var scope = invalid == InvalidEvidence.WRONG_SCOPE
                ? new Scope("another-account", SCOPE.sessionId(), SCOPE.tradingDay()) : SCOPE;
        var now = h.fixture.now();
        h.capture = switch (invalid) {
            case ABSENT -> null;
            case STALE -> h.run.account(scope, now.minusSeconds(8), true, List.of(), List.of(), List.of());
            case WRONG_SCOPE -> h.run.account(scope, now, true, List.of(), List.of(), List.of());
        };

        var signal = h.run.entryEvidence(CALL, "25007");
        assertEquals(RECONCILIATION_REQUIRED, h.run.enter(signal));
        assertEquals(AWAITING_ACK, h.fixture.order(ENTRY).status());
        assertTrue(h.placements.isEmpty());
        h.restart();
        assertEquals(HELD, h.run.enter(signal));
        assertTrue(h.placements.isEmpty());
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void transportCallbackRejectsSessionReplacementOrCaptureExpiry(boolean replaceSession) {
        var h = new Harness();
        h.beforeFinalPlacementCheck = () -> {
            if (replaceSession) h.executionIdentity = new UUID(0, 99);
            else h.fixture.tick("09:35:09");
        };

        var signal = h.run.entryEvidence(CALL, "25007");
        assertEquals(RECONCILIATION_REQUIRED, h.run.enter(signal));
        assertEquals(AWAITING_ACK, h.fixture.order(ENTRY).status());
        assertTrue(h.placements.isEmpty());
    }

    @Test
    void revocationInTheTransportCallbackHoldsTheClaimWithoutSending() {
        var h = new Harness();
        h.beforeFinalPlacementCheck = () -> h.released = false;
        var signal = h.run.entryEvidence(CALL, "25007");

        assertEquals(RECONCILIATION_REQUIRED, h.run.enter(signal));
        assertEquals(AWAITING_ACK, h.fixture.order(ENTRY).status());
        assertTrue(h.placements.isEmpty());

        h.released = true;
        h.restart();
        assertEquals(HELD, h.run.enter(signal));
        assertTrue(h.placements.isEmpty());
    }

    @ParameterizedTest
    @EnumSource(ReleaseChange.class)
    void changedJavaReleaseAtTheTransportBoundaryBlocksPlacementAndReplay(ReleaseChange change) {
        var h = new Harness(true);
        var original = h.releaseReview;
        if (change == ReleaseChange.EXPIRED) {
            var attestations = original.attestations().stream().map(attestation ->
                    attestation.requirement() == Requirement.STATIC_IP
                            ? new Attestation(attestation.requirement(), attestation.request(), attestation.reviewedAt(),
                                    h.fixture.now().plusSeconds(1), true)
                            : attestation).toList();
            h.releaseReview = new Review(original.request(), original.revision(), original.publishedAt(),
                    Optional.empty(), attestations);
        }
        h.beforeFinalPlacementCheck = () -> {
            switch (change) {
                case EXPIRED -> {
                    h.fixture.tick("09:35:01");
                    h.capture = h.run.account(SCOPE, h.fixture.now(), true, List.of(), List.of(), List.of());
                }
                case WITHDRAWN -> h.withdrawRelease();
                case REPLACED -> h.releaseReview = new Review(original.request(), original.revision() + 1,
                        original.publishedAt(), Optional.empty(), original.attestations());
            }
        };
        var signal = h.run.entryEvidence(CALL, "25007");

        assertEquals(RECONCILIATION_REQUIRED, h.run.enter(signal));
        var entry = h.fixture.order(ENTRY);
        assertEquals(AWAITING_ACK, entry.status());
        assertTrue(entry.brokerId().isEmpty());
        assertTrue(h.placements.isEmpty());

        h.releaseReview = approvedReview(original.revision() + 2, h.fixture.now());
        assertEquals(HELD, h.run.enter(signal));
        h.restart();
        assertEquals(HELD, h.run.enter(signal));
        assertEquals(entry, h.fixture.order(ENTRY));
        assertTrue(h.placements.isEmpty());
        verify(h.gateway).place(any(OrderRecord.class), any(Runnable.class));
    }

    @ParameterizedTest
    @EnumSource(WrongReleaseScope.class)
    void authorityEvidenceForAnotherAccountSessionOrContractNeverReachesPlacement(WrongReleaseScope mismatch) {
        var h = new Harness(true);
        var review = h.releaseReview;
        var wrong = switch (mismatch) {
            case ACCOUNT -> new Request(new Scope("another-account", SCOPE.sessionId(), SCOPE.tradingDay()), CALL);
            case SESSION -> new Request(new Scope(SCOPE.accountId(), new UUID(0, 99), SCOPE.tradingDay()), CALL);
            case CONTRACT -> new Request(SCOPE, PUT);
        };
        var attestations = review.attestations().stream().map(attestation ->
                attestation.requirement() == Requirement.OWNER_AUTHORIZATION
                        ? new Attestation(attestation.requirement(), wrong, attestation.reviewedAt(),
                                attestation.expiresAt(), true)
                        : attestation).toList();
        h.releaseReview = new Review(review.request(), review.revision(), review.publishedAt(),
                Optional.empty(), attestations);

        var signal = h.run.entryEvidence(CALL, "25007");
        assertEquals(RECONCILIATION_REQUIRED, h.run.enter(signal));
        assertEquals(AWAITING_ACK, h.fixture.order(ENTRY).status());
        verify(h.releaseRepository).findCurrent(review.request());
        verifyNoInteractions(h.gateway);

        h.releaseReview = approvedReview(review.revision() + 1, h.fixture.now());
        h.restart();
        assertEquals(HELD, h.run.enter(signal));
        verifyNoInteractions(h.gateway);
    }

    @Test
    void transportCallbackRejectsADisplacedDurableClaim() {
        var h = new Harness();
        h.beforeFinalPlacementCheck = () -> {
            var claim = h.fixture.state();
            var changed = new NiftyOrbSession(claim.version() + 1, claim.scope(), claim.range(), claim.contract(),
                    claim.entryTimeout(), claim.orders(), claim.cancelClaims(), claim.exitReason(), claim.lastReview(),
                    claim.closed());
            assertTrue(h.fixture.store.compareAndSet(SCOPE.accountId(), claim.version(), changed));
        };

        assertEquals(RECONCILIATION_REQUIRED, h.run.enter(h.run.entryEvidence(CALL, "25007")));
        assertTrue(h.placements.isEmpty());
    }

    @ParameterizedTest
    @EnumSource(InvalidCancellation.class)
    void invalidFinalCancellationEvidenceLeavesTheDurableClaimForReconciliation(InvalidCancellation invalid) {
        var h = new Harness();
        assertEquals(ENTRY_CLAIMED, h.run.enter(h.run.entryEvidence(CALL, "25007")));
        h.fixture.tick("09:35:01");
        var entry = h.fixture.order(ENTRY);
        var partial = h.run.order(entry, "entry", PARTIALLY_FILLED, "99", 13);
        var fills = List.of(h.run.fill(partial, "first-buy", "99", 13));
        var owned = h.run.position(CALL, 13, 0);
        h.beforeFinalCancellationCheck = () -> {
            switch (invalid) {
                case REPLACED_SESSION -> h.executionIdentity = new UUID(0, 99);
                case STALE -> h.capture = h.run.account(SCOPE, h.fixture.now().minusSeconds(8), true,
                        List.of(partial), fills, List.of(owned));
                case WRONG_SCOPE -> h.capture = h.run.account(
                        new Scope(SCOPE.accountId(), new UUID(0, 99), SCOPE.tradingDay()), h.fixture.now(), true,
                        List.of(partial), fills, List.of(owned));
                case ALREADY_PENDING -> h.capture = h.run.account(SCOPE, h.fixture.now(), true,
                        List.of(h.run.order(entry, "entry", CANCEL_PENDING, "99", 13)), fills, List.of(owned));
            }
        };

        assertEquals(RECONCILIATION_REQUIRED, h.advance(List.of(partial), fills, owned));
        assertTrue(h.fixture.state().cancelClaims().contains(ENTRY));
        assertTrue(h.cancellations.isEmpty());
        h.restart();
        assertEquals(RECONCILIATION_REQUIRED, h.advance(List.of(partial), fills, owned));
        assertTrue(h.cancellations.isEmpty());
    }

    @Test
    void javaReleaseWithdrawnDuringEvidenceCaptureBlocksCancellationAndReplay() {
        var h = new Harness(true);
        assertEquals(ENTRY_CLAIMED, h.run.enter(h.run.entryEvidence(CALL, "25007")));
        var entry = h.fixture.order(ENTRY);
        h.fixture.tick("09:35:01");
        var partial = h.run.order(entry, "entry", PARTIALLY_FILLED, "99", 13);
        var fills = List.of(h.run.fill(partial, "first-buy", "99", 13));
        var owned = h.run.position(CALL, 13, 0);
        var review = h.releaseReview;
        h.afterEvidenceCapture = h::withdrawRelease;

        assertEquals(RECONCILIATION_REQUIRED, h.advance(List.of(partial), fills, owned));
        assertEquals(Optional.of(h.fixture.now()), h.releaseReview.withdrawnAt());
        assertTrue(h.fixture.state().cancelClaims().contains(ENTRY));
        assertTrue(h.cancellations.isEmpty());

        h.releaseReview = approvedReview(review.revision() + 1, h.fixture.now());
        h.afterEvidenceCapture = () -> { };
        h.restart();
        assertEquals(RECONCILIATION_REQUIRED, h.advance(List.of(partial), fills, owned));
        assertEquals(13, h.fixture.state().ownedUnits());
        assertTrue(h.cancellations.isEmpty());
        assertEquals(List.of(entry.id()), h.placements.stream().map(OrderRecord::id).toList());
        verify(h.gateway).cancel(any(OrderRecord.class), any(CancelOrder.class), any(Runnable.class));
    }

    @Test
    void ambiguousPlacementReconcilesTheCorrelatedOrderAfterRestartWithoutSendingAgain() {
        var h = new Harness();
        h.losePlacementAcknowledgement = true;
        assertEquals(RECONCILIATION_REQUIRED, h.run.enter(h.run.entryEvidence(CALL, "25007")));
        var entry = h.fixture.order(ENTRY);
        assertEquals(AWAITING_ACK, entry.status());
        assertTrue(entry.brokerId().isEmpty());

        h.restart();
        h.fixture.tick("09:35:01");
        var open = h.run.order(entry, "entry", OPEN, "0");
        assertEquals(HELD, h.advance(List.of(open), List.of(), h.run.position(CALL, 0, 0)));
        assertEquals(WORKING, h.fixture.order(ENTRY).status());
        assertEquals(Optional.of("entry"), h.fixture.order(ENTRY).brokerId());
        assertEquals(List.of(entry.id()), h.placements.stream().map(OrderRecord::id).toList());
        assertTrue(h.cancellations.isEmpty());
    }

    @Test
    void legacyPlaceAndCancelCannotUseAnExistingClaimToReachTheGateway() {
        var h = new Harness();
        assertEquals(ENTRY_CLAIMED, h.fixture.enter(CALL, "25007", () -> false));
        var claimed = h.fixture.order(ENTRY);

        assertThrows(RuntimeException.class,
                () -> h.bridge.place(SCOPE, claimed.id(), claimed.correlationId(), CALL, claimed.command()));
        assertThrows(RuntimeException.class, () -> h.bridge.cancel(SCOPE, "entry",
                new CancelOrder(claimed.command().idempotencyKey() + "-cancel", claimed.id())));
        verifyNoInteractions(h.gateway);
    }

    private enum InvalidEvidence { ABSENT, STALE, WRONG_SCOPE }
    private enum InvalidCancellation { REPLACED_SESSION, STALE, WRONG_SCOPE, ALREADY_PENDING }
    private enum ReleaseChange { EXPIRED, WITHDRAWN, REPLACED }
    private enum WrongReleaseScope { ACCOUNT, SESSION, CONTRACT }

    private static Review approvedReview(long revision, Instant now) {
        var request = new Request(SCOPE, CALL);
        var checks = Arrays.stream(Requirement.values())
                .map(requirement -> new Attestation(requirement, request, now, now.plusSeconds(30), true)).toList();
        return new Review(request, revision, now, Optional.empty(), checks);
    }

    private static final class Harness {
        final Fixture fixture = new Fixture(true);
        final OrderExecutionGateway gateway = mock(OrderExecutionGateway.class);
        final Repository releaseRepository = mock(Repository.class);
        final List<OrderRecord> placements = new ArrayList<>();
        final List<String> cancellations = new ArrayList<>();
        final NiftyOrbKiteExecutionBridge bridge;
        Rehearsal run;
        Capture capture;
        UUID executionIdentity = SCOPE.sessionId();
        Runnable finalPlacementCheck;
        Runnable finalCancellationCheck;
        Runnable beforeFinalPlacementCheck = () -> { };
        Runnable beforeFinalCancellationCheck = () -> { };
        Runnable afterEvidenceCapture = () -> { };
        boolean losePlacementAcknowledgement;
        boolean released = true;
        Review releaseReview = approvedReview(1, fixture.now());

        Harness() {
            this(false);
        }

        Harness(boolean useJavaRelease) {
            var brokerSession = mock(ExecutionSession.class);
            when(brokerSession.enabled()).thenReturn(true);
            when(brokerSession.authenticated()).thenReturn(true);
            when(brokerSession.tokenAvailable()).thenReturn(true);
            when(brokerSession.executionIdentity()).thenAnswer(call -> Optional.of(executionIdentity));
            when(releaseRepository.findCurrent(any(Request.class))).thenAnswer(call -> Optional.of(releaseReview));
            var accounts = new NiftyOrbAccountCapture(fixture.clock, Duration.ofSeconds(2));
            NiftyOrbKiteExecutionBridge.ReleaseGate release = useJavaRelease
                    ? new NiftyOrbReleaseAuthorization(brokerSession, SCOPE.accountId(), () -> true,
                            new NiftyOrbReleaseEvidence(releaseRepository, fixture.clock), fixture.clock)
                    : (scope, instrument) -> released && SCOPE.equals(scope) && CALL.equals(instrument);
            bridge = new NiftyOrbKiteExecutionBridge(gateway, brokerSession, accounts, (scope, instrument) -> {
                assertEquals(SCOPE, scope);
                assertEquals(CALL, instrument);
                var observation = Optional.ofNullable(capture).map(read -> new Observation(fixture.master, read));
                afterEvidenceCapture.run();
                return observation;
            }, release, fixture.clock);
            restart();
            capture = run.account(SCOPE, fixture.now(), true, List.of(), List.of(), List.of());

            when(gateway.place(any(OrderRecord.class), any(Runnable.class))).thenAnswer(call -> {
                OrderRecord order = call.getArgument(0);
                finalPlacementCheck = call.getArgument(1);
                var committed = fixture.state().orders().values().stream()
                        .filter(claim -> claim.id().equals(order.id())).findFirst().orElseThrow();
                assertEquals(AWAITING_ACK, committed.status());
                assertEquals(committed.command(), order.command());
                assertEquals(Optional.of(committed.correlationId()), order.brokerCorrelationId());
                assertTrue(fixture.store.tryWithAccount(SCOPE.accountId(), () -> order.id()).isEmpty());
                beforeFinalPlacementCheck.run();
                finalPlacementCheck.run();
                placements.add(order);
                if (losePlacementAcknowledgement) {
                    throw new OrderExecutionException(OrderExecutionException.Category.AMBIGUOUS);
                }
                return committed.command().side() == SELL ? "stop" : "entry";
            });
            doAnswer(call -> {
                OrderRecord order = call.getArgument(0);
                CancelOrder cancel = call.getArgument(1);
                finalCancellationCheck = call.getArgument(2);
                assertTrue(fixture.state().cancelClaims().contains(ENTRY));
                assertEquals(fixture.order(ENTRY).id(), order.id());
                assertEquals(order.id(), cancel.orderId());
                assertEquals(Optional.of("entry"), order.brokerOrderId());
                beforeFinalCancellationCheck.run();
                finalCancellationCheck.run();
                cancellations.add(order.brokerOrderId().orElseThrow());
                return null;
            }).when(gateway).cancel(any(OrderRecord.class), any(CancelOrder.class), any(Runnable.class));
        }

        void withdrawRelease() {
            var current = releaseReview;
            releaseReview = new Review(current.request(), current.revision(), current.publishedAt(),
                    Optional.of(fixture.now()), current.attestations());
        }

        void restart() {
            var runtime = new NiftyOrbRuntime(fixture.strategy, fixture.store, bridge, fixture.fundingProvider,
                    fixture.clock, fixture.settings, fixture.halt);
            run = new Rehearsal(fixture, Optional.of(runtime));
        }

        NiftyOrbRuntime.Outcome advance(List<BrokerOrder> orders, List<BrokerTrade> trades, BrokerPosition position) {
            capture = run.account(SCOPE, fixture.now(), true, orders, trades, List.of(position));
            return run.advance(CALL, "98", "100", true, orders, trades, position);
        }
    }
}
