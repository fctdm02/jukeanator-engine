package com.djt.jukeanator_engine.domain.location.service;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.event.EventListener;
import com.djt.jukeanator_engine.domain.songlibrary.model.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import com.djt.jukeanator_engine.config.AppProperties;
import com.djt.jukeanator_engine.domain.common.security.SecurityContextPropagatingRunnable;
import com.djt.jukeanator_engine.domain.common.security.SystemPrincipal;
import com.djt.jukeanator_engine.domain.location.dto.LibrarySnapshotAlbumDto;
import com.djt.jukeanator_engine.domain.location.dto.LibrarySnapshotArtistDto;
import com.djt.jukeanator_engine.domain.location.dto.LibrarySnapshotDto;
import com.djt.jukeanator_engine.domain.location.dto.LibrarySnapshotGenreDto;
import com.djt.jukeanator_engine.domain.location.dto.LibrarySnapshotSongDto;
import com.djt.jukeanator_engine.domain.location.dto.LibrarySyncAckDto;
import com.djt.jukeanator_engine.domain.songlibrary.dto.AlbumDto;
import com.djt.jukeanator_engine.domain.songlibrary.dto.ArtistDto;
import com.djt.jukeanator_engine.domain.songlibrary.dto.GenreDto;
import com.djt.jukeanator_engine.domain.songlibrary.dto.SongDto;
import com.djt.jukeanator_engine.domain.songlibrary.event.ScanFileSystemForSongsEvent;
import com.djt.jukeanator_engine.domain.songlibrary.service.SongLibraryService;

/**
 * Slave-only. After every scan, builds a flattened metadata snapshot of the local library (see
 * {@link LibrarySnapshotDto} for why this is a plain DTO tree and not the raw
 * {@code RootFolderEntity} object graph) and uploads it to the master, followed by cover art for
 * whichever albums the master reports as missing/stale. Audio files are never uploaded — only the
 * slave plays audio, so only metadata and cover art need to leave the building.
 *
 * @author tmyers
 */
@Component
@ConditionalOnProperty(name = "app.mode", havingValue = "slave")
public class LibrarySyncService {

  private static final Logger log = LoggerFactory.getLogger(LibrarySyncService.class);

  private final SongLibraryService songLibraryService;
  private final AppProperties appProperties;
  private final RestClient restClient;

  // Runs the actual sync (metadata POST + any stale cover-art uploads) off the calling thread, so
  // a slow/unreachable master never delays the slave's own scan/UI -- see
  // handleScanFileSystemForSongsEvent.
  private final ExecutorService syncExecutor = Executors.newSingleThreadExecutor(r -> {
    Thread t = new Thread(r, "library-sync-thread");
    t.setDaemon(true);
    return t;
  });

  public LibrarySyncService(SongLibraryService songLibraryService, AppProperties appProperties) {

    this.songLibraryService = songLibraryService;
    this.appProperties = appProperties;
    this.restClient = RestClient.builder().baseUrl(appProperties.getMasterInstanceUrl()).build();
  }

  @EventListener
  public void handleScanFileSystemForSongsEvent(ScanFileSystemForSongsEvent event) {

    // Dispatch onto syncExecutor rather than calling syncLibrary() inline: the previous inline
    // approach already caught every Throwable so a slow/unreachable master couldn't fail the
    // scan, but it could still delay scanFileSystemForSongs() returning for as long as the HTTP
    // calls took. Running on a background thread removes that latency entirely.
    // ServiceSecurityAspect requires an authenticated principal for every songLibraryService
    // call inside syncLibrary()/buildSnapshot(), but syncExecutor's thread starts with no
    // security context of its own (it's not the AWT-EventQueue thread the Swing UI runs on, nor
    // a request thread) -- see SecurityContextPropagatingRunnable's javadoc. Propagate whatever
    // auth triggered this scan, falling back to the SYSTEM principal when the event came from a
    // context with none (e.g. a filesystem watcher).
    Authentication auth = SecurityContextHolder.getContext().getAuthentication();
    Authentication effective =
        (auth != null) ? auth : SystemPrincipal.SystemAuthenticationToken.INSTANCE;

    syncExecutor.submit(new SecurityContextPropagatingRunnable(() -> {
      try {
        syncLibrary();
      } catch (Throwable t) {
        // Must never let a sync failure propagate anywhere that could affect the slave's own
        // scan/UI -- see the class javadoc: only metadata and cover art leave the building, and
        // only on a best-effort basis.
        log.warn("Could not sync library to master at " + appProperties.getMasterInstanceUrl(), t);
      }
    }, effective));
  }

