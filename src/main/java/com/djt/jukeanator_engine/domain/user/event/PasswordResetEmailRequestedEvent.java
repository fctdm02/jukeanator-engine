package com.djt.jukeanator_engine.domain.user.event;

import java.time.Instant;

/**
 * Published by {@code UserServiceImpl} when a patron asks to recover their password.
 * {@code resetUrl} carries the raw token, so this event must never be logged or persisted.
 */
public record PasswordResetEmailRequestedEvent(String emailAddress, String firstName,
    String resetUrl, Instant expiresAt) {
}
