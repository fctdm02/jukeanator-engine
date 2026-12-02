package com.djt.jukeanator_engine.config;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.env.Environment;

/**
 * Applies targeted, in-place edits to the external {@code config/application.yml} that
 * {@link ExternalConfigInitializer} seeded (or that a {@code --app.config-dir} override points
 * at), so a setting the app discovers at runtime survives restarts.
 *
 * <p>
 * Edits are line-based rather than a parse/re-serialize round trip, so the user's comments,
 * ordering and formatting elsewhere in the file are left untouched.
 */
public final class ExternalConfigUpdater {

  private static final Logger LOG = LoggerFactory.getLogger(ExternalConfigUpdater.class);

  private static final String CONFIG_FILE_NAME = "application.yml";
  private static final String ADDITIONAL_LOCATION_PROPERTY = "spring.config.additional-location";
  private static final String FILE_PREFIX = "file:";

  private static final String SONG_PLAYER_KEY = "song-player";
  private static final String PLAYER_TYPE_KEY = "player-type";
  private static final String WINAMP_EXE_PATH_KEY = "winamp-exe-path";
  private static final String WINAMP_PLAYER_TYPE = "winamp";

  private static final String DEFAULT_CHILD_INDENT = "  ";

  private static final Pattern SONG_PLAYER_LINE =
      Pattern.compile("^" + SONG_PLAYER_KEY + ":[ \\t]*(#.*)?$");

  // Group 1: indentation, group 2: trailing " # comment" (if any) so it can be preserved.
  private static final Pattern PLAYER_TYPE_LINE =
      Pattern.compile("^([ \\t]+)" + PLAYER_TYPE_KEY + ":[^#]*?([ \\t]+#.*)?$");

  private static final Pattern WINAMP_EXE_PATH_LINE =
      Pattern.compile("^([ \\t]+)" + WINAMP_EXE_PATH_KEY + ":.*$");

  private static final Pattern CHILD_KEY_LINE = Pattern.compile("^([ \\t]+)[^\\s#][^:]*:.*$");

  private ExternalConfigUpdater() {
  }

  /**
   * Resolves the external {@code application.yml} the app was started with, from the
   * {@code spring.config.additional-location} that {@code JukeANatorBackendApplication.main} sets
   * to the (WAR-relative or {@code --app.config-dir}) config directory.
   *
   * @return the config file, or {@code null} if no external config location is set
   */
  public static Path resolveExternalConfigFile(Environment environment) {

    String location = environment.getProperty(ADDITIONAL_LOCATION_PROPERTY);
    if (location == null || location.isBlank()) {
      return null;
    }
    // Only a single location is ever set by main(), but tolerate a comma-separated list.
    String first = location.split(",")[0].trim();
    if (first.startsWith(FILE_PREFIX)) {
      first = first.substring(FILE_PREFIX.length());
    }
    if (first.isEmpty()) {
      return null;
    }
    return Paths.get(first).resolve(CONFIG_FILE_NAME);
  }

  /**
   * Rewrites {@code song-player.player-type} to {@code winamp} and
   * {@code song-player.winamp-exe-path} to {@code winampExePath} in the given config file. Failure
   * is logged rather than thrown, since the caller has already switched to Winamp in memory.
   */
  public static void persistWinampFallback(Path configFile, String winampExePath) {

    if (configFile == null) {
      LOG.warn("No external config file is known; the Winamp fallback (winamp-exe-path {}) "
          + "will not be persisted and VLC will be retried on the next startup", winampExePath);
      return;
    }
    try {
      String yaml = Files.exists(configFile)
          ? Files.readString(configFile, StandardCharsets.UTF_8)
          : "";
      Files.writeString(configFile, setSongPlayerWinamp(yaml, winampExePath),
          StandardCharsets.UTF_8);
      LOG.info("Updated {} with song-player.player-type: winamp and winamp-exe-path: {}",
          configFile, winampExePath);
    } catch (IOException e) {
      LOG.warn("Unable to persist the Winamp fallback to {}; VLC will be retried on the next "
          + "startup", configFile, e);
    }
  }

