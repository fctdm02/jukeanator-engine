package com.djt.jukeanator_engine.domain.songlibrary.service;

import java.util.Collection;
import com.djt.jukeanator_engine.domain.songlibrary.model.MediaType;
import java.util.List;
import com.djt.jukeanator_engine.config.settings.ApplicationSettingsChangedEvent;
import com.djt.jukeanator_engine.domain.common.aop.PublicServiceMethod;
import com.djt.jukeanator_engine.domain.location.event.LocationLibrarySyncedEvent;
import com.djt.jukeanator_engine.domain.location.model.LocationEntity;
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
import com.djt.jukeanator_engine.domain.songlibrary.model.RootFolderEntity;
import com.djt.jukeanator_engine.domain.songqueue.event.MultipleSongsAddedToQueueEvent;
import com.djt.jukeanator_engine.domain.songqueue.event.SongAddedToQueueEvent;

/**
 * @author tmyers
 */
public interface SongLibraryService {

  // USER ROLE METHODS
  // Every method below takes locationId as its first parameter -- standalone/slave instances have
  // exactly one location (their own), while the master instance has one per synced/registered
  // location. See SongLibraryServiceImpl for how the right RootFolderEntity is resolved.
  /**
   *
   * @return
   */
  SearchResultDto getMusicByPopularity(Integer locationId);

  /**
   * The number of songs in the library that have been played at least once. The JFC/Swing UI uses
   * this to decide whether there are enough song statistics to make HOT HERE its default tab.
   *
   * @return the count of songs whose play count is greater than zero
   */
  Integer getSongsWithPlaysCount(Integer locationId);

  /**
   * The number of items returned per category (artists/albums/songs) by one server page of
   * {@link #getMusicByPopularity}/{@link #getMusicByTitle}/{@link #getMusicBySearch}/{@link
   * #getGenreMusicByPopularity}/{@link #getGenreMusicByTitle}. UI callers use this to size their
   * client-side paging buffers.
   *
   * NOTE: System method, not to be invoked on behalf of a user.
   */
  @PublicServiceMethod
  Integer getSearchResultPageSize();

  /**
   * @param artistPageIndex 0-based server page index for the artists category
   * @param albumPageIndex 0-based server page index for the albums category
   * @param songPageIndex 0-based server page index for the songs category
   * @return
   */
  SearchResultDto getMusicByPopularity(Integer locationId, int artistPageIndex, int albumPageIndex,
      int songPageIndex);

  /**
   * One page of a single popularity category, for the Web/Mobile UI's Hot Here View All screens.
   * Same items and order as {@link #getMusicByPopularity}, but only the requested category is
   * filled in (the other two lists are empty), and artists and albums carry no song lists, so a
   * page stays small on a phone.
   *
   * @param type "artists", "albums" or "songs"
   * @param pageIndex 0-based page index; past the end returns an empty list
   * @param pageSize items per page, between 1 and 100
   * @throws IllegalArgumentException for any other {@code type}
   */
  SearchResultDto getPopularPage(Integer locationId, String type, int pageIndex, int pageSize);

  /**
   *
   * @return
   */
  SearchResultDto getMusicByTitle(Integer locationId);

  /**
   * @param artistPageIndex 0-based server page index for the artists category
   * @param albumPageIndex 0-based server page index for the albums category
   * @param songPageIndex 0-based server page index for the songs category
   * @return
   */
  SearchResultDto getMusicByTitle(Integer locationId, int artistPageIndex, int albumPageIndex,
      int songPageIndex);

  /**
   * @param searchFor
   * @return
   */
  SearchResultDto getMusicBySearch(Integer locationId, String searchFor);

  /**
   * @param searchFor
   * @param artistPageIndex 0-based server page index for the artists category
   * @param albumPageIndex 0-based server page index for the albums category
   * @param songPageIndex 0-based server page index for the songs category
   * @return
   */
  SearchResultDto getMusicBySearch(Integer locationId, String searchFor, int artistPageIndex,
      int albumPageIndex, int songPageIndex);

