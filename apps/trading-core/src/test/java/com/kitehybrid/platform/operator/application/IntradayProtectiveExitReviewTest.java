package com.kitehybrid.platform.operator.application;

import com.kitehybrid.platform.broker.domain.read.BrokerOrder;
import com.kitehybrid.platform.broker.domain.read.BrokerPosition;
import com.kitehybrid.platform.broker.domain.read.BrokerPositions;
import com.kitehybrid.platform.broker.domain.read.BrokerTrade;
import com.kitehybrid.platform.broker.domain.read.TradingReadTypes;
import com.kitehybrid.platform.historical.domain.TradingCalendar;
import com.kitehybrid.platform.instrument.domain.BrokerInstrumentId;
import com.kitehybrid.platform.instrument.domain.Instrument;
import com.kitehybrid.platform.instrument.domain.InstrumentType;
import com.kitehybrid.platform.marketdata.domain.Tick;
import com.kitehybrid.platform.operator.application.CandidateOrderLifecycle.Candidate;
import com.kitehybrid.platform.operator.application.IntradayProtectiveExitReview.Decision;
import com.kitehybrid.platform.operator.application.IntradayProtectiveExitReview.Observation;
import com.kitehybrid.platform.operator.application.IntradayProtectiveExitReview.Status;
import com.kitehybrid.platform.operator.application.IntradayProtectiveExitReview.Window;
import com.kitehybrid.platform.order.domain.OrderRecord;
import com.kitehybrid.platform.order.domain.OrderState;
import com.kitehybrid.platform.order.domain.command.OrderProduct;
import com.kitehybrid.platform.order.domain.command.OrderSide;
import com.kitehybrid.platform.order.domain.command.OrderType;
import com.kitehybrid.platform.order.domain.command.OrderValidity;
import com.kitehybrid.platform.order.domain.command.OrderVariety;
import com.kitehybrid.platform.order.domain.command.PlaceOrder;
import com.kitehybrid.platform.shared.application.ExecutionSession;
import com.kitehybrid.platform.shared.domain.BrokerCorrelationId;
import com.kitehybrid.platform.shared.domain.Identifiers.OrderId;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class IntradayProtectiveExitReviewTest {
    private static final UUID ACCOUNT = UUID.fromString("d72a7839-0135-44f3-81c6-a0f13f628830");
    private static final UUID SESSION = UUID.fromString("58181934-f147-4c43-b6c8-c74cb42e03d4");
    private static final OrderId ORDER = new OrderId(UUID.fromString("92291e65-290e-41e2-bcb9-b328c56b7f41"));
    private static final BrokerCorrelationId CORRELATION = new BrokerCorrelationId("fixturecorrelation02");
    private static final String BROKER_ORDER = "mock-reviewed-entry";
    private static final LocalDate DATE = LocalDate.of(2026, 12, 18);
    private static final Instant ENTRY_AT = at(10, 0);
    private static final Instant FIRST_FILL = ENTRY_AT.plusSeconds(2);
    private static final Instant LAST_FILL = ENTRY_AT.plusSeconds(4);
    private static final Instant NOW = at(10, 15);
    private static final BigDecimal PRICE_LIMIT = new BigDecimal("110");
    private static final Instrument INSTRUMENT = Instrument.create(new BrokerInstrumentId("fixture", "infy-fixture"),
            "INFY", "NSE", "CASH", InstrumentType.CASH, Optional.empty(), Optional.empty(), new BigDecimal("0.05"), 1);
    private static final TradingCalendar CALENDAR = new TradingCalendar("exit-fixture-v1", "explicit mock exchange schedule",
            Map.of(DATE, new TradingCalendar.Day(TradingCalendar.Status.EXPECTED_SESSION,
                    List.of(new TradingCalendar.Session(LocalTime.of(9, 15), LocalTime.of(15, 30))))));
    private static final Window WINDOW = new Window(DATE, CALENDAR.fingerprint(), at(15, 10), at(15, 15));
    private static final Decision UNVERIFIED = new Decision(Status.UNVERIFIED, 0);

    @ParameterizedTest
    @CsvSource({"98.00, STOP_LOSS", "98.05, HOLD", "101.95, HOLD", "102.00, TARGET"})
    void usesAllVerifiedFillsForTheFrozenStopAndTarget(String mark, Status expected) {
        var entry = entry(OrderState.FILLED, 3);
        assertEquals(new Decision(expected, 3), assess(entry, INSTRUMENT, CALENDAR, WINDOW,
                observed(entry, NOW, Optional.of(tick(mark, NOW)))));
    }

    @ParameterizedTest
    @CsvSource({"15, 10, SQUARE_OFF_REQUIRED", "15, 15, SQUARE_OFF_TARGET_MISSED", "15, 30, SESSION_CLOSED_WITH_EXPOSURE"})
    void distinguishesSquareOffFromADeadlineMissAndAnUnclosedExposure(int hour, int minute, Status status) {
        var entry = entry(OrderState.FILLED, 3);
        var now = at(hour, minute);
        assertEquals(new Decision(status, 3), assess(entry, INSTRUMENT, CALENDAR, WINDOW,
                observed(entry, now, Optional.empty())));
    }

    @Test void aCancelledPartialEntryCanReviewOnlyItsVerifiedOwnedFillQuantity() {
        var entry = entry(OrderState.CANCELLED, 5);
        var base = observed(entry, NOW, Optional.of(tick("98.00", NOW)));
        var observedWithDuplicate = new Observation(ACCOUNT, SESSION, NOW, base.positions(), base.orders(),
                List.of(base.trades().getFirst(), base.trades().getFirst(), base.trades().getLast()), base.mark());

        assertEquals(new Decision(Status.STOP_LOSS, 3), assess(entry, INSTRUMENT, CALENDAR, WINDOW, observedWithDuplicate));
        var inconsistentQuantity = new Observation(ACCOUNT, SESSION, NOW, position(4), base.orders(), base.trades(), base.mark());
        assertEquals(UNVERIFIED, assess(entry, INSTRUMENT, CALENDAR, WINDOW, inconsistentQuantity));
    }

    @Test void conflictingFillsAndAnExistingOpenOrderPreventAProtectiveReview() {
        var entry = entry(OrderState.FILLED, 3);
        var base = observed(entry, NOW, Optional.of(tick("98.00", NOW)));
        var conflicting = new Observation(ACCOUNT, SESSION, NOW, base.positions(), base.orders(),
                List.of(base.trades().getFirst(), trade("mock-fill-1", 2, "96", FIRST_FILL), base.trades().getLast()), base.mark());
        assertEquals(UNVERIFIED, assess(entry, INSTRUMENT, CALENDAR, WINDOW, conflicting));

        var pending = new BrokerOrder("mock-pending-exit", Optional.empty(), Optional.empty(), INSTRUMENT.id(),
                TradingReadTypes.Side.SELL, TradingReadTypes.OrderType.LIMIT, TradingReadTypes.Product.INTRADAY,
                TradingReadTypes.Validity.DAY, TradingReadTypes.Variety.REGULAR, TradingReadTypes.OrderStatus.OPEN,
                1, 0, 1, 0, 0, BigDecimal.valueOf(98), BigDecimal.ZERO, BigDecimal.ZERO, NOW,
                Optional.empty(), Optional.empty(), Optional.of(NOW));
        var ambiguous = new Observation(ACCOUNT, SESSION, NOW, base.positions(),
                List.of(base.orders().getFirst(), pending), base.trades(), base.mark());
        assertEquals(UNVERIFIED, assess(entry, INSTRUMENT, CALENDAR, WINDOW, ambiguous));
    }

    @Test void checksAccountSessionCalendarAndMarkFreshness() {
        var entry = entry(OrderState.FILLED, 3);
        var base = observed(entry, NOW, Optional.of(tick("98", NOW)));
        assertEquals(UNVERIFIED, assess(entry, INSTRUMENT, CALENDAR,
                new Window(DATE, "different-calendar", WINDOW.squareOffAt(), WINDOW.targetAt()), base));
        assertEquals(UNVERIFIED, assess(entry, INSTRUMENT, CALENDAR,
                new Window(DATE, CALENDAR.fingerprint(), WINDOW.squareOffAt(), at(15, 31)), base));
        assertEquals(UNVERIFIED, assess(entry, INSTRUMENT, CALENDAR, WINDOW,
                new Observation(UUID.randomUUID(), SESSION, NOW, base.positions(), base.orders(), base.trades(), base.mark())));
        assertEquals(UNVERIFIED, assess(entry, INSTRUMENT, CALENDAR, WINDOW,
                new Observation(ACCOUNT, UUID.randomUUID(), NOW, base.positions(), base.orders(), base.trades(), base.mark())));
        assertEquals(UNVERIFIED, assess(entry, INSTRUMENT, CALENDAR, WINDOW,
                observed(entry, NOW, Optional.of(tick("98", NOW.minusSeconds(10))))));
    }

    @Test void receiveTimeAloneCannotEstablishAFreshExchangeMark() {
        var entry = entry(OrderState.FILLED, 3);
        var receivedOnly = new Tick(INSTRUMENT.id(), BigDecimal.valueOf(98), NOW);
        var staleExchange = new Tick(INSTRUMENT.id(), BigDecimal.valueOf(98), NOW, Optional.of(NOW.minusSeconds(10)),
                Optional.empty(), Optional.empty());
        assertEquals(UNVERIFIED, assess(entry, INSTRUMENT, CALENDAR, WINDOW,
                observed(entry, NOW, Optional.of(receivedOnly))));
        assertEquals(UNVERIFIED, assess(entry, INSTRUMENT, CALENDAR, WINDOW,
                observed(entry, NOW, Optional.of(staleExchange))));
    }

    private static Decision assess(OrderRecord entry, Instrument instrument, TradingCalendar calendar,
                                   Window window, Observation observed) {
        var session = mock(ExecutionSession.class);
        when(session.executionIdentity()).thenReturn(Optional.of(SESSION));
        return new IntradayProtectiveExitReview(session, Clock.fixed(observed.observedAt(), ZoneOffset.UTC), Duration.ofSeconds(10))
                .assess(new Candidate(ACCOUNT, SESSION, ORDER, entry.command()), entry, instrument, calendar, window, observed);
    }

    private static OrderRecord entry(OrderState state, long quantity) {
        var terms = new PlaceOrder("reviewed-protective-fixture", INSTRUMENT.id(), OrderSide.BUY,
                quantity, OrderType.LIMIT, OrderProduct.INTRADAY, OrderValidity.DAY,
                Optional.of(PRICE_LIMIT), Optional.empty(), 0, OrderVariety.REGULAR);
        return new OrderRecord(ORDER, terms, state, Optional.of(BROKER_ORDER), Optional.of(CORRELATION),
                Optional.empty(), ENTRY_AT, LAST_FILL.plusSeconds(1), 5);
    }

    private static Observation observed(OrderRecord local, Instant now, Optional<Tick> mark) {
        var status = local.state() == OrderState.FILLED ? TradingReadTypes.OrderStatus.FILLED : TradingReadTypes.OrderStatus.CANCELLED;
        var broker = new BrokerOrder(BROKER_ORDER, Optional.empty(), Optional.empty(), INSTRUMENT.id(),
                TradingReadTypes.Side.BUY, TradingReadTypes.OrderType.LIMIT, TradingReadTypes.Product.INTRADAY,
                TradingReadTypes.Validity.DAY, TradingReadTypes.Variety.REGULAR, status, local.command().quantity(),
                3, 0, local.command().quantity() - 3, 0, PRICE_LIMIT, BigDecimal.ZERO, BigDecimal.valueOf(100), ENTRY_AT,
                Optional.empty(), Optional.of(CORRELATION), Optional.of(LAST_FILL));
        return new Observation(ACCOUNT, SESSION, now, position(3), List.of(broker),
                List.of(trade("mock-fill-1", 2, "95", FIRST_FILL), trade("mock-fill-2", 1, "110", LAST_FILL)), mark);
    }

    private static BrokerPositions position(long quantity) {
        var buy = new BrokerPosition.SideTotals(quantity, BigDecimal.valueOf(100), BigDecimal.valueOf(100 * quantity));
        var sell = new BrokerPosition.SideTotals(0, BigDecimal.ZERO, BigDecimal.ZERO);
        return new BrokerPositions(List.of(new BrokerPosition(INSTRUMENT.id(), TradingReadTypes.Product.INTRADAY,
                quantity, 0, BigDecimal.ONE, BigDecimal.valueOf(100), BigDecimal.ZERO, BigDecimal.valueOf(98),
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                buy, sell, buy, sell)), List.of());
    }

    private static BrokerTrade trade(String id, long quantity, String price, Instant time) {
        return new BrokerTrade(id, BROKER_ORDER, Optional.empty(), INSTRUMENT.id(), TradingReadTypes.Side.BUY,
                TradingReadTypes.Product.INTRADAY, quantity, new BigDecimal(price), time, Optional.empty());
    }

    private static Tick tick(String price, Instant time) {
        return new Tick(INSTRUMENT.id(), new BigDecimal(price), time, Optional.of(time),
                Optional.empty(), Optional.empty());
    }

    private static Instant at(int hour, int minute) {
        return DATE.atTime(hour, minute).atZone(TradingCalendar.NSE_ZONE).toInstant();
    }
}