  /**
   * Returns {@code yaml} with {@code song-player.player-type} set to {@code winamp} and
   * {@code song-player.winamp-exe-path} set to {@code winampExePath}, inserting either key (or the
   * whole {@code song-player} block) if it is missing. A trailing comment on the
   * {@code player-type} line is preserved.
   */
  static String setSongPlayerWinamp(String yaml, String winampExePath) {

    String lineSeparator = yaml.contains("\r\n") ? "\r\n" : "\n";
    String exePathValue = ExternalConfigInitializer.toYamlScalar(winampExePath);

    List<String> lines = new ArrayList<>(Arrays.asList(yaml.split("\\R", -1)));

    int blockStart = -1;
    for (int i = 0; i < lines.size(); i++) {
      if (SONG_PLAYER_LINE.matcher(lines.get(i)).matches()) {
        blockStart = i;
        break;
      }
    }

    if (blockStart < 0) {
      StringBuilder sb = new StringBuilder(yaml);
      if (!yaml.isEmpty() && !yaml.endsWith("\n")) {
        sb.append(lineSeparator);
      }
      sb.append(SONG_PLAYER_KEY).append(':').append(lineSeparator);
      sb.append(DEFAULT_CHILD_INDENT).append(PLAYER_TYPE_KEY).append(": ")
          .append(WINAMP_PLAYER_TYPE).append(lineSeparator);
      sb.append(DEFAULT_CHILD_INDENT).append(WINAMP_EXE_PATH_KEY).append(": ")
          .append(exePathValue).append(lineSeparator);
      return sb.toString();
    }

    // The block runs until the next top-level (non-indented, non-blank, non-comment) line.
    int blockEnd = lines.size();
    for (int i = blockStart + 1; i < lines.size(); i++) {
      String line = lines.get(i);
      if (!line.isBlank() && !Character.isWhitespace(line.charAt(0))
          && !line.startsWith("#")) {
        blockEnd = i;
        break;
      }
    }

    String childIndent = null;
    int playerTypeIndex = -1;
    boolean exePathSet = false;
    for (int i = blockStart + 1; i < blockEnd; i++) {
      String line = lines.get(i);

      Matcher childKey = CHILD_KEY_LINE.matcher(line);
      if (childIndent == null && childKey.matches()) {
        childIndent = childKey.group(1);
      }

      Matcher playerType = PLAYER_TYPE_LINE.matcher(line);
      if (playerTypeIndex < 0 && playerType.matches()) {
        String comment = playerType.group(2) != null ? playerType.group(2) : "";
        lines.set(i, playerType.group(1) + PLAYER_TYPE_KEY + ": " + WINAMP_PLAYER_TYPE + comment);
        playerTypeIndex = i;
        continue;
      }

      Matcher exePath = WINAMP_EXE_PATH_LINE.matcher(line);
      if (!exePathSet && exePath.matches()) {
        lines.set(i, exePath.group(1) + WINAMP_EXE_PATH_KEY + ": " + exePathValue);
        exePathSet = true;
      }
    }

    String indent = childIndent != null ? childIndent : DEFAULT_CHILD_INDENT;
    if (playerTypeIndex < 0) {
      playerTypeIndex = blockStart + 1;
      lines.add(playerTypeIndex, indent + PLAYER_TYPE_KEY + ": " + WINAMP_PLAYER_TYPE);
    }
    if (!exePathSet) {
      // Keep winamp-exe-path next to player-type, mirroring the bundled application.yml.
      lines.add(playerTypeIndex + 1, indent + WINAMP_EXE_PATH_KEY + ": " + exePathValue);
    }

    return String.join(lineSeparator, lines);
  }

  /**
   * Sets {@code section.key: value} for every entry of {@code values} in the given config file
   * (a null or blank value is written as {@code ~}). Failure is logged rather than thrown, since
   * the caller has already applied the values in memory.
   *
   * @return true if the file was written
   */
  public static boolean persistSectionValues(Path configFile, String section,
      Map<String, String> values) {

    if (configFile == null) {
      LOG.warn("No external config file is known; {} {} will not be persisted", section,
          values.keySet());
      return false;
    }
    try {
      String yaml = Files.exists(configFile)
          ? Files.readString(configFile, StandardCharsets.UTF_8)
          : "";
      Files.writeString(configFile, setSectionValues(yaml, section, values),
          StandardCharsets.UTF_8);
      LOG.info("Updated {} with {} {}", configFile, section, values.keySet());
      return true;
    } catch (IOException e) {
      LOG.warn("Unable to persist {} {} to {}", section, values.keySet(), configFile, e);
      return false;
    }
  }

