package com.djt.jukeanator_engine.domain.songplayer.service.utils;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import com.djt.jukeanator_engine.domain.songplayer.config.EqualizerPresets;
import com.djt.jukeanator_engine.domain.songplayer.config.EqualizerSettings;

class WinampIniFileTest {

  private static final EqualizerSettings SMILE = new EqualizerSettings(true,
      EqualizerPresets.SMILE_CURVE.preamp(), EqualizerPresets.SMILE_CURVE.bands());

  /** As written by Winamp 5.63, shortened; the skin name has a non-ASCII (windows-1252) byte. */
  private static final String INI_5_63 = "[Winamp]\r\nskin=Caf\u00e9\r\nautoload_eq=1\r\nuse_eq=0\r\n"
      + "eq_ws=0\r\neq_frequencies=1\r\npreamp=31\r\nreplaygain_preamp=0\r\n"
      + "eq_data=31,31,31,31,31,31,31,31,31,31\r\n[out_ds]\r\npreamp=7\r\n";

  @TempDir
  Path temp;
  private Path programDir;
  private Path appData;
  private Path localAppData;

  @BeforeEach
  void createFolders() throws IOException {
    programDir = Files.createDirectories(temp.resolve("Program Files").resolve("Winamp"));
    appData = Files.createDirectories(temp.resolve("AppData").resolve("Roaming"));
    localAppData = Files.createDirectories(temp.resolve("AppData").resolve("Local"));
  }

  // ── locate ──

  @Test
  void newerWinamp_usesTheFolderNamedInPathsIni() throws IOException {
    write(programDir.resolve("paths.ini"), "[Winamp]\r\ninidir={26}/Winamp\r\n");
    write(programDir.resolve("winamp.ini"), "[Winamp]\r\n");

    assertEquals(appData.resolve("Winamp").resolve("winamp.ini"), locate());
  }

  @Test
  void pathsIni_mayUseAnEnvironmentVariable() throws IOException {
    write(programDir.resolve("paths.ini"), "[Winamp]\r\ninidir=%APPDATA%/Winamp\r\n");

    assertEquals(appData.resolve("Winamp").resolve("winamp.ini"), locate());
  }

  @Test
  void olderWinamp_usesTheFileBesideTheProgram() throws IOException {
    write(programDir.resolve("winamp.ini"), "[Winamp]\r\n");
    write(appData.resolve("Winamp").resolve("winamp.ini"), "[Winamp]\r\n");

    assertEquals(programDir.resolve("winamp.ini"), locate());
  }

  @Test
  void olderWinamp_prefersTheVirtualStoreCopy() throws IOException {
    write(programDir.resolve("winamp.ini"), "[Winamp]\r\n");
    Path redirected = localAppData.resolve("VirtualStore")
        .resolve(programDir.getRoot().relativize(programDir).toString()).resolve("winamp.ini");
    write(redirected, "[Winamp]\r\n");

    assertEquals(redirected, locate());
  }

  @Test
  void withoutAnyFile_theOneBesideTheProgramIsNamed() {
    assertEquals(programDir.resolve("winamp.ini"), locate());
  }

  // ── scale ──

  @Test
  void convertsBetweenDbAndWinampsSliderScale() {
    assertEquals(0, WinampIniFile.toSlider(12));
    assertEquals(31, WinampIniFile.toSlider(0));
    assertEquals(63, WinampIniFile.toSlider(-12));
    assertEquals(0, WinampIniFile.toSlider(20));
    assertEquals(63, WinampIniFile.toSlider(-20));
    for (double db = -12; db <= 12; db += 0.5) {
      assertEquals(db, WinampIniFile.toDb(WinampIniFile.toSlider(db)));
    }
  }

  // ── read and write ──

