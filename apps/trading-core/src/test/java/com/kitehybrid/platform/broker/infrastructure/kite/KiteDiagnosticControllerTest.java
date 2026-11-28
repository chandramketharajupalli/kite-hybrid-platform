package com.kitehybrid.platform.broker.infrastructure.kite;

import com.kitehybrid.platform.broker.application.auth.*;
import jakarta.servlet.http.Cookie;
import java.time.*;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class KiteDiagnosticControllerTest {
    @Test void callbackNeedsBrowserBindingAndCannotReplayOrExposeTradingAuthority() {
        var now=Instant.parse("2026-11-28T10:00:00Z");
        var clock=Clock.fixed(now,ZoneOffset.UTC);
        var attempts=mock(KiteLoginAttemptStore.class);
        when(attempts.consume(any(),any())).thenReturn(true);
        var gateway=mock(KiteAuthenticationGateway.class);
        when(gateway.loginUrl(any())).thenReturn("https://kite.example/login");
        var token=new KiteAccessToken("synthetic",now,now.plusSeconds(60));
        when(gateway.exchange("request")).thenReturn(token);
        var store=mock(KiteIsolatedAuthenticationDiagnostic.IsolatedStore.class);
        when(store.load()).thenReturn(token);
        var diagnostic=new KiteIsolatedAuthenticationDiagnostic(new KiteLoginAttemptUseCase(attempts,clock),gateway,store,clock);
        var controller=new KiteDiagnosticController(diagnostic,new KiteAuthenticationProperties(
                "http://localhost:8080/api/broker/kite/auth/callback", ""));
        var request=request();
        var login=controller.login(request);
        assertThat(login.getStatusCode().value()).isEqualTo(302);
        String cookie=login.getHeaders().getFirst("Set-Cookie");
        String nonce=cookie.substring(cookie.indexOf('=')+1,cookie.indexOf(';'));
        var callback=request();
        assertThat(controller.callback("request",nonce,"success","login",callback).getStatusCode().value()).isEqualTo(403);
        verify(gateway,never()).exchange(any());
        callback.setCookies(new Cookie("KITE_DIAGNOSTIC_NONCE",nonce));
        assertThat(controller.callback("request",nonce,"success","login",callback).getStatusCode().value()).isEqualTo(200);
        assertThat(controller.callback("request",nonce,"success","login",callback).getStatusCode().value()).isEqualTo(403);
        verify(gateway,times(1)).exchange("request");
        assertThat(controller.status(request).getBody().toString()).contains("tradingAuthority=false");
    }
    @Test void rejectsForwardedOrNonlocalRequests() {
        var diagnostic=mock(KiteIsolatedAuthenticationDiagnostic.class);
        var controller=new KiteDiagnosticController(diagnostic,new KiteAuthenticationProperties(
                "http://localhost:8080/api/broker/kite/auth/callback", ""));
        var request=request(); request.addHeader("X-Forwarded-Host","evil");
        assertThat(controller.login(request).getStatusCode().value()).isEqualTo(403);
        verifyNoInteractions(diagnostic);
    }
    private static MockHttpServletRequest request(){
        var request=new MockHttpServletRequest(); request.setRemoteAddr("127.0.0.1");
        request.setScheme("http");request.setServerName("localhost");request.setServerPort(8080);return request;
    }
}
