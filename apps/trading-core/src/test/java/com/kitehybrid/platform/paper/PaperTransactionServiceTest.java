package com.kitehybrid.platform.paper;

import com.kitehybrid.platform.order.domain.command.OrderSide;
import com.kitehybrid.platform.paper.application.*;
import com.kitehybrid.platform.paper.domain.*;
import com.kitehybrid.platform.shared.domain.Identifiers.InstrumentId;
import com.kitehybrid.platform.shared.domain.Identifiers.OrderId;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Function;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import static org.junit.jupiter.api.Assertions.*;

/** Transactional store is deliberately TEST-ONLY: no memory authority is registered in production. */
@Timeout(30)
class PaperTransactionServiceTest {
    private static final Instant NOW = Instant.parse("2026-11-28T07:00:00Z");
    private static final PaperAccount.Id ACCOUNT = new PaperAccount.Id(id(1));
    private static final InstrumentId INSTRUMENT = new InstrumentId(id(2));
    private static final PaperJournalCommand.SyntheticContext CONTEXT = new PaperJournalCommand.SyntheticContext("fixture-1460c");

    @Test void accountingCommandsReplayToIdenticalStateAndReconcileAfterRestart() {
        var store = new Store(ACCOUNT, "100000"); var service = service(store);
        var buy = order(10, ACCOUNT, OrderSide.BUY, 10);
        service.reserve(CONTEXT, "buy", buy, d("1100"));
        service.recordFill(CONTEXT, "buy-fill", fill(20, buy, "100", "1", "entry"));
        var sell = order(11, ACCOUNT, OrderSide.SELL, 4);
        service.reserve(CONTEXT, "sell", sell, BigDecimal.ZERO);
        service.recordFill(CONTEXT, "sell-fill", fill(21, sell, "110", "0.4", "exit"));
        var original = store.snapshot(ACCOUNT);
        var recovered = new PaperTransactionService(store, Clock.fixed(NOW, ZoneOffset.UTC)).recover(CONTEXT, ACCOUNT);
        assertEquals(4, recovered.sequence()); assertEquals(4, recovered.revision());
        assertEquals(PaperLedgerFingerprint.of(original), recovered.stateHash());
        var replay = PaperJournalReplay.replay(store.cell(ACCOUNT).genesis, store.journal(ACCOUNT));
        assertEquals(recovered.stateHash(), PaperLedgerFingerprint.of(replay));
        amount("99438.60", replay.account().cash()); amount("39.20", replay.account().realizedNetPnl());
        amount("600.60", replay.positions().get(INSTRUMENT).inventoryCost());
    }

    @Test void replayReturnsOriginalOutcomeAfterLaterCommandsAndRejectsChangedPayloadOrContext() {
        var store = new Store(ACCOUNT, "1000"); var service = service(store); var order = order(10, ACCOUNT, OrderSide.BUY, 1);
        var first = service.reserve(CONTEXT, "same", order, d("100"));
        service.recordFill(CONTEXT, "fill", fill(20, order, "90", "1", "entry"));
        assertEquals(first, service.reserve(CONTEXT, "same", order, d("100.00")));
        assertThrows(IllegalArgumentException.class, () -> service.reserve(CONTEXT, "same", order, d("101")));
        assertThrows(IllegalArgumentException.class, () -> service.reserve(
                new PaperJournalCommand.SyntheticContext("other-fixture"), "same", order, d("100")));
        assertEquals(2, store.journal(ACCOUNT).size());
    }

    @Test void sameCommandTextIsIsolatedByAccountAndOperation() {
        var store = new Store(ACCOUNT, "1000"); var other = new PaperAccount.Id(id(3)); store.add(other, "1000");
        var service = service(store); var first = order(10, ACCOUNT, OrderSide.BUY, 1); var second = order(11, other, OrderSide.BUY, 1);
        service.reserve(CONTEXT, "same", first, d("100")); service.reserve(CONTEXT, "same", second, d("200"));
        service.recordFill(CONTEXT, "same", fill(20, first, "90", "1", "entry"));
        assertEquals(2, store.journal(ACCOUNT).size()); assertEquals(1, store.journal(other).size());
        amount("909", store.snapshot(ACCOUNT).account().cash()); amount("200", store.snapshot(other).account().reservedCash());
    }

