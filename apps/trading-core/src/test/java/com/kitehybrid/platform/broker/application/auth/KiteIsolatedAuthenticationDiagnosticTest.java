package com.kitehybrid.platform.broker.application.auth;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class KiteIsolatedAuthenticationDiagnosticTest {
    private static final Instant NOW = Instant.parse("2026-11-28T10:00:00Z");

    @Test void isolatedProofIsConsumedBeforeExchangeAndNeverInstallsASession() {
        var attemptsStore = mock(KiteLoginAttemptStore.class);
        when(attemptsStore.consume(any(), any())).thenReturn(true, false);
        var attempts = new KiteLoginAttemptUseCase(attemptsStore, Clock.fixed(NOW, ZoneOffset.UTC));
        var gateway = mock(KiteAuthenticationGateway.class);
        var token = new KiteAccessToken("fixture", NOW, NOW.plusSeconds(60));
        when(gateway.exchange("request")).thenReturn(token);
        var isolated = mock(KiteIsolatedAuthenticationDiagnostic.IsolatedStore.class);
        when(isolated.load()).thenReturn(token);
        var diagnostic = new KiteIsolatedAuthenticationDiagnostic(attempts, gateway, isolated,
                Clock.fixed(NOW, ZoneOffset.UTC));
        String nonce = diagnostic.begin();
        diagnostic.loginUrl(nonce);
        assertThat(diagnostic.complete(nonce, "wrong", "request", "success", "login")).isFalse();
        verify(gateway, never()).exchange(any());
        verifyNoInteractions(isolated);
        assertThat(diagnostic.complete(nonce, nonce, "request", "success", "login")).isTrue();
        var order = inOrder(attemptsStore, gateway, isolated);
        order.verify(attemptsStore).consume(any(), any());
        order.verify(gateway).exchange("request");
        order.verify(isolated).save(token);
        order.verify(isolated).load();
        assertThat(diagnostic.complete(nonce, nonce, "request", "success", "login")).isFalse();
        assertThrows(IllegalStateException.class, diagnostic::begin);
        verify(gateway, times(1)).exchange(any());
    }

    @Test void aReadbackMismatchDoesNotReportSuccess() {
        var attemptStore = mock(KiteLoginAttemptStore.class);
        when(attemptStore.consume(any(), any())).thenReturn(true);
        var gateway = mock(KiteAuthenticationGateway.class);
        when(gateway.exchange(any())).thenReturn(new KiteAccessToken("one", NOW, NOW.plusSeconds(60)));
        var isolated = mock(KiteIsolatedAuthenticationDiagnostic.IsolatedStore.class);
        when(isolated.load()).thenReturn(new KiteAccessToken("two", NOW, NOW.plusSeconds(60)));
        var diagnostic = new KiteIsolatedAuthenticationDiagnostic(
                new KiteLoginAttemptUseCase(attemptStore, Clock.fixed(NOW, ZoneOffset.UTC)),
                gateway, isolated, Clock.fixed(NOW, ZoneOffset.UTC));
        String nonce = diagnostic.begin();
        diagnostic.loginUrl(nonce);
        assertThat(diagnostic.complete(nonce, nonce, "request", "success", "login")).isFalse();
    }
}
