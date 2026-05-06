package net.rafaelinfante.payments.gateway.adapter;

import com.stripe.StripeClient;
import com.stripe.exception.ApiConnectionException;
import com.stripe.exception.CardException;
import com.stripe.exception.RateLimitException;
import com.stripe.exception.StripeException;
import com.stripe.model.PaymentIntent;
import com.stripe.model.PaymentMethod;
import com.stripe.model.checkout.Session;
import com.stripe.net.RequestOptions;
import com.stripe.param.PaymentIntentCaptureParams;
import com.stripe.param.PaymentIntentCreateParams;
import com.stripe.param.PaymentMethodCreateParams;
import com.stripe.param.RefundCreateParams;
import com.stripe.param.checkout.SessionCreateParams;
import net.rafaelinfante.payments.domain.CaptureMethod;
import net.rafaelinfante.payments.domain.Money;
import net.rafaelinfante.payments.gateway.CaptureCommand;
import net.rafaelinfante.payments.gateway.CardChargeCommand;
import net.rafaelinfante.payments.gateway.CheckoutCommand;
import net.rafaelinfante.payments.gateway.CheckoutSession;
import net.rafaelinfante.payments.gateway.GatewayException;
import net.rafaelinfante.payments.gateway.GatewayOutcome;
import net.rafaelinfante.payments.gateway.GatewayResult;
import net.rafaelinfante.payments.gateway.PaymentGateway;
import net.rafaelinfante.payments.gateway.RefundCommand;
import net.rafaelinfante.payments.gateway.TokenChargeCommand;
import net.rafaelinfante.payments.gateway.TransientGatewayException;

/**
 * Stripe adapter built on Checkout Sessions: {@link #startCheckout} creates a Stripe-hosted
 * payment page and returns its URL, so card data is entered on Stripe's domain and never reaches
 * us. The PaymentIntent id behind the session is kept as the reference so the payment can later be
 * captured (manual capture) and refunded. Completion is confirmed by the {@code checkout.session.completed}
 * webhook.
 */
public class StripeGateway implements PaymentGateway {

    static final String ID = "stripe";

    private final StripeClient client;

