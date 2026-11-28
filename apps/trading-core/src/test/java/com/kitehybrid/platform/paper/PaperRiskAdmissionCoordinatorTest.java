package com.kitehybrid.platform.paper;

import com.kitehybrid.platform.paper.application.*;
import com.kitehybrid.platform.paper.domain.*;
import com.kitehybrid.platform.order.domain.command.OrderSide;
import com.kitehybrid.platform.risk.domain.RiskLimits;
import com.kitehybrid.platform.shared.domain.Identifiers.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PaperRiskAdmissionCoordinatorTest {
    static final Instant NOW = Instant.parse("2026-11-27T05:00:00Z");
    static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
    static final PaperAccount.Id ACCOUNT = new PaperAccount.Id(UUID.randomUUID());
    static final InstrumentId INSTRUMENT = new InstrumentId(UUID.randomUUID());
    static final PaperJournalCommand.SyntheticContext CONTEXT = new PaperJournalCommand.SyntheticContext("risk-coordinator");
    static final String APPROVAL = "PHASE-14.60E-SYNTHETIC-PAPER-POLICY-01";
    static BigDecimal d(String value) { return new BigDecimal(value); }
    static final PaperAdmissionPolicy.Policy POLICY = new PaperAdmissionPolicy.Policy(APPROVAL,
            new RiskLimits(true, 100, d("10000"), 100, d("60000"), Duration.ofSeconds(5), Duration.ofSeconds(5),
                    d("1.005"), d("20000")), 5, d("1000"), d("10000"), false);
    static final PaperAdmissionPolicy.Session SESSION = new PaperAdmissionPolicy.Session(NOW.minusSeconds(100),
            NOW.plusSeconds(100), NOW.plusSeconds(200), d("100000"));
    static final PaperRiskAdmissionCoordinator.RecoveryAuthorization RESUME =
            new PaperRiskAdmissionCoordinator.RecoveryAuthorization(APPROVAL, true, true, true, true);
    static PaperOrder order(PaperAccount.Id account, long units, OrderSide side) {
        return new PaperOrder(account, new OrderId(UUID.randomUUID()), INSTRUMENT, side, units, NOW, PaperOrder.State.RECORDED);
    }
    static Map<InstrumentId, PaperAdmissionPolicy.Mark> marks(String price) {
        return Map.of(INSTRUMENT, new PaperAdmissionPolicy.Mark(d(price), NOW));
    }
    static SyntheticPaperRiskRepository store() { return new SyntheticPaperRiskRepository(ACCOUNT, d("100000")); }
    static PaperRiskAdmissionCoordinator initialize(SyntheticPaperRiskRepository store) {
        var coordinator = new PaperRiskAdmissionCoordinator(store, CLOCK);
        coordinator.initializeSyntheticPolicy(CONTEXT, ACCOUNT, POLICY, SESSION, APPROVAL); return coordinator;
    }
    static PaperRiskAdmissionCoordinator running(SyntheticPaperRiskRepository store) {
        var coordinator = initialize(store); coordinator.recover(ACCOUNT, RESUME); return coordinator;
    }
    @Test void initializationAndRestartRemainBlockedUntilExplicitRecoveryAndWarmup() {
        var store = store(); var coordinator = initialize(store);
        assertTrue(store.control().emergencyStop()); assertTrue(store.control().riskHalt());
        assertEquals(PaperAdmissionPolicy.Reason.RECOVERY_REQUIRED, coordinator.admit(CONTEXT, "blocked", order(ACCOUNT,1,OrderSide.BUY), d("101"), marks("100"), true).reason());
        coordinator.recover(ACCOUNT, new PaperRiskAdmissionCoordinator.RecoveryAuthorization(APPROVAL, false, false, true, true));
        assertEquals(PaperAdmissionPolicy.Reason.HALTED, coordinator.admit(CONTEXT, "still-emergency", order(ACCOUNT,1,OrderSide.BUY), d("101"), marks("100"), true).reason());
        coordinator.recover(ACCOUNT, RESUME);
        assertEquals(PaperAdmissionPolicy.Reason.INVALID_ORDER, coordinator.admit(CONTEXT,"warmup",order(ACCOUNT,1,OrderSide.BUY),d("101"),marks("100")).reason());
        assertTrue(store.snapshot().orders().isEmpty());
    }
    @Test void acceptedReceiptReplaysAcrossRestartButNewAdmissionNeedsFreshRecovery() {
        var store = store(); var coordinator = running(store); var order = order(ACCOUNT,1,OrderSide.BUY);
        var accepted = coordinator.admit(CONTEXT,"accepted",order,d("101"),marks("100"),true);
        assertTrue(accepted.approved()); assertTrue(accepted.indicatorWarmupComplete());
        var restarted = new PaperRiskAdmissionCoordinator(store,CLOCK);
        assertEquals(accepted,restarted.admit(CONTEXT,"accepted",order,d("101"),marks("110"),true));
        assertEquals(PaperAdmissionPolicy.Reason.RECOVERY_REQUIRED,restarted.admit(CONTEXT,"restart",order(ACCOUNT,1,OrderSide.BUY),d("101"),marks("100"),true).reason());
        assertEquals(1,store.journal().size()); assertEquals(1,store.snapshot().reservations().size());
        assertThrows(IllegalArgumentException.class,()->restarted.admit(CONTEXT,"accepted",order(ACCOUNT,2,OrderSide.BUY),d("201"),marks("100"),true));
    }
    @Test void unknownPortfolioMarksLatchRiskHaltAndFreshPricesNeverAutomaticallyResume() {
        var store = store(); var coordinator = running(store);
        assertEquals(PaperAdmissionPolicy.Reason.STALE_MARK,coordinator.admit(CONTEXT,"stale",order(ACCOUNT,1,OrderSide.BUY),d("101"),Map.of(),true).reason());
        assertTrue(store.control().riskHalt()); assertFalse(store.control().entriesAuthorized());
        assertEquals(PaperAdmissionPolicy.Reason.HALTED,coordinator.admit(CONTEXT,"fresh",order(ACCOUNT,1,OrderSide.BUY),d("101"),marks("100"),true).reason());
        coordinator.recover(ACCOUNT,RESUME);
        assertTrue(coordinator.admit(CONTEXT,"explicit-resume",order(ACCOUNT,1,OrderSide.BUY),d("101"),marks("100"),true).approved());
    }
    @Test void realizedPlusUnrealizedDailyLossLatchesButAuthorizedOwnedReductionsRemainEligible() {
        var store = store(); var coordinator = running(store); var buy = order(ACCOUNT,50,OrderSide.BUY);
        assertTrue(coordinator.admit(CONTEXT,"buy",buy,d("5026"),marks("100"),true).approved());
        new PaperTransactionService(store,CLOCK).recordFill(CONTEXT,"fill",new PaperFill(UUID.randomUUID(),ACCOUNT,buy.id(),INSTRUMENT,
                OrderSide.BUY,50,d("100"),BigDecimal.ONE,"synthetic-fill","fixture.v1",NOW));
        assertEquals(PaperAdmissionPolicy.Reason.DAILY_LOSS_LIMIT,coordinator.admit(CONTEXT,"loss",order(ACCOUNT,1,OrderSide.BUY),d("71"),marks("70"),true).reason());
        assertTrue(store.control().riskHalt());
        assertTrue(coordinator.admit(CONTEXT,"reduce",order(ACCOUNT,50,OrderSide.SELL),BigDecimal.ZERO,marks("70"),false).approved());
        coordinator.setHalt(ACCOUNT,true,false,"OWNER-EMERGENCY");
        assertEquals(PaperAdmissionPolicy.Reason.HALTED,coordinator.admit(CONTEXT,"emergency-exit",order(ACCOUNT,1,OrderSide.SELL),BigDecimal.ZERO,marks("70"),false).reason());
    }
    @Test void riskReceiptFailureRollsBackReservationJournalAndReceiptTogether() {
        var store = store(); var coordinator = running(store); var order = order(ACCOUNT,1,OrderSide.BUY);
        store.failBeforeCommit = true;
        assertThrows(IllegalStateException.class,()->coordinator.admit(CONTEXT,"atomic",order,d("101"),marks("100"),true));
        assertTrue(store.snapshot().orders().isEmpty()); assertTrue(store.journal().isEmpty()); assertTrue(store.receipts().isEmpty());
        assertTrue(coordinator.admit(CONTEXT,"atomic",order,d("101"),marks("100"),true).approved());
    }
    @Test void riskHaltTransitionAndRejectionReceiptRollBackTogether() {
        var store = store(); var coordinator = running(store); long revision = store.control().revision();
        store.failBeforeCommit = true;
        assertThrows(IllegalStateException.class,()->coordinator.admit(CONTEXT,"atomic-halt",order(ACCOUNT,1,OrderSide.BUY),d("101"),Map.of(),true));
        assertEquals(revision,store.control().revision()); assertFalse(store.control().riskHalt()); assertTrue(store.receipts().isEmpty());
    }
    @Test void concurrentRiskEvaluationAndReservationShareTheSameAccountLock() throws Exception {
        var store = store(); var coordinator = running(store); var release = new CountDownLatch(1);
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var futures = new ArrayList<Future<PaperRiskReceipt>>();
            for(int n=0;n<2;n++) {
                int key=n; var order=order(ACCOUNT,60,OrderSide.BUY);
                futures.add(executor.submit(()->{release.await();return coordinator.admit(CONTEXT,"race-"+key,order,d("6030"),marks("100"),true);}));
            }
            release.countDown(); var results = new ArrayList<PaperRiskReceipt>();
            for(var future:futures) results.add(future.get(10,TimeUnit.SECONDS));
            assertEquals(1,results.stream().filter(PaperRiskReceipt::approved).count());
            assertEquals(1,store.snapshot().orders().size()); assertEquals(2,store.receipts().size());
        }
    }
    @Test void riskPolicyAndIdempotencyNamespacesAreAccountScoped() {
        var store = store(); var coordinator = running(store); var other=new PaperAccount.Id(UUID.randomUUID());
        store.addAccount(other,d("100000")); coordinator.initializeSyntheticPolicy(CONTEXT,other,POLICY,SESSION,APPROVAL); coordinator.recover(other,RESUME);
        assertTrue(coordinator.admit(CONTEXT,"same-key",order(ACCOUNT,1,OrderSide.BUY),d("101"),marks("100"),true).approved());
        assertTrue(coordinator.admit(CONTEXT,"same-key",order(other,1,OrderSide.BUY),d("101"),marks("100"),true).approved());
        assertEquals(1,store.snapshot().orders().size());
    }
    @Test void deniedReceiptBindsPayloadAndFullObservationEvidence() {
        var store=store(); var coordinator=running(store); var order=order(ACCOUNT,1,OrderSide.BUY);
        var denied=coordinator.admit(CONTEXT,"denied",order,d("101"),Map.of(),true);
        assertEquals(denied,coordinator.admit(CONTEXT,"denied",order,d("101"),marks("100"),true));
        assertThrows(IllegalArgumentException.class,()->new PaperRiskReceipt(denied.version(),denied.accountId(),denied.commandKey(),
                denied.commandHash(),"a".repeat(64),denied.request(),denied.marks(),denied.indicatorWarmupComplete(),denied.controlRevision(),
                denied.ledgerRevision(),denied.reason(),denied.evaluatedAt(),denied.outcome()));
        assertThrows(IllegalStateException.class,()->coordinator.initializeSyntheticPolicy(CONTEXT,ACCOUNT,POLICY,SESSION,APPROVAL));
    }
}