  /**
   * Returns {@code yaml} with each {@code section.key} set to its value, replacing existing lines
   * (keeping any trailing {@code # comment}) and inserting missing keys, or the whole section, as
   * needed. Only direct children of a top-level {@code section} are supported.
   */
  static String setSectionValues(String yaml, String section, Map<String, String> values) {

    String lineSeparator = yaml.contains("\r\n") ? "\r\n" : "\n";
    Pattern sectionLine = Pattern.compile("^" + Pattern.quote(section) + ":[ \\t]*(#.*)?$");
    List<String> lines = new ArrayList<>(Arrays.asList(yaml.split("\\R", -1)));

    int blockStart = -1;
    for (int i = 0; i < lines.size(); i++) {
      if (sectionLine.matcher(lines.get(i)).matches()) {
        blockStart = i;
        break;
      }
    }

    if (blockStart < 0) {
      StringBuilder sb = new StringBuilder(yaml);
      if (!yaml.isEmpty() && !yaml.endsWith("\n")) {
        sb.append(lineSeparator);
      }
      sb.append(section).append(':').append(lineSeparator);
      values.forEach((key, value) -> sb.append(DEFAULT_CHILD_INDENT).append(key).append(": ")
          .append(yamlValue(value)).append(lineSeparator));
      return sb.toString();
    }

    int blockEnd = lines.size();
    for (int i = blockStart + 1; i < lines.size(); i++) {
      String line = lines.get(i);
      if (!line.isBlank() && !Character.isWhitespace(line.charAt(0))
          && !line.startsWith("#")) {
        blockEnd = i;
        break;
      }
    }

    String childIndent = null;
    Map<String, Boolean> done = new LinkedHashMap<>();
    for (int i = blockStart + 1; i < blockEnd; i++) {
      String line = lines.get(i);
      Matcher childKey = CHILD_KEY_LINE.matcher(line);
      if (childIndent == null && childKey.matches()) {
        childIndent = childKey.group(1);
      }
      for (Map.Entry<String, String> entry : values.entrySet()) {
        if (done.containsKey(entry.getKey())) {
          continue;
        }
        Matcher m = Pattern.compile("^([ \\t]+)" + Pattern.quote(entry.getKey())
            + ":(?:'[^']*(?:''[^']*)*'|[^#])*?([ \\t]+#.*)?$").matcher(line);
        if (m.matches() && (childIndent == null || m.group(1).equals(childIndent))) {
          String comment = m.group(2) != null ? m.group(2) : "";
          lines.set(i, m.group(1) + entry.getKey() + ": " + yamlValue(entry.getValue())
              + comment);
          done.put(entry.getKey(), Boolean.TRUE);
          break;
        }
      }
    }

    String indent = childIndent != null ? childIndent : DEFAULT_CHILD_INDENT;
    int insertAt = blockStart + 1;
    for (Map.Entry<String, String> entry : values.entrySet()) {
      if (!done.containsKey(entry.getKey())) {
        lines.add(insertAt++, indent + entry.getKey() + ": " + yamlValue(entry.getValue()));
      }
    }
    return String.join(lineSeparator, lines);
  }

  private static String yamlValue(String value) {
    return value == null || value.isBlank() ? "~" : ExternalConfigInitializer.toYamlScalar(value);
  }

  // ─────────────────────────────────────────────────────────────────────────
  // Dotted-path edits (used by the JFC/Swing Settings screen)
  // ─────────────────────────────────────────────────────────────────────────

  // Plain (unquoted) YAML scalars that would be read back as something other than a string.
  private static final Pattern YAML_RESERVED_WORD = Pattern.compile(
      "(?i)y|n|yes|no|on|off|true|false|null|~");
  private static final Pattern PLAIN_SAFE_STRING = Pattern.compile("\\.?[A-Za-z][A-Za-z0-9._-]*");
  private static final Pattern LIST_ITEM_LINE = Pattern.compile("^[ \\t]*-([ \\t].*)?$");

