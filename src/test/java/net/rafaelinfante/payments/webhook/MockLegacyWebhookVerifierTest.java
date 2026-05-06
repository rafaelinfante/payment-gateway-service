package net.rafaelinfante.payments.webhook;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.Map;
import net.rafaelinfante.payments.config.GatewayProperties;
import net.rafaelinfante.payments.gateway.GatewayOutcome;
import org.junit.jupiter.api.Test;

class MockLegacyWebhookVerifierTest {

    private static final String SECRET = "whsec_test_secret";
    private static final String PAYLOAD =
            "{\"id\":\"evt_1\",\"type\":\"payment.captured\",\"reference\":\"LGY-abc\",\"status\":\"CAPTURED\"}";

    private final MockLegacyWebhookVerifier verifier = new MockLegacyWebhookVerifier(
            new GatewayProperties("mock-legacy", "http://localhost:8080", null, null, null, null,
                    new GatewayProperties.MockLegacy(SECRET)),
            new ObjectMapper());

    @Test
    void acceptsAndParsesAValidlySignedWebhook() {
        WebhookNotification notification = verifier.verify(PAYLOAD, signedHeaders(Instant.now().getEpochSecond()));

        assertThat(notification.gateway()).isEqualTo("mock-legacy");
        assertThat(notification.externalEventId()).isEqualTo("evt_1");
        assertThat(notification.gatewayReference()).isEqualTo("LGY-abc");
        assertThat(notification.outcome()).isEqualTo(GatewayOutcome.CAPTURED);
    }

    @Test
    void rejectsATamperedSignature() {
        long timestamp = Instant.now().getEpochSecond();
        String signature = ConstantTimeHmac.hexSignature(SECRET, timestamp + "." + PAYLOAD);
        char flipped = signature.charAt(0) == 'a' ? 'b' : 'a';
        String forged = "t=%d,v1=%s".formatted(timestamp, flipped + signature.substring(1));

        assertThatThrownBy(() -> verifier.verify(PAYLOAD, Map.of("x-webhook-signature", forged)))
                .isInstanceOf(WebhookVerificationException.class);
    }

    @Test
    void rejectsAReplayedTimestamp() {
        long old = Instant.now().getEpochSecond() - 3600;
        assertThatThrownBy(() -> verifier.verify(PAYLOAD, signedHeaders(old)))
                .isInstanceOf(WebhookVerificationException.class)
                .hasMessageContaining("tolerance");
    }

    @Test
    void rejectsAMissingSignatureHeader() {
        assertThatThrownBy(() -> verifier.verify(PAYLOAD, Map.of()))
                .isInstanceOf(WebhookVerificationException.class);
    }

    private Map<String, String> signedHeaders(long timestamp) {
        String signature = ConstantTimeHmac.hexSignature(SECRET, timestamp + "." + PAYLOAD);
        return Map.of("x-webhook-signature", "t=%d,v1=%s".formatted(timestamp, signature));
    }
}
