package net.rafaelinfante.payments.api.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Positive;

/**
 * Optional body for capture and refund. Omit the amount (or the whole body) to act on the
 * full remaining amount; supply one for a partial capture or refund.
 */
public record AmountRequest(
        @Schema(description = "Amount in minor units; omit for the full remaining amount", example = "2000")
        @Positive Long amount) {
}
