-- Recover Password: the emailed link carries a raw token; only its SHA-256 (hex) is stored, like
-- verification_token_hash. Single use, and short-lived (email.password-reset-token-ttl, 1 hour).
ALTER TABLE user_account
    ADD COLUMN password_reset_token_hash VARCHAR(64) NULL UNIQUE,
    ADD COLUMN password_reset_token_expires_at TIMESTAMP NULL;
