package net.rafaelinfante.payments.gateway.adapter;

import com.adyen.Client;
import com.adyen.model.RequestOptions;
import com.adyen.model.checkout.Amount;
import com.adyen.model.checkout.CardDetails;
import com.adyen.model.checkout.CheckoutPaymentMethod;
import com.adyen.model.checkout.PaymentCaptureRequest;
import com.adyen.model.checkout.PaymentCaptureResponse;
import com.adyen.model.checkout.PaymentLinkRequest;
import com.adyen.model.checkout.PaymentLinkResponse;
import com.adyen.model.checkout.PaymentRefundRequest;
import com.adyen.model.checkout.PaymentRefundResponse;
import com.adyen.model.checkout.PaymentRequest;
import com.adyen.model.checkout.PaymentResponse;
import com.adyen.model.checkout.StoredPaymentMethodDetails;
import com.adyen.service.checkout.ModificationsApi;
import com.adyen.service.checkout.PaymentLinksApi;
import com.adyen.service.checkout.PaymentsApi;
import com.adyen.service.exception.ApiException;
import java.io.IOException;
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
 * Adyen adapter using Pay by Link: {@link #startCheckout} creates an Adyen-hosted payment page and
 * returns its URL. The result is confirmed asynchronously by the AUTHORISATION webhook, matched
 * back to the payment by the merchant reference we sent. Adyen has no synchronous "get payment"
 * call, so this adapter opts out of reconciliation status queries.
 */
public class AdyenGateway implements PaymentGateway {

    static final String ID = "adyen";

    private final PaymentLinksApi paymentLinksApi;
    private final PaymentsApi paymentsApi;
    private final ModificationsApi modificationsApi;
    private final String merchantAccount;

    public AdyenGateway(Client client, String merchantAccount) {
        this.paymentLinksApi = new PaymentLinksApi(client);
        this.paymentsApi = new PaymentsApi(client);
        this.modificationsApi = new ModificationsApi(client);
        this.merchantAccount = merchantAccount;
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public boolean supportsStatusQuery() {
        return false;
    }

    @Override
    public CheckoutSession startCheckout(CheckoutCommand command) {
        PaymentLinkRequest request = new PaymentLinkRequest()
                .merchantAccount(merchantAccount)
                .amount(new Amount().currency(command.amount().currency()).value(command.amount().amount()))
                .reference(command.reference())
                .returnUrl(command.returnUrl());
        try {
            PaymentLinkResponse response = paymentLinksApi.paymentLinks(request, requestOptions(command.idempotencyKey()));
            // Track by our reference: AUTHORISATION webhooks echo it as merchantReference.
            return new CheckoutSession(command.reference(), response.getUrl());
        } catch (ApiException | IOException e) {
            throw translate(e);
        }
    }

    @Override
    public GatewayResult chargeCard(CardChargeCommand command) {
        CardDetails card = new CardDetails()
                .number(command.card().number())
                .expiryMonth(command.card().expiryMonth())
                .expiryYear(command.card().expiryYear())
                .cvc(command.card().cvc())
                .holderName(command.card().holderName());
        return charge(new CheckoutPaymentMethod(card), command.amount(), command.captureMethod(),
                command.reference(), command.customerReference(), command.idempotencyKey());
    }

    @Override
    public GatewayResult chargeToken(TokenChargeCommand command) {
        StoredPaymentMethodDetails stored = new StoredPaymentMethodDetails().storedPaymentMethodId(command.token());
        return charge(new CheckoutPaymentMethod(stored), command.amount(), command.captureMethod(),
                command.reference(), command.customerReference(), command.idempotencyKey());
    }

    private GatewayResult charge(CheckoutPaymentMethod paymentMethod, Money amount, CaptureMethod captureMethod,
                                 String reference, String shopperReference, String idempotencyKey) {
        PaymentRequest request = new PaymentRequest()
                .merchantAccount(merchantAccount)
                .amount(new Amount().currency(amount.currency()).value(amount.amount()))
                .reference(reference)
                .paymentMethod(paymentMethod);
        if (shopperReference != null) {
            request.shopperReference(shopperReference);
        }
        if (captureMethod == CaptureMethod.AUTOMATIC) {
            request.captureDelayHours(0);
        }
        try {
            return mapPayment(paymentsApi.payments(request, requestOptions(idempotencyKey)), captureMethod);
        } catch (ApiException | IOException e) {
            throw translate(e);
        }
    }

    private static GatewayResult mapPayment(PaymentResponse response, CaptureMethod captureMethod) {
        String pspReference = response.getPspReference();
        PaymentResponse.ResultCodeEnum code = response.getResultCode();
        if (code == null) {
            return GatewayResult.failed(pspReference, "UNKNOWN", "missing result code");
        }
        return switch (code) {
            case AUTHORISED -> GatewayResult.of(pspReference,
                    captureMethod == CaptureMethod.AUTOMATIC ? GatewayOutcome.CAPTURED : GatewayOutcome.AUTHORIZED,
                    code.getValue());
            case RECEIVED, PENDING -> GatewayResult.of(pspReference, GatewayOutcome.PENDING, code.getValue());
            case REFUSED, ERROR -> GatewayResult.failed(pspReference, code.getValue(), response.getRefusalReason());
            default -> GatewayResult.of(pspReference, GatewayOutcome.PENDING, code.getValue());
        };
    }

    @Override
    public GatewayResult capture(CaptureCommand command) {
        PaymentCaptureRequest request = new PaymentCaptureRequest()
                .merchantAccount(merchantAccount)
                .amount(new Amount().currency(command.amount().currency()).value(command.amount().amount()));
        try {
            PaymentCaptureResponse response = modificationsApi.captureAuthorisedPayment(
                    command.gatewayReference(), request, requestOptions(command.idempotencyKey()));
            return GatewayResult.of(response.getPaymentPspReference(), GatewayOutcome.CAPTURED,
                    String.valueOf(response.getStatus()));
        } catch (ApiException | IOException e) {
            throw translate(e);
        }
    }

    @Override
    public GatewayResult refund(RefundCommand command) {
        PaymentRefundRequest request = new PaymentRefundRequest()
                .merchantAccount(merchantAccount)
                .amount(new Amount().currency(command.amount().currency()).value(command.amount().amount()));
        try {
            PaymentRefundResponse response = modificationsApi.refundCapturedPayment(
                    command.gatewayReference(), request, requestOptions(command.idempotencyKey()));
            return GatewayResult.of(response.getPaymentPspReference(), GatewayOutcome.REFUNDED,
                    String.valueOf(response.getStatus()));
        } catch (ApiException | IOException e) {
            throw translate(e);
        }
    }

    @Override
    public GatewayResult fetchStatus(String gatewayReference) {
        throw new UnsupportedOperationException("Adyen payment status is delivered through webhooks");
    }

    private static RequestOptions requestOptions(String idempotencyKey) {
        RequestOptions options = new RequestOptions();
        options.setIdempotencyKey(idempotencyKey);
        return options;
    }

    private static GatewayException translate(Exception e) {
        if (e instanceof ApiException apiException && apiException.getStatusCode() >= 500) {
            return new TransientGatewayException(ID, "transient Adyen error: " + e.getMessage(), e);
        }
        if (e instanceof IOException) {
            return new TransientGatewayException(ID, "Adyen connection error: " + e.getMessage(), e);
        }
        return new GatewayException(ID, "Adyen error: " + e.getMessage(), e);
    }
}
