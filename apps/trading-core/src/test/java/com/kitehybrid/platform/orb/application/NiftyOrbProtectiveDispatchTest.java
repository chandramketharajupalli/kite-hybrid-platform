package com.kitehybrid.platform.orb.application;

import com.kitehybrid.platform.instrument.domain.Instrument;
import com.kitehybrid.platform.orb.application.NiftyOrbRuntime.Outcome;
import com.kitehybrid.platform.orb.application.NiftyOrbRuntime.PaperBroker;
import com.kitehybrid.platform.orb.application.NiftyOrbRuntime.ProtectiveReview;
import com.kitehybrid.platform.orb.application.NiftyOrbRuntime.Review;
import com.kitehybrid.platform.orb.application.NiftyOrbRuntimeTest.Fixture;
import com.kitehybrid.platform.orb.application.NiftyOrbSession.Leg;
import com.kitehybrid.platform.orb.domain.NiftyOrbEntryRisk.Scope;
import com.kitehybrid.platform.order.domain.command.CancelOrder;
import com.kitehybrid.platform.order.domain.command.OrderSide;
import com.kitehybrid.platform.order.domain.command.OrderType;
import com.kitehybrid.platform.order.domain.command.PlaceOrder;
import com.kitehybrid.platform.shared.domain.BrokerCorrelationId;
import com.kitehybrid.platform.shared.domain.Identifiers.OrderId;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import static com.kitehybrid.platform.orb.application.NiftyOrbRuntime.Outcome.*;
import static com.kitehybrid.platform.orb.application.NiftyOrbRuntimeTest.*;
import static com.kitehybrid.platform.orb.application.NiftyOrbSession.Leg.*;
import static com.kitehybrid.platform.orb.application.NiftyOrbSession.Status.FILLED;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.junit.jupiter.api.Assertions.*;

class NiftyOrbProtectiveDispatchTest {
    @ParameterizedTest
    @EnumSource(value = Leg.class, names = {"STOP", "EXIT"})
    void freshExactPositionPermitsOneProtectiveSellAcrossReplay(Leg leg) {
        var entry = new HeldPosition(leg == EXIT);
        var fixture = entry.fixture;
        var refreshed = new AtomicInteger();

        assertEquals(leg == STOP ? STOP_CLAIMED : EXIT_CLAIMED, entry.advance(fixture.runtime, (position, requestedAt) -> {
            assertEquals(SCOPE, position.scope());
            assertEquals(CALL, position.contract());
            assertEquals(CALL.lotSize(), position.ownedUnits());
            assertEquals(leg == STOP ? OrderType.STOP_LIMIT : OrderType.LIMIT, fixture.order(leg).command().orderType());
            assertEquals(List.of(entry.buy.command()), fixture.broker.placements);
            refreshed.incrementAndGet();
            return Optional.of(new Review(SCOPE, requestedAt, CALL.lotSize(), true, false, entry.review.orders()));
        }));

        var claimed = fixture.state();
        var sell = fixture.order(leg);
        assertEquals(OrderSide.SELL, sell.command().side());
        assertEquals(CALL.lotSize(), sell.command().quantity());
        assertEquals(RECONCILIATION_REQUIRED, entry.advance(fixture.newRuntime(), unexpectedRead()));
        assertEquals(claimed, fixture.state());
        assertEquals(1, refreshed.get());
        assertEquals(List.of(entry.buy.command(), sell.command()), fixture.broker.placements);
        assertTrue(fixture.broker.cancellations.isEmpty());
    }

    private enum Denial { MISSING, UNAVAILABLE, BEFORE_CLAIM, FUTURE, WRONG_SESSION, WRONG_QUANTITY, OTHER_EXPOSURE }

    @ParameterizedTest
    @EnumSource(Denial.class)
    void unverifiedDispatchReviewLeavesTheDurableClaimWithoutSending(Denial denial) {
        var entry = new HeldPosition(false);
        var fixture = entry.fixture;
        assertEquals(RECONCILIATION_REQUIRED, entry.advance(fixture.runtime, (position, requestedAt) -> {
            assertNotNull(fixture.order(STOP));
            if (denial == Denial.MISSING) return Optional.empty();
            if (denial == Denial.UNAVAILABLE) throw new IllegalStateException("mock capture unavailable");
            var scope = denial == Denial.WRONG_SESSION ? new Scope(SCOPE.accountId(), new UUID(0, 2), DAY) : SCOPE;
            var observedAt = switch (denial) {
                case BEFORE_CLAIM -> requestedAt.minusSeconds(1);
                case FUTURE -> requestedAt.plusSeconds(1);
                default -> requestedAt;
            };
            int units = denial == Denial.WRONG_QUANTITY ? CALL.lotSize() - 1 : CALL.lotSize();
            return Optional.of(new Review(scope, observedAt, units, true, denial == Denial.OTHER_EXPOSURE,
                    entry.review.orders()));
        }));

        var claimed = fixture.state();
        assertTrue(fixture.order(STOP).brokerId().isEmpty());
        assertEquals(RECONCILIATION_REQUIRED, entry.advance(fixture.newRuntime(), unexpectedRead()));
        assertEquals(claimed, fixture.state());
        assertEquals(List.of(entry.buy.command()), fixture.broker.placements);
        assertTrue(fixture.broker.cancellations.isEmpty());
    }

