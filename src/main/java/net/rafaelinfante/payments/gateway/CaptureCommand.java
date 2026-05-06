package net.rafaelinfante.payments.gateway;

import net.rafaelinfante.payments.domain.Money;

public record CaptureCommand(String gatewayReference, Money amount, String idempotencyKey) {
}
