package net.rafaelinfante.payments.service;

import net.rafaelinfante.payments.domain.CaptureMethod;
import net.rafaelinfante.payments.domain.Money;
import net.rafaelinfante.payments.domain.PaymentFlow;
import net.rafaelinfante.payments.gateway.CardDetails;

public record CreatePaymentSpec(
        Money amount,
        String gateway,
        CaptureMethod captureMethod,
        String customerReference,
        String description,
        String returnUrl,
        PaymentFlow flow,
        String token,
        CardDetails card) {

    public CreatePaymentSpec withGateway(String resolvedGateway) {
        return new CreatePaymentSpec(amount, resolvedGateway, captureMethod,
                customerReference, description, returnUrl, flow, token, card);
    }
}
