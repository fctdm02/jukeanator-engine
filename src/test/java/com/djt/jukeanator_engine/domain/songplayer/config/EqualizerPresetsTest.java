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
    for (EqualizerPreset preset : EqualizerPresets.ALL) {
      assertEquals(10, preset.bands().size(), preset.name());
      List<Double> values = new ArrayList<>(preset.bands());
      values.add(preset.preamp());
      for (double value : values) {
        assertTrue(value >= -20 && value <= 20, preset.name() + ": " + value);
        assertEquals(0.0, Math.abs((value * 2) % 1), preset.name() + " is not on a 0.5 dB step: " + value);
      }
    }
  }

  @Test
  void namesAreUnique() {
    Set<String> names = new HashSet<>();
    EqualizerPresets.ALL.forEach(preset -> assertTrue(names.add(preset.name()), preset.name()));
  }

  @Test
  void defaultIsListedAndIsBassAndTrebleBoost() {
    assertTrue(EqualizerPresets.ALL.contains(EqualizerPresets.DEFAULT));
    assertEquals("Bass & Treble Boost", EqualizerPresets.DEFAULT.name());
  }

  @Test
  void matchFindsEachPreset() {
    for (EqualizerPreset preset : EqualizerPresets.ALL) {
      assertEquals(preset.name(), EqualizerPresets.match(preset.preamp(), preset.bands())
          .map(EqualizerPreset::name).orElse(null));
    }
  }

  @Test
  void matchReturnsEmptyForCustomValues() {
    List<Double> bands = new ArrayList<>(EqualizerPresets.FLAT.bands());
    bands.set(0, 0.5);
    assertTrue(EqualizerPresets.match(0, bands).isEmpty());
  }

  @Test
  void songPlayerPropertiesDefaultToTheDefaultPreset() {
    SongPlayerProperties properties = new SongPlayerProperties();
    assertTrue(properties.isEqualizerEnabled());
    assertEquals(EqualizerPresets.DEFAULT.name(), EqualizerPresets
        .match(properties.getEqualizerPreamp(), properties.getEqualizerBands())
        .map(EqualizerPreset::name).orElse(null));
    assertEquals(75, properties.getMasterVolume());
    assertEquals(75, properties.getPlayerVolume());
  }
}
