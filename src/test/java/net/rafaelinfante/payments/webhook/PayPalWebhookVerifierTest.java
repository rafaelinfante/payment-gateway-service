package net.rafaelinfante.payments.webhook;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.util.Base64;
import java.util.Map;
import java.util.zip.CRC32;
import net.rafaelinfante.payments.config.GatewayProperties;
import net.rafaelinfante.payments.gateway.GatewayOutcome;
import org.junit.jupiter.api.Test;

class PayPalWebhookVerifierTest {

    private static final String WEBHOOK_ID = "WH-TEST-1";
    private final KeyPair keyPair = generateKeyPair();
    private final PayPalWebhookVerifier verifier = new PayPalWebhookVerifier(
            properties(WEBHOOK_ID), certUrl -> keyPair.getPublic(), new ObjectMapper());

    @Test
    void verifiesAndParsesASignedCaptureEvent() throws Exception {
        String payload = """
                {"id":"WH-EVT-1","event_type":"PAYMENT.CAPTURE.COMPLETED",
                 "resource":{"id":"CAP-1","supplementary_data":{"related_ids":{"order_id":"ORDER-9"}}}}""";

        WebhookNotification notification = verifier.verify(payload, signedHeaders(payload));

        assertThat(notification.gateway()).isEqualTo("paypal");
        assertThat(notification.outcome()).isEqualTo(GatewayOutcome.CAPTURED);
        assertThat(notification.externalEventId()).isEqualTo("WH-EVT-1");
        assertThat(notification.gatewayReference()).isEqualTo("ORDER-9");
    }

    @Test
    void rejectsATamperedBody() throws Exception {
        String payload = """
                {"id":"WH-EVT-2","event_type":"PAYMENT.CAPTURE.COMPLETED","resource":{"id":"CAP-2"}}""";
        Map<String, String> headers = signedHeaders(payload);
        String tampered = payload.replace("CAP-2", "CAP-EVIL");

        assertThatThrownBy(() -> verifier.verify(tampered, headers))
                .isInstanceOf(WebhookVerificationException.class);
    }

    @Test
    void rejectsAMissingSignatureHeader() {
        assertThatThrownBy(() -> verifier.verify("{}", Map.of("paypal-transmission-id", "x")))
                .isInstanceOf(WebhookVerificationException.class);
    }

    private Map<String, String> signedHeaders(String payload) throws Exception {
        String transmissionId = "txn-1";
        String transmissionTime = "2026-06-24T00:00:00Z";
        String message = String.join("|", transmissionId, transmissionTime, WEBHOOK_ID, Long.toString(crc32(payload)));
        Signature signer = Signature.getInstance("SHA256withRSA");
        signer.initSign(keyPair.getPrivate());
        signer.update(message.getBytes(StandardCharsets.UTF_8));
        String signature = Base64.getEncoder().encodeToString(signer.sign());
        return Map.of(
                "paypal-transmission-id", transmissionId,
                "paypal-transmission-time", transmissionTime,
                "paypal-cert-url", "https://api.paypal.com/v1/cert.pem",
                "paypal-transmission-sig", signature,
                "paypal-auth-algo", "SHA256withRSA");
    }

    private static long crc32(String payload) {
        CRC32 crc = new CRC32();
        crc.update(payload.getBytes(StandardCharsets.UTF_8));
        return crc.getValue();
    }

    private static GatewayProperties properties(String webhookId) {
        return new GatewayProperties("mock-legacy", "http://localhost:8080", null, null, null,
                new GatewayProperties.Paypal("client", "secret", webhookId),
                new GatewayProperties.MockLegacy("x"));
    }

    private static KeyPair generateKeyPair() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            return generator.generateKeyPair();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
