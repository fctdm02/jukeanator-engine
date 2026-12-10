package com.djt.jukeanator_engine.domain.licenseserver.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;

import com.djt.jukeanator_engine.domain.licenseserver.config.LicenseServerProperties;
import com.djt.jukeanator_engine.domain.licenseserver.controller.MobileTesterSignupController.SignupRequest;
import com.djt.jukeanator_engine.domain.licenseserver.event.MobileTesterSignupSubmittedEvent;

class MobileTesterSignupControllerTest {

  private final List<Object> events = new ArrayList<>();
  private MutableClock clock;
  private MobileTesterSignupController controller;

  @BeforeEach
  void setUp() {
    LicenseServerProperties properties = new LicenseServerProperties();
    properties.setFeedbackRecipients(List.of("support@jukeanator.com"));
    clock = new MutableClock(Instant.parse("2026-12-09T12:00:00Z"));
    controller = new MobileTesterSignupController(properties, events::add, clock);
  }

  @Test
  void validSignup_publishesEventWithTrimmedValues() {
    ResponseEntity<String> response = post(
        new SignupRequest(" Pat ", "Smith", " pat@example.com ", "iphone", ""), "10.0.0.1");

    assertEquals(204, response.getStatusCode().value());
    assertEquals(1, events.size());
    MobileTesterSignupSubmittedEvent event = (MobileTesterSignupSubmittedEvent) events.get(0);
    assertEquals(List.of("support@jukeanator.com"), event.recipients());
    assertEquals("Pat", event.firstName());
    assertEquals("Smith", event.lastName());
    assertEquals("pat@example.com", event.email());
    assertEquals("IPHONE", event.phoneType());
    assertEquals("10.0.0.1", event.remoteAddress());
  }

  @Test
  void honeypot_returnsSuccessWithoutPublishing() {
    ResponseEntity<String> response = post(
        new SignupRequest("Pat", "Smith", "pat@example.com", "ANDROID", "http://spam"),
        "10.0.0.1");

    assertEquals(204, response.getStatusCode().value());
    assertTrue(events.isEmpty());
  }

  @Test
  void invalidFields_areRejected() {
    assertEquals(400, post(new SignupRequest("", "Smith", "pat@example.com", "IPHONE", null),
        "a").getStatusCode().value());
    assertEquals(400, post(new SignupRequest("Pat", "Sm\nith", "pat@example.com", "IPHONE", null),
        "a").getStatusCode().value());
    assertEquals(400, post(new SignupRequest("Pat", "Smith", "not-an-email", "IPHONE", null),
        "a").getStatusCode().value());
    assertEquals(400, post(new SignupRequest("Pat", "Smith", "pat@example.com", "BLACKBERRY",
        null), "a").getStatusCode().value());
    assertEquals(400, post(new SignupRequest("x".repeat(51), "Smith", "pat@example.com",
        "IPHONE", null), "a").getStatusCode().value());
    assertTrue(events.isEmpty());
  }

  @Test
  void perAddressLimit_blocksSixthWithinAnHour_thenAllowsAfterTheHour() {
    for (int i = 0; i < MobileTesterSignupController.MAX_PER_ADDRESS_PER_HOUR; i++) {
      assertEquals(204, post(valid(), "10.0.0.1").getStatusCode().value());
    }
    assertEquals(429, post(valid(), "10.0.0.1").getStatusCode().value());
    assertEquals(204, post(valid(), "10.0.0.2").getStatusCode().value());

    clock.advance(Duration.ofMinutes(61));
    assertEquals(204, post(valid(), "10.0.0.1").getStatusCode().value());
  }

  @Test
  void overallDailyLimit_blocksAcrossAddresses() {
    for (int i = 0; i < MobileTesterSignupController.MAX_TOTAL_PER_DAY; i++) {
      assertEquals(204, post(valid(), "10.0.1." + i).getStatusCode().value());
    }
    assertEquals(429, post(valid(), "10.0.2.1").getStatusCode().value());

    clock.advance(Duration.ofHours(25));
    assertEquals(204, post(valid(), "10.0.2.1").getStatusCode().value());
  }

  private static SignupRequest valid() {
    return new SignupRequest("Pat", "Smith", "pat@example.com", "ANDROID", null);
  }

  private ResponseEntity<String> post(SignupRequest body, String remoteAddress) {
    MockHttpServletRequest request = new MockHttpServletRequest("POST",
        "/api/mobile-testers/signup");
    request.setRemoteAddr(remoteAddress);
    return controller.signup(body, request);
  }

  private static final class MutableClock extends Clock {
    private Instant now;

    MutableClock(Instant now) {
      this.now = now;
    }

    void advance(Duration duration) {
      now = now.plus(duration);
    }

    @Override
    public ZoneId getZone() {
      return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(ZoneId zone) {
      return this;
    }

    @Override
    public Instant instant() {
      return now;
    }
  }
}
