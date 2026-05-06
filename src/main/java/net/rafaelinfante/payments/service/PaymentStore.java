package net.rafaelinfante.payments.service;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import net.rafaelinfante.payments.domain.EventSource;
import net.rafaelinfante.payments.domain.IdempotencyConflictException;
import net.rafaelinfante.payments.domain.Payment;
import net.rafaelinfante.payments.domain.PaymentEvent;
import net.rafaelinfante.payments.domain.PaymentNotFoundException;
import net.rafaelinfante.payments.domain.PaymentStateMachine;
import net.rafaelinfante.payments.domain.PaymentStatus;
import net.rafaelinfante.payments.gateway.GatewayOutcome;
import net.rafaelinfante.payments.gateway.GatewayResult;
import net.rafaelinfante.payments.repository.PaymentEventRepository;
import net.rafaelinfante.payments.repository.PaymentRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * All database writes for a payment live here, each in its own short transaction. Keeping
 * persistence separate from {@link PaymentService} is deliberate: the slow part &mdash; the
 * call to the gateway &mdash; happens in the service with no transaction open, so we never
 * hold a row lock across the network.
 */
@Component
public class PaymentStore {

    private final PaymentRepository payments;
    private final PaymentEventRepository events;

    public PaymentStore(PaymentRepository payments, PaymentEventRepository events) {
        this.payments = payments;
        this.events = events;
    }

    @Transactional
    public Payment openPending(CreatePaymentSpec spec, String idempotencyKey, String fingerprint) {
        if (idempotencyKey != null) {
            Optional<Payment> existing = payments.findByIdempotencyKey(idempotencyKey);
            if (existing.isPresent()) {
                return replayOrConflict(existing.get(), idempotencyKey, fingerprint);
            }
        }
        Payment payment = Payment.open(spec.amount(), spec.gateway(), spec.captureMethod(),
                spec.customerReference(), spec.description(), idempotencyKey, fingerprint);
        try {
            payment = payments.saveAndFlush(payment);
        } catch (DataIntegrityViolationException race) {
            return payments.findByIdempotencyKey(idempotencyKey)
                    .map(p -> replayOrConflict(p, idempotencyKey, fingerprint))
                    .orElseThrow(() -> race);
        }
        record(payment.getId(), null, PaymentStatus.PENDING, EventSource.API, "payment created");
        return payment;
    }

    /**
     * Record the hosted-checkout session against a freshly-opened payment. The payment stays
     * PENDING; the gateway's webhook later moves it to AUTHORIZED/CAPTURED.
     */
    @Transactional
    public Payment attachCheckout(UUID id, String gatewayReference, String checkoutUrl) {
        Payment payment = require(id);
        payment.setGatewayReference(gatewayReference);
        payment.setCheckoutUrl(checkoutUrl);
        record(id, payment.getStatus(), payment.getStatus(), EventSource.API, "hosted checkout opened");
        return payment;
    }

    /** Apply the result of a synchronous direct charge (TOKEN or CARD flow). */
    @Transactional
    public Payment applyChargeResult(UUID id, GatewayResult result) {
        Payment payment = require(id);
        PaymentStatus from = payment.getStatus();
        payment.setGatewayReference(result.gatewayReference());
        if (result.isFailure()) {
            payment.fail(result.failureReason());
        } else if (result.outcome().toPaymentStatus() == PaymentStatus.CAPTURED) {
            payment.markCaptured(payment.getAmount());
        } else {
            payment.transitionTo(result.outcome().toPaymentStatus());
        }
        record(id, from, payment.getStatus(), EventSource.API, "charge -> " + result.rawStatus());
        return payment;
    }

    @Transactional
    public Payment applyCapture(UUID id, GatewayResult result, long capturedAmount) {
        Payment payment = require(id);
        PaymentStatus from = payment.getStatus();
        if (result.isFailure()) {
            payment.fail(result.failureReason());
        } else {
            payment.markCaptured(capturedAmount);
        }
        record(id, from, payment.getStatus(), EventSource.API, "capture -> " + result.rawStatus());
        return payment;
    }

    @Transactional
    public Payment applyRefund(UUID id, GatewayResult result, long refundAmount) {
        Payment payment = require(id);
        PaymentStatus from = payment.getStatus();
        if (result.isFailure()) {
            payment.setFailureReason(result.failureReason());
            record(id, from, from, EventSource.API, "refund declined -> " + result.rawStatus());
        } else {
            payment.recordRefund(refundAmount);
            record(id, from, payment.getStatus(), EventSource.API, "refund -> " + result.rawStatus());
        }
        return payment;
    }

    /**
     * Apply a status reported out-of-band (a webhook or a reconciliation scan). If it would be
     * an illegal or backwards transition we keep the current state and just leave a breadcrumb,
     * so a late or duplicated event can never corrupt a payment.
     */
    @Transactional
    public Payment applyExternalOutcome(UUID id, GatewayOutcome outcome, EventSource source, String detail) {
        Payment payment = require(id);
        PaymentStatus from = payment.getStatus();
        PaymentStatus target = outcome.toPaymentStatus();
        if (from == target) {
            return payment;
        }
        if (!PaymentStateMachine.canTransition(from, target)) {
            record(id, from, from, source, "ignored %s: %s".formatted(outcome, detail));
            return payment;
        }
        switch (target) {
            case CAPTURED -> payment.markCaptured(payment.getAmount());
            case REFUNDED -> payment.recordRefund(payment.refundable().amount());
            case FAILED -> payment.fail(detail);
            default -> payment.transitionTo(target);
        }
        record(id, from, payment.getStatus(), source, detail);
        return payment;
    }

    @Transactional
    public void markReconciled(UUID id) {
        payments.findById(id).ifPresent(p -> p.setLastReconciledAt(Instant.now()));
    }

    @Transactional(readOnly = true)
    public Payment get(UUID id) {
        return require(id);
    }

    private Payment replayOrConflict(Payment existing, String idempotencyKey, String fingerprint) {
        if (fingerprint != null && existing.getRequestFingerprint() != null
                && !fingerprint.equals(existing.getRequestFingerprint())) {
            throw new IdempotencyConflictException(idempotencyKey);
        }
        return existing;
    }

    private void record(UUID paymentId, PaymentStatus from, PaymentStatus to, EventSource source, String detail) {
        events.save(new PaymentEvent(paymentId, from, to, source, detail));
    }

    private Payment require(UUID id) {
        return payments.findById(id).orElseThrow(() -> new PaymentNotFoundException(id));
    }
}
