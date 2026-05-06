package net.rafaelinfante.payments.api.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import net.rafaelinfante.payments.domain.CaptureMethod;
import net.rafaelinfante.payments.domain.PaymentFlow;

public record CreatePaymentRequest(
        @Schema(description = "Amount in the currency's smallest unit (e.g. cents)", example = "4990")
        @Positive long amount,

        @Schema(description = "ISO 4217 currency code", example = "EUR")
        @NotBlank @Size(min = 3, max = 3) String currency,

        @Schema(description = "Gateway id; defaults to the configured gateway when omitted", example = "stripe")
        String gateway,

        @Schema(description = "AUTOMATIC captures immediately; MANUAL authorizes for later capture")
        CaptureMethod captureMethod,

        @Schema(description = "Your reference for the customer or order", example = "order-10472")
        @Size(max = 100) String customerReference,

        @Size(max = 255) String description,

        @Schema(description = "Where the gateway returns the customer's browser after the hosted "
                + "checkout; defaults to this service if omitted", example = "https://shop.example.com/return")
        @Size(max = 512) String returnUrl,

        @Schema(description = "Integration flow: HOSTED (redirect, SAQ A), TOKEN (charge a token, "
                + "SAQ A-EP), or CARD (raw card, SAQ D). Defaults to HOSTED.")
        PaymentFlow flow,

        @Schema(description = "Payment-method token for the TOKEN flow", example = "pm_card_visa")
        String paymentMethodToken,

        @Valid
        @Schema(description = "Raw card for the CARD flow (test cards only)")
        CardRequest card) {
}
