package com.kitehybrid.platform.paper.application;

import com.kitehybrid.platform.paper.domain.*;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.Duration;
import java.time.LocalTime;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Map;
import java.util.HashMap;
import java.util.function.Predicate;
import java.util.function.Supplier;
import com.kitehybrid.platform.shared.domain.Identifiers.InstrumentId;

/** Read-only coherent projections. Missing marks are unavailable, never zero-valued valuations. */
public final class PaperMonitoringService {
    private final PaperLedgerRepository repository;
    private final Clock clock;
    private final Predicate<PaperRiskControl> recovered;
    private final Supplier<Map<InstrumentId, PaperAdmissionPolicy.Mark>> marks;
    public PaperMonitoringService(PaperLedgerRepository repository, Clock clock,
                                  Predicate<PaperRiskControl> recovered) {
        this(repository, clock, recovered, Map::of);
    }
    public PaperMonitoringService(PaperLedgerRepository repository, Clock clock,
            Predicate<PaperRiskControl> recovered, Supplier<Map<InstrumentId, PaperAdmissionPolicy.Mark>> marks) {
        this.repository = Objects.requireNonNull(repository);
        this.clock = Objects.requireNonNull(clock);
        this.recovered = Objects.requireNonNull(recovered);
        this.marks = Objects.requireNonNull(marks);
    }
    public record Capital(String currency, String contributed, String cash, String reserved, String available) { }
    public record Position(String instrumentId, long units, long reservedUnits, String inventoryCost) { }
    public record Order(String orderId, String instrumentId, String side, long units, String state, Instant recordedAt) { }
    public record Fill(String fillId, String orderId, String instrumentId, String side, long units,
                       String price, String charges, Instant filledAt) { }
    public record Pnl(String realizedNet, String unrealized, String equity, String valuationStatus) { }
    public record Daily(Instant sessionOpensAt, Instant entryCutoff, Instant exitDeadline,
                        String realizedNet, String netMarked, String valuationStatus) { }
    public record Risk(boolean policyPresent, boolean emergencyStop, boolean riskHalt,
                       boolean entriesAuthorized, boolean reductionsAuthorized, boolean unresolvedEod,
                       String recoveryStatus, long controlRevision) { }
    public record Health(String reconciliation, long journalSequence, long accountRevision,
                         String storage, boolean liveExecutionAuthorized) { }
    public record Session(String status, String tradingDay, String timezone, String phase, Instant opensAt,
                          Instant entryCutoff, Instant cancelEntries, Instant initiateExits, Instant targetDeadline,
                          Instant marketClose, String calendarFingerprint, boolean unresolvedEod, String closeProofStatus) { }
    public record Snapshot(String schemaVersion, String scope, String accountId, Instant observedAt,
                           Capital capital, List<Position> positions, List<Order> orders, List<Fill> fills,
                           Pnl pnl, Daily dailyPerformance, Risk risk, Session session, Health health) { }

