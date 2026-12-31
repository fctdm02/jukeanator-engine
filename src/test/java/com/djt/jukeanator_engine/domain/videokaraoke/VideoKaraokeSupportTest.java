package com.djt.jukeanator_engine.domain.videokaraoke;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import com.djt.jukeanator_engine.config.AppProperties;
import com.djt.jukeanator_engine.domain.license.legacy.LicenseTier;
import com.djt.jukeanator_engine.domain.license.model.LicenseStatus;
import com.djt.jukeanator_engine.domain.songlibrary.config.SongLibraryProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class VideoKaraokeSupportTest {

  private final AppProperties app = new AppProperties();
  private final SongLibraryProperties library = new SongLibraryProperties();

  private VideoKaraokeSupport support(LicenseTier tier) {
    app.setMode(app.getMode() == null ? "standalone" : app.getMode());
    library.setUseGenre(true);
    LicenseStatus status = mock(LicenseStatus.class);
    when(status.effectiveTier()).thenReturn(tier);
    VideoKaraokeSupport support = new VideoKaraokeSupport(app, library, () -> status);
    support.setVideoPlayerRunning(true);
    return support;
  }

  @ParameterizedTest
  @EnumSource(LicenseTier.class)
  void onlyProfessional(LicenseTier tier) {
    assertThat(support(tier).isEnabled()).isEqualTo(tier == LicenseTier.NC);
  }

  @Test
  void needsTheVideoPlayer_genres_andALocationOfItsOwn() {

    VideoKaraokeSupport support = support(LicenseTier.NC);
    support.setVideoPlayerRunning(false);
    assertThat(support.isEnabled()).isFalse();
    support.setVideoPlayerRunning(true);
    library.setUseGenre(false);
    assertThat(support.isEnabled()).isFalse();
    library.setUseGenre(true);
    app.setMode("master");
    assertThat(support.isEnabled()).isFalse();
  }

  @Test
  void noLicenseService() {
    library.setUseGenre(true);
    app.setMode("standalone");
    VideoKaraokeSupport support = new VideoKaraokeSupport(app, library, () -> null);
    support.setVideoPlayerRunning(true);
    assertThat(support.isEnabled()).isFalse();
  }
}
