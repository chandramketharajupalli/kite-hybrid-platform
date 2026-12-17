package com.kitehybrid.platform.order.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.kitehybrid.platform.broker.domain.read.BrokerOrder;
import com.kitehybrid.platform.broker.domain.read.BrokerTrade;
import com.kitehybrid.platform.broker.domain.read.TradingReadTypes;
import com.kitehybrid.platform.order.application.OrderMutationService.Approval;
import com.kitehybrid.platform.order.application.OrderMutationService.DispatchResult;
import com.kitehybrid.platform.order.application.OrderMutationStore.Attempt;
import com.kitehybrid.platform.order.application.OrderMutationStore.Claim;
import com.kitehybrid.platform.order.application.OrderMutationStore.Status;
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
import com.kitehybrid.platform.reconciliation.domain.ReconciliationDecision;
import com.kitehybrid.platform.shared.domain.Identifiers.InstrumentId;
import com.kitehybrid.platform.shared.domain.Identifiers.OrderId;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;

class OrderMutationServiceTest {
    private static final Instant NOW = Instant.parse("2026-12-17T08:30:00Z");
    private static final BigDecimal PRICE = new BigDecimal("100");
    private static final String BROKER_ID = "fixture-order";

    @Test
    void modificationCommitsBeforeDispatchAndExactReplayStillReturnsPendingAfterRestart() {
        var f = new Fixture();
        var modify = f.modify("modify-once", 9, "101");
        f.approve(modify, 9, "909");
        when(f.dispatch.send(eq(f.order), eq(modify), any())).thenAnswer(call -> {
            assertEquals(Status.PENDING, f.store.find(modify.idempotencyKey()).orElseThrow().status());
            call.<Runnable>getArgument(2).run();
            return DispatchResult.ACKNOWLEDGED;
        });

        var pending = f.service().modify(modify);

        assertEquals(Status.PENDING, pending.status());
        assertEquals(pending, f.service().modify(modify));
        assertThrows(OrderCommandValidationException.class, () -> f.service().cancel(f.cancel("modify-once")));
        verify(f.dispatch).send(eq(f.order), eq(modify), any());
        verify(f.validator, times(5)).validate(modify, f.order);
        verify(f.orders, never()).compareAndSet(any(), any());
    }

    @Test
    void cancellationNeedsItsOwnRiskApprovalAndDefinitiveRejectionIsDurablyReplayed() {
        var f = new Fixture();
        var cancel = f.cancel("cancel-once");
        var modify = f.modify("modify-only", 9, "101");
        when(f.risk.approve(f.order, cancel)).thenReturn(Optional.of(f.approval(modify, 9, "1000")));
        assertThrows(OrderCommandValidationException.class, () -> f.service().cancel(cancel));
        assertTrue(f.store.find(cancel.idempotencyKey()).isEmpty());
        verifyNoInteractions(f.dispatch);

        f.approve(cancel, 0, "0");
        when(f.dispatch.send(eq(f.order), eq(cancel), any())).thenAnswer(call -> {
            call.<Runnable>getArgument(2).run();
            return DispatchResult.REJECTED;
        });

        var rejected = f.service().cancel(cancel);
        assertEquals(Status.BROKER_REJECTED, rejected.status());
        assertEquals(rejected, f.service().cancel(cancel));
        verify(f.dispatch).send(eq(f.order), eq(cancel), any());
        verify(f.orders, never()).compareAndSet(any(), any());
    }

    @Test
    void rejectsReplacementExposureAndExpiredApprovalBeforeClaim() {
        var f = new Fixture();
        var modify = f.modify("modify-limit", 10, "101");
        f.approve(modify, 10, "1000");
        assertEquals("ORDER_MODIFICATION_RISK_LIMIT",
                assertThrows(OrderCommandValidationException.class, () -> f.service().modify(modify)).getMessage());
        var cancel = f.cancel("cancel-expired");
        when(f.risk.approve(f.order, cancel)).thenReturn(Optional.of(new Approval(UUID.randomUUID(), cancel,
                f.order.version(), f.broker, NOW.minusSeconds(10), NOW, 0, BigDecimal.ZERO)));
        assertEquals("ORDER_MUTATION_RISK_NOT_CURRENT",
                assertThrows(OrderCommandValidationException.class, () -> f.service().cancel(cancel)).getMessage());
        assertTrue(f.store.values.isEmpty());
        verifyNoInteractions(f.dispatch);
    }

    @Test
    void postCommitHaltDeniesBeforeDispatchAndCannotBeReplayedAfterHaltClears() {
        var f = new Fixture();
        var cancel = f.cancel("cancel-before-halt");
        f.approve(cancel, 0, "0");
        f.store.afterCommit = () -> f.halted.set(true);

        var rejected = f.service().cancel(cancel);

        assertEquals(Status.RISK_DENIED, rejected.status());
        f.halted.set(false);
        assertEquals(rejected, f.service().cancel(cancel));
        verifyNoInteractions(f.dispatch);
    }

    @Test
    void ambiguousCancellationNeverDispatchesAgainAndHoldsOrderForReconciliation() {
        var f = new Fixture();
        var cancel = f.cancel("cancel-ambiguous");
        f.approve(cancel, 0, "0");
        when(f.dispatch.send(eq(f.order), eq(cancel), any())).thenAnswer(call -> {
            call.<Runnable>getArgument(2).run();
            throw new OrderExecutionException(OrderExecutionException.Category.AMBIGUOUS);
        });

        var pending = f.service().cancel(cancel);
        assertEquals(Status.PENDING, pending.status());
        assertEquals(pending, f.service().cancel(cancel));
        var replacement = f.modify("new-key", 9, "99");
        f.approve(replacement, 9, "1000");
        assertThrows(OrderCommandValidationException.class, () -> f.service().modify(replacement));
        verify(f.dispatch).send(eq(f.order), eq(cancel), any());
        verify(f.dispatch, never()).send(eq(f.order), eq(replacement), any());
    }