    public Snapshot read(PaperAccount.Id requested) {
        return repository.inAccountTransaction(requested, locked -> {
            var state = locked.snapshot();
            if (!requested.equals(state.account().id())) throw new IllegalStateException("PAPER_MONITORING_UNAVAILABLE");
            var entries = List.copyOf(locked.journal());
            var checked = PaperJournalReplay.reconcile(locked.genesis(), entries, state);
            var control = locked.riskControl().orElse(null);
            if (control != null && !requested.equals(control.accountId()))
                throw new IllegalStateException("PAPER_MONITORING_UNAVAILABLE");
            var account = state.account();
            var now = clock.instant();
            if (entries.stream().anyMatch(e -> e.recordedAt().isAfter(now))
                    || control != null && control.updatedAt().isAfter(now))
                throw new IllegalStateException("PAPER_MONITORING_UNAVAILABLE");
            var positions = state.positions().values().stream().filter(p -> p.quantity() > 0).sorted(Comparator.comparing(p -> p.instrumentId().value().toString()))
                    .map(p -> new Position(p.instrumentId().value().toString(), p.quantity(), p.reservedSellUnits(), money(p.inventoryCost()))).toList();
            var orders = state.orders().values().stream().sorted(Comparator.comparing(p -> p.id().value().toString()))
                    .map(o -> new Order(o.id().value().toString(), o.instrumentId().value().toString(), o.side().name(), o.quantity(), o.state().name(), o.recordedAt())).toList();
            var fills = state.fills().values().stream().sorted(Comparator.comparing(PaperFill::filledAt).thenComparing(f -> f.id().toString()))
                    .map(f -> new Fill(f.id().toString(), f.orderId().value().toString(), f.instrumentId().value().toString(), f.side().name(), f.quantity(), money(f.price()), money(f.syntheticCharges()), f.filledAt())).toList();
            String dailyRealized = null;
            if (control != null) {
                var beforeSession = entries.stream().filter(e -> e.recordedAt().isBefore(control.session().opensAt())).toList();
                var opening = PaperJournalReplay.replay(locked.genesis(), beforeSession);
                dailyRealized = money(account.realizedNetPnl().subtract(opening.account().realizedNetPnl()));
            }
            var pnl = valuation(state, control, now);
            var daily = control == null ? new Daily(null, null, null, null, null, "SESSION_UNAVAILABLE")
                    : new Daily(control.session().opensAt(), control.session().entryCutoff(), control.session().exitDeadline(), dailyRealized,
                            pnl.equity() == null ? null : money(new BigDecimal(pnl.equity()).subtract(control.session().openingEquity())), pnl.valuationStatus());
            var risk = control == null ? new Risk(false, true, true, false, false, true, "RECOVERY_REQUIRED", -1)
                    : new Risk(true, control.emergencyStop(), control.riskHalt(), control.entriesAuthorized(), control.reductionsAuthorized(),
                            control.unresolvedEod(), recovered.test(control) ? "RECOVERED" : "RECOVERY_REQUIRED", control.revision());
            return new Snapshot("PaperMonitoring.v1", "SYNTHETIC_PAPER_ONLY", requested.value().toString(), now,
                    new Capital("INR", money(account.contributedCapital()), money(account.cash()), money(account.reservedCash()), money(account.availableCash())),
                    positions, orders, fills, pnl, daily, risk, session(locked,control,now,checked),
                    new Health("MATCH", checked.sequence(), account.revision(), "ACCOUNT_TRANSACTION", false));
        });
    }
    private Session session(PaperLedgerRepository.LockedAccount locked, PaperRiskControl control, Instant now,
                            PaperJournalReplay.Reconciliation checked) {
        var zone = com.kitehybrid.platform.historical.domain.TradingCalendar.NSE_ZONE;
        if (control == null || control.calendarFingerprint().isEmpty())
            return new Session("UNAVAILABLE",null,zone.getId(),null,null,null,null,null,null,null,null,true,"UNAVAILABLE");
        var day = control.session().opensAt().atZone(zone).toLocalDate();
        var schedule = new PaperSessionSchedule(control.calendarFingerprint(),control.policy().approvalReference(),
                control.session().opensAt(),control.session().entryCutoff(),day.atTime(LocalTime.of(15,0)).atZone(zone).toInstant(),
                day.atTime(LocalTime.of(15,10)).atZone(zone).toInstant(),day.atTime(LocalTime.of(15,15)).atZone(zone).toInstant(),
                control.session().exitDeadline(),control.session().openingEquity());
        String proofStatus;
        try {
            var proof = locked.sessionClose(day);
            if (proof.isPresent() && (!proof.get().accountId().equals(control.accountId())
                    || !proof.get().calendarFingerprint().equals(control.calendarFingerprint())
                    || !proof.get().sessionDay().equals(day))) throw new IllegalStateException("PAPER_MONITORING_UNAVAILABLE");
            proofStatus = proof.isEmpty() ? "MISSING" : proof.get().ledgerRevision() == checked.revision()
                    && proof.get().ledgerStateHash().equals(checked.stateHash())
                    && proof.get().marketClose().equals(schedule.marketClose()) ? "PRESENT" : "INVALIDATED";
        } catch (UnsupportedOperationException unsupported) { proofStatus = "UNAVAILABLE"; }
        return new Session("AVAILABLE",day.toString(),zone.getId(),schedule.phase(now).name(),schedule.earliestEntry(),
                schedule.entryCutoff(),schedule.cancelEntries(),schedule.initiateExits(),schedule.targetDeadline(),schedule.marketClose(),
                schedule.calendarFingerprint(),control.unresolvedEod(),proofStatus);
    }
    private Pnl valuation(PaperLedger state, PaperRiskControl control, Instant now) {
        String realized = money(state.account().realizedNetPnl());
        if (state.positions().values().stream().noneMatch(p -> p.quantity() > 0))
            return new Pnl(realized, "0", money(state.account().cash()), "LEDGER_FLAT");
        try {
            if (control == null || control.policy().limits().marketDataMaxAge().isZero())
                return new Pnl(realized, null, null, "MARKS_UNAVAILABLE");
            var supplied = Map.copyOf(marks.get());
            var prices = new HashMap<InstrumentId,BigDecimal>();
            for (var position : state.positions().values()) {
                if (position.quantity() == 0) continue;
                var mark = supplied.get(position.instrumentId());
                if (mark == null || mark.observedAt().isAfter(now)
                        || Duration.between(mark.observedAt(),now).compareTo(control.policy().limits().marketDataMaxAge()) > 0)
                    return new Pnl(realized, null, null, "MARKS_UNAVAILABLE");
                prices.put(position.instrumentId(),mark.price());
            }
            var value = state.valueAtSuppliedMarks(prices);
            return new Pnl(realized, money(value.unrealizedNetOfEntryCharges().orElseThrow()),
                    money(value.equity().orElseThrow()), "FRESH_SYNTHETIC_MARKS");
        } catch (RuntimeException unavailable) { return new Pnl(realized, null, null, "MARKS_UNAVAILABLE"); }
    }
    private static String money(BigDecimal value) { return value.toPlainString(); }
}
