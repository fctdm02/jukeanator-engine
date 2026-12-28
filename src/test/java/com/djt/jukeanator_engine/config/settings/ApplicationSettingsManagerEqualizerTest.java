package com.djt.jukeanator_engine.config.settings;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.mock.env.MockEnvironment;
import org.yaml.snakeyaml.Yaml;
import com.djt.jukeanator_engine.config.AppProperties;
import com.djt.jukeanator_engine.domain.backgroundmusic.config.BackgroundMusicProperties;
import com.djt.jukeanator_engine.domain.songlibrary.config.SongLibraryProperties;
import com.djt.jukeanator_engine.domain.songplayer.config.SongPlayerProperties;
import com.djt.jukeanator_engine.domain.songqueue.config.SongQueueProperties;
import com.djt.jukeanator_engine.ui.config.JukeANatorUserInterfaceProperties;

/** The preamp and bands are one value on the Settings screen but two in application.yml. */
class ApplicationSettingsManagerEqualizerTest {

  private static final List<BigDecimal> VALUE =
      Stream.of(-5, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10).map(BigDecimal::valueOf).toList();

  @TempDir
  Path configDir;
  private final SongPlayerProperties player = new SongPlayerProperties();

  @Test
  void vlcPreampAndBandsAreSavedSeparately() throws Exception {
    save(ApplicationSettingsCatalog.EQUALIZER_BANDS, "equalizer");
    assertEquals(-5.0, player.getEqualizerPreamp());
    assertEquals(10, player.getEqualizerBands().size());
  }

  @Test
  void winampPreampAndBandsAreSavedSeparately() throws Exception {
    save(ApplicationSettingsCatalog.WINAMP_EQUALIZER_BANDS, "winamp-equalizer");
    assertEquals(-5.0, player.getWinampEqualizerPreamp());
    assertEquals(10, player.getWinampEqualizerBands().size());
  }

  private void save(String path, String keyPrefix) throws Exception {

    Path config = Files.writeString(configDir.resolve("application.yml"), "song-player:\n  "
        + keyPrefix + "-preamp: 0.0 # preamp\n  " + keyPrefix
        + "-bands: [0, 0, 0, 0, 0, 0, 0, 0, 0, 0] # bands\n  player-type: vlc\n");
    ApplicationSettingsManager manager = new ApplicationSettingsManager(
        new MockEnvironment().withProperty("spring.config.additional-location",
            "file:" + configDir + "/"),
        mock(ApplicationEventPublisher.class), new SongLibraryProperties(),
        new SongQueueProperties(), new BackgroundMusicProperties(), player,
        new JukeANatorUserInterfaceProperties(), new AppProperties());

    manager.save(Map.of(path, VALUE));

    Map<String, Map<String, Object>> yaml = new Yaml().load(Files.readString(config));
    assertEquals(-5, yaml.get("song-player").get(keyPrefix + "-preamp"));
    assertEquals(List.of(1, 2, 3, 4, 5, 6, 7, 8, 9, 10),
        yaml.get("song-player").get(keyPrefix + "-bands"));
    assertEquals("vlc", yaml.get("song-player").get("player-type"));
  }
}
