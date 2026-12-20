package com.kitehybrid.platform.reconciliation;

import com.kitehybrid.platform.broker.application.read.*;
import com.kitehybrid.platform.broker.domain.read.*;
import com.kitehybrid.platform.order.application.OrderRepository;
import com.kitehybrid.platform.order.domain.*;
import com.kitehybrid.platform.order.domain.command.*;
import com.kitehybrid.platform.reconciliation.application.*;
import com.kitehybrid.platform.reconciliation.domain.*;
import com.kitehybrid.platform.shared.domain.Identifiers.*;
import com.kitehybrid.platform.shared.domain.BrokerCorrelationId;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import static com.kitehybrid.platform.broker.domain.read.TradingReadTypes.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class OrderReconciliationServiceTest {
    private static final Instant NOW = Instant.parse("2026-09-21T05:00:00Z");
    private static final InstrumentId INSTRUMENT = new InstrumentId(UUID.randomUUID());
    private static final Instant CANDIDATE_CREATED = NOW.minusSeconds(30);
    private static final Instant CANDIDATE_SUBMITTED = NOW.minusSeconds(20);
    private static final Instant BROKER_ORDERED = NOW.minusSeconds(15);
    private static final Instant EXCHANGE_UPDATED = NOW.minusSeconds(2);
    private static final String CANDIDATE_BROKER_ID = "candidate-broker-1";
    private static final BigDecimal CANDIDATE_LIMIT = new BigDecimal("100");

    @Test void knownBrokerOrderAdvancesAndReconciliationHasNoExecutionDependency() {
        var local = order(OrderState.SUBMITTING, Optional.of("broker-1"));
        var repo = new Repo(local); var store = new Store(repo);
        var broker = broker(OrderStatus.OPEN, 0);
        var service = new OrderReconciliationService(repo, () -> List.of(broker), List::of, store,
                Clock.fixed(NOW, ZoneOffset.UTC), new SimpleMeterRegistry());
        var result = service.reconcile(local.id());
        assertEquals(ReconciliationOutcome.ADVANCED, result.outcome());
        assertEquals(OrderState.SUBMITTED, result.stateAfter().orElseThrow());
        assertEquals(1, store.calls);
    }

    @Test void ambiguousWithoutPersistedBrokerIdentityNeverGuesses() {
        var local = order(OrderState.SUBMITTING, Optional.empty());
        var store = new Store();
        var service = new OrderReconciliationService(new Repo(local), () -> List.of(broker(OrderStatus.OPEN, 0)),
                List::of, store, Clock.fixed(NOW, ZoneOffset.UTC), new SimpleMeterRegistry());
        assertEquals(ReconciliationOutcome.AMBIGUOUS, service.reconcile(local.id()).outcome());
        assertEquals(0, store.stateChanges);
    }

    @Test void duplicateTradesArePassedToDurableStoreForDatabaseDeduplication() {
        var local = order(OrderState.SUBMITTED, Optional.of("broker-1"));
        var trade = new BrokerTrade("trade-1", "broker-1", Optional.empty(), INSTRUMENT, Side.BUY,
                Product.DELIVERY, 1, BigDecimal.TEN, NOW, Optional.of(NOW));
        var store = new Store();
        var service = new OrderReconciliationService(new Repo(local), () -> List.of(broker(OrderStatus.FILLED, 1)),
                () -> List.of(trade, trade), store, Clock.fixed(NOW, ZoneOffset.UTC), new SimpleMeterRegistry());
        assertEquals(ReconciliationOutcome.FILLED, service.reconcile(local.id()).outcome());
        assertEquals(2, store.lastTrades);
    }

    @Test void correlationMatchAttachesBrokerIdentityWithoutResubmission() {
        var correlation = BrokerCorrelationId.generate();
        var base = order(OrderState.SUBMITTING, Optional.empty());
        var local = new OrderRecord(base.id(), base.command(), OrderState.SUBMITTING, Optional.empty(),
                Optional.of(correlation), Optional.empty(), NOW, NOW, 1);
        var observed = new BrokerOrder("broker-correlated", Optional.empty(), Optional.empty(), INSTRUMENT, Side.BUY,
                TradingReadTypes.OrderType.MARKET, Product.DELIVERY, Validity.DAY, Variety.REGULAR, OrderStatus.OPEN,
                1, 0, 1, 0, 0, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, NOW, Optional.of(NOW),
                Optional.of(correlation), Optional.of(NOW));
        var repo = new Repo(local); var store = new Store(repo);
        var service = new OrderReconciliationService(repo, () -> List.of(observed), List::of, store,
                Clock.fixed(NOW, ZoneOffset.UTC), new SimpleMeterRegistry());
        var decision = service.reconcile(local.id());
        assertEquals(ReconciliationReason.CORRELATION_RECOVERED, decision.reason());
        assertEquals(Optional.of("broker-correlated"), repo.find(local.id()).orElseThrow().brokerOrderId());
    }

    @Test void multipleCorrelationMatchesAndCharacteristicMismatchFailClosed() {
        var correlation = BrokerCorrelationId.generate(); var base = order(OrderState.SUBMITTING, Optional.empty());
        var local = new OrderRecord(base.id(), base.command(), base.state(), Optional.empty(), Optional.of(correlation),
                Optional.empty(), NOW, NOW, 1);
        var first = new BrokerOrder("broker-a", Optional.empty(), Optional.empty(), INSTRUMENT, Side.BUY,
                TradingReadTypes.OrderType.MARKET, Product.DELIVERY, Validity.DAY, Variety.REGULAR, OrderStatus.OPEN,
                1, 0, 1, 0, 0, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, NOW, Optional.of(NOW), Optional.of(correlation), Optional.of(NOW));
        var repo = new Repo(local); var store = new Store(repo);
        var multiple = new OrderReconciliationService(repo, () -> List.of(first, first), List::of, store,
                Clock.fixed(NOW, ZoneOffset.UTC), new SimpleMeterRegistry());
        assertEquals(ReconciliationOutcome.CONFLICT, multiple.reconcile(local.id()).outcome());
        var wrong = new BrokerOrder("broker-b", Optional.empty(), Optional.empty(), new InstrumentId(UUID.randomUUID()), Side.BUY,
                TradingReadTypes.OrderType.MARKET, Product.DELIVERY, Validity.DAY, Variety.REGULAR, OrderStatus.OPEN,
                1, 0, 1, 0, 0, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, NOW, Optional.of(NOW), Optional.of(correlation), Optional.of(NOW));
        var mismatch = new OrderReconciliationService(new Repo(local), () -> List.of(wrong), List::of, new Store(),
                Clock.fixed(NOW, ZoneOffset.UTC), new SimpleMeterRegistry());
        assertEquals(ReconciliationOutcome.CONFLICT, mismatch.reconcile(local.id()).outcome());
    }

    @Test void completedOrderCanBeRecoveredFromSubmitting() {
        var local = order(OrderState.SUBMITTING, Optional.of("broker-1"));
        var service = new OrderReconciliationService(new Repo(local), () -> List.of(broker(OrderStatus.FILLED, 1)),
                List::of, new Store(), Clock.fixed(NOW, ZoneOffset.UTC), new SimpleMeterRegistry());
        assertEquals(ReconciliationOutcome.FILLED, service.reconcile(local.id()).outcome());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void operatorCannotSettleAnIntradayLimitFromIncompleteTradeEvidence(boolean duplicatePartialFill) {
        var local = limitCandidate(OrderSide.BUY, true);
        var broker = filledObservation(local, Optional.of(EXCHANGE_UPDATED));
        var partial = fill("trade-partial", local, 1, CANDIDATE_LIMIT, BROKER_ORDERED, Optional.empty());
        var observed = duplicatePartialFill ? List.of(partial, partial) : List.<BrokerTrade>of();
        var fixture = new ScopedRecovery(local);
        var service = fixture.service(broker, () -> observed, Clock.fixed(NOW, ZoneOffset.UTC));

        var result = service.reconcileForOperator(local.id());

        assertEquals(ReconciliationOutcome.CONFLICT, result.outcome());
        assertEquals(ReconciliationReason.INVALID_FILL_QUANTITY, result.reason());
        assertEquals(local, fixture.saved());
        assertEquals(0, fixture.store.lastTrades);
    }

    @Test
    void operatorReconcilesAnIntradayLimitPartialFillAndOnlyCancelsTheUnfilledRemainder() {
        var local = limitCandidate(OrderSide.BUY, true);
        var partial = fill("trade-partial", local, 1, CANDIDATE_LIMIT, BROKER_ORDERED, Optional.empty());
        var repo = new Repo(local);
        var store = new Store(repo);
        var broker = new AtomicReference<>(limitObservation(local, OrderStatus.PARTIALLY_FILLED, 1, 1, 0,
                BROKER_ORDERED, Optional.empty(), Optional.of(NOW.minusSeconds(12))));
        var service = new OrderReconciliationService(repo, () -> List.of(broker.get()),
                () -> List.of(partial, partial), store, Clock.fixed(NOW, ZoneOffset.UTC), new SimpleMeterRegistry());

        var first = service.reconcileForOperator(local.id());
        assertEquals(ReconciliationOutcome.PARTIALLY_FILLED, first.outcome());
        assertEquals(OrderState.PARTIALLY_FILLED, repo.find(local.id()).orElseThrow().state());
        assertEquals(1, store.lastTrades);

        assertEquals(ReconciliationOutcome.IN_SYNC, service.reconcileForOperator(local.id()).outcome());
        assertEquals(1, store.stateChanges);
        assertEquals(1, store.lastTrades);

        broker.set(limitObservation(local, OrderStatus.CANCELLED, 1, 0, 1,
                BROKER_ORDERED, Optional.empty(), Optional.of(EXCHANGE_UPDATED)));
        assertEquals(ReconciliationOutcome.BROKER_CANCELLED, service.reconcileForOperator(local.id()).outcome());
        assertEquals(OrderState.CANCELLED, repo.find(local.id()).orElseThrow().state());
        assertEquals(2, store.stateChanges);
        assertEquals(1, store.lastTrades);
    }

    @Test
    void operatorNeedsRecentExchangeUpdateToRecoverAnUnattachedBrokerOrder() {
        var local = limitCandidate(OrderSide.BUY, false);
        var fixture = new ScopedRecovery(local);
        var broker = limitObservation(local, OrderStatus.OPEN, 0, 2, 0, BROKER_ORDERED,
                Optional.empty(), Optional.of(NOW.minusSeconds(12)));
        var service = fixture.service(broker, List::of, Clock.fixed(NOW, ZoneOffset.UTC));

        var result = service.reconcileForOperator(local.id());

        assertEquals(ReconciliationReason.ORDER_OBSERVATION_TIME_INVALID, result.reason());
        assertEquals(local, fixture.saved());
        assertEquals(0, fixture.store.lastTrades);
    }

    @Test void conflictingDuplicateFillsFailClosed() {
        var local = order(OrderState.SUBMITTED, Optional.of("broker-1"));
        var first = new BrokerTrade("t", "broker-1", Optional.empty(), INSTRUMENT, Side.BUY,
                Product.DELIVERY, 1, BigDecimal.TEN, NOW, Optional.empty());
        var other = new BrokerTrade("t", "broker-1", Optional.empty(), INSTRUMENT, Side.BUY,
                Product.DELIVERY, 1, BigDecimal.ONE, NOW, Optional.empty());
        var service = new OrderReconciliationService(new Repo(local), () -> List.of(broker(OrderStatus.FILLED, 1)),
                () -> List.of(first, other), new Store(), Clock.fixed(NOW, ZoneOffset.UTC), new SimpleMeterRegistry());
        assertEquals(ReconciliationOutcome.CONFLICT, service.reconcile(local.id()).outcome());
    }

    @Test void cancelledOrderWithPartialFillStaysCancelled() {
        var base = order(OrderState.OPEN, Optional.of("broker-1"));
        var c = base.command();
        var local = new OrderRecord(base.id(), new PlaceOrder(c.idempotencyKey(), INSTRUMENT, c.side(), 2,
                c.orderType(), c.product(), c.validity(), c.limitPrice(), c.triggerPrice(), 0, c.variety()),
                base.state(), base.brokerOrderId(), base.failureCategory(), NOW, NOW, 1);
        var observed = new BrokerOrder("broker-1", Optional.empty(), Optional.empty(), INSTRUMENT, Side.BUY,
                TradingReadTypes.OrderType.MARKET, Product.DELIVERY, Validity.DAY, Variety.REGULAR, OrderStatus.CANCELLED,
                2, 1, 0, 1, 0, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.TEN, NOW, Optional.empty(), Optional.empty());
        var trade = new BrokerTrade("t", "broker-1", Optional.empty(), INSTRUMENT, Side.BUY,
                Product.DELIVERY, 1, BigDecimal.TEN, NOW, Optional.empty());
        var service = new OrderReconciliationService(new Repo(local), () -> List.of(observed), () -> List.of(trade),
                new Store(), Clock.fixed(NOW, ZoneOffset.UTC), new SimpleMeterRegistry());
        assertEquals(Optional.of(OrderState.CANCELLED), service.reconcile(local.id()).stateAfter());
    }

    @Test void fillAggregationCannotOverflowAndAdvanceAnOrder() {
        var local = order(OrderState.SUBMITTED, Optional.of("broker-1"));
        var first = new BrokerTrade("one", "broker-1", Optional.empty(), INSTRUMENT, Side.BUY,
                Product.DELIVERY, Long.MAX_VALUE, BigDecimal.TEN, NOW, Optional.empty());
        var second = new BrokerTrade("two", "broker-1", Optional.empty(), INSTRUMENT, Side.BUY,
                Product.DELIVERY, Long.MAX_VALUE, BigDecimal.TEN, NOW, Optional.empty());
        var store = new Store();
        var service = new OrderReconciliationService(new Repo(local), () -> List.of(broker(OrderStatus.OPEN, 0)),
                () -> List.of(first, second), store, Clock.fixed(NOW, ZoneOffset.UTC), new SimpleMeterRegistry());
        assertEquals(ReconciliationReason.INVALID_FILL_QUANTITY, service.reconcile(local.id()).reason());
        assertEquals(0, store.lastTrades);
        assertEquals(0, store.stateChanges);
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings={"matching","wrong-order-product","wrong-trade-product"})
    void misReconciliationRequiresExactProductForOrdersAndTrades(String change) {
        var base=order(OrderState.SUBMITTED,Optional.of("broker-1"));var c=base.command();
        var local=new OrderRecord(base.id(),new PlaceOrder(c.idempotencyKey(),INSTRUMENT,c.side(),1,c.orderType(),
                OrderProduct.INTRADAY,c.validity(),c.limitPrice(),c.triggerPrice(),0,c.variety()),base.state(),base.brokerOrderId(),
                base.failureCategory(),NOW,NOW,1);
        var observed=new BrokerOrder("broker-1",Optional.empty(),Optional.empty(),INSTRUMENT,Side.BUY,
                TradingReadTypes.OrderType.MARKET,change.equals("wrong-order-product")?Product.DELIVERY:Product.INTRADAY,
                Validity.DAY,Variety.REGULAR,OrderStatus.FILLED,1,1,0,0,0,BigDecimal.ZERO,BigDecimal.ZERO,BigDecimal.TEN,NOW,Optional.of(NOW),Optional.of(NOW));
        var fill=new BrokerTrade("trade-1","broker-1",Optional.empty(),INSTRUMENT,Side.BUY,
                change.equals("wrong-trade-product")?Product.DELIVERY:Product.INTRADAY,1,BigDecimal.TEN,NOW,Optional.of(NOW));
        var service=new OrderReconciliationService(new Repo(local),()->List.of(observed),()->List.of(fill),new Store(),
                Clock.fixed(NOW,ZoneOffset.UTC),new SimpleMeterRegistry());
        assertEquals(change.equals("matching")?ReconciliationOutcome.FILLED:ReconciliationOutcome.CONFLICT,service.reconcile(local.id()).outcome());
    }

    @Test
    void scopedRecoveryAttachesFreshCorrelatedOpenOrderAndFencesBothSidesOfRead() {
        var local = limitCandidate(OrderSide.BUY, false);
        var broker = limitObservation(local, OrderStatus.OPEN, 0, 2, 0, BROKER_ORDERED,
                Optional.of(BROKER_ORDERED), Optional.of(EXCHANGE_UPDATED));
        var fixture = new ScopedRecovery(local);
        var fenced = new ArrayList<OrderRecord>();
        var service = fixture.service(broker, List::of, Clock.fixed(NOW, ZoneOffset.UTC));

        var decision = service.reconcile(local.id(), fenced::add);

        assertEquals(ReconciliationOutcome.ADVANCED, decision.outcome());
        assertEquals(ReconciliationReason.VERIFIED_CORRELATION_RECOVERED, decision.reason());
        assertEquals(Optional.of(OrderState.SUBMITTED), decision.stateAfter());
        assertEquals(Optional.of(CANDIDATE_BROKER_ID), fixture.saved().brokerOrderId());
        assertEquals(local.version() + 1, fixture.saved().version());
        assertEquals(List.of(local, local), fenced);
        assertEquals(1, fixture.store.calls);
    }

    @Test
    void scopedFollowUpAllowsAStillFreshExchangeUpdateBeforeTheLocalAttachment() {
        var local = limitCandidate(OrderSide.BUY, true);
        assertTrue(EXCHANGE_UPDATED.isBefore(local.updatedAt()));
        var broker = limitObservation(local, OrderStatus.OPEN, 0, 2, 0, BROKER_ORDERED,
                Optional.of(BROKER_ORDERED), Optional.of(EXCHANGE_UPDATED));
        var fixture = new ScopedRecovery(local);

        var decision = fixture.reconcile(broker, List.of());

        assertEquals(ReconciliationReason.STATE_ADVANCED, decision.reason());
        assertEquals(OrderState.OPEN, fixture.saved().state());
        assertEquals(local.brokerOrderId(), fixture.saved().brokerOrderId());
    }

    @ParameterizedTest
    @EnumSource(value = OrderStatus.class, names = {"RECEIVED", "VALIDATION_PENDING", "OPEN_PENDING"})
    void scopedPendingStatusAttachesWithoutPromotingAnAttachedOrderToOpen(OrderStatus status) {
        var local = limitCandidate(OrderSide.BUY, false);
        var broker = limitObservation(local, status, 0, 2, 0, BROKER_ORDERED,
                Optional.of(BROKER_ORDERED), Optional.of(EXCHANGE_UPDATED));
        var fixture = new ScopedRecovery(local);

        assertEquals(ReconciliationReason.VERIFIED_CORRELATION_RECOVERED, fixture.reconcile(broker, List.of()).reason());
        var submitted = fixture.saved();
        assertEquals(OrderState.SUBMITTED, submitted.state());
        assertEquals(ReconciliationOutcome.IN_SYNC, fixture.reconcile(broker, List.of()).outcome());
        assertEquals(submitted, fixture.saved());
    }

    @Test
    void scopedUnknownOrderStatusDoesNotPersistOtherwiseMatchingFillEvidence() {
        var local = limitCandidate(OrderSide.BUY, false);
        var broker = limitObservation(local, OrderStatus.MODIFY_PENDING, 1, 1, 0, BROKER_ORDERED,
                Optional.of(BROKER_ORDERED), Optional.of(EXCHANGE_UPDATED));
        var observedFill = fill("trade-before-modify", local, 1, CANDIDATE_LIMIT, BROKER_ORDERED, Optional.empty());
        var fixture = new ScopedRecovery(local);

        var decision = fixture.reconcile(broker, List.of(observedFill));

        assertEquals(ReconciliationOutcome.AMBIGUOUS, decision.outcome());
        assertEquals(ReconciliationReason.UNKNOWN_BROKER_STATUS, decision.reason());
        assertEquals(local, fixture.saved());
        assertEquals(0, fixture.store.lastTrades);
    }

    @ParameterizedTest
    @EnumSource(OrderSide.class)
    void scopedRecoveryAcceptsOnlyTheUniqueQuantityAndLimitSidePrices(OrderSide side) {
        var local = limitCandidate(side, false);
        var broker = filledObservation(local, Optional.of(EXCHANGE_UPDATED));
        var improved = side == OrderSide.BUY ? CANDIDATE_LIMIT.subtract(BigDecimal.ONE)
                : CANDIDATE_LIMIT.add(BigDecimal.ONE);
        var first = fill("first", local, 1, CANDIDATE_LIMIT, BROKER_ORDERED, Optional.of(BROKER_ORDERED));
        var second = fill("second", local, 1, improved, EXCHANGE_UPDATED, Optional.of(EXCHANGE_UPDATED));
        var fixture = new ScopedRecovery(local);

        var decision = fixture.reconcile(broker, List.of(first, first, second));

        assertEquals(ReconciliationOutcome.FILLED, decision.outcome());
        assertEquals(ReconciliationReason.CORRELATION_RECOVERED, decision.reason());
        assertEquals(OrderState.FILLED, fixture.saved().state());
        assertEquals(Optional.of(CANDIDATE_BROKER_ID), fixture.saved().brokerOrderId());
        assertEquals(2, fixture.store.lastTrades);
    }

    private enum OrderTimeFault { MISSING_UPDATE, STALE_UPDATE_AT_BOUNDARY, PREDATES_SUBMISSION, FUTURE_ORDER,
        FUTURE_UPDATE, BEFORE_ORDER, FOREIGN_EXCHANGE_TIME }

    @ParameterizedTest
    @EnumSource(OrderTimeFault.class)
    void scopedRecoveryRejectsInvalidOrderTimesWithoutAttaching(OrderTimeFault fault) {
        var local = limitCandidate(OrderSide.BUY, false);
        var ordered = switch (fault) {
            case PREDATES_SUBMISSION -> CANDIDATE_SUBMITTED.minusNanos(1);
            case FUTURE_ORDER -> NOW.plusNanos(1);
            default -> BROKER_ORDERED;
        };
        var exchangeUpdated = switch (fault) {
            case MISSING_UPDATE -> Optional.<Instant>empty();
            case STALE_UPDATE_AT_BOUNDARY -> Optional.of(NOW.minusSeconds(10));
            case FUTURE_ORDER, FUTURE_UPDATE -> Optional.of(NOW.plusNanos(1));
            case BEFORE_ORDER -> Optional.of(BROKER_ORDERED.minusNanos(1));
            default -> Optional.of(EXCHANGE_UPDATED);
        };
        var exchangeTime = fault == OrderTimeFault.FOREIGN_EXCHANGE_TIME
                ? Optional.of(EXCHANGE_UPDATED.plusNanos(1)) : Optional.<Instant>empty();
        var broker = limitObservation(local, OrderStatus.OPEN, 0, 2, 0, ordered, exchangeTime, exchangeUpdated);

        assertScopedConflict(local, broker, List.of(), ReconciliationReason.ORDER_OBSERVATION_TIME_INVALID);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void scopedCorrelationAppliesTimestampPrecisionIndependently(boolean wholeSecondUpdate) {
        var base = limitCandidate(OrderSide.BUY, false);
        var second = NOW.minusSeconds(4);
        var local = new OrderRecord(base.id(), base.command(), base.state(), base.brokerOrderId(),
                base.brokerCorrelationId(), base.failureCategory(), base.createdAt(), second.plusMillis(800), base.version());
        var exchangeUpdatedAt = wholeSecondUpdate ? second : second.plusMillis(500);
        var broker = limitObservation(local, OrderStatus.OPEN, 0, 2, 0, second, Optional.empty(),
                Optional.of(exchangeUpdatedAt));

        if (wholeSecondUpdate) {
            var fixture = new ScopedRecovery(local);
            assertEquals(ReconciliationReason.VERIFIED_CORRELATION_RECOVERED, fixture.reconcile(broker, List.of()).reason());
            assertEquals(OrderState.SUBMITTED, fixture.saved().state());
        } else {
            assertScopedConflict(local, broker, List.of(), ReconciliationReason.ORDER_OBSERVATION_TIME_INVALID);
        }
    }

    @ParameterizedTest
    @ValueSource(longs = {9_999_999_999L, 10_000_000_000L})
    void scopedRecoveryRequiresTheWholeReadToFinishInsideTenSeconds(long elapsedNanos) {
        var local = limitCandidate(OrderSide.BUY, false);
        var fixture = new ScopedRecovery(local);
        var readTime = new AtomicReference<>(NOW);
        var clock = mock(Clock.class);
        when(clock.instant()).thenAnswer(ignored -> readTime.get());
        var broker = limitObservation(local, OrderStatus.OPEN, 0, 2, 0, BROKER_ORDERED,
                Optional.of(BROKER_ORDERED), Optional.of(NOW.plusSeconds(9)));
        var service = new OrderReconciliationService(fixture.repo, () -> {
            readTime.set(NOW.plusNanos(elapsedNanos));
            return List.of(broker);
        }, List::of, fixture.store, clock, new SimpleMeterRegistry());

        var decision = service.reconcile(local.id(), ignored -> {});

        if (elapsedNanos == 10_000_000_000L) {
            assertEquals(ReconciliationOutcome.CONFLICT, decision.outcome());
            assertEquals(ReconciliationReason.ORDER_OBSERVATION_TIME_INVALID, decision.reason());
            assertEquals(local, fixture.saved());
        } else {
            assertEquals(ReconciliationReason.VERIFIED_CORRELATION_RECOVERED, decision.reason());
            assertEquals(OrderState.SUBMITTED, fixture.saved().state());
        }
    }

    @Test
    void exchangeUpdateCannotComeFromAfterTheOrderReadEvenIfTradesTakeLonger() {
        var local = limitCandidate(OrderSide.BUY, false);
        var fixture = new ScopedRecovery(local);
        var readTime = new AtomicReference<>(NOW);
        var clock = mock(Clock.class);
        when(clock.instant()).thenAnswer(ignored -> readTime.get());
        var broker = limitObservation(local, OrderStatus.OPEN, 0, 2, 0, BROKER_ORDERED,
                Optional.of(BROKER_ORDERED), Optional.of(NOW.plusSeconds(1)));
        var service = fixture.service(broker, () -> {
            readTime.set(NOW.plusSeconds(2));
            return List.of();
        }, clock);

        var decision = service.reconcile(local.id(), ignored -> {});

        assertEquals(ReconciliationOutcome.CONFLICT, decision.outcome());
        assertEquals(ReconciliationReason.ORDER_OBSERVATION_TIME_INVALID, decision.reason());
        assertEquals(local, fixture.saved());
    }

    @Test
    void scopedRecoveryRejectsContradictoryPendingAndCancelledQuantities() {
        var local = limitCandidate(OrderSide.BUY, false);
        var broker = limitObservation(local, OrderStatus.OPEN, 0, 1, 1, BROKER_ORDERED,
                Optional.of(BROKER_ORDERED), Optional.of(EXCHANGE_UPDATED));

        assertScopedConflict(local, broker, List.of(), ReconciliationReason.ORDER_QUANTITY_CONFLICT);
    }

    @Test
    void scopedFilledStateRequiresTradeEvidenceAndCountsDuplicateRowsOnce() {
        var local = limitCandidate(OrderSide.BUY, false);
        var broker = filledObservation(local, Optional.of(EXCHANGE_UPDATED));
        var partial = fill("partial", local, 1, CANDIDATE_LIMIT, BROKER_ORDERED, Optional.empty());

        assertScopedConflict(local, broker, List.of(), ReconciliationReason.INVALID_FILL_QUANTITY);
        assertScopedConflict(local, broker, List.of(partial, partial), ReconciliationReason.INVALID_FILL_QUANTITY);
    }

    private enum FillFault { BEFORE_ORDER, AFTER_UPDATE, EXCHANGE_TIME_OUTSIDE_WINDOW, ZERO_PRICE,
        BUY_ABOVE_LIMIT, SELL_BELOW_LIMIT }

    @ParameterizedTest
    @EnumSource(FillFault.class)
    void scopedRecoveryRejectsInvalidFillTimesAndPrices(FillFault fault) {
        var local = limitCandidate(fault == FillFault.SELL_BELOW_LIMIT ? OrderSide.SELL : OrderSide.BUY, false);
        var broker = filledObservation(local, Optional.of(EXCHANGE_UPDATED));
        var filledAt = switch (fault) {
            case BEFORE_ORDER -> BROKER_ORDERED.minusNanos(1);
            case AFTER_UPDATE -> EXCHANGE_UPDATED.plusNanos(1);
            default -> BROKER_ORDERED;
        };
        var exchangeTime = fault == FillFault.EXCHANGE_TIME_OUTSIDE_WINDOW
                ? Optional.of(EXCHANGE_UPDATED.plusNanos(1)) : Optional.<Instant>empty();
        var fillPrice = switch (fault) {
            case ZERO_PRICE -> BigDecimal.ZERO;
            case BUY_ABOVE_LIMIT -> CANDIDATE_LIMIT.add(BigDecimal.ONE);
            case SELL_BELOW_LIMIT -> CANDIDATE_LIMIT.subtract(BigDecimal.ONE);
            default -> CANDIDATE_LIMIT;
        };
        var trade = fill("invalid", local, 2, fillPrice, filledAt, exchangeTime);
        var reason = switch (fault) {
            case BEFORE_ORDER, AFTER_UPDATE, EXCHANGE_TIME_OUTSIDE_WINDOW -> ReconciliationReason.FILL_OBSERVATION_TIME_INVALID;
            default -> ReconciliationReason.FILL_PRICE_CONFLICT;
        };

        assertScopedConflict(local, broker, List.of(trade), reason);
    }

    @Test
    void legacyRecoveryKeepsItsExistingBehaviorForSparseObservations() {
        var local = limitCandidate(OrderSide.BUY, false);
        var broker = filledObservation(local, Optional.empty());
        var fixture = new ScopedRecovery(local);

        assertScopedConflict(local, broker, List.of(), ReconciliationReason.ORDER_OBSERVATION_TIME_INVALID);
        var legacy = fixture.service(broker, List::of, Clock.fixed(NOW, ZoneOffset.UTC)).reconcile(local.id());
        assertEquals(ReconciliationOutcome.FILLED, legacy.outcome());
        assertEquals(Optional.of(CANDIDATE_BROKER_ID), fixture.saved().brokerOrderId());
    }

    private static void assertScopedConflict(OrderRecord local, BrokerOrder broker, List<BrokerTrade> trades,
                                             ReconciliationReason reason) {
        var fixture = new ScopedRecovery(local);
        var decision = fixture.reconcile(broker, trades);
        assertEquals(ReconciliationOutcome.CONFLICT, decision.outcome());
        assertEquals(reason, decision.reason());
        assertEquals(local, fixture.saved());
        assertEquals(1, fixture.store.calls);
        assertEquals(0, fixture.store.stateChanges);
        assertEquals(0, fixture.store.lastTrades);
    }

    private static OrderRecord limitCandidate(OrderSide side, boolean attached) {
        var command = new PlaceOrder("scoped-reconcile-" + UUID.randomUUID(), INSTRUMENT, side, 2,
                com.kitehybrid.platform.order.domain.command.OrderType.LIMIT, OrderProduct.INTRADAY, OrderValidity.DAY,
                Optional.of(CANDIDATE_LIMIT), Optional.empty(), 0, OrderVariety.REGULAR);
        return new OrderRecord(new OrderId(UUID.randomUUID()), command,
                attached ? OrderState.SUBMITTED : OrderState.SUBMITTING,
                attached ? Optional.of(CANDIDATE_BROKER_ID) : Optional.empty(), Optional.of(BrokerCorrelationId.generate()),
                Optional.empty(), CANDIDATE_CREATED, attached ? NOW.minusSeconds(1) : CANDIDATE_SUBMITTED, 3);
    }

    private static BrokerOrder filledObservation(OrderRecord local, Optional<Instant> exchangeUpdatedAt) {
        return limitObservation(local, OrderStatus.FILLED, 2, 0, 0, BROKER_ORDERED, Optional.empty(), exchangeUpdatedAt);
    }

    private static BrokerOrder limitObservation(OrderRecord local, OrderStatus status, long filled, long pending,
                                                long cancelled, Instant orderedAt, Optional<Instant> exchangeTime,
                                                Optional<Instant> exchangeUpdatedAt) {
        return new BrokerOrder(CANDIDATE_BROKER_ID, Optional.empty(), Optional.empty(), INSTRUMENT,
                Side.valueOf(local.command().side().name()), TradingReadTypes.OrderType.LIMIT, Product.INTRADAY,
                Validity.DAY, Variety.REGULAR, status, 2, filled, pending, cancelled, 0, CANDIDATE_LIMIT, BigDecimal.ZERO,
                filled == 0 ? BigDecimal.ZERO : CANDIDATE_LIMIT, orderedAt, exchangeTime, local.brokerCorrelationId(),
                exchangeUpdatedAt);
    }

    private static BrokerTrade fill(String id, OrderRecord local, long quantity, BigDecimal price, Instant filledAt,
                                    Optional<Instant> exchangeTime) {
        return new BrokerTrade(id, CANDIDATE_BROKER_ID, Optional.empty(), INSTRUMENT,
                Side.valueOf(local.command().side().name()), Product.INTRADAY, quantity, price, filledAt, exchangeTime);
    }

    private record ScopedRecovery(OrderRecord local, Repo repo, Store store) {
        ScopedRecovery(OrderRecord local) {
            this(local, new Repo(local));
        }

        private ScopedRecovery(OrderRecord local, Repo repo) {
            this(local, repo, new Store(repo));
        }

        OrderRecord saved() { return repo.find(local.id()).orElseThrow(); }

        OrderReconciliationService service(BrokerOrder broker, BrokerTradesProvider trades, Clock clock) {
            return new OrderReconciliationService(repo, () -> List.of(broker), trades, store, clock,
                    new SimpleMeterRegistry());
        }

        ReconciliationDecision reconcile(BrokerOrder broker, List<BrokerTrade> trades) {
            return service(broker, () -> trades, Clock.fixed(NOW, ZoneOffset.UTC)).reconcile(local.id(), ignored -> {});
        }
    }

    private static BrokerOrder broker(OrderStatus status, long filled) {
        return new BrokerOrder("broker-1", Optional.empty(), Optional.empty(), INSTRUMENT, Side.BUY,
                TradingReadTypes.OrderType.MARKET, Product.DELIVERY, Validity.DAY, Variety.REGULAR, status, 1, filled,
                1 - filled, 0, 0, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, NOW, Optional.of(NOW), Optional.of(NOW));
    }
    private static OrderRecord order(OrderState state, Optional<String> broker) {
        var command = new PlaceOrder("reconcile-" + UUID.randomUUID(), INSTRUMENT, OrderSide.BUY, 1,
                com.kitehybrid.platform.order.domain.command.OrderType.MARKET, OrderProduct.DELIVERY, OrderValidity.DAY, Optional.empty(), Optional.empty(), 0, OrderVariety.REGULAR);
        return new OrderRecord(new OrderId(UUID.randomUUID()), command, state, broker, Optional.empty(), NOW, NOW, 1);
    }
    private static final class Repo implements OrderRepository {
        private OrderRecord record; Repo(OrderRecord record) { this.record = record; }
        public IdempotencyClaim claimIdempotency(String k, String f, OrderId i) { return IdempotencyClaim.CREATED; }
        public IdempotencyClaim createIfAbsent(OrderRecord r, String f) { record = r; return IdempotencyClaim.CREATED; }
        public void create(OrderRecord r) { record = r; }
        public Optional<OrderRecord> find(OrderId id) { return record.id().equals(id) ? Optional.of(record) : Optional.empty(); }
        public Optional<OrderRecord> findByIdempotencyKey(String key) { return Optional.empty(); }
        public boolean compareAndSet(OrderRecord e, OrderRecord n) { if (record.version() != e.version()) return false; record = n; return true; }
        public boolean attachBrokerOrderId(OrderRecord e, OrderRecord n) { return compareAndSet(e, n); }
    }
    private static final class Store implements ReconciliationStore {
        private final Repo repo;
        Store() { this(null); }
        Store(Repo repo) { this.repo = repo; }
        int calls; int stateChanges; int lastTrades;
        public boolean apply(OrderRecord e, OrderRecord n, ReconciliationDecision d, List<BrokerTrade> t) {
            calls++; lastTrades = t.size(); if (e.state() != n.state()) stateChanges++; if (repo != null) repo.record = n; return true;
        }
    }
}
