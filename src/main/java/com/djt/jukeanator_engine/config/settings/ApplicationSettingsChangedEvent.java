package com.djt.jukeanator_engine.config.settings;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Published (synchronously) by {@link ApplicationSettingsManager#save} after the Settings screen
 * saved changed settings: the external {@code application.yml} and the
 * {@code @ConfigurationProperties} beans already hold the new values. Listeners re-apply whatever
 * they can at runtime.
 *
 * @param values the changed settings, by dotted YAML path (e.g.
 *        {@code song-queue.minimum-minutes-between-song-plays}), with their new values
 */
public record ApplicationSettingsChangedEvent(Map<String, Object> values) {

  public ApplicationSettingsChangedEvent {
    values = Collections.unmodifiableMap(new LinkedHashMap<>(values));
  }

  /** The changed paths. */
  public Set<String> paths() {
    return values.keySet();
  }

  /** Whether {@code path} was changed. */
  public boolean has(String path) {
    return values.containsKey(path);
  }

  /** Whether any setting under the top-level {@code section} (e.g. {@code song-queue}) changed. */
  public boolean touchesSection(String section) {
    String prefix = section + ".";
    return values.keySet().stream().anyMatch(path -> path.startsWith(prefix));
  }

  /**
   * The new value of {@code path}, or {@code null} if it was not changed.
   *
   * @throws ClassCastException if the value is not a {@code type}
   */
  public <T> T get(String path, Class<T> type) {
    return type.cast(values.get(path));
  }
}
