package com.djt.jukeanator_engine.domain.autoupdate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AutoUpdaterTest {

  private static final String WAR = "jukeanator-engine-0.0.1-SNAPSHOT.war";
  private static final byte[] OLD_BUILD = "old build".getBytes(StandardCharsets.UTF_8);
  private static final byte[] NEW_BUILD = "new build".getBytes(StandardCharsets.UTF_8);
  private static final Instant PUBLISHED = Instant.parse("2026-12-08T22:15:00Z");

  @TempDir
  Path dir;

  private Path war;
  private Path updates;
  private FakeSource source;

  @BeforeEach
  void setUp() throws IOException {
    war = dir.resolve(WAR);
    Files.write(war, OLD_BUILD);
    updates = dir.resolve("updates");
    source = new FakeSource();
  }

  @Test
  void upToDateDownloadsNothingAndRemovesStaleUpdate() throws IOException {
    source.checksum = sha(OLD_BUILD);
    Files.createDirectories(updates);
    Files.write(updates.resolve(WAR), NEW_BUILD);

    assertEquals(AutoUpdater.Result.UP_TO_DATE, updater().checkAndDownload());
    assertEquals(0, source.downloads);
    assertEquals(List.of(), list(updates));
  }

  @Test
  void newBuildIsDownloadedVerifiedAndDated() throws IOException {
    source.checksum = sha(NEW_BUILD);
    Files.createDirectories(updates);
    Files.writeString(updates.resolve("leftover.war.part"), "partial");

    assertEquals(AutoUpdater.Result.DOWNLOADED, updater().checkAndDownload());
    Path pending = updates.resolve(WAR);
    assertEquals(List.of(pending), list(updates));
    assertEquals(sha(NEW_BUILD), AutoUpdater.sha256(pending));
    assertEquals(PUBLISHED, Files.getLastModifiedTime(pending).toInstant());
    assertEquals(sha(OLD_BUILD), AutoUpdater.sha256(war));
  }

  @Test
  void alreadyDownloadedIsNotDownloadedAgain() throws IOException {
    source.checksum = sha(NEW_BUILD);
    updater().checkAndDownload();

    assertEquals(AutoUpdater.Result.ALREADY_DOWNLOADED, updater().checkAndDownload());
    assertEquals(1, source.downloads);
  }

  @Test
  void olderWaitingUpdateIsReplacedByNewerBuild() throws IOException {
    Files.createDirectories(updates);
    Files.write(updates.resolve(WAR), "intermediate build".getBytes(StandardCharsets.UTF_8));
    source.checksum = sha(NEW_BUILD);

    assertEquals(AutoUpdater.Result.DOWNLOADED, updater().checkAndDownload());
    assertEquals(sha(NEW_BUILD), AutoUpdater.sha256(updates.resolve(WAR)));
  }

  @Test
  void checksumMismatchLeavesNothingBehind() throws IOException {
    source.checksum = sha("something else".getBytes(StandardCharsets.UTF_8));

    assertEquals(AutoUpdater.Result.CHECKSUM_MISMATCH, updater().checkAndDownload());
    assertEquals(List.of(), list(updates));
  }

  @Test
  void noPublishedChecksumDoesNothing() throws IOException {
    source.checksum = null;

    assertEquals(AutoUpdater.Result.NO_CHECKSUM, updater().checkAndDownload());
    assertEquals(0, source.downloads);
    assertFalse(Files.exists(updates));
  }

  @Test
  void failedDownloadRemovesPartialFile() throws IOException {
    source.checksum = sha(NEW_BUILD);
    source.failDownload = true;

    assertThrows(IOException.class, () -> updater().checkAndDownload());
    assertEquals(List.of(), list(updates));
  }

  @Test
  void downloadUrlDefaultsToMasterTempFolder() {
    AutoUpdateProperties properties = new AutoUpdateProperties();
    assertEquals("https://www.jukeanator.com/temp/" + WAR,
        properties.resolveDownloadUrl("https://www.jukeanator.com/"));
    assertNull(properties.resolveDownloadUrl(" "));
    properties.setDownloadUrl("http://example.test/x.war");
    assertEquals("http://example.test/x.war", properties.resolveDownloadUrl(null));
  }

  @Test
  void notStartedFromWarIsDetected() {
    // Tests run from the classes folder, never from a WAR.
    assertTrue(AutoUpdater.findRunningWar().isEmpty());
  }

  private AutoUpdater updater() {
    return new AutoUpdater(war, source);
  }

  private static List<Path> list(Path folder) throws IOException {
    if (!Files.isDirectory(folder)) {
      return List.of();
    }
    try (Stream<Path> files = Files.list(folder)) {
      return files.sorted().toList();
    }
  }

  private static String sha(byte[] content) {
    try {
      Path tmp = Files.createTempFile("sha", ".bin");
      try {
        Files.write(tmp, content);
        return AutoUpdater.sha256(tmp);
      } finally {
        Files.delete(tmp);
      }
    } catch (IOException e) {
      throw new IllegalStateException(e);
    }
  }

  private static final class FakeSource implements UpdateSource {
    String checksum;
    boolean failDownload;
    int downloads;

    @Override
    public String fetchChecksum() {
      return checksum;
    }

    @Override
    public Instant download(Path target) throws IOException {
      downloads++;
      Files.write(target, NEW_BUILD);
      if (failDownload) {
        throw new IOException("connection reset");
      }
      return PUBLISHED;
    }
  }
}
