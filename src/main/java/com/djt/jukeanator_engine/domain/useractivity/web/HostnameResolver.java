package com.djt.jukeanator_engine.domain.useractivity.web;

import java.net.InetAddress;
import java.time.Duration;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Reverse-DNS lookups of client IP addresses for the activity administration page, done when the
 * page is viewed rather than when activity is recorded (a lookup can take seconds and most
 * addresses never get looked at). Lookups run in parallel on virtual threads within an overall
 * time budget; an address that does not resolve in time is shown without a hostname this time
 * and looked up again next time. Resolved names (and "no name") are cached, up to {@link
 * #MAX_CACHE_SIZE} addresses.
 */
public class HostnameResolver {

  private static final Logger log = LoggerFactory.getLogger(HostnameResolver.class);

  static final int MAX_CACHE_SIZE = 5000;

  /** Cached "this address has no hostname" (distinguishes it from "not looked up yet"). */
  private static final String NO_NAME = "";

  private final Map<String, String> cache = new ConcurrentHashMap<>();
  private final Duration budget;

  public HostnameResolver(Duration budget) {
    this.budget = budget;
  }

  /**
   * Hostnames of {@code addresses}, keyed by address; an address without a (known) hostname is
   * left out.
   */
  public Map<String, String> resolve(Collection<String> addresses) {

    Map<String, String> result = new LinkedHashMap<>();
    Map<String, Future<String>> pending = new LinkedHashMap<>();

    // Not try-with-resources: close() would wait for lookups that ran out of time (a DNS lookup
    // cannot be interrupted); those threads just finish on their own and are discarded.
    ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
    try {
      for (String address : addresses) {
        if (!isIpLiteral(address) || result.containsKey(address)
            || pending.containsKey(address)) {
          continue;
        }
        String cached = cache.get(address);
        if (cached != null) {
          if (!cached.isEmpty()) {
            result.put(address, cached);
          }
          continue;
        }
        pending.put(address, executor.submit(() -> lookup(address)));
      }

      long deadline = System.nanoTime() + budget.toNanos();
      for (Map.Entry<String, Future<String>> entry : pending.entrySet()) {
        try {
          long remaining = Math.max(0, deadline - System.nanoTime());
          String name = entry.getValue().get(remaining, TimeUnit.NANOSECONDS);
          remember(entry.getKey(), name);
          if (!name.isEmpty()) {
            result.put(entry.getKey(), name);
          }
        } catch (Exception e) {
          entry.getValue().cancel(true);
        }
      }
    } finally {
      executor.shutdownNow();
    }
    return result;
  }

  private void remember(String address, String name) {
    if (cache.size() >= MAX_CACHE_SIZE) {
      cache.clear();
    }
    cache.put(address, name);
  }

  private static String lookup(String address) {
    try {
      // Only a literal IP is ever passed in, so getByName does no forward lookup here.
      InetAddress inetAddress = InetAddress.getByName(address);
      String name = inetAddress.getCanonicalHostName();
      return name == null || name.equals(inetAddress.getHostAddress()) ? NO_NAME : name;
    } catch (Exception e) {
      log.debug("Reverse lookup of {} failed: {}", address, e.toString());
      return NO_NAME;
    }
  }

  /** An IPv4 dotted quad or an IPv6 address -- never a name, which would need a forward lookup. */
  static boolean isIpLiteral(String address) {
    return address != null && !address.isBlank()
        && (address.matches("\\d{1,3}(\\.\\d{1,3}){3}") || address.matches("[0-9A-Fa-f:.%]+")
            && address.contains(":"));
  }
}
