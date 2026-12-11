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
 * @param excludedUsernames hide activity of these usernames (whole name, ignoring case)
 * @param excludedClientAddresses hide activity from these client IP addresses (exact match)
 */
public record UserActivityQuery(Integer locationId, Set<UserActivitySource> sources,
    String usernameContains, String clientAddressContains, Instant from, Instant to, int limit,
    Set<String> excludedUsernames, Set<String> excludedClientAddresses) {

  public UserActivityQuery {
    sources = sources == null ? Set.of() : Set.copyOf(sources);
    usernameContains = blankToNull(usernameContains);
    clientAddressContains = blankToNull(clientAddressContains);
    excludedUsernames = normalize(excludedUsernames, true);
    excludedClientAddresses = normalize(excludedClientAddresses, false);
  }

  /** A query that excludes nothing. */
  public UserActivityQuery(Integer locationId, Set<UserActivitySource> sources,
      String usernameContains, String clientAddressContains, Instant from, Instant to,
      int limit) {
    this(locationId, sources, usernameContains, clientAddressContains, from, to, limit, null,
        null);
  }

  /** True if {@code record} passes every filter. */
  public boolean matches(UserActivityRecord record) {
    if (record.username() != null && excludedUsernames.contains(
        record.username().toLowerCase(java.util.Locale.ROOT))) {
      return false;
    }
    if (record.clientAddress() != null
        && excludedClientAddresses.contains(record.clientAddress())) {
      return false;
    }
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

  private static Set<String> normalize(Set<String> values, boolean lowerCase) {
    if (values == null) {
      return Set.of();
    }
    return values.stream().filter(v -> v != null && !v.isBlank()).map(String::strip)
        .map(v -> lowerCase ? v.toLowerCase(java.util.Locale.ROOT) : v)
        .collect(java.util.stream.Collectors.toUnmodifiableSet());
  }

  private static String blankToNull(String value) {
    return value == null || value.isBlank() ? null : value.strip();
  }
}
