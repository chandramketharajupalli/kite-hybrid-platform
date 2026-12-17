package com.kitehybrid.platform.operator.application;

import com.kitehybrid.platform.broker.application.read.BrokerOrdersProvider;
import com.kitehybrid.platform.broker.application.read.BrokerTradesProvider;
import com.kitehybrid.platform.broker.domain.read.BrokerOrder;
import com.kitehybrid.platform.broker.domain.read.BrokerTrade;
import com.kitehybrid.platform.broker.domain.read.TradingReadTypes;
import com.kitehybrid.platform.broker.domain.read.TradingReadTypes.OrderStatus;
import com.kitehybrid.platform.instrument.application.InstrumentRegistry;
import com.kitehybrid.platform.instrument.domain.BrokerInstrumentId;
import com.kitehybrid.platform.instrument.domain.Instrument;
import com.kitehybrid.platform.instrument.domain.InstrumentSnapshot;
import com.kitehybrid.platform.instrument.domain.InstrumentType;
import com.kitehybrid.platform.operator.application.CandidateOrderLifecycle.AccountApproval;
import com.kitehybrid.platform.operator.application.CandidateOrderLifecycle.AccountApprovals;
import com.kitehybrid.platform.operator.application.CandidateOrderLifecycle.AccountRequest;
import com.kitehybrid.platform.operator.application.CandidateOrderLifecycle.Candidate;
import com.kitehybrid.platform.operator.application.CandidateOrderLifecycle.Operation;
import com.kitehybrid.platform.order.application.ExecutionAuthorizationDecision;
import com.kitehybrid.platform.order.application.ExecutionDenialReason;
import com.kitehybrid.platform.order.application.ExecutionReadiness;
import com.kitehybrid.platform.order.application.ExecutionSafetyPolicy;
import com.kitehybrid.platform.order.application.OrderApplicationService;
import com.kitehybrid.platform.order.application.OrderCommandValidator;
import com.kitehybrid.platform.order.application.OrderExecutionException;
import com.kitehybrid.platform.order.application.OrderExecutionGateway;
import com.kitehybrid.platform.order.application.OrderExecutionProperties;
import com.kitehybrid.platform.order.application.OrderMutationReconciler;
import com.kitehybrid.platform.order.application.OrderMutationReconciler.Observation;
import com.kitehybrid.platform.order.application.OrderMutationService;
import com.kitehybrid.platform.order.application.OrderMutationStore;
import com.kitehybrid.platform.order.application.OrderMutationStore.Attempt;
import com.kitehybrid.platform.order.application.OrderMutationStore.Claim;
import com.kitehybrid.platform.order.application.OrderMutationStore.Status;
import com.kitehybrid.platform.order.application.OrderRepository;
import com.kitehybrid.platform.order.application.RuntimeExecutionArming;
import com.kitehybrid.platform.order.domain.OrderRecord;
import com.kitehybrid.platform.order.domain.OrderState;
import com.kitehybrid.platform.order.domain.command.CancelOrder;
import com.kitehybrid.platform.order.domain.command.ModifyOrder;
import com.kitehybrid.platform.order.domain.command.OrderCommand;
import com.kitehybrid.platform.order.domain.command.OrderCommandValidationException;
import com.kitehybrid.platform.order.domain.command.OrderProduct;
import com.kitehybrid.platform.order.domain.command.OrderSide;
import com.kitehybrid.platform.order.domain.command.OrderType;
import com.kitehybrid.platform.order.domain.command.OrderValidity;
import com.kitehybrid.platform.order.domain.command.OrderVariety;
import com.kitehybrid.platform.order.domain.command.PlaceOrder;
import com.kitehybrid.platform.reconciliation.application.OrderReconciliationService;
import com.kitehybrid.platform.reconciliation.application.ReconciliationStore;
import com.kitehybrid.platform.reconciliation.domain.ReconciliationOutcome;
import com.kitehybrid.platform.shared.application.ExecutionSession;
import com.kitehybrid.platform.shared.application.RuntimeTradingHalt;
import com.kitehybrid.platform.shared.domain.BrokerCorrelationId;
import com.kitehybrid.platform.shared.domain.Identifiers.OrderId;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class CandidateOrderLifecycleTest {
    private static final Instant START = Instant.parse("2026-12-17T04:00:00Z");
    private static final UUID ACCOUNT = UUID.fromString("2fff93f2-ea8b-4ddb-a222-8627d10f0305");
    private static final UUID SESSION = UUID.fromString("b0606738-53b0-447a-b627-67912d413fd7");
    private static final OrderId ORDER = new OrderId(UUID.fromString("39070c43-adc9-4708-93c4-b7e31091051c"));
    private static final Instrument INSTRUMENT = Instrument.create(new BrokerInstrumentId("fixture", "mock-infy"),
            "INFY", "NSE", "CASH", InstrumentType.CASH, Optional.empty(), Optional.empty(), new BigDecimal("0.05"), 1);
    private static final String BROKER_ID = "fixture-order";
    private static final BrokerCorrelationId CORRELATION = new BrokerCorrelationId("fixturecorrelation01");
    private static final BigDecimal LIMIT = new BigDecimal("100");
    private static final BigDecimal MODIFIED_LIMIT = new BigDecimal("99.50");
    private static final BigDecimal NOTIONAL_CAP = new BigDecimal("1000");
    private static final PlaceOrder TERMS = new PlaceOrder("reviewed-intraday-fixture", INSTRUMENT.id(), OrderSide.BUY,
            10, OrderType.LIMIT, OrderProduct.INTRADAY, OrderValidity.DAY, Optional.of(LIMIT), Optional.empty(),
            0, OrderVariety.REGULAR);
    private static final ModifyOrder MODIFY = new ModifyOrder("fixture-modify", ORDER, OrderType.LIMIT, 8,
            Optional.of(MODIFIED_LIMIT), Optional.empty(), 0, OrderValidity.DAY);
    private static final CancelOrder CANCEL = new CancelOrder("fixture-cancel", ORDER);

    @Test
    void reviewedCandidateUsesOnePlacementAndReconcilesMutationReplayAndFillRace() {
        var fixture = new Fixture();
        fixture.placeAndObserveOpen();
        var original = fixture.order.get();
        assertEquals(TERMS, original.command());

        fixture.at(2);
        var modification = fixture.lifecycle.modify(MODIFY);
        assertEquals(Status.PENDING, modification.status());
        assertEquals(modification, fixture.lifecycle.modify(MODIFY));
        assertEquals(original, fixture.order.get());

        fixture.at(3);
        fixture.brokerOrder.set(fixture.broker(OrderStatus.OPEN, 10, LIMIT, 0));
        assertEquals(modification, fixture.lifecycle.reconcileMutation(MODIFY.idempotencyKey(), fixture.observation()));
        assertEquals(original, fixture.order.get());

        fixture.at(4);
        fixture.brokerOrder.set(fixture.broker(OrderStatus.OPEN, 8, MODIFIED_LIMIT, 0));
        var modified = fixture.lifecycle.reconcileMutation(MODIFY.idempotencyKey(), fixture.observation());
        assertEquals(Status.APPLIED, modified.status());
        assertEquals(modified, fixture.lifecycle.modify(MODIFY));
        var replacement = fixture.order.get();
        assertEquals(original.version() + 1, replacement.version());
        assertEquals(8, replacement.command().quantity());
        assertEquals(MODIFY.limitPrice(), replacement.command().limitPrice());
        assertEquals(TERMS.idempotencyKey(), replacement.command().idempotencyKey());

        fixture.at(5);
        var cancellation = fixture.lifecycle.cancel(CANCEL);
        assertEquals(Status.PENDING, cancellation.status());
        assertEquals(cancellation, fixture.lifecycle.cancel(CANCEL));
        assertEquals(replacement, fixture.order.get());

        fixture.at(6);
        var fill = new BrokerTrade("synthetic-fill", BROKER_ID, Optional.empty(), INSTRUMENT.id(), TradingReadTypes.Side.BUY,
                TradingReadTypes.Product.INTRADAY, 8, MODIFIED_LIMIT, fixture.clock.instant(), Optional.empty());
        fixture.brokerOrder.set(fixture.broker(OrderStatus.FILLED, 8, MODIFIED_LIMIT, 8));
        fixture.trades.set(List.of(fill));
        var superseded = fixture.lifecycle.reconcileMutation(CANCEL.idempotencyKey(), fixture.observation());
        assertEquals(Status.SUPERSEDED, superseded.status());
        assertEquals(superseded, fixture.lifecycle.cancel(CANCEL));
        assertEquals(superseded, fixture.lifecycle.reconcileMutation(CANCEL.idempotencyKey(), fixture.observation()));
        assertEquals(OrderState.FILLED, fixture.order.get().state());
        assertEquals(replacement.command(), fixture.order.get().command());
        assertEquals(replacement.version() + 1, fixture.order.get().version());
        assertEquals(List.of(fill), fixture.savedFills.get());
        assertEquals(fixture.order.get(), fixture.lifecycle.place());

        fixture.approvalBehavior.set(request -> Optional.empty());
        assertThrows(OrderCommandValidationException.class, fixture.lifecycle::place);
        assertThrows(OrderCommandValidationException.class, () -> fixture.lifecycle.modify(MODIFY));
        assertThrows(OrderCommandValidationException.class, () -> fixture.lifecycle.cancel(CANCEL));
        assertThrows(OrderCommandValidationException.class,
                () -> fixture.lifecycle.reconcileMutation(CANCEL.idempotencyKey(), fixture.observation()));

        verify(fixture.placementGateway).place(argThat(order -> order.state() == OrderState.SUBMITTING), any());
        verify(fixture.placementGateway, never()).modify(any(), any());
        verify(fixture.placementGateway, never()).cancel(any(), any());
        verify(fixture.dispatcher).send(eq(original), eq(MODIFY), any());
        verify(fixture.dispatcher).send(eq(replacement), eq(CANCEL), any());
        verify(fixture.attempts, times(2)).claim(any(), any(), any());
        verify(fixture.attempts, times(2)).reconcile(any(), any(), any(), any(), any(), anyList());
        verify(fixture.accountApprovals, atLeastOnce()).approve(argThat(request -> request.candidate().equals(fixture.candidate)
                && request.operation() == Operation.PLACE && request.order().state() == OrderState.RISK_APPROVED));
        verify(fixture.accountApprovals, atLeastOnce()).approve(argThat(request -> request.candidate().equals(fixture.candidate)
                && request.operation() == Operation.MODIFY && request.command().equals(Optional.of(MODIFY))));
        verify(fixture.accountApprovals, atLeastOnce()).approve(argThat(request -> request.candidate().equals(fixture.candidate)
                && request.operation() == Operation.CANCEL && request.command().equals(Optional.of(CANCEL))));
    }

    @Test
    void changedSessionCannotUseTheCandidateOrTheOneOrderPermit() {
        var fixture = new Fixture();
        fixture.arm();
        fixture.sessionIdentity.set(UUID.fromString("03acbace-6475-4fbb-af4e-64e3a0714e07"));

        assertEquals("CANDIDATE_SESSION_CHANGED", assertThrows(OrderCommandValidationException.class,
                fixture.lifecycle::place).getMessage());

        assertEquals(OrderState.RISK_APPROVED, fixture.order.get().state());
        verifyNoInteractions(fixture.placementGateway, fixture.dispatcher);
    }

    @Test
    void placementApprovalCannotFollowAnOrderVersionChange() {
        var fixture = new Fixture();
        fixture.arm();
        fixture.approvalBehavior.set(request -> {
            var order = request.order();
            fixture.order.set(new OrderRecord(order.id(), order.command(), order.state(), order.brokerOrderId(),
                    order.brokerCorrelationId(), order.failureCategory(), order.createdAt(), order.updatedAt(),
                    order.version() + 1));
            return Optional.of(fixture.approve(request));
        });

        assertEquals("CANDIDATE_ORDER_VERSION_CHANGED", assertThrows(OrderCommandValidationException.class,
                fixture.lifecycle::place).getMessage());

        verify(fixture.orders, never()).beginSubmission(any(), any(), any());
        verifyNoInteractions(fixture.placementGateway, fixture.dispatcher);
    }

    @Test
    void accountApprovalForAnotherAccountCannotClaimAMutation() {
        var fixture = new Fixture();
        fixture.placeAndObserveOpen();
        var original = fixture.order.get();
        var otherAccount = new Candidate(UUID.fromString("f6be4ad9-b068-46a7-abb6-663182345808"), SESSION, ORDER, TERMS);
        fixture.approvalBehavior.set(request -> Optional.of(fixture.approve(new AccountRequest(otherAccount,
                request.order(), request.operation(), request.command()))));

        assertEquals("CANDIDATE_ACCOUNT_APPROVAL_INVALID", assertThrows(OrderCommandValidationException.class,
                () -> fixture.lifecycle.modify(MODIFY)).getMessage());

        assertEquals(original, fixture.order.get());
        verify(fixture.attempts, never()).claim(any(), any(), any());
        verifyNoInteractions(fixture.dispatcher);
    }

    @Test
    void accountWithdrawalAtThePlacementFencePreventsTransportAfterTheClaim() {
        var fixture = new Fixture();
        fixture.arm();
        fixture.beforePlacementFence.set(() -> fixture.approvalBehavior.set(request -> Optional.empty()));

        assertEquals("CANDIDATE_ACCOUNT_APPROVAL_UNAVAILABLE", assertThrows(OrderCommandValidationException.class,
                fixture.lifecycle::place).getMessage());

        verify(fixture.orders).beginSubmission(any(), any(), any());
        verify(fixture.placementGateway).place(any(), any());
        verify(fixture.orders, never()).attachBrokerOrderId(any(), any());
        assertEquals(0, fixture.placementAttempts.get());
        assertEquals(RuntimeExecutionArming.PermitState.CONSUMED, fixture.placement.status().permitState());
        verifyNoInteractions(fixture.dispatcher);
    }

    @Test
    void cancellationChangesTheOrderOnlyAfterAnExactTerminalObservation() {
        var fixture = new Fixture();
        fixture.placeAndObserveOpen();
        fixture.at(2);
        var pending = fixture.lifecycle.cancel(CANCEL);
        assertEquals(Status.PENDING, pending.status());
        assertEquals(OrderState.OPEN, fixture.order.get().state());

        fixture.at(3);
        fixture.brokerOrder.set(fixture.broker(OrderStatus.CANCELLED, 10, LIMIT, 0));
        var closed = fixture.lifecycle.reconcileMutation(CANCEL.idempotencyKey(), fixture.observation());

        assertEquals(Status.APPLIED, closed.status());
        assertEquals(closed, fixture.lifecycle.cancel(CANCEL));
        assertEquals(OrderState.CANCELLED, fixture.order.get().state());
        assertEquals(TERMS, fixture.order.get().command());
        verify(fixture.dispatcher).send(any(), eq(CANCEL), any());
        verify(fixture.attempts).reconcile(any(), any(), any(), eq(Status.APPLIED), any(), eq(List.of()));
    }

    @Test
    void sessionReplacementDuringThePlacementObservationPreventsReconciliationWrites() {
        var fixture = new Fixture();
        fixture.arm();
        var submitted = fixture.lifecycle.place();
        fixture.at(1);
        fixture.brokerOrder.set(fixture.broker(OrderStatus.OPEN, 10, LIMIT, 0));
        fixture.beforePlacementRead.set(() -> fixture.sessionIdentity.set(UUID.randomUUID()));

        assertEquals("CANDIDATE_SESSION_CHANGED", assertThrows(OrderCommandValidationException.class,
                fixture.lifecycle::reconcilePlacement).getMessage());

        assertEquals(submitted, fixture.order.get());
        verifyNoInteractions(fixture.dispatcher);
    }

    @Test
    void foreignMutationKeyCannotReconcileTheBoundCandidate() {
        var fixture = new Fixture();
        fixture.placeAndObserveOpen();
        var otherOrder = new OrderId(UUID.fromString("7cda36b0-767e-4246-9ef1-6410c33c4b87"));
        var otherCancel = new CancelOrder("fixture-cancel-foreign", otherOrder);
        var foreign = new Attempt(otherCancel, otherOrder, 4, BROKER_ID, UUID.randomUUID(), START, Status.PENDING);
        doReturn(Optional.of(foreign)).when(fixture.attempts).find(foreign.key());
        var original = fixture.order.get();

        assertEquals("ORDER_MUTATION_ORDER_MISMATCH", assertThrows(IllegalArgumentException.class,
                () -> fixture.lifecycle.reconcileMutation(foreign.key(), fixture.observation())).getMessage());

        assertEquals(original, fixture.order.get());
        verify(fixture.attempts, never()).reconcile(any(), any(), any(), any(), any(), anyList());
        verifyNoInteractions(fixture.dispatcher);
    }

    private static final class Fixture {
        final AtomicReference<Instant> now = new AtomicReference<>(START);
        final Clock clock = mock(Clock.class);
        final OrderRepository orders = mock(OrderRepository.class);
        final AtomicReference<OrderRecord> order = new AtomicReference<>(new OrderRecord(ORDER, TERMS,
                OrderState.RISK_APPROVED, Optional.empty(), Optional.of(CORRELATION), Optional.empty(),
                START.minusSeconds(5), START.minusSeconds(1), 2));
        final AtomicReference<UUID> sessionIdentity = new AtomicReference<>(SESSION);
        final Candidate candidate = new Candidate(ACCOUNT, SESSION, ORDER, TERMS);
        final AccountApprovals accountApprovals = mock(AccountApprovals.class);
        final AtomicReference<Function<AccountRequest, Optional<AccountApproval>>> approvalBehavior =
                new AtomicReference<>(request -> Optional.of(approve(request)));
        final OrderExecutionGateway placementGateway = mock(OrderExecutionGateway.class);
        final AtomicReference<Runnable> beforePlacementFence = new AtomicReference<>(() -> {});
        final AtomicReference<Runnable> beforePlacementRead = new AtomicReference<>(() -> {});
        final AtomicInteger placementAttempts = new AtomicInteger();
        final OrderMutationStore attempts = mock(OrderMutationStore.class);
        final OrderMutationService.Dispatcher dispatcher = mock(OrderMutationService.Dispatcher.class);
        final AtomicReference<BrokerOrder> brokerOrder = new AtomicReference<>();
        final AtomicReference<List<BrokerTrade>> trades = new AtomicReference<>(List.of());
        final AtomicReference<List<BrokerTrade>> savedFills = new AtomicReference<>(List.of());
        final OperatorExecutionService placement;
        final CandidateOrderLifecycle lifecycle;

        Fixture() {
            when(clock.instant()).thenAnswer(call -> now.get());
            var session = mock(ExecutionSession.class);
            when(session.enabled()).thenReturn(true);
            when(session.authenticated()).thenReturn(true);
            when(session.tokenAvailable()).thenReturn(true);
            when(session.executionIdentity()).thenAnswer(call -> Optional.ofNullable(sessionIdentity.get()));
            when(accountApprovals.approve(any(AccountRequest.class)))
                    .thenAnswer(call -> approvalBehavior.get().apply(call.getArgument(0)));

            var metrics = new SimpleMeterRegistry();
            var halt = new RuntimeTradingHalt(() -> false);
            assertTrue(halt.resume(halt.epoch()));
            var arming = new RuntimeExecutionArming(metrics, session::executionIdentity, halt);
            var safety = mock(ExecutionSafetyPolicy.class);
            when(safety.inspect(any())).thenAnswer(call -> readiness(arming));
            when(safety.evaluate(any())).thenAnswer(call -> {
                OrderRecord candidateOrder = call.getArgument(0);
                return new ExecutionAuthorizationDecision(true, ExecutionDenialReason.NONE, clock.instant(),
                        candidateOrder.id(), candidateOrder.version(), "mock-placement-policy");
            });
            stubOrderStore();
            when(placementGateway.place(any(), any())).thenAnswer(call -> {
                beforePlacementFence.get().run();
                call.<Runnable>getArgument(1).run();
                placementAttempts.incrementAndGet();
                return BROKER_ID;
            });

            var instruments = mock(InstrumentRegistry.class);
            when(instruments.snapshot()).thenReturn(InstrumentSnapshot.validated(List.of(INSTRUMENT), 1, START));
            var validator = new OrderCommandValidator(instruments);
            var execution = new OrderExecutionProperties(true);
            var localLimits = new LiveTestProperties(true, Set.of(INSTRUMENT.id()), 10, NOTIONAL_CAP, Duration.ofMinutes(1));
            var application = new OrderApplicationService(orders, validator, placementGateway, execution, clock, metrics, safety);
            placement = new OperatorExecutionService(true, execution, localLimits, arming, session, halt, orders, safety,
                    application, clock);

            var brokerOrders = mock(BrokerOrdersProvider.class);
            var brokerTrades = mock(BrokerTradesProvider.class);
            when(brokerOrders.orders()).thenAnswer(call -> {
                beforePlacementRead.get().run();
                return List.of(brokerOrder.get());
            });
            when(brokerTrades.trades()).thenAnswer(call -> trades.get());
            var observationStore = mock(ReconciliationStore.class);
            when(observationStore.apply(any(), any(), any(), anyList())).thenAnswer(call ->
                    order.compareAndSet(call.getArgument(0), call.getArgument(1)));
            var placementReadback = new OrderReconciliationService(orders, brokerOrders, brokerTrades, observationStore, clock, metrics);

            stubMutationStore();
            var mutationRisk = mock(OrderMutationService.Risk.class);
            when(mutationRisk.approve(any(), any())).thenAnswer(call -> {
                OrderRecord active = call.getArgument(0);
                OrderCommand command = call.getArgument(1);
                var id = UUID.nameUUIDFromBytes(command.idempotencyKey().getBytes(StandardCharsets.UTF_8));
                return Optional.of(new OrderMutationService.Approval(id, command, active.version(), brokerOrder.get(),
                        clock.instant(), clock.instant().plusSeconds(10), 10, NOTIONAL_CAP));
            });
            when(dispatcher.send(any(), any(), any())).thenAnswer(call -> {
                call.<Runnable>getArgument(2).run();
                if (call.getArgument(1) instanceof CancelOrder)
                    throw new OrderExecutionException(OrderExecutionException.Category.AMBIGUOUS);
                return OrderMutationService.DispatchResult.ACKNOWLEDGED;
            });
            var mutations = new OrderMutationService(orders, attempts, validator, mutationRisk, dispatcher, halt, clock,
                    Duration.ofSeconds(10));
            var mutationReadback = new OrderMutationReconciler(orders, attempts, clock, Duration.ofSeconds(10));
            lifecycle = new CandidateOrderLifecycle(candidate, orders, session, accountApprovals, placement,
                    placementReadback, mutations, mutationReadback, clock);
        }

        void arm() {
            assertTrue(placement.arm(ORDER, Duration.ofSeconds(20)).armed());
        }

        void placeAndObserveOpen() {
            arm();
            var submitted = lifecycle.place();
            assertEquals(OrderState.SUBMITTED, submitted.state());
            assertEquals(Optional.of(BROKER_ID), submitted.brokerOrderId());
            assertEquals(RuntimeExecutionArming.PermitState.CONSUMED, placement.status().permitState());
            at(1);
            brokerOrder.set(broker(OrderStatus.OPEN, 10, LIMIT, 0));
            assertEquals(ReconciliationOutcome.ADVANCED, lifecycle.reconcilePlacement().outcome());
            assertEquals(OrderState.OPEN, order.get().state());
        }

        void at(long seconds) { now.set(START.plusSeconds(seconds)); }

        AccountApproval approve(AccountRequest request) {
            return new AccountApproval(request, clock.instant(), clock.instant().plusSeconds(10));
        }

        Observation observation() { return new Observation(brokerOrder.get(), trades.get(), clock.instant()); }

        BrokerOrder broker(OrderStatus status, long quantity, BigDecimal limit, long filled) {
            long cancelled = status == OrderStatus.CANCELLED ? quantity - filled : 0;
            return new BrokerOrder(BROKER_ID, Optional.empty(), Optional.empty(), INSTRUMENT.id(), TradingReadTypes.Side.BUY,
                    TradingReadTypes.OrderType.LIMIT, TradingReadTypes.Product.INTRADAY, TradingReadTypes.Validity.DAY,
                    TradingReadTypes.Variety.REGULAR, status, quantity, filled, quantity - filled - cancelled, cancelled, 0, limit,
                    BigDecimal.ZERO, filled == 0 ? BigDecimal.ZERO : limit, START, Optional.empty(), Optional.of(CORRELATION),
                    Optional.of(clock.instant()));
        }

        private ExecutionReadiness readiness(RuntimeExecutionArming arming) {
            var gates = new EnumMap<ExecutionReadiness.Gate, ExecutionDenialReason>(ExecutionReadiness.Gate.class);
            for (var gate : ExecutionReadiness.Gate.values()) gates.put(gate, ExecutionDenialReason.NONE);
            if (!arming.armed(clock.instant())) {
                gates.put(ExecutionReadiness.Gate.RUNTIME_ARMED, ExecutionDenialReason.DISARMED);
                gates.put(ExecutionReadiness.Gate.SESSION_BOUND, ExecutionDenialReason.DISARMED);
            }
            return new ExecutionReadiness(gates);
        }

        private void stubOrderStore() {
            when(orders.find(ORDER)).thenAnswer(call -> Optional.of(order.get()));
            when(orders.beginSubmission(any(), any(), any())).thenAnswer(call -> {
                call.<Runnable>getArgument(2).run();
                return order.compareAndSet(call.getArgument(0), call.getArgument(1));
            });
            when(orders.attachBrokerOrderId(any(), any())).thenAnswer(call ->
                    order.compareAndSet(call.getArgument(0), call.getArgument(1)));
        }

        private void stubMutationStore() {
            var receipts = new HashMap<String, Attempt>();
            when(attempts.find(any())).thenAnswer(call -> Optional.ofNullable(receipts.get(call.getArgument(0))));
            when(attempts.claim(any(), any(), any())).thenAnswer(call -> {
                OrderRecord expected = call.getArgument(0);
                Attempt proposed = call.getArgument(1);
                var replay = receipts.get(proposed.key());
                if (replay != null) return new Claim(replay, false);
                assertEquals(order.get(), expected);
                assertTrue(receipts.values().stream().noneMatch(attempt -> attempt.status() == Status.PENDING));
                call.<Runnable>getArgument(2).run();
                receipts.put(proposed.key(), proposed);
                return new Claim(proposed, true);
            });
            when(attempts.reconcile(any(), any(), any(), any(), any(), anyList())).thenAnswer(call -> {
                Attempt expected = call.getArgument(0);
                if (!expected.equals(receipts.get(expected.key()))
                        || !order.compareAndSet(call.getArgument(1), call.getArgument(2))) return false;
                receipts.put(expected.key(), new Attempt(expected.command(), expected.orderId(), expected.orderVersion(),
                        expected.brokerOrderId(), expected.approvalId(), expected.claimedAt(), call.getArgument(3)));
                savedFills.set(List.copyOf(call.getArgument(5)));
                return true;
            });
        }
    }
}
