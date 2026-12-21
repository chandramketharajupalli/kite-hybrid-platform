package com.kitehybrid.platform.operator.infrastructure;

import com.kitehybrid.platform.broker.domain.read.BrokerTrade;
import com.kitehybrid.platform.broker.domain.read.TradingReadTypes.Product;
import com.kitehybrid.platform.broker.domain.read.TradingReadTypes.Side;
import com.kitehybrid.platform.historical.domain.TradingCalendar;
import com.kitehybrid.platform.operator.application.CandidateOrderLifecycle.Candidate;
import com.kitehybrid.platform.operator.application.GuardedAccountEodReadiness.CloseScope;
import com.kitehybrid.platform.operator.application.ReconciledEodInventory.FrozenInventory;
import com.kitehybrid.platform.operator.application.ReconciledEodInventory.ReconciledEntry;
import com.kitehybrid.platform.operator.application.ReconciledEodInventory.Source;
import com.kitehybrid.platform.operator.infrastructure.PostgresEodOwnershipGrantProvisioner.Scope;
import com.kitehybrid.platform.order.domain.OrderRecord;
import com.kitehybrid.platform.order.domain.OrderState;
import com.kitehybrid.platform.order.domain.command.OrderProduct;
import com.kitehybrid.platform.order.domain.command.OrderSide;
import com.kitehybrid.platform.order.infrastructure.PostgresOrderRepository;
import com.kitehybrid.platform.reconciliation.domain.ReconciliationOutcome;
import com.kitehybrid.platform.shared.domain.Identifiers.InstrumentId;
import com.kitehybrid.platform.shared.domain.Identifiers.OrderId;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/** Read-only upstream input to V26, before any account capture is published. */
public final class PostgresFrozenEodInventorySource implements Source {
    private static final String SETTLED_ENTRY = """
            /* EOD_INVENTORY_SETTLED_ENTRY */
            SELECT o.order_id, o.idempotency_key, o.instrument_id, o.side, o.quantity, o.order_type, o.product,
                   o.validity, o.limit_price, o.trigger_price, o.disclosed_quantity, o.variety, o.state,
                   o.broker_order_id, o.broker_correlation_id, o.failure_category, o.created_at, o.updated_at, o.version,
                   d.reconciliation_id AS settled_reconciliation_id, d.order_id AS settled_order_id,
                   d.state_before, d.state_after, d.outcome, d.local_version, d.observed_at
            FROM trading.orders AS o
            JOIN trading.reconciliation_decisions AS d ON d.order_id=o.order_id
            WHERE o.order_id=? AND d.reconciliation_id=? AND o.version=?
            """;
    private static final String COMMITTED_FILLS = """
            /* EOD_INVENTORY_COMMITTED_FILLS */
            SELECT d.order_id, d.local_version, d.observed_at, d.outcome,
                   t.broker_order_id, t.broker_trade_id, t.quantity, t.price, t.filled_at
            FROM trading.reconciliation_decisions AS d
            JOIN trading.reconciliation_trades AS t ON t.reconciliation_id=d.reconciliation_id
            WHERE d.order_id=?
            ORDER BY t.filled_at, t.broker_trade_id
            """;

    @FunctionalInterface
    public interface OwnershipReader {
        /** Read the approved Java inventory using only the supplied snapshot connection. */
        Optional<OwnershipSnapshot> readApproved(Connection connection, CloseScope scope) throws SQLException;
    }

    /** The independent dated acquisition inventory, including already-flat and unclaimed positions. */
    public record OwnershipSnapshot(CloseScope scope, String calendarFingerprint, Instant capturedAt,
                                    int ownedEntryCount, List<OwnedEntry> entries) {
        public OwnershipSnapshot {
            Objects.requireNonNull(scope);
            Objects.requireNonNull(calendarFingerprint);
            Objects.requireNonNull(capturedAt);
            entries = List.copyOf(entries);
        }
    }

    /** An approved pin for an acquired BUY. The cumulative quantity is independent of this reader's fill query. */
    public record OwnedEntry(Candidate candidate, long settledVersion, UUID reconciliationId, long filledUnits) {
        public OwnedEntry {
            Objects.requireNonNull(candidate);
            Objects.requireNonNull(reconciliationId);
        }
    }

    private record Settled(OrderRecord order, UUID reconciliationId, OrderId decisionOrderId,
                           OrderState before, OrderState after, ReconciliationOutcome outcome,
                           long previousVersion, Instant observedAt) {}

