package com.kitehybrid.platform.broker.infrastructure.kite;

import com.kitehybrid.platform.broker.application.auth.KiteAccessToken;
import java.nio.charset.StandardCharsets;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

class KiteDiagnosticPostgresStoreTest {
    @Test void encryptsIntoANamespaceWhichNormalSessionCannotRestore() {
        var jdbc = new CapturingJdbc();
        var key = Base64.getEncoder().encodeToString(new byte[32]);
        var store = new KiteDiagnosticPostgresStore(jdbc, "syntheticKey", key);
        store.save(new KiteAccessToken("synthetic-token", Instant.parse("2026-01-01T00:00:00Z"),
                Instant.parse("2026-01-02T00:00:00Z")));
        assertThat(jdbc.namespace).isEqualTo(KiteDiagnosticPostgresStore.namespace("syntheticKey"))
                .isNotEqualTo(KiteAuthenticationAdapter.digest("syntheticKey"));
        assertThat(new String(jdbc.ciphertext, StandardCharsets.UTF_8)).doesNotContain("synthetic-token");
        assertThat(jdbc.nonce).hasSize(12);
        assertThat(store.load().value()).isEqualTo("synthetic-token");
        jdbc.ciphertext[0] ^= 1;
        assertThrows(RuntimeException.class, store::load);
    }

    @Test void invalidApplicationBindingFailsBeforeDatabaseAccess() {
        var jdbc = new CapturingJdbc();
        assertThrows(IllegalArgumentException.class, () -> new KiteDiagnosticPostgresStore(jdbc, "", ""));
        assertThat(jdbc.namespace).isNull();
    }

    private static final class CapturingJdbc extends JdbcTemplate {
        private String namespace;
        private byte[] ciphertext;
        private byte[] nonce;
        private Timestamp issuedAt;
        private Timestamp expiresAt;
        @Override public int update(String sql, Object... values) {
            namespace = (String) values[0];
            ciphertext = ((byte[]) values[1]).clone();
            nonce = ((byte[]) values[2]).clone();
            issuedAt = (Timestamp) values[3];
            expiresAt = (Timestamp) values[4];
            return 1;
        }
        @Override public <T> List<T> query(String sql, RowMapper<T> mapper, Object... args) {
            try {
                ResultSet row = mock(ResultSet.class);
                when(row.getBytes("token_ciphertext")).thenReturn(ciphertext);
                when(row.getBytes("nonce")).thenReturn(nonce);
                when(row.getTimestamp("issued_at")).thenReturn(issuedAt);
                when(row.getTimestamp("expires_at")).thenReturn(expiresAt);
                return List.of(mapper.mapRow(row, 0));
            } catch (SQLException failure) { throw new IllegalStateException(failure); }
        }
    }
}