    @Test void duplicateAndAlternateKeyFillReplaysCannotDuplicateCashOrExecuteAnotherFill() {
        var store = new Store(ACCOUNT, "1000"); var service = service(store); var order = order(10, ACCOUNT, OrderSide.BUY, 1);
        service.reserve(CONTEXT, "reserve", order, d("100")); var fill = fill(20, order, "90", "1", "entry");
        var original = service.recordFill(CONTEXT, "fill", fill);
        assertEquals(original, service.recordFill(CONTEXT, "fill", fill));
        var alias = service.recordFill(CONTEXT, "alias", fill);
        assertEquals(3, alias.journalSequence());
        assertEquals(alias, service.recordFill(CONTEXT, "alias", fill));
        assertThrows(IllegalArgumentException.class, () -> service.recordFill(CONTEXT, "alias", fill(21, order, "91", "1", "other")));
        assertThrows(IllegalArgumentException.class, () -> service.recordFill(CONTEXT, "new", fill(21, order, "90", "1", "entry")));
        assertEquals(1, store.snapshot(ACCOUNT).fills().size()); amount("909", store.snapshot(ACCOUNT).account().cash());
    }

    @Test void buyCancellationReleasesCapitalWithoutCashOrPnlMovementAndReplays() {
        var store = new Store(ACCOUNT, "1000"); var service = service(store); var order = order(10, ACCOUNT, OrderSide.BUY, 1);
        service.reserve(CONTEXT, "reserve", order, d("100"));
        var result = service.cancelReservation(CONTEXT, "cancel", ACCOUNT, order.id(), NOW);
        assertEquals(result, service.cancelReservation(CONTEXT, "cancel", ACCOUNT, order.id(), NOW));
        var state = store.snapshot(ACCOUNT);
        amount("1000", state.account().cash()); amount("0", state.account().reservedCash()); amount("0", state.account().realizedNetPnl());
        assertEquals(PaperOrder.State.CANCELLED, state.orders().get(order.id()).state());
        assertThrows(IllegalArgumentException.class, () -> service.recordFill(CONTEXT, "late-fill", fill(20, order, "90", "1", "late")));
        assertEquals(2, service.recover(CONTEXT, ACCOUNT).sequence());
    }

    @Test void sellCancellationReleasesOwnedUnitsWithoutChangingInventoryBasis() {
        var store = bought(); var service = service(store); var sell = order(11, ACCOUNT, OrderSide.SELL, 7);
        service.reserve(CONTEXT, "sell", sell, BigDecimal.ZERO);
        assertEquals(7, store.snapshot(ACCOUNT).positions().get(INSTRUMENT).reservedSellUnits());
        service.cancelReservation(CONTEXT, "cancel-sell", ACCOUNT, sell.id(), NOW);
        var position = store.snapshot(ACCOUNT).positions().get(INSTRUMENT);
        assertEquals(10, position.availableUnits()); amount("1001", position.inventoryCost());
        assertEquals(4, service.recover(CONTEXT, ACCOUNT).sequence());
    }

    @Test void competingCashAdmissionsAreSerializedAndCannotOverspend() throws Exception {
        var store = new Store(ACCOUNT, "150"); var service = service(store);
        var results = race(() -> service.reserve(CONTEXT, "a", order(10, ACCOUNT, OrderSide.BUY, 1), d("100")),
                () -> service.reserve(CONTEXT, "b", order(11, ACCOUNT, OrderSide.BUY, 1), d("100")));
        oneAccepted(results); assertEquals(1, store.journal(ACCOUNT).size());
        amount("100", store.snapshot(ACCOUNT).account().reservedCash()); amount("50", store.snapshot(ACCOUNT).account().availableCash());
    }

