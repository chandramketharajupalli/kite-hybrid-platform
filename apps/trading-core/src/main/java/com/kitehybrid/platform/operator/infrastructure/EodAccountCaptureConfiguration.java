package com.kitehybrid.platform.operator.infrastructure;

import com.kitehybrid.platform.config.TradingProperties;
import com.kitehybrid.platform.historical.domain.TradingCalendar;
import com.kitehybrid.platform.operator.application.ApprovedEodLedgerSource;
import com.kitehybrid.platform.operator.application.ApprovedEodLedgerSource.Ledger;
import com.kitehybrid.platform.operator.application.GuardedAccountEodReadiness;
import com.kitehybrid.platform.operator.application.GuardedEodCaptureHandoff;
import com.kitehybrid.platform.operator.application.JavaOwnedEodRosterSource;
import com.kitehybrid.platform.operator.infrastructure.PostgresEodAccountCaptureGrantProvisioner.Scope;
import com.kitehybrid.platform.order.application.OrderExecutionProperties;
import com.kitehybrid.platform.order.application.OrderRepository;
import com.kitehybrid.platform.shared.application.ExecutionSession;
import com.kitehybrid.platform.shared.domain.TradingMode;
import java.time.Clock;
import java.util.Objects;
import java.util.Optional;
import javax.sql.DataSource;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;

/** Enables V26 access only with explicitly supplied Java ports and dedicated connections. */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "kite.operator-control", name = "enabled", havingValue = "true")
public class EodAccountCaptureConfiguration {
    private static final String READER = "kite.operator-control.eod-capture.reader";
    private static final String PUBLISHER = "kite.operator-control.eod-capture.publisher";

    public record ReaderPorts(DataSource dataSource, Scope grantScope, TradingCalendar calendar) {
        public ReaderPorts {
            Objects.requireNonNull(dataSource);
            Objects.requireNonNull(grantScope);
            Objects.requireNonNull(calendar);
        }
    }

    public record FrozenLedgerPort(Ledger ledger) {
        public FrozenLedgerPort {
            Objects.requireNonNull(ledger);
        }
    }

    public record PublisherPorts(DataSource dataSource, Scope grantScope) {
        public PublisherPorts {
            Objects.requireNonNull(dataSource);
            Objects.requireNonNull(grantScope);
        }
    }

    @Bean
    @ConditionalOnProperty(prefix = READER, name = "enabled", havingValue = "true")
    PostgresEodAccountCaptureSource eodAccountCaptureReader(ReaderPorts ports, JdbcTemplate jdbc,
            TradingProperties trading, OrderExecutionProperties execution) {
        requireDedicatedPaperConnection(ports.dataSource(), jdbc, trading, execution);
        return new PostgresEodAccountCaptureSource(new JdbcTemplate(ports.dataSource()), ports.grantScope());
    }

    @Bean
    @ConditionalOnProperty(prefix = READER, name = "enabled", havingValue = "true")
    JavaOwnedEodRosterSource eodAccountCaptureRoster(
            @Qualifier("eodAccountCaptureReader") PostgresEodAccountCaptureSource source, ReaderPorts ports,
            OrderRepository orders, ExecutionSession session, Clock clock) {
        return new JavaOwnedEodRosterSource(source, orders, session, ports.calendar(), clock);
    }

    @Bean
    @ConditionalOnProperty(prefix = READER, name = "enabled", havingValue = "true")
    GuardedAccountEodReadiness guardedAccountEodReadiness(
            @Qualifier("eodAccountCaptureRoster") JavaOwnedEodRosterSource roster, Clock clock) {
        return new GuardedAccountEodReadiness(clock, roster);
    }

    @Bean
    @ConditionalOnProperty(prefix = PUBLISHER, name = "enabled", havingValue = "true")
    PostgresEodAccountCapturePublisher eodAccountCapturePublisher(PublisherPorts ports, JdbcTemplate jdbc,
            TradingProperties trading, OrderExecutionProperties execution, Environment environment,
            ObjectProvider<ReaderPorts> readerPorts) {
        requireDedicatedPaperConnection(ports.dataSource(), jdbc, trading, execution);
        if ("true".equalsIgnoreCase(environment.getProperty(READER + ".enabled"))) {
            var reader = readerPorts.getObject();
            if (ports.dataSource() == reader.dataSource() || !ports.grantScope().equals(reader.grantScope())) {
                throw new IllegalStateException("EOD_CAPTURE_ROLE_CONNECTIONS_UNVERIFIED");
            }
        }
        return new PostgresEodAccountCapturePublisher(new JdbcTemplate(ports.dataSource()), ports.grantScope());
    }

    @Bean
    @ConditionalOnProperty(prefix = "kite.operator-control.eod-capture",
            name = {"reader.enabled", "publisher.enabled"}, havingValue = "true")
    GuardedEodCaptureHandoff guardedEodCaptureHandoff(ObjectProvider<FrozenLedgerPort> ledgerPorts,
            @Qualifier("eodOwnershipFrozenLedger") ObjectProvider<FrozenLedgerPort> ownershipLedgerPorts,
            ReaderPorts ports,
            @Qualifier("eodAccountCaptureRoster") JavaOwnedEodRosterSource roster,
            @Qualifier("eodAccountCapturePublisher") PostgresEodAccountCapturePublisher publisher, Clock clock,
            Environment environment) {
        var selectedLedger = "true".equalsIgnoreCase(environment.getProperty(EodOwnershipConfiguration.READER + ".enabled"))
                ? ownershipLedgerPorts.getObject() : null;
        var frozenLedger = new ApprovedEodLedgerSource(scope -> {
            var port = selectedLedger == null ? ledgerPorts.getIfAvailable() : selectedLedger;
            return port == null ? Optional.empty() : port.ledger().readApproved(scope);
        });
        return new GuardedEodCaptureHandoff(frozenLedger,
                (scope, capture) -> switch (publisher.publish(scope, capture)) {
                    case PUBLISHED, REPLAYED -> true;
                    case REJECTED -> false;
                }, roster, ports.calendar(), clock);
    }

    private static void requireDedicatedPaperConnection(DataSource dedicated, JdbcTemplate primary,
            TradingProperties trading, OrderExecutionProperties execution) {
        if (trading.mode() != TradingMode.PAPER || trading.enableLiveTrading() || execution.enabled()) {
            throw new IllegalStateException("EOD_CAPTURE_REQUIRES_PAPER_WITH_EXECUTION_DISABLED");
        }
        if (primary.getDataSource() == null || dedicated == primary.getDataSource()) {
            throw new IllegalStateException("EOD_CAPTURE_DEDICATED_DATA_SOURCE_REQUIRED");
        }
    }
}
