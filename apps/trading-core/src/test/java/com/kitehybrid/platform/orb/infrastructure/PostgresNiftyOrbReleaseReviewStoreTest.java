package com.kitehybrid.platform.orb.infrastructure;

import com.fasterxml.jackson.databind.json.JsonMapper;
import com.kitehybrid.platform.instrument.domain.BrokerInstrumentId;
import com.kitehybrid.platform.instrument.domain.Instrument;
import com.kitehybrid.platform.instrument.domain.InstrumentType;
import com.kitehybrid.platform.orb.application.NiftyOrbReleaseAuthorization.Request;
import com.kitehybrid.platform.orb.application.NiftyOrbReleaseEvidence;
import com.kitehybrid.platform.orb.application.NiftyOrbReleaseEvidence.Attestation;
import com.kitehybrid.platform.orb.application.NiftyOrbReleaseEvidence.Requirement;
import com.kitehybrid.platform.orb.application.NiftyOrbReleaseEvidence.Review;
import com.kitehybrid.platform.orb.domain.NiftyOrbEntryRisk.Scope;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

import static com.kitehybrid.platform.orb.infrastructure.PostgresNiftyOrbReleaseReviewStore.Mutation.APPLIED;
import static com.kitehybrid.platform.orb.infrastructure.PostgresNiftyOrbReleaseReviewStore.Mutation.DENIED;
import static com.kitehybrid.platform.orb.infrastructure.PostgresNiftyOrbReleaseReviewStore.Mutation.REPLAY;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class PostgresNiftyOrbReleaseReviewStoreTest {
    private static final Instant NOW = Instant.parse("2026-12-28T04:05:00.123456789Z");
    private static final Instant FIRST_EXPIRY = NOW.plusSeconds(5);
    private static final LocalDate DAY = LocalDate.of(2026, 12, 28);
    private static final Scope SCOPE = new Scope("mock-orb-review", new UUID(0, 23), DAY);
    private static final Instrument CONTRACT = contract("42", "0.05", 65);
    private static final Request EXACT = new Request(SCOPE, CONTRACT);

    @Test
    void migrationIsIsolatedAndPermitsOnlyTheFirstWithdrawal() throws Exception {
        var name = "V31__nifty_orb_release_reviews.sql";
        var resources = getClass().getClassLoader();
        assertNull(resources.getResource("db/migration/" + name));
        try (var migration = resources.getResourceAsStream("db/nifty-orb-release/" + name)) {
            assertNotNull(migration);
            var sql = normalized(new String(migration.readAllBytes(), StandardCharsets.UTF_8));
            assertTrue(sql.contains("primary key (account_id, session_id, trading_date, instrument_id, revision)"));
            assertTrue(sql.contains("payload jsonb not null"));
            assertTrue(sql.contains("withdrawn_second bigint, withdrawn_nano integer"));
            assertTrue(sql.contains("row(withdrawn_second, withdrawn_nano) >= row(published_second, published_nano)"));
            assertTrue(sql.contains("old.withdrawn_second is not null or old.withdrawn_nano is not null"));
            assertTrue(sql.contains("is distinct from row(old.account_id, old.session_id, old.trading_date, old.instrument_id, old.revision, old.payload, old.published_second, old.published_nano)"));
            assertTrue(sql.contains("before insert or update or delete on trading.nifty_orb_release_reviews"));
            assertTrue(sql.contains("before truncate on trading.nifty_orb_release_reviews"));
            assertTrue(sql.contains("revoke all on table trading.nifty_orb_release_reviews from public"));
        }
    }

    @Test
    void publishesOnceAndAnIndependentStoreReadsTheExactReview() throws Exception {
        var jdbc = new Jdbc();
        var expected = review(EXACT, 1, NOW, true);

        var payload = jdbc.publish(expected);
        var encoded = JsonMapper.builder().build().readTree(payload);
        assertEquals(1, encoded.path("version").intValue());
        assertEquals(SCOPE.accountId(), encoded.at("/request/scope/accountId").textValue());
        assertEquals(CONTRACT.id().value().toString(), encoded.at("/request/contract/id/value").textValue());
        assertEquals(CONTRACT.lotSize(), encoded.at("/request/contract/lotSize").intValue());
        assertEquals(4, encoded.path("attestations").size());
        verifyKey(jdbc.insert, EXACT, 1);
        verify(jdbc.insert).setLong(5, 1L);
        verify(jdbc.insert).setLong(7, NOW.getEpochSecond());
        verify(jdbc.insert).setInt(8, NOW.getNano());
        var execution = inOrder(jdbc.connection, jdbc.lock, jdbc.head, jdbc.insert);
        execution.verify(jdbc.connection).setTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED);
        execution.verify(jdbc.connection).setAutoCommit(false);
        execution.verify(jdbc.lock).executeQuery();
        execution.verify(jdbc.head).executeQuery();
        execution.verify(jdbc.insert).executeUpdate();
        execution.verify(jdbc.connection).commit();

        jdbc.head(expected, payload);
        assertEquals(REPLAY, jdbc.store.publish(EXACT, expected));
        verify(jdbc.insert).executeUpdate();
        verify(jdbc.connection).rollback();
        jdbc.head(expected, payload);
        assertEquals(Optional.of(expected), jdbc.restarted().findCurrent(EXACT));
        verifyKey(jdbc.head, EXACT, 1, 3);
        verify(jdbc.connection).commit();
    }

    @Test
    void foreignAccountAndMismatchedReviewCannotBorrowAConnection() throws SQLException {
        var jdbc = new Jdbc();
        var foreign = new Request(new Scope("mock-other-account", SCOPE.sessionId(), DAY), CONTRACT);
        var foreignReview = review(foreign, 1, NOW, true);
        assertEquals(Optional.empty(), jdbc.store.findCurrent(foreign));
        assertEquals(DENIED, jdbc.store.publish(foreign, foreignReview));
        assertEquals(DENIED, jdbc.store.withdraw(foreign, foreignReview));
        assertEquals(DENIED, jdbc.store.publish(EXACT, foreignReview));
        assertEquals(DENIED, jdbc.store.withdraw(EXACT, foreignReview));
        verifyNoInteractions(jdbc.source);
    }

    @Test
    void sameInstrumentIdWithChangedTermsCannotReadOrWithdrawAnEarlierReview() throws SQLException {
        var jdbc = new Jdbc();
        var original = review(EXACT, 1, NOW, true);
        var payload = jdbc.publish(original);
        var changed = new Request(SCOPE, contract("43", "0.10", 130));
        assertEquals(EXACT.contract().id(), changed.contract().id());

        jdbc.head(original, payload);
        assertEquals(Optional.empty(), jdbc.store.findCurrent(changed));
        jdbc.head(original, payload);
        assertEquals(DENIED, jdbc.store.withdraw(changed, review(changed, 1, NOW, true)));
        verifyNoInteractions(jdbc.exact, jdbc.withdraw);
        verify(jdbc.connection).commit();
    }

    @Test
    void expiresAtFirstAttestationWithoutFallingBackToOlderEvidence() throws SQLException {
        var jdbc = new Jdbc();
        var current = review(EXACT, 1, NOW, true);
        var payload = jdbc.publish(current);
        var authority = new NiftyOrbReleaseEvidence(jdbc.restarted(), jdbc.clock);

        jdbc.clock.now = FIRST_EXPIRY.minusNanos(1);
        jdbc.head(current, payload);
        assertTrue(authority.current(EXACT).isPresent());
        jdbc.clock.now = FIRST_EXPIRY;
        jdbc.head(current, payload);
        assertTrue(authority.current(EXACT).isEmpty());
        jdbc.head(current, payload);
        assertEquals(Optional.of(current), jdbc.store.findCurrent(EXACT));
        verify(jdbc.connection, times(4)).prepareStatement(argThat(sql -> normalized(sql).contains("order by revision desc")
                && normalized(sql).contains("limit 1") && !normalized(sql).contains("withdrawn_second is null")));
        verifyNoInteractions(jdbc.exact);
    }

    @Test
    void evidenceExpiryDuringInsertRollsBackInsteadOfCommitting() throws SQLException {
        var jdbc = new Jdbc();
        var current = review(EXACT, 1, NOW, true);
        when(jdbc.insert.executeUpdate()).thenAnswer(invocation -> {
            jdbc.clock.now = FIRST_EXPIRY;
            return 1;
        });

        assertEquals(DENIED, jdbc.store.publish(EXACT, current));
        var execution = inOrder(jdbc.insert, jdbc.connection);
        execution.verify(jdbc.insert).executeUpdate();
        execution.verify(jdbc.connection).rollback();
        verify(jdbc.connection, never()).commit();
    }

    @Test
    void withdrawsExactCommittedRevisionOnceAndReplayCannotRestoreIt() throws SQLException {
        var jdbc = new Jdbc();
        var active = review(EXACT, 1, NOW, true);
        var payload = jdbc.publish(active);
        var withdrewAt = NOW.plusNanos(3);
        jdbc.clock.now = withdrewAt;
        jdbc.head(active, payload);

        assertEquals(APPLIED, jdbc.store.withdraw(EXACT, active));
        verify(jdbc.withdraw).setLong(1, withdrewAt.getEpochSecond());
        verify(jdbc.withdraw).setInt(2, withdrewAt.getNano());
        verifyKey(jdbc.withdraw, EXACT, 3);
        verify(jdbc.withdraw).setLong(7, 1L);
        verify(jdbc.withdraw).setString(8, payload);
        verify(jdbc.connection).prepareStatement(argThat(sql -> {
            var statement = normalized(sql);
            return statement.startsWith("update ") && statement.contains("revision = ?")
                    && statement.contains("payload =") && statement.contains("withdrawn_second is null")
                    && statement.contains("withdrawn_nano is null");
        }));

        var withdrawn = new Review(EXACT, 1, active.publishedAt(), Optional.of(withdrewAt), active.attestations());
        jdbc.head(withdrawn, payload);
        assertEquals(REPLAY, jdbc.store.withdraw(EXACT, active));
        jdbc.head(withdrawn, payload);
        assertEquals(DENIED, jdbc.store.publish(EXACT, active));
        jdbc.head(withdrawn, payload);
        assertTrue(new NiftyOrbReleaseEvidence(jdbc.restarted(), jdbc.clock).current(EXACT).isEmpty());
        verify(jdbc.withdraw).executeUpdate();
        verify(jdbc.insert).executeUpdate();
        verify(jdbc.connection, times(2)).commit();
        verify(jdbc.connection, times(2)).rollback();
    }

    @Test
    void replacementCanRecordHeldPrerequisiteAndAnOlderRevisionCannotWithdrawIt() throws SQLException {
        var jdbc = new Jdbc();
        var active = review(EXACT, 1, NOW, true);
        var activePayload = jdbc.publish(active);
        jdbc.clock.now = NOW.plusNanos(1);
        var held = review(EXACT, 2, jdbc.clock.now, false);
        jdbc.head(active, activePayload);

        assertEquals(APPLIED, jdbc.store.publish(EXACT, held));
        var payloads = ArgumentCaptor.forClass(String.class);
        verify(jdbc.insert, times(2)).setString(eq(6), payloads.capture());
        var heldPayload = payloads.getAllValues().getLast();
        jdbc.head(held, heldPayload);
        assertTrue(new NiftyOrbReleaseEvidence(jdbc.restarted(), jdbc.clock).current(EXACT).isEmpty());
        jdbc.head(held, heldPayload);
        jdbc.row(jdbc.exactRow, active, activePayload);
        assertEquals(DENIED, jdbc.store.withdraw(EXACT, active));
        verifyNoInteractions(jdbc.withdraw);
        verify(jdbc.connection, times(2)).commit();
    }

    @Test
    void successorAfterWithdrawalRequiresFreshAttestationsAndConsecutiveRevision() throws SQLException {
        var jdbc = new Jdbc();
        var first = review(EXACT, 1, NOW, true);
        var payload = jdbc.publish(first);
        var withdrewAt = NOW.plusNanos(1);
        var withdrawn = new Review(EXACT, 1, NOW, Optional.of(withdrewAt), first.attestations());
        jdbc.clock.now = withdrewAt.plusNanos(1);
        jdbc.head(withdrawn, payload);
        assertEquals(DENIED, jdbc.store.publish(EXACT,
                new Review(EXACT, 2, jdbc.clock.now, Optional.empty(), first.attestations())));

        jdbc.head(withdrawn, payload);
        assertEquals(DENIED, jdbc.store.publish(EXACT, review(EXACT, 3, jdbc.clock.now, true)));
        jdbc.head(withdrawn, payload);
        assertEquals(APPLIED, jdbc.store.publish(EXACT, review(EXACT, 2, jdbc.clock.now, true)));
        verify(jdbc.insert, times(2)).executeUpdate();
        verify(jdbc.connection, times(2)).commit();
    }

    @Test
    void failedWithdrawalCommitRollsBackAndReportsUnavailability() throws SQLException {
        var jdbc = new Jdbc();
        var active = review(EXACT, 1, NOW, true);
        var payload = jdbc.publish(active);
        jdbc.head(active, payload);
        var failureText = "synthetic driver detail";
        doThrow(new SQLException(failureText)).when(jdbc.connection).commit();

        var failure = assertThrows(IllegalStateException.class, () -> jdbc.store.withdraw(EXACT, active));
        assertFalse(failure.toString().contains(failureText));
        verify(jdbc.withdraw).executeUpdate();
        verify(jdbc.connection).rollback();
    }

    @Test
    void busyScopeRollsBackWithoutReadingOrMutatingReviewRows() throws SQLException {
        var jdbc = new Jdbc();
        when(jdbc.lockRow.getObject(1, Boolean.class)).thenReturn(false);
        assertEquals(DENIED, jdbc.store.publish(EXACT, review(EXACT, 1, NOW, true)));
        verifyNoInteractions(jdbc.head, jdbc.insert, jdbc.withdraw);
        verify(jdbc.connection).rollback();
        verify(jdbc.connection, never()).commit();
    }

    @Test
    void mismatchedStoredScopeAndHalfWrittenWithdrawalFailClosed() throws SQLException {
        var jdbc = new Jdbc();
        var active = review(EXACT, 1, NOW, true);
        var payload = jdbc.publish(active);
        var authority = new NiftyOrbReleaseEvidence(jdbc.restarted(), jdbc.clock);
        jdbc.head(active, payload);
        when(jdbc.headRow.getObject("session_id", UUID.class)).thenReturn(new UUID(0, 24));
        assertTrue(authority.current(EXACT).isEmpty());

        jdbc.head(active, payload);
        when(jdbc.headRow.getObject("withdrawn_second", Long.class)).thenReturn(NOW.getEpochSecond());
        assertTrue(authority.current(EXACT).isEmpty());
        verifyNoInteractions(jdbc.exact);
    }

    private static Instrument contract(String brokerToken, String tick, int lotSize) {
        return Instrument.create(new BrokerInstrumentId("ZERODHA", brokerToken),
                "NIFTY26DEC24350CE", "NFO", "OPTIONS", InstrumentType.CALL_OPTION, Optional.of(DAY.plusDays(1)),
                Optional.of(new BigDecimal("24350")), new BigDecimal(tick), lotSize);
    }

    private static Review review(Request request, long revision, Instant publishedAt, boolean staticIpVerified) {
        var attestations = Arrays.stream(Requirement.values()).map(requirement -> new Attestation(requirement,
                request, publishedAt, requirement == Requirement.STATIC_IP ? FIRST_EXPIRY : NOW.plusSeconds(30),
                requirement != Requirement.STATIC_IP || staticIpVerified)).toList();
        return new Review(request, revision, publishedAt, Optional.empty(), attestations);
    }

    private static void verifyKey(PreparedStatement statement, Request request, int start) throws SQLException {
        verifyKey(statement, request, start, 1);
    }

    private static void verifyKey(PreparedStatement statement, Request request, int start, int times) throws SQLException {
        verify(statement, times(times)).setString(start, request.scope().accountId());
        verify(statement, times(times)).setObject(start + 1, request.scope().sessionId());
        verify(statement, times(times)).setObject(start + 2, request.scope().tradingDay());
        verify(statement, times(times)).setObject(start + 3, request.contract().id().value());
    }

    private static String normalized(String sql) {
        return sql == null ? "" : sql.strip().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
    }

    private static final class MutableClock extends Clock {
        private Instant now = NOW;

        @Override public Instant instant() { return now; }
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return Clock.fixed(now, zone); }
    }

    private static final class Jdbc {
        private final MutableClock clock = new MutableClock();
        private final DataSource source = mock(DataSource.class);
        private final Connection connection = mock(Connection.class);
        private final PreparedStatement lock = mock(PreparedStatement.class);
        private final PreparedStatement head = mock(PreparedStatement.class);
        private final PreparedStatement exact = mock(PreparedStatement.class);
        private final PreparedStatement insert = mock(PreparedStatement.class);
        private final PreparedStatement withdraw = mock(PreparedStatement.class);
        private final ResultSet lockRow = mock(ResultSet.class);
        private final ResultSet headRow = mock(ResultSet.class);
        private final ResultSet exactRow = mock(ResultSet.class);
        private final PostgresNiftyOrbReleaseReviewStore store = restarted();

        private Jdbc() throws SQLException {
            when(source.getConnection()).thenReturn(connection);
            when(connection.getAutoCommit()).thenReturn(true);
            when(connection.prepareStatement(argThat(sql -> normalized(sql).contains("pg_try_advisory_xact_lock"))))
                    .thenReturn(lock);
            when(connection.prepareStatement(argThat(sql -> normalized(sql).contains("order by revision desc"))))
                    .thenReturn(head);
            when(connection.prepareStatement(argThat(sql -> normalized(sql).startsWith("select ")
                    && normalized(sql).contains("nifty_orb_release_reviews")
                    && !normalized(sql).contains("order by revision desc")))).thenReturn(exact);
            when(connection.prepareStatement(argThat(sql -> normalized(sql).startsWith("insert ")))).thenReturn(insert);
            when(connection.prepareStatement(argThat(sql -> normalized(sql).startsWith("update ")))).thenReturn(withdraw);
            when(lock.executeQuery()).thenAnswer(invocation -> {
                when(lockRow.next()).thenReturn(true, false);
                return lockRow;
            });
            when(lockRow.getObject(1, Boolean.class)).thenReturn(true);
            when(head.executeQuery()).thenReturn(headRow);
            when(exact.executeQuery()).thenReturn(exactRow);
            when(insert.executeUpdate()).thenReturn(1);
            when(withdraw.executeUpdate()).thenReturn(1);
        }

        private PostgresNiftyOrbReleaseReviewStore restarted() {
            return new PostgresNiftyOrbReleaseReviewStore(source, SCOPE.accountId(), clock);
        }

        private String publish(Review review) throws SQLException {
            assertEquals(APPLIED, store.publish(review.request(), review));
            var payload = ArgumentCaptor.forClass(String.class);
            verify(insert).setString(eq(6), payload.capture());
            return payload.getValue();
        }

        private void head(Review review, String payload) throws SQLException {
            row(headRow, review, payload);
        }

        private void row(ResultSet row, Review review, String payload) throws SQLException {
            var request = review.request();
            when(row.next()).thenReturn(true, false);
            when(row.getString("account_id")).thenReturn(request.scope().accountId());
            when(row.getObject("session_id", UUID.class)).thenReturn(request.scope().sessionId());
            when(row.getObject("trading_date", LocalDate.class)).thenReturn(request.scope().tradingDay());
            when(row.getObject("instrument_id", UUID.class)).thenReturn(request.contract().id().value());
            when(row.getLong("revision")).thenReturn(review.revision());
            when(row.getString("payload")).thenReturn(payload);
            when(row.getObject("published_second", Long.class)).thenReturn(review.publishedAt().getEpochSecond());
            when(row.getObject("published_nano", Integer.class)).thenReturn(review.publishedAt().getNano());
            when(row.getObject("withdrawn_second", Long.class))
                    .thenReturn(review.withdrawnAt().map(Instant::getEpochSecond).orElse(null));
            when(row.getObject("withdrawn_nano", Integer.class))
                    .thenReturn(review.withdrawnAt().map(Instant::getNano).orElse(null));
        }
    }
}
