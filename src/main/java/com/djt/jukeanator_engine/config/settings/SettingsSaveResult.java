package com.djt.jukeanator_engine.config.settings;

import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import com.djt.jukeanator_engine.config.settings.SettingDefinition.ApplyMode;

/**
 * What {@link ApplicationSettingsManager#save} did with the changed settings.
 *
 * @param labelsByMode the changed settings' labels, grouped by when they take effect (only
 *        non-empty groups, in {@link ApplyMode} order)
 * @param applyWarning if non-null, applying the new values at runtime partly failed (they were
 *        still saved); shown to the operator, who should restart
 * @param notes steps the operator must take outside the jukebox, such as opening the firewall
 *        when Stream to Device is turned on; shown after the changed settings
 */
public record SettingsSaveResult(Map<ApplyMode, List<String>> labelsByMode, String applyWarning,
    List<String> notes) {

  public SettingsSaveResult {
    // Not new EnumMap<>(map): that constructor rejects an empty non-EnumMap.
    Map<ApplyMode, List<String>> copy = new EnumMap<>(ApplyMode.class);
    labelsByMode.forEach((mode, labels) -> copy.put(mode, List.copyOf(labels)));
    labelsByMode = Collections.unmodifiableMap(copy);
    notes = notes == null ? List.of() : List.copyOf(notes);
  }

  /** A result with no notes. */
  public SettingsSaveResult(Map<ApplyMode, List<String>> labelsByMode, String applyWarning) {
    this(labelsByMode, applyWarning, List.of());
  }

  /** Whether any saved setting needs a restart. */
  public boolean restartRequired() {
    return labelsByMode.containsKey(ApplyMode.RESTART) || applyWarning != null;
  }
}
