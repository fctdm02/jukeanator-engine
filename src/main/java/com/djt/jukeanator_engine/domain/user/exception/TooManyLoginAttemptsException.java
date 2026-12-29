package com.djt.jukeanator_engine.domain.user.exception;

import java.time.Duration;

/**
 * Thrown when sign-in is temporarily blocked after repeated failures (see {@code
 * LoginAttemptLimiter}). Mapped to 429 with a {@code Retry-After} header. The message is written for
 * the patron, and is the same whether or not the email address has an account.
 */
public class TooManyLoginAttemptsException extends RuntimeException {

  private static final long serialVersionUID = 1L;

  private final long retryAfterSeconds;

  public TooManyLoginAttemptsException(Duration retryAfter) {
    super(messageFor(retryAfter));
    this.retryAfterSeconds = roundedUp(retryAfter, 1000L);
  }

  /** At least 1. */
  public long getRetryAfterSeconds() {
    return retryAfterSeconds;
  }

  private static String messageFor(Duration retryAfter) {
    long minutes = roundedUp(retryAfter, 60_000L);
    return "Too many failed sign-in attempts. Please try again in " + minutes
        + (minutes == 1 ? " minute" : " minutes") + ", or use Recover Password.";
  }

  private static long roundedUp(Duration duration, long unitMillis) {
    return Math.max(1L, (duration.toMillis() + unitMillis - 1) / unitMillis);
  }
}
