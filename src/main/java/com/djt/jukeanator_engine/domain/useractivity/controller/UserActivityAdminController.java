package com.djt.jukeanator_engine.domain.useractivity.controller;

import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import com.djt.jukeanator_engine.domain.location.dto.LocationSummaryDto;
import com.djt.jukeanator_engine.domain.location.service.LocationService;
import com.djt.jukeanator_engine.domain.songlibrary.service.SongLibraryService;
import com.djt.jukeanator_engine.domain.useractivity.config.ActivityExclusionStore;
import com.djt.jukeanator_engine.domain.useractivity.config.ActivityExclusionStore.ActivityExclusions;
import com.djt.jukeanator_engine.domain.useractivity.model.UserActivityQuery;
import com.djt.jukeanator_engine.domain.useractivity.model.UserActivityRecord;
import com.djt.jukeanator_engine.domain.useractivity.model.UserActivitySource;
import com.djt.jukeanator_engine.domain.useractivity.service.UserActivityService;
import com.djt.jukeanator_engine.domain.useractivity.web.HostnameResolver;

/**
 * User activity administration (ADMIN role; see {@code SecurityConfig}). Used by the {@code
 * /admin/activity.html} page: onsite (Swing UI) activity mirrored from every jukebox, and Web /
 * native app activity with the client's IP address, hostname and, when signed in, username.
 */
@RestController
@RequestMapping("/api/admin/activity")
public class UserActivityAdminController {

  private static final Logger log = LoggerFactory.getLogger(UserActivityAdminController.class);

  static final int DEFAULT_LIMIT = 200;
  static final int MAX_LIMIT = 2000;

  /** How long one page view may wait on reverse-DNS lookups of the addresses it shows. */
  private static final Duration HOSTNAME_BUDGET = Duration.ofSeconds(3);

  /**
   * One activity record as the page shows it.
   *
   * @param locationName {@code null} when the location is unknown here or there is none
   * @param clientHost reverse-DNS name of {@code clientAddress}; {@code null} if it has none or
   *        it did not resolve in time
   */
  public record ActivityDto(Instant occurredAt, UserActivitySource source, String username,
      boolean signedIn, Integer locationId, String locationName, String activityType,
      Map<String, Object> details, String clientAddress, String clientHost, String userAgent) {
  }

  /** A location for the page's location filter. */
  public record LocationOptionDto(Integer locationId, String name) {
  }

  static final int MAX_EXCLUSIONS = 50;
  static final int MAX_EXCLUSION_LENGTH = 254;

  private final UserActivityService userActivityService;
  private final ObjectProvider<LocationService> locationService;
  private final ActivityExclusionStore exclusionStore;
  private final ObjectProvider<SongLibraryService> songLibraryService;
  private final HostnameResolver hostnameResolver = new HostnameResolver(HOSTNAME_BUDGET);

  public UserActivityAdminController(UserActivityService userActivityService,
      ObjectProvider<LocationService> locationService, ActivityExclusionStore exclusionStore,
      ObjectProvider<SongLibraryService> songLibraryService) {
    this.userActivityService = userActivityService;
    this.locationService = locationService;
    this.exclusionStore = exclusionStore;
    this.songLibraryService = songLibraryService;
  }

  /** The users and IP addresses hidden by "Hide internal activity". */
  @GetMapping("/exclusions")
  public ActivityExclusions exclusions() {
    return exclusionStore.load();
  }

  /** Replaces the users and IP addresses hidden by "Hide internal activity". */
  @PutMapping("/exclusions")
  public ActivityExclusions saveExclusions(@RequestBody ActivityExclusions exclusions) {
    ActivityExclusions cleaned = new ActivityExclusions(
        clean("usernames", exclusions.usernames(), true),
        clean("clientAddresses", exclusions.clientAddresses(), false));
    exclusionStore.save(cleaned);
    return cleaned;
  }

