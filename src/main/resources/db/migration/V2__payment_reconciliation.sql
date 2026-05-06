-- Track when the reconciliation job last checked a payment against the gateway,
-- and support its "oldest non-terminal first" scan.
ALTER TABLE payments ADD COLUMN last_reconciled_at DATETIME(6) NULL;

CREATE INDEX ix_payments_status_created ON payments (status, created_at);
