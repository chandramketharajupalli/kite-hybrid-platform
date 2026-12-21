package com.kitehybrid.platform.operator.infrastructure;

import com.kitehybrid.platform.operator.application.CandidateOrderLifecycle.Candidate;
import com.kitehybrid.platform.operator.application.GuardedAccountEodReadiness.CloseScope;
import com.kitehybrid.platform.operator.infrastructure.PostgresFrozenEodInventorySource.OwnedEntry;
import com.kitehybrid.platform.operator.infrastructure.PostgresFrozenEodInventorySource.OwnershipReader;
import com.kitehybrid.platform.operator.infrastructure.PostgresFrozenEodInventorySource.OwnershipSnapshot;
import com.kitehybrid.platform.order.domain.command.OrderProduct;
import com.kitehybrid.platform.order.domain.command.OrderSide;
import com.kitehybrid.platform.order.domain.command.OrderType;
import com.kitehybrid.platform.order.domain.command.OrderValidity;
import com.kitehybrid.platform.order.domain.command.OrderVariety;
import com.kitehybrid.platform.order.domain.command.PlaceOrder;
import com.kitehybrid.platform.shared.domain.Identifiers.InstrumentId;
import com.kitehybrid.platform.shared.domain.Identifiers.OrderId;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** Reads approved ownership and settlement pins on the upstream snapshot's connection. */
public final class PostgresEodOwnershipReader implements OwnershipReader {
    private static final String HEADER = """
            /* EOD_APPROVED_OWNERSHIP_HEADER */
            SELECT snapshot_id, account_id, session_id, trading_date, calendar_fingerprint,
                   captured_at, approved_at, owned_entry_count
            FROM trading.eod_approved_ownership_snapshots
            WHERE account_id=? AND session_id=? AND trading_date=?
            """;
    private static final String ENTRIES = """
            /* EOD_APPROVED_OWNERSHIP_ENTRIES */
            SELECT snapshot_id, entry_order_id, instrument_id, initial_idempotency_key,
                   initial_quantity, initial_limit_price, initial_disclosed_quantity
            FROM trading.eod_approved_owned_entries
            WHERE snapshot_id=?
            ORDER BY entry_order_id
            """;
    private static final String PINS = """
            /* EOD_APPROVED_SETTLEMENT_PINS */
            SELECT snapshot_id, entry_order_id, settled_version, reconciliation_id, filled_units
            FROM trading.eod_approved_settlement_pins
            WHERE snapshot_id=?
            ORDER BY entry_order_id
            """;

    private record Header(UUID snapshotId, CloseScope scope, String calendarFingerprint, Instant capturedAt,
                          Instant approvedAt, int ownedEntryCount) {}

    private record Pin(OrderId orderId, long settledVersion, UUID reconciliationId, long filledUnits) {}

    @FunctionalInterface
    private interface Decoder<T> {
        T read(ResultSet row) throws SQLException;
    }

    private final Clock clock;

    public PostgresEodOwnershipReader(Clock clock) {
        this.clock = Objects.requireNonNull(clock);
    }

    public record Approval(UUID snapshotId, Instant approvedAt, OwnershipSnapshot ownership) {
        public Approval {
            Objects.requireNonNull(snapshotId);
            Objects.requireNonNull(approvedAt);
            Objects.requireNonNull(ownership);
        }
    }

    @Override
    public Optional<OwnershipSnapshot> readApproved(Connection connection, CloseScope scope) throws SQLException {
        return readApproval(connection, scope).map(Approval::ownership);
    }

    Optional<Approval> readApproval(Connection connection, CloseScope scope) throws SQLException {
        if (scope == null) return Optional.empty();
        try {
            return readSnapshot(connection, scope);
        } catch (IllegalArgumentException | NullPointerException invalid) {
            return Optional.empty();
        }
    }

