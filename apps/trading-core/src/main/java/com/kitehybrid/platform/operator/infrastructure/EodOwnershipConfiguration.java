package com.kitehybrid.platform.operator.infrastructure;

import com.kitehybrid.platform.config.TradingProperties;
import com.kitehybrid.platform.historical.domain.TradingCalendar;
import com.kitehybrid.platform.operator.application.ReconciledEodInventory;
import com.kitehybrid.platform.operator.infrastructure.EodAccountCaptureConfiguration.FrozenLedgerPort;
import com.kitehybrid.platform.operator.infrastructure.PostgresEodOwnershipGrantProvisioner.Scope;
import com.kitehybrid.platform.order.application.OrderExecutionProperties;
import com.kitehybrid.platform.shared.domain.TradingMode;
import java.time.Clock;
import java.util.Objects;
import javax.sql.DataSource;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;

/** Enables V27 ownership access with explicitly supplied dedicated JDBC ports. */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "kite.operator-control", name = "enabled", havingValue = "true")
public class EodOwnershipConfiguration {
    static final String READER = "kite.operator-control.eod-ownership.reader";
    private static final String PRODUCER = "kite.operator-control.eod-ownership.producer";

    public record ReaderPorts(DataSource dataSource, Scope grantScope, TradingCalendar calendar) {
        public ReaderPorts {
            Objects.requireNonNull(dataSource);
            Objects.requireNonNull(grantScope);
            Objects.requireNonNull(calendar);
        }
    }

    public record ProducerPorts(DataSource dataSource, Scope grantScope) {
        public ProducerPorts {
            Objects.requireNonNull(dataSource);
            Objects.requireNonNull(grantScope);
        }
    }

    @Bean
    @ConditionalOnProperty(prefix = READER, name = "enabled", havingValue = "true")
    PostgresFrozenEodInventorySource eodOwnershipReader(ReaderPorts ports, JdbcTemplate jdbc,
            TradingProperties trading, OrderExecutionProperties execution, Clock clock) {
        requireDedicatedPaperConnection(ports.dataSource(), jdbc, trading, execution);
        return new PostgresFrozenEodInventorySource(new JdbcTemplate(ports.dataSource()),
                new PostgresEodOwnershipReader(clock), ports.grantScope());
    }

    @Bean
    @ConditionalOnProperty(prefix = READER, name = "enabled", havingValue = "true")
    FrozenLedgerPort eodOwnershipFrozenLedger(
            @Qualifier("eodOwnershipReader") PostgresFrozenEodInventorySource source, ReaderPorts ports, Clock clock) {
        return new FrozenLedgerPort(new ReconciledEodInventory(source, ports.calendar(), clock));
    }

    @Bean
    @ConditionalOnProperty(prefix = PRODUCER, name = "enabled", havingValue = "true")
    PostgresEodOwnershipPublisher eodOwnershipProducer(ProducerPorts ports, JdbcTemplate jdbc,
            TradingProperties trading, OrderExecutionProperties execution, Clock clock, Environment environment,
            ObjectProvider<ReaderPorts> readerPorts) {
        requireDedicatedPaperConnection(ports.dataSource(), jdbc, trading, execution);
        if ("true".equalsIgnoreCase(environment.getProperty(READER + ".enabled"))) {
            var reader = readerPorts.getObject();
            if (ports.dataSource() == reader.dataSource() || !ports.grantScope().equals(reader.grantScope())) {
                throw new IllegalStateException("EOD_OWNERSHIP_ROLE_CONNECTIONS_UNVERIFIED");
            }
        }
        return new PostgresEodOwnershipPublisher(new JdbcTemplate(ports.dataSource()), clock, ports.grantScope());
    }

    private static void requireDedicatedPaperConnection(DataSource dedicated, JdbcTemplate primary,
            TradingProperties trading, OrderExecutionProperties execution) {
        if (trading.mode() != TradingMode.PAPER || trading.enableLiveTrading() || execution.enabled()) {
            throw new IllegalStateException("EOD_OWNERSHIP_REQUIRES_PAPER_WITH_EXECUTION_DISABLED");
        }
        var primarySource = primary.getDataSource();
        if (primarySource == null || dedicated == primarySource) {
            throw new IllegalStateException("EOD_OWNERSHIP_DEDICATED_DATA_SOURCE_REQUIRED");
        }
    }
}
