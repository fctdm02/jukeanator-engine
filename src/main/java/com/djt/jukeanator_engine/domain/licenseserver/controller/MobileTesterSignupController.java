package com.djt.jukeanator_engine.domain.licenseserver.controller;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import jakarta.servlet.http.HttpServletRequest;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import com.djt.jukeanator_engine.domain.licenseserver.config.LicenseServerProperties;
import com.djt.jukeanator_engine.domain.licenseserver.event.MobileTesterSignupSubmittedEvent;

/**
 * Receives the mobile app tester sign-up form on {@code /mobile_app_testing.html} (master mode)
 * and publishes a {@link MobileTesterSignupSubmittedEvent}, which emails the sign-up to {@code
 * license-server.feedback-recipients}.
 *
 * <p>The old website contact form was removed because bot spam relayed through support@ hurt the
 * server's mail reputation, so this endpoint is guarded: the email goes only to our own recipients
 * (never to the address the visitor typed), a hidden honeypot field silently discards bot posts,
 * and submissions are rate limited per client address and overall. Client addresses are real
 * visitor addresses because production runs with {@code server.forward-headers-strategy: native}
 * behind nginx.
 */
@RestController
@ConditionalOnProperty(name = "app.mode", havingValue = "master")
public class MobileTesterSignupController {

  private static final Logger log = LoggerFactory.getLogger(MobileTesterSignupController.class);

  static final int MAX_PER_ADDRESS_PER_HOUR = 5;
  static final int MAX_TOTAL_PER_DAY = 100;
  private static final int MAX_NAME_LENGTH = 50;
  private static final int MAX_EMAIL_LENGTH = 254;
  private static final Pattern EMAIL = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");
  private static final Set<String> PHONE_TYPES = Set.of("IPHONE", "ANDROID");

  /** The form's JSON body; {@code website} is the hidden honeypot field. */
  public record SignupRequest(String firstName, String lastName, String email, String phoneType,
      String website) {
  }

  private final LicenseServerProperties properties;
  private final ApplicationEventPublisher eventPublisher;
  private final Clock clock;

  private final Map<String, Deque<Instant>> recentByAddress = new HashMap<>();
  private final Deque<Instant> recentOverall = new ArrayDeque<>();

  @Autowired
  public MobileTesterSignupController(LicenseServerProperties properties,
      ApplicationEventPublisher eventPublisher) {
    this(properties, eventPublisher, Clock.systemUTC());
  }

  MobileTesterSignupController(LicenseServerProperties properties,
      ApplicationEventPublisher eventPublisher, Clock clock) {
    this.properties = properties;
    this.eventPublisher = eventPublisher;
    this.clock = clock;
  }

  @PostMapping("/api/mobile-testers/signup")
  public ResponseEntity<String> signup(@RequestBody SignupRequest body,
      HttpServletRequest request) {

    String address = request.getRemoteAddr();
    if (body == null) {
      return badRequest("Please fill in the form.");
    }
    if (body.website() != null && !body.website().isBlank()) {
      log.debug("Discarding mobile tester sign-up with honeypot filled from {}", address);
      return ResponseEntity.noContent().build();
    }

    String firstName = trim(body.firstName());
    String lastName = trim(body.lastName());
    String email = trim(body.email());
    String phoneType = trim(body.phoneType()).toUpperCase(Locale.ROOT);

    if (!validName(firstName)) {
      return badRequest("Please enter your first name (up to " + MAX_NAME_LENGTH
          + " characters).");
    }
    if (!validName(lastName)) {
      return badRequest("Please enter your last name (up to " + MAX_NAME_LENGTH
          + " characters).");
    }
    if (email.length() > MAX_EMAIL_LENGTH || !EMAIL.matcher(email).matches()) {
      return badRequest("Please enter a valid email address.");
    }
    if (!PHONE_TYPES.contains(phoneType)) {
      return badRequest("Please choose iPhone or Android.");
    }
    if (!tryAcquire(address)) {
      log.info("Rate limited mobile tester sign-up from {}", address);
      return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
          .body("Too many sign-ups. Please try again later.");
    }

    log.info("Mobile tester sign-up: {} {} <{}> ({}) from {}", firstName, lastName, email,
        phoneType, address);
    eventPublisher.publishEvent(new MobileTesterSignupSubmittedEvent(
        properties.getFeedbackRecipients(), firstName, lastName, email, phoneType, address));
    return ResponseEntity.noContent().build();
  }

  /** Records a submission if both limits allow it. */
  synchronized boolean tryAcquire(String address) {
    Instant now = clock.instant();
    prune(recentOverall, now.minus(Duration.ofDays(1)));
    Instant hourAgo = now.minus(Duration.ofHours(1));
    for (Iterator<Deque<Instant>> it = recentByAddress.values().iterator(); it.hasNext();) {
      Deque<Instant> times = it.next();
      prune(times, hourAgo);
      if (times.isEmpty()) {
        it.remove();
      }
    }
    String key = address == null ? "" : address;
    Deque<Instant> forAddress = recentByAddress.computeIfAbsent(key, k -> new ArrayDeque<>());
    if (forAddress.size() >= MAX_PER_ADDRESS_PER_HOUR
        || recentOverall.size() >= MAX_TOTAL_PER_DAY) {
      if (forAddress.isEmpty()) {
        recentByAddress.remove(key);
      }
      return false;
    }
    forAddress.addLast(now);
    recentOverall.addLast(now);
    return true;
  }

  private static void prune(Deque<Instant> times, Instant cutoff) {
    while (!times.isEmpty() && !times.peekFirst().isAfter(cutoff)) {
      times.removeFirst();
    }
  }

  private static boolean validName(String name) {
    return !name.isEmpty() && name.length() <= MAX_NAME_LENGTH && name.indexOf('\r') < 0
        && name.indexOf('\n') < 0;
  }

  private static String trim(String value) {
    return value == null ? "" : value.trim();
  }

  private static ResponseEntity<String> badRequest(String message) {
    return ResponseEntity.badRequest().body(message);
  }
}
