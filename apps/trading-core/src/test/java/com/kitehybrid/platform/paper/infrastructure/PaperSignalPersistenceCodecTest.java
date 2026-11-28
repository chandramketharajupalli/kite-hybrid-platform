package com.kitehybrid.platform.paper.infrastructure;

import com.kitehybrid.platform.order.domain.Signal;
import com.kitehybrid.platform.paper.application.*;
import com.kitehybrid.platform.paper.domain.PaperAccount;
import com.kitehybrid.platform.paper.PaperSignalFixtures;
import com.kitehybrid.platform.shared.domain.Identifiers.*;
import com.kitehybrid.platform.trading.domain.StockStrategyQualificationEvidence;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PaperSignalPersistenceCodecTest {
    @Test void fullSignalReceiptRequestAndPresentOrEmptyNestedOptionalsRoundTripWithStableHashes() {
        var codec=new PaperPersistenceCodec();var now=Instant.parse("2026-11-27T03:51:00.123456789Z");
        var instrument=PaperSignalUniverse.syntheticInstrument("AARTIIND");
        for(boolean present:List.of(false,true)) {
            var q=PaperSignalFixtures.qualification("AARTIIND","S01",instrument,now);
            if(!present) {
                var s=q.stock();var noPolicy=new StockStrategyQualificationEvidence(s.instrumentId(),s.strategy(),s.timeframe(),s.periodStart(),s.periodEnd(),
                        s.evaluatedTrades(),s.wins(),s.losses(),s.costModel(),s.transactionCosts(),s.slippageBasisPoints(),s.dataset(),Optional.empty(),s.provenance());
                q=new PaperSignalQualification(noPolicy,q.symbol(),q.policyFingerprint(),q.universeFingerprint(),q.strategyFingerprint(),q.routeVersion(),
                        q.executionVersion(),q.familySize(),q.historyMonths(),q.outOfSampleStart(),q.foldBoundaries(),q.outOfSample(),q.folds(),q.adjustedWilsonLower(),
                        q.markedDrawdown(),q.reportSynthetic(),q.reportChecksPassed(),q.reportReasons());
            }
            var signal=new Signal(new SignalId(UUID.randomUUID()),new StrategyId("S01"),instrument,Signal.Side.BUY,3,new BigDecimal("12.12345678"),now,"1",Signal.Reason.THRESHOLD_CROSSED);
            var request=new PaperSignalRequest(PaperSignalRequest.VERSION,new PaperAccount.Id(UUID.randomUUID()),new PaperJournalCommand.SyntheticContext("codec-fixture"),
                    UUID.randomUUID(),1,"SignalEvent",present?Optional.of(UUID.randomUUID()):Optional.empty(),signal,now.plusSeconds(5),
                    new BigDecimal("40.000000000000000001"),true,q);
            var receipt=new PaperSignalReceipt(PaperSignalReceipt.VERSION,request.accountId(),signal.id().value(),request.key(),request.fingerprint(),
                    present?PaperSignalReceipt.Reason.EXPIRED_SIGNAL:PaperSignalReceipt.Reason.METHODOLOGY_MISMATCH,null,now.plusSeconds(10),request);
            var restored=codec.read(codec.write(receipt),PaperSignalReceipt.class);
            assertEquals(receipt,restored);assertEquals(receipt.fingerprint(),restored.request().fingerprint());assertEquals(codec.hash(receipt),codec.hash(restored));
            assertEquals(present,restored.request().correlationId().isPresent());assertEquals(present,restored.request().qualification().stock().policy().isPresent());
        }
    }
    @Test void versionedSessionCloseRevisionAndNanosecondEvidenceRoundTrip() {
        var codec=new PaperPersistenceCodec();var close=Instant.parse("2026-11-27T10:00:00Z");
        var proof=new PaperSessionClose(PaperSessionClose.VERSION,new PaperAccount.Id(UUID.randomUUID()),LocalDate.of(2026,11,27),"a".repeat(64),
                close,42,"b".repeat(64),true,"explicit-synthetic-review",close.plusNanos(123456789),2);
        assertEquals(proof,codec.read(codec.write(proof),PaperSessionClose.class));
    }
}
