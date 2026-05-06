package net.rafaelinfante.payments.domain;

/**
 * Raised when an idempotency key is reused with a request body that does not match
 * the original. Replaying the identical request is fine; changing it is not.
 */
public class IdempotencyConflictException extends RuntimeException {

    public IdempotencyConflictException(String idempotencyKey) {
        super("idempotency key '%s' was already used with a different request".formatted(idempotencyKey));
    }
}
