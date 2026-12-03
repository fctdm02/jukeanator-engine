package com.djt.jukeanator_engine.domain.license.service;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import com.djt.jukeanator_engine.domain.license.event.PlayLimitReachedEvent;
import com.djt.jukeanator_engine.domain.license.model.LicenseFeatures;
import com.djt.jukeanator_engine.domain.songplayer.event.SongPlaybackFinishedEvent;
import com.djt.jukeanator_engine.domain.songplayer.event.SongPlaybackStartedEvent;

/**
 * Enforces the license's per-run song-play limit ({@link LicenseFeatures#maxPlaysPerRun()}, the
 * Free/Trial tier). Counts songs that actually start playing, in memory, so every restart begins
 * again at zero. When the last allowed song finishes, or if another song starts after that, it
 * publishes {@link PlayLimitReachedEvent} once; the jukebox UI then tells the operator and exits.
 *
 * <p>Makes no service calls, so it needs no security principal on the player thread.
 */
@Component
public class TrialPlayLimiter {

  private static final Logger log = LoggerFactory.getLogger(TrialPlayLimiter.class);

  private final Supplier<LicenseFeatures> licenseFeatures;
  private final ApplicationEventPublisher eventPublisher;
  private final AtomicInteger playsStarted = new AtomicInteger();
  private final AtomicInteger playsFinished = new AtomicInteger();
  private final AtomicBoolean limitPublished = new AtomicBoolean();

  @Autowired
  public TrialPlayLimiter(ObjectProvider<LicenseService> licenseService,
      ApplicationEventPublisher eventPublisher) {
    this(new LicenseFeaturesLookup(licenseService), eventPublisher);
  }

  TrialPlayLimiter(Supplier<LicenseFeatures> licenseFeatures,
      ApplicationEventPublisher eventPublisher) {
    this.licenseFeatures = licenseFeatures;
    this.eventPublisher = eventPublisher;
  }

  @EventListener
  public void handleSongPlaybackStarted(SongPlaybackStartedEvent event) {
    int started = playsStarted.incrementAndGet();
    Integer max = maxPlaysPerRun();
    if (max != null && started > max) {
      // A song slipped in after the limit (e.g. the next one started before the UI exited).
      publishOnce(started - 1, max);
    }
  }

  @EventListener
  public void handleSongPlaybackFinished(SongPlaybackFinishedEvent event) {
    int finished = playsFinished.incrementAndGet();
    Integer max = maxPlaysPerRun();
    if (max != null && finished >= max) {
      publishOnce(finished, max);
    }
  }

  /** Songs that have started playing since the application started. */
  public int getPlaysThisRun() {
    return playsStarted.get();
  }

  private Integer maxPlaysPerRun() {
    LicenseFeatures features = licenseFeatures.get();
    return features != null ? features.maxPlaysPerRun() : null;
  }

  private void publishOnce(int plays, int max) {
    if (limitPublished.compareAndSet(false, true)) {
      log.warn("License play limit reached: {} of {} plays this run", plays, max);
      eventPublisher.publishEvent(new PlayLimitReachedEvent(plays, max));
    }
  }
}
