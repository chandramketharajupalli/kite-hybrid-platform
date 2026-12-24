package com.kitehybrid.platform.orb.application;

import com.kitehybrid.platform.broker.domain.read.TradingReadTypes.OrderStatus;
import com.kitehybrid.platform.instrument.domain.Instrument;
import com.kitehybrid.platform.instrument.domain.InstrumentSnapshot;
import com.kitehybrid.platform.orb.application.NiftyOrbAccountCapture.Capture;
import com.kitehybrid.platform.orb.application.NiftyOrbRuntime.Dispatch;
import com.kitehybrid.platform.orb.application.NiftyOrbRuntime.ReportedOrder;
import com.kitehybrid.platform.orb.application.NiftyOrbRuntime.Review;
import com.kitehybrid.platform.orb.domain.NiftyOrbEntryRisk.Scope;
import com.kitehybrid.platform.order.application.OrderExecutionException;
import com.kitehybrid.platform.order.application.OrderExecutionGateway;
import com.kitehybrid.platform.order.domain.OrderRecord;
import com.kitehybrid.platform.order.domain.OrderState;
import com.kitehybrid.platform.order.domain.command.OrderSide;
import com.kitehybrid.platform.shared.application.ExecutionSession;
import com.kitehybrid.platform.shared.domain.Identifiers.OrderId;

import java.time.Clock;
import java.time.Instant;
import java.util.HashMap;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BooleanSupplier;

/** The ORB journal is authoritative. The mapped order is used only by the broker protocol adapter. */
public final class NiftyOrbKiteExecutionBridge implements NiftyOrbRuntime.GuardedPaperBroker {
    @FunctionalInterface
    public interface EvidenceSource {
        /** Capture broker evidence for this scope and contract on the currently authenticated session. */
        Optional<Observation> capture(Scope scope, Instrument contract);
    }

    @FunctionalInterface
    public interface ReleaseGate {
        boolean allows(Scope scope, Instrument contract);

        /** Capture a check for this dispatch. An authoritative source can pin the exact revision. */
        default Optional<BooleanSupplier> bind(Scope scope, Instrument contract) {
            return allows(scope, contract) ? Optional.of(() -> allows(scope, contract)) : Optional.empty();
        }
    }

    public record Observation(InstrumentSnapshot master, Capture capture) {}

    private final OrderExecutionGateway gateway;
    private final ExecutionSession session;
    private final NiftyOrbAccountCapture accounts;
    private final EvidenceSource evidence;
    private final ReleaseGate release;
    private final Clock clock;

    public NiftyOrbKiteExecutionBridge(OrderExecutionGateway gateway, ExecutionSession session,
                                      NiftyOrbAccountCapture accounts, EvidenceSource evidence,
                                      ReleaseGate release, Clock clock) {
        this.gateway = Objects.requireNonNull(gateway);
        this.session = Objects.requireNonNull(session);
        this.accounts = Objects.requireNonNull(accounts);
        this.evidence = Objects.requireNonNull(evidence);
        this.release = Objects.requireNonNull(release);
        this.clock = Objects.requireNonNull(clock);
    }

    @Override public void place(Dispatch dispatch) {
        if (dispatch.cancellation() != null || dispatch.order().status() != NiftyOrbSession.Status.AWAITING_ACK
                || dispatch.order().brokerId().isPresent()) throw NiftyOrbRuntime.dispatchDenied();
        var releaseCheck = bindRelease(dispatch);
        var acknowledgment = gateway.place(protocolOrder(dispatch, OrderState.SUBMITTING),
                dispatch.finalCheck(() -> captureEvidence(dispatch, releaseCheck)));
        dispatch.requireValidated();
        if (acknowledgment == null || !acknowledgment.matches("[A-Za-z0-9][A-Za-z0-9_.:-]{0,127}")) {
            throw new OrderExecutionException(OrderExecutionException.Category.MALFORMED_RESPONSE);
        }
    }

    @Override public void cancel(Dispatch dispatch) {
        if (dispatch.cancellation() == null || dispatch.order().status() != NiftyOrbSession.Status.WORKING
                || dispatch.order().brokerId().isEmpty()) throw NiftyOrbRuntime.dispatchDenied();
        var releaseCheck = bindRelease(dispatch);
        gateway.cancel(protocolOrder(dispatch, OrderState.CANCEL_PENDING), dispatch.cancellation(),
                dispatch.finalCheck(() -> captureEvidence(dispatch, releaseCheck)));
        dispatch.requireValidated();
    }