  /**
   * Sets each dotted {@code path} (e.g. {@code song-queue.minimum-minutes-between-song-plays} or
   * {@code song-library.discogs.consumer-key}) to its value in the given config file, in a single
   * write. Booleans and numbers are written unquoted, strings as YAML scalars, and a
   * {@link Collection} as a block list replacing any existing list items. A trailing
   * {@code # comment} on a replaced scalar line is kept; missing keys or sections are inserted.
   *
   * @throws IOException if the file cannot be read or written
   */
  public static void persistValues(Path configFile, Map<String, ?> values) throws IOException {

    if (configFile == null) {
      throw new IOException("No external config file is known");
    }
    String yaml = Files.exists(configFile)
        ? Files.readString(configFile, StandardCharsets.UTF_8)
        : "";
    Files.writeString(configFile, setValues(yaml, values), StandardCharsets.UTF_8);
    LOG.info("Updated {} with {}", configFile, values.keySet());
  }

  /** Returns {@code yaml} with every dotted path in {@code values} set; see {@link #persistValues}. */
  static String setValues(String yaml, Map<String, ?> values) {

    String lineSeparator = yaml.contains("\r\n") ? "\r\n" : "\n";
    List<String> lines = new ArrayList<>(Arrays.asList(yaml.split("\\R", -1)));
    for (Map.Entry<String, ?> entry : values.entrySet()) {
      setValue(lines, entry.getKey().split("\\."), entry.getValue());
    }
    return String.join(lineSeparator, lines);
  }

  private static void setValue(List<String> lines, String[] parts, Object value) {

    int rangeStart = 0;
    int rangeEnd = lines.size();
    String parentIndent = null; // null = document level

    for (int depth = 0; depth < parts.length; depth++) {
      String key = parts[depth];
      String childIndent = parentIndent == null ? "" : childIndent(lines, rangeStart, rangeEnd,
          parentIndent);
      int keyLine = findKeyLine(lines, rangeStart, rangeEnd, childIndent, key);

      if (keyLine < 0) {
        insertMissing(lines, rangeStart, rangeEnd, childIndent, parts, depth, value);
        return;
      }

      if (depth == parts.length - 1) {
        replaceValue(lines, keyLine, childIndent, key, value);
        return;
      }

      parentIndent = childIndent;
      rangeStart = keyLine + 1;
      rangeEnd = blockEnd(lines, keyLine, childIndent.length());
    }
  }

  /** The indentation of the first key inside a block, or the parent's plus two spaces. */
  private static String childIndent(List<String> lines, int start, int end, String parentIndent) {

    for (int i = start; i < end; i++) {
      String line = lines.get(i);
      if (isBlankOrComment(line)) {
        continue;
      }
      Matcher m = CHILD_KEY_LINE.matcher(line);
      if (m.matches() && m.group(1).length() > parentIndent.length()) {
        return m.group(1);
      }
    }
    return parentIndent + DEFAULT_CHILD_INDENT;
  }

  private static int findKeyLine(List<String> lines, int start, int end, String indent,
      String key) {

    Pattern keyLine = Pattern.compile("^" + Pattern.quote(indent) + Pattern.quote(key) + ":.*$");
    for (int i = start; i < end; i++) {
      if (keyLine.matcher(lines.get(i)).matches()) {
        return i;
      }
    }
    return -1;
  }

  /** The first line after {@code keyLine} that is not nested beneath it (or the end of the file). */
  private static int blockEnd(List<String> lines, int keyLine, int keyIndentLength) {

    for (int i = keyLine + 1; i < lines.size(); i++) {
      String line = lines.get(i);
      if (isBlankOrComment(line)) {
        continue;
      }
      if (leadingWhitespace(line) <= keyIndentLength && !LIST_ITEM_LINE.matcher(line).matches()) {
        return i;
      }
      // A list item at the key's own indentation still belongs to it (YAML allows "- x" there).
      if (leadingWhitespace(line) < keyIndentLength) {
        return i;
      }
    }
    return lines.size();
  }

