package com.kitehybrid.platform.orb.infrastructure;

import com.kitehybrid.platform.orb.application.NiftyOrbRuntime.Outcome;
import com.kitehybrid.platform.orb.domain.NiftyOrbEntryRisk.Limits;
import com.kitehybrid.platform.shared.application.RuntimeTradingHalt;
import org.springframework.scheduling.annotation.Scheduled;

import java.util.Objects;

/** Invokes the guarded synthetic PAPER workflow for a single configured scenario. */
public final class NiftyOrbSyntheticPaperScheduler {
    /** One explicitly supplied synthetic scenario cycle. */
    @FunctionalInterface
    public interface FixtureCycle {
        Outcome cycle(Limits limits);
    }

    private final FixtureCycle fixture;
    private final Limits limits;
    private final RuntimeTradingHalt halt;
    private volatile Outcome latest = Outcome.HELD;

    NiftyOrbSyntheticPaperScheduler(FixtureCycle fixture, Limits limits, RuntimeTradingHalt halt) {
        this.fixture = Objects.requireNonNull(fixture);
        this.limits = Objects.requireNonNull(limits);
        this.halt = Objects.requireNonNull(halt);
    }

    @Scheduled(initialDelay = 1_000, fixedDelay = 1_000)
    public synchronized void scheduledTick() {
        try {
            latest = Objects.requireNonNull(fixture.cycle(limits));
        } catch (RuntimeException unavailable) {
            // Halt new entry; subsequent reviews may still reconcile or reduce existing exposure.
            halt.halt();
            latest = Outcome.RECONCILIATION_REQUIRED;
        }
    }

    public Outcome latest() {
        return latest;
    }
}
