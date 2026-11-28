package com.kitehybrid.platform.broker.infrastructure.kite;

import com.kitehybrid.platform.broker.application.auth.*;
import jakarta.servlet.http.Cookie;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.Map;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** In-process browser round trip and atomic callback admission; no provider transport exists. */
class KiteCallbackBoundaryRegressionTest {
    private static final String CALLBACK = "http://localhost:8080/api/broker/kite/auth/callback";
    private static final String COOKIE = "KITE_LOGIN_NONCE";
    private static final String REQUEST = "syntheticRequest";

    @Test void officialRedirectEncodingAndBrowserCookieCompleteTheSameDurableAttempt() {
        var fixture = new Fixture();
        var builder = RestClient.builder();
        var server = MockRestServiceServer.bindTo(builder).build();
        var adapter = new KiteAuthenticationAdapter(
                new KiteProperties("syntheticKey", "syntheticSecret", "", true),
                fixture.properties, builder.build(), fixture.clock);
        when(fixture.authentication.loginUrl(anyString())).thenAnswer(call -> adapter.loginUrl(call.getArgument(0)));
        var login = fixture.controller.login(fixture.request("/api/broker/kite/auth/login"));
        var redirect = URI.create(login.getHeaders().getLocation().toASCIIString());
        String encoded = java.util.Arrays.stream(redirect.getRawQuery().split("&"))
                .filter(part -> part.startsWith("redirect_params=")).findFirst().orElseThrow();
        String roundTrip = URLDecoder.decode(encoded.substring("redirect_params=".length()), StandardCharsets.UTF_8);
        assertThat(roundTrip).startsWith("state=");
        String state = roundTrip.substring("state=".length());
        assertThat(state).matches("[A-Za-z0-9_-]{43}");
        assertThat(login.getHeaders().getFirst("Set-Cookie")).contains(COOKIE + "=" + state, "HttpOnly", "SameSite=Lax");
        var response = new MockHttpServletResponse();
        assertThat(fixture.callback(state, state, response)).isEqualTo(200);
        assertThat(response.getHeader("Set-Cookie")).contains("Max-Age=0");
        verify(fixture.authentication).complete(REQUEST, "success", "login", null);
        server.verify();
    }

    @Test void racingCallbacksAllowExactlyOneExchangeAdmission() throws Exception {
        var fixture = new Fixture();
        String state = fixture.attempts.start();
        var ready = new CountDownLatch(2);
        var release = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            Callable<Integer> callback = () -> {
                ready.countDown();
                if (!release.await(5, TimeUnit.SECONDS)) throw new AssertionError("Callback gate timed out");
                return fixture.callback(state, state, new MockHttpServletResponse());
            };
            var first = pool.submit(callback);
            var second = pool.submit(callback);
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            release.countDown();
            assertThat(java.util.List.of(first.get(5, TimeUnit.SECONDS), second.get(5, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(200, 403);
        }
        verify(fixture.authentication, times(1)).complete(REQUEST, "success", "login", null);
    }

    @Test void wrongBrowserCannotConsumeTheOwnersAttemptAndExpiryCannotBeReplayed() {
        var fixture = new Fixture();
        String owner = fixture.attempts.start();
        String other = fixture.attempts.start();
        assertThat(fixture.callback(owner, other, new MockHttpServletResponse())).isEqualTo(403);
        verify(fixture.authentication, never()).complete(any(), any(), any(), any());
        assertThat(fixture.callback(owner, owner, new MockHttpServletResponse())).isEqualTo(200);
        fixture.clock.now.set(fixture.clock.instant().plus(KiteLoginAttemptUseCase.LIFETIME));
        assertThat(fixture.callback(other, other, new MockHttpServletResponse())).isEqualTo(403);
        verify(fixture.authentication, times(1)).complete(REQUEST, "success", "login", null);
    }

    @Test void failedCompletionCannotReuseTheAlreadyConsumedBrowserAttempt() {
        var fixture = new Fixture();
        String state = fixture.attempts.start();
        when(fixture.authentication.complete(REQUEST, "success", "login", null))
                .thenThrow(new KiteAuthenticationException(KiteAuthenticationException.Code.EXCHANGE_FAILED));

        assertThatThrownBy(() -> fixture.callback(state, state, new MockHttpServletResponse()))
                .isInstanceOf(KiteAuthenticationException.class);
        assertThat(fixture.callback(state, state, new MockHttpServletResponse())).isEqualTo(403);
        verify(fixture.authentication, times(1)).complete(REQUEST, "success", "login", null);
    }

    private static final class Fixture {
        final MutableClock clock = new MutableClock();
        final KiteAuthenticationUseCase authentication = mock(KiteAuthenticationUseCase.class);
        final KiteAuthenticationProperties properties = new KiteAuthenticationProperties(CALLBACK,
                "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=");
        final Map<String, KiteLoginAttempt> pending = new ConcurrentHashMap<>();
        final KiteLoginAttemptUseCase attempts = new KiteLoginAttemptUseCase(new KiteLoginAttemptStore() {
            @Override public void create(KiteLoginAttempt value) { pending.put(value.nonceDigest(), value); }
            @Override public boolean consume(String digest, Instant now) {
                var value = pending.get(digest);
                return value != null && !now.isBefore(value.createdAt()) && now.isBefore(value.expiresAt())
                        && pending.remove(digest, value);
            }
            @Override public int deleteExpired(Instant now, int limit) { return 0; }
        }, clock);
        final KiteAuthenticationController controller = new KiteAuthenticationController(authentication, properties, attempts);
        Fixture() {
            when(authentication.status()).thenReturn(new KiteAuthenticationUseCase.Status(false, "KITE", false,
                    "KITE_AUTH_REQUIRED", "/api/broker/kite/auth/login", false));
            when(authentication.complete(REQUEST, "success", "login", null)).thenReturn(
                    new KiteAuthenticationUseCase.Status(true, "KITE", true, "KITE_AUTHENTICATED", null, true));
        }
        MockHttpServletRequest request(String path) {
            var request = new MockHttpServletRequest("GET", path);
            request.setScheme("http"); request.setServerName("localhost"); request.setServerPort(8080);
            return request;
        }
        int callback(String state, String browserNonce, MockHttpServletResponse response) {
            var request = request("/api/broker/kite/auth/callback");
            request.setParameter("state", state);
            request.setCookies(new Cookie(COOKIE, browserNonce));
            return controller.callback(REQUEST, "success", "login", null, state, request, response).getStatusCode().value();
        }
    }

    private static final class MutableClock extends Clock {
        final AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2026-11-28T04:00:00Z"));
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) {
            if (!ZoneOffset.UTC.equals(zone)) throw new IllegalArgumentException("UTC clock required");
            return this;
        }
        @Override public Instant instant() { return now.get(); }
    }
}
