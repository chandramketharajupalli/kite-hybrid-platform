package com.kitehybrid.platform;

import com.kitehybrid.platform.paper.application.*;
import com.kitehybrid.platform.paper.domain.*;
import com.kitehybrid.platform.paper.infrastructure.PostgresPaperLedgerRepository;
import com.kitehybrid.platform.order.domain.command.OrderSide;
import com.kitehybrid.platform.shared.domain.Identifiers.*;
import java.math.BigDecimal;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationInfo;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.parallel.Isolated;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import com.kitehybrid.platform.support.NativePaperDatabaseIdentityH;


import static org.junit.jupiter.api.Assertions.*;

/** PREPARED ONLY: approved fixed fresh native fixture database; never starts a PostgreSQL process. */
@Isolated
class NativePostgresPaperLedgerHIntegrationTest {
    private static final String APPROVAL = "PHASE-14.60H-NATIVE-PAPER-DB-01";
    private static final String DATA_DIRECTORY =
            "C:/Users/Chandram K/AppData/Local/KitePaperIntegration-14.60h-01/data";
    private static boolean migrated;
    // Ordered paths and UTF-8/LF source hashes from the reviewed V1–V13 paper manifest.
    private static final String PAPER_MIGRATION_MANIFEST =
            "ef9cdc04ee3c76f432f540835d45b92eecf178adcf0d44235529c6a2d96bc9bd";

