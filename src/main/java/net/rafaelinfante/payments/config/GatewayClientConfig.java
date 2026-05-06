package net.rafaelinfante.payments.config;

import com.adyen.Client;
import com.paypal.sdk.PaypalServerSdkClient;
import com.paypal.sdk.authentication.ClientCredentialsAuthModel;
import com.stripe.StripeClient;
import net.rafaelinfante.payments.gateway.adapter.AdyenGateway;
import net.rafaelinfante.payments.gateway.adapter.PayPalGateway;
import net.rafaelinfante.payments.gateway.adapter.StripeGateway;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Each real gateway is registered only when its credentials are present, so the service
 * boots with just the always-on mock gateway and no configuration. Supplying keys via the
 * environment is enough to light up Stripe, Adyen or PayPal independently.
 */
@Configuration
class GatewayClientConfig {

    @Bean
    @ConditionalOnExpression("'${payments.stripe.api-key:}' != ''")
    StripeClient stripeClient(GatewayProperties properties) {
        return new StripeClient(properties.stripe().apiKey());
    }

    @Bean
    @ConditionalOnExpression("'${payments.stripe.api-key:}' != ''")
    StripeGateway stripeGateway(StripeClient stripeClient) {
        return new StripeGateway(stripeClient);
    }

    @Bean
    @ConditionalOnExpression("'${payments.adyen.api-key:}' != '' and '${payments.adyen.merchant-account:}' != ''")
    Client adyenClient(GatewayProperties properties) {
        return new Client(properties.adyen().apiKey(), com.adyen.enums.Environment.TEST);
    }

    @Bean
    @ConditionalOnExpression("'${payments.adyen.api-key:}' != '' and '${payments.adyen.merchant-account:}' != ''")
    AdyenGateway adyenGateway(Client adyenClient, GatewayProperties properties) {
        return new AdyenGateway(adyenClient, properties.adyen().merchantAccount());
    }

    @Bean
    @ConditionalOnExpression("'${payments.paypal.client-id:}' != '' and '${payments.paypal.client-secret:}' != ''")
    PaypalServerSdkClient paypalClient(GatewayProperties properties) {
        return new PaypalServerSdkClient.Builder()
                .clientCredentialsAuth(new ClientCredentialsAuthModel.Builder(
                        properties.paypal().clientId(), properties.paypal().clientSecret()).build())
                .environment(com.paypal.sdk.Environment.SANDBOX)
                .build();
    }

    @Bean
    @ConditionalOnExpression("'${payments.paypal.client-id:}' != '' and '${payments.paypal.client-secret:}' != ''")
    PayPalGateway payPalGateway(PaypalServerSdkClient paypalClient) {
        return new PayPalGateway(paypalClient);
    }
}
