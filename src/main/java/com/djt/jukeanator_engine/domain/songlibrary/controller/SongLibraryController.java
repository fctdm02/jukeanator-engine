package com.djt.jukeanator_engine.domain.songlibrary.controller;

import static java.util.Objects.requireNonNull;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import com.djt.jukeanator_engine.domain.common.exception.EntityDoesNotExistException;
import com.djt.jukeanator_engine.domain.location.service.LocationService;
import com.djt.jukeanator_engine.domain.songlibrary.dto.AlbumDto;
import com.djt.jukeanator_engine.domain.songlibrary.dto.AlbumMetadataDto;
import com.djt.jukeanator_engine.domain.songlibrary.dto.ArtistDto;
import com.djt.jukeanator_engine.domain.songlibrary.dto.AuthenticateForAdminPanelRequest;
import com.djt.jukeanator_engine.domain.songlibrary.dto.ChangeAdminPasswordRequest;
import com.djt.jukeanator_engine.domain.songlibrary.dto.DownloadAlbumCoverArtRequest;
import com.djt.jukeanator_engine.domain.songlibrary.dto.GenreDto;
import com.djt.jukeanator_engine.domain.songlibrary.dto.GenreTotalsDto;
import com.djt.jukeanator_engine.domain.songlibrary.dto.ScanRequest;
import com.djt.jukeanator_engine.domain.songlibrary.dto.SearchResultDto;
import com.djt.jukeanator_engine.domain.songlibrary.dto.SearchTotalsDto;
import com.djt.jukeanator_engine.domain.songlibrary.dto.SongDto;
import com.djt.jukeanator_engine.domain.songlibrary.exception.SongScanFailedException;
import com.djt.jukeanator_engine.domain.songlibrary.service.SongLibraryService;

/**
 * Every browse endpoint is scoped by {@code locationId} -- on a standalone/slave instance this is
 * always its own one location; on master it can be any previously-synced location. Admin/scan
 * endpoints stay unscoped (no {@code locationId}), since they're inherently local to whichever
 * instance owns the physical library and are rejected outright on master (see
 * {@code SongLibraryServiceImpl#requireNotMaster()}).
 *
 * @author tmyers
 */
@RestController
@RequestMapping("/api/locations/{locationId}/song-library")
public class SongLibraryController {

  private final SongLibraryService songLibraryService;
  private final LocationService locationService;

  public SongLibraryController(@Qualifier("songLibraryService") SongLibraryService songLibraryService,
      LocationService locationService) {

    requireNonNull(songLibraryService, "songLibraryService cannot be null");
    requireNonNull(locationService, "locationService cannot be null");
    this.songLibraryService = songLibraryService;
    this.locationService = locationService;
  }

  // USER ROLE METHODS

  @GetMapping("/popular")
  public SearchResultDto getMusicByPopularity(@PathVariable Integer locationId,
      @RequestParam(defaultValue = "0") int artistPage, @RequestParam(defaultValue = "0") int albumPage,
      @RequestParam(defaultValue = "0") int songPage) {
    return songLibraryService.getMusicByPopularity(locationId, artistPage, albumPage, songPage);
  }

  /**
   * One page of a single popularity category ("artists", "albums" or "songs") as a plain list, for
   * the Web/Mobile UI's Hot Here View All screens: only that category, artists and albums without
   * their song lists, and {@code pageSize} items (1 to 100; the configured page size when absent).
   */
  @GetMapping("/popular/{type}")
  public List<?> getPopularPage(@PathVariable Integer locationId, @PathVariable String type,
      @RequestParam(defaultValue = "0") int page, @RequestParam(required = false) Integer pageSize) {

    int size = pageSize != null ? pageSize : songLibraryService.getSearchResultPageSize();
    SearchResultDto result = songLibraryService.getPopularPage(locationId, type, page, size);
    return switch (type.toLowerCase()) {
      case "artists" -> result.artists();
      case "albums" -> result.albums();
      default -> result.songs();
    };
  }

  @GetMapping("/title")
  public SearchResultDto getMusicByTitle(@PathVariable Integer locationId,
      @RequestParam(defaultValue = "0") int artistPage, @RequestParam(defaultValue = "0") int albumPage,
      @RequestParam(defaultValue = "0") int songPage) {
    return songLibraryService.getMusicByTitle(locationId, artistPage, albumPage, songPage);
  }

