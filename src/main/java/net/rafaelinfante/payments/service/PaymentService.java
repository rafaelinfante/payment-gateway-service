package net.rafaelinfante.payments.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import net.rafaelinfante.payments.config.GatewayProperties;
import net.rafaelinfante.payments.domain.InvalidStateTransitionException;
import net.rafaelinfante.payments.domain.Money;
import net.rafaelinfante.payments.domain.Payment;
import net.rafaelinfante.payments.domain.PaymentEvent;
import net.rafaelinfante.payments.domain.PaymentFlow;
import net.rafaelinfante.payments.domain.PaymentStatus;
import net.rafaelinfante.payments.gateway.CaptureCommand;
import net.rafaelinfante.payments.gateway.CardChargeCommand;
import net.rafaelinfante.payments.gateway.CheckoutCommand;
import net.rafaelinfante.payments.gateway.CheckoutSession;
import net.rafaelinfante.payments.gateway.GatewayCallExecutor;
import net.rafaelinfante.payments.gateway.GatewayRegistry;
import net.rafaelinfante.payments.gateway.GatewayResult;
import net.rafaelinfante.payments.gateway.PaymentGateway;
import net.rafaelinfante.payments.gateway.RefundCommand;
import net.rafaelinfante.payments.gateway.TokenChargeCommand;
import net.rafaelinfante.payments.repository.PaymentEventRepository;
import net.rafaelinfante.payments.repository.PaymentRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

/**
 * Coordinates a payment from request to gateway and back. Persistence happens in
 * {@link PaymentStore} (short transactions); the gateway call sits between those
 * transactions, wrapped in retry and circuit breaking by {@link GatewayCallExecutor}.
 */
@Service
public class PaymentService {

    private static final Logger log = LoggerFactory.getLogger(PaymentService.class);

    private final GatewayRegistry registry;
    private final GatewayCallExecutor executor;
    private final PaymentStore store;
    private final PaymentRepository payments;
    private final PaymentEventRepository events;
    private final String baseUrl;

    public PaymentService(GatewayRegistry registry, GatewayCallExecutor executor, PaymentStore store,
                          PaymentRepository payments, PaymentEventRepository events, GatewayProperties properties) {
        this.registry = registry;
        this.executor = executor;
        this.store = store;
        this.payments = payments;
        this.events = events;
        this.baseUrl = properties.baseUrl();
    }

    public Payment createPayment(CreatePaymentSpec request, String idempotencyKey) {
        PaymentGateway gateway = registry.resolve(request.gateway());
        // Persist the resolved gateway id, not the (possibly null) one from the request.
        CreatePaymentSpec spec = request.withGateway(gateway.id());
        PaymentFlow flow = spec.flow() != null ? spec.flow() : PaymentFlow.HOSTED;
        validateFlowInputs(flow, spec);

        Payment payment = store.openPending(spec, idempotencyKey, fingerprint(spec));
        if (payment.getStatus() != PaymentStatus.PENDING || payment.getCheckoutUrl() != null) {
            return payment; // idempotent replay: already opened/charged
        }

        String gatewayKey = idempotencyKey != null ? idempotencyKey : payment.getId().toString();
        String reference = payment.getId().toString();
        UUID id = payment.getId();

        return switch (flow) {
            case HOSTED -> {
                String returnUrl = spec.returnUrl() != null ? spec.returnUrl() : baseUrl + "/payments/return";
                CheckoutCommand command = new CheckoutCommand(spec.amount(), spec.captureMethod(), reference,
                        spec.customerReference(), spec.description(), returnUrl, gatewayKey);
                CheckoutSession session = executor.execute(gateway.id(), "checkout",
                        () -> gateway.startCheckout(command));
                Payment opened = store.attachCheckout(id, session.gatewayReference(), session.redirectUrl());
                log.info("payment {} hosted checkout opened on gateway {} for {} {}", id, gateway.id(),
                        opened.getAmount(), opened.getCurrency());
                yield opened;
            }
            case TOKEN -> {
                TokenChargeCommand command = new TokenChargeCommand(spec.amount(), spec.captureMethod(), reference,
                        spec.customerReference(), spec.description(), spec.token(), gatewayKey);
                GatewayResult result = executor.execute(gateway.id(), "charge-token",
                        () -> gateway.chargeToken(command));
                yield finishCharge(id, gateway, result);
            }
            case CARD -> {
                CardChargeCommand command = new CardChargeCommand(spec.amount(), spec.captureMethod(), reference,
                        spec.customerReference(), spec.description(), spec.card(), gatewayKey);
                GatewayResult result = executor.execute(gateway.id(), "charge-card",
                        () -> gateway.chargeCard(command));
                yield finishCharge(id, gateway, result);
            }
        };
    }

