package com.djt.jukeanator_engine.config.settings;

import java.net.Inet4Address;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * What a Stream to Device server needs from the network. Phones and computers on the home network
 * connect to the jukebox directly, and listeners away from home through a reverse proxy (Caddy or
 * Tailscale), so the jukebox must accept connections from the network. The Network Security steps
 * for a bar's jukebox (LinuxConfig.md, WindowsConfig.md) set {@code server.address: 127.0.0.1},
 * which refuses all of them; saving Settings with Stream to Device on replaces it (see
 * {@link ApplicationSettingsManager}). The operating system firewall needs administrator rights,
 * so the operator is told how to open it instead ({@link #notes}).
 */
final class StreamToDeviceNetworkAccess {

  private static final Logger log = LoggerFactory.getLogger(StreamToDeviceNetworkAccess.class);

  /** Spring Boot's own setting: the address the jukebox accepts connections on. */
  static final String SERVER_ADDRESS = "server.address";

  /** Written in place of a loopback address: every network connection. */
  static final String ALL_ADDRESSES = "0.0.0.0";

  /** Restart item reported when {@link #SERVER_ADDRESS} is written. */
  static final String SERVER_ADDRESS_LABEL = "Stream to Device network access (every network connection)";

  /** Used in the firewall commands when the home network cannot be found. */
  static final String EXAMPLE_HOME_SUBNET = "192.168.1.0/24";

  private static final int DEFAULT_PREFIX_LENGTH = 24;

  /**
   * This computer's address on the home network and the network's range.
   *
   * @param address for example 192.168.1.93
   * @param subnet for example 192.168.1.0/24
   */
  record HomeNetwork(String address, String subnet) {
  }

  private StreamToDeviceNetworkAccess() {
  }

  /**
   * True when {@code address} accepts connections from this computer only (127.x.x.x,
   * {@code localhost} or {@code ::1}); a blank address means every network connection.
   */
  static boolean isLoopbackOnly(String address) {

    if (address == null || address.isBlank()) {
      return false;
    }
    String value = address.trim().toLowerCase(Locale.ROOT);
    if (value.startsWith("[") && value.endsWith("]")) {
      value = value.substring(1, value.length() - 1);
    }
    return value.equals("localhost") || value.startsWith("127.") || value.equals("::1")
        || value.equals("0:0:0:0:0:0:0:1");
  }

  /**
   * This computer's private IPv4 address and network, or empty if it has none. Home routers
   * almost always use 192.168.x.x, so that range wins over 10.x.x.x, and both over 172.16-31.x.x,
   * which Docker and WSL use for their own virtual networks.
   */
  static Optional<HomeNetwork> findHomeNetwork() {

    List<HomeNetwork> found = new ArrayList<>();
    try {
      for (NetworkInterface nic : Collections.list(NetworkInterface.getNetworkInterfaces())) {
        if (!nic.isUp() || nic.isLoopback() || nic.isVirtual() || nic.isPointToPoint()) {
          continue;
        }
        for (InterfaceAddress interfaceAddress : nic.getInterfaceAddresses()) {
          if (interfaceAddress.getAddress() instanceof Inet4Address ipv4
              && ipv4.isSiteLocalAddress()) {
            found.add(new HomeNetwork(ipv4.getHostAddress(),
                subnet(ipv4.getAddress(), interfaceAddress.getNetworkPrefixLength())));
          }
        }
      }
    } catch (SocketException | RuntimeException e) {
      log.warn("Unable to find this computer's home network address: {}", e.getMessage());
    }
    return found.stream().min(Comparator.comparingInt(n -> rank(n.address())));
  }

  private static int rank(String address) {
    if (address.startsWith("192.168.")) {
      return 0;
    }
    return address.startsWith("10.") ? 1 : 2;
  }

  /** The network range of {@code ipv4}, for example {@code 192.168.1.0/24}. */
  static String subnet(byte[] ipv4, int prefixLength) {

    int prefix = prefixLength >= 1 && prefixLength <= 32 ? prefixLength : DEFAULT_PREFIX_LENGTH;
    int mask = prefix == 32 ? -1 : ~(-1 >>> prefix);
    int network = ByteBuffer.wrap(ipv4).getInt() & mask;
    return ((network >>> 24) & 0xFF) + "." + ((network >>> 16) & 0xFF) + "."
        + ((network >>> 8) & 0xFF) + "." + (network & 0xFF) + "/" + prefix;
  }

  /**
   * What the operator must do outside the jukebox once Stream to Device is on: the address to use
   * at home, the firewall rule for this operating system, and where to read about listening away
   * from home.
   *
   * @param port the jukebox's port ({@code server.port})
   * @param windows true on Windows, false on Linux
   * @param homeNetwork this computer's home network, if known
   */
  static List<String> notes(int port, boolean windows, Optional<HomeNetwork> homeNetwork) {

    List<String> notes = new ArrayList<>();
    homeNetwork.ifPresent(network -> notes.add("At home, phones and computers open http://"
        + network.address() + ":" + port + "/app/ (after the restart)."));

    String subnet = homeNetwork.map(HomeNetwork::subnet).orElse(EXAMPLE_HOME_SUBNET);
    if (windows) {
      notes.add("Firewall: when Windows asks whether Java may communicate on private networks,"
          + " allow it. If it does not ask and other computers cannot connect, run this in"
          + " PowerShell as administrator:\n    New-NetFirewallRule -DisplayName"
          + " \"JukeANator Stream to Device\" -Direction Inbound -Protocol TCP -LocalPort " + port
          + " -RemoteAddress LocalSubnet -Action Allow");
    } else {
      notes.add("Firewall: if ufw is turned on, allow the home network to connect by running this"
          + " in a terminal:\n    sudo ufw allow from " + subnet + " to any port " + port
          + " proto tcp");
    }
    notes.add("Away from home: set up Caddy or Tailscale as described in"
        + " docs/StreamToDeviceAwayFromHome.md. Never forward port " + port + " on the router.");
    return notes;
  }

  /** {@link #notes} for this computer. */
  static List<String> notesForThisComputer(int port) {
    boolean windows = System.getProperty("os.name", "").toLowerCase(Locale.ROOT)
        .startsWith("windows");
    return notes(port, windows, findHomeNetwork());
  }
}
