package net.rafaelinfante.payments.gateway;

import java.util.Collection;

public class UnknownGatewayException extends RuntimeException {

    public UnknownGatewayException(String requested, Collection<String> available) {
        super("unknown gateway '%s'; available: %s".formatted(requested, available));
    }
}
