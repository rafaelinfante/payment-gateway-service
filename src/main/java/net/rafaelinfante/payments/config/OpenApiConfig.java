package net.rafaelinfante.payments.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.info.License;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
class OpenApiConfig {

    @Bean
    OpenAPI paymentGatewayOpenApi() {
        return new OpenAPI().info(new Info()
                .title("Payment Gateway Service API")
                .version("1.0.0")
                .description("""
                        A single REST API to create, capture, refund and query payments,
                        routed to Stripe, Adyen, PayPal or a built-in mock gateway through
                        a common adapter layer.""")
                .contact(new Contact().name("Rafael Infante").email("matos.rafael@gmail.com"))
                .license(new License().name("MIT").url("https://opensource.org/licenses/MIT")));
    }
}
