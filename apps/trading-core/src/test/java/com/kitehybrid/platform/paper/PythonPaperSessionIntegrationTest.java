package com.kitehybrid.platform.paper;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kitehybrid.platform.historical.domain.TradingCalendar;
import com.kitehybrid.platform.paper.application.PaperAdmissionPolicy;
import com.kitehybrid.platform.paper.application.PaperRiskAdmissionCoordinator;
import com.kitehybrid.platform.paper.application.PaperSessionLifecycle;
import com.kitehybrid.platform.paper.application.PaperSessionSchedule;
import com.kitehybrid.platform.paper.application.PaperSignalRequest;
import com.kitehybrid.platform.paper.application.PaperSignalReceipt;
import com.kitehybrid.platform.paper.application.PaperSignalUniverse;
import com.kitehybrid.platform.paper.domain.PaperAccount;
import com.kitehybrid.platform.paper.domain.PaperOrder;
import com.kitehybrid.platform.paper.infrastructure.PaperSignalContractAdapter;
import com.kitehybrid.platform.paper.infrastructure.runtime.PaperRuntimeGuard;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import static com.kitehybrid.platform.paper.PaperSignalFixtures.d;
import static org.junit.jupiter.api.Assertions.*;

/** Invoked by Test-SimulatedPaperSession.ps1 with fresh, locally generated Python signals. */
@EnabledIfSystemProperty(named = "paper.python.signal.fixture", matches = ".+")
class PythonPaperSessionIntegrationTest {
    private static final String INPUT = "paper.python.signal.fixture";
    private static final int HISTORY_MONTHS = 6;

    @Test
    void generatedPythonSignalsDriveOneOfflinePaperSessionThroughNextOpenReadiness() throws Exception {
        var contracts = Path.of(System.getProperty("contracts.dir"));
        var generated = Path.of(System.getProperty(INPUT));
        assertTrue(generated.isAbsolute());
        assertTrue(Files.isRegularFile(generated));
        assertTrue(Files.size(generated) < 65_536);

        var json = new ObjectMapper();
        var captureBytes = Files.readAllBytes(contracts.resolve("fixtures/v1/paper-causal-qualification.synthetic.json"));
        var capture = json.readTree(captureBytes);
        var captureHash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(captureBytes));
        var delivery = json.readTree(Files.readAllBytes(generated));
        assertEquals(captureHash, delivery.required("qualification_capture_sha256").textValue());
        assertEquals(13_380, capture.required("family_size").intValue());

        var sessionDay = PaperEodWorkflowTest.DATE;
        var nextDay = sessionDay.plusDays(3);
        var normal = PaperEodWorkflowTest.calendar().day(sessionDay);
        var marketClosed = new TradingCalendar.Day(TradingCalendar.Status.NON_TRADING_DAY, List.of());
        var calendar = new TradingCalendar("python-paper-session.v1", "synthetic calendar fixture", Map.of(
                sessionDay, normal, sessionDay.plusDays(1), marketClosed, sessionDay.plusDays(2), marketClosed,
                nextDay, normal));
        var schedule = PaperSessionSchedule.normal(calendar, calendar.fingerprint(), PaperEodWorkflowTest.APPROVAL,
                sessionDay, d("100000"));
        var account = new PaperAccount.Id(PaperRuntimeGuard.ACCOUNT);
        var runtime = new PaperSignalWorkflowTest.Fixture(account, schedule);
        var lifecycle = new PaperSessionLifecycle(runtime.store, runtime.clock);
        assertTrue(runtime.risk.recovered(runtime.store.control()));
        assertTrue(runtime.store.snapshot().orders().isEmpty());

        var positive = parseSignal(contracts, capture, captureHash, delivery, "INFY");
        var negative = parseSignal(contracts, capture, captureHash, delivery, "TCS");
        runtime.clock.now = positive.signal().timestamp();
        assertEquals(runtime.clock.instant(), negative.signal().timestamp());
        assertEquals(sessionDay, runtime.clock.instant().atZone(TradingCalendar.NSE_ZONE).toLocalDate());
        assertEquals(PaperSessionSchedule.Phase.ENTRY, schedule.phase(runtime.clock.instant()));
        runtime.mark("INFY", positive.signal().referencePrice().toPlainString());

        var denial = runtime.workflow.onSignal(negative);
        assertEquals(PaperSignalReceipt.Reason.QUALIFICATION_REJECTED, denial.reason());
        assertTrue(runtime.store.snapshot().orders().isEmpty());

        var entry = runtime.workflow.onSignal(positive);
        assertEquals(PaperSignalReceipt.Reason.SYNTHETIC_PAPER_ONLY, entry.reason());
        assertTrue(entry.paperEligible());
        assertFalse(entry.genuineQualification());
        assertFalse(positive.qualification().stock().tradingAuthorized());
        assertEquals(entry, runtime.workflow.onSignal(positive));
        assertEquals(PaperOrder.State.RESERVED, runtime.store.snapshot().orders().get(positive.orderId()).state());
        assertTrue(runtime.store.snapshot().positions().isEmpty());
        assertTrue(runtime.store.snapshot().fills().isEmpty());

