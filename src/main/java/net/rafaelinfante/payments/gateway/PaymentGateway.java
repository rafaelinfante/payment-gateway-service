package net.rafaelinfante.payments.gateway;

/**
 * The contract every gateway adapter implements. Translating each provider's API onto
 * these four operations is what lets one service speak to Stripe, Adyen, PayPal and the
 * legacy gateway through identical code paths.
 */
public interface PaymentGateway {

    /** Stable identifier used to route requests, e.g. {@code "stripe"}. */
    String id();

    /** Whether {@link #fetchStatus} is supported; gateways that are purely webhook-driven return false. */
    default boolean supportsStatusQuery() {
        return true;
    }

    /**
     * Open a hosted checkout and return the URL to redirect the customer to (SAQ A). The payment
     * stays PENDING until the gateway's webhook confirms the outcome &mdash; the redirect alone is
     * not trusted.
     */
    CheckoutSession startCheckout(CheckoutCommand command);

    /** Charge a payment-method token synchronously (SAQ A-EP). */
    GatewayResult chargeToken(TokenChargeCommand command);

    /** Charge raw card details synchronously (SAQ D). */
    GatewayResult chargeCard(CardChargeCommand command);

    GatewayResult capture(CaptureCommand command);

    GatewayResult refund(RefundCommand command);

    GatewayResult fetchStatus(String gatewayReference);
}
