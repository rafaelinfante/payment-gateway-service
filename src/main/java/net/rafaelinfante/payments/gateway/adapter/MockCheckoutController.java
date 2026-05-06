package net.rafaelinfante.payments.gateway.adapter;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import net.rafaelinfante.payments.config.GatewayProperties;
import net.rafaelinfante.payments.domain.CaptureMethod;
import net.rafaelinfante.payments.gateway.GatewayOutcome;
import net.rafaelinfante.payments.webhook.ConstantTimeHmac;
import net.rafaelinfante.payments.webhook.WebhookService;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.stereotype.Controller;

/**
 * The mock gateway's stand-in for a gateway-hosted payment page. {@code startCheckout} points the
 * customer here; choosing "Pay" or "Decline" signs a webhook exactly as a real gateway would and
 * delivers it to our own webhook endpoint, so the redirect &rarr; pay &rarr; webhook lifecycle runs
 * with no credentials. This is a test/demo aid for the mock gateway only.
 */
@Controller
public class MockCheckoutController {

    private final MockLegacyGateway mockGateway;
    private final WebhookService webhookService;
    private final String webhookSecret;

    public MockCheckoutController(MockLegacyGateway mockGateway, WebhookService webhookService,
                                  GatewayProperties properties) {
        this.mockGateway = mockGateway;
        this.webhookService = webhookService;
        this.webhookSecret = properties.mockLegacy().webhookSecret();
    }

    @GetMapping(value = "/mock-checkout/{reference}", produces = MediaType.TEXT_HTML_VALUE)
    @ResponseBody
    String page(@PathVariable String reference) {
        String amount = mockGateway.lookup(reference)
                .map(c -> formatAmount(c.amount()))
                .orElse("");
        return """
                <!doctype html><html><head><meta charset="utf-8"><title>Mock checkout</title></head>
                <body style="font-family:system-ui,sans-serif;max-width:480px;margin:48px auto;color:#0f172a">
                  <h2>Mock hosted checkout</h2>
                  <p>This is the mock gateway's stand-in for a gateway-hosted card page. No real card is taken.</p>
                  <p><b>Reference:</b> %s<br><b>Amount:</b> %s</p>
                  <form method="post" action="/mock-checkout/%s/complete">
                    <button name="outcome" value="pay"
                      style="padding:10px 18px;background:#16a34a;color:#fff;border:0;border-radius:6px">Pay</button>
                    <button name="outcome" value="decline"
                      style="padding:10px 18px;background:#dc2626;color:#fff;border:0;border-radius:6px">Decline</button>
                  </form>
                </body></html>""".formatted(escape(reference), amount, escape(reference));
    }

    @PostMapping(value = "/mock-checkout/{reference}/complete", produces = MediaType.TEXT_HTML_VALUE)
    @ResponseBody
    String complete(@PathVariable String reference, @RequestParam String outcome) {
        GatewayOutcome result = resolveOutcome(reference, outcome);
        deliverSignedWebhook(reference, result);
        mockGateway.forceState(reference, result);
        return """
                <!doctype html><html><body style="font-family:system-ui,sans-serif;max-width:480px;margin:48px auto">
                  <h2>Payment %s</h2><p>You can close this window; the merchant was notified by webhook.</p>
                </body></html>""".formatted(result.name().toLowerCase());
    }

    private GatewayOutcome resolveOutcome(String reference, String outcome) {
        if (!"pay".equalsIgnoreCase(outcome)) {
            return GatewayOutcome.FAILED;
        }
        CaptureMethod captureMethod = mockGateway.lookup(reference)
                .map(MockLegacyGateway.Checkout::captureMethod)
                .orElse(CaptureMethod.AUTOMATIC);
        return captureMethod == CaptureMethod.MANUAL ? GatewayOutcome.AUTHORIZED : GatewayOutcome.CAPTURED;
    }

    private void deliverSignedWebhook(String reference, GatewayOutcome outcome) {
        String payload = """
                {"id":"evt-%s","type":"payment.%s","reference":"%s","status":"%s"}"""
                .formatted(UUID.randomUUID(), outcome.name().toLowerCase(), reference, outcome.name());
        long timestamp = Instant.now().getEpochSecond();
        String signature = "t=%d,v1=%s".formatted(timestamp,
                ConstantTimeHmac.hexSignature(webhookSecret, timestamp + "." + payload));
        webhookService.handle("mock-legacy", payload, Map.of("x-webhook-signature", signature));
    }

    private static String formatAmount(net.rafaelinfante.payments.domain.Money money) {
        return money == null ? "" : money.amount() + " " + money.currency();
    }

    private static String escape(String value) {
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }
}
