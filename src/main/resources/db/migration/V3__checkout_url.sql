-- Hosted-checkout redirect URL returned to the client at creation time.
ALTER TABLE payments ADD COLUMN checkout_url VARCHAR(512) NULL;
