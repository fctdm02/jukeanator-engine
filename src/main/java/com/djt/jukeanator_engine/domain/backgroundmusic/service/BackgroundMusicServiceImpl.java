package com.djt.jukeanator_engine.domain.backgroundmusic.service;

import static java.util.Objects.requireNonNull;
import java.io.IOException;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import com.djt.jukeanator_engine.config.settings.ApplicationSettingsChangedEvent;
import com.djt.jukeanator_engine.domain.backgroundmusic.config.BackgroundMusicProperties;
import com.djt.jukeanator_engine.domain.backgroundmusic.exception.BackgroundMusicServiceException;
import com.djt.jukeanator_engine.domain.backgroundmusic.model.BackgroundMusicSongEntity;
import com.djt.jukeanator_engine.domain.backgroundmusic.model.SmartAdditionReason;
import com.djt.jukeanator_engine.domain.backgroundmusic.model.SmartBackgroundMusicSongEntity;
import com.djt.jukeanator_engine.domain.backgroundmusic.repository.BackgroundMusicRepository;
import com.djt.jukeanator_engine.domain.backgroundmusic.repository.SmartBackgroundMusicRepository;
import com.djt.jukeanator_engine.domain.backgroundmusic.service.utils.BackgroundMusicHelper;
import com.djt.jukeanator_engine.domain.common.exception.EntityDoesNotExistException;
import com.djt.jukeanator_engine.domain.common.security.SystemPrincipal;
import com.djt.jukeanator_engine.domain.location.event.OwnLocationIdChangedEvent;
import com.djt.jukeanator_engine.domain.songlibrary.event.ScanFileSystemForSongsEvent;
import com.djt.jukeanator_engine.domain.songlibrary.model.AlbumFolderEntity;
import com.djt.jukeanator_engine.domain.songlibrary.model.RootFolderEntity;
import com.djt.jukeanator_engine.domain.songlibrary.model.SongFileEntity;
import com.djt.jukeanator_engine.domain.songlibrary.model.VideoSongFileEntity;
import com.djt.jukeanator_engine.domain.songlibrary.service.SongLibraryService;
import com.djt.jukeanator_engine.domain.songplayer.event.SongPlaybackStartedEvent;
import com.djt.jukeanator_engine.domain.songqueue.dto.SongIdentifier;
import com.djt.jukeanator_engine.domain.songqueue.dto.SongQueueEntryDto;
import com.djt.jukeanator_engine.domain.songqueue.event.SongQueueChangedEvent;

/**
 * @author tmyers
 */
public class BackgroundMusicServiceImpl implements BackgroundMusicService {

  private static final Logger log = LoggerFactory.getLogger(BackgroundMusicServiceImpl.class);

  private final SongLibraryService songLibraryService;
  private final BackgroundMusicRepository backgroundMusicRepository;
  private final SmartBackgroundMusicRepository smartBackgroundMusicRepository;
  private final BackgroundMusicHelper backgroundMusicHelper = new BackgroundMusicHelper();

  private final String dataDir;

  private boolean enableBackgroundMusic;
  private final boolean enableSmartBackgroundMusicAdditions;
  // Volatile: reloaded from the Settings screen, see handleApplicationSettingsChangedEvent(). The
  // additions window and holdback apply to the next pick; factor, favorite-albums percentage and
  // min plays apply the next time the smart-addition pool is rebuilt (end of a played cycle).
  private volatile int smartBackgroundMusicAdditionsFactor;
  private volatile int smartBackgroundMusicAdditionsBegin;
  private volatile int smartBackgroundMusicAdditionsEnd;
  private volatile int smartBackgroundMusicMinPlays;
  private volatile double smartBackgroundMusicFavoriteAlbumsPercentage;
  private volatile int cycleBoundaryHoldback;

  // ── Core background-music in-memory cache (Item 5) ────────────────────────
  private List<BackgroundMusicSongEntity> allSongs = new ArrayList<>();
  private Map<Integer, BackgroundMusicSongEntity> songsById = new HashMap<>();
  private Map<String, Integer> normalizedPathToId = new HashMap<>();
  private List<Integer> notPlayedIds = new ArrayList<>();
  private Set<String> currentPlaylistPaths = new HashSet<>();

  // ── Cycle-boundary holdback (see #selectCycleHoldbackIds): the most recently played/queued
  // songs of the cycle that just completed, kept out of the next cycle's picks until that many
  // picks have been made. Not persisted -- a restart simply starts with no holdback. ──────────
  private Set<Integer> backgroundHoldbackIds = new HashSet<>();
  private Set<Integer> smartHoldbackIds = new HashSet<>();
  private int backgroundPicksUntilHoldbackRelease = 0;
  private int smartPicksUntilHoldbackRelease = 0;

  // ── Genres excluded from smart-addition candidate selection ───────────────
  private Set<String> excludedGenres = new HashSet<>();

  // ── Favorite albums (forward-slash-normalized path suffixes, see #isFavoriteAlbum) whose songs
  // are interleaved into the smart-addition pool with no source song — see
  // SmartAdditionReason.SONG_FROM_FAVORITE_ALBUM.
  private Set<String> favoriteAlbumPaths = new HashSet<>();

  // ── Smart-additions in-memory cache (disposable per-cycle pool) ───────────
  private List<SmartBackgroundMusicSongEntity> smartPool = new ArrayList<>();
  private Map<Integer, SmartBackgroundMusicSongEntity> smartSongsById = new HashMap<>();
  private Map<String, Integer> smartNormalizedPathToId = new HashMap<>();
  private List<Integer> smartNotPlayedIds = new ArrayList<>();

  // ── Live song-queue contents (normalized paths), kept in sync via
  // SongQueueChangedEvent — used to avoid picking a song that's already queued but hasn't
  // played yet. ─────────────────────────────────────────────────────────────
  private Set<String> currentlyQueuedPaths = new HashSet<>();

  public BackgroundMusicServiceImpl(String dataDir,
      BackgroundMusicProperties backgroundMusicProperties,
      SongLibraryService songLibraryService, BackgroundMusicRepository backgroundMusicRepository,
      SmartBackgroundMusicRepository smartBackgroundMusicRepository) {

    requireNonNull(dataDir, "dataDir cannot be null");
    requireNonNull(backgroundMusicProperties, "backgroundMusicProperties cannot be null");
    requireNonNull(songLibraryService, "songLibraryService cannot be null");
    requireNonNull(backgroundMusicRepository, "backgroundMusicRepository cannot be null");
    requireNonNull(smartBackgroundMusicRepository, "smartBackgroundMusicRepository cannot be null");

    this.dataDir = dataDir;
    this.songLibraryService = songLibraryService;
    this.backgroundMusicRepository = backgroundMusicRepository;
    this.smartBackgroundMusicRepository = smartBackgroundMusicRepository;

    this.enableBackgroundMusic = backgroundMusicProperties.isEnableBackgroundMusic();
    this.enableSmartBackgroundMusicAdditions =
        backgroundMusicProperties.isEnableSmartBackgroundMusicAdditions();
    this.smartBackgroundMusicAdditionsFactor =
        backgroundMusicProperties.getSmartBackgroundMusicAdditionsFactor();
    this.smartBackgroundMusicAdditionsBegin =
        backgroundMusicProperties.getSmartBackgroundMusicAdditionsBegin();
    this.smartBackgroundMusicAdditionsEnd =
        backgroundMusicProperties.getSmartBackgroundMusicAdditionsEnd();
    this.smartBackgroundMusicMinPlays = backgroundMusicProperties.getSmartBackgroundMusicMinPlays();
    this.smartBackgroundMusicFavoriteAlbumsPercentage =
        backgroundMusicProperties.getSmartBackgroundMusicFavoriteAlbumsPercentage();
    this.cycleBoundaryHoldback = Math.max(0, backgroundMusicProperties.getCycleBoundaryHoldback());

    initialize();
  }

  /**
   * Runs during bean construction (from the constructor), which happens while Spring is still
   * refreshing the application context — before {@code LocalSecurityContextConfigurer} installs
   * the EDT auth and before any HTTP request has run the JWT filter. {@link #loadAndReconcile()}
   * may call into secured services (e.g. {@code SongLibraryService.getSongLibraryRoot()}
   * for smart additions), which {@code ServiceSecurityAspect} would otherwise reject, so install
   * the SYSTEM principal for the duration of startup initialization — mirrors
   * {@code SongQueueServiceImpl#initialize()}.
   */
  private void initialize() {

    SecurityContext startupCtx = SecurityContextHolder.createEmptyContext();
    startupCtx.setAuthentication(SystemPrincipal.SystemAuthenticationToken.INSTANCE);
    SecurityContextHolder.setContext(startupCtx);
    try {
      initializeInternal();
    } finally {
      SecurityContextHolder.clearContext();
    }
  }

