package com.kitehybrid.platform.paper.application;

import com.kitehybrid.platform.paper.domain.*;
import com.kitehybrid.platform.shared.domain.Identifiers.OrderId;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.Objects;

/**
 * Synthetic accounting transaction coordinator. No Spring wiring, live execution, risk admission,
 * halt/EOD decision or automatic repository wiring. The repository must commit before returning results.
 */
public final class PaperTransactionService {
    private final PaperLedgerRepository repository;
    private final Clock clock;
    public PaperTransactionService(PaperLedgerRepository repository, Clock clock) {
        this.repository = Objects.requireNonNull(repository); this.clock = Objects.requireNonNull(clock);
    }
    public record Outcome(long journalSequence, long accountRevision, String stateHash) { }

    public Outcome reserve(PaperJournalCommand.SyntheticContext context, String key, PaperOrder order, BigDecimal cashBound) {
        return execute(new PaperJournalCommand.Reserve(context, key, order, cashBound));
    }
    public Outcome recordFill(PaperJournalCommand.SyntheticContext context, String key, PaperFill fill) {
        return execute(new PaperJournalCommand.Fill(context, key, fill));
    }
    public Outcome cancelReservation(PaperJournalCommand.SyntheticContext context, String key, PaperAccount.Id account,
                                     OrderId order, Instant at) {
        return execute(new PaperJournalCommand.Cancel(context, key, account, order, at));
    }

    public PaperJournalReplay.Reconciliation recover(PaperJournalCommand.SyntheticContext context, PaperAccount.Id account) {
        Objects.requireNonNull(context); Objects.requireNonNull(account);
        return repository.inAccountTransaction(account, locked -> {
            requireAccount(account, locked.snapshot()); requireAccount(account, locked.genesis());
            return PaperJournalReplay.reconcile(locked.genesis(), locked.journal(), locked.snapshot());
        });
    }

    private Outcome execute(PaperJournalCommand command) {
        return repository.inAccountTransaction(command.accountId(), locked -> executeWithinAccountTransaction(locked, command));
    }

    /** Reuses an already held account transaction for atomic risk/admission or EOD work; never opens another. */
    public Outcome executeWithinAccountTransaction(PaperLedgerRepository.LockedAccount locked, PaperJournalCommand command) {
            var before = locked.snapshot(); var genesis = locked.genesis(); var journal = java.util.List.copyOf(locked.journal());
            requireAccount(command.accountId(), before); requireAccount(command.accountId(), genesis);
            var checked = PaperJournalReplay.reconcile(genesis, journal, before);
            for (var previous : journal) {
                if (!previous.command().receiptKey().equals(command.receiptKey())) continue;
                if (!previous.command().payloadHash().equals(command.payloadHash()))
                    throw new IllegalArgumentException("PAPER_IDEMPOTENCY_CONFLICT");
                // Return the original accepted outcome even if later commands changed account state.
                return new Outcome(previous.sequence(), previous.sequence(), previous.afterStateHash());
            }
            if (journal.size() >= PaperJournalReplay.MAX_ENTRIES) throw new IllegalStateException("PAPER_JOURNAL_CAPACITY");
            Instant at = clock.instant();
            if (PaperJournalReplay.effectiveAt(command).isAfter(at)
                    || (!journal.isEmpty() && at.isBefore(journal.getLast().recordedAt())))
                throw new IllegalArgumentException("Invalid synthetic journal time");
            var replacement = command.apply(before);
            if (replacement.account().revision() != Math.incrementExact(before.account().revision()))
                throw new IllegalStateException("PAPER_JOURNAL_REVISION_CONFLICT");
            PaperJournalReplay.verifyAccounting(replacement);
            var entry = PaperJournalEntry.create(Math.incrementExact(checked.sequence()), checked.journalHash(),
                    checked.stateHash(), PaperLedgerFingerprint.of(replacement), command, at);
            locked.replaceWithEvent(before.account().revision(), replacement, entry);
            return new Outcome(entry.sequence(), replacement.account().revision(), entry.afterStateHash());
        
    }
    private static void requireAccount(PaperAccount.Id expected, PaperLedger ledger) {
        if (!expected.equals(ledger.account().id())) throw new IllegalArgumentException("Paper account scope mismatch");
    }
}
