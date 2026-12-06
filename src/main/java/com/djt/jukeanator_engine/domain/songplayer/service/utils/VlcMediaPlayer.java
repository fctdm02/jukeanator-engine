package com.djt.jukeanator_engine.domain.songplayer.service.utils;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import com.djt.jukeanator_engine.domain.songplayer.dto.SongPlayerStatus;
import com.djt.jukeanator_engine.domain.songplayer.exception.SongPlayerServiceException;
import uk.co.caprica.vlcj.factory.MediaPlayerFactory;
import uk.co.caprica.vlcj.player.base.Equalizer;
import uk.co.caprica.vlcj.player.base.MediaPlayer;
import uk.co.caprica.vlcj.player.base.MediaPlayerEventAdapter;

public class VlcMediaPlayer implements Player {

  private final MediaPlayerFactory factory;
  private final MediaPlayer mediaPlayer;
  private final AtomicReference<SongPlayerStatus> status =
      new AtomicReference<>(SongPlayerStatus.STOPPED);

  private volatile Runnable onFinished;
  private volatile long durationMillis = 0;

  // Track the desired volume state (LibVLC default is 100)
  private volatile int currentVolume = 100;

  // Applied per-media (not sticky on the MediaPlayer instance like the equalizer), see
  // Player#setVolumeNormalization and playSongMedia below.
  private volatile boolean volumeNormalizationEnabled = false;

  public VlcMediaPlayer(int volume) {

    this.currentVolume = volume;

    if (isLinux()) {
      this.factory = new MediaPlayerFactory("--no-video", "--no-xlib", "--quiet", "--intf=dummy");
    } else {
      this.factory = new MediaPlayerFactory();
    }

    this.mediaPlayer = factory.mediaPlayers().newMediaPlayer();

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
      public void lengthChanged(MediaPlayer mediaPlayer, long newLength) {
        durationMillis = newLength;
      }
    });
  }

  @Override
  public boolean playSongMedia(String songPath) {

    try {

      status.set(SongPlayerStatus.STOPPED);
      durationMillis = 0;
      String[] options = volumeNormalizationEnabled ? new String[] {":audio-filter=normvol"}
          : new String[0];
      return mediaPlayer.media().play(songPath, options);

    } catch (Exception e) {

      status.set(SongPlayerStatus.STOPPED);
      durationMillis = 0;
      throw new SongPlayerServiceException(
          "UNABLE TO PLAY: " + songPath + ", error: " + e.getMessage());
    }
  }

  @Override
  public SongPlayerStatus getStatus() {
    return status.get();
  }

  @Override
  public int getVolume() {

    // If actively playing, get the real-time runtime volume; otherwise return our tracked value
    return status.get() == SongPlayerStatus.PLAYING ? mediaPlayer.audio().volume() : currentVolume;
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

    status.set(SongPlayerStatus.STOPPED);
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

  private boolean isLinux() {

    String os = System.getProperty("os.name");

    return os != null && os.toLowerCase().contains("linux");
  }
}
