-- An optional client-generated key on each Add Funds purchase: a mobile retry after a dropped
-- connection (same key) finds its earlier row and is replayed instead of charging Braintree
-- again. NULL for every purchase whose client predates this (no retry protection, same as
-- before). Scoped like the mirror-sync idempotency keys elsewhere in this schema (e.g.
-- uq_location_mobile_credit_usage_source): nullable column + a unique constraint, so a retried
-- purchase is a safe no-op rather than a duplicate charge.
ALTER TABLE user_add_funds_transaction ADD COLUMN idempotency_key VARCHAR(100) NULL;
ALTER TABLE user_add_funds_transaction ADD CONSTRAINT uq_user_add_funds_transaction_idempotency_key
    UNIQUE (user_location_account_id, idempotency_key);
