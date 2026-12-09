package com.djt.jukeanator_engine.domain.autoupdate;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileTime;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Downloads a newer published build of the application into the {@code updates} folder next to
 * the running WAR. The launch script ({@code GO.CMD} / {@code go.sh}) installs it at the next start:
 * it moves the current WAR to {@code archive/<war>.YYYYMMDD} and copies the update over it.
 *
 * <p>The published build is "newer" when its SHA-256 differs from the running WAR's. The
 * {@code updates} folder holds at most one file: the build waiting to be installed, under the
 * running WAR's file name, with its last-modified time set to when the server published it (the
 * launch script uses that date for the archive name of this build when it is replaced later).
 */
public class AutoUpdater {

  private static final Logger log = LoggerFactory.getLogger(AutoUpdater.class);

  static final String UPDATES_DIR = "updates";

  public enum Result {
    /** The running WAR is the published build; any waiting update was removed. */
    UP_TO_DATE,
    /** The published build was downloaded into {@code updates}. */
    DOWNLOADED,
    /** The published build was already waiting in {@code updates}. */
    ALREADY_DOWNLOADED,
    /** The server publishes no checksum; nothing was done. */
    NO_CHECKSUM,
    /** The download did not match the published checksum and was discarded. */
    CHECKSUM_MISMATCH
  }

  private final Path runningWar;
  private final UpdateSource source;

  public AutoUpdater(Path runningWar, UpdateSource source) {
    this.runningWar = runningWar.toAbsolutePath();
    this.source = source;
  }

  public Path getUpdatesDir() {
    return runningWar.getParent().resolve(UPDATES_DIR);
  }

  public Result checkAndDownload() throws IOException {
    String expected = source.fetchChecksum();
    if (expected == null) {
      log.info("Update check: the server publishes no checksum for the application; skipped");
      return Result.NO_CHECKSUM;
    }

    Path updates = getUpdatesDir();
    Path pending = updates.resolve(runningWar.getFileName().toString());

    if (expected.equals(sha256(runningWar))) {
      clearDirectory(updates, null);
      log.info("Update check: the running build is the latest");
      return Result.UP_TO_DATE;
    }
    if (Files.isRegularFile(pending) && expected.equals(sha256(pending))) {
      clearDirectory(updates, pending);
      log.info("Update check: the latest build is already waiting in {}", pending);
      return Result.ALREADY_DOWNLOADED;
    }

    Files.createDirectories(updates);
    Path part = updates.resolve(pending.getFileName() + ".part");
    try {
      Instant published = source.download(part);
      String actual = sha256(part);
      if (!expected.equals(actual)) {
        Files.deleteIfExists(part);
        log.warn("Update check: the downloaded build's SHA-256 {} does not match the published {};"
            + " discarded, retried at the next check", actual, expected);
        return Result.CHECKSUM_MISMATCH;
      }
      if (published != null) {
        Files.setLastModifiedTime(part, FileTime.from(published));
      }
      clearDirectory(updates, part);
      move(part, pending);
    } catch (IOException | RuntimeException e) {
      Files.deleteIfExists(part);
      throw e;
    }
    log.info("A new JukeANator build was downloaded to {}; it is installed the next time GO.CMD"
        + " (go.sh on Linux) starts the application", pending);
    return Result.DOWNLOADED;
  }

  /**
   * The WAR this JVM was started from with {@code java -jar}, if any: empty when running from an
   * IDE or {@code spring-boot:run}, where there is nothing to update.
   */
  public static Optional<Path> findRunningWar() {
    String classPath = System.getProperty("java.class.path", "");
    if (classPath.isBlank() || classPath.contains(java.io.File.pathSeparator)) {
      return Optional.empty();
    }
    Path path = Path.of(classPath.trim()).toAbsolutePath();
    if (!path.getFileName().toString().toLowerCase().endsWith(".war")
        || !Files.isRegularFile(path)) {
      return Optional.empty();
    }
    return Optional.of(path);
  }

  /** Deletes every file in {@code dir} except {@code keep}; subfolders are left alone. */
  private static void clearDirectory(Path dir, Path keep) throws IOException {
    if (!Files.isDirectory(dir)) {
      return;
    }
    try (DirectoryStream<Path> files = Files.newDirectoryStream(dir)) {
      for (Path file : files) {
        if (Files.isRegularFile(file) && (keep == null || !file.equals(keep))) {
          Files.delete(file);
          log.info("Update check: removed {}", file);
        }
      }
    }
  }

  private static void move(Path from, Path to) throws IOException {
    try {
      Files.move(from, to, StandardCopyOption.ATOMIC_MOVE);
    } catch (AtomicMoveNotSupportedException e) {
      Files.move(from, to, StandardCopyOption.REPLACE_EXISTING);
    }
  }

  static String sha256(Path file) throws IOException {
    MessageDigest digest;
    try {
      digest = MessageDigest.getInstance("SHA-256");
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
    try (InputStream in = Files.newInputStream(file)) {
      byte[] buffer = new byte[64 * 1024];
      int n;
      while ((n = in.read(buffer)) > 0) {
        digest.update(buffer, 0, n);
      }
    }
    return HexFormat.of().formatHex(digest.digest());
  }
}
