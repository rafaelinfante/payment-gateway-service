package net.rafaelinfante.payments.gateway;

import net.rafaelinfante.payments.domain.CaptureMethod;
import net.rafaelinfante.payments.domain.Money;

/**
 * Asks a gateway to open a hosted checkout. No card data is involved: the gateway returns a URL
 * where the customer enters their card on the gateway's own page, keeping us out of PCI scope.
 *
 * @param reference  our id for this payment, echoed back by the gateway and its webhooks
 * @param returnUrl  where the gateway sends the customer's browser after they pay
 */
public record CheckoutCommand(
        Money amount,
        CaptureMethod captureMethod,
        String reference,
        String customerReference,
        String description,
        String returnUrl,
        String idempotencyKey) {
}
