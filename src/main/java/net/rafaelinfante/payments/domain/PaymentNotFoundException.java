package net.rafaelinfante.payments.domain;

import java.util.UUID;

public class PaymentNotFoundException extends RuntimeException {

    public PaymentNotFoundException(UUID id) {
        super("payment %s not found".formatted(id));
    }
}