    private static void requirePaperMigrationSet(MigrationInfo[] migrations) throws IOException, NoSuchAlgorithmException {
        assertEquals(13, migrations.length, "Expected exactly thirteen paper migrations");
        var sha = MessageDigest.getInstance("SHA-256");
        var rows = new ArrayList<String>();
        var loader = NativePostgresPaperLedgerHIntegrationTest.class.getClassLoader();
        for (int i = 0; i < migrations.length; i++) {
            var migration = migrations[i];
            assertEquals(Integer.toString(i + 1), migration.getVersion().toString());
            var path = (i < 10 ? "migration/" : "paper/") + migration.getScript();
            var resources = Collections.list(loader.getResources("db/" + path));
            assertEquals(1, resources.size(), "Missing or ambiguous migration resource " + path);
            try (var stream = resources.getFirst().openStream()) {
                var sql = new String(stream.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n");
                rows.add(path + "|" + HexFormat.of().formatHex(sha.digest(sql.getBytes(StandardCharsets.UTF_8))));
            }
        }
        assertEquals(PAPER_MIGRATION_MANIFEST,
                HexFormat.of().formatHex(sha.digest(String.join("\n", rows).getBytes(StandardCharsets.UTF_8))),
                "Paper migration manifest mismatch");
    }

    private static DriverManagerDataSource approvedSource() {
        return approvedSource("paper_fixture_1460h");
    }

    private static DriverManagerDataSource approvedSource(String database) {
        if (!Set.of("postgres", "paper_fixture_1460h").contains(database))
            throw new IllegalStateException("Fixed disposable databases only");
        // Fixed disposable endpoint only. These gates precede even the first connection.
        if (!APPROVAL.equals(System.getProperty("paper.native.integration.approval")))
            throw new IllegalStateException("Explicit disposable execution approval required");
        String expected = System.getProperty("paper.native.expected-system-identifier", "");
        if (!expected.matches("[0-9]{15,20}") || "7703302551191064340".equals(expected))
            throw new IllegalStateException("Fresh disposable system identity required");
        String password = System.getenv("PAPER_FIXTURE_DB_PASSWORD");
        if (password == null || password.isBlank())
            throw new IllegalStateException("Ephemeral disposable credential required");
        var source = new DriverManagerDataSource(
                "jdbc:postgresql://127.0.0.1:55437/" + database +
                        "?connectTimeout=5&socketTimeout=20&ApplicationName=paper-native-integration-1460h",
                "paper_fixture_admin", password);
        var properties = new Properties();
        properties.setProperty("options", "-c TimeZone=UTC -c statement_timeout=5000 -c lock_timeout=2000 " +
                "-c idle_in_transaction_session_timeout=10000 -c transaction_timeout=30000");
        source.setConnectionProperties(properties);
        var check = new JdbcTemplate(source); check.setQueryTimeout(5);
        var identity = check.queryForMap("SELECT system_identifier::text AS system_identifier," +
                "current_setting('data_directory') AS data_directory,current_setting('server_version_num') AS version," +
                "current_database() AS database,current_user AS username,inet_server_port() AS port," +
                "host(inet_server_addr()) AS address,pg_is_in_recovery() AS recovery," +
                "current_setting('fsync') AS fsync,current_setting('synchronous_commit') AS synchronous_commit," +
                "current_setting('data_checksums') AS data_checksums," +
                "shobj_description((SELECT oid FROM pg_database WHERE datname=current_database()),'pg_database') AS marker " +
                "FROM pg_control_system()");
        NativePaperDatabaseIdentityH.require(identity,new NativePaperDatabaseIdentityH.Expected(expected,DATA_DIRECTORY,database,
                "paper_fixture_admin",55437,database.equals("paper_fixture_1460h")?"DISPOSABLE-PAPER-14.60H-01":null));
        if (!migrated && check.queryForObject("SELECT count(*) FROM information_schema.tables " +
                "WHERE table_schema NOT IN ('pg_catalog','information_schema')", Long.class) != 0L)
            throw new IllegalStateException("Fresh empty disposable database required");
        return source;
    }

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

    @BeforeAll static void utc() {
        original = TimeZone.getDefault(); TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
        // This exact fixture creation is part of the separately approved disposable package.
        // System/path/version/role/port checks above run before the first writable statement.
        var setup = new JdbcTemplate(approvedSource("postgres")); setup.setQueryTimeout(5);
        if (setup.queryForObject("SELECT count(*) FROM pg_database WHERE datname NOT IN " +
                "('postgres','template0','template1')", Long.class) != 0L ||
                setup.queryForObject("SELECT count(*) FROM pg_roles WHERE rolname !~ '^pg_'", Long.class) != 1L ||
                setup.queryForObject("SELECT count(*) FROM pg_stat_activity WHERE backend_type='client backend' " +
                        "AND pid<>pg_backend_pid()", Long.class) != 0L)
            throw new IllegalStateException("Fresh exclusive disposable cluster required before database creation");
        setup.execute("CREATE DATABASE paper_fixture_1460h OWNER paper_fixture_admin");
        setup.execute("COMMENT ON DATABASE paper_fixture_1460h IS 'DISPOSABLE-PAPER-14.60H-01'");
    }
    @AfterAll static void restoreZone() { TimeZone.setDefault(original); }
    @BeforeEach void setup() throws IOException, NoSuchAlgorithmException {
        source = approvedSource();
        var flyway = Flyway.configure().dataSource(source).locations("classpath:db/migration", "classpath:db/paper")
                .skipDefaultCallbacks(true).load();
        if (!migrated) {
            requirePaperMigrationSet(flyway.info().pending());
            assertEquals(13, flyway.migrate().migrationsExecuted);
            migrated = true;
        }
        flyway.validate();
        requirePaperMigrationSet(flyway.info().applied());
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
            var otherAccount = new PaperAccount.Id(UUID.randomUUID());
            repository.createSyntheticAccount(otherAccount, new BigDecimal("1000"));
            var otherOrder = new PaperOrder(otherAccount, new OrderId(UUID.randomUUID()), instrument,
                    OrderSide.BUY, 1, AT, PaperOrder.State.RECORDED);
            service.reserve(CONTEXT, "independent-account", otherOrder, new BigDecimal("600"));
            assertEquals(1, service.recover(CONTEXT, otherAccount).sequence());
            assertEquals(1, service.recover(CONTEXT, account).sequence());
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
    private static final String PAPER_POLICY = "PHASE-14.60E-SYNTHETIC-PAPER-POLICY-01";
    private PaperRiskAdmissionCoordinator initializeRisk(PaperLedgerRepository port) {
        account = new PaperAccount.Id(UUID.randomUUID());
        repository.createSyntheticAccount(account,new BigDecimal("100000"));
        var limits=new com.kitehybrid.platform.risk.domain.RiskLimits(true,100,new BigDecimal("10000"),100,
                new BigDecimal("60000"),Duration.ofSeconds(5),Duration.ofSeconds(5),new BigDecimal("1.005"),new BigDecimal("20000"));
        var policy=new PaperAdmissionPolicy.Policy(PAPER_POLICY,limits,5,new BigDecimal("1000"),new BigDecimal("10000"),false);
        var session=new PaperAdmissionPolicy.Session(AT.minusSeconds(100),AT.plusSeconds(100),AT.plusSeconds(200),new BigDecimal("100000"));
        var risk=new PaperRiskAdmissionCoordinator(port,CLOCK);
        risk.initializeSyntheticPolicy(CONTEXT,account,policy,session,PAPER_POLICY);
        risk.recover(account,new PaperRiskAdmissionCoordinator.RecoveryAuthorization(PAPER_POLICY,true,true,true,true));
        return risk;
    }
    private Map<InstrumentId,PaperAdmissionPolicy.Mark> riskMarks() {
        return Map.of(instrument,new PaperAdmissionPolicy.Mark(new BigDecimal("100"),AT));
    }
    @Test void durableRiskPolicyReceiptsHaltAndRestartAreAccountScoped() {
        var risk=initializeRisk(repository); var buy=order(1,OrderSide.BUY);
        var accepted=risk.admit(CONTEXT,"risk-buy",buy,new BigDecimal("101"),riskMarks(),true);
        assertTrue(accepted.approved());
        var saved=repository.inAccountTransaction(account,locked->locked.riskControl().orElseThrow());
        var restarted=new PaperRiskAdmissionCoordinator(new PostgresPaperLedgerRepository(source),CLOCK);
        assertEquals(accepted,restarted.admit(CONTEXT,"risk-buy",buy,new BigDecimal("101"),Map.of(),true));
        assertEquals(PaperAdmissionPolicy.Reason.RECOVERY_REQUIRED,restarted.admit(CONTEXT,"after-restart",order(1,OrderSide.BUY),new BigDecimal("101"),riskMarks(),true).reason());
        assertEquals(saved,repository.inAccountTransaction(account,locked->locked.riskControl().orElseThrow()));
        restarted.recover(account,new PaperRiskAdmissionCoordinator.RecoveryAuthorization(PAPER_POLICY,true,true,true,true));
        assertEquals(PaperAdmissionPolicy.Reason.STALE_MARK,restarted.admit(CONTEXT,"stale-risk",order(1,OrderSide.BUY),new BigDecimal("101"),Map.of(),true).reason());
        assertTrue(repository.inAccountTransaction(account,locked->locked.riskControl().orElseThrow()).riskHalt());
        assertEquals(PaperAdmissionPolicy.Reason.HALTED,restarted.admit(CONTEXT,"fresh-risk",order(1,OrderSide.BUY),new BigDecimal("101"),riskMarks(),true).reason());
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM paper_ledger_orders WHERE account_id=?",Integer.class,account.value()));
        assertEquals(4,jdbc.queryForObject("SELECT count(*) FROM paper_risk_receipts WHERE account_id=?",Integer.class,account.value()));
        assertThrows(org.springframework.dao.DataAccessException.class,()->jdbc.update("DELETE FROM paper_risk_receipts WHERE account_id=?",account.value()));
        var other=new PaperAccount.Id(UUID.randomUUID()); repository.createSyntheticAccount(other,new BigDecimal("100000"));
        repository.inAccountTransaction(other,locked->{assertTrue(locked.riskControl().isEmpty());assertTrue(locked.riskReceipt("risk-buy").isEmpty());return null;});
    }
    @Test void admissionReservationReceiptAndRiskHaltRollbackAtomicallyInPostgres() {
        var fail=new java.util.concurrent.atomic.AtomicBoolean();
        PaperLedgerRepository failing=new PaperLedgerRepository() {
            @Override public <T> T inAccountTransaction(PaperAccount.Id id,java.util.function.Function<LockedAccount,T> work) {
                return repository.inAccountTransaction(id,locked->{
                    T result=work.apply(locked);
                    if(fail.get())throw new IllegalStateException("Synthetic failure after complete SQL staging");
                    return result;
                });
            }
        };
        var risk=initializeRisk(failing); var buy=order(1,OrderSide.BUY);
        var before=repository.inAccountTransaction(account,locked->locked.riskControl().orElseThrow());
        fail.set(true);
        assertThrows(IllegalStateException.class,()->risk.admit(CONTEXT,"atomic-risk",buy,new BigDecimal("101"),riskMarks(),true));
        fail.set(false);
        assertEquals(0,service.recover(CONTEXT,account).sequence());
        for(String table:List.of("paper_ledger_orders","paper_ledger_reservations","paper_ledger_receipts","paper_risk_receipts"))
            assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM "+table+" WHERE account_id=?",Integer.class,account.value()));
        fail.set(true);
        assertThrows(IllegalStateException.class,()->risk.admit(CONTEXT,"atomic-halt",buy,new BigDecimal("101"),Map.of(),true));
        fail.set(false);
        assertEquals(before,repository.inAccountTransaction(account,locked->locked.riskControl().orElseThrow()));
        assertTrue(risk.admit(CONTEXT,"atomic-risk",buy,new BigDecimal("101"),riskMarks(),true).approved());
        assertEquals(1,service.recover(CONTEXT,account).sequence());
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM paper_risk_receipts WHERE account_id=?",Integer.class,account.value()));
    }
    @Test void v13SignalReceiptPersistsAcrossRestartAndEnforcesImmutableIdentity() {
        var id=UUID.randomUUID();
        var signal=new com.kitehybrid.platform.order.domain.Signal(new SignalId(id),new StrategyId("S01"),instrument,
                com.kitehybrid.platform.order.domain.Signal.Side.BUY,1,BigDecimal.TEN,AT,"1",
                com.kitehybrid.platform.order.domain.Signal.Reason.THRESHOLD_CROSSED);
        var qualification=com.kitehybrid.platform.paper.PaperSignalFixtures.qualification("SBIN","S01",instrument,AT);
        var request=new PaperSignalRequest(PaperSignalRequest.VERSION,account,CONTEXT,UUID.randomUUID(),1,"SignalEvent",Optional.empty(),
                signal,AT.plusSeconds(30),BigDecimal.TEN,true,qualification);
        var receipt=new PaperSignalReceipt(PaperSignalReceipt.VERSION,account,id,request.key(),request.fingerprint(),
                PaperSignalReceipt.Reason.INVALID_SIGNAL,null,AT,request);
        repository.inAccountTransaction(account,locked->{locked.appendSignalReceipt(receipt);return null;});
        var restarted=new PostgresPaperLedgerRepository(source);
        assertEquals(receipt,restarted.inAccountTransaction(account,locked->locked.signalReceipt(request.key()).orElseThrow()));
        assertEquals(List.of(receipt),restarted.inAccountTransaction(account,PaperLedgerRepository.LockedAccount::signalReceipts));
        assertThrows(IllegalStateException.class,()->repository.inAccountTransaction(account,locked->{locked.appendSignalReceipt(receipt);return null;}));
        assertThrows(org.springframework.dao.DataAccessException.class,()->jdbc.update("DELETE FROM paper_signal_receipts WHERE account_id=?",account.value()));
        var other=new PaperAccount.Id(UUID.randomUUID());repository.createSyntheticAccount(other,BigDecimal.TEN);
        assertEquals(Boolean.TRUE,restarted.inAccountTransaction(other,locked->locked.signalReceipt(request.key()).isEmpty()));
    }
    @Test void v13SessionProofPersistsAcrossRestartAndRollbackRetainsOriginal() {
        var proof=repository.inAccountTransaction(account,locked->{
            var state=locked.snapshot();
            var value=new PaperSessionClose(PaperSessionClose.VERSION,account,AT.atZone(com.kitehybrid.platform.historical.domain.TradingCalendar.NSE_ZONE).toLocalDate(),
                    "a".repeat(64),AT,state.account().revision(),PaperLedgerFingerprint.of(state),false,"",AT);
            locked.appendSessionClose(value);return value;
        });
        var restarted=new PostgresPaperLedgerRepository(source);
        assertEquals(proof,restarted.inAccountTransaction(account,locked->locked.sessionClose(proof.sessionDay()).orElseThrow()));
        assertThrows(IllegalStateException.class,()->repository.inAccountTransaction(account,locked->{
            var next=new PaperSessionClose(proof.version(),account,proof.sessionDay(),proof.calendarFingerprint(),proof.marketClose(),
                    proof.ledgerRevision(),proof.ledgerStateHash(),true,"review",AT,1);
            locked.appendSessionClose(next);throw new IllegalStateException("rollback");
        }));
        assertEquals(proof,restarted.inAccountTransaction(account,locked->locked.sessionClose(proof.sessionDay()).orElseThrow()));
        assertThrows(org.springframework.dao.DataAccessException.class,()->jdbc.update("DELETE FROM paper_session_close_proofs WHERE account_id=?",account.value()));
    }}
