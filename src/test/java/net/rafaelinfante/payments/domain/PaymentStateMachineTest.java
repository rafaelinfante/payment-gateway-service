package net.rafaelinfante.payments.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class PaymentStateMachineTest {

    @ParameterizedTest
    @CsvSource({
            "PENDING,AUTHORIZED",
            "PENDING,CAPTURED",
            "PENDING,FAILED",
            "AUTHORIZED,CAPTURED",
            "AUTHORIZED,CANCELLED",
            "CAPTURED,REFUNDED",
            "CAPTURED,PARTIALLY_REFUNDED",
            "PARTIALLY_REFUNDED,REFUNDED"
    })
    void allowsValidTransitions(PaymentStatus from, PaymentStatus to) {
        assertThat(PaymentStateMachine.canTransition(from, to)).isTrue();
    }

    @ParameterizedTest
    @CsvSource({
            "CAPTURED,AUTHORIZED",
            "REFUNDED,CAPTURED",
            "FAILED,CAPTURED",
            "CANCELLED,AUTHORIZED",
            "PENDING,REFUNDED",
            "AUTHORIZED,REFUNDED"
    })
    void rejectsInvalidTransitions(PaymentStatus from, PaymentStatus to) {
        assertThat(PaymentStateMachine.canTransition(from, to)).isFalse();
        assertThatThrownBy(() -> PaymentStateMachine.assertCanTransition(from, to))
                .isInstanceOf(InvalidStateTransitionException.class);
    }

    @Test
    void terminalStatesHaveNoOutgoingTransitions() {
        for (PaymentStatus status : PaymentStatus.values()) {
            if (status.isTerminal()) {
                for (PaymentStatus target : PaymentStatus.values()) {
                    assertThat(PaymentStateMachine.canTransition(status, target)).isFalse();
                }
            }
        }
    }
}
