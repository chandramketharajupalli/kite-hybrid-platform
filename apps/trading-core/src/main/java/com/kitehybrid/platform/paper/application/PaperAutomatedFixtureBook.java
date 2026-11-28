package com.kitehybrid.platform.paper.application;

import com.kitehybrid.platform.shared.domain.Identifiers.InstrumentId;
import com.kitehybrid.platform.trading.domain.EvidenceProvenance;
import java.time.Clock;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

/** Ephemeral, explicitly fabricated observations shared by the workflow and monitoring; empty by default. */
public final class PaperAutomatedFixtureBook implements Supplier<Map<InstrumentId,PaperAdmissionPolicy.Mark>> {
    private final Clock clock;
    private record Snapshot(Map<InstrumentId,PaperAdmissionPolicy.Mark> marks, EvidenceProvenance provenance) { }
    private final AtomicReference<Snapshot> snapshot=new AtomicReference<>();
    public PaperAutomatedFixtureBook(Clock clock) { this.clock=Objects.requireNonNull(clock); }
    public void observe(Map<InstrumentId,PaperAdmissionPolicy.Mark> marks, EvidenceProvenance provenance) {
        Objects.requireNonNull(provenance).requireSyntheticRetention();
        var now=clock.instant(); var copy=Map.copyOf(marks);
        if(provenance.observedAt().isAfter(now) || !now.isBefore(provenance.expiresAt())
                || copy.values().stream().anyMatch(mark -> mark.observedAt().isAfter(now)
                    || mark.observedAt().isAfter(provenance.observedAt())))
            throw new IllegalArgumentException("Current explicit synthetic mark evidence required");
        snapshot.set(new Snapshot(copy,provenance));
    }
    @Override public Map<InstrumentId,PaperAdmissionPolicy.Mark> get() {
        var current=snapshot.get();var now=clock.instant();
        return current==null || current.provenance().observedAt().isAfter(now) || !now.isBefore(current.provenance().expiresAt())
                ?Map.of():current.marks();
    }
}
