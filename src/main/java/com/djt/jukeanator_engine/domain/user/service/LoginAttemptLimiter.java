package com.djt.jukeanator_engine.domain.user.service;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.djt.jukeanator_engine.domain.user.exception.TooManyLoginAttemptsException;

/**
 * Protects sign-in against password guessing. Failures are counted per email address and client
 * address together, per client address, and per email address; reaching any limit blocks further
 * attempts for {@link #BLOCK_DURATION}. Attempts made during a block are refused before the password
 * is checked and do not extend it.
 *
 * <p>
 * Blocks always clear by themselves: a permanent account lock would let anyone lock a patron out.
 * Everything is kept in memory, so a restart clears it.
 *
 * <p>
 * Usage: {@link #begin} reserves the attempt before the password check, so that parallel requests
 * cannot exceed a limit; the returned {@link Attempt} is then marked succeeded or failed. Closing
 * one that is neither (an unexpected error) counts nothing.
 */
public class LoginAttemptLimiter {

  private static final Logger log = LoggerFactory.getLogger(LoginAttemptLimiter.class);

  static final int MAX_FAILURES_PER_EMAIL_AND_ADDRESS = 5;
  static final int MAX_FAILURES_PER_ADDRESS = 20;
  static final int MAX_FAILURES_PER_EMAIL = 50;
  static final Duration BLOCK_DURATION = Duration.ofMinutes(15);

  /** Bounds the memory an attack can use; the longest-tracked key is dropped to make room. */
  static final int MAX_TRACKED_KEYS = 50_000;

  private static final Duration IN_FLIGHT_RETRY = Duration.ofSeconds(5);
  private static final Duration CLEANUP_INTERVAL = Duration.ofMinutes(1);

  private enum Limit {
    EMAIL_AND_ADDRESS(MAX_FAILURES_PER_EMAIL_AND_ADDRESS, Duration.ofMinutes(15)),
    ADDRESS(MAX_FAILURES_PER_ADDRESS, Duration.ofMinutes(15)),
    EMAIL(MAX_FAILURES_PER_EMAIL, Duration.ofHours(1));

    private final int maxFailures;
    private final Duration window;

    Limit(int maxFailures, Duration window) {
      this.maxFailures = maxFailures;
      this.window = window;
    }
  }

  /** What failures are counted against; {@code email} or {@code address} is null if not part of it. */
  private record Key(Limit limit, String email, String address) {
  }

  private static final class Counter {

    private final Deque<Instant> failures = new ArrayDeque<>();
    private int inFlight;
    private Instant blockedUntil;

    private void prune(Limit limit, Instant now) {
      Instant cutoff = now.minus(limit.window);
      while (!failures.isEmpty() && !failures.peekFirst().isAfter(cutoff)) {
        failures.removeFirst();
      }
      if (blockedUntil != null && !now.isBefore(blockedUntil)) {
        blockedUntil = null;
      }
    }

    private void clear() {
      failures.clear();
      blockedUntil = null;
    }

    private boolean isIdle() {
      return failures.isEmpty() && inFlight == 0 && blockedUntil == null;
    }
  }

  private final Clock clock;
  private final Map<Key, Counter> counters = new LinkedHashMap<>();
  private Instant nextCleanupAt = Instant.MIN;

  public LoginAttemptLimiter() {
    this(Clock.systemUTC());
  }

  LoginAttemptLimiter(Clock clock) {
    this.clock = clock;
  }

  /**
   * Reserves a sign-in attempt.
   *
   * @param emailAddress as the client sent it; need not belong to an account
   * @param clientAddress the client's IP address
   * @throws TooManyLoginAttemptsException if sign-in is blocked; the password must not be checked
   */
  public synchronized Attempt begin(String emailAddress, String clientAddress) {

    Instant now = clock.instant();
    cleanUp(now);

    String email = emailKey(emailAddress);
    String address = clientAddress == null ? "" : clientAddress;
    String addressKey = addressKey(address);

    List<Key> keys = new ArrayList<>();
    keys.add(new Key(Limit.EMAIL_AND_ADDRESS, email, addressKey));
    keys.add(new Key(Limit.EMAIL, email, null));
    // Behind a proxy on this computer without server.forward-headers-strategy, every visitor
    // appears as loopback, and one person's mistakes would block everyone.
    if (!isLoopback(address)) {
      keys.add(new Key(Limit.ADDRESS, null, addressKey));
    }

    // Checked before anything is stored, so refused attempts use no memory.
    Duration retryAfter = Duration.ZERO;
    for (Key key : keys) {
      Duration wait = waitFor(key, now);
      if (wait.compareTo(retryAfter) > 0) {
        retryAfter = wait;
      }
    }
    if (!retryAfter.isZero()) {
      throw new TooManyLoginAttemptsException(retryAfter);
    }

    Map<Key, Counter> reserved = new LinkedHashMap<>();
    for (Key key : keys) {
      Counter counter = counters.get(key);
      if (counter == null) {
        makeRoom();
        counter = new Counter();
        counters.put(key, counter);
      }
      counter.inFlight++;
      reserved.put(key, counter);
    }
    return new Attempt(reserved, forLog(emailAddress), forLog(address));
  }

  /** Forgets every failure and block on {@code emailAddress}, e.g. after a password reset. */
  public synchronized void clear(String emailAddress) {

    String email = emailKey(emailAddress);
    counters.forEach((key, counter) -> {
      if (email.equals(key.email())) {
        counter.clear();
      }
    });
  }

