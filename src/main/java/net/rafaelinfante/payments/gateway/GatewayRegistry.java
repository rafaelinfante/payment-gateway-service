package net.rafaelinfante.payments.gateway;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import net.rafaelinfante.payments.config.GatewayProperties;
import org.springframework.stereotype.Component;

@Component
public class GatewayRegistry {

    private final Map<String, PaymentGateway> gateways;
    private final String defaultGateway;

    public GatewayRegistry(List<PaymentGateway> gateways, GatewayProperties properties) {
        this.gateways = gateways.stream()
                .collect(Collectors.toUnmodifiableMap(PaymentGateway::id, Function.identity()));
        this.defaultGateway = properties.defaultGateway();
    }

    public PaymentGateway resolve(String gatewayId) {
        String target = (gatewayId == null || gatewayId.isBlank()) ? defaultGateway : gatewayId;
        PaymentGateway gateway = gateways.get(target);
        if (gateway == null) {
            throw new UnknownGatewayException(target, gateways.keySet());
        }
        return gateway;
    }

    public boolean isRegistered(String gatewayId) {
        return gateways.containsKey(gatewayId);
    }

    public List<String> registered() {
        return gateways.keySet().stream().sorted().toList();
    }
}