    @Test void competingSellAdmissionsCannotReserveTheSameUnitsTwice() throws Exception {
        var store = bought(); var service = service(store);
        var results = race(() -> service.reserve(CONTEXT, "a", order(11, ACCOUNT, OrderSide.SELL, 7), BigDecimal.ZERO),
                () -> service.reserve(CONTEXT, "b", order(12, ACCOUNT, OrderSide.SELL, 7), BigDecimal.ZERO));
        oneAccepted(results); assertEquals(7, store.snapshot(ACCOUNT).positions().get(INSTRUMENT).reservedSellUnits());
        assertEquals(3, service.recover(CONTEXT, ACCOUNT).sequence());
    }

    @Test void racingIdenticalAdmissionsReturnOneOriginalOutcome() throws Exception {
        var store = new Store(ACCOUNT, "100"); var service = service(store); var order = order(10, ACCOUNT, OrderSide.BUY, 1);
        var results = race(() -> service.reserve(CONTEXT, "same", order, d("100")),
                () -> service.reserve(CONTEXT, "same", order, d("100")));
        assertInstanceOf(PaperTransactionService.Outcome.class, results.getFirst());
        assertEquals(results.getFirst(), results.getLast()); assertEquals(1, store.journal(ACCOUNT).size());
    }

    @Test void cancelAndFillRaceHasOnlyOneAcceptedTerminalTransition() throws Exception {
        var store = new Store(ACCOUNT, "1000"); var service = service(store); var order = order(10, ACCOUNT, OrderSide.BUY, 1);
        service.reserve(CONTEXT, "reserve", order, d("100"));
        oneAccepted(race(() -> service.cancelReservation(CONTEXT, "cancel", ACCOUNT, order.id(), NOW),
                () -> service.recordFill(CONTEXT, "fill", fill(20, order, "90", "1", "entry"))));
        var state = store.snapshot(ACCOUNT); assertTrue(state.reservations().isEmpty());
        assertTrue(Set.of(PaperOrder.State.CANCELLED, PaperOrder.State.FILLED).contains(state.orders().get(order.id()).state()));
        assertEquals(2, service.recover(CONTEXT, ACCOUNT).sequence());
    }

    @Test void failureAtEveryPreCommitStageRollsBackSnapshotJournalAndReceipt() {
        for (var point : List.of(Failure.AFTER_SNAPSHOT, Failure.AFTER_JOURNAL, Failure.BEFORE_COMMIT)) {
            var store = new Store(ACCOUNT, "1000"); var original = PaperLedgerFingerprint.of(store.snapshot(ACCOUNT));
            var service = service(store); var order = order(10, ACCOUNT, OrderSide.BUY, 1); store.failure = point;
            assertThrows(IllegalStateException.class, () -> service.reserve(CONTEXT, "reserve", order, d("100")), point.name());
            assertTrue(store.journal(ACCOUNT).isEmpty()); assertEquals(original, PaperLedgerFingerprint.of(store.snapshot(ACCOUNT)));
            assertEquals(1, service.reserve(CONTEXT, "reserve", order, d("100")).journalSequence());
        }
    }

    @Test void committedFillWithLostAcknowledgmentReplaysWithoutDuplicateEffects() {
        var store = new Store(ACCOUNT, "1000"); var service = service(store); var order = order(10, ACCOUNT, OrderSide.BUY, 1);
        service.reserve(CONTEXT, "reserve", order, d("100")); store.failure = Failure.AFTER_COMMIT;
        var fill = fill(20, order, "90", "1", "entry");
        assertThrows(IllegalStateException.class, () -> service.recordFill(CONTEXT, "fill", fill));
        var result = new PaperTransactionService(store, Clock.fixed(NOW, ZoneOffset.UTC)).recordFill(CONTEXT, "fill", fill);
        assertEquals(2, result.journalSequence()); assertEquals(2, store.journal(ACCOUNT).size());
        assertEquals(1, store.snapshot(ACCOUNT).fills().size()); amount("909", store.snapshot(ACCOUNT).account().cash());
    }

