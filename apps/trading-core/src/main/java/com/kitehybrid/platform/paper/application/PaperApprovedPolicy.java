package com.kitehybrid.platform.paper.application;

import com.kitehybrid.platform.risk.domain.RiskLimits;
import java.math.BigDecimal;
import java.time.Duration;

/** Exact owner-approved synthetic paper inputs; never selected by generic or live trading defaults. */
public final class PaperApprovedPolicy{
    public static final String REFERENCE="PHASE-14.60E-SYNTHETIC-PAPER-POLICY-01";
    public static final BigDecimal INITIAL_CAPITAL=new BigDecimal("100000");
    private PaperApprovedPolicy(){}
    public static PaperAdmissionPolicy.Policy policy(){
        return new PaperAdmissionPolicy.Policy(REFERENCE,new RiskLimits(true,100,new BigDecimal("10000"),100,new BigDecimal("60000"),
                Duration.ofSeconds(5),Duration.ofSeconds(5),new BigDecimal("1.005"),new BigDecimal("20000")),5,
                new BigDecimal("1000"),new BigDecimal("10000"),false);
    }
    public static void require(PaperAdmissionPolicy.Policy policy){
        var expected=policy();var actual=policy.limits();var limits=expected.limits();
        if(!REFERENCE.equals(policy.approvalReference())||!actual.enabled()||!actual.configured()
                ||actual.maxOrderQuantity()!=limits.maxOrderQuantity()||actual.maxPositionQuantity()!=limits.maxPositionQuantity()
                ||actual.maxOrderValue().compareTo(limits.maxOrderValue())!=0||actual.maxExposure().compareTo(limits.maxExposure())!=0
                ||!actual.marketDataMaxAge().equals(limits.marketDataMaxAge())||!actual.registryMaxAge().equals(limits.registryMaxAge())
                ||actual.priceBuffer().compareTo(limits.priceBuffer())!=0||actual.cashReserve().compareTo(limits.cashReserve())!=0
                ||policy.maxConcurrentPositions()!=expected.maxConcurrentPositions()||policy.maxDailyLoss().compareTo(expected.maxDailyLoss())!=0
                ||policy.maxInstrumentExposure().compareTo(expected.maxInstrumentExposure())!=0||policy.allowAveragingDown())
            throw new IllegalArgumentException("Exact approved synthetic paper policy required");
    }
}
