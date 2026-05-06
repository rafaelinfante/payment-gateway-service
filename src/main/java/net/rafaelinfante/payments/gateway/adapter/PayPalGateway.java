package net.rafaelinfante.payments.gateway.adapter;

import com.paypal.sdk.PaypalServerSdkClient;
import com.paypal.sdk.controllers.OrdersController;
import com.paypal.sdk.controllers.PaymentsController;
import com.paypal.sdk.exceptions.ApiException;
import com.paypal.sdk.models.AmountWithBreakdown;
import com.paypal.sdk.models.CardRequest;
import com.paypal.sdk.models.CheckoutPaymentIntent;
import com.paypal.sdk.models.CreateOrderInput;
import com.paypal.sdk.models.LinkDescription;
import com.paypal.sdk.models.PaymentSource;
import com.paypal.sdk.models.Money;
import com.paypal.sdk.models.Order;
import com.paypal.sdk.models.OrderApplicationContext;
import com.paypal.sdk.models.OrderRequest;
import com.paypal.sdk.models.OrderStatus;
import com.paypal.sdk.models.PurchaseUnitRequest;
import com.paypal.sdk.models.Refund;
import com.paypal.sdk.models.RefundCapturedPaymentInput;
import com.paypal.sdk.models.RefundRequest;
import com.paypal.sdk.models.RefundStatus;
import java.io.IOException;
import java.math.BigDecimal;
import java.util.Currency;
import java.util.List;
import net.rafaelinfante.payments.domain.CaptureMethod;
import net.rafaelinfante.payments.gateway.CaptureCommand;
import net.rafaelinfante.payments.gateway.CardChargeCommand;
import net.rafaelinfante.payments.gateway.CheckoutCommand;
import net.rafaelinfante.payments.gateway.CheckoutSession;
import net.rafaelinfante.payments.gateway.TokenChargeCommand;
import net.rafaelinfante.payments.gateway.GatewayException;
import net.rafaelinfante.payments.gateway.GatewayOutcome;
import net.rafaelinfante.payments.gateway.GatewayResult;
import net.rafaelinfante.payments.gateway.PaymentGateway;
import net.rafaelinfante.payments.gateway.RefundCommand;
import net.rafaelinfante.payments.gateway.TransientGatewayException;

/**
 * PayPal adapter on the Orders v2 API. {@link #startCheckout} creates an order with a return URL
 * and hands back the buyer-approval link (PayPal-hosted), where the customer logs in and approves.
 * Approval/capture is confirmed by the webhook. Amounts are decimal strings, converted from minor
 * units using each currency's fraction digits.
 */
public class PayPalGateway implements PaymentGateway {

    static final String ID = "paypal";

    private final OrdersController ordersController;
    private final PaymentsController paymentsController;

