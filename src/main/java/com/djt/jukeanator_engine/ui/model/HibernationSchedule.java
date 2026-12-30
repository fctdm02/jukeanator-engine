package com.djt.jukeanator_engine.ui.model;

import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.Month;

/**
 * Decides whether the jukebox should be hibernating at a given local time.
 *
 * <p>
 * Normally that is whenever the hour falls within [beginHour, endHour), which may span midnight.
 * The exception is New Year's Eve: from noon on December 31 until 4:30 AM on January 1 the jukebox
 * never hibernates, whatever hours are configured. Starting at noon leaves the early morning of
 * December 31, which belongs to the previous night, on the normal schedule.
 */
public class HibernationSchedule {

  /** When the New Year's Eve override starts on December 31. */
  private static final LocalTime NEW_YEARS_EVE_START = LocalTime.NOON;

  /** When the New Year's Eve override ends on January 1 (exclusive). */
  private static final LocalTime NEW_YEARS_DAY_END = LocalTime.of(4, 30);

  private final int beginHour;
  private final int endHour;

  /**
   * @param beginHour hour (0-23) at which hibernation begins
   * @param endHour hour (0-23) at which hibernation ends
   */
  public HibernationSchedule(int beginHour, int endHour) {
    this.beginHour = beginHour;
    this.endHour = endHour;
  }

  public boolean isHibernationTime(LocalDateTime now) {

    if (isNewYearsOverride(now)) {
      return false;
    }

    int hour = now.getHour();
    if (beginHour < endHour) {
      // Normal span, e.g. 03:00 to 10:00
      return hour >= beginHour && hour < endHour;
    }
    // Overnight span, e.g. 22:00 to 06:00
    return hour >= beginHour || hour < endHour;
  }

  private static boolean isNewYearsOverride(LocalDateTime now) {

    LocalTime time = now.toLocalTime();
    if (now.getMonth() == Month.DECEMBER && now.getDayOfMonth() == 31) {
      return !time.isBefore(NEW_YEARS_EVE_START);
    }
    return now.getDayOfYear() == 1 && time.isBefore(NEW_YEARS_DAY_END);
  }
}
