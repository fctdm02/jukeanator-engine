package com.djt.jukeanator_engine.domain.songlibrary.service;

import static java.util.Objects.requireNonNull;
import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import com.djt.jukeanator_engine.config.AppProperties;
import com.djt.jukeanator_engine.domain.common.exception.EntityDoesNotExistException;
import com.djt.jukeanator_engine.domain.common.exception.ResourceNotFoundException;
import com.djt.jukeanator_engine.domain.common.security.SecurityContextPropagatingRunnable;
import com.djt.jukeanator_engine.domain.common.security.SystemPrincipal;
import com.djt.jukeanator_engine.domain.common.service.AggregateRootService;
import com.djt.jukeanator_engine.domain.common.service.command.model.CommandRequest;
import com.djt.jukeanator_engine.domain.common.service.command.model.CommandResponse;
import com.djt.jukeanator_engine.domain.common.service.query.model.QueryRequest;
import com.djt.jukeanator_engine.domain.common.service.query.model.QueryResponse;
import com.djt.jukeanator_engine.domain.common.service.query.model.QueryResponseItem;
import com.djt.jukeanator_engine.domain.location.event.LocationLibrarySyncedEvent;
import com.djt.jukeanator_engine.domain.location.model.LocationEntity;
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
import com.djt.jukeanator_engine.config.settings.ApplicationSettingsCatalog;
import com.djt.jukeanator_engine.config.settings.ApplicationSettingsChangedEvent;
import com.djt.jukeanator_engine.config.settings.ApplicationSettingsManager;
import com.djt.jukeanator_engine.domain.songlibrary.event.AlbumMetadataChangedEvent;
import com.djt.jukeanator_engine.domain.songlibrary.event.ScanFileSystemForSongsEvent;
import com.djt.jukeanator_engine.domain.songlibrary.event.SongStatisticsChangedEvent;
import com.djt.jukeanator_engine.domain.songlibrary.exception.SongLibraryServiceException;
import com.djt.jukeanator_engine.domain.songlibrary.exception.SongScanFailedException;
import com.djt.jukeanator_engine.domain.songlibrary.mapper.SongLibraryMapper;
import com.djt.jukeanator_engine.domain.songlibrary.model.AlbumFolderEntity;
import com.djt.jukeanator_engine.domain.songlibrary.model.AlbumMetaDataFileEntity;
import com.djt.jukeanator_engine.domain.songlibrary.model.ArtistFolderEntity;
import com.djt.jukeanator_engine.domain.songlibrary.model.GenreFolderEntity;
import com.djt.jukeanator_engine.domain.songlibrary.model.IgnoredFolders;
import com.djt.jukeanator_engine.domain.songlibrary.model.LibraryItem;
import com.djt.jukeanator_engine.domain.songlibrary.model.MediaType;
import com.djt.jukeanator_engine.domain.songlibrary.model.RootFolderEntity;
import com.djt.jukeanator_engine.domain.songlibrary.model.SongFileEntity;
import com.djt.jukeanator_engine.domain.songlibrary.repository.SongLibraryObjectPersistor;
import com.djt.jukeanator_engine.domain.songlibrary.repository.SongLibraryRepository;
import com.djt.jukeanator_engine.domain.songlibrary.repository.SongLibraryRepositoryFileSystemImpl;
import com.djt.jukeanator_engine.domain.license.model.LicenseFeatures;
import com.djt.jukeanator_engine.domain.songlibrary.service.utils.AdminPasswordAuthenticator;
import com.djt.jukeanator_engine.domain.songlibrary.service.utils.GenreImageRenderer;
import com.djt.jukeanator_engine.domain.songlibrary.service.utils.SongLibraryStructuralComparator;
import com.djt.jukeanator_engine.domain.songlibrary.service.utils.SongScanner;
import com.djt.jukeanator_engine.domain.songqueue.dto.SongQueueEntryDto;
import com.djt.jukeanator_engine.domain.songqueue.event.MultipleSongsAddedToQueueEvent;
import com.djt.jukeanator_engine.domain.songqueue.event.SongAddedToQueueEvent;

/**
 * @author tmyers
 */
