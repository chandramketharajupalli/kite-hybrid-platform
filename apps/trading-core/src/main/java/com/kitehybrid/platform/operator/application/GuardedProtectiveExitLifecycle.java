package com.kitehybrid.platform.operator.application;

import com.kitehybrid.platform.historical.domain.TradingCalendar;
import com.kitehybrid.platform.operator.application.CandidateOrderLifecycle.AccountApprovals;
import com.kitehybrid.platform.operator.application.CandidateOrderLifecycle.Candidate;
import com.kitehybrid.platform.operator.application.CandidateOrderLifecycle.Operation;
import com.kitehybrid.platform.operator.application.GuardedProtectiveExitStore.Link;
import com.kitehybrid.platform.operator.application.GuardedProtectiveExitStore.Snapshot;
import com.kitehybrid.platform.operator.application.IntradayProtectiveExitService.PositionKey;
import com.kitehybrid.platform.operator.application.ProtectiveExitReconciler.Observation;
import com.kitehybrid.platform.operator.application.ProtectiveExitStore.Reconciliation;
import com.kitehybrid.platform.order.application.OrderRepository;
import com.kitehybrid.platform.order.domain.command.PlaceOrder;
import com.kitehybrid.platform.shared.application.ExecutionSession;
import com.kitehybrid.platform.shared.domain.Identifiers.OrderId;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Predicate;

/** Internal guarded reconciliation of a separately admitted, correlated protective order. */
public final class GuardedProtectiveExitLifecycle {
    public enum EodReadiness { UNVERIFIED, BEFORE_CLOSE, EXPOSURE_REMAINS, FLAT_RECONCILED }

    private final Candidate entry;
    private final Optional<OrderId> exitOrderId;
    private final CandidateOrderScope scope;
    private final GuardedProtectiveExitStore store;
    private final ProtectiveExitReconciler reconciler;
    private final Clock clock;

    public GuardedProtectiveExitLifecycle(Candidate entry, OrderId exitOrderId, OrderRepository orders,
                                        ExecutionSession session, AccountApprovals approvals,
                                        GuardedProtectiveExitStore store, Clock clock, Duration maxAge) {
        this(entry, Optional.of(exitOrderId), orders, session, approvals, store, clock, maxAge);
    }

    public GuardedProtectiveExitLifecycle(Candidate entry, OrderRepository orders, ExecutionSession session,
                                        AccountApprovals approvals, GuardedProtectiveExitStore store,
                                        Clock clock, Duration maxAge) {
        this(entry, Optional.empty(), orders, session, approvals, store, clock, maxAge);
    }

    private GuardedProtectiveExitLifecycle(Candidate entry, Optional<OrderId> exitOrderId, OrderRepository orders,
                                         ExecutionSession session, AccountApprovals approvals,
                                         GuardedProtectiveExitStore store, Clock clock, Duration maxAge) {
        this.entry = Objects.requireNonNull(entry);
        this.exitOrderId = Objects.requireNonNull(exitOrderId);
        this.scope = new CandidateOrderScope(entry, orders, session, approvals, clock);
        this.store = Objects.requireNonNull(store);
        this.clock = Objects.requireNonNull(clock);
        this.reconciler = new ProtectiveExitReconciler(store, session, clock, maxAge);
    }

    public Reconciliation reconcile(LocalDate tradingDate, Observation observation) {
        Objects.requireNonNull(observation);
        return link(tradingDate, Operation.RECONCILE_PROTECTIVE_EXIT)
                .map(link -> reconcile(link, observation)).orElse(Reconciliation.IGNORED);
    }

