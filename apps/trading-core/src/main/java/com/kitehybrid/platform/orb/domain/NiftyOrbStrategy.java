package com.kitehybrid.platform.orb.domain;

import com.kitehybrid.platform.historical.domain.TradingCalendar;
import com.kitehybrid.platform.instrument.domain.Instrument;
import com.kitehybrid.platform.instrument.domain.InstrumentType;
import com.kitehybrid.platform.shared.domain.Identifiers.InstrumentId;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Signal rules for the regular NSE session, independent of order execution. */
public final class NiftyOrbStrategy {
    public static final LocalTime OPEN = LocalTime.of(9, 15);
    public static final LocalTime RANGE_END = LocalTime.of(9, 30);
    public static final LocalTime FIRST_ENTRY = LocalTime.of(9, 35);
    public static final LocalTime LAST_ENTRY = LocalTime.of(11, 30);
    public static final LocalTime EOD_EXIT = LocalTime.of(15, 5);
    public static final LocalTime FLAT_TARGET = LocalTime.of(15, 15);
    public static final LocalTime ESCALATE = LocalTime.of(15, 20);
    private static final Duration INTERVAL = Duration.ofMinutes(5);
    private static final BigDecimal DEFAULT_BREAKOUT_BUFFER = BigDecimal.valueOf(5);

    public record Bar(InstrumentId instrumentId, Instant start, Instant end, BigDecimal high,
                      BigDecimal low, BigDecimal close, boolean complete) {
        public Bar {
            Objects.requireNonNull(instrumentId);
            Objects.requireNonNull(start);
            Objects.requireNonNull(end);
            Objects.requireNonNull(high);
            Objects.requireNonNull(low);
            Objects.requireNonNull(close);
            if (!start.plus(INTERVAL).equals(end) || low.signum() <= 0
                    || high.compareTo(close) < 0 || low.compareTo(close) > 0) {
                throw new IllegalArgumentException("Invalid index bar");
            }
        }
    }

    public record Range(InstrumentId instrumentId, LocalDate date, BigDecimal high, BigDecimal low) {
        public Range {
            Objects.requireNonNull(instrumentId);
            Objects.requireNonNull(date);
            Objects.requireNonNull(high);
            Objects.requireNonNull(low);
            if (low.signum() <= 0 || high.compareTo(low) < 0) {
                throw new IllegalArgumentException("Invalid opening range");
            }
        }
    }

    public record Breakout(InstrumentType type, BigDecimal underlyingClose, Instant confirmedAt) {}

    private final InstrumentId index;
    private final Duration maxSignalAge;
    private final BigDecimal maxChase;
    private final BigDecimal breakoutBuffer;

    public NiftyOrbStrategy(Instrument index, Duration maxSignalAge, BigDecimal maxChase) {
        this(index, maxSignalAge, maxChase, DEFAULT_BREAKOUT_BUFFER);
    }

    public NiftyOrbStrategy(Instrument index, Duration maxSignalAge, BigDecimal maxChase, BigDecimal breakoutBuffer) {
        if (index.type() != InstrumentType.INDEX || !index.exchange().equals("NSE")
                || !index.tradingSymbol().equals("NIFTY 50") || !index.brokerId().broker().equals("ZERODHA")
                || maxSignalAge.isNegative() || maxSignalAge.compareTo(INTERVAL) >= 0
                || breakoutBuffer.signum() <= 0 || maxChase.compareTo(breakoutBuffer) <= 0) {
            throw new IllegalArgumentException("Invalid NIFTY ORB signal scope");
        }
        this.index = index.id();
        this.maxSignalAge = maxSignalAge;
        this.maxChase = maxChase;
        this.breakoutBuffer = breakoutBuffer;
    }

    public Optional<Range> openingRange(TradingCalendar calendar, LocalDate date, List<Bar> bars, Instant now) {
        var day = calendar.day(date);
        if (!date.equals(date(now)) || bars.size() != 3 || now.isBefore(at(date, RANGE_END))
                || !day.sessions().equals(List.of(new TradingCalendar.Session(OPEN, LocalTime.of(15, 30))))) {
            return Optional.empty();
        }
        Instant expectedStart = at(date, OPEN);
        BigDecimal high = bars.getFirst().high();
        BigDecimal low = bars.getFirst().low();
        for (Bar bar : bars) {
            if (!bar.instrumentId().equals(index) || !bar.complete() || !bar.start().equals(expectedStart)) {
                return Optional.empty();
            }
            high = high.max(bar.high());
            low = low.min(bar.low());
            expectedStart = bar.end();
        }
        return Optional.of(new Range(index, date, high, low));
    }

    public Optional<Breakout> breakout(Range range, Bar bar, Instant now) {
        if (!supports(range, bar, now) || time(bar.end()).isBefore(FIRST_ENTRY)
                || time(now).isAfter(LAST_ENTRY)) {
            return Optional.empty();
        }
        BigDecimal up = bar.close().subtract(range.high());
        BigDecimal down = range.low().subtract(bar.close());
        if (up.compareTo(breakoutBuffer) > 0 && up.compareTo(maxChase) <= 0) {
            return Optional.of(new Breakout(InstrumentType.CALL_OPTION, bar.close(), bar.end()));
        }
        if (down.compareTo(breakoutBuffer) > 0 && down.compareTo(maxChase) <= 0) {
            return Optional.of(new Breakout(InstrumentType.PUT_OPTION, bar.close(), bar.end()));
        }
        return Optional.empty();
    }

    public boolean backInside(Range range, Bar bar, Instant now) {
        return supports(range, bar, now) && !time(bar.end()).isBefore(FIRST_ENTRY)
                && bar.close().compareTo(range.low()) >= 0 && bar.close().compareTo(range.high()) <= 0;
    }

    private boolean supports(Range range, Bar bar, Instant now) {
        LocalTime end = time(bar.end());
        return range.instrumentId().equals(index) && bar.instrumentId().equals(index) && bar.complete()
                && range.date().equals(date(now)) && range.date().equals(date(bar.end()))
                && end.getMinute() % 5 == 0 && end.getSecond() == 0 && end.getNano() == 0
                && !bar.end().isAfter(now) && Duration.between(bar.end(), now).compareTo(maxSignalAge) <= 0;
    }

    public static LocalDate date(Instant instant) { return instant.atZone(TradingCalendar.NSE_ZONE).toLocalDate(); }
    public static LocalTime time(Instant instant) { return instant.atZone(TradingCalendar.NSE_ZONE).toLocalTime(); }
    public static Instant at(LocalDate date, LocalTime time) {
        return date.atTime(time).atZone(TradingCalendar.NSE_ZONE).toInstant();
    }
}