  @Test
  void writesTheEqualizerAndLeavesEverythingElseAlone() throws IOException {
    Path ini = write(temp.resolve("winamp.ini"), INI_5_63);

    WinampIniFile.write(ini, SMILE);

    assertEquals("[Winamp]\r\nskin=Caf\u00e9\r\nautoload_eq=0\r\nuse_eq=1\r\neq_ws=0\r\n"
        + "eq_frequencies=0\r\npreamp=47\r\nreplaygain_preamp=0\r\n"
        + "eq_data=16,21,29,34,37,34,26,21,18,18\r\n[out_ds]\r\npreamp=7\r\n", text(ini));
    assertEquals(SMILE, WinampIniFile.read(ini).orElseThrow());
  }

  @Test
  void olderFile_getsMissingKeysButNoEqFrequencies() throws IOException {
    Path ini = write(temp.resolve("winamp.ini"), "[Winamp]\r\nvolume=128");

    WinampIniFile.write(ini, SMILE);

    assertFalse(text(ini).contains("eq_frequencies"), text(ini));
    assertTrue(text(ini).endsWith("\r\nvolume=128"), text(ini));
    assertEquals(SMILE, WinampIniFile.read(ini).orElseThrow());
  }

  @Test
  void utf16FileStaysUtf16() throws IOException {
    Path ini = temp.resolve("winamp.ini");
    Files.write(ini, ("\uFEFF" + INI_5_63).getBytes(StandardCharsets.UTF_16LE));

    WinampIniFile.write(ini, SMILE);

    String text = Files.readString(ini, StandardCharsets.UTF_16LE);
    assertTrue(text.startsWith("\uFEFF[Winamp]\r\nskin=Caf\u00e9\r\n"), text);
    assertEquals(SMILE, WinampIniFile.read(ini).orElseThrow());
  }

  @Test
  void turningItOff_keepsTheCurve() throws IOException {
    Path ini = write(temp.resolve("winamp.ini"), INI_5_63);
    WinampIniFile.write(ini, SMILE);
    String on = text(ini);

    WinampIniFile.write(ini, new EqualizerSettings(false, 0, EqualizerPresets.FLAT.bands()));

    assertEquals(on.replace("use_eq=1", "use_eq=0"), text(ini));
  }

  @Test
  void theOriginalIsBackedUpOnce() throws IOException {
    Path ini = write(temp.resolve("winamp.ini"), INI_5_63);
    WinampIniFile.write(ini, SMILE);
    WinampIniFile.write(ini, new EqualizerSettings(true, 0, EqualizerPresets.FLAT.bands()));

    assertArrayEquals(INI_5_63.getBytes(StandardCharsets.ISO_8859_1),
        Files.readAllBytes(temp.resolve("winamp.ini" + WinampIniFile.BACKUP_SUFFIX)));
  }

  @Test
  void aMissingFileIsNotCreated() throws IOException {
    Path ini = temp.resolve("winamp.ini");

    assertThrows(IOException.class, () -> WinampIniFile.write(ini, SMILE));
    assertFalse(Files.exists(ini));
    assertTrue(WinampIniFile.read(ini).isEmpty());
  }

  @Test
  void incompleteOrDamagedSettingsAreNotRead() throws IOException {
    for (String data : List.of("31,31", "a,b", "")) {
      Path ini = write(temp.resolve("winamp.ini"),
          "[Winamp]\r\nuse_eq=1\r\npreamp=31\r\neq_data=" + data + "\r\n");
      assertTrue(WinampIniFile.read(ini).isEmpty(), data);
    }
  }

  private Path locate() {
    Map<String, String> environment =
        Map.of("APPDATA", appData.toString(), "LOCALAPPDATA", localAppData.toString());
    return WinampIniFile.locate(programDir.resolve("winamp.exe"),
        folder -> folder == 26 ? appData.toString() : "unexpected-" + folder, environment::get);
  }

  private static Path write(Path file, String text) throws IOException {
    Files.createDirectories(file.getParent());
    return Files.write(file, text.getBytes(StandardCharsets.ISO_8859_1));
  }

  private static String text(Path file) throws IOException {
    return Files.readString(file, StandardCharsets.ISO_8859_1);
  }
}
