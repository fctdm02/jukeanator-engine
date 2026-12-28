package com.djt.jukeanator_engine.domain.songplayer.config;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Built-in equalizer presets for the 10-band equalizers of VLC ({@link #VLC}) and Winamp
 * ({@link #WINAMP}), offered as a drop-down on the Settings screen. Band order matches libVLC's
 * fixed bands: 60, 170, 310, 600, 1K, 3K, 6K, 12K, 14K, 16K Hz. Winamp's are nearly the same (70,
 * 180, 320, 600, 1K, 3K, 6K, 12K, 14K, 16K Hz), so both share these curves.
 *
 * <p>All values are on 0.5 dB steps (the Settings slider resolution) and within Winamp's +/-12 dB
 * range (libVLC's is +/-20 dB). Each preset uses a negative preamp of roughly 60% of its
 * largest boost (Smile Curve all of it) to leave headroom against clipping. The genre curves are adapted from VLC's own presets, scaled down and rounded;
 * the venue and source curves follow common practice.
 */
public final class EqualizerPresets {

  /** One named equalizer curve: a preamp and 10 band gains, all in dB. */
  public record EqualizerPreset(String name, double preamp, List<Double> bands) {

    public EqualizerPreset {
      Objects.requireNonNull(name, "name cannot be null");
      bands = List.copyOf(bands);
    }
  }

  /** Values within this many dB of a preset's are treated as that preset. */
  private static final double MATCH_TOLERANCE_DB = 0.05;

  public static final EqualizerPreset FLAT =
      preset("Flat", 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0);

  /** VLC's default for new installs: a gentle "smile" curve lifting the bass and the treble. */
  public static final EqualizerPreset BASS_AND_TREBLE_BOOST =
      preset("Bass & Treble Boost", -4, 6, 4.5, 2, 0, -1, 0, 2, 4.5, 5.5, 6);

  public static final EqualizerPreset VLC_DEFAULT = BASS_AND_TREBLE_BOOST;

  /** Winamp's default: lifted bass and treble with slightly lowered mids. */
  public static final EqualizerPreset SMILE_CURVE =
      preset("Smile Curve", -6, 6, 4, 1, -1, -2, -1, 2, 4, 5, 5);

  public static final EqualizerPreset WINAMP_DEFAULT = SMILE_CURVE;

  /** The presets offered for VLC. */
  public static final List<EqualizerPreset> VLC = List.of(
      FLAT,
      BASS_AND_TREBLE_BOOST,
      preset("Bass Boost", -5, 8, 6.5, 4, 1.5, 0, 0, 0, 0, 0, 0),
      preset("Treble Boost", -4, 0, 0, 0, 0, 0, 1.5, 3.5, 5.5, 6.5, 7),
      preset("Loudness (Low Volume)", -5, 8, 5.5, 2, 0, 0, 0, 1, 3, 4, 4.5),
      preset("Large Room / Bar", -4, 5, 3.5, 0, -1.5, -1, 1.5, 3, 4, 3.5, 3),
      preset("Small Speakers", -3, -4, 2, 4, 3, 1, 0, 1.5, 2, 1, 0),
      preset("Old / Low-Bitrate MP3s", -3.5, 1, 0.5, 0, 0, 0, 1.5, 3.5, 5.5, 6, 6),
      preset("Vocal Clarity", -2.5, -3, -2, -1, 1.5, 3, 4, 3, 1, 0, -1),
      preset("Rock", -5, 6.5, 4, -3, -4.5, -1.5, 2, 5, 6.5, 6.5, 6.5),
      preset("Pop", -4, -1.5, 3, 5, 5.5, 4, 0, -1.5, -1.5, -1.5, -1.5),
      preset("Dance / Club", -5, 8, 6, 2, 0, 0, -3, -4, -4, 0, 0),
      preset("Hip-Hop / R&B", -5, 8, 7, 3, 0, -1.5, -1, 1, 0, 1.5, 2),
      preset("Country", -3, 2, 1.5, 0, -1, 0, 2.5, 4, 4, 3.5, 3),
      preset("Jazz", -3, 3, 2, 1, 2, -1.5, -1.5, 0, 1.5, 3, 3.5),
      preset("Classical", 0, 0, 0, 0, 0, 0, 0, -4.5, -4.5, -4.5, -6),
      preset("Live", -3.5, -3, 0, 2.5, 3.5, 3.5, 3.5, 2.5, 1.5, 1.5, 1.5),
      preset("Reggae", -4, 0, 0, 0, -3.5, 0, 4, 4, 0, 0, 0));

  /** The presets offered for Winamp: Flat and Smile Curve, then VLC's others. */
  public static final List<EqualizerPreset> WINAMP = Stream.concat(Stream.of(FLAT, SMILE_CURVE),
      VLC.stream().filter(preset -> preset != FLAT)).toList();

  private EqualizerPresets() {
  }

  /** The one of {@code presets} whose preamp and bands equal the given values, if any. */
  public static Optional<EqualizerPreset> match(List<EqualizerPreset> presets, double preamp,
      List<Double> bands) {
    if (bands == null) {
      return Optional.empty();
    }
    return presets.stream().filter(preset -> matches(preset, preamp, bands)).findFirst();
  }

  /** The one of {@code presets} with the given name, if any. */
  public static Optional<EqualizerPreset> byName(List<EqualizerPreset> presets, String name) {
    return presets.stream().filter(preset -> preset.name().equals(name)).findFirst();
  }

  private static boolean matches(EqualizerPreset preset, double preamp, List<Double> bands) {
    if (Math.abs(preset.preamp() - preamp) > MATCH_TOLERANCE_DB
        || preset.bands().size() != bands.size()) {
      return false;
    }
    for (int i = 0; i < bands.size(); i++) {
      Double band = bands.get(i);
      if (band == null || Math.abs(preset.bands().get(i) - band) > MATCH_TOLERANCE_DB) {
        return false;
      }
    }
    return true;
  }

  private static EqualizerPreset preset(String name, double preamp, double... bands) {
    if (bands.length != 10) {
      throw new IllegalArgumentException(name + " must have 10 bands");
    }
    return new EqualizerPreset(name, preamp, Arrays.stream(bands).boxed().toList());
  }
}
