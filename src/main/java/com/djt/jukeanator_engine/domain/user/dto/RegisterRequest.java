package com.djt.jukeanator_engine.domain.user.dto;

/**
 * @param rememberMe when registration logs straight in (email verification off), also issue a
 *        refresh token -- see {@link LoginRequest#rememberMe()}. Omitted reads as {@code false};
 *        never {@code null} after construction.
 * @param clientType "APP" or "WEB"
 */
public record RegisterRequest(String firstName, String lastName, String emailAddress,
    String password, Boolean rememberMe, String clientType) {

  public RegisterRequest {
    rememberMe = Boolean.TRUE.equals(rememberMe);
  }

  public RegisterRequest(String firstName, String lastName, String emailAddress, String password) {
    this(firstName, lastName, emailAddress, password, false, null);
  }
}
