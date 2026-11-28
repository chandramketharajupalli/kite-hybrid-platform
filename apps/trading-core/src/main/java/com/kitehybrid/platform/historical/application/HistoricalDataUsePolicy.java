package com.kitehybrid.platform.historical.application;

import com.kitehybrid.platform.historical.domain.HistoricalDataException;

/** Current permission boundary. Source labels never confer genuine-data permission. */
public final class HistoricalDataUsePolicy {
    private HistoricalDataUsePolicy() { }

    public static void denyGenuineAcquisition() {
        throw denied();
    }

    /** Only explicitly fabricated fixture provenance is supported by this release. */
    public static void requireSyntheticFixture(String source) {
        if (!"SYNTHETIC".equals(source) && !"SYNTHETIC_FIXTURE".equals(source)) throw denied();
    }

    public static HistoricalDataException denied() {
        return new HistoricalDataException(HistoricalDataException.Reason.DATA_USE_NOT_AUTHORIZED);
    }
}
