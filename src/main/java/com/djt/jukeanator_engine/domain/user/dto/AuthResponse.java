package com.djt.jukeanator_engine.domain.user.dto;

/**
 * @param refreshToken the raw long-lived refresh token for persistent sign-in, or null when none
 *        was asked for. Exchanged at {@code POST /api/users/refresh} for a new response (new JWT,
 *        new refresh token).
 */
public record AuthResponse(String token, String emailAddress, String role, String refreshToken) {

  /** No refresh token. */
  public AuthResponse(String token, String emailAddress, String role) {
    this(token, emailAddress, role, null);
  }
}
