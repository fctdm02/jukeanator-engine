package com.djt.jukeanator_engine.domain.songplayer.service.utils;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.IntFunction;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import com.djt.jukeanator_engine.domain.songplayer.config.EqualizerSettings;
import com.sun.jna.platform.win32.Shell32Util;

/**
 * Reads and writes the equalizer settings in Winamp's {@code winamp.ini}.
 *
 * <p>
 * The keys, all in the {@code [Winamp]} section, are the same in Winamp 5.05 and 5.63:
 * {@code use_eq}, {@code autoload_eq}, {@code preamp} and {@code eq_data}. What differs between
 * versions is where the file is (see {@link #locate}) and {@code eq_frequencies}, which older
 * versions do not have.
 *
 * <p>
 * Winamp stores a slider as 0 (+12 dB) to 63 (-12 dB), with 31 as its flat position. It reads the
 * file only when it starts and rewrites it when it exits.
 */
public final class WinampIniFile {

  static final int BAND_COUNT = 10;
  static final String BACKUP_SUFFIX = ".jukeanator.bak";

  private static final int MAX_SLIDER = 63;
  private static final double SLIDER_UNITS_PER_DB = 2.625;

  private static final String FILE_NAME = "winamp.ini";
  private static final String SECTION = "Winamp";
  private static final String USE_EQ = "use_eq";
  private static final String AUTOLOAD_EQ = "autoload_eq";
  private static final String PREAMP = "preamp";
  private static final String EQ_DATA = "eq_data";
  /** 0 = Winamp's own bands (70 Hz to 16 kHz), 1 = the ISO bands. */
  private static final String EQ_FREQUENCIES = "eq_frequencies";

  /** {@code {26}} in paths.ini is the Windows folder with that CSIDL number. */
  private static final Pattern FOLDER_NUMBER = Pattern.compile("\\{(\\d+)}");
  private static final Pattern ENVIRONMENT_VARIABLE = Pattern.compile("%([^%]+)%");

  private WinampIniFile() {
  }

  /**
   * The {@code winamp.ini} used by the given winamp.exe. Newer versions name its folder in a
   * {@code paths.ini} beside winamp.exe (normally {@code %APPDATA%\Winamp}); older and portable
   * ones keep it beside winamp.exe.
   *
   * @return the file, which may not exist (e.g. Winamp has never been started)
   */
  public static Path locate(File winampExe) {
    return locate(winampExe.toPath(), Shell32Util::getFolderPath, System::getenv);
  }

  static Path locate(Path winampExe, IntFunction<String> windowsFolder,
      Function<String, String> environment) {

    Path programDir = winampExe.toAbsolutePath().getParent();
    Optional<Path> configured = iniDir(programDir, windowsFolder, environment);
    if (configured.isPresent()) {
      return configured.get().resolve(FILE_NAME);
    }

    Path besideExe = programDir.resolve(FILE_NAME);
    List<Path> candidates = new ArrayList<>();
    // Windows redirects an old program's writes to Program Files into the VirtualStore.
    String localAppData = environment.apply("LOCALAPPDATA");
    if (localAppData != null && !localAppData.isBlank()) {
      candidates.add(Path.of(localAppData, "VirtualStore")
          .resolve(programDir.getRoot().relativize(programDir).toString()).resolve(FILE_NAME));
    }
    candidates.add(besideExe);
    String appData = environment.apply("APPDATA");
    if (appData != null && !appData.isBlank()) {
      candidates.add(Path.of(appData, "Winamp", FILE_NAME));
    }
    return candidates.stream().filter(Files::isRegularFile).findFirst().orElse(besideExe);
  }

  private static Optional<Path> iniDir(Path programDir, IntFunction<String> windowsFolder,
      Function<String, String> environment) {

    Path pathsIni = programDir.resolve("paths.ini");
    if (!Files.isRegularFile(pathsIni)) {
      return Optional.empty();
    }
    try {
      String iniDir = new Document(Files.readAllBytes(pathsIni)).get("inidir");
      if (iniDir == null || iniDir.isBlank()) {
        return Optional.empty();
      }
      String expanded = FOLDER_NUMBER.matcher(iniDir).replaceAll(match -> Matcher
          .quoteReplacement(windowsFolder.apply(Integer.parseInt(match.group(1)))));
      expanded = ENVIRONMENT_VARIABLE.matcher(expanded).replaceAll(match -> {
        String value = environment.apply(match.group(1));
        return Matcher.quoteReplacement(value != null ? value : match.group());
      });
      return Optional.of(programDir.resolve(expanded));
    } catch (IOException | InvalidPathException e) {
      return Optional.empty();
    }
  }

  /**
   * The equalizer settings in the given file, rounded to 0.5 dB (the Settings slider resolution).
   *
   * @return empty if the file does not exist or has no complete equalizer settings
   */
  public static Optional<EqualizerSettings> read(Path iniFile) throws IOException {

    if (!Files.isRegularFile(iniFile)) {
      return Optional.empty();
    }
    Document document = new Document(Files.readAllBytes(iniFile));
    String useEq = document.get(USE_EQ);
    String preamp = document.get(PREAMP);
    String bands = document.get(EQ_DATA);
    if (useEq == null || preamp == null || bands == null) {
      return Optional.empty();
    }
    try {
      List<Double> gains = Arrays.stream(bands.split(","))
          .map(value -> toDb(Integer.parseInt(value.trim()))).toList();
      if (gains.size() != BAND_COUNT) {
        return Optional.empty();
      }
      return Optional.of(new EqualizerSettings(Integer.parseInt(useEq) != 0,
          toDb(Integer.parseInt(preamp)), gains));
    } catch (NumberFormatException e) {
      return Optional.empty();
    }
  }

