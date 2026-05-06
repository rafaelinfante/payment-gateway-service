package net.rafaelinfante.payments.domain;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * Single source of truth for which payment state transitions are legal.
 * Every status change in the service goes through {@link #assertCanTransition}
 * so an out-of-order gateway callback can never push a payment into a nonsensical state.
 */
public final class PaymentStateMachine {

    private static final Map<PaymentStatus, Set<PaymentStatus>> TRANSITIONS = new EnumMap<>(PaymentStatus.class);

    static {
        TRANSITIONS.put(PaymentStatus.PENDING,
                EnumSet.of(PaymentStatus.AUTHORIZED, PaymentStatus.CAPTURED,
                        PaymentStatus.FAILED, PaymentStatus.CANCELLED));
        TRANSITIONS.put(PaymentStatus.AUTHORIZED,
                EnumSet.of(PaymentStatus.CAPTURED, PaymentStatus.CANCELLED, PaymentStatus.FAILED));
        TRANSITIONS.put(PaymentStatus.CAPTURED,
                EnumSet.of(PaymentStatus.PARTIALLY_REFUNDED, PaymentStatus.REFUNDED));
        TRANSITIONS.put(PaymentStatus.PARTIALLY_REFUNDED,
                EnumSet.of(PaymentStatus.PARTIALLY_REFUNDED, PaymentStatus.REFUNDED));
        TRANSITIONS.put(PaymentStatus.REFUNDED, EnumSet.noneOf(PaymentStatus.class));
        TRANSITIONS.put(PaymentStatus.FAILED, EnumSet.noneOf(PaymentStatus.class));
        TRANSITIONS.put(PaymentStatus.CANCELLED, EnumSet.noneOf(PaymentStatus.class));
    }

    private PaymentStateMachine() {
    }

    public static boolean canTransition(PaymentStatus from, PaymentStatus to) {
        return TRANSITIONS.getOrDefault(from, Set.of()).contains(to);
    }

    public static void assertCanTransition(PaymentStatus from, PaymentStatus to) {
        if (!canTransition(from, to)) {
            throw new InvalidStateTransitionException(from, to);
        }
    }
}
