package com.djt.jukeanator_engine.domain.user.dto;

/**
 * Sets a new password from a Recover Password link, and signs the browser tab in.
 *
 * @param token the raw token from the emailed link
 * @param rememberMe also issue a refresh token ("Keep me signed in")
 * @param clientType {@code WEB} or {@code APP}, recorded on the refresh token
 */
public record PasswordResetRequest(String token, String newPassword, boolean rememberMe,
    String clientType) {
}
