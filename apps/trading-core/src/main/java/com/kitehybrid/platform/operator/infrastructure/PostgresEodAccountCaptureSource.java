package com.kitehybrid.platform.operator.infrastructure;

import com.kitehybrid.platform.operator.application.CandidateOrderLifecycle.Candidate;
import com.kitehybrid.platform.operator.application.GuardedAccountEodReadiness.CloseScope;
import com.kitehybrid.platform.operator.application.GuardedAccountEodReadiness.EntryBasis;
import com.kitehybrid.platform.operator.application.IntradayProtectiveExitService.PositionKey;
import com.kitehybrid.platform.operator.application.JavaOwnedEodRosterSource.AccountEvidence;
import com.kitehybrid.platform.operator.application.JavaOwnedEodRosterSource.EvidenceSource;
import com.kitehybrid.platform.operator.application.JavaOwnedEodRosterSource.Position;
import com.kitehybrid.platform.operator.infrastructure.PostgresEodAccountCaptureGrantProvisioner.Scope;
import com.kitehybrid.platform.order.domain.command.OrderProduct;
import com.kitehybrid.platform.order.domain.command.OrderSide;
import com.kitehybrid.platform.order.domain.command.OrderType;
import com.kitehybrid.platform.order.domain.command.OrderValidity;
import com.kitehybrid.platform.order.domain.command.OrderVariety;
import com.kitehybrid.platform.order.domain.command.PlaceOrder;
import com.kitehybrid.platform.shared.domain.Identifiers.InstrumentId;
import com.kitehybrid.platform.shared.domain.Identifiers.OrderId;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.HashSet;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/** Reads one complete V26 capture from a coherent committed PostgreSQL snapshot. */
public final class PostgresEodAccountCaptureSource implements EvidenceSource {
    private static final String SCOPE = " WHERE account_id=? AND session_id=? AND trading_date=?";
    private static final String CAPTURE = """
            SELECT account_id, session_id, trading_date, calendar_fingerprint, captured_at, owned_entry_count
            FROM trading.eod_account_captures
            """ + SCOPE;
    private static final String OWNED = """
            SELECT account_id, session_id, trading_date, entry_order_id
            FROM trading.eod_account_owned_entries
            """ + SCOPE + " ORDER BY entry_order_id";
    private static final String POSITIONS = """
            SELECT account_id, session_id, trading_date, entry_order_id, instrument_id, entry_version, opened_units,
                   initial_idempotency_key, initial_quantity, initial_limit_price, initial_disclosed_quantity
            FROM trading.eod_account_positions
            """ + SCOPE + " ORDER BY entry_order_id";

    private record Capture(String calendarFingerprint, Instant capturedAt, int ownedEntryCount) {}

    private final JdbcTemplate jdbc;
    private final TransactionTemplate reads;
    private final Optional<Scope> grantScope;

    public PostgresEodAccountCaptureSource(JdbcTemplate jdbc) {
        this(jdbc, Optional.empty());
    }

    PostgresEodAccountCaptureSource(JdbcTemplate jdbc, Scope grantScope) {
        this(jdbc, Optional.of(grantScope));
    }

    private PostgresEodAccountCaptureSource(JdbcTemplate jdbc, Optional<Scope> grantScope) {
        this.jdbc = Objects.requireNonNull(jdbc);
        this.grantScope = grantScope;
        var manager = new DataSourceTransactionManager(Objects.requireNonNull(jdbc.getDataSource()));
        manager.setEnforceReadOnly(true);
        manager.setRollbackOnCommitFailure(true);
        reads = new TransactionTemplate(manager);
        reads.setReadOnly(true);
        reads.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        reads.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        reads.setTimeout(5);
    }

