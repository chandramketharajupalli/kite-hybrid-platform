package com.kitehybrid.platform.paper.application;

import com.kitehybrid.platform.paper.domain.PaperAccount;
import java.time.Instant;
import java.util.Objects;

/** Durable synthetic policy/session and halt state. No operator authentication or activation authority. */
public record PaperRiskControl(String version, PaperAccount.Id accountId, String scenario,
        PaperAdmissionPolicy.Policy policy, PaperAdmissionPolicy.Session session, long revision,
        boolean emergencyStop, boolean riskHalt, boolean entriesAuthorized, boolean reductionsAuthorized,
        boolean unresolvedEod, String recoveryEpoch, String recoveryStateHash, String authorizationReference, String calendarFingerprint,
        Instant updatedAt) {
    public static final String VERSION = "PaperRiskControl.v1";
    /** Legacy synthetic fixtures have no exchange-calendar authority and cannot use the EOD/fill wrappers. */
    public PaperRiskControl(String version, PaperAccount.Id accountId, String scenario,
            PaperAdmissionPolicy.Policy policy, PaperAdmissionPolicy.Session session, long revision,
            boolean emergencyStop, boolean riskHalt, boolean entriesAuthorized, boolean reductionsAuthorized,
            boolean unresolvedEod, String recoveryEpoch, String recoveryStateHash, String authorizationReference, Instant updatedAt) {
        this(version,accountId,scenario,policy,session,revision,emergencyStop,riskHalt,entriesAuthorized,reductionsAuthorized,
                unresolvedEod,recoveryEpoch,recoveryStateHash,authorizationReference,"",updatedAt);
    }
    public PaperRiskControl {
        Objects.requireNonNull(accountId); Objects.requireNonNull(policy); Objects.requireNonNull(session);
        Objects.requireNonNull(updatedAt); Objects.requireNonNull(recoveryEpoch);
        Objects.requireNonNull(calendarFingerprint);
        if (!VERSION.equals(version) || revision < 0 || scenario == null || scenario.isBlank()
                || authorizationReference == null || authorizationReference.isBlank()
                || recoveryStateHash == null || !recoveryStateHash.matches("[0-9a-f]{64}")
                || (!calendarFingerprint.isEmpty() && !calendarFingerprint.matches("[0-9a-f]{64}")))
            throw new IllegalArgumentException("Invalid durable paper risk control");
    }
    public PaperRiskControl transition(boolean emergency, boolean risk, boolean entries, boolean reductions,
            boolean unresolved, String epoch, String stateHash, String authorization, Instant at) {
        if (at.isBefore(updatedAt)) throw new IllegalArgumentException("Backward paper risk transition");
        return new PaperRiskControl(VERSION, accountId, scenario, policy, session, Math.incrementExact(revision),
                emergency, risk, entries, reductions, unresolved, epoch, stateHash, authorization, calendarFingerprint, at);
    }
}
