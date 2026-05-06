package net.rafaelinfante.payments.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.UUID;
import java.util.function.Supplier;
import net.rafaelinfante.payments.config.GatewayProperties;
import net.rafaelinfante.payments.domain.CaptureMethod;
import net.rafaelinfante.payments.domain.InvalidStateTransitionException;
import net.rafaelinfante.payments.domain.Money;
import net.rafaelinfante.payments.domain.Payment;
import net.rafaelinfante.payments.domain.PaymentFlow;
import net.rafaelinfante.payments.domain.PaymentStatus;
import net.rafaelinfante.payments.gateway.CheckoutSession;
import net.rafaelinfante.payments.gateway.GatewayCallExecutor;
import net.rafaelinfante.payments.gateway.GatewayOutcome;
import net.rafaelinfante.payments.gateway.GatewayRegistry;
import net.rafaelinfante.payments.gateway.GatewayResult;
import net.rafaelinfante.payments.gateway.PaymentGateway;
import net.rafaelinfante.payments.repository.PaymentEventRepository;
import net.rafaelinfante.payments.repository.PaymentRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
class PaymentServiceTest {

    @Mock GatewayRegistry registry;
    @Mock GatewayCallExecutor executor;
    @Mock PaymentStore store;
    @Mock PaymentRepository payments;
    @Mock PaymentEventRepository events;
    @Mock PaymentGateway gateway;

    private PaymentService service() {
        GatewayProperties properties = new GatewayProperties("mock-legacy", "http://localhost:8080",
                null, null, null, null, new GatewayProperties.MockLegacy("s"));
        return new PaymentService(registry, executor, store, payments, events, properties);
    }

    private static CreatePaymentSpec spec(PaymentFlow flow, String token) {
        return new CreatePaymentSpec(Money.of(1000, "EUR"), "mock-legacy",
                CaptureMethod.AUTOMATIC, "order-1", "test", null, flow, token, null);
    }

    private Payment freshPending() {
        Payment pending = Payment.open(Money.of(1000, "EUR"), "mock-legacy",
                CaptureMethod.AUTOMATIC, "order-1", "test", null, "fp");
        ReflectionTestUtils.setField(pending, "id", UUID.randomUUID());
        return pending;
    }

    private void passThroughExecutor() {
        when(executor.execute(anyString(), anyString(), any())).thenAnswer(invocation -> {
            Supplier<?> call = invocation.getArgument(2);
            return call.get();
        });
    }

    @Test
    void hostedFlowOpensCheckoutAndStaysPending() {
        Payment pending = freshPending();
        Payment opened = freshPending();
        opened.setCheckoutUrl("http://localhost:8080/mock-checkout/LGY-1");

        when(registry.resolve("mock-legacy")).thenReturn(gateway);
        when(gateway.id()).thenReturn("mock-legacy");
        when(store.openPending(any(), any(), any())).thenReturn(pending);
        when(gateway.startCheckout(any()))
                .thenReturn(new CheckoutSession("LGY-1", "http://localhost:8080/mock-checkout/LGY-1"));
        passThroughExecutor();
        when(store.attachCheckout(any(), anyString(), anyString())).thenReturn(opened);

        Payment result = service().createPayment(spec(PaymentFlow.HOSTED, null), null);

        assertThat(result.getCheckoutUrl()).contains("/mock-checkout/");
        verify(gateway).startCheckout(any());
    }

    @Test
    void tokenFlowChargesSynchronously() {
        Payment pending = freshPending();
        Payment captured = freshPending();
        captured.markCaptured(1000);

        when(registry.resolve("mock-legacy")).thenReturn(gateway);
        when(gateway.id()).thenReturn("mock-legacy");
        when(store.openPending(any(), any(), any())).thenReturn(pending);
        when(gateway.chargeToken(any()))
                .thenReturn(GatewayResult.of("ref-1", GatewayOutcome.CAPTURED, "CAPTURED"));
        passThroughExecutor();
        when(store.applyChargeResult(any(), any())).thenReturn(captured);

        Payment result = service().createPayment(spec(PaymentFlow.TOKEN, "pm_card_visa"), null);

        assertThat(result.getStatus()).isEqualTo(PaymentStatus.CAPTURED);
        verify(gateway).chargeToken(any());
        verify(gateway, never()).startCheckout(any());
    }

    @Test
    void tokenFlowRequiresAToken() {
        when(registry.resolve("mock-legacy")).thenReturn(gateway);
        when(gateway.id()).thenReturn("mock-legacy");

        assertThatThrownBy(() -> service().createPayment(spec(PaymentFlow.TOKEN, null), null))
                .isInstanceOf(IllegalArgumentException.class);
        verify(store, never()).openPending(any(), any(), any());
    }

    @Test
    void cannotCaptureAPaymentThatIsNotAuthorized() {
        Payment pending = Payment.open(Money.of(1000, "EUR"), "mock-legacy",
                CaptureMethod.MANUAL, "order-1", "test", null, "fp");
        UUID id = UUID.randomUUID();
        when(store.get(id)).thenReturn(pending);

        assertThatThrownBy(() -> service().capturePayment(id, null, null))
                .isInstanceOf(InvalidStateTransitionException.class);
        verify(executor, never()).execute(anyString(), anyString(), any());
    }

    @Test
    void cannotRefundMoreThanWasCaptured() {
        Payment captured = Payment.open(Money.of(1000, "EUR"), "mock-legacy",
                CaptureMethod.AUTOMATIC, "order-1", "test", null, "fp");
        captured.markCaptured(1000);
        UUID id = UUID.randomUUID();
        when(store.get(id)).thenReturn(captured);

        assertThatThrownBy(() -> service().refundPayment(id, 2000L, null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void cannotRefundAPaymentThatWasNeverCaptured() {
        Payment authorized = Payment.open(Money.of(1000, "EUR"), "mock-legacy",
                CaptureMethod.MANUAL, "order-1", "test", null, "fp");
        authorized.transitionTo(PaymentStatus.AUTHORIZED);
        UUID id = UUID.randomUUID();
        when(store.get(id)).thenReturn(authorized);

        assertThatThrownBy(() -> service().refundPayment(id, null, null))
                .isInstanceOf(InvalidStateTransitionException.class);
    }
}