  private static List<String> clean(String name, List<String> values, boolean lowerCase) {
    List<String> cleaned = values.stream().filter(Objects::nonNull).map(String::strip)
        .filter(v -> !v.isEmpty())
        .map(v -> lowerCase ? v.toLowerCase(Locale.ROOT) : v)
        .distinct().toList();
    if (cleaned.size() > MAX_EXCLUSIONS) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
          "At most " + MAX_EXCLUSIONS + " " + name + " can be excluded");
    }
    if (cleaned.stream().anyMatch(v -> v.length() > MAX_EXCLUSION_LENGTH)) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
          "Each of " + name + " must be at most " + MAX_EXCLUSION_LENGTH + " characters");
    }
    return cleaned;
  }

  /**
   * Activity newest first.
   *
   * @param source comma-separated {@link UserActivitySource} names; blank for every source
   * @param user case-insensitive part of the username
   * @param ip part of the client IP address
   * @param locationId one location only
   * @param from ISO-8601 instant, inclusive
   * @param to ISO-8601 instant, exclusive
   * @param limit at most this many records (capped at {@value #MAX_LIMIT})
   * @param resolveHosts look up hostnames of the client addresses shown
   * @param hideInternal leave out activity of the users and IP addresses in the stored
   *        exclusion list (see {@link #exclusions()})
   */
  @GetMapping
  public List<ActivityDto> findActivity(@RequestParam(required = false) String source,
      @RequestParam(required = false) String user, @RequestParam(required = false) String ip,
      @RequestParam(required = false) Integer locationId,
      @RequestParam(required = false) String from, @RequestParam(required = false) String to,
      @RequestParam(defaultValue = "" + DEFAULT_LIMIT) int limit,
      @RequestParam(defaultValue = "true") boolean resolveHosts,
      @RequestParam(defaultValue = "false") boolean hideInternal) {

    ActivityExclusions exclusions = hideInternal ? exclusionStore.load()
        : new ActivityExclusions(List.of(), List.of());
    UserActivityQuery query = new UserActivityQuery(locationId, parseSources(source), user, ip,
        parseInstant("from", from), parseInstant("to", to), Math.clamp(limit, 1, MAX_LIMIT),
        Set.copyOf(exclusions.usernames()), Set.copyOf(exclusions.clientAddresses()));
    List<UserActivityRecord> records = userActivityService.findActivity(query);

    Map<Integer, String> locationNames = locationNames();
    Map<String, String> hosts = resolveHosts
        ? hostnameResolver.resolve(records.stream().map(UserActivityRecord::clientAddress)
            .filter(Objects::nonNull).distinct().toList())
        : Map.of();

    ActivityNameResolver names = new ActivityNameResolver(songLibraryService.getIfAvailable());

    return records.stream().map(r -> new ActivityDto(r.occurredAt(), r.source(), r.username(),
        isSignedIn(r), r.locationId(), r.locationId() == null ? null
            : locationNames.get(r.locationId()),
        r.activityType().name(), names.withNames(r.locationId(), r.details()), r.clientAddress(),
        r.clientAddress() == null ? null : hosts.get(r.clientAddress()), r.userAgent()))
        .toList();
  }

  /** The locations for the page's location filter (empty when this instance keeps none). */
  @GetMapping("/locations")
  public List<LocationOptionDto> locations() {
    return locationNames().entrySet().stream()
        .map(e -> new LocationOptionDto(e.getKey(), e.getValue()))
        .sorted((a, b) -> String.CASE_INSENSITIVE_ORDER.compare(a.name(), b.name()))
        .toList();
  }

  // Swing UI activity is recorded under SongQueueService.LOCAL_USERNAME, not a person's account.
  private static boolean isSignedIn(UserActivityRecord record) {
    return record.source() != UserActivitySource.SWING_UI && record.username() != null
        && !UserActivityRecord.ANONYMOUS_USERNAME.equals(record.username());
  }

  private Map<Integer, String> locationNames() {
    Map<Integer, String> names = new HashMap<>();
    try {
      LocationService service = locationService.getIfAvailable();
      if (service != null) {
        for (LocationSummaryDto location : service.listLocations()) {
          names.put(location.locationId(), location.name());
        }
      }
    } catch (RuntimeException e) {
      log.debug("Location names unavailable for the activity page: {}", e.toString());
    }
    return names;
  }

  private static Set<UserActivitySource> parseSources(String source) {
    Set<UserActivitySource> sources = EnumSet.noneOf(UserActivitySource.class);
    if (source == null || source.isBlank()) {
      return sources;
    }
    for (String name : source.split(",")) {
      if (name.isBlank()) {
        continue;
      }
      try {
        sources.add(UserActivitySource.valueOf(name.strip().toUpperCase(Locale.ROOT)));
      } catch (IllegalArgumentException e) {
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown source: " + name);
      }
    }
    return sources;
  }

  private static Instant parseInstant(String name, String value) {
    if (value == null || value.isBlank()) {
      return null;
    }
    try {
      return Instant.parse(value.strip());
    } catch (DateTimeParseException e) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
          "'" + name + "' must be an ISO-8601 instant, e.g. 2026-12-10T05:00:00Z");
    }
  }
}
