package net.rafaelinfante.payments.gateway;

/**
 * A failure worth retrying: timeouts, connection resets, HTTP 5xx. These are the only
 * exceptions the retry policy acts on &mdash; permanent errors fail fast.
 */
public class TransientGatewayException extends GatewayException {

    public TransientGatewayException(String gatewayId, String message) {
        super(gatewayId, message);
    }

    public TransientGatewayException(String gatewayId, String message, Throwable cause) {
        super(gatewayId, message, cause);
    }
}
