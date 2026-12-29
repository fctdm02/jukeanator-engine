package com.djt.jukeanator_engine.domain.user.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.Test;

import com.djt.jukeanator_engine.domain.user.exception.TooManyLoginAttemptsException;

class LoginAttemptLimiterTest {

  private static final String EMAIL = "jane@example.com";
  private static final String ADDRESS = "203.0.113.7";

  private final MutableClock clock = new MutableClock();
  private final LoginAttemptLimiter limiter = new LoginAttemptLimiter(clock);

  @Test
  void fiveFailuresForOneEmailFromOneAddress_blockThatPairOnly() {

    fail(5, EMAIL, ADDRESS);

    TooManyLoginAttemptsException e = assertBlocked(EMAIL, ADDRESS);
    assertEquals(900, e.getRetryAfterSeconds());
    assertTrue(e.getMessage().contains("in 15 minutes"), e.getMessage());
    assertBlocked("  JANE@Example.com ", ADDRESS);

    assertAllowed(EMAIL, "203.0.113.8");
    assertAllowed("john@example.com", ADDRESS);
  }

  @Test
  void aBlockEndsAfterFifteenMinutes_andAttemptsDuringItDoNotExtendIt() {

    fail(5, EMAIL, ADDRESS);
    clock.advance(Duration.ofMinutes(14).plusSeconds(30));
    TooManyLoginAttemptsException e = assertBlocked(EMAIL, ADDRESS);
    assertEquals(30, e.getRetryAfterSeconds());
    assertTrue(e.getMessage().contains("in 1 minute,"), e.getMessage());

    clock.advance(Duration.ofSeconds(30));
    // The count starts over too.
    fail(4, EMAIL, ADDRESS);
    assertAllowed(EMAIL, ADDRESS);
  }

  @Test
  void failuresOlderThanTheWindowDoNotCount() {

    fail(4, EMAIL, ADDRESS);
    clock.advance(Duration.ofMinutes(15));
    fail(4, EMAIL, ADDRESS);
    assertAllowed(EMAIL, ADDRESS);
  }

  @Test
  void twentyFailuresFromOneAddress_blockItForEveryEmail() {

    for (int i = 0; i < 20; i++) {
      fail(1, "user" + i + "@example.com", ADDRESS);
    }
    assertBlocked(EMAIL, ADDRESS);
    assertAllowed(EMAIL, "203.0.113.8");
  }

  @Test
  void fiftyFailuresForOneEmail_blockItFromEveryAddress() {

    for (int i = 0; i < 50; i++) {
      fail(1, EMAIL, "198.51.100." + i);
      clock.advance(Duration.ofMinutes(1));
    }
    assertBlocked(EMAIL, ADDRESS);
    assertAllowed("john@example.com", ADDRESS);
  }

  @Test
  void success_forgetsTheEmailsFailuresFromThatAddress_butNotTheAddressCount() {

    for (int i = 0; i < 4; i++) {
      fail(4, EMAIL, ADDRESS);
      succeed(EMAIL, ADDRESS);
    }
    fail(4, "john@example.com", ADDRESS);

    assertBlocked(EMAIL, ADDRESS); // 20 failures from the address, despite the successes
  }

  @Test
  void clear_endsEveryBlockOnTheEmail() {

    fail(5, EMAIL, ADDRESS);
    for (int i = 0; i < 45; i++) {
      fail(1, EMAIL, "198.51.100." + i);
    }
    assertBlocked(EMAIL, "203.0.113.8");

    limiter.clear("Jane@Example.com");

    assertAllowed(EMAIL, ADDRESS);
    assertAllowed(EMAIL, "203.0.113.8");
  }

  @Test
  void loopbackHasNoAddressWideLimit_butStillThePerEmailOne() {

    for (String loopback : List.of("127.0.0.1", "0:0:0:0:0:0:0:1", "::1")) {
      for (int i = 0; i < 30; i++) {
        fail(1, "user" + i + "@" + loopback.length() + ".example.com", loopback);
      }
      assertAllowed(EMAIL, loopback);
    }
    fail(5, EMAIL, "127.0.0.1");
    assertBlocked(EMAIL, "127.0.0.1");
  }

  @Test
  void ipv6AddressesInOneNetworkCountTogether() {

    for (int i = 1; i <= 5; i++) {
      fail(1, EMAIL, "2001:db8:1:2::" + i);
    }
    assertBlocked(EMAIL, "2001:db8:1:2:ffff::9%eth0");
    assertAllowed(EMAIL, "2001:db8:1:3::1");
  }

  @Test
  void anAttemptClosedWithoutAnOutcomeCountsNothing() {

    for (int i = 0; i < 100; i++) {
      limiter.begin(EMAIL, ADDRESS).close();
    }
    assertAllowed(EMAIL, ADDRESS);
  }

  @Test
  void parallelAttemptsCannotExceedTheLimit() throws Exception {

    int threads = 40;
    ExecutorService pool = Executors.newFixedThreadPool(threads);
    try {
      CountDownLatch start = new CountDownLatch(1);
      List<Future<Boolean>> results = new ArrayList<>();
      for (int i = 0; i < threads; i++) {
        results.add(pool.submit(() -> {
          start.await();
          try {
            limiter.begin(EMAIL, ADDRESS); // left in flight, as during a password check
            return true;
          } catch (TooManyLoginAttemptsException e) {
            return false;
          }
        }));
      }
      start.countDown();
      int allowed = 0;
      for (Future<Boolean> result : results) {
        allowed += result.get() ? 1 : 0;
      }
      assertEquals(5, allowed);
    } finally {
      pool.shutdownNow();
    }
  }

  @Test
  void memoryIsBounded_andExpiredEntriesAreRemoved() {

    for (int i = 0; i < LoginAttemptLimiter.MAX_TRACKED_KEYS; i++) {
      fail(1, "user" + i + "@example.com", "10." + (i >> 16) + "." + (i >> 8 & 255) + "." + (i & 255));
    }
    assertEquals(LoginAttemptLimiter.MAX_TRACKED_KEYS, limiter.trackedKeys());

    clock.advance(Duration.ofHours(2));
    assertAllowed(EMAIL, ADDRESS);
    assertEquals(3, limiter.trackedKeys());
  }

  @Test
  void nullsAreAccepted_andLogTextCannotForgeALine() {

    fail(1, null, null);
    limiter.clear(null);
    String text = LoginAttemptLimiter.forLog("a@b.c\r\nWARN forged" + "x".repeat(1000));
    assertFalse(text.contains("\n") || text.contains("\r"));
    assertEquals(AccountValidator.MAX_EMAIL_LENGTH, text.length());
  }

  private void fail(int times, String email, String address) {
    for (int i = 0; i < times; i++) {
      try (LoginAttemptLimiter.Attempt attempt = limiter.begin(email, address)) {
        attempt.failed();
      }
    }
  }

  private void succeed(String email, String address) {
    try (LoginAttemptLimiter.Attempt attempt = limiter.begin(email, address)) {
      attempt.succeeded();
    }
  }

  private void assertAllowed(String email, String address) {
    limiter.begin(email, address).close();
  }

  private TooManyLoginAttemptsException assertBlocked(String email, String address) {
    return assertThrows(TooManyLoginAttemptsException.class, () -> limiter.begin(email, address));
  }

  private static final class MutableClock extends Clock {

    private Instant now = Instant.parse("2026-12-29T12:00:00Z");

    private void advance(Duration duration) {
      now = now.plus(duration);
    }

    @Override
    public Instant instant() {
      return now;
    }

    @Override
    public ZoneId getZone() {
      return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(ZoneId zone) {
      return this;
    }
  }
}
