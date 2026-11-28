package com.kitehybrid.platform.paper.infrastructure;

import com.kitehybrid.platform.paper.application.*;
import com.kitehybrid.platform.paper.domain.*;
import com.kitehybrid.platform.order.domain.command.OrderSide;
import com.kitehybrid.platform.shared.domain.Identifiers.*;
import java.math.BigDecimal;
import java.sql.*;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Inert JDBC lifecycle contracts; does not claim PostgreSQL durability or SQL execution validation. */
class PostgresPaperLedgerRepositoryTest {
    private static final PaperAccount.Id ID = new PaperAccount.Id(UUID.randomUUID());
    private static final Instant AT = Instant.parse("2026-01-05T05:00:00.123456789Z");
    private static final PaperJournalCommand.SyntheticContext CONTEXT = new PaperJournalCommand.SyntheticContext("repository-test");

    @Test void codecRoundTripsAllCommandsWithExactDecimalsAndNanoseconds() {
        var codec = new PaperPersistenceCodec();
        var order = new PaperOrder(ID, new OrderId(UUID.randomUUID()), new InstrumentId(UUID.randomUUID()),
                OrderSide.BUY, 3, AT, PaperOrder.State.RECORDED);
        var fill = new PaperFill(UUID.randomUUID(), ID, order.id(), order.instrumentId(), OrderSide.BUY, 3,
                new BigDecimal("12.123456789012345678"), new BigDecimal("0.000000000000000001"), "event", "model.v1", AT);
        var commands = List.<PaperJournalCommand>of(new PaperJournalCommand.Reserve(CONTEXT, "reserve", order, new BigDecimal("40")),
                new PaperJournalCommand.Fill(CONTEXT, "fill", fill), new PaperJournalCommand.Cancel(CONTEXT, "cancel", ID, order.id(), AT));
        for (var command : commands) {
            var event = PaperJournalEntry.create(1, PaperJournalEntry.ROOT, "a".repeat(64), "b".repeat(64), command, AT);
            assertEquals(event, codec.event(codec.event(event)));
        }
        assertEquals(fill, codec.read(codec.write(fill), PaperFill.class));
    }
    @Test void codecRejectsUnknownStorageVersionAndAlteredJournal() {
        var codec = new PaperPersistenceCodec();
        var command = new PaperJournalCommand.Cancel(CONTEXT, "cancel", ID, new OrderId(UUID.randomUUID()), AT);
        var event = PaperJournalEntry.create(1, PaperJournalEntry.ROOT, "a".repeat(64), "b".repeat(64), command, AT);
        assertThrows(IllegalStateException.class, () -> codec.event(codec.event(event).replace("PaperStorage.v1", "PaperStorage.v2")));
        assertThrows(IllegalStateException.class, () -> codec.event(codec.event(event).replace(event.hash(), "c".repeat(64))));
    }
    @Test void accountLockSpansCallbackAndCommitAndCannotEscape() throws Exception {
        var jdbc = new Jdbc();
        var escaped = new AtomicReference<PaperLedgerRepository.LockedAccount>();
        var result = jdbc.repository.inAccountTransaction(ID, locked -> {
            escaped.set(locked); assertEquals(0, locked.snapshot().account().revision());
            assertDoesNotThrow(() -> verify(jdbc.connection, never()).commit()); return "committed";
        });
        assertEquals("committed", result);
        var ordered = inOrder(jdbc.connection);
        ordered.verify(jdbc.connection).setAutoCommit(false);
        ordered.verify(jdbc.connection).prepareStatement(contains("FOR UPDATE"));
        ordered.verify(jdbc.connection).commit(); ordered.verify(jdbc.connection).close();
        assertThrows(IllegalStateException.class, () -> escaped.get().snapshot());
        verify(jdbc.connection, never()).rollback();
    }
    @Test void callbackFailureRollsBackWithoutCommit() throws Exception {
        var jdbc = new Jdbc();
        assertThrows(IllegalArgumentException.class, () -> jdbc.repository.inAccountTransaction(ID, locked -> {
            throw new IllegalArgumentException("synthetic failure");
        }));
        verify(jdbc.connection).rollback(); verify(jdbc.connection, never()).commit();
    }
    @Test void commitFailureDoesNotAcknowledgeAndAttemptsRollback() throws Exception {
        var jdbc = new Jdbc(); doThrow(new SQLException("synthetic commit failure")).when(jdbc.connection).commit();
        assertThrows(IllegalStateException.class, () -> jdbc.repository.inAccountTransaction(ID, locked -> "unacknowledged"));
        verify(jdbc.connection).rollback();
    }
    @Test void missingAccountFailsClosedAndRollsBack() throws Exception {
        var jdbc = new Jdbc(); jdbc.missing = true;
        assertThrows(IllegalStateException.class, () -> jdbc.repository.inAccountTransaction(ID, locked -> fail("must not enter")));
        verify(jdbc.connection).rollback(); verify(jdbc.connection, never()).commit();
    }
    @Test void corruptProjectionHashFailsBeforeCallback() throws Exception {
        var jdbc = new Jdbc(); jdbc.corruptHash = true;
        assertThrows(IllegalStateException.class, () -> jdbc.repository.inAccountTransaction(ID, locked -> fail("must not enter")));
        verify(jdbc.connection).rollback();
    }
    @Test void ambientTransactionIsRejectedBeforeAnyStatement() throws Exception {
        var jdbc = new Jdbc(); when(jdbc.connection.getAutoCommit()).thenReturn(false);
        assertThrows(IllegalStateException.class, () -> jdbc.repository.inAccountTransaction(ID, locked -> null));
        verify(jdbc.connection, never()).prepareStatement(anyString()); verify(jdbc.connection, never()).commit();
    }
    @Test void journalInsertFailureRollsBackAndNeverWritesProjections() throws Exception {
        var jdbc = new Jdbc(); jdbc.failJournalInsert = true;
        var service = new PaperTransactionService(jdbc.repository, java.time.Clock.fixed(AT, java.time.ZoneOffset.UTC));
        var order = new PaperOrder(ID, new OrderId(UUID.randomUUID()), new InstrumentId(UUID.randomUUID()),
                OrderSide.BUY, 1, AT, PaperOrder.State.RECORDED);
        assertThrows(IllegalStateException.class, () -> service.reserve(CONTEXT, "reserve", order, BigDecimal.TEN));
        verify(jdbc.connection).rollback(); verify(jdbc.connection, never()).commit();
        verify(jdbc.connection, never()).prepareStatement(startsWith("UPDATE paper_ledger_accounts"));
    }
    @Test void reservationStagesJournalRevisionAndAllChangedProjectionsBeforeCommit() throws Exception {
        var jdbc = new Jdbc();
        var service = new PaperTransactionService(jdbc.repository, java.time.Clock.fixed(AT, java.time.ZoneOffset.UTC));
        var order = new PaperOrder(ID, new OrderId(UUID.randomUUID()), new InstrumentId(UUID.randomUUID()),
                OrderSide.BUY, 1, AT, PaperOrder.State.RECORDED);
        var outcome = service.reserve(CONTEXT, "reserve", order, BigDecimal.TEN);
        assertEquals(1, outcome.journalSequence()); assertEquals(1, outcome.accountRevision());
        var ordered = inOrder(jdbc.connection);
        ordered.verify(jdbc.connection).prepareStatement(startsWith("INSERT INTO paper_ledger_journal"));
        ordered.verify(jdbc.connection).prepareStatement(startsWith("UPDATE paper_ledger_accounts"));
        ordered.verify(jdbc.connection).prepareStatement(startsWith("INSERT INTO paper_ledger_orders"));
        ordered.verify(jdbc.connection).prepareStatement(startsWith("INSERT INTO paper_ledger_reservations"));
        ordered.verify(jdbc.connection).prepareStatement(startsWith("INSERT INTO paper_ledger_receipts"));
        ordered.verify(jdbc.connection).commit(); verify(jdbc.connection, never()).rollback();
    }
    @Test void restoreRejectsForeignAccountAndIdentityKeys() {
        var account = PaperAccount.funded(ID, BigDecimal.TEN);
        var other = new PaperAccount.Id(UUID.randomUUID());
        var order = new PaperOrder(other, new OrderId(UUID.randomUUID()), new InstrumentId(UUID.randomUUID()),
                OrderSide.BUY, 1, AT, PaperOrder.State.RECORDED);
        assertThrows(IllegalArgumentException.class, () -> PaperLedger.restore(account, Map.of(order.id(), order),
                Map.of(), Map.of(), Map.of(), Map.of()));
        var position = PaperPosition.empty(ID, order.instrumentId());
        assertThrows(IllegalArgumentException.class, () -> PaperLedger.restore(account, Map.of(), Map.of(),
                Map.of(new InstrumentId(UUID.randomUUID()), position), Map.of(), Map.of()));
    }
    @Test void caughtMutationFailureStillPoisonsWholeTransaction() throws Exception {
        var jdbc = new Jdbc(); jdbc.failJournalInsert = true;
        assertThrows(IllegalStateException.class, () -> jdbc.repository.inAccountTransaction(ID, locked -> {
            var order = new PaperOrder(ID, new OrderId(UUID.randomUUID()), new InstrumentId(UUID.randomUUID()),
                    OrderSide.BUY, 1, AT, PaperOrder.State.RECORDED);
            var command = new PaperJournalCommand.Reserve(CONTEXT, "reserve", order, BigDecimal.TEN);
            var before = locked.snapshot(); var after = command.apply(before);
            var event = PaperJournalEntry.create(1, PaperJournalEntry.ROOT, PaperLedgerFingerprint.of(before),
                    PaperLedgerFingerprint.of(after), command, AT);
            assertThrows(IllegalStateException.class, () -> locked.replaceWithEvent(0, after, event));
            return "must not acknowledge";
        }));
        verify(jdbc.connection).rollback(); verify(jdbc.connection, never()).commit();
    }
    private static final class Jdbc {
        final Connection connection = mock(Connection.class);
        final PostgresPaperLedgerRepository repository;
        boolean missing, corruptHash, failJournalInsert;
        Jdbc() throws Exception {
            var source = mock(DataSource.class); when(source.getConnection()).thenReturn(connection);
            when(connection.getAutoCommit()).thenReturn(true);
            when(connection.prepareStatement(anyString())).thenAnswer(invocation -> {
                String sql = invocation.getArgument(0); var query = mock(PreparedStatement.class);
                when(query.executeUpdate()).thenAnswer(ignored -> {
                    if (failJournalInsert && sql.startsWith("INSERT INTO paper_ledger_journal")) throw new SQLException("injected failure");
                    return 1;
                });
                var rows = mock(ResultSet.class);
                if (sql.contains("FROM paper_ledger_accounts")) {
                    when(rows.next()).thenAnswer(new org.mockito.stubbing.Answer<Boolean>() {
                        boolean consumed;
                        public Boolean answer(org.mockito.invocation.InvocationOnMock ignored) {
                            if (consumed || missing) return false; consumed = true; return true;
                        }
                    });
                    when(rows.getBigDecimal("contributed_capital")).thenReturn(new BigDecimal("1000"));
                    when(rows.getBigDecimal("cash")).thenReturn(new BigDecimal("1000"));
                    when(rows.getBigDecimal("reserved_cash")).thenReturn(BigDecimal.ZERO);
                    when(rows.getBigDecimal("realized_net_pnl")).thenReturn(BigDecimal.ZERO);
                    when(rows.getString("scope")).thenReturn("SYNTHETIC_ONLY"); when(rows.getString("currency")).thenReturn("INR");
                    when(rows.getString("state_hash")).thenAnswer(ignored -> corruptHash ? "0".repeat(64)
                            : PaperLedgerFingerprint.of(PaperLedger.funded(ID, new BigDecimal("1000"))));
                }
                when(query.executeQuery()).thenReturn(rows); return query;
            });
            repository = new PostgresPaperLedgerRepository(source);
        }
    }
}
