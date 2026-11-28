package com.kitehybrid.platform.paper.application;

import com.kitehybrid.platform.order.domain.Signal;
import com.kitehybrid.platform.trading.domain.StockStrategyQualificationEvidence;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;

/** Projection of the existing report contract for fixtures; never a genuine qualification or a research engine. */
public record PaperSignalQualification(StockStrategyQualificationEvidence stock, String symbol,
        String policyFingerprint, String universeFingerprint, String strategyFingerprint,
        String routeVersion, String executionVersion, int familySize, int historyMonths,
        Instant outOfSampleStart, List<Instant> foldBoundaries, Metrics outOfSample, List<Metrics> folds,
        BigDecimal adjustedWilsonLower, BigDecimal markedDrawdown, boolean reportSynthetic,
        boolean reportChecksPassed, List<String> reportReasons) {
    public static final String POLICY = "aaf9b9eeebf23816728174b99a8dec2584205a9d12b9d7bf131c645df9ffedde";
    public static final String UNIVERSE = "1f5846c7caa4a0d7c265d054b90e292b16f2d1e0159ee87e27281878b2c2e16d";
    public static final String ROUTE = "Phase1460BSyntheticCausalRoute.v1";
    public static final String EXECUTION = "Phase1418BCausalExecution.v1";
    public static final Map<String,String> STRATEGIES = Map.of(
            "S01","ddd7a01e56e51851b4e14bba4da54ca92fc4cb3be86f0677146f8015025a7c71",
            "S02","8dfe1547639eb4a58ada27da20525d1f67131c47a08d11e75e59da963cf4751c",
            "S03","089ba371462e6ab3397860c7172558e4276ec49173ec776fb10b11455686ef0d",
            "S04","41e1db07a5d187a77f1b09145db5c7e87ffc7a9d73137fcb17b0a64f316718b8",
            "S05","930a9896408d7028de58d87ef99ea0971643527be1d5ddcf10227e940ccc7e06",
            "S06","e08bbdd283df5eec1b89f35b2c7173d56d04185ccc462b2e67b2851cbf68a4df");
    public record Metrics(long trades, long wins, long losses, long breakeven, BigDecimal winRate,
            BigDecimal expectancy, BigDecimal net, BigDecimal costs, BigDecimal drawdown) {
        public Metrics {
            Objects.requireNonNull(winRate); Objects.requireNonNull(expectancy); Objects.requireNonNull(net);
            Objects.requireNonNull(costs); Objects.requireNonNull(drawdown);
            for(var value:List.of(winRate,expectancy,net,costs,drawdown)) bounded(value);
            if (trades < 0 || wins < 0 || losses < 0 || breakeven < 0
                    || Math.addExact(Math.addExact(wins,losses),breakeven) != trades
                    || winRate.signum() < 0 || winRate.compareTo(BigDecimal.ONE) > 0
                    || costs.signum() < 0 || drawdown.signum() < 0
                    || (trades > 0 && winRate.multiply(BigDecimal.valueOf(trades)).subtract(BigDecimal.valueOf(wins)).abs()
                        .compareTo(new BigDecimal("0.00000001").multiply(BigDecimal.valueOf(trades))) > 0))
                throw new IllegalArgumentException("Invalid captured qualification metrics");
        }
        String fingerprint() { return PaperLedgerFingerprint.hash(trades,wins,losses,breakeven,winRate,expectancy,net,costs,drawdown); }
        boolean passes(long minimum, BigDecimal win) {
            return trades >= minimum && BigDecimal.valueOf(wins).compareTo(win.multiply(BigDecimal.valueOf(trades))) >= 0
                    && expectancy.signum() > 0 && drawdown.compareTo(new BigDecimal("0.10")) <= 0;
        }
    }
    public PaperSignalQualification {
        Objects.requireNonNull(stock); Objects.requireNonNull(symbol); Objects.requireNonNull(policyFingerprint);
        Objects.requireNonNull(universeFingerprint); Objects.requireNonNull(strategyFingerprint);
        Objects.requireNonNull(routeVersion); Objects.requireNonNull(executionVersion);
        Objects.requireNonNull(outOfSampleStart); Objects.requireNonNull(outOfSample);
        Objects.requireNonNull(adjustedWilsonLower); Objects.requireNonNull(markedDrawdown);
        for(var value:List.of(adjustedWilsonLower,markedDrawdown,stock.transactionCosts(),stock.slippageBasisPoints())) bounded(value);
        stock.policy().ifPresent(value -> bounded(value.minimumWinPercentage()));
        foldBoundaries=List.copyOf(foldBoundaries); folds=List.copyOf(folds); reportReasons=List.copyOf(reportReasons);
    }
    public boolean methodologyMatches() {
        return POLICY.equals(policyFingerprint) && UNIVERSE.equals(universeFingerprint)
                && ROUTE.equals(routeVersion) && EXECUTION.equals(executionVersion) && familySize==13380
                && (historyMonths==6 || historyMonths==12) && stock.timeframe().equals(Duration.ofMinutes(5))
                && "1".equals(stock.strategy().version())
                && strategyFingerprint.equals(STRATEGIES.get(stock.strategy().id().value()))
                && stock.policy().filter(p -> p.fingerprint().equals(POLICY) && p.minimumTrades()==100
                    && p.minimumWinPercentage().compareTo(new BigDecimal("70"))==0 && p.remainingChecksPassed()).isPresent();
    }
    public boolean currentAt(Instant now) {
        return !stock.provenance().observedAt().isAfter(now) && now.isBefore(stock.provenance().expiresAt())
                && !stock.dataset().observedAt().isAfter(now) && now.isBefore(stock.dataset().expiresAt());
    }
    public boolean matches(Signal signal, String expectedSymbol) {
        return stock.instrumentId().equals(signal.instrumentId()) && symbol.equals(expectedSymbol)
                && stock.strategy().id().equals(signal.strategyId()) && stock.strategy().version().equals(signal.strategyVersion())
                && !stock.periodEnd().isAfter(signal.timestamp()) && stock.provenance().syntheticRetentionPermitted()
                && !stock.provenance().observedAt().isAfter(signal.timestamp()) && stock.dataset().syntheticRetentionPermitted();
    }
    /** Uses captured report checks and the same pinned thresholds; does not rerun trades or calculate confidence intervals. */
    public boolean fixtureChecksPassed() {
        if (!reportSynthetic || !reportChecksPassed
                || !reportReasons.equals(List.of("SYNTHETIC_NOT_HISTORICAL_PERFORMANCE"))) return false;
        var end=stock.periodEnd().atZone(ZoneId.of("Asia/Kolkata"));
        var start=end.minusMonths(historyMonths).toInstant();
        long days=Duration.between(start,end.toInstant()).toDays();
        var holdout=start.plus(Duration.ofDays(days*7/10));
        long remaining=Duration.between(holdout,end.toInstant()).toDays();
        var expectedFolds=List.of(holdout,holdout.plus(Duration.ofDays(remaining/3)),
                holdout.plus(Duration.ofDays(2*remaining/3)),end.toInstant());
        if (!end.toLocalTime().equals(LocalTime.MIDNIGHT)
                || !stock.periodStart().equals(start) || !outOfSampleStart.equals(holdout) || !foldBoundaries.equals(expectedFolds)
                || !stock.periodStart().isBefore(outOfSampleStart) || !outOfSampleStart.isBefore(stock.periodEnd())
                || folds.size()!=3 || foldBoundaries.size()!=4 || !foldBoundaries.getFirst().equals(outOfSampleStart)
                || !foldBoundaries.getLast().equals(stock.periodEnd())) return false;
        for(int i=1;i<foldBoundaries.size();i++) if(!foldBoundaries.get(i-1).isBefore(foldBoundaries.get(i))) return false;
        if (stock.evaluatedTrades()!=outOfSample.trades() || stock.wins()!=outOfSample.wins()
                || stock.losses()!=Math.addExact(outOfSample.losses(),outOfSample.breakeven())
                || stock.transactionCosts().compareTo(outOfSample.costs())!=0
                || !outOfSample.passes(100,new BigDecimal("0.70"))
                || adjustedWilsonLower.compareTo(new BigDecimal("0.5"))<=0 || adjustedWilsonLower.compareTo(BigDecimal.ONE)>0
                || adjustedWilsonLower.compareTo(outOfSample.winRate())>0
                || markedDrawdown.signum()<0 || markedDrawdown.compareTo(new BigDecimal("0.10"))>0
                || folds.stream().anyMatch(f -> !f.passes(30,new BigDecimal("0.60")))) return false;
        long count=0,wins=0,losses=0,flat=0; BigDecimal net=BigDecimal.ZERO,costs=BigDecimal.ZERO;
        for(var fold:folds) { count=Math.addExact(count,fold.trades()); wins=Math.addExact(wins,fold.wins());
            losses=Math.addExact(losses,fold.losses()); flat=Math.addExact(flat,fold.breakeven()); net=net.add(fold.net()); costs=costs.add(fold.costs()); }
        return count==outOfSample.trades() && wins==outOfSample.wins() && losses==outOfSample.losses()
                && flat==outOfSample.breakeven() && net.compareTo(outOfSample.net())==0 && costs.compareTo(outOfSample.costs())==0;
    }
    public String fingerprint() {
        var s=stock; var p=s.provenance(); var d=s.dataset();
        return PaperLedgerFingerprint.hash("PaperSignalQualification.v1",s.instrumentId().value(),s.strategy().id().value(),
                s.strategy().version(),s.timeframe(),s.periodStart(),s.periodEnd(),s.evaluatedTrades(),s.wins(),s.losses(),
                s.costModel(),s.transactionCosts(),s.slippageBasisPoints(),p.sourceIdentity(),p.fingerprint(),p.observedAt(),p.expiresAt(),
                p.origin(),p.retention(),d.sourceIdentity(),d.fingerprint(),d.observedAt(),d.expiresAt(),d.origin(),d.retention(),
                s.policy().map(value -> PaperLedgerFingerprint.hash(value.policyId(),value.version(),value.fingerprint(),
                    value.minimumTrades(),value.minimumWinPercentage(),value.remainingChecksPassed())).orElse("NO_POLICY"),
                symbol,policyFingerprint,universeFingerprint,strategyFingerprint,
                routeVersion,executionVersion,familySize,historyMonths,outOfSampleStart,sequence(foldBoundaries),
                outOfSample.fingerprint(),sequence(folds.stream().map(Metrics::fingerprint).toList()),adjustedWilsonLower,markedDrawdown,
                reportSynthetic,reportChecksPassed,sequence(reportReasons));
    }
    private static String sequence(List<?> values) {
        var encoded=new StringBuilder();values.forEach(value -> encoded.append(PaperLedgerFingerprint.hash(value)));
        return PaperLedgerFingerprint.hash(values.size(),encoded);
    }
    private static void bounded(BigDecimal value) {
        if(value.precision()>64 || Math.abs((long)value.scale())>64)
            throw new IllegalArgumentException("Captured research decimal bounds exceeded");
    }
    public boolean genuineQualification() { return false; }
}
