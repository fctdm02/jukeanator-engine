package com.djt.jukeanator_engine.domain.user.dto;

/**
 * What the Web UI learns when a Recover Password link is opened, before the new password is set.
 *
 * @param status {@code VALID}, {@code EXPIRED} or {@code INVALID}
 * @param emailAddress the account's address when {@code VALID}, otherwise {@code null}
 */
public record PasswordResetCheckDto(String status, String emailAddress) {

  public static final String VALID = "VALID";
  public static final String EXPIRED = "EXPIRED";
  public static final String INVALID = "INVALID";
}