    public StripeGateway(StripeClient client) {
        this.client = client;
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public CheckoutSession startCheckout(CheckoutCommand command) {
        SessionCreateParams.PaymentIntentData.CaptureMethod captureMethod =
                command.captureMethod() == CaptureMethod.MANUAL
                        ? SessionCreateParams.PaymentIntentData.CaptureMethod.MANUAL
                        : SessionCreateParams.PaymentIntentData.CaptureMethod.AUTOMATIC;

        SessionCreateParams params = SessionCreateParams.builder()
                .setMode(SessionCreateParams.Mode.PAYMENT)
                .setSuccessUrl(command.returnUrl())
                .setCancelUrl(command.returnUrl())
                .setClientReferenceId(command.reference())
                .addLineItem(SessionCreateParams.LineItem.builder()
                        .setQuantity(1L)
                        .setPriceData(SessionCreateParams.LineItem.PriceData.builder()
                                .setCurrency(command.amount().currency().toLowerCase())
                                .setUnitAmount(command.amount().amount())
                                .setProductData(SessionCreateParams.LineItem.PriceData.ProductData.builder()
                                        .setName(description(command))
                                        .build())
                                .build())
                        .build())
                .setPaymentIntentData(SessionCreateParams.PaymentIntentData.builder()
                        .setCaptureMethod(captureMethod)
                        .build())
                .build();
        try {
            Session session = client.v1().checkout().sessions().create(params, requestOptions(command.idempotencyKey()));
            String reference = session.getPaymentIntent() != null ? session.getPaymentIntent() : session.getId();
            return new CheckoutSession(reference, session.getUrl());
        } catch (StripeException e) {
            throw translate(e);
        }
    }

    @Override
    public GatewayResult chargeToken(TokenChargeCommand command) {
        return charge(command.token(), command.captureMethod(), command.amount(), command.idempotencyKey());
    }

    @Override
    public GatewayResult chargeCard(CardChargeCommand command) {
        // Raw PAN works in test mode; in live, Stripe requires PCI attestation to enable raw-card APIs.
        try {
            PaymentMethod paymentMethod = client.v1().paymentMethods().create(PaymentMethodCreateParams.builder()
                    .setType(PaymentMethodCreateParams.Type.CARD)
                    .setCard(PaymentMethodCreateParams.CardDetails.builder()
                            .setNumber(command.card().number())
                            .setExpMonth(Long.parseLong(command.card().expiryMonth()))
                            .setExpYear(Long.parseLong(command.card().expiryYear()))
                            .setCvc(command.card().cvc())
                            .build())
                    .build(), requestOptions(command.idempotencyKey() + "-pm"));
            return charge(paymentMethod.getId(), command.captureMethod(), command.amount(), command.idempotencyKey());
        } catch (StripeException e) {
            throw translate(e);
        }
    }

    private GatewayResult charge(String paymentMethod, CaptureMethod captureMethod, Money amount, String idempotencyKey) {
        PaymentIntentCreateParams.CaptureMethod capture = captureMethod == CaptureMethod.MANUAL
                ? PaymentIntentCreateParams.CaptureMethod.MANUAL
                : PaymentIntentCreateParams.CaptureMethod.AUTOMATIC;
        PaymentIntentCreateParams params = PaymentIntentCreateParams.builder()
                .setAmount(amount.amount())
                .setCurrency(amount.currency().toLowerCase())
                .setPaymentMethod(paymentMethod)
                .setConfirm(true)
                .setCaptureMethod(capture)
                .setAutomaticPaymentMethods(PaymentIntentCreateParams.AutomaticPaymentMethods.builder()
                        .setEnabled(true)
                        .setAllowRedirects(PaymentIntentCreateParams.AutomaticPaymentMethods.AllowRedirects.NEVER)
                        .build())
                .build();
        try {
            return toResult(client.v1().paymentIntents().create(params, requestOptions(idempotencyKey)));
        } catch (CardException e) {
            String reference = e.getStripeError() != null && e.getStripeError().getPaymentIntent() != null
                    ? e.getStripeError().getPaymentIntent().getId() : null;
            return GatewayResult.failed(reference, e.getCode(), e.getMessage());
        } catch (StripeException e) {
            throw translate(e);
        }
    }

    @Override
    public GatewayResult capture(CaptureCommand command) {
        PaymentIntentCaptureParams params = PaymentIntentCaptureParams.builder()
                .setAmountToCapture(command.amount().amount())
                .build();
        try {
            PaymentIntent intent = client.v1().paymentIntents()
                    .capture(command.gatewayReference(), params, requestOptions(command.idempotencyKey()));
            return toResult(intent);
        } catch (StripeException e) {
            throw translate(e);
        }
    }

    @Override
    public GatewayResult refund(RefundCommand command) {
        RefundCreateParams params = RefundCreateParams.builder()
                .setPaymentIntent(command.gatewayReference())
                .setAmount(command.amount().amount())
                .build();
        try {
            client.v1().refunds().create(params, requestOptions(command.idempotencyKey()));
            return GatewayResult.of(command.gatewayReference(), GatewayOutcome.REFUNDED, "refunded");
        } catch (StripeException e) {
            throw translate(e);
        }
    }

    @Override
    public GatewayResult fetchStatus(String gatewayReference) {
        try {
            PaymentIntent intent = client.v1().paymentIntents().retrieve(gatewayReference);
            return toResult(intent);
        } catch (StripeException e) {
            throw translate(e);
        }
    }

    private static String description(CheckoutCommand command) {
        return command.description() != null && !command.description().isBlank()
                ? command.description() : "Payment " + command.reference();
    }

    private static GatewayResult toResult(PaymentIntent intent) {
        String status = intent.getStatus();
        GatewayOutcome outcome = switch (status) {
            case "succeeded" -> GatewayOutcome.CAPTURED;
            case "requires_capture" -> GatewayOutcome.AUTHORIZED;
            case "processing", "requires_action", "requires_confirmation" -> GatewayOutcome.PENDING;
            case "canceled" -> GatewayOutcome.CANCELLED;
            default -> GatewayOutcome.FAILED;
        };
        return new GatewayResult(intent.getId(), outcome, status,
                outcome == GatewayOutcome.FAILED ? "payment intent in status " + status : null);
    }

    private static RequestOptions requestOptions(String idempotencyKey) {
        return RequestOptions.builder().setIdempotencyKey(idempotencyKey).build();
    }

    private static GatewayException translate(StripeException e) {
        if (e instanceof ApiConnectionException || e instanceof RateLimitException) {
            return new TransientGatewayException(ID, "transient Stripe error: " + e.getMessage(), e);
        }
        return new GatewayException(ID, "Stripe error: " + e.getMessage(), e);
    }
}