    private static OrderRecord protocolOrder(Dispatch dispatch, OrderState state) {
        var order = dispatch.order();
        return new OrderRecord(order.id(), order.command(), state, order.brokerId(), Optional.of(order.correlationId()),
                Optional.empty(), order.claimedAt(), order.claimedAt(), dispatch.claimed().version());
    }

    private BooleanSupplier bindRelease(Dispatch dispatch) {
        var scope = dispatch.claimed().scope();
        requireSession(scope);
        return release.bind(scope, dispatch.claimed().contract()).orElseThrow(NiftyOrbRuntime::dispatchDenied);
    }

    private void requireSession(Scope scope) {
        if (!session.enabled() || !session.authenticated()
                || !session.tokenAvailable() || session.executionIdentity().filter(scope.sessionId()::equals).isEmpty()) {
            throw NiftyOrbRuntime.dispatchDenied();
        }
    }

    private void requireRelease(Dispatch dispatch, BooleanSupplier releaseCheck) {
        if (!releaseCheck.getAsBoolean()) throw NiftyOrbRuntime.dispatchDenied();
        requireSession(dispatch.claimed().scope());
    }

    private Runnable captureEvidence(Dispatch dispatch, BooleanSupplier releaseCheck) {
        requireRelease(dispatch, releaseCheck);
        var requestedAt = clock.instant();
        var observation = evidence.capture(dispatch.claimed().scope(), dispatch.claimed().contract())
                .orElseThrow(NiftyOrbRuntime::dispatchDenied);
        return () -> requireEvidence(dispatch, observation, requestedAt, releaseCheck);
    }

    private void requireEvidence(Dispatch dispatch, Observation observation, Instant requestedAt,
                                 BooleanSupplier releaseCheck) {
        var scope = dispatch.claimed().scope();
        var contract = dispatch.claimed().contract();
        var capture = observation.capture();
        if (observation.master() == null || !contract.equals(observation.master().byId().get(contract.id()))
                || capture == null || capture.broker() == null || capture.broker().startedAt() == null
                || capture.broker().startedAt().isBefore(requestedAt)) throw NiftyOrbRuntime.dispatchDenied();
        if (dispatch.reconciled().isEmpty() && !accounts.entryEligible(scope, capture)) throw NiftyOrbRuntime.dispatchDenied();
        if (dispatch.cancellation() != null) {
            var brokerId = dispatch.order().brokerId().orElseThrow();
            if (capture.broker().orders().stream().anyMatch(order -> brokerId.equals(order.brokerOrderId())
                    && order.status() == OrderStatus.CANCEL_PENDING)) throw NiftyOrbRuntime.dispatchDenied();
        }
        var review = accounts.review(scope, dispatch.reconciled(), observation.master(), capture)
                .filter(value -> matchesReconciled(dispatch, value)).orElseThrow(NiftyOrbRuntime::dispatchDenied);
        if (dispatch.cancellation() == null && dispatch.order().command().side() == OrderSide.SELL
                && review.ownedUnits() != dispatch.order().command().quantity()) throw NiftyOrbRuntime.dispatchDenied();
        requireRelease(dispatch, releaseCheck);
    }

    private static boolean matchesReconciled(Dispatch dispatch, Review review) {
        if (!dispatch.claimed().scope().equals(review.scope()) || !review.complete() || review.otherExposureOrOrders()) {
            return false;
        }
        if (dispatch.reconciled().isEmpty()) return review.ownedUnits() == 0 && review.orders().isEmpty();
        var reconciled = dispatch.reconciled().orElseThrow();
        var expected = new HashMap<OrderId, ReportedOrder>();
        for (var order : reconciled.orders().values()) {
            if (order.rejectedWithoutBrokerId()) continue;
            if (order.brokerId().isEmpty() || order.status() == NiftyOrbSession.Status.AWAITING_ACK) return false;
            expected.put(order.id(), new ReportedOrder(order.brokerId().orElseThrow(), order.status(), order.fills()));
        }
        return review.ownedUnits() == reconciled.ownedUnits() && review.orders().equals(expected);
    }
}
