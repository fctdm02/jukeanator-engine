package com.djt.jukeanator_engine.domain.user.dto;

/**
 * @param rememberMe when registration logs straight in (email verification off), also issue a
 *        refresh token -- see {@link LoginRequest#rememberMe()}
 * @param clientType "APP" or "WEB"
 */
public record RegisterRequest(String firstName, String lastName, String emailAddress,
    String password, boolean rememberMe, String clientType) {

  public RegisterRequest(String firstName, String lastName, String emailAddress, String password) {
    this(firstName, lastName, emailAddress, password, false, null);
  }
}
