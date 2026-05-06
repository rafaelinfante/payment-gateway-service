package net.rafaelinfante.payments.domain;

public enum PaymentStatus {

    PENDING,
    AUTHORIZED,
    CAPTURED,
    PARTIALLY_REFUNDED,
    REFUNDED,
    FAILED,
    CANCELLED;

    public boolean isTerminal() {
        return this == REFUNDED || this == FAILED || this == CANCELLED;
    }

    public boolean isRefundable() {
        return this == CAPTURED || this == PARTIALLY_REFUNDED;
    }
}
