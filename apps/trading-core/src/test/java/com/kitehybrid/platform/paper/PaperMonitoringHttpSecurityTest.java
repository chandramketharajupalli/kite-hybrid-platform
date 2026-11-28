package com.kitehybrid.platform.paper;

import com.kitehybrid.platform.paper.application.*;
import com.kitehybrid.platform.paper.domain.*;
import com.kitehybrid.platform.paper.infrastructure.monitoring.PaperMonitoringConfiguration;
import com.kitehybrid.platform.trading.application.*;
import com.kitehybrid.platform.trading.domain.OperatorPrincipal.Permission;
import com.kitehybrid.platform.trading.infrastructure.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import java.util.function.Function;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.*;
import org.springframework.core.env.MapPropertySource;
import org.springframework.mock.web.*;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Real narrow HTTP filter chain plus existing session registry lifecycle, synthetic evidence only. */
class PaperMonitoringHttpSecurityTest {
    static final UUID ACCOUNT = UUID.fromString("00000000-0000-0000-0000-000000000001");
    static final Instant NOW = Instant.parse("2026-11-28T05:00:00Z");
    static final String HANDLE = "synthetic_session_binding_1234567890";
    static final String PATH = "/api/paper/v1/accounts/" + ACCOUNT + "/summary";
    static final Set<Permission> GRANTS = Set.of(Permission.POSITIONS_READ, Permission.ORDERS_READ, Permission.RISK_READ);
    static final class Fixture implements PaperLedgerRepository {
        final OperatorSessionRegistryPort registry = mock(OperatorSessionRegistryPort.class);
        OperatorSessionRegistryPort.Session session = session(GRANTS, Set.of("paper-operator-account"), false);
        Instant observation = NOW;
        int reads;
        boolean corrupt;
        Fixture() {
            when(registry.find(anyString())).thenAnswer(call -> Optional.of(new OperatorSessionRegistryPort.Observation(session, observation)));
        }
        static OperatorSessionRegistryPort.Session session(Set<Permission> permissions, Set<String> accounts, boolean revoked) {
            var event = new OperatorSessionRegistryPort.Event("fixture-issuer", "fixture-subject", "fixture-client", UUID.randomUUID(), NOW.minusSeconds(30), OperatorSessionRegistryPort.Trust.VERIFIED_OPERATOR_ASSERTION);
            return new OperatorSessionRegistryPort.Session(OperatorSessionLifecycle.hashHandle(HANDLE), event, NOW.plusSeconds(570), NOW, Duration.ofSeconds(120), permissions, accounts, "fixture-policy", revoked, 1);
        }
        public <T> T inAccountTransaction(PaperAccount.Id account, Function<LockedAccount,T> work) {
            reads++;
            if (corrupt) throw new IllegalStateException("fixture-sensitive-diagnostic");
            var ledger = PaperLedger.funded(account, new BigDecimal("100000"));
            return work.apply(new LockedAccount() {
                public PaperLedger snapshot() { return ledger; }
                public PaperLedger genesis() { return ledger; }
                public List<PaperJournalEntry> journal() { return List.of(); }
                public Optional<PaperRiskControl> riskControl() { return Optional.empty(); }
                public void replace(long revision, PaperLedger replacement) { throw new AssertionError("Monitoring wrote state"); }
            });
        }
    }
    @Configuration(proxyBeanMethods=false)
    @EnableWebMvc
    @Import(PaperMonitoringConfiguration.class)
    static class Config {
        @Bean({"fixture","paperLedgerRepository"}) Fixture fixture() { return new Fixture(); }
        @Bean("paperClock") Clock clock() { return Clock.fixed(NOW,ZoneOffset.UTC); }
        @Bean("paperRiskAdmissionCoordinator") PaperRiskAdmissionCoordinator coordinator(Fixture f, Clock clock) { return new PaperRiskAdmissionCoordinator(f,clock); }
        @Bean("entraDevelopmentRegistry") OperatorSessionRegistryPort registry(Fixture f) { return f.registry; }
        @Bean("paperFixtureBook") PaperAutomatedFixtureBook book(Clock c) { return new PaperAutomatedFixtureBook(c); }
        @Bean("paperAutomatedWorkflow") PaperAutomatedWorkflow workflow() { return mock(PaperAutomatedWorkflow.class); }
        @Bean("paperAccountInitialization") PaperAccountInitialization init() { return mock(PaperAccountInitialization.class); }
        @Bean("paperSessionLifecycle") PaperSessionLifecycle lifecycle() { return mock(PaperSessionLifecycle.class); }
        @Bean("paperTradingCalendar") com.kitehybrid.platform.historical.domain.TradingCalendar calendar() { return mock(com.kitehybrid.platform.historical.domain.TradingCalendar.class); }
        @Bean("entraDevelopmentPolicy") EntraDevelopmentAuthenticationProperties policy() {
            return new EntraDevelopmentAuthenticationProperties(true,"fixture-issuer","fixture-client","fixture-subject",null,null,null,null,null,null,null,null,"fixture-policy","paper-operator-account",Set.of("paper-operator-account"),GRANTS,Duration.ofSeconds(600),Duration.ofSeconds(120),Duration.ofSeconds(60));
        }
    }
    record Harness(AnnotationConfigWebApplicationContext context, MockMvc mvc, Fixture state) implements AutoCloseable {
        public void close() { context.close(); SecurityContextHolder.clearContext(); }
    }
    private Harness harness(boolean enabled) {
        return harness(enabled,"paper");
    }
    private Harness harness(boolean enabled,String... profiles) {
        return harnessWithControl(enabled,false,profiles);
    }
    private Harness harnessWithControl(boolean enabled,boolean control,String... profiles) {
        var context = new AnnotationConfigWebApplicationContext();
        context.setServletContext(new MockServletContext());
        context.getEnvironment().setActiveProfiles(profiles);
        context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("fixture",Map.of(
                "paper.runtime.enabled",true,"paper.monitoring.enabled",enabled,"paper.control.enabled",control,
                "paper.runtime.account-id",ACCOUNT.toString(),"paper.monitoring.account-id",ACCOUNT.toString(),
                "paper.monitoring.operator-account","paper-operator-account","server.port",8443)));
        context.register(Config.class);context.refresh();
        return new Harness(context,MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build(),context.getBean(Fixture.class));
    }
    @Test void enabledControlStillRequiresCsrfAndBoundAccountAuthorization() throws Exception {
        try(var h=harnessWithControl(true,true,"paper")){
            var path="/api/paper/v1/control/fixtures";
            h.mvc.perform(authenticated(post(path)).contentType("application/json").content("{}"))
                    .andExpect(status().isForbidden());
            h.mvc.perform(authenticated(post(path)).with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf())
                    .contentType("application/json").content("{}"))
                    .andExpect(status().isForbidden());
            assertEquals(0,h.state.reads);
        }
    }
    private MockHttpServletRequestBuilder authenticated(MockHttpServletRequestBuilder request) {
        var session=new MockHttpSession();
        var context=SecurityContextHolder.createEmptyContext();
        context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated("fixture-operator",null,List.of()));
        session.setAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY,context);
        session.setAttribute(EntraDevelopmentAuthenticationController.class.getName()+".handle",HANDLE);
        return request.session(session).secure(true).with(r->{r.setServerName("localhost");r.setServerPort(8443);r.setRemoteAddr("127.0.0.1");return r;});
    }
    @Test void unauthenticatedDeniedBeforeRead() throws Exception {
        try(var h=harness(true)){h.mvc.perform(get(PATH)).andExpect(status().isUnauthorized());assertEquals(0,h.state.reads);}
    }
    @Test void disabledDeniedEvenWithAuthenticatedRegistryGrant() throws Exception {
        try(var h=harness(false)){h.mvc.perform(authenticated(get(PATH))).andExpect(status().isForbidden());assertEquals(0,h.state.reads);}
    }
    @Test void productionProfileAndMissingRegistryBindingCannotEnableReads() throws Exception {
        try(var h=harness(true,"paper","production")){h.mvc.perform(authenticated(get(PATH))).andExpect(status().isForbidden());assertEquals(0,h.state.reads);}
        try(var h=harness(true)){
            when(h.state.registry.find(anyString())).thenReturn(Optional.empty());
            h.mvc.perform(authenticated(get(PATH))).andExpect(status().isForbidden());assertEquals(0,h.state.reads);
        }
    }
    @Test void exactAccountFreshRegistryGrantReadsNoStoreSanitizedProjection() throws Exception {
        try(var h=harness(true)){h.mvc.perform(authenticated(get(PATH))).andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"))
                .andExpect(jsonPath("$.schemaVersion").value("PaperMonitoring.v1")).andExpect(jsonPath("$.capital.cash").value("100000"))
                .andExpect(jsonPath("$.pnl.valuationStatus").value("LEDGER_FLAT")).andExpect(jsonPath("$.health.liveExecutionAuthorized").value(false))
                .andExpect(jsonPath("$.risk.recoveryStatus").value("RECOVERY_REQUIRED"));assertEquals(1,h.state.reads);}
    }
    @Test void allReadViewsAreAuthenticatedAndAvailable() throws Exception {
        try(var h=harness(true)){for(String view:List.of("capital","positions","orders","fills","pnl","daily-performance","risk","session","recovery","reconciliation","health"))
            h.mvc.perform(authenticated(get("/api/paper/v1/accounts/"+ACCOUNT+"/"+view))).andExpect(status().isOk());assertEquals(11,h.state.reads);}
    }
    @Test void accountPathCannotSelectAnotherAccount() throws Exception {
        try(var h=harness(true)){h.mvc.perform(authenticated(get(PATH.replace(ACCOUNT.toString(),UUID.randomUUID().toString())))).andExpect(status().isForbidden());assertEquals(0,h.state.reads);}
    }
    @Test void registryAccountGrantCannotBeBypassedByConfiguredPath() throws Exception {
        try(var h=harness(true)){h.state.session=Fixture.session(GRANTS,Set.of("other-account"),false);h.mvc.perform(authenticated(get(PATH))).andExpect(status().isForbidden());assertEquals(0,h.state.reads);}
    }
    @Test void missingPermissionRevokedAndStaleRegistryAllFailClosed() throws Exception {
        try(var h=harness(true)){
            h.state.session=Fixture.session(Set.of(Permission.RISK_READ),Set.of("paper-operator-account"),false);
            h.mvc.perform(authenticated(get(PATH))).andExpect(status().isForbidden());
            h.state.session=Fixture.session(GRANTS,Set.of("paper-operator-account"),true);
            h.mvc.perform(authenticated(get(PATH))).andExpect(status().isForbidden());
            h.state.session=Fixture.session(GRANTS,Set.of("paper-operator-account"),false);h.state.observation=NOW.minusSeconds(6);
            h.mvc.perform(authenticated(get(PATH))).andExpect(status().isForbidden());assertEquals(0,h.state.reads);
        }
    }
    @Test void spoofedHeadersAndUnsafeTransportDenied() throws Exception {
        try(var h=harness(true)){
            h.mvc.perform(authenticated(get(PATH)).header("X-Forwarded-For","127.0.0.1")).andExpect(status().isForbidden());
            h.mvc.perform(authenticated(get(PATH)).secure(false)).andExpect(status().isForbidden());
            h.mvc.perform(authenticated(get(PATH)).queryParam("account","other-account")).andExpect(status().isForbidden());assertEquals(0,h.state.reads);
        }
    }
    @Test void noMutationEndpointAndUnavailableResponseDoesNotLeakDiagnostics() throws Exception {
        try(var h=harness(true)){
            h.mvc.perform(authenticated(post(PATH))).andExpect(status().isForbidden());
            h.state.corrupt=true;
            String body=h.mvc.perform(authenticated(get(PATH))).andExpect(status().isServiceUnavailable()).andReturn().getResponse().getContentAsString();
            assertFalse(body.contains("sensitive"));assertFalse(body.contains(HANDLE));
        }
    }
}
