package com.kitehybrid.platform.paper.infrastructure.monitoring;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kitehybrid.platform.historical.domain.TradingCalendar;
import com.kitehybrid.platform.paper.application.*;
import com.kitehybrid.platform.paper.domain.*;
import com.kitehybrid.platform.paper.infrastructure.runtime.PaperRuntimeGuard;
import com.kitehybrid.platform.shared.domain.Identifiers.InstrumentId;
import com.kitehybrid.platform.trading.application.*;
import com.kitehybrid.platform.trading.domain.EvidenceProvenance;
import com.kitehybrid.platform.trading.infrastructure.*;
import jakarta.servlet.http.HttpServletRequest;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/** Explicit local synthetic controls. Every command uses the authenticated server-bound account. */
@RestController
@Profile("paper & !production")
@ConditionalOnExpression("${paper.control.enabled:false} and ${paper.monitoring.enabled:false} and ${paper.runtime.enabled:false}")
public final class PaperControlController {
    private static final ObjectMapper COMMAND_JSON = new ObjectMapper().findAndRegisterModules()
            .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);
    private final PaperMonitoringController monitoring;
    private final ObjectProvider<EntraDevelopmentAuthenticationProperties> policy;
    private final ObjectProvider<OperatorSessionRegistryPort> registry;
    private final PaperAutomatedFixtureBook fixtures;
    private final PaperAutomatedWorkflow workflow;
    private final PaperRiskAdmissionCoordinator risk;
    private final PaperAccountInitialization initialization;
    private final PaperSessionLifecycle lifecycle;
    private final PaperLedgerRepository repository;
    private final TradingCalendar calendar;
    private final Clock clock;
    private final org.springframework.core.env.Environment environment;
    private static final PaperAccount.Id ACCOUNT=new PaperAccount.Id(PaperRuntimeGuard.ACCOUNT);
    public PaperControlController(PaperMonitoringController monitoring,
            @Qualifier("entraDevelopmentPolicy") ObjectProvider<EntraDevelopmentAuthenticationProperties> policy,
            @Qualifier("entraDevelopmentRegistry") ObjectProvider<OperatorSessionRegistryPort> registry,
            @Qualifier("paperFixtureBook") PaperAutomatedFixtureBook fixtures,
            @Qualifier("paperAutomatedWorkflow") PaperAutomatedWorkflow workflow,
            @Qualifier("paperRiskAdmissionCoordinator") PaperRiskAdmissionCoordinator risk,
            @Qualifier("paperAccountInitialization") PaperAccountInitialization initialization,
            @Qualifier("paperSessionLifecycle") PaperSessionLifecycle lifecycle,
            @Qualifier("paperLedgerRepository") PaperLedgerRepository repository,
            @Qualifier("paperTradingCalendar") TradingCalendar calendar,@Qualifier("paperClock") Clock clock,
            org.springframework.core.env.Environment environment){
        this.monitoring=monitoring;this.policy=policy;this.registry=registry;this.fixtures=fixtures;this.workflow=workflow;
        this.risk=risk;this.initialization=initialization;this.lifecycle=lifecycle;this.repository=repository;this.calendar=calendar;this.clock=clock;this.environment=environment;
    }
    public record Observation(UUID instrumentId, BigDecimal price, Instant observedAt) { }
    public record Fixture(List<Observation> marks, EvidenceProvenance provenance) { }
    public record SessionRequest(String scenario, LocalDate date, BigDecimal openingEquity, String authorization, String review) { }
    public record FillRequest(PaperSignalRequest signal, String fillKey, PaperFill fill) { }
    public record ExitRequest(PaperSignalRequest signal, PaperAutomatedWorkflow.ExitInstruction instruction) { }
    public record ExitFillRequest(PaperSignalRequest signal, PaperAutomatedWorkflow.ExitInstruction instruction, String fillKey, PaperFill fill) { }
    @PostMapping(value = "/api/paper/v1/control/{action}", consumes = {"application/json", "application/*+json"})
    public ResponseEntity<?> invoke(@PathVariable String action, @RequestBody byte[] json, HttpServletRequest request) {
        if (!authorized(request)) return result(403, Map.of("code","PAPER_CONTROL_DENIED"));
        try {
            // Parse decimals before binding the command so qualification fold totals remain exact.
            var body = COMMAND_JSON.readTree(json);
            Object outcome=switch(action){
                case "fixtures" -> { var f=COMMAND_JSON.treeToValue(body,Fixture.class);if(f.marks()==null||f.marks().isEmpty()||f.marks().size()>1115)throw new IllegalArgumentException();
                    var marks=new HashMap<InstrumentId,PaperAdmissionPolicy.Mark>();for(var m:f.marks()){
                        if(marks.put(new InstrumentId(m.instrumentId()),new PaperAdmissionPolicy.Mark(m.price(),m.observedAt()))!=null)throw new IllegalArgumentException();}
                    fixtures.observe(marks,f.provenance());yield Map.of("accepted",marks.size()); }
                case "signal" -> {var signal=COMMAND_JSON.treeToValue(body,PaperSignalRequest.class);requireAccount(signal);yield workflow.onSignal(signal);}
                case "recover" -> risk.recover(ACCOUNT,COMMAND_JSON.treeToValue(body,PaperRiskAdmissionCoordinator.RecoveryAuthorization.class));
                case "initialize" -> {var s=COMMAND_JSON.treeToValue(body,SessionRequest.class);yield initialization.initialize(context(s),ACCOUNT,schedule(s),s.authorization());}
                case "rollover" -> {var s=COMMAND_JSON.treeToValue(body,SessionRequest.class);yield lifecycle.rollover(context(s),ACCOUNT,calendar,schedule(s),s.authorization(),s.review());}
                case "eod" -> {var s=COMMAND_JSON.treeToValue(body,SessionRequest.class);yield workflow.advanceEod(context(s),ACCOUNT,schedule(s));}
                case "close" -> {var s=COMMAND_JSON.treeToValue(body,SessionRequest.class);yield lifecycle.closeSession(context(s),ACCOUNT,schedule(s),s.review());}
                case "reconcile" -> {var s=COMMAND_JSON.treeToValue(body,SessionRequest.class);yield workflow.reconcile(context(s),ACCOUNT);}
                case "entry-fill" -> {var f=COMMAND_JSON.treeToValue(body,FillRequest.class);requireAccount(f.signal());yield workflow.recordEntryEvidence(f.signal(),f.fillKey(),f.fill(),currentSchedule());}
                case "exit" -> {var e=COMMAND_JSON.treeToValue(body,ExitRequest.class);requireAccount(e.signal());yield workflow.onExitObservation(e.signal(),e.instruction(),currentSchedule());}
                case "exit-fill" -> {var f=COMMAND_JSON.treeToValue(body,ExitFillRequest.class);requireAccount(f.signal());yield workflow.recordExitEvidence(f.signal(),f.instruction(),f.fillKey(),f.fill(),currentSchedule());}
                default -> throw new IllegalArgumentException();
            };
            return result(200,outcome);
        } catch(Exception unavailable){return result(400,Map.of("code","PAPER_COMMAND_REJECTED"));}
    }
    private boolean authorized(HttpServletRequest request){
        try{
            var auth=org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication();
            if(auth==null||!auth.isAuthenticated()||auth instanceof org.springframework.security.authentication.AnonymousAuthenticationToken
                    ||!monitoring.authorized(ACCOUNT.value(),request))return false;
            var settings=policy.getIfAvailable();var sessions=registry.getIfAvailable();var session=request.getSession(false);
            var binding=session.getAttribute(EntraDevelopmentAuthenticationController.class.getName()+".handle");
            return settings.selectedAccount().equals(environment.getProperty("paper.monitoring.operator-account"))
                    && binding instanceof String handle && new OperatorSessionLifecycle(sessions,clock,settings.localPolicy())
                    .assessPaperControl(handle,environment.getProperty("paper.monitoring.operator-account")).diagnosticReady();
        }catch(RuntimeException failure){return false;}
    }
    private static void requireAccount(PaperSignalRequest signal){if(signal==null||!ACCOUNT.equals(signal.accountId()))throw new IllegalArgumentException();}
    private static PaperJournalCommand.SyntheticContext context(SessionRequest request){return new PaperJournalCommand.SyntheticContext(request.scenario());}
    private PaperSessionSchedule schedule(SessionRequest request){return PaperSessionSchedule.normal(calendar,calendar.fingerprint(),PaperApprovedPolicy.REFERENCE,request.date(),request.openingEquity());}
    private PaperSessionSchedule currentSchedule(){return repository.inAccountTransaction(ACCOUNT,locked->{var control=locked.riskControl().orElseThrow();
        return PaperSessionSchedule.normal(calendar,control.calendarFingerprint(),control.policy().approvalReference(),
                control.session().opensAt().atZone(TradingCalendar.NSE_ZONE).toLocalDate(),control.session().openingEquity());});}
    private static ResponseEntity<?> result(int status,Object body){return ResponseEntity.status(status).header("Cache-Control","no-store").header("X-Content-Type-Options","nosniff").body(body);}
}
