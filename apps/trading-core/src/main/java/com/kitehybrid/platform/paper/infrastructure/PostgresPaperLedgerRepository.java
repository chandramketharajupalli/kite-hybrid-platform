package com.kitehybrid.platform.paper.infrastructure;

import com.kitehybrid.platform.paper.application.*;
import com.kitehybrid.platform.paper.domain.*;
import com.kitehybrid.platform.shared.domain.Identifiers.InstrumentId;
import com.kitehybrid.platform.shared.domain.Identifiers.OrderId;
import java.math.BigDecimal;
import java.sql.*;
import java.util.*;
import java.util.function.Function;
import javax.sql.DataSource;

/** Explicitly constructed synthetic-only adapter. No Spring registration, migration or account auto-creation. */
public final class PostgresPaperLedgerRepository implements PaperLedgerRepository {
    private final DataSource source;
    private final PaperPersistenceCodec codec = new PaperPersistenceCodec();
    public PostgresPaperLedgerRepository(DataSource source) { this.source = Objects.requireNonNull(source); }

    /** Explicit disposable-environment setup; never invoked by the transaction service. */
    public void createSyntheticAccount(PaperAccount.Id id, BigDecimal capital) {
        var genesis = PaperLedger.funded(id, capital);
        transaction(connection -> {
            execute(connection, "INSERT INTO paper_ledger_accounts(account_id,contributed_capital,cash,reserved_cash,"
                    + "realized_net_pnl,revision,state_hash) VALUES (?,?,?,0,0,0,?)", id.value(),
                    genesis.account().contributedCapital(), genesis.account().cash(), PaperLedgerFingerprint.of(genesis));
            return null;
        });
    }

    @Override public <T> T inAccountTransaction(PaperAccount.Id account, Function<LockedAccount, T> work) {
        Objects.requireNonNull(account); Objects.requireNonNull(work);
        return transaction(connection -> {
            var locked = new Account(connection, account);
            try { T result = work.apply(locked); locked.check(); return result; }
            finally { locked.active = false; }
        });
    }