  private void initializeInternal() {

    log.info("enableBackgroundMusic: " + this.enableBackgroundMusic);
    log.info("enableSmartBackgroundMusicAdditions: " + this.enableSmartBackgroundMusicAdditions);
    log.info("smartBackgroundMusicAdditionsFactor: " + this.smartBackgroundMusicAdditionsFactor);
    log.info("smartBackgroundMusicAdditionsBegin: " + this.smartBackgroundMusicAdditionsBegin);
    log.info("smartBackgroundMusicAdditionsEnd: " + this.smartBackgroundMusicAdditionsEnd);
    log.info("smartBackgroundMusicMinPlays: " + this.smartBackgroundMusicMinPlays);
    log.info("smartBackgroundMusicFavoriteAlbumsPercentage: "
        + this.smartBackgroundMusicFavoriteAlbumsPercentage);
    log.info("cycleBoundaryHoldback: " + this.cycleBoundaryHoldback);

    if (!this.enableBackgroundMusic) {
      return;
    }

    // Try first to load the playlist from BackgroundMusic.TXT and reconcile it against the
    // persisted repository.
    try {

      loadAndReconcile();

    } catch (Exception e1) {

      // NOTE: If unable to load BackgroundMusic.TXT (missing or empty), then fall back to using
      // the most popular songs. The retry below will self-heal the repository from the
      // freshly-created file.
      log.error("Unable to initialize background music playlist, error: " + e1.getMessage());

      try {

        createBackgroundMusicFromTopSongs();
        loadAndReconcile();

      } catch (Exception e) {

        // NOTE: If unable to create a playlist from the most popular songs, disable the feature.
        log.error(
            "Unable to auto-populate background music playlist with top songs, error: "
                + e.getMessage());

        this.enableBackgroundMusic = false;
      }
    }
  }

  /**
   * Reads the canonical playlist from {@code BackgroundMusic.TXT}, loads the persisted
   * {@link BackgroundMusicSongEntity} collection, and reconciles the two: any playlist path not
   * yet known becomes a new entity (persisted with {@code timeLastPlayed=null}). Entities for
   * paths no longer present in the playlist are left untouched in the repository, but excluded
   * from the not-played selection cache. Also (re)loads the smart-addition genre exclusions list.
   *
   * <p>
   * If {@code SmartBackgroundMusicSongs.json} does not exist yet (no prior smart-additions run),
   * the smart pool is fully (re)generated from every source song currently in
   * {@code BackgroundMusic.TXT} — see {@link #refreshSmartAdditionPool()} — so the whole smart
   * list can be inspected up front rather than trickling in lazily.
   */
  private void loadAndReconcile() throws IOException {

    List<String> playlistPaths = backgroundMusicHelper.readBackgroundMusicPlaylist(this.dataDir)
        .stream()
        .map(backgroundMusicHelper::normalizeDriveLetterBackslashes)
        .distinct()
        .collect(Collectors.toList());

    // An empty playlist (e.g. a zero-byte file left by a failed copy) is treated the same as a
    // missing one, so the caller's top-songs fallback runs instead of silently loading an empty
    // pool that never queues anything.
    if (playlistPaths.isEmpty()) {
      throw new IOException("Background music playlist file is empty in: " + this.dataDir);
    }
    this.currentPlaylistPaths = new HashSet<>(playlistPaths);

    List<String> genreExclusions =
        backgroundMusicHelper.readSmartBackgroundMusicGenreExclusions(this.dataDir);
    this.excludedGenres = genreExclusions.stream()
        .map(String::toLowerCase)
        .collect(Collectors.toCollection(HashSet::new));

    List<String> albumInclusions =
        backgroundMusicHelper.readSmartBackgroundMusicAlbumInclusions(this.dataDir);
    this.favoriteAlbumPaths = albumInclusions.stream()
        .map(BackgroundMusicServiceImpl::normalizeAlbumInclusionPath)
        .collect(Collectors.toCollection(HashSet::new));

    this.allSongs = new ArrayList<>(backgroundMusicRepository.loadAll());
    rebuildSongsById();

    Set<String> knownPaths = new HashSet<>();
    for (BackgroundMusicSongEntity song : allSongs) {
      knownPaths.add(normalizedPath(song));
    }

    boolean changed = false;
    for (String path : playlistPaths) {
      if (!knownPaths.contains(path)) {
        allSongs.add(new BackgroundMusicSongEntity(null, path));
        knownPaths.add(path);
        changed = true;
      }
    }

    // Backfill/re-sync each entry's referential songIdentifier against the current library --
    // covers both rows that never had one (pre-existing data) and rows whose id drifted since a
    // rescan. Best-effort: if the library root isn't available yet, just skip this pass.
    try {
      RootFolderEntity libraryRoot =
          this.songLibraryService.getSongLibraryRoot(this.songLibraryService.getOwnLocationId());
      for (BackgroundMusicSongEntity song : allSongs) {
        SongIdentifier refreshed = resolveSongIdentifier(libraryRoot, normalizedPath(song));
        if (refreshed != null && !refreshed.equals(song.getSongIdentifier())) {
          song.setSongIdentifier(refreshed);
          changed = true;
        }
      }
    } catch (Exception e) {
      log.debug("loadAndReconcile: could not backfill song identifiers: {}", e.getMessage());
    }

    if (changed) {
      backgroundMusicRepository.storeAll(allSongs);
      rebuildSongsById();
    }

    rebuildNotPlayedCache();

    boolean smartPoolFileExists = smartBackgroundMusicRepository.exists();
    this.smartPool = new ArrayList<>(smartBackgroundMusicRepository.loadAll());
    rebuildSmartCaches();

    if (!smartPoolFileExists && enableSmartBackgroundMusicAdditions) {
      refreshSmartAdditionPool();
    }
  }

  private void rebuildSongsById() {

    this.songsById = new HashMap<>();
    this.normalizedPathToId = new HashMap<>();
    for (BackgroundMusicSongEntity song : allSongs) {
      songsById.put(song.getPersistentIdentity(), song);
      normalizedPathToId.put(normalizedPath(song), song.getPersistentIdentity());
    }
  }

  private String normalizedPath(BackgroundMusicSongEntity song) {
    return backgroundMusicHelper.normalizeDriveLetterBackslashes(song.getSongFilePath());
  }

  private void rebuildNotPlayedCache() {

    this.notPlayedIds = allSongs.stream()
        .filter(BackgroundMusicSongEntity::isNotYetPlayed)
        .filter(song -> currentPlaylistPaths.contains(normalizedPath(song)))
        .map(BackgroundMusicSongEntity::getPersistentIdentity)
        .collect(Collectors.toCollection(ArrayList::new));
  }

  private void createBackgroundMusicFromTopSongs() throws IOException {

    RootFolderEntity songLibraryRoot =
        this.songLibraryService.getSongLibraryRoot(this.songLibraryService.getOwnLocationId());

    List<SongFileEntity> songs = new ArrayList<>(songLibraryRoot.getSongs());
    songs.sort((s1, s2) -> Integer.compare(s2.getNumPlays() == null ? 0 : s2.getNumPlays(),
        s1.getNumPlays() == null ? 0 : s1.getNumPlays()));

    List<String> topSongPathNames = new ArrayList<>();
    for (SongFileEntity song : songs) {

      topSongPathNames.add(song.getNaturalIdentity());

      if (topSongPathNames.size() >= 500) {
        break;
      }
    }

    backgroundMusicHelper.createBackgroundMusicFromTopSongs(this.dataDir, topSongPathNames);
  }

  @Override
  public boolean isEnabled() {
    return this.enableBackgroundMusic;
  }

  private Integer pickRandom(List<Integer> ids) {

    if (ids.size() == 1) {
      return ids.get(0);
    }
    int index = ThreadLocalRandom.current().nextInt(ids.size());
    return ids.get(index);
  }

