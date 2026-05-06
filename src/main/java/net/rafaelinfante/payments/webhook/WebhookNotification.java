package net.rafaelinfante.payments.webhook;

import net.rafaelinfante.payments.gateway.GatewayOutcome;

/**
 * A verified webhook reduced to the bits the service acts on: which event it was (for
 * deduplication), which payment it concerns, and the resulting outcome.
 */
public record WebhookNotification(
        String gateway,
        String externalEventId,
        String eventType,
        String gatewayReference,
        GatewayOutcome outcome) {
}