    private record FillRow(OrderId orderId, String brokerOrderId, String tradeId, long quantity, BigDecimal price,
                           Instant filledAt, long previousVersion, Instant observedAt, ReconciliationOutcome outcome) {}

    private final JdbcTemplate jdbc;
    private final OwnershipReader ownership;
    private final Optional<Scope> grantScope;
    private final TransactionTemplate reads;

    public PostgresFrozenEodInventorySource(JdbcTemplate jdbc, OwnershipReader ownership) {
        this(jdbc, ownership, Optional.empty());
    }

    PostgresFrozenEodInventorySource(JdbcTemplate jdbc, OwnershipReader ownership, Scope grantScope) {
        this(jdbc, ownership, Optional.of(grantScope));
    }

    private PostgresFrozenEodInventorySource(JdbcTemplate jdbc, OwnershipReader ownership, Optional<Scope> grantScope) {
        this.jdbc = Objects.requireNonNull(jdbc);
        this.ownership = Objects.requireNonNull(ownership);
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
    public Optional<FrozenInventory> readApproved(CloseScope scope) {
        if (scope == null) return Optional.empty();
        try {
            return reads.execute(status -> {
                var result = readSnapshot(scope);
                if (result.isEmpty()) status.setRollbackOnly();
                return result;
            });
        } catch (RuntimeException unavailable) {
            return Optional.empty();
        }
    }

    private Optional<FrozenInventory> readSnapshot(CloseScope scope) {
        var approved = jdbc.execute((ConnectionCallback<Optional<OwnershipSnapshot>>) connection -> {
            if (grantScope.isPresent()
                    && !PostgresEodOwnershipGrantProvisioner.verifyReader(connection, grantScope.orElseThrow())) {
                return Optional.empty();
            }
            return ownership.readApproved(connection, scope);
        }).orElse(null);
        if (!validInventory(scope, approved)) return Optional.empty();

        var entries = new ArrayList<ReconciledEntry>();
        var brokerOrders = new HashSet<String>();
        for (var owned : approved.entries()) {
            var candidate = owned.candidate();
            var rows = jdbc.query(SETTLED_ENTRY, (row, index) -> new Settled(
                            PostgresOrderRepository.readRow(row, index),
                            row.getObject("settled_reconciliation_id", UUID.class),
                            new OrderId(row.getObject("settled_order_id", UUID.class)),
                            OrderState.valueOf(row.getString("state_before")), OrderState.valueOf(row.getString("state_after")),
                            ReconciliationOutcome.valueOf(row.getString("outcome")),
                            row.getObject("local_version", Long.class), row.getObject("observed_at", OffsetDateTime.class).toInstant()),
                    candidate.orderId().value(), owned.reconciliationId(), owned.settledVersion());
            if (rows.size() != 1) return Optional.empty();

            var settled = rows.getFirst();
            if (!matchesSettlement(scope, approved.capturedAt(), owned, settled)
                    || !brokerOrders.add(settled.order().brokerOrderId().orElseThrow())) return Optional.empty();
            var fills = readFills(scope, owned, settled).orElse(null);
            if (fills == null) return Optional.empty();
            entries.add(new ReconciledEntry(scope, settled.order(), settled.observedAt(), owned.filledUnits(), fills));
        }
        return Optional.of(new FrozenInventory(scope, approved.calendarFingerprint(), approved.capturedAt(),
                approved.ownedEntryCount(), approved.entries().stream().map(OwnedEntry::candidate).toList(), entries));
    }

    private static boolean validInventory(CloseScope scope, OwnershipSnapshot approved) {
        if (approved == null || !scope.equals(approved.scope()) || !approved.calendarFingerprint().matches("[a-f0-9]{64}")
                || approved.ownedEntryCount() <= 0 || approved.ownedEntryCount() != approved.entries().size()) {
            return false;
        }
        var orders = new HashSet<OrderId>();
        var instruments = new HashSet<InstrumentId>();
        for (var entry : approved.entries()) {
            var candidate = entry.candidate();
            if (!scope.accountId().equals(candidate.accountId()) || !scope.sessionId().equals(candidate.sessionId())
                    || candidate.initialTerms().side() != OrderSide.BUY || entry.settledVersion() < 0
                    || entry.filledUnits() <= 0 || !orders.add(candidate.orderId())
                    || !instruments.add(candidate.initialTerms().instrumentId())) return false;
        }
        return true;
    }

    private static boolean matchesSettlement(CloseScope scope, Instant capturedAt, OwnedEntry owned, Settled checkpoint) {
        var order = checkpoint.order();
        var terms = order.command();
        var initial = owned.candidate().initialTerms();
        if (!owned.reconciliationId().equals(checkpoint.reconciliationId())
                || !owned.candidate().orderId().equals(order.id()) || !order.id().equals(checkpoint.decisionOrderId())
                || order.version() != owned.settledVersion() || order.state() != checkpoint.after()
                || order.failureCategory().isPresent() || order.brokerCorrelationId().isEmpty()
                || order.brokerOrderId().filter(id -> id.matches("[A-Za-z0-9][A-Za-z0-9_.:-]{0,127}")).isEmpty()
                || !terms.instrumentId().equals(initial.instrumentId()) || !terms.idempotencyKey().equals(initial.idempotencyKey())
                || terms.side() != OrderSide.BUY || terms.product() != OrderProduct.INTRADAY
                || !scope.tradingDate().equals(order.createdAt().atZone(TradingCalendar.NSE_ZONE).toLocalDate())
                || checkpoint.observedAt().isBefore(order.updatedAt()) || checkpoint.observedAt().isAfter(capturedAt)) {
            return false;
        }

        var terminalOutcome = switch (order.state()) {
            case FILLED -> owned.filledUnits() == terms.quantity() ? ReconciliationOutcome.FILLED : null;
            case CANCELLED -> owned.filledUnits() < terms.quantity() ? ReconciliationOutcome.BROKER_CANCELLED : null;
            default -> null;
        };
        if (terminalOutcome == null) return false;
        if (checkpoint.outcome() == ReconciliationOutcome.IN_SYNC) {
            return checkpoint.before() == order.state() && checkpoint.previousVersion() == order.version();
        }
        // A transition records the before version; the atomic commit publishes the next version.
        return terminalOutcome == checkpoint.outcome() && checkpoint.before() != order.state()
                && order.version() > 0 && checkpoint.previousVersion() == order.version() - 1
                && checkpoint.observedAt().equals(order.updatedAt())
                && checkpoint.before().transitionTo(order.state()) == order.state();
    }

    private Optional<List<BrokerTrade>> readFills(CloseScope scope, OwnedEntry owned, Settled settled) {
        var order = settled.order();
        var brokerOrderId = order.brokerOrderId().orElseThrow();
        var rows = jdbc.query(COMMITTED_FILLS, (row, index) -> new FillRow(
                        new OrderId(row.getObject("order_id", UUID.class)), row.getString("broker_order_id"),
                        row.getString("broker_trade_id"), row.getObject("quantity", Long.class), row.getBigDecimal("price"),
                        row.getObject("filled_at", OffsetDateTime.class).toInstant(),
                        row.getObject("local_version", Long.class), row.getObject("observed_at", OffsetDateTime.class).toInstant(),
                        ReconciliationOutcome.valueOf(row.getString("outcome"))),
                order.id().value());

        long remaining = owned.filledUnits();
        var tradeIds = new HashSet<String>();
        var fills = new ArrayList<BrokerTrade>();
        for (var row : rows) {
            if (!order.id().equals(row.orderId()) || !brokerOrderId.equals(row.brokerOrderId())
                    || !successful(row.outcome()) || row.previousVersion() < 0 || row.previousVersion() > order.version()
                    || row.observedAt().isBefore(order.createdAt()) || row.observedAt().isAfter(settled.observedAt())
                    || !scope.tradingDate().equals(row.filledAt().atZone(TradingCalendar.NSE_ZONE).toLocalDate())
                    || row.filledAt().isAfter(row.observedAt()) || row.quantity() <= 0 || row.quantity() > remaining
                    || row.price() == null || row.price().signum() <= 0 || !tradeIds.add(row.tradeId())) {
                return Optional.empty();
            }
            remaining -= row.quantity();
            // V6 stores the fill value and broker linkage. Instrument, side and product come from the pinned BUY.
            fills.add(new BrokerTrade(row.tradeId(), brokerOrderId, Optional.empty(), order.command().instrumentId(),
                    Side.BUY, Product.INTRADAY, row.quantity(), row.price(), row.filledAt(), Optional.empty()));
        }
        return remaining == 0 ? Optional.of(List.copyOf(fills)) : Optional.empty();
    }

    private static boolean successful(ReconciliationOutcome outcome) {
        return switch (outcome) {
            case IN_SYNC, ADVANCED, PARTIALLY_FILLED, FILLED, BROKER_CANCELLED -> true;
            default -> false;
        };
    }
}