  /**
   * NOTE: Selection is read-only — it does <b>not</b> mark the chosen song as played or remove
   * it from the not-played pool. The caller does that via {@link #markSongQueued} once the song is
   * actually queued, and {@link #handleSongPlaybackStartedEvent} stamps it again (and counts the
   * play) once it actually starts playing.
   *
   * <p>
   * A background-music entry can reference a path that is no longer present in the song library
   * (e.g. the library was rescanned/reloaded and is stale relative to {@code BackgroundMusic.TXT}).
   * Such candidates are skipped rather than allowed to fail the whole call — one bad path should
   * not prevent every other eligible song from being selected, and previously this crashed
   * application startup via {@code SongQueueServiceImpl}'s cold-start queue seeding. A skipped
   * candidate is also dropped from the not-played pool for the rest of the current cycle, so a
   * cycle whose only remaining songs are unresolvable still resets.
   *
   * <p>
   * Candidates that fail {@code isQueueable} are skipped for the rest of this call but -- unlike
   * unresolvable songs -- stay in the not-played pool, since they may become queueable later in the
   * cycle (e.g. explicit songs once the evening window opens). If every song left in the current
   * cycle fails it, the cycle is completed early and a new one started, so that songs which
   * <em>can</em> be queued are drawn instead; otherwise the unqueueable leftovers would be the only
   * candidates on every draw and background music would stop entirely. The early reset is skipped
   * when the current cycle has made no progress yet (nothing played or queued since it began),
   * since a new cycle would contain exactly the same songs.
   *
   * <p>
   * Each pass through the loop either returns a song, throws, or permanently excludes one more
   * song for this call, and the cycle is reset early at most once, so the call always terminates.
   */
  @Override
  public SongFileEntity getNextSong(Predicate<SongFileEntity> isQueueable) {

    Set<Integer> excludedIds = new HashSet<>();
    int rejectedCount = 0;
    boolean cycleCompletedEarly = false;
    BackgroundMusicServiceException lastNotFoundFailure = null;

    // Safety bound only: every song can be excluded at most once per cycle, and there are at most
    // two cycles (the current one and one started during this call).
    int maxAttempts = 2 * Math.max(1, allSongs.size()) + 1;
    for (int attempt = 0; attempt < maxAttempts; attempt++) {

      Integer chosenId;
      try {
        chosenId = pickNextEligibleBackgroundId(excludedIds);

        if (chosenId == null && rejectedCount > 0 && !cycleCompletedEarly
            && currentCycleHasProgress()) {
          // Unresolvable songs are removed from the not-played pool as they are skipped, so if
          // the pool is non-empty but nothing is left to pick, every song remaining in this cycle
          // was rejected as not queueable -- complete the cycle now instead of stalling on them.
          log.info(
              "getNextSong: none of the {} song(s) left in the current background music cycle "
                  + "can be queued right now, starting a new cycle",
              notPlayedIds.size());
          cycleCompletedEarly = true;
          startNewCycle();
          // Rejected songs are back in the pool, but there is no point re-testing them right away.
          chosenId = pickNextEligibleBackgroundId(excludedIds);
        }

        if (chosenId == null) {
          throw new BackgroundMusicServiceException("No background music songs available");
        }
      } catch (Exception e) {
        if (lastNotFoundFailure != null) {
          throw lastNotFoundFailure;
        }
        throw new BackgroundMusicServiceException(
            "Cannot get next background music song, error: " + e.getMessage(), e);
      }

      BackgroundMusicSongEntity chosen = songsById.get(chosenId);

      SongFileEntity resolved;
      try {
        RootFolderEntity libraryRoot = this.songLibraryService
            .getSongLibraryRoot(this.songLibraryService.getOwnLocationId());
        resolved = resolveBackgroundSong(libraryRoot, chosen);
      } catch (EntityDoesNotExistException ednee) {
        log.warn(
            "getNextSong: background music song id {} not found in song library, path: {}, "
                + "skipping and trying another candidate",
            chosenId, chosen.getSongFilePath());
        excludedIds.add(chosenId);
        // Count it as used for this cycle (its timeLastPlayed stays null, so it is back in the pool
        // after the next reset or restart) -- otherwise, once only unresolvable songs remain, the
        // not-played pool never empties and the cycle never resets.
        notPlayedIds.remove(chosenId);
        lastNotFoundFailure = new BackgroundMusicServiceException(
            "Cannot get next background music song, error: " + ednee.getMessage(), ednee);
        continue;
      } catch (Exception e) {
        throw new BackgroundMusicServiceException(
            "Cannot get next background music song, error: " + e.getMessage(), e);
      }

      if (isQueueable.test(resolved)) {
        return resolved;
      }

      // Not queueable right now: skip it for the rest of this call, but leave it in the
      // not-played pool so it is still played this cycle if it becomes queueable later.
      excludedIds.add(chosenId);
      rejectedCount++;
    }

    throw lastNotFoundFailure != null ? lastNotFoundFailure
        : new BackgroundMusicServiceException("No background music songs available");
  }

  /**
   * @return {@code true} if at least one song in the current playlist has been played or queued
   *         since the current cycle began -- i.e. starting a new cycle now would actually return
   *         songs to the pool. Songs still sitting in the queue are not counted, since they keep
   *         their stamp across a reset (see {@link #startNewBackgroundCycle()}).
   */
  private boolean currentCycleHasProgress() {

    return allSongs.stream()
        .filter(song -> currentPlaylistPaths.contains(normalizedPath(song)))
        .anyMatch(song -> song.getTimeLastPlayed() != null && !isCurrentlyQueued(song));
  }

  /**
   * Picks a persistent identity from the not-played pool, preferring candidates that are not
   * already sitting in the song queue (so the same song is never queued twice while waiting for
   * its turn to actually play). Falls back to the full not-played pool if every remaining
   * candidate happens to already be queued.
   *
   * <p>
   * When the pool is empty — i.e. every song has been played (or skipped as unresolvable, see
   * {@link #getNextSong()}) this cycle — starts a new cycle via {@link #startNewBackgroundCycle()}.
   * Since song popularity may have shifted over a full cycle, the smart-additions pool is
   * refreshed at the same time — see {@link #refreshSmartAdditionPool()}.
   *
   * <p>
   * Songs held back at the start of the cycle (see {@link #selectCycleHoldbackIds}) are avoided
   * until enough picks have been made to release them, falling back to them only when nothing
   * else remains.
   *
   * @param excludedIds ids to leave out of consideration, e.g. candidates already tried earlier in
   *        the same {@link #getNextSong(Predicate)} call because their path could not be found in
   *        the song library, or because they could not be queued
   * @return the chosen id, or {@code null} if every song in the (non-empty) not-played pool is in
   *         {@code excludedIds}
   */
  private Integer pickNextEligibleBackgroundId(Set<Integer> excludedIds) {

    if (notPlayedIds.isEmpty()) {
      startNewCycle();
    }

    if (notPlayedIds.isEmpty()) {
      throw new BackgroundMusicServiceException("No background music songs available");
    }

    List<Integer> notExcluded = notPlayedIds.stream().filter(id -> !excludedIds.contains(id))
        .collect(Collectors.toList());

    if (notExcluded.isEmpty()) {
      return null;
    }

    List<Integer> eligible = notExcluded.stream()
        .filter(id -> !isCurrentlyQueued(songsById.get(id)))
        .collect(Collectors.toList());

    List<Integer> preferred = eligible.stream()
        .filter(id -> !backgroundHoldbackIds.contains(id))
        .collect(Collectors.toList());

    Integer chosenId = pickRandom(
        !preferred.isEmpty() ? preferred : !eligible.isEmpty() ? eligible : notExcluded);

    if (backgroundPicksUntilHoldbackRelease > 0 && --backgroundPicksUntilHoldbackRelease == 0) {
      backgroundHoldbackIds.clear();
    }

    return chosenId;
  }

  /**
   * Starts a new core background-music cycle and, since song popularity may have shifted over a
   * full cycle, refreshes the smart-additions pool along with it.
   */
  private void startNewCycle() {

    startNewBackgroundCycle();

    if (enableSmartBackgroundMusicAdditions) {
      refreshSmartAdditionPool();
    }
  }

  /**
   * Starts a new core background-music cycle: clears every song's {@code timeLastPlayed} and
   * persists that immediately, so it survives a restart even if none of the reset songs happen to
   * be replayed before then. Two exceptions keep the cycle boundary from causing early repeats:
   * <ul>
   * <li>Songs still sitting in the song queue keep their queue-time stamp, so they count toward
   * the new cycle (they will play shortly) rather than being eligible again. If every song in the
   * playlist is queued, they are cleared anyway, so the new cycle is never empty.</li>
   * <li>The most recently played/queued songs of the completed cycle are held back from the first
   * picks of the new one — see {@link #selectCycleHoldbackIds}.</li>
   * </ul>
   */
  private void startNewBackgroundCycle() {

    this.backgroundHoldbackIds = selectCycleHoldbackIds(allSongs, currentPlaylistPaths.size());
    this.backgroundPicksUntilHoldbackRelease = backgroundHoldbackIds.size();

    clearTimestampsForNewCycle(allSongs, true);
    rebuildNotPlayedCache();
    if (notPlayedIds.isEmpty()) {
      clearTimestampsForNewCycle(allSongs, false);
      rebuildNotPlayedCache();
    }

    backgroundMusicRepository.resetAllPlayedTimestamps(allSongs);
  }

