package com.kitehybrid.platform.operator.application;

import com.kitehybrid.platform.broker.domain.read.BrokerTrade;
import com.kitehybrid.platform.broker.domain.read.TradingReadTypes.Product;
import com.kitehybrid.platform.broker.domain.read.TradingReadTypes.Side;
import com.kitehybrid.platform.historical.domain.TradingCalendar;
import com.kitehybrid.platform.operator.application.ApprovedEodLedgerSource.Ledger;
import com.kitehybrid.platform.operator.application.ApprovedEodLedgerSource.Snapshot;
import com.kitehybrid.platform.operator.application.CandidateOrderLifecycle.Candidate;
import com.kitehybrid.platform.operator.application.GuardedAccountEodReadiness.CloseScope;
import com.kitehybrid.platform.operator.application.GuardedAccountEodReadiness.EntryBasis;
import com.kitehybrid.platform.operator.application.IntradayProtectiveExitService.PositionKey;
import com.kitehybrid.platform.operator.application.JavaOwnedEodRosterSource.AccountEvidence;
import com.kitehybrid.platform.operator.application.JavaOwnedEodRosterSource.Position;
import com.kitehybrid.platform.order.domain.OrderRecord;
import com.kitehybrid.platform.order.domain.OrderState;
import com.kitehybrid.platform.order.domain.command.OrderSide;
import com.kitehybrid.platform.shared.domain.Identifiers.InstrumentId;
import com.kitehybrid.platform.shared.domain.Identifiers.OrderId;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/** Builds V26 inventory from Java acquisitions and their reconciled entry fills. */
public final class ReconciledEodInventory implements Ledger {
    @FunctionalInterface
    public interface Source {
        /** Read one approved frozen revision for this scope, including the complete reconciled entry fills. */
        Optional<FrozenInventory> readApproved(CloseScope scope);
    }

    /**
     * The independent acquisition inventory and count include all acquired positions for the dated session,
     * including flat positions and positions that never received a protective claim.
     */
    public record FrozenInventory(CloseScope scope, String calendarFingerprint, Instant capturedAt,
                                  int ownedEntryCount, List<Candidate> ownedEntries,
                                  List<ReconciledEntry> reconciledEntries) {
        public FrozenInventory {
            Objects.requireNonNull(scope);
            Objects.requireNonNull(calendarFingerprint);
            Objects.requireNonNull(capturedAt);
            ownedEntries = List.copyOf(ownedEntries);
            reconciledEntries = List.copyOf(reconciledEntries);
        }
    }

    /** The settled order, cumulative executed units and complete canonical fills at one reconciliation checkpoint. */
    public record ReconciledEntry(CloseScope scope, OrderRecord order, Instant reconciledAt, long filledUnits,
                                  List<BrokerTrade> fills) {
        public ReconciledEntry {
            Objects.requireNonNull(scope);
            Objects.requireNonNull(order);
            Objects.requireNonNull(reconciledAt);
            fills = List.copyOf(fills);
        }
    }

    private final Source source;
    private final TradingCalendar calendar;
    private final Clock clock;

    public ReconciledEodInventory(Source source, TradingCalendar calendar, Clock clock) {
        this.source = Objects.requireNonNull(source);
        this.calendar = Objects.requireNonNull(calendar);
        this.clock = Objects.requireNonNull(clock);
    }

    @Override
    public Optional<Snapshot> readApproved(CloseScope scope) {
        if (scope == null) return Optional.empty();
        try {
            var sessions = calendar.day(scope.tradingDate()).sessions();
            if (sessions.size() != 1) return Optional.empty();
            var session = sessions.getFirst();
            var open = scope.tradingDate().atTime(session.open()).atZone(TradingCalendar.NSE_ZONE).toInstant();
            var close = scope.tradingDate().atTime(session.close()).atZone(TradingCalendar.NSE_ZONE).toInstant();
            if (clock.instant().isBefore(close)) return Optional.empty();

            var frozen = source.readApproved(scope).orElse(null);
            if (frozen == null || !scope.equals(frozen.scope()) || !calendar.fingerprint().equals(frozen.calendarFingerprint())
                    || frozen.capturedAt().isBefore(close) || frozen.capturedAt().isAfter(clock.instant())
                    || frozen.ownedEntryCount() <= 0 || frozen.ownedEntryCount() != frozen.ownedEntries().size()
                    || frozen.ownedEntryCount() != frozen.reconciledEntries().size()) return Optional.empty();

            return assemble(frozen, open, close);
        } catch (RuntimeException unavailable) {
            return Optional.empty();
        }
    }

