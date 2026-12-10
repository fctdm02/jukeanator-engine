package com.djt.jukeanator_engine.domain.user.dto;

/**
 * @param rememberMe issue a long-lived refresh token as well (the mobile app always asks; the
 *        website asks when 'Keep me signed in' is checked). A boxed {@code Boolean} so a client that
 *        omits it (e.g. the admin pages) reads as {@code false} rather than failing JSON binding;
 *        never {@code null} after construction.
 * @param clientType "APP" or "WEB" (informational; anything else reads as WEB)
 */
public record LoginRequest(String emailAddress, String password, Boolean rememberMe,
    String clientType) {

  public LoginRequest {
    rememberMe = Boolean.TRUE.equals(rememberMe);
  }

  /** No persistent sign-in. */
  public LoginRequest(String emailAddress, String password) {
    this(emailAddress, password, false, null);
  }
}
