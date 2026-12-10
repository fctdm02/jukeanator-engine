package com.djt.jukeanator_engine.domain.useractivity.model;

import java.time.Instant;
import java.util.Set;

/**
 * Filters for the activity administration page (see {@code UserActivityAdminController}). Every
 * filter is optional: {@code null} (or an empty set / blank text) matches everything.
 *
 * @param locationId only this location's activity
 * @param sources only activity from these UIs
 * @param usernameContains case-insensitive substring of the username
 * @param clientAddressContains substring of the client IP address
 * @param from only activity at or after this instant
 * @param to only activity strictly before this instant
 * @param limit the most records to return, newest first
 */
public record UserActivityQuery(Integer locationId, Set<UserActivitySource> sources,
    String usernameContains, String clientAddressContains, Instant from, Instant to, int limit) {

  public UserActivityQuery {
    sources = sources == null ? Set.of() : Set.copyOf(sources);
    usernameContains = blankToNull(usernameContains);
    clientAddressContains = blankToNull(clientAddressContains);
  }

  /** True if {@code record} passes every filter. */
  public boolean matches(UserActivityRecord record) {
    if (locationId != null && !locationId.equals(record.locationId())) {
      return false;
    }
    if (!sources.isEmpty() && !sources.contains(record.source())) {
      return false;
    }
    if (usernameContains != null && (record.username() == null || !record.username()
        .toLowerCase(java.util.Locale.ROOT).contains(usernameContains.toLowerCase(
            java.util.Locale.ROOT)))) {
      return false;
    }
    if (clientAddressContains != null && (record.clientAddress() == null
        || !record.clientAddress().contains(clientAddressContains))) {
      return false;
    }
    if (from != null && record.occurredAt().isBefore(from)) {
      return false;
    }
    return to == null || record.occurredAt().isBefore(to);
  }

  private static String blankToNull(String value) {
    return value == null || value.isBlank() ? null : value.strip();
  }
}
