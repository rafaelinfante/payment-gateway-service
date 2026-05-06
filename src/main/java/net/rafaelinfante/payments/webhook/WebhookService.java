package net.rafaelinfante.payments.webhook;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import net.rafaelinfante.payments.domain.EventSource;
import net.rafaelinfante.payments.domain.WebhookEvent;
import net.rafaelinfante.payments.repository.PaymentRepository;
import net.rafaelinfante.payments.repository.WebhookEventRepository;
import net.rafaelinfante.payments.service.PaymentStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

/**
 * Verifies an inbound webhook, deduplicates it on (gateway, event id), and applies the
 * resulting outcome to the matching payment. The unique constraint on {@code webhook_events}
 * is what makes redelivery a no-op rather than a double-apply.
 */
@Service
public class WebhookService {

    private static final Logger log = LoggerFactory.getLogger(WebhookService.class);

    private final Map<String, WebhookVerifier> verifiers;
    private final WebhookEventRepository webhookEvents;
    private final PaymentRepository payments;
    private final PaymentStore store;

    public WebhookService(List<WebhookVerifier> verifiers, WebhookEventRepository webhookEvents,
                          PaymentRepository payments, PaymentStore store) {
        this.verifiers = verifiers.stream()
                .collect(Collectors.toUnmodifiableMap(WebhookVerifier::gatewayId, Function.identity()));
        this.webhookEvents = webhookEvents;
        this.payments = payments;
        this.store = store;
    }

    public WebhookResult handle(String gateway, String payload, Map<String, String> headers) {
        WebhookVerifier verifier = verifiers.get(gateway);
        if (verifier == null) {
            throw new WebhookVerificationException("no webhook verifier registered for gateway '" + gateway + "'");
        }

        WebhookNotification notification = verifier.verify(payload, headers);
        if (!record(notification)) {
            log.debug("ignoring duplicate {} webhook {}", gateway, notification.externalEventId());
            return WebhookResult.duplicate();
        }

        payments.findByGatewayAndGatewayReference(gateway, notification.gatewayReference())
                .ifPresent(payment -> store.applyExternalOutcome(payment.getId(), notification.outcome(),
                        EventSource.WEBHOOK, "webhook: " + notification.eventType()));
        return WebhookResult.processed();
    }

    private boolean record(WebhookNotification notification) {
        if (webhookEvents.existsByGatewayAndExternalId(notification.gateway(), notification.externalEventId())) {
            return false;
        }
        try {
            webhookEvents.save(new WebhookEvent(notification.gateway(),
                    notification.externalEventId(), notification.eventType()));
            return true;
        } catch (DataIntegrityViolationException concurrentDelivery) {
            return false;
        }
    }
}
