package com.kitehybrid.platform.orb.domain;

import com.kitehybrid.platform.historical.domain.TradingCalendar;
import com.kitehybrid.platform.instrument.domain.Instrument;
import com.kitehybrid.platform.instrument.domain.InstrumentSnapshot;
import com.kitehybrid.platform.instrument.domain.InstrumentType;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Optional;
import java.util.TreeMap;

/** Selects one exact NFO NIFTY option from the current master and a reviewed session calendar. */
public final class NiftyOrbContractSelector {
    private static final String WEEKLY_MONTH_CODES = "123456789OND";
    private static final DateTimeFormatter MONTHLY_EXPIRY = DateTimeFormatter.ofPattern("uuMMM", Locale.ENGLISH);

    private NiftyOrbContractSelector() {}

    public static Optional<Instrument> select(InstrumentSnapshot snapshot, TradingCalendar calendar,
                                               InstrumentType optionType, BigDecimal underlyingPrice, Instant now) {
        if (snapshot == null || calendar == null || underlyingPrice == null || now == null
                || underlyingPrice.signum() <= 0 || !isOption(optionType)) {
            return Optional.empty();
        }
        LocalDate today = now.atZone(TradingCalendar.NSE_ZONE).toLocalDate();
        Instant refreshedAt = snapshot.refreshedAt();
        if (snapshot.version() == 0 || refreshedAt.isAfter(now)
                || !refreshedAt.atZone(TradingCalendar.NSE_ZONE).toLocalDate().equals(today)
                || calendar.day(today).status() != TradingCalendar.Status.EXPECTED_SESSION) {
            return Optional.empty();
        }

        var optionsByExpiry = new TreeMap<LocalDate, TreeMap<BigDecimal, Instrument>>();
        for (Instrument instrument : snapshot.byId().values()) {
            if (instrument.type() != optionType || !isNiftyOption(instrument)) {
                continue;
            }
            LocalDate expiry = instrument.expiry().orElseThrow();
            if (!expiry.isAfter(today)) {
                continue;
            }
            var strikes = optionsByExpiry.computeIfAbsent(expiry, day -> new TreeMap<>());
            if (strikes.putIfAbsent(instrument.strike().orElseThrow(), instrument) != null) {
                return Optional.empty();
            }
        }

        LocalDate nextDate = today.plusDays(1);
        int futureSessions = 0;
        for (var entry : optionsByExpiry.entrySet()) {
            LocalDate expiry = entry.getKey();
            while (!nextDate.isAfter(expiry)) {
                switch (calendar.day(nextDate).status()) {
                    case UNKNOWN_SESSION -> { return Optional.empty(); }
                    case EXPECTED_SESSION -> futureSessions++;
                    case NON_TRADING_DAY -> { }
                }
                nextDate = nextDate.plusDays(1);
            }
            if (calendar.day(expiry).status() != TradingCalendar.Status.EXPECTED_SESSION) {
                return Optional.empty();
            }
            if (futureSessions >= 2) {
                return Optional.of(nearestStrike(entry.getValue(), underlyingPrice));
            }
        }
        return Optional.empty();
    }

    private static Instrument nearestStrike(TreeMap<BigDecimal, Instrument> strikes, BigDecimal underlyingPrice) {
        var lower = strikes.floorEntry(underlyingPrice);
        var higher = strikes.ceilingEntry(underlyingPrice);
        // At the midpoint, consistently select the lower available strike.
        if (higher == null || (lower != null && underlyingPrice.subtract(lower.getKey())
                .compareTo(higher.getKey().subtract(underlyingPrice)) <= 0)) {
            return lower.getValue();
        }
        return higher.getValue();
    }

    private static boolean isOption(InstrumentType type) {
        return type == InstrumentType.CALL_OPTION || type == InstrumentType.PUT_OPTION;
    }

    public static boolean isNiftyOption(Instrument instrument) {
        if (instrument == null || !isOption(instrument.type()) || !"NFO".equals(instrument.exchange())
                || !"ZERODHA".equals(instrument.brokerId().broker())) {
            return false;
        }
        String token = instrument.brokerId().value();
        BigDecimal strike = instrument.strike().orElseThrow();
        if (!token.matches("[1-9][0-9]{0,9}") || Long.parseLong(token) > 0xffff_ffffL
                || strike.signum() <= 0 || strike.scale() > 0 || (long) strike.precision() - strike.scale() > 16) {
            return false;
        }

        // The registry stores the exact broker symbol but no underlying-name field.
        // Match the entire symbol against the independent expiry, strike, and option type fields.
        LocalDate expiry = instrument.expiry().orElseThrow();
        String suffix = strike.toPlainString() + (instrument.type() == InstrumentType.CALL_OPTION ? "CE" : "PE");
        String monthly = "NIFTY" + expiry.format(MONTHLY_EXPIRY).toUpperCase(Locale.ROOT) + suffix;
        char monthCode = WEEKLY_MONTH_CODES.charAt(expiry.getMonthValue() - 1);
        String weekly = String.format(Locale.ROOT, "NIFTY%02d%c%02d%s",
                Math.floorMod(expiry.getYear(), 100), monthCode, expiry.getDayOfMonth(), suffix);
        return monthly.equals(instrument.tradingSymbol()) || weekly.equals(instrument.tradingSymbol());
    }
}
