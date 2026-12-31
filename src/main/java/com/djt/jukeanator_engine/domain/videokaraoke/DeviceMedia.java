package com.djt.jukeanator_engine.domain.videokaraoke;

import static java.util.Objects.requireNonNull;
import com.djt.jukeanator_engine.domain.songlibrary.dto.SongDto;
import com.djt.jukeanator_engine.domain.songlibrary.model.MediaType;
import com.djt.jukeanator_engine.domain.songqueue.dto.SongQueueEntryDto;
import com.djt.jukeanator_engine.domain.videokaraoke.VideoKaraokePlayback.PlayableFiles;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** The files Stream to Device sends for a video or karaoke song. */
public class DeviceMedia implements AutoCloseable {

  private static final Logger log = LoggerFactory.getLogger(DeviceMedia.class);

  /** What a device shows while it plays the song. */
  public enum Picture {
    VIDEO, LYRICS
  }

  /**
   * @param picture what {@code pictureFile} is
   * @param soundFile the file to play the sound of, or null while there is none
   * @param pictureFile the same video, or the lyrics (.cdg); null while there is none
   * @param preparing whether they are still to come
   */
  public record DeviceFiles(Picture picture, Path soundFile, Path pictureFile,
      boolean preparing) {

    public boolean isReady() {
      return soundFile != null;
    }
  }

  private final VideoKaraokePlayback playback;
  private final DeviceMediaPreparer preparer;

  public DeviceMedia(VideoKaraokePlayback playback, DeviceMediaPreparer preparer) {
    this.playback = requireNonNull(playback, "playback cannot be null");
    this.preparer = requireNonNull(preparer, "preparer cannot be null");
  }

  /** @return null if the song's files are missing or damaged */
  public DeviceFiles files(String songPath, SongDto song) {

    try {
      PlayableFiles files = playback.playableFiles(songPath, song.mediaType());
      if (files.lyrics() != null) {
        return new DeviceFiles(Picture.LYRICS, files.media(), files.lyrics(), false);
      }
      Path video = preparer.ready(files.media());
      return new DeviceFiles(Picture.VIDEO, video, video,
          video == null && !preparer.isFailed(files.media()));
    } catch (IOException e) {
      log.debug("No files for {}", songPath, e);
      return null;
    }
  }

  /**
   * Starts preparing the song playing now, if it is a video, and then the next one. Called while a
   * device is streaming, so nothing is converted otherwise.
   */
  public void prepare(String songPath, SongDto song) {

    List<Path> videos = new ArrayList<>();
    addVideo(videos, songPath, song);
    SongQueueEntryDto next = playback.nextInQueue();
    if (next != null) {
      addVideo(videos, next.songPath(), next.song());
    }
    preparer.want(videos);
  }

  private void addVideo(List<Path> videos, String songPath, SongDto song) {

    if (songPath == null || song == null || song.mediaType() == MediaType.AUDIO) {
      return;
    }
    try {
      PlayableFiles files = playback.playableFiles(songPath, song.mediaType());
      if (files.lyrics() == null) {
        videos.add(files.media());
      }
    } catch (IOException e) {
      log.debug("No files for {}", songPath, e);
    }
  }

  @Override
  public void close() {
    preparer.close();
  }
}
