package net.rafaelinfante.payments.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.Instant;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;

/**
 * Record of an inbound webhook. The unique (gateway, external_id) constraint makes
 * webhook processing idempotent: a provider that redelivers the same event cannot
 * cause us to apply it twice.
 */
@Entity
@Table(name = "webhook_events",
        uniqueConstraints = @UniqueConstraint(name = "uq_webhook_gateway_external",
                columnNames = {"gateway", "external_id"}))
@Getter
@NoArgsConstructor(access = lombok.AccessLevel.PROTECTED)
public class WebhookEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 40)
    private String gateway;

    @Column(name = "external_id", nullable = false, length = 120)
    private String externalId;

    @Column(name = "event_type", length = 80)
    private String eventType;

    @CreationTimestamp
    @Column(name = "received_at", nullable = false, updatable = false)
    private Instant receivedAt;

    public WebhookEvent(String gateway, String externalId, String eventType) {
        this.gateway = gateway;
        this.externalId = externalId;
        this.eventType = eventType;
    }
}
