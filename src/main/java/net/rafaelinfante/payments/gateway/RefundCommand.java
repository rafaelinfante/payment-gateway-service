package net.rafaelinfante.payments.gateway;

import net.rafaelinfante.payments.domain.Money;

public record RefundCommand(String gatewayReference, Money amount, String idempotencyKey) {
}
