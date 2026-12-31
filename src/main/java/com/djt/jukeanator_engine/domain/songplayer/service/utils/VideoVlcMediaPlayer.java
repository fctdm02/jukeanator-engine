package com.djt.jukeanator_engine.domain.songplayer.service.utils;

import java.awt.Canvas;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import com.djt.jukeanator_engine.domain.songplayer.dto.SongPlayerStatus;
import com.djt.jukeanator_engine.domain.songplayer.exception.SongPlayerServiceException;
import uk.co.caprica.vlcj.factory.MediaPlayerFactory;
import uk.co.caprica.vlcj.player.base.Equalizer;
import uk.co.caprica.vlcj.player.base.MediaPlayer;
import uk.co.caprica.vlcj.player.base.MediaPlayerEventAdapter;
import uk.co.caprica.vlcj.player.embedded.EmbeddedMediaPlayer;

public class VideoVlcMediaPlayer implements Player {

  private final MediaPlayerFactory factory;
  private final EmbeddedMediaPlayer mediaPlayer;
  private final AtomicReference<SongPlayerStatus> status =
      new AtomicReference<>(SongPlayerStatus.STOPPED);

  private volatile Runnable onFinished;
  private volatile Consumer<String> onPlaybackFailed;
  private volatile long durationMillis = 0;

  /** The song most recently passed to {@link #playSongMedia}, reported if VLC cannot play it. */
  private volatile String currentSongPath;

  /** Set by VLC's 'error' event; reset by {@link #playSongMedia} before each song starts. */
  private volatile boolean errorSinceStart = false;

  // Track the desired volume state (LibVLC default is 100)
  private volatile int currentVolume = 100;

  // Applied per-media (not sticky on the MediaPlayer instance like the equalizer), see
  // Player#setVolumeNormalization and playSongMedia below.
  private volatile boolean volumeNormalizationEnabled = false;

  public VideoVlcMediaPlayer(int volume) {

    this.currentVolume = volume;

    this.factory = new MediaPlayerFactory();
    this.mediaPlayer = factory.mediaPlayers().newEmbeddedMediaPlayer();
    // Touches and keys on the picture belong to the kiosk window, not to VLC.
    this.mediaPlayer.input().enableMouseInputHandling(false);
    this.mediaPlayer.input().enableKeyInputHandling(false);

    this.mediaPlayer.events().addMediaPlayerEventListener(new MediaPlayerEventAdapter() {

      @Override
      public void playing(MediaPlayer mediaPlayer) {
        status.set(SongPlayerStatus.PLAYING);

        // FIX: Enforce the tracked volume reliably as soon as the media starts playing
        mediaPlayer.audio().setVolume(currentVolume);
      }

      @Override
      public void paused(MediaPlayer mediaPlayer) {
        status.set(SongPlayerStatus.PAUSED);
      }

      @Override
      public void stopped(MediaPlayer mediaPlayer) {
        status.set(SongPlayerStatus.STOPPED);
      }

      @Override
      public void finished(MediaPlayer mediaPlayer) {

        status.set(SongPlayerStatus.STOPPED);
        Runnable callback = onFinished;
        if (callback != null) {
          callback.run();
        }
      }

      @Override
      public void error(MediaPlayer mediaPlayer) {
        handleError();
      }

      @Override
      public void lengthChanged(MediaPlayer mediaPlayer, long newLength) {
        durationMillis = newLength;
      }
    });
  }

  /**
   * VLC could not open or decode the current song. Without this, the status would stay as it is
   * and the song would never be reported. Reports the song (so it is skipped for the rest of this
   * run) and advances the queue right away instead of waiting for the next watchdog pass.
   */
  private void handleError() {

    errorSinceStart = true;
    status.set(SongPlayerStatus.STOPPED);
    String songPath = currentSongPath;
    Consumer<String> failed = onPlaybackFailed;
    if (failed != null && songPath != null) {
      failed.accept(songPath);
    }
    Runnable callback = onFinished;
    if (callback != null) {
      callback.run();
    }
  }

  @Override
  public boolean playSongMedia(String songPath) {
    // No picture for music: VLC would otherwise open a window for embedded cover art.
    return start(songPath, songPath, null, List.of(":no-video"));
  }

