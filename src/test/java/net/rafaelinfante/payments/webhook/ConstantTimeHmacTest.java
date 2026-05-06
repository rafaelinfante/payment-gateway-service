package net.rafaelinfante.payments.webhook;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class ConstantTimeHmacTest {

    private static final String SECRET = "whsec_test_secret";

    @Test
    void signatureIsStableForTheSameInput() {
        String first = ConstantTimeHmac.hexSignature(SECRET, "1700000000.{\"id\":\"evt_1\"}");
        String second = ConstantTimeHmac.hexSignature(SECRET, "1700000000.{\"id\":\"evt_1\"}");
        assertThat(first).isEqualTo(second).hasSize(64);
    }

    @Test
    void matchesAcceptsTheCorrectSignature() {
        String signature = ConstantTimeHmac.hexSignature(SECRET, "payload");
        assertThat(ConstantTimeHmac.matches(signature, signature)).isTrue();
    }

    @Test
    void matchesRejectsATamperedSignature() {
        String signature = ConstantTimeHmac.hexSignature(SECRET, "payload");
        String tampered = flipFirst(signature);
        assertThat(ConstantTimeHmac.matches(signature, tampered)).isFalse();
    }

    private static String flipFirst(String hex) {
        char replacement = hex.charAt(0) == 'a' ? 'b' : 'a';
        return replacement + hex.substring(1);
    }

    @Test
    void matchesIsNullSafe() {
        assertThat(ConstantTimeHmac.matches(null, "abc")).isFalse();
        assertThat(ConstantTimeHmac.matches("abc", null)).isFalse();
    }
}