    @Test void failedFillStagesCannotLeakCashInventoryReservationsOrReceipt() {
        for (var point : List.of(Failure.AFTER_SNAPSHOT, Failure.AFTER_JOURNAL, Failure.BEFORE_COMMIT)) {
            var store = new Store(ACCOUNT, "1000"); var service = service(store); var order = order(10, ACCOUNT, OrderSide.BUY, 1);
            service.reserve(CONTEXT, "reserve", order, d("100"));
            String before = PaperLedgerFingerprint.of(store.snapshot(ACCOUNT)); store.failure = point;
            var observation = fill(20, order, "90", "1", "entry");
            assertThrows(IllegalStateException.class, () -> service.recordFill(CONTEXT, "fill", observation));
            assertEquals(before, PaperLedgerFingerprint.of(store.snapshot(ACCOUNT))); assertEquals(1, store.journal(ACCOUNT).size());
            assertEquals(2, service.recordFill(CONTEXT, "fill", observation).journalSequence());
        }
    }

    @Test void truncatedJournalOrProjectionMismatchRejectsRecoveryAndFurtherAdmissionWithoutRepair() {
        var store = new Store(ACCOUNT, "1000"); var service = service(store); var order = order(10, ACCOUNT, OrderSide.BUY, 1);
        service.reserve(CONTEXT, "reserve", order, d("100"));
        var snapshot = store.snapshot(ACCOUNT); store.corrupt(ACCOUNT, snapshot, List.of());
        assertThrows(IllegalStateException.class, () -> service.recover(CONTEXT, ACCOUNT));
        assertThrows(IllegalStateException.class, () -> service.reserve(CONTEXT, "new", order(11, ACCOUNT, OrderSide.BUY, 1), d("100")));
        assertSame(snapshot, store.snapshot(ACCOUNT)); assertTrue(store.journal(ACCOUNT).isEmpty());
    }

    @Test void badSequenceHashVersionAndAlteredCommandRejectReplay() {
        var store = new Store(ACCOUNT, "1000"); var service = service(store); var order = order(10, ACCOUNT, OrderSide.BUY, 1);
        service.reserve(CONTEXT, "reserve", order, d("100")); var entry = store.journal(ACCOUNT).getFirst();
        var changed = new PaperJournalCommand.Reserve(CONTEXT, "reserve", order, d("101"));
        var broken = List.of(
                PaperJournalEntry.create(2, entry.previousHash(), entry.beforeStateHash(), entry.afterStateHash(), entry.command(), NOW),
                PaperJournalEntry.create(1, "f".repeat(64), entry.beforeStateHash(), entry.afterStateHash(), entry.command(), NOW),
                new PaperJournalEntry(entry.version(), ACCOUNT, 1, entry.previousHash(), entry.beforeStateHash(), entry.afterStateHash(), entry.command(), NOW, "f".repeat(64)),
                new PaperJournalEntry("Future.v2", ACCOUNT, 1, entry.previousHash(), entry.beforeStateHash(), entry.afterStateHash(), entry.command(), NOW, entry.hash()),
                new PaperJournalEntry(entry.version(), ACCOUNT, 1, entry.previousHash(), entry.beforeStateHash(), entry.afterStateHash(), changed, NOW, entry.hash()));
        for (var bad : broken) assertThrows(IllegalStateException.class,
                () -> PaperJournalReplay.replay(store.cell(ACCOUNT).genesis, List.of(bad)));
    }

