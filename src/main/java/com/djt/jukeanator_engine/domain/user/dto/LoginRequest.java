package com.djt.jukeanator_engine.domain.user.dto;

/**
 * @param rememberMe issue a long-lived refresh token as well (the mobile app always asks; the
 *        website asks when 'Keep me signed in' is checked)
 * @param clientType "APP" or "WEB" (informational; anything else reads as WEB)
 */
public record LoginRequest(String emailAddress, String password, boolean rememberMe,
    String clientType) {

  /** No persistent sign-in. */
  public LoginRequest(String emailAddress, String password) {
    this(emailAddress, password, false, null);
  }
}
