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
        var end=now.atZone(ZoneId.of("Asia/Kolkata")).toLocalDate().minusDays(1).atStartOfDay(ZoneId.of("Asia/Kolkata"));
        var start=end.minusMonths(6).toInstant(); long days=Duration.between(start,end.toInstant()).toDays();
        var holdout=start.plus(Duration.ofDays(days*7/10)); long remaining=Duration.between(holdout,end.toInstant()).toDays();
        var folds=List.of(holdout,holdout.plus(Duration.ofDays(remaining/3)),holdout.plus(Duration.ofDays(2*remaining/3)),end.toInstant());
        var observed=end.toInstant().plusSeconds(1);var expiry=now.plus(Duration.ofDays(2));
        var policy=new StockStrategyQualificationEvidence.PolicyEvidence("frozen.phase1415","1",PaperSignalQualification.POLICY,100,d("70"),true);
        var stock=new StockStrategyQualificationEvidence(instrument,new StrategyDefinition(new StrategyId(strategy),"1"),
                Duration.ofMinutes(5),start,end.toInstant(),300,300,0,"synthetic-v1",d("3"),d("5"),
                provenance("fabricated-dataset","a".repeat(64),observed,expiry),Optional.of(policy),
                provenance("fabricated-report","b".repeat(64),observed,expiry));
        var oos=new PaperSignalQualification.Metrics(300,300,0,0,BigDecimal.ONE,BigDecimal.ONE,d("300"),d("3"),d("0.01"));
        var fold=new PaperSignalQualification.Metrics(100,100,0,0,BigDecimal.ONE,BigDecimal.ONE,d("100"),BigDecimal.ONE,d("0.01"));
        return new PaperSignalQualification(stock,symbol,PaperSignalQualification.POLICY,PaperSignalQualification.UNIVERSE,
                PaperSignalQualification.STRATEGIES.get(strategy),PaperSignalQualification.ROUTE,PaperSignalQualification.EXECUTION,
                13380,6,holdout,folds,oos,List.of(fold,fold,fold),d("0.9"),d("0.01"),true,true,
                List.of("SYNTHETIC_NOT_HISTORICAL_PERFORMANCE"));
    }
}
