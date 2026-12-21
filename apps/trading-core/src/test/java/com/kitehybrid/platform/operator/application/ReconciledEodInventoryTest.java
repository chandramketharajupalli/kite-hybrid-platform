package com.kitehybrid.platform.operator.application;

import com.kitehybrid.platform.broker.domain.read.BrokerTrade;
import com.kitehybrid.platform.broker.domain.read.TradingReadTypes.Product;
import com.kitehybrid.platform.broker.domain.read.TradingReadTypes.Side;
import com.kitehybrid.platform.historical.domain.TradingCalendar;
import com.kitehybrid.platform.operator.application.CandidateOrderLifecycle.Candidate;
import com.kitehybrid.platform.operator.application.GuardedAccountEodReadiness.CloseScope;
import com.kitehybrid.platform.operator.application.GuardedAccountEodReadiness.EntryBasis;
import com.kitehybrid.platform.operator.application.IntradayProtectiveExitService.PositionKey;
import com.kitehybrid.platform.operator.application.JavaOwnedEodRosterSource.Position;
import com.kitehybrid.platform.operator.application.ReconciledEodInventory.FrozenInventory;
import com.kitehybrid.platform.operator.application.ReconciledEodInventory.ReconciledEntry;
import com.kitehybrid.platform.operator.application.ReconciledEodInventory.Source;
import com.kitehybrid.platform.order.domain.OrderRecord;
import com.kitehybrid.platform.order.domain.OrderState;
import com.kitehybrid.platform.order.domain.command.OrderProduct;
import com.kitehybrid.platform.order.domain.command.OrderSide;
import com.kitehybrid.platform.order.domain.command.OrderType;
import com.kitehybrid.platform.order.domain.command.OrderValidity;
import com.kitehybrid.platform.order.domain.command.OrderVariety;
import com.kitehybrid.platform.order.domain.command.PlaceOrder;
import com.kitehybrid.platform.shared.domain.BrokerCorrelationId;
import com.kitehybrid.platform.shared.domain.Identifiers.InstrumentId;
import com.kitehybrid.platform.shared.domain.Identifiers.OrderId;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class ReconciledEodInventoryTest {
    private static final LocalDate DATE = LocalDate.of(2026, 12, 18);
    private static final Instant OPEN = Instant.parse("2026-12-18T03:45:00Z");
    private static final Instant CLOSE = Instant.parse("2026-12-18T10:00:00Z");
    private static final Instant CAPTURED_AT = CLOSE.plusSeconds(2);
    private static final Clock CLOCK = Clock.fixed(CAPTURED_AT.plusSeconds(1), ZoneOffset.UTC);
    private static final TradingCalendar CALENDAR = new TradingCalendar("inventory-fixture", "mock exchange calendar",
            Map.of(DATE, new TradingCalendar.Day(TradingCalendar.Status.EXPECTED_SESSION,
                    List.of(new TradingCalendar.Session(LocalTime.of(9, 15), LocalTime.of(15, 30))))));

    private static final CloseScope SCOPE = new CloseScope(id(1), id(2), DATE);
    private static final CloseScope FOREIGN_ACCOUNT = new CloseScope(id(3), SCOPE.sessionId(), DATE);
    private static final CloseScope FOREIGN_SESSION = new CloseScope(SCOPE.accountId(), id(4), DATE);
    private static final CloseScope FOREIGN_DATE = new CloseScope(SCOPE.accountId(), SCOPE.sessionId(), DATE.plusDays(1));
    private static final Candidate FILLED = candidate(10, 20);
    private static final Candidate CANCELLED = candidate(11, 21);
    private static final OrderRecord FILLED_ORDER = settled(FILLED, OrderState.FILLED, 5, 7, "broker-10");
    private static final OrderRecord CANCELLED_ORDER = settled(CANCELLED, OrderState.CANCELLED, 5, 9, "broker-11");
    private static final Instant FIRST_FILL = OPEN.plusSeconds(20);
    private static final Instant RECONCILED = CLOSE.plusSeconds(1);
    private static final BrokerTrade FILLED_PART = trade(FILLED_ORDER, "trade-1", 2, FIRST_FILL);
    private static final BrokerTrade FILLED_REST = trade(FILLED_ORDER, "trade-2", 3, FIRST_FILL.plusSeconds(2));
    private static final BrokerTrade CANCELLED_PART = trade(CANCELLED_ORDER, "trade-1", 3, FIRST_FILL.plusSeconds(1));
    private static final ReconciledEntry FILLED_ENTRY = checkpoint(FILLED_ORDER, 5, List.of(FILLED_PART, FILLED_REST));
    private static final ReconciledEntry CANCELLED_ENTRY = checkpoint(CANCELLED_ORDER, 3, List.of(CANCELLED_PART));
    private static final List<Candidate> OWNED = List.of(FILLED, CANCELLED);
    private static final List<ReconciledEntry> RECONCILED_ENTRIES = List.of(FILLED_ENTRY, CANCELLED_ENTRY);

    @Test
    void frozenOwnershipIncludesEveryAcquisitionAndReplayPreservesTheOriginalTerms() {
        var source = mock(Source.class);
        var rows = inventory(2, OWNED, List.of(CANCELLED_ENTRY, FILLED_ENTRY));
        when(source.readApproved(SCOPE)).thenReturn(Optional.of(rows));
        var inventory = new ReconciledEodInventory(source, CALENDAR, CLOCK);

        var result = inventory.readApproved(SCOPE).orElseThrow();

        assertEquals(2, result.ownedEntryCount());
        assertEquals(SCOPE, result.evidence().scope());
        assertEquals(CALENDAR.fingerprint(), result.evidence().calendarFingerprint());
        assertEquals(CAPTURED_AT, result.evidence().capturedAt());
        assertEquals(Set.of(FILLED.orderId(), CANCELLED.orderId()), result.evidence().ownedEntryOrders());
        assertEquals(Set.of(position(FILLED, 7, 5), position(CANCELLED, 9, 3)),
                Set.copyOf(result.evidence().positions()));
        assertEquals(result, inventory.readApproved(SCOPE).orElseThrow());
        verify(source, times(2)).readApproved(SCOPE);
        verifyNoMoreInteractions(source);
    }

    @Test
    void unavailableOrUnapprovedOwnershipHoldsTheInventory() {
        var source = mock(Source.class);
        when(source.readApproved(SCOPE)).thenReturn(Optional.empty())
                .thenThrow(new IllegalStateException("Approved ledger unavailable"));
        var inventory = new ReconciledEodInventory(source, CALENDAR, CLOCK);

        assertTrue(inventory.readApproved(SCOPE).isEmpty());
        assertTrue(inventory.readApproved(SCOPE).isEmpty());
        verify(source, times(2)).readApproved(SCOPE);
    }

    @Test
    void foreignAccountSessionOrDateCannotSupplyOwnershipOrReconciliation() {
        for (var foreign : List.of(FOREIGN_ACCOUNT, FOREIGN_SESSION, FOREIGN_DATE)) {
            assertRejected(new FrozenInventory(foreign, CALENDAR.fingerprint(), CAPTURED_AT, 2, OWNED, RECONCILED_ENTRIES));
            assertRejected(inventory(2, OWNED, List.of(new ReconciledEntry(foreign, FILLED_ORDER, RECONCILED,
                    5, FILLED_ENTRY.fills()), CANCELLED_ENTRY)));
        }
        for (var foreign : List.of(FOREIGN_ACCOUNT, FOREIGN_SESSION)) {
            var wrongOwner = new Candidate(foreign.accountId(), foreign.sessionId(), FILLED.orderId(), FILLED.initialTerms());
            assertRejected(inventory(2, List.of(wrongOwner, CANCELLED), RECONCILED_ENTRIES));
        }
    }

    @Test
    void independentCountAndOrderKeysPreventOmittedSubstitutedOrExtraPositions() {
        var extra = candidate(12, 22);
        var extraOrder = settled(extra, OrderState.FILLED, 5, 10, "broker-12");
        var extraEntry = checkpoint(extraOrder, 5, List.of(trade(extraOrder, "trade-3", 5, FIRST_FILL)));

        assertRejected(inventory(2, List.of(FILLED), List.of(FILLED_ENTRY)));
        assertRejected(inventory(2, OWNED, List.of(FILLED_ENTRY)));
        assertRejected(inventory(2, OWNED, List.of(FILLED_ENTRY, extraEntry)));
        assertRejected(inventory(2, OWNED, List.of(FILLED_ENTRY, CANCELLED_ENTRY, extraEntry)));
        assertRejected(inventory(2, List.of(FILLED, FILLED), RECONCILED_ENTRIES));
        assertRejected(inventory(2, OWNED, List.of(FILLED_ENTRY, FILLED_ENTRY)));
        assertRejected(inventory(0, List.of(), List.of()));
    }

    @Test
    void duplicateInstrumentOrBrokerOrderCannotRepresentTwoAcquisitions() {
        var duplicateInstrument = candidate(12, 20);
        var matchingOrder = settled(duplicateInstrument, OrderState.FILLED, 5, 10, "broker-12");
        var matchingEntry = checkpoint(matchingOrder, 5, List.of(trade(matchingOrder, "trade-3", 5, FIRST_FILL)));
        assertRejected(inventory(2, List.of(FILLED, duplicateInstrument), List.of(FILLED_ENTRY, matchingEntry)));

        var duplicateBroker = settled(CANCELLED, OrderState.CANCELLED, 5, 9, "broker-10");
        var duplicateEntry = checkpoint(duplicateBroker, 3, List.of(trade(duplicateBroker, "trade-3", 3, FIRST_FILL)));
        assertRejected(inventory(2, OWNED, List.of(FILLED_ENTRY, duplicateEntry)));
    }

    @Test
    void wrongFillIdentityOrDuplicateTradeWithinOneBrokerOrderHolds() {
        for (var invalid : List.of(
                new BrokerTrade("trade-2", "other-order", Optional.empty(), FILLED_REST.instrumentId(),
                        Side.BUY, Product.INTRADAY, 3, FILLED_REST.price(), FIRST_FILL, Optional.empty()),
                new BrokerTrade("trade-2", FILLED_REST.brokerOrderId(), Optional.empty(), CANCELLED_PART.instrumentId(),
                        Side.BUY, Product.INTRADAY, 3, FILLED_REST.price(), FIRST_FILL, Optional.empty()),
                new BrokerTrade("trade-2", FILLED_REST.brokerOrderId(), Optional.empty(), FILLED_REST.instrumentId(),
                        Side.SELL, Product.INTRADAY, 3, FILLED_REST.price(), FIRST_FILL, Optional.empty()),
                new BrokerTrade("trade-2", FILLED_REST.brokerOrderId(), Optional.empty(), FILLED_REST.instrumentId(),
                        Side.BUY, Product.DELIVERY, 3, FILLED_REST.price(), FIRST_FILL, Optional.empty()),
                new BrokerTrade("trade-2", FILLED_REST.brokerOrderId(), Optional.empty(), FILLED_REST.instrumentId(),
                        Side.BUY, Product.INTRADAY, 3, BigDecimal.ZERO, FIRST_FILL, Optional.empty()),
                trade(FILLED_ORDER, "trade-1", 3, FIRST_FILL))) {
            assertRejected(inventory(2, OWNED,
                    List.of(checkpoint(FILLED_ORDER, 5, List.of(FILLED_PART, invalid)), CANCELLED_ENTRY)));
        }
    }

    @Test
    void incompleteOverstatedOrUnsettledFillsCannotSupplyOpenedUnits() {
        assertRejected(inventory(2, OWNED, List.of(checkpoint(FILLED_ORDER, 5, List.of(FILLED_PART)), CANCELLED_ENTRY)));
        assertRejected(inventory(2, OWNED, List.of(checkpoint(FILLED_ORDER, 2, List.of(FILLED_PART)), CANCELLED_ENTRY)));
        assertRejected(inventory(2, OWNED, List.of(checkpoint(FILLED_ORDER, 5,
                List.of(FILLED_PART, trade(FILLED_ORDER, "trade-2", Long.MAX_VALUE, FIRST_FILL))), CANCELLED_ENTRY)));
        assertRejected(inventory(2, OWNED, List.of(FILLED_ENTRY, checkpoint(CANCELLED_ORDER, 0, List.of()))));
        assertRejected(inventory(2, OWNED, List.of(FILLED_ENTRY,
                checkpoint(CANCELLED_ORDER, 5, List.of(trade(CANCELLED_ORDER, "trade-1", 5, FIRST_FILL))))));

        var unsettled = settled(CANCELLED, OrderState.PARTIALLY_FILLED, 5, 9, "broker-11");
        assertRejected(inventory(2, OWNED,
                List.of(FILLED_ENTRY, checkpoint(unsettled, 3, List.of(CANCELLED_PART)))));
    }

    @Test
    void calendarAndFrozenTimesFenceOrdersAndFills() {
        assertRejected(new FrozenInventory(SCOPE, "0".repeat(64), CAPTURED_AT, 2, OWNED, RECONCILED_ENTRIES));
        assertRejected(new FrozenInventory(SCOPE, CALENDAR.fingerprint(), CLOSE.minusSeconds(1), 2, OWNED, RECONCILED_ENTRIES));
        assertRejected(new FrozenInventory(SCOPE, CALENDAR.fingerprint(), CLOCK.instant().plusSeconds(1),
                2, OWNED, RECONCILED_ENTRIES));
        for (var invalidTime : List.of(OPEN.minusSeconds(1), FILLED_ORDER.createdAt().minusNanos(1), CLOSE)) {
            assertRejected(inventory(2, OWNED, List.of(checkpoint(FILLED_ORDER, 5,
                    List.of(FILLED_PART, trade(FILLED_ORDER, "trade-2", 3, invalidTime))), CANCELLED_ENTRY)));
        }
        for (var invalidReconciliation : List.of(FILLED_ORDER.updatedAt().minusNanos(1), CAPTURED_AT.plusNanos(1))) {
            assertRejected(inventory(2, OWNED,
                    List.of(new ReconciledEntry(SCOPE, FILLED_ORDER, invalidReconciliation, 5, FILLED_ENTRY.fills()),
                            CANCELLED_ENTRY)));
        }
    }

    @Test
    void wholeSecondFillCanMatchTheSubsecondOrderCreationCheckpoint() {
        var order = new OrderRecord(FILLED_ORDER.id(), FILLED_ORDER.command(), FILLED_ORDER.state(),
                FILLED_ORDER.brokerOrderId(), FILLED_ORDER.brokerCorrelationId(), FILLED_ORDER.failureCategory(),
                FILLED_ORDER.createdAt().plusNanos(1), FILLED_ORDER.updatedAt(), FILLED_ORDER.version());
        var entry = checkpoint(order, 5, List.of(trade(order, "trade-1", 5, FILLED_ORDER.createdAt())));
        var rows = inventory(2, OWNED, List.of(entry, CANCELLED_ENTRY));
        var inventory = new ReconciledEodInventory(scope -> Optional.of(rows), CALENDAR, CLOCK);

        var result = inventory.readApproved(SCOPE).orElseThrow();
        assertTrue(result.evidence().positions().contains(position(FILLED, 7, 5)));
    }

    private static void assertRejected(FrozenInventory rows) {
        var inventory = new ReconciledEodInventory(scope -> Optional.of(rows), CALENDAR, CLOCK);
        assertTrue(inventory.readApproved(SCOPE).isEmpty(), rows::toString);
    }

    private static FrozenInventory inventory(int count, List<Candidate> owned, List<ReconciledEntry> reconciled) {
        return new FrozenInventory(SCOPE, CALENDAR.fingerprint(), CAPTURED_AT, count, owned, reconciled);
    }

    private static Position position(Candidate candidate, long version, long openedUnits) {
        return new Position(new PositionKey(SCOPE.accountId(), candidate.initialTerms().instrumentId(), DATE),
                candidate, new EntryBasis(version, openedUnits));
    }

    private static Candidate candidate(long order, long instrument) {
        return new Candidate(SCOPE.accountId(), SCOPE.sessionId(), new OrderId(id(order)),
                terms("owned-buy-" + order, new InstrumentId(id(instrument)), 4, "100"));
    }

    private static OrderRecord settled(Candidate candidate, OrderState state, long orderQuantity, long version,
                                       String brokerOrderId) {
        var terms = terms(candidate.initialTerms().idempotencyKey(), candidate.initialTerms().instrumentId(),
                orderQuantity, "101");
        var correlation = new BrokerCorrelationId(String.format(Locale.ROOT, "%020d",
                candidate.orderId().value().getLeastSignificantBits()));
        return new OrderRecord(candidate.orderId(), terms, state, Optional.of(brokerOrderId),
                Optional.of(correlation), Optional.empty(),
                OPEN.plusSeconds(1), CLOSE, version);
    }

    private static PlaceOrder terms(String key, InstrumentId instrument, long quantity, String price) {
        return new PlaceOrder(key, instrument, OrderSide.BUY, quantity, OrderType.LIMIT,
                OrderProduct.INTRADAY, OrderValidity.DAY, Optional.of(new BigDecimal(price)),
                Optional.empty(), 0, OrderVariety.REGULAR);
    }

    private static ReconciledEntry checkpoint(OrderRecord order, long units, List<BrokerTrade> fills) {
        return new ReconciledEntry(SCOPE, order, RECONCILED, units, fills);
    }

    private static BrokerTrade trade(OrderRecord order, String tradeId, long units, Instant filledAt) {
        return new BrokerTrade(tradeId, order.brokerOrderId().orElseThrow(), Optional.empty(),
                order.command().instrumentId(), Side.BUY, Product.INTRADAY, units, new BigDecimal("99"),
                filledAt, Optional.empty());
    }

    private static UUID id(long value) {
        return new UUID(0, value);
    }
}
