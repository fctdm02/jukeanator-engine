package com.djt.jukeanator_engine.domain.songlibrary.service.utils;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.Semaphore;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.RestClient;
import com.djt.jukeanator_engine.domain.songlibrary.dto.AlbumMetadataDto;
import com.djt.jukeanator_engine.domain.songlibrary.dto.DiscReleaseDto;
import com.djt.jukeanator_engine.domain.songlibrary.dto.DiscTrackDto;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * @author tmyers
 */
public class MusicBrainzClientWrapper {

  private static final Logger log = LoggerFactory.getLogger(MusicBrainzClientWrapper.class);

  private static final String BASE_URL = "https://musicbrainz.org/ws/2";
  public static final String USER_AGENT = "JukeANatorUserAgent/1.0 (tmyers1@yahoo.com)";
  private static final int MAX_RETRIES = 5;
  /** Everything a {@link DiscReleaseDto} needs, in one request. */
  private static final String DISC_INCLUDES =
      "artist-credits+recordings+labels+genres+release-groups";
  private static final int SEARCH_CANDIDATES = 25;

  private RestClient client;
  private Semaphore rateLimiter;
  private ScheduledExecutorService scheduler;
  private boolean isInitialized = false;

  public MusicBrainzClientWrapper() {
    super();
  }

  // =========================================================
  // PUBLIC BLOCKING API (NO EXPLICIT CONCURRENCY)
  // =========================================================
  public List<AlbumMetadataDto> searchForAlbumMetadata(String artistName, String albumName,
      boolean useGenre) {

    return searchForAlbumMetadata(artistName, albumName, useGenre, 1);
  }

  public List<AlbumMetadataDto> searchForAlbumMetadata(String artistName, String albumName,
      boolean useGenre, int limit) {

    if (!isInitialized) {
      initialize();
    }

    log.info("searchForAlbumMetadata(): artist: {}, album: {}, limit: {}", artistName, albumName,
        limit);

    List<AlbumMetadataDto> albumMetadataResults = new ArrayList<>();

    List<AlbumResult> albumResults = lookupAlbum(artistName, albumName, useGenre, limit);
    for (AlbumResult albumResult : albumResults) {

      if (albumResult != null) {

        String genre = albumResult.genre;
        if (genre != null && !genre.trim().isBlank()) {
          genre = GenreNormalizer.normalize(genre);
        }

        String coverArtUrl = albumResult.coverArtUrl;
        if (coverArtUrl == null || coverArtUrl.trim().isBlank()) {
          coverArtUrl = "";
        }

        String recordLabel = albumResult.label;
        if (recordLabel == null || recordLabel.trim().isBlank()) {
          recordLabel = "";
        }

        String releaseDate = "";
        String year = albumResult.releaseDate;
        if (year != null && !year.trim().isBlank()) {

          if (year.length() > 4) {
            releaseDate = year.substring(0, 4);
          } else {
            releaseDate = year;
          }
        }

        boolean hasExplicit = false;
        boolean isEmpty = false;
        if (releaseDate == null || releaseDate.isBlank()) {
          isEmpty = true;
        }

        albumMetadataResults.add(new AlbumMetadataDto(artistName, albumName, recordLabel,
            releaseDate, genre, coverArtUrl, hasExplicit, isEmpty));
      }
    }

    return albumMetadataResults;
  }