    @FunctionalInterface private interface SqlWork<T> { T apply(Connection connection) throws SQLException; }
    private <T> T transaction(SqlWork<T> work) {
        try (Connection connection = source.getConnection()) {
            // This adapter owns its connection and transaction; joining an ambient transaction is forbidden.
            if (!connection.getAutoCommit()) throw new IllegalStateException("PAPER_AMBIENT_TRANSACTION_REJECTED");
            connection.setTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED);
            connection.setAutoCommit(false);
            try {
                execute(connection, "SET LOCAL lock_timeout = '5s'");
                execute(connection, "SET LOCAL statement_timeout = '30s'");
                T result = work.apply(connection);
                connection.commit();
                return result;
            } catch (SQLException | RuntimeException | Error failure) {
                try { connection.rollback(); } catch (SQLException rollback) { failure.addSuppressed(rollback); }
                throw failure;
            }
        } catch (SQLException failure) { throw new IllegalStateException("PAPER_DATABASE_TRANSACTION_FAILED", failure); }
    }

    private final class Account implements LockedAccount {
        private final Connection connection;
        private final PaperAccount.Id id;
        private final PaperLedger genesis;
        private final List<PaperJournalEntry> entries;
        private PaperLedger state;
        private boolean active = true;
        private boolean poisoned;
        private boolean riskLoaded;
        private PaperRiskControl risk;

        Account(Connection connection, PaperAccount.Id id) throws SQLException {
            this.connection = connection; this.id = id;
            PaperAccount account;
            String stateHash;
            try (var query = statement(connection, "SELECT contributed_capital,cash,reserved_cash,realized_net_pnl,"
                    + "revision,state_hash,scope,currency FROM paper_ledger_accounts WHERE account_id=? FOR UPDATE", id.value());
                 var rows = query.executeQuery()) {
                if (!rows.next()) throw new IllegalStateException("PAPER_ACCOUNT_NOT_FOUND");
                if (!"SYNTHETIC_ONLY".equals(rows.getString("scope")) || !"INR".equals(rows.getString("currency")))
                    throw corrupt();
                account = new PaperAccount(id, rows.getBigDecimal("contributed_capital"), rows.getBigDecimal("cash"),
                        rows.getBigDecimal("reserved_cash"), rows.getBigDecimal("realized_net_pnl"), rows.getLong("revision"));
                stateHash = rows.getString("state_hash");
            }
            genesis = PaperLedger.funded(id, account.contributedCapital());
            var orders = load("paper_ledger_orders", "order_id", PaperOrder.class, value -> value.id().value().toString());
            var reservations = load("paper_ledger_reservations", "order_id", CapitalReservation.class,
                    value -> value.orderId().value().toString());
            var positions = load("paper_ledger_positions", "instrument_id", PaperPosition.class,
                    value -> value.instrumentId().value().toString());
            var fills = load("paper_ledger_fills", "fill_id", PaperFill.class, value -> value.id().toString());
            var receipts = new HashMap<PaperCommandReceipt.Key, PaperCommandReceipt>();
            try (var query = statement(connection, "SELECT operation,command_key,payload FROM paper_ledger_receipts WHERE account_id=?", id.value());
                 var rows = query.executeQuery()) {
                while (rows.next()) {
                    var receipt = codec.read(rows.getString("payload"), PaperCommandReceipt.class);
                    if (!receipt.key().operation().name().equals(rows.getString("operation"))
                            || !receipt.key().value().equals(rows.getString("command_key"))
                            || receipts.put(receipt.key(), receipt) != null) throw corrupt();
                }
            }
            // Check the independent SQL uniqueness columns against their encoded fill identities as well.
            try (var query = statement(connection, "SELECT fill_id,order_id,source_event_key FROM paper_ledger_fills WHERE account_id=?", id.value());
                 var rows = query.executeQuery()) {
                while (rows.next()) {
                    var fill = fills.get(rows.getString("fill_id"));
                    if (fill == null || !fill.orderId().value().toString().equals(rows.getString("order_id"))
                            || !fill.sourceEventKey().equals(rows.getString("source_event_key"))) throw corrupt();
                }
            }
            state = PaperLedger.restore(account, index(orders.values(), PaperOrder::id),
                    index(reservations.values(), CapitalReservation::orderId), index(positions.values(), PaperPosition::instrumentId),
                    index(fills.values(), PaperFill::id), receipts);
            if (!PaperLedgerFingerprint.of(state).equals(stateHash)) throw corrupt();
            entries = new ArrayList<>();
            try (var query = statement(connection, "SELECT sequence,previous_hash,event_hash,operation,command_key,payload "
                    + "FROM paper_ledger_journal WHERE account_id=? ORDER BY sequence LIMIT ?", id.value(), PaperJournalReplay.MAX_ENTRIES + 1);
                 var rows = query.executeQuery()) {
                while (rows.next()) {
                    if (entries.size() >= PaperJournalReplay.MAX_ENTRIES) throw corrupt();
                    var entry = codec.event(rows.getString("payload"));
                    if (entry.sequence() != rows.getLong("sequence") || !entry.previousHash().equals(rows.getString("previous_hash"))
                            || !entry.hash().equals(rows.getString("event_hash"))
                            || !entry.command().operation().name().equals(rows.getString("operation"))
                            || !entry.command().idempotencyKey().equals(rows.getString("command_key"))) throw corrupt();
                    entries.add(entry);
                }
            }
            PaperJournalReplay.reconcile(genesis, entries, state);
        }
        private <T> Map<String,T> load(String table, String key, Class<T> type, Function<T,String> identity) throws SQLException {
            var result = new HashMap<String,T>();
            // Table/column arguments are private compile-time literals, never supplied by callers.
            try (var query = statement(connection, "SELECT " + key + ",payload FROM " + table + " WHERE account_id=?", id.value());
                 var rows = query.executeQuery()) {
                while (rows.next()) {
                    var value = codec.read(rows.getString("payload"), type);
                    var storedKey = rows.getString(key);
                    if (!storedKey.equals(identity.apply(value)) || result.put(storedKey, value) != null) throw corrupt();
                }
            }
            return result;
        }
        private void check() {
            if (!active) throw new IllegalStateException("PAPER_TRANSACTION_CLOSED");
            if (poisoned) throw new IllegalStateException("PAPER_TRANSACTION_ROLLBACK_REQUIRED");
        }
        @Override public PaperLedger snapshot() { check(); return state; }
        @Override public PaperLedger genesis() { check(); return genesis; }
        @Override public List<PaperJournalEntry> journal() { check(); return List.copyOf(entries); }
        @Override public Optional<PaperRiskControl> riskControl() {
            try { return readRiskControl(); }
            catch (SQLException | RuntimeException failure) { poisoned = true; throw new IllegalStateException("PAPER_RISK_STORAGE_FAILURE", failure); }
        }
        private Optional<PaperRiskControl> readRiskControl() throws SQLException {
            check();
            if (riskLoaded) return Optional.ofNullable(risk);
            String currentHash = PaperJournalEntry.ROOT;
            try (var query = statement(connection, "SELECT revision,state_hash,payload FROM paper_risk_controls WHERE account_id=?", id.value());
                 var rows = query.executeQuery()) {
                if (rows.next()) {
                    risk = codec.read(rows.getString("payload"), PaperRiskControl.class);
                    currentHash = rows.getString("state_hash");
                    if (!id.equals(risk.accountId()) || risk.revision() != rows.getLong("revision") || !codec.hash(risk).equals(currentHash)) throw corrupt();
                }
            }
            long revision = -1; String previousHash = PaperJournalEntry.ROOT;
            PaperRiskControl previousControl = null;
            try (var query = statement(connection, "SELECT revision,previous_hash,state_hash,payload FROM paper_risk_control_history "
                    + "WHERE account_id=? ORDER BY revision LIMIT ?", id.value(), PaperJournalReplay.MAX_ENTRIES + 1);
                 var rows = query.executeQuery()) {
                while (rows.next()) {
                    if (++revision >= PaperJournalReplay.MAX_ENTRIES) throw corrupt();
                    var control = codec.read(rows.getString("payload"), PaperRiskControl.class);
                    if (revision != rows.getLong("revision") || revision != control.revision() || !id.equals(control.accountId())
                            || !previousHash.equals(rows.getString("previous_hash")) || !codec.hash(control).equals(rows.getString("state_hash"))
                            || (previousControl != null && control.updatedAt().isBefore(previousControl.updatedAt()))) throw corrupt();
                    previousHash = rows.getString("state_hash"); previousControl = control;
                }
            }
            if (risk == null ? revision != -1 : revision != risk.revision() || !currentHash.equals(previousHash)
                    || !risk.equals(previousControl)) throw corrupt();
            riskLoaded = true; return Optional.ofNullable(risk);
        }
        @Override public Optional<PaperRiskReceipt> riskReceipt(String key) {
            check();
            try (var query = statement(connection, "SELECT command_hash,receipt_hash,payload FROM paper_risk_receipts WHERE account_id=? AND command_key=?", id.value(), key);
                 var rows = query.executeQuery()) {
                if (!rows.next()) return Optional.empty();
                var receipt = codec.read(rows.getString("payload"), PaperRiskReceipt.class);
                if (!id.equals(receipt.accountId()) || !key.equals(receipt.commandKey())
                        || !receipt.commandHash().equals(rows.getString("command_hash")) || !codec.hash(receipt).equals(rows.getString("receipt_hash"))) throw corrupt();
                verifyRiskReceipt(receipt); return Optional.of(receipt);
            } catch (SQLException | RuntimeException failure) { poisoned = true; throw new IllegalStateException("PAPER_RISK_RECEIPT_STORAGE_FAILURE", failure); }
        }
        private void verifyRiskReceipt(PaperRiskReceipt receipt) {
            if (!id.equals(receipt.accountId()) || receipt.ledgerRevision() > state.account().revision()) throw corrupt();
            if (receipt.approved()) {
                var outcome = receipt.outcome();
                if (outcome.journalSequence() <= 0 || outcome.journalSequence() > entries.size()) throw corrupt();
                var event = entries.get(Math.toIntExact(outcome.journalSequence()) - 1);
                if (!event.command().receiptKey().equals(receipt.request().receiptKey())
                        || !event.command().payloadHash().equals(receipt.request().payloadHash())
                        || !event.afterStateHash().equals(outcome.stateHash()) || outcome.accountRevision() != event.sequence()) throw corrupt();
            }
        }
        @Override public void replaceRiskControl(long expectedRevision, PaperRiskControl replacement) {
            try {
                check(); var current = readRiskControl();
                if (expectedRevision != current.map(PaperRiskControl::revision).orElse(-1L)
                        || replacement.revision() != Math.incrementExact(expectedRevision) || !id.equals(replacement.accountId())
                        || replacement.revision() >= PaperJournalReplay.MAX_ENTRIES
                        || (current.isPresent() && replacement.updatedAt().isBefore(current.orElseThrow().updatedAt()))) throw corrupt();
                String hash = codec.hash(replacement);
                execute(connection, "INSERT INTO paper_risk_control_history(account_id,revision,previous_hash,state_hash,payload) VALUES (?,?,?,?,?::jsonb)",
                        id.value(), replacement.revision(), current.map(codec::hash).orElse(PaperJournalEntry.ROOT), hash, codec.write(replacement));
                if (current.isEmpty()) execute(connection, "INSERT INTO paper_risk_controls(account_id,revision,state_hash,payload) VALUES (?,?,?,?::jsonb)",
                        id.value(), replacement.revision(), hash, codec.write(replacement));
                else if (execute(connection, "UPDATE paper_risk_controls SET revision=?,state_hash=?,payload=?::jsonb WHERE account_id=? AND revision=?",
                        replacement.revision(), hash, codec.write(replacement), id.value(), expectedRevision) != 1) throw corrupt();
                risk = replacement; riskLoaded = true;
            } catch (SQLException | RuntimeException failure) { poisoned = true; throw new IllegalStateException("PAPER_RISK_CONTROL_WRITE_FAILED", failure); }
        }
        @Override public void appendRiskReceipt(PaperRiskReceipt receipt) {
            try {
                check(); verifyRiskReceipt(receipt);
                execute(connection, "INSERT INTO paper_risk_receipts(account_id,command_key,command_hash,receipt_hash,payload) VALUES (?,?,?,?,?::jsonb)",
                        id.value(), receipt.commandKey(), receipt.commandHash(), codec.hash(receipt), codec.write(receipt));
            } catch (SQLException | RuntimeException failure) { poisoned = true; throw new IllegalStateException("PAPER_RISK_RECEIPT_WRITE_FAILED", failure); }
        }
        @Override public Optional<PaperSignalReceipt> signalReceipt(String key) {
            check();
            try(var query=statement(connection,"SELECT signal_id,fingerprint,receipt_hash,payload FROM paper_signal_receipts WHERE account_id=? AND command_key=?",id.value(),key);
                var rows=query.executeQuery()){
                if(!rows.next())return Optional.empty();
                var receipt=codec.read(rows.getString("payload"),PaperSignalReceipt.class);
                if(!id.equals(receipt.accountId())||!key.equals(receipt.key())||!receipt.signalId().toString().equals(rows.getString("signal_id"))
                        ||!receipt.fingerprint().equals(rows.getString("fingerprint"))||!codec.hash(receipt).equals(rows.getString("receipt_hash")))throw corrupt();
                verifySignalReceipt(receipt);return Optional.of(receipt);
            }catch(SQLException|RuntimeException failure){poisoned=true;throw new IllegalStateException("PAPER_SIGNAL_RECEIPT_STORAGE_FAILURE",failure);}
        }
        private void verifySignalReceipt(PaperSignalReceipt receipt){
            if(!id.equals(receipt.accountId()))throw corrupt();
            if(receipt.admission()!=null){
                var original=riskReceipt(receipt.admission().commandKey()).orElseThrow(PostgresPaperLedgerRepository::corrupt);
                if(!original.equals(receipt.admission()))throw corrupt();
            }
        }
        @Override public List<PaperSignalReceipt> signalReceipts(){
            check();var keys=new ArrayList<String>();
            try(var query=statement(connection,"SELECT command_key FROM paper_signal_receipts WHERE account_id=? ORDER BY command_key LIMIT ?",id.value(),PaperJournalReplay.MAX_ENTRIES+1);
                var rows=query.executeQuery()){
                while(rows.next()){
                    if(keys.size()>=PaperJournalReplay.MAX_ENTRIES)throw corrupt();keys.add(rows.getString("command_key"));
                }
                var receipts=new ArrayList<PaperSignalReceipt>();
                for(var key:keys)receipts.add(signalReceipt(key).orElseThrow(PostgresPaperLedgerRepository::corrupt));
                return List.copyOf(receipts);
            }catch(SQLException|RuntimeException failure){poisoned=true;throw new IllegalStateException("PAPER_SIGNAL_RECEIPT_LIST_FAILURE",failure);}
        }
        @Override public void appendSignalReceipt(PaperSignalReceipt receipt){
            try{
                check();verifySignalReceipt(receipt);
                execute(connection,"INSERT INTO paper_signal_receipts(account_id,signal_id,command_key,fingerprint,receipt_hash,payload) VALUES (?,?,?,?,?,?::jsonb)",
                        id.value(),receipt.signalId(),receipt.key(),receipt.fingerprint(),codec.hash(receipt),codec.write(receipt));
            }catch(SQLException|RuntimeException failure){poisoned=true;throw new IllegalStateException("PAPER_SIGNAL_RECEIPT_WRITE_FAILED",failure);}
        }
        @Override public Optional<PaperSessionClose> sessionClose(java.time.LocalDate day){
            check();
            try(var query=statement(connection,"SELECT proof_revision,ledger_revision,ledger_state_hash,proof_hash,payload FROM paper_session_close_proofs WHERE account_id=? AND session_day=? ORDER BY proof_revision DESC LIMIT 1",id.value(),day);
                var rows=query.executeQuery()){
                if(!rows.next())return Optional.empty();
                var proof=codec.read(rows.getString("payload"),PaperSessionClose.class);
                if(!id.equals(proof.accountId())||!day.equals(proof.sessionDay())||proof.proofRevision()!=rows.getLong("proof_revision")||proof.ledgerRevision()!=rows.getLong("ledger_revision")
                        ||!proof.ledgerStateHash().equals(rows.getString("ledger_state_hash"))||!codec.hash(proof).equals(rows.getString("proof_hash")))throw corrupt();
                return Optional.of(proof);
            }catch(SQLException|RuntimeException failure){poisoned=true;throw new IllegalStateException("PAPER_SESSION_CLOSE_STORAGE_FAILURE",failure);}
        }
        @Override public void appendSessionClose(PaperSessionClose proof){
            try{
                check();
                if(!id.equals(proof.accountId())||proof.ledgerRevision()!=state.account().revision()
                        ||!proof.ledgerStateHash().equals(PaperLedgerFingerprint.of(state))||!state.reservations().isEmpty()
                        ||state.positions().values().stream().anyMatch(position->position.quantity()!=0))throw corrupt();
                var previous=sessionClose(proof.sessionDay());
                if(proof.proofRevision()!=previous.map(value->Math.incrementExact(value.proofRevision())).orElse(0L))throw corrupt();
                execute(connection,"INSERT INTO paper_session_close_proofs(account_id,session_day,proof_revision,ledger_revision,ledger_state_hash,proof_hash,payload) VALUES (?,?,?,?,?,?,?::jsonb)",
                        id.value(),proof.sessionDay(),proof.proofRevision(),proof.ledgerRevision(),proof.ledgerStateHash(),codec.hash(proof),codec.write(proof));
            }catch(SQLException|RuntimeException failure){poisoned=true;throw new IllegalStateException("PAPER_SESSION_CLOSE_WRITE_FAILED",failure);}
        }
        @Override public void replace(long expectedRevision, PaperLedger replacement) {
            check(); throw new UnsupportedOperationException("Atomic paper journal required");
        }
        @Override public void replaceWithEvent(long expectedRevision, PaperLedger replacement, PaperJournalEntry event) {
            try { doReplace(expectedRevision, replacement, event); }
            catch (RuntimeException | Error failure) { poisoned = true; throw failure; }
        }
        private void doReplace(long expectedRevision, PaperLedger replacement, PaperJournalEntry event) {
            check(); Objects.requireNonNull(replacement); Objects.requireNonNull(event);
            if (!id.equals(replacement.account().id()) || expectedRevision != state.account().revision()
                    || replacement.account().revision() != Math.incrementExact(expectedRevision)) throw corrupt();
            var next = new ArrayList<>(entries); next.add(event);
            PaperJournalReplay.reconcile(genesis, next, replacement);
            // Immutable evidence must never disappear or change even if a caller bypasses the service.
            state.fills().forEach((key, value) -> { if (!value.equals(replacement.fills().get(key))) throw corrupt(); });
            state.receipts().forEach((key, value) -> { if (!value.equals(replacement.receipts().get(key))) throw corrupt(); });
            try {
                execute(connection, "INSERT INTO paper_ledger_journal(account_id,sequence,previous_hash,event_hash,operation,command_key,payload) "
                        + "VALUES (?,?,?,?,?,?,?::jsonb)", id.value(), event.sequence(), event.previousHash(), event.hash(),
                        event.command().operation().name(), event.command().idempotencyKey(), codec.event(event));
                var account = replacement.account();
                if (execute(connection, "UPDATE paper_ledger_accounts SET cash=?,reserved_cash=?,realized_net_pnl=?,revision=?,state_hash=? "
                        + "WHERE account_id=? AND revision=?", account.cash(), account.reservedCash(), account.realizedNetPnl(),
                        account.revision(), PaperLedgerFingerprint.of(replacement), id.value(), expectedRevision) != 1) throw corrupt();
                for (var order : replacement.orders().values())
                    execute(connection, "INSERT INTO paper_ledger_orders(account_id,order_id,payload) VALUES (?,?,?::jsonb) "
                            + "ON CONFLICT(account_id,order_id) DO UPDATE SET payload=EXCLUDED.payload", id.value(), order.id().value(), codec.write(order));
                execute(connection, "DELETE FROM paper_ledger_reservations WHERE account_id=?", id.value());
                for (var value : replacement.reservations().values())
                    execute(connection, "INSERT INTO paper_ledger_reservations(account_id,order_id,payload) VALUES (?,?,?::jsonb)",
                            id.value(), value.orderId().value(), codec.write(value));
                execute(connection, "DELETE FROM paper_ledger_positions WHERE account_id=?", id.value());
                for (var value : replacement.positions().values())
                    execute(connection, "INSERT INTO paper_ledger_positions(account_id,instrument_id,payload) VALUES (?,?,?::jsonb)",
                            id.value(), value.instrumentId().value(), codec.write(value));
                for (var value : replacement.fills().values()) if (!state.fills().containsKey(value.id()))
                    execute(connection, "INSERT INTO paper_ledger_fills(account_id,fill_id,order_id,source_event_key,payload) VALUES (?,?,?,?,?::jsonb)",
                            id.value(), value.id(), value.orderId().value(), value.sourceEventKey(), codec.write(value));
                for (var value : replacement.receipts().values()) if (!state.receipts().containsKey(value.key()))
                    execute(connection, "INSERT INTO paper_ledger_receipts(account_id,operation,command_key,payload) VALUES (?,?,?,?::jsonb)",
                            id.value(), value.key().operation().name(), value.key().value(), codec.write(value));
                state = replacement; entries.add(event);
            } catch (SQLException failure) { throw new IllegalStateException("PAPER_DATABASE_WRITE_FAILED", failure); }
        }
    }
    private static <K,V> Map<K,V> index(Collection<V> values, Function<V,K> key) {
        var result = new HashMap<K,V>();
        for (var value : values) if (result.put(key.apply(value), value) != null) throw corrupt();
        return result;
    }
    private static PreparedStatement statement(Connection connection, String sql, Object... parameters) throws SQLException {
        var query = connection.prepareStatement(sql);
        try {
            query.setQueryTimeout(30);
            for (int i = 0; i < parameters.length; i++) query.setObject(i + 1, parameters[i]);
            return query;
        } catch (SQLException failure) { query.close(); throw failure; }
    }
    private static int execute(Connection connection, String sql, Object... parameters) throws SQLException {
        try (var query = statement(connection, sql, parameters)) { return query.executeUpdate(); }
    }
    private static IllegalStateException corrupt() { return new IllegalStateException("PAPER_RECONCILIATION_REQUIRED"); }
}
