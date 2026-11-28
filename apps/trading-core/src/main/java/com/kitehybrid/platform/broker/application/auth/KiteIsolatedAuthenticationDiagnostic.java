package com.kitehybrid.platform.broker.application.auth;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.Objects;

/** Unwired diagnostic core. Callers must bind a separately verified isolated store. */
public final class KiteIsolatedAuthenticationDiagnostic {
    /** Deliberately distinct from the operational store; no production adapter is supplied. */
    public interface IsolatedStore {
        void save(KiteAccessToken token);
        KiteAccessToken load();
    }
    private final KiteLoginAttemptUseCase attempts;
    private final KiteAuthenticationGateway gateway;
    private final IsolatedStore store;
    private final Clock clock;
    private boolean spent;
    private String issuedNonce;
    private boolean urlIssued;
    private boolean verifiedCompletion;

    public KiteIsolatedAuthenticationDiagnostic(KiteLoginAttemptUseCase attempts,
            KiteAuthenticationGateway gateway, IsolatedStore store, Clock clock) {
        this.attempts = Objects.requireNonNull(attempts);
        this.gateway = Objects.requireNonNull(gateway);
        this.store = Objects.requireNonNull(store);
        this.clock = Objects.requireNonNull(clock);
    }

    /** The controller must set this nonce in its existing host-only cookie, never log it. */
    public synchronized String begin() {
        if (spent) throw new IllegalStateException("DIAGNOSTIC_ATTEMPT_SPENT");
        spent = true;
        issuedNonce = attempts.start();
        return issuedNonce;
    }

    public synchronized String loginUrl(String nonce) {
        if (urlIssued || issuedNonce == null || nonce == null || !MessageDigest.isEqual(
                issuedNonce.getBytes(StandardCharsets.US_ASCII), nonce.getBytes(StandardCharsets.US_ASCII)))
            throw new IllegalStateException("DIAGNOSTIC_ATTEMPT_UNAVAILABLE");
        urlIssued = true;
        return gateway.loginUrl(nonce);
    }

    /** Consumes the existing browser-bound proof before spending the request token. */
    public synchronized boolean complete(String state, String browserNonce, String requestToken,
                                          String status, String action) {
        if (!spent || !urlIssued || issuedNonce == null || state == null || !MessageDigest.isEqual(
                issuedNonce.getBytes(StandardCharsets.US_ASCII), state.getBytes(StandardCharsets.US_ASCII))) return false;
        if (requestToken == null || !requestToken.matches("[A-Za-z0-9_-]{1,256}")
                || (status != null && !"success".equalsIgnoreCase(status))
                || (action != null && !"login".equalsIgnoreCase(action))) return false;
        if (!attempts.validateAndConsume(state, browserNonce).accepted()) return false;
        issuedNonce = null;
        KiteAccessToken issued = gateway.exchange(requestToken);
        if (issued == null || !issued.isUsableAt(clock.instant())) return false;
        // PostgreSQL timestamps have microsecond precision. Canonicalise before
        // persistence so driver rounding cannot extend expiry or break exact readback.
        var storedIssuedAt = issued.issuedAt().truncatedTo(ChronoUnit.MICROS);
        var storedExpiresAt = issued.expiresAt().truncatedTo(ChronoUnit.MICROS);
        if (!storedExpiresAt.isAfter(storedIssuedAt)) return false;
        if (!storedIssuedAt.equals(issued.issuedAt()) || !storedExpiresAt.equals(issued.expiresAt())) {
            issued = new KiteAccessToken(issued.value(), storedIssuedAt, storedExpiresAt);
        }
        if (!issued.isUsableAt(clock.instant())) return false;
        store.save(issued);
        KiteAccessToken read = store.load();
        boolean matches = read != null && read.isUsableAt(clock.instant())
                && issued.issuedAt().equals(read.issuedAt()) && issued.expiresAt().equals(read.expiresAt())
                && MessageDigest.isEqual(issued.value().getBytes(StandardCharsets.UTF_8),
                                         read.value().getBytes(StandardCharsets.UTF_8));
        if (matches) verifiedCompletion = true;
        return matches;
    }

    /** Local isolated-store status only; this never validates or installs a broker session. */
    public synchronized boolean authenticated() {
        if (!verifiedCompletion || !spent || issuedNonce != null) return false;
        KiteAccessToken token = store.load();
        return token != null && token.isUsableAt(clock.instant());
    }
}
