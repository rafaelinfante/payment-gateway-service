package net.rafaelinfante.payments.webhook;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/webhooks")
@Tag(name = "Webhooks", description = "Signed asynchronous callbacks from gateways")
class WebhookController {

    private final WebhookService webhookService;

    WebhookController(WebhookService webhookService) {
        this.webhookService = webhookService;
    }

    @PostMapping("/{gateway}")
    @Operation(summary = "Receive a gateway webhook",
            description = "Verifies the signature, deduplicates the event and applies it to the payment. "
                    + "The raw request body is read verbatim because signatures are computed over the exact bytes.")
    Map<String, String> receive(
            @PathVariable String gateway,
            @RequestBody String payload,
            @RequestHeader Map<String, String> headers) {
        WebhookResult result = webhookService.handle(gateway, payload, lowercaseKeys(headers));
        return Map.of("status", result.status());
    }

    private static Map<String, String> lowercaseKeys(Map<String, String> headers) {
        Map<String, String> normalized = new LinkedHashMap<>();
        headers.forEach((key, value) -> normalized.put(key.toLowerCase(Locale.ROOT), value));
        return normalized;
    }
}