  synchronized int trackedKeys() {
    return counters.size();
  }

  /** Zero when {@code key} allows another attempt. */
  private Duration waitFor(Key key, Instant now) {

    Counter counter = counters.get(key);
    if (counter == null) {
      return Duration.ZERO;
    }
    counter.prune(key.limit(), now);
    if (counter.blockedUntil != null) {
      return Duration.between(now, counter.blockedUntil);
    }
    return counter.failures.size() + counter.inFlight >= key.limit().maxFailures
        ? IN_FLIGHT_RETRY
        : Duration.ZERO;
  }

  private void cleanUp(Instant now) {

    if (now.isBefore(nextCleanupAt)) {
      return;
    }
    nextCleanupAt = now.plus(CLEANUP_INTERVAL);
    counters.entrySet().removeIf(entry -> {
      entry.getValue().prune(entry.getKey().limit(), now);
      return entry.getValue().isIdle();
    });
  }

  private void makeRoom() {

    Iterator<Counter> oldestFirst = counters.values().iterator();
    while (counters.size() >= MAX_TRACKED_KEYS && oldestFirst.hasNext()) {
      if (oldestFirst.next().inFlight == 0) {
        oldestFirst.remove();
      }
    }
  }

  private static String emailKey(String emailAddress) {

    String email = emailAddress == null ? "" : AccountValidator.normalizeEmail(emailAddress);
    // No account has a longer address, so cutting it only bounds memory.
    return email.length() > AccountValidator.MAX_EMAIL_LENGTH
        ? email.substring(0, AccountValidator.MAX_EMAIL_LENGTH)
        : email;
  }

  /** An IPv6 client usually controls its whole /64 network, so that is what is counted. */
  private static String addressKey(String address) {

    InetAddress ipv6 = parseIfColons(address);
    if (ipv6 == null) {
      return address;
    }
    byte[] bytes = ipv6.getAddress();
    if (bytes.length != 16) {
      return ipv6.getHostAddress(); // an IPv4 address written as ::ffff:a.b.c.d
    }
    StringBuilder network = new StringBuilder();
    for (int i = 0; i < 8; i++) {
      network.append(String.format("%02x", bytes[i]));
    }
    return network.append("/64").toString();
  }

  private static boolean isLoopback(String address) {

    InetAddress ipv6 = parseIfColons(address);
    return ipv6 == null ? address.startsWith("127.") : ipv6.isLoopbackAddress();
  }

  /** Null unless a valid IPv6 literal. The colon guarantees getByName never does a DNS lookup. */
  private static InetAddress parseIfColons(String address) {

    if (address.indexOf(':') < 0) {
      return null;
    }
    int scope = address.indexOf('%');
    try {
      return InetAddress.getByName(scope < 0 ? address : address.substring(0, scope));
    } catch (UnknownHostException e) {
      return null;
    }
  }

  /** Client-supplied text, made safe for a single log line. */
  static String forLog(String value) {

    if (value == null) {
      return "";
    }
    String shortened = value.length() > AccountValidator.MAX_EMAIL_LENGTH
        ? value.substring(0, AccountValidator.MAX_EMAIL_LENGTH)
        : value;
    return shortened.replaceAll("[\\p{Cntrl}\\u0085\\u2028\\u2029]", "_");
  }

  /** One reserved sign-in attempt. Only the first outcome reported counts. */
  public final class Attempt implements AutoCloseable {

    private final Map<Key, Counter> reserved;
    private final String email;
    private final String address;
    private boolean settled;

    private Attempt(Map<Key, Counter> reserved, String email, String address) {
      this.reserved = reserved;
      this.email = email;
      this.address = address;
    }

    /**
     * The password was right: forgets this email address's failures from this client address. The
     * client address's own count stays, or an attacker could reset it by signing in to an account
     * of their own.
     */
    public void succeeded() {
      synchronized (LoginAttemptLimiter.this) {
        if (settle()) {
          reserved.forEach((key, counter) -> {
            if (key.limit() == Limit.EMAIL_AND_ADDRESS) {
              counter.clear();
            }
          });
        }
      }
    }

    /** The email address or password was wrong. */
    public void failed() {
      synchronized (LoginAttemptLimiter.this) {
        if (!settle()) {
          return;
        }
        log.info("Failed sign-in for [{}] from {}", email, address);
        Instant now = clock.instant();
        reserved.forEach((key, counter) -> {
          counter.prune(key.limit(), now);
          if (counter.blockedUntil != null) {
            return;
          }
          counter.failures.addLast(now);
          if (counter.failures.size() >= key.limit().maxFailures) {
            counter.failures.clear();
            counter.blockedUntil = now.plus(BLOCK_DURATION);
            log.warn("[SECURITY] Sign-in blocked for {} minutes by the {} limit ({} failures); "
                + "last attempt was for [{}] from {}", BLOCK_DURATION.toMinutes(), key.limit(),
                key.limit().maxFailures, email, address);
          }
        });
      }
    }

    @Override
    public void close() {
      synchronized (LoginAttemptLimiter.this) {
        settle();
      }
    }

    private boolean settle() {
      if (settled) {
        return false;
      }
      settled = true;
      reserved.values().forEach(counter -> counter.inFlight--);
      return true;
    }
  }
}
