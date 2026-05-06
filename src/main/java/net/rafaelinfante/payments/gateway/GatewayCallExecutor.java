package net.rafaelinfante.payments.gateway;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryRegistry;
import java.util.function.Supplier;
import org.springframework.stereotype.Component;

/**
 * Wraps every outbound gateway call in a retry and a circuit breaker. Instances are keyed
 * by gateway id and share the "gateway" config, so a flapping Stripe endpoint trips only
 * Stripe's breaker and leaves Adyen and PayPal untouched. Using the registries directly
 * (rather than annotations) gives us that per-gateway isolation with a single config block.
 */
@Component
public class GatewayCallExecutor {

    private static final String CONFIG = "gateway";

    private final CircuitBreakerRegistry circuitBreakerRegistry;
    private final RetryRegistry retryRegistry;

    public GatewayCallExecutor(CircuitBreakerRegistry circuitBreakerRegistry, RetryRegistry retryRegistry) {
        this.circuitBreakerRegistry = circuitBreakerRegistry;
        this.retryRegistry = retryRegistry;
    }

    public <T> T execute(String gatewayId, String operation, Supplier<T> call) {
        CircuitBreaker circuitBreaker = circuitBreakerRegistry.circuitBreaker(gatewayId, CONFIG);
        Retry retry = retryRegistry.retry(gatewayId, CONFIG);

        Supplier<T> guarded = Retry.decorateSupplier(retry,
                CircuitBreaker.decorateSupplier(circuitBreaker, call));
        try {
            return guarded.get();
        } catch (GatewayException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new GatewayException(gatewayId, "%s call failed: %s".formatted(operation, e.getMessage()), e);
        }
    }
}
