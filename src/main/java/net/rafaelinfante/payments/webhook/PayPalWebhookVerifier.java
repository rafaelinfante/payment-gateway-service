package net.rafaelinfante.payments.webhook;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.PublicKey;
import java.security.Signature;
import java.util.Base64;
import java.util.Map;
import java.util.zip.CRC32;
import net.rafaelinfante.payments.config.GatewayProperties;
import net.rafaelinfante.payments.gateway.GatewayOutcome;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.stereotype.Component;

/**
 * Verifies PayPal webhooks offline. PayPal signs the string
 * {@code transmissionId|transmissionTime|webhookId|crc32(body)} with the cert at
 * {@code paypal-cert-url}; we rebuild that string, CRC the raw body and check the
 * {@code paypal-transmission-sig} against the cert's public key. Registered only when a webhook
 * id is configured.
 */
@Component
@ConditionalOnExpression("'${payments.paypal.webhook-id:}' != ''")
public class PayPalWebhookVerifier implements WebhookVerifier {

    private final String webhookId;
    private final PayPalCertificateProvider certificateProvider;
    private final ObjectMapper objectMapper;

    public PayPalWebhookVerifier(GatewayProperties properties, PayPalCertificateProvider certificateProvider,
                                 ObjectMapper objectMapper) {
        this.webhookId = properties.paypal().webhookId();
        this.certificateProvider = certificateProvider;
        this.objectMapper = objectMapper;
    }

    @Override
    public String gatewayId() {
        return "paypal";
    }

    @Override
    public WebhookNotification verify(String payload, Map<String, String> headers) {
        String transmissionId = required(headers, "paypal-transmission-id");
        String transmissionTime = required(headers, "paypal-transmission-time");
        String certUrl = required(headers, "paypal-cert-url");
        String signature = required(headers, "paypal-transmission-sig");
        String algorithm = headers.getOrDefault("paypal-auth-algo", "SHA256withRSA");

        String message = String.join("|", transmissionId, transmissionTime, webhookId, Long.toString(crc32(payload)));
        PublicKey publicKey = certificateProvider.resolve(certUrl);
        if (!verifySignature(algorithm, publicKey, message, signature)) {
            throw new WebhookVerificationException("PayPal signature verification failed");
        }
        return parse(payload);
    }

    private WebhookNotification parse(String payload) {
        try {
            JsonNode root = objectMapper.readTree(payload);
            JsonNode resource = root.path("resource");
            String orderId = resource.path("supplementary_data").path("related_ids").path("order_id").asText(null);
            String reference = (orderId != null && !orderId.isBlank()) ? orderId : resource.path("id").asText();
            String eventType = root.path("event_type").asText();
            return new WebhookNotification("paypal", root.path("id").asText(), eventType, reference, mapType(eventType));
        } catch (Exception e) {
            throw new WebhookVerificationException("malformed PayPal event body");
        }
    }

    private static GatewayOutcome mapType(String eventType) {
        return switch (eventType) {
            case "PAYMENT.CAPTURE.COMPLETED", "CHECKOUT.ORDER.COMPLETED" -> GatewayOutcome.CAPTURED;
            case "CHECKOUT.ORDER.APPROVED", "PAYMENT.AUTHORIZATION.CREATED" -> GatewayOutcome.AUTHORIZED;
            case "PAYMENT.CAPTURE.REFUNDED" -> GatewayOutcome.REFUNDED;
            case "PAYMENT.CAPTURE.DENIED" -> GatewayOutcome.FAILED;
            case "PAYMENT.AUTHORIZATION.VOIDED" -> GatewayOutcome.CANCELLED;
            default -> GatewayOutcome.PENDING;
        };
    }

    private static long crc32(String payload) {
        CRC32 crc = new CRC32();
        crc.update(payload.getBytes(StandardCharsets.UTF_8));
        return crc.getValue();
    }

    private static boolean verifySignature(String algorithm, PublicKey publicKey, String message, String signatureB64) {
        try {
            Signature signature = Signature.getInstance(algorithm);
            signature.initVerify(publicKey);
            signature.update(message.getBytes(StandardCharsets.UTF_8));
            return signature.verify(Base64.getDecoder().decode(signatureB64));
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            throw new WebhookVerificationException("PayPal signature check error: " + e.getMessage());
        }
    }

    private static String required(Map<String, String> headers, String name) {
        String value = headers.get(name);
        if (value == null || value.isBlank()) {
            throw new WebhookVerificationException("missing " + name + " header");
        }
        return value;
    }
}
