package com.djt.jukeanator_engine.config;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.yaml.snakeyaml.Yaml;

class WinampEqualizerImporterTest {

  private static final String CONFIG =
      "song-player:\n  player-type: winamp # comment\n  winamp-exe-path: C:\\Winamp\\winamp.exe\n";
  private static final String TUNED = "16,21,29,34,37,34,26,21,18,18";
  private static final String FLAT = "31,31,31,31,31,31,31,31,31,31";

  @TempDir
  Path temp;
  private Path config;
  private Path ini;

  @BeforeEach
  void createConfig() throws IOException {
    config = Files.writeString(temp.resolve("application.yml"), CONFIG);
    ini = temp.resolve("winamp.ini");
  }

  @Test
  void aTunedCurveIsKept() throws IOException {
    winamp(1, 47, TUNED);

    WinampEqualizerImporter.importIfNeeded(config, exePath -> {
      assertEquals("C:\\Winamp\\winamp.exe", exePath);
      return ini;
    });

    Map<String, Map<String, Object>> yaml = new Yaml().load(Files.readString(config));
    Map<String, Object> songPlayer = yaml.get("song-player");
    assertEquals(true, songPlayer.get("winamp-equalizer-enabled"));
    assertEquals(-6, songPlayer.get("winamp-equalizer-preamp"));
    assertEquals(List.of(6, 4, 1, -1, -2, -1, 2, 4, 5, 5),
        songPlayer.get("winamp-equalizer-bands"));
    assertEquals("winamp", songPlayer.get("player-type"));
  }

  @Test
  void aFlatCurveIsNotImported() throws IOException {
    winamp(1, 31, FLAT);
    assertUnchanged(CONFIG);
  }

  @Test
  void anEqualizerThatIsOffIsNotImported() throws IOException {
    winamp(0, 47, TUNED);
    assertUnchanged(CONFIG);
  }

  @Test
  void existingSettingsAreNotReplaced() throws IOException {
    winamp(1, 47, TUNED);
    String configured = CONFIG + "  winamp-equalizer-bands: [0, 0, 0, 0, 0, 0, 0, 0, 0, 0]\n";
    Files.writeString(config, configured);
    assertUnchanged(configured);
  }

  @Test
  void withoutWinampOrItsIniFile_nothingIsImported() throws IOException {
    assertUnchanged(CONFIG);
    WinampEqualizerImporter.importIfNeeded(config, exePath -> null);
    assertEquals(CONFIG, Files.readString(config));
  }

  private void winamp(int useEq, int preamp, String bands) throws IOException {
    Files.writeString(ini, "[Winamp]\r\nuse_eq=" + useEq + "\r\npreamp=" + preamp + "\r\neq_data="
        + bands + "\r\n");
  }

  private void assertUnchanged(String expected) throws IOException {
    WinampEqualizerImporter.importIfNeeded(config, exePath -> ini);
    assertEquals(expected, Files.readString(config));
  }
}
