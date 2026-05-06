package net.rafaelinfante.payments.gateway;

/**
 * An infrastructure-level failure talking to a gateway (bad credentials, malformed
 * response, unexpected error). A declined payment is <em>not</em> an exception &mdash;
 * it comes back as a {@link GatewayResult} with {@link GatewayOutcome#FAILED}.
 */
public class GatewayException extends RuntimeException {

    private final String gatewayId;

    public GatewayException(String gatewayId, String message) {
        super(message);
        this.gatewayId = gatewayId;
    }

    public GatewayException(String gatewayId, String message, Throwable cause) {
        super(message, cause);
        this.gatewayId = gatewayId;
    }

    public String gatewayId() {
        return gatewayId;
    }
}
