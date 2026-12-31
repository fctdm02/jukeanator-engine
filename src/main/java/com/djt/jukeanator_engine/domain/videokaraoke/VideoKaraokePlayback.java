package com.djt.jukeanator_engine.domain.videokaraoke;

import static java.util.Objects.requireNonNull;
import com.djt.jukeanator_engine.domain.songlibrary.dto.SongDto;
import com.djt.jukeanator_engine.domain.songlibrary.model.MediaType;
import com.djt.jukeanator_engine.domain.songplayer.service.utils.Player;
import com.djt.jukeanator_engine.domain.songqueue.dto.SongQueueEntryDto;
import com.djt.jukeanator_engine.domain.songqueue.event.SongQueueChangedEvent;
import java.awt.Canvas;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;

/** Starts videos and karaoke songs on the player, with their picture on the {@link VideoScreen}. */
public class VideoKaraokePlayback {

  private static final Logger log = LoggerFactory.getLogger(VideoKaraokePlayback.class);

  /**
   * The files to play for a library song.
   *
   * @param media the video, or the song of a karaoke pair
   * @param lyrics the .cdg file, or null for a video
   */
  public record PlayableFiles(Path media, Path lyrics) {
  }

  private final VideoKaraokeSupport support;
  private final KaraokeFileCache karaokeFiles;
  private volatile VideoScreen videoScreen;
  private volatile SongQueueEntryDto nextInQueue;

  public VideoKaraokePlayback(VideoKaraokeSupport support, KaraokeFileCache karaokeFiles) {
    this.support = requireNonNull(support, "support cannot be null");
    this.karaokeFiles = requireNonNull(karaokeFiles, "karaokeFiles cannot be null");
  }

  public boolean isEnabled() {
    return support.isEnabled();
  }

  /** Null: videos and karaoke are played without a picture. */
  public void setVideoScreen(VideoScreen videoScreen) {
    this.videoScreen = videoScreen;
  }

  /** @return false if the song cannot be played */
  public boolean play(Player player, String songPath, SongDto song) {

    PlayableFiles files;
    try {
      files = playableFiles(songPath, song.mediaType());
    } catch (IOException e) {
      log.error("Unable to open {}: {}", songPath, e.toString());
      return false;
    }
    VideoScreen screen = videoScreen;
    Canvas canvas = screen != null ? screen.prepare(song) : null;
    return player.playVideoMedia(songPath, files.media().toString(),
        files.lyrics() != null ? files.lyrics().toString() : null, canvas);
  }

  /** The song at the head of the queue, or null. */
  SongQueueEntryDto nextInQueue() {
    return nextInQueue;
  }

  /** Resolves a library song to the file or files that hold its sound and picture. */
  public PlayableFiles playableFiles(String songPath, MediaType mediaType) throws IOException {

    // Absolute and with the system's own separators: libVLC does not open anything else.
    Path path = new File(songPath).getAbsoluteFile().toPath();
    String name = path.getFileName().toString().toLowerCase(Locale.ROOT);
    if (mediaType == MediaType.KARAOKE && name.endsWith(".zip")) {
      KaraokeFileCache.KaraokeFiles files = karaokeFiles.get(path);
      return new PlayableFiles(files.song().toAbsolutePath(), files.lyrics().toAbsolutePath());
    }
    if (mediaType == MediaType.KARAOKE && name.endsWith(".mp3")) {
      return new PlayableFiles(path, lyricsBeside(path));
    }
    return new PlayableFiles(path, null);
  }

  private static Path lyricsBeside(Path song) throws IOException {

    String fileName = song.getFileName().toString();
    String baseName = fileName.substring(0, fileName.lastIndexOf('.'));
    for (String extension : List.of(".cdg", ".CDG", ".Cdg")) {
      Path lyrics = song.resolveSibling(baseName + extension);
      if (Files.isRegularFile(lyrics)) {
        return lyrics;
      }
    }
    throw new IOException("No .cdg file beside " + song);
  }

  /** Extracts the next song while the current one plays, so it starts without a pause. */
  @EventListener
  public void handleSongQueueChangedEvent(SongQueueChangedEvent event) {

    List<SongQueueEntryDto> queue = event.queuedSongs();
    SongQueueEntryDto next = queue == null || queue.isEmpty() ? null : queue.getFirst();
    nextInQueue = next;
    if (next == null || next.song() == null || next.song().mediaType() != MediaType.KARAOKE
        || !support.isEnabled()) {
      return;
    }
    Thread.ofVirtual().name("karaoke-prefetch").start(() -> {
      try {
        playableFiles(next.songPath(), MediaType.KARAOKE);
      } catch (IOException | RuntimeException e) {
        // Reported when the song's turn comes.
        log.debug("Could not prepare {}", next.songPath(), e);
      }
    });
  }
}
