package net.rafaelinfante.payments.domain;

/**
 * How the card is collected for a payment — the three integration models, in increasing PCI scope:
 * <ul>
 *   <li>{@link #HOSTED} — gateway-hosted page; card never touches us (PCI SAQ A).</li>
 *   <li>{@link #TOKEN} — card tokenized elsewhere; we charge the token (PCI SAQ A-EP).</li>
 *   <li>{@link #CARD} — raw card sent to us, then to the gateway (PCI SAQ D).</li>
 * </ul>
 */
public enum PaymentFlow {
    HOSTED,
    TOKEN,
    CARD
}
