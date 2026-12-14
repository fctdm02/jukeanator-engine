package com.djt.jukeanator_engine.ui.components;

import static java.util.Objects.requireNonNull;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.function.Predicate;
import java.util.function.Supplier;

import javax.swing.Timer;

import com.djt.jukeanator_engine.domain.license.model.LicenseStatus;

/**
 * Reminds the operator of a subscription that is about to expire, is in its grace period, or has
 * expired, with a popup that closes by itself after {@link #AUTO_DISMISS}:
 *
 * <ul>
 * <li>every hour during the grace period (critical);</li>
 * <li>every 2 hours in the last week before expiry (codes 888/006);</li>
 * <li>every 4 hours otherwise: the 14-day warning (555) and after expiry.</li>
 * </ul>
 *
 * <p>A popup is shown at once when the message changes while the jukebox runs (e.g. the grace
 * period starts); otherwise the interval counts from the last popup, or from startup, where the
 * registration screen already showed the message. Nothing is persisted. Runs on the EDT.
 */
public final class SubscriptionReminder {

  /** How long each popup stays up unless the operator closes it. */
  public static final Duration AUTO_DISMISS = Duration.ofMinutes(2);

  static final Duration GRACE_INTERVAL = Duration.ofHours(1);
  static final Duration FINAL_WEEK_INTERVAL = Duration.ofHours(2);
  static final Duration DEFAULT_INTERVAL = Duration.ofHours(4);

  private static final int CHECK_MILLIS = 60_000;

  private final Supplier<LicenseStatus> status;
  private final Predicate<LicenseStatus> display;
  private final Clock clock;

  private Instant lastShownAt;
  private String lastMessageCode;
  private Timer timer;

  /**
   * @param status current license status
   * @param display shows the popup; returns false when it could not be shown now (e.g. a licensing
   *     screen is up), so it is retried at the next check
   */
  public SubscriptionReminder(Supplier<LicenseStatus> status, Predicate<LicenseStatus> display,
      Clock clock) {
    this.status = requireNonNull(status, "status cannot be null");
    this.display = requireNonNull(display, "display cannot be null");
    this.clock = requireNonNull(clock, "clock cannot be null");
  }

  /** Starts checking once a minute. The startup screen counts as the first reminder. */
  public void start() {
    LicenseStatus current = status.get();
    lastShownAt = clock.instant();
    lastMessageCode = needsReminder(current) ? current.messageCode() : null;
    timer = new Timer(CHECK_MILLIS, e -> tick());
    timer.setRepeats(true);
    timer.start();
  }

  public void stop() {
    if (timer != null) {
      timer.stop();
    }
  }

  /** One check: shows the popup when the message changed or the interval has passed. */
  void tick() {
    LicenseStatus current = status.get();
    if (!needsReminder(current)) {
      lastMessageCode = null;
      return;
    }
    Instant now = clock.instant();
    boolean changed = !Objects.equals(current.messageCode(), lastMessageCode);
    if ((changed || isDue(current, lastShownAt, now)) && display.test(current)) {
      lastShownAt = now;
      lastMessageCode = current.messageCode();
    }
  }

  /** Same condition as the startup registration screen: a subscription with a message. */
  static boolean needsReminder(LicenseStatus s) {
    return s != null && s.licensedTier().isSubscription() && s.message() != null;
  }

  static Duration intervalFor(LicenseStatus s) {
    if (s.gracePeriod()) {
      return GRACE_INTERVAL;
    }
    if ("888".equals(s.messageCode()) || "006".equals(s.messageCode())) {
      return FINAL_WEEK_INTERVAL;
    }
    return DEFAULT_INTERVAL;
  }

  static boolean isDue(LicenseStatus s, Instant lastShownAt, Instant now) {
    return lastShownAt == null || !now.isBefore(lastShownAt.plus(intervalFor(s)));
  }
}