    @Test void journalResourceBoundRejectsBeforeReplay() {
        var store = new Store(ACCOUNT, "1000"); var service = service(store);
        service.reserve(CONTEXT, "reserve", order(10, ACCOUNT, OrderSide.BUY, 1), d("100"));
        var oversized = Collections.nCopies(PaperJournalReplay.MAX_ENTRIES + 1, store.journal(ACCOUNT).getFirst());
        assertThrows(IllegalStateException.class, () -> PaperJournalReplay.replay(store.cell(ACCOUNT).genesis, oversized));
    }

    @Test void invalidFutureCommandAndNullSyntheticContextCauseNoJournalOrReservation() {
        var store = new Store(ACCOUNT, "1000"); var service = service(store);
        var future = new PaperOrder(ACCOUNT, new OrderId(id(10)), INSTRUMENT, OrderSide.BUY, 1, NOW.plusSeconds(1), PaperOrder.State.RECORDED);
        assertThrows(IllegalArgumentException.class, () -> service.reserve(CONTEXT, "future", future, d("100")));
        assertThrows(NullPointerException.class, () -> service.reserve(null, "none", order(11, ACCOUNT, OrderSide.BUY, 1), d("100")));
        assertTrue(store.journal(ACCOUNT).isEmpty()); assertTrue(store.snapshot(ACCOUNT).reservations().isEmpty());
    }

    @Test void legacyRepositoryWithoutAtomicJournalSupportFailsClosed() {
        var ledger = PaperLedger.funded(ACCOUNT, d("1000"));
        PaperLedgerRepository legacy = new PaperLedgerRepository() {
            @Override public <T> T inAccountTransaction(PaperAccount.Id account, Function<LockedAccount,T> work) {
                return work.apply(new LockedAccount() {
                    @Override public PaperLedger snapshot() { return ledger; }
                    @Override public void replace(long expected, PaperLedger replacement) { fail("Must not use unjournaled replace"); }
                });
            }
        };
        assertThrows(UnsupportedOperationException.class, () -> service(legacy).reserve(CONTEXT, "reserve", order(10, ACCOUNT, OrderSide.BUY, 1), d("100")));
        assertTrue(ledger.reservations().isEmpty());
    }

