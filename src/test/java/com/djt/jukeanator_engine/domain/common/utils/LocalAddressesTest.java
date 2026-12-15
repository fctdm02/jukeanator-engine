package com.djt.jukeanator_engine.domain.common.utils;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.Collections;
import org.junit.jupiter.api.Test;

class LocalAddressesTest {

  @Test
  void loopbackIsThisMachine() {
    assertTrue(LocalAddresses.isThisMachine("127.0.0.1"));
    assertTrue(LocalAddresses.isThisMachine("::1"));
    assertTrue(LocalAddresses.isThisMachine("[::1]"));
  }

  @Test
  void ownNetworkAddressIsThisMachine() throws Exception {
    for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
      for (InetAddress address : Collections.list(ni.getInetAddresses())) {
        if (!address.isLoopbackAddress()) {
          assertTrue(LocalAddresses.isThisMachine(address.getHostAddress()), address.toString());
          return;
        }
      }
    }
  }

  @Test
  void otherAddressesAndNonsenseAreNot() {
    assertFalse(LocalAddresses.isThisMachine("203.0.113.9")); // TEST-NET-3, never assigned
    assertFalse(LocalAddresses.isThisMachine(null));
    assertFalse(LocalAddresses.isThisMachine(""));
    assertFalse(LocalAddresses.isThisMachine("example.com"));
  }
}
