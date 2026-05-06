package net.rafaelinfante.payments.gateway;

import net.rafaelinfante.payments.domain.PaymentStatus;

/**
 * Normalised result of a gateway operation. Each adapter maps its provider-specific
 * status vocabulary onto this small set so the rest of the service never has to know
 * whether it is talking to Stripe, Adyen or PayPal.
 */
public enum GatewayOutcome {

    AUTHORIZED,
    CAPTURED,
    REFUNDED,
    PENDING,
    CANCELLED,
    FAILED;

    public PaymentStatus toPaymentStatus() {
        return switch (this) {
            case AUTHORIZED -> PaymentStatus.AUTHORIZED;
            case CAPTURED -> PaymentStatus.CAPTURED;
            case REFUNDED -> PaymentStatus.REFUNDED;
            case CANCELLED -> PaymentStatus.CANCELLED;
            case FAILED -> PaymentStatus.FAILED;
            case PENDING -> PaymentStatus.PENDING;
        };
    }
}
