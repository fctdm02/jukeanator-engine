package com.djt.jukeanator_engine.domain.autoupdate;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Runs {@link AutoUpdater#checkAndDownload()} once a day at {@code auto-update.check-hour} on one
 * daemon thread, following {@code LicenseScheduler}'s pattern (failures logged and swallowed, never
 * blocking local operation). There is no check at startup.
 */
public class AutoUpdateScheduler {

  private static final Logger log = LoggerFactory.getLogger(AutoUpdateScheduler.class);

  private final AutoUpdater updater;
  private final AutoUpdateProperties properties;
  private ScheduledExecutorService executor;

  /** @param updater null when automatic updates are off; then {@link #start()} does nothing */
  public AutoUpdateScheduler(AutoUpdater updater, AutoUpdateProperties properties) {
    this.updater = updater;
    this.properties = properties;
  }

  public void start() {
    if (updater == null) {
      return;
    }
    executor = Executors.newSingleThreadScheduledExecutor(r -> {
      Thread t = new Thread(r, "auto-update");
      t.setDaemon(true);
      return t;
    });
    long first = minutesUntilCheck();
    executor.scheduleAtFixedRate(this::check, first, Duration.ofDays(1).toMinutes(),
        TimeUnit.MINUTES);
    log.info("Automatic updates: checking daily at {}:00; downloads go to {}",
        Math.floorMod(properties.getCheckHour(), 24), updater.getUpdatesDir());
  }

  public void stop() {
    if (executor != null) {
      executor.shutdownNow();
    }
  }

  private void check() {
    try {
      updater.checkAndDownload();
    } catch (Exception e) {
      log.warn("Update check failed: {}", e.getMessage(), e);
    }
  }

  private long minutesUntilCheck() {
    String z = properties.getTimeZone();
    ZoneId zone = z == null || z.isBlank() ? ZoneId.systemDefault() : ZoneId.of(z);
    LocalDateTime now = LocalDateTime.now(zone);
    int hour = Math.floorMod(properties.getCheckHour(), 24);
    LocalDateTime next = now.toLocalDate().atTime(hour, 0);
    if (!next.isAfter(now)) {
      next = next.plusDays(1);
    }
    return Math.max(1, Duration.between(now, next).toMinutes());
  }
}
