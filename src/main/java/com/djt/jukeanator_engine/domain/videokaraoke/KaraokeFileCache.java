package com.djt.jukeanator_engine.domain.videokaraoke;

import static java.util.Objects.requireNonNull;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileTime;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Extracts the song (.mp3) and the lyrics (.cdg) of a karaoke .zip, which VLC needs as two files,
 * and keeps the few most recently used pairs. Names inside the zip are never used as file names.
 */
public class KaraokeFileCache {

  private static final Logger log = LoggerFactory.getLogger(KaraokeFileCache.class);

  /** Enough for the playing song, the next one, and one that was just played or streamed. */
  static final int MAX_SONGS = 6;
  private static final long MAX_SONG_BYTES = 200L * 1024 * 1024;
  private static final long MAX_LYRICS_BYTES = 50L * 1024 * 1024;

  private static final String SONG_FILE = "song.mp3";
  private static final String LYRICS_FILE = "song.cdg";

  /** The two extracted files. */
  public record KaraokeFiles(Path song, Path lyrics) {
  }

  private final Path directory;
  private final long maxSongBytes;

  public KaraokeFileCache(Path directory) {
    this(directory, MAX_SONG_BYTES);
  }

  KaraokeFileCache(Path directory, long maxSongBytes) {
    this.directory = requireNonNull(directory, "directory cannot be null");
    this.maxSongBytes = maxSongBytes;
  }

  /**
   * The song and lyrics of {@code zip}, extracted now unless they already are.
   *
   * @throws IOException if the zip is unreadable, or has no .mp3 or no .cdg file
   */
  public synchronized KaraokeFiles get(Path zip) throws IOException {

    Path folder = directory.resolve(key(zip));
    Path song = folder.resolve(SONG_FILE);
    Path lyrics = folder.resolve(LYRICS_FILE);
    if (!Files.isRegularFile(song) || !Files.isRegularFile(lyrics)) {
      extract(zip, folder);
      deleteOldest(folder);
    }
    Files.setLastModifiedTime(folder, FileTime.from(Instant.now()));
    return new KaraokeFiles(song, lyrics);
  }

  private void extract(Path zip, Path folder) throws IOException {

    Files.createDirectories(directory);
    deleteFolder(folder);
    // Moved into place when complete, so an interrupted extraction is never taken for a song.
    Path partial = Files.createTempDirectory(directory, "partial-");
    // ISO 8859-1 accepts any byte, so an entry name in an old code page cannot make the zip fail.
    try (ZipFile zipFile = new ZipFile(zip.toFile(), StandardCharsets.ISO_8859_1)) {
      copy(zipFile, requireEntry(zipFile, zip, ".mp3"), partial.resolve(SONG_FILE), maxSongBytes);
      copy(zipFile, requireEntry(zipFile, zip, ".cdg"), partial.resolve(LYRICS_FILE),
          MAX_LYRICS_BYTES);
      Files.move(partial, folder, StandardCopyOption.ATOMIC_MOVE);
    } catch (IOException | RuntimeException e) {
      deleteFolder(partial);
      throw e;
    }
  }

  private static ZipEntry requireEntry(ZipFile zipFile, Path zip, String extension)
      throws IOException {

    Enumeration<? extends ZipEntry> entries = zipFile.entries();
    while (entries.hasMoreElements()) {
      ZipEntry entry = entries.nextElement();
      String name = entry.getName().replace('\\', '/');
      // macOS adds a "._name.mp3" companion that is not audio.
      boolean companion = name.startsWith("._", name.lastIndexOf('/') + 1);
      if (!entry.isDirectory() && !companion
          && name.toLowerCase(Locale.ROOT).endsWith(extension)) {
        return entry;
      }
    }
    throw new IOException("No " + extension + " file in " + zip);
  }

  private static void copy(ZipFile zipFile, ZipEntry entry, Path target, long maxBytes)
      throws IOException {

    // Counted while copying: the size a zip states about itself may be wrong.
    try (InputStream in = zipFile.getInputStream(entry);
        OutputStream out = Files.newOutputStream(target)) {
      byte[] buffer = new byte[64 * 1024];
      long total = 0;
      for (int read = in.read(buffer); read >= 0; read = in.read(buffer)) {
        total += read;
        if (total > maxBytes) {
          throw new IOException(entry.getName() + " is larger than " + maxBytes + " bytes");
        }
        out.write(buffer, 0, read);
      }
    }
  }

  private void deleteOldest(Path newest) {

    try (Stream<Path> children = Files.list(directory)) {
      List<Path> oldestFirst = children.filter(Files::isDirectory)
          .filter(folder -> !folder.equals(newest))
          .sorted(Comparator.comparingLong(folder -> folder.toFile().lastModified())).toList();
      for (int i = 0; i < oldestFirst.size() - (MAX_SONGS - 1); i++) {
        deleteFolder(oldestFirst.get(i));
      }
    } catch (IOException e) {
      log.debug("Could not clean up the karaoke cache", e);
    }
  }

  /** A file still being played cannot be deleted on Windows; it goes with a later clean-up. */
  private static void deleteFolder(Path folder) {

    File[] files = folder.toFile().listFiles();
    if (files != null) {
      for (File file : files) {
        file.delete();
      }
    }
    folder.toFile().delete();
  }

  private static String key(Path zip) throws IOException {

    String identity = zip.toAbsolutePath() + "|" + Files.size(zip) + "|"
        + Files.getLastModifiedTime(zip).toMillis();
    try {
      byte[] hash = MessageDigest.getInstance("SHA-256")
          .digest(identity.getBytes(StandardCharsets.UTF_8));
      return HexFormat.of().formatHex(hash, 0, 12);
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }
}
