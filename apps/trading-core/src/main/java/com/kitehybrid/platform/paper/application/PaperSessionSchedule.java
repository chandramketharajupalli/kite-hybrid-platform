package com.kitehybrid.platform.paper.application;

import com.kitehybrid.platform.historical.domain.TradingCalendar;
import java.math.BigDecimal;
import java.time.*;
import java.util.Objects;
import java.util.List;

/** Explicit normal-session schedule bound to existing calendar evidence, never a weekday guess. */
public record PaperSessionSchedule(String calendarFingerprint, String approvalReference,
        Instant earliestEntry, Instant entryCutoff, Instant cancelEntries, Instant initiateExits,
        Instant targetDeadline, Instant marketClose, BigDecimal openingEquity) {
    public enum Phase { BEFORE_ENTRY, ENTRY, ENTRY_CLOSED, CANCEL_ENTRIES, EXIT_REQUIRED, TARGET_MISSED, CLOSED }
    public PaperSessionSchedule {
        Objects.requireNonNull(openingEquity);
        if (calendarFingerprint == null || !calendarFingerprint.matches("[0-9a-f]{64}")
                || approvalReference == null || approvalReference.isBlank() || openingEquity.signum() <= 0
                || !earliestEntry.isBefore(entryCutoff) || !entryCutoff.isBefore(cancelEntries)
                || !cancelEntries.isBefore(initiateExits) || !initiateExits.isBefore(targetDeadline)
                || !targetDeadline.isBefore(marketClose)) throw new IllegalArgumentException("Invalid paper schedule");
        var dates=List.of(earliestEntry,entryCutoff,cancelEntries,initiateExits,targetDeadline,marketClose).stream()
                .map(value->value.atZone(TradingCalendar.NSE_ZONE)).toList();
        var times=List.of(LocalTime.of(9,20),LocalTime.of(14,45),LocalTime.of(15,0),LocalTime.of(15,10),LocalTime.of(15,15),LocalTime.of(15,30));
        for(int i=0;i<dates.size();i++) if(!dates.get(i).toLocalDate().equals(dates.getFirst().toLocalDate())
                || !dates.get(i).toLocalTime().equals(times.get(i))) throw new IllegalArgumentException("Approved normal-session stages required");
    }
    public static PaperSessionSchedule normal(TradingCalendar calendar, String approvedFingerprint,
            String approval, LocalDate date, BigDecimal openingEquity) {
        if (!calendar.fingerprint().equals(approvedFingerprint)) throw new IllegalArgumentException("Calendar binding mismatch");
        var day = calendar.day(date);
        if (day.status() != TradingCalendar.Status.EXPECTED_SESSION || day.sessions().size() != 1
                || !day.sessions().getFirst().open().equals(LocalTime.of(9,15))
                || !day.sessions().getFirst().close().equals(LocalTime.of(15,30)))
            throw new IllegalArgumentException("Explicit normal exchange session required");
        return new PaperSessionSchedule(approvedFingerprint, approval, at(date,9,20), at(date,14,45),
                at(date,15,0), at(date,15,10), at(date,15,15), at(date,15,30), openingEquity);
    }
    private static Instant at(LocalDate day, int hour, int minute) {
        return day.atTime(hour,minute).atZone(TradingCalendar.NSE_ZONE).toInstant();
    }
    /** Actual close is the admission boundary; the 15:15 target never invents a liquidation. */
    public PaperAdmissionPolicy.Session admissionSession() {
        return new PaperAdmissionPolicy.Session(earliestEntry, entryCutoff, marketClose, openingEquity);
    }
    public Phase phase(Instant now) {
        if (!now.isBefore(marketClose)) return Phase.CLOSED;
        if (!now.isBefore(targetDeadline)) return Phase.TARGET_MISSED;
        if (!now.isBefore(initiateExits)) return Phase.EXIT_REQUIRED;
        if (!now.isBefore(cancelEntries)) return Phase.CANCEL_ENTRIES;
        if (!now.isBefore(entryCutoff)) return Phase.ENTRY_CLOSED;
        if (!now.isBefore(earliestEntry)) return Phase.ENTRY;
        return Phase.BEFORE_ENTRY;
    }
}
