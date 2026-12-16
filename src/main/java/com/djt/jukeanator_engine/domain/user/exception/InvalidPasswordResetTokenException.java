package com.djt.jukeanator_engine.domain.user.exception;

/**
 * Thrown when a Recover Password link's token is unknown, already used or expired. Deliberately a
 * 400 rather than a 401 (see {@code GlobalExceptionHandler}): the Web/Mobile UI treats any 401 as
 * an expired session. The message is written for the patron.
 */
public class InvalidPasswordResetTokenException extends RuntimeException {

  private static final long serialVersionUID = 1L;

  public InvalidPasswordResetTokenException(String message) {
    super(message);
  }
}
