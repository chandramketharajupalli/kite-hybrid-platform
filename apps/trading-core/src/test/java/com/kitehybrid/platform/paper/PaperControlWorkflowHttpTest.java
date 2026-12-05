package com.kitehybrid.platform.paper;

import com.fasterxml.jackson.databind.*;
import com.kitehybrid.platform.order.domain.command.OrderSide;
import com.kitehybrid.platform.paper.application.*;
import com.kitehybrid.platform.paper.domain.*;
import com.kitehybrid.platform.paper.infrastructure.monitoring.*;
import com.kitehybrid.platform.paper.infrastructure.runtime.PaperRuntimeGuard;
import com.kitehybrid.platform.trading.application.*;
import com.kitehybrid.platform.trading.domain.OperatorPrincipal.Permission;
import com.kitehybrid.platform.trading.infrastructure.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import static com.kitehybrid.platform.paper.PaperSignalFixtures.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class PaperControlWorkflowHttpTest {
    @SuppressWarnings("unchecked") @Test void httpCommandWorkflowReconcilesAndRecordsMarketClose() throws Exception {
        var account=new PaperAccount.Id(PaperRuntimeGuard.ACCOUNT);var f=new PaperSignalWorkflowTest.Fixture(account);
        var handle="synthetic_session_binding_1234567890";var now=f.clock.instant();
        var permissions=Set.of(Permission.POSITIONS_READ,Permission.ORDERS_READ,Permission.RISK_READ,Permission.PAPER_CONTROL);
        var settings=new EntraDevelopmentAuthenticationProperties(true,"issuer","client","subject",null,null,null,null,null,null,null,null,
                "v1","account",Set.of("account"),permissions,Duration.ofMinutes(10),Duration.ofMinutes(2),Duration.ofMinutes(1));
        ObjectProvider<EntraDevelopmentAuthenticationProperties> policies=mock(ObjectProvider.class);when(policies.getIfAvailable()).thenReturn(settings);
        var registry=mock(OperatorSessionRegistryPort.class);ObjectProvider<OperatorSessionRegistryPort> registries=mock(ObjectProvider.class);when(registries.getIfAvailable()).thenReturn(registry);
        var event=new OperatorSessionRegistryPort.Event("issuer","subject","client",UUID.randomUUID(),now.minusSeconds(30),OperatorSessionRegistryPort.Trust.VERIFIED_OPERATOR_ASSERTION);
        var session=new OperatorSessionRegistryPort.Session(OperatorSessionLifecycle.hashHandle(handle),event,now.plusSeconds(570),now,Duration.ofMinutes(2),permissions,Set.of("account"),"v1",false,1);
        when(registry.find(anyString())).thenAnswer(x->Optional.of(new OperatorSessionRegistryPort.Observation(session,f.clock.instant())));
        var env=new MockEnvironment().withProperty("paper.monitoring.operator-account","account")
                .withProperty("paper.monitoring.account-id",account.value().toString()).withProperty("paper.runtime.account-id",account.value().toString()).withProperty("server.port","8443");
        var monitor=new PaperMonitoringController(mock(PaperMonitoringService.class),env,policies,registries,f.clock);
        var controller=new PaperControlController(monitor,policies,registries,f.book,f.workflow,f.risk,new PaperAccountInitialization(f.store,f.clock),
                new PaperSessionLifecycle(f.store,f.clock),f.store,PaperEodWorkflowTest.calendar(),f.clock,env);
        var mvc=MockMvcBuilders.standaloneSetup(controller).build();var mapper=new ObjectMapper().findAndRegisterModules().disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        var http=new MockHttpSession();http.setAttribute(EntraDevelopmentAuthenticationController.class.getName()+".handle",handle);
        SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated("operator",null,List.of()));
        try{
            var signal=f.request("AARTIIND","S01",10,"100");var provenance=provenance("fabricated","c".repeat(64),now,now.plusSeconds(5));
            var fixture=new PaperControlController.Fixture(List.of(new PaperControlController.Observation(signal.signal().instrumentId().value(),d("100"),now)),provenance);
            call(mvc,mapper,http,"fixtures",fixture);call(mvc,mapper,http,"signal",signal);
            assertEquals(1,f.store.snapshot().orders().size());assertTrue(f.store.snapshot().fills().isEmpty());
            var fill=new PaperFill(UUID.randomUUID(),account,signal.orderId(),signal.signal().instrumentId(),OrderSide.BUY,10,d("100"),d("1"),"entry-event","synthetic.v1",now);
            call(mvc,mapper,http,"entry-fill",new PaperControlController.FillRequest(signal,"entry-fill",fill));
            assertEquals(10,f.store.snapshot().positions().get(signal.signal().instrumentId()).quantity());
            f.clock.now=now.plusSeconds(1);
            var exitFixture=new PaperControlController.Fixture(List.of(new PaperControlController.Observation(signal.signal().instrumentId().value(),d("103"),f.clock.now)),
                    provenance("fabricated-exit","d".repeat(64),f.clock.now,f.clock.now.plusSeconds(5)));
            call(mvc,mapper,http,"fixtures",exitFixture);
            var instruction=new PaperAutomatedWorkflow.ExitInstruction(UUID.randomUUID(),f.clock.now,10,d("0.02"),d("0.02"));
            call(mvc,mapper,http,"exit",new PaperControlController.ExitRequest(signal,instruction));
            var exit=f.store.snapshot().orders().values().stream().filter(order->order.side()==OrderSide.SELL).findFirst().orElseThrow();
            assertEquals(10,f.store.snapshot().positions().get(signal.signal().instrumentId()).quantity(),"exit admission cannot fabricate a fill");
            var exitFill=new PaperFill(UUID.randomUUID(),account,exit.id(),signal.signal().instrumentId(),OrderSide.SELL,10,d("103"),d("1"),"exit-event","synthetic.v1",f.clock.now);
            call(mvc,mapper,http,"exit-fill",new PaperControlController.ExitFillRequest(signal,instruction,"exit-fill",exitFill));
            assertEquals(0,f.store.snapshot().positions().get(signal.signal().instrumentId()).quantity());
            call(mvc,mapper,http,"reconcile",new PaperControlController.SessionRequest(f.context.scenario(),PaperEodWorkflowTest.DATE,d("100000"),"test",""));
            assertEquals(2,f.store.snapshot().fills().size());

            var reconciled = f.store.snapshot();
            var ledgerHash = PaperLedgerFingerprint.of(reconciled);
            var riskSession = f.store.control().session();
            var sessionDay = PaperEodWorkflowTest.DATE;
            assertTrue(f.store.inAccountTransaction(account, locked -> locked.sessionClose(sessionDay)).isEmpty());

            var scheduler = PaperRuntimeSchedulerTest.scheduler(f);
            f.clock.now = PaperEodWorkflowTest.schedule().marketClose();
            var close = scheduler.tick();
            assertEquals("SESSION_CLOSED", close.status());
            assertTrue(close.closeRecorded());
            var proof = f.store.inAccountTransaction(account, locked -> locked.sessionClose(sessionDay)).orElseThrow();
            assertEquals(ledgerHash, proof.ledgerStateHash());
            assertEquals(reconciled.account().revision(), proof.ledgerRevision());
            assertEquals(ledgerHash, PaperLedgerFingerprint.of(f.store.snapshot()));
            assertTrue(f.store.snapshot().reservations().isEmpty());
            assertTrue(f.store.control().emergencyStop());
            assertEquals("", f.store.control().recoveryEpoch());
            assertEquals(riskSession, f.store.control().session());

            var riskRevision = f.store.control().revision();
            f.clock.now = f.clock.now.plusSeconds(1);
            assertEquals("SESSION_CLOSED", scheduler.tick().status());
            assertEquals(proof, f.store.inAccountTransaction(account, locked -> locked.sessionClose(sessionDay)).orElseThrow());
            assertEquals(ledgerHash, PaperLedgerFingerprint.of(f.store.snapshot()));
            assertEquals(riskRevision, f.store.control().revision());
        }finally{SecurityContextHolder.clearContext();}
    }
    private static void call(org.springframework.test.web.servlet.MockMvc mvc,ObjectMapper mapper,MockHttpSession session,String action,Object body)throws Exception{
        mvc.perform(post("/api/paper/v1/control/"+action).session(session).secure(true).contentType("application/json").content(mapper.writeValueAsBytes(body))
                .with(r->{r.setServerName("localhost");r.setServerPort(8443);r.setRemoteAddr("127.0.0.1");return r;})).andExpect(status().isOk());
    }
}
