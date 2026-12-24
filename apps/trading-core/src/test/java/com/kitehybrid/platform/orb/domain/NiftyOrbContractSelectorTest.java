package com.kitehybrid.platform.orb.domain;

import com.kitehybrid.platform.historical.domain.TradingCalendar;
import com.kitehybrid.platform.instrument.domain.BrokerInstrumentId;
import com.kitehybrid.platform.instrument.domain.Instrument;
import com.kitehybrid.platform.instrument.domain.InstrumentSnapshot;
import com.kitehybrid.platform.instrument.domain.InstrumentType;
import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.HashMap;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import static com.kitehybrid.platform.historical.domain.TradingCalendar.Status.EXPECTED_SESSION;
import static com.kitehybrid.platform.historical.domain.TradingCalendar.Status.NON_TRADING_DAY;
import static com.kitehybrid.platform.instrument.domain.InstrumentType.CALL_OPTION;
import static com.kitehybrid.platform.instrument.domain.InstrumentType.PUT_OPTION;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NiftyOrbContractSelectorTest {
    private static final Instant NOW = Instant.parse("2026-12-21T04:05:00Z");
    private static final Instant REFRESHED = Instant.parse("2026-12-21T03:15:00Z");
    private static final LocalDate TODAY = LocalDate.parse("2026-12-21");
    private static final LocalDate NEXT_SESSION = LocalDate.parse("2026-12-22");
    private static final LocalDate DEC_EXPIRY = LocalDate.parse("2026-12-29");
    private static final LocalDate JAN_EXPIRY = LocalDate.parse("2027-01-05");
    private static final TradingCalendar.Day SESSION = new TradingCalendar.Day(EXPECTED_SESSION,
            List.of(new TradingCalendar.Session(LocalTime.of(9, 15), LocalTime.of(15, 30))));
    private static final TradingCalendar.Day CLOSED = new TradingCalendar.Day(NON_TRADING_DAY, List.of());

    @Test void selectsNearestEligibleExpiryThenStrikeAndBreaksAnAtmTieTowardLowerStrike() {
        var today = option("1", "NIFTY26D2125550CE", TODAY, "25550", CALL_OPTION);
        var next = option("2", "NIFTY26D2225550CE", NEXT_SESSION, "25550", CALL_OPTION);
        var lower = option("3", "NIFTY26DEC25500CE", DEC_EXPIRY, "25500", CALL_OPTION);
        var higher = option("4", "NIFTY26DEC25600CE", DEC_EXPIRY, "25600", CALL_OPTION);
        var later = option("5", "NIFTY2710525550CE", JAN_EXPIRY, "25550", CALL_OPTION);
        var snapshot = InstrumentSnapshot.validated(List.of(today, next, lower, higher, later), 1, REFRESHED);

        Instrument selected = select(snapshot, calendar(), CALL_OPTION, "25550").orElseThrow();
        assertEquals(lower, selected);
        assertEquals("NFO", selected.exchange());
        assertEquals("NIFTY26DEC25500CE", selected.tradingSymbol());
        assertEquals(DEC_EXPIRY, selected.expiry().orElseThrow());
        assertEquals(CALL_OPTION, selected.type());
        assertEquals("3", selected.brokerId().value());
        assertEquals(65, selected.lotSize());
        assertEquals(new BigDecimal("0.05"), selected.tickSize());
        assertEquals(Optional.of(higher), select(snapshot, calendar(), CALL_OPTION, "25580"));
    }

    @Test void weeklyPutSelectionRejectsOtherRootsTypesVenuesAndMismatchedSymbolFields() {
        var expected = option("6", "NIFTY26D2925400PE", DEC_EXPIRY, "25400", PUT_OPTION);
        var nextNifty = option("7", "NIFTYNXT5026D2925500PE", DEC_EXPIRY, "25500", PUT_OPTION);
        var call = option("8", "NIFTY26D2925500CE", DEC_EXPIRY, "25500", CALL_OPTION);
        var wrongDate = option("9", "NIFTY26D2825500PE", DEC_EXPIRY, "25500", PUT_OPTION);
        var wrongStrike = option("10", "NIFTY26D2925600PE", DEC_EXPIRY, "25500", PUT_OPTION);
        var wrongType = option("11", "NIFTY26DEC25500CE", DEC_EXPIRY, "25500", PUT_OPTION);
        var wrongVenue = Instrument.create(new BrokerInstrumentId("ZERODHA", "12"),
                "NIFTY26DEC25500PE", "BFO", "OPTIONS", PUT_OPTION, Optional.of(DEC_EXPIRY),
                Optional.of(new BigDecimal("25500")), new BigDecimal("0.05"), 65);
        var wrongBroker = Instrument.create(new BrokerInstrumentId("OTHER", "13"),
                "NIFTY26DEC25500PE", "NFO", "OPTIONS", PUT_OPTION, Optional.of(DEC_EXPIRY),
                Optional.of(new BigDecimal("25500")), new BigDecimal("0.05"), 65);
        var snapshot = InstrumentSnapshot.validated(
                List.of(expected, nextNifty, call, wrongDate, wrongStrike, wrongType, wrongVenue, wrongBroker),
                1, REFRESHED);

        assertEquals(Optional.of(expected), select(snapshot, calendar(), PUT_OPTION, "25500"));
    }

    @Test void rejectsStaleOrFutureMasterAndUnknownCalendarCoverage() {
        var option = option("3", "NIFTY26DEC25500CE", DEC_EXPIRY, "25500", CALL_OPTION);
        var stale = InstrumentSnapshot.validated(List.of(option), 1, REFRESHED.minusSeconds(86400));
        var future = InstrumentSnapshot.validated(List.of(option), 1, NOW.plusSeconds(1));
        var valid = InstrumentSnapshot.validated(List.of(option), 1, REFRESHED);
        var missingDay = new HashMap<>(calendar().days());
        missingDay.remove(LocalDate.parse("2026-12-25"));

        assertTrue(select(stale, calendar(), CALL_OPTION, "25500").isEmpty());
        assertTrue(select(future, calendar(), CALL_OPTION, "25500").isEmpty());
        assertTrue(select(InstrumentSnapshot.empty(), calendar(), CALL_OPTION, "25500").isEmpty());
        assertTrue(select(valid, new TradingCalendar("mock", "test", missingDay), CALL_OPTION, "25500").isEmpty());
    }

    @Test void countsFutureTradingSessionsRatherThanCalendarDates() {
        var expiration = LocalDate.parse("2026-12-23");
        var next = option("14", "NIFTY26D2325500CE", expiration, "25500", CALL_OPTION);
        var later = option("15", "NIFTY26DEC25500CE", DEC_EXPIRY, "25500", CALL_OPTION);
        var days = new HashMap<>(calendar().days());
        days.put(NEXT_SESSION, CLOSED);
        var calendarWithHoliday = new TradingCalendar("mock", "test", days);
        var snapshot = InstrumentSnapshot.validated(List.of(next, later), 1, REFRESHED);

        assertEquals(Optional.of(later), select(snapshot, calendarWithHoliday, CALL_OPTION, "25500"));
        days.put(expiration, CLOSED);
        assertTrue(select(snapshot, new TradingCalendar("mock", "test", days), CALL_OPTION, "25500").isEmpty());
    }

    @Test void rejectsAmbiguousContractsAtOneStrikeAndInvalidTokens() {
        var a = option("16", "NIFTY26DEC25500CE", DEC_EXPIRY, "25500", CALL_OPTION);
        var b = option("17", "NIFTY26D2925500CE", DEC_EXPIRY, "25500", CALL_OPTION);
        var invalidToken = option("4294967296", "NIFTY26DEC25600CE", DEC_EXPIRY, "25600", CALL_OPTION);

        assertTrue(select(InstrumentSnapshot.validated(List.of(a, b), 1, REFRESHED),
                calendar(), CALL_OPTION, "25500").isEmpty());
        assertTrue(select(InstrumentSnapshot.validated(List.of(invalidToken), 1, REFRESHED),
                calendar(), CALL_OPTION, "25600").isEmpty());
    }

    private static Optional<Instrument> select(InstrumentSnapshot snapshot, TradingCalendar calendar,
                                                InstrumentType type, String price) {
        return NiftyOrbContractSelector.select(snapshot, calendar, type, new BigDecimal(price), NOW);
    }

    private static Instrument option(String token, String symbol, LocalDate expiry, String strike,
                                     InstrumentType type) {
        return Instrument.create(new BrokerInstrumentId("ZERODHA", token), symbol, "NFO", "OPTIONS", type,
                Optional.of(expiry), Optional.of(new BigDecimal(strike)), new BigDecimal("0.05"), 65);
    }

    private static TradingCalendar calendar() {
        var days = new HashMap<LocalDate, TradingCalendar.Day>();
        for (LocalDate date = TODAY; !date.isAfter(JAN_EXPIRY); date = date.plusDays(1)) {
            boolean weekend = date.getDayOfWeek() == DayOfWeek.SATURDAY || date.getDayOfWeek() == DayOfWeek.SUNDAY;
            days.put(date, weekend || date.equals(LocalDate.parse("2026-12-25")) ? CLOSED : SESSION);
        }
        return new TradingCalendar("mock", "test", days);
    }
}