  private void syncLibrary() {

    LibrarySnapshotDto snapshot = buildSnapshot();
    Integer locationId = songLibraryService.getOwnLocationId();

    LibrarySyncAckDto ack = restClient.post()
        .uri("/api/locations/{locationId}/library-sync/metadata", locationId)
        .header("location-id", String.valueOf(locationId))
        .header("location-api-key", appProperties.getLocationApiKey())
        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
        .body(snapshot)
        .retrieve()
        .body(LibrarySyncAckDto.class);

    if (ack == null || ack.sourceAlbumIdsNeedingCoverArt().isEmpty()) {
      return;
    }

    for (AlbumDto album : songLibraryService.getAlbums(songLibraryService.getOwnLocationId())) {
      if (ack.sourceAlbumIdsNeedingCoverArt().contains(album.albumId())) {
        uploadCoverArt(album);
      }
    }
  }

  private LibrarySnapshotDto buildSnapshot() {

    List<LibrarySnapshotGenreDto> genres = new ArrayList<>();
    for (GenreDto genre : songLibraryService.getGenres(songLibraryService.getOwnLocationId())) {
      // Videos and karaoke stay on this jukebox: getArtists() and getAlbums() leave them out too.
      if (genre.mediaType() == MediaType.AUDIO) {
        genres.add(new LibrarySnapshotGenreDto(genre.genreId(), genre.genreName()));
      }
    }

    List<LibrarySnapshotArtistDto> artists = new ArrayList<>();
    for (ArtistDto artist : songLibraryService.getArtists(songLibraryService.getOwnLocationId())) {
      artists.add(new LibrarySnapshotArtistDto(artist.artistId(), artist.artistName()));
    }

    List<LibrarySnapshotAlbumDto> albums = new ArrayList<>();
    for (AlbumDto album : songLibraryService.getAlbums(songLibraryService.getOwnLocationId())) {

      List<LibrarySnapshotSongDto> songs = new ArrayList<>();
      for (SongDto song : album.songs()) {
        songs.add(new LibrarySnapshotSongDto(song.songId(), song.songName(), song.artistName(),
            song.trackNumber(), song.numPlays()));
      }

      albums.add(new LibrarySnapshotAlbumDto(album.albumId(), album.albumName(),
          album.artistId(), album.artistName(), album.genreId(), album.genreName(),
          hashCoverArt(album.coverArtPath()), album.hasExplicit(), album.recordLabel(),
          album.releaseDate(), album.isCompilation(), songs));
    }

    return new LibrarySnapshotDto(genres, artists, albums);
  }

  private void uploadCoverArt(AlbumDto album) {

    if (album.coverArtPath() == null) {
      return;
    }

    byte[] imageBytes;
    try {
      imageBytes = Files.readAllBytes(Path.of(album.coverArtPath()));
    } catch (Exception e) {
      log.warn("Could not read cover art at " + album.coverArtPath() + " for albumId "
          + album.albumId(), e);
      return;
    }

    Integer locationId = songLibraryService.getOwnLocationId();

    restClient.post()
        .uri("/api/locations/{locationId}/library-sync/cover-art/{sourceAlbumId}",
            locationId, album.albumId())
        .header("location-id", String.valueOf(locationId))
        .header("location-api-key", appProperties.getLocationApiKey())
        .contentType(org.springframework.http.MediaType.IMAGE_JPEG)
        .body(imageBytes)
        .retrieve()
        .toBodilessEntity();
  }

  private static String hashCoverArt(String coverArtPath) {

    if (coverArtPath == null) {
      return null;
    }
    try {
      byte[] bytes = Files.readAllBytes(Path.of(coverArtPath));
      MessageDigest digest = MessageDigest.getInstance("SHA-256");
      return HexFormat.of().formatHex(digest.digest(bytes));
    } catch (Exception e) {
      // A null return here silently disables cover-art sync for this album (master's ack only
      // flags albums with a non-null hash, see LocationServiceImpl#receiveLibraryMetadataSync),
      // so the real cause must be visible rather than swallowed.
      log.warn("Could not hash cover art at " + coverArtPath, e);
      return null;
    }
  }
}
