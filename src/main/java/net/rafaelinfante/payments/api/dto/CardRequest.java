package net.rafaelinfante.payments.api.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;

/**
 * Raw card fields for the CARD flow (PCI SAQ D). Use test cards only; in production this path
 * requires PCI-DSS attestation, which is why HOSTED/TOKEN are preferred.
 */
public record CardRequest(
        @Schema(example = "4242424242424242") @NotBlank String number,
        @Schema(example = "12") @NotBlank String expiryMonth,
        @Schema(example = "2030") @NotBlank String expiryYear,
        @Schema(example = "123") @NotBlank String cvc,
        @Schema(example = "Jane Doe") String holderName) {
}
