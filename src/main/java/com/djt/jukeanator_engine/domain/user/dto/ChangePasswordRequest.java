package com.djt.jukeanator_engine.domain.user.dto;

/**
 * @param currentRefreshToken this device's refresh token, if it has one: every other device is
 *        signed out by a password change, but this one stays signed in
 */
public record ChangePasswordRequest(String currentPassword, String newPassword,
    String currentRefreshToken) {

  public ChangePasswordRequest(String currentPassword, String newPassword) {
    this(currentPassword, newPassword, null);
  }
}
