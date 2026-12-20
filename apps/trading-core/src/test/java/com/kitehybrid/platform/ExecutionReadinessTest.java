package com.kitehybrid.platform;

import com.kitehybrid.platform.order.application.ExecutionDenialReason;
import com.kitehybrid.platform.order.application.ExecutionReadiness;
import com.kitehybrid.platform.order.application.ExecutionReadiness.Gate;
import org.junit.jupiter.api.Test;

import java.util.EnumMap;
import java.util.Map;

import static com.kitehybrid.platform.order.application.ExecutionDenialReason.AUTHENTICATION_UNAVAILABLE;
import static com.kitehybrid.platform.order.application.ExecutionDenialReason.EVIDENCE_UNAVAILABLE;
import static com.kitehybrid.platform.order.application.ExecutionDenialReason.NONE;
import static org.junit.jupiter.api.Assertions.*;

class ExecutionReadinessTest {
    @Test
    void requiresEveryGateEvenWhenTheObservedGatesPassed() {
        var gates = passingGates();
        gates.remove(Gate.RECONCILIATION_CONFLICT_CLEAR);
        var partial = new ExecutionReadiness(gates);

        assertFalse(partial.ready());
        assertEquals("NOT_READY", partial.status());
        assertEquals(EVIDENCE_UNAVAILABLE, partial.reason());
        assertEquals(EVIDENCE_UNAVAILABLE, new ExecutionReadiness(Map.of()).reason());
    }

    @Test
    void completeGateReportStillRequiresAllGatesToPass() {
        var gates = passingGates();
        var ready = new ExecutionReadiness(gates);
        assertTrue(ready.ready());
        assertEquals("READY", ready.status());
        assertEquals(NONE, ready.reason());

        gates.put(Gate.AUTHENTICATED, AUTHENTICATION_UNAVAILABLE);
        var denied = new ExecutionReadiness(gates);
        assertFalse(denied.ready());
        assertEquals(AUTHENTICATION_UNAVAILABLE, denied.reason());
        assertTrue(ready.ready());
    }

    @Test
    void unknownGateValueAndPartialExplicitDenialFailClosed() {
        var gates = passingGates();
        gates.put(Gate.AUTHENTICATED, null);
        var unavailable = new ExecutionReadiness(gates);
        assertFalse(unavailable.ready());
        assertEquals(EVIDENCE_UNAVAILABLE, unavailable.reason());

        var denial = new ExecutionReadiness(Map.of(Gate.AUTHENTICATED, AUTHENTICATION_UNAVAILABLE));
        assertFalse(denial.ready());
        assertEquals(AUTHENTICATION_UNAVAILABLE, denial.reason());
    }

    private static EnumMap<Gate, ExecutionDenialReason> passingGates() {
        var gates = new EnumMap<Gate, ExecutionDenialReason>(Gate.class);
        for (var gate : Gate.values()) gates.put(gate, NONE);
        return gates;
    }
}
