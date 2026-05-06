package net.rafaelinfante.payments.gateway;

/**
 * What a gateway hands back when a hosted checkout is opened: the reference to track the
 * payment by, and the URL to redirect the customer to so they can enter their card.
 */
public record CheckoutSession(String gatewayReference, String redirectUrl) {
}
