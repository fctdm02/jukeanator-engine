package com.djt.jukeanator_engine.domain.songplayer.service.utils;

import java.util.List;
import java.util.function.Consumer;
import com.djt.jukeanator_engine.domain.songplayer.dto.SongPlayerStatus;

public interface Player {

  boolean playSongMedia(String songPath);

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
   * Applies (or clears) the DSP equalizer. Players with no such DSP (e.g. Winamp) ignore this.
   *
   * @param enabled if {@code false}, the equalizer is removed and {@code preampDb}/{@code bandsDb}
   *        are ignored
   * @param preampDb preamp gain, in dB
   * @param bandsDb exactly 10 band gains, in dB, lowest frequency first
   */
  default void setEqualizer(boolean enabled, double preampDb, List<Double> bandsDb) {
  }
}
