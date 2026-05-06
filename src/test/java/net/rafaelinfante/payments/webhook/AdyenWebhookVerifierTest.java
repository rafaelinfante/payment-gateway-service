package net.rafaelinfante.payments.webhook;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.adyen.model.notification.Amount;
import com.adyen.model.notification.NotificationRequest;
import com.adyen.model.notification.NotificationRequestItem;
import com.adyen.util.HMACValidator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.rafaelinfante.payments.config.GatewayProperties;
import net.rafaelinfante.payments.gateway.GatewayOutcome;
import org.junit.jupiter.api.Test;

class AdyenWebhookVerifierTest {

    private static final String KEY = "0123456789ABCDEF0123456789ABCDEF0123456789ABCDEF0123456789ABCDEF";

    private static GatewayProperties properties(String hmacKey) {
        return new GatewayProperties("mock-legacy", "http://localhost:8080", null, null,
                new GatewayProperties.Adyen("api-key", "MerchantAccount", hmacKey),
                null, new GatewayProperties.MockLegacy("x"));
    }

    private static String signedNotification(String eventCode, boolean success,
                                             String pspReference, String originalReference) throws Exception {
        NotificationRequestItem item = new NotificationRequestItem()
                .setEventCode(eventCode)
                .setSuccess(success)
                .setPspReference(pspReference)
                .setOriginalReference(originalReference)
                .setMerchantReference("order-1")
                .setAmount(new Amount().currency("EUR").value(1000L));
        String hmac = new HMACValidator().calculateHMAC(item, KEY);
        item.setAdditionalData(new HashMap<>(Map.of("hmacSignature", hmac)));
        NotificationRequest request = new NotificationRequest();
        request.setNotificationItems(List.of(item));
        return request.toJson();
    }

    @Test
    void acceptsAValidlySignedCaptureNotification() throws Exception {
        String json = signedNotification("CAPTURE", true, "PSP-CAPTURE-1", "PSP-AUTH-1");

        WebhookNotification notification = new AdyenWebhookVerifier(properties(KEY)).verify(json, Map.of());

        assertThat(notification.gateway()).isEqualTo("adyen");
        assertThat(notification.outcome()).isEqualTo(GatewayOutcome.CAPTURED);
        // matched back to the payment by the merchant reference we sent on Pay by Link
        assertThat(notification.gatewayReference()).isEqualTo("order-1");
    }

    @Test
    void mapsRefusedAuthorisationToFailed() throws Exception {
        String json = signedNotification("AUTHORISATION", false, "PSP-2", null);

        WebhookNotification notification = new AdyenWebhookVerifier(properties(KEY)).verify(json, Map.of());

        assertThat(notification.outcome()).isEqualTo(GatewayOutcome.FAILED);
        assertThat(notification.gatewayReference()).isEqualTo("order-1");
    }

    @Test
    void rejectsANotificationSignedWithAnotherKey() throws Exception {
        String json = signedNotification("AUTHORISATION", true, "PSP-3", null);
        String otherKey = "FEDCBA9876543210FEDCBA9876543210FEDCBA9876543210FEDCBA9876543210";

        assertThatThrownBy(() -> new AdyenWebhookVerifier(properties(otherKey)).verify(json, Map.of()))
                .isInstanceOf(WebhookVerificationException.class);
    }
}
