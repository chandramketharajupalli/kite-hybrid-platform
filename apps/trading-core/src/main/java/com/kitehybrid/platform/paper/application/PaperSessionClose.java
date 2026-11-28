package com.kitehybrid.platform.paper.application;

import com.kitehybrid.platform.paper.domain.PaperAccount;
import java.time.*;
import java.util.Objects;

/** Immutable evidence of a reconciled flat close; a later ledger mutation invalidates its rollover authority. */
public record PaperSessionClose(String version, PaperAccount.Id accountId, LocalDate sessionDay,
        String calendarFingerprint, Instant marketClose, long ledgerRevision, String ledgerStateHash,
        boolean unresolvedReviewed, String reviewReference, Instant recordedAt,long proofRevision) {
    public static final String VERSION="PaperSessionClose.v1";
    public PaperSessionClose(String version,PaperAccount.Id accountId,LocalDate sessionDay,String calendarFingerprint,
            Instant marketClose,long ledgerRevision,String ledgerStateHash,boolean unresolvedReviewed,String reviewReference,Instant recordedAt){
        this(version,accountId,sessionDay,calendarFingerprint,marketClose,ledgerRevision,ledgerStateHash,unresolvedReviewed,reviewReference,recordedAt,0);
    }
    public PaperSessionClose {
        Objects.requireNonNull(accountId);Objects.requireNonNull(sessionDay);Objects.requireNonNull(marketClose);
        Objects.requireNonNull(recordedAt);Objects.requireNonNull(reviewReference);
        if(!VERSION.equals(version)||calendarFingerprint==null||!calendarFingerprint.matches("[0-9a-f]{64}")
                ||ledgerStateHash==null||!ledgerStateHash.matches("[0-9a-f]{64}")||ledgerRevision<0||proofRevision<0
                ||recordedAt.isBefore(marketClose)||!sessionDay.equals(marketClose.atZone(com.kitehybrid.platform.historical.domain.TradingCalendar.NSE_ZONE).toLocalDate())
                ||(unresolvedReviewed&&reviewReference.isBlank()))throw new IllegalArgumentException("Invalid paper session close proof");
    }
}
