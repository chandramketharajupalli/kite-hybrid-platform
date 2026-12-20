package com.kitehybrid.platform.operator.infrastructure;

import com.kitehybrid.platform.operator.application.GuardedProtectiveExitStore;
import com.kitehybrid.platform.operator.application.IntradayProtectiveExitReview.Status;
import com.kitehybrid.platform.operator.application.IntradayProtectiveExitReview.Window;
import com.kitehybrid.platform.operator.application.IntradayProtectiveExitService.PositionKey;
import com.kitehybrid.platform.operator.application.IntradayProtectiveExitService.Reduction;
import com.kitehybrid.platform.order.domain.OrderRecord;
import com.kitehybrid.platform.order.domain.command.PlaceOrder;
import com.kitehybrid.platform.order.infrastructure.PostgresOrderRepository;
import com.kitehybrid.platform.shared.domain.BrokerCorrelationId;
import com.kitehybrid.platform.shared.domain.Identifiers.InstrumentId;
import com.kitehybrid.platform.shared.domain.Identifiers.OrderId;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import javax.sql.DataSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Isolated PostgreSQL claims and atomic reconciliation of correlated reducing-only fills. */
public final class PostgresProtectiveExitStore implements GuardedProtectiveExitStore {
    private static final String POSITION = "account_id=? AND instrument_id=? AND trading_date=?";
    private static final String CLAIM_COLUMNS = """
            account_id, instrument_id, trading_date, entry_order_id, entry_version, session_id, owned_quantity,
            exit_trigger, calendar_fingerprint, square_off_second, square_off_nano, target_second, target_nano,
            correlation, started_at, broker_order_id, exchange_updated_at
            """;
    private static final String ELIGIBLE_ENTRY = """
            entry.order_id=? AND entry.instrument_id=? AND entry.version=?
            AND entry.side='BUY' AND entry.product='INTRADAY' AND entry.order_type='LIMIT'
            AND entry.validity='DAY' AND entry.variety='REGULAR'
            AND entry.state IN ('FILLED','CANCELLED') AND entry.broker_order_id IS NOT NULL
            AND entry.quantity >= ?
            """;

    private record LockedClaim(Reduction reduction, String correlation, Instant startedAt,
                               String brokerOrderId, Instant exchangeUpdatedAt) {}

    private final JdbcTemplate jdbc;
    private final DataSource dataSource;
    private final TransactionTemplate transaction;
    private final TransactionTemplate reads;
    private final PostgresOrderRepository orders;
    private final boolean guardedOrders;

    public PostgresProtectiveExitStore(JdbcTemplate jdbc) {
        this(jdbc, false);
    }

    /** Require exact platform order linkage for every fill posted through this instance. */
    public static PostgresProtectiveExitStore forGuardedOrders(JdbcTemplate jdbc) {
        return new PostgresProtectiveExitStore(jdbc, true);
    }

    private PostgresProtectiveExitStore(JdbcTemplate jdbc, boolean guardedOrders) {
        this.jdbc = Objects.requireNonNull(jdbc);
        this.guardedOrders = guardedOrders;
        dataSource = Objects.requireNonNull(jdbc.getDataSource());
        var manager = new DataSourceTransactionManager(dataSource);
        transaction = new TransactionTemplate(manager);
        transaction.setTimeout(10);
        reads = new TransactionTemplate(manager);
        reads.setReadOnly(true);
        reads.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        reads.setTimeout(10);
        orders = new PostgresOrderRepository(jdbc);
    }

