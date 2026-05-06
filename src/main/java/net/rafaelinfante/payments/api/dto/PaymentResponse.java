package net.rafaelinfante.payments.api.dto;

import java.time.Instant;
import java.util.UUID;
import net.rafaelinfante.payments.domain.CaptureMethod;
import net.rafaelinfante.payments.domain.PaymentStatus;

public record PaymentResponse(
        UUID id,
        String gateway,
        String gatewayReference,
        long amount,
        String currency,
        long capturedAmount,
        long refundedAmount,
        PaymentStatus status,
        CaptureMethod captureMethod,
        String customerReference,
        String description,
        String failureReason,
        @io.swagger.v3.oas.annotations.media.Schema(
                description = "Hosted-checkout URL to redirect the customer to (present while PENDING)")
        String redirectUrl,
        Instant createdAt,
        Instant updatedAt) {
}
