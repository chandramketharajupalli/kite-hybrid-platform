package com.kitehybrid.platform.order.infrastructure;

import com.kitehybrid.platform.broker.domain.read.BrokerTrade;
import com.kitehybrid.platform.order.application.OrderMutationStore;
import com.kitehybrid.platform.order.domain.OrderRecord;
import com.kitehybrid.platform.order.domain.OrderState;
import com.kitehybrid.platform.order.domain.command.CancelOrder;
import com.kitehybrid.platform.order.domain.command.ModifyOrder;
import com.kitehybrid.platform.order.domain.command.OrderCommand;
import com.kitehybrid.platform.order.domain.command.OrderCommandValidationException;
import com.kitehybrid.platform.order.domain.command.OrderType;
import com.kitehybrid.platform.order.domain.command.OrderValidity;
import com.kitehybrid.platform.reconciliation.domain.ReconciliationDecision;
import com.kitehybrid.platform.reconciliation.infrastructure.PostgresReconciliationStore;
import com.kitehybrid.platform.shared.domain.Identifiers.OrderId;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

/** PostgreSQL mutation receipts. The claim transaction completes before dispatch is possible. */
public final class PostgresOrderMutationStore implements OrderMutationStore {
    private final JdbcTemplate jdbc;
    private final PostgresOrderRepository orders;
    private final PostgresReconciliationStore reconciliation;
    private final TransactionTemplate transaction;