    private static PaperTransactionService service(PaperLedgerRepository store) { return new PaperTransactionService(store, Clock.fixed(NOW, ZoneOffset.UTC)); }
    private static Store bought() {
        var store = new Store(ACCOUNT, "100000"); var service = service(store); var buy = order(10, ACCOUNT, OrderSide.BUY, 10);
        service.reserve(CONTEXT, "buy", buy, d("1100")); service.recordFill(CONTEXT, "buy-fill", fill(20, buy, "100", "1", "entry")); return store;
    }
    private static UUID id(long value) { return new UUID(0, value); }
    private static BigDecimal d(String value) { return new BigDecimal(value); }
    private static void amount(String expected, BigDecimal actual) { assertEquals(0, d(expected).compareTo(actual)); }
    private static PaperOrder order(long id, PaperAccount.Id account, OrderSide side, long units) {
        return new PaperOrder(account, new OrderId(id(id)), INSTRUMENT, side, units, NOW, PaperOrder.State.RECORDED);
    }
    private static PaperFill fill(long id, PaperOrder order, String price, String fee, String event) {
        return new PaperFill(id(id), order.accountId(), order.id(), order.instrumentId(), order.side(), order.quantity(),
                d(price), d(fee), event, "SyntheticExplicitFill.v1", NOW);
    }
    private static List<Object> race(Callable<?> first, Callable<?> second) throws Exception {
        var ready = new CountDownLatch(2); var release = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var a = pool.submit(() -> invoke(first, ready, release)); var b = pool.submit(() -> invoke(second, ready, release));
            assertTrue(ready.await(5, TimeUnit.SECONDS)); release.countDown();
            return List.of(a.get(10, TimeUnit.SECONDS), b.get(10, TimeUnit.SECONDS));
        }
    }
    private static Object invoke(Callable<?> work, CountDownLatch ready, CountDownLatch release) throws Exception {
        ready.countDown(); if (!release.await(5, TimeUnit.SECONDS)) throw new AssertionError("Race gate deadline");
        try { return work.call(); } catch (IllegalArgumentException rejected) { return rejected; }
    }
    private static void oneAccepted(List<Object> results) {
        assertEquals(1, results.stream().filter(PaperTransactionService.Outcome.class::isInstance).count());
        assertEquals(1, results.stream().filter(IllegalArgumentException.class::isInstance).count());
    }

    enum Failure { NONE, AFTER_SNAPSHOT, AFTER_JOURNAL, BEFORE_COMMIT, AFTER_COMMIT }
    /** Copy-on-commit fixture, one independent monitor per account. No production implementation. */
    static final class Store implements PaperLedgerRepository {
        record Stored(PaperLedger snapshot, List<PaperJournalEntry> journal) { }
        static final class Cell {
            final PaperLedger genesis; Stored state;
            Cell(PaperLedger genesis) { this.genesis = genesis; state = new Stored(genesis, List.of()); }
        }
        final Map<PaperAccount.Id,Cell> cells = new ConcurrentHashMap<>();
        volatile Failure failure = Failure.NONE;
        Store(PaperAccount.Id account, String capital) { add(account, capital); }
        void add(PaperAccount.Id account, String capital) { cells.put(account, new Cell(PaperLedger.funded(account, d(capital)))); }
        Cell cell(PaperAccount.Id account) { return Objects.requireNonNull(cells.get(account)); }
        PaperLedger snapshot(PaperAccount.Id account) { var c = cell(account); synchronized(c) { return c.state.snapshot(); } }
        List<PaperJournalEntry> journal(PaperAccount.Id account) { var c = cell(account); synchronized(c) { return c.state.journal(); } }
        void corrupt(PaperAccount.Id account, PaperLedger projection, List<PaperJournalEntry> journal) {
            var c = cell(account); synchronized(c) { c.state = new Stored(projection, List.copyOf(journal)); }
        }
        void failAt(Failure point) { if (failure == point) { failure = Failure.NONE; throw new IllegalStateException("SYNTHETIC_TRANSACTION_FAILURE"); } }
        @Override public <T> T inAccountTransaction(PaperAccount.Id account, Function<LockedAccount,T> work) {
            var cell = cell(account);
            synchronized(cell) {
                class Transaction implements LockedAccount {
                    PaperLedger staged = cell.state.snapshot();
                    List<PaperJournalEntry> events = cell.state.journal();
                    boolean changed;
                    @Override public PaperLedger snapshot() { return staged; }
                    @Override public PaperLedger genesis() { return cell.genesis; }
                    @Override public List<PaperJournalEntry> journal() { return events; }
                    @Override public void replace(long expected, PaperLedger value) { throw new UnsupportedOperationException("Atomic journal required"); }
                    @Override public void replaceWithEvent(long expected, PaperLedger value, PaperJournalEntry event) {
                        if (changed || expected != staged.account().revision() || !account.equals(value.account().id())
                                || value.account().revision() != expected + 1 || event.sequence() != events.size() + 1)
                            throw new IllegalStateException("SYNTHETIC_REVISION_CONFLICT");
                        staged = value; failAt(Failure.AFTER_SNAPSHOT);
                        var next = new ArrayList<>(events); next.add(event); events = List.copyOf(next);
                        failAt(Failure.AFTER_JOURNAL); changed = true;
                    }
                }
                var tx = new Transaction(); T response = work.apply(tx);
                if (tx.changed) {
                    failAt(Failure.BEFORE_COMMIT); cell.state = new Stored(tx.staged, tx.events); failAt(Failure.AFTER_COMMIT);
                }
                return response;
            }
        }
    }
}
