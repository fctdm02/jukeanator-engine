package com.djt.jukeanator_engine.domain.license.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;

import com.djt.jukeanator_engine.domain.license.event.PlayLimitReachedEvent;
import com.djt.jukeanator_engine.domain.license.model.LicenseFeatures;
import com.djt.jukeanator_engine.domain.songplayer.event.SongPlaybackFinishedEvent;
import com.djt.jukeanator_engine.domain.songplayer.event.SongPlaybackStartedEvent;

class TrialPlayLimiterTest {

  private final List<Object> published = new ArrayList<>();
  private final ApplicationEventPublisher publisher = published::add;

  private static LicenseFeatures withPlayLimit(Integer maxPlays) {
    return new LicenseFeatures(null, null, maxPlays, null, false, false, false, false);
  }

  private static void play(TrialPlayLimiter limiter) {
    limiter.handleSongPlaybackStarted(new SongPlaybackStartedEvent(null));
    limiter.handleSongPlaybackFinished(new SongPlaybackFinishedEvent(null));
  }

  @Test
  void publishesOnceWhenTheLastAllowedSongFinishes() {
    TrialPlayLimiter limiter = new TrialPlayLimiter(() -> withPlayLimit(3), publisher);

    play(limiter);
    play(limiter);
    limiter.handleSongPlaybackStarted(new SongPlaybackStartedEvent(null));
    assertTrue(published.isEmpty(), "the third song may still play");

    limiter.handleSongPlaybackFinished(new SongPlaybackFinishedEvent(null));
    assertEquals(1, published.size());
    PlayLimitReachedEvent event = (PlayLimitReachedEvent) published.getFirst();
    assertEquals(3, event.playsThisRun());
    assertEquals(3, event.maxPlaysPerRun());

    // A song that slips in afterwards does not publish again
    play(limiter);
    assertEquals(1, published.size());
  }

  @Test
  void neverPublishesWithoutAPlayLimit() {
    TrialPlayLimiter limiter = new TrialPlayLimiter(() -> LicenseFeatures.UNLIMITED, publisher);
    for (int i = 0; i < 500; i++) {
      play(limiter);
    }
    assertTrue(published.isEmpty());
    assertEquals(500, limiter.getPlaysThisRun());
  }

  @Test
  void freeTrialAllows200Plays() {
    TrialPlayLimiter limiter = new TrialPlayLimiter(() -> LicenseFeatures.FREE_TRIAL, publisher);
    for (int i = 0; i < 199; i++) {
      play(limiter);
    }
    assertTrue(published.isEmpty());
    play(limiter);
    assertEquals(1, published.size());
  }
}