    @Test
    void uncertainCommitAndDispatchFenceFailureNeverReleaseAnExtraDispatch() {
        var f = new Fixture();
        var cancel = f.cancel("possibly-committed");
        f.approve(cancel, 0, "0");
        f.store.afterCommit = () -> { throw new IllegalStateException("commit outcome unknown"); };
        assertThrows(IllegalStateException.class, () -> f.service().cancel(cancel));
        assertEquals(Status.PENDING, f.service().cancel(cancel).status());
        verifyNoInteractions(f.dispatch);

        var other = new Fixture();
        var fenced = other.cancel("halt-at-transport");
        other.approve(fenced, 0, "0");
        var transportCalled = new AtomicBoolean();
        when(other.dispatch.send(eq(other.order), eq(fenced), any())).thenAnswer(call -> {
            other.halted.set(true);
            call.<Runnable>getArgument(2).run();
            transportCalled.set(true);
            return DispatchResult.ACKNOWLEDGED;
        });
        assertEquals(Status.PENDING, other.service().cancel(fenced).status());
        assertEquals(Status.PENDING, other.service().cancel(fenced).status());
        assertFalse(transportCalled.get());
        verify(other.dispatch).send(eq(other.order), eq(fenced), any());
    }

    private static final class Fixture {
        private final OrderRepository orders = mock(OrderRepository.class);
        private final OrderCommandValidator validator = mock(OrderCommandValidator.class);
        private final OrderMutationService.Risk risk = mock(OrderMutationService.Risk.class);
        private final OrderMutationService.Dispatcher dispatch = mock(OrderMutationService.Dispatcher.class);
        private final AtomicBoolean halted = new AtomicBoolean();
        private final TestStore store = new TestStore();
        private final InstrumentId instrument = new InstrumentId(UUID.randomUUID());
        private final OrderId id = new OrderId(UUID.randomUUID());
        private final OrderRecord order = new OrderRecord(id, new PlaceOrder("placed", instrument, OrderSide.BUY,
                10, OrderType.LIMIT, OrderProduct.INTRADAY, OrderValidity.DAY, Optional.of(PRICE), Optional.empty(),
                0, OrderVariety.REGULAR), OrderState.OPEN, Optional.of(BROKER_ID), Optional.empty(), NOW.minusSeconds(30),
                NOW.minusSeconds(5), 5);
        private final BrokerOrder broker = new BrokerOrder(BROKER_ID, Optional.empty(), Optional.empty(), instrument,
                TradingReadTypes.Side.BUY, TradingReadTypes.OrderType.LIMIT, TradingReadTypes.Product.INTRADAY,
                TradingReadTypes.Validity.DAY, TradingReadTypes.Variety.REGULAR, TradingReadTypes.OrderStatus.OPEN,
                10, 0, 10, 0, 0, PRICE, BigDecimal.ZERO, BigDecimal.ZERO, NOW.minusSeconds(30), Optional.empty(),
                Optional.of(NOW.minusSeconds(5)));

        Fixture() { when(orders.find(id)).thenReturn(Optional.of(order)); }

        OrderMutationService service() {
            return new OrderMutationService(orders, store, validator, risk, dispatch, halted::get,
                    Clock.fixed(NOW, ZoneOffset.UTC), Duration.ofSeconds(20));
        }

        ModifyOrder modify(String key, long qty, String price) {
            return new ModifyOrder(key, id, OrderType.LIMIT, qty, Optional.of(new BigDecimal(price)), Optional.empty(),
                    0, OrderValidity.DAY);
        }

        CancelOrder cancel(String key) { return new CancelOrder(key, id); }

        Approval approval(OrderCommand command, long remaining, String notional) {
            return new Approval(UUID.randomUUID(), command, order.version(), broker, NOW.minusSeconds(2),
                    NOW.plusSeconds(5), remaining, new BigDecimal(notional));
        }

        void approve(OrderCommand command, long remaining, String notional) {
            when(risk.approve(order, command)).thenReturn(Optional.of(approval(command, remaining, notional)));
        }
    }

    private static final class TestStore implements OrderMutationStore {
        private final Map<String, Attempt> values = new HashMap<>();
        private Runnable afterCommit = () -> {};

        @Override public Optional<Attempt> find(String key) { return Optional.ofNullable(values.get(key)); }

        @Override public Claim claim(OrderRecord expected, Attempt proposed, Runnable recheck) {
            var current = values.get(proposed.key());
            if (current != null) return new Claim(current, false);
            if (values.values().stream().anyMatch(a -> a.orderId().equals(expected.id()) && a.status() == Status.PENDING))
                throw new OrderCommandValidationException("ORDER_MUTATION_PENDING");
            recheck.run();
            recheck.run();
            values.put(proposed.key(), proposed);
            afterCommit.run();
            return new Claim(proposed, true);
        }

        @Override public boolean closeWithoutChange(Attempt expected, Status terminal, Instant now) {
            return values.replace(expected.key(), expected, new Attempt(expected.command(), expected.orderId(),
                    expected.orderVersion(), expected.brokerOrderId(), expected.approvalId(), expected.claimedAt(), terminal));
        }

        @Override public boolean reconcile(Attempt expected, OrderRecord before, OrderRecord after, Status terminal,
                                           ReconciliationDecision decision, List<BrokerTrade> fills) {
            throw new AssertionError("Reconciliation must be explicit");
        }
    }
}