    private Reconciliation reconcile(Link link, Observation observation) {
        return store.reconcileGuarded(link, snapshot -> {
            var order = observation.order();
            var terms = snapshot.exitOrder().command();
            if (!link.equals(snapshot.link()) || !order.orderType().name().equals(terms.orderType().name())
                    || !matchesPrice(terms, order.price())
                    || link.entry().brokerOrderId().filter(order.brokerOrderId()::equals).isPresent()
                    || order.exchangeUpdatedAt().filter(at -> !at.isBefore(snapshot.exitOrder().updatedAt())).isEmpty()) {
                return Optional.empty();
            }
            var confirmed = reconciler.inspect(link.position(), snapshot.attempt(), observation);
            if (confirmed.isPresent()) {
                scope.authorize(link.entry(), Operation.RECONCILE_PROTECTIVE_EXIT, Optional.of(terms));
            }
            return confirmed;
        });
    }

    public Optional<Snapshot> read(LocalDate tradingDate) {
        return link(tradingDate, Operation.READ_PROTECTIVE_EXIT).flatMap(this::read);
    }

    Candidate candidate() {
        return entry;
    }

    /** Close evidence for this reviewed position, based on one authorized committed snapshot. */
    public EodReadiness eodReadiness(LocalDate tradingDate, TradingCalendar calendar) {
        return eodReadiness(tradingDate, calendar, snapshot -> true);
    }

    EodReadiness eodReadiness(LocalDate tradingDate, TradingCalendar calendar, long entryVersion, long openedUnits) {
        return eodReadiness(tradingDate, calendar, snapshot -> snapshot.link().entry().version() == entryVersion
                && snapshot.attempt().reduction().quantity() == openedUnits);
    }

    private EodReadiness eodReadiness(LocalDate tradingDate, TradingCalendar calendar, Predicate<Snapshot> matchesEntry) {
        try {
            var sessions = calendar.day(tradingDate).sessions();
            if (sessions.size() != 1) return EodReadiness.UNVERIFIED;
            var session = sessions.getFirst();
            var open = tradingDate.atTime(session.open()).atZone(TradingCalendar.NSE_ZONE).toInstant();
            var close = tradingDate.atTime(session.close()).atZone(TradingCalendar.NSE_ZONE).toInstant();
            var snapshot = read(tradingDate).orElse(null);
            if (snapshot == null || !matchesEntry.test(snapshot)) return EodReadiness.UNVERIFIED;
            var attempt = snapshot.attempt();
            var now = clock.instant();
            if (!calendar.fingerprint().equals(attempt.reduction().window().calendarFingerprint())
                    || attempt.startedAt().isBefore(open) || !attempt.startedAt().isBefore(close)
                    || snapshot.exitOrder().updatedAt().isAfter(now)
                    || attempt.confirmed().stream().flatMap(confirmed -> confirmed.fills().stream())
                            .anyMatch(fill -> !fill.filledAt().isBefore(close))) {
                return EodReadiness.UNVERIFIED;
            }
            if (now.isBefore(close)) return EodReadiness.BEFORE_CLOSE;
            return snapshot.remainingUnits() == 0 ? EodReadiness.FLAT_RECONCILED : EodReadiness.EXPOSURE_REMAINS;
        } catch (RuntimeException unavailable) {
            return EodReadiness.UNVERIFIED;
        }
    }

    private Optional<Snapshot> read(Link link) {
        var snapshot = store.readGuarded(link).filter(current -> link.equals(current.link()));
        if (snapshot.isPresent()) {
            scope.authorize(link.entry(), Operation.READ_PROTECTIVE_EXIT,
                    Optional.of(snapshot.orElseThrow().exitOrder().command()));
        }
        return snapshot;
    }

    private Optional<Link> link(LocalDate date, Operation operation) {
        var position = new PositionKey(entry.accountId(), entry.initialTerms().instrumentId(), date);
        var order = scope.current();
        scope.authorize(order, operation, Optional.empty());
        return exitOrderId.or(() -> store.boundExitOrder(position, order.id(), order.version(), entry.sessionId()))
                .map(id -> new Link(position, order, entry.sessionId(), id));
    }

    private static boolean matchesPrice(PlaceOrder order, BigDecimal observed) {
        return order.limitPrice().map(price -> price.compareTo(observed) == 0).orElseGet(() -> observed.signum() == 0);
    }
}