  /**
   * True, unpaginated totals for {@code searchFor} -- how many artists/albums/songs actually
   * match, regardless of how much has been fetched/paged through so far via
   * {@link #getMusicBySearch}. Used by the Search screen's column headers to show the user how
   * much there is to scroll through.
   *
   * @param searchFor
   * @return
   */
  SearchTotalsDto getSearchTotals(Integer locationId, String searchFor);

  /**
   * Which of the "Videos" and "Karaoke" genres this jukebox offers: {@link MediaType#VIDEO},
   * {@link MediaType#KARAOKE}, both, or neither when it has none, the player is not
   * {@code video-vlc} or the license is not Professional.
   */
  List<MediaType> getVideoKaraokeTypes(Integer locationId);

  /**
   * As {@link #getMusicBySearch(Integer, String, int, int, int)}, but finds only videos and
   * karaoke, which that method never does.
   */
  SearchResultDto getVideoKaraokeBySearch(Integer locationId, String searchFor,
      int artistPageIndex, int albumPageIndex, int songPageIndex);

  /** As {@link #getSearchTotals}, for {@link #getVideoKaraokeBySearch}. */
  SearchTotalsDto getVideoKaraokeSearchTotals(Integer locationId, String searchFor);

  /**
   * The genres, including "Videos" and "Karaoke" if {@link #getVideoKaraokeTypes} has them.
   *
   * @return
   */
  List<GenreDto> getGenres(Integer locationId);

  /**
   * @param genreName
   * @return
   */
  SearchResultDto getGenreMusicByPopularity(Integer locationId, String genreName);

  /**
   * @param genreName
   * @param artistPageIndex 0-based server page index for the artists category
   * @param albumPageIndex 0-based server page index for the albums category
   * @param songPageIndex 0-based server page index for the songs category
   * @return
   */
  SearchResultDto getGenreMusicByPopularity(Integer locationId, String genreName,
      int artistPageIndex, int albumPageIndex, int songPageIndex);

  /**
   * @param genreName
   * @return
   */
  SearchResultDto getGenreMusicByTitle(Integer locationId, String genreName);

  /**
   * @param genreName
   * @param artistPageIndex 0-based server page index for the artists category
   * @param albumPageIndex 0-based server page index for the albums category
   * @param songPageIndex 0-based server page index for the songs category
   * @return
   */
  SearchResultDto getGenreMusicByTitle(Integer locationId, String genreName, int artistPageIndex,
      int albumPageIndex, int songPageIndex);

  /**
   * True, unpaginated totals for {@code genreName} -- how many artists/albums/songs it actually
   * contains, independent of sort order or how much has been paged through so far. Used by the
   * Genres screen header so the user knows how much there is to scroll through.
   *
   * @param genreName
   * @return
   */
  GenreTotalsDto getGenreTotals(Integer locationId, String genreName);

  /**
   *
   * @return
   */
  List<ArtistDto> getArtists(Integer locationId);

  /**
   *
   * @return
   */
  List<AlbumDto> getAlbums(Integer locationId);

  /**
   * @param genreId
   * @return
   */
  List<AlbumDto> getAlbumsForGenre(Integer locationId, Integer genreId);

  /**
   * One server page (of {@link #getSearchResultPageSize()} albums) of a lightweight album listing,
   * for the Web/Mobile UI's Genre Details and Browse Music screens. Each {@link AlbumDto} carries
   * an empty {@code songs} list (its {@code songNumPlays} is still filled in), so even a very large
   * genre or library stays cheap to page through on a phone.
   *
   * @param genreId the genre to list, or {@code null} for every album in the library
   * @param sort "popularity" (most played first), "artist" (artist name, then album name) or
   *        "album" (album name, then artist name); anything else is treated as "album"
   * @param pageIndex 0-based page index; past the end returns an empty list
   */
  List<AlbumDto> browseAlbums(Integer locationId, Integer genreId, String sort, int pageIndex);