  /**
   * Returns the ids of up to {@code cycleBoundaryHoldback} (capped at half of {@code poolSize})
   * songs from {@code pool} with the most recent {@code timeLastPlayed} — i.e. the last songs
   * played or queued in the cycle that is just completing — excluding songs still in the queue
   * (those keep their stamp instead, see {@link #clearTimestampsForNewCycle}). Must be called
   * before the timestamps are cleared.
   *
   * <p>
   * Each cycle is drawn in independent random order, so without this a song played at the end of
   * one cycle could be drawn again among the first picks of the next. Holding these songs back
   * until as many picks have been made as were held back guarantees a gap of at least that many
   * songs between the two plays.
   */
  private <T extends BackgroundMusicSongEntity> Set<Integer> selectCycleHoldbackIds(List<T> pool,
      int poolSize) {

    int limit = Math.min(cycleBoundaryHoldback, poolSize / 2);
    if (limit <= 0) {
      return new HashSet<>();
    }

    return pool.stream()
        .filter(song -> song.getTimeLastPlayed() != null && !isCurrentlyQueued(song))
        .sorted(Comparator.comparing(BackgroundMusicSongEntity::getTimeLastPlayed,
            Comparator.reverseOrder()))
        .limit(limit)
        .map(BackgroundMusicSongEntity::getPersistentIdentity)
        .collect(Collectors.toCollection(HashSet::new));
  }

  /**
   * Clears {@code timeLastPlayed} for every song in {@code pool} for a new cycle, except — when
   * {@code keepQueued} is {@code true} — songs still sitting in the song queue.
   */
  private <T extends BackgroundMusicSongEntity> void clearTimestampsForNewCycle(List<T> pool,
      boolean keepQueued) {

    for (T song : pool) {
      if (!keepQueued || !isCurrentlyQueued(song)) {
        song.setTimeLastPlayed(null);
      }
    }
  }

  private boolean isCurrentlyQueued(BackgroundMusicSongEntity song) {
    return song != null && currentlyQueuedPaths.contains(normalizedPath(song));
  }

  /**
   * Returns {@code true} when the current wall-clock hour falls inside the smart-additions time
   * window defined by {@code smartBackgroundMusicAdditionsBegin} and
   * {@code smartBackgroundMusicAdditionsEnd}.
   *
   * <p>
   * A begin value greater than end indicates a window that crosses midnight (e.g. begin=22, end=2
   * covers 22:00–01:59).
   */
  private boolean isWithinSmartAdditionsWindow() {

    int currentHour = Instant.now().atZone(ZoneId.systemDefault()).getHour();

    if (smartBackgroundMusicAdditionsBegin > smartBackgroundMusicAdditionsEnd) {
      // Crosses midnight: active if hour >= begin OR hour < end
      return (currentHour >= smartBackgroundMusicAdditionsBegin)
          || (currentHour < smartBackgroundMusicAdditionsEnd);
    } else {
      // Same-day window: active if begin <= hour < end
      return (currentHour >= smartBackgroundMusicAdditionsBegin)
          && (currentHour < smartBackgroundMusicAdditionsEnd);
    }
  }

  @Override
  public boolean isSmartAdditionsActive() {
    return enableSmartBackgroundMusicAdditions && isWithinSmartAdditionsWindow();
  }

  @Override
  public int getSmartAdditionsFactor() {
    return Math.max(1, Math.min(10, smartBackgroundMusicAdditionsFactor));
  }

  /**
   * NOTE: Selection is read-only — see {@link #getNextSong()} for why a song is only marked
   * played once it is actually confirmed via {@link #handleSongPlaybackStartedEvent}.
   *
   * <p>
   * Selection draws from the whole smart-additions pool (built up-front from every source song in
   * {@code BackgroundMusic.TXT} — see {@link #refreshSmartAdditionPool()}), not just candidates
   * seeded from {@code coreSong}. When every smart song has been played this cycle, their
   * {@code timeLastPlayed} is simply reset (mirroring {@link #pickNextEligibleBackgroundId(Set)}) —
   * a full recompute only happens when the core background-music list itself cycles. A candidate
   * that can no longer be found in the song library is skipped for the rest of the current cycle
   * and another is tried, so unresolvable songs can neither end the call early nor stop the cycle
   * from resetting.
   */
  @Override
  public SongFileEntity getNextSmartAdditionSong(SongFileEntity coreSong) {

    try {

      Set<Integer> triedIds = new HashSet<>();

      while (true) {

        if (smartNotPlayedIds.isEmpty() && !smartPool.isEmpty()) {
          startNewSmartCycle();
        }

        List<Integer> eligible = smartNotPlayedIds.stream()
            .filter(id -> !triedIds.contains(id))
            .filter(id -> !isCurrentlyQueued(smartSongsById.get(id)))
            .collect(Collectors.toList());

        if (eligible.isEmpty()) {
          // Pool exhausted/empty, every remaining candidate is already queued, or every candidate
          // was unresolvable; caller should treat this as a miss and fall back to the core
          // playlist.
          return null;
        }

        List<Integer> preferred = eligible.stream()
            .filter(id -> !smartHoldbackIds.contains(id))
            .collect(Collectors.toList());

        Integer chosenId = pickRandom(preferred.isEmpty() ? eligible : preferred);

        if (smartPicksUntilHoldbackRelease > 0 && --smartPicksUntilHoldbackRelease == 0) {
          smartHoldbackIds.clear();
        }
        SmartBackgroundMusicSongEntity chosen = smartSongsById.get(chosenId);

        try {
          RootFolderEntity libraryRoot = this.songLibraryService
              .getSongLibraryRoot(this.songLibraryService.getOwnLocationId());
          return resolveBackgroundSong(libraryRoot, chosen);
        } catch (EntityDoesNotExistException ednee) {
          // Not found in library — skip it for the rest of this cycle (mirroring getNextSong()),
          // so a cycle whose only remaining songs are unresolvable still resets, and try another.
          log.warn("getNextSmartAdditionSong: could not find song for path: {}, skipping",
              normalizedPath(chosen));
          triedIds.add(chosenId);
          smartNotPlayedIds.remove(chosenId);
        }
      }

    } catch (Exception e) {
      log.warn("getNextSmartAdditionSong: failed for core song {}: {}", coreSong, e.getMessage());
      return null;
    }
  }

  /**
   * Starts a new smart-additions cycle — the smart-pool counterpart of
   * {@link #startNewBackgroundCycle()}, with the same queued-song and holdback exceptions.
   */
  private void startNewSmartCycle() {

    this.smartHoldbackIds = selectCycleHoldbackIds(smartPool, smartPool.size());
    this.smartPicksUntilHoldbackRelease = smartHoldbackIds.size();

    clearTimestampsForNewCycle(smartPool, true);
    rebuildSmartCaches();
    if (smartNotPlayedIds.isEmpty()) {
      clearTimestampsForNewCycle(smartPool, false);
      rebuildSmartCaches();
    }

    smartBackgroundMusicRepository.resetAllPlayedTimestamps(smartPool);
  }

  private void rebuildSmartCaches() {

    this.smartSongsById = new HashMap<>();
    this.smartNormalizedPathToId = new HashMap<>();
    for (SmartBackgroundMusicSongEntity song : smartPool) {
      smartSongsById.put(song.getPersistentIdentity(), song);
      smartNormalizedPathToId.put(normalizedPath(song), song.getPersistentIdentity());
    }
    this.smartNotPlayedIds = smartPool.stream()
        .filter(SmartBackgroundMusicSongEntity::isNotYetPlayed)
        .map(SmartBackgroundMusicSongEntity::getPersistentIdentity)
        .collect(Collectors.toCollection(ArrayList::new));
  }

