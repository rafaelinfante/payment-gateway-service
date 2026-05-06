package net.rafaelinfante.payments.webhook;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.Map;
import net.rafaelinfante.payments.config.GatewayProperties;
import net.rafaelinfante.payments.gateway.GatewayOutcome;
import org.springframework.stereotype.Component;

/**
 * Verifies webhooks from the mock gateway. The scheme mirrors how real providers sign:
 * a {@code t=<unix-seconds>,v1=<hmac>} header where the HMAC covers {@code "<t>.<body>"}.
 * Binding the timestamp into the signed payload lets us reject replays without trusting the
 * clock value on its own.
 */
@Component
public class MockLegacyWebhookVerifier implements WebhookVerifier {

    private static final String SIGNATURE_HEADER = "x-webhook-signature";
    private static final long TOLERANCE_SECONDS = 300;

    private final String secret;
    private final ObjectMapper objectMapper;

    public MockLegacyWebhookVerifier(GatewayProperties properties, ObjectMapper objectMapper) {
        this.secret = properties.mockLegacy().webhookSecret();
        this.objectMapper = objectMapper;
    }

    @Override
    public String gatewayId() {
        return "mock-legacy";
    }

    @Override
    public WebhookNotification verify(String payload, Map<String, String> headers) {
        String header = headers.get(SIGNATURE_HEADER);
        if (header == null) {
            throw new WebhookVerificationException("missing " + SIGNATURE_HEADER + " header");
        }

        long timestamp = 0;
        String provided = null;
        for (String part : header.split(",")) {
            String[] kv = part.trim().split("=", 2);
            if (kv.length != 2) {
                continue;
            }
            if ("t".equals(kv[0])) {
                timestamp = parseTimestamp(kv[1]);
            } else if ("v1".equals(kv[0])) {
                provided = kv[1];
            }
        }

        if (Math.abs(Instant.now().getEpochSecond() - timestamp) > TOLERANCE_SECONDS) {
            throw new WebhookVerificationException("signature timestamp outside tolerance");
        }

        String expected = ConstantTimeHmac.hexSignature(secret, timestamp + "." + payload);
        if (!ConstantTimeHmac.matches(expected, provided)) {
            throw new WebhookVerificationException("signature mismatch");
        }

        return parse(payload);
    }

    private WebhookNotification parse(String payload) {
        try {
            JsonNode root = objectMapper.readTree(payload);
            return new WebhookNotification(
                    gatewayId(),
                    root.path("id").asText(),
                    root.path("type").asText(),
                    root.path("reference").asText(),
                    outcome(root.path("status").asText()));
        } catch (Exception e) {
            throw new WebhookVerificationException("malformed webhook body");
        }
    }

    private static GatewayOutcome outcome(String status) {
        try {
            return GatewayOutcome.valueOf(status);
        } catch (IllegalArgumentException e) {
            return GatewayOutcome.PENDING;
        }
    }

    private static long parseTimestamp(String value) {
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException e) {
            throw new WebhookVerificationException("invalid signature timestamp");
        }
    }
}
