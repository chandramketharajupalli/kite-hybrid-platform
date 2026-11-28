package com.kitehybrid.platform.broker.infrastructure.kite;

import com.kitehybrid.platform.broker.application.auth.KiteIsolatedAuthenticationDiagnostic;
import com.kitehybrid.platform.broker.application.auth.KiteLoginAttemptUseCase;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.time.Duration;
import java.util.Map;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** One-shot, loopback-only browser delivery for the isolated diagnostic application. */
@RestController
@Profile("kite-isolated-diagnostic")
final class KiteDiagnosticController {
    private static final String COOKIE = "KITE_DIAGNOSTIC_NONCE";
    private static final String PATH = "/api/broker/kite/auth";
    private final KiteIsolatedAuthenticationDiagnostic diagnostic;
    private final URI callback;
    private volatile boolean complete;
    KiteDiagnosticController(KiteIsolatedAuthenticationDiagnostic diagnostic, KiteAuthenticationProperties properties) {
        this.diagnostic = diagnostic;
        this.callback = properties.redirectUri();
        if (!"127.0.0.1".equals(callback.getHost()) && !"localhost".equals(callback.getHost()))
            throw new IllegalArgumentException("Diagnostic callback must be local");
        int port = callback.getPort() < 0 ? ("https".equals(callback.getScheme()) ? 443 : 80) : callback.getPort();
        if (port < 1 || port > 65535 || !"/api/broker/kite/auth/callback".equals(callback.getPath()))
            throw new IllegalArgumentException("Diagnostic callback rejected");
    }
    @GetMapping(PATH + "/login") ResponseEntity<?> login(HttpServletRequest request) {
        if (!local(request)) return safe(403).body(Map.of("code", "DIAGNOSTIC_DENIED"));
        try {
            String nonce = diagnostic.begin();
            String url = diagnostic.loginUrl(nonce);
            return safe(302).header(HttpHeaders.LOCATION, url)
                    .header(HttpHeaders.SET_COOKIE, cookie(nonce, KiteLoginAttemptUseCase.LIFETIME)).build();
        } catch (RuntimeException failure) { return safe(503).body(Map.of("code", "DIAGNOSTIC_UNAVAILABLE")); }
    }
    @GetMapping(PATH + "/callback") ResponseEntity<?> callback(
            @RequestParam(name="request_token", required=false) String token,
            @RequestParam(required=false) String state, @RequestParam(required=false) String status,
            @RequestParam(required=false) String action, HttpServletRequest request) {
        if (!local(request)) return safe(403).body(Map.of("code", "DIAGNOSTIC_DENIED"));
        try {
            boolean ok = diagnostic.complete(single(request,"state",state), nonce(request),
                    single(request,"request_token",token), single(request,"status",status), single(request,"action",action));
            complete = ok;
            return safe(ok ? 200 : 403).header(HttpHeaders.SET_COOKIE, cookie("", Duration.ZERO))
                    .body(Map.of("code", ok ? "DIAGNOSTIC_AUTHENTICATED" : "DIAGNOSTIC_REJECTED"));
        } catch (RuntimeException failure) {
            return safe(503).header(HttpHeaders.SET_COOKIE, cookie("", Duration.ZERO))
                    .body(Map.of("code", "DIAGNOSTIC_UNAVAILABLE"));
        }
    }
    @GetMapping(PATH + "/status") ResponseEntity<?> status(HttpServletRequest request) {
        if (!local(request)) return safe(403).body(Map.of("code", "DIAGNOSTIC_DENIED"));
        try { return safe(200).body(Map.of("authenticated", complete && diagnostic.authenticated(), "tradingAuthority", false)); }
        catch (RuntimeException failure) { return safe(503).body(Map.of("code", "DIAGNOSTIC_UNAVAILABLE")); }
    }
    private boolean local(HttpServletRequest request) {
        int port = callback.getPort() < 0 ? ("https".equals(callback.getScheme()) ? 443 : 80) : callback.getPort();
        return ("127.0.0.1".equals(request.getRemoteAddr()) || "::1".equals(request.getRemoteAddr()))
                && callback.getScheme().equals(request.getScheme()) && callback.getHost().equals(request.getServerName())
                && port == request.getServerPort() && request.getHeader("Forwarded") == null
                && request.getHeader("X-Forwarded-For") == null && request.getHeader("X-Forwarded-Host") == null
                && request.getHeader("X-Forwarded-Proto") == null && request.getHeader("X-Forwarded-Port") == null;
    }
    private String cookie(String value, Duration duration) {
        return ResponseCookie.from(COOKIE,value).path(PATH).httpOnly(true).sameSite("Lax")
                .secure("https".equals(callback.getScheme())).maxAge(duration).build().toString();
    }
    private static String single(HttpServletRequest request,String name,String value) {
        String[] values=request.getParameterValues(name); return values != null && values.length != 1 ? "" : value;
    }
    private static String nonce(HttpServletRequest request) {
        String value=null; Cookie[] cookies=request.getCookies();
        if(cookies!=null) for(Cookie cookie:cookies) if(COOKIE.equals(cookie.getName())) {
            if(value!=null)return ""; value=cookie.getValue();
        }
        return value;
    }
    private static ResponseEntity.BodyBuilder safe(int status) {
        return ResponseEntity.status(status).header(HttpHeaders.CACHE_CONTROL,"no-store")
                .header("Pragma","no-cache").header("Referrer-Policy","no-referrer")
                .header("X-Content-Type-Options","nosniff");
    }
}
