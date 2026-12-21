package com.kitehybrid.platform.operator.infrastructure;

import com.kitehybrid.platform.operator.application.GuardedAccountEodReadiness.CloseScope;
import com.kitehybrid.platform.operator.application.JavaOwnedEodRosterSource.AccountEvidence;
import com.kitehybrid.platform.operator.infrastructure.PostgresEodAccountCaptureGrantProvisioner.Scope;
import com.kitehybrid.platform.order.domain.command.OrderSide;
import com.kitehybrid.platform.shared.domain.Identifiers.InstrumentId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.HashSet;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/** Appends an independently enumerated Java account capture to V26 in one transaction. */
public final class PostgresEodAccountCapturePublisher {
    private static final String INSERT_CAPTURE = """
            INSERT INTO trading.eod_account_captures
                (account_id, session_id, trading_date, calendar_fingerprint, captured_at, owned_entry_count)
            VALUES (?, ?, ?, ?, ?, ?)
            ON CONFLICT (account_id, session_id, trading_date) DO NOTHING
            """;
    private static final String INSERT_OWNED = """
            INSERT INTO trading.eod_account_owned_entries (account_id, session_id, trading_date, entry_order_id)
            VALUES (?, ?, ?, ?)
            """;
    private static final String INSERT_POSITION = """
            INSERT INTO trading.eod_account_positions
                (account_id, session_id, trading_date, entry_order_id, instrument_id, entry_version, opened_units,
                 initial_idempotency_key, initial_quantity, initial_limit_price, initial_disclosed_quantity)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """;

    public enum PublishResult { PUBLISHED, REPLAYED, REJECTED }

    private final JdbcTemplate jdbc;
    private final TransactionTemplate writes;
    private final Optional<Scope> grantScope;

    public PostgresEodAccountCapturePublisher(JdbcTemplate jdbc) {
        this(jdbc, Optional.empty());
    }

    PostgresEodAccountCapturePublisher(JdbcTemplate jdbc, Scope grantScope) {
        this(jdbc, Optional.of(grantScope));
    }

    private PostgresEodAccountCapturePublisher(JdbcTemplate jdbc, Optional<Scope> grantScope) {
        this.jdbc = Objects.requireNonNull(jdbc);
        this.grantScope = grantScope;
        var manager = new DataSourceTransactionManager(Objects.requireNonNull(jdbc.getDataSource()));
        manager.setRollbackOnCommitFailure(true);
        writes = new TransactionTemplate(manager);
        writes.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        // After waiting on a concurrent header insert, the next statement sees its committed capture.
        writes.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        writes.setTimeout(5);
    }

    /**
     * The caller supplies a frozen ledger capture whose owned-entry list was obtained
     * independently of the position details. The timestamp must be representable in V26.
     */
    public PublishResult publish(CloseScope scope, AccountEvidence capture) {
        if (!isComplete(scope, capture)) return PublishResult.REJECTED;
        try {
            return writes.execute(status -> {
                if (grantScope.isPresent() && !Boolean.TRUE.equals(jdbc.execute((ConnectionCallback<Boolean>) connection ->
                        PostgresEodAccountCaptureGrantProvisioner.verifyPublisher(connection, grantScope.orElseThrow())))) {
                    status.setRollbackOnly();
                    return PublishResult.REJECTED;
                }
                int inserted = jdbc.update(INSERT_CAPTURE, scope.accountId(), scope.sessionId(), scope.tradingDate(),
                        capture.calendarFingerprint(), capture.capturedAt().atOffset(ZoneOffset.UTC),
                        capture.ownedEntryOrders().size());
                if (inserted == 0) {
                    var stored = PostgresEodAccountCaptureSource.readCapture(jdbc, scope);
                    if (stored.filter(existing -> sameCapture(existing, capture)).isPresent()) {
                        return PublishResult.REPLAYED;
                    }
                    status.setRollbackOnly();
                    return PublishResult.REJECTED;
                }
                requireOne(inserted);
                insertDetails(scope, capture);
                return PublishResult.PUBLISHED;
            });
        } catch (RuntimeException unavailable) {
            return PublishResult.REJECTED;
        }
    }

    private void insertDetails(CloseScope scope, AccountEvidence capture) {
        for (var orderId : capture.ownedEntryOrders()) {
            requireOne(jdbc.update(INSERT_OWNED, scope.accountId(), scope.sessionId(), scope.tradingDate(),
                    orderId.value()));
        }
        for (var position : capture.positions()) {
            var entry = position.entry();
            var terms = entry.initialTerms();
            var basis = position.basis();
            requireOne(jdbc.update(INSERT_POSITION, scope.accountId(), scope.sessionId(), scope.tradingDate(),
                    entry.orderId().value(), position.position().instrumentId().value(), basis.entryVersion(),
                    basis.openedUnits(), terms.idempotencyKey(), terms.quantity(), terms.limitPrice().orElseThrow(),
                    terms.disclosedQuantity()));
        }
    }

    private static boolean isComplete(CloseScope scope, AccountEvidence capture) {
        if (scope == null || capture == null || !scope.equals(capture.scope())
                || !capture.calendarFingerprint().matches("[a-f0-9]{64}")
                || !capture.capturedAt().equals(capture.capturedAt().truncatedTo(ChronoUnit.MICROS))
                || capture.ownedEntryOrders().isEmpty()
                || capture.ownedEntryOrders().size() != capture.positions().size()) {
            return false;
        }

        var unmatched = new HashSet<>(capture.ownedEntryOrders());
        var instruments = new HashSet<InstrumentId>();
        for (var position : capture.positions()) {
            var key = position.position();
            var entry = position.entry();
            var terms = entry.initialTerms();
            var price = terms.limitPrice().orElseThrow();
            if (!scope.accountId().equals(key.accountId()) || !scope.tradingDate().equals(key.tradingDate())
                    || !scope.accountId().equals(entry.accountId()) || !scope.sessionId().equals(entry.sessionId())
                    || !key.instrumentId().equals(terms.instrumentId()) || terms.side() != OrderSide.BUY
                    || terms.disclosedQuantity() > terms.quantity()
                    || price.precision() - Math.min(0L, price.scale()) > 36
                    || !unmatched.remove(entry.orderId()) || !instruments.add(key.instrumentId())) {
                return false;
            }
        }
        return true;
    }

    private static boolean sameCapture(AccountEvidence existing, AccountEvidence attempted) {
        return existing.scope().equals(attempted.scope())
                && existing.calendarFingerprint().equals(attempted.calendarFingerprint())
                && existing.capturedAt().equals(attempted.capturedAt())
                && existing.ownedEntryOrders().equals(attempted.ownedEntryOrders())
                && Set.copyOf(existing.positions()).equals(Set.copyOf(attempted.positions()));
    }

    private static void requireOne(int updated) {
        if (updated != 1) throw new IllegalStateException("EOD_ACCOUNT_CAPTURE_INSERT_COUNT");
    }
}