  /**
   * The Web/Mobile UI's tile image for one genre: the genre's {@code <genre name>.png} artwork
   * (an operator override in {@code <dataDir>/images/} first, else the image bundled with the
   * kiosk UI), scaled down with its near-white background made transparent.
   *
   * @return PNG bytes, or {@code null} when there is no artwork for this genre
   * @throws com.djt.jukeanator_engine.domain.common.exception.ResourceNotFoundException if
   *         {@code genreId} is not a genre at this location
   */
  byte[] getGenreImagePng(Integer locationId, Integer genreId);

  /**
   *
   * @param artistName
   * @return
   */
  ArtistDto getArtistByName(Integer locationId, String artistName);

  /**
   * Same as {@link #getArtistByName(Integer, String)}, but with the returned {@code albums} and
   * {@code coverArtPath} limited to {@code genreName} -- for navigating into an artist from a
   * single genre's listing (e.g. an artist credited on both Videos and Karaoke should not show the
   * other genre's albums/art when opened from just one of them). Null keeps every album, as the
   * single-arg overload does.
   */
  ArtistDto getArtistByName(Integer locationId, String artistName, String genreName);

  /**
   *
   * @param artistId
   * @return
   */
  ArtistDto getArtistById(Integer locationId, Integer artistId);

  /** Same as {@link #getArtistById(Integer, Integer)}; see {@link #getArtistByName(Integer, String, String)}. */
  ArtistDto getArtistById(Integer locationId, Integer artistId, String genreName);

  /**
   *
   * @param albumId
   * @return
   */
  ArtistDto getArtistByAlbumId(Integer locationId, Integer albumId);

  /**
   *
   * @param albumId
   * @return
   */
  AlbumDto getAlbumById(Integer locationId, Integer albumId);

  /**
   *
   * @param albumId
   * @param songId
   * @return
   */
  SongDto getSongById(Integer locationId, Integer albumId, Integer songId);


  // ADMIN ROLE METHODS
  /**
   * 
   * @param scanRequest
   * @return number of albums scanned
   * @throws SongScanFailedException
   */
  Integer scanFileSystemForSongs(ScanRequest request) throws SongScanFailedException;

  /**
   * 
   * @return
   * @throws SongScanFailedException
   */
  Integer scanFileSystemForSongs() throws SongScanFailedException;

  /**
   * Same as {@link #scanFileSystemForSongs(ScanRequest)}, but reports progress to, and can be
   * stopped or cancelled through, {@code monitor}.
   *
   * @return number of albums scanned
   * @throws SongScanFailedException
   * @throws com.djt.jukeanator_engine.domain.songlibrary.exception.SongScanCancelledException if
   *         the scan was cancelled through {@code monitor}; nothing is persisted in that case
   */
  Integer scanFileSystemForSongs(ScanRequest request, ScanProgressMonitor monitor)
      throws SongScanFailedException;

  /**
   * Same as {@link #scanFileSystemForSongs()} (rescans this instance's current library root), but
   * reports progress to, and can be stopped or cancelled through, {@code monitor}.
   *
   * @return number of albums scanned
   * @throws SongScanFailedException
   * @throws com.djt.jukeanator_engine.domain.songlibrary.exception.SongScanCancelledException if
   *         the scan was cancelled through {@code monitor}; nothing is persisted in that case
   */
  Integer scanFileSystemForSongs(ScanProgressMonitor monitor) throws SongScanFailedException;

  /**
   * @return
   */
  Integer resetSongStatistics();

  /**
   * 
   * @param filename
   * @return
   */
  Integer restoreSongStatistics(String filename);

  /**
   * 
   * @return
   */
  Integer storeSongLibraryAndStatistics();
  
