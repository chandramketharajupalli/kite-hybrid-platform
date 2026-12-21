package com.kitehybrid.platform.operator.infrastructure;

import com.kitehybrid.platform.operator.application.GuardedAccountEodReadiness.CloseScope;
import com.kitehybrid.platform.operator.infrastructure.PostgresEodOwnershipGrantProvisioner.Scope;
import com.kitehybrid.platform.operator.infrastructure.PostgresEodOwnershipReader.Approval;
import com.kitehybrid.platform.order.domain.command.OrderSide;
import com.kitehybrid.platform.shared.domain.Identifiers.InstrumentId;
import com.kitehybrid.platform.shared.domain.Identifiers.OrderId;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.HashSet;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/** Publishes one already approved Java ownership inventory and its settlement pins to V27. */
public final class PostgresEodOwnershipPublisher {
    private static final String INSERT_HEADER = """
            /* EOD_APPROVED_OWNERSHIP_INSERT_HEADER */
            INSERT INTO trading.eod_approved_ownership_snapshots
                (snapshot_id, account_id, session_id, trading_date, calendar_fingerprint,
                 captured_at, approved_at, owned_entry_count)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT (account_id, session_id, trading_date) DO NOTHING
            """;
    private static final String INSERT_ENTRY = """
            /* EOD_APPROVED_OWNERSHIP_INSERT_ENTRY */
            INSERT INTO trading.eod_approved_owned_entries
                (snapshot_id, entry_order_id, instrument_id, initial_idempotency_key,
                 initial_quantity, initial_limit_price, initial_disclosed_quantity)
            VALUES (?, ?, ?, ?, ?, ?, ?)
            """;
    private static final String INSERT_PIN = """
            /* EOD_APPROVED_OWNERSHIP_INSERT_PIN */
            INSERT INTO trading.eod_approved_settlement_pins
                (snapshot_id, entry_order_id, settled_version, reconciliation_id, filled_units)
            SELECT ?, o.order_id, o.version, d.reconciliation_id, approved.filled_units
            FROM trading.orders AS o
            JOIN trading.reconciliation_decisions AS d ON d.order_id=o.order_id
            CROSS JOIN (VALUES (CAST(? AS bigint))) AS approved(filled_units)
            WHERE o.order_id=? AND o.version=? AND d.reconciliation_id=?
              AND d.observed_at BETWEEN o.updated_at AND ?
              AND o.instrument_id=? AND o.idempotency_key=?
              AND (o.created_at AT TIME ZONE 'Asia/Kolkata')::date=?
              AND o.side='BUY' AND o.product='INTRADAY' AND o.order_type='LIMIT'
              AND o.validity='DAY' AND o.variety='REGULAR' AND o.failure_category IS NULL
              AND o.broker_order_id IS NOT NULL AND o.broker_correlation_id IS NOT NULL
              AND d.state_after=o.state
              AND ((o.state='FILLED' AND approved.filled_units=o.quantity)
                OR (o.state='CANCELLED' AND approved.filled_units<o.quantity))
              AND ((d.outcome='IN_SYNC' AND d.state_before=o.state AND d.local_version=o.version)
                OR (d.state_before<>o.state AND d.observed_at=o.updated_at AND d.local_version=o.version-1
                  AND ((o.state='FILLED' AND d.outcome='FILLED') OR (o.state='CANCELLED' AND d.outcome='BROKER_CANCELLED'))))
            """;

    public enum PublishResult { PUBLISHED, REPLAYED, REJECTED }

    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final PostgresEodOwnershipReader reader;
    private final Optional<Scope> grantScope;
    private final TransactionTemplate writes;

    public PostgresEodOwnershipPublisher(JdbcTemplate jdbc, Clock clock) {
        this(jdbc, clock, Optional.empty());
    }

    PostgresEodOwnershipPublisher(JdbcTemplate jdbc, Clock clock, Scope grantScope) {
        this(jdbc, clock, Optional.of(grantScope));
    }

    private PostgresEodOwnershipPublisher(JdbcTemplate jdbc, Clock clock, Optional<Scope> grantScope) {
        this.jdbc = Objects.requireNonNull(jdbc);
        this.clock = Objects.requireNonNull(clock);
        this.reader = new PostgresEodOwnershipReader(clock);
        this.grantScope = grantScope;
        var manager = new DataSourceTransactionManager(Objects.requireNonNull(jdbc.getDataSource()));
        manager.setRollbackOnCommitFailure(true);
        writes = new TransactionTemplate(manager);
        writes.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        // After a concurrent header insert commits, a new read sees that approval and its pins.
        writes.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        writes.setTimeout(5);
    }

