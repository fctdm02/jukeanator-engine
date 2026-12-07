package com.djt.jukeanator_engine.domain.user.dto;

import java.io.Serializable;
import java.time.Instant;

/**
 * JSON form of a {@code RefreshToken} under {@link UserDto} (filesystem repository). Holds only the
 * SHA-256 (hex) of the raw token.
 */
public record RefreshTokenDto(String tokenHash, String clientType, Instant createdAt,
    Instant lastUsedAt, Instant expiresAt) implements Serializable {
}