  /**
   * 
   * @param artistName
   * @param albumName
   * @param limit
   * @return
   */
  List<AlbumMetadataDto> searchInternetForAlbumMetadata(String artistName, String albumName,
      int limit);

  /**
   * 
   * @param albumId
   * @param albumMetadata
   * @return
   */
  AlbumMetadataDto updateAlbumMetadata(Integer albumId, AlbumMetadataDto albumMetadata);

  /**
   * 
   * @param downloadAlbumCoverArtRequest
   * @return
   */
  String downloadAlbumCoverArt(DownloadAlbumCoverArtRequest downloadAlbumCoverArtRequest);

  // SYSTEM METHODS (not to be invoked on behalf of a user)
  /**
   * 
   * @param authenticateForAdminPanelRequest Contains username and password fields
   * @return True, if authentication was successful for either admin or owner accounts.
   */
  @PublicServiceMethod
  Boolean authenticateForAdminPanel(
      AuthenticateForAdminPanelRequest authenticateForAdminPanelRequest);

  /**
   * Sets a new admin or owner password, e.g. after a first-use login with the default password.
   * Validates that the new password is exactly 8 characters and isn't the default.
   *
   * @param changeAdminPasswordRequest Contains the account name ("admin" or "owner") and the new
   *        password
   * @return True if the password was changed; false if the request was invalid.
   */
  @PublicServiceMethod
  Boolean changeAdminPassword(ChangeAdminPasswordRequest changeAdminPasswordRequest);

  /**
   * 
   * @param event
   */
  @PublicServiceMethod
  void handleSongAddedToQueueEvent(SongAddedToQueueEvent event);

  /**
   *
   * @param event
   */
  @PublicServiceMethod
  void handleMultipleSongsAddedToQueueEvent(MultipleSongsAddedToQueueEvent event);

  /**
   * Evicts the cached {@code RootFolderEntity} for a resynced location, so the next browse/search
   * re-reads the just-updated data instead of continuing to serve a stale in-memory tree -- see
   * {@code getOrLoadRoot()}.
   *
   * @param event
   */
  @PublicServiceMethod
  void handleLocationLibrarySyncedEvent(LocationLibrarySyncedEvent event);

  /**
   * Applies {@code song-library} changes saved by the Settings screen (search page size, scanner
   * settings for the next scan, Discogs credentials).
   *
   * @param event the saved setting paths and values
   */
  @PublicServiceMethod
  void handleApplicationSettingsChangedEvent(ApplicationSettingsChangedEvent event);

  /**
   * Returns the shared {@link RootFolderEntity} instance for {@code locationId}, loading it from
   * the repository on first use if not already resident in memory. Intended for use by other
   * services (e.g. {@code SongQueueServiceImpl}) that need read access to a library aggregate root
   * without loading a second copy themselves. On a standalone/slave instance this is always its own
   * one location; on master any previously-synced location's root can be resolved this way.
   *
   * NOTE: System method, not to be invoked on behalf of a user.
   *
   * @return the live {@link RootFolderEntity} for {@code locationId}
   */
  @PublicServiceMethod
  RootFolderEntity getSongLibraryRoot(Integer locationId);

  /**
   * The locationId of the one location this instance itself owns, or {@code null} on the master
   * instance, which owns no location of its own. Standalone/slave instances always have exactly
   * one -- see {@code SongLibraryServiceImpl#initialize()} for how it's resolved.
   *
   * NOTE: System method, not to be invoked on behalf of a user.
   */
  @PublicServiceMethod
  Integer getOwnLocationId();

  /**
   * The full {@link LocationEntity} this instance itself owns (name, logo, coordinates), or
   * {@code null} on the master instance, which owns no location of its own. Mirrors {@link
   * #getOwnLocationId()} but returns the whole entity, for display purposes (e.g. the web UI's
   * own-location name/logo header).
   *
   * NOTE: System method, not to be invoked on behalf of a user.
   */
  @PublicServiceMethod
  LocationEntity getOwnLocation();

