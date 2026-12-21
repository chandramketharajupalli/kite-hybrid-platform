package com.kitehybrid.platform.operator.application;

import com.kitehybrid.platform.historical.domain.TradingCalendar;
import com.kitehybrid.platform.operator.application.CandidateOrderLifecycle.Candidate;
import com.kitehybrid.platform.operator.application.GuardedAccountEodReadiness.CloseScope;
import com.kitehybrid.platform.operator.application.GuardedAccountEodReadiness.EntryBasis;
import com.kitehybrid.platform.operator.application.GuardedAccountEodReadiness.Roster;
import com.kitehybrid.platform.operator.application.GuardedAccountEodReadiness.RosterSource;
import com.kitehybrid.platform.operator.application.IntradayProtectiveExitService.PositionKey;
import com.kitehybrid.platform.order.application.OrderRepository;
import com.kitehybrid.platform.order.domain.OrderRecord;
import com.kitehybrid.platform.order.domain.OrderState;
import com.kitehybrid.platform.order.domain.command.OrderSide;
import com.kitehybrid.platform.shared.application.ExecutionSession;
import com.kitehybrid.platform.shared.domain.Identifiers.InstrumentId;
import com.kitehybrid.platform.shared.domain.Identifiers.OrderId;
import java.time.Clock;
import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/** Verifies account membership and committed entry orders before publishing a close roster. */
public final class JavaOwnedEodRosterSource implements RosterSource {
    private static final Pattern BROKER_ORDER_ID = Pattern.compile("[A-Za-z0-9][A-Za-z0-9_.:-]{0,127}");

    public record Position(PositionKey position, Candidate entry, EntryBasis basis) {
        public Position {
            Objects.requireNonNull(position);
            Objects.requireNonNull(entry);
            Objects.requireNonNull(basis);
        }
    }

    /**
     * One frozen account capture. The owned entry IDs enumerate every position acquired for the
     * dated session, including those already flat or still awaiting a protective SELL. The
     * capture source obtains the entry IDs independently of the position details.
     */
    public record AccountEvidence(CloseScope scope, String calendarFingerprint, Instant capturedAt,
                                  Set<OrderId> ownedEntryOrders, List<Position> positions) {
        public AccountEvidence {
            Objects.requireNonNull(scope);
            Objects.requireNonNull(calendarFingerprint);
            Objects.requireNonNull(capturedAt);
            ownedEntryOrders = Set.copyOf(ownedEntryOrders);
            positions = List.copyOf(positions);
        }
    }

    @FunctionalInterface
    public interface EvidenceSource {
        /** Read a complete frozen capture from the Java-owned account ledger. */
        Optional<AccountEvidence> read(CloseScope scope);
    }

    private final EvidenceSource evidence;
    private final OrderRepository orders;
    private final ExecutionSession session;
    private final TradingCalendar calendar;
    private final Clock clock;

    public JavaOwnedEodRosterSource(EvidenceSource evidence, OrderRepository orders, ExecutionSession session,
                                    TradingCalendar calendar, Clock clock) {
        this.evidence = Objects.requireNonNull(evidence);
        this.orders = Objects.requireNonNull(orders);
        this.session = Objects.requireNonNull(session);
        this.calendar = Objects.requireNonNull(calendar);
        this.clock = Objects.requireNonNull(clock);
    }

    record VerifiedCapture(AccountEvidence capture, Roster roster) {}

    @Override
    public Optional<Roster> read(CloseScope scope) {
        return verifyCapture(scope, evidence).map(VerifiedCapture::roster);
    }

    /** Applies the same roster checks to trusted frozen ledger input before publication. */
    Optional<VerifiedCapture> verifyCapture(CloseScope scope, EvidenceSource source) {
        try {
            var sessionId = Optional.of(scope.sessionId());
            var sessions = calendar.day(scope.tradingDate()).sessions();
            if (sessions.size() != 1 || !sessionId.equals(session.executionIdentity())) return Optional.empty();

            var window = sessions.getFirst();
            var open = scope.tradingDate().atTime(window.open()).atZone(TradingCalendar.NSE_ZONE).toInstant();
            var close = scope.tradingDate().atTime(window.close()).atZone(TradingCalendar.NSE_ZONE).toInstant();
            if (clock.instant().isBefore(close)) return Optional.empty();

            var capture = source.read(scope).orElse(null);
            var fingerprint = calendar.fingerprint();
            if (capture == null || !scope.equals(capture.scope()) || !fingerprint.equals(capture.calendarFingerprint())
                    || capture.capturedAt().isBefore(close) || capture.capturedAt().isAfter(clock.instant())
                    || capture.ownedEntryOrders().isEmpty()
                    || capture.ownedEntryOrders().size() != capture.positions().size()) {
                return Optional.empty();
            }

            var unmatched = new HashSet<>(capture.ownedEntryOrders());
            var instruments = new HashSet<InstrumentId>();
            var entries = new HashMap<Candidate, EntryBasis>();
            for (var position : capture.positions()) {
                var key = position.position();
                var entry = position.entry();
                if (!scope.accountId().equals(key.accountId()) || !scope.tradingDate().equals(key.tradingDate())
                        || !scope.accountId().equals(entry.accountId()) || !scope.sessionId().equals(entry.sessionId())
                        || !key.instrumentId().equals(entry.initialTerms().instrumentId())
                        || entry.initialTerms().side() != OrderSide.BUY || !unmatched.remove(entry.orderId())
                        || !instruments.add(key.instrumentId())) {
                    return Optional.empty();
                }
                entries.put(entry, position.basis());
            }

            var brokerOrders = new HashSet<String>();
            for (var position : capture.positions()) {
                var entry = position.entry();
                var stored = orders.find(entry.orderId()).orElse(null);
                if (!matchesEntry(entry, position.basis(), stored, open, close, capture.capturedAt())
                        || !brokerOrders.add(stored.brokerOrderId().orElseThrow())) {
                    return Optional.empty();
                }
            }
            if (!sessionId.equals(session.executionIdentity())) return Optional.empty();
            return Optional.of(new VerifiedCapture(capture, new Roster(scope, fingerprint, capture.capturedAt(), entries)));
        } catch (RuntimeException unavailable) {
            return Optional.empty();
        }
    }

    private static boolean matchesEntry(Candidate entry, EntryBasis basis, OrderRecord order,
                                        Instant open, Instant close, Instant capturedAt) {
        return order != null && basis.entryVersion() == order.version()
                && CandidateOrderScope.matchesCandidateTerms(entry, order)
                && !order.createdAt().isBefore(open) && order.createdAt().isBefore(close)
                && !order.updatedAt().isAfter(capturedAt) && order.failureCategory().isEmpty()
                && order.brokerOrderId().filter(value -> BROKER_ORDER_ID.matcher(value).matches()).isPresent()
                && order.brokerCorrelationId().isPresent()
                && switch (order.state()) {
                    case FILLED -> basis.openedUnits() == order.command().quantity();
                    case CANCELLED -> basis.openedUnits() <= order.command().quantity();
                    default -> false;
                };
    }
}
