package com.djt.jukeanator_engine.config.settings;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.mock.env.MockEnvironment;
import com.djt.jukeanator_engine.config.AppProperties;
import com.djt.jukeanator_engine.config.settings.SettingDefinition.ApplyMode;
import com.djt.jukeanator_engine.domain.backgroundmusic.config.BackgroundMusicProperties;
import com.djt.jukeanator_engine.domain.songlibrary.config.SongLibraryProperties;
import com.djt.jukeanator_engine.domain.songplayer.config.SongPlayerProperties;
import com.djt.jukeanator_engine.domain.songqueue.config.SongQueueProperties;
import com.djt.jukeanator_engine.ui.config.JukeANatorUserInterfaceProperties;

/**
 * Saving Settings with Stream to Device on opens the jukebox to the network: a loopback-only
 * {@code server.address} (the Network Security step for a bar's jukebox) is replaced with
 * {@code 0.0.0.0}, and the operator is told about the firewall. See
 * {@link StreamToDeviceNetworkAccess}.
 */
class ApplicationSettingsManagerStreamToDeviceTest {

  private static final String STREAM_TO_DEVICE = "song-player.enable-stream-to-device";
  private static final String MAX_STREAMS = "song-player.max-concurrent-streams";
  private static final List<String> NOTES = List.of("open the firewall");

  @TempDir
  Path configDir;

  @Test
  void turningOnStreamToDevice_replacesALoopbackOnlyAddress_andGivesTheFirewallNotes()
      throws Exception {

    ApplicationSettingsManager manager = manager("127.0.0.1");

    SettingsSaveResult result = manager.save(Map.of(STREAM_TO_DEVICE, true));

    String yaml = config();
    assertTrue(yaml.contains("address: '0.0.0.0'"), yaml);
    assertFalse(yaml.contains("127.0.0.1"), yaml);
    assertTrue(yaml.contains("forward-headers-strategy: native"), yaml);
    assertTrue(yaml.contains("compression:"), "the rest of the server section is kept: " + yaml);
    assertTrue(result.restartRequired());
    assertTrue(result.labelsByMode().get(ApplyMode.RESTART)
        .contains(StreamToDeviceNetworkAccess.SERVER_ADDRESS_LABEL));
    assertEquals(NOTES, result.notes());
  }

  @Test
  void theAddressIsWrittenOnce_andNotPutBackWhenStreamToDeviceIsTurnedOff() throws Exception {

    ApplicationSettingsManager manager = manager("127.0.0.1");
    manager.save(Map.of(STREAM_TO_DEVICE, true));

    // The environment still says 127.0.0.1 until the restart; it must not be written again
    SettingsSaveResult another = manager.save(Map.of(MAX_STREAMS, 3));
    assertFalse(another.labelsByMode().getOrDefault(ApplyMode.RESTART, List.of())
        .contains(StreamToDeviceNetworkAccess.SERVER_ADDRESS_LABEL));
    assertTrue(another.notes().isEmpty(), "Stream to Device was already on");

    SettingsSaveResult off = manager.save(Map.of(STREAM_TO_DEVICE, false));
    assertTrue(config().contains("address: '0.0.0.0'"), config());
    assertTrue(off.notes().isEmpty());
  }

  @Test
  void anAddressOpenToTheNetwork_isLeftAlone_butTheFirewallNotesAreStillGiven() throws Exception {

    ApplicationSettingsManager manager = manager(null);

    SettingsSaveResult result = manager.save(Map.of(STREAM_TO_DEVICE, true));

    assertFalse(config().contains("address:"), config());
    assertFalse(result.labelsByMode().getOrDefault(ApplyMode.RESTART, List.of())
        .contains(StreamToDeviceNetworkAccess.SERVER_ADDRESS_LABEL));
    assertEquals(NOTES, result.notes());
  }

  @Test
  void withStreamToDeviceOff_aLoopbackOnlyAddressIsKept() throws Exception {

    ApplicationSettingsManager manager = manager("127.0.0.1");

    SettingsSaveResult result = manager.save(Map.of(MAX_STREAMS, 3));

    assertTrue(config().contains("address: 127.0.0.1"), config());
    assertTrue(result.notes().isEmpty());
  }

  /** A manager whose external config file has {@code server.address} set to {@code address}. */
  private ApplicationSettingsManager manager(String address) throws Exception {

    StringBuilder yaml = new StringBuilder("server:\n");
    if (address != null) {
      yaml.append("  address: ").append(address).append('\n');
    }
    yaml.append("  compression:\n    enabled: true\n");
    Files.writeString(configDir.resolve("application.yml"), yaml, StandardCharsets.UTF_8);

    MockEnvironment environment = new MockEnvironment()
        .withProperty("spring.config.additional-location", "file:" + configDir + "/");
    if (address != null) {
      environment.setProperty("server.address", address);
    }
    ApplicationSettingsManager manager = new ApplicationSettingsManager(environment,
        mock(ApplicationEventPublisher.class), new SongLibraryProperties(),
        new SongQueueProperties(), new BackgroundMusicProperties(), new SongPlayerProperties(),
        new JukeANatorUserInterfaceProperties(), new AppProperties());
    manager.setNetworkNotes(port -> NOTES);
    return manager;
  }

  private String config() throws Exception {
    return Files.readString(configDir.resolve("application.yml"), StandardCharsets.UTF_8);
  }
}
