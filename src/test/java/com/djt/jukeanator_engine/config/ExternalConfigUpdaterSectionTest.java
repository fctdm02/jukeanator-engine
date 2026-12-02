package com.djt.jukeanator_engine.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

class ExternalConfigUpdaterSectionTest {

  @Test
  void existingKeysReplaced_commentsKept_missingKeysInserted() {
    String yaml = """
        app:
          mode: standalone
        license:   # license block
          customer-email: ~   # registered email
          auto-provision-passcode: 'old'
        user-interface:
          num-credits: 0
        """;
    Map<String, String> values = new LinkedHashMap<>();
    values.put("customer-email", "a@b.com");
    values.put("auto-provision-passcode", null);
    values.put("location-name", "Joe's Bar");

    String expected = """
        app:
          mode: standalone
        license:   # license block
          location-name: 'Joe''s Bar'
          customer-email: 'a@b.com'   # registered email
          auto-provision-passcode: ~
        user-interface:
          num-credits: 0
        """;
    assertEquals(expected, ExternalConfigUpdater.setSectionValues(yaml, "license", values));
  }

  @Test
  void missingSection_isAppended() {
    String yaml = "app:\n  mode: slave\n";
    String result = ExternalConfigUpdater.setSectionValues(yaml, "license",
        Map.of("customer-email", "a@b.com"));
    assertEquals("app:\n  mode: slave\nlicense:\n  customer-email: 'a@b.com'\n", result);
  }

  private static final String SETTINGS_YAML = """
      song-library:
        requires-metadata: false
        discogs:
          consumer-key: ${DISCOGS_CONSUMER_KEY:dummy}
          consumer-secret: ${DISCOGS_CONSUMER_SECRET:dummy}
        accepted-song-file-extensions:
          - .mp3
          - .flac
        search-result-page-size: 100

      song-queue:
        allow-explicit-songs-begin: 21 # In 24 hour/military time
      """;

  @Test
  void setValues_scalarsUnquoted_commentsKept() {
    Map<String, Object> values = new LinkedHashMap<>();
    values.put("song-library.requires-metadata", Boolean.TRUE);
    values.put("song-queue.allow-explicit-songs-begin", 22);
    values.put("song-library.search-result-page-size", 50);

    String result = ExternalConfigUpdater.setValues(SETTINGS_YAML, values);
    assertTrue(result.contains("  requires-metadata: true\n"));
    assertTrue(result.contains("  allow-explicit-songs-begin: 22 # In 24 hour/military time\n"));
    assertTrue(result.contains("  search-result-page-size: 50\n"));
  }

  @Test
  void setValues_nestedKey_replaced() {
    String result = ExternalConfigUpdater.setValues(SETTINGS_YAML,
        Map.of("song-library.discogs.consumer-secret", "s3cr#t"));
    assertTrue(result.contains("    consumer-key: ${DISCOGS_CONSUMER_KEY:dummy}\n"));
    assertTrue(result.contains("    consumer-secret: 's3cr#t'\n"));
  }

  @Test
  void setValues_listReplaced_followingKeysKept() {
    String result = ExternalConfigUpdater.setValues(SETTINGS_YAML,
        Map.of("song-library.accepted-song-file-extensions", List.of(".mp3", ".ogg", ".m4a")));
    assertTrue(result.contains("""
          accepted-song-file-extensions:
            - .mp3
            - .ogg
            - .m4a
          search-result-page-size: 100
        """));
    assertFalse(result.contains(".flac"));
  }

  @Test
  void setValues_missingNestedKeyAndSection_inserted() {
    Map<String, Object> values = new LinkedHashMap<>();
    values.put("song-queue.maximum-consecutive-song-plays-by-artist", 2);
    values.put("song-player.player-volume", 150);

    String result = ExternalConfigUpdater.setValues(SETTINGS_YAML, values);
    assertTrue(result.contains("""
          allow-explicit-songs-begin: 21 # In 24 hour/military time
          maximum-consecutive-song-plays-by-artist: 2
        """));
    assertTrue(result.endsWith("song-player:\n  player-volume: 150\n"));
  }

  @Test
  void formatScalar_quotesOnlyWhenNeeded() {
    assertEquals("a", ExternalConfigUpdater.formatScalar('a'));
    assertEquals("'n'", ExternalConfigUpdater.formatScalar("n"));
    assertEquals("'Line In'", ExternalConfigUpdater.formatScalar("Line In"));
    assertEquals("1.5", ExternalConfigUpdater.formatScalar(new BigDecimal("1.50")));
    assertEquals("25", ExternalConfigUpdater.formatScalar(25.0d));
    assertEquals("'C:\\Program Files\\x.exe'",
        ExternalConfigUpdater.formatScalar("C:\\Program Files\\x.exe"));
  }
}
