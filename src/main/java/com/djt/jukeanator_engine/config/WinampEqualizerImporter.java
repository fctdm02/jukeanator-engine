package com.djt.jukeanator_engine.config;

import java.io.File;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.yaml.snakeyaml.Yaml;
import com.djt.jukeanator_engine.domain.common.utils.OperatingSystemDetector;
import com.djt.jukeanator_engine.domain.common.utils.OperatingSystemDetector.OSType;
import com.djt.jukeanator_engine.domain.songplayer.config.EqualizerSettings;
import com.djt.jukeanator_engine.domain.songplayer.service.utils.WinampIniFile;
import com.djt.jukeanator_engine.domain.songplayer.service.utils.WinampMediaPlayer;

/**
 * Keeps the equalizer curve an operator had set in Winamp itself when a jukebox is updated to the
 * first version that controls Winamp's equalizer. The curve in {@code winamp.ini} is saved as the
 * {@code song-player.winamp-equalizer-*} settings, which would otherwise start as the default
 * preset and replace it.
 *
 * <p>
 * Must run before {@link ExternalConfigMerger}, which adds the settings with their defaults: their
 * absence is what identifies the first start after the update. An equalizer that is off or flat is
 * not imported, so that jukebox gets the default preset.
 */
public final class WinampEqualizerImporter {

  private static final Logger LOG = LoggerFactory.getLogger(WinampEqualizerImporter.class);

  private static final String SECTION = "song-player";
  private static final String ENABLED = "winamp-equalizer-enabled";
  private static final String PREAMP = "winamp-equalizer-preamp";
  private static final String BANDS = "winamp-equalizer-bands";

  private WinampEqualizerImporter() {
  }

  /** Imports Winamp's curve if needed; failure is logged, and the default preset is then used. */
  public static void importIfNeeded(Path configFile) {

    if (OperatingSystemDetector.getOperatingSystem() != OSType.WINDOWS) {
      return;
    }
    importIfNeeded(configFile, configuredExePath -> {
      File winampExe = WinampMediaPlayer.findWinampExe(configuredExePath);
      return winampExe != null ? WinampIniFile.locate(winampExe) : null;
    });
  }

  /** @param iniLocator the winamp.ini for a configured winamp-exe-path, or null if none */
  static void importIfNeeded(Path configFile, Function<String, Path> iniLocator) {

    try {
      if (!Files.exists(configFile)) {
        return;
      }
      Object root = new Yaml().load(Files.readString(configFile, StandardCharsets.UTF_8));
      Map<?, ?> songPlayer = root instanceof Map<?, ?> map
          && map.get(SECTION) instanceof Map<?, ?> section ? section : Map.of();
      if (songPlayer.containsKey(BANDS)) {
        return;
      }

      Object exePath = songPlayer.get("winamp-exe-path");
      Path iniFile = iniLocator.apply(exePath != null ? exePath.toString() : null);
      if (iniFile == null) {
        return;
      }
      Optional<EqualizerSettings> current = WinampIniFile.read(iniFile);
      if (current.isEmpty() || !current.get().enabled() || isFlat(current.get())) {
        return;
      }

      EqualizerSettings equalizer = current.get();
      Map<String, Object> values = new LinkedHashMap<>();
      values.put(SECTION + "." + ENABLED, true);
      values.put(SECTION + "." + PREAMP, BigDecimal.valueOf(equalizer.preamp()));
      values.put(SECTION + "." + BANDS,
          equalizer.bands().stream().map(BigDecimal::valueOf).toList());
      ExternalConfigUpdater.persistValues(configFile, values);
      LOG.info("Kept the equalizer curve set in Winamp ({}): preamp {}, bands {}", iniFile,
          equalizer.preamp(), equalizer.bands());

    } catch (Exception e) {
      LOG.warn("Unable to import Winamp's equalizer into {}; the default preset is used: {}",
          configFile, e.getMessage(), e);
    }
  }

  private static boolean isFlat(EqualizerSettings equalizer) {
    return equalizer.preamp() == 0 && equalizer.bands().stream().allMatch(band -> band == 0);
  }
}
