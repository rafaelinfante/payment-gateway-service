package net.rafaelinfante.payments.api.dto;

import java.time.Instant;
import net.rafaelinfante.payments.domain.EventSource;
import net.rafaelinfante.payments.domain.PaymentStatus;

public record PaymentEventResponse(
        PaymentStatus fromStatus,
        PaymentStatus toStatus,
        EventSource source,
        String detail,
        Instant createdAt) {
}
