package com.djt.jukeanator_engine.config;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Properties;

/**
 * The application's build date, for display: on the Swing UI's License panel and the Web UI's
 * Admin screen, and for telling two running instances apart while troubleshooting. Taken from
 * {@code META-INF/build-info.properties} ({@code build.time}, written by the
 * {@code spring-boot-maven-plugin} {@code build-info} goal, which only runs as part of a full
 * package build); when that is missing or stale (e.g. running from the IDE without a full Maven
 * build), the last-modified time of the running jar or of this class file is used instead -- so an
 * IDE recompile that never re-ran {@code build-info} still moves this forward.
 */
public final class BuildInfo {

  private static final DateTimeFormatter DISPLAY =
      DateTimeFormatter.ofPattern("MMM d, yyyy h:mm a", Locale.US);

  private static volatile String cached;

  private BuildInfo() {
  }

  /** The build date formatted for display, or {@code "unknown"}. */
  public static String buildDate() {
    String value = cached;
    if (value == null) {
      Instant fromProperties = fromBuildInfo();
      Instant fromClass = fromCodeLocation();
      // Whichever is more recent: an IDE recompile (fromClass) after the last full package build
      // (fromProperties) should win, so a stale build-info.properties never hides a fresh rebuild.
      Instant instant = fromProperties == null ? fromClass
          : fromClass == null ? fromProperties
              : fromProperties.isAfter(fromClass) ? fromProperties : fromClass;
      value = instant == null ? "unknown" : DISPLAY.withZone(ZoneId.systemDefault()).format(instant);
      cached = value;
    }
    return value;
  }

  private static Instant fromBuildInfo() {
    try (InputStream in =
        BuildInfo.class.getClassLoader().getResourceAsStream("META-INF/build-info.properties")) {
      if (in == null) {
        return null;
      }
      Properties props = new Properties();
      props.load(in);
      String time = props.getProperty("build.time");
      return time == null || time.isBlank() ? null : Instant.parse(time.trim());
    } catch (Exception e) {
      return null;
    }
  }

  private static Instant fromCodeLocation() {
    try {
      var source = BuildInfo.class.getProtectionDomain().getCodeSource();
      if (source != null && source.getLocation() != null
          && "file".equals(source.getLocation().getProtocol())) {
        Path path = Path.of(source.getLocation().toURI());
        if (Files.isDirectory(path)) {
          // Exploded classes (IDE): use this class file's compile time.
          path = path.resolve(BuildInfo.class.getName().replace('.', '/') + ".class");
        }
        if (Files.isRegularFile(path)) {
          return Files.getLastModifiedTime(path).toInstant();
        }
      }
    } catch (Exception e) {
      // Unknown.
    }
    return null;
  }
}
