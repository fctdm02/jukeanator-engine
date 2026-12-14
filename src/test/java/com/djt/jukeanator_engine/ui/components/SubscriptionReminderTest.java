package com.djt.jukeanator_engine.ui.components;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.djt.jukeanator_engine.domain.license.legacy.LicenseTier;
import com.djt.jukeanator_engine.domain.license.model.LicenseStatus;

class SubscriptionReminderTest {

  private static final Instant T0 = Instant.parse("2026-12-31T05:00:00Z");

  @Test
  void interval_isHourlyInGrace_twoHoursInTheFinalWeek_elseFourHours() {
    assertEquals(Duration.ofHours(1), SubscriptionReminder.intervalFor(status("777", true, true)));
    assertEquals(Duration.ofHours(2), SubscriptionReminder.intervalFor(status("888", true, false)));
    assertEquals(Duration.ofHours(2), SubscriptionReminder.intervalFor(status("006", true, false)));
    assertEquals(Duration.ofHours(4), SubscriptionReminder.intervalFor(status("555", true, false)));
    assertEquals(Duration.ofHours(4), SubscriptionReminder.intervalFor(status("003", false, false)));
  }

  @Test
  void needsReminder_onlyForASubscriptionWithAMessage() {
    assertTrue(SubscriptionReminder.needsReminder(status("555", true, false)));
    assertFalse(SubscriptionReminder.needsReminder(status(null, false, false)));
    assertFalse(SubscriptionReminder.needsReminder(new LicenseStatus(LicenseTier.C,
        LicenseTier.C, "S1", null, true, null, null, null, "555", "text", true, false, false,
        null, null, null)));
  }

  @Test
  void tick_showsWhenDueOrWhenTheMessageChanges() {
    MutableClock clock = new MutableClock(T0);
    LicenseStatus[] current = {status("888", true, false)};
    List<String> shown = new ArrayList<>();
    SubscriptionReminder reminder = new SubscriptionReminder(() -> current[0], s -> {
      shown.add(s.messageCode());
      return true;
    }, clock);
    reminder.start();
    reminder.stop();

    clock.now = T0.plus(Duration.ofMinutes(119));
    reminder.tick();
    assertEquals(List.of(), shown, "the startup screen counts as the first reminder");

    clock.now = T0.plus(Duration.ofHours(2));
    reminder.tick();
    assertEquals(List.of("888"), shown);

    // Grace starts while running: shown at once, then hourly.
    current[0] = status("777", true, true);
    clock.now = clock.now.plus(Duration.ofMinutes(5));
    reminder.tick();
    assertEquals(List.of("888", "777"), shown);
    clock.now = clock.now.plus(Duration.ofMinutes(59));
    reminder.tick();
    assertEquals(2, shown.size());
    clock.now = clock.now.plus(Duration.ofMinutes(1));
    reminder.tick();
    assertEquals(3, shown.size());
  }

  @Test
  void tick_retriesWhileItCannotBeShown() {
    MutableClock clock = new MutableClock(T0);
    boolean[] blocked = {true};
    List<String> shown = new ArrayList<>();
    SubscriptionReminder reminder = new SubscriptionReminder(() -> status("777", true, true),
        s -> {
          if (blocked[0]) {
            return false;
          }
          shown.add(s.messageCode());
          return true;
        }, clock);
    reminder.start();
    reminder.stop();

    clock.now = T0.plus(Duration.ofHours(1));
    reminder.tick();
    assertEquals(0, shown.size());
    blocked[0] = false;
    clock.now = clock.now.plus(Duration.ofMinutes(1));
    reminder.tick();
    assertEquals(1, shown.size());
  }

  private static LicenseStatus status(String code, boolean warning, boolean grace) {
    return new LicenseStatus(LicenseTier.CD, grace || warning ? LicenseTier.CD : LicenseTier.NC,
        "S1", null, grace || warning, "4Q2026", 100, null, code,
        code == null ? null : "Subscription message " + code, warning, grace, false, null, null,
        null);
  }

  private static final class MutableClock extends Clock {
    Instant now;

    MutableClock(Instant now) {
      this.now = now;
    }

    @Override
    public java.time.ZoneId getZone() {
      return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(java.time.ZoneId zone) {
      return this;
    }

    @Override
    public Instant instant() {
      return now;
    }
  }
}
