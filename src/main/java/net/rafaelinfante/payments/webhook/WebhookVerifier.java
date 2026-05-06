package net.rafaelinfante.payments.webhook;

import java.util.Map;

/**
 * Verifies the authenticity of an inbound webhook for one gateway and reduces it to a
 * {@link WebhookNotification}. Implementations must reject anything they cannot prove came
 * from the provider by throwing {@link WebhookVerificationException}.
 */
public interface WebhookVerifier {

    String gatewayId();

    WebhookNotification verify(String payload, Map<String, String> headers);
}
