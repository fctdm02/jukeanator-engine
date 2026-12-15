package com.djt.jukeanator_engine.domain.common.utils;

import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.net.UnknownHostException;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Tells whether a request comes from the computer this application runs on: either a loopback
 * address, or one of this computer's own network addresses (a browser on the jukebox opening it
 * by its LAN address). Used by Stream to Device, which never streams to the jukebox itself.
 *
 * <p>This computer's addresses are re-read at most once a minute, since a DHCP lease or a new
 * network adapter can change them while the application runs.
 */
public final class LocalAddresses {

  private static final Logger log = LoggerFactory.getLogger(LocalAddresses.class);

  private static final long REFRESH_MILLIS = 60_000L;

  private static volatile Set<InetAddress> ownAddresses = Set.of();
  private static volatile long ownAddressesReadAt;

  private LocalAddresses() {}

  /**
   * @param remoteAddr a literal IP address, e.g. {@code HttpServletRequest.getRemoteAddr()}
   * @return true when {@code remoteAddr} is loopback or one of this computer's own addresses
   */
  public static boolean isThisMachine(String remoteAddr) {
    InetAddress address = parse(remoteAddr);
    if (address == null) {
      return false;
    }
    if (address.isLoopbackAddress() || address.isAnyLocalAddress()) {
      return true;
    }
    return ownAddresses().contains(address);
  }

  private static InetAddress parse(String remoteAddr) {
    if (remoteAddr == null || remoteAddr.isBlank()) {
      return null;
    }
    String literal = remoteAddr.trim();
    if (literal.startsWith("[") && literal.endsWith("]")) {
      literal = literal.substring(1, literal.length() - 1);
    }
    // Only literal addresses: never let a host name trigger a DNS lookup.
    if (!literal.matches("[0-9A-Fa-f:.]+(%[\\w.-]+)?")) { // IPv6 may carry a %scope, e.g. %eth0
      return null;
    }
    try {
      return InetAddress.getByName(literal);
    } catch (UnknownHostException e) {
      return null;
    }
  }

  private static Set<InetAddress> ownAddresses() {
    long now = System.currentTimeMillis();
    if (now - ownAddressesReadAt > REFRESH_MILLIS) {
      Set<InetAddress> addresses = new HashSet<>();
      try {
        for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
          addresses.addAll(Collections.list(ni.getInetAddresses()));
        }
      } catch (SocketException | RuntimeException e) {
        log.warn("Unable to read this computer's network addresses", e);
      }
      ownAddresses = Set.copyOf(addresses);
      ownAddressesReadAt = now;
    }
    return ownAddresses;
  }
}