  /**
   * Finds the releases of an audio CD. MusicBrainz returns the releases holding this very disc, or,
   * for a disc ID it does not know, those whose track layout is similar.
   *
   * @param discId MusicBrainz disc ID
   * @param toc track layout: first track, last track, lead-out and track offsets, joined by '+'
   * @param trackSeconds length of each audio track, used to pick the right disc of a set
   */
  public List<DiscReleaseDto> lookupByDisc(String discId, String toc,
      List<Integer> trackSeconds) {

    initialize();
    log.info("lookupByDisc(): discId: {}, toc: {}", discId, toc);

    DiscLookupResponse response;
    try {
      response = executeWithRetry(() -> {
        acquireRateLimit();

        return client.get()
            .uri(uriBuilder -> uriBuilder.path("/discid/{discId}").queryParam("toc", toc)
                .queryParam("inc", DISC_INCLUDES).queryParam("cdstubs", "no")
                .queryParam("fmt", "json").build(discId))
            .retrieve().body(DiscLookupResponse.class);
      });
    } catch (HttpClientErrorException.NotFound e) {
      return List.of();
    }

    if (response == null || response.releases == null) {
      return List.of();
    }
    // Only an exact match carries the disc's own ID; a similar-layout result is a plain list.
    boolean exactMatch = discId.equals(response.id);
    return response.releases.stream().map(release -> toDiscRelease(release,
        findMedium(release, discId, trackSeconds), exactMatch)).flatMap(Optional::stream)
        // A popular album has many near-identical releases; the ones with album info come first.
        .sorted(Comparator.comparing((DiscReleaseDto release) -> release.releaseDate().isEmpty()
            || release.recordLabel().isEmpty()))
        .toList();
  }

  /**
   * Text search that also returns the track lists. Releases with a disc of {@code trackCount}
   * tracks come first. Either name may be blank, but not both.
   */
  public List<DiscReleaseDto> searchReleasesWithTracks(String artistName, String albumName,
      List<Integer> trackSeconds, int limit) {

    initialize();
    log.info("searchReleasesWithTracks(): artist: {}, album: {}, tracks: {}", artistName,
        albumName, trackSeconds.size());

    String query = Stream.of(searchTerm("artist", artistName), searchTerm("release", albumName))
        .filter(term -> !term.isEmpty()).reduce((a, b) -> a + " AND " + b).orElse("");
    if (query.isEmpty()) {
      return List.of();
    }

    ReleaseSearchResponse search = executeWithRetry(() -> {
      acquireRateLimit();

      return client.get()
          .uri(uriBuilder -> uriBuilder.path("/release").queryParam("query", "{query}")
              .queryParam("fmt", "json").queryParam("limit", SEARCH_CANDIDATES).build(query))
          .retrieve().body(ReleaseSearchResponse.class);
    });
    if (search == null || search.releases == null) {
      return List.of();
    }

    List<Release> candidates = new ArrayList<>(search.releases);
    // The sort is stable, so within each group MusicBrainz's own ranking is kept.
    candidates.sort(
        Comparator.comparing((Release release) -> !hasMediumOf(release, trackSeconds.size())));

    List<DiscReleaseDto> results = new ArrayList<>();
    for (Release candidate : candidates.subList(0, Math.min(limit, candidates.size()))) {

      Release full = executeWithRetry(() -> {
        acquireRateLimit();

        return client.get()
            .uri(uriBuilder -> uriBuilder.path("/release/{id}").queryParam("inc", DISC_INCLUDES)
                .queryParam("fmt", "json").build(candidate.id))
            .retrieve().body(Release.class);
      });
      if (full != null) {
        toDiscRelease(full, findMedium(full, null, trackSeconds), false).ifPresent(results::add);
      }
    }
    return results;
  }

  private static String searchTerm(String field, String value) {
    if (value == null || value.isBlank()) {
      return "";
    }
    return field + ":\"" + value.strip().replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
  }

  private static boolean hasMediumOf(Release release, int trackCount) {
    return release.media != null
        && release.media.stream().anyMatch(medium -> medium.trackCount == trackCount);
  }

  /** The medium holding the disc ID, else the one whose track count and lengths fit best. */
  private static Medium findMedium(Release release, String discId, List<Integer> trackSeconds) {

    if (release.media == null) {
      return null;
    }
    return release.media.stream().filter(medium -> medium.tracks != null)
        .min(Comparator
            .comparing((Medium medium) -> medium.discs == null
                || medium.discs.stream().noneMatch(disc -> disc.id != null
                    && disc.id.equals(discId)))
            .thenComparing(
                (Medium medium) -> Math.abs(medium.tracks.size() - trackSeconds.size()))
            .thenComparing((Medium medium) -> lengthDifference(medium, trackSeconds)))
        .orElse(null);
  }

