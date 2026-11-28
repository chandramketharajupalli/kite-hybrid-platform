package com.kitehybrid.platform.paper.infrastructure.monitoring;

import com.kitehybrid.platform.paper.application.*;
import com.kitehybrid.platform.trading.infrastructure.EntraDevelopmentAuthenticationConfiguration;
import com.kitehybrid.platform.trading.infrastructure.EntraDevelopmentAuthenticationController;
import com.kitehybrid.platform.trading.infrastructure.TradingReadConfiguration;
import java.time.Clock;
import java.util.Map;
import java.util.function.Supplier;
import com.kitehybrid.platform.shared.domain.Identifiers.InstrumentId;
import org.springframework.beans.factory.ObjectProvider;
import java.util.Arrays;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.annotation.*;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.util.matcher.AntPathRequestMatcher;

/** Narrow read-only security boundary; existing separately approved Entra authentication owns sessions. */
@Configuration(proxyBeanMethods = false)
@EnableWebSecurity
@Import({EntraDevelopmentAuthenticationConfiguration.class, EntraDevelopmentAuthenticationController.class,
        TradingReadConfiguration.class, PaperMonitoringController.class, PaperControlController.class})
public class PaperMonitoringConfiguration {
    @Bean
    @Order(-1)
    public SecurityFilterChain paperMonitoringChain(HttpSecurity http, Environment environment) throws Exception {
        boolean enabled = environment.getProperty("paper.monitoring.enabled", Boolean.class, false)
                && environment.getProperty("paper.runtime.enabled", Boolean.class, false)
                && Arrays.asList(environment.getActiveProfiles()).contains("paper")
                && !Arrays.asList(environment.getActiveProfiles()).contains("production");
        http.securityMatcher(new AntPathRequestMatcher("/api/paper/v1/**"));
        http.authorizeHttpRequests(rules -> {
            if (enabled) rules.requestMatchers(HttpMethod.GET, "/api/paper/v1/**").authenticated();
            if (enabled && environment.getProperty("paper.control.enabled", Boolean.class, false))
                rules.requestMatchers(HttpMethod.POST, "/api/paper/v1/control/**").authenticated();
            rules.anyRequest().denyAll();
        });
        var contexts = new HttpSessionSecurityContextRepository();
        contexts.setDisableUrlRewriting(true);
        http.securityContext(c -> c.requireExplicitSave(true).securityContextRepository(contexts));
        http.httpBasic(b -> b.disable()).formLogin(f -> f.disable()).logout(l -> l.disable());
        http.requestCache(c -> c.disable());
        http.exceptionHandling(e -> e.authenticationEntryPoint((request, response, failure) -> {
            response.setHeader("Cache-Control", "no-store"); response.sendError(401);
        }).accessDeniedHandler((request, response, failure) -> {
            response.setHeader("Cache-Control", "no-store"); response.sendError(403);
        }));
        return http.build();
    }
    @Configuration(proxyBeanMethods = false)
    @Profile("paper & !production")
    @ConditionalOnExpression("${paper.monitoring.enabled:false} and ${paper.runtime.enabled:false}")
    static class Enabled {
        @Bean("paperMonitoringService")
        PaperMonitoringService service(@Qualifier("paperLedgerRepository") PaperLedgerRepository repository,
                @Qualifier("paperClock") Clock clock,
                @Qualifier("paperRiskAdmissionCoordinator") PaperRiskAdmissionCoordinator coordinator,
                @Qualifier("paperMonitoringMarks") ObjectProvider<Supplier<Map<InstrumentId,PaperAdmissionPolicy.Mark>>> marks) {
            return new PaperMonitoringService(repository, clock, coordinator::recovered, marks.getIfAvailable(() -> Map::of));
        }
    }
}
