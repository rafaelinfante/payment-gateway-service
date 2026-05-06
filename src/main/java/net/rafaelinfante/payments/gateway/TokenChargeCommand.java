package net.rafaelinfante.payments.gateway;

import net.rafaelinfante.payments.domain.CaptureMethod;
import net.rafaelinfante.payments.domain.Money;

/** Charge a payment-method token that was tokenized elsewhere (the SAQ A-EP flow). */
public record TokenChargeCommand(
        Money amount,
        CaptureMethod captureMethod,
        String reference,
        String customerReference,
        String description,
        String token,
        String idempotencyKey) {
}
