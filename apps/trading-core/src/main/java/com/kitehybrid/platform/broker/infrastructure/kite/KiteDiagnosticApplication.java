package com.kitehybrid.platform.broker.infrastructure.kite;

import com.kitehybrid.platform.broker.application.auth.KiteIsolatedAuthenticationDiagnostic;
import com.kitehybrid.platform.broker.application.auth.KiteLoginAttemptUseCase;
import java.time.Clock;
import java.util.Arrays;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.http.HttpMethod;

/** Separate explicit entry point: no component scan, trading session, migration or startup restore. */
@Profile("kite-isolated-diagnostic")
@ConditionalOnProperty(name="kite.diagnostic.enabled", havingValue="true")
@EnableAutoConfiguration(excludeName={
        "org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration",
        "org.springframework.boot.autoconfigure.flyway.FlywayAutoConfiguration",
        "org.springframework.boot.autoconfigure.data.redis.RedisAutoConfiguration",
        "org.springframework.boot.autoconfigure.security.servlet.SecurityAutoConfiguration",
        "org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration"})
@Import(KiteDiagnosticController.class)
@EnableWebSecurity
public class KiteDiagnosticApplication {
    public static void main(String[] args) {
        var app = new SpringApplication(KiteDiagnosticApplication.class);
        app.addInitializers(context -> require(context.getEnvironment()));
        app.run(args);
    }
    @Bean KiteAuthenticationProperties diagnosticAuthenticationProperties(Environment e) {
        require(e);
        var result = new KiteAuthenticationProperties(e.getProperty("kite.auth.redirect-url", ""),
                e.getProperty("kite.auth.encryption-key", ""));
        result.requireConfigured();
        var callback = result.redirectUri();
        int callbackPort = callback.getPort() < 0 ? ("https".equals(callback.getScheme()) ? 443 : 80) : callback.getPort();
        if (callbackPort < 1 || callbackPort > 65535 || callbackPort != e.getProperty("server.port", Integer.class, 8080)
                || (!"127.0.0.1".equals(callback.getHost()) && !"localhost".equals(callback.getHost())))
            throw new IllegalArgumentException("Diagnostic callback rejected");
        return result;
    }
    @Bean SecurityFilterChain diagnosticSecurity(HttpSecurity http) throws Exception {
        http.authorizeHttpRequests(rules -> rules
                .requestMatchers(HttpMethod.GET, "/api/broker/kite/auth/login", "/api/broker/kite/auth/callback",
                        "/api/broker/kite/auth/status").permitAll().anyRequest().denyAll());
        http.httpBasic(basic -> basic.disable());
        http.formLogin(form -> form.disable());
        http.logout(logout -> logout.disable());
        http.requestCache(cache -> cache.disable());
        return http.build();
    }
    @Bean KiteIsolatedAuthenticationDiagnostic isolatedKiteDiagnostic(Environment e,
            KiteAuthenticationProperties auth) {
        require(e);
        String apiKey=e.getProperty("kite.api-key", "");
        var properties=new KiteProperties(apiKey,e.getProperty("kite.api-secret", ""),"",true);
        if(!properties.authenticationConfigured())throw new IllegalArgumentException("Diagnostic configuration rejected");
        var raw=new DriverManagerDataSource("jdbc:postgresql://127.0.0.1:55439/kite_auth_diagnostic",
                "kite_auth_diagnostic_app",e.getProperty("kite.diagnostic.database-password", ""));
        var jdbc=new JdbcTemplate(new KiteDiagnosticGuardedDataSource(raw,
                e.getProperty("kite.diagnostic.system-identifier", "")));
        var namespace=KiteDiagnosticPostgresStore.namespace(apiKey);
        var clock=Clock.systemUTC();
        return new KiteIsolatedAuthenticationDiagnostic(
                new KiteLoginAttemptUseCase(new PostgresKiteLoginAttemptStore(jdbc,namespace),clock),
                new KiteAuthenticationAdapter(properties,auth,KiteRestTransport.productionClient(),clock),
                new KiteDiagnosticPostgresStore(jdbc,apiKey,auth.encryptionKey()),clock);
    }
    private static void require(Environment e) {
        if (!Arrays.equals(e.getActiveProfiles(),new String[]{"kite-isolated-diagnostic"})
                || !e.getProperty("kite.diagnostic.enabled",Boolean.class,false)
                || !"PHASE-14.60I-KITE-DIAGNOSTIC-01".equals(e.getProperty("kite.diagnostic.approval", ""))
                || !"127.0.0.1".equals(e.getProperty("server.address", ""))
                || !e.getProperty("server.forward-headers-strategy", "none").equalsIgnoreCase("none")
                || e.getProperty("trading.enable-live-trading",Boolean.class,false)
                || !e.getProperty("kite.access-token", "").isBlank()
                || e.getProperty("kite.diagnostic.database-password", "").isBlank())
            throw new IllegalArgumentException("Diagnostic configuration rejected");
    }
}
