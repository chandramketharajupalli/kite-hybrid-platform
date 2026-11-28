package com.kitehybrid.platform.paper.infrastructure.runtime;

import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.kitehybrid.platform.historical.domain.TradingCalendar;
import com.kitehybrid.platform.paper.application.*;
import java.nio.file.*;
import java.security.MessageDigest;
import java.time.*;
import java.util.*;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.*;
import org.springframework.boot.test.context.TestConfiguration;
import static org.junit.jupiter.api.Assertions.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

/** Constructs isolated components only; never launches the application/server or invokes startup runners. */
class PaperRuntimeContextTest{
    @TempDir Path temporary;
    @TestConfiguration(proxyBeanMethods=false)static class RejectDatabaseAccess{
        @Bean static BeanPostProcessor forbidConnections(){return new BeanPostProcessor(){
            @Override public Object postProcessAfterInitialization(Object bean,String name){
                if(!(bean instanceof DataSource source))return bean;
                var guarded=spy(source);
                try{doThrow(new AssertionError("Database access forbidden in context test")).when(guarded).getConnection();}
                catch(java.sql.SQLException failure){throw new IllegalStateException(failure);}
                return guarded;
            }
        };}
    }
    ApplicationContextRunner runner(){return new ApplicationContextRunner().withUserConfiguration(PaperRuntimeConfiguration.class,RejectDatabaseAccess.class)
            .withInitializer(context->context.getEnvironment().setActiveProfiles("paper"));}
    String[] enabled()throws Exception{
        var day=LocalDate.of(2026,11,27);
        var calendar=new TradingCalendar("runtime-test.v1","explicit synthetic context fixture",Map.of(day,
                new TradingCalendar.Day(TradingCalendar.Status.EXPECTED_SESSION,List.of(new TradingCalendar.Session(LocalTime.of(9,15),LocalTime.of(15,30))))));
        var bytes=JsonMapper.builder().addModule(new JavaTimeModule()).build().writeValueAsBytes(calendar);
        var file=temporary.resolve("calendar.json");Files.write(file,bytes);
        var sha=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        return new String[]{"paper.runtime.enabled=true","paper.runtime.deployment-approval="+PaperRuntimeGuard.APPROVAL,
                "paper.runtime.jdbc-url="+PaperRuntimeGuard.URL,"paper.runtime.database-user="+PaperRuntimeGuard.USER,
                "paper.runtime.database-password=synthetic-placeholder","paper.runtime.expected-system-identifier=7703302551191064001",
                "paper.runtime.account-id="+PaperRuntimeGuard.ACCOUNT,"paper.runtime.calendar-path="+file.toAbsolutePath(),
                "paper.runtime.calendar-sha256="+sha,"paper.runtime.session-date="+day};
    }
    @Test void disabledContextContainsNoDatabasePaperWorkflowOrProviderBeans(){
        runner().run(context->{assertThat(context).hasNotFailed().doesNotHaveBean(DataSource.class)
                .doesNotHaveBean(PaperLedgerRepository.class).doesNotHaveBean(PaperAutomatedWorkflow.class)
                .doesNotHaveBean(org.springframework.boot.ApplicationRunner.class);
            assertTrue(context.getBeanFactory().getBeanDefinitionNames().length>0);
            assertTrue(Arrays.stream(context.getBeanDefinitionNames()).noneMatch(name->{var type=context.getType(name);return type!=null&&type.getName().startsWith("com.kitehybrid.platform.broker.");}));
        });
    }
    @Test void enabledContextWiresOneQualifiedRepositoryAndSharedFixtureBookWithoutSql()throws Exception{
        runner().withPropertyValues(enabled()).run(context->{
            assertThat(context).hasNotFailed().hasSingleBean(DataSource.class).hasSingleBean(PaperLedgerRepository.class)
                    .hasSingleBean(PaperRiskAdmissionCoordinator.class).hasSingleBean(PaperAutomatedWorkflow.class)
                    .hasSingleBean(PaperSessionLifecycle.class).hasSingleBean(org.springframework.boot.ApplicationRunner.class);
            assertSame(context.getBean("paperFixtureBook"),context.getBean("paperMonitoringMarks"));
            assertEquals(1115,context.getBean(PaperSignalUniverse.class).members().size());
            assertTrue(context.getBean(PaperAutomatedFixtureBook.class).get().isEmpty());
            try{verify(context.getBean(DataSource.class),never()).getConnection();}catch(java.sql.SQLException failure){throw new AssertionError(failure);}
            assertTrue(Arrays.stream(context.getBeanDefinitionNames()).noneMatch(name->{var type=context.getType(name);return type!=null&&type.getName().startsWith("com.kitehybrid.platform.broker.");}));
        });
    }
    @Test void unsafeLiveFlagAndChangedCalendarBytesRejectBeforeAnyConnection()throws Exception{
        runner().withPropertyValues(enabled()).withPropertyValues("kite.market-data.enabled=true").run(context->assertThat(context).hasFailed());
        runner().withPropertyValues(enabled()).withPropertyValues("paper.runtime.calendar-sha256="+"0".repeat(64)).run(context->assertThat(context).hasFailed());
    }
}
