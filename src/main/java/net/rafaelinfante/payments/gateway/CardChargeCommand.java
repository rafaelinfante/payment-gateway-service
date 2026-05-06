package net.rafaelinfante.payments.gateway;

import net.rafaelinfante.payments.domain.CaptureMethod;
import net.rafaelinfante.payments.domain.Money;

/** Charge raw card details sent to our server (the SAQ D flow). */
public record CardChargeCommand(
        Money amount,
        CaptureMethod captureMethod,
        String reference,
        String customerReference,
        String description,
        CardDetails card,
        String idempotencyKey) {
}