  /**
   * Whether genres are in use (the {@code song-library.use-genre} setting). UI callers use this to
   * decide whether to show genre information, e.g. the Queue tab's "Genre" column.
   *
   * NOTE: System method, not to be invoked on behalf of a user.
   */
  @PublicServiceMethod
  boolean isUseGenre();

  /**
   * Re-runs the same startup discovery {@code SongLibraryServiceImpl}'s constructor uses, so that
   * {@link #getOwnLocationId()}/{@link #getSongLibraryRoot(Integer)} reflect the current state of
   * whatever is persisted on disk/in the repository. Used by {@code SlaveConnectionManager} after
   * correcting a mismatched {@code locationId} post-handshake (see {@code
   * LocationService#reconcileOwnLocationId}), so the in-memory cache doesn't go stale under the
   * id it was keyed by before the correction.
   *
   * NOTE: System method, not to be invoked on behalf of a user.
   */
  @PublicServiceMethod
  void reinitializeOwnLocation();

  /**
   * Renames this instance's own persisted song-library file to match a just-changed location
   * name, so the file takes effect immediately rather than waiting for the next restart's
   * load-time reconciliation. Called right after {@code
   * LocationService#updateOwnLocationInfo} edits this instance's own location's name (e.g. via
   * the Admin Panel's "Location" dialog) -- a no-op if {@code previousLocationName}
   * matches the (already-updated) current name, or on master, which owns no location/library of
   * its own.
   *
   * @param previousLocationName this instance's own location name just before the edit
   */
  void renameOwnLocationLibraryFileIfNameChanged(String previousLocationName);

  /**
   * Indicates whether the song library could not be loaded from persisted storage the last time it
   * was (re)initialized — e.g. a fresh install with no library file yet, or a persisted file that
   * could not be read — meaning the in-memory library is currently a freshly-created empty one. Used
   * by the UI to prompt the user to pick a directory to scan for music.
   *
   * @return true if the last load attempt fell back to an empty library
   */
  Boolean isLibraryLoadFailedAtStartup();

  /**
   * Indicates whether this instance has no usable song library yet and the operator should be
   * asked to pick a music folder: either nothing could be loaded (see
   * {@link #isLibraryLoadFailedAtStartup()}), or what was loaded has no music folder or no albums
   * (e.g. an empty library persisted by an earlier run that was closed before its first scan
   * completed). Always false on master, which owns no library of its own.
   *
   * @return true if the UI should prompt for a music folder to scan
   */
  Boolean isInitialLibraryScanNeeded();

  /**
   * Returns the music folder this instance's own song library was last scanned from, i.e. the
   * folder a plain re-scan ({@link #scanFileSystemForSongs()}) would scan again.
   *
   * @return the folder path, or an empty string if no folder has been scanned yet (or on master)
   */
  String getOwnLibraryRootPath();

  /**
   * The genre folders that scans skip because they hold an {@code ignore.me} file, relative to the
   * music folder (e.g. {@code Christmas Music}, or {@code Billboard/60s}). Empty when genres are not
   * in use.
   */
  List<String> getIgnoredGenreFolders();

  /**
   * Ignores and un-ignores genres by writing and deleting their {@code ignore.me} files, then scans
   * the library once, without internet lookups. The music itself is never changed. If the files
   * cannot be changed, or the scan fails or is cancelled before it has replaced the library, the
   * files are put back as they were.
   *
   * @param genreIdsToIgnore ids of genres in this instance's own library
   * @param foldersToUnignore entries of {@link #getIgnoredGenreFolders()}
   * @return the number of albums in the library
   */
  Integer changeIgnoredGenres(Collection<Integer> genreIdsToIgnore,
      Collection<String> foldersToUnignore, ScanProgressMonitor monitor)
      throws SongScanFailedException;
}
