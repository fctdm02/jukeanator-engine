package com.djt.jukeanator_engine.domain.useractivity.controller;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.djt.jukeanator_engine.domain.songlibrary.dto.AlbumDto;
import com.djt.jukeanator_engine.domain.songlibrary.dto.ArtistDto;
import com.djt.jukeanator_engine.domain.songlibrary.dto.GenreDto;
import com.djt.jukeanator_engine.domain.songlibrary.service.SongLibraryService;

/**
 * Adds the artist, album or genre name to the details of an activity record that only has its id
 * (Web/Mobile UI activity records ids; the onsite Swing UI records names). One instance serves one
 * page of results, so each id is looked up at most once. A name that cannot be found is left out
 * and the page falls back to the id.
 */
final class ActivityNameResolver {

  private static final Logger log = LoggerFactory.getLogger(ActivityNameResolver.class);

  private final SongLibraryService songLibraryService;
  private final Map<String, String> names = new HashMap<>();
  private final Map<Integer, Map<Integer, String>> genreNamesByLocation = new HashMap<>();

  ActivityNameResolver(SongLibraryService songLibraryService) {
    this.songLibraryService = songLibraryService;
  }

  /** {@code details} with any missing artist, album and genre names filled in. */
  Map<String, Object> withNames(Integer locationId, Map<String, Object> details) {
    if (songLibraryService == null || locationId == null || details == null
        || details.isEmpty()) {
      return details;
    }
    Map<String, Object> result = null;
    String albumName = missingName(details, "albumId", "albumName",
        id -> lookup("album/" + locationId + "/" + id, () -> {
          AlbumDto album = songLibraryService.getAlbumById(locationId, id);
          return album == null ? null : album.albumName();
        }));
    if (albumName != null) {
      result = new HashMap<>(details);
      result.put("albumName", albumName);
    }
    String artistName = missingName(details, "artistId", "artistName",
        id -> lookup("artist/" + locationId + "/" + id, () -> {
          ArtistDto artist = songLibraryService.getArtistById(locationId, id);
          return artist == null ? null : artist.artistName();
        }));
    if (artistName != null) {
      result = result == null ? new HashMap<>(details) : result;
      result.put("artistName", artistName);
    }
    String genreName = missingName(details, "genreId", "genreName",
        id -> genreNames(locationId).get(id));
    if (genreName != null) {
      result = result == null ? new HashMap<>(details) : result;
      result.put("genreName", genreName);
    }
    return result == null ? details : result;
  }

  private static String missingName(Map<String, Object> details, String idKey, String nameKey,
      Function<Integer, String> lookup) {
    if (details.get(nameKey) != null) {
      return null;
    }
    Object id = details.get(idKey);
    if (id == null) {
      return null;
    }
    try {
      return lookup.apply(Integer.valueOf(String.valueOf(id).strip()));
    } catch (NumberFormatException e) {
      return null;
    }
  }

  private String lookup(String key, Supplier<String> lookup) {
    if (names.containsKey(key)) {
      return names.get(key);
    }
    String name = null;
    try {
      name = lookup.get();
    } catch (RuntimeException e) {
      log.debug("No name for {} on the activity page: {}", key, e.toString());
    }
    names.put(key, name);
    return name;
  }

  private Map<Integer, String> genreNames(Integer locationId) {
    return genreNamesByLocation.computeIfAbsent(locationId, id -> {
      Map<Integer, String> genres = new HashMap<>();
      try {
        for (GenreDto genre : songLibraryService.getGenres(id)) {
          if (genre.genreId() != null && genre.genreName() != null) {
            genres.put(genre.genreId(), genre.genreName());
          }
        }
      } catch (RuntimeException e) {
        log.debug("No genre names for location {} on the activity page: {}", id, e.toString());
      }
      return genres;
    });
  }
}
