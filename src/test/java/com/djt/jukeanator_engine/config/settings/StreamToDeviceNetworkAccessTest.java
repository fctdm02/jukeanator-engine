package com.djt.jukeanator_engine.config.settings;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import com.djt.jukeanator_engine.config.settings.StreamToDeviceNetworkAccess.HomeNetwork;

class StreamToDeviceNetworkAccessTest {

  private static final Optional<HomeNetwork> HOME =
      Optional.of(new HomeNetwork("192.168.1.93", "192.168.1.0/24"));

  @Test
  void loopbackAddresses_acceptConnectionsFromThisComputerOnly() {
    assertTrue(StreamToDeviceNetworkAccess.isLoopbackOnly("127.0.0.1"));
    assertTrue(StreamToDeviceNetworkAccess.isLoopbackOnly(" 127.0.1.1 "));
    assertTrue(StreamToDeviceNetworkAccess.isLoopbackOnly("localhost"));
    assertTrue(StreamToDeviceNetworkAccess.isLoopbackOnly("LOCALHOST"));
    assertTrue(StreamToDeviceNetworkAccess.isLoopbackOnly("::1"));
    assertTrue(StreamToDeviceNetworkAccess.isLoopbackOnly("[::1]"));
    assertTrue(StreamToDeviceNetworkAccess.isLoopbackOnly("0:0:0:0:0:0:0:1"));
  }

  @Test
  void otherAddresses_areNotLoopbackOnly() {
    assertFalse(StreamToDeviceNetworkAccess.isLoopbackOnly(null));
    assertFalse(StreamToDeviceNetworkAccess.isLoopbackOnly(""));
    assertFalse(StreamToDeviceNetworkAccess.isLoopbackOnly("  "));
    assertFalse(StreamToDeviceNetworkAccess.isLoopbackOnly("0.0.0.0"));
    assertFalse(StreamToDeviceNetworkAccess.isLoopbackOnly("192.168.1.93"));
    assertFalse(StreamToDeviceNetworkAccess.isLoopbackOnly("::"));
  }

  @Test
  void subnet_keepsTheNetworkPartOfTheAddress() {
    assertEquals("192.168.1.0/24", subnet(192, 168, 1, 93, 24));
    assertEquals("10.0.0.0/8", subnet(10, 20, 30, 40, 8));
    assertEquals("172.16.0.0/12", subnet(172, 20, 5, 1, 12));
    assertEquals("192.168.1.93/32", subnet(192, 168, 1, 93, 32));
    // An unknown prefix length falls back to the usual home network size
    assertEquals("192.168.1.0/24", subnet(192, 168, 1, 93, -1));
    assertEquals("192.168.1.0/24", subnet(192, 168, 1, 93, 0));
  }

  @Test
  void linuxNotes_giveTheHomeAddressAndTheUfwRule() {
    List<String> notes = StreamToDeviceNetworkAccess.notes(8095, false, HOME);

    assertEquals(3, notes.size());
    assertTrue(notes.get(0).contains("http://192.168.1.93:8095/app/"), notes.get(0));
    assertTrue(notes.get(1).contains(
        "sudo ufw allow from 192.168.1.0/24 to any port 8095 proto tcp"), notes.get(1));
    assertTrue(notes.get(2).contains("StreamToDeviceAwayFromHome.md"), notes.get(2));
    assertTrue(notes.get(2).contains("Never forward port 8095"), notes.get(2));
  }

  @Test
  void windowsNotes_giveTheFirewallRuleForTheLocalSubnet() {
    List<String> notes = StreamToDeviceNetworkAccess.notes(8080, true, HOME);

    assertTrue(notes.get(1).contains("private networks"), notes.get(1));
    assertTrue(notes.get(1).contains("-LocalPort 8080 -RemoteAddress LocalSubnet"), notes.get(1));
    assertFalse(notes.get(1).contains("ufw"), notes.get(1));
  }

  @Test
  void withoutAHomeNetwork_theNotesUseAnExampleRange() {
    List<String> notes = StreamToDeviceNetworkAccess.notes(8095, false, Optional.empty());

    assertEquals(2, notes.size(), "no home address to give");
    assertTrue(notes.get(0).contains("sudo ufw allow from "
        + StreamToDeviceNetworkAccess.EXAMPLE_HOME_SUBNET + " to any port 8095"), notes.get(0));
  }

  private static String subnet(int a, int b, int c, int d, int prefixLength) {
    return StreamToDeviceNetworkAccess.subnet(
        new byte[] {(byte) a, (byte) b, (byte) c, (byte) d}, prefixLength);
  }
}