  @Override
  public boolean playVideoMedia(String songPath, String mediaPath, String lyricsPath,
      Canvas canvas) {

    List<String> options = new ArrayList<>();
    if (canvas == null) {
      options.add(":no-video");
    } else if (lyricsPath != null) {
      // The song must be the main media: the other way round VLC never reports the end of the
      // song, and keeps showing old lyrics after a seek.
      options.add(":input-slave=" + new File(lyricsPath).toURI().toASCIIString()
          .replaceFirst("^file:/(?!/)", "file:///"));
    }
    return start(songPath, mediaPath, canvas, options);
  }

  private boolean start(String songPath, String mediaPath, Canvas canvas,
      List<String> mediaOptions) {

    try {
      status.set(SongPlayerStatus.STOPPED);
      durationMillis = 0;
      currentSongPath = songPath;
      List<String> options = new ArrayList<>(mediaOptions);
      if (volumeNormalizationEnabled) {
        options.add(":audio-filter=normvol");
      }
      mediaPlayer.videoSurface()
          .set(canvas != null ? factory.videoSurfaces().newVideoSurface(canvas) : null);
      // play() only starts opening the media; VLC's 'playing' event follows later, after a
      // noticeable delay when the machine is busy. Report PLAYING as soon as VLC accepts the song,
      // as WinampMediaPlayer does: while the status still read STOPPED, a watchdog pass would
      // treat the song as already finished and start the next one. The 'error' event can fire (on
      // VLC's event thread) before play() returns; re-checking errorSinceStart after setting
      // PLAYING keeps that from leaving the status stuck at PLAYING.
      errorSinceStart = false;
      boolean started = mediaPlayer.media().play(mediaPath, options.toArray(String[]::new));
      if (started) {
        status.set(SongPlayerStatus.PLAYING);
        if (errorSinceStart) {
          status.set(SongPlayerStatus.STOPPED);
        }
      }
      return started;

    } catch (Exception e) {

      status.set(SongPlayerStatus.STOPPED);
      durationMillis = 0;
      throw new SongPlayerServiceException(
          "UNABLE TO PLAY: " + songPath + ", error: " + e.getMessage());
    }
  }

  @Override
  public int getVolume() {

    // If actively playing, get the real-time runtime volume; otherwise return our tracked value.
    // While a song is still starting, VLC has no audio output yet and reports -1.
    if (status.get() != SongPlayerStatus.PLAYING) {
      return currentVolume;
    }
    int volume = mediaPlayer.audio().volume();
    return volume >= 0 ? volume : currentVolume;
  }

  @Override
  public void setVolume(int volume) {

    this.currentVolume = volume;
    // Only attempt to pass it to LibVLC if the media is actively playing to prevent silent drops
    if (status.get() == SongPlayerStatus.PLAYING) {
      mediaPlayer.audio().setVolume(volume);
    }
  }

  @Override
  public void pause() {
    mediaPlayer.controls().pause();
  }

  @Override
  public void stop() {
    mediaPlayer.controls().stop();
  }

  @Override
  public SongPlayerStatus getStatus() {
    return status.get();
  }

  @Override
  public long getElapsedSeconds() {
    return mediaPlayer.status().time() / 1000;
  }

  @Override
  public long getTotalLengthSeconds() {
    return durationMillis / 1000;
  }

  @Override
  public void release() {
    mediaPlayer.release();
    factory.release();
  }

  @Override
  public void setOnFinished(Runnable callback) {
    this.onFinished = callback;
  }

  @Override
  public void setOnPlaybackFailed(Consumer<String> callback) {
    this.onPlaybackFailed = callback;
  }

  @Override
  public void setEqualizer(boolean enabled, double preampDb, List<Double> bandsDb) {

    if (!enabled) {
      mediaPlayer.audio().setEqualizer(null);
      return;
    }

    Equalizer equalizer = new Equalizer(bandsDb.size());
    equalizer.setPreamp((float) preampDb);
    for (int band = 0; band < bandsDb.size(); band++) {
      equalizer.setAmp(band, bandsDb.get(band).floatValue());
    }
    mediaPlayer.audio().setEqualizer(equalizer);
  }

  @Override
  public void setVolumeNormalization(boolean enabled) {
    this.volumeNormalizationEnabled = enabled;
  }
}
