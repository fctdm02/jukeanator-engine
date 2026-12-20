package com.djt.jukeanator_engine.config.settings;

import java.math.BigDecimal;
import java.util.List;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * One setting shown on the JFC/Swing Settings screen: where it lives in {@code application.yml},
 * how it is edited, and when a change takes effect.
 *
 * @param path dotted YAML path, e.g. {@code song-queue.allow-explicit-songs-begin}
 * @param tab the Settings screen tab it is shown on
 * @param label the field label
 * @param help a one-line explanation shown under the field (may be empty)
 * @param control how it is edited (and the Java type of its value, see {@link Control})
 * @param min lower bound for {@link Control#INT} / {@link Control#DECIMAL}
 * @param max upper bound for {@link Control#INT} / {@link Control#DECIMAL}
 * @param step spinner step for {@link Control#DECIMAL}
 * @param choices allowed values for {@link Control#CHOICE}
 * @param applyMode when a change takes effect
 * @param enabledWhen given the current (edited) values by path, whether the field is editable;
 *        {@code null} = always
 * @param visibleWhen given the current (edited) values by path, whether the field is shown on the
 *        form at all (as opposed to shown-but-greyed-out, see {@code enabledWhen}); {@code null} =
 *        always shown
 */
public record SettingDefinition(String path, Tab tab, String label, String help, Control control,
    Number min, Number max, Number step, List<String> choices, ApplyMode applyMode,
    Predicate<Function<String, Object>> enabledWhen,
    Predicate<Function<String, Object>> visibleWhen) {

  /** The Settings screen tabs, in display order. */
  public enum Tab {
    SONG_LIBRARY("Song Library", "song-library"),
    SONG_QUEUE("Song Queue", "song-queue"),
    BACKGROUND_MUSIC("Background Music", "background-music"),
    SONG_PLAYER("Song Player", "song-player"),
    USER_INTERFACE("User Interface", "user-interface");

    private final String title;
    private final String section;

    Tab(String title, String section) {
      this.title = title;
      this.section = section;
    }

    public String title() {
      return title;
    }

    /** The top-level {@code application.yml} section shown on this tab. */
    public String section() {
      return section;
    }
  }

  /** The input control, and the Java type of the setting's value. */
  public enum Control {
    /** true/false drop-down; {@link Boolean}. */
    BOOLEAN,
    /** 0-23 hour-of-day drop-down; {@link Integer}. */
    HOUR,
    /** Bounded whole-number spinner; {@link Integer}. */
    INT,
    /** Bounded decimal spinner; {@link BigDecimal}. */
    DECIMAL,
    /** Drop-down of fixed text values; {@link String}. */
    CHOICE,
    /** Single-key drop-down (a-z, 0-9); {@link Character}. */
    CHAR,
    /** Free text; {@link String}. */
    TEXT,
    /** Masked free text; {@link String}. */
    SECRET,
    /** Free text with a Generate button that fills in a random value; {@link String}. */
    GENERATED_SECRET,
    /** Song file extensions: check boxes plus an "add" field; {@code List<String>}. */
    EXTENSIONS,
    /**
     * 10-band equalizer plus preamp, as vertical sliders; {@code List<BigDecimal>} of 11 values:
     * {@code [preamp, band0, ..., band9]}, each in dB.
     */
    EQUALIZER
  }

  /** When a saved change takes effect. */
  public enum ApplyMode {
    LIVE("Applied now"),
    NEXT_SCAN("Applies on the next Rescan Library"),
    NEXT_SMART_POOL_REBUILD(
        "Applies when background music next rebuilds its smart-addition list (end of its current cycle)"),
    RESTART("Restart required (Exit and start JukeANator again)");

    private final String heading;

    ApplyMode(String heading) {
      this.heading = heading;
    }

    /** The heading this group of settings is listed under after a save. */
    public String heading() {
      return heading;
    }
  }

  /** Whether the field is editable, given the current (edited) values by path. */
  public boolean isEnabled(Function<String, Object> currentValues) {
    return enabledWhen == null || enabledWhen.test(currentValues);
  }

  /** Whether the field is shown on the form at all, given the current (edited) values by path. */
  public boolean isVisible(Function<String, Object> currentValues) {
    return visibleWhen == null || visibleWhen.test(currentValues);
  }
}
