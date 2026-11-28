package com.kitehybrid.platform;

import com.kitehybrid.platform.paper.application.*;
import com.kitehybrid.platform.paper.domain.*;
import com.kitehybrid.platform.paper.infrastructure.PostgresPaperLedgerRepository;
import com.kitehybrid.platform.order.domain.command.OrderSide;
import com.kitehybrid.platform.shared.domain.Identifiers.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.parallel.Isolated;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.*;
import static org.junit.jupiter.api.Assertions.*;

/** PREPARED ONLY: execution changes an exclusively disposable container and requires separate approval. */
@Testcontainers @Isolated
class PostgresPaperLedgerRepositoryIntegrationTest {
    @Container static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:17.6")
            .withCommand("postgres", "-c", "timezone=UTC");
    static final Instant AT = Instant.parse("2026-01-05T05:00:00.123456789Z");
    static final Clock CLOCK = Clock.fixed(AT, ZoneOffset.UTC);
    static final PaperJournalCommand.SyntheticContext CONTEXT = new PaperJournalCommand.SyntheticContext("disposable-db.v1");
    static TimeZone original;
    DriverManagerDataSource source;
    JdbcTemplate jdbc;
    PostgresPaperLedgerRepository repository;
    PaperTransactionService service;
    PaperAccount.Id account;
    final InstrumentId instrument = new InstrumentId(UUID.randomUUID());

