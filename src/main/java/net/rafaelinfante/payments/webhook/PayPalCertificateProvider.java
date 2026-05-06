package net.rafaelinfante.payments.webhook;

import java.security.PublicKey;

/**
 * Resolves the public key for a PayPal webhook certificate URL. Abstracted so the verifier can
 * be unit-tested with a known key without reaching the network.
 */
public interface PayPalCertificateProvider {

    PublicKey resolve(String certUrl);
}
