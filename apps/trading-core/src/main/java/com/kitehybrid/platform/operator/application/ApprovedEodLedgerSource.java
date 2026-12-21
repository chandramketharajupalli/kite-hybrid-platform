package com.kitehybrid.platform.operator.application;

import com.kitehybrid.platform.operator.application.GuardedAccountEodReadiness.CloseScope;
import com.kitehybrid.platform.operator.application.JavaOwnedEodRosterSource.AccountEvidence;
import com.kitehybrid.platform.operator.application.JavaOwnedEodRosterSource.EvidenceSource;
import java.util.Objects;
import java.util.Optional;

/** Adapts one approved Java ledger snapshot to the guarded V26 close workflow. */
public final class ApprovedEodLedgerSource implements EvidenceSource {
    @FunctionalInterface
    public interface Ledger {
        /** Read one approved frozen revision for this exact scope. Absence holds the close. */
        Optional<Snapshot> readApproved(CloseScope scope);
    }

    /**
     * The ledger retains the independent owned-entry count for this same revision.
     * Its inventory includes already-flat entries and those without a protective exit.
     */
    public record Snapshot(AccountEvidence evidence, int ownedEntryCount) {
        public Snapshot {
            Objects.requireNonNull(evidence);
        }
    }

    private final Ledger ledger;

    public ApprovedEodLedgerSource(Ledger ledger) {
        this.ledger = Objects.requireNonNull(ledger);
    }

    @Override
    public Optional<AccountEvidence> read(CloseScope scope) {
        if (scope == null) return Optional.empty();
        try {
            return ledger.readApproved(scope).filter(snapshot -> {
                var evidence = snapshot.evidence();
                return scope.equals(evidence.scope()) && snapshot.ownedEntryCount() > 0
                        && snapshot.ownedEntryCount() == evidence.ownedEntryOrders().size()
                        && snapshot.ownedEntryCount() == evidence.positions().size();
            }).map(Snapshot::evidence);
        } catch (RuntimeException unavailable) {
            return Optional.empty();
        }
    }
}