    public PostgresOrderMutationStore(JdbcTemplate jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc);
        this.orders = new PostgresOrderRepository(jdbc);
        this.reconciliation = new PostgresReconciliationStore(jdbc);
        this.transaction = new TransactionTemplate(new DataSourceTransactionManager(Objects.requireNonNull(jdbc.getDataSource())));
        this.transaction.setTimeout(10);
    }

    @Override
    public Optional<Attempt> find(String key) {
        return jdbc.query("""
                SELECT m.*, i.command_fingerprint FROM trading.order_mutations m
                JOIN trading.order_idempotency i ON i.idempotency_key=m.idempotency_key AND i.order_id=m.order_id
                WHERE m.idempotency_key=?
                """, this::map, key).stream().findFirst();
    }

    @Override
    public Claim claim(OrderRecord expected, Attempt proposed, Runnable recheck) {
        orders.requireIndependentExecution();
        Objects.requireNonNull(recheck);
        if (proposed.status() != Status.PENDING || !proposed.orderId().equals(expected.id())
                || proposed.orderVersion() != expected.version()
                || !expected.brokerOrderId().equals(Optional.of(proposed.brokerOrderId()))) {
            throw new OrderCommandValidationException("ORDER_MUTATION_BINDING_MISMATCH");
        }
        String fingerprint = fingerprint(proposed.command());
        var pending = new Attempt(proposed.command(), proposed.orderId(), proposed.orderVersion(),
                proposed.brokerOrderId(), proposed.approvalId(), proposed.claimedAt().truncatedTo(ChronoUnit.MICROS), Status.PENDING);
        return Objects.requireNonNull(transaction.execute(status -> claimLocked(expected, pending, fingerprint, recheck)));
    }

    private Claim claimLocked(OrderRecord expected, Attempt pending, String fingerprint, Runnable recheck) {
        var current = lockOrder(expected.id());
        var existing = find(pending.key());
        if (existing.isPresent()) return replay(existing.get(), pending);
        if (current.filter(expected::equals).isEmpty()) {
            throw new OrderCommandValidationException("ORDER_VERSION_CHANGED");
        }
        if (expected.state() != OrderState.OPEN && expected.state() != OrderState.PARTIALLY_FILLED) {
            throw new OrderCommandValidationException("ORDER_MUTATION_STATE_INVALID");
        }
        if (Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM trading.order_mutations WHERE order_id=? AND status='PENDING')
                """, Boolean.class, expected.id().value()))) {
            throw new OrderCommandValidationException("ORDER_MUTATION_PENDING");
        }
        recheck.run();
        int claimed = jdbc.update("""
                INSERT INTO trading.order_idempotency(idempotency_key, command_fingerprint, order_id)
                VALUES (?, ?, ?) ON CONFLICT (idempotency_key) DO NOTHING
                """, pending.key(), fingerprint, pending.orderId().value());
        if (claimed == 0) {
            return replay(find(pending.key()).orElseThrow(() -> new OrderCommandValidationException("IDEMPOTENCY_CONFLICT")), pending);
        }
        if (claimed != 1 || insert(expected, pending) != 1) {
            throw new IllegalStateException("ORDER_MUTATION_CLAIM_WRITE_FAILED");
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void beforeCommit(boolean readOnly) {
                recheck.run();
            }
        });
        return new Claim(pending, true);
    }

    private Optional<OrderRecord> lockOrder(OrderId orderId) {
        jdbc.execute("SET LOCAL lock_timeout = '5s'");
        var locked = jdbc.query("SELECT order_id FROM trading.orders WHERE order_id=? FOR UPDATE",
                (row, ignored) -> row.getObject("order_id", UUID.class), orderId.value());
        if (locked.size() != 1 || !orderId.value().equals(locked.getFirst())) return Optional.empty();
        return orders.find(orderId);
    }

    private static Claim replay(Attempt existing, Attempt proposed) {
        if (!existing.orderId().equals(proposed.orderId()) || !existing.command().equals(proposed.command())) {
            throw new OrderCommandValidationException("IDEMPOTENCY_CONFLICT");
        }
        return new Claim(existing, false);
    }

    private int insert(OrderRecord order, Attempt attempt) {
        var modification = attempt.command() instanceof ModifyOrder command ? command : null;
        var original = order.command();
        return jdbc.update("""
                INSERT INTO trading.order_mutations(idempotency_key, order_id, order_version, broker_order_id,
                    approval_id, claimed_at, status, command_kind, order_type, quantity, limit_price, trigger_price,
                    disclosed_quantity, validity, original_order_type, original_quantity, original_limit_price,
                    original_trigger_price, original_disclosed_quantity, original_validity)
                VALUES (?, ?, ?, ?, ?, ?, 'PENDING', ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, attempt.key(), attempt.orderId().value(), attempt.orderVersion(), attempt.brokerOrderId(),
                attempt.approvalId(), timestamp(attempt.claimedAt()), modification == null ? "CANCEL" : "MODIFY",
                modification == null ? null : modification.orderType().name(), modification == null ? null : modification.quantity(),
                modification == null ? null : modification.limitPrice().orElse(null),
                modification == null ? null : modification.triggerPrice().orElse(null),
                modification == null ? null : modification.disclosedQuantity(),
                modification == null ? null : modification.validity().name(), original.orderType().name(), original.quantity(),
                original.limitPrice().orElse(null), original.triggerPrice().orElse(null), original.disclosedQuantity(),
                original.validity().name());
    }

    @Override
    public boolean closeWithoutChange(Attempt expected, Status terminal, Instant now) {
        if (terminal != Status.RISK_DENIED && terminal != Status.BROKER_REJECTED) {
            throw new OrderCommandValidationException("ORDER_MUTATION_TERMINAL_STATUS_INVALID");
        }
        validateClosure(expected, now);
        return Boolean.TRUE.equals(transaction.execute(status -> {
            jdbc.execute("SET LOCAL lock_timeout = '5s'");
            return markClosed(expected, terminal, now, null);
        }));
    }

    @Override
    public boolean reconcile(Attempt expected, OrderRecord before, OrderRecord after, Status terminal,
                             ReconciliationDecision decision, List<BrokerTrade> fills) {
        validateReconciliation(expected, before, after, terminal, decision);
        var observedFills = List.copyOf(fills);
        return Boolean.TRUE.equals(transaction.execute(status -> {
            if (lockOrder(before.id()).filter(before::equals).isEmpty()
                    || find(expected.key()).filter(stored -> samePending(expected, stored)).isEmpty()
                    || !reconciliation.apply(before, after, decision, observedFills)
                    || (!before.command().equals(after.command()) && !writeTerms(after))
                    || !markClosed(expected, terminal, decision.observedAt(), decision.reconciliationId())) {
                status.setRollbackOnly();
                return false;
            }
            return true;
        }));
    }

    private static void validateClosure(Attempt expected, Instant closedAt) {
        if (expected.status() != Status.PENDING || closedAt.isBefore(expected.claimedAt())) {
            throw new OrderCommandValidationException("ORDER_MUTATION_CLOSURE_INVALID");
        }
    }

    private static void validateReconciliation(Attempt expected, OrderRecord before, OrderRecord after, Status terminal,
                                               ReconciliationDecision decision) {
        validateClosure(expected, decision.observedAt());
        var brokerId = Optional.of(expected.brokerOrderId());
        var original = before.command();
        var settled = after.command();
        if (!expected.orderId().equals(before.id()) || !before.id().equals(after.id()) || !before.id().equals(decision.orderId())
                || expected.orderVersion() != before.version() || decision.localVersion() != before.version()
                || decision.stateBefore() != before.state() || !decision.stateAfter().equals(Optional.of(after.state()))
                || after.version() - before.version() != 1 || !after.updatedAt().equals(decision.observedAt())
                || !before.brokerOrderId().equals(brokerId) || !after.brokerOrderId().equals(brokerId)
                || !before.brokerCorrelationId().equals(after.brokerCorrelationId()) || !before.createdAt().equals(after.createdAt())
                || !before.failureCategory().equals(after.failureCategory()) || after.updatedAt().isBefore(before.updatedAt())
                || !original.idempotencyKey().equals(settled.idempotencyKey())
                || !original.instrumentId().equals(settled.instrumentId()) || original.side() != settled.side()
                || original.product() != settled.product() || original.variety() != settled.variety()) {
            throw new OrderCommandValidationException("ORDER_MUTATION_RECONCILIATION_BINDING_MISMATCH");
        }
        try {
            before.state().transitionTo(after.state());
        } catch (IllegalStateException invalid) {
            throw new OrderCommandValidationException("ORDER_MUTATION_RECONCILIATION_BINDING_MISMATCH");
        }
        boolean valid = switch (terminal) {
            case APPLIED -> switch (expected.command()) {
                case ModifyOrder command -> command.orderType() == settled.orderType() && command.quantity() == settled.quantity()
                        && command.limitPrice().equals(settled.limitPrice()) && command.triggerPrice().equals(settled.triggerPrice())
                        && command.disclosedQuantity() == settled.disclosedQuantity() && command.validity() == settled.validity();
                case CancelOrder ignored -> after.state() == OrderState.CANCELLED && original.equals(settled);
                default -> false;
            };
            case SUPERSEDED -> after.state().terminal() && original.equals(settled);
            default -> false;
        };
        if (!valid) throw new OrderCommandValidationException("ORDER_MUTATION_TERMINAL_STATUS_INVALID");
    }

    private static boolean samePending(Attempt expected, Attempt stored) {
        return stored.status() == Status.PENDING && stored.orderId().equals(expected.orderId())
                && stored.orderVersion() == expected.orderVersion() && stored.brokerOrderId().equals(expected.brokerOrderId())
                && stored.approvalId().equals(expected.approvalId()) && stored.command().equals(expected.command())
                && stored.claimedAt().equals(expected.claimedAt().truncatedTo(ChronoUnit.MICROS));
    }

    private boolean writeTerms(OrderRecord order) {
        var command = order.command();
        return jdbc.update("""
                UPDATE trading.orders SET order_type=?, quantity=?, validity=?, limit_price=?, trigger_price=?, disclosed_quantity=?
                WHERE order_id=? AND version=? AND broker_order_id=?
                """, command.orderType().name(), command.quantity(), command.validity().name(), command.limitPrice().orElse(null),
                command.triggerPrice().orElse(null), command.disclosedQuantity(), order.id().value(), order.version(),
                order.brokerOrderId().orElseThrow()) == 1;
    }

    private boolean markClosed(Attempt expected, Status terminal, Instant now, UUID reconciliationId) {
        return jdbc.update("""
                UPDATE trading.order_mutations SET status=?, closed_at=?, reconciliation_id=?
                WHERE idempotency_key=? AND order_id=? AND order_version=? AND broker_order_id=? AND approval_id=?
                    AND claimed_at=? AND status='PENDING'
                    AND EXISTS (SELECT 1 FROM trading.order_idempotency
                                WHERE idempotency_key=? AND order_id=? AND command_fingerprint=?)
                """, terminal.name(), timestamp(now), reconciliationId, expected.key(), expected.orderId().value(), expected.orderVersion(),
                expected.brokerOrderId(), expected.approvalId(), timestamp(expected.claimedAt()), expected.key(),
                expected.orderId().value(), fingerprint(expected.command())) == 1;
    }

    private Attempt map(ResultSet row, int ignored) throws SQLException {
        try {
            var id = new OrderId(row.getObject("order_id", UUID.class));
            String key = row.getString("idempotency_key");
            OrderCommand command = switch (row.getString("command_kind")) {
                case "MODIFY" -> new ModifyOrder(key, id, OrderType.valueOf(row.getString("order_type")), row.getLong("quantity"),
                        Optional.ofNullable(row.getBigDecimal("limit_price")), Optional.ofNullable(row.getBigDecimal("trigger_price")),
                        row.getLong("disclosed_quantity"), OrderValidity.valueOf(row.getString("validity")));
                case "CANCEL" -> new CancelOrder(key, id);
                default -> throw new IllegalArgumentException("Invalid order mutation command kind");
            };
            if (!fingerprint(command).equals(row.getString("command_fingerprint"))) {
                throw new IllegalArgumentException("Invalid order mutation digest");
            }
            return new Attempt(command, id, row.getLong("order_version"), row.getString("broker_order_id"),
                    row.getObject("approval_id", UUID.class), row.getTimestamp("claimed_at").toInstant(),
                    Status.valueOf(row.getString("status")));
        } catch (IllegalArgumentException | NullPointerException invalid) {
            throw new IllegalStateException("ORDER_MUTATION_RECEIPT_CORRUPT");
        }
    }

    private static Timestamp timestamp(Instant time) {
        return Timestamp.from(time.truncatedTo(ChronoUnit.MICROS));
    }

    private static String fingerprint(OrderCommand command) {
        String payload = switch (command) {
            case ModifyOrder modify -> String.join("\n", "order-mutation:v1", "MODIFY", modify.idempotencyKey(),
                    modify.orderId().value().toString(), modify.orderType().name(), Long.toString(modify.quantity()),
                    modify.limitPrice().map(BigDecimal::toString).orElse(""), modify.triggerPrice().map(BigDecimal::toString).orElse(""),
                    Long.toString(modify.disclosedQuantity()), modify.validity().name());
            case CancelOrder cancel -> String.join("\n", "order-mutation:v1", "CANCEL", cancel.idempotencyKey(), cancel.orderId().value().toString());
            default -> throw new OrderCommandValidationException("ORDER_MUTATION_COMMAND_INVALID");
        };
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(payload.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException("ORDER_MUTATION_DIGEST_UNAVAILABLE", unavailable);
        }
    }
}