  /**
   * (Re)builds the entire smart-additions pool from scratch, seeding candidates from every
   * source song currently in {@code BackgroundMusic.TXT} ({@link #currentPlaylistPaths}) — not
   * just one core song — so the complete smart-additions list can be inspected at once. Called:
   * <ul>
   * <li>at startup, when {@code SmartBackgroundMusicSongs.json} does not yet exist</li>
   * <li>whenever the core background-music list itself finishes a full played cycle (see
   * {@link #pickNextEligibleBackgroundId(Set)}), since song popularity may have shifted</li>
   * </ul>
   *
   * <p>
   * The pool targets {@code sourceCount × factor} songs in total. Songs from favorite albums (see
   * {@link #favoriteAlbumPaths}) are picked first via {@link #computeFavoriteAlbumCandidates},
   * making up {@code smartBackgroundMusicFavoriteAlbumsPercentage} of that total; the remainder is
   * filled per (shuffled) source song via {@link #computeSmartCandidatesForSource} until the target
   * is reached, and any shortfall left after every source has been tried is topped up with further
   * favorite-album songs. A single shared "reserved paths" set is used throughout so the same
   * candidate song is never claimed more than once in the same build pass. The freshly computed
   * candidate set is then merged against the previous pool by song path: songs that are still
   * valid candidates keep their persisted identity/play history (only {@code sourceSong}/
   * {@code sourceSongNumPlays}/{@code reason} are refreshed), brand new candidates start unplayed,
   * and candidates that no longer qualify are dropped.
   */
  private void refreshSmartAdditionPool() {

    try {

      int factor = getSmartAdditionsFactor();
      int totalTarget = currentPlaylistPaths.size() * factor;
      double pct = Math.max(0, Math.min(95, smartBackgroundMusicFavoriteAlbumsPercentage)) / 100.0;
      int favoriteTarget = (int) Math.round(pct * totalTarget);

      // Shared across favorites and every source so no candidate path is claimed twice.
      Set<String> reservedPaths = new HashSet<>();
      Map<String, SmartBackgroundMusicSongEntity> freshByPath = new HashMap<>();

      // Favorite-album songs first: they are a share of the total target, and any shortfall is
      // backfilled by source-derived candidates below.
      for (SmartBackgroundMusicSongEntity candidate : computeFavoriteAlbumCandidates(favoriteTarget,
          reservedPaths)) {
        freshByPath.put(candidate.getSongFilePath(), candidate);
      }

      int normalTarget = totalTarget - freshByPath.size();

      List<String> sourcePaths = new ArrayList<>(currentPlaylistPaths);
      Collections.shuffle(sourcePaths, ThreadLocalRandom.current());

      Map<String, List<SongFileEntity>> songsByGenre = new HashMap<>();
      int normalCount = 0;

      for (String sourcePath : sourcePaths) {

        if (normalCount >= normalTarget) {
          break;
        }

        SongFileEntity coreSong = resolveSourceSong(sourcePath);
        if (coreSong == null) {
          continue;
        }

        List<SmartBackgroundMusicSongEntity> candidates = computeSmartCandidatesForSource(coreSong,
            Math.min(factor, normalTarget - normalCount), reservedPaths, songsByGenre);

        for (SmartBackgroundMusicSongEntity candidate : candidates) {
          freshByPath.put(candidate.getSongFilePath(), candidate);
          normalCount++;
        }
      }

      // Source pass came up short (excluded genres, unresolvable sources, exhausted genres) — top
      // up with further favorite-album songs where available.
      int shortfall = totalTarget - freshByPath.size();
      if (shortfall > 0) {
        for (SmartBackgroundMusicSongEntity candidate : computeFavoriteAlbumCandidates(shortfall,
            reservedPaths)) {
          freshByPath.put(candidate.getSongFilePath(), candidate);
        }
      }

      log.info("refreshSmartAdditionPool: built {} smart additions (target {}, favorite target {})",
          freshByPath.size(), totalTarget, favoriteTarget);

      Map<String, SmartBackgroundMusicSongEntity> existingByPath = new HashMap<>();
      for (SmartBackgroundMusicSongEntity existing : smartPool) {
        existingByPath.put(existing.getSongFilePath(), existing);
      }

      List<SmartBackgroundMusicSongEntity> merged = new ArrayList<>();
      for (SmartBackgroundMusicSongEntity fresh : freshByPath.values()) {

        SmartBackgroundMusicSongEntity existing = existingByPath.get(fresh.getSongFilePath());
        if (existing != null) {
          // Still a valid candidate — preserve persisted identity/play history, refresh only why
          // it was picked (and its referential ids, which may have drifted since a rescan), since
          // a different source may now claim it.
          existing.setSourceSong(fresh.getSourceSong());
          existing.setSourceSongNumPlays(fresh.getSourceSongNumPlays());
          existing.setReason(fresh.getReason());
          existing.setSongIdentifier(fresh.getSongIdentifier());
          existing.setSourceSongIdentifier(fresh.getSourceSongIdentifier());
          merged.add(existing);
        } else {
          merged.add(fresh);
        }
      }

      Collections.shuffle(merged, ThreadLocalRandom.current());

      smartBackgroundMusicRepository.storeAll(merged);
      this.smartPool = merged;
      rebuildSmartCaches();

    } catch (Exception e) {
      // Fail-safe: if the refresh fails for any reason, log and leave the existing pool in place.
      log.warn("refreshSmartAdditionPool: could not refresh smart-addition pool: {}",
          e.getMessage(), e);
    }
  }

  /**
   * Resolves a raw {@code BackgroundMusic.TXT} path into a {@link SongFileEntity}, normalizing
   * drive-letter backslashes first.
   *
   * @return the resolved entity, or {@code null} if it could not be found (e.g. the file was
   *         moved/deleted since being added to the playlist)
   */
  private SongFileEntity resolveSourceSong(String rawPath) {

    try {
      String normalized = backgroundMusicHelper.normalizeDriveLetterBackslashes(rawPath);
      return requireMusic(
          this.songLibraryService.getSongLibraryRoot(this.songLibraryService.getOwnLocationId())
              .getSongByPath(normalized));
    } catch (Exception e) {
      log.debug("resolveSourceSong: could not resolve source song for path {}: {}", rawPath,
          e.getMessage());
      return null;
    }
  }

