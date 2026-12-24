package com.kitehybrid.platform.orb.application;

import com.kitehybrid.platform.instrument.domain.Instrument;
import com.kitehybrid.platform.orb.domain.NiftyOrbEntryRisk.Scope;
import com.kitehybrid.platform.orb.domain.NiftyOrbStrategy.Range;
import com.kitehybrid.platform.order.domain.command.PlaceOrder;
import com.kitehybrid.platform.shared.domain.BrokerCorrelationId;
import com.kitehybrid.platform.shared.domain.Identifiers.OrderId;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/** All dispatch claims and reconciled fills survive a worker replacement. */
public record NiftyOrbSession(long version, Scope scope, Range range, Instrument contract,
                             Instant entryTimeout, Map<Leg, Order> orders, Set<Leg> cancelClaims,
                             Optional<ExitReason> exitReason, Instant lastReview, boolean closed) {
    public enum Leg { ENTRY, STOP, EXIT }
    public enum ExitReason { STOP, TARGET, FALSE_BREAKOUT, HALT, EOD }
    public enum Status {
        AWAITING_ACK, WORKING, FILLED, CANCELLED, REJECTED;
        public boolean terminal() { return this == FILLED || this == CANCELLED || this == REJECTED; }
    }

    public record Fill(String tradeId, long units, BigDecimal price, Instant executedAt) {
        public Fill {
            if (tradeId == null || tradeId.isBlank() || units <= 0 || price.signum() <= 0) {
                throw new IllegalArgumentException("Invalid fill");
            }
            price = price.stripTrailingZeros();
            Objects.requireNonNull(executedAt);
        }
    }

    public record Order(OrderId id, PlaceOrder command, Instant claimedAt, BrokerCorrelationId correlationId,
                        Optional<String> brokerId, Status status, List<Fill> fills) {
        public Order {
            Objects.requireNonNull(id);
            Objects.requireNonNull(command);
            Objects.requireNonNull(claimedAt);
            Objects.requireNonNull(correlationId);
            Objects.requireNonNull(brokerId);
            Objects.requireNonNull(status);
            fills = List.copyOf(fills);
        }
        public long filled() {
            long units = 0;
            for (Fill fill : fills) units = Math.addExact(units, fill.units());
            return units;
        }
        public BigDecimal filledValue() {
            return fills.stream().map(fill -> fill.price().multiply(BigDecimal.valueOf(fill.units())))
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
        }
        boolean rejectedWithoutBrokerId() {
            return status == Status.REJECTED && brokerId.isEmpty() && fills.isEmpty();
        }
        boolean matchesBrokerTime(Instant at) {
            // Kite order/trade timestamps can omit fractional seconds. Identity remains bound by the durable tag.
            Instant floor = at.getNano() == 0 ? claimedAt.truncatedTo(ChronoUnit.SECONDS) : claimedAt;
            return !at.isBefore(floor);
        }
    }

    public NiftyOrbSession {
        Objects.requireNonNull(scope);
        Objects.requireNonNull(range);
        Objects.requireNonNull(contract);
        Objects.requireNonNull(entryTimeout);
        Objects.requireNonNull(exitReason);
        Objects.requireNonNull(lastReview);
        orders = Map.copyOf(orders);
        cancelClaims = Set.copyOf(cancelClaims);
        if (version < 1 || !range.date().equals(scope.tradingDay()) || !orders.containsKey(Leg.ENTRY)
                || !orders.keySet().containsAll(cancelClaims)) {
            throw new IllegalArgumentException("Invalid ORB session state");
        }
    }

    public long ownedUnits() {
        long owned = orders.get(Leg.ENTRY).filled();
        for (Leg leg : List.of(Leg.STOP, Leg.EXIT)) {
            Order order = orders.get(leg);
            if (order != null) owned = Math.subtractExact(owned, order.filled());
        }
        return owned;
    }

    public boolean confirmsFlat() {
        return ownedUnits() == 0 && orders.values().stream().allMatch(order -> order.status().terminal());
    }

    /** Rejects identifier collisions across legs, including repeated broker trades. */
    boolean distinctEvidenceIds() {
        var ordersSeen = new HashSet<String>();
        var fillsSeen = new HashSet<String>();
        var correlationsSeen = new HashSet<BrokerCorrelationId>();
        for (Order order : orders.values()) {
            if (!correlationsSeen.add(order.correlationId())) return false;
            if (order.brokerId().isPresent() && !ordersSeen.add(order.brokerId().orElseThrow())) return false;
            for (Fill fill : order.fills()) if (!fillsSeen.add(fill.tradeId())) return false;
        }
        return true;
    }
}