    @Test
    void twoWorkersShareAccountOwnershipThroughRefreshAndDispatch() throws Exception {
        var entry = new HeldPosition(false);
        var fixture = entry.fixture;
        var inRefresh = new CountDownLatch(1);
        var releaseRefresh = new CountDownLatch(1);
        var inDispatch = new CountDownLatch(1);
        var releaseDispatch = new CountDownLatch(1);
        var broker = new PaperBroker() {
            @Override public void place(Scope scope, OrderId orderId, BrokerCorrelationId correlation,
                                        Instrument contract, PlaceOrder command) {
                inDispatch.countDown();
                await(releaseDispatch);
                fixture.broker.place(scope, orderId, correlation, contract, command);
            }

            @Override public void cancel(Scope scope, String brokerId, CancelOrder command) {
                fail("Protective stop contention must not cancel an order");
            }
        };
        var winner = new NiftyOrbRuntime(fixture.strategy, fixture.store, broker, fixture.fundingProvider,
                fixture.clock, fixture.settings, fixture.halt);
        var competitor = fixture.newRuntime();

        try (var workers = Executors.newFixedThreadPool(2)) {
            var sell = workers.submit(() -> entry.advance(winner, (position, requestedAt) -> {
                inRefresh.countDown();
                await(releaseRefresh);
                return Optional.of(new Review(SCOPE, requestedAt, CALL.lotSize(), true, false, entry.review.orders()));
            }));
            try {
                await(inRefresh);
                var claim = fixture.state();
                assertTrue(workers.submit(() -> fixture.store.tryWithAccount(SCOPE.accountId(), () -> true))
                        .get(5, SECONDS).isEmpty());
                assertEquals(RECONCILIATION_REQUIRED,
                        workers.submit(() -> entry.advance(competitor, unexpectedRead())).get(5, SECONDS));
                assertEquals(claim, fixture.state());
                releaseRefresh.countDown();
                await(inDispatch);
                assertTrue(workers.submit(() -> fixture.store.tryWithAccount(SCOPE.accountId(), () -> true))
                        .get(5, SECONDS).isEmpty());
                assertEquals(RECONCILIATION_REQUIRED,
                        workers.submit(() -> entry.advance(competitor, unexpectedRead())).get(5, SECONDS));
                assertEquals(claim, fixture.state());
                assertEquals(List.of(entry.buy.command()), fixture.broker.placements);
            } finally {
                releaseRefresh.countDown();
                releaseDispatch.countDown();
            }
            assertEquals(STOP_CLAIMED, sell.get(5, SECONDS));
        }

        assertEquals(Optional.of(true), fixture.store.tryWithAccount(SCOPE.accountId(), () -> true));
        assertEquals(RECONCILIATION_REQUIRED, entry.advance(competitor, unexpectedRead()));
        assertEquals(List.of(entry.buy.command(), fixture.order(STOP).command()), fixture.broker.placements);
        assertTrue(fixture.broker.cancellations.isEmpty());
    }

    private static ProtectiveReview unexpectedRead() {
        return (position, requestedAt) -> fail("Contending or replayed claims must not refresh account evidence");
    }

    private static void await(CountDownLatch gate) {
        try {
            assertTrue(gate.await(5, SECONDS));
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            fail("Worker interrupted", interrupted);
        }
    }

    private static final class HeldPosition {
        final Fixture fixture = new Fixture(true);
        final NiftyOrbSession.Order buy;
        final Review review;

        HeldPosition(boolean eod) {
            assertEquals(ENTRY_CLAIMED, fixture.enter(CALL, "25007", () -> false));
            buy = fixture.order(ENTRY);
            fixture.tick("09:35:01");
            var fill = fill("buy-fill", CALL.lotSize(), "100", fixture.now());
            if (eod) fixture.tick("15:05:00");
            review = fixture.review(CALL.lotSize(), Map.of(buy.id(), reported("buy", FILLED, fill)));
        }

        Outcome advance(NiftyOrbRuntime runtime, ProtectiveReview source) {
            return runtime.advance(SCOPE, review, Optional.empty(), Optional.of(fixture.quote(CALL, "98", "100")),
                    false, Optional.of(source));
        }
    }
}
