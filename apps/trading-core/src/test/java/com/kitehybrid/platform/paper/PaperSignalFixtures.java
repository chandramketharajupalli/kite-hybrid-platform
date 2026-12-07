package com.kitehybrid.platform.paper;

import com.kitehybrid.platform.paper.application.*;
import com.kitehybrid.platform.shared.domain.Identifiers.*;
import com.kitehybrid.platform.strategy.domain.StrategyDefinition;
import com.kitehybrid.platform.trading.domain.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;

/** Explicit fabricated qualification artifacts; no claim that the metrics came from genuine research. */
public final class PaperSignalFixtures {
    private PaperSignalFixtures() { }
    public static BigDecimal d(String value) { return new BigDecimal(value); }
    public static PaperSignalUniverse universe() throws Exception {
        try(var input=PaperSignalFixtures.class.getResourceAsStream("/paper/frozen-universe.csv")) {
            if(input==null)throw new IllegalStateException("Frozen synthetic universe resource required");
            return PaperSignalUniverse.fromCsvBytes(input.readAllBytes());
        }
    }
    public static EvidenceProvenance provenance(String identity, String hash, Instant observed, Instant expiry) {
        return new EvidenceProvenance(identity,hash,observed,expiry,EvidenceProvenance.Origin.SYNTHETIC_FIXTURE,
                EvidenceProvenance.Retention.SYNTHETIC_ONLY);
    }
    public static PaperSignalQualification qualification(String symbol,String strategy,InstrumentId instrument,Instant now) {
        return qualification(symbol, strategy, instrument, now, 6);
    }
    public static PaperSignalQualification qualification(String symbol, String strategy, InstrumentId instrument,
            Instant now, int historyMonths, int... foldTradeCounts) {
        if ((historyMonths != 6 && historyMonths != 12)
                || (foldTradeCounts.length != 0 && foldTradeCounts.length != 3)) {
            throw new IllegalArgumentException("Fixture requires a supported window and three folds");
        }
        var end=now.atZone(ZoneId.of("Asia/Kolkata")).toLocalDate().minusDays(1).atStartOfDay(ZoneId.of("Asia/Kolkata"));
        var start=end.minusMonths(historyMonths).toInstant(); long days=Duration.between(start,end.toInstant()).toDays();
        var holdout=start.plus(Duration.ofDays(days*7/10)); long remaining=Duration.between(holdout,end.toInstant()).toDays();
        var boundaries=List.of(holdout,holdout.plus(Duration.ofDays(remaining/3)),holdout.plus(Duration.ofDays(2*remaining/3)),end.toInstant());
        var counts = foldTradeCounts.length == 0 ? new int[]{100, 100, 100} : foldTradeCounts;
        var folds = Arrays.stream(counts).mapToObj(PaperSignalFixtures::winningMetrics).toList();
        var outOfSample = winningMetrics(folds.stream().mapToLong(PaperSignalQualification.Metrics::trades).sum());
        var observed=end.toInstant().plusSeconds(1);var expiry=now.plus(Duration.ofDays(2));
        var policy=new StockStrategyQualificationEvidence.PolicyEvidence("frozen.phase1415","1",PaperSignalQualification.POLICY,100,d("70"),true);
        var stock=new StockStrategyQualificationEvidence(instrument,new StrategyDefinition(new StrategyId(strategy),"1"),
                Duration.ofMinutes(5),start,end.toInstant(),outOfSample.trades(),outOfSample.wins(),0,"synthetic-v1",outOfSample.costs(),d("5"),
                provenance("fabricated-dataset","a".repeat(64),observed,expiry),Optional.of(policy),
                provenance("fabricated-report","b".repeat(64),observed,expiry));
        return new PaperSignalQualification(stock,symbol,PaperSignalQualification.POLICY,PaperSignalQualification.UNIVERSE,
                PaperSignalQualification.STRATEGIES.get(strategy),PaperSignalQualification.ROUTE,PaperSignalQualification.EXECUTION,
                13380,historyMonths,holdout,boundaries,outOfSample,folds,d("0.9"),d("0.01"),true,true,
                List.of("SYNTHETIC_NOT_HISTORICAL_PERFORMANCE"));
    }

    private static PaperSignalQualification.Metrics winningMetrics(long trades) {
        var net = BigDecimal.valueOf(trades);
        var winRateAndExpectancy = trades == 0 ? BigDecimal.ZERO : BigDecimal.ONE;
        return new PaperSignalQualification.Metrics(trades, trades, 0, 0,
                winRateAndExpectancy, winRateAndExpectancy, net, net.multiply(d("0.01")).stripTrailingZeros(), d("0.01"));
    }
}
