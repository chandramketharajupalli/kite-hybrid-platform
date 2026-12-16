package com.kitehybrid.platform.strategy;

import com.kitehybrid.platform.order.application.ExecutionSafetyPolicy;
import com.kitehybrid.platform.order.application.OrderApplicationService;
import com.kitehybrid.platform.order.application.OrderCommandValidator;
import com.kitehybrid.platform.order.application.OrderExecutionGateway;
import com.kitehybrid.platform.order.application.OrderExecutionProperties;
import com.kitehybrid.platform.order.application.OrderRepository;
import com.kitehybrid.platform.order.domain.OrderRecord;
import com.kitehybrid.platform.order.domain.OrderState;
import com.kitehybrid.platform.order.domain.Signal;
import com.kitehybrid.platform.order.domain.command.OrderCommandValidationException;
import com.kitehybrid.platform.order.domain.command.OrderProduct;
import com.kitehybrid.platform.order.domain.command.OrderSide;
import com.kitehybrid.platform.order.domain.command.OrderType;
import com.kitehybrid.platform.order.domain.command.OrderValidity;
import com.kitehybrid.platform.order.domain.command.OrderVariety;
import com.kitehybrid.platform.order.domain.command.PlaceOrder;
import com.kitehybrid.platform.risk.application.RiskService;
import com.kitehybrid.platform.risk.domain.RiskDecision;
import com.kitehybrid.platform.risk.domain.RiskReason;
import com.kitehybrid.platform.shared.domain.Identifiers.InstrumentId;
import com.kitehybrid.platform.shared.domain.Identifiers.OrderId;
import com.kitehybrid.platform.shared.domain.Identifiers.SignalId;
import com.kitehybrid.platform.shared.domain.Identifiers.StrategyId;
import com.kitehybrid.platform.strategy.application.IntradaySignalOrderCoordinator;
import com.kitehybrid.platform.strategy.application.IntradaySignalOrderCoordinator.Eligibility;
import com.kitehybrid.platform.strategy.application.IntradaySignalOrderCoordinator.EligibilityLookup;
import com.kitehybrid.platform.strategy.domain.StrategyDefinition;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class IntradaySignalOrderCoordinatorTest {
    private static final Instant NOW = Instant.parse("2026-12-16T04:30:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
    private static final Duration MAX_SIGNAL_AGE = Duration.ofSeconds(30);
    private static final StrategyDefinition STRATEGY = new StrategyDefinition(new StrategyId("S03"), "v2");
    private static final InstrumentId INSTRUMENT = new InstrumentId(UUID.randomUUID());
    private static final SignalId SIGNAL = new SignalId(UUID.randomUUID());
    private static final OrderId ORDER = new OrderId(UUID.randomUUID());

    @Test void usesExactQualificationAndTrustedIntradayTermsBeforeJavaRisk() {
        var fixture = new Fixture();
        when(fixture.orders.place(any())).thenAnswer(call -> savedOrder(ORDER, call.getArgument(0)));
        var decision = decision(ORDER, RiskDecision.Outcome.REJECTED, RiskReason.STORAGE_UNAVAILABLE);
        when(fixture.risk.evaluate(ORDER)).thenReturn(decision);

        var proposal = fixture.coordinator.propose(signal(STRATEGY.version(), Signal.Side.BUY, 2,
                NOW.minus(MAX_SIGNAL_AGE)));

        assertEquals(ORDER, proposal.orderId());
        assertEquals(Optional.of(decision), proposal.riskDecision());
        var command = new PlaceOrder("intraday-signal:" + SIGNAL.value(), INSTRUMENT, OrderSide.BUY, 2,
                OrderType.LIMIT, OrderProduct.INTRADAY, OrderValidity.DAY, Optional.of(new BigDecimal("99.50")),
                Optional.empty(), 0, OrderVariety.REGULAR);
        var calls = inOrder(fixture.eligibility, fixture.orders, fixture.risk);
        calls.verify(fixture.eligibility).find(STRATEGY, INSTRUMENT);
        calls.verify(fixture.orders).place(command);
        calls.verify(fixture.risk).evaluate(ORDER);
        calls.verifyNoMoreInteractions();
    }

    @Test void rejectsAbsentOrMismatchedQualificationBeforeOrderPlacement() {
        var fixture = new Fixture();
        when(fixture.eligibility.find(STRATEGY, INSTRUMENT)).thenReturn(Optional.empty());
        var signal = signal(STRATEGY.version(), Signal.Side.BUY, 2, NOW);
        assertEquals("INTRADAY_SIGNAL_UNQUALIFIED",
                assertThrows(IllegalStateException.class, () -> fixture.coordinator.propose(signal)).getMessage());
        for (var wrongScope : List.of(
                profile(new StrategyDefinition(STRATEGY.id(), "v1"), INSTRUMENT, "99.50"),
                profile(new StrategyDefinition(new StrategyId("S01"), STRATEGY.version()), INSTRUMENT, "99.50"),
                profile(STRATEGY, new InstrumentId(UUID.randomUUID()), "99.50"))) {
            when(fixture.eligibility.find(STRATEGY, INSTRUMENT)).thenReturn(Optional.of(wrongScope));
            assertEquals("INTRADAY_QUALIFICATION_SCOPE_MISMATCH",
                    assertThrows(IllegalStateException.class, () -> fixture.coordinator.propose(signal)).getMessage());
        }
        verifyNoInteractions(fixture.orders, fixture.risk);
    }

    @ParameterizedTest
    @ValueSource(longs = {-31, 1})
    void rejectsStaleOrFutureSignalsBeforeLookingUpEligibility(long ageOffsetSeconds) {
        var fixture = new Fixture();
        var signal = signal(STRATEGY.version(), Signal.Side.BUY, 1, NOW.plusSeconds(ageOffsetSeconds));
        assertEquals("INTRADAY_SIGNAL_TIME_INVALID",
                assertThrows(IllegalArgumentException.class, () -> fixture.coordinator.propose(signal)).getMessage());
        verifyNoInteractions(fixture.eligibility, fixture.orders, fixture.risk);
    }

    @Test void rejectsHoldLegacyAndHaltedInputsBeforeLookingUpEligibility() {
        var fixture = new Fixture();
        var hold = signal(STRATEGY.version(), Signal.Side.HOLD, 0, NOW);
        var legacy = signal("legacy-v1", Signal.Side.BUY, 1, NOW);
        assertEquals("INTRADAY_SIGNAL_NOT_ACTIONABLE",
                assertThrows(IllegalArgumentException.class, () -> fixture.coordinator.propose(hold)).getMessage());
        assertEquals("INTRADAY_SIGNAL_VERSION_REQUIRED",
                assertThrows(IllegalArgumentException.class, () -> fixture.coordinator.propose(legacy)).getMessage());
        fixture.halted.set(true);
        assertEquals("EMERGENCY_STOP", assertThrows(IllegalStateException.class,
                () -> fixture.coordinator.propose(signal(STRATEGY.version(), Signal.Side.BUY, 1, NOW))).getMessage());
        verifyNoInteractions(fixture.eligibility, fixture.orders, fixture.risk);
    }

    @Test void rejectsSideQuantityAndFullLimitNotionalOutsideTrustedBounds() {
        var fixture = new Fixture();
        var buy = signal(STRATEGY.version(), Signal.Side.BUY, 2, NOW);
        var sell = signal(STRATEGY.version(), Signal.Side.SELL, 1, NOW);
        var largeBuy = signal(STRATEGY.version(), Signal.Side.BUY, 4, NOW);
        for (var outside : List.of(sell, largeBuy)) {
            assertEquals("INTRADAY_ORDER_OUTSIDE_BOUNDS", assertThrows(IllegalArgumentException.class,
                    () -> fixture.coordinator.propose(outside)).getMessage());
        }
        when(fixture.eligibility.find(STRATEGY, INSTRUMENT)).thenReturn(Optional.of(profile(STRATEGY, INSTRUMENT, "100.01")));
        assertEquals("INTRADAY_ORDER_OUTSIDE_BOUNDS",
                assertThrows(IllegalArgumentException.class, () -> fixture.coordinator.propose(buy)).getMessage());
        verifyNoInteractions(fixture.orders, fixture.risk);
    }

    @Test void rereadsHaltAfterLookupAndAfterOrderPlacement() {
        var fixture = new Fixture();
        var signal = signal(STRATEGY.version(), Signal.Side.BUY, 1, NOW);
        when(fixture.eligibility.find(STRATEGY, INSTRUMENT)).thenAnswer(call -> {
            fixture.halted.set(true);
            return Optional.of(profile(STRATEGY, INSTRUMENT, "99.50"));
        });
        assertEquals("EMERGENCY_STOP",
                assertThrows(IllegalStateException.class, () -> fixture.coordinator.propose(signal)).getMessage());
        verifyNoInteractions(fixture.orders, fixture.risk);

        doReturn(Optional.of(profile(STRATEGY, INSTRUMENT, "99.50")))
                .when(fixture.eligibility).find(STRATEGY, INSTRUMENT);
        fixture.halted.set(false);
        when(fixture.orders.place(any())).thenAnswer(call -> {
            fixture.halted.set(true);
            return savedOrder(ORDER, call.getArgument(0));
        });
        assertEquals(new IntradaySignalOrderCoordinator.Proposal(ORDER, Optional.empty()),
                fixture.coordinator.propose(signal));
        verifyNoInteractions(fixture.risk);
    }

    @Test void checksPersistedTermsAndRiskDecisionIdentity() {
        var fixture = new Fixture();
        var signal = signal(STRATEGY.version(), Signal.Side.BUY, 1, NOW);
        when(fixture.orders.place(any())).thenAnswer(call -> {
            PlaceOrder command = call.getArgument(0);
            var wrong = new PlaceOrder(command.idempotencyKey(), command.instrumentId(), command.side(), 2,
                    command.orderType(), command.product(), command.validity(), command.limitPrice(),
                    command.triggerPrice(), command.disclosedQuantity(), command.variety());
            return savedOrder(ORDER, wrong);
        });
        assertEquals("INTRADAY_ORDER_TERMS_MISMATCH",
                assertThrows(IllegalStateException.class, () -> fixture.coordinator.propose(signal)).getMessage());
        verifyNoInteractions(fixture.risk);

        doAnswer(call -> savedOrder(ORDER, call.getArgument(0))).when(fixture.orders).place(any());
        var wrongDecision = decision(new OrderId(UUID.randomUUID()), RiskDecision.Outcome.APPROVED, RiskReason.APPROVED);
        when(fixture.risk.evaluate(ORDER)).thenReturn(wrongDecision);
        assertEquals("INTRADAY_RISK_ORDER_MISMATCH",
                assertThrows(IllegalStateException.class, () -> fixture.coordinator.propose(signal)).getMessage());
    }

    @Test void reusesOneOrderOnReplayAndRejectsChangedTermsUnderTheSameSignalId() {
        var fixture = new Fixture();
        var repository = mock(OrderRepository.class);
        var gateway = mock(OrderExecutionGateway.class);
        var safety = mock(ExecutionSafetyPolicy.class);
        var orders = new OrderApplicationService(repository, mock(OrderCommandValidator.class), gateway,
                new OrderExecutionProperties(false), CLOCK, new SimpleMeterRegistry(), safety);
        var coordinator = new IntradaySignalOrderCoordinator(fixture.eligibility, orders, fixture.risk,
                CLOCK, MAX_SIGNAL_AGE, fixture.halted::get);
        var persisted = new AtomicReference<OrderRecord>();
        var fingerprint = new AtomicReference<String>();
        when(repository.createIfAbsent(any(), anyString())).thenAnswer(call -> {
            var candidate = (OrderRecord) call.getArgument(0);
            var proposedFingerprint = (String) call.getArgument(1);
            if (persisted.compareAndSet(null, candidate)) {
                fingerprint.set(proposedFingerprint);
                return OrderRepository.IdempotencyClaim.CREATED;
            }
            assertEquals(persisted.get().command().idempotencyKey(), candidate.command().idempotencyKey());
            return fingerprint.get().equals(proposedFingerprint)
                    ? OrderRepository.IdempotencyClaim.EXISTING : OrderRepository.IdempotencyClaim.CONFLICT;
        });
        when(repository.findByIdempotencyKey("intraday-signal:" + SIGNAL.value()))
                .thenAnswer(call -> Optional.of(persisted.get()));
        when(fixture.risk.evaluate(any())).thenAnswer(call ->
                decision(call.getArgument(0), RiskDecision.Outcome.APPROVED, RiskReason.APPROVED));

        var original = signal(STRATEGY.version(), Signal.Side.BUY, 1, NOW);
        var first = coordinator.propose(original);
        assertTrue(first.riskDecision().orElseThrow().approved());
        assertEquals(first, coordinator.propose(original));
        var changed = signal(STRATEGY.version(), Signal.Side.BUY, 2, NOW);
        assertEquals("IDEMPOTENCY_CONFLICT",
                assertThrows(OrderCommandValidationException.class, () -> coordinator.propose(changed)).getMessage());
        when(fixture.eligibility.find(STRATEGY, INSTRUMENT))
                .thenReturn(Optional.of(profile(STRATEGY, INSTRUMENT, "98.50")));
        assertEquals("IDEMPOTENCY_CONFLICT",
                assertThrows(OrderCommandValidationException.class, () -> coordinator.propose(original)).getMessage());
        verify(fixture.risk, times(2)).evaluate(first.orderId());
        verifyNoMoreInteractions(fixture.risk);
        verifyNoInteractions(gateway, safety);
    }

    private static final class Fixture {
        final EligibilityLookup eligibility = mock(EligibilityLookup.class);
        final OrderApplicationService orders = mock(OrderApplicationService.class);
        final RiskService risk = mock(RiskService.class);
        final AtomicBoolean halted = new AtomicBoolean();
        final IntradaySignalOrderCoordinator coordinator = new IntradaySignalOrderCoordinator(eligibility, orders, risk,
                CLOCK, MAX_SIGNAL_AGE, halted::get);

        Fixture() {
            when(eligibility.find(STRATEGY, INSTRUMENT)).thenReturn(Optional.of(profile(STRATEGY, INSTRUMENT, "99.50")));
        }
    }

    private static Eligibility profile(StrategyDefinition strategy, InstrumentId instrument, String limitPrice) {
        return new Eligibility(strategy, instrument, Set.of(OrderSide.BUY), 3,
                new BigDecimal("200"), new BigDecimal(limitPrice));
    }

    private static Signal signal(String version, Signal.Side side, int quantity, Instant timestamp) {
        return new Signal(SIGNAL, STRATEGY.id(), INSTRUMENT, side, quantity, new BigDecimal("100"),
                timestamp, version, Signal.Reason.THRESHOLD_CROSSED);
    }

    private static OrderRecord savedOrder(OrderId orderId, PlaceOrder command) {
        return new OrderRecord(orderId, command, OrderState.VALIDATED, Optional.empty(), Optional.empty(), NOW, NOW, 1);
    }

    private static RiskDecision decision(OrderId orderId, RiskDecision.Outcome outcome, RiskReason reason) {
        return new RiskDecision(orderId, 1, outcome, reason, NOW, "cash-v1:" + "0".repeat(64));
    }
}
