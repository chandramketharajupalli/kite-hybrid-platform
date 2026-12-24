package com.kitehybrid.platform.broker.infrastructure.kite;

import com.kitehybrid.platform.broker.application.BrokerReadException;
import com.kitehybrid.platform.instrument.application.InstrumentRegistry;
import com.kitehybrid.platform.instrument.domain.Instrument;
import com.kitehybrid.platform.instrument.domain.InstrumentSnapshot;
import com.kitehybrid.platform.orb.application.NiftyOrbAccountCapture.Capture;
import com.kitehybrid.platform.orb.application.NiftyOrbAccountCapture.Entitlement;
import com.kitehybrid.platform.orb.application.NiftyOrbBrokerReview;
import com.kitehybrid.platform.orb.application.NiftyOrbKiteExecutionBridge.EvidenceSource;
import com.kitehybrid.platform.orb.application.NiftyOrbKiteExecutionBridge.Observation;
import com.kitehybrid.platform.orb.application.NiftyOrbKiteExecutionBridge.ReleaseGate;
import com.kitehybrid.platform.orb.domain.NiftyOrbContractSelector;
import com.kitehybrid.platform.orb.domain.NiftyOrbEntryRisk.Scope;
import com.kitehybrid.platform.orb.domain.NiftyOrbStrategy;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

import static com.kitehybrid.platform.broker.infrastructure.kite.KiteRestTransport.Endpoint.*;

/** On-demand ORB evidence for one independently approved Kite owner. */
final class KiteNiftyOrbEvidenceProvider implements EvidenceSource {
    private final KiteRestTransport transport;
    private final KiteSession session;
    private final InstrumentRegistry instruments;
    private final KiteTradingReadMapper mapper;
    private final String approvedAccount;
    private final ReleaseGate release;
    private final Clock clock;
    private final Duration maximumAge;

    KiteNiftyOrbEvidenceProvider(KiteRestTransport transport, KiteSession session, InstrumentRegistry instruments,
                                 String approvedAccount, ReleaseGate release, Clock clock, Duration maximumAge) {
        this.transport = Objects.requireNonNull(transport);
        this.session = Objects.requireNonNull(session);
        this.instruments = Objects.requireNonNull(instruments);
        this.release = Objects.requireNonNull(release);
        this.clock = Objects.requireNonNull(clock);
        this.maximumAge = Objects.requireNonNull(maximumAge);
        if (!transport.usesSession(session) || !KiteNiftyOrbProfile.validAccount(approvedAccount)
                || maximumAge.isNegative() || maximumAge.isZero()) {
            throw new IllegalArgumentException("ORB_BROKER_EVIDENCE_CONFIGURATION");
        }
        this.approvedAccount = approvedAccount;
        this.mapper = new KiteTradingReadMapper(instruments);
    }

    boolean allows(Scope scope, Instrument contract) {
        synchronized (session) {
            try {
                return scope != null && approvedAccount.equals(scope.accountId()) && scope.sessionId() != null
                        && NiftyOrbStrategy.date(clock.instant()).equals(scope.tradingDay())
                        && NiftyOrbContractSelector.isNiftyOption(contract)
                        && !contract.expiry().orElseThrow().isBefore(scope.tradingDay())
                        && release.allows(scope, contract) && session.enabled() && session.authenticated()
                        && session.tokenAvailable() && session.executionIdentity().filter(scope.sessionId()::equals).isPresent();
            } catch (RuntimeException unavailable) {
                return false;
            }
        }
    }

    @Override public Optional<Observation> capture(Scope scope, Instrument contract) {
        synchronized (session) {
            try {
                var startedAt = clock.instant();
                var master = instruments.snapshot();
                checkpoint(scope, contract, master, startedAt, startedAt);

                var profile = KiteNiftyOrbProfile.read(transport.get(PROFILE), approvedAccount);
                var profileAt = checkpoint(scope, contract, master, startedAt, startedAt);
                var orders = mapper.orders(transport.get(ORDERS), master);
                var ordersAt = checkpoint(scope, contract, master, startedAt, profileAt);
                var trades = mapper.trades(transport.get(TRADES), master);
                var tradesAt = checkpoint(scope, contract, master, startedAt, ordersAt);
                var positions = mapper.positions(transport.get(POSITIONS), master);
                var positionsAt = checkpoint(scope, contract, master, startedAt, tradesAt);
                var closingProfile = KiteNiftyOrbProfile.read(transport.get(PROFILE), approvedAccount);
                checkpoint(scope, contract, master, startedAt, positionsAt);
                if (!profile.equals(closingProfile)) return Optional.empty();

                var broker = new NiftyOrbBrokerReview.Capture(scope, scope, true, startedAt, ordersAt, tradesAt, positionsAt,
                        orders, trades, positions);
                var entitlement = new Entitlement(scope, profileAt, profile.nfoEnabled(), profile.misAllowed(),
                        profile.limitAllowed(), profile.stopLimitAllowed());
                return Optional.of(new Observation(master, new Capture(broker, entitlement)));
            } catch (RuntimeException unavailable) {
                return Optional.empty();
            }
        }
    }

    private Instant checkpoint(Scope scope, Instrument contract, InstrumentSnapshot master, Instant startedAt,
                               Instant previous) {
        if (!allows(scope, contract) || master.version() < 1 || instruments.snapshot() != master
                || master.refreshedAt().isAfter(startedAt)
                || !scope.tradingDay().equals(NiftyOrbStrategy.date(master.refreshedAt()))
                || !contract.equals(master.byId().get(contract.id()))) {
            throw new BrokerReadException(BrokerReadException.Category.CONFIGURATION);
        }
        var now = clock.instant();
        if (now.isBefore(previous) || Duration.between(startedAt, now).compareTo(maximumAge) > 0
                || !scope.tradingDay().equals(NiftyOrbStrategy.date(now))) {
            throw new BrokerReadException(BrokerReadException.Category.INVALID_RESPONSE);
        }
        return now;
    }
}
