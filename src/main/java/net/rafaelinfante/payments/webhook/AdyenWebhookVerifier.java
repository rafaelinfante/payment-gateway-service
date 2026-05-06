package net.rafaelinfante.payments.webhook;

import com.adyen.model.notification.NotificationRequest;
import com.adyen.model.notification.NotificationRequestItem;
import com.adyen.util.HMACValidator;
import java.io.IOException;
import java.security.SignatureException;
import java.util.List;
import java.util.Map;
import net.rafaelinfante.payments.config.GatewayProperties;
import net.rafaelinfante.payments.gateway.GatewayOutcome;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.stereotype.Component;

/**
 * Verifies Adyen webhooks by validating the HMAC signature Adyen attaches to each
 * notification item ({@code additionalData.hmacSignature}) with the SDK's {@link HMACValidator}.
 * Registered only when an HMAC key is configured. Modifications (capture, refund) reference the
 * original payment through {@code originalReference}, which is what we matched on.
 */
@Component
@ConditionalOnExpression("'${payments.adyen.hmac-key:}' != ''")
public class AdyenWebhookVerifier implements WebhookVerifier {

    private final String hmacKey;
    private final HMACValidator hmacValidator = new HMACValidator();

    public AdyenWebhookVerifier(GatewayProperties properties) {
        this.hmacKey = properties.adyen().hmacKey();
    }

    @Override
    public String gatewayId() {
        return "adyen";
    }

    @Override
    public WebhookNotification verify(String payload, Map<String, String> headers) {
        NotificationRequest request;
        try {
            request = NotificationRequest.fromJson(payload);
        } catch (IOException e) {
            throw new WebhookVerificationException("malformed Adyen notification");
        }
        List<NotificationRequestItem> items = request.getNotificationItems();
        if (items == null || items.isEmpty()) {
            throw new WebhookVerificationException("Adyen notification had no items");
        }

        NotificationRequestItem item = items.get(0);
        try {
            if (!hmacValidator.validateHMAC(item, hmacKey)) {
                throw new WebhookVerificationException("Adyen HMAC signature mismatch");
            }
        } catch (IllegalArgumentException | SignatureException e) {
            throw new WebhookVerificationException("Adyen HMAC validation failed: " + e.getMessage());
        }

        // Pay-by-Link echoes our merchant reference, which is how we stored the payment; fall back
        // to the original/psp reference for modification notifications.
        String reference = firstNonBlank(item.getMerchantReference(), item.getOriginalReference(),
                item.getPspReference());
        String eventId = item.getPspReference() + ":" + item.getEventCode();
        return new WebhookNotification("adyen", eventId, item.getEventCode(), reference, mapOutcome(item));
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return null;
    }

    private static GatewayOutcome mapOutcome(NotificationRequestItem item) {
        if (!item.isSuccess()) {
            return GatewayOutcome.FAILED;
        }
        return switch (item.getEventCode()) {
            case "AUTHORISATION" -> GatewayOutcome.AUTHORIZED;
            case "CAPTURE" -> GatewayOutcome.CAPTURED;
            case "REFUND" -> GatewayOutcome.REFUNDED;
            case "CANCELLATION" -> GatewayOutcome.CANCELLED;
            default -> GatewayOutcome.PENDING;
        };
    }
}