  private static long lengthDifference(Medium medium, List<Integer> trackSeconds) {

    long difference = 0;
    for (int i = 0; i < Math.min(medium.tracks.size(), trackSeconds.size()); i++) {
      Long millis = medium.tracks.get(i).length;
      if (millis != null) {
        difference += Math.abs(millis / 1000 - trackSeconds.get(i));
      }
    }
    return difference;
  }

  private static Optional<DiscReleaseDto> toDiscRelease(Release release, Medium medium,
      boolean exactMatch) {

    if (medium == null) {
      return Optional.empty();
    }

    String albumArtist = creditedName(release.artistCredit);
    List<DiscTrackDto> tracks = medium.tracks.stream().map(track -> {
      String trackArtist = creditedName(track.artistCredit);
      return new DiscTrackDto(track.position, trackArtist.isEmpty() ? albumArtist : trackArtist,
          plain(track.title));
    }).toList();

    String label = release.labelInfo == null ? ""
        : release.labelInfo.stream().map(info -> info.label != null ? info.label.name : null)
            .filter(name -> name != null && !name.isBlank()).findFirst().map(
                MusicBrainzClientWrapper::plain).orElse("");

    String genre = topGenre(release.genres).or(() -> release.releaseGroup == null
        ? Optional.empty() : topGenre(release.releaseGroup.genres)).orElse("");

    String date = release.date == null ? "" : release.date;
    int discCount = (int) release.media.stream().filter(m -> m.tracks != null).count();

    return Optional.of(new DiscReleaseDto(release.id, albumArtist, plain(release.title),
        date.length() > 4 ? date.substring(0, 4) : date, label,
        release.country == null ? "" : release.country, genre, coverArtUrl(release),
        Math.max(1, medium.position), discCount, tracks, exactMatch));
  }

  /** The release's own front cover, or its release group's when it has none itself. */
  private static String coverArtUrl(Release release) {

    boolean noFront = release.coverArtArchive != null && !release.coverArtArchive.front;
    if (noFront && release.releaseGroup != null && release.releaseGroup.id != null) {
      return "https://coverartarchive.org/release-group/" + release.releaseGroup.id + "/front";
    }
    return "https://coverartarchive.org/release/" + release.id + "/front";
  }

  private static Optional<String> topGenre(List<Tag> genres) {
    return genres == null ? Optional.empty()
        : genres.stream().filter(genre -> genre.name != null)
            .max(Comparator.comparingInt((Tag genre) -> genre.count)).map(genre -> genre.name);
  }

  private static String creditedName(List<ArtistCredit> credits) {

    if (credits == null) {
      return "";
    }
    StringBuilder name = new StringBuilder();
    for (ArtistCredit credit : credits) {
      name.append(credit.name == null ? "" : credit.name)
          .append(credit.joinPhrase == null ? "" : credit.joinPhrase);
    }
    return plain(name.toString());
  }

  /** MusicBrainz uses typographic quotes and hyphens; plain ones suit file names and searching. */
  private static String plain(String text) {
    return text == null ? ""
        : text.replaceAll("[\u2018\u2019\u02BC]", "'").replaceAll("[\u201C\u201D]", "\"")
            .replaceAll("[\u2010\u2011\u2012\u2013]", "-").replace("\u2026", "...").strip();
  }

  private synchronized void initialize() {

    if (this.isInitialized) {
      return;
    }

    this.rateLimiter = new Semaphore(1);

    this.client =
        RestClient.builder().baseUrl(BASE_URL).defaultHeader("User-Agent", USER_AGENT).build();

    this.scheduler = Executors.newSingleThreadScheduledExecutor();

    this.scheduler.scheduleAtFixedRate(() -> {
      if (rateLimiter.availablePermits() == 0) {
        rateLimiter.release();
      }
    }, 0, 1, TimeUnit.SECONDS);

    this.isInitialized = true;
  }