  /**
   * Computes the smart-addition candidates seeded from a single source song (same artist/album,
   * and popular songs from the same genre), skipping the source entirely if its genre is
   * excluded. Every returned candidate meets the min-plays filter ({@link #isEligibleByPlayCount})
   * and is tagged with the {@link SmartAdditionReason} that explains why it was picked relative to
   * {@code coreSong}.
   *
   * <h3>Mix formula</h3>
   * <ul>
   * <li>factor = 1 → 100 % genre songs (different artist/album, popular)</li>
   * <li>factor = 2 → 1 same-artist/album song + 1 genre song</li>
   * <li>factor = 3 → 1 same-artist/album song + 2 genre songs</li>
   * <li>factor ≥ 4 → 25 % same-artist/album + 75 % genre songs (rounded)</li>
   * </ul>
   *
   * <p>
   * All candidates are drawn from the full (unpaginated) popularity-ordered song list of the
   * source's genre ({@link #getGenreSongsByPopularity}). Already-reserved and play-count
   * ineligible songs are filtered out <em>before</em> the top {@code slots × 10} slice is taken, so
   * later sources in a heavily represented genre still find candidates once the most popular songs
   * have been claimed; the slice is shuffled before picking so repeated builds vary.
   * {@code reservedPaths} is shared across all source songs in one {@link #refreshSmartAdditionPool()}
   * pass — any path already claimed by another source is skipped, and every path this call picks
   * is added to it before returning, so no candidate is claimed by more than one source.
   *
   * @param songsByGenre per-build cache of {@link #getGenreSongsByPopularity} results, keyed by
   *        lower-cased genre name
   */
  private List<SmartBackgroundMusicSongEntity> computeSmartCandidatesForSource(
      SongFileEntity coreSong, int factor, Set<String> reservedPaths,
      Map<String, List<SongFileEntity>> songsByGenre) {

    List<SmartBackgroundMusicSongEntity> newPool = new ArrayList<>();

    try {

      String genreName = coreSong.getAlbum().getParentGenre().getName();

      if (excludedGenres.contains(genreName.toLowerCase())) {
        log.debug("computeSmartCandidatesForSource: genre '{}' is excluded from smart additions",
            genreName);
        return newPool;
      }

      String artistName = coreSong.getArtistName();
      Integer albumId = coreSong.getAlbum().getId();
      String coreSongPath = coreSong.getNaturalIdentity();

      // Determine how many same-artist/album vs genre slots this factor calls for.
      int sameArtistSlots;
      int genreSlots;
      if (factor == 1) {
        sameArtistSlots = 0;
        genreSlots = 1;
      } else if (factor <= 3) {
        sameArtistSlots = 1;
        genreSlots = factor - 1;
      } else {
        // factor >= 4: 25 % same-artist/album, 75 % genre
        sameArtistSlots = Math.max(1, Math.round(factor * 0.25f));
        genreSlots = factor - sameArtistSlots;
      }

      // Full popularity-ordered song list for this genre (cached for the whole build pass).
      List<SongFileEntity> genreSongsByPopularity = songsByGenre
          .computeIfAbsent(genreName.toLowerCase(), key -> getGenreSongsByPopularity(genreName));

      Set<String> excludedPaths = new HashSet<>(reservedPaths);
      excludedPaths.add(coreSongPath);

      // ── Same-artist / same-album candidates ──────────────────────────────
      if (sameArtistSlots > 0) {

        List<SongFileEntity> sameArtistSongs = new ArrayList<>();
        for (SongFileEntity s : genreSongsByPopularity) {
          boolean sameArtist = artistName.equalsIgnoreCase(s.getArtistName());
          boolean sameAlbum = albumId.equals(s.getAlbum().getId());
          // Filter out reserved paths (including the core song itself) before slicing, so a
          // fully reserved top slice can't starve this source.
          if ((sameArtist || sameAlbum) && !excludedPaths.contains(s.getNaturalIdentity())
              && isEligibleByPlayCount(s.getNumPlays())) {
            sameArtistSongs.add(s);
          }
        }

        // Already popularity-ordered; take the top N then shuffle to satisfy the randomness
        // requirement.
        List<SongFileEntity> topSameArtist = new ArrayList<>(
            sameArtistSongs.subList(0, Math.min(sameArtistSlots * 10, sameArtistSongs.size())));
        Collections.shuffle(topSameArtist, ThreadLocalRandom.current());

        for (int i = 0; i < Math.min(sameArtistSlots, topSameArtist.size()); i++) {
          SongFileEntity s = topSameArtist.get(i);
          // Prefer same album, fall back to same artist.
          SmartAdditionReason reason = albumId.equals(s.getAlbum().getId())
              ? SmartAdditionReason.SAME_ALBUM
              : SmartAdditionReason.SAME_ARTIST;
          newPool.add(newSourceCandidate(coreSong, s, reason));
          excludedPaths.add(s.getNaturalIdentity());
        }
      }

      // ── Genre candidates (different artist/album, popular) ────────────────
      if (genreSlots > 0) {

        List<SongFileEntity> genreSongs = new ArrayList<>();
        for (SongFileEntity s : genreSongsByPopularity) {
          boolean differentArtist = !artistName.equalsIgnoreCase(s.getArtistName());
          boolean differentAlbum = !albumId.equals(s.getAlbum().getId());
          if (differentArtist && differentAlbum && !excludedPaths.contains(s.getNaturalIdentity())
              && isEligibleByPlayCount(s.getNumPlays())) {
            genreSongs.add(s);
          }
        }

        // Take a wider popularity-ordered slice then shuffle so the queue stays random.
        List<SongFileEntity> topGenre = new ArrayList<>(
            genreSongs.subList(0, Math.min(genreSlots * 10, genreSongs.size())));
        Collections.shuffle(topGenre, ThreadLocalRandom.current());

        for (int i = 0; i < Math.min(genreSlots, topGenre.size()); i++) {
          SongFileEntity s = topGenre.get(i);
          newPool.add(newSourceCandidate(coreSong, s, SmartAdditionReason.POPULAR_SONG_FROM_GENRE));
          excludedPaths.add(s.getNaturalIdentity());
        }
      }

      // Reserve every path claimed by this source so later sources in the same build pass don't
      // pick it too.
      for (SmartBackgroundMusicSongEntity candidate : newPool) {
        reservedPaths.add(candidate.getSongFilePath());
      }

    } catch (Exception e) {
      // Fail-safe: if candidate computation fails for any reason, log and return whatever was
      // gathered so far (typically empty).
      log.warn("computeSmartCandidatesForSource: could not compute smart candidates for {}: {}",
          coreSong, e.getMessage(), e);
    }

    return newPool;
  }

  /**
   * Builds a smart-addition candidate for {@code song}, seeded from {@code coreSong}.
   */
  private SmartBackgroundMusicSongEntity newSourceCandidate(SongFileEntity coreSong,
      SongFileEntity song, SmartAdditionReason reason) {

    Integer ownLocationId = this.songLibraryService.getOwnLocationId();
    SmartBackgroundMusicSongEntity candidate = new SmartBackgroundMusicSongEntity(null,
        song.getNaturalIdentity(), coreSong.getNaturalIdentity(), coreSong.getNumPlays(), reason);
    candidate.setSongIdentifier(
        new SongIdentifier(ownLocationId, song.getAlbum().getId(), song.getId()));
    candidate.setSourceSongIdentifier(
        new SongIdentifier(ownLocationId, coreSong.getAlbum().getId(), coreSong.getId()));
    return candidate;
  }

  /**
   * Returns every song in the own location's library belonging to {@code genreName}
   * (case-insensitive), ordered by play count descending with unplayed songs last — the same
   * ordering as {@link SongLibraryService#getGenreMusicByPopularity}, but unpaginated, since the
   * smart-additions build may need far more candidates per genre than one search-result page holds.
   */
  private List<SongFileEntity> getGenreSongsByPopularity(String genreName) {

    return this.songLibraryService.getSongLibraryRoot(this.songLibraryService.getOwnLocationId())
        .getSongs().stream()
        .filter(s -> genreName.equalsIgnoreCase(s.getAlbum().getParentGenre().getName()))
        .sorted(Comparator.comparing(SongFileEntity::getNumPlays,
            Comparator.nullsLast(Comparator.reverseOrder())))
        .collect(Collectors.toList());
  }

  /**
   * Returns {@code true} when {@code numPlays} is at least {@code smartBackgroundMusicMinPlays},
   * making a candidate eligible as a smart-addition.
   */
  private boolean isEligibleByPlayCount(Integer numPlays) {

    int plays = (numPlays == null) ? 0 : numPlays;
    return plays >= smartBackgroundMusicMinPlays;
  }

  /**
   * Picks songs from {@link #favoriteAlbumPaths} to interleave into the smart-addition pool with
   * no source song of their own (tagged {@link SmartAdditionReason#SONG_FROM_FAVORITE_ALBUM}) —
   * see {@link BackgroundMusicHelper#SMART_BACKGROUND_MUSIC_ALBUM_INCLUSIONS_FILENAME}.
   *
   * <p>
   * Picks up to {@code target} songs (see {@link #refreshSmartAdditionPool()} for how the target
   * is derived from {@code smartBackgroundMusicFavoriteAlbumsPercentage}). Candidates still must
   * meet {@link #isEligibleByPlayCount}, and never overlap {@code excludedPaths} (paths already
   * claimed elsewhere in this build pass); every path picked is added to {@code excludedPaths}.
   * A favorite album whose genre is listed in {@code SmartBackgroundMusicGenreExclusions.TXT} is
   * skipped — the genre exclusion takes precedence over the album inclusion.
   */
  private List<SmartBackgroundMusicSongEntity> computeFavoriteAlbumCandidates(int target,
      Set<String> excludedPaths) {

    List<SmartBackgroundMusicSongEntity> result = new ArrayList<>();

    if (favoriteAlbumPaths.isEmpty() || target <= 0) {
      return result;
    }

    try {

      List<SongFileEntity> eligibleSongs = new ArrayList<>();
      for (AlbumFolderEntity album : songLibraryService
          .getSongLibraryRoot(songLibraryService.getOwnLocationId()).getAllAlbums()) {
        if (album.isVideoOrKaraoke() || !isFavoriteAlbum(album) || isExcludedGenre(album)) {
          continue;
        }
        for (SongFileEntity song : album.getChildSongs()) {
          if (!excludedPaths.contains(song.getNaturalIdentity())
              && isEligibleByPlayCount(song.getNumPlays())) {
            eligibleSongs.add(song);
          }
        }
      }

      Collections.shuffle(eligibleSongs, ThreadLocalRandom.current());

      for (int i = 0; i < Math.min(target, eligibleSongs.size()); i++) {
        SongFileEntity song = eligibleSongs.get(i);
        SmartBackgroundMusicSongEntity candidate = new SmartBackgroundMusicSongEntity(null,
            song.getNaturalIdentity(), null, null, SmartAdditionReason.SONG_FROM_FAVORITE_ALBUM);
        candidate.setSongIdentifier(new SongIdentifier(this.songLibraryService.getOwnLocationId(),
            song.getAlbum().getId(), song.getId()));
        result.add(candidate);
        excludedPaths.add(song.getNaturalIdentity());
      }

    } catch (Exception e) {
      // Fail-safe: if candidate computation fails for any reason, log and return whatever was
      // gathered so far (typically empty).
      log.warn("computeFavoriteAlbumCandidates: could not compute favorite-album candidates: {}",
          e.getMessage(), e);
    }

    return result;
  }

