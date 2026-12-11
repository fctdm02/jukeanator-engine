package com.djt.jukeanator_engine.domain.useractivity.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Set;
import com.djt.jukeanator_engine.domain.useractivity.model.UserActivityQuery;
import com.djt.jukeanator_engine.domain.useractivity.model.UserActivityRecord;
import com.djt.jukeanator_engine.domain.useractivity.model.UserActivitySource;
import com.djt.jukeanator_engine.domain.useractivity.model.UserActivityType;

/**
 * {@link UserActivityRepository#findActivity} behaviour shared by the JPA and filesystem
 * repository tests: activity across locations and days, filtered and newest first.
 */
final class FindActivityFixture {

  private FindActivityFixture() {}

  static void assertFindActivity(UserActivityRepository repository) {

    Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
    UserActivityRecord swing = new UserActivityRecord(Integer.valueOf(1),
        UserActivitySource.SWING_UI, "LOCAL", UserActivityType.SEARCH_QUERY,
        now.minus(3, ChronoUnit.DAYS), Map.of("query", "abba"), "a-1");
    UserActivityRecord anonymousWeb = new UserActivityRecord(Integer.valueOf(2),
        UserActivitySource.WEB, UserActivityRecord.ANONYMOUS_USERNAME,
        UserActivityType.HOME_VIEWED, now.minus(2, ChronoUnit.DAYS), Map.of(), "a-2",
        "203.0.113.7", "Mozilla/5.0 Chrome");
    UserActivityRecord appSignIn = new UserActivityRecord(null, UserActivitySource.MOBILE_APP,
        "Pat@Example.com", UserActivityType.SIGN_IN, now.minus(1, ChronoUnit.HOURS), Map.of(),
        "a-3", "198.51.100.20", "Mozilla/5.0 Android; wv");
    UserActivityRecord appQueue = new UserActivityRecord(Integer.valueOf(2),
        UserActivitySource.MOBILE_APP, "Pat@Example.com", UserActivityType.QUEUE_SONG_ADDED,
        now.minus(1, ChronoUnit.MINUTES), Map.of("albumId", 5, "songId", 6), "a-4",
        "198.51.100.20", "Mozilla/5.0 Android; wv");
    for (UserActivityRecord record : List.of(swing, anonymousWeb, appSignIn, appQueue)) {
      repository.record(record);
    }

    // Everything, newest first, across locations (including none) and days.
    assertEquals(List.of("a-4", "a-3", "a-2", "a-1"),
        ids(repository.findActivity(query(null, Set.of(), null, null, null, null, 10))));
    // The limit keeps the newest.
    assertEquals(List.of("a-4", "a-3"),
        ids(repository.findActivity(query(null, Set.of(), null, null, null, null, 2))));
    // By location.
    assertEquals(List.of("a-4", "a-2"), ids(repository.findActivity(
        query(Integer.valueOf(2), Set.of(), null, null, null, null, 10))));
    // By source.
    assertEquals(List.of("a-2", "a-1"), ids(repository.findActivity(query(null,
        Set.of(UserActivitySource.WEB, UserActivitySource.SWING_UI), null, null, null, null,
        10))));
    // By part of the username, ignoring case.
    assertEquals(List.of("a-4", "a-3"), ids(repository.findActivity(
        query(null, Set.of(), "pat@example", null, null, null, 10))));
    // By part of the IP address; the client details come back as recorded.
    List<UserActivityRecord> byAddress = repository.findActivity(
        query(null, Set.of(), null, "203.0.113", null, null, 10));
    assertEquals(List.of("a-2"), ids(byAddress));
    assertEquals("203.0.113.7", byAddress.get(0).clientAddress());
    assertEquals("Mozilla/5.0 Chrome", byAddress.get(0).userAgent());
    // By time: from inclusive, to exclusive.
    assertEquals(List.of("a-3", "a-2"), ids(repository.findActivity(query(null, Set.of(), null,
        null, anonymousWeb.occurredAt(), appQueue.occurredAt(), 10))));
    // Excluding a username (whole name, ignoring case) hides only that user's records.
    assertEquals(List.of("a-2", "a-1"), ids(repository.findActivity(new UserActivityQuery(null,
        Set.of(), null, null, null, null, 10, Set.of("pat@example.com"), Set.of()))));
    // Part of a username excludes nothing.
    assertEquals(List.of("a-4", "a-3", "a-2", "a-1"), ids(repository.findActivity(
        new UserActivityQuery(null, Set.of(), null, null, null, null, 10, Set.of("pat"),
            Set.of()))));
    // Excluding an IP address hides every record from it, signed in or not; records without an
    // address (onsite jukebox) stay.
    assertEquals(List.of("a-4", "a-3", "a-1"), ids(repository.findActivity(new UserActivityQuery(
        null, Set.of(), null, null, null, null, 10, Set.of(), Set.of("203.0.113.7")))));
    // A record is hidden if either its user or its address is excluded; the limit counts only
    // the records left.
    assertEquals(List.of("a-1"), ids(repository.findActivity(new UserActivityQuery(null,
        Set.of(), null, null, null, null, 1, Set.of("PAT@EXAMPLE.COM"),
        Set.of("203.0.113.7")))));
  }

  private static UserActivityQuery query(Integer locationId, Set<UserActivitySource> sources,
      String user, String ip, Instant from, Instant to, int limit) {
    return new UserActivityQuery(locationId, sources, user, ip, from, to, limit);
  }

  private static List<String> ids(List<UserActivityRecord> records) {
    return records.stream().map(UserActivityRecord::activityId).toList();
  }
}
