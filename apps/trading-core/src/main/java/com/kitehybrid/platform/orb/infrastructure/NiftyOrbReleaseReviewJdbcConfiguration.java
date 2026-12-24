package com.kitehybrid.platform.orb.infrastructure;

import com.kitehybrid.platform.orb.application.NiftyOrbReleaseEvidence.Repository;
import com.kitehybrid.platform.orb.infrastructure.PostgresNiftyOrbReleaseReviewGrantProvisioner.Scope;
import com.kitehybrid.platform.orb.infrastructure.PostgresNiftyOrbReleaseReviewStore.Writer;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import javax.sql.DataSource;
import java.time.Clock;
import java.util.Objects;
import java.util.Optional;

/** Explicit V31 connections for release evidence and owner mutations. */
@Configuration(proxyBeanMethods = false)
public class NiftyOrbReleaseReviewJdbcConfiguration {
    public record Ports(Scope scope, String accountId, Optional<DataSource> reader, Optional<DataSource> writer) {
        public Ports {
            Objects.requireNonNull(scope);
            Objects.requireNonNull(accountId);
            Objects.requireNonNull(reader);
            Objects.requireNonNull(writer);
            if (reader.isPresent() && writer.filter(dataSource -> dataSource == reader.orElseThrow()).isPresent()) {
                throw new IllegalArgumentException("V31_ORB_RELEASE_DEDICATED_DATA_SOURCES_REQUIRED");
            }
        }

        @Override public String toString() { return "NiftyOrbReleaseReviewJdbcPorts[withheld]"; }
    }

    @Bean
    @ConditionalOnProperty(prefix = "kite.nifty-orb.release.reader", name = "enabled", havingValue = "true")
    Repository niftyOrbReleaseReviewReader(Ports ports, Clock clock) {
        var reader = ports.reader().orElseThrow(() -> new IllegalStateException("V31_ORB_RELEASE_READER_REQUIRED"));
        return PostgresNiftyOrbReleaseReviewStore.reader(reader, ports.scope(), ports.accountId(), clock);
    }

    @Bean
    @ConditionalOnProperty(prefix = "kite.nifty-orb.release.writer", name = "enabled", havingValue = "true")
    Writer niftyOrbReleaseReviewWriter(Ports ports, Clock clock) {
        var writer = ports.writer().orElseThrow(() -> new IllegalStateException("V31_ORB_RELEASE_WRITER_REQUIRED"));
        return PostgresNiftyOrbReleaseReviewStore.writer(writer, ports.scope(), ports.accountId(), clock);
    }
}