        var fill = runtime.entry(positive, positive.signal().referencePrice().toPlainString(), "python-entry", schedule);
        assertEquals(1L, runtime.store.snapshot().positions().get(fill.instrumentId()).quantity());
        assertEquals(1, runtime.store.snapshot().fills().size());
        var entered = runtime.workflow.reconcile(runtime.context, account);
        var replay = runtime.workflow.recordEntryEvidence(positive, "python-entry", fill, schedule);
        assertEquals(entered.sequence(), replay.journalSequence());
        assertEquals(entered.stateHash(), replay.stateHash());
        assertEquals(1, runtime.store.snapshot().fills().size());

        var close = PaperSignalWorkflowTest.closeInfySession(runtime, lifecycle, positive, schedule, "python-eod-exit");
        var settled = runtime.workflow.reconcile(runtime.context, account);
        assertEquals(0L, runtime.store.snapshot().positions().get(fill.instrumentId()).quantity());
        assertTrue(runtime.store.snapshot().reservations().isEmpty());
        assertEquals(2, runtime.store.snapshot().fills().size());
        assertEquals(0, d("99998").compareTo(runtime.store.snapshot().account().cash()));
        assertEquals(settled.stateHash(), close.ledgerStateHash());
        assertEquals(settled.revision(), close.ledgerRevision());
        assertEquals(close, lifecycle.closeSession(runtime.context, account, schedule, ""));
        assertTrue(runtime.store.control().emergencyStop());

        var next = PaperSessionSchedule.normal(calendar, calendar.fingerprint(), PaperEodWorkflowTest.APPROVAL,
                nextDay, runtime.store.snapshot().account().cash());
        runtime.clock.now = next.earliestEntry();
        var rolled = lifecycle.rollover(runtime.context, account, calendar, next, "OFFLINE-ROLLOVER", "");
        assertTrue(rolled.emergencyStop());
        assertFalse(runtime.risk.recovered(rolled));
        var waiting = runtime.request("INFY", "S06", 1, "100");
        runtime.mark("INFY", "100");
        var refused = runtime.workflow.onSignal(waiting);
        assertEquals(PaperSignalReceipt.Reason.RISK_REJECTED, refused.reason());
        assertEquals(PaperAdmissionPolicy.Reason.RECOVERY_REQUIRED, refused.admission().reason());

        var recovered = runtime.risk.recover(account, new PaperRiskAdmissionCoordinator.RecoveryAuthorization(
                "OFFLINE-NEXT-SESSION-RECOVERY", true, true, true, true));
        assertTrue(runtime.risk.recovered(recovered));
        assertTrue(recovered.entriesAuthorized());
        assertEquals(close.ledgerStateHash(), recovered.recoveryStateHash());
        assertEquals(entry, runtime.workflow.onSignal(positive));
        assertEquals(refused, runtime.workflow.onSignal(waiting));
        assertEquals(settled, runtime.workflow.reconcile(runtime.context, account));
        assertEquals(2, runtime.store.snapshot().orders().size());
        assertEquals(2, runtime.store.snapshot().fills().size());
        System.out.println("OFFLINE_PYTHON_PAPER_SESSION_PASSED");
    }

    private static PaperSignalRequest parseSignal(Path contracts, JsonNode capture, String captureHash,
            JsonNode delivery, String symbol) throws Exception {
        var instrument = PaperSignalUniverse.syntheticInstrument(symbol).value().toString();
        var envelopes = new ArrayList<JsonNode>();
        for (var envelope : delivery.required("signals")) {
            if (HISTORY_MONTHS == envelope.required("research").required("history_window_months").intValue()
                    && instrument.equals(envelope.required("signal_event").required("payload")
                            .required("instrument_id").textValue())) envelopes.add(envelope);
        }
        assertEquals(1, envelopes.size());
        var envelope = envelopes.getFirst();
        var rows = new ArrayList<JsonNode>();
        for (var row : capture.required("results")) {
            if (HISTORY_MONTHS == row.required("months").intValue()
                    && symbol.equals(row.required("symbol").textValue())) rows.add(row);
        }
        assertEquals(1, rows.size());
        var at = Instant.parse(envelope.required("signal_event").required("event_timestamp").textValue());
        var qualification = PaperCausalQualificationReplayTest.qualification(capture, rows.getFirst(), captureHash, at);
        return new PaperSignalContractAdapter(contracts, Clock.fixed(at, ZoneOffset.UTC))
                .parse(envelope.toString(), qualification);
    }
}
