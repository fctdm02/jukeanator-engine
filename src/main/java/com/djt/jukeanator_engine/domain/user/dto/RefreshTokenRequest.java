package com.djt.jukeanator_engine.domain.user.dto;

/** Body of {@code POST /api/users/refresh} and {@code POST /api/users/logout}. */
public record RefreshTokenRequest(String refreshToken) {
}
