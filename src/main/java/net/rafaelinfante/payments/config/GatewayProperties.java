package net.rafaelinfante.payments.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "payments")
public record GatewayProperties(
        String defaultGateway,
        String baseUrl,
        Reconciliation reconciliation,
        Stripe stripe,
        Adyen adyen,
        Paypal paypal,
        MockLegacy mockLegacy) {

    public record Reconciliation(boolean enabled, Duration fixedDelay, int batchSize) {
    }

    public record Stripe(String apiKey, String webhookSecret) {
        public boolean configured() {
            return apiKey != null && !apiKey.isBlank();
        }
    }

    public record Adyen(String apiKey, String merchantAccount, String hmacKey) {
        public boolean configured() {
            return apiKey != null && !apiKey.isBlank() && merchantAccount != null && !merchantAccount.isBlank();
        }
    }

    public record Paypal(String clientId, String clientSecret, String webhookId) {
        public boolean configured() {
            return clientId != null && !clientId.isBlank() && clientSecret != null && !clientSecret.isBlank();
        }
    }

    public record MockLegacy(String webhookSecret) {
    }
}
