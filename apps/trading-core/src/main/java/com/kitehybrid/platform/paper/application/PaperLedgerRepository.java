package com.kitehybrid.platform.paper.application;

import com.kitehybrid.platform.paper.domain.PaperAccount;
import com.kitehybrid.platform.paper.domain.PaperLedger;
import java.util.function.Function;
import java.util.List;

/**
 * Durable transaction port; the explicit PostgreSQL adapter has no automatic Spring registration.
 * Implementations must serialize the account, atomically persist the full revision and scoped receipts,
 * roll back on failure, commit before returning, and never invoke broker/network APIs inside a transaction.
 */
public interface PaperLedgerRepository {
    <T> T inAccountTransaction(PaperAccount.Id account, Function<LockedAccount, T> work);

    interface LockedAccount {
        PaperLedger snapshot();
        /** Must reject a revision conflict and commit all maps/receipts or none; never repair silently. */
        void replace(long expectedRevision, PaperLedger replacement);

        /** Immutable original funded state. Legacy adapters fail closed until journal support exists. */
        default PaperLedger genesis() { throw new UnsupportedOperationException("Paper journal support required"); }
        default List<PaperJournalEntry> journal() { throw new UnsupportedOperationException("Paper journal support required"); }
        /** Snapshot, event and receipts must commit atomically; callback failure rolls back all staged effects. */
        default void replaceWithEvent(long expectedRevision, PaperLedger replacement, PaperJournalEntry event) {
            throw new UnsupportedOperationException("Atomic paper journal support required");
        }
        default java.util.Optional<PaperRiskControl> riskControl() { throw new UnsupportedOperationException("Durable paper risk support required"); }
        default java.util.Optional<PaperRiskReceipt> riskReceipt(String key) { throw new UnsupportedOperationException("Durable paper risk support required"); }
        /** expectedRevision=-1 creates an absent control; all updates append immutable control history. */
        default void replaceRiskControl(long expectedRevision, PaperRiskControl control) { throw new UnsupportedOperationException("Durable paper risk support required"); }
        default void appendRiskReceipt(PaperRiskReceipt receipt) { throw new UnsupportedOperationException("Durable paper risk support required"); }
        default java.util.Optional<PaperSessionClose> sessionClose(java.time.LocalDate day) { throw new UnsupportedOperationException("Durable paper session support required"); }
        default void appendSessionClose(PaperSessionClose proof) { throw new UnsupportedOperationException("Durable paper session support required"); }
        default java.util.Optional<PaperSignalReceipt> signalReceipt(String key) { throw new UnsupportedOperationException("Durable paper signal support required"); }
        default void appendSignalReceipt(PaperSignalReceipt receipt) { throw new UnsupportedOperationException("Durable paper signal support required"); }
        default java.util.List<PaperSignalReceipt> signalReceipts() { throw new UnsupportedOperationException("Durable paper signal support required"); }
    }
}
