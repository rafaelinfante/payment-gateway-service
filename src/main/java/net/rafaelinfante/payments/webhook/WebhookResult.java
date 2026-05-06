package net.rafaelinfante.payments.webhook;

public record WebhookResult(String status) {

    public static WebhookResult processed() {
        return new WebhookResult("processed");
    }

    public static WebhookResult duplicate() {
        return new WebhookResult("duplicate");
    }
}
