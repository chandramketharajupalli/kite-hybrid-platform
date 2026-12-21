package com.kitehybrid.platform.operator.infrastructure;

import com.kitehybrid.platform.config.TradingProperties;
import com.kitehybrid.platform.historical.domain.TradingCalendar;
import com.kitehybrid.platform.operator.infrastructure.EodAccountCaptureConfiguration.FrozenLedgerPort;
import com.kitehybrid.platform.operator.infrastructure.EodOwnershipConfiguration.ProducerPorts;
import com.kitehybrid.platform.operator.infrastructure.EodOwnershipConfiguration.ReaderPorts;
import com.kitehybrid.platform.operator.infrastructure.PostgresEodOwnershipGrantProvisioner.Scope;
import com.kitehybrid.platform.order.application.OrderExecutionProperties;
import com.kitehybrid.platform.shared.domain.TradingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.assertj.AssertableApplicationContext;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

class EodOwnershipConfigurationTest {
    private static final String OPERATOR = "kite.operator-control.enabled=true";
    private static final String READER = "kite.operator-control.eod-ownership.reader.enabled=true";
    private static final String PRODUCER = "kite.operator-control.eod-ownership.producer.enabled=true";
    private static final Scope SCOPE = new Scope("mock_eod_ownership", 55447, "ownership_owner",
            "ownership_producer", "ownership_reader");
    private static final TradingCalendar CALENDAR = new TradingCalendar("v27-mock", "mock calendar",
            Map.of(LocalDate.of(2027, 1, 15), new TradingCalendar.Day(TradingCalendar.Status.EXPECTED_SESSION,
                    List.of(new TradingCalendar.Session(LocalTime.of(9, 15), LocalTime.of(15, 30))))));
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2027-01-15T10:01:00Z"), ZoneOffset.UTC);

    @Test
    void defaultsAndDisabledOperatorCreateNoAdaptersEvenWhenPortsAreSupplied() {
        var fixture = new Fixture();
        for (var properties : List.of(new String[0], new String[] {OPERATOR}, new String[] {READER, PRODUCER},
                new String[] {OPERATOR, "kite.operator-control.eod-ownership.reader.enabled=false",
                        "kite.operator-control.eod-ownership.producer.enabled=false"})) {
            fixture.withPorts(fixture.context(), fixture.reader, fixture.producer, SCOPE)
                    .withPropertyValues(properties).run(context -> assertThat(context).hasNotFailed()
                            .doesNotHaveBean(PostgresFrozenEodInventorySource.class)
                            .doesNotHaveBean(FrozenLedgerPort.class)
                            .doesNotHaveBean(PostgresEodOwnershipPublisher.class));
        }
        fixture.noJdbc();
    }

    @ParameterizedTest
    @ValueSource(strings = {READER, PRODUCER})
    void eachEnabledAdapterRequiresItsOwnExplicitPorts(String optIn) {
        var fixture = new Fixture();
        fixture.context().withPropertyValues(OPERATOR, optIn).run(context -> assertThat(context).hasFailed());
        fixture.noJdbc();
    }

    @Test
    void readerAloneExposesFrozenInventoryAndTheV26LedgerPort() {
        var fixture = new Fixture();
        fixture.context().withPropertyValues(OPERATOR, READER)
                .withBean(ReaderPorts.class, () -> new ReaderPorts(fixture.reader, SCOPE, CALENDAR))
                .run(context -> assertThat(context).hasNotFailed()
                        .hasSingleBean(PostgresFrozenEodInventorySource.class)
                        .hasSingleBean(FrozenLedgerPort.class)
                        .doesNotHaveBean(PostgresEodOwnershipPublisher.class));
        fixture.noJdbc();
    }

    @Test
    void producerAloneExposesTheOwnershipPublisher() {
        var fixture = new Fixture();
        fixture.context().withPropertyValues(OPERATOR, PRODUCER)
                .withBean(ProducerPorts.class, () -> new ProducerPorts(fixture.producer, SCOPE))
                .run(context -> assertThat(context).hasNotFailed()
                        .hasSingleBean(PostgresEodOwnershipPublisher.class)
                        .doesNotHaveBean(PostgresFrozenEodInventorySource.class)
                        .doesNotHaveBean(FrozenLedgerPort.class));
        fixture.noJdbc();
    }