    private Payment finishCharge(UUID id, PaymentGateway gateway, GatewayResult result) {
        Payment charged = store.applyChargeResult(id, result);
        log.info("payment {} {} on gateway {} for {} {}", id, charged.getStatus(), gateway.id(),
                charged.getAmount(), charged.getCurrency());
        return charged;
    }

    private static void validateFlowInputs(PaymentFlow flow, CreatePaymentSpec spec) {
        if (flow == PaymentFlow.TOKEN && (spec.token() == null || spec.token().isBlank())) {
            throw new IllegalArgumentException("paymentMethodToken is required for the TOKEN flow");
        }
        if (flow == PaymentFlow.CARD && spec.card() == null) {
            throw new IllegalArgumentException("card details are required for the CARD flow");
        }
    }

    public Payment capturePayment(UUID id, Long amountMinorUnits, String idempotencyKey) {
        Payment payment = store.get(id);
        if (payment.getStatus() != PaymentStatus.AUTHORIZED) {
            throw new InvalidStateTransitionException(payment.getStatus(), PaymentStatus.CAPTURED);
        }
        long amount = amountMinorUnits != null ? amountMinorUnits : payment.capturable().amount();
        Money money = new Money(amount, payment.getCurrency());

        PaymentGateway gateway = registry.resolve(payment.getGateway());
        CaptureCommand command = new CaptureCommand(payment.getGatewayReference(), money, gatewayKey(idempotencyKey));
        GatewayResult result = executor.execute(gateway.id(), "capture", () -> gateway.capture(command));
        Payment captured = store.applyCapture(id, result, amount);
        log.info("payment {} capture of {} -> {}", id, amount, captured.getStatus());
        return captured;
    }

    public Payment refundPayment(UUID id, Long amountMinorUnits, String idempotencyKey) {
        Payment payment = store.get(id);
        if (!payment.getStatus().isRefundable()) {
            throw new InvalidStateTransitionException(payment.getStatus(), PaymentStatus.REFUNDED);
        }
        long refundable = payment.refundable().amount();
        long amount = amountMinorUnits != null ? amountMinorUnits : refundable;
        if (amount <= 0 || amount > refundable) {
            throw new IllegalArgumentException("refund amount must be between 1 and " + refundable);
        }
        Money money = new Money(amount, payment.getCurrency());

        PaymentGateway gateway = registry.resolve(payment.getGateway());
        RefundCommand command = new RefundCommand(payment.getGatewayReference(), money, gatewayKey(idempotencyKey));
        GatewayResult result = executor.execute(gateway.id(), "refund", () -> gateway.refund(command));
        Payment refunded = store.applyRefund(id, result, amount);
        log.info("payment {} refund of {} -> {}", id, amount, refunded.getStatus());
        return refunded;
    }

    public Payment getPayment(UUID id) {
        return store.get(id);
    }

    public Page<Payment> listPayments(Pageable pageable) {
        return payments.findAll(pageable);
    }

    public List<PaymentEvent> history(UUID id) {
        store.get(id);
        return events.findByPaymentIdOrderByCreatedAtAsc(id);
    }

    private static String gatewayKey(String idempotencyKey) {
        return idempotencyKey != null ? idempotencyKey : UUID.randomUUID().toString();
    }

    private static String fingerprint(CreatePaymentSpec spec) {
        String canonical = String.join("|",
                String.valueOf(spec.amount().amount()),
                spec.amount().currency(),
                spec.gateway(),
                String.valueOf(spec.captureMethod()),
                String.valueOf(spec.customerReference()),
                String.valueOf(spec.description()));
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(canonical.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
