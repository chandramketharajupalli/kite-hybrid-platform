package com.kitehybrid.platform.paper.application;

import com.kitehybrid.platform.order.domain.Signal;
import com.kitehybrid.platform.order.domain.command.OrderSide;
import com.kitehybrid.platform.paper.domain.*;
import com.kitehybrid.platform.shared.domain.Identifiers.InstrumentId;
import java.time.*;
import java.util.*;
import static com.kitehybrid.platform.paper.application.PaperSignalReceipt.Reason.*;

/** Explicit fixture bridge: identity/qualification, existing risk reservation, and receipt share one account transaction. */
public final class PaperSignalAdmissionCoordinator {
    private final PaperLedgerRepository repository;
    private final PaperRiskAdmissionCoordinator risk;
    private final Clock clock;
    private final Map<InstrumentId,String> universe;
    public PaperSignalAdmissionCoordinator(PaperLedgerRepository repository, PaperRiskAdmissionCoordinator risk,
            Clock clock, PaperSignalUniverse frozenSyntheticUniverse) {
        this.repository=Objects.requireNonNull(repository); this.risk=Objects.requireNonNull(risk); this.clock=Objects.requireNonNull(clock);
        universe=Objects.requireNonNull(frozenSyntheticUniverse).members();
    }
    public static InstrumentId syntheticInstrument(String symbol) {
        return PaperSignalUniverse.syntheticInstrument(symbol);
    }
    public PaperSignalReceipt admit(PaperSignalRequest request, Map<InstrumentId,PaperAdmissionPolicy.Mark> marks) {
        Objects.requireNonNull(request); var observations=Map.copyOf(marks); String fingerprint=request.fingerprint();
        return repository.inAccountTransaction(request.accountId(), locked -> {
            if(!locked.snapshot().account().id().equals(request.accountId())) throw new IllegalArgumentException("Paper account scope mismatch");
            PaperJournalReplay.reconcile(locked.genesis(),locked.journal(),locked.snapshot());
            var prior=locked.signalReceipt(request.key());
            if(prior.isPresent()) {
                var receipt=prior.orElseThrow();
                if(!receipt.accountId().equals(request.accountId()) || !receipt.signalId().equals(request.signal().id().value())
                        || !receipt.fingerprint().equals(fingerprint)) throw new IllegalArgumentException("PAPER_SIGNAL_IDEMPOTENCY_CONFLICT");
                return receipt;
            }
            var signal=request.signal(); Instant now=clock.instant(); var reason=check(request,locked,now);
            PaperRiskReceipt admission=null;
            if(reason==SYNTHETIC_PAPER_ONLY) {
                var order=new PaperOrder(request.accountId(),request.orderId(),signal.instrumentId(),
                        signal.side()==Signal.Side.BUY?OrderSide.BUY:OrderSide.SELL,signal.quantity(),signal.timestamp(),PaperOrder.State.RECORDED);
                admission=risk.admitWithinAccountTransaction(locked,request.context(),request.key(),order,request.cashBound(),observations,request.indicatorWarmupComplete());
                if(!admission.approved()) reason=RISK_REJECTED;
            }
            var receipt=new PaperSignalReceipt(PaperSignalReceipt.VERSION,request.accountId(),signal.id().value(),request.key(),
                    fingerprint,reason,admission,now,request);
            locked.appendSignalReceipt(receipt); return receipt;
        });
    }
    private PaperSignalReceipt.Reason check(PaperSignalRequest request, PaperLedgerRepository.LockedAccount locked, Instant now) {
        var s=request.signal(); var q=request.qualification();
        if(!PaperSignalRequest.VERSION.equals(request.version()) || request.envelopeVersion()!=1 || !"SignalEvent".equals(request.eventType())) return UNSUPPORTED_VERSION;
        if(s.side()==Signal.Side.HOLD || s.quantity()<=0 || s.referencePrice().signum()<=0 || !s.timestamp().isBefore(request.expiresAt())) return INVALID_SIGNAL;
        if(!universe.containsKey(s.instrumentId())) return UNKNOWN_INSTRUMENT;
        if(s.timestamp().isAfter(now)) return FUTURE_SIGNAL;
        if(!now.isBefore(request.expiresAt())) return EXPIRED_SIGNAL;
        var control=locked.riskControl();
        if(control.isPresent() && s.timestamp().isBefore(now.minus(control.orElseThrow().policy().limits().marketDataMaxAge()))) return STALE_SIGNAL;
        if(!q.methodologyMatches()) return METHODOLOGY_MISMATCH;
        if(!q.matches(s,universe.get(s.instrumentId()))) return QUALIFICATION_MISMATCH;
        if(!q.currentAt(now)) return QUALIFICATION_EXPIRED;
        if(!q.fixtureChecksPassed()) return QUALIFICATION_REJECTED;
        return SYNTHETIC_PAPER_ONLY;
    }
}
