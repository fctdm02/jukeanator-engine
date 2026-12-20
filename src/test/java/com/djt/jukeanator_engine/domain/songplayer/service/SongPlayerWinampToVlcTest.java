package com.djt.jukeanator_engine.domain.songplayer.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import com.djt.jukeanator_engine.domain.common.utils.OperatingSystemDetector.OSType;
import com.djt.jukeanator_engine.domain.songplayer.config.SongPlayerProperties;

/**
 * Winamp is Windows-only: off Windows, {@code player-type: winamp} is switched to {@code vlc} at
 * startup, in memory (so the Settings screen shows VLC) and in the external config.
 */
class SongPlayerWinampToVlcTest {

  private static final String CONFIG = """
      song-player:
        player-type: winamp   # vlc or video-vlc (all operating systems) | winamp (windows only)
        player-volume: 100
      """;

  @TempDir
  Path configDir;

  @Test
  void onLinux_winampIsSwitchedToVlc_andSaved() throws Exception {

    Path config = writeConfig();
    SongPlayerProperties properties = properties("winamp");

    SongPlayerServiceImpl.switchWinampToVlcOffWindows(properties, config, OSType.LINUX);

    assertEquals("vlc", properties.getPlayerType());
    String yaml = Files.readString(config, StandardCharsets.UTF_8);
    assertTrue(yaml.contains("player-type: vlc"), yaml);
    assertFalse(yaml.contains("player-type: winamp"), yaml);
    assertTrue(yaml.contains("player-volume: 100"), "the rest of the section is kept: " + yaml);
  }

  @Test
  void onWindows_winampIsKept() throws Exception {

    Path config = writeConfig();
    SongPlayerProperties properties = properties("winamp");

    SongPlayerServiceImpl.switchWinampToVlcOffWindows(properties, config, OSType.WINDOWS);

    assertEquals("winamp", properties.getPlayerType());
    assertEquals(CONFIG, Files.readString(config, StandardCharsets.UTF_8));
  }

  @Test
  void onLinux_aVlcPlayerTypeIsLeftAlone() throws Exception {

    Path config = writeConfig();
    SongPlayerProperties properties = properties("video-vlc");

    SongPlayerServiceImpl.switchWinampToVlcOffWindows(properties, config, OSType.LINUX);

    assertEquals("video-vlc", properties.getPlayerType());
    assertEquals(CONFIG, Files.readString(config, StandardCharsets.UTF_8));
  }

  @Test
  void withoutAnExternalConfigFile_vlcIsStillUsedForThisRun() {

    SongPlayerProperties properties = properties("winamp");

    SongPlayerServiceImpl.switchWinampToVlcOffWindows(properties, null, OSType.LINUX);

    assertEquals("vlc", properties.getPlayerType());
  }

  private Path writeConfig() throws Exception {
    Path config = configDir.resolve("application.yml");
    Files.writeString(config, CONFIG, StandardCharsets.UTF_8);
    return config;
  }

  private static SongPlayerProperties properties(String playerType) {
    SongPlayerProperties properties = new SongPlayerProperties();
    properties.setPlayerType(playerType);
    return properties;
  }
}
