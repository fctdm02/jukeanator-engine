package com.djt.jukeanator_engine.domain.licenseserver.event;

import java.util.List;

/**
 * Published by {@code MobileTesterSignupController} when someone signs up on
 * {@code /mobile_app_testing.html} to test the mobile app. {@code recipients} comes from {@code
 * license-server.feedback-recipients}; {@code phoneType} is {@code IPHONE} or {@code ANDROID}.
 */
public record MobileTesterSignupSubmittedEvent(List<String> recipients, String firstName,
    String lastName, String email, String phoneType, String remoteAddress) {

  public MobileTesterSignupSubmittedEvent {
    recipients = recipients == null ? List.of() : List.copyOf(recipients);
  }
}
