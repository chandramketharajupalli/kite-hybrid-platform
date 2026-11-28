package com.kitehybrid.platform.paper.infrastructure.monitoring;

import com.kitehybrid.platform.paper.application.PaperMonitoringService;
import com.kitehybrid.platform.paper.domain.PaperAccount;
import com.kitehybrid.platform.trading.application.OperatorSessionLifecycle;
import com.kitehybrid.platform.trading.application.OperatorSessionRegistryPort;
import com.kitehybrid.platform.trading.infrastructure.EntraDevelopmentAuthenticationController;
import com.kitehybrid.platform.trading.infrastructure.EntraDevelopmentAuthenticationProperties;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/** Reads only, never uses caller account/header claims as grants or invokes recovery/trading commands. */
@RestController
@Profile("paper & !production")
@ConditionalOnExpression("${paper.monitoring.enabled:false} and ${paper.runtime.enabled:false}")
public final class PaperMonitoringController {
    private final PaperMonitoringService monitoring;
    private final Environment environment;
    private final ObjectProvider<EntraDevelopmentAuthenticationProperties> policy;
    private final ObjectProvider<OperatorSessionRegistryPort> registry;
    private final Clock clock;
    public PaperMonitoringController(@Qualifier("paperMonitoringService") PaperMonitoringService monitoring,
            Environment environment,
            @Qualifier("entraDevelopmentPolicy") ObjectProvider<EntraDevelopmentAuthenticationProperties> policy,
            @Qualifier("entraDevelopmentRegistry") ObjectProvider<OperatorSessionRegistryPort> registry,
            @Qualifier("paperClock") Clock clock) {
        this.monitoring = monitoring; this.environment = environment; this.policy = policy; this.registry = registry; this.clock = clock;
    }
    @GetMapping(value = "/api/paper/v1/accounts/{accountId}/{view}", produces = "application/json")
    public ResponseEntity<?> read(@PathVariable UUID accountId, @PathVariable String view, HttpServletRequest request) {
        // Require all three grants since summary/health include financial and risk metadata.
        var authentication = org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()
                || authentication instanceof org.springframework.security.authentication.AnonymousAuthenticationToken)
            return safe(401, Map.of("code", "OPERATOR_AUTHENTICATION_REQUIRED"));
        if (!authorized(accountId, request)) return safe(403, Map.of("code", "PAPER_ACCESS_DENIED"));
        if (!List.of("summary", "capital", "positions", "orders", "fills", "pnl", "daily-performance",
                "risk", "session", "recovery", "reconciliation", "health").contains(view))
            return safe(404, Map.of("code", "PAPER_VIEW_UNAVAILABLE"));
        try {
            var snapshot = monitoring.read(new PaperAccount.Id(accountId));
            Object body = switch (view) {
                case "capital" -> snapshot.capital(); case "positions" -> snapshot.positions();
                case "orders" -> snapshot.orders(); case "fills" -> snapshot.fills(); case "pnl" -> snapshot.pnl();
                case "daily-performance" -> snapshot.dailyPerformance(); case "session" -> snapshot.session();
                case "risk", "recovery" -> snapshot.risk();
                case "reconciliation", "health" -> snapshot.health(); default -> snapshot;
            };
            return safe(200, body);
        } catch (RuntimeException unavailable) {
            return safe(503, Map.of("schemaVersion", "PaperMonitoring.v1", "code", "PAPER_SOURCE_UNAVAILABLE"));
        }
    }
    private boolean authorized(UUID account, HttpServletRequest request) {
        try {
            var settings = policy.getIfAvailable(); var sessions = registry.getIfAvailable();
            if (settings == null || sessions == null || !settings.enabled()
                    || !account.toString().equals(environment.getProperty("paper.monitoring.account-id"))
                    || !account.toString().equals(environment.getProperty("paper.runtime.account-id"))
                    || !request.isSecure() || !"localhost".equals(request.getServerName())
                    || request.getServerPort() != environment.getProperty("server.port", Integer.class, 8443)
                    || !List.of("127.0.0.1", "::1", "0:0:0:0:0:0:0:1").contains(request.getRemoteAddr())
                    || request.getQueryString() != null || request.isRequestedSessionIdFromURL()) return false;
            var headers = request.getHeaderNames();
            while (headers.hasMoreElements()) {
                String header = headers.nextElement().toLowerCase(java.util.Locale.ROOT);
                if (header.equals("forwarded") || header.startsWith("x-forwarded-")) return false;
            }
            var hosts = request.getHeaders("Host");
            if (hosts != null && hosts.hasMoreElements()
                    && (!("localhost:" + request.getServerPort()).equals(hosts.nextElement()) || hosts.hasMoreElements())) return false;
            int cookies = 0;
            if (request.getCookies() != null) for (var cookie : request.getCookies()) if ("JSESSIONID".equals(cookie.getName())) cookies++;
            if (cookies > 1) return false;
            var session = request.getSession(false);
            Object handle = session == null ? null : session.getAttribute(EntraDevelopmentAuthenticationController.class.getName() + ".handle");
            if (!(handle instanceof String binding)) return false;
            String operatorAccount = environment.getProperty("paper.monitoring.operator-account");
            if (operatorAccount == null || operatorAccount.isBlank()) return false;
            var lifecycle = new OperatorSessionLifecycle(sessions, clock, settings.localPolicy());
            return List.of("/api/trading/positions", "/api/trading/orders", "/api/trading/risk/status").stream()
                    .allMatch(endpoint -> lifecycle.assess(binding, "GET", endpoint, operatorAccount).diagnosticReady());
        } catch (RuntimeException unavailable) { return false; }
    }
    private static ResponseEntity<?> safe(int status, Object body) {
        return ResponseEntity.status(status).header("Cache-Control", "no-store").header("Pragma", "no-cache")
                .header("Referrer-Policy", "no-referrer").header("X-Content-Type-Options", "nosniff").body(body);
    }
}
