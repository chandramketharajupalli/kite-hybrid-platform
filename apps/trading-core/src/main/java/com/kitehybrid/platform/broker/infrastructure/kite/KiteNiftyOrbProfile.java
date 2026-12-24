package com.kitehybrid.platform.broker.infrastructure.kite;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.kitehybrid.platform.broker.application.BrokerReadException;

import java.util.HashSet;
import java.util.Set;
import java.util.regex.Pattern;

import static com.kitehybrid.platform.broker.application.BrokerReadException.Category.*;

/** Strict owner and capability decoding shared by ORB preflight and scoped evidence. */
final class KiteNiftyOrbProfile {
    private static final Pattern ACCOUNT = Pattern.compile("[A-Za-z0-9]{1,128}");
    private static final Pattern CAPABILITY = Pattern.compile("[A-Z0-9][A-Z0-9_-]{0,31}");
    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .build();

    private KiteNiftyOrbProfile() {}

    record Capabilities(boolean nfoEnabled, boolean misAllowed, boolean limitAllowed, boolean stopLimitAllowed) {
        boolean allowsEntry() {
            return nfoEnabled && misAllowed && limitAllowed && stopLimitAllowed;
        }
    }

    static boolean validAccount(String account) {
        return account != null && ACCOUNT.matcher(account).matches();
    }

    static Capabilities read(String body, String expectedOwner) {
        if (!validAccount(expectedOwner)) throw new BrokerReadException(CONFIGURATION);
        if (body == null) throw new BrokerReadException(INVALID_RESPONSE);
        try {
            JsonNode root = JSON.readTree(body);
            if (root == null || !root.isObject()) throw new BrokerReadException(INVALID_RESPONSE);
            if ("error".equals(root.path("status").textValue())) throw new BrokerReadException(BROKER_API);
            JsonNode data = root.path("data");
            if (!"success".equals(root.path("status").textValue()) || !data.isObject()
                    || !data.path("broker").isTextual() || !data.path("user_id").isTextual()) {
                throw new BrokerReadException(INVALID_RESPONSE);
            }
            if (!KiteBrokerIdentity.BROKER_ID.equals(data.path("broker").textValue())
                    || !expectedOwner.equals(data.path("user_id").textValue())) {
                throw new BrokerReadException(AUTHENTICATION);
            }
            var exchanges = readCapabilities(data.path("exchanges"));
            var products = readCapabilities(data.path("products"));
            var orderTypes = readCapabilities(data.path("order_types"));
            return new Capabilities(exchanges.contains("NFO"), products.contains("MIS"),
                    orderTypes.contains("LIMIT"), orderTypes.contains("SL"));
        } catch (JsonProcessingException invalid) {
            throw new BrokerReadException(INVALID_RESPONSE);
        }
    }

    private static Set<String> readCapabilities(JsonNode values) {
        if (!values.isArray()) throw new BrokerReadException(INVALID_RESPONSE);
        Set<String> result = new HashSet<>();
        for (JsonNode value : values) {
            if (!value.isTextual() || !CAPABILITY.matcher(value.textValue()).matches()
                    || !result.add(value.textValue())) throw new BrokerReadException(INVALID_RESPONSE);
        }
        return result;
    }
}
