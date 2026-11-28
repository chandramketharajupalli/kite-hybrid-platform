package com.kitehybrid.platform.broker.infrastructure.kite;

import com.kitehybrid.platform.broker.application.auth.KiteAccessToken;
import com.kitehybrid.platform.broker.application.auth.KiteIsolatedAuthenticationDiagnostic;
import java.util.Objects;
import org.springframework.jdbc.core.JdbcTemplate;

/** Uses the existing authenticated encryption, with a namespace distinct from the normal session. */
public final class KiteDiagnosticPostgresStore implements KiteIsolatedAuthenticationDiagnostic.IsolatedStore {
    private final PostgresKiteAccessTokenStore delegate;

    public KiteDiagnosticPostgresStore(JdbcTemplate diagnosticDatabase, String apiKey, String encryptionKey) {
        Objects.requireNonNull(diagnosticDatabase);
        if (apiKey == null || !apiKey.matches("[A-Za-z0-9]{1,128}"))
            throw new IllegalArgumentException("Invalid diagnostic application binding");
        delegate = new PostgresKiteAccessTokenStore(diagnosticDatabase,
                namespace(apiKey), encryptionKey);
    }

    static String namespace(String apiKey) {
        return KiteAuthenticationAdapter.digest("kite-isolated-diagnostic-v1:" + apiKey);
    }

    @Override public void save(KiteAccessToken token) { delegate.save(token); }
    @Override public KiteAccessToken load() { return delegate.loadCurrent().orElse(null); }
}
