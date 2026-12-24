package com.kitehybrid.platform.broker.infrastructure.kite;

import com.kitehybrid.platform.instrument.application.InstrumentRegistry;
import com.kitehybrid.platform.orb.application.NiftyOrbAccountCapture;
import com.kitehybrid.platform.orb.application.NiftyOrbKiteExecutionBridge;
import com.kitehybrid.platform.orb.application.NiftyOrbReleaseAuthorization;
import com.kitehybrid.platform.orb.application.NiftyOrbReleaseEvidence;
import com.kitehybrid.platform.order.application.OrderExecutionGateway;
import com.kitehybrid.platform.order.application.OrderExecutionProperties;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;
import java.time.Duration;

@Configuration(proxyBeanMethods = false)
public class KiteOrderConfiguration {
    @Bean @ConditionalOnProperty(prefix = "kite.order-execution", name = "enabled", havingValue = "true")
    OrderExecutionGateway kiteOrderAdapter(KiteRestTransport transport, InstrumentRegistry instruments,
                                           OrderExecutionProperties properties) {
        return new KiteOrderAdapter(transport, instruments, properties);
    }

    /** Explicit composition keeps the ORB gateway, evidence and identity on one session. */
    static NiftyOrbKiteExecutionBridge bindOrbBridge(KiteRestTransport transport, KiteSession session,
                                                     InstrumentRegistry instruments, OrderExecutionProperties properties,
                                                     String approvedAccount, NiftyOrbReleaseEvidence.Repository reviews,
                                                     Clock clock, Duration maximumAge) {
        var approvals = new NiftyOrbReleaseEvidence(reviews, clock);
        var release = new NiftyOrbReleaseAuthorization(session, approvedAccount, properties::enabled, approvals, clock);
        var evidence = new KiteNiftyOrbEvidenceProvider(transport, session, instruments, approvedAccount, release,
                clock, maximumAge);
        return new NiftyOrbKiteExecutionBridge(new KiteOrderAdapter(transport, instruments, properties), session,
                new NiftyOrbAccountCapture(clock, maximumAge), evidence, release, clock);
    }
}