    private Optional<Approval> readSnapshot(Connection connection, CloseScope scope) throws SQLException {
        var headers = query(connection, HEADER, 1, PostgresEodOwnershipReader::readHeader,
                scope.accountId(), scope.sessionId(), scope.tradingDate());
        if (headers.isEmpty()) return Optional.empty();
        var header = headers.getFirst();
        if (!scope.equals(header.scope()) || !validId(header.snapshotId())
                || !header.calendarFingerprint().matches("[a-f0-9]{64}") || header.ownedEntryCount() <= 0
                || header.approvedAt().isBefore(header.capturedAt()) || header.approvedAt().isAfter(clock.instant())) {
            return Optional.empty();
        }

        var candidates = query(connection, ENTRIES, header.ownedEntryCount(), row -> readCandidate(row, header),
                header.snapshotId());
        if (candidates.size() != header.ownedEntryCount()) return Optional.empty();
        var owned = new HashMap<OrderId, Candidate>();
        var instruments = new HashSet<InstrumentId>();
        for (var candidate : candidates) {
            if (owned.putIfAbsent(candidate.orderId(), candidate) != null
                    || !instruments.add(candidate.initialTerms().instrumentId())) return Optional.empty();
        }

        var pins = query(connection, PINS, header.ownedEntryCount(), row -> readPin(row, header.snapshotId()),
                header.snapshotId());
        if (pins.size() != header.ownedEntryCount()) return Optional.empty();

        var approved = new ArrayList<OwnedEntry>();
        var decisions = new HashSet<UUID>();
        for (var pin : pins) {
            var candidate = owned.remove(pin.orderId());
            if (candidate == null || pin.settledVersion() < 0 || pin.filledUnits() <= 0
                    || !validId(pin.reconciliationId()) || !decisions.add(pin.reconciliationId())) return Optional.empty();
            approved.add(new OwnedEntry(candidate, pin.settledVersion(), pin.reconciliationId(), pin.filledUnits()));
        }
        var ownership = new OwnershipSnapshot(scope, header.calendarFingerprint(), header.capturedAt(),
                header.ownedEntryCount(), approved);
        return Optional.of(new Approval(header.snapshotId(), header.approvedAt(), ownership));
    }

    private static Header readHeader(ResultSet row) throws SQLException {
        var scope = new CloseScope(row.getObject("account_id", UUID.class), row.getObject("session_id", UUID.class),
                row.getObject("trading_date", LocalDate.class));
        return new Header(row.getObject("snapshot_id", UUID.class), scope, row.getString("calendar_fingerprint"),
                row.getObject("captured_at", OffsetDateTime.class).toInstant(),
                row.getObject("approved_at", OffsetDateTime.class).toInstant(), row.getObject("owned_entry_count", Integer.class));
    }

    private static Candidate readCandidate(ResultSet row, Header header) throws SQLException {
        requireSnapshot(row, header.snapshotId());
        var order = row.getObject("entry_order_id", UUID.class);
        var instrument = row.getObject("instrument_id", UUID.class);
        long quantity = row.getObject("initial_quantity", Long.class);
        long disclosed = row.getObject("initial_disclosed_quantity", Long.class);
        var limitPrice = row.getBigDecimal("initial_limit_price");
        if (!validId(order) || !validId(instrument) || disclosed > quantity
                || limitPrice == null || limitPrice.signum() <= 0) throw invalid();

        var terms = new PlaceOrder(row.getString("initial_idempotency_key"), new InstrumentId(instrument),
                OrderSide.BUY, quantity, OrderType.LIMIT, OrderProduct.INTRADAY, OrderValidity.DAY,
                Optional.of(limitPrice), Optional.empty(), disclosed, OrderVariety.REGULAR);
        return new Candidate(header.scope().accountId(), header.scope().sessionId(), new OrderId(order), terms);
    }

    private static Pin readPin(ResultSet row, UUID snapshotId) throws SQLException {
        requireSnapshot(row, snapshotId);
        return new Pin(new OrderId(row.getObject("entry_order_id", UUID.class)), row.getObject("settled_version", Long.class),
                row.getObject("reconciliation_id", UUID.class), row.getObject("filled_units", Long.class));
    }

    private static void requireSnapshot(ResultSet row, UUID snapshotId) throws SQLException {
        if (!snapshotId.equals(row.getObject("snapshot_id", UUID.class))) throw invalid();
    }

    static boolean validId(UUID id) {
        return id != null && (id.getMostSignificantBits() != 0 || id.getLeastSignificantBits() != 0);
    }

    private static <T> List<T> query(Connection connection, String sql, int maxRows, Decoder<T> decoder, Object... args)
            throws SQLException {
        try (var statement = connection.prepareStatement(sql)) {
            for (int i = 0; i < args.length; i++) statement.setObject(i + 1, args[i]);
            try (var rows = statement.executeQuery()) {
                var results = new ArrayList<T>();
                while (rows.next()) {
                    if (results.size() == maxRows) throw invalid();
                    results.add(decoder.read(rows));
                }
                return results;
            }
        }
    }

    private static IllegalArgumentException invalid() {
        return new IllegalArgumentException("EOD_APPROVED_OWNERSHIP_INVALID");
    }
}