    public PayPalGateway(PaypalServerSdkClient client) {
        this.ordersController = client.getOrdersController();
        this.paymentsController = client.getPaymentsController();
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public CheckoutSession startCheckout(CheckoutCommand command) {
        CheckoutPaymentIntent intent = command.captureMethod() == CaptureMethod.AUTOMATIC
                ? CheckoutPaymentIntent.CAPTURE
                : CheckoutPaymentIntent.AUTHORIZE;

        PurchaseUnitRequest purchaseUnit = new PurchaseUnitRequest.Builder(
                new AmountWithBreakdown.Builder(command.amount().currency(), decimalString(command.amount())).build())
                .description(command.description())
                .customId(command.reference())
                .build();

        OrderApplicationContext applicationContext = new OrderApplicationContext.Builder()
                .brandName("Payment Gateway Service")
                .returnUrl(command.returnUrl())
                .cancelUrl(command.returnUrl())
                .build();

        OrderRequest orderRequest = new OrderRequest.Builder(intent, List.of(purchaseUnit))
                .applicationContext(applicationContext)
                .build();

        CreateOrderInput input = new CreateOrderInput.Builder(null, orderRequest)
                .prefer("return=representation")
                .paypalRequestId(command.idempotencyKey())
                .build();
        try {
            Order order = ordersController.createOrder(input).getResult();
            return new CheckoutSession(order.getId(), approvalUrl(order));
        } catch (ApiException | IOException e) {
            throw translate(e);
        }
    }

    @Override
    public GatewayResult chargeCard(CardChargeCommand command) {
        CardRequest card = new CardRequest.Builder()
                .number(command.card().number())
                .expiry(command.card().expiryYear() + "-" + command.card().expiryMonth())
                .securityCode(command.card().cvc())
                .name(command.card().holderName())
                .build();
        return chargeWithSource(new PaymentSource.Builder().card(card).build(),
                command.amount(), command.captureMethod(), command.reference(), command.idempotencyKey());
    }

    @Override
    public GatewayResult chargeToken(TokenChargeCommand command) {
        CardRequest savedCard = new CardRequest.Builder().vaultId(command.token()).build();
        return chargeWithSource(new PaymentSource.Builder().card(savedCard).build(),
                command.amount(), command.captureMethod(), command.reference(), command.idempotencyKey());
    }

    private GatewayResult chargeWithSource(PaymentSource source, net.rafaelinfante.payments.domain.Money amount,
                                           CaptureMethod captureMethod, String reference, String idempotencyKey) {
        CheckoutPaymentIntent intent = captureMethod == CaptureMethod.AUTOMATIC
                ? CheckoutPaymentIntent.CAPTURE
                : CheckoutPaymentIntent.AUTHORIZE;
        PurchaseUnitRequest purchaseUnit = new PurchaseUnitRequest.Builder(
                new AmountWithBreakdown.Builder(amount.currency(), decimalString(amount)).build())
                .customId(reference)
                .build();
        OrderRequest orderRequest = new OrderRequest.Builder(intent, List.of(purchaseUnit))
                .paymentSource(source)
                .build();
        CreateOrderInput input = new CreateOrderInput.Builder(null, orderRequest)
                .prefer("return=representation")
                .paypalRequestId(idempotencyKey)
                .build();
        try {
            Order order = ordersController.createOrder(input).getResult();
            return new GatewayResult(order.getId(), mapOrder(order.getStatus()),
                    String.valueOf(order.getStatus()), null);
        } catch (ApiException | IOException e) {
            throw translate(e);
        }
    }

    @Override
    public GatewayResult refund(RefundCommand command) {
        RefundRequest body = new RefundRequest.Builder()
                .amount(new Money.Builder(command.amount().currency(), decimalString(command.amount())).build())
                .build();
        RefundCapturedPaymentInput input = new RefundCapturedPaymentInput.Builder(command.gatewayReference(), null)
                .prefer("return=representation")
                .paypalRequestId(command.idempotencyKey())
                .body(body)
                .build();
        try {
            Refund refund = paymentsController.refundCapturedPayment(input).getResult();
            return new GatewayResult(command.gatewayReference(), mapRefund(refund.getStatus()),
                    String.valueOf(refund.getStatus()), null);
        } catch (ApiException | IOException e) {
            throw translate(e);
        }
    }

    @Override
    public GatewayResult capture(CaptureCommand command) {
        com.paypal.sdk.models.CaptureOrderInput input =
                new com.paypal.sdk.models.CaptureOrderInput.Builder(command.gatewayReference(), null)
                        .prefer("return=representation")
                        .paypalRequestId(command.idempotencyKey())
                        .build();
        try {
            Order order = ordersController.captureOrder(input).getResult();
            return new GatewayResult(order.getId(), mapOrder(order.getStatus()),
                    String.valueOf(order.getStatus()), null);
        } catch (ApiException | IOException e) {
            throw translate(e);
        }
    }

    @Override
    public GatewayResult fetchStatus(String gatewayReference) {
        com.paypal.sdk.models.GetOrderInput input =
                new com.paypal.sdk.models.GetOrderInput.Builder(gatewayReference).build();
        try {
            Order order = ordersController.getOrder(input).getResult();
            return new GatewayResult(order.getId(), mapOrder(order.getStatus()),
                    String.valueOf(order.getStatus()), null);
        } catch (ApiException | IOException e) {
            throw translate(e);
        }
    }

    private static String approvalUrl(Order order) {
        if (order.getLinks() != null) {
            for (LinkDescription link : order.getLinks()) {
                String rel = link.getRel();
                if ("approve".equalsIgnoreCase(rel) || "payer-action".equalsIgnoreCase(rel)) {
                    return link.getHref();
                }
            }
        }
        return null;
    }

    private static GatewayOutcome mapOrder(OrderStatus status) {
        if (status == null) {
            return GatewayOutcome.PENDING;
        }
        return switch (status) {
            case COMPLETED -> GatewayOutcome.CAPTURED;
            case APPROVED -> GatewayOutcome.AUTHORIZED;
            case VOIDED -> GatewayOutcome.CANCELLED;
            default -> GatewayOutcome.PENDING;
        };
    }

    private static GatewayOutcome mapRefund(RefundStatus status) {
        if (status == RefundStatus.COMPLETED) {
            return GatewayOutcome.REFUNDED;
        }
        if (status == RefundStatus.FAILED || status == RefundStatus.CANCELLED) {
            return GatewayOutcome.FAILED;
        }
        return GatewayOutcome.PENDING;
    }

    private static String decimalString(net.rafaelinfante.payments.domain.Money money) {
        int fractionDigits = Math.max(0, Currency.getInstance(money.currency()).getDefaultFractionDigits());
        return BigDecimal.valueOf(money.amount(), fractionDigits).toPlainString();
    }

    private static GatewayException translate(Exception e) {
        if (e instanceof IOException) {
            return new TransientGatewayException(ID, "PayPal connection error: " + e.getMessage(), e);
        }
        return new GatewayException(ID, "PayPal error: " + e.getMessage(), e);
    }
}
