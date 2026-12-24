package com.kitehybrid.platform.broker.infrastructure.kite;

import com.kitehybrid.platform.instrument.domain.Instrument;
import com.kitehybrid.platform.instrument.infrastructure.InMemoryInstrumentRegistry;
import com.kitehybrid.platform.order.application.OrderExecutionGateway;
import com.kitehybrid.platform.order.application.OrderExecutionProperties;
import com.kitehybrid.platform.shared.application.ExecutionSession;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.time.Instant;
import java.util.List;

/** Exposes the package-private order adapter to fixture tests through an in-process transport. */
public record MockKiteOrderTransport(MockRestServiceServer server, OrderExecutionGateway gateway,
                                     ExecutionSession session) {
    public static final String BASE = "http://127.0.0.1";

    public static MockKiteOrderTransport withInstruments(List<Instrument> instruments, Instant observedAt) {
        var builder = RestClient.builder().baseUrl(BASE);
        var server = MockRestServiceServer.bindTo(builder).build();
        var session = new KiteSession(new KiteProperties("syntheticKey", "syntheticSecret", "syntheticToken", true));
        session.profileValidated();
        var registry = new InMemoryInstrumentRegistry();
        registry.replace(instruments, observedAt);
        var gateway = new KiteOrderAdapter(new KiteRestTransport(builder.build(), session), registry,
                new OrderExecutionProperties(true));
        return new MockKiteOrderTransport(server, gateway, session);
    }
}