    @Override
    public boolean isClaimed(PositionKey position) {
        return Objects.requireNonNull(jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM trading.protective_exit_claims WHERE " + POSITION + ")",
                Boolean.class, position.accountId(), position.instrumentId().value(), position.tradingDate()));
    }

    @Override
    public boolean tryClaim(Reduction reduction) {
        requireIndependentTransaction();
        var position = reduction.position();
        var window = reduction.window();
        return Boolean.TRUE.equals(transaction.execute(status -> {
            jdbc.execute("SET LOCAL lock_timeout = '5s'");
            if (guardedOrders && !lockEntry(reduction)) return false;
            return accepted(jdbc.update("""
                    INSERT INTO trading.protective_exit_claims
                        (account_id, instrument_id, trading_date, entry_order_id, entry_version, session_id,
                         owned_quantity, exit_trigger, calendar_fingerprint, square_off_second, square_off_nano,
                         target_second, target_nano)
                    SELECT ?, entry.instrument_id, ?, entry.order_id, entry.version, ?, ?, ?, ?, ?, ?, ?, ?
                    FROM trading.orders entry WHERE
                    """ + ELIGIBLE_ENTRY + (guardedOrders ? "" : "FOR SHARE OF entry\n")
                    + "ON CONFLICT DO NOTHING", position.accountId(), position.tradingDate(), reduction.sessionId(), reduction.quantity(),
                    reduction.trigger().name(), window.calendarFingerprint(), window.squareOffAt().getEpochSecond(),
                    window.squareOffAt().getNano(), window.targetAt().getEpochSecond(), window.targetAt().getNano(),
                    reduction.entryOrderId().value(), position.instrumentId().value(), reduction.entryVersion(),
                    reduction.quantity()));
        }));
    }

    @Override
    public boolean beginDispatch(Reduction reduction, BrokerCorrelationId correlation, Instant startedAt) {
        if (guardedOrders) return false;
        requireIndependentTransaction();
        return Boolean.TRUE.equals(transaction.execute(status -> {
            jdbc.execute("SET LOCAL lock_timeout = '5s'");
            return bindIntent(reduction, correlation, startedAt);
        }));
    }

    @Override
    public boolean beginGuardedDispatch(Reduction reduction, OrderRecord entry, OrderRecord exitOrder) {
        if (!guardedOrders) return false;
        requireIndependentTransaction();
        var correlation = exitOrder.brokerCorrelationId()
                .orElseThrow(() -> new IllegalArgumentException("Protective exit correlation required"));
        var startedAt = exitOrder.createdAt();
        var key = GuardedProtectiveExitStore.orderKey(correlation);
        if (!exitOrder.command().idempotencyKey().equals(key) || exitOrder.version() != 0
                || !exitOrder.updatedAt().equals(startedAt) || !startedAt.equals(startedAt.truncatedTo(ChronoUnit.MICROS))) {
            throw new IllegalArgumentException("Protective exit order is not the initial dispatch record");
        }
        new Snapshot(new Link(reduction.position(), entry, reduction.sessionId(), exitOrder.id()),
                new Attempt(reduction, correlation, startedAt, Optional.empty()), exitOrder);
        return Boolean.TRUE.equals(transaction.execute(status -> {
            jdbc.execute("SET LOCAL lock_timeout = '5s'");
            if (!lockEntry(reduction) || !bindIntent(reduction, correlation, startedAt)) return false;
            if (orders.find(entry.id()).filter(entry::equals).isEmpty()) {
                status.setRollbackOnly();
                return false;
            }
            var position = reduction.position();
            var created = jdbc.queryForObject("SELECT trading.create_protective_sell(?,?,?,?,?,CAST(? AS numeric),?)",
                    UUID.class, position.accountId(), position.instrumentId().value(), position.tradingDate(),
                    exitOrder.id().value(), exitOrder.command().orderType().name(),
                    exitOrder.command().limitPrice().orElse(null), placementFingerprint(exitOrder.command()));
            if (!exitOrder.id().value().equals(created)
                    || orders.findByIdempotencyKey(key).filter(exitOrder::equals).isEmpty()) {
                throw new IllegalStateException("Protective sell was not created as approved");
            }
            return true;
        }));
    }

    @Override
    public Optional<OrderId> boundExitOrder(PositionKey position, OrderId entryOrderId, long entryVersion, UUID sessionId) {
        if (!guardedOrders) return Optional.empty();
        requireIndependentTransaction();
        var ids = jdbc.query("""
                SELECT o.order_id FROM trading.protective_exit_claims c
                JOIN trading.orders o ON o.broker_correlation_id=c.correlation
                JOIN trading.order_idempotency i ON i.order_id=o.order_id AND i.idempotency_key=o.idempotency_key
                WHERE c.account_id=? AND c.instrument_id=? AND c.trading_date=?
                AND c.entry_order_id=? AND c.entry_version=? AND c.session_id=?
                AND o.instrument_id=c.instrument_id AND o.quantity=c.owned_quantity
                AND o.side='SELL' AND o.product='INTRADAY' AND o.validity='DAY' AND o.variety='REGULAR'
                AND o.created_at=c.started_at AND o.order_id<>c.entry_order_id
                AND o.idempotency_key='protective-exit:' || c.correlation
                """, (row, ignored) -> new OrderId(row.getObject("order_id", UUID.class)),
                position.accountId(), position.instrumentId().value(), position.tradingDate(), entryOrderId.value(),
                entryVersion, sessionId);
        return ids.size() == 1 ? Optional.of(ids.getFirst()) : Optional.empty();
    }

    private boolean bindIntent(Reduction reduction, BrokerCorrelationId correlation, Instant startedAt) {
        var position = reduction.position();
        var window = reduction.window();
        return accepted(jdbc.update("""
                UPDATE trading.protective_exit_claims SET correlation=?, started_at=?
                WHERE
                """ + POSITION + "\n" + """
                AND entry_order_id=? AND entry_version=? AND session_id=? AND owned_quantity=?
                AND exit_trigger=? AND calendar_fingerprint=? AND square_off_second=? AND square_off_nano=?
                AND target_second=? AND target_nano=? AND correlation IS NULL
                AND EXISTS (SELECT 1 FROM trading.orders entry WHERE
                """ + ELIGIBLE_ENTRY + (guardedOrders ? ")" : "FOR SHARE OF entry)"), correlation.value(), timestamp(startedAt),
                position.accountId(), position.instrumentId().value(), position.tradingDate(),
                reduction.entryOrderId().value(), reduction.entryVersion(), reduction.sessionId(), reduction.quantity(),
                reduction.trigger().name(), window.calendarFingerprint(), window.squareOffAt().getEpochSecond(),
                window.squareOffAt().getNano(), window.targetAt().getEpochSecond(), window.targetAt().getNano(),
                reduction.entryOrderId().value(), position.instrumentId().value(), reduction.entryVersion(),
                reduction.quantity()));
    }

    private boolean lockEntry(Reduction reduction) {
        var entry = reduction.entryOrderId().value();
        return entry.equals(jdbc.queryForObject("SELECT trading.lock_protective_entry(?,?,?,?)", UUID.class,
                entry, reduction.position().instrumentId().value(), reduction.entryVersion(), reduction.quantity()));
    }

    private boolean lockSell(Link link) {
        var sell = link.exitOrderId().value();
        var position = link.position();
        return sell.equals(jdbc.queryForObject("SELECT trading.lock_protective_sell(?,?,?,?)", UUID.class,
                sell, position.accountId(), position.instrumentId().value(), position.tradingDate()));
    }

    private static String placementFingerprint(PlaceOrder command) {
        try {
            var digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(command.toString().getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException("Order fingerprint unavailable", unavailable);
        }
    }

    @Override
    public Reconciliation reconcile(PositionKey position, Function<Attempt, Optional<ConfirmedFills>> inspect) {
        if (guardedOrders) return Reconciliation.IGNORED;
        requireIndependentTransaction();
        Objects.requireNonNull(inspect);
        return Objects.requireNonNull(transaction.execute(status -> {
            jdbc.execute("SET LOCAL lock_timeout = '5s'");
            return readAttempt(position, true).flatMap(attempt -> inspect.apply(attempt)
                    .map(next -> apply(position, attempt, next, () -> {}))).orElse(Reconciliation.IGNORED);
        }));
    }

    @Override
    public Reconciliation reconcileGuarded(Link link, Function<Snapshot, Optional<ConfirmedFills>> inspect) {
        if (!guardedOrders) return Reconciliation.IGNORED;
        requireIndependentTransaction();
        Objects.requireNonNull(link);
        Objects.requireNonNull(inspect);
        return Objects.requireNonNull(transaction.execute(status -> {
            jdbc.execute("SET LOCAL lock_timeout = '5s'");
            return readSnapshot(link, true).flatMap(snapshot -> inspect.apply(snapshot)
                    .map(next -> apply(link.position(), snapshot.attempt(), next,
                            () -> advanceOrder(snapshot, next)))).orElse(Reconciliation.IGNORED);
        }));
    }

    private void advanceOrder(Snapshot snapshot, ConfirmedFills next) {
        var position = snapshot.link().position();
        var order = snapshot.exitOrder();
        var expected = snapshot.advance(next);
        var advanced = jdbc.queryForObject("SELECT trading.advance_protective_sell(?,?,?,?,?)", Boolean.class,
                position.accountId(), position.instrumentId().value(), position.tradingDate(),
                order.id().value(), order.version());
        if (!Boolean.TRUE.equals(advanced) || orders.find(order.id()).filter(expected::equals).isEmpty()) {
            throw new IllegalStateException("Protective exit order update lost optimistic lock");
        }
    }

    @Override
    public Optional<Snapshot> readGuarded(Link link) {
        if (!guardedOrders) return Optional.empty();
        requireIndependentTransaction();
        Objects.requireNonNull(link);
        return Objects.requireNonNull(reads.execute(status -> readSnapshot(link, false)));
    }

    private Optional<Snapshot> readSnapshot(Link link, boolean lockRows) {
        var stored = readAttempt(link.position(), lockRows);
        if (stored.isEmpty()) return Optional.empty();
        var attempt = stored.orElseThrow();
        var reduction = attempt.reduction();
        if (!reduction.entryOrderId().equals(link.entry().id()) || reduction.entryVersion() != link.entry().version()
                || !reduction.sessionId().equals(link.sessionId()) || !reduction.position().equals(link.position())
                || (lockRows && !lockEntry(reduction))
                || orders.find(link.entry().id()).filter(link.entry()::equals).isEmpty()
                || (lockRows && !lockSell(link))) {
            return Optional.empty();
        }
        var exit = orders.find(link.exitOrderId());
        if (exit.isEmpty()) return Optional.empty();
        try {
            return Optional.of(new Snapshot(link, attempt, exit.orElseThrow()));
        } catch (IllegalArgumentException inconsistent) {
            return Optional.empty();
        }
    }

    private Optional<Attempt> readAttempt(PositionKey position, boolean lockRow) {
        var rows = jdbc.query("SELECT " + CLAIM_COLUMNS + "FROM trading.protective_exit_claims WHERE " + POSITION
                + (lockRow ? " FOR UPDATE" : ""), this::mapClaim,
                position.accountId(), position.instrumentId().value(), position.tradingDate());
        if (rows.isEmpty() || rows.getFirst().correlation() == null) return Optional.empty();
        var claim = rows.getFirst();
        var confirmed = Optional.ofNullable(claim.brokerOrderId()).map(id ->
                new ConfirmedFills(id, claim.exchangeUpdatedAt(), readFills(position)));
        return Optional.of(new Attempt(claim.reduction(), new BrokerCorrelationId(claim.correlation()),
                claim.startedAt(), confirmed));
    }

    private Reconciliation apply(PositionKey position, Attempt attempt, ConfirmedFills next, Runnable advanceOrder) {
        var previous = attempt.confirmed().orElse(null);
        if (next.equals(previous)) return Reconciliation.REPLAY;
        if (!validCumulative(attempt, next) || (previous != null
                && (!previous.brokerOrderId().equals(next.brokerOrderId())
                    || !next.exchangeUpdatedAt().isAfter(previous.exchangeUpdatedAt())))) {
            return Reconciliation.IGNORED;
        }
        var priorFills = previous == null ? new HashSet<Fill>() : new HashSet<>(previous.fills());
        if (!new HashSet<>(next.fills()).containsAll(priorFills)) return Reconciliation.IGNORED;
        var added = next.fills().stream().filter(fill -> !priorFills.contains(fill)).toList();
        if (added.isEmpty()) return Reconciliation.REPLAY;

        requireOne(jdbc.update("""
                UPDATE trading.protective_exit_claims SET broker_order_id=?, exchange_updated_at=? WHERE
                """ + POSITION + " AND correlation=?", next.brokerOrderId(), timestamp(next.exchangeUpdatedAt()),
                position.accountId(), position.instrumentId().value(), position.tradingDate(),
                attempt.correlation().value()));
        for (var fill : added) {
            requireOne(jdbc.update("""
                    INSERT INTO trading.protective_exit_fills
                        (account_id, instrument_id, trading_date, broker_trade_id, quantity, price, filled_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?)
                    """, position.accountId(), position.instrumentId().value(), position.tradingDate(),
                    fill.tradeId(), fill.quantity(), fill.price(), timestamp(fill.filledAt())));
        }
        advanceOrder.run();
        return Reconciliation.APPLIED;
    }

    private static boolean validCumulative(Attempt attempt, ConfirmedFills next) {
        long remaining = attempt.reduction().quantity();
        for (var fill : next.fills()) {
            if (fill.quantity() > remaining || fill.filledAt().isBefore(attempt.startedAt())
                    || fill.filledAt().isAfter(next.exchangeUpdatedAt())) return false;
            remaining -= fill.quantity();
        }
        return true;
    }

    private List<Fill> readFills(PositionKey position) {
        return jdbc.query("""
                SELECT broker_trade_id, quantity, price, filled_at FROM trading.protective_exit_fills WHERE
                """ + POSITION, (row, ignored) -> new Fill(row.getString("broker_trade_id"),
                row.getLong("quantity"), row.getBigDecimal("price"), row.getTimestamp("filled_at").toInstant()),
                position.accountId(), position.instrumentId().value(), position.tradingDate());
    }

    private LockedClaim mapClaim(ResultSet row, int ignored) throws SQLException {
        var position = new PositionKey(row.getObject("account_id", UUID.class),
                new InstrumentId(row.getObject("instrument_id", UUID.class)), row.getObject("trading_date", LocalDate.class));
        var window = new Window(position.tradingDate(), row.getString("calendar_fingerprint"),
                Instant.ofEpochSecond(row.getLong("square_off_second"), row.getInt("square_off_nano")),
                Instant.ofEpochSecond(row.getLong("target_second"), row.getInt("target_nano")));
        var reduction = new Reduction(position, new OrderId(row.getObject("entry_order_id", UUID.class)),
                row.getLong("entry_version"), row.getObject("session_id", UUID.class), row.getLong("owned_quantity"),
                Status.valueOf(row.getString("exit_trigger")), window);
        return new LockedClaim(reduction, row.getString("correlation"), instant(row, "started_at"),
                row.getString("broker_order_id"), instant(row, "exchange_updated_at"));
    }

    private void requireIndependentTransaction() {
        if (TransactionSynchronizationManager.isActualTransactionActive()
                || TransactionSynchronizationManager.isSynchronizationActive()
                || TransactionSynchronizationManager.hasResource(dataSource)) {
            throw new IllegalStateException("Protective exit cannot join a caller transaction");
        }
    }

    private static boolean accepted(int rows) {
        if (rows == 0) return false;
        requireOne(rows);
        return true;
    }

    private static void requireOne(int rows) {
        if (rows != 1) throw new IllegalStateException("Unexpected protective exit write count");
    }

    private static Timestamp timestamp(Instant instant) {
        return Timestamp.from(instant.truncatedTo(ChronoUnit.MICROS));
    }

    private static Instant instant(ResultSet row, String field) throws SQLException {
        var value = row.getTimestamp(field);
        return value == null ? null : value.toInstant();
    }
}
