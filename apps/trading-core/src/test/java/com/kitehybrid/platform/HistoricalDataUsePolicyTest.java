package com.kitehybrid.platform;

import com.kitehybrid.platform.historical.application.HistoricalBarRepository;
import com.kitehybrid.platform.historical.application.HistoricalDataUsePolicy;
import com.kitehybrid.platform.historical.domain.*;
import com.kitehybrid.platform.historical.infrastructure.*;
import com.kitehybrid.platform.instrument.domain.Instrument;
import com.kitehybrid.platform.shared.domain.Identifiers.InstrumentId;
import java.time.Instant;
import java.util.*;
import java.nio.file.Path;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;
import javax.tools.ToolProvider;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class HistoricalDataUsePolicyTest {
    final JdbcTemplate jdbc=mock(JdbcTemplate.class);
    final Instant at=Instant.parse("2026-10-01T03:45:00Z");
    final HistoricalWindow window=new HistoricalWindow(new InstrumentId(UUID.randomUUID()),BarInterval.MINUTE,at,at.plusSeconds(60));

    PostgresHistoricalBarRepository repository(boolean fixture) {
        when(jdbc.getDataSource()).thenReturn(mock(DataSource.class));
        var repo=fixture?PostgresHistoricalBarRepository.syntheticFixtures(jdbc):new PostgresHistoricalBarRepository(jdbc);
        clearInvocations(jdbc);
        return repo;
    }
    @Test void defaultRepositoryRejectsBeforeTransactionsQueriesOrArgumentInspection() {
        var repo=repository(false);
        assertEquals(HistoricalDataException.Reason.DATA_USE_NOT_AUTHORIZED,
                assertThrows(HistoricalDataException.class,()->repo.append(null)).reason());
        assertThrows(HistoricalDataException.class,()->repo.query(null));
        verifyNoInteractions(jdbc);
    }
    @ParameterizedTest @ValueSource(strings={"KITE","ZERODHA","AUTHORIZED_LOCAL_EXPORT","FAKE","synthetic"})
    void fixtureFactoryCannotAuthorizeGenuineOrUnknownSources(String source) {
        var repo=repository(true);
        var chunk=new HistoricalBarRepository.Chunk(UUID.randomUUID(),window,window,List.of(),source,"v1",
                at.plusSeconds(60),at.plusSeconds(60),at.plusSeconds(60),"a".repeat(64),"b".repeat(64));
        assertThrows(HistoricalDataException.class,()->repo.append(chunk));
        verifyNoInteractions(jdbc);
    }
    @Test void genuineAcquisitionHasNoConfigurationSwitch() {
        assertThrows(HistoricalDataException.class,HistoricalDataUsePolicy::denyGenuineAcquisition);
        assertDoesNotThrow(()->HistoricalDataUsePolicy.requireSyntheticFixture("SYNTHETIC"));
    }
    @Test void directLegacyMainRejectsWithoutLauncherEnvironmentOrDatabase(@TempDir Path temporary) throws Exception {
        var source=Path.of(System.getProperty("contracts.dir")).getParent()
                .resolve("scripts/research/Phase114CorpusAcquisition.java");
        var compiler=ToolProvider.getSystemJavaCompiler();
        assertNotNull(compiler,"An existing JDK21 compiler is required");
        var diagnostics=new ByteArrayOutputStream();
        assertEquals(0,compiler.run(null,diagnostics,diagnostics,"-classpath",System.getProperty("java.class.path"),
                "-d",temporary.toString(),source.toString()),diagnostics.toString(StandardCharsets.UTF_8));
        var javaExecutable=Path.of(System.getProperty("java.home"),"bin",System.getProperty("os.name").startsWith("Windows")?"java.exe":"java");
        var processBuilder=new ProcessBuilder(javaExecutable.toString(),"-Djava.io.tmpdir="+temporary,
                "-cp",temporary+java.io.File.pathSeparator+System.getProperty("java.class.path"),
                "com.kitehybrid.platform.broker.infrastructure.kite.Phase114CorpusAcquisition")
                .directory(temporary.toFile()).redirectErrorStream(true);
        processBuilder.environment().clear(); // No credential or broker/database configuration enters this child.
        var child=processBuilder.start();
        try {
            assertTrue(child.waitFor(20,TimeUnit.SECONDS),"Legacy denial process exceeded its test deadline");
            var output=new String(child.getInputStream().readAllBytes(),StandardCharsets.UTF_8);
            assertNotEquals(0,child.exitValue());
            assertTrue(output.contains("DATA_USE_NOT_AUTHORIZED"),"Expected fixed data-use denial");
            assertFalse(output.contains("\"stage\""),"Legacy database/provider workflow must never begin");
        } finally {
            if(child.isAlive()) { child.destroyForcibly(); assertTrue(child.waitFor(5,TimeUnit.SECONDS)); }
        }
    }
    @Test void exportRejectsGenuineProvenanceBeforeRawReplay() {
        var repo=mock(HistoricalBarRepository.class);
        var id=UUID.randomUUID();
        var pinned=new HistoricalBarRepository.Dataset(new HistoricalBarRepository.Query(window,window.to(),window.to()),List.of(),List.of(id),"a".repeat(64));
        when(repo.evidence(id)).thenReturn(Optional.of(new HistoricalBarRepository.Evidence(id,id,window,window,"KITE","v1",
                window.to(),window.to(),window.to(),"a".repeat(64),"b".repeat(64),"a".repeat(64),0,0)));
        assertThrows(HistoricalDataException.class,()->new HistoricalResearchExporter(repo).export(pinned,null,mock(Instrument.class)));
        verify(repo,never()).query(any());
        verify(repo,never()).replay(any());
    }
}