    @BeforeAll static void utc() { original = TimeZone.getDefault(); TimeZone.setDefault(TimeZone.getTimeZone("UTC")); }
    @AfterAll static void restoreZone() { TimeZone.setDefault(original); }
    @BeforeEach void setup() {
        // Container-owned URL only: no configurable operational URL, fixed host port or reused volume.
        assertNotEquals(5432, postgres.getMappedPort(5432));
        assertNotEquals(55434, postgres.getMappedPort(5432));
        source = new DriverManagerDataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
        var flyway = Flyway.configure().dataSource(source).locations("classpath:db/migration", "classpath:db/paper").load();
        flyway.migrate(); flyway.validate();
        jdbc = new JdbcTemplate(source); repository = new PostgresPaperLedgerRepository(source);
        service = new PaperTransactionService(repository, CLOCK);
        account = new PaperAccount.Id(UUID.randomUUID()); repository.createSyntheticAccount(account, new BigDecimal("1000"));
    }
    PaperOrder order(long units, OrderSide side) {
        return new PaperOrder(account, new OrderId(UUID.randomUUID()), instrument, side, units, AT, PaperOrder.State.RECORDED);
    }
    PaperFill fill(PaperOrder order, String event) {
        return new PaperFill(UUID.randomUUID(), account, order.id(), instrument, order.side(), order.quantity(),
                new BigDecimal("10.123456789012345678"), new BigDecimal("0.000000000000000001"), event, "synthetic.v1", AT);
    }
    @Test void restartReplayPreservesOrdersFillsReceiptsCashInventoryAndReservations() {
        var buy = order(3, OrderSide.BUY);
        var original = service.reserve(CONTEXT, "buy", buy, new BigDecimal("50"));
        var fill = fill(buy, "fill-one"); service.recordFill(CONTEXT, "fill-one", fill);
        var sell = order(1, OrderSide.SELL); service.reserve(CONTEXT, "sell", sell, BigDecimal.ZERO);
        var before = service.recover(CONTEXT, account);
        var restarted = new PaperTransactionService(new PostgresPaperLedgerRepository(source), CLOCK);
        assertEquals(before, restarted.recover(CONTEXT, account));
        assertEquals(original, restarted.reserve(CONTEXT, "buy", buy, new BigDecimal("50")));
        repository.inAccountTransaction(account, locked -> {
            assertEquals(2, locked.snapshot().orders().size()); assertEquals(1, locked.snapshot().fills().size());
            assertEquals(3, locked.snapshot().positions().get(instrument).quantity());
            assertEquals(1, locked.snapshot().positions().get(instrument).reservedSellUnits());
            assertEquals(1, locked.snapshot().reservations().size()); assertEquals(3, locked.snapshot().receipts().size());
            assertEquals(0, locked.snapshot().account().cash().compareTo(new BigDecimal("1000").subtract(fill.notional()).subtract(fill.syntheticCharges())));
            return null;
        });
    }
    @Test void exceptionAfterAllStagedWritesRollsBackEveryProjectionAndJournal() {
        var order = order(1, OrderSide.BUY);
        assertThrows(IllegalArgumentException.class, () -> repository.inAccountTransaction(account, locked -> {
            var before = locked.snapshot();
            var command = new PaperJournalCommand.Reserve(CONTEXT, "rollback", order, BigDecimal.TEN);
            var after = command.apply(before);
            var event = PaperJournalEntry.create(1, PaperJournalEntry.ROOT, PaperLedgerFingerprint.of(before),
                    PaperLedgerFingerprint.of(after), command, AT);
            locked.replaceWithEvent(0, after, event);
            throw new IllegalArgumentException("injected after all writes");
        }));
        assertEquals(0, service.recover(CONTEXT, account).sequence());
        for (String table : List.of("orders", "reservations", "positions", "fills", "receipts", "journal"))
            assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM paper_ledger_" + table + " WHERE account_id=?", Integer.class, account.value()));
    }
    @Test void concurrentAdmissionCannotReserveTheSameCashTwice() throws Exception {
        var barrier = new CountDownLatch(1);
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var tasks = new ArrayList<Future<Boolean>>();
            for (int n = 0; n < 2; n++) {
                int key = n; var order = order(1, OrderSide.BUY);
                tasks.add(executor.submit(() -> {
                    barrier.await();
                    try { service.reserve(CONTEXT, "concurrent-" + key, order, new BigDecimal("600")); return true; }
                    catch (IllegalArgumentException expected) { return false; }
                }));
            }
            barrier.countDown(); int admitted = 0;
            for (var task : tasks) if (task.get(15, TimeUnit.SECONDS)) admitted++;
            assertEquals(1, admitted); assertEquals(1, service.recover(CONTEXT, account).sequence());
        }
    }
    @Test void duplicateFillIsReceiptOnlyAndConflictingIdentityFailsWithoutChangingMoney() {
        var order = order(1, OrderSide.BUY); service.reserve(CONTEXT, "buy", order, new BigDecimal("20"));
        var fill = fill(order, "source-one"); var outcome = service.recordFill(CONTEXT, "fill", fill);
        assertEquals(outcome, service.recordFill(CONTEXT, "fill", fill));
        service.recordFill(CONTEXT, "fill-alias", fill);
        var before = service.recover(CONTEXT, account);
        assertThrows(IllegalArgumentException.class, () -> service.recordFill(CONTEXT, "conflict", fill(order, "source-one")));
        assertEquals(before, service.recover(CONTEXT, account));
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM paper_ledger_fills WHERE account_id=?", Integer.class, account.value()));
        assertThrows(org.springframework.dao.DataAccessException.class, () -> jdbc.update("INSERT INTO paper_ledger_fills "
                + "SELECT account_id,?,order_id,source_event_key,payload FROM paper_ledger_fills WHERE account_id=?", UUID.randomUUID(), account.value()));
    }
    @Test void sequenceTriggerAndImmutableEvidenceRejectDirectRewrites() {
        var order = order(1, OrderSide.BUY); service.reserve(CONTEXT, "buy", order, BigDecimal.TEN);
        var before = service.recover(CONTEXT, account);
        assertThrows(org.springframework.dao.DataAccessException.class, () -> jdbc.update("INSERT INTO paper_ledger_journal "
                + "SELECT account_id,sequence+2,previous_hash,event_hash,operation,command_key||'-bad',payload "
                + "FROM paper_ledger_journal WHERE account_id=?", account.value()));
        assertThrows(org.springframework.dao.DataAccessException.class,
                () -> jdbc.update("DELETE FROM paper_ledger_journal WHERE account_id=?", account.value()));
        assertThrows(org.springframework.dao.DataAccessException.class,
                () -> jdbc.update("DELETE FROM paper_ledger_receipts WHERE account_id=?", account.value()));
        assertEquals(before, service.recover(CONTEXT, account));
    }
    @Test void corruptProjectionBlocksRecoveryAndAdmissionWithoutRepair() {
        jdbc.update("UPDATE paper_ledger_accounts SET cash=cash+1 WHERE account_id=?", account.value());
        assertThrows(IllegalStateException.class, () -> service.recover(CONTEXT, account));
        assertThrows(IllegalStateException.class, () -> service.reserve(CONTEXT, "blocked", order(1, OrderSide.BUY), BigDecimal.TEN));
        assertEquals(new BigDecimal("1001"), jdbc.queryForObject("SELECT cash FROM paper_ledger_accounts WHERE account_id=?", BigDecimal.class, account.value()));
    }
}
