package com.kitehybrid.platform.paper.domain;

import java.math.BigDecimal;

/** Exact input validation aligned with existing order valuation bounds; no settlement rounding. */
final class PaperValues {
    private PaperValues() { }

    static BigDecimal input(BigDecimal value, boolean positive) {
        if (value == null || value.precision() > 36 || Math.abs((long) value.scale()) > 18
                || value.signum() < 0 || (positive && value.signum() == 0))
            throw new IllegalArgumentException("Invalid synthetic paper amount");
        return value.stripTrailingZeros();
    }

    static BigDecimal nonnegative(BigDecimal value) {
        if (value == null || value.signum() < 0) throw new IllegalArgumentException("Negative paper balance");
        return value.stripTrailingZeros();
    }

    static String key(String value) {
        if (value == null || !value.matches("[A-Za-z0-9][A-Za-z0-9_.:-]{0,127}"))
            throw new IllegalArgumentException("Invalid paper key");
        return value;
    }
}