  private List<AlbumResult> lookupAlbum(String artist, String album, boolean useGenre, int limit) {

    try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {

      return executor.submit(() -> executeLookup(artist, album, useGenre, limit)).get();

    } catch (Exception e) {
      throw new RuntimeException(e);
    }
  }

  // =========================================================
  // CORE LOGIC (SEQUENTIAL INSIDE VIRTUAL THREAD)
  // =========================================================
  private List<AlbumResult> executeLookup(String artist, String album, boolean useGenre,
      int limit) {

    String query = String.format("artist:\"%s\" AND release:\"%s\"", artist, album);

    ReleaseSearchResponse search = executeWithRetry(() -> {
      acquireRateLimit();

      return client.get()
          .uri(uriBuilder -> uriBuilder.path("/release").queryParam("query", query)
              .queryParam("fmt", "json").queryParam("limit", limit).build())
          .retrieve().body(ReleaseSearchResponse.class);
    });

    if (search == null || search.releases == null || search.releases.isEmpty()) {
      return List.of();
    }

    List<AlbumResult> albumResults = new ArrayList<>();
    for (Release release : search.releases) {

      Release full = executeWithRetry(() -> {
        acquireRateLimit();

        return client.get()
            .uri(uriBuilder -> uriBuilder.path("/release/{id}")
                .queryParam("inc", "labels+tags+genres+recordings").queryParam("fmt", "json")
                .build(release.id))
            .retrieve().body(Release.class);
      });

      // label
      String label = null;
      if (full != null && full.labelInfo != null) {
        label = full.labelInfo.stream().map(li -> li.label != null ? li.label.name : null)
            .filter(n -> n != null && !n.isBlank()).findFirst().orElse(null);
      }

      // genre
      String genre = null;
      if (full != null && full.tags != null) {
        genre = full.tags.stream().sorted((a, b) -> Integer.compare(b.count, a.count))
            .map(t -> t.name).findFirst().orElse(null);
      }
      if (useGenre && genre == null) {
        Optional<String> artistMbid = findArtistMbid(artist);
        if (artistMbid.isPresent()) {
          Optional<String> topGenre = getTopGenreByArtist(artistMbid.get());
          if (topGenre.isPresent()) {
            genre = topGenre.get();
          }
        }
      }

      String coverArt = "https://coverartarchive.org/release/" + release.id + "/front";

      albumResults.add(new AlbumResult(release.title, release.date, label, genre, coverArt));

      if (albumResults.size() >= limit) {
        break;
      }
    }
    return albumResults;
  }

  private Optional<String> findArtistMbid(String artistName) {

    ArtistSearchResponse response = executeWithRetry(() -> {
      acquireRateLimit();

      return client
          .get().uri(uriBuilder -> uriBuilder.path("/artist")
              .queryParam("query", "artist:" + artistName).queryParam("fmt", "json").build())
          .retrieve().body(ArtistSearchResponse.class);
    });

    if (response == null || response.artists() == null || response.artists().isEmpty()) {
      return Optional.empty();
    }

    return response.artists().stream().filter(a -> a.name() != null)
        .sorted(
            Comparator.comparing((ArtistSummary a) -> a.name().equalsIgnoreCase(artistName) ? 0 : 1)
                .thenComparing(a -> a.disambiguation() == null ? 1 : 0))
        .map(ArtistSummary::id).findFirst();
  }

  private Optional<String> getTopGenreByArtist(String artistMbid) {

    ArtistResponse response = executeWithRetry(() -> {
      acquireRateLimit();

      return client.get().uri(uriBuilder -> uriBuilder.path("/artist/{mbid}")
          .queryParam("inc", "genres").queryParam("fmt", "json").build(artistMbid)).retrieve()
          .body(ArtistResponse.class);
    });

    if (response == null || response.genres() == null || response.genres().isEmpty()) {
      return Optional.empty();
    }

    return response.genres().stream().filter(g -> g.name() != null && g.count() != null)
        .max(Comparator.comparingInt(Genre::count)).map(Genre::name);
  }