  /**
   * Returns {@code true} when {@code album} matches one of {@link #favoriteAlbumPaths}.
   *
   * <p>
   * Matching is by path <em>suffix</em>, not exact equality: {@code album.getNaturalIdentity()}
   * is always the full absolute filesystem path (e.g.
   * {@code /home/user/Music/Rock_On_Third/Pop/Compilations/90s Pub Crawl}), but
   * {@code SmartBackgroundMusicAlbumInclusions.TXT} entries are typically shorter — anything from
   * a bare {@code Genre/Artist/Album} to a path rooted at the library's own folder name (e.g.
   * {@code Rock_On_Third/Pop/Compilations/90s Pub Crawl}) — since requiring the exact absolute
   * path (including OS-specific drive letters) would make the file impractical to hand-maintain.
   * A "/" boundary is required immediately before the match so a suffix can't accidentally match
   * partway through a folder name (e.g. {@code "Compilations"} matching
   * {@code ".../90s Compilations"}).
   */
  private boolean isFavoriteAlbum(AlbumFolderEntity album) {

    // Normalize a doubled backslash after the drive letter (e.g. "R:\\Rock_On_Third" as loaded
    // from config) to a single backslash before converting to forward slashes, otherwise it
    // survives as a double slash ("R://Rock_On_Third") and never matches the single-slash paths
    // normalized from SmartBackgroundMusicAlbumInclusions.TXT.
    String albumPath = album.getNaturalIdentity().replace(":\\\\", ":\\").replace('\\', '/');

    for (String favoritePath : favoriteAlbumPaths) {
      if (albumPath.equals(favoritePath) || albumPath.endsWith("/" + favoritePath)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns {@code true} when {@code album}'s genre is listed (case-insensitively) in
   * {@code SmartBackgroundMusicGenreExclusions.TXT}.
   */
  private boolean isExcludedGenre(AlbumFolderEntity album) {
    return excludedGenres.contains(album.getParentGenre().getName().toLowerCase());
  }

  /**
   * Normalizes a raw line from {@code SmartBackgroundMusicAlbumInclusions.TXT} into the form
   * {@link #isFavoriteAlbum} compares against: forward slashes, no leading/trailing slash.
   */
  private static String normalizeAlbumInclusionPath(String rawPath) {

    String normalized = rawPath.replace('\\', '/').trim();
    while (normalized.startsWith("/")) {
      normalized = normalized.substring(1);
    }
    while (normalized.endsWith("/")) {
      normalized = normalized.substring(0, normalized.length() - 1);
    }
    return normalized;
  }

  /**
   * Resolves {@code normalizedPath} against {@code libraryRoot} and, on a hit, returns the
   * {@link SongIdentifier} (own location + album + song id) that referentially links a
   * background-music row back to {@code song_library}.
   *
   * @return the identifier, or {@code null} if the path could not be resolved
   */
  private SongIdentifier resolveSongIdentifier(RootFolderEntity libraryRoot,
      String normalizedPath) {

    try {
      SongFileEntity song = requireMusic(libraryRoot.getSongByPath(normalizedPath));
      return new SongIdentifier(this.songLibraryService.getOwnLocationId(), song.getAlbum().getId(),
          song.getId());
    } catch (Exception e) {
      return null;
    }
  }

  /**
   * Resolves {@code song} to its {@link SongFileEntity} in {@code libraryRoot}, preferring the
   * fast id-based lookup ({@link RootFolderEntity#getSongById}) when {@code song} already carries
   * a {@link SongIdentifier}, and falling back to the path-based lookup ({@link
   * RootFolderEntity#getSongByPath}) when the identifier is absent or stale (e.g. the id no
   * longer resolves because the library was rescanned since it was captured). Read-only — does
   * not mutate or persist {@code song}.
   *
   * @throws EntityDoesNotExistException if neither lookup resolves
   */
  private SongFileEntity resolveBackgroundSong(RootFolderEntity libraryRoot,
      BackgroundMusicSongEntity song) throws EntityDoesNotExistException {

    SongIdentifier identifier = song.getSongIdentifier();
    if (identifier != null && identifier.getAlbumId() != null && identifier.getSongId() != null) {
      try {
        return requireMusic(
            libraryRoot.getSongById(identifier.getAlbumId(), identifier.getSongId()));
      } catch (EntityDoesNotExistException idMiss) {
        // Stale id -- fall through to the path lookup below.
      }
    }
    return requireMusic(libraryRoot.getSongByPath(normalizedPath(song)));
  }

  /** Videos and karaoke are never background music, even when a playlist file names one. */
  private static SongFileEntity requireMusic(SongFileEntity song)
      throws EntityDoesNotExistException {

    if (song instanceof VideoSongFileEntity) { // or karaoke
      throw new EntityDoesNotExistException("Not music: " + song.getNaturalIdentity());
    }
    return song;
  }

  /**
   * A rescan is the only reliable signal that a song may have been deleted from the library, so
   * both {@link #allSongs} and {@link #smartPool} are fully cleared and rebuilt from scratch
   * against the freshly-rescanned library — not merely reconciled — via {@link
   * #reinitializeAfterRescan()}. Every surviving row gets a brand-new {@code persistentIdentity}
   * and resets {@code timeLastPlayed}/{@code numberOfPlays}, even for songs untouched by the
   * rescan; this is a deliberate simplification over selectively pruning just the deleted ones.
   *
   * <p>
   * Best-effort — if reinitialization fails for any reason, the prior in-memory/persisted state is
   * left in place rather than left half-updated.
   */
  @EventListener
  @Override
  public void handleScanFileSystemForSongsEvent(ScanFileSystemForSongsEvent event) {

    if (!this.enableBackgroundMusic) {
      return;
    }

    try {
      reinitializeAfterRescan();
    } catch (Exception e) {
      log.warn("handleScanFileSystemForSongsEvent: failed to reinitialize background music after "
          + "rescan, leaving existing state in place: {}", e.getMessage(), e);
    }
  }

  /**
   * Re-tags every in-memory background-music and smart-pool song's referential song identifiers
   * from the previous own location id to the confirmed one, then persists whichever list changed
   * -- under JPA the rows were already re-pointed by {@code
   * LocationRepositoryJpaImpl.changeLocationId}, so without this the next {@code storeAll} would
   * write the previous id back over them.
   *
   * <p>
   * Best-effort, like {@link #handleScanFileSystemForSongsEvent}: the ids are purely referential
   * and are re-resolved against the library on the next load anyway (see loadAndReconcile).
   */
  @EventListener
  @Override
  public void handleOwnLocationIdChangedEvent(OwnLocationIdChangedEvent event) {

    if (!this.enableBackgroundMusic) {
      return;
    }

    Integer previousLocationId = event.previousLocationId();
    Integer confirmedLocationId = event.confirmedLocationId();

    try {
      boolean changed = false;
      for (BackgroundMusicSongEntity song : allSongs) {
        changed |= changeSongIdentifierLocationId(song, previousLocationId, confirmedLocationId);
      }
      if (changed) {
        backgroundMusicRepository.storeAll(allSongs);
      }

      boolean smartChanged = false;
      for (SmartBackgroundMusicSongEntity song : smartPool) {
        smartChanged |=
            changeSongIdentifierLocationId(song, previousLocationId, confirmedLocationId);
        SongIdentifier source = song.getSourceSongIdentifier();
        if (source != null) {
          SongIdentifier rekeyed =
              source.withLocationIdChanged(previousLocationId, confirmedLocationId);
          if (rekeyed != source) {
            song.setSourceSongIdentifier(rekeyed);
            smartChanged = true;
          }
        }
      }
      if (smartChanged) {
        smartBackgroundMusicRepository.storeAll(smartPool);
      }
    } catch (Exception e) {
      log.warn("handleOwnLocationIdChangedEvent: failed to re-tag background music from "
          + "locationId {} to {}: {}", previousLocationId, confirmedLocationId, e.getMessage(), e);
    }
  }

  private static boolean changeSongIdentifierLocationId(BackgroundMusicSongEntity song,
      Integer previousLocationId, Integer confirmedLocationId) {

    SongIdentifier songIdentifier = song.getSongIdentifier();
    if (songIdentifier == null) {
      return false;
    }
    SongIdentifier rekeyed =
        songIdentifier.withLocationIdChanged(previousLocationId, confirmedLocationId);
    if (rekeyed == songIdentifier) {
      return false;
    }
    song.setSongIdentifier(rekeyed);
    return true;
  }

  private void reinitializeAfterRescan() throws IOException {

    // distinct(): a path listed more than once in BackgroundMusic.TXT must still yield a single
    // entity -- otherwise only the last duplicate is reachable via normalizedPathToId, and the
    // earlier one can never be marked played, so the not-played pool never empties.
    List<String> playlistPaths = backgroundMusicHelper.readBackgroundMusicPlaylist(this.dataDir)
        .stream()
        .map(backgroundMusicHelper::normalizeDriveLetterBackslashes)
        .distinct()
        .collect(Collectors.toList());
    this.currentPlaylistPaths = new HashSet<>(playlistPaths);

    List<String> genreExclusions =
        backgroundMusicHelper.readSmartBackgroundMusicGenreExclusions(this.dataDir);
    this.excludedGenres = genreExclusions.stream()
        .map(String::toLowerCase)
        .collect(Collectors.toCollection(HashSet::new));

    List<String> albumInclusions =
        backgroundMusicHelper.readSmartBackgroundMusicAlbumInclusions(this.dataDir);
    this.favoriteAlbumPaths = albumInclusions.stream()
        .map(BackgroundMusicServiceImpl::normalizeAlbumInclusionPath)
        .collect(Collectors.toCollection(HashSet::new));

    RootFolderEntity libraryRoot =
        this.songLibraryService.getSongLibraryRoot(this.songLibraryService.getOwnLocationId());

    List<BackgroundMusicSongEntity> rebuilt = new ArrayList<>();
    for (String path : playlistPaths) {

      SongIdentifier identifier = resolveSongIdentifier(libraryRoot, path);
      if (identifier == null) {
        // Song no longer exists in the rescanned library -- drop it rather than carry forward an
        // entry nothing can ever resolve to.
        continue;
      }

      BackgroundMusicSongEntity entity = new BackgroundMusicSongEntity(null, path);
      entity.setSongIdentifier(identifier);
      rebuilt.add(entity);
    }

    // Every entity above has a null persistentIdentity, so storeAll's existing diff logic
    // deletes every previously-persisted row (none of their ids appear in this list) and inserts
    // the fresh set -- i.e. a full clear-and-reinitialize using the repository's normal write
    // path, no bespoke "delete all" method needed.
    backgroundMusicRepository.storeAll(rebuilt);
    this.allSongs = rebuilt;
    rebuildSongsById();
    rebuildNotPlayedCache();

    // Every row was re-identified above, so any cycle-boundary holdback no longer applies.
    this.backgroundHoldbackIds = new HashSet<>();
    this.backgroundPicksUntilHoldbackRelease = 0;
    this.smartHoldbackIds = new HashSet<>();
    this.smartPicksUntilHoldbackRelease = 0;

    // Clearing smartPool first forces refreshSmartAdditionPool()'s merge step to treat every
    // freshly computed candidate as brand-new (no existingByPath match to preserve), giving the
    // same full clear-and-reinitialize behavior for the smart table via its own storeAll call.
    this.smartPool = new ArrayList<>();
    rebuildSmartCaches();
    if (enableSmartBackgroundMusicAdditions) {
      refreshSmartAdditionPool();
    }
  }

  /**
   * Keeps {@link #currentlyQueuedPaths} in sync with the live song queue, so selection can avoid
   * picking a song that is already sitting in the queue waiting to play.
   */
  @EventListener
  @Override
  public void handleSongQueueChangedEvent(SongQueueChangedEvent event) {

    try {
      this.currentlyQueuedPaths = event.queuedSongs().stream()
          .map(SongQueueEntryDto::songPath)
          .collect(Collectors.toCollection(HashSet::new));
    } catch (Exception e) {
      log.warn("handleSongQueueChangedEvent: failed to update queued-paths cache: {}",
          e.getMessage(), e);
    }
  }

  /**
   * Stamps {@code timeLastPlayed} for whichever pool {@code song} came from (background-music
   * and/or smart-addition), and persists it immediately — called right after the song is
   * successfully added to the queue, so a song sitting in the queue isn't re-drawn as a candidate
   * before it gets its turn to play. Unlike {@link #handleSongPlaybackStartedEvent}, this does
   * <b>not</b> increment {@code numberOfPlays} — that still only happens once the song actually
   * starts playing.
   */
  @Override
  public void markSongQueued(SongFileEntity song) {

    try {

      String queuedPath =
          backgroundMusicHelper.normalizeDriveLetterBackslashes(song.getNaturalIdentity());

      Integer backgroundId = normalizedPathToId.get(queuedPath);
      if (backgroundId != null) {
        BackgroundMusicSongEntity bgSong = songsById.get(backgroundId);
        bgSong.setTimeLastPlayed(Instant.now());
        notPlayedIds.remove(backgroundId);
        backgroundMusicRepository.updatePlayStats(allSongs, bgSong);
      }

      Integer smartId = smartNormalizedPathToId.get(queuedPath);
      if (smartId != null) {
        SmartBackgroundMusicSongEntity smartSong = smartSongsById.get(smartId);
        smartSong.setTimeLastPlayed(Instant.now());
        smartNotPlayedIds.remove(smartId);
        smartBackgroundMusicRepository.updatePlayStats(smartPool, smartSong);
      }

    } catch (Exception e) {
      log.warn("markSongQueued: failed to mark song queued for {}: {}", song, e.getMessage(), e);
    }
  }

  /**
   * Marks a background or smart-addition song as played — updating {@code timeLastPlayed} and
   * persisting it — if, and only if, the song that just started playing matches one of them. This
   * is the sole place {@code timeLastPlayed} is set: selection alone (via {@link #getNextSong()}
   * / {@link #getNextSmartAdditionSong}) never marks a song played, since a queued song is not
   * guaranteed to ever actually play (queue flush, hibernation, application restart, etc.).
   *
   * <p>
   * Matching is by song path, and applies regardless of how the song ended up in the queue (auto
   * -populated by background music, or manually queued by a user) — {@code timeLastPlayed}
   * reflects whether the file was actually played, not why it was played.
   */
  @EventListener
  @Override
  public void handleSongPlaybackStartedEvent(SongPlaybackStartedEvent event) {

    try {

      String playedPath = event.songQueueEntry().songPath();

      Integer backgroundId = normalizedPathToId.get(playedPath);
      if (backgroundId != null) {
        BackgroundMusicSongEntity song = songsById.get(backgroundId);
        song.markPlayed(Instant.now());
        notPlayedIds.remove(backgroundId);
        backgroundMusicRepository.updatePlayStats(allSongs, song);
      }

      Integer smartId = smartNormalizedPathToId.get(playedPath);
      if (smartId != null) {
        SmartBackgroundMusicSongEntity song = smartSongsById.get(smartId);
        song.markPlayed(Instant.now());
        smartNotPlayedIds.remove(smartId);
        smartBackgroundMusicRepository.updatePlayStats(smartPool, song);
      }

    } catch (Exception e) {
      log.warn("handleSongPlaybackStartedEvent: failed to mark song played for event {}: {}",
          event, e.getMessage(), e);
    }
  }

  /**
   * Reloads the smart-addition settings saved by the Settings screen. Enabling/disabling
   * background music or smart additions still needs a restart (the pools are set up at startup).
   */
  @EventListener
  @Override
  public void handleApplicationSettingsChangedEvent(ApplicationSettingsChangedEvent event) {

    if (!event.touchesSection("background-music")) {
      return;
    }
    if (event.has("background-music.smart-background-music-additions-factor")) {
      this.smartBackgroundMusicAdditionsFactor =
          event.get("background-music.smart-background-music-additions-factor", Integer.class);
    }
    if (event.has("background-music.smart-background-music-additions-begin")) {
      this.smartBackgroundMusicAdditionsBegin =
          event.get("background-music.smart-background-music-additions-begin", Integer.class);
    }
    if (event.has("background-music.smart-background-music-additions-end")) {
      this.smartBackgroundMusicAdditionsEnd =
          event.get("background-music.smart-background-music-additions-end", Integer.class);
    }
    if (event.has("background-music.smart-background-music-min-plays")) {
      this.smartBackgroundMusicMinPlays =
          event.get("background-music.smart-background-music-min-plays", Integer.class);
    }
    if (event.has("background-music.smart-background-music-favorite-albums-percentage")) {
      this.smartBackgroundMusicFavoriteAlbumsPercentage = event
          .get("background-music.smart-background-music-favorite-albums-percentage", Number.class)
          .doubleValue();
    }
    if (event.has("background-music.cycle-boundary-holdback")) {
      this.cycleBoundaryHoldback =
          Math.max(0, event.get("background-music.cycle-boundary-holdback", Integer.class));
    }
    log.info("Background music settings reloaded from settings: {}", event.paths());
  }
}