  @GetMapping("/search")
  public SearchResultDto getMusicBySearch(@PathVariable Integer locationId,
      @RequestParam String searchFor, @RequestParam(defaultValue = "0") int artistPage,
      @RequestParam(defaultValue = "0") int albumPage, @RequestParam(defaultValue = "0") int songPage,
      @RequestParam(defaultValue = "false") boolean videoKaraoke) {
    if (videoKaraoke) {
      return songLibraryService.getVideoKaraokeBySearch(locationId, searchFor, artistPage,
          albumPage, songPage);
    }
    return songLibraryService.getMusicBySearch(locationId, searchFor, artistPage, albumPage,
        songPage);
  }

  @GetMapping("/search/totals")
  public SearchTotalsDto getSearchTotals(@PathVariable Integer locationId,
      @RequestParam String searchFor,
      @RequestParam(defaultValue = "false") boolean videoKaraoke) {
    return videoKaraoke ? songLibraryService.getVideoKaraokeSearchTotals(locationId, searchFor)
        : songLibraryService.getSearchTotals(locationId, searchFor);
  }

  /** Which of VIDEO and KARAOKE this location offers; empty if none. */
  @GetMapping("/video-karaoke-types")
  public List<com.djt.jukeanator_engine.domain.songlibrary.model.MediaType> getVideoKaraokeTypes(
      @PathVariable Integer locationId) {
    return songLibraryService.getVideoKaraokeTypes(locationId);
  }

  @GetMapping("/genres")
  public List<GenreDto> getGenres(@PathVariable Integer locationId) {
    return songLibraryService.getGenres(locationId);
  }

  @GetMapping("/genres/popular")
  public SearchResultDto getGenreMusicByPopularity(@PathVariable Integer locationId,
      @RequestParam String genreName, @RequestParam(defaultValue = "0") int artistPage,
      @RequestParam(defaultValue = "0") int albumPage, @RequestParam(defaultValue = "0") int songPage) {
    return songLibraryService.getGenreMusicByPopularity(locationId, genreName, artistPage,
        albumPage, songPage);
  }

  @GetMapping("/genres/title")
  public SearchResultDto getGenreMusicByTitle(@PathVariable Integer locationId,
      @RequestParam String genreName, @RequestParam(defaultValue = "0") int artistPage,
      @RequestParam(defaultValue = "0") int albumPage, @RequestParam(defaultValue = "0") int songPage) {
    return songLibraryService.getGenreMusicByTitle(locationId, genreName, artistPage, albumPage,
        songPage);
  }

  @GetMapping("/genres/totals")
  public GenreTotalsDto getGenreTotals(@PathVariable Integer locationId,
      @RequestParam String genreName) {
    return songLibraryService.getGenreTotals(locationId, genreName);
  }

  @GetMapping("/artists")
  public List<ArtistDto> getArtists(@PathVariable Integer locationId) {
    return songLibraryService.getArtists(locationId);
  }

  @GetMapping("/artist")
  public ArtistDto getArtistByName(@PathVariable Integer locationId,
      @RequestParam String artistName) {
    return songLibraryService.getArtistByName(locationId, artistName);
  }

  @GetMapping("/albums")
  public List<AlbumDto> getAlbums(@PathVariable Integer locationId) {
    return songLibraryService.getAlbums(locationId);
  }

  @GetMapping("/genres/{genreId}/albums")
  public List<AlbumDto> getAlbumsForGenre(@PathVariable Integer locationId,
      @PathVariable Integer genreId) {
    return songLibraryService.getAlbumsForGenre(locationId, genreId);
  }

  @GetMapping("/albums/{id}")
  public AlbumDto getAlbumById(@PathVariable Integer locationId, @PathVariable Integer id) {
    return songLibraryService.getAlbumById(locationId, id);
  }

  @GetMapping("/artists/{id}")
  public ArtistDto getArtistById(@PathVariable Integer locationId, @PathVariable Integer id) {
    return songLibraryService.getArtistById(locationId, id);
  }

  @GetMapping("/artistByAlbum/{albumId}")
  public ArtistDto getArtistByAlbumId(@PathVariable Integer locationId,
      @PathVariable Integer albumId) {
    return songLibraryService.getArtistByAlbumId(locationId, albumId);
  }

