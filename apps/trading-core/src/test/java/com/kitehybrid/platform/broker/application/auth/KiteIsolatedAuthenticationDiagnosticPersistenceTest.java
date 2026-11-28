package com.kitehybrid.platform.broker.application.auth;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.Map;
import java.util.function.UnaryOperator;
import org.junit.jupiter.api.Test;

/** Inert persistence regressions: no database, credentials, HTTP or trading session. */
class KiteIsolatedAuthenticationDiagnosticPersistenceTest {
    private static final Instant NOW = Instant.parse("2026-11-28T10:00:00.123456789Z");

    @Test
    void fractionalTimestampsSurviveMicrosecondReadback() {
        var issued = token(NOW.minusSeconds(1), NOW.plusSeconds(60));
        var f = new Fixture(NOW, issued);

        require(f.complete(), "Valid microsecond readback must complete");
        equal(issued.issuedAt().truncatedTo(ChronoUnit.MICROS), f.store.saved.issuedAt(),
                "Issuance must use storage precision");
        equal(issued.expiresAt().truncatedTo(ChronoUnit.MICROS), f.store.saved.expiresAt(),
                "Expiry must use storage precision");
        require(!f.store.saved.expiresAt().isAfter(issued.expiresAt()), "Expiry must not extend");
        require(f.diagnostic.authenticated(), "Verified readback must authenticate");
    }

    @Test
    void timestampRoundingCannotCarryExpiryIntoTheNextSecond() {
        var now = Instant.parse("2026-11-28T10:00:00.999999900Z");
        var issued = token(now.minusSeconds(1), now.plusSeconds(60));
        var f = new Fixture(now, issued);

        require(f.complete(), "Canonical timestamps must survive a rounding boundary");
        equal(issued.expiresAt().getEpochSecond(), f.store.persisted.expiresAt().getEpochSecond(),
                "Persistence must not round expiry into a later second");
        require(!f.store.persisted.expiresAt().isAfter(issued.expiresAt()), "Persisted expiry must not extend");
    }

    @Test
    void anOriginallyFutureIssuedTokenIsRejectedBeforeNormalisation() {
        var f = new Fixture(NOW, token(NOW.plusNanos(1), NOW.plusSeconds(60)));

        require(!f.complete(), "Future issuance must remain rejected");
        equal(0, f.store.saves, "Rejected issuance must not reach storage");
        require(!f.diagnostic.authenticated(), "Rejected issuance must not authenticate");
        equal(0, f.store.loads, "Unverified status must not inspect an old credential");
    }

    @Test
    void anExpiredCanonicalWindowIsRejectedBeforePersistence() {
        var now = Instant.parse("2026-11-28T10:00:00.999999100Z");
        var f = new Fixture(now, token(now.minusSeconds(1), now.plusNanos(400)));

        require(!f.complete(), "Precision reduction must not prolong expiry");
        equal(0, f.store.saves, "An expired canonical token must not be saved");
        require(!f.diagnostic.authenticated(), "Expired canonical token must not authenticate");
    }

    @Test
    void aCollapsedCanonicalWindowIsRejectedWithoutThrowing() {
        var f = new Fixture(NOW, token(NOW.minusNanos(100), NOW.plusNanos(100)));

        require(!f.complete(), "An empty canonical interval must reject");
        equal(0, f.store.saves, "An empty interval must not reach storage");
        require(!f.diagnostic.authenticated(), "An empty interval must not authenticate");
    }

    @Test
    void aTokenReadbackMismatchNeverAuthenticatesTheDiagnostic() {
        var f = new Fixture(NOW, token(NOW.minusSeconds(1), NOW.plusSeconds(60)));
        f.store.readTransform = stored -> new KiteAccessToken(
                "different-synthetic-fixture", stored.issuedAt(), stored.expiresAt());

        require(!f.complete(), "A changed token must fail exact readback");
        int loadsAfterFailure = f.store.loads;
        require(!f.diagnostic.authenticated(), "A usable mismatched token must not authenticate");
        equal(loadsAfterFailure, f.store.loads, "Failed proof must not be retried as status");
    }

    @Test
    void eitherChangedTimestampStillFailsExactReadback() {
        for (boolean changeIssued : new boolean[] {true, false}) {
            var f = new Fixture(NOW, token(NOW.minusSeconds(1), NOW.plusSeconds(60)));
            f.store.readTransform = stored -> new KiteAccessToken(stored.value(),
                    changeIssued ? stored.issuedAt().plusNanos(1_000) : stored.issuedAt(),
                    changeIssued ? stored.expiresAt() : stored.expiresAt().plusNanos(1_000));

            require(!f.complete(), "A changed timestamp must fail exact readback");
            require(!f.diagnostic.authenticated(), "Timestamp mismatch must not authenticate");
        }
    }

    @Test
    void anExchangeFailureCannotAuthenticateAnOldStoredToken() {
        var f = new Fixture(NOW, token(NOW.minusSeconds(1), NOW.plusSeconds(60)));
        f.gateway.failExchange = true;

        expectFailure(f::complete);
        require(!f.diagnostic.authenticated(), "Failed exchange must not authenticate an old token");
        equal(0, f.store.loads, "Failed exchange status must not load old credentials");
        equal(0, f.store.saves, "Failed exchange must not persist");
    }

    @Test
    void aSaveFailureCannotAuthenticateAnOldStoredToken() {
        var f = new Fixture(NOW, token(NOW.minusSeconds(1), NOW.plusSeconds(60)));
        f.store.failSave = true;

        expectFailure(f::complete);
        require(!f.diagnostic.authenticated(), "Failed save must not authenticate an old token");
        equal(0, f.store.loads, "Failed save status must not load old credentials");
    }