    @Override
    public Optional<AccountEvidence> read(CloseScope scope) {
        if (scope == null) return Optional.empty();
        try {
            return reads.execute(status -> {
                if (grantScope.isPresent() && !Boolean.TRUE.equals(jdbc.execute((ConnectionCallback<Boolean>) connection ->
                        PostgresEodAccountCaptureGrantProvisioner.verifyReader(connection, grantScope.orElseThrow())))) {
                    status.setRollbackOnly();
                    return Optional.empty();
                }
                return readCapture(jdbc, scope);
            });
        } catch (RuntimeException unavailable) {
            return Optional.empty();
        }
    }

    // Also used to compare a conflicting publication inside its existing transaction.
    static Optional<AccountEvidence> readCapture(JdbcTemplate jdbc, CloseScope scope) {
        var args = new Object[] {scope.accountId(), scope.sessionId(), scope.tradingDate()};
        var captures = jdbc.query(CAPTURE, (row, index) -> readHeader(row, scope), args);
        if (captures.size() != 1) return Optional.empty();
        var capture = captures.getFirst();

        var ownedRows = jdbc.query(OWNED, (row, index) -> {
            requireScope(row, scope);
            return new OrderId(row.getObject("entry_order_id", UUID.class));
        }, args);
        var owned = new HashSet<>(ownedRows);
        if (ownedRows.size() != capture.ownedEntryCount() || owned.size() != ownedRows.size()) return Optional.empty();

        var positions = jdbc.query(POSITIONS, (row, index) -> readPosition(row, scope), args);
        if (positions.size() != capture.ownedEntryCount()) return Optional.empty();
        var unmatched = new HashSet<>(owned);
        var instruments = new HashSet<InstrumentId>();
        for (var position : positions) {
            if (!unmatched.remove(position.entry().orderId()) || !instruments.add(position.position().instrumentId())) {
                return Optional.empty();
            }
        }
        return Optional.of(new AccountEvidence(scope, capture.calendarFingerprint(), capture.capturedAt(), owned, positions));
    }

    private static Capture readHeader(ResultSet row, CloseScope scope) throws SQLException {
        requireScope(row, scope);
        var fingerprint = row.getString("calendar_fingerprint");
        var capturedAt = row.getObject("captured_at", OffsetDateTime.class);
        var count = row.getObject("owned_entry_count", Integer.class);
        if (fingerprint == null || !fingerprint.matches("[a-f0-9]{64}") || capturedAt == null || count == null || count <= 0) {
            throw invalidCapture();
        }
        return new Capture(fingerprint, capturedAt.toInstant(), count);
    }

    private static Position readPosition(ResultSet row, CloseScope scope) throws SQLException {
        requireScope(row, scope);
        var order = new OrderId(row.getObject("entry_order_id", UUID.class));
        var instrument = new InstrumentId(row.getObject("instrument_id", UUID.class));
        var quantity = row.getObject("initial_quantity", Long.class);
        var disclosed = row.getObject("initial_disclosed_quantity", Long.class);
        if (quantity == null || disclosed == null || disclosed > quantity) throw invalidCapture();

        var initial = new PlaceOrder(row.getString("initial_idempotency_key"), instrument, OrderSide.BUY, quantity,
                OrderType.LIMIT, OrderProduct.INTRADAY, OrderValidity.DAY, Optional.of(row.getBigDecimal("initial_limit_price")),
                Optional.empty(), disclosed, OrderVariety.REGULAR);
        var entry = new Candidate(scope.accountId(), scope.sessionId(), order, initial);
        var basis = new EntryBasis(row.getObject("entry_version", Long.class), row.getObject("opened_units", Long.class));
        return new Position(new PositionKey(scope.accountId(), instrument, scope.tradingDate()), entry, basis);
    }

    private static void requireScope(ResultSet row, CloseScope scope) throws SQLException {
        if (!scope.accountId().equals(row.getObject("account_id", UUID.class))
                || !scope.sessionId().equals(row.getObject("session_id", UUID.class))
                || !scope.tradingDate().equals(row.getObject("trading_date", LocalDate.class))) {
            throw invalidCapture();
        }
    }

    private static SQLException invalidCapture() {
        return new SQLException("EOD_ACCOUNT_CAPTURE_INVALID");
    }
}