    private static Optional<Snapshot> assemble(FrozenInventory frozen, Instant open, Instant close) {
        var scope = frozen.scope();
        var owned = new HashMap<OrderId, Candidate>();
        var instruments = new HashSet<InstrumentId>();
        for (var candidate : frozen.ownedEntries()) {
            var terms = candidate.initialTerms();
            if (!scope.accountId().equals(candidate.accountId()) || !scope.sessionId().equals(candidate.sessionId())
                    || terms.side() != OrderSide.BUY || terms.disclosedQuantity() > terms.quantity()
                    || owned.putIfAbsent(candidate.orderId(), candidate) != null
                    || !instruments.add(terms.instrumentId())) return Optional.empty();
        }

        var inventory = Set.copyOf(owned.keySet());
        var brokerOrders = new HashSet<String>();
        var positions = new ArrayList<Position>();
        for (var checkpoint : frozen.reconciledEntries()) {
            var order = checkpoint.order();
            var candidate = owned.remove(order.id());
            if (!scope.equals(checkpoint.scope()) || candidate == null || checkpoint.filledUnits() <= 0
                    || checkpoint.reconciledAt().isBefore(order.updatedAt())
                    || checkpoint.reconciledAt().isAfter(frozen.capturedAt())
                    || (order.state() == OrderState.CANCELLED && checkpoint.filledUnits() >= order.command().quantity())) {
                return Optional.empty();
            }

            var basis = new EntryBasis(order.version(), checkpoint.filledUnits());
            if (!JavaOwnedEodRosterSource.matchesEntry(candidate, basis, order, open, close, frozen.capturedAt())
                    || !brokerOrders.add(order.brokerOrderId().orElseThrow())
                    || !matchesFills(checkpoint, close)) return Optional.empty();
            var position = new PositionKey(scope.accountId(), candidate.initialTerms().instrumentId(), scope.tradingDate());
            positions.add(new Position(position, candidate, basis));
        }

        var evidence = new AccountEvidence(scope, frozen.calendarFingerprint(), frozen.capturedAt(), inventory, positions);
        return Optional.of(new Snapshot(evidence, frozen.ownedEntryCount()));
    }

    private static boolean matchesFills(ReconciledEntry checkpoint, Instant close) {
        var order = checkpoint.order();
        var brokerOrderId = order.brokerOrderId().orElseThrow();
        var tradeIds = new HashSet<String>();
        long units = 0;
        for (var fill : checkpoint.fills()) {
            if (!brokerOrderId.equals(fill.brokerOrderId()) || !order.command().instrumentId().equals(fill.instrumentId())
                    || fill.side() != Side.BUY || fill.product() != Product.INTRADAY || fill.price().signum() <= 0
                    || !fill.filledAt().isBefore(close)
                    || !withinOrderCheckpoint(fill.filledAt(), order.createdAt(), checkpoint.reconciledAt())
                    || fill.exchangeTimestamp().filter(at ->
                        !withinOrderCheckpoint(at, order.createdAt(), checkpoint.reconciledAt())).isPresent()
                    || !tradeIds.add(fill.brokerTradeId()) || fill.quantity() > checkpoint.filledUnits() - units) {
                return false;
            }
            units += fill.quantity();
        }
        return units == checkpoint.filledUnits();
    }

    private static boolean withinOrderCheckpoint(Instant time, Instant createdAt, Instant reconciledAt) {
        // Whole-second broker observations cannot distinguish ordering within that second.
        var earliest = time.getNano() == 0 ? createdAt.truncatedTo(ChronoUnit.SECONDS) : createdAt;
        return !time.isBefore(earliest) && !time.isAfter(reconciledAt);
    }
}
