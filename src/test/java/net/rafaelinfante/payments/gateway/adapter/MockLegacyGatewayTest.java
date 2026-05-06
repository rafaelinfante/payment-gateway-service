package net.rafaelinfante.payments.gateway.adapter;

import static org.assertj.core.api.Assertions.assertThat;

import net.rafaelinfante.payments.config.GatewayProperties;
import net.rafaelinfante.payments.domain.CaptureMethod;
import net.rafaelinfante.payments.domain.Money;
import net.rafaelinfante.payments.gateway.CaptureCommand;
import net.rafaelinfante.payments.gateway.CardChargeCommand;
import net.rafaelinfante.payments.gateway.CardDetails;
import net.rafaelinfante.payments.gateway.CheckoutCommand;
import net.rafaelinfante.payments.gateway.CheckoutSession;
import net.rafaelinfante.payments.gateway.GatewayOutcome;
import net.rafaelinfante.payments.gateway.GatewayResult;
import net.rafaelinfante.payments.gateway.RefundCommand;
import net.rafaelinfante.payments.gateway.TokenChargeCommand;
import org.junit.jupiter.api.Test;

class MockLegacyGatewayTest {

    private final MockLegacyGateway gateway = new MockLegacyGateway(
            new GatewayProperties("mock-legacy", "http://localhost:8080", null, null, null, null,
                    new GatewayProperties.MockLegacy("secret")));

    @Test
    void startsHostedCheckoutWithARedirectUrl() {
        CheckoutSession session = gateway.startCheckout(checkout(CaptureMethod.AUTOMATIC));

        assertThat(session.gatewayReference()).startsWith("LGY-");
        assertThat(session.redirectUrl())
                .isEqualTo("http://localhost:8080/mock-checkout/" + session.gatewayReference());
    }

    @Test
    void statusIsPendingUntilCaptured() {
        CheckoutSession session = gateway.startCheckout(checkout(CaptureMethod.MANUAL));
        assertThat(gateway.fetchStatus(session.gatewayReference()).outcome()).isEqualTo(GatewayOutcome.PENDING);

        gateway.capture(new CaptureCommand(session.gatewayReference(), Money.of(1000, "EUR"), "key-1"));

        assertThat(gateway.fetchStatus(session.gatewayReference()).outcome()).isEqualTo(GatewayOutcome.CAPTURED);
    }

    @Test
    void refundMovesLedgerToRefunded() {
        CheckoutSession session = gateway.startCheckout(checkout(CaptureMethod.AUTOMATIC));
        GatewayResult refund = gateway.refund(
                new RefundCommand(session.gatewayReference(), Money.of(1000, "EUR"), "key-2"));
        assertThat(refund.outcome()).isEqualTo(GatewayOutcome.REFUNDED);
    }

    @Test
    void lookupExposesCheckoutForTheHostedPage() {
        CheckoutSession session = gateway.startCheckout(checkout(CaptureMethod.MANUAL));
        assertThat(gateway.lookup(session.gatewayReference()))
                .get()
                .extracting(MockLegacyGateway.Checkout::captureMethod)
                .isEqualTo(CaptureMethod.MANUAL);
    }

    @Test
    void tokenChargeCapturesSynchronously() {
        GatewayResult result = gateway.chargeToken(new TokenChargeCommand(
                Money.of(1000, "EUR"), CaptureMethod.AUTOMATIC, "ref", "cust", "desc", "tok_visa", "key"));
        assertThat(result.outcome()).isEqualTo(GatewayOutcome.CAPTURED);
    }

    @Test
    void cardChargeDeclinesAKnownTestNumber() {
        GatewayResult result = gateway.chargeCard(new CardChargeCommand(
                Money.of(1000, "EUR"), CaptureMethod.AUTOMATIC, "ref", "cust", "desc",
                new CardDetails("4000000000000002", "12", "2030", "123", "Test"), "key"));
        assertThat(result.isFailure()).isTrue();
    }

    private static CheckoutCommand checkout(CaptureMethod captureMethod) {
        return new CheckoutCommand(Money.of(1000, "EUR"), captureMethod, "pay-1", "order-1", "test",
                "http://localhost:8080/return", "key");
    }
}
