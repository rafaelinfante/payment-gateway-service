package net.rafaelinfante.payments.domain;

public enum CaptureMethod {

    /** Authorize and capture funds in a single call. */
    AUTOMATIC,

    /** Authorize now, capture later with a separate request. */
    MANUAL
}
