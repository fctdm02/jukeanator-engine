package com.djt.jukeanator_engine.domain.songplayer.config;

import java.util.List;

/**
 * The equalizer settings of one media player.
 *
 * @param enabled whether the equalizer is on; if not, the other values have no effect
 * @param preamp the preamp gain, in dB
 * @param bands the 10 band gains, in dB, lowest frequency first
 */
public record EqualizerSettings(boolean enabled, double preamp, List<Double> bands) {

  public EqualizerSettings {
    bands = List.copyOf(bands);
  }
}
