package com.djt.jukeanator_engine.ui.components;

/**
 * Decides, on a jukebox with one display, when a playing video covers the main screen: not while
 * someone is using it, and never over something the caller reports as blocking. All times are
 * milliseconds on one clock. Not thread safe.
 */
final class VideoCoverPolicy {

  static final long IDLE_MS = 30_000;

  private boolean videoPlaying;
  private boolean covering;
  private long lastActivity;

  VideoCoverPolicy(long now) {
    // A video that starts right after the application did may cover the screen at once.
    this.lastActivity = now - IDLE_MS;
  }

  /** Someone touched the main screen, or used a key, bill acceptor or card reader. */
  void activity(long now) {
    lastActivity = now;
  }

  void setVideoPlaying(boolean videoPlaying) {
    this.videoPlaying = videoPlaying;
    if (!videoPlaying) {
      covering = false;
    }
  }

  boolean isVideoPlaying() {
    return videoPlaying;
  }

  void showHome(long now) {
    covering = false;
    lastActivity = now;
  }

  void showVideo() {
    covering = videoPlaying;
  }

  /** @return whether the video covers the main screen now */
  boolean update(long now, boolean blocked) {

    if (!videoPlaying || blocked) {
      covering = false;
    } else if (now - lastActivity >= IDLE_MS) {
      covering = true;
    }
    return covering;
  }
}
