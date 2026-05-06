package net.rafaelinfante.payments.gateway;

public record GatewayResult(
        String gatewayReference,
        GatewayOutcome outcome,
        String rawStatus,
        String failureReason) {

    public static GatewayResult of(String reference, GatewayOutcome outcome, String rawStatus) {
        return new GatewayResult(reference, outcome, rawStatus, null);
    }

    public static GatewayResult failed(String reference, String rawStatus, String reason) {
        return new GatewayResult(reference, GatewayOutcome.FAILED, rawStatus, reason);
    }

    public boolean isFailure() {
        return outcome == GatewayOutcome.FAILED;
    }
}
