CREATE TABLE payments (
    id                  VARCHAR(36)  NOT NULL,
    idempotency_key     VARCHAR(80),
    request_fingerprint VARCHAR(64),
    gateway             VARCHAR(40)  NOT NULL,
    gateway_reference   VARCHAR(100),
    amount              BIGINT       NOT NULL,
    currency            VARCHAR(3)   NOT NULL,
    captured_amount     BIGINT       NOT NULL DEFAULT 0,
    refunded_amount     BIGINT       NOT NULL DEFAULT 0,
    status              VARCHAR(20)  NOT NULL,
    capture_method      VARCHAR(12)  NOT NULL,
    customer_reference  VARCHAR(100),
    description         VARCHAR(255),
    failure_reason      VARCHAR(255),
    created_at          DATETIME(6)  NOT NULL,
    updated_at          DATETIME(6)  NOT NULL,
    version             BIGINT       NOT NULL,
    CONSTRAINT pk_payments PRIMARY KEY (id),
    CONSTRAINT uq_payments_idempotency_key UNIQUE (idempotency_key)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE INDEX ix_payments_gateway_reference ON payments (gateway, gateway_reference);
CREATE INDEX ix_payments_status ON payments (status);

CREATE TABLE payment_events (
    id          BIGINT      NOT NULL AUTO_INCREMENT,
    payment_id  VARCHAR(36) NOT NULL,
    from_status VARCHAR(20),
    to_status   VARCHAR(20) NOT NULL,
    source      VARCHAR(16) NOT NULL,
    detail      VARCHAR(255),
    created_at  DATETIME(6) NOT NULL,
    CONSTRAINT pk_payment_events PRIMARY KEY (id),
    CONSTRAINT fk_payment_events_payment FOREIGN KEY (payment_id) REFERENCES payments (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE INDEX ix_payment_events_payment ON payment_events (payment_id);

CREATE TABLE webhook_events (
    id          BIGINT       NOT NULL AUTO_INCREMENT,
    gateway     VARCHAR(40)  NOT NULL,
    external_id VARCHAR(120) NOT NULL,
    event_type  VARCHAR(80),
    received_at DATETIME(6)  NOT NULL,
    CONSTRAINT pk_webhook_events PRIMARY KEY (id),
    CONSTRAINT uq_webhook_gateway_external UNIQUE (gateway, external_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;
