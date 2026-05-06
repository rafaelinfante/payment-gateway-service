package net.rafaelinfante.payments.webhook;

import com.stripe.exception.SignatureVerificationException;
import com.stripe.model.Charge;
import com.stripe.model.Event;
import com.stripe.model.PaymentIntent;
import com.stripe.model.StripeObject;
import com.stripe.model.checkout.Session;
import com.stripe.net.Webhook;
import java.util.Map;
import java.util.Optional;
import net.rafaelinfante.payments.config.GatewayProperties;
import net.rafaelinfante.payments.gateway.GatewayOutcome;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.stereotype.Component;

/**
 * Verifies Stripe webhooks with the SDK's {@code Webhook.constructEvent}, which checks the
 * {@code Stripe-Signature} HMAC in constant time and enforces a timestamp tolerance against
 * replays. Registered only when a webhook secret is configured.
 */
@Component
@ConditionalOnExpression("'${payments.stripe.webhook-secret:}' != ''")
public class StripeWebhookVerifier implements WebhookVerifier {

    private static final String SIGNATURE_HEADER = "stripe-signature";

    private final String webhookSecret;

    public StripeWebhookVerifier(GatewayProperties properties) {
        this.webhookSecret = properties.stripe().webhookSecret();
    }

    @Override
    public String gatewayId() {
        return "stripe";
    }

    @Override
    public WebhookNotification verify(String payload, Map<String, String> headers) {
        String signature = headers.get(SIGNATURE_HEADER);
        if (signature == null) {
            throw new WebhookVerificationException("missing " + SIGNATURE_HEADER + " header");
        }
        try {
            Event event = Webhook.constructEvent(payload, signature, webhookSecret);
            return new WebhookNotification("stripe", event.getId(), event.getType(),
                    paymentIntentId(event), mapType(event.getType()));
        } catch (SignatureVerificationException e) {
            throw new WebhookVerificationException("Stripe signature verification failed");
        }
    }

    private static GatewayOutcome mapType(String type) {
        return switch (type) {
            case "checkout.session.completed", "payment_intent.succeeded" -> GatewayOutcome.CAPTURED;
            case "payment_intent.amount_capturable_updated" -> GatewayOutcome.AUTHORIZED;
            case "payment_intent.canceled" -> GatewayOutcome.CANCELLED;
            case "payment_intent.payment_failed" -> GatewayOutcome.FAILED;
            case "charge.refunded" -> GatewayOutcome.REFUNDED;
            default -> GatewayOutcome.PENDING;
        };
    }

    private static String paymentIntentId(Event event) {
        Optional<StripeObject> object = event.getDataObjectDeserializer().getObject();
        if (object.isPresent()) {
            StripeObject stripeObject = object.get();
            if (stripeObject instanceof PaymentIntent paymentIntent) {
                return paymentIntent.getId();
            }
            if (stripeObject instanceof Session session) {
                return session.getPaymentIntent();
            }
            if (stripeObject instanceof Charge charge) {
                return charge.getPaymentIntent();
            }
        }
        return null;
    }
}
