package com.kitehybrid.platform.paper.infrastructure.monitoring;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.kitehybrid.platform.historical.domain.TradingCalendar;
import com.kitehybrid.platform.paper.application.*;
import com.kitehybrid.platform.trading.application.*;
import com.kitehybrid.platform.trading.domain.OperatorPrincipal.Permission;
import com.kitehybrid.platform.trading.infrastructure.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PaperControlControllerTest {
    static final Instant NOW=Instant.parse("2026-10-05T04:05:00Z");
    static final String HANDLE="synthetic_session_binding_1234567890";
    PaperAutomatedFixtureBook book;
    OperatorSessionRegistryPort registry;
    OperatorSessionRegistryPort.Session session;
    PaperControlController controller;
    MockHttpServletRequest request;
    MockEnvironment environment;
    @SuppressWarnings("unchecked") @BeforeEach void setup(){
        var clock=Clock.fixed(NOW,ZoneOffset.UTC);book=new PaperAutomatedFixtureBook(clock);
        var monitor=mock(PaperMonitoringController.class);when(monitor.authorized(any(),any())).thenReturn(true);
        registry=mock(OperatorSessionRegistryPort.class);
        var permissions=Set.of(Permission.POSITIONS_READ,Permission.ORDERS_READ,Permission.RISK_READ,Permission.PAPER_CONTROL);
        var policy=new EntraDevelopmentAuthenticationProperties(true,"issuer","client","subject",null,null,null,null,null,null,null,null,
                "v1","account",Set.of("account"),permissions,Duration.ofMinutes(10),Duration.ofMinutes(2),Duration.ofMinutes(1));
        ObjectProvider<EntraDevelopmentAuthenticationProperties> policies=mock(ObjectProvider.class);when(policies.getIfAvailable()).thenReturn(policy);
        ObjectProvider<OperatorSessionRegistryPort> registries=mock(ObjectProvider.class);when(registries.getIfAvailable()).thenReturn(registry);
        var event=new OperatorSessionRegistryPort.Event("issuer","subject","client",UUID.randomUUID(),NOW.minusSeconds(30),OperatorSessionRegistryPort.Trust.VERIFIED_OPERATOR_ASSERTION);
        session=new OperatorSessionRegistryPort.Session(OperatorSessionLifecycle.hashHandle(HANDLE),event,NOW.plusSeconds(570),NOW,Duration.ofMinutes(2),permissions,Set.of("account"),"v1",false,1);
        when(registry.find(anyString())).thenAnswer(x->Optional.of(new OperatorSessionRegistryPort.Observation(session,NOW)));
        environment=new MockEnvironment().withProperty("paper.monitoring.operator-account","account");
        controller=new PaperControlController(monitor,policies,registries,book,mock(PaperAutomatedWorkflow.class),
                mock(PaperRiskAdmissionCoordinator.class),mock(PaperAccountInitialization.class),mock(PaperSessionLifecycle.class),
                mock(PaperLedgerRepository.class),mock(TradingCalendar.class),clock,environment);
        request=new MockHttpServletRequest();request.getSession().setAttribute(EntraDevelopmentAuthenticationController.class.getName()+".handle",HANDLE);
        SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated("operator",null,List.of()));
    }
    @AfterEach void cleanup(){SecurityContextHolder.clearContext();}
    String payload(){return """
        {"marks":[{"instrumentId":"11111111-1111-4111-8111-111111111111","price":100,"observedAt":"2026-10-05T04:05:00Z"}],
         "provenance":{"sourceIdentity":"fabricated","fingerprint":"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
         "observedAt":"2026-10-05T04:05:00Z","expiresAt":"2026-10-05T04:05:05Z","origin":"SYNTHETIC_FIXTURE","retention":"SYNTHETIC_ONLY"}}
        """;}
    @Test void onlyControlGrantCanLoadSyntheticFixture() throws Exception {
        var json=new ObjectMapper().readTree(payload());
        assertEquals(200,controller.invoke("fixtures",json,request).getStatusCode().value());assertEquals(1,book.get().size());
        session=new OperatorSessionRegistryPort.Session(session.digest(),session.event(),session.absoluteExpiresAt(),session.lastActivityAt(),session.inactivity(),Set.of(Permission.RISK_READ),session.accounts(),session.policyVersion(),false,session.revision());
        assertEquals(403,controller.invoke("fixtures",json,request).getStatusCode().value());
    }
    @Test void unauthenticatedAndNonSyntheticEvidenceFailClosed() throws Exception {
        var mapper=new ObjectMapper();SecurityContextHolder.clearContext();
        assertEquals(403,controller.invoke("fixtures",mapper.readTree(payload()),request).getStatusCode().value());
        SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated("operator",null,List.of()));
        assertEquals(400,controller.invoke("fixtures",mapper.readTree(payload().replace("SYNTHETIC_FIXTURE","LOCAL_UNVERIFIED")),request).getStatusCode().value());
        assertTrue(book.get().isEmpty());
    }
    @Test void configuredAccountMustMatchOwnerApprovedOperatorAccount() throws Exception {
        environment.setProperty("paper.monitoring.operator-account","other-account");
        assertEquals(403,controller.invoke("fixtures",new ObjectMapper().readTree(payload()),request).getStatusCode().value());
        assertTrue(book.get().isEmpty());
    }
}
