package com.kitehybrid.platform.paper;

import com.kitehybrid.platform.paper.application.*;
import com.kitehybrid.platform.paper.domain.*;
import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/** Test-only copy-on-commit repository; never an authoritative production storage alternative. */
final class SyntheticPaperRiskRepository implements PaperLedgerRepository {
    private static final class Cell {
        final PaperLedger genesis;
        PaperLedger state; List<PaperJournalEntry> journal = List.of(); PaperRiskControl control;
        Map<String,PaperRiskReceipt> receipts = Map.of();
        Cell(PaperLedger genesis) { this.genesis = genesis; state = genesis; }
    }
    private final PaperAccount.Id primary;
    private final Map<PaperAccount.Id,Cell> cells = new ConcurrentHashMap<>();
    boolean failBeforeCommit;
    SyntheticPaperRiskRepository(PaperAccount.Id account, BigDecimal capital) { primary = account; addAccount(account, capital); }
    void addAccount(PaperAccount.Id account, BigDecimal capital) { cells.put(account, new Cell(PaperLedger.funded(account, capital))); }
    PaperLedger snapshot() { return inAccountTransaction(primary, LockedAccount::snapshot); }
    PaperRiskControl control() { return inAccountTransaction(primary, locked -> locked.riskControl().orElseThrow()); }
    List<PaperJournalEntry> journal() { return inAccountTransaction(primary, LockedAccount::journal); }
    Map<String,PaperRiskReceipt> receipts() { var cell = cells.get(primary); synchronized (cell) { return Map.copyOf(cell.receipts); } }
    @Override public <T> T inAccountTransaction(PaperAccount.Id id, Function<LockedAccount,T> work) {
        var cell = Objects.requireNonNull(cells.get(id));
        synchronized (cell) {
            class Transaction implements LockedAccount {
                PaperLedger staged = cell.state; List<PaperJournalEntry> events = new ArrayList<>(cell.journal);
                PaperRiskControl risk = cell.control; Map<String,PaperRiskReceipt> receipts = new HashMap<>(cell.receipts);
                boolean changed;
                public PaperLedger snapshot() { return staged; }
                public PaperLedger genesis() { return cell.genesis; }
                public List<PaperJournalEntry> journal() { return List.copyOf(events); }
                public void replace(long expected, PaperLedger replacement) { throw new UnsupportedOperationException(); }
                public void replaceWithEvent(long expected, PaperLedger replacement, PaperJournalEntry event) {
                    if (expected != staged.account().revision()) throw new IllegalStateException("Fixture revision conflict");
                    var next = new ArrayList<>(events); next.add(event);
                    PaperJournalReplay.reconcile(cell.genesis, next, replacement);
                    staged = replacement; events = next; changed = true;
                }
                public Optional<PaperRiskControl> riskControl() { return Optional.ofNullable(risk); }
                public Optional<PaperRiskReceipt> riskReceipt(String key) { return Optional.ofNullable(receipts.get(key)); }
                public void replaceRiskControl(long expected, PaperRiskControl value) {
                    if (expected != (risk == null ? -1 : risk.revision()) || value.revision() != expected + 1
                            || !value.accountId().equals(id)) throw new IllegalStateException("Fixture control conflict");
                    risk = value; changed = true;
                }
                public void appendRiskReceipt(PaperRiskReceipt value) {
                    if (!id.equals(value.accountId()) || receipts.putIfAbsent(value.commandKey(), value) != null)
                        throw new IllegalStateException("Fixture risk receipt conflict");
                    changed = true;
                }
            }
            var tx = new Transaction(); T result = work.apply(tx);
            if (tx.changed) {
                if (failBeforeCommit) { failBeforeCommit = false; throw new IllegalStateException("Synthetic before commit"); }
                cell.state = tx.staged; cell.journal = List.copyOf(tx.events); cell.control = tx.risk; cell.receipts = Map.copyOf(tx.receipts);
            }
            return result;
        }
    }
}
