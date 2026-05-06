package net.rafaelinfante.payments.webhook;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * HMAC-SHA256 helpers for webhook verification. The comparison uses
 * {@link MessageDigest#isEqual} so it runs in constant time regardless of where the first
 * differing byte is &mdash; a naive {@code String.equals} leaks, through timing, how much of a
 * forged signature was correct.
 */
public final class ConstantTimeHmac {

    private static final String ALGORITHM = "HmacSHA256";

    private ConstantTimeHmac() {
    }

    public static String hexSignature(String secret, String payload) {
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), ALGORITHM));
            byte[] raw = mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(raw);
        } catch (Exception e) {
            throw new IllegalStateException("failed to compute HMAC", e);
        }
    }

    public static boolean matches(String expectedHex, String providedHex) {
        if (expectedHex == null || providedHex == null) {
            return false;
        }
        return MessageDigest.isEqual(
                expectedHex.getBytes(StandardCharsets.UTF_8),
                providedHex.getBytes(StandardCharsets.UTF_8));
    }
}
