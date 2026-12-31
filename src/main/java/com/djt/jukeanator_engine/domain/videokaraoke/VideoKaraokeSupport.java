package com.djt.jukeanator_engine.domain.videokaraoke;

import static java.util.Objects.requireNonNull;
import com.djt.jukeanator_engine.config.AppProperties;
import com.djt.jukeanator_engine.domain.license.legacy.LicenseTier;
import com.djt.jukeanator_engine.domain.license.model.LicenseStatus;
import com.djt.jukeanator_engine.domain.songlibrary.config.SongLibraryProperties;
import java.util.function.Supplier;

/**
 * The one switch for videos and karaoke. While {@link #isEnabled()} is false, the two genre folders
 * are not scanned, listed, searched or played, and no window, cache or thread for them exists.
 */
public class VideoKaraokeSupport {

  private final AppProperties appProperties;
  private final SongLibraryProperties songLibraryProperties;
  private final Supplier<LicenseStatus> licenseStatus;

  // Set once the player exists. Not read from the settings: a player type changed there applies
  // after a restart, and VLC may have been replaced by Winamp because it could not be loaded.
  private volatile boolean videoPlayerRunning;

  public VideoKaraokeSupport(AppProperties appProperties,
      SongLibraryProperties songLibraryProperties, Supplier<LicenseStatus> licenseStatus) {
    this.appProperties = requireNonNull(appProperties, "appProperties cannot be null");
    this.songLibraryProperties =
        requireNonNull(songLibraryProperties, "songLibraryProperties cannot be null");
    this.licenseStatus = requireNonNull(licenseStatus, "licenseStatus cannot be null");
  }

  /** Whether the running player is {@code video-vlc}. */
  public void setVideoPlayerRunning(boolean videoPlayerRunning) {
    this.videoPlayerRunning = videoPlayerRunning;
  }

  public boolean isEnabled() {

    if (!videoPlayerRunning || appProperties.isMaster() || !songLibraryProperties.isUseGenre()) {
      return false;
    }
    LicenseStatus status = licenseStatus.get();
    return status != null && status.effectiveTier() == LicenseTier.NC;
  }
}
