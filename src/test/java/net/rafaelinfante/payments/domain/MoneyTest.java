package net.rafaelinfante.payments.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class MoneyTest {

    @Test
    void normalisesCurrencyToUpperCase() {
        assertThat(Money.of(1000, "eur").currency()).isEqualTo("EUR");
    }

    @Test
    void rejectsNegativeAmount() {
        assertThatThrownBy(() -> Money.of(-1, "EUR"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsUnknownCurrencyCode() {
        assertThatThrownBy(() -> Money.of(1000, "XYZ"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void addsAndSubtractsSameCurrency() {
        assertThat(Money.of(1000, "EUR").plus(Money.of(250, "EUR")))
                .isEqualTo(Money.of(1250, "EUR"));
        assertThat(Money.of(1000, "EUR").minus(Money.of(250, "EUR")))
                .isEqualTo(Money.of(750, "EUR"));
    }

    @Test
    void refusesToMixCurrencies() {
        assertThatThrownBy(() -> Money.of(1000, "EUR").plus(Money.of(1000, "USD")))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
