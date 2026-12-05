package com.kitehybrid.platform.broker.infrastructure.kite;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.kitehybrid.platform.historical.application.HistoricalDataUsePolicy;
import com.kitehybrid.platform.historical.application.OfflineHistoricalPilot;
import com.kitehybrid.platform.historical.domain.BarInterval;
import com.kitehybrid.platform.historical.domain.HistoricalDataException;
import com.kitehybrid.platform.historical.domain.HistoricalFingerprint;
import com.kitehybrid.platform.historical.domain.HistoricalWindow;
import com.kitehybrid.platform.historical.domain.TradingCalendar;
import com.kitehybrid.platform.instrument.application.InstrumentRegistry;
import com.kitehybrid.platform.instrument.domain.ExchangeSymbol;
import com.kitehybrid.platform.instrument.domain.InstrumentType;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.List;

import static com.kitehybrid.platform.historical.domain.HistoricalDataException.Reason.INVALID_REQUEST;
import static com.kitehybrid.platform.historical.domain.HistoricalDataException.Reason.INVALID_RESPONSE;
import static com.kitehybrid.platform.historical.domain.HistoricalDataException.Reason.REFERENCE_UNAVAILABLE;

/** One completed regular session, one historical GET, one in-memory research frame. */
public final class KiteInfyBacktestSample {
    private static final ExchangeSymbol INFY = new ExchangeSymbol("NSE", "INFY");
    private static final TradingCalendar.Session REGULAR = new TradingCalendar.Session(
            LocalTime.of(9, 15), LocalTime.of(15, 30));
    private static final int BAR_COUNT = 75;

    private KiteInfyBacktestSample() { }

    public static byte[] prepareGenuine(KiteSession session, InstrumentRegistry registry,
                                        TradingCalendar calendar, LocalDate date, Clock clock) {
        // This factory denies before credential, registry or transport access under current policy.
        var adapter = KiteHistoricalAdapter.production(session, registry, clock);
        return prepare(adapter, registry, calendar, date, clock, false);
    }

    static byte[] prepareFixture(KiteHistoricalAdapter mockAdapter, InstrumentRegistry registry,
                                 TradingCalendar calendar, LocalDate date, Clock clock) {
        if (!mockAdapter.fixtureTransport()) throw HistoricalDataUsePolicy.denied();
        return prepare(mockAdapter, registry, calendar, date, clock, true);
    }

    private static byte[] prepare(KiteHistoricalAdapter adapter, InstrumentRegistry registry,
                                  TradingCalendar calendar, LocalDate date, Clock clock, boolean synthetic) {
        var day = calendar.day(date);
        var close = date.atTime(REGULAR.close()).atZone(TradingCalendar.NSE_ZONE).toInstant();
        var asOf = clock.instant().truncatedTo(ChronoUnit.MICROS);
        if (day.status() != TradingCalendar.Status.EXPECTED_SESSION
                || !day.sessions().equals(List.of(REGULAR)) || asOf.isBefore(close)) {
            throw new HistoricalDataException(INVALID_REQUEST);
        }

        var snapshot = registry.snapshot();
        var instrument = snapshot.byExchangeAndSymbol().get(INFY);
        if (instrument == null || instrument.type() != InstrumentType.CASH
                || !KiteBrokerIdentity.BROKER_ID.equals(instrument.brokerId().broker())
                || snapshot.refreshedAt().isAfter(asOf)
                || Duration.between(snapshot.refreshedAt(), asOf).compareTo(Duration.ofDays(1)) > 0) {
            throw new HistoricalDataException(REFERENCE_UNAVAILABLE);
        }

        var open = date.atTime(REGULAR.open()).atZone(TradingCalendar.NSE_ZONE).toInstant();
        var window = new HistoricalWindow(instrument.id(), BarInterval.FIVE_MINUTE, open, close);
        var batch = adapter.fetch(window);
        if (registry.snapshot() != snapshot || batch.observedAt().isBefore(asOf)
                || batch.observedAt().isAfter(clock.instant())) {
            throw new HistoricalDataException(REFERENCE_UNAVAILABLE);
        }
        var bars = batch.bars();
        if (bars.size() != BAR_COUNT) throw new HistoricalDataException(INVALID_RESPONSE);
        var contentHash = HistoricalFingerprint.bars(bars);
        try {
            new OfflineHistoricalPilot().validate(window, close, bars, calendar, contentHash);
        } catch (IllegalArgumentException invalid) {
            throw new HistoricalDataException(INVALID_RESPONSE);
        }

        var envelope = JsonNodeFactory.instance.objectNode();
        envelope.put("schema_version", "InfyInMemoryBacktest.v1");
        var series = envelope.putObject("series");
        series.put("exchange", instrument.exchange());
        series.put("symbol", instrument.tradingSymbol());
        series.put("instrument_token", instrument.brokerId().value());
        series.put("interval", "5minute");
        series.put("source", synthetic ? "SYNTHETIC_FIXTURE" : batch.source());
        series.put("synthetic", synthetic);
        series.put("source_hash", contentHash);
        series.put("master_hash", HistoricalFingerprint.sha256(instrument + "|" + snapshot.refreshedAt()));
        series.put("calendar_hash", calendar.fingerprint());
        series.put("as_of", asOf.toString());
        series.put("from_inclusive", open.toString());
        series.put("to_exclusive", close.toString());
        series.put("corporate_actions_reviewed", synthetic);
        var session = series.putArray("sessions").addObject();
        session.put("start", open.toString());
        session.put("end", close.toString());
        var candles = series.putArray("bars");
        for (var bar : bars) {
            var candle = candles.addObject();
            candle.put("start", bar.startTime().toString());
            candle.put("open", bar.open().toPlainString());
            candle.put("high", bar.high().toPlainString());
            candle.put("low", bar.low().toPlainString());
            candle.put("close", bar.close().toPlainString());
            candle.put("volume", bar.volume());
            candle.putNull("open_interest");
        }
        return envelope.toString().getBytes(StandardCharsets.UTF_8);
    }
}