  private static void replaceValue(List<String> lines, int keyLine, String indent, String key,
      Object value) {

    int end = blockEnd(lines, keyLine, indent.length());
    // Drop trailing blank/comment lines from the removable range so they stay where they are.
    int lastContent = keyLine;
    for (int i = keyLine + 1; i < end; i++) {
      if (!isBlankOrComment(lines.get(i))) {
        lastContent = i;
      }
    }

    if (value instanceof Collection<?> items) {
      for (int i = lastContent; i > keyLine; i--) {
        lines.remove(i);
      }
      lines.set(keyLine, indent + key + ":");
      int at = keyLine + 1;
      for (Object item : items) {
        lines.add(at++, indent + DEFAULT_CHILD_INDENT + "- " + formatScalar(item));
      }
      return;
    }

    // Scalar: replace the value, keeping any trailing comment, and drop any old nested content.
    Matcher m = Pattern.compile("^([ \\t]*)" + Pattern.quote(key)
        + ":(?:'[^']*(?:''[^']*)*'|\"[^\"]*\"|[^#])*?([ \\t]+#.*)?$").matcher(lines.get(keyLine));
    String comment = m.matches() && m.group(2) != null ? m.group(2) : "";
    for (int i = lastContent; i > keyLine; i--) {
      lines.remove(i);
    }
    lines.set(keyLine, indent + key + ": " + formatScalar(value) + comment);
  }

  private static void insertMissing(List<String> lines, int start, int end, String indent,
      String[] parts, int depth, Object value) {

    // Insert after the block's last content line (or at the end of the document).
    int at = start;
    for (int i = start; i < end; i++) {
      if (!lines.get(i).isBlank()) {
        at = i + 1;
      }
    }
    if (indent.isEmpty() && at == lines.size()) {
      // Top-level append: keep a trailing empty element (the file's final newline) last.
      at = lines.size();
      while (at > 0 && lines.get(at - 1).isEmpty()) {
        at--;
      }
    }

    List<String> added = new ArrayList<>();
    String currentIndent = indent;
    for (int d = depth; d < parts.length - 1; d++) {
      added.add(currentIndent + parts[d] + ":");
      currentIndent += DEFAULT_CHILD_INDENT;
    }
    String leaf = parts[parts.length - 1];
    if (value instanceof Collection<?> items) {
      added.add(currentIndent + leaf + ":");
      for (Object item : items) {
        added.add(currentIndent + DEFAULT_CHILD_INDENT + "- " + formatScalar(item));
      }
    } else {
      added.add(currentIndent + leaf + ": " + formatScalar(value));
    }
    lines.addAll(at, added);
    if (at == lines.size() - added.size() && (lines.isEmpty() || !lines.getLast().isEmpty())) {
      lines.add("");
    }
  }

  /** Formats a single value as a YAML scalar; see {@link #persistValues}. */
  static String formatScalar(Object value) {

    if (value == null) {
      return "~";
    }
    if (value instanceof Boolean || value instanceof Integer || value instanceof Long) {
      return value.toString();
    }
    if (value instanceof BigDecimal decimal) {
      return decimal.stripTrailingZeros().toPlainString();
    }
    if (value instanceof Double || value instanceof Float) {
      double d = ((Number) value).doubleValue();
      return d == Math.rint(d) && !Double.isInfinite(d)
          ? Long.toString((long) d)
          : BigDecimal.valueOf(d).stripTrailingZeros().toPlainString();
    }
    String text = value.toString();
    if (text.isBlank()) {
      return "~";
    }
    if (PLAIN_SAFE_STRING.matcher(text).matches()
        && !YAML_RESERVED_WORD.matcher(text).matches()) {
      return text;
    }
    return ExternalConfigInitializer.toYamlScalar(text);
  }

  private static boolean isBlankOrComment(String line) {
    String trimmed = line.trim();
    return trimmed.isEmpty() || trimmed.startsWith("#");
  }

  private static int leadingWhitespace(String line) {
    int i = 0;
    while (i < line.length() && (line.charAt(i) == ' ' || line.charAt(i) == '\t')) {
      i++;
    }
    return i;
  }
}