    @Test
    void aFailedReadbackRemainsUnverifiedWhenStorageRecovers() {
        var f = new Fixture(NOW, token(NOW.minusSeconds(1), NOW.plusSeconds(60)));
        f.store.failLoad = true;

        expectFailure(f::complete);
        f.store.failLoad = false;
        require(!f.diagnostic.authenticated(), "Storage recovery must not manufacture completed proof");
        equal(1, f.store.loads, "Failed readback must remain the only load");
    }

    @Test
    void verifiedCompletionRejectsReplayAndStopsReportingAuthenticationAtExpiry() {
        var f = new Fixture(NOW, token(NOW.minusSeconds(1), NOW.plusSeconds(60)));

        require(f.complete(), "Initial proof must succeed");
        require(!f.complete(), "Replay must reject");
        equal(1, f.gateway.exchanges, "Replay must not exchange again");
        equal(1, f.store.saves, "Replay must not save again");
        require(f.diagnostic.authenticated(), "Rejected replay must not revoke verified core status");
        f.clock.current = f.store.persisted.expiresAt();
        require(!f.diagnostic.authenticated(), "Expiry must remain exclusive");
    }

    @Test
    void wholeMicrosecondTokensRetainTheirExistingSaveContract() {
        var now = NOW.truncatedTo(ChronoUnit.MICROS);
        var issued = token(now.minusSeconds(1), now.plusSeconds(60));
        var f = new Fixture(now, issued);

        require(f.complete(), "An already canonical token must succeed");
        require(f.store.saved == issued, "An unchanged token must keep the existing save identity");
    }

    private static KiteAccessToken token(Instant issuedAt, Instant expiresAt) {
        return new KiteAccessToken("synthetic-fixture-only", issuedAt, expiresAt);
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static void equal(Object expected, Object actual, String message) {
        require(java.util.Objects.equals(expected, actual), message);
    }

    private static void expectFailure(Runnable action) {
        try {
            action.run();
        } catch (IllegalStateException expected) {
            return;
        }
        throw new AssertionError("Expected the synthetic dependency failure");
    }

    private static final class Fixture {
        final MutableClock clock;
        final Gateway gateway;
        final MicrosecondStore store = new MicrosecondStore();
        final KiteIsolatedAuthenticationDiagnostic diagnostic;
        final String nonce;

        Fixture(Instant now, KiteAccessToken issued) {
            clock = new MutableClock(now);
            gateway = new Gateway(issued);
            store.persisted = token(now.minusSeconds(5), now.plusSeconds(120));
            diagnostic = new KiteIsolatedAuthenticationDiagnostic(
                    new KiteLoginAttemptUseCase(new Attempts(), clock), gateway, store, clock);
            nonce = diagnostic.begin();
            diagnostic.loginUrl(nonce);
        }

        boolean complete() {
            return diagnostic.complete(nonce, nonce, "synthetic-request", "success", "login");
        }
    }

    private static final class Attempts implements KiteLoginAttemptStore {
        private final Map<String, KiteLoginAttempt> pending = new HashMap<>();

        @Override public void create(KiteLoginAttempt attempt) {
            pending.put(attempt.nonceDigest(), attempt);
        }

        @Override public boolean consume(String digest, Instant now) {
            KiteLoginAttempt attempt = pending.remove(digest);
            return attempt != null && !now.isBefore(attempt.createdAt()) && now.isBefore(attempt.expiresAt());
        }

        @Override public int deleteExpired(Instant now, int limit) {
            return 0;
        }
    }

    private static final class Gateway implements KiteAuthenticationGateway {
        private final KiteAccessToken issued;
        int exchanges;
        boolean failExchange;

        Gateway(KiteAccessToken issued) { this.issued = issued; }
        @Override public String loginUrl(String state) { return "https://example.invalid/synthetic-login"; }
        @Override public KiteAccessToken exchange(String requestToken) {
            exchanges++;
            if (failExchange) throw new IllegalStateException("SYNTHETIC_EXCHANGE_FAILURE");
            return issued;
        }
    }

    /** Models microsecond persistence; never claims to be a database integration test. */
    private static final class MicrosecondStore implements KiteIsolatedAuthenticationDiagnostic.IsolatedStore {
        KiteAccessToken saved;
        KiteAccessToken persisted;
        int saves;
        int loads;
        boolean failSave;
        boolean failLoad;
        UnaryOperator<KiteAccessToken> readTransform = UnaryOperator.identity();

        @Override public void save(KiteAccessToken token) {
            saves++;
            if (failSave) throw new IllegalStateException("SYNTHETIC_SAVE_FAILURE");
            saved = token;
            persisted = new KiteAccessToken(token.value(), roundToMicros(token.issuedAt()),
                    roundToMicros(token.expiresAt()));
        }

        @Override public KiteAccessToken load() {
            loads++;
            if (failLoad) throw new IllegalStateException("SYNTHETIC_READBACK_FAILURE");
            return readTransform.apply(persisted);
        }

        private static Instant roundToMicros(Instant value) {
            return value.plusNanos(500).truncatedTo(ChronoUnit.MICROS);
        }
    }

    private static final class MutableClock extends Clock {
        Instant current;
        MutableClock(Instant current) { this.current = current; }
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return Clock.fixed(current, zone); }
        @Override public Instant instant() { return current; }
    }
}