    @Test
    void bothAdaptersRequireDistinctConnectionsAndAnIdenticalGrantScope() {
        var fixture = new Fixture();
        fixture.both(fixture.reader, fixture.producer, SCOPE).run(context -> assertThat(context).hasNotFailed()
                .hasSingleBean(PostgresFrozenEodInventorySource.class).hasSingleBean(FrozenLedgerPort.class)
                .hasSingleBean(PostgresEodOwnershipPublisher.class));

        fixture.both(fixture.reader, fixture.reader, SCOPE).run(context -> {
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure()).hasRootCauseMessage("EOD_OWNERSHIP_ROLE_CONNECTIONS_UNVERIFIED");
        });
        for (var changed : List.of(
                new Scope("foreign_ownership", SCOPE.port(), SCOPE.owner(), SCOPE.producer(), SCOPE.reader()),
                new Scope(SCOPE.database(), 55448, SCOPE.owner(), SCOPE.producer(), SCOPE.reader()),
                new Scope(SCOPE.database(), SCOPE.port(), "foreign_owner", SCOPE.producer(), SCOPE.reader()),
                new Scope(SCOPE.database(), SCOPE.port(), SCOPE.owner(), "foreign_producer", SCOPE.reader()),
                new Scope(SCOPE.database(), SCOPE.port(), SCOPE.owner(), SCOPE.producer(), "foreign_reader"))) {
            fixture.both(fixture.reader, fixture.producer, changed).run(context -> {
                assertThat(context).hasFailed();
                assertThat(context.getStartupFailure()).hasRootCauseMessage("EOD_OWNERSHIP_ROLE_CONNECTIONS_UNVERIFIED");
            });
        }
        fixture.noJdbc();
    }

    @ParameterizedTest
    @ValueSource(strings = {READER, PRODUCER})
    void enabledAdapterRejectsThePrimaryDataSource(String optIn) {
        var fixture = new Fixture();
        fixture.withPorts(fixture.context(), fixture.primary, fixture.primary, SCOPE)
                .withPropertyValues(OPERATOR, optIn).run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure()).hasRootCauseMessage("EOD_OWNERSHIP_DEDICATED_DATA_SOURCE_REQUIRED");
                });
        fixture.noJdbc();
    }

    @ParameterizedTest
    @ValueSource(strings = {READER, PRODUCER})
    void enabledAdapterRejectsAnUnboundPrimaryDataSource(String optIn) {
        var fixture = new Fixture();
        var context = fixture.context(mock(JdbcTemplate.class), TradingMode.PAPER, false);
        fixture.withPorts(context, fixture.reader, fixture.producer, SCOPE)
                .withPropertyValues(OPERATOR, optIn).run(result -> {
                    assertThat(result).hasFailed();
                    assertThat(result.getStartupFailure()).hasRootCauseMessage("EOD_OWNERSHIP_DEDICATED_DATA_SOURCE_REQUIRED");
                });
        fixture.noJdbc();
    }

    @ParameterizedTest
    @ValueSource(strings = {READER, PRODUCER})
    void enabledAdapterRejectsOrderExecution(String optIn) {
        var fixture = new Fixture();
        var context = fixture.context(new JdbcTemplate(fixture.primary), TradingMode.PAPER, true);
        fixture.withPorts(context, fixture.reader, fixture.producer, SCOPE)
                .withPropertyValues(OPERATOR, optIn).run(EodOwnershipConfigurationTest::assertUnsafeMode);
        fixture.noJdbc();
    }

    @ParameterizedTest
    @EnumSource(value = TradingMode.class, names = {"BACKTEST", "REPLAY"})
    void enabledAdaptersRequirePaperMode(TradingMode mode) {
        var fixture = new Fixture();
        for (var optIn : List.of(READER, PRODUCER)) {
            var context = fixture.context(new JdbcTemplate(fixture.primary), mode, false);
            fixture.withPorts(context, fixture.reader, fixture.producer, SCOPE)
                    .withPropertyValues(OPERATOR, optIn).run(EodOwnershipConfigurationTest::assertUnsafeMode);
        }
        fixture.noJdbc();
    }

    private static void assertUnsafeMode(AssertableApplicationContext context) {
        assertThat(context).hasFailed();
        assertThat(context.getStartupFailure()).hasRootCauseMessage("EOD_OWNERSHIP_REQUIRES_PAPER_WITH_EXECUTION_DISABLED");
    }

    private static final class Fixture {
        private final DataSource primary = mock(DataSource.class);
        private final DataSource reader = mock(DataSource.class);
        private final DataSource producer = mock(DataSource.class);

        private ApplicationContextRunner context() {
            return context(new JdbcTemplate(primary), TradingMode.PAPER, false);
        }

        private ApplicationContextRunner context(JdbcTemplate jdbc, TradingMode mode, boolean executionEnabled) {
            return new ApplicationContextRunner().withUserConfiguration(EodOwnershipConfiguration.class)
                    .withBean(JdbcTemplate.class, () -> jdbc)
                    .withBean(TradingProperties.class, () -> new TradingProperties(mode, false, true))
                    .withBean(OrderExecutionProperties.class, () -> new OrderExecutionProperties(executionEnabled))
                    .withBean(Clock.class, () -> CLOCK);
        }

        private ApplicationContextRunner withPorts(ApplicationContextRunner context, DataSource readerSource,
                DataSource producerSource, Scope producerScope) {
            return context.withBean(ReaderPorts.class, () -> new ReaderPorts(readerSource, SCOPE, CALENDAR))
                    .withBean(ProducerPorts.class, () -> new ProducerPorts(producerSource, producerScope));
        }

        private ApplicationContextRunner both(DataSource readerSource, DataSource producerSource, Scope producerScope) {
            return withPorts(context(), readerSource, producerSource, producerScope)
                    .withPropertyValues(OPERATOR, READER, PRODUCER);
        }

        private void noJdbc() {
            verifyNoInteractions(primary, reader, producer);
        }
    }
}