  @GetMapping("/artists/{id}/coverArt")
  public ResponseEntity<Resource> getArtistCoverArt(@PathVariable Integer locationId,
      @PathVariable Integer id) throws EntityDoesNotExistException, IOException {

    ArtistDto artist = songLibraryService.getArtistById(locationId, id);
    boolean isOwnLocation = Objects.equals(locationId, songLibraryService.getOwnLocationId());

    Path coverArtPath;
    if (isOwnLocation) {

      if (artist.coverArtPath() == null) {
        throw new EntityDoesNotExistException("No cover art path set for artist: " + id);
      }
      coverArtPath = Paths.get(artist.coverArtPath());

    } else {

      // artist.coverArtPath() is a locally-loaded AlbumFolderEntity's natural-identity folder
      // path (e.g. ".../Blood Sugar Sex Magik/cover.jpg") -- never where master actually stores
      // synced cover art (see getAlbumCoverArt's own isOwnLocation branch below). Re-derive the
      // same "most popular non-compilation album, else the first album" representative album
      // ArtistFolderEntity/ArtistFromSongEntity.getCoverArtPath() picks, then resolve it through
      // master's own per-location storage the same way album cover art already does.
      Integer representativeAlbumId = pickRepresentativeAlbumId(artist.albums());
      if (representativeAlbumId == null) {
        throw new EntityDoesNotExistException("No albums to pick cover art from for artist: " + id);
      }
      coverArtPath = locationService.getCoverArtPath(locationId, representativeAlbumId);
      if (coverArtPath == null) {
        throw new EntityDoesNotExistException(
            "No synced cover art for artist: " + id + " at locationId: " + locationId);
      }
    }

    if (!Files.isRegularFile(coverArtPath)) {
      throw new EntityDoesNotExistException(
          "Cover art file does not exist for artist: " + id + " at path: " + coverArtPath);
    }

    return serveCoverArtFile(coverArtPath);
  }

  /**
   * Mirrors {@code ArtistFolderEntity.getCoverArtPath()} / {@code ArtistFromSongEntity
   * .getCoverArtPath()}'s own selection rule (most-played non-compilation album, else the first
   * album), but over {@link AlbumDto}s rather than entities -- the form available on a synced
   * (non-own) location, which never loads real {@code AlbumFolderEntity} objects.
   */
  private static Integer pickRepresentativeAlbumId(List<AlbumDto> albums) {

    if (albums == null || albums.isEmpty()) {
      return null;
    }

    Integer bestId = null;
    int maxNumPlays = 0;
    for (AlbumDto album : albums) {
      int numPlays = album.songNumPlays() != null ? album.songNumPlays() : 0;
      if (!Boolean.TRUE.equals(album.isCompilation()) && numPlays > maxNumPlays) {
        maxNumPlays = numPlays;
        bestId = album.albumId();
      }
    }
    return bestId != null ? bestId : albums.get(0).albumId();
  }

  /**
   * The Web/Mobile UI's genre tile image: the genre's artwork, scaled down with its white
   * background made transparent (see {@link SongLibraryService#getGenreImagePng}). A genre with no
   * artwork falls back to the cover art of its most popular album.
   */
  @GetMapping("/genres/{genreId}/coverArt")
  public ResponseEntity<?> getGenreCoverArt(@PathVariable Integer locationId,
      @PathVariable Integer genreId) throws EntityDoesNotExistException {

    byte[] png = songLibraryService.getGenreImagePng(locationId, genreId);
    if (png != null) {
      return ResponseEntity.ok()
          .contentType(MediaType.IMAGE_PNG)
          .cacheControl(CacheControl.maxAge(Duration.ofDays(1)))
          .body(png);
    }

    Integer representativeAlbumId =
        pickRepresentativeAlbumId(songLibraryService.getAlbumsForGenre(locationId, genreId));
    if (representativeAlbumId == null) {
      throw new EntityDoesNotExistException("No image or albums for genre: " + genreId);
    }
    return ResponseEntity.status(HttpStatus.FOUND)
        .header(HttpHeaders.LOCATION, "/api/locations/" + locationId + "/song-library/albums/"
            + representativeAlbumId + "/coverArt")
        .build();
  }

  /**
   * One page of a lightweight album listing (albums without their songs) for the Web/Mobile UI's
   * Genre Details and Browse Music screens. {@code genreId} omitted lists every album.
   */
  @GetMapping("/albums/browse")
  public List<AlbumDto> browseAlbums(@PathVariable Integer locationId,
      @RequestParam(required = false) Integer genreId,
      @RequestParam(defaultValue = "album") String sort,
      @RequestParam(defaultValue = "0") int page) {
    return songLibraryService.browseAlbums(locationId, genreId, sort, page);
  }

