package com.kitehybrid.platform.broker.infrastructure.kite;
import com.kitehybrid.platform.broker.application.BrokerReadException;
import com.kitehybrid.platform.instrument.application.InstrumentMasterProvider;
import com.kitehybrid.platform.instrument.domain.Instrument;
import java.util.List;
import java.util.Locale;

import static com.kitehybrid.platform.broker.application.BrokerReadException.Category.CONFIGURATION;

public final class KiteInstrumentMasterAdapter implements InstrumentMasterProvider {
    private final KiteRestTransport transport;
    private final KiteInstrumentCsvMapper mapper = new KiteInstrumentCsvMapper();
    KiteInstrumentMasterAdapter(KiteRestTransport transport) { this.transport = transport; }
    @Override public List<Instrument> retrieve() {
        return mapper.map(transport.get(KiteRestTransport.Endpoint.INSTRUMENTS));
    }

    Instrument retrieveNseCash(String tradingSymbol) {
        if (tradingSymbol == null || tradingSymbol.isBlank() || tradingSymbol.length() > 128
                || tradingSymbol.chars().anyMatch(Character::isISOControl)) {
            throw new BrokerReadException(CONFIGURATION);
        }
        var symbol = tradingSymbol.strip().toUpperCase(Locale.ROOT);
        return mapper.mapSingleNseCash(transport.get(KiteRestTransport.Endpoint.NSE_INSTRUMENTS), symbol);
    }
}
