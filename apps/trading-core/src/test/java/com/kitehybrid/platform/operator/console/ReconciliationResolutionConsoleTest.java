package com.kitehybrid.platform.operator.console;

import com.kitehybrid.platform.operator.application.OperatorExecutionService;
import com.kitehybrid.platform.operator.application.ReconciliationAuditResolver;
import com.kitehybrid.platform.order.application.ExecutionDenialReason;
import com.kitehybrid.platform.order.application.ExecutionReadiness;
import com.kitehybrid.platform.order.application.RuntimeExecutionArming;
import com.kitehybrid.platform.reconciliation.application.OrderReconciliationService;
import com.kitehybrid.platform.shared.domain.Identifiers.OrderId;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ReconciliationResolutionConsoleTest {
    private static final OrderId ORDER = new OrderId(UUID.fromString("225fabac-cec9-4634-a3ca-da492408bd07"));
    private static final UUID ADVERSE = UUID.fromString("585eadbd-312b-4c87-807e-16bbb33281ea");
    private static final UUID RECOVERY = UUID.fromString("65ff8a2d-3a50-4156-af93-2308c20f7de8");
    private static final String OTHER_ID = "6b8ee67b-3d2c-4df4-988a-1008587d8804";
    private static final long VERSION = 19;
    private static final String ACTION = "resolve-reconciliation";
    private static final String COMMAND = ACTION + " " + ORDER.value() + " " + VERSION + " " + ADVERSE + " " + RECOVERY;
    private static final String CONFIRMATION = "CONFIRM " + COMMAND;
    private static final String RECORDED = "RECONCILIATION_RESOLUTION_RECORDED";
    private static final String UNAVAILABLE = "DENIED RECONCILIATION_RESOLUTION_UNAVAILABLE";
    private static final String CONFIRMATION_REQUIRED = "DENIED RECONCILIATION_RESOLUTION_CONFIRMATION_REQUIRED";
    private static final String INVALID = "DENIED INVALID_COMMAND_OR_EVIDENCE";

    @Test
    void confirmedCommandAndReplayPassTheSameExactScopeThroughTheLocalReceiptPort() {
        var fixture = new Fixture();
        when(fixture.resolver.resolve(ORDER, VERSION, ADVERSE, RECOVERY)).thenReturn(true);

        var output = fixture.run(COMMAND, CONFIRMATION, COMMAND, CONFIRMATION);

        assertEquals(2, output.stream().filter(RECORDED::equals).count());
        var sequence = inOrder(fixture.operator, fixture.resolver);
        sequence.verify(fixture.operator).disarm();
        sequence.verify(fixture.operator, times(2)).status();
        sequence.verify(fixture.resolver).resolve(ORDER, VERSION, ADVERSE, RECOVERY);
        sequence.verify(fixture.operator).disarm();
        sequence.verify(fixture.operator, times(2)).status();
        sequence.verify(fixture.resolver).resolve(ORDER, VERSION, ADVERSE, RECOVERY);
        sequence.verify(fixture.operator).halt();
        sequence.verify(fixture.operator).disarm();
        verifyNoMoreInteractions(fixture.operator, fixture.resolver);
        verifyNoInteractions(fixture.reconciliation);
    }

    @ParameterizedTest
    @MethodSource("wrongConfirmations")
    void confirmationCannotChangeOrOmitAnyPartOfTheScope(String reply) {
        var fixture = new Fixture();

        var output = fixture.run(COMMAND, reply);

        assertTrue(output.contains(CONFIRMATION_REQUIRED));
        assertFalse(output.contains(RECORDED));
        fixture.assertNoResolutionOrExecution();
    }

    static Stream<String> wrongConfirmations() {
        return Stream.of(
                CONFIRMATION.replace(ORDER.value().toString(), OTHER_ID),
                CONFIRMATION.replace(" " + VERSION + " ", " 20 "),
                CONFIRMATION.replace(ADVERSE.toString(), OTHER_ID),
                CONFIRMATION.replace(RECOVERY.toString(), OTHER_ID),
                "CONFIRM " + ACTION + " " + ORDER.value(),
                CONFIRMATION + " ",
                "halt");
    }

    @Test
    void endOfInputCannotConfirmAResolution() {
        var fixture = new Fixture();

        assertTrue(fixture.run(COMMAND).contains(CONFIRMATION_REQUIRED));

        fixture.assertNoResolutionOrExecution();
    }

    @ParameterizedTest
    @MethodSource("invalidCommands")
    void malformedOrNoncanonicalScopeCannotReachTheReceiptPort(String command) {
        var fixture = new Fixture();

        var output = fixture.run(command);

        assertTrue(output.contains(INVALID));
        assertFalse(output.contains(RECORDED));
        fixture.assertNoResolutionOrExecution();
    }

    static Stream<String> invalidCommands() {
        return Stream.of(
                COMMAND + " --force",
                COMMAND.replace(" " + VERSION + " ", " 0 "),
                COMMAND.replace(" " + VERSION + " ", " 019 "),
                COMMAND.replace(" " + VERSION + " ", " 9223372036854775808 "),
                COMMAND.replace(ADVERSE.toString(), ADVERSE.toString().toUpperCase(java.util.Locale.ROOT)),
                COMMAND.replace(RECOVERY.toString(), ADVERSE.toString()),
                COMMAND.replace(RECOVERY.toString(), "INFY"));
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void claimedPermitBeforeOrDuringConfirmationBlocksResolution(boolean claimDuringConfirmation) {
        var fixture = new Fixture();
        if (claimDuringConfirmation) {
            when(fixture.operator.status()).thenReturn(status(RuntimeExecutionArming.PermitState.NONE),
                    status(RuntimeExecutionArming.PermitState.CLAIMED));
        } else {
            when(fixture.operator.status()).thenReturn(status(RuntimeExecutionArming.PermitState.CLAIMED));
        }

        var output = claimDuringConfirmation ? fixture.run(COMMAND, CONFIRMATION) : fixture.run(COMMAND);

        assertTrue(output.contains(UNAVAILABLE));
        assertFalse(output.contains(RECORDED));
        fixture.assertNoResolutionOrExecution();
    }

    @Test
    void existingConstructorLeavesResolutionDisabled() {
        var fixture = new Fixture();
        var console = new TrustedOperatorConsole(fixture.operator, Optional.of(fixture.reconciliation));

        var output = runConsole(console, COMMAND);

        assertTrue(output.contains(UNAVAILABLE));
        assertFalse(output.contains(RECORDED));
        fixture.assertNoResolutionOrExecution();
    }

    @Test
    void rejectedReceiptCannotClearEvidenceOrPreserveAnEarlierExecutionPreflight() {
        var fixture = new Fixture();
        when(fixture.operator.preflight(ORDER)).thenReturn(new ExecutionReadiness(
                Map.of(ExecutionReadiness.Gate.RECONCILIATION_CONFLICT_CLEAR, ExecutionDenialReason.NONE)));
        when(fixture.resolver.resolve(ORDER, VERSION, ADVERSE, RECOVERY)).thenReturn(false);

        var output = fixture.run("preflight " + ORDER.value(), COMMAND, CONFIRMATION, "execute " + ORDER.value());

        assertTrue(output.contains(UNAVAILABLE));
        assertTrue(output.contains("DENIED PREFLIGHT_OR_CONFIRMATION_REQUIRED"));
        assertFalse(output.contains(RECORDED));
        verify(fixture.operator).preflight(ORDER);
        verify(fixture.resolver).resolve(ORDER, VERSION, ADVERSE, RECOVERY);
        verifyNoMoreInteractions(fixture.resolver);
        verifyNoInteractions(fixture.reconciliation);
        fixture.assertAllowedOperatorMethods("preflight");
    }

    @Test
    void unavailableStoreEmitsOnlyBoundedFailureAndLeavesExecutionDisarmed() {
        var fixture = new Fixture();
        when(fixture.resolver.resolve(ORDER, VERSION, ADVERSE, RECOVERY))
                .thenThrow(new IllegalStateException("internal database details"));

        var output = fixture.run(COMMAND, CONFIRMATION);

        assertTrue(output.contains(INVALID));
        assertFalse(output.contains(RECORDED));
        assertTrue(output.stream().noneMatch(line -> line.contains("internal database details")));
        verify(fixture.resolver).resolve(ORDER, VERSION, ADVERSE, RECOVERY);
        fixture.assertAllowedOperatorMethods();
        verifyNoInteractions(fixture.reconciliation);
    }

    private static List<String> runConsole(TrustedOperatorConsole console, String... lines) {
        var input = new ArrayDeque<>(List.of(lines));
        var output = new ArrayList<String>();
        console.run(input::poll, output::add);
        return output;
    }

    private static RuntimeExecutionArming.Status status(RuntimeExecutionArming.PermitState permitState) {
        return new RuntimeExecutionArming.Status(false, null, null, permitState);
    }

    private static final class Fixture {
        private final OperatorExecutionService operator = mock(OperatorExecutionService.class);
        private final OrderReconciliationService reconciliation = mock(OrderReconciliationService.class);
        private final ReconciliationAuditResolver resolver = mock(ReconciliationAuditResolver.class);

        Fixture() {
            when(operator.status()).thenReturn(status(RuntimeExecutionArming.PermitState.NONE));
            when(operator.halt()).thenReturn("HALT_ACTIVE");
        }

        List<String> run(String... lines) {
            return runConsole(new TrustedOperatorConsole(operator, Optional.of(reconciliation), Optional.of(resolver)), lines);
        }

        void assertNoResolutionOrExecution() {
            verifyNoInteractions(resolver, reconciliation);
            assertAllowedOperatorMethods();
        }

        void assertAllowedOperatorMethods(String... extra) {
            var allowed = new java.util.HashSet<>(Set.of("disarm", "status", "halt"));
            allowed.addAll(List.of(extra));
            assertTrue(mockingDetails(operator).getInvocations().stream()
                    .allMatch(call -> allowed.contains(call.getMethod().getName())));
            verify(operator, atLeastOnce()).disarm();
            verify(operator, atLeastOnce()).halt();
        }
    }
}
