-- Long-lived sign-in for the mobile app and the website's 'Keep me signed in' option. Each row is
-- one signed-in device: the client holds the raw refresh token and exchanges it for a new 24-hour
-- JWT (and a new refresh token -- the old one is deleted) whenever its JWT expires. Only the
-- SHA-256 (hex) of the raw token is stored, like user_account.verification_token_hash.
-- @ElementCollection of UserEntity.refreshTokens, so (like user_search_history) no surrogate PK.
CREATE TABLE user_refresh_token (
    user_id       INT NOT NULL,
    token_hash     VARCHAR(64) NOT NULL,
    client_type     VARCHAR(16) NOT NULL,
    created_at       TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    last_used_at      TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    expires_at         TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_user_refresh_token_hash UNIQUE (token_hash),
    CONSTRAINT fk_refresh_token_user_account FOREIGN KEY (user_id) REFERENCES user_account (persistent_identity)
) ENGINE=InnoDB;