  // =========================================================
  // RATE LIMIT + RETRY
  // =========================================================
  private void acquireRateLimit() {
    try {
      rateLimiter.acquire();
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  private <T> T executeWithRetry(java.util.function.Supplier<T> call) {

    int attempt = 0;

    while (true) {
      try {
        return call.get();

      } catch (HttpServerErrorException.ServiceUnavailable
          | HttpClientErrorException.TooManyRequests ex) {

        attempt++;

        if (attempt > MAX_RETRIES) {
          throw ex;
        }

        long backoff = (long) (500 * Math.pow(2, attempt - 1));
        long jitter = ThreadLocalRandom.current().nextLong(0, 250);

        sleep(backoff + jitter);
      }
    }
  }

  private void sleep(long ms) {
    try {
      Thread.sleep(ms);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  // =========================================================
  // RESULT MODEL
  // =========================================================
  public record AlbumResult(String title, String releaseDate, String label, String genre,
      String coverArtUrl) {
  }
  
  // =========================================================
  // DTOs
  // =========================================================
  @JsonIgnoreProperties(ignoreUnknown = true)
  public static class ReleaseSearchResponse {
    public List<Release> releases;
  }

  @JsonIgnoreProperties(ignoreUnknown = true)
  public static class Release {
    public String id;
    public String title;
    public String date;
    public String country;

    @JsonProperty("artist-credit")
    public List<ArtistCredit> artistCredit;

    public List<Medium> media;

    @JsonProperty("release-group")
    public ReleaseGroup releaseGroup;

    @JsonProperty("cover-art-archive")
    public CoverArtArchive coverArtArchive;

    public List<Tag> genres;

    @JsonProperty("label-info")
    public List<LabelInfo> labelInfo;

    public List<Tag> tags;
  }

  @JsonIgnoreProperties(ignoreUnknown = true)
  public static class DiscLookupResponse {
    public String id;
    public List<Release> releases;
  }

  @JsonIgnoreProperties(ignoreUnknown = true)
  public static class ArtistCredit {
    public String name;

    @JsonProperty("joinphrase")
    public String joinPhrase;
  }

  @JsonIgnoreProperties(ignoreUnknown = true)
  public static class ReleaseGroup {
    public String id;
    public List<Tag> genres;
  }

  @JsonIgnoreProperties(ignoreUnknown = true)
  public static class CoverArtArchive {
    public boolean front;
  }

  @JsonIgnoreProperties(ignoreUnknown = true)
  public static class Medium {
    public int position;

    @JsonProperty("track-count")
    public int trackCount;

    public List<Disc> discs;
    public List<Track> tracks;
  }

  @JsonIgnoreProperties(ignoreUnknown = true)
  public static class Disc {
    public String id;
  }

  @JsonIgnoreProperties(ignoreUnknown = true)
  public static class Track {
    public int position;
    public String title;
    /** Milliseconds; null when unknown. */
    public Long length;

    @JsonProperty("artist-credit")
    public List<ArtistCredit> artistCredit;
  }

  @JsonIgnoreProperties(ignoreUnknown = true)
  public static class LabelInfo {
    public Label label;
  }

  @JsonIgnoreProperties(ignoreUnknown = true)
  public static class Label {
    public String name;
  }

  @JsonIgnoreProperties(ignoreUnknown = true)
  public static class Tag {
    public String name;
    public int count;
  }

  public record ArtistSearchResponse(List<ArtistSummary> artists) {
  }

  public record ArtistSummary(String id, String name, String disambiguation, String country) {
  }

  public record ArtistResponse(String id, String name, List<Genre> genres) {
  }

  public record Genre(String name, Integer count) {
  }
}