    /** The trusted caller supplies an already approved ownership snapshot and its independent entry count. */
    public PublishResult publish(CloseScope scope, Approval approval) {
        try {
            if (!isComplete(scope, approval, clock.instant())) return PublishResult.REJECTED;
            return writes.execute(status -> {
                if (grantScope.isPresent() && !Boolean.TRUE.equals(jdbc.execute((ConnectionCallback<Boolean>) connection ->
                        PostgresEodOwnershipGrantProvisioner.verifyProducer(connection, grantScope.orElseThrow())))) {
                    status.setRollbackOnly();
                    return PublishResult.REJECTED;
                }
                var ownership = approval.ownership();
                int inserted = jdbc.update(INSERT_HEADER, approval.snapshotId(), scope.accountId(), scope.sessionId(),
                        scope.tradingDate(), ownership.calendarFingerprint(), ownership.capturedAt().atOffset(ZoneOffset.UTC),
                        approval.approvedAt().atOffset(ZoneOffset.UTC), ownership.ownedEntryCount());
                if (inserted == 0) {
                    var stored = jdbc.execute((ConnectionCallback<Optional<Approval>>) connection ->
                            reader.readApproval(connection, scope));
                    if (stored.filter(existing -> matchesReplay(existing, approval)).isPresent()) {
                        return PublishResult.REPLAYED;
                    }
                    status.setRollbackOnly();
                    return PublishResult.REJECTED;
                }

                requireOne(inserted);
                insertDetails(approval);
                return PublishResult.PUBLISHED;
            });
        } catch (RuntimeException unavailable) {
            return PublishResult.REJECTED;
        }
    }

    private void insertDetails(Approval approval) {
        var snapshot = approval.ownership();
        for (var entry : snapshot.entries()) {
            var terms = entry.candidate().initialTerms();
            requireOne(jdbc.update(INSERT_ENTRY, approval.snapshotId(), entry.candidate().orderId().value(),
                    terms.instrumentId().value(), terms.idempotencyKey(), terms.quantity(),
                    terms.limitPrice().orElseThrow(), terms.disclosedQuantity()));
        }
        for (var entry : snapshot.entries()) {
            var candidate = entry.candidate();
            var terms = candidate.initialTerms();
            requireOne(jdbc.update(INSERT_PIN, approval.snapshotId(), entry.filledUnits(), candidate.orderId().value(),
                    entry.settledVersion(), entry.reconciliationId(), snapshot.capturedAt().atOffset(ZoneOffset.UTC),
                    terms.instrumentId().value(), terms.idempotencyKey(), snapshot.scope().tradingDate()));
        }
    }

    private static boolean isComplete(CloseScope scope, Approval approval, Instant now) {
        if (scope == null || approval == null || !PostgresEodOwnershipReader.validId(approval.snapshotId())) return false;
        var snapshot = approval.ownership();
        if (!scope.equals(snapshot.scope()) || !snapshot.calendarFingerprint().matches("[a-f0-9]{64}")
                || !snapshot.capturedAt().equals(snapshot.capturedAt().truncatedTo(ChronoUnit.MICROS))
                || !approval.approvedAt().equals(approval.approvedAt().truncatedTo(ChronoUnit.MICROS))
                || approval.approvedAt().isBefore(snapshot.capturedAt()) || approval.approvedAt().isAfter(now)
                || snapshot.ownedEntryCount() <= 0 || snapshot.ownedEntryCount() != snapshot.entries().size()) {
            return false;
        }

        var orders = new HashSet<OrderId>();
        var instruments = new HashSet<InstrumentId>();
        var decisions = new HashSet<UUID>();
        for (var entry : snapshot.entries()) {
            var candidate = entry.candidate();
            var terms = candidate.initialTerms();
            var price = terms.limitPrice().orElseThrow();
            if (!scope.accountId().equals(candidate.accountId()) || !scope.sessionId().equals(candidate.sessionId())
                    || terms.side() != OrderSide.BUY || terms.disclosedQuantity() > terms.quantity()
                    || price.precision() - Math.min(0L, price.scale()) > 36
                    || entry.settledVersion() < 0 || entry.filledUnits() <= 0
                    || !PostgresEodOwnershipReader.validId(candidate.orderId().value())
                    || !PostgresEodOwnershipReader.validId(terms.instrumentId().value())
                    || !PostgresEodOwnershipReader.validId(entry.reconciliationId())
                    || !orders.add(candidate.orderId()) || !instruments.add(terms.instrumentId())
                    || !decisions.add(entry.reconciliationId())) return false;
        }
        return true;
    }

    private static boolean matchesReplay(Approval stored, Approval attempted) {
        var existing = stored.ownership();
        var requested = attempted.ownership();
        return stored.snapshotId().equals(attempted.snapshotId()) && stored.approvedAt().equals(attempted.approvedAt())
                && existing.scope().equals(requested.scope())
                && existing.calendarFingerprint().equals(requested.calendarFingerprint())
                && existing.capturedAt().equals(requested.capturedAt())
                && existing.ownedEntryCount() == requested.ownedEntryCount()
                && Set.copyOf(existing.entries()).equals(Set.copyOf(requested.entries()));
    }

    private static void requireOne(int inserted) {
        if (inserted != 1) throw new IllegalStateException("EOD_APPROVED_OWNERSHIP_INSERT_COUNT");
    }
}
