package com.kitehybrid.platform.order.application;

import com.kitehybrid.platform.broker.domain.read.BrokerOrder;
import com.kitehybrid.platform.broker.domain.read.BrokerTrade;
import com.kitehybrid.platform.broker.domain.read.TradingReadTypes;
import com.kitehybrid.platform.broker.domain.read.TradingReadTypes.OrderStatus;
import com.kitehybrid.platform.order.application.OrderMutationReconciler.Observation;
import com.kitehybrid.platform.order.application.OrderMutationStore.Attempt;
import com.kitehybrid.platform.order.application.OrderMutationStore.Status;
import com.kitehybrid.platform.order.domain.OrderRecord;
import com.kitehybrid.platform.order.domain.OrderState;
import com.kitehybrid.platform.order.domain.command.CancelOrder;
import com.kitehybrid.platform.order.domain.command.ModifyOrder;
import com.kitehybrid.platform.order.domain.command.OrderCommand;
import com.kitehybrid.platform.order.domain.command.OrderProduct;
import com.kitehybrid.platform.order.domain.command.OrderSide;
import com.kitehybrid.platform.order.domain.command.OrderType;
import com.kitehybrid.platform.order.domain.command.OrderValidity;
import com.kitehybrid.platform.order.domain.command.OrderVariety;
import com.kitehybrid.platform.order.domain.command.PlaceOrder;
import com.kitehybrid.platform.reconciliation.domain.ReconciliationDecision;
import com.kitehybrid.platform.reconciliation.domain.ReconciliationOutcome;
import com.kitehybrid.platform.shared.domain.BrokerCorrelationId;
import com.kitehybrid.platform.shared.domain.Identifiers.InstrumentId;
import com.kitehybrid.platform.shared.domain.Identifiers.OrderId;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.anyList;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class OrderMutationReconcilerTest {
    private static final Instant NOW = Instant.parse("2026-12-17T04:10:00Z");
    private static final Instant CLAIM = NOW.minusSeconds(10);
    private static final Instant OPENED = CLAIM.minusSeconds(30);
    private static final Instant UPDATED = CLAIM.plusSeconds(2);
    private static final Instant OBSERVED = NOW.minusSeconds(1);
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
    private static final OrderId ORDER = new OrderId(UUID.fromString("c84f7937-fa83-4d80-940a-ebaf80410ec4"));
    private static final InstrumentId INSTRUMENT = new InstrumentId(UUID.fromString("5fe4d006-f86b-47fa-88ca-a64d25c77528"));
    private static final String BROKER_ORDER = "fixture-broker-order";
    private static final BigDecimal ORIGINAL_PRICE = new BigDecimal("100");
    private static final BigDecimal NEW_PRICE = new BigDecimal("101.25");
    private static final PlaceOrder ORIGINAL = new PlaceOrder("fixture-placement", INSTRUMENT, OrderSide.BUY, 10,
            OrderType.LIMIT, OrderProduct.INTRADAY, OrderValidity.DAY, Optional.of(ORIGINAL_PRICE), Optional.empty(),
            0, OrderVariety.REGULAR);
    private static final OrderRecord BEFORE = new OrderRecord(ORDER, ORIGINAL, OrderState.OPEN,
            Optional.of(BROKER_ORDER), Optional.empty(), OPENED, OPENED, 5);
    private static final CancelOrder CANCEL = new CancelOrder("fixture-cancel", ORDER);
    private static final ModifyOrder MODIFY = new ModifyOrder("fixture-modify", ORDER, OrderType.LIMIT, 12,
            Optional.of(NEW_PRICE), Optional.empty(), 0, OrderValidity.DAY);

    @Test
    void confirmsCancellationWithDeduplicatedPartialFillAndReplaysWithoutAnotherWrite() {
        var fixture = new Fixture(CANCEL);
        var partial = trade("partial", 3, ORIGINAL_PRICE);
        var observed = observation(OrderStatus.CANCELLED, 10, "100.00", 3, List.of(partial, partial));

        var result = fixture.reconciler.reconcile(CANCEL.idempotencyKey(), observed);

        assertEquals(Status.APPLIED, result.status());
        assertSame(result, fixture.reconciler.reconcile(CANCEL.idempotencyKey(), observed));
        var verified = fixture.verifyResolution(Status.APPLIED, List.of(partial));
        assertEquals(OrderState.CANCELLED, verified.state());
        assertSame(ORIGINAL, verified.command());
    }

    @Test
    void aFullFillSupersedesCancellationAndIsRetained() {
        var fixture = new Fixture(CANCEL);
        var fill = trade("full", 10, ORIGINAL_PRICE);

        assertEquals(Status.SUPERSEDED, fixture.reconciler.reconcile(CANCEL.idempotencyKey(),
                observation(OrderStatus.FILLED, 10, "100", 10, List.of(fill))).status());

        var verified = fixture.verifyResolution(Status.SUPERSEDED, List.of(fill));
        assertEquals(OrderState.FILLED, verified.state());
        assertSame(ORIGINAL, verified.command());
    }

    @Test
    void modificationAppliesOnlyObservedReplacementTermsAndKeepsPlacementIdentity() {
        var fixture = new Fixture(MODIFY);

        assertEquals(Status.APPLIED, fixture.reconciler.reconcile(MODIFY.idempotencyKey(),
                observation(OrderStatus.OPEN, 12, "101.250", 0, List.of())).status());

        var verified = fixture.verifyResolution(Status.APPLIED, List.of());
        assertEquals(OrderState.OPEN, verified.state());
        assertEquals(ORIGINAL.idempotencyKey(), verified.command().idempotencyKey());
        assertEquals(ORIGINAL.instrumentId(), verified.command().instrumentId());
        assertEquals(ORIGINAL.product(), verified.command().product());
        assertEquals(ORIGINAL.side(), verified.command().side());
        assertEquals(12, verified.command().quantity());
        assertEquals(NEW_PRICE, verified.command().limitPrice().orElseThrow());
    }

    @ParameterizedTest
    @EnumSource(value = OrderStatus.class, names = {"FILLED", "CANCELLED"})
    void terminalOriginalTermsSupersedeModification(OrderStatus status) {
        var fixture = new Fixture(MODIFY);
        var fills = status == OrderStatus.FILLED ? List.of(trade("full", 10, ORIGINAL_PRICE)) : List.<BrokerTrade>of();

        assertEquals(Status.SUPERSEDED, fixture.reconciler.reconcile(MODIFY.idempotencyKey(),
                observation(status, 10, "100", fills.isEmpty() ? 0 : 10, fills)).status());

        var verified = fixture.verifyResolution(Status.SUPERSEDED, fills);
        assertEquals(OrderState.valueOf(status.name()), verified.state());
        assertSame(ORIGINAL, verified.command());
    }

    @ParameterizedTest
    @EnumSource(value = OrderStatus.class, names = {"MODIFY_PENDING", "MODIFY_VALIDATION_PENDING", "OPEN_PENDING",
            "REJECTED", "CANCEL_PENDING", "UNKNOWN"})
    void unconfirmedStatusCannotApplyEvenWhenReplacementTermsMatch(OrderStatus status) {
        var fixture = new Fixture(MODIFY);
        fixture.assertPending(observation(status, 12, "101.25", 0, List.of()));
    }

    @Test
    void oldOrMismatchedTermsCannotCloseAnOpenMutation() {
        var fixture = new Fixture(MODIFY);
        fixture.assertPending(observation(OrderStatus.OPEN, 10, "100", 0, List.of()));
        fixture.assertPending(observation(OrderStatus.OPEN, 12, "101.26", 0, List.of()));
        var otherType = broker(BROKER_ORDER, OrderStatus.OPEN, TradingReadTypes.OrderType.MARKET, 12, "101.25", 0,
                Optional.of(UPDATED));
        fixture.assertPending(new Observation(otherType, List.of(), OBSERVED));
    }

    @Test
    void missingStaleOrMismatchedObservationStaysPending() {
        var fixture = new Fixture(CANCEL);
        fixture.assertPending(null);
        fixture.assertPending(new Observation(broker(OrderStatus.CANCELLED, 10, "100", 0, Optional.empty()),
                List.of(), OBSERVED));
        fixture.assertPending(new Observation(broker(OrderStatus.CANCELLED, 10, "100", 0, Optional.of(CLAIM)),
                List.of(), OBSERVED));
        fixture.assertPending(new Observation(broker(OrderStatus.CANCELLED, 10, "100", 0, Optional.of(NOW)),
                List.of(), OBSERVED));
        fixture.assertPending(new Observation(broker(OrderStatus.CANCELLED, 10, "100", 0, Optional.of(UPDATED)),
                List.of(), NOW.plusNanos(1)));
        fixture.assertPending(new Observation(broker(OrderStatus.CANCELLED, 10, "100", 0, Optional.of(CLAIM.plusNanos(1))),
                List.of(), NOW.minusSeconds(5)));
        fixture.assertPending(new Observation(broker("other-broker-order", OrderStatus.CANCELLED,
                TradingReadTypes.OrderType.LIMIT, 10, "100", 0, Optional.of(UPDATED)), List.of(), OBSERVED));
        verifyNoInteractions(fixture.orders);
    }

    @Test
    void conflictingDuplicateOrIncompleteFillEvidenceCannotWrite() {
        var fixture = new Fixture(CANCEL);
        fixture.assertPending(observation(OrderStatus.CANCELLED, 10, "100", 3, List.of(trade("same", 2, ORIGINAL_PRICE))));
        fixture.assertPending(observation(OrderStatus.CANCELLED, 10, "100", 3,
                List.of(trade("same", 3, ORIGINAL_PRICE), trade("same", 3, NEW_PRICE))));
        fixture.assertPending(observation(OrderStatus.CANCELLED, 10, "100", 3,
                List.of(trade("wrong-total", 4, ORIGINAL_PRICE))));
        var wrongTrade = new BrokerTrade("wrong-identity", "other-broker-order", Optional.empty(), INSTRUMENT,
                TradingReadTypes.Side.BUY, TradingReadTypes.Product.INTRADAY, 3, ORIGINAL_PRICE, UPDATED, Optional.empty());
        fixture.assertPending(observation(OrderStatus.CANCELLED, 10, "100", 3, List.of(wrongTrade)));
    }

    @Test
    void fillOrExchangeTimestampAfterTheBrokerCancellationCannotSettleTheRemainder() {
        var fixture = new Fixture(CANCEL);
        var broker = broker(OrderStatus.CANCELLED, 10, "100", 3, Optional.of(UPDATED));
        var later = UPDATED.plusSeconds(1);
        var laterFill = new BrokerTrade("late-fill", BROKER_ORDER, Optional.empty(), INSTRUMENT,
                TradingReadTypes.Side.BUY, TradingReadTypes.Product.INTRADAY, 3, ORIGINAL_PRICE, later, Optional.empty());
        var laterExchangeTime = new BrokerTrade("late-exchange", BROKER_ORDER, Optional.empty(), INSTRUMENT,
                TradingReadTypes.Side.BUY, TradingReadTypes.Product.INTRADAY, 3, ORIGINAL_PRICE, UPDATED, Optional.of(later));

        fixture.assertPending(new Observation(broker, List.of(laterFill), OBSERVED));
        fixture.assertPending(new Observation(broker, List.of(laterExchangeTime), OBSERVED));
        assertEquals(Status.APPLIED, fixture.reconciler.reconcile(CANCEL.idempotencyKey(),
                new Observation(broker, List.of(trade("bounded", 3, ORIGINAL_PRICE)), OBSERVED)).status());
    }

    @Test
    void contradictoryOpenOrTerminalQuantitiesCannotResolve() {
        var open = broker(OrderStatus.OPEN, 12, "101.25", 0, Optional.of(UPDATED));
        new Fixture(MODIFY).assertPending(new Observation(withQuantities(open, 11, 0), List.of(), OBSERVED));

        var cancelled = broker(OrderStatus.CANCELLED, 10, "100", 3, Optional.of(UPDATED));
        var cancel = new Fixture(CANCEL);
        cancel.assertPending(new Observation(withQuantities(cancelled, 0, 6), List.of(trade("partial", 3, ORIGINAL_PRICE)), OBSERVED));
        var filled = broker(OrderStatus.FILLED, 10, "100", 10, Optional.of(UPDATED));
        cancel.assertPending(new Observation(withQuantities(filled, 0, 1), List.of(trade("full", 10, ORIGINAL_PRICE)), OBSERVED));
    }

    @Test
    void missingBrokerCorrelationDoesNotMatchAnOrderWithOne() {
        var fixture = new Fixture(CANCEL);
        var withCorrelation = new OrderRecord(ORDER, ORIGINAL, OrderState.OPEN, Optional.of(BROKER_ORDER),
                Optional.of(new BrokerCorrelationId("fixturecorrelation01")), Optional.empty(), OPENED, OPENED, BEFORE.version());
        when(fixture.orders.find(ORDER)).thenReturn(Optional.of(withCorrelation));

        fixture.assertPending(observation(OrderStatus.CANCELLED, 10, "100", 0, List.of()));
    }

    @Test
    void changedOrderVersionStaysPendingAndAConcurrentCasFailureIsBounded() {
        var fixture = new Fixture(CANCEL);
        var observed = observation(OrderStatus.CANCELLED, 10, "100", 0, List.of());
        when(fixture.orders.find(ORDER)).thenReturn(Optional.of(BEFORE.transitionTo(OrderState.OPEN, CLAIM)));
        fixture.assertPending(observed);

        when(fixture.orders.find(ORDER)).thenReturn(Optional.of(BEFORE));
        doReturn(false).when(fixture.store).reconcile(eq(fixture.pending), eq(BEFORE), any(), eq(Status.APPLIED), any(), anyList());
        assertEquals("ORDER_MUTATION_RECONCILIATION_STALE", assertThrows(IllegalStateException.class,
                () -> fixture.reconciler.reconcile(CANCEL.idempotencyKey(), observed)).getMessage());
        assertSame(fixture.pending, fixture.saved.get());
    }

    private static Observation observation(OrderStatus status, long quantity, String price, long filled, List<BrokerTrade> trades) {
        return new Observation(broker(status, quantity, price, filled, Optional.of(UPDATED)), trades, OBSERVED);
    }

    private static BrokerOrder broker(OrderStatus status, long quantity, String price, long filled,
                                      Optional<Instant> updatedAt) {
        return broker(BROKER_ORDER, status, TradingReadTypes.OrderType.LIMIT, quantity, price, filled, updatedAt);
    }

    private static BrokerOrder broker(String id, OrderStatus status, TradingReadTypes.OrderType type, long quantity,
                                      String price, long filled, Optional<Instant> updatedAt) {
        long remaining = status == OrderStatus.CANCELLED ? 0 : quantity - filled;
        long cancelled = status == OrderStatus.CANCELLED ? quantity - filled : 0;
        return new BrokerOrder(id, Optional.empty(), Optional.empty(), INSTRUMENT, TradingReadTypes.Side.BUY,
                type, TradingReadTypes.Product.INTRADAY, TradingReadTypes.Validity.DAY, TradingReadTypes.Variety.REGULAR,
                status, quantity, filled, remaining, cancelled, 0, new BigDecimal(price), BigDecimal.ZERO,
                filled > 0 ? ORIGINAL_PRICE : BigDecimal.ZERO, OPENED, Optional.empty(), updatedAt);
    }

    private static BrokerTrade trade(String id, long quantity, BigDecimal price) {
        return new BrokerTrade(id, BROKER_ORDER, Optional.empty(), INSTRUMENT, TradingReadTypes.Side.BUY,
                TradingReadTypes.Product.INTRADAY, quantity, price, UPDATED, Optional.empty());
    }

    private static BrokerOrder withQuantities(BrokerOrder order, long pending, long cancelled) {
        return new BrokerOrder(order.brokerOrderId(), order.exchangeOrderId(), order.parentOrderId(), order.instrumentId(),
                order.side(), order.orderType(), order.product(), order.validity(), order.variety(), order.status(),
                order.quantity(), order.filledQuantity(), pending, cancelled, order.disclosedQuantity(), order.price(),
                order.triggerPrice(), order.averagePrice(), order.orderedAt(), order.exchangeTimestamp(),
                order.correlationId(), order.exchangeUpdatedAt());
    }

    private static final class Fixture {
        final OrderRepository orders = mock(OrderRepository.class);
        final OrderMutationStore store = mock(OrderMutationStore.class);
        final OrderMutationReconciler reconciler = new OrderMutationReconciler(orders, store, CLOCK, Duration.ofSeconds(5));
        final Attempt pending;
        final AtomicReference<Attempt> saved;

        Fixture(OrderCommand command) {
            pending = new Attempt(command, ORDER, BEFORE.version(), BROKER_ORDER, UUID.randomUUID(), CLAIM, Status.PENDING);
            saved = new AtomicReference<>(pending);
            when(orders.find(ORDER)).thenReturn(Optional.of(BEFORE));
            when(store.find(pending.key())).thenAnswer(call -> Optional.of(saved.get()));
            when(store.reconcile(eq(pending), eq(BEFORE), any(), any(), any(), anyList())).thenAnswer(call -> {
                saved.set(new Attempt(command, ORDER, pending.orderVersion(), BROKER_ORDER, pending.approvalId(), CLAIM,
                        call.getArgument(3)));
                return true;
            });
        }

        void assertPending(Observation evidence) {
            assertSame(pending, reconciler.reconcile(pending.key(), evidence));
            verify(store, never()).reconcile(any(), any(), any(), any(), any(), anyList());
        }

        OrderRecord verifyResolution(Status status, List<BrokerTrade> fills) {
            var next = ArgumentCaptor.forClass(OrderRecord.class);
            var audit = ArgumentCaptor.forClass(ReconciliationDecision.class);
            verify(store).reconcile(eq(pending), eq(BEFORE), next.capture(), eq(status), audit.capture(), eq(fills));
            var verified = next.getValue();
            assertEquals(BEFORE.version() + 1, verified.version());
            assertEquals(BEFORE.brokerOrderId(), verified.brokerOrderId());
            assertEquals(OBSERVED, verified.updatedAt());
            var outcome = switch (verified.state()) {
                case CANCELLED -> ReconciliationOutcome.BROKER_CANCELLED;
                case FILLED -> ReconciliationOutcome.FILLED;
                default -> ReconciliationOutcome.ADVANCED;
            };
            assertEquals(outcome, audit.getValue().outcome());
            assertEquals(BEFORE.version(), audit.getValue().localVersion());
            verify(orders, never()).compareAndSet(any(), any());
            return verified;
        }
    }
}
