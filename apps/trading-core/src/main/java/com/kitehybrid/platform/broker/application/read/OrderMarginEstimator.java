package com.kitehybrid.platform.broker.application.read;
import com.kitehybrid.platform.broker.domain.read.OrderMarginQuote;
/** Read-only calculation. No placement, reservation, authorization, retry or caching. */
@FunctionalInterface
public interface OrderMarginEstimator {
    OrderMarginQuote estimate(OrderMarginQuote.Request request);

    /** Bounded LIMIT risk needs an explicit exact-price provider. Existing MARKET providers are unavailable. */
    default OrderMarginQuote estimateLimit(OrderMarginQuote.Request request) {
        return UNAVAILABLE.estimate(request);
    }

    OrderMarginEstimator UNAVAILABLE = request -> { throw new IllegalStateException("MARGIN_ESTIMATE_UNAVAILABLE"); };
}
