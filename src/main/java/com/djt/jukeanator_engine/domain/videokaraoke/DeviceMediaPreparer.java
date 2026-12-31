package com.djt.jukeanator_engine.domain.videokaraoke;

import static java.util.Objects.requireNonNull;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Makes a copy of a video that phones and browsers can play (H.264 and AAC in an .mp4 file), for
 * Stream to Device. Works only on what {@link #want} last asked for, one file at a time, and keeps
 * the most recent copies up to a total size.
 */
public class DeviceMediaPreparer implements AutoCloseable {

  private static final Logger log = LoggerFactory.getLogger(DeviceMediaPreparer.class);

  static final long MAX_CACHE_BYTES = 2L * 1024 * 1024 * 1024;

  /** Containers whose picture often is H.264 already, so only the sound needs converting. */
  private static final List<String> OFTEN_H264 = List.of(".mp4", ".m4v", ".mov", ".mkv", ".flv");

  private enum State {
    PLAYABLE_AS_IT_IS, TO_CONVERT, FAILED
  }

  private final Path directory;
  private final VlcConverter converter;
  private final long maxCacheBytes;

  // Guarded by this.
  private final Map<String, State> states = new HashMap<>();
  private List<Path> wanted = List.of();
  private Path converting;
  private Thread worker;
  private boolean closed;

  public DeviceMediaPreparer(Path directory) {
    this(directory, new VlcConverter(), MAX_CACHE_BYTES);
  }

  DeviceMediaPreparer(Path directory, VlcConverter converter, long maxCacheBytes) {
    this.directory = requireNonNull(directory, "directory cannot be null");
    this.converter = requireNonNull(converter, "converter cannot be null");
    this.maxCacheBytes = maxCacheBytes;
  }

  /** The file to send to a device, or null while there is none (yet). */
  public synchronized Path ready(Path source) {

    try {
      if (state(source) == State.PLAYABLE_AS_IT_IS) {
        return source;
      }
      Path copy = copyOf(source);
      return Files.isRegularFile(copy) ? copy : null;
    } catch (IOException e) {
      return null;
    }
  }

  /** Whether converting this video was tried in vain. */
  public synchronized boolean isFailed(Path source) {
    try {
      return state(source) == State.FAILED;
    } catch (IOException e) {
      return true;
    }
  }

  /**
   * Prepares these videos, the first one first. A conversion that is no longer wanted is stopped.
   */
  public synchronized void want(List<Path> sources) {

    wanted = List.copyOf(sources);
    if (converting != null && !wanted.contains(converting)) {
      converter.stop();
    }
    if (worker == null && !closed && nextToConvert() != null) {
      worker = Thread.ofPlatform().daemon().name("device-media").start(this::work);
    }
  }

  @Override
  public synchronized void close() {
    closed = true;
    wanted = List.of();
    converter.stop();
  }

  private void work() {

    while (true) {
      Path source;
      synchronized (this) {
        source = closed ? null : nextToConvert();
        converting = source;
        if (source == null) {
          worker = null;
          return;
        }
      }
      boolean done = false;
      try {
        done = convert(source);
      } catch (IOException | RuntimeException e) {
        log.warn("Could not convert {} for Stream to Device", source, e);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
      }
      synchronized (this) {
        converting = null;
        // Not a failure of the file when it was stopped because it is no longer wanted.
        if (!done && wanted.contains(source)) {
          setFailed(source);
        }
      }
    }
  }

  private Path nextToConvert() {
    return wanted.stream().filter(this::needsConversion).findFirst().orElse(null);
  }

  private boolean needsConversion(Path source) {
    try {
      return state(source) == State.TO_CONVERT && !Files.isRegularFile(copyOf(source));
    } catch (IOException e) {
      return false;
    }
  }

  private boolean convert(Path source) throws IOException, InterruptedException {

    long start = System.nanoTime();
    Files.createDirectories(directory);
    deletePartialFiles();
    Path partial = directory.resolve("partial-" + UUID.randomUUID() + ".mp4");
    try {
      String name = source.getFileName().toString().toLowerCase(java.util.Locale.ROOT);
      boolean converted = OFTEN_H264.stream().anyMatch(name::endsWith)
          && converter.convert(source, partial, false) && Mp4Codecs.isPlayableEverywhere(partial);
      if (!converted && isWanted(source)) {
        Files.deleteIfExists(partial);
        converted = converter.convert(source, partial, true)
            && Mp4Codecs.isPlayableEverywhere(partial);
      }
      // A stopped conversion may leave a file that looks complete.
      if (!converted || !isWanted(source)) {
        return false;
      }
      Path copy = copyOf(source);
      Files.move(partial, copy, StandardCopyOption.REPLACE_EXISTING);
      Files.setLastModifiedTime(copy, FileTime.from(Instant.now()));
      deleteOldest(copy);
      log.info("Converted {} for Stream to Device in {} s", source,
          (System.nanoTime() - start) / 1_000_000_000L);
      return true;
    } finally {
      Files.deleteIfExists(partial);
    }
  }

  /** Left behind when the application ended during a conversion. */
  private void deletePartialFiles() throws IOException {
    try (Stream<Path> children = Files.list(directory)) {
      for (Path partial : children.filter(p -> p.getFileName().toString().startsWith("partial-"))
          .toList()) {
        Files.deleteIfExists(partial);
      }
    }
  }

  private synchronized boolean isWanted(Path source) {
    return wanted.contains(source);
  }

  private State state(Path source) throws IOException {

    String key = key(source);
    State state = states.get(key);
    if (state == null) {
      state = Mp4Codecs.isPlayableEverywhere(source) ? State.PLAYABLE_AS_IT_IS : State.TO_CONVERT;
      states.put(key, state);
    }
    return state;
  }

  private void setFailed(Path source) {
    log.warn("{} cannot be converted for Stream to Device", source);
    try {
      states.put(key(source), State.FAILED);
    } catch (IOException e) {
      log.debug("{} is gone", source);
    }
  }

  private Path copyOf(Path source) throws IOException {
    return directory.resolve(UUID.nameUUIDFromBytes(key(source).getBytes(StandardCharsets.UTF_8))
        + ".mp4");
  }

  private static String key(Path source) throws IOException {
    return source.toAbsolutePath() + "|" + Files.size(source) + "|"
        + Files.getLastModifiedTime(source).toMillis();
  }

  private void deleteOldest(Path newest) throws IOException {

    try (Stream<Path> children = Files.list(directory)) {
      List<File> newestFirst = children.map(Path::toFile).filter(File::isFile)
          .sorted(Comparator.comparingLong(File::lastModified).reversed()).toList();
      long total = 0;
      for (File file : newestFirst) {
        total += file.length();
        // One being sent to a device cannot be deleted on Windows; it goes the next time.
        if (total > maxCacheBytes && !file.toPath().equals(newest)) {
          file.delete();
        }
      }
    }
  }
}
