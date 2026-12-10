package com.djt.jukeanator_engine.domain.useractivity.model;

import java.time.Instant;
import java.util.Map;

/**
 * One captured user-activity event, ready to hand to {@link
 * com.djt.jukeanator_engine.domain.useractivity.repository.UserActivityRepository#record}. Not
 * JPA-mapped itself -- {@code UserActivityRepositoryJpaImpl} converts it to/from {@link
 * UserActivityEntity}, and {@code UserActivityRepositoryFileSystemImpl} serializes it directly to
 * JSON.
 *
 * @param locationId the physical jukebox location this activity happened at ({@code null} for
 *        Web/Mobile activity not tied to a location, e.g. signing in on master)
 * @param source which UI the activity originated from
 * @param username the acting user -- {@code SongQueueService.LOCAL_USERNAME} for Swing/local
 *        activity, the authenticated user's email for mobile/web activity, {@link
 *        #ANONYMOUS_USERNAME} for mobile/web activity of a visitor who is not signed in
 * @param activityType what kind of activity this is
 * @param occurredAt when the activity happened
 * @param details activity-specific attributes (e.g. tab name, search query, artist/album/song id)
 *        -- shape varies by {@code activityType}, never {@code null} (empty map when there's
 *        nothing further to capture)
 * @param activityId a UUID minted by {@code UserActivityServiceImpl} when the activity is
 *        captured -- the slave-to-master mirror's idempotency key. {@code null} only for records
 *        written before it existed (the mirror derives a stable stand-in for those; see {@code
 *        UserActivityRepository#findPendingMasterSync}).
 * @param clientAddress the client's IP address for Web/Mobile activity (behind nginx, the real
 *        client address via {@code server.forward-headers-strategy}); {@code null} for Swing
 *        activity and for records written before it was captured
 * @param userAgent the client's {@code User-Agent} header for Web/Mobile activity, truncated to
 *        {@link #MAX_USER_AGENT_LENGTH}; {@code null} otherwise
 */
public record UserActivityRecord(Integer locationId, UserActivitySource source, String username,
    UserActivityType activityType, Instant occurredAt, Map<String, Object> details,
    String activityId, String clientAddress, String userAgent) {

  /** {@link #username} of a Web/Mobile visitor who is not signed in. */
  public static final String ANONYMOUS_USERNAME = "(anonymous)";

  /** Column size of {@code user_activity.user_agent}. */
  public static final int MAX_USER_AGENT_LENGTH = 512;

  /** Column size of {@code user_activity.client_address} (an IPv6 address fits). */
  public static final int MAX_CLIENT_ADDRESS_LENGTH = 45;

  public UserActivityRecord {
    clientAddress = truncate(clientAddress, MAX_CLIENT_ADDRESS_LENGTH);
    userAgent = truncate(userAgent, MAX_USER_AGENT_LENGTH);
  }

  /** A record with no client information (Swing activity). */
  public UserActivityRecord(Integer locationId, UserActivitySource source, String username,
      UserActivityType activityType, Instant occurredAt, Map<String, Object> details,
      String activityId) {
    this(locationId, source, username, activityType, occurredAt, details, activityId, null, null);
  }

  /** A record with no {@code activityId} yet and no client information. */
  public UserActivityRecord(Integer locationId, UserActivitySource source, String username,
      UserActivityType activityType, Instant occurredAt, Map<String, Object> details) {
    this(locationId, source, username, activityType, occurredAt, details, null);
  }

  /** This same record, attributed to {@code newLocationId} and carrying {@code newActivityId}. */
  public UserActivityRecord with(Integer newLocationId, String newActivityId) {
    return new UserActivityRecord(newLocationId, source, username, activityType, occurredAt,
        details, newActivityId, clientAddress, userAgent);
  }

  private static String truncate(String value, int maxLength) {
    return value != null && value.length() > maxLength ? value.substring(0, maxLength) : value;
  }
}
