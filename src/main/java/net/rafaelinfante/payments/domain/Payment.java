package net.rafaelinfante.payments.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.UUID;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.UpdateTimestamp;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "payments")
@Getter
@NoArgsConstructor(access = lombok.AccessLevel.PROTECTED)
public class Payment {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(length = 36, updatable = false, nullable = false)
    private UUID id;

    @Column(name = "idempotency_key", length = 80)
    private String idempotencyKey;

    @Column(name = "request_fingerprint", length = 64)
    private String requestFingerprint;

    @Column(nullable = false, length = 40)
    private String gateway;

    @Setter
    @Column(name = "gateway_reference", length = 100)
    private String gatewayReference;

    @Setter
    @Column(name = "checkout_url", length = 512)
    private String checkoutUrl;

    @Column(nullable = false)
    private long amount;

    @Column(nullable = false, length = 3)
    private String currency;

    @Column(name = "captured_amount", nullable = false)
    private long capturedAmount;

    @Column(name = "refunded_amount", nullable = false)
    private long refundedAmount;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private PaymentStatus status;

    @Enumerated(EnumType.STRING)
    @Column(name = "capture_method", nullable = false, length = 12)
    private CaptureMethod captureMethod;

    @Column(name = "customer_reference", length = 100)
    private String customerReference;

    @Column(length = 255)
    private String description;

    @Setter
    @Column(name = "failure_reason", length = 255)
    private String failureReason;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Setter
    @Column(name = "last_reconciled_at")
    private Instant lastReconciledAt;

    @Version
    private long version;

    private Payment(Money money, String gateway, CaptureMethod captureMethod,
                    String customerReference, String description,
                    String idempotencyKey, String requestFingerprint) {
        this.amount = money.amount();
        this.currency = money.currency();
        this.gateway = gateway;
        this.captureMethod = captureMethod;
        this.customerReference = customerReference;
        this.description = description;
        this.idempotencyKey = idempotencyKey;
        this.requestFingerprint = requestFingerprint;
        this.status = PaymentStatus.PENDING;
    }

    public static Payment open(Money money, String gateway, CaptureMethod captureMethod,
                               String customerReference, String description,
                               String idempotencyKey, String requestFingerprint) {
        return new Payment(money, gateway, captureMethod, customerReference, description,
                idempotencyKey, requestFingerprint);
    }

    public Money money() {
        return new Money(amount, currency);
    }

    public Money capturable() {
        return new Money(amount - capturedAmount, currency);
    }

    public Money refundable() {
        return new Money(capturedAmount - refundedAmount, currency);
    }

    public void transitionTo(PaymentStatus next) {
        PaymentStateMachine.assertCanTransition(status, next);
        this.status = next;
    }

    public void markCaptured(long capturedMinorUnits) {
        transitionTo(PaymentStatus.CAPTURED);
        this.capturedAmount = capturedMinorUnits;
    }

    public void recordRefund(long refundMinorUnits) {
        long total = refundedAmount + refundMinorUnits;
        if (total > capturedAmount) {
            throw new IllegalArgumentException("refund exceeds captured amount");
        }
        this.refundedAmount = total;
        transitionTo(total == capturedAmount ? PaymentStatus.REFUNDED : PaymentStatus.PARTIALLY_REFUNDED);
    }

    public void fail(String reason) {
        this.failureReason = reason;
        transitionTo(PaymentStatus.FAILED);
    }
}
