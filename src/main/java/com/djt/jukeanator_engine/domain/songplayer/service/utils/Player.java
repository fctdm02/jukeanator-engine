package com.djt.jukeanator_engine.domain.songplayer.service.utils;

import java.util.List;
import java.util.function.Consumer;
import com.djt.jukeanator_engine.domain.songplayer.dto.SongPlayerStatus;

public interface Player {

  boolean playSongMedia(String songPath);

  /**
   * Plays a video, or a karaoke song together with its lyrics. Only a player that can show a
   * picture supports this; the others return {@code false}.
   *
   * @param songPath the song as the library knows it, reported if playing it fails
   * @param mediaPath the file to play
   * @param lyricsPath the .cdg file to show with {@code mediaPath}, or null
   * @param canvas where to draw the picture, or null to play the sound only
   */
  default boolean playVideoMedia(String songPath, String mediaPath, String lyricsPath,
      java.awt.Canvas canvas) {
    return false;
  }

  SongPlayerStatus getStatus();

  long getElapsedSeconds();

  long getTotalLengthSeconds();

  /**
   * 0: Completely muted 100: 100% of the normal volume (unity gain, no digital amplification) 200:
   * 200% volume (up to 2x software amplification)
   * 
   * @return
   */
  int getVolume();

  /**
   * 0: Completely muted 100: 100% of the normal volume (unity gain, no digital amplification) 200:
   * 200% volume (up to 2x software amplification)
   * 
   * @param volume
   */
  void setVolume(int volume);

  void pause();

  void stop();

  void release();

  void setOnFinished(Runnable callback);

  /**
   * Registers a callback invoked with the song path when the player detects that the song broke
   * playback after it started (e.g. it crashed, hung, or stalled the underlying player). Players
   * that cannot detect this ignore the callback.
   */
  default void setOnPlaybackFailed(Consumer<String> callback) {
  }

  /**
   * Applies (or turns off) the equalizer. Players without one ignore this.
   *
   * @param enabled if {@code false}, the equalizer is turned off and {@code preampDb}/{@code bandsDb}
   *        are ignored
   * @param preampDb preamp gain, in dB
   * @param bandsDb exactly 10 band gains, in dB, lowest frequency first
   */
  default void setEqualizer(boolean enabled, double preampDb, List<Double> bandsDb) {
  }

  /**
   * Enables (or disables) VLC's {@code normvol} volume-normalization audio filter. Players with
   * no such filter (e.g. Winamp) ignore this.
   *
   * <p>
   * Unlike {@link #setEqualizer}, this is NOT applied to the currently-playing track: it is a
   * per-media option read by the next call to {@link #playSongMedia}, so a change only takes
   * effect on the next song.
   *
   * @param enabled whether the next song played should have volume normalization applied
   */
  default void setVolumeNormalization(boolean enabled) {
  }
}
