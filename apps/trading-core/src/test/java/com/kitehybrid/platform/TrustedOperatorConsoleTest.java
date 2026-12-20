package com.kitehybrid.platform;

import com.kitehybrid.platform.bootstrap.OperatorConsoleApplication;
import com.kitehybrid.platform.operator.application.OperatorExecutionService;
import com.kitehybrid.platform.operator.console.TrustedOperatorConsole;
import com.kitehybrid.platform.order.application.RuntimeExecutionArming;
import com.kitehybrid.platform.order.domain.OrderState;
import com.kitehybrid.platform.reconciliation.application.OrderReconciliationService;
import com.kitehybrid.platform.reconciliation.domain.ReconciliationDecision;
import com.kitehybrid.platform.reconciliation.domain.ReconciliationOutcome;
import com.kitehybrid.platform.reconciliation.domain.ReconciliationReason;
import com.kitehybrid.platform.shared.domain.Identifiers.OrderId;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class TrustedOperatorConsoleTest {
    @Test void reconcileUsesTheGuardedOperatorEntryPoint() {
        var id = new OrderId(UUID.fromString("00000000-0000-0000-0000-000000000001"));
        var operator = mock(OperatorExecutionService.class);
        when(operator.status()).thenReturn(new RuntimeExecutionArming.Status(
                false, null, null, RuntimeExecutionArming.PermitState.NONE));
        var reconciliation = mock(OrderReconciliationService.class);
        when(reconciliation.reconcileForOperator(id)).thenReturn(new ReconciliationDecision(UUID.randomUUID(), id,
                OrderState.PARTIALLY_FILLED, Optional.of(OrderState.PARTIALLY_FILLED), ReconciliationOutcome.CONFLICT,
                ReconciliationReason.INVALID_FILL_QUANTITY, Instant.parse("2026-12-18T09:00:00Z"), 4));
        var input = new ArrayDeque<>(List.of("reconcile " + id.value()));
        var output = new ArrayList<String>();

        new TrustedOperatorConsole(operator, Optional.of(reconciliation)).run(input::poll, output::add);

        assertTrue(output.contains("RECONCILIATION_RESULT CONFLICT"));
        verify(reconciliation).reconcileForOperator(id);
        verifyNoMoreInteractions(reconciliation);
        verify(operator, never()).execute(any());
    }

    @ParameterizedTest @ValueSource(strings={"execute", "execute-all", "execute-latest", "execute INFY", "execute synthetic-broker-1",
            "execute *", "execute 00000000-0000-0000-0000-000000000001 --force", "arm 00000000-0000-0000-0000-000000000001 0s",
            "arm 00000000-0000-0000-0000-000000000001 -1s", "execute 00000000-0000-0000-0000-000000000001 5", "--token secret", "status; execute *", " status"})
    void exactParserCannotReachExecution(String command) {
        var operator=mock(OperatorExecutionService.class); var output=new ArrayList<String>();
        var lines=new ArrayDeque<>(List.of(command));
        new TrustedOperatorConsole(operator,Optional.empty()).run(lines::poll,output::add);
        assertTrue(mockingDetails(operator).getInvocations().stream().allMatch(i->Set.of("disarm","halt").contains(i.getMethod().getName())));
        assertTrue(output.contains("DENIED INVALID_COMMAND_OR_EVIDENCE"));
        assertTrue(output.stream().noneMatch(s->s.contains("secret")));
    }
    @Test void redirectedInputAndUnknownLauncherFlagsNeverBootAnApplication() {
        assertFalse(OperatorConsoleApplication.permitted(new String[]{"--interactive-operator"},false));
        assertFalse(OperatorConsoleApplication.permitted(new String[]{},true));
        assertFalse(OperatorConsoleApplication.permitted(new String[]{"--interactive-operator","--execute"},true));
        assertTrue(OperatorConsoleApplication.permitted(new String[]{"--interactive-operator"},true));
    }
    @Test void eofOrInputFailureAlwaysDisarmsAndNeverPrintsExceptionPayload() {
        var operator=mock(OperatorExecutionService.class); var output=new ArrayList<String>();
        new TrustedOperatorConsole(operator,Optional.empty()).run(()->null,output::add);
        verify(operator).disarm();
        assertThrows(IllegalStateException.class,()->new TrustedOperatorConsole(operator,Optional.empty())
                .run(()->{ throw new IllegalStateException("sensitive"); },output::add));
        verify(operator,times(2)).disarm(); assertTrue(output.stream().noneMatch(s->s.contains("sensitive")));
    }
}