  /**
   * Sets the equalizer in the given file, leaving everything else in it as it is. The original is
   * kept once, as {@code winamp.ini.jukeanator.bak}. When the equalizer is off, only the on/off
   * setting is written, so the curve in the file is kept.
   *
   * @throws IOException if the file does not exist (it is Winamp's to create), is not a
   *         winamp.ini, or cannot be written
   */
  public static void write(Path iniFile, EqualizerSettings equalizer) throws IOException {

    byte[] original = Files.readAllBytes(iniFile);
    Document document = new Document(original);
    if (!document.hasSection()) {
      throw new IOException("There is no [" + SECTION + "] section in " + iniFile);
    }

    Map<String, String> values = new LinkedHashMap<>();
    values.put(USE_EQ, equalizer.enabled() ? "1" : "0");
    if (equalizer.enabled()) {
      if (equalizer.bands().size() != BAND_COUNT) {
        throw new IllegalArgumentException("Expected " + BAND_COUNT + " equalizer bands but got "
            + equalizer.bands().size());
      }
      // Otherwise a preset saved in Winamp for a song would replace the curve
      values.put(AUTOLOAD_EQ, "0");
      values.put(PREAMP, String.valueOf(toSlider(equalizer.preamp())));
      values.put(EQ_DATA, equalizer.bands().stream()
          .map(band -> String.valueOf(toSlider(band))).collect(Collectors.joining(",")));
      if (document.get(EQ_FREQUENCIES) != null) {
        values.put(EQ_FREQUENCIES, "0");
      }
    }
    values.forEach(document::set);

    byte[] updated = document.toBytes();
    if (Arrays.equals(original, updated)) {
      return;
    }
    Path backup = iniFile.resolveSibling(iniFile.getFileName() + BACKUP_SUFFIX);
    if (!Files.exists(backup)) {
      Files.write(backup, original);
    }
    Files.write(iniFile, updated);
  }

  /** Converts a gain in dB to Winamp's 0 (+12 dB) to 63 (-12 dB) scale; 0 dB is 31. */
  static int toSlider(double db) {
    return Math.clamp((int) Math.ceil(31 - db * SLIDER_UNITS_PER_DB), 0, MAX_SLIDER);
  }

  /** Converts a position on Winamp's scale to dB, to the nearest 0.5 dB. */
  static double toDb(int slider) {
    double db = (31.5 - Math.clamp(slider, 0, MAX_SLIDER)) / SLIDER_UNITS_PER_DB;
    return Math.round(db * 2) / 2.0;
  }

  /** The text of an ini file, edited by line so that everything not set stays as it was. */
  private static final class Document {

    private final Charset charset;
    private final List<String> lines; // each with its line ending
    private int sectionStart = -1; // the [Winamp] line
    private int sectionEnd; // exclusive

    Document(byte[] bytes) {
      boolean utf16 = bytes.length >= 2 && bytes[0] == (byte) 0xFF && bytes[1] == (byte) 0xFE;
      // ISO-8859-1 maps every byte to one character and back, whatever the real code page is
      charset = utf16 ? StandardCharsets.UTF_16LE : StandardCharsets.ISO_8859_1;
      lines = new ArrayList<>(Arrays.asList(new String(bytes, charset).split("(?<=\n)")));

      sectionEnd = lines.size();
      for (int i = 0; i < lines.size(); i++) {
        String line = lines.get(i).replace("\uFEFF", "").trim();
        if (!line.startsWith("[")) {
          continue;
        }
        if (sectionStart >= 0) {
          sectionEnd = i;
          break;
        }
        if (line.equalsIgnoreCase("[" + SECTION + "]")) {
          sectionStart = i;
        }
      }
    }

    boolean hasSection() {
      return sectionStart >= 0;
    }

    String get(String key) {
      int line = find(key);
      return line < 0 ? null : lines.get(line).substring(lines.get(line).indexOf('=') + 1).trim();
    }

    void set(String key, String value) {
      int line = find(key);
      if (line >= 0) {
        lines.set(line, key + "=" + value + lineEnding(lines.get(line)));
        return;
      }
      String header = lines.get(sectionStart);
      String ending = lineEnding(header);
      if (ending.isEmpty()) {
        ending = "\r\n";
        lines.set(sectionStart, header + ending);
      }
      lines.add(sectionStart + 1, key + "=" + value + ending);
      sectionEnd++;
    }

    private int find(String key) {
      if (hasSection()) {
        for (int i = sectionStart + 1; i < sectionEnd; i++) {
          int equals = lines.get(i).indexOf('=');
          if (equals > 0 && lines.get(i).substring(0, equals).trim().equalsIgnoreCase(key)) {
            return i;
          }
        }
      }
      return -1;
    }

    private static String lineEnding(String line) {
      return line.endsWith("\r\n") ? "\r\n" : line.endsWith("\n") ? "\n" : "";
    }

    byte[] toBytes() {
      return String.join("", lines).getBytes(charset);
    }
  }
}
