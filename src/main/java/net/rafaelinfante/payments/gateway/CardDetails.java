package net.rafaelinfante.payments.gateway;

/**
 * Raw card fields for the direct (SAQ D) flow. Held only for the duration of the request and
 * passed straight to the gateway — never persisted or logged.
 */
public record CardDetails(
        String number,
        String expiryMonth,
        String expiryYear,
        String cvc,
        String holderName) {
}
