package com.kitehybrid.platform.paper.application;

import com.kitehybrid.platform.paper.domain.PaperAccount;
import com.kitehybrid.platform.paper.domain.PaperLedger;
import java.util.function.Function;

/**
 * Future durable transaction port; no implementation or Spring registration exists in this slice.
 * Implementations must serialize the account, atomically persist the full revision and scoped receipts,
 * roll back on failure, commit before returning, and never invoke broker/network APIs inside a transaction.
 */
public interface PaperLedgerRepository {
    <T> T inAccountTransaction(PaperAccount.Id account, Function<LockedAccount, T> work);

    interface LockedAccount {
        PaperLedger snapshot();
        /** Must reject a revision conflict and commit all maps/receipts or none; never repair silently. */
        void replace(long expectedRevision, PaperLedger replacement);
    }
}
