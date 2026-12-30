package com.djt.jukeanator_engine.ui.model;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;

/** Tests for {@link HibernationSchedule}. */
class HibernationScheduleTest {

  private final HibernationSchedule morning = new HibernationSchedule(3, 9);
  private final HibernationSchedule overnight = new HibernationSchedule(22, 6);

  private static LocalDateTime at(String dateTime) {
    return LocalDateTime.parse(dateTime);
  }

  @Test
  void ordinaryDay_sameDaySpan() {
    assertFalse(morning.isHibernationTime(at("2026-06-15T02:59:59")));
    assertTrue(morning.isHibernationTime(at("2026-06-15T03:00:00")));
    assertTrue(morning.isHibernationTime(at("2026-06-15T08:59:59")));
    assertFalse(morning.isHibernationTime(at("2026-06-15T09:00:00")));
  }

  @Test
  void ordinaryDay_overnightSpan() {
    assertFalse(overnight.isHibernationTime(at("2026-06-15T21:59:59")));
    assertTrue(overnight.isHibernationTime(at("2026-06-15T22:00:00")));
    assertTrue(overnight.isHibernationTime(at("2026-06-16T05:59:59")));
    assertFalse(overnight.isHibernationTime(at("2026-06-16T06:00:00")));
  }

  @Test
  void newYearsEve_earlyMorningStillHibernates() {
    assertTrue(morning.isHibernationTime(at("2026-12-31T03:00:00")));
    assertTrue(overnight.isHibernationTime(at("2026-12-31T05:59:59")));
  }

  @Test
  void newYearsEve_staysAwakeFromNoon() {
    HibernationSchedule daytime = new HibernationSchedule(3, 14);

    assertTrue(daytime.isHibernationTime(at("2026-12-31T11:59:59")));
    assertFalse(daytime.isHibernationTime(at("2026-12-31T12:00:00")));
    assertFalse(overnight.isHibernationTime(at("2026-12-31T23:00:00")));
  }

  @Test
  void newYearsDay_staysAwakeUntilFourThirty() {
    assertFalse(overnight.isHibernationTime(at("2027-01-01T00:00:00")));
    assertFalse(morning.isHibernationTime(at("2027-01-01T03:00:00")));
    assertFalse(morning.isHibernationTime(at("2027-01-01T04:29:59")));
  }

  @Test
  void newYearsDay_configuredHoursApplyFromFourThirty() {
    assertTrue(morning.isHibernationTime(at("2027-01-01T04:30:00")));
    assertFalse(morning.isHibernationTime(at("2027-01-01T09:00:00")));
    assertTrue(overnight.isHibernationTime(at("2027-01-01T22:00:00")));

    // Hours that end before 4:30 AM: no hibernation at all that night.
    assertFalse(new HibernationSchedule(3, 4).isHibernationTime(at("2027-01-01T04:30:00")));
  }

  @Test
  void januarySecond_isAnOrdinaryDay() {
    assertTrue(morning.isHibernationTime(at("2027-01-02T03:00:00")));
  }

  @Test
  void leapYear_overrideStillAppliesOnDecember31() {
    assertTrue(overnight.isHibernationTime(at("2028-12-30T23:00:00")));
    assertFalse(overnight.isHibernationTime(at("2028-12-31T23:00:00")));
  }
}
