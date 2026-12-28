package com.djt.jukeanator_engine.domain.songplayer.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import com.djt.jukeanator_engine.domain.songplayer.config.EqualizerPresets.EqualizerPreset;

class EqualizerPresetsTest {

  @Test
  void everyPresetFitsTheEqualizer() {
    // Every VLC preset is offered for Winamp too, so all must fit Winamp's smaller range
    assertTrue(EqualizerPresets.WINAMP.containsAll(EqualizerPresets.VLC));
    for (EqualizerPreset preset : EqualizerPresets.WINAMP) {
      assertEquals(10, preset.bands().size(), preset.name());
      List<Double> values = new ArrayList<>(preset.bands());
      values.add(preset.preamp());
      for (double value : values) {
        assertTrue(value >= -12 && value <= 12, preset.name() + ": " + value);
        assertEquals(0.0, Math.abs((value * 2) % 1), preset.name() + " is not on a 0.5 dB step: " + value);
      }
    }
  }

  @Test
  void namesAreUnique() {
    Set<String> names = new HashSet<>();
    EqualizerPresets.WINAMP.forEach(preset -> assertTrue(names.add(preset.name()), preset.name()));
  }

  @Test
  void defaultIsListedAndIsBassAndTrebleBoost() {
    assertTrue(EqualizerPresets.VLC.contains(EqualizerPresets.VLC_DEFAULT));
    assertEquals("Bass & Treble Boost", EqualizerPresets.VLC_DEFAULT.name());
  }

  @Test
  void winampDefaultIsSmileCurve_andIsNotOfferedForVlc() {
    assertEquals("Smile Curve", EqualizerPresets.WINAMP_DEFAULT.name());
    assertTrue(EqualizerPresets.WINAMP.contains(EqualizerPresets.WINAMP_DEFAULT));
    assertTrue(EqualizerPresets.byName(EqualizerPresets.VLC, "Smile Curve").isEmpty());
  }

  @Test
  void matchFindsEachPreset() {
    for (EqualizerPreset preset : EqualizerPresets.WINAMP) {
      assertEquals(preset.name(), EqualizerPresets
          .match(EqualizerPresets.WINAMP, preset.preamp(), preset.bands())
          .map(EqualizerPreset::name).orElse(null));
    }
  }

  @Test
  void matchReturnsEmptyForCustomValues() {
    List<Double> bands = new ArrayList<>(EqualizerPresets.FLAT.bands());
    bands.set(0, 0.5);
    assertTrue(EqualizerPresets.match(EqualizerPresets.VLC, 0, bands).isEmpty());
  }

  @Test
  void songPlayerPropertiesDefaultToTheDefaultPreset() {
    SongPlayerProperties properties = new SongPlayerProperties();
    assertTrue(properties.isEqualizerEnabled());
    assertEquals(EqualizerPresets.VLC_DEFAULT.name(), EqualizerPresets
        .match(EqualizerPresets.VLC, properties.getEqualizerPreamp(), properties.getEqualizerBands())
        .map(EqualizerPreset::name).orElse(null));
    assertEquals(75, properties.getMasterVolume());
    assertEquals(75, properties.getPlayerVolume());

    EqualizerSettings winamp = properties.equalizerFor("winamp");
    assertTrue(winamp.enabled());
    assertEquals(EqualizerPresets.SMILE_CURVE.preamp(), winamp.preamp());
    assertEquals(EqualizerPresets.SMILE_CURVE.bands(), winamp.bands());
    assertEquals(EqualizerPresets.VLC_DEFAULT.bands(), properties.equalizerFor("vlc").bands());
  }

  @Test
  void aPreampSavedAsAnExtraFirstBandIsSplitOff() {
    SongPlayerProperties properties = new SongPlayerProperties();
    properties.setEqualizerPreamp(-4);
    properties.setEqualizerBands(List.of(-5.0, 1.0, 2.0, 3.0, 4.0, 5.0, 6.0, 7.0, 8.0, 9.0, 10.0));

    properties.repairEqualizerBandsWithLeadingPreamp();

    assertEquals(-5.0, properties.getEqualizerPreamp());
    assertEquals(List.of(1.0, 2.0, 3.0, 4.0, 5.0, 6.0, 7.0, 8.0, 9.0, 10.0),
        properties.getEqualizerBands());
  }
}