public class SongLibraryServiceImpl
    implements SongLibraryService, AggregateRootService<RootFolderEntity> {

  private static final Logger log = LoggerFactory.getLogger(SongLibraryServiceImpl.class);

  private static final String VALID_KEYBOARD_CHARACTERS =
      "ABCDEFGHIJKLMNOPQRSTUVWXYZ" + "0123456789" + "',. !@#$%^&*\"()[]/\\\\?:;";

  private final ApplicationEventPublisher eventPublisher;

  /**
   * Publishes {@link SongStatisticsChangedEvent} after a song is queued (see
   * {@link #publishSongStatisticsChangedInBackground()}). One thread, so refreshes never overlap.
   */
  private final ExecutorService statisticsRefreshExecutor =
      Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "song-statistics-refresh");
        thread.setDaemon(true);
        return thread;
      });
  /** True while a refresh is queued and has not yet started. */
  private final AtomicBoolean statisticsRefreshPending = new AtomicBoolean(false);

  private final String dataDir;
  private final SongLibraryRepository songLibraryRepository;
  private final LocationService locationService;
  private final SongScanner songScanner;
  // Volatile: reloaded from the Settings screen, see handleApplicationSettingsChangedEvent().
  private volatile Integer searchResultPageSize;

  /** Largest page {@link #getPopularPage} returns, whatever page size is asked for. */
  private static final int MAX_POPULAR_PAGE_SIZE = 100;
  private final boolean isMaster;
  private final boolean jpaRepositoryType;
  private volatile Supplier<LicenseFeatures> licenseFeaturesSupplier =
      () -> LicenseFeatures.UNLIMITED;
  // Whether the library's videos and karaoke, if any, are listed and searched.
  private volatile BooleanSupplier videoKaraokeEnabled = () -> false;
  // Optional (setter-injected, see setApplicationSettingsManager()): used to auto-disable
  // song-library.use-genre when a scan finds no genre folder anywhere in the library.
  private volatile ApplicationSettingsManager applicationSettingsManager;

  // This instance's own initial guess at its locationId (app.location-id) -- passed to
  // LocationService.getOrCreateOwnLocation() the first time this instance ever boots, so a slave's
  // local LocationEntity is created with the same id master already assigned it. Standalone mode
  // leaves this null, letting LocationService auto-generate one instead.
  private final Integer configuredLocationId;

  // Every location's loaded RootFolderEntity, keyed by locationId. On standalone/slave this always
  // has exactly one entry (this instance's own location, == ownRoot below). On master, entries are
  // populated lazily on demand as locations are browsed (see getOrLoadRoot) -- master never holds
  // every registered location in memory up front.
  private final Map<Integer, RootFolderEntity> songLibraryRoots = new HashMap<>();

  // This instance's own location and its root -- used by the admin/scan methods below, which are
  // inherently local to whichever instance owns the physical library and never take a locationId
  // parameter. Both stay null / an empty placeholder root on master, which owns no location of its
  // own.
  private LocationEntity ownLocation;
  private RootFolderEntity ownRoot;

  private boolean isInitialized;
  private boolean libraryLoadFailedAtStartup;

  // Classpath package holding the genre artwork bundled with the kiosk UI (e.g. "Rock.png").
  private static final String BUNDLED_GENRE_IMAGE_PACKAGE = "com/djt/jukeanator_engine/ui/components/";

  // Rendered web genre images (see getGenreImagePng), keyed by "<genre name>|<override file's
  // lastModified, or 0 for the bundled image>" so replacing an operator override image is picked up
  // without a restart. An empty array caches "no artwork for this genre".
  private final Map<String, byte[]> genreImageCache = new java.util.concurrent.ConcurrentHashMap<>();

  public SongLibraryServiceImpl(AppProperties appProperties,
      SongLibraryRepository songLibraryRepository, LocationService locationService,
      SongScanner songScanner, Integer searchResultPageSize,
      ApplicationEventPublisher eventPublisher) {

    requireNonNull(appProperties, "appProperties cannot be null");
    requireNonNull(songLibraryRepository, "songLibraryRepository cannot be null");
    requireNonNull(locationService, "locationService cannot be null");
    requireNonNull(songScanner, "songScanner cannot be null");
    requireNonNull(searchResultPageSize, "searchResultPageSize cannot be null");
    requireNonNull(eventPublisher, "eventPublisher cannot be null");

    this.dataDir = appProperties.getDataDir();
    this.songLibraryRepository = songLibraryRepository;
    this.locationService = locationService;
    this.songScanner = songScanner;
    this.searchResultPageSize = searchResultPageSize;
    this.eventPublisher = eventPublisher;
    this.isMaster = appProperties.isMaster();
    this.jpaRepositoryType = "jpa".equals(appProperties.getRepositoryType());
    this.configuredLocationId = appProperties.getLocationId();

    // Initialize the song library
    initialize();

    // If the CD Stats file was hand-edited (e.g. to tweak song play counts for manual testing)
    // after the song library was last persisted, restore statistics from it now so the edits
    // take effect at startup. Not applicable under JPA, where num-plays live in song_library
    // and are always current -- CDStats.TXT there is only a migrate-back-to-filesystem backup
    // (see storeSongLibraryAndStatistics()), never a source of truth to restore from.
    if (!this.jpaRepositoryType) {
      restoreSongStatisticsIfCdStatsFileIsNewer();
    }
  }

  public void initialize() {

    if (this.isMaster) {

      // Master is location-agnostic and owns no library of its own -- every location's library is
      // loaded on demand via getOrLoadRoot(locationId) once it's been synced (see
      // LocationServiceImpl). ownRoot stays an empty, never-persisted placeholder purely so
      // admin/scan methods (which are never valid on master) fail with a clear error instead of an
      // NPE if ever mistakenly invoked here.
      this.ownRoot = new RootFolderEntity("");
      this.ownRoot.initialize();
      this.ownLocation = null;
      this.isInitialized = true;
      this.libraryLoadFailedAtStartup = false;
      log.info("Master instance -- no own song library; locations are loaded on demand.");
      return;
    }

    this.ownLocation = this.locationService.getOrCreateOwnLocation(this.configuredLocationId);

    // If we cannot load the song library from disk at startup, then assume a new install and
    // return an empty ownRoot folder. The application will automatically ask the user to scan for
    // songs at startup.
    try {

      this.ownRoot = loadOwnRoot();
      this.libraryLoadFailedAtStartup = false;

    } catch (EntityDoesNotExistException ednee) {

      log.error("Could not load song library from dataDir: " + this.dataDir
          + ", using empty song library ownRoot for now, error: " + ednee.getMessage());

      // No rootPath is known yet -- this placeholder is never persisted, and its parentLocation
      // (which would require disk I/O against a real rootPath if it were the old metadata object)
      // is still wired below so query methods don't NPE before the user completes the initial scan.
      this.ownRoot = new RootFolderEntity("");
      this.ownRoot.initialize();
      this.libraryLoadFailedAtStartup = true;
    }

    this.ownRoot.setParentLocation(this.ownLocation);
    this.ownLocation.setLocationSongLibraryRoot(this.ownRoot);
    this.songLibraryRoots.put(this.ownLocation.getPersistentIdentity(), this.ownRoot);

    this.isInitialized = true;

    if (this.libraryLoadFailedAtStartup) {
      log.info("locationName: <none, awaiting initial scan>");
      log.info("rootPath: <none, awaiting initial scan>");
    } else {
      log.info("locationName: " + this.ownRoot.getLocationName());
      log.info("rootPath: " + this.ownRoot.getRootPath());
    }
    log.info("searchResultPageSize: " + this.searchResultPageSize);
  }

  /**
   * Resolves the {@link RootFolderEntity} for {@code locationId}, loading it from the repository
   * and caching it in {@link #songLibraryRoots} on first use if not already resident.
   */
  private RootFolderEntity getOrLoadRoot(Integer locationId) {

    // Objects.equals (not a plain non-null check) so this also matches when both are null -- only
    // master has ownLocation == null now (see initialize()'s LocationService-backed bootstrap,
    // which guarantees standalone/slave always resolves a real ownLocation, even before its first
    // scan completes). Master's null case must still short-circuit to the in-memory ownRoot
    // placeholder rather than fall through to a repository load keyed by a locationId that isn't
    // real.
    if (Objects.equals(locationId, getOwnLocationId()) && this.ownRoot != null) {
      return this.ownRoot;
    }

    RootFolderEntity cached = this.songLibraryRoots.get(locationId);
    if (cached != null) {
      return cached;
    }

    try {
      RootFolderEntity loaded =
          this.songLibraryRepository.loadAggregateRoot(locationId == null ? 0 : locationId.intValue());
      loaded.initialize();
      this.songLibraryRoots.put(locationId, loaded);
      return loaded;
    } catch (EntityDoesNotExistException ednee) {
      throw new ResourceNotFoundException(
          "No song library found for locationId: [" + locationId + "]", ednee);
    }
  }

  private void requireNotMaster() {
    if (this.isMaster) {
      throw new SongLibraryServiceException(
          "Admin/scan methods are not supported on the master instance -- they are inherently local "
              + "to the slave that owns the library.");
    }
  }

  /**
   * Resolves this instance's own song library root from {@link #songLibraryRepository}. Filesystem
   * mode has no id-keyed storage -- {@code loadAggregateRoot(int)} always throws there -- so it must
   * be looked up by the name derived from a leftover {@code .oos} file when one exists. JPA mode is
   * the opposite: it's keyed by locationId, so a leftover {@code .oos} file (e.g. from before this
   * instance was migrated from filesystem to JPA) is only relevant as a fallback if the database has
   * no row yet -- see {@link #adoptLocalOosFileIntoJpaStore}.
   */
  private RootFolderEntity loadOwnRoot() throws EntityDoesNotExistException {

    if (!this.jpaRepositoryType) {

      Path oosFile = findMostRecentOosFile().orElse(null);

      return (oosFile != null)
          ? this.songLibraryRepository.loadAggregateRoot(deriveLocationNameFromOosFilename(oosFile))
          : this.songLibraryRepository.loadAggregateRoot(this.ownLocation.getPersistentIdentity());
    }

    try {
      return this.songLibraryRepository.loadAggregateRoot(this.ownLocation.getPersistentIdentity());
    } catch (EntityDoesNotExistException ednee) {
      return adoptLocalOosFileIntoJpaStore(ednee);
    }
  }

  /**
   * Called when JPA mode finds no database row for this location -- most commonly because this
   * {@code dataDir} was previously run in filesystem mode, which left a {@code .oos} file behind. If
   * such a file exists, deserialize it, store it into the JPA repository, then perform the same
   * store/reload structural round-trip check {@link #scanFileSystemForSongs(ScanRequest)} performs
   * after a fresh scan -- logging any mismatch rather than failing startup over it, since this is a
   * one-time migration a real customer can hit and a cosmetic mismatch here (filesystem vs. JPA are
   * otherwise proven equivalent) shouldn't block them from using the application; see the mismatch
   * handling below. If no local {@code .oos} file exists either, rethrow {@code notFound} so the
   * caller falls back to the empty-placeholder/prompt-for-scan path, same as a genuinely new
   * install.
   */
  private RootFolderEntity adoptLocalOosFileIntoJpaStore(EntityDoesNotExistException notFound)
      throws EntityDoesNotExistException {

    Path oosFile = findMostRecentOosFile().orElse(null);
    if (oosFile == null) {
      throw notFound;
    }

    RootFolderEntity localRoot;
    try {
      localRoot = new SongLibraryObjectPersistor().loadSongLibraryFromDisk(oosFile.toString());
      localRoot.initialize();
    } catch (ClassNotFoundException | IOException | RuntimeException e) {
      log.warn("Found local song library file {} while looking for locationId [{}] in the JPA "
          + "repository, but could not read it -- ignoring it.", oosFile,
          this.ownLocation.getPersistentIdentity(), e);
      throw notFound;
    }

    log.info("No song library found in the database for locationId [{}], but found a local song "
        + "library file at {} -- adopting it into the database.",
        this.ownLocation.getPersistentIdentity(), oosFile);

    localRoot.setParentLocation(this.ownLocation);
    this.songLibraryRepository.storeAggregateRoot(localRoot);

    RootFolderEntity rehydratedRoot;
    try {
      rehydratedRoot =
          this.songLibraryRepository.loadAggregateRoot(this.ownLocation.getPersistentIdentity());
    } catch (EntityDoesNotExistException ednee) {
      throw new SongLibraryServiceException(
          "Adopted local song library file " + oosFile + " into the database for locationId ["
              + this.ownLocation.getPersistentIdentity()
              + "] but could not reload it immediately after storing it.", ednee);
    }

    // Report-only: this check exists to catch adoption bugs during development, not to block a
    // real customer's startup over a cosmetic mismatch (e.g. a stray non-printable character in
    // a filename-derived field). Log it loudly enough to investigate and move on -- the local
    // .oos file has already been stored, so continuing with rehydratedRoot is safe either way.
    List<String> differences =
        SongLibraryStructuralComparator.findDifferences(localRoot, rehydratedRoot);
    if (!differences.isEmpty()) {
      log.warn(
          "Adopted local song library file {} into the database for locationId [{}], but the "
              + "tree reloaded from the database does not match the local copy. Continuing with "
              + "the reloaded (database) copy. Differences: {}",
          oosFile, this.ownLocation.getPersistentIdentity(), differences);
    }

    return rehydratedRoot;
  }

  /**
   * Lists the {@code .oos} files directly under {@link #dataDir} and returns the most recently
   * modified one, if any. Under normal slave/standalone operation there should be at most one.
   */
  private Optional<Path> findMostRecentOosFile() {

    List<Path> oosFiles = new ArrayList<>();

    try (DirectoryStream<Path> stream = Files.newDirectoryStream(Path.of(this.dataDir),
        "*" + SongLibraryRepository.OOS_FILE_EXTENSION)) {

      for (Path candidate : stream) {
        if (Files.isRegularFile(candidate)) {
          oosFiles.add(candidate);
        }
      }

    } catch (IOException e) {
      return Optional.empty();
    }

    return oosFiles.stream().max(Comparator.comparing(this::lastModifiedTimeOrEpoch));
  }

  private FileTime lastModifiedTimeOrEpoch(Path path) {
    try {
      return Files.getLastModifiedTime(path);
    } catch (IOException e) {
      return FileTime.fromMillis(0L);
    }
  }

  /**
   * Derives a location name from a persisted {@code .oos} filename by stripping the extension and
   * replacing underscores with spaces -- the inverse of
   * {@code SongLibraryRepositoryFileSystemImpl.sanitizeLocationNameForFilename}, which replaces
   * spaces (and other filesystem-unsafe characters) with underscores when writing. E.g.
   * {@code Location_Name.oos} -> {@code "Location Name"}.
   */
  private String deriveLocationNameFromOosFilename(Path oosFile) {

    String filename = oosFile.getFileName().toString();
    String stem = filename.substring(0,
        filename.length() - SongLibraryRepository.OOS_FILE_EXTENSION.length());

    return stem.replace('_', ' ');
  }

  private void restoreSongStatisticsIfCdStatsFileIsNewer() {

    String resolvedSongLibraryPath = this.songLibraryRepository.getResolvedFilePath();
    if (resolvedSongLibraryPath == null) {
      return;
    }

    Path cdStatsPath = Path.of(this.dataDir, RootFolderEntity.CD_STATS);
    Path songLibraryPath = Path.of(resolvedSongLibraryPath);

    if (!Files.exists(cdStatsPath) || !Files.exists(songLibraryPath)) {
      return;
    }

    try {

      FileTime cdStatsLastModified = Files.getLastModifiedTime(cdStatsPath);
      FileTime songLibraryLastModified = Files.getLastModifiedTime(songLibraryPath);

      if (cdStatsLastModified.compareTo(songLibraryLastModified) > 0) {

        log.info(
            "CD stats file {} was modified after {} was last persisted, restoring song statistics from it.",
            cdStatsPath, songLibraryPath);

        restoreSongStatistics(cdStatsPath.toString());
      }

    } catch (IOException e) {
      log.warn("Could not compare last modified timestamps of {} and {}", cdStatsPath,
          songLibraryPath, e);
    }
  }

  // Service methods
  // USER ROLE METHODS
  @Override
  public SearchResultDto getMusicByPopularity(Integer locationId) {

    return getMusicByPopularity(locationId, 0, 0, 0);
  }

  @Override
  public Integer getSongsWithPlaysCount(Integer locationId) {

    int count = 0;
    for (SongFileEntity song : getOrLoadRoot(locationId).getSongs()) {
      Integer numPlays = song.getNumPlays();
      if (numPlays != null && numPlays.intValue() > 0) {
        count++;
      }
    }
    return Integer.valueOf(count);
  }

  @Override
  public Integer getSearchResultPageSize() {
    return searchResultPageSize;
  }

  @Override
  public SearchResultDto getMusicByPopularity(Integer locationId, int artistPageIndex,
      int albumPageIndex, int songPageIndex) {

    return getMusic(getOrLoadRoot(locationId), null, null, false, SortOrder.POPULARITY,
        artistPageIndex, albumPageIndex, songPageIndex);
  }

  @Override
  public SearchResultDto getPopularPage(Integer locationId, String type, int pageIndex,
      int pageSize) {

    if (!isInitialized) {
      throw new SongLibraryServiceException("SongLibraryService has not been initialized yet!");
    }

    // A fixed cap, not the admin-adjustable searchResultPageSize: the Web UI relies on getting
    // exactly the page size it asks for (up to this cap) to keep its page numbers aligned.
    int size = Math.max(1, Math.min(pageSize, MAX_POPULAR_PAGE_SIZE));
    // Same item set and order as the plain popularity browse in getMusic(), one category only.
    MatchedLibraryItems matched =
        matchLibraryItems(getOrLoadRoot(locationId), null, null, false);
    Comparator<LibraryItem> byPlays = Comparator.comparing(LibraryItem::getNumPlays,
        Comparator.nullsLast(Comparator.reverseOrder()));

    switch (type == null ? "" : type.toLowerCase()) {
      case "songs": {
        List<SongFileEntity> page =
            slicePage(matched.songs().stream().sorted(byPlays).toList(), pageIndex, size);
        return new SearchResultDto(SongLibraryMapper.toSongDtoList(page), List.of(), List.of());
      }
      case "artists": {
        List<ArtistDto> page =
            slicePage(matched.artists().stream().sorted(byPlays).toList(), pageIndex, size)
                .stream().map(SongLibraryMapper::toArtistSummaryDto).toList();
        return new SearchResultDto(List.of(), page, List.of());
      }
      case "albums": {
        List<AlbumDto> page =
            slicePage(matched.albums().stream().sorted(byPlays).toList(), pageIndex, size)
                .stream().map(SongLibraryMapper::toAlbumSummaryDto).toList();
        return new SearchResultDto(List.of(), List.of(), page);
      }
      default:
        throw new IllegalArgumentException(
            "Unknown popularity category: " + type + " (expected artists, albums or songs)");
    }
  }

  @Override
  public SearchResultDto getMusicByTitle(Integer locationId) {

    return getMusicByTitle(locationId, 0, 0, 0);
  }

  @Override
  public SearchResultDto getMusicByTitle(Integer locationId, int artistPageIndex,
      int albumPageIndex, int songPageIndex) {

    return getMusic(getOrLoadRoot(locationId), null, null, false, SortOrder.TITLE, artistPageIndex,
        albumPageIndex, songPageIndex);
  }

  /** Controls how results returned from {@link #getMusic} are ordered. */
  private enum SortOrder {
    POPULARITY, TITLE
  }

  private String stripNonKeyboardCharacters(String value) {

    if (value == null || value.isBlank()) {
      return value;
    }

    StringBuilder result = new StringBuilder(value.length());

    for (char c : value.toCharArray()) {
      if (VALID_KEYBOARD_CHARACTERS.indexOf(Character.toUpperCase(c)) >= 0) {
        result.append(c);
      }
    }

    return result.toString();
  }

  @Override
  public SearchResultDto getMusicBySearch(Integer locationId, String searchFor) {
    return getMusicBySearch(locationId, searchFor, 0, 0, 0);
  }

  @Override
  public SearchResultDto getMusicBySearch(Integer locationId, String searchFor,
      int artistPageIndex, int albumPageIndex, int songPageIndex) {

    return search(locationId, searchFor, false, artistPageIndex, albumPageIndex, songPageIndex);
  }

  @Override
  public SearchResultDto getVideoKaraokeBySearch(Integer locationId, String searchFor,
      int artistPageIndex, int albumPageIndex, int songPageIndex) {

    if (!this.videoKaraokeEnabled.getAsBoolean()) {
      return new SearchResultDto(List.of(), List.of(), List.of());
    }
    return search(locationId, searchFor, true, artistPageIndex, albumPageIndex, songPageIndex);
  }

  private SearchResultDto search(Integer locationId, String searchFor, boolean videoKaraoke,
      int artistPageIndex, int albumPageIndex, int songPageIndex) {

    if (!isInitialized) {
      throw new SongLibraryServiceException("SongLibraryService has not been initialized yet!");
    }

    if (searchFor == null || searchFor.strip().isEmpty()) {
      return new SearchResultDto(List.of(), List.of(), List.of());
    }

    String searchForNormalized = stripNonKeyboardCharacters(searchFor.strip().toLowerCase());

    return getMusic(getOrLoadRoot(locationId), null, searchForNormalized, videoKaraoke,
        SortOrder.POPULARITY, artistPageIndex, albumPageIndex, songPageIndex);
  }

  @Override
  public SearchTotalsDto getSearchTotals(Integer locationId, String searchFor) {
    return searchTotals(locationId, searchFor, false);
  }

  @Override
  public SearchTotalsDto getVideoKaraokeSearchTotals(Integer locationId, String searchFor) {
    return this.videoKaraokeEnabled.getAsBoolean() ? searchTotals(locationId, searchFor, true)
        : new SearchTotalsDto(0, 0, 0);
  }

  private SearchTotalsDto searchTotals(Integer locationId, String searchFor,
      boolean videoKaraoke) {

    if (!isInitialized) {
      throw new SongLibraryServiceException("SongLibraryService has not been initialized yet!");
    }

    if (searchFor == null || searchFor.strip().isEmpty()) {
      return new SearchTotalsDto(0, 0, 0);
    }

    String searchForNormalized = stripNonKeyboardCharacters(searchFor.strip().toLowerCase());

    MatchedLibraryItems matched =
        matchLibraryItems(getOrLoadRoot(locationId), null, searchForNormalized, videoKaraoke);

    return new SearchTotalsDto(matched.artists().size(), matched.albums().size(),
        matched.songs().size());
  }

  @Override
  public SearchResultDto getGenreMusicByPopularity(Integer locationId, String genreName) {

    return getGenreMusicByPopularity(locationId, genreName, 0, 0, 0);
  }

  @Override
  public SearchResultDto getGenreMusicByPopularity(Integer locationId, String genreName,
      int artistPageIndex, int albumPageIndex, int songPageIndex) {

    RootFolderEntity root = getOrLoadRoot(locationId);
    return getMusic(root, genreName, null, isVideoKaraokeGenre(root, genreName),
        SortOrder.POPULARITY, artistPageIndex, albumPageIndex, songPageIndex);
  }

  @Override
  public SearchResultDto getGenreMusicByTitle(Integer locationId, String genreName) {

    return getGenreMusicByTitle(locationId, genreName, 0, 0, 0);
  }

  @Override
  public SearchResultDto getGenreMusicByTitle(Integer locationId, String genreName,
      int artistPageIndex, int albumPageIndex, int songPageIndex) {

    RootFolderEntity root = getOrLoadRoot(locationId);
    return getMusic(root, genreName, null, isVideoKaraokeGenre(root, genreName), SortOrder.TITLE,
        artistPageIndex, albumPageIndex, songPageIndex);
  }

  /** Whether {@code genreName} is the "Videos" or "Karaoke" genre, and those may be shown. */
  private boolean isVideoKaraokeGenre(RootFolderEntity root, String genreName) {

    return genreName != null
        && root.getMediaGenres().stream()
            .anyMatch(genre -> genreName.equalsIgnoreCase(genre.getName()))
        && this.videoKaraokeEnabled.getAsBoolean();
  }

  @Override
  public List<MediaType> getVideoKaraokeTypes(Integer locationId) {

    if (!isInitialized) {
      throw new SongLibraryServiceException("SongLibraryService has not been initialized yet!");
    }
    if (!this.videoKaraokeEnabled.getAsBoolean()) {
      return List.of();
    }
    return getOrLoadRoot(locationId).getMediaGenres().stream()
        .map(genre -> MediaType.forTopFolder(genre.getName())).distinct().sorted().toList();
  }


  @Override
  public GenreTotalsDto getGenreTotals(Integer locationId, String genreName) {

    if (!isInitialized) {
      throw new SongLibraryServiceException("SongLibraryService has not been initialized yet!");
    }

    RootFolderEntity root = getOrLoadRoot(locationId);

    if (isVideoKaraokeGenre(root, genreName)) {
      return new GenreTotalsDto(
          (int) root.getMediaArtists().stream()
              .filter(artist -> hasAlbumInGenre(artist, genreName)).count(),
          countInGenre(root.getMediaAlbums(), genreName),
          countInGenre(root.getMediaSongs(), genreName));
    }

    return new GenreTotalsDto(
        countInGenre(root.getArtists(), genreName),
        countInGenre(root.getAlbums(), genreName),
        countInGenre(root.getSongs(), genreName));
  }

  /** An artist with both videos and karaoke songs is listed in both genres. */
  private static boolean hasAlbumInGenre(ArtistFolderEntity artist, String genreName) {
    return artist.getAlbums().stream()
        .anyMatch(album -> genreName.equalsIgnoreCase(album.getParentGenre().getName()));
  }

  private static int countInGenre(java.util.Collection<? extends LibraryItem> items,
      String genreName) {
    return (int) items.stream()
        .filter(item -> genreName.equalsIgnoreCase(item.getParentGenre().getName())).count();
  }

  /**
   * Central query worker for all music-retrieval service methods.
   *
   * <p>
   * Sort order:
   * <ul>
   * <li>{@link SortOrder#POPULARITY} — highest play count first; search results additionally weight
   * exact/prefix/suffix/contains matches above raw popularity. If weights match, higher play counts
   * break the tie.</li>
   * <li>{@link SortOrder#TITLE} — ascending alphabetical on {@link LibraryItem#getTitle()}.</li>
   * </ul>
   */
  private SearchResultDto getMusic(RootFolderEntity root, String genreName, String searchFor,
      boolean videoKaraoke, SortOrder sortOrder, int artistPageIndex, int albumPageIndex, int songPageIndex) {

    if (!isInitialized) {
      throw new SongLibraryServiceException("SongLibraryService has not been initialized yet!");
    }

    // ── Comparators ───────────────────────────────────────────────────────

    Comparator<LibraryItem> comparator = switch (sortOrder) {

      case TITLE -> Comparator.comparing(LibraryItem::getTitle,
          Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER));

      case POPULARITY -> {
        if (searchFor != null) {
          // Rule: Primary sort is match quality (descending).
          // Secondary tiebreaker sort is play count (descending, pushing nulls/unplayed to the
          // bottom).
          yield Comparator
              .comparingInt(
                  (LibraryItem item) -> calculateSearchResultWeight(item.getTitle(), searchFor))
              .reversed().thenComparing(LibraryItem::getNumPlays,
                  Comparator.nullsLast(Comparator.reverseOrder()));
        }
        // Plain popularity browse: highest play count first.
        yield Comparator.comparing(LibraryItem::getNumPlays,
            Comparator.nullsLast(Comparator.reverseOrder()));
      }
    };

    MatchedLibraryItems matched = matchLibraryItems(root, genreName, searchFor, videoKaraoke);

    List<SongFileEntity> sortedSongs = matched.songs().stream().sorted(comparator).toList();
    List<ArtistFolderEntity> sortedArtists =
        matched.artists().stream().sorted(comparator).toList();
    List<AlbumFolderEntity> sortedAlbums = matched.albums().stream().sorted(comparator).toList();

    List<SongFileEntity> songs = slicePage(sortedSongs, songPageIndex, searchResultPageSize);
    List<ArtistFolderEntity> artists =
        slicePage(sortedArtists, artistPageIndex, searchResultPageSize);
    List<AlbumFolderEntity> albums = slicePage(sortedAlbums, albumPageIndex, searchResultPageSize);

    List<AlbumDto> albumDtos = SongLibraryMapper.toAlbumDtoList(albums).stream()
        .map(dto -> {
          List<Integer> matchedSongIds = matched.matchedSongIdsByAlbumId().get(dto.albumId());
          return matchedSongIds != null ? dto.withMatchedSongIds(matchedSongIds) : dto;
        }).toList();

    return new SearchResultDto(
        SongLibraryMapper.toSongDtoList(songs),
        SongLibraryMapper.toArtistDtoList(artists, genreName),
        albumDtos);
  }

  /**
   * Unsorted, unpaginated match set produced by {@link #matchLibraryItems}.
   * {@code matchedSongIdsByAlbumId} holds, for each album pulled in solely by a song-artist match
   * (neither its own name nor its artist folder's name hit the search term), the ids of its tracks
   * that did hit -- so the album detail can list just those.
   */
  private record MatchedLibraryItems(List<ArtistFolderEntity> artists,
      List<AlbumFolderEntity> albums, List<SongFileEntity> songs,
      Map<Integer, List<Integer>> matchedSongIdsByAlbumId) {
  }

  /**
   * Filters {@code root}'s artists/albums/songs down to those matching {@code genreName} and/or
   * {@code searchFor} (either may be null), expanding a search match across the artist -> album
   * -> song relationship. Shared by {@link #getMusic} (which additionally sorts and paginates the
   * result) and {@link #getSearchTotals} (which only needs the match-set sizes).
   *
   * @param videoKaraoke true to look only at videos and karaoke, false to look only at music
   */
  private MatchedLibraryItems matchLibraryItems(RootFolderEntity root, String genreName,
      String searchFor, boolean videoKaraoke) {

    Collection<SongFileEntity> allSongs = videoKaraoke ? root.getMediaSongs() : root.getSongs();
    Collection<? extends ArtistFolderEntity> allArtists =
        videoKaraoke ? root.getMediaArtists() : root.getArtists();
    Collection<AlbumFolderEntity> allAlbums =
        videoKaraoke ? root.getMediaAlbums() : root.getAlbums();

    // ── Filters ───────────────────────────────────────────────────────────

    java.util.function.Predicate<LibraryItem> hasPlays =
        (genreName != null || searchFor != null) ? item -> true
            : item -> item.getNumPlays() != null && item.getNumPlays() > 0;

    java.util.function.Predicate<LibraryItem> inGenre =
        item -> genreName == null
            || (videoKaraoke && item instanceof ArtistFolderEntity artist
                ? hasAlbumInGenre(artist, genreName)
                : genreName.equalsIgnoreCase(item.getParentGenre().getName()));

    java.util.function.Predicate<LibraryItem> matchesSearch = item -> {
      if (searchFor == null)
        return true;
      return calculateSearchResultWeight(item.getTitle(), searchFor) > 0;
    };

    // ── Queries ───────────────────────────────────────────────────────────

    List<SongFileEntity> matchedSongs =
        allSongs.stream().filter(hasPlays).filter(inGenre).filter(matchesSearch).toList();

    List<ArtistFolderEntity> matchedArtists = allArtists.stream().filter(hasPlays).filter(inGenre)
        .filter(matchesSearch).<ArtistFolderEntity>map(artist -> artist).toList();

    List<AlbumFolderEntity> matchedAlbums =
        allAlbums.stream().filter(hasPlays).filter(inGenre).filter(matchesSearch).toList();

    // A search additionally propagates matches across the artist -> album -> song
    // relationship: any album belonging to a matched artist is pulled into the album results,
    // and songs from those albums are pulled into the song results (fully, unless the album is
    // a compilation the artist is merely credited on -- in which case only that artist's/search
    // term's matching tracks are pulled in, since a compilation's other tracks are unrelated).
    List<AlbumFolderEntity> expandedAlbums = matchedAlbums;
    List<SongFileEntity> expandedSongs = matchedSongs;
    Map<Integer, List<Integer>> matchedSongIdsByAlbumId = new HashMap<>();

    if (searchFor != null) {

      Set<Integer> directAlbumMatchIds =
          matchedAlbums.stream().map(AlbumFolderEntity::getId).collect(Collectors.toSet());

      Map<Integer, AlbumFolderEntity> albumsById = new LinkedHashMap<>();
      matchedAlbums.forEach(album -> albumsById.put(album.getId(), album));
      for (ArtistFolderEntity artist : matchedArtists) {
        for (AlbumFolderEntity album : artist.getAlbums()) {
          albumsById.putIfAbsent(album.getId(), album);
        }
      }
      expandedAlbums =
          albumsById.values().stream().filter(hasPlays).filter(inGenre).toList();

      Map<String, SongFileEntity> songsByKey = new LinkedHashMap<>();
      matchedSongs.forEach(song -> songsByKey.put(buildExpandedSongKey(song), song));
      for (AlbumFolderEntity album : expandedAlbums) {

        boolean pullInAllSongs =
            directAlbumMatchIds.contains(album.getId()) || !album.isCompilation();

        // An album here only via a song-artist match (e.g. a "Compilations" soundtrack carrying
        // one track credited to the searched artist) has its track listing narrowed to the
        // matching tracks; one matched by its own name or its artist folder's name shows them all.
        boolean songArtistMatchOnly = !directAlbumMatchIds.contains(album.getId())
            && calculateSearchResultWeight(album.getParentArtist().getName(), searchFor) == 0;
        List<Integer> albumMatchedSongIds = new ArrayList<>();

        for (SongFileEntity song : album.getChildSongs()) {

          boolean songMatches = calculateSearchResultWeight(song.getSongName(), searchFor) > 0
              || calculateSearchResultWeight(song.getArtistName(), searchFor) > 0;

          if (pullInAllSongs || songMatches) {
            songsByKey.putIfAbsent(buildExpandedSongKey(song), song);
          }
          if (songMatches) {
            albumMatchedSongIds.add(song.getId());
          }
        }

        if (songArtistMatchOnly && !albumMatchedSongIds.isEmpty()) {
          matchedSongIdsByAlbumId.put(album.getId(), albumMatchedSongIds);
        }
      }
      expandedSongs = songsByKey.values().stream().filter(hasPlays).filter(inGenre).toList();
    }

    return new MatchedLibraryItems(matchedArtists, expandedAlbums, expandedSongs,
        matchedSongIdsByAlbumId);
  }

  /**
   * Slices out one 0-based server page of size {@code pageSize} from an already-sorted list. A
   * {@code pageIndex} past the end returns an empty list rather than throwing.
   */
  private static boolean isBlank(String value) {
    return value == null || value.isBlank();
  }

  private static <T> List<T> slicePage(List<T> sorted, int pageIndex, int pageSize) {

    int from = Math.min(Math.max(pageIndex, 0) * pageSize, sorted.size());
    int to = Math.min(from + pageSize, sorted.size());
    return sorted.subList(from, to);
  }

  private static String buildExpandedSongKey(SongFileEntity song) {
    return song.getAlbum().getId() + "__" + song.getId();
  }

  private int calculateSearchResultWeight(String value, String normalizedSearch) {

    if (value == null || normalizedSearch == null || normalizedSearch.isBlank()) {
      return 0;
    }

    String normalizedValue = value.toLowerCase().strip();

    //
    // Exact Match (+1000)
    //
    if (normalizedValue.equals(normalizedSearch)) {
      return 1000;
    }

    //
    // Full Word Match (+900)
    //
    for (String word : normalizedValue.split("\\s+")) {
      if (word.equals(normalizedSearch)) {
        return 900;
      }
    }

    //
    // Starts With (+500)
    //
    if (normalizedValue.startsWith(normalizedSearch)) {
      return 500;
    }

    //
    // Word Starts With (+400)
    //
    for (String word : normalizedValue.split("\\s+")) {
      if (word.startsWith(normalizedSearch)) {
        return 400;
      }
    }

    //
    // Contains (+300)
    //
    if (normalizedValue.contains(normalizedSearch)) {
      return 300;
    }

    //
    // Fuzzy Subsequence Matching
    //
    int score = 0;

    int valueIdx = 0;
    int searchIdx = 0;

    int valueLen = normalizedValue.length();
    int searchLen = normalizedSearch.length();

    int firstMatchIdx = -1;
    int lastMatchIdx = -1;

    while (valueIdx < valueLen && searchIdx < searchLen) {

      char valueChar = normalizedValue.charAt(valueIdx);
      char searchChar = normalizedSearch.charAt(searchIdx);

      if (valueChar == searchChar) {

        if (firstMatchIdx < 0) {
          firstMatchIdx = valueIdx;
        }

        //
        // Leading match bonus
        //
        if (searchIdx == 0) {

          if (valueIdx == 0) {
            score += 20;
          } else if (normalizedValue.charAt(valueIdx - 1) == ' ') {
            score += 15;
          }
        }

        //
        // Consecutive character bonus
        //
        if (lastMatchIdx >= 0) {

          int gap = valueIdx - lastMatchIdx - 1;

          if (gap == 0) {
            score += 10;
          } else {
            //
            // Gap penalty
            //
            score -= gap * 5;
          }
        }

        score += 5;

        lastMatchIdx = valueIdx;
        searchIdx++;
      }

      valueIdx++;
    }

    //
    // Search term not fully matched
    //
    if (searchIdx < searchLen) {
      return 0;
    }

    //
    // Density Check
    //
    int spanLength = lastMatchIdx - firstMatchIdx + 1;

    double density = (double) searchLen / spanLength;

    if (density < 0.70d) {
      return 0;
    }

    //
    // Penalize trailing unmatched characters
    //
    score -= (valueLen - lastMatchIdx - 1);

    //
    // Minimum fuzzy threshold
    //
    if (score < 25) {
      return 0;
    }

    return score;
  }

  @Override
  public List<GenreDto> getGenres(Integer locationId) {

    if (!isInitialized) {
      throw new SongLibraryServiceException("SongLibraryService has not been initialized yet!");
    }
    RootFolderEntity root = getOrLoadRoot(locationId);
    List<GenreDto> dtos = new ArrayList<>();
    addGenreDtos(root, root.getGenres(), false, dtos);
    if (this.videoKaraokeEnabled.getAsBoolean()) {
      addGenreDtos(root, root.getMediaGenres(), true, dtos);
    }
    dtos.sort(Comparator.comparing(GenreDto::numPlays).reversed());
    return dtos;
  }

  private static void addGenreDtos(RootFolderEntity root, Collection<GenreFolderEntity> genres,
      boolean videoKaraoke, List<GenreDto> dtos) {

    for (GenreFolderEntity genre : genres) {

      int numPlays = 0;
      List<Integer> albumIds = new ArrayList<>();
      for (AlbumFolderEntity album : root.getAlbumsForGenre(genre.getId())) {

        albumIds.add(album.getId());
        numPlays = numPlays + album.getNumPlays().intValue();
      }
      Collections.sort(albumIds);
      dtos.add(SongLibraryMapper.toGenreDto(genre, albumIds, Integer.valueOf(numPlays),
          videoKaraoke ? MediaType.forTopFolder(genre.getName()) : MediaType.AUDIO));
    }
  }

  @Override
  public List<ArtistDto> getArtists(Integer locationId) {

    if (!isInitialized) {
      throw new SongLibraryServiceException("SongLibraryService has not been initialized yet!");
    }
    return SongLibraryMapper.toArtistDtoList(getOrLoadRoot(locationId).getArtists());
  }

  @Override
  public List<AlbumDto> getAlbums(Integer locationId) {

    if (!isInitialized) {
      throw new SongLibraryServiceException("SongLibraryService has not been initialized yet!");
    }
    return SongLibraryMapper.toAlbumDtoList(getOrLoadRoot(locationId).getAlbums());
  }

  @Override
  public List<AlbumDto> getAlbumsForGenre(Integer locationId, Integer genreId) {

    if (!isInitialized) {
      throw new SongLibraryServiceException("SongLibraryService has not been initialized yet!");
    }

    if (genreId == null) {
      return List.of();
    }

    Collection<AlbumFolderEntity> albums = getOrLoadRoot(locationId).getAlbumsForGenre(genreId);
    if (albums == null) {
      return List.of();
    }
    return SongLibraryMapper.toAlbumDtoList(albums);
  }

  @Override
  public List<AlbumDto> browseAlbums(Integer locationId, Integer genreId, String sort,
      int pageIndex) {

    if (!isInitialized) {
      throw new SongLibraryServiceException("SongLibraryService has not been initialized yet!");
    }

    RootFolderEntity root = getOrLoadRoot(locationId);
    Collection<AlbumFolderEntity> source =
        genreId != null ? root.getAlbumsForGenre(genreId) : root.getAlbums();
    if (source == null || source.isEmpty()) {
      return List.of();
    }

    Comparator<AlbumFolderEntity> byAlbumName = Comparator.comparing(AlbumFolderEntity::getName,
        Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER));
    Comparator<AlbumFolderEntity> byArtistName = Comparator.comparing(
        (AlbumFolderEntity album) -> album.getParentArtist() != null
            ? album.getParentArtist().getName() : null,
        Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER));
    Comparator<AlbumFolderEntity> byPlays = Comparator.comparing(AlbumFolderEntity::getNumPlays,
        Comparator.nullsLast(Comparator.reverseOrder()));

    Comparator<AlbumFolderEntity> comparator = switch (sort == null ? "" : sort.toLowerCase()) {
      case "popularity" -> byPlays.thenComparing(byAlbumName);
      case "artist" -> byArtistName.thenComparing(byAlbumName);
      default -> byAlbumName.thenComparing(byArtistName);
    };

    List<AlbumFolderEntity> sorted = new ArrayList<>(source);
    sorted.sort(comparator);

    List<AlbumDto> page = new ArrayList<>();
    for (AlbumFolderEntity album : slicePage(sorted, pageIndex, searchResultPageSize)) {
      page.add(SongLibraryMapper.toAlbumSummaryDto(album));
    }
    return page;
  }

  @Override
  public byte[] getGenreImagePng(Integer locationId, Integer genreId) {

    if (!isInitialized) {
      throw new SongLibraryServiceException("SongLibraryService has not been initialized yet!");
    }

    String genreName;
    try {
      genreName = getOrLoadRoot(locationId).getGenreById(genreId).getName();
    } catch (EntityDoesNotExistException ednee) {
      throw new ResourceNotFoundException("Could not find genre by id: " + genreId, ednee);
    }
    // The name becomes part of a file path: never let it climb out of the images directory.
    if (genreName == null || genreName.isBlank() || genreName.contains("/")
        || genreName.contains("\\") || genreName.contains("..")) {
      return null;
    }
    String fileName = genreName + ".png";

    Path overridePath = isBlank(dataDir) ? null : Path.of(dataDir, "images", fileName);
    long overrideModified = 0L;
    if (overridePath != null && Files.isRegularFile(overridePath)) {
      try {
        overrideModified = Files.getLastModifiedTime(overridePath).toMillis();
      } catch (IOException e) {
        overridePath = null;
      }
    } else {
      overridePath = null;
    }

    final Path sourcePath = overridePath;
    byte[] png = genreImageCache.computeIfAbsent(genreName + "|" + overrideModified, key -> {
      try (java.io.InputStream in = sourcePath != null
          ? Files.newInputStream(sourcePath)
          : SongLibraryServiceImpl.class.getClassLoader()
              .getResourceAsStream(BUNDLED_GENRE_IMAGE_PACKAGE + fileName)) {
        if (in == null) {
          return new byte[0];
        }
        byte[] rendered = GenreImageRenderer.renderWebImage(in);
        return rendered != null ? rendered : new byte[0];
      } catch (IOException e) {
        log.warn("Could not render genre image for genre: " + genreName, e);
        return new byte[0];
      }
    });
    return png.length > 0 ? png : null;
  }

  @Override
  public ArtistDto getArtistByName(Integer locationId, String artistName) {
    return getArtistByName(locationId, artistName, null);
  }

  @Override
  public ArtistDto getArtistByName(Integer locationId, String artistName, String genreName) {

    try {
      return SongLibraryMapper.toArtistDto(getOrLoadRoot(locationId).getArtistByName(artistName),
          genreName);
    } catch (EntityDoesNotExistException ednee) {
      throw new ResourceNotFoundException("Could not find artist by name: " + artistName, ednee);
    }
  }

  @Override
  public ArtistDto getArtistById(Integer locationId, Integer artistId) {
    return getArtistById(locationId, artistId, null);
  }

  @Override
  public ArtistDto getArtistById(Integer locationId, Integer artistId, String genreName) {

    try {
      return SongLibraryMapper.toArtistDto(getOrLoadRoot(locationId).getArtistById(artistId),
          genreName);
    } catch (EntityDoesNotExistException ednee) {
      throw new ResourceNotFoundException("Could not find artist by id: " + artistId, ednee);
    }
  }

  @Override
  public ArtistDto getArtistByAlbumId(Integer locationId, Integer albumId) {

    try {
      return SongLibraryMapper.toArtistDto(getOrLoadRoot(locationId).getArtistByAlbumId(albumId));
    } catch (EntityDoesNotExistException ednee) {
      throw new ResourceNotFoundException(
          "Could not find artist by album id: " + albumId, ednee);
    }
  }

  @Override
  public AlbumDto getAlbumById(Integer locationId, Integer albumId) {

    try {
      return SongLibraryMapper.toAlbumDto(getOrLoadRoot(locationId).getAlbumById(albumId));
    } catch (EntityDoesNotExistException ednee) {
      throw new ResourceNotFoundException("Could not find album by id: " + albumId, ednee);
    }
  }

  @Override
  public SongDto getSongById(Integer locationId, Integer albumId, Integer songId) {

    try {
      return SongLibraryMapper.toSongDto(getOrLoadRoot(locationId).getSongById(albumId, songId));
    } catch (EntityDoesNotExistException ednee) {
      throw new ResourceNotFoundException(
          "Could not find song by id: " + songId + " on album: " + albumId, ednee);
    }
  }


  // ADMIN ROLE METHODS -- always local to this instance's own location; never take a locationId.
  @Override
  public Integer scanFileSystemForSongs() throws SongScanFailedException {

    return scanFileSystemForSongs(new ScanProgressMonitor());
  }

  @Override
  public Integer scanFileSystemForSongs(ScanProgressMonitor monitor)
      throws SongScanFailedException {

    return scanFileSystemForSongs(new ScanRequest(this.ownRoot.getRootPath()), monitor);
  }

  @Override
  public Integer scanFileSystemForSongs(ScanRequest scanRequest) throws SongScanFailedException {

    return scanFileSystemForSongs(scanRequest, new ScanProgressMonitor());
  }

  @Override
  public Integer scanFileSystemForSongs(ScanRequest scanRequest, ScanProgressMonitor monitor)
      throws SongScanFailedException {

    requireNotMaster();

    String scanPath = scanRequest.scanPath();

    try {

      // What the library held before, to report what the scan added and removed.
      Set<String> albumPathsBefore = new HashSet<>();
      Set<String> songPathsBefore = new HashSet<>();
      collectLibraryPaths(this.ownRoot, albumPathsBefore, songPathsBefore);

      // Scan the file system for songs
      this.ownRoot.storeSongStatistics(this.dataDir);

      RootFolderEntity scannedRoot = songScanner.scanFileSystemForSongs(scanPath, monitor);

      // Last chance to cancel: from here on the scanned library replaces the current one.
      monitor.throwIfCancelled();
      applyLicenseCapacity(scannedRoot, monitor);

      // (getAlbums()/getSongs() aren't populated until initialize(), hence getAllAlbums().)
      List<AlbumFolderEntity> scannedAlbums = scannedRoot.getAllAlbums();
      int scannedSongCount =
          scannedAlbums.stream().mapToInt(album -> album.getChildSongs().size()).sum();
      monitor.report(new ScanProgressMonitor.Progress(ScanProgressMonitor.Phase.SAVING,
          scannedAlbums.size(), scannedSongCount, scannedAlbums.size(), ""));

      // SongScanner has no notion of LocationEntity -- wire it here so SongLibraryRepositoryJpaImpl
      // (which sources location_id from this) can persist the freshly-scanned tree.
      scannedRoot.setParentLocation(this.ownLocation);

      // Restore song num plays, persist, then re-initialize the scanned root
      scannedRoot.restoreSongStatisticsForRootPath(this.dataDir, scannedRoot.getRootPath());

      this.songLibraryRepository.storeAggregateRoot(scannedRoot);

      if (this.jpaRepositoryType) {

        RootFolderEntity rehydratedRoot = null;
        try {
          rehydratedRoot = this.songLibraryRepository.loadAggregateRoot(
              this.ownLocation.getPersistentIdentity());
        } catch (EntityDoesNotExistException ednee) {
          throw new SongLibraryServiceException(
              "Song library round-trip check failed: could not reload the song library for "
                  + "locationId [" + this.ownLocation.getPersistentIdentity()
                  + "] immediately after storing it.", ednee);
        }

        List<String> differences =
            SongLibraryStructuralComparator.findDifferences(scannedRoot, rehydratedRoot);
        if (!differences.isEmpty()) {
          throw new SongLibraryServiceException(
              "Song library round-trip check failed for locationId ["
                  + this.ownLocation.getPersistentIdentity()
                  + "] -- the tree reloaded from song_library does not match what was just "
                  + "scanned: " + differences);
        }
      }

      scannedRoot.storeSongStatistics(this.dataDir);
      scannedRoot.initialize();

      // If this scan found no genre folder anywhere in the library at all -- regardless of
      // song-library.use-top-folder-for-genre -- genre isn't usable here; auto-disable it so the
      // rest of the application (and its UI) stops pretending there's a genre concept. Persisted
      // the same way the Settings screen itself saves a change, so it sticks across restarts.
      // Best-effort: the new library has already been stored above, so a failure here must not
      // fail the scan (which would also skip the initialize() below and leave ownRoot stale).
      // saveOrApplyInMemory() still applies the change for this run if application.yml can't be
      // written (e.g. no external config file at all, as under @SpringBootTest).
      if (songScanner.isUseGenre() && scannedRoot.getGenres().isEmpty()
          && scannedRoot.getMediaGenres().isEmpty()
          && this.applicationSettingsManager != null) {
        try {
          this.applicationSettingsManager
              .saveOrApplyInMemory(Map.of("song-library.use-genre", Boolean.FALSE));
        } catch (RuntimeException e) {
          log.warn("Unable to auto-disable song-library.use-genre after a scan with no genre "
              + "folder; turning it off in the scanner for this run only", e);
          songScanner.setUseGenre(false);
        }
      }

      // Re-derive ownRoot/ownLocation from persisted state, same discovery path as startup.
      initialize();

      Set<String> albumPathsAfter = new HashSet<>();
      Set<String> songPathsAfter = new HashSet<>();
      collectLibraryPaths(this.ownRoot, albumPathsAfter, songPathsAfter);
      ScanProgressMonitor.LibraryDelta delta = new ScanProgressMonitor.LibraryDelta(
          countMissing(albumPathsAfter, albumPathsBefore),
          countMissing(albumPathsBefore, albumPathsAfter),
          countMissing(songPathsAfter, songPathsBefore),
          countMissing(songPathsBefore, songPathsAfter));
      monitor.setLibraryDelta(delta);
      log.info("Scan of [{}] changed the library: {}", scanPath, delta);

      // Publish the event
      eventPublisher.publishEvent(new ScanFileSystemForSongsEvent(
          scanPath, 
          albumPathsAfter.size(),
          songPathsAfter.size()));

      return Integer.valueOf(albumPathsAfter.size());
    } catch (SongLibraryServiceException sle) {
      throw sle;
    } catch (Exception e) {
      throw new SongScanFailedException(
          "Could not scan file system for songs in: " + scanPath
              + " with acceptedSongFileExtensions: " + songScanner.getAcceptedSongFileExtensions(),
          e);
    }
  }

  @Override
  public List<String> getIgnoredGenreFolders() {

    if (!hasOwnLibraryRootPath() || !songScanner.isUseGenre()) {
      return List.of();
    }
    return new IgnoredFolders(this.ownRoot.getRootPath()).genreFolders(
        !songScanner.isUseTopFolderForGenre(), songScanner.getAcceptedSongFileExtensions());
  }

  @Override
  public Integer changeIgnoredGenres(Collection<Integer> genreIdsToIgnore,
      Collection<String> foldersToUnignore, ScanProgressMonitor monitor)
      throws SongScanFailedException {

    requireNotMaster();

    RootFolderEntity rootBefore = this.ownRoot;
    List<Path> markersToCreate = new ArrayList<>();
    for (Integer genreId : genreIdsToIgnore) {
      try {
        markersToCreate.add(Path.of(rootBefore.getGenreById(genreId).getNaturalIdentity(),
            IgnoredFolders.MARKER_FILENAME));
      } catch (EntityDoesNotExistException e) {
        throw new SongLibraryServiceException("The library has changed. Open Edit Genres again.",
            e);
      }
    }
    List<Path> markersToDelete = new ArrayList<>();
    List<String> ignoredFolders = getIgnoredGenreFolders();
    for (String folder : foldersToUnignore) {
      if (!ignoredFolders.contains(folder)) {
        throw new SongLibraryServiceException("Not an ignored genre: " + folder);
      }
      markersToDelete.add(
          Path.of(rootBefore.getRootPath()).resolve(folder).resolve(IgnoredFolders.MARKER_FILENAME));
    }
    if (markersToDelete.isEmpty() && markersToCreate.size() >= rootBefore.getGenres().size()
        + rootBefore.getMediaGenres().size()) {
      throw new SongLibraryServiceException("At least one genre must remain.");
    }

    // What each file held before it was changed; null if it did not exist.
    Map<Path, byte[]> originals = new LinkedHashMap<>();
    try {
      for (Path marker : markersToDelete) {
        byte[] content = Files.readAllBytes(marker);
        Files.delete(marker);
        originals.put(marker, content);
      }
      for (Path marker : markersToCreate) {
        Files.createFile(marker);
        originals.put(marker, null);
      }
    } catch (IOException e) {
      restoreMarkers(originals);
      throw new SongLibraryServiceException(
          "The genres could not be changed, because a file could not be written or deleted: " + e, e);
    }

    log.info("Ignoring {}, no longer ignoring {}", markersToCreate, markersToDelete);
    monitor.setSkipInternetLookups(true);
    boolean scanned = false;
    try {
      Integer albumCount = scanFileSystemForSongs(monitor);
      scanned = true;
      return albumCount;
    } finally {
      if (!scanned && this.ownRoot == rootBefore) {
        restoreMarkers(originals);
      }
    }
  }

  private static void restoreMarkers(Map<Path, byte[]> originals) {

    originals.forEach((marker, content) -> {
      try {
        if (content == null) {
          Files.deleteIfExists(marker);
        } else {
          Files.write(marker, content);
        }
      } catch (IOException e) {
        log.warn("Could not restore [{}]: {}", marker, e.toString());
      }
    });
  }

  /**
   * Adds the path of every album folder and song file in {@code root} to the given sets. Walks the
   * folder tree rather than the album/song maps, which an empty or uninitialized root lacks.
   */
  private static void collectLibraryPaths(RootFolderEntity root, Set<String> albumPaths,
      Set<String> songPaths) {
    if (root == null) {
      return;
    }
    for (AlbumFolderEntity album : root.getAllAlbums()) {
      albumPaths.add(album.getNaturalIdentity());
      for (SongFileEntity song : album.getChildSongs()) {
        songPaths.add(song.getNaturalIdentity());
      }
    }
  }

  /** Number of entries of {@code from} that are not in {@code other}. */
  private static int countMissing(Set<String> from, Set<String> other) {
    int count = 0;
    for (String path : from) {
      if (!other.contains(path)) {
        count++;
      }
    }
    return count;
  }

  /**
   * Sets where the license features come from (standalone and slave modes only). Left unset, as on
   * master and in plain unit tests, no capacity limit applies.
   */
  public void setLicenseFeaturesSupplier(Supplier<LicenseFeatures> licenseFeaturesSupplier) {
    this.licenseFeaturesSupplier =
        licenseFeaturesSupplier != null ? licenseFeaturesSupplier : () -> LicenseFeatures.UNLIMITED;
  }

  /** Left unset, the library's videos and karaoke, if any, are never shown. */
  public void setVideoKaraokeEnabled(BooleanSupplier videoKaraokeEnabled) {
    this.videoKaraokeEnabled = requireNonNull(videoKaraokeEnabled);
  }

  /** Left unset in plain unit tests that don't care about the no-genre-folder auto-disable. */
  public void setApplicationSettingsManager(ApplicationSettingsManager applicationSettingsManager) {
    this.applicationSettingsManager = applicationSettingsManager;
  }

  /** Trims a scanned tree to the license's album and song capacity, telling the operator if so. */
  private void applyLicenseCapacity(RootFolderEntity scannedRoot, ScanProgressMonitor monitor) {

    LicenseFeatures features = this.licenseFeaturesSupplier.get();
    if (features == null || (features.maxAlbums() == null && features.maxSongs() == null)) {
      return;
    }

    int albumsFound = scannedRoot.getAllAlbums().size();
    int removed = scannedRoot.truncateToCapacity(features.maxAlbums(), features.maxSongs());
    if (removed > 0) {
      String notice = String.format(
          "The Free/Trial license imports at most %,d albums and %,d songs: %,d of the %,d albums "
              + "found were imported. Purchase a license at jukeanator.com to load the full library.",
          features.maxAlbums(), features.maxSongs(), albumsFound - removed, albumsFound);
      log.warn(notice);
      monitor.setLicenseLimitNotice(notice);
    }
  }

  @Override
  public Integer resetSongStatistics() {

    requireNotMaster();

    try {

      // Reset all the song statistics
      this.ownRoot.resetSongStatistics();

      // CDStats.TXT also holds the play counts of ignored genres, which must not come back later
      if (Files.exists(Path.of(this.dataDir, RootFolderEntity.CD_STATS))) {
        this.ownRoot.storeSongStatistics(this.dataDir, false);
      }

      // Store the song library
      this.songLibraryRepository.storeAggregateRoot(this.ownRoot);

      // Initialize the song library
      initialize();

      // Publish the event
      eventPublisher.publishEvent(new SongStatisticsChangedEvent());

      return Integer.valueOf(this.ownRoot.getAlbums().size());

    } catch (Exception e) {
      throw new SongLibraryServiceException("Could not reset song statistics", e);
    }
  }

  @Override
  public Integer restoreSongStatistics(String filename) {

    requireNotMaster();

    try {

      // Restore the song statistics
      this.ownRoot.restoreSongStatisticsForFile(this.ownRoot.getRootPath(), filename);

      // Store the song library
      this.songLibraryRepository.storeAggregateRoot(this.ownRoot);

      // Initialize the song library
      initialize();

      // Publish the event
      eventPublisher.publishEvent(new SongStatisticsChangedEvent());

      return Integer.valueOf(this.ownRoot.getAlbums().size());

    } catch (Exception e) {
      throw new SongLibraryServiceException("Could not restore song statistics from: " + filename, e);
    }
  }

  @Override
  public Integer storeSongLibraryAndStatistics() {

    requireNotMaster();

    // Before the first scan completes, ownRoot is the empty placeholder with no music folder (see
    // initialize()). Persisting it -- e.g. from SongLibraryScheduler's shutdown hook when the app is
    // closed before choosing a folder -- would leave an empty library behind that loads cleanly on
    // the next start, so the operator would never be asked for a music folder again.
    if (!hasOwnLibraryRootPath()) {
      log.info("No music folder has been scanned yet -- not storing the empty song library.");
      return Integer.valueOf(0);
    }

    try {

      // Store the song library
      this.songLibraryRepository.storeAggregateRoot(this.ownRoot);

      if (this.jpaRepositoryType) {

        // Keep a filesystem (.oos) backup of the in-memory library up to date too, so this
        // instance can be switched back to repositoryType: filesystem later without losing data
        // -- the reverse of adoptLocalOosFileIntoJpaStore's filesystem-to-JPA migration.
        new SongLibraryRepositoryFileSystemImpl(this.dataDir).storeAggregateRoot(this.ownRoot);
      }

      // Store the song statistics. Num-plays are already kept current per-event under JPA (via
      // SongLibraryRepository.updateNumPlaysForSong()), but CDStats.TXT is also the persistent
      // record that a filesystem-mode scan reads back via restoreSongStatisticsForRootPath() to
      // carry num-plays forward across a rescan -- so keep it current even under JPA in case this
      // instance is later switched back to repositoryType: filesystem and rescanned.
      this.ownRoot.storeSongStatistics(this.dataDir);

      return Integer.valueOf(this.ownRoot.getAlbums().size());

    } catch (Exception e) {
      throw new SongLibraryServiceException(
          "Could not store song library and statistics to: " + this.dataDir, e);
    }
  }

  @Override
  public List<AlbumMetadataDto> searchInternetForAlbumMetadata(String artistName, String albumName,
      int limit) {

    requireNotMaster();

    try {

      List<AlbumMetadataDto> albumMetadataResults =
          this.songScanner.searchInternetForAlbumMetadata(artistName, albumName, limit);

      return albumMetadataResults;

    } catch (Exception e) {
      throw new SongLibraryServiceException("Could not search internet for album metadata for artist: "
          + artistName + " and album: " + albumName, e);
    }
  }

  @Override
  public AlbumMetadataDto updateAlbumMetadata(Integer albumId, AlbumMetadataDto albumMetadata) {

    requireNotMaster();

    try {

      AlbumFolderEntity album = this.ownRoot.getAlbumById(albumId);
      AlbumMetaDataFileEntity existing = album.getMetaData();

      // Edits only change the record label, release date and explicit flag; a blank genre or
      // cover art URL in the request keeps the value already stored rather than wiping it.
      String genre = isBlank(albumMetadata.genre()) ? existing.getGenre() : albumMetadata.genre();
      String coverArtUrl = isBlank(albumMetadata.coverArtUrl()) ? existing.getCoverArtUrl()
          : albumMetadata.coverArtUrl();

      AlbumMetadataDto merged = new AlbumMetadataDto(albumMetadata.artistName(),
          albumMetadata.albumName(), albumMetadata.recordLabel(), albumMetadata.releaseDate(),
          genre, coverArtUrl, albumMetadata.hasExplicit(), albumMetadata.isEmpty());

      existing.writeMetadataToFileSystem(merged);

      // Persist to the repository too (with JPA, album metadata is read from the database on the
      // next startup, not from the file just written), then let views refresh their album data.
      Integer locationId = getOwnLocationId();
      this.songLibraryRepository.updateAlbumMetadata(this.ownRoot, locationId, albumId, existing);
      eventPublisher.publishEvent(new AlbumMetadataChangedEvent(locationId, albumId));

      return merged;

    } catch (Exception e) {
      throw new SongLibraryServiceException("Could not update metadata for album: " + albumId, e);
    }
  }

  @Override
  public String downloadAlbumCoverArt(DownloadAlbumCoverArtRequest downloadAlbumCoverArtRequest) {

    requireNotMaster();

    try {

      AlbumFolderEntity album =
          this.ownRoot.getAlbumById(downloadAlbumCoverArtRequest.albumId());

      String coverArtPath = album.getCoverArtPath();

      this.songScanner.downloadCoverArt(coverArtPath,
          downloadAlbumCoverArtRequest.coverArtUrl());

      return coverArtPath;

    } catch (Exception e) {
      throw new SongLibraryServiceException(
          "Could not download cover art for: " + downloadAlbumCoverArtRequest, e);
    }
  }

  @Override
  public Boolean authenticateForAdminPanel(
      AuthenticateForAdminPanelRequest authenticateForAdminPanelRequest) {

    requireNotMaster();

    String username = authenticateForAdminPanelRequest.username();
    String password = authenticateForAdminPanelRequest.password();

    if (username == null || username.isBlank() || password == null || password.isBlank()) {
      return Boolean.FALSE;
    }

    String lowerUsername = username.toLowerCase();

    if ("admin".equals(lowerUsername) || "owner".equals(lowerUsername)) {
      return authenticatePassword(password, lowerUsername);
    }

    return Boolean.FALSE;
  }

  // Checks <accountName>.sha, or a migrated legacy <accountName>.md5 -- see
  // AdminPasswordAuthenticator.
  private Boolean authenticatePassword(String password, String accountName) {

    try {
      return AdminPasswordAuthenticator.authenticate(Path.of(this.dataDir), accountName, password);

    } catch (IOException e) {
      throw new SongLibraryServiceException(
          "Could not authenticate password for account: " + accountName, e);
    }
  }

  @Override
  public Boolean changeAdminPassword(ChangeAdminPasswordRequest changeAdminPasswordRequest) {

    requireNotMaster();

    String accountName = changeAdminPasswordRequest.accountName();
    String newPassword = changeAdminPasswordRequest.newPassword();

    if (accountName == null || newPassword == null) {
      return Boolean.FALSE;
    }

    String lowerAccountName = accountName.toLowerCase();

    if (!"admin".equals(lowerAccountName) && !"owner".equals(lowerAccountName)) {
      return Boolean.FALSE;
    }

    if (newPassword.length() != 8
        || newPassword.equalsIgnoreCase(AdminPasswordAuthenticator.DEFAULT_PASSWORD)) {
      return Boolean.FALSE;
    }

    try {
      AdminPasswordAuthenticator.setPassword(Path.of(this.dataDir), lowerAccountName, newPassword);
      return Boolean.TRUE;

    } catch (IOException e) {
      throw new SongLibraryServiceException(
          "Could not change password for account: " + lowerAccountName, e);
    }
  }

  @Override
  public Boolean isLibraryLoadFailedAtStartup() {
    return this.libraryLoadFailedAtStartup;
  }

  @Override
  public Boolean isInitialLibraryScanNeeded() {

    if (this.isMaster) {
      return Boolean.FALSE;
    }
    // getAllAlbums() rather than getAlbums(): the latter is only populated by initialize(), which
    // a freshly-loaded root may not have had yet.
    return this.libraryLoadFailedAtStartup
        || !hasOwnLibraryRootPath()
        || this.ownRoot.getAllAlbums().isEmpty();
  }

  @Override
  public String getOwnLibraryRootPath() {
    return hasOwnLibraryRootPath() ? this.ownRoot.getRootPath() : "";
  }

  private boolean hasOwnLibraryRootPath() {
    return this.ownRoot != null && this.ownRoot.getRootPath() != null
        && !this.ownRoot.getRootPath().isBlank();
  }

  // Repository methods
  @Override
  public RootFolderEntity getSongLibraryRoot(Integer locationId) {
    return getOrLoadRoot(locationId);
  }

  @Override
  public Integer getOwnLocationId() {
    return this.ownLocation != null ? this.ownLocation.getPersistentIdentity() : null;
  }

  @Override
  public LocationEntity getOwnLocation() {
    return this.ownLocation;
  }

  @Override
  public boolean isUseGenre() {
    return this.songScanner.isUseGenre();
  }

  @Override
  public void reinitializeOwnLocation() {
    initialize();
  }

  @Override
  public void renameOwnLocationLibraryFileIfNameChanged(String previousLocationName) {

    requireNotMaster();

    // getLocationName() delegates to parentLocation.getName() -- the very same LocationEntity
    // LocationService#updateOwnLocationInfo just mutated in place, so this already reflects the
    // new name by the time this is called.
    String currentLocationName = this.ownRoot.getLocationName();
    if (Objects.equals(previousLocationName, currentLocationName)) {
      return;
    }

    this.songLibraryRepository.renameLocationLibraryFile(previousLocationName,
        currentLocationName);

    if (this.jpaRepositoryType) {

      // Under JPA, the primary repository has no per-location file of its own to rename (see
      // SongLibraryRepository#renameLocationLibraryFile's no-op default) -- the call above was a
      // no-op. But storeSongLibraryAndStatistics() keeps a .oos backup on disk under JPA too (so
      // this instance can be switched back to repositoryType: filesystem later without losing
      // data), and that backup's filename is just as location-name-derived as the filesystem
      // repository's own file. Rename it here too, so it doesn't linger under the old name as an
      // orphan until the next storeSongLibraryAndStatistics() call writes a second file under the
      // new name.
      new SongLibraryRepositoryFileSystemImpl(this.dataDir)
          .renameLocationLibraryFile(previousLocationName, currentLocationName);
    }
  }

  @Override
  public RootFolderEntity loadAggregateRoot(String naturalIdentity)
      throws EntityDoesNotExistException {

    return this.songLibraryRepository.loadAggregateRoot(naturalIdentity);
  }

  @Override
  public RootFolderEntity loadAggregateRoot(int persistentIdentity)
      throws EntityDoesNotExistException {

    return this.songLibraryRepository.loadAggregateRoot(persistentIdentity);
  }

  @Override
  public void storeAggregateRoot(RootFolderEntity root) {

    this.songLibraryRepository.storeAggregateRoot(root);
  }

  // Command methods
  @Override
  public CommandResponse processCommand(CommandRequest commandRequest) {

    throw new SongLibraryServiceException("Not implemented yet!");
  }

  // Query methods
  @Override
  public QueryResponse<QueryRequest, QueryResponseItem> processQuery(QueryRequest queryRequest) {

    throw new SongLibraryServiceException("Not implemented yet!");
  }

  // Event handlers -- only ever fired for this instance's own local queue activity (a remote
  // location's mutation happens on the owning slave's own process; that event never crosses to
  // master), so these always operate on ownRoot.
  @EventListener
  public void handleSongAddedToQueueEvent(SongAddedToQueueEvent event) {

    try {

      // Update the number of song plays and store to the repository
      Integer locationId = getOwnLocationId();
      Integer albumId = event.queueEntry().song().albumId();
      Integer songId = event.queueEntry().song().songId();
      
      SongFileEntity song = this.ownRoot.getSongById(
          event.queueEntry().song().albumId(), 
          event.queueEntry().song().songId());

      Integer numPlays = song.incrementNumPlays();

      this.songLibraryRepository.updateNumPlaysForSong(
          ownRoot, 
          locationId, 
          albumId,
          songId, 
          numPlays);

      publishSongStatisticsChangedInBackground();

    } catch (EntityDoesNotExistException ednee) {
      throw new SongLibraryServiceException("Could not increment num plays for: " + event.queueEntry(),
          ednee);
    }
  }

  @EventListener
  public void handleMultipleSongsAddedToQueueEvent(MultipleSongsAddedToQueueEvent event) {

    try {

      for (SongQueueEntryDto queueEntry : event.queueEntries()) {

        // Update the number of song plays and store to the repository
        Integer locationId = getOwnLocationId();
        Integer albumId = queueEntry.song().albumId();
        Integer songId = queueEntry.song().songId();
        
        SongFileEntity song = this.ownRoot.getSongById(
            queueEntry.song().albumId(), 
            queueEntry.song().songId());

        Integer numPlays = song.incrementNumPlays();

        this.songLibraryRepository.updateNumPlaysForSong(
            ownRoot, 
            locationId, 
            albumId,
            songId, 
            numPlays);
      }

      publishSongStatisticsChangedInBackground();

    } catch (EntityDoesNotExistException ednee) {
      throw new SongLibraryServiceException("Could not increment num plays for: " + event.queueEntries(),
          ednee);
    }
  }

  /**
   * Publishes {@link SongStatisticsChangedEvent} on the {@code song-statistics-refresh} thread
   * instead of the caller's. Its listeners recompute the genres and "by popularity" lists for the
   * kiosk screen and the WebSocket broadcast (about 0.4 s together), which a queue add no longer
   * waits for: they only refresh other screens. A burst of adds produces at most one queued
   * refresh, and it runs after the play counts it reflects were updated.
   */
  private void publishSongStatisticsChangedInBackground() {
    if (!statisticsRefreshPending.compareAndSet(false, true)) {
      return; // the refresh already waiting will include this play
    }
    statisticsRefreshExecutor.execute(new SecurityContextPropagatingRunnable(() -> {
      statisticsRefreshPending.set(false);
      try {
        eventPublisher.publishEvent(new SongStatisticsChangedEvent());
      } catch (RuntimeException e) {
        log.error("Could not refresh song statistics in the background", e);
      }
    }, SystemPrincipal.SystemAuthenticationToken.INSTANCE));
  }

  // Master-only in practice (a slave's own library never publishes this for itself). Evicts the
  // cached RootFolderEntity so the next getOrLoadRoot() call re-reads the just-updated JPA rows
  // instead of continuing to serve whatever tree was cached on this location's first browse/search
  // -- see getOrLoadRoot()'s class-level comment on songLibraryRoots. Without this, a re-sync's
  // fixes (e.g. corrected song artist credits) are invisible until the master process restarts.
  @EventListener
  public void handleLocationLibrarySyncedEvent(LocationLibrarySyncedEvent event) {
    this.songLibraryRoots.remove(event.locationId());
  }

  /**
   * Applies {@code song-library} changes saved by the Settings screen: the search page size takes
   * effect on the next search, the scanner settings on the next library scan, and new Discogs
   * credentials on the next internet lookup.
   */
  @EventListener
  @Override
  public void handleApplicationSettingsChangedEvent(ApplicationSettingsChangedEvent event) {

    if (!event.touchesSection("song-library")) {
      return;
    }
    if (event.has("song-library.search-result-page-size")) {
      this.searchResultPageSize = event.get("song-library.search-result-page-size", Integer.class);
    }
    if (event.has("song-library.requires-metadata")) {
      songScanner.setRequiresMetadata(event.get("song-library.requires-metadata", Boolean.class));
    }
    if (event.has("song-library.disable-internet-search")) {
      songScanner.setDisableInternetSearch(
          event.get("song-library.disable-internet-search", Boolean.class));
    }
    if (event.has("song-library.use-genre")) {
      songScanner.setUseGenre(event.get("song-library.use-genre", Boolean.class));
    }
    if (event.has("song-library.use-top-folder-for-genre")) {
      songScanner.setUseTopFolderForGenre(
          event.get("song-library.use-top-folder-for-genre", Boolean.class));
    }
    if (event.has("song-library.accepted-song-file-extensions")) {
      Set<String> extensions = new LinkedHashSet<>();
      for (Object extension : event.get("song-library.accepted-song-file-extensions",
          Collection.class)) {
        extensions.add(extension.toString());
      }
      songScanner.setAcceptedSongFileExtensions(extensions);
    }
    if (event.has(ApplicationSettingsCatalog.VIDEO_FILE_EXTENSIONS)) {
      Set<String> extensions = new LinkedHashSet<>();
      for (Object extension : event.get(ApplicationSettingsCatalog.VIDEO_FILE_EXTENSIONS,
          Collection.class)) {
        extensions.add(extension.toString());
      }
      songScanner.setAcceptedVideoFileExtensions(extensions);
    }
    if (event.has("song-library.discogs.consumer-key")
        || event.has("song-library.discogs.consumer-secret")) {
      songScanner.getDiscogsClientWrapper().updateCredentials(
          event.get("song-library.discogs.consumer-key", String.class),
          event.get("song-library.discogs.consumer-secret", String.class));
    }
    log.info("Song library settings reloaded from settings: {}", event.paths());
  }
}