  @GetMapping("/albums/{id}/coverArt")
  public ResponseEntity<Resource> getAlbumCoverArt(@PathVariable Integer locationId,
      @PathVariable Integer id) throws EntityDoesNotExistException, IOException {

    boolean isOwnLocation = Objects.equals(locationId, songLibraryService.getOwnLocationId());

    Path coverArtPath;
    if (isOwnLocation) {

      AlbumDto album = songLibraryService.getAlbumById(locationId, id);
      if (album == null || album.coverArtPath() == null) {
        throw new EntityDoesNotExistException("No cover art path set for album: " + id);
      }
      coverArtPath = Paths.get(album.coverArtPath());

    } else {

      // A remote (synced) location's cover art never lives at the path any locally-loaded
      // AlbumFolderEntity would compute -- it's served from master's own per-location storage
      // root, populated by LocationService as slaves sync.
      coverArtPath = locationService.getCoverArtPath(locationId, id);
      if (coverArtPath == null) {
        throw new EntityDoesNotExistException(
            "No synced cover art for album: " + id + " at locationId: " + locationId);
      }
    }

    if (!Files.isRegularFile(coverArtPath)) {
      throw new EntityDoesNotExistException(
          "Cover art file does not exist for album: " + id + " at path: " + coverArtPath);
    }

    return serveCoverArtFile(coverArtPath);
  }

  private ResponseEntity<Resource> serveCoverArtFile(Path coverArtPath) throws IOException {

    String probed = Files.probeContentType(coverArtPath);
    MediaType contentType =
        probed != null ? MediaType.parseMediaType(probed) : MediaType.APPLICATION_OCTET_STREAM;

    return ResponseEntity.ok()
        .contentType(contentType)
        .cacheControl(CacheControl.maxAge(Duration.ofDays(1)))
        .body(new FileSystemResource(coverArtPath));
  }

  @GetMapping("/songs/{albumId}/{songId}")
  public SongDto getSongById(@PathVariable Integer locationId, @PathVariable Integer albumId,
      @PathVariable Integer songId) {
    return songLibraryService.getSongById(locationId, albumId, songId);
  }

  // ADMIN ROLE METHODS -- always local to this instance's own location, no locationId path
  // variable would make sense; @RequestMapping's {locationId} is simply ignored/unused here (a
  // caller must still pass its own locationId in the path for URL consistency with the rest of
  // this controller, but it's not otherwise used since admin/scan is only ever valid on the one
  // instance that owns the library).

  @PostMapping("/scanNoPath")
  public Integer scanFileSystemForSongs() throws SongScanFailedException {

    return songLibraryService.scanFileSystemForSongs();
  }

  @PostMapping("/scan")
  public Integer scanFileSystemForSongs(@RequestBody ScanRequest scanRequest)
      throws SongScanFailedException {

    return songLibraryService.scanFileSystemForSongs(scanRequest);
  }

  @PostMapping("/resetSongStatistics")
  public Integer resetSongStatistics() {

    return songLibraryService.resetSongStatistics();
  }

  @PostMapping("/restoreSongStatistics")
  public Integer restoreSongStatistics(@RequestBody String filename) {

    return songLibraryService.restoreSongStatistics(filename);
  }

  @PostMapping("/storeSongLibraryAndStatistics")
  public Integer storeSongLibraryAndStatistics() {

    return songLibraryService.storeSongLibraryAndStatistics();
  }

  @GetMapping("/searchInternetForAlbumMetadata")
  public List<AlbumMetadataDto> searchInternetForAlbumMetadata(@RequestParam String artistName,
      @RequestParam String albumName, int limit) {

    return songLibraryService.searchInternetForAlbumMetadata(artistName, albumName, limit);
  }

  @PostMapping("/albums/{albumId}/updateAlbumMetadata")
  public AlbumMetadataDto updateAlbumMetadata(@PathVariable Integer albumId,
      @RequestBody AlbumMetadataDto albumMetadata) {

    return songLibraryService.updateAlbumMetadata(albumId, albumMetadata);
  }

  @PostMapping("/downloadAlbumCoverArt")
  public String downloadAlbumCoverArt(
      @RequestBody DownloadAlbumCoverArtRequest downloadAlbumCoverArtRequest) {

    return songLibraryService.downloadAlbumCoverArt(downloadAlbumCoverArtRequest);
  }

  @PostMapping("/authenticateForAdminPanel")
  public Boolean authenticateForAdminPanel(
      @RequestBody AuthenticateForAdminPanelRequest authenticateForAdminPanelRequest) {
    return songLibraryService.authenticateForAdminPanel(authenticateForAdminPanelRequest);
  }

  @PostMapping("/changeAdminPassword")
  public Boolean changeAdminPassword(
      @RequestBody ChangeAdminPasswordRequest changeAdminPasswordRequest) {
    return songLibraryService.changeAdminPassword(changeAdminPasswordRequest);
  }
}
