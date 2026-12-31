package com.djt.jukeanator_engine.domain.songqueue.service;

import static java.util.Objects.requireNonNull;
import java.io.File;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import com.djt.jukeanator_engine.config.settings.ApplicationSettingsChangedEvent;
import com.djt.jukeanator_engine.domain.backgroundmusic.exception.BackgroundMusicServiceException;
import com.djt.jukeanator_engine.domain.backgroundmusic.service.BackgroundMusicService;
import com.djt.jukeanator_engine.domain.common.exception.EntityDoesNotExistException;
import com.djt.jukeanator_engine.domain.common.exception.ResourceNotFoundException;
import com.djt.jukeanator_engine.domain.location.service.SlaveCommandGateway;
import com.djt.jukeanator_engine.domain.common.security.SecurityContextPropagatingRunnable;
import com.djt.jukeanator_engine.domain.common.security.SystemPrincipal;
import com.djt.jukeanator_engine.domain.common.service.AggregateRootService;
import com.djt.jukeanator_engine.domain.common.service.command.model.CommandRequest;
import com.djt.jukeanator_engine.domain.common.service.command.model.CommandResponse;
import com.djt.jukeanator_engine.domain.common.service.query.model.QueryRequest;
import com.djt.jukeanator_engine.domain.common.service.query.model.QueryResponse;
import com.djt.jukeanator_engine.domain.common.service.query.model.QueryResponseItem;
import com.djt.jukeanator_engine.domain.songlibrary.event.ScanFileSystemForSongsEvent;
import com.djt.jukeanator_engine.domain.songlibrary.exception.SongLibraryServiceException;
import com.djt.jukeanator_engine.domain.songlibrary.model.AlbumFolderEntity;
import com.djt.jukeanator_engine.domain.songlibrary.model.IgnoredFolders;
import com.djt.jukeanator_engine.domain.songlibrary.model.RootFolderEntity;
import com.djt.jukeanator_engine.domain.songlibrary.model.KaraokeVideoSongFileEntity;
import com.djt.jukeanator_engine.domain.songlibrary.model.SongFileEntity;
import com.djt.jukeanator_engine.domain.songlibrary.service.SongLibraryService;
import com.djt.jukeanator_engine.domain.songqueue.config.SongQueueProperties;
import com.djt.jukeanator_engine.domain.songqueue.dto.AddAlbumToQueueRequest;
import com.djt.jukeanator_engine.domain.songqueue.dto.AddMultipleSongsToQueueRequest;
import com.djt.jukeanator_engine.domain.songqueue.dto.AddSongToQueueRequest;
import com.djt.jukeanator_engine.domain.songqueue.dto.ChangeSongQueueRequest;
import com.djt.jukeanator_engine.domain.songqueue.dto.CheckSongsEligibilityRequest;
import com.djt.jukeanator_engine.domain.songqueue.dto.LoadPlaylistIntoQueueRequest;
import com.djt.jukeanator_engine.domain.songqueue.dto.SongEligibilityDto;
import com.djt.jukeanator_engine.domain.songqueue.dto.SongIdentifier;
import com.djt.jukeanator_engine.domain.songqueue.dto.SongPlayHistoryEntryDto;
import com.djt.jukeanator_engine.domain.songqueue.dto.SongQueueEntryDto;
import com.djt.jukeanator_engine.domain.songqueue.dto.SongQueueRulesDto;
import com.djt.jukeanator_engine.domain.songqueue.event.MultipleSongsAddedToQueueEvent;
import com.djt.jukeanator_engine.domain.songqueue.event.SongAddedToQueueEvent;
import com.djt.jukeanator_engine.domain.songqueue.event.SongQueueChangedEvent;
import com.djt.jukeanator_engine.domain.songqueue.event.SongQueueEmptyEvent;
import com.djt.jukeanator_engine.domain.license.model.LicenseFeatures;
import com.djt.jukeanator_engine.domain.songqueue.exception.QueueFullException;
import com.djt.jukeanator_engine.domain.songqueue.exception.SongNotEligibleException;
import com.djt.jukeanator_engine.domain.songqueue.exception.SongQueueServiceException;
import com.djt.jukeanator_engine.domain.songqueue.mapper.SongQueueMapper;
import com.djt.jukeanator_engine.domain.songqueue.model.RecentSongPlays;
import com.djt.jukeanator_engine.domain.songqueue.model.SongQueueEntryEntity;
import com.djt.jukeanator_engine.domain.songqueue.model.SongQueueRootEntity;
import com.djt.jukeanator_engine.domain.songqueue.repository.SongQueueRepository;
import com.djt.jukeanator_engine.domain.songqueue.service.utils.PlaylistManager;
import com.djt.jukeanator_engine.domain.songqueue.service.utils.PlaylistSongResolver;
import com.fasterxml.jackson.core.type.TypeReference;

/**
 * @author tmyers
 */
public class SongQueueServiceImpl
    implements SongQueueService, AggregateRootService<SongQueueRootEntity> {

  private static final Logger log = LoggerFactory.getLogger(SongQueueServiceImpl.class);

  /**
   * Patrons at this location repeatedly "troll" the jukebox by queuing as much Creed as possible.
   * Rather than lowering {@code minimum-minutes-between-song-plays} and
   * {@code maximum-consecutive-song-plays-by-artist} for every artist, Creed specifically gets
   * twice the wait and half the consecutive plays.
   */
  private static final String CREED_ARTIST_NAME = "Creed";

  static final String PRIORITY_PLAY_UNAVAILABLE_MESSAGE = "Priority Play is only available when "
      + "another user's selection is waiting in the queue. Please use Play Song instead.";
  private static final int CREED_MINUTES_BETWEEN_PLAYS_MULTIPLIER = 2;
  private static final int CREED_MAX_CONSECUTIVE_PLAYS_DIVISOR = 2;

  private final ApplicationEventPublisher eventPublisher;
  private volatile Supplier<LicenseFeatures> licenseFeaturesSupplier =
      () -> LicenseFeatures.UNLIMITED;
  private volatile BooleanSupplier videoKaraokeEnabled = () -> false;
  private final SongLibraryService songLibraryService;
  private final BackgroundMusicService backgroundMusicService;
  private final SongQueueRepository songQueueRepository;

  // Present only on master (see LocationConfig) -- absent everywhere else, since standalone/slave
  // never needs to forward anything (isOwnLocation is always true there).
  private final Optional<SlaveCommandGateway> slaveCommandGateway;

  // Whether or not to start with an empty song queue
  private final boolean resetQueueAtStartup;

  // Only relevant when backgroundMusicService.isEnabled() is true
  // Volatile (here and below): reloaded from the Settings screen, see
  // handleApplicationSettingsChangedEvent().
  private volatile int minimumNumberSongsToKeepInQueue;

  // SONG QUEUE PLAY CONSTRAINTS
  private volatile int minimumMinutesBetweenSongPlays;
  private volatile int maximumConsecutiveSongPlaysByArtist;
  private volatile boolean allowExplicitSongsAtAllTimes;
  private volatile int allowExplicitSongsBegin;
  private volatile int allowExplicitSongsEnd;

  private final SongQueueProperties songQueueProperties;

  private RootFolderEntity songLibraryRoot;
  private SongQueueRootEntity songQueueRoot;

  // ── Background queue persistence (see persistQueue()) ────────────────────
  /** Background writes at least this slow are logged, so the database cost stays visible. */
  private static final long SLOW_STORE_MS = 500;
  /** How long storeSongQueue() waits at shutdown for a background write already running. */
  private static final long STORE_SHUTDOWN_WAIT_SECONDS = 10;
  /** One thread, so writes happen in order and never overlap. */
  private final ExecutorService storeExecutor = Executors.newSingleThreadExecutor(runnable -> {
    Thread thread = new Thread(runnable, "song-queue-store");
    thread.setDaemon(true);
    return thread;
  });
  /** True while a write is queued and has not yet taken its snapshot of the queue. */
  private final AtomicBoolean storePending = new AtomicBoolean(false);

  // ── Rule B State Tracking ────────────────────────────────────────────────
  /** Keeps track of recent historically played songs (oldest first, newest at the end) */
  private final List<SongFileEntity> songPlayHistory = new ArrayList<>();

  /** Reference to the track that is currently playing on the output system */
  private SongFileEntity currentlyPlayingSong;

  // ── Play history (shown by the Song Queue tab) ───────────────────────────
  /** How many dequeued songs {@link #songPlayHistoryLog} keeps. */
  private static final int SONG_PLAY_HISTORY_MAX = 100;

  // ── Empty-queue refill retry (see dequeueNextSong()) ─────────────────────
  /** Minimum time between attempts to refill an empty queue with background music. */
  private static final Duration EMPTY_QUEUE_REFILL_RETRY_INTERVAL = Duration.ofMinutes(1);
  /** When dequeueNextSong() last tried to refill an empty queue; guarded by {@code this}. */
  private Instant lastEmptyQueueRefillAttempt;

  /**
   * Every song dequeued for playback, newest first (the currently playing song is at the head).
   * In memory only. Separate from {@link #songPlayHistory}, which Rule B trims to a few entries.
   */
  private final Deque<SongPlayHistoryEntryDto> songPlayHistoryLog = new ArrayDeque<>();

  // ── Rule A State Tracking ────────────────────────────────────────────────
  /** When each song last started playing, within the minimum-minutes-between-plays window. */
  private final RecentSongPlays recentSongPlays;

  // ── Song Queue Lock State ────────────────────────────────────────────────
  /**
   * When {@code true}, {@link #dequeueNextSong()} will not dequeue/play any song -- songs may
   * still be queued via {@link #addSongToQueue}/{@link #addAlbumToQueue}/
   * {@link #addMultipleSongsToQueue}. Toggled via {@link #lock()}/{@link #unlock()}.
   */
  private volatile boolean isSongQueueLocked = false;

  /**
   * The play restrictions (Rules A and B) are enforced against the plays of this running instance
   * only: the play history they use is kept in memory and starts empty, so after a restart any
   * song may be played again right away.
   */
  public SongQueueServiceImpl(SongQueueProperties songQueueProperties,
      SongLibraryService songLibraryService, BackgroundMusicService backgroundMusicService,
      SongQueueRepository songQueueRepository, ApplicationEventPublisher eventPublisher,
      Optional<SlaveCommandGateway> slaveCommandGateway) {

    requireNonNull(songQueueProperties, "songQueueProperties cannot be null");
    requireNonNull(songLibraryService, "songLibraryService cannot be null");
    requireNonNull(backgroundMusicService, "backgroundMusicService cannot be null");
    requireNonNull(songQueueRepository, "songQueueRepository cannot be null");
    requireNonNull(eventPublisher, "eventPublisher cannot be null");
    requireNonNull(slaveCommandGateway, "slaveCommandGateway cannot be null (use Optional.empty())");

    this.songLibraryService = songLibraryService;
    this.backgroundMusicService = backgroundMusicService;
    this.songQueueRepository = songQueueRepository;
    this.eventPublisher = eventPublisher;
    this.slaveCommandGateway = slaveCommandGateway;
    this.songQueueProperties = songQueueProperties;

    this.resetQueueAtStartup = songQueueProperties.isResetQueueAtStartup();
    this.minimumNumberSongsToKeepInQueue = songQueueProperties.getMinimumNumberSongsToKeepInQueue();

    this.minimumMinutesBetweenSongPlays = songQueueProperties.getMinimumMinutesBetweenSongPlays();
    this.maximumConsecutiveSongPlaysByArtist =
        songQueueProperties.getMaximumConsecutiveSongPlaysByArtist();
    this.allowExplicitSongsAtAllTimes = songQueueProperties.isAllowExplicitSongsAtAllTimes();
    this.allowExplicitSongsBegin = songQueueProperties.getAllowExplicitSongsBegin();
    this.allowExplicitSongsEnd = songQueueProperties.getAllowExplicitSongsEnd();
    // Retain plays for as long as the longest effective wait needs (Creed's, doubled) -- Rule A
    // below still enforces the normal, shorter wait for every other artist against this history.
    this.recentSongPlays = new RecentSongPlays(
        Duration.ofMinutes((long) this.minimumMinutesBetweenSongPlays
            * CREED_MINUTES_BETWEEN_PLAYS_MULTIPLIER));

    initialize();
  }

  /**
   * True when {@code locationId} is this instance's own location -- always true on
   * standalone/slave (which have exactly one), and true on master only for a location it does not
   * actually own (never, since master owns none), so this is always false there.
   */
  private boolean isOwnLocation(Integer locationId) {
    return Objects.equals(locationId, songLibraryService.getOwnLocationId());
  }

  private SlaveCommandGateway requireGateway(Integer locationId) {
    return slaveCommandGateway.orElseThrow(() -> new SongQueueServiceException(
        "Cannot forward a song-queue request for locationId: [" + locationId
            + "] -- no SlaveCommandGateway is available (this instance is not running in master mode)."));
  }

  private synchronized void initialize() {

    /*
     * This method runs during bean construction (from the constructor), which happens while Spring
     * is still refreshing the application context — before LocalSecurityContextConfigurer installs
     * the EDT auth and before any HTTP request has run the JWT filter. Calls into secured services
     * (e.g. SongLibraryService.getGenreMusicByPopularity() for smart additions) would otherwise be
     * rejected by ServiceSecurityAspect, so install the SYSTEM principal for the duration of
     * startup initialization.
     */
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

    this.songLibraryRoot = this.songLibraryService.getSongLibraryRoot(this.songLibraryService.getOwnLocationId());

    if (resetQueueAtStartup) {

      this.songQueueRoot = new SongQueueRootEntity(SongQueueRootEntity.SONG_QUEUE_FILENAME);

    } else {
      try {

        this.songQueueRoot =
            this.songQueueRepository.loadAggregateRoot(SongQueueRootEntity.SONG_QUEUE_FILENAME);

      } catch (EntityDoesNotExistException ednee) {

        log.error("Could not load song queue from dataDir, using empty song library root for now, "
            + "error: " + ednee.getMessage());

        this.songQueueRoot = new SongQueueRootEntity(SongQueueRootEntity.SONG_QUEUE_FILENAME);
      }
    }

    log.info("resetQueueAtStartup: " + this.resetQueueAtStartup);
    log.info("songLibraryRoot: " + this.songLibraryRoot.getRootPath());
    log.info("songQueueRoot: " + this.songQueueRoot.getRootPath());
    log.info("minimumNumberSongsToKeepInQueue: " + this.minimumNumberSongsToKeepInQueue);
    log.info("minimumMinutesBetweenSongPlays: " + this.minimumMinutesBetweenSongPlays);
    log.info("maximumConsecutiveSongPlaysByArtist: " + this.maximumConsecutiveSongPlaysByArtist);
    log.info("allowExplicitSongsAtAllTimes: " + this.allowExplicitSongsAtAllTimes);
    log.info("allowExplicitSongsBegin: " + this.allowExplicitSongsBegin);
    log.info("allowExplicitSongsEnd: " + this.allowExplicitSongsEnd);

    // Seed the queue with background music if it is below the minimum threshold.
    // This handles the cold-start case where there are no persisted songs in the queue,
    // so playback can begin immediately without waiting for dequeueNextSong() to be called first.
    // autoPopulateQueue() is a no-op if background music is disabled.
    autoPopulateQueue();
  }

  @Override
  public synchronized SongQueueEntryDto dequeueNextSong() {

    if (isSongQueueLocked) {
      return null;
    }

    List<SongQueueEntryEntity> songs = songQueueRoot.getSongs();

    if (songs.isEmpty()) {

      // The queue is normally topped up right after each dequeue, but if that top-up found nothing
      // it could queue (e.g. every background-music song was ineligible at the time), nothing else
      // would ever refill it and background music would stay silent. The player polls this method
      // every few seconds while idle, so retry the top-up here -- throttled, since a failed attempt
      // runs the eligibility rules against the whole background-music playlist.
      Instant now = Instant.now();
      if (lastEmptyQueueRefillAttempt == null || !now
          .isBefore(lastEmptyQueueRefillAttempt.plus(EMPTY_QUEUE_REFILL_RETRY_INTERVAL))) {
        lastEmptyQueueRefillAttempt = now;
        autoPopulateQueue();
        songs = songQueueRoot.getSongs();
      }

      if (songs.isEmpty()) {
        eventPublisher.publishEvent(new SongQueueEmptyEvent());
        return null;
      }
    }

    SongQueueEntryEntity nextSong = songs.getFirst();
    songQueueRoot.removeSongFromQueue(nextSong);
    persistQueue();

    // ── Rule B State Tracking ────────────────────────────────────────────────
    // Rotate the currently playing song into history before advancing to the next track.
    if (currentlyPlayingSong != null) {
      songPlayHistory.add(currentlyPlayingSong);
      // Rule B only ever looks back maximumConsecutiveSongPlaysByArtist songs.
      while (songPlayHistory.size() > Math.max(1, maximumConsecutiveSongPlaysByArtist)) {
        songPlayHistory.removeFirst();
      }
    }
    currentlyPlayingSong = nextSong.getSong();

    // ── Rule A State Tracking ────────────────────────────────────────────────
    Instant startedAt = Instant.now();
    recentSongPlays.recordPlay(currentlyPlayingSong, startedAt);

    // ── Play history (Song Queue tab's "Show History" view) ─────────────────
    // Recorded before SongQueueChangedEvent is published, so the UI's refresh on that event
    // already sees this song at the top.
    SongQueueEntryDto nextSongDto = SongQueueMapper.toDto(nextSong);
    songPlayHistoryLog.addFirst(new SongPlayHistoryEntryDto(nextSongDto, startedAt));
    while (songPlayHistoryLog.size() > SONG_PLAY_HISTORY_MAX) {
      songPlayHistoryLog.removeLast();
    }

    autoPopulateQueue();

    eventPublisher
        .publishEvent(new SongQueueChangedEvent(SongQueueMapper.toDto(songQueueRoot.getSongs())));

    return nextSongDto;
  }

  @Override
  public synchronized List<SongPlayHistoryEntryDto> getSongPlayHistory() {
    return List.copyOf(songPlayHistoryLog);
  }

  @Override
  public boolean isQueueEmpty() {
    return this.songQueueRoot.isQueueEmpty();
  }

  @Override
  public boolean isBackgroundMusicEnabled() {
    return this.backgroundMusicService.isEnabled();
  }

  /**
   * When background music is enabled, fills the queue up to {@code minimumNumberSongsToKeepInQueue}
   * by drawing songs from {@link BackgroundMusicService}. Each candidate is checked with
   * {@link #isSongEligibleForQueue}; ineligible songs are skipped. A hard cap of 50 attempts
   * prevents an infinite loop when the eligible pool is exhausted.
   *
   * <p>
   * This is the only method that interacts with {@link BackgroundMusicService}: it is called both
   * after a song is dequeued/removed (steady-state top-up) <em>and</em> during
   * {@link #initializeInternal()} so that the queue is seeded on startup even when no prior
   * persisted songs exist. It is a no-op when {@link BackgroundMusicService#isEnabled()} is
   * {@code false}.
   *
   * <p>
   * Must be called while holding {@code this} monitor (i.e. from a {@code synchronized} context).
   */
  private void autoPopulateQueue() {

    if (!backgroundMusicService.isEnabled()) {
      return;
    }

    // Determine whether smart additions are active right now.
    boolean smartActive = backgroundMusicService.isSmartAdditionsActive();
    int factor = backgroundMusicService.getSmartAdditionsFactor();

    int attempts = 0;
    while (songQueueRoot.getSongs().size() < minimumNumberSongsToKeepInQueue && attempts < 50) {

      attempts++;

      // ── Draw one core background-music song ──────────────────────────────
      // The eligibility rules are applied inside the draw, so the background-music service can
      // skip songs that cannot be queued right now and, if none left in its current cycle can be,
      // start a new cycle instead of returning the same ineligible song again and again.
      SongFileEntity coreSong;
      try {
        coreSong = backgroundMusicService.getNextSong(this::isBackgroundSongEligibleForQueue);
      } catch (BackgroundMusicServiceException bmse) {
        // No background-music song can be resolved against the song library (e.g. the library is
        // empty/stale), or none can be queued right now even in a new cycle. Stop trying rather
        // than let this fail queue seeding -- and, during initializeInternal(), application
        // startup itself. dequeueNextSong() retries periodically while the queue stays empty.
        log.warn("autoPopulateQueue: could not get next background music song, stopping: {}",
            bmse.getMessage());
        break;
      }

      Integer coreAlbumId = coreSong.getAlbum().getId();
      Integer coreSongId = coreSong.getId();

      addSongToQueue("BG_MUSIC", coreAlbumId, coreSongId, 0);
      backgroundMusicService.markSongQueued(coreSong);

      // ── Interleave smart-addition songs if the window is active ──────────
      if (!smartActive) {
        continue;
      }

      for (int i = 0; i < factor; i++) {

        if (songQueueRoot.getSongs().size() >= minimumNumberSongsToKeepInQueue) {
          break;
        }

        SongFileEntity smartSong = backgroundMusicService.getNextSmartAdditionSong(coreSong);
        if (smartSong == null) {
          // No candidates available at all — skip remaining slots.
          log.debug(
              "autoPopulateQueue: no smart-addition candidates available for {}, skipping slot {}",
              coreSong, i);
          break;
        }

        Integer smartAlbumId = smartSong.getAlbum().getId();
        Integer smartSongId = smartSong.getId();

        String smartIneligibility = isSongEligibleForQueue(songLibraryService.getOwnLocationId(),
            smartAlbumId, smartSongId, 0);
        if (smartIneligibility == null) {
          addSongToQueue("SMART_BG_MUSIC", smartAlbumId, smartSongId, 0);
          backgroundMusicService.markSongQueued(smartSong);
        } else {
          log.debug("autoPopulateQueue: smart-addition song {} not eligible: {}", smartSong,
              smartIneligibility);
        }
      }
    }

    if (attempts == 50 && songQueueRoot.getSongs().size() < minimumNumberSongsToKeepInQueue) {
      log.warn(
          "autoPopulateQueue: reached 50-attempt limit; could only fill queue to {} of {} required songs",
          songQueueRoot.getSongs().size(), minimumNumberSongsToKeepInQueue);
    }
  }

  /**
   * Applies {@link #isSongEligibleForQueue} to a candidate core background-music song, at normal
   * priority. Called back from {@link BackgroundMusicService#getNextSong(java.util.function.Predicate)}
   * while {@link #autoPopulateQueue()} holds {@code this} monitor.
   */
  private boolean isBackgroundSongEligibleForQueue(SongFileEntity song) {

    String ineligibility = isSongEligibleForQueue(songLibraryService.getOwnLocationId(),
        song.getAlbum().getId(), song.getId(), 0);
    if (ineligibility != null) {
      log.debug("autoPopulateQueue: core BG song {} not eligible: {}", song, ineligibility);
    }
    return ineligibility == null;
  }

  @Override
  public Integer getHighestPriority(Integer locationId) {
    if (!isOwnLocation(locationId)) {
      return requireGateway(locationId).sendCommand(locationId, "getHighestPriority", null,
          Integer.class);
    }
    synchronized (this) {
      List<SongQueueEntryEntity> songs = songQueueRoot.getSongs();
      return Integer.valueOf(SongQueueService
          .nextPriorityLevel(songs.isEmpty() ? null : songs.getFirst().getPriority()));
    }
  }

  @Override
  public SongQueueRulesDto getQueueRules(Integer locationId) {
    if (!isOwnLocation(locationId)) {
      return requireGateway(locationId).sendCommand(locationId, "getQueueRules", null,
          SongQueueRulesDto.class);
    }
    return new SongQueueRulesDto(maximumConsecutiveSongPlaysByArtist,
        minimumMinutesBetweenSongPlays);
  }

  @Override
  public List<SongQueueEntryDto> getQueuedSongs(Integer locationId) {
    if (!isOwnLocation(locationId)) {
      return requireGateway(locationId).sendCommand(locationId, "getQueuedSongs", null,
          new TypeReference<List<SongQueueEntryDto>>() {});
    }
    // The queue is a plain ArrayList mutated under this monitor (e.g. dequeueNextSong() on the
    // song-queue thread); copying it without the monitor throws ConcurrentModificationException.
    synchronized (this) {
      return SongQueueMapper.toDto(songQueueRoot.getSongs());
    }
  }

  @Override
  public String isSongEligibleForQueue(Integer locationId, Integer albumId, Integer songId,
      Integer priority) {
    if (!isOwnLocation(locationId)) {
      return requireGateway(locationId).sendCommand(locationId, "isSongEligibleForQueue",
          new EligibilityCheckPayload(albumId, songId, priority), String.class);
    }

    // The rules read the queue, the play history and the currently playing song, all of which are
    // mutated under this monitor (e.g. dequeueNextSong() on the song-queue thread); iterating them
    // without it risks a ConcurrentModificationException.
    synchronized (this) {
      return checkEligibility(albumId, songId, priority);
    }
  }

  /** Body of {@link #isSongEligibleForQueue} for this location; caller must hold {@code this}. */
  private String checkEligibility(Integer albumId, Integer songId, Integer priority) {

    try {

      Instant now = Instant.now();

      String queueFullReason = queueFullReason();
      if (queueFullReason != null) {
        return queueFullReason;
      }

      AlbumFolderEntity album = songLibraryRoot.getAlbumById(albumId);
      if (album == null) {
        return "the song cannot be found";
      }

      SongFileEntity targetSong = album.getChildSong(songId);
      if (targetSong == null) {
        return "the song cannot be found";
      }

      if (targetSong.getMediaType().hasPicture() && !videoKaraokeEnabled.getAsBoolean()) {
        return "videos and karaoke are not available on this jukebox";
      }


      // ─────────────────────────────────────────────────────────────────────
      // Rule A — the same song is never queued twice, and never replayed within
      // minimumMinutesBetweenSongPlays of when it last started playing
      // ─────────────────────────────────────────────────────────────────────
      // A song still waiting in the queue is refused however long it has waited -- the wait is
      // measured from when a song plays, not from when it was queued.
      for (SongQueueEntryEntity queuedEntry : songQueueRoot.getSongs()) {
        if (isSameSong(targetSong, queuedEntry.getSong())) {
          return "is already in the queue";
        }
      }

      Optional<Instant> lastPlayed = recentSongPlays.lastPlayedWithinWindow(targetSong, now);
      if (lastPlayed.isPresent()) {
        int effectiveMinutesBetweenSongPlays = isCreed(targetSong.getArtistName())
            ? minimumMinutesBetweenSongPlays * CREED_MINUTES_BETWEEN_PLAYS_MULTIPLIER
            : minimumMinutesBetweenSongPlays;
        Duration elapsedSincePlayed = Duration.between(lastPlayed.get(), now);
        if (elapsedSincePlayed.compareTo(Duration.ofMinutes(effectiveMinutesBetweenSongPlays)) < 0) {
          long secondsRemaining = Duration.ofMinutes(effectiveMinutesBetweenSongPlays)
              .minus(elapsedSincePlayed).toSeconds();
          long minutesRemaining = Math.max(1, (secondsRemaining + 59) / 60);
          if (isCreed(targetSong.getArtistName())) {
            log.info(
                "Creed override triggered (Rule A): '{}' blocked with doubled wait of {} min, "
                    + "try again in {} min",
                targetSong.getSongName(), effectiveMinutesBetweenSongPlays, minutesRemaining);
          }
          return "has already been played in the last " + effectiveMinutesBetweenSongPlays
              + " min. Try again in " + minutesRemaining + " min";
        }
      }


      // ─────────────────────────────────────────────────────────────────────
      // Rule B — maximum consecutive songs by the same artist
      // ─────────────────────────────────────────────────────────────────────
      // Build a full unified timeline view of execution state:
      List<SongFileEntity> fullTimeline = new ArrayList<>();

      // A. Seed from recent history (only look back as far as maximumConsecutiveSongPlaysByArtist)
      if (!songPlayHistory.isEmpty()) {
        int historySize = songPlayHistory.size();
        int lookbackCount = Math.min(historySize, maximumConsecutiveSongPlaysByArtist);
        for (int i = historySize - lookbackCount; i < historySize; i++) {
          fullTimeline.add(songPlayHistory.get(i));
        }
      }

      // B. Include the currently playing song
      if (currentlyPlayingSong != null) {
        fullTimeline.add(currentlyPlayingSong);
      }

      // C. Build a prioritized sandbox mirror of the queue to simulate placement
      SongQueueRootEntity mirrorSongQueueRoot =
          new SongQueueRootEntity(songQueueRoot.getRootPath());
      for (SongQueueEntryEntity existingEntry : songQueueRoot.getSongs()) {
        mirrorSongQueueRoot.getSongs().add(existingEntry);
      }

      // Simulate inserting the incoming candidate using the real prioritization logic
      SongQueueEntryEntity candidateEntry =
          mirrorSongQueueRoot.addSongToQueue("ELIGIBILITY_CHECK", targetSong, priority);

      // Append the sorted queue state onto our timeline, noting where the candidate landed
      int candidateIndex = -1;
      for (SongQueueEntryEntity entry : mirrorSongQueueRoot.getSongs()) {
        if (entry == candidateEntry) {
          candidateIndex = fullTimeline.size();
        }
        fullTimeline.add(entry.getSong());
      }

      // Measure only the run of same-artist songs the candidate would be part of. A run elsewhere
      // in the timeline that is already over the limit (e.g. an album or playlist added without
      // the eligibility check, or a queue restored at startup) must not block unrelated songs.
      String candidateArtist = targetSong.getArtistName();
      int consecutiveCount = 1;
      for (int i = candidateIndex - 1; i >= 0
          && Objects.equals(fullTimeline.get(i).getArtistName(), candidateArtist); i--) {
        consecutiveCount++;
      }
      for (int i = candidateIndex + 1; i < fullTimeline.size()
          && Objects.equals(fullTimeline.get(i).getArtistName(), candidateArtist); i++) {
        consecutiveCount++;
      }

      int effectiveMaxConsecutiveSongPlaysByArtist = isCreed(candidateArtist)
          ? Math.max(1, maximumConsecutiveSongPlaysByArtist / CREED_MAX_CONSECUTIVE_PLAYS_DIVISOR)
          : maximumConsecutiveSongPlaysByArtist;

      if (consecutiveCount > effectiveMaxConsecutiveSongPlaysByArtist) {
        if (isCreed(candidateArtist)) {
          log.info(
              "Creed override triggered (Rule B): blocked after {} consecutive plays, "
                  + "halved max is {}",
              consecutiveCount, effectiveMaxConsecutiveSongPlaysByArtist);
        }
        return "the consecutive play count for '" + candidateArtist + "' has been exceeded";
      }


      // ─────────────────────────────────────────────────────────────────────
      // Rule C — explicit-content time window
      // ─────────────────────────────────────────────────────────────────────
      if (!allowExplicitSongsAtAllTimes) {

        if (targetSong.hasExplicit()) {

          // Convert "now" into local wall-clock hour (0–23)
          int currentHour = now.atZone(ZoneId.systemDefault()).getHour();

          // The allowed window spans allowExplicitSongsBegin (inclusive) through
          // midnight and into allowExplicitSongsEnd (exclusive) the next morning.
          //
          // Example: begin=21, end=5
          // Allowed: 21:00–23:59 and 00:00–04:59
          // Blocked: 05:00–20:59
          //
          // When begin > end the window crosses midnight; when begin < end it is
          // entirely within one calendar day.

          boolean withinWindow;
          if (allowExplicitSongsBegin > allowExplicitSongsEnd) {
            // Crosses midnight: allowed if hour >= begin OR hour < end
            withinWindow =
                (currentHour >= allowExplicitSongsBegin) || (currentHour < allowExplicitSongsEnd);
          } else {
            // Same-day window: allowed if begin <= hour < end
            withinWindow =
                (currentHour >= allowExplicitSongsBegin) && (currentHour < allowExplicitSongsEnd);
          }

          if (!withinWindow) {

            String period = (allowExplicitSongsBegin >= 12) ? "PM" : "AM";
            int displayHour = allowExplicitSongsBegin % 12;
            if (displayHour == 0) {
              displayHour = 12;
            }

            return "you must wait until " + displayHour + ":00" + period
                + " to play songs with explicit lyrics";
          }
        }
      }
    } catch (Exception e) {
      throw new SongQueueServiceException("Unable to determine song queue eligibility for albumId: "
          + albumId + ", songId: " + songId + " and priority: " + priority);
    }

    return null;
  }

  @Override
  public List<SongEligibilityDto> checkSongsEligibility(Integer locationId,
      List<SongIdentifier> songIdentifiers, Integer priority) {
    if (!isOwnLocation(locationId)) {
      return requireGateway(locationId).sendCommand(locationId, "checkSongsEligibility",
          new CheckSongsEligibilityRequest(songIdentifiers, priority),
          new TypeReference<List<SongEligibilityDto>>() {});
    }

    List<SongEligibilityDto> results = new ArrayList<>();
    if (songIdentifiers == null) {
      return results;
    }
    for (SongIdentifier songIdentifier : songIdentifiers) {
      Integer albumId = songIdentifier.getAlbumId();
      Integer songId = songIdentifier.getSongId();
      String ineligibleReason;
      try {
        ineligibleReason = isSongEligibleForQueue(locationId, albumId, songId, priority);
      } catch (SongQueueServiceException | ResourceNotFoundException e) {
        ineligibleReason = "the song cannot be found";
      }
      results.add(new SongEligibilityDto(locationId, albumId, songId, ineligibleReason));
    }
    return results;
  }

  @Override
  public SongQueueEntryDto addSongToQueue(Integer locationId,
      AddSongToQueueRequest addSongToQueueRequest) {
    if (!isOwnLocation(locationId)) {
      return requireGateway(locationId).sendCommand(locationId, "addSongToQueue",
          addSongToQueueRequest, SongQueueEntryDto.class);
    }

    SongQueueEntryDto queueEntryDto;
    synchronized (this) {
      requireEligibleForPatron(locationId, addSongToQueueRequest);
      queueEntryDto =
          addSongToQueue(addSongToQueueRequest.username(), addSongToQueueRequest.albumId(),
              addSongToQueueRequest.songId(), addSongToQueueRequest.priority(), true,
              addSongToQueueRequest.singerName());
    }

    eventPublisher.publishEvent(
        new SongAddedToQueueEvent(queueEntryDto, addSongToQueueRequest.priorityPlay()));
    eventPublisher.publishEvent(new SongQueueChangedEvent(getQueuedSongs(locationId)));

    return queueEntryDto;
  }

  private static long millis(long fromNanos, long toNanos) {
    return (toNanos - fromNanos) / 1_000_000;
  }

  /**
   * Saves the queue to the repository on the {@code song-queue-store} thread instead of the
   * caller's. The in-memory {@link #songQueueRoot} is the source of truth; the JPA repository
   * deletes and re-inserts the whole queue on every save, which took several seconds per change
   * and held this service's monitor (blocking every other queue operation) the whole time.
   *
   * <p>A burst of changes produces at most one queued write: a write is submitted only when none is
   * waiting, and each write snapshots the queue as it is when it runs, so it includes every change
   * made before it started. The single thread keeps writes in order, so an older snapshot never
   * overwrites a newer one. A failed write is logged; the next change saves the whole queue again.
   */
  private void persistQueue() {
    if (!storePending.compareAndSet(false, true)) {
      return; // the write already waiting will pick this change up
    }
    try {
      storeExecutor.execute(new SecurityContextPropagatingRunnable(this::storeQueueSnapshot,
          SystemPrincipal.SystemAuthenticationToken.INSTANCE));
    } catch (RuntimeException e) {
      // Executor shut down (application stopping): storeSongQueue() saves the final state.
      storePending.set(false);
      log.warn("Song queue not saved in the background: {}", e.toString());
    }
  }

  /** Runs on the {@code song-queue-store} thread; see {@link #persistQueue()}. */
  private void storeQueueSnapshot() {
    SongQueueRootEntity snapshot;
    synchronized (this) {
      storePending.set(false);
      snapshot = new SongQueueRootEntity(songQueueRoot.getRootPath());
      snapshot.getSongs().addAll(songQueueRoot.getSongs());
    }
    long start = System.nanoTime();
    try {
      songQueueRepository.storeAggregateRoot(snapshot);
      long elapsed = millis(start, System.nanoTime());
      if (elapsed >= SLOW_STORE_MS) {
        log.info("Song queue background save timing: {} ms for {} songs", elapsed,
            snapshot.getSongs().size());
      }
    } catch (RuntimeException e) {
      log.error("Could not save the song queue in the background", e);
    }
  }

  /**
   * The same song for Rule A: the same title by the same song artist, or by the same album artist
   * (so the same song on a compilation or a greatest-hits album still counts).
   */
  private static boolean isSameSong(SongFileEntity target, SongFileEntity other) {

    if (other == null || target.getSongName() == null
        || !target.getSongName().equals(other.getSongName())) {
      return false;
    }
    if (target.getArtistName() != null && target.getArtistName().equals(other.getArtistName())) {
      return true;
    }
    String targetAlbumArtist = albumArtistName(target);
    return targetAlbumArtist != null && targetAlbumArtist.equals(albumArtistName(other));
  }

  private static String albumArtistName(SongFileEntity song) {
    try {
      return song.getAlbum().getParentArtist().getName();
    } catch (RuntimeException e) {
      return null;
    }
  }

  private static boolean isCreed(String artistName) {
    return CREED_ARTIST_NAME.equalsIgnoreCase(artistName);
  }

  /** Phrased for the patron the same way the web UI's Multi-Select Mode phrases a reason. */
  private static String ineligibleMessage(String songName, String ineligibleReason) {
    String reason = ineligibleReason.replaceAll("[.\\s]+$", "");
    String title = "\"" + (songName != null ? songName : "This song") + "\"";
    return reason.matches("^(has|is|was) .*")
        ? title + " " + reason + "."
        : title + " can't be played right now: " + reason + ".";
  }

  /**
   * Refuses a Web/Mobile UI patron's song (any username but {@code LOCAL_USERNAME}) unless the
   * queue's rules allow it right now -- the client is never trusted to have checked. The kiosk
   * checks eligibility itself before it offers a song (see {@code JukeANatorFrame}), so it is left
   * alone. Must be called while holding this service's lock, so the check and the add see the
   * same queue.
   */
  private void requireEligibleForPatron(Integer locationId,
      AddSongToQueueRequest addSongToQueueRequest) {

    if (LOCAL_USERNAME.equals(addSongToQueueRequest.username())) {
      return;
    }
    Integer albumId = addSongToQueueRequest.albumId();
    Integer songId = addSongToQueueRequest.songId();
    SongFileEntity song;
    try {
      AlbumFolderEntity album = songLibraryRoot.getAlbumById(albumId);
      song = album != null ? album.getChildSong(songId) : null;
    } catch (EntityDoesNotExistException e) {
      song = null;
    }
    if (song == null) {
      throw new ResourceNotFoundException(
          "Could not add song to queue, albumId: " + albumId + ", songId: " + songId);
    }

    Integer priority =
        addSongToQueueRequest.priority() != null ? addSongToQueueRequest.priority() : 1;
    String ineligibleReason = isSongEligibleForQueue(locationId, albumId, songId, priority);
    if (ineligibleReason != null) {
      throw new SongNotEligibleException(ineligibleMessage(song.getSongName(), ineligibleReason));
    }

    // Checked after the song's own rules, so a song that can't be queued at all says why.
    String patron = addSongToQueueRequest.username();
    if (addSongToQueueRequest.priorityPlay()
        && !SongQueueService.isPriorityPlayAllowed(SongQueueMapper.toDto(songQueueRoot.getSongs()),
            entry -> patron.equals(entry.username()))) {
      throw new SongNotEligibleException(PRIORITY_PLAY_UNAVAILABLE_MESSAGE);
    }
  }

  @Override
  public List<SongQueueEntryDto> addAlbumToQueue(Integer locationId,
      AddAlbumToQueueRequest addAlbumToQueueRequest) {
    if (!isOwnLocation(locationId)) {
      return requireGateway(locationId).sendCommand(locationId, "addAlbumToQueue",
          addAlbumToQueueRequest, new TypeReference<List<SongQueueEntryDto>>() {});
    }
    if (addAlbumToQueueRequest == null) {
      return List.of();
    }

    String username = addAlbumToQueueRequest.username();
    Integer albumId = addAlbumToQueueRequest.albumId();
    Integer priority = addAlbumToQueueRequest.priority();

    List<SongIdentifier> songIdentifiers = new ArrayList<>();
    try {
      AlbumFolderEntity album = songLibraryRoot.getAlbumById(albumId);
      if (album != null) {
        for (SongFileEntity song : album.getChildSongs()) {
          songIdentifiers.add(
              new SongIdentifier(locationId, albumId, song.getId()));
        }
      }
    } catch (EntityDoesNotExistException e) {
      throw new SongQueueServiceException("Could not add album to queue: username: " + username
          + ", albumId: " + albumId + ", priority: " + priority);
    }

    return addMultipleSongsToQueue(locationId,
        new AddMultipleSongsToQueueRequest(username, songIdentifiers, priority));
  }

  @Override
  public List<SongQueueEntryDto> addMultipleSongsToQueue(Integer locationId,
      AddMultipleSongsToQueueRequest addMultipleSongsToQueueRequest) {
    if (!isOwnLocation(locationId)) {
      return requireGateway(locationId).sendCommand(locationId, "addMultipleSongsToQueue",
          addMultipleSongsToQueueRequest, new TypeReference<List<SongQueueEntryDto>>() {});
    }

    if (addMultipleSongsToQueueRequest == null
        || addMultipleSongsToQueueRequest.songIdentifiers().isEmpty()) {
      return List.of();
    }

    String username = addMultipleSongsToQueueRequest.username();
    Integer priority = addMultipleSongsToQueueRequest.priority();
    boolean skipIneligibleSongs =
        Boolean.TRUE.equals(addMultipleSongsToQueueRequest.skipIneligibleSongs());
    Integer maxSongs = addMultipleSongsToQueueRequest.maxSongs();

    List<SongQueueEntryDto> queueEntries = new ArrayList<>();

    // Synchronized so each eligibility check sees the queue exactly as this batch left it.
    synchronized (this) {
      for (SongIdentifier songIdentifier : addMultipleSongsToQueueRequest.songIdentifiers()) {
        if (maxSongs != null && queueEntries.size() >= maxSongs) {
          break;
        }
        // License queue capacity: keep what fit and report the partial add.
        if (queueFullReason() != null) {
          log.info("addMultipleSongsToQueue: {} -- added {} of {} songs for {}", queueFullReason(),
              queueEntries.size(), addMultipleSongsToQueueRequest.songIdentifiers().size(),
              username);
          break;
        }
        Integer albumId = songIdentifier.getAlbumId();
        Integer songId = songIdentifier.getSongId();
        if (!skipIneligibleSongs) {
          queueEntries.add(addSongToQueue(username, albumId, songId, priority, false));
          continue;
        }
        try {
          String ineligibleReason = isSongEligibleForQueue(locationId, albumId, songId, priority);
          if (ineligibleReason == null) {
            queueEntries.add(addSongToQueue(username, albumId, songId, priority, false));
          } else {
            log.info("addMultipleSongsToQueue: skipping albumId={} songId={} for {}: {}",
                albumId, songId, username, ineligibleReason);
          }
        } catch (SongQueueServiceException | ResourceNotFoundException e) {
          log.info("addMultipleSongsToQueue: skipping albumId={} songId={} for {}: {}", albumId,
              songId, username, e.getMessage());
        }
      }

      // Persist once for the whole batch rather than once per song: storeAggregateRoot
      // rewrites the entire queue (file-system and JPA repositories both delete/rewrite
      // everything on every call), so persisting inside the loop made a large playlist/album
      // add O(n^2) in queue size while holding this monitor -- blocking every other
      // synchronized queue operation for the duration.
      if (!queueEntries.isEmpty()) {
        persistQueue();
      }
    }

    if (queueEntries.isEmpty()) {
      return queueEntries;
    }

    eventPublisher.publishEvent(new MultipleSongsAddedToQueueEvent(queueEntries));
    eventPublisher.publishEvent(new SongQueueChangedEvent(getQueuedSongs(locationId)));

    return queueEntries;
  }

  @Override
  public synchronized Integer flushQueue(Integer locationId) {
    if (!isOwnLocation(locationId)) {
      return requireGateway(locationId).sendCommand(locationId, "flushQueue", null, Integer.class);
    }
    Integer numSongsFlushed = songQueueRoot.flushQueue();
    persistQueue();

    // Top the queue back up to minimumNumberSongsToKeepInQueue — the same top-up
    // that dequeueNextSong()/removeSongDownFromQueue() perform — so a flush never
    // leaves the queue empty when background music is enabled.
    autoPopulateQueue();

    eventPublisher
        .publishEvent(new SongQueueChangedEvent(SongQueueMapper.toDto(songQueueRoot.getSongs())));
    return numSongsFlushed;
  }

  @Override
  public Integer randomizeQueue(Integer locationId) {
    if (!isOwnLocation(locationId)) {
      return requireGateway(locationId).sendCommand(locationId, "randomizeQueue", null,
          Integer.class);
    }
    Integer numSongsRandomized;
    List<SongQueueEntryDto> queuedSongs;
    synchronized (this) {
      numSongsRandomized = songQueueRoot.randomizeQueue();
      persistQueue();
      queuedSongs = SongQueueMapper.toDto(songQueueRoot.getSongs());
    }
    eventPublisher.publishEvent(new SongQueueChangedEvent(queuedSongs));
    return numSongsRandomized;
  }

  @Override
  public Integer moveSongUpInQueue(Integer locationId,
      ChangeSongQueueRequest changeSongQueueRequest) {
    if (!isOwnLocation(locationId)) {
      return requireGateway(locationId).sendCommand(locationId, "moveSongUpInQueue",
          changeSongQueueRequest, Integer.class);
    }
    int albumId = changeSongQueueRequest.albumId();
    int songId = changeSongQueueRequest.songId();

    Integer numSongsInQueue = -1;
    try {
      AlbumFolderEntity album = songLibraryRoot.getAlbumById(albumId);
      if (album != null) {
        SongFileEntity song = album.getChildSong(songId);
        if (song != null) {
          int preferredIndex = changeSongQueueRequest.queuePosition() != null
              ? changeSongQueueRequest.queuePosition()
              : -1;
          List<SongQueueEntryDto> queuedSongs = null;
          synchronized (this) {
            numSongsInQueue = songQueueRoot.moveSongUpInQueue(song, preferredIndex);
            if (numSongsInQueue.intValue() > 0) {
              persistQueue();
              queuedSongs = SongQueueMapper.toDto(songQueueRoot.getSongs());
            }
          }
          if (queuedSongs != null) {
            eventPublisher.publishEvent(new SongQueueChangedEvent(queuedSongs));
          }
        } else {
          throw new ResourceNotFoundException("Could not add move song up in queue, albumId: "
              + albumId + ", songId: " + songId + ", error: song does not exist!");
        }
      } else {
        throw new ResourceNotFoundException("Could not add move song up in queue, albumId: "
            + albumId + ", songId: " + songId + ", error: album does not exist!");
      }
      return numSongsInQueue;
    } catch (EntityDoesNotExistException e) {
      throw new ResourceNotFoundException("Could not add move song up in queue, albumId: " + albumId
          + ", songId: " + songId + ", error: " + e.getMessage(), e);
    }
  }

  @Override
  public Integer moveSongToTopOfQueue(Integer locationId,
      ChangeSongQueueRequest changeSongQueueRequest) {
    if (!isOwnLocation(locationId)) {
      return requireGateway(locationId).sendCommand(locationId, "moveSongToTopOfQueue",
          changeSongQueueRequest, Integer.class);
    }
    int albumId = changeSongQueueRequest.albumId();
    int songId = changeSongQueueRequest.songId();

    try {
      AlbumFolderEntity album = songLibraryRoot.getAlbumById(albumId);
      if (album == null) {
        throw new ResourceNotFoundException("Could not move song to top of queue, albumId: "
            + albumId + ", songId: " + songId + ", error: album does not exist!");
      }
      SongFileEntity song = album.getChildSong(songId);
      if (song == null) {
        throw new ResourceNotFoundException("Could not move song to top of queue, albumId: "
            + albumId + ", songId: " + songId + ", error: song does not exist!");
      }
      int preferredIndex = changeSongQueueRequest.queuePosition() != null
          ? changeSongQueueRequest.queuePosition()
          : -1;

      Integer numSongsInQueue;
      List<SongQueueEntryDto> queuedSongs = null;
      synchronized (this) {
        numSongsInQueue = songQueueRoot.moveSongToTopOfQueue(song, preferredIndex);
        if (numSongsInQueue.intValue() > 0) {
          persistQueue();
          queuedSongs = SongQueueMapper.toDto(songQueueRoot.getSongs());
        }
      }
      if (queuedSongs != null) {
        eventPublisher.publishEvent(new SongQueueChangedEvent(queuedSongs));
      }
      return numSongsInQueue;
    } catch (EntityDoesNotExistException e) {
      throw new ResourceNotFoundException("Could not move song to top of queue, albumId: "
          + albumId + ", songId: " + songId + ", error: " + e.getMessage(), e);
    }
  }

  @Override
  public Integer moveSongDownInQueue(Integer locationId,
      ChangeSongQueueRequest changeSongQueueRequest) {
    if (!isOwnLocation(locationId)) {
      return requireGateway(locationId).sendCommand(locationId, "moveSongDownInQueue",
          changeSongQueueRequest, Integer.class);
    }
    int albumId = changeSongQueueRequest.albumId();
    int songId = changeSongQueueRequest.songId();

    Integer numSongsInQueue = -1;
    try {
      AlbumFolderEntity album = songLibraryRoot.getAlbumById(albumId);
      if (album != null) {
        SongFileEntity song = album.getChildSong(songId);
        if (song != null) {
          int preferredIndex = changeSongQueueRequest.queuePosition() != null
              ? changeSongQueueRequest.queuePosition()
              : -1;
          List<SongQueueEntryDto> queuedSongs = null;
          synchronized (this) {
            numSongsInQueue = songQueueRoot.moveSongDownInQueue(song, preferredIndex);
            if (numSongsInQueue.intValue() > 0) {
              persistQueue();
              queuedSongs = SongQueueMapper.toDto(songQueueRoot.getSongs());
            }
          }
          if (queuedSongs != null) {
            eventPublisher.publishEvent(new SongQueueChangedEvent(queuedSongs));
          }
        } else {
          throw new ResourceNotFoundException("Could not add move song down in queue, albumId: "
              + albumId + ", songId: " + songId + ", error: song does not exist!");
        }
      } else {
        throw new ResourceNotFoundException("Could not add move song down in queue, albumId: "
            + albumId + ", songId: " + songId + ", error: album does not exist!");
      }
      return numSongsInQueue;
    } catch (EntityDoesNotExistException e) {
      throw new ResourceNotFoundException("Could not add move song down in queue, albumId: "
          + albumId + ", songId: " + songId + ", error: " + e.getMessage(), e);
    }
  }

  @Override
  public synchronized Integer removeSongDownFromQueue(Integer locationId,
      ChangeSongQueueRequest changeSongQueueRequest) {
    if (!isOwnLocation(locationId)) {
      return requireGateway(locationId).sendCommand(locationId, "removeSongDownFromQueue",
          changeSongQueueRequest, Integer.class);
    }
    int albumId = changeSongQueueRequest.albumId();
    int songId = changeSongQueueRequest.songId();

    Integer numSongsRemoved = 0;
    try {
      AlbumFolderEntity album = songLibraryRoot.getAlbumById(albumId);
      if (album != null) {
        SongFileEntity song = album.getChildSong(songId);
        if (song != null) {
          int preferredIndex = changeSongQueueRequest.queuePosition() != null
              ? changeSongQueueRequest.queuePosition()
              : -1;
          numSongsRemoved = songQueueRoot.removeSongFromQueue(song, preferredIndex);
          if (numSongsRemoved.intValue() > 0) {
            persistQueue();

            // Top the queue back up to minimumNumberSongsToKeepInQueue — the
            // same top-up that dequeueNextSong() performs — so a patron
            // manually removing songs never drains the queue below the minimum.
            autoPopulateQueue();

            eventPublisher.publishEvent(
                new SongQueueChangedEvent(SongQueueMapper.toDto(songQueueRoot.getSongs())));
          }
        } else {
          throw new ResourceNotFoundException("Could not remove song down in queue, albumId: "
              + albumId + ", songId: " + songId + ", error: song does not exist!");
        }
      } else {
        throw new ResourceNotFoundException("Could not remove song down in queue, albumId: "
            + albumId + ", songId: " + songId + ", error: album does not exist!");
      }
      return numSongsRemoved;
    } catch (EntityDoesNotExistException e) {
      throw new ResourceNotFoundException("Could not remove song down in queue, albumId: " + albumId
          + ", songId: " + songId + ", error: " + e.getMessage(), e);
    }
  }

  @Override
  public void lock() {
    isSongQueueLocked = true;
  }

  @Override
  public void unlock() {
    isSongQueueLocked = false;
  }

  @Override
  public boolean isLocked() {
    return isSongQueueLocked;
  }

  @Override
  public Integer saveQueueAsPlaylist(Integer locationId, String filename) {
    if (!isOwnLocation(locationId)) {
      return requireGateway(locationId).sendCommand(locationId, "saveQueueAsPlaylist", filename,
          Integer.class);
    }
    try {
      List<String> songPathnames = new ArrayList<>();
      for (SongQueueEntryEntity queueEntry : this.songQueueRoot.getSongs()) {
        SongFileEntity song = queueEntry.getSong();
        String songPathname = song.getNaturalIdentity();
        songPathnames.add(songPathname);
      }
      PlaylistManager.savePlayList(new File(filename), songPathnames);
      return Integer.valueOf(songPathnames.size());
    } catch (Exception e) {
      throw new SongQueueServiceException("Could not save queue as playlist: " + filename, e);
    }
  }

  @Override
  public Integer loadPlaylistIntoQueue(Integer locationId,
      LoadPlaylistIntoQueueRequest loadPlaylistIntoQueueRequest) {
    if (!isOwnLocation(locationId)) {
      return requireGateway(locationId).sendCommand(locationId, "loadPlaylistIntoQueue",
          loadPlaylistIntoQueueRequest, Integer.class);
    }
    String username = loadPlaylistIntoQueueRequest.username();
    String filename = loadPlaylistIntoQueueRequest.filename();

    List<String> lines;
    try {
      lines = PlaylistManager.loadPlayList(new File(filename));
    } catch (Exception e) {
      throw new SongQueueServiceException(
          "Could not load playlist into queue: username: " + username + ", filename: " + filename,
          e);
    }

    // Each line is resolved on its own: a line that matches no song is logged and skipped, so one
    // missing song never stops the rest of the playlist from loading.
    PlaylistSongResolver resolver = new PlaylistSongResolver(this.songLibraryRoot);
    Map<PlaylistSongResolver.MatchType, Integer> countsByMatchType =
        new EnumMap<>(PlaylistSongResolver.MatchType.class);
    Set<String> queuedSongKeys = new HashSet<>();
    List<SongIdentifier> songIdentifiers = new ArrayList<>();
    int unmatched = 0;
    int duplicates = 0;

    for (int i = 0; i < lines.size(); i++) {
      String line = lines.get(i);
      try {
        Optional<PlaylistSongResolver.Resolution> resolution = resolver.resolve(line);
        if (resolution.isEmpty()) {
          unmatched++;
          log.warn("Playlist {}: line {} matched no song in the library: {}", filename, i + 1,
              line);
          continue;
        }

        SongFileEntity song = resolution.get().song();
        countsByMatchType.merge(resolution.get().matchType(), 1, Integer::sum);
        if (resolution.get().matchType() == PlaylistSongResolver.MatchType.WORD_SEARCH) {
          log.debug("Playlist {}: line {} [{}] matched {}", filename, i + 1, line,
              song.getNaturalIdentity());
        }

        if (!queuedSongKeys.add(song.getAlbum().getId() + "__" + song.getId())) {
          duplicates++;
          log.info("Playlist {}: line {} repeats a song already in this playlist: {}", filename,
              i + 1, song.getNaturalIdentity());
          continue;
        }
        songIdentifiers.add(new SongIdentifier(locationId, song.getAlbum().getId(), song.getId()));

      } catch (Exception e) {
        unmatched++;
        log.warn("Playlist {}: line {} could not be resolved: {} ({})", filename, i + 1, line,
            e.toString());
      }
    }

    Integer priority = loadPlaylistIntoQueueRequest.priority() != null
        ? loadPlaylistIntoQueueRequest.priority()
        : Integer.valueOf(0);
    AddMultipleSongsToQueueRequest addMultipleSongsToQueueRequest =
        new AddMultipleSongsToQueueRequest(username, songIdentifiers, priority);
    addMultipleSongsToQueue(locationId, addMultipleSongsToQueueRequest);

    log.info(
        "Loaded {} songs from {} playlist lines in {} ({} by exact path, {} by relocated path, "
            + "{} by word search, {} duplicates, {} unmatched)",
        songIdentifiers.size(), lines.size(), filename,
        countsByMatchType.getOrDefault(PlaylistSongResolver.MatchType.EXACT_PATH, 0),
        countsByMatchType.getOrDefault(PlaylistSongResolver.MatchType.RELOCATED_PATH, 0),
        countsByMatchType.getOrDefault(PlaylistSongResolver.MatchType.WORD_SEARCH, 0), duplicates,
        unmatched);

    return Integer.valueOf(songIdentifiers.size());
  }

  @Override
  public Integer storeSongQueue() {
    // Called at shutdown (SongQueueScheduler): stop background saves and let a running one finish
    // before saving the final state here, while the repository is still available. Not
    // synchronized while waiting: the background save takes this monitor for its snapshot.
    storeExecutor.shutdown();
    try {
      if (!storeExecutor.awaitTermination(STORE_SHUTDOWN_WAIT_SECONDS, TimeUnit.SECONDS)) {
        log.warn("A background song queue save was still running after {} s",
            STORE_SHUTDOWN_WAIT_SECONDS);
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
    synchronized (this) {
      songQueueRepository.storeAggregateRoot(songQueueRoot);
      return Integer.valueOf(songQueueRoot.getSongs().size());
    }
  }

  /** Whether videos and karaoke may be queued; they may not while this is left unset. */
  public void setVideoKaraokeEnabled(BooleanSupplier videoKaraokeEnabled) {
    this.videoKaraokeEnabled = videoKaraokeEnabled;
  }

  /**
   * Sets where the license features come from (standalone and slave modes only). Left unset, as on
   * master and in plain unit tests, the queue has no license capacity.
   */
  public void setLicenseFeaturesSupplier(Supplier<LicenseFeatures> licenseFeaturesSupplier) {
    this.licenseFeaturesSupplier =
        licenseFeaturesSupplier != null ? licenseFeaturesSupplier : () -> LicenseFeatures.UNLIMITED;
  }

  /**
   * The reason a song cannot be queued because the queue is at the license capacity, or null when
   * there is room. Caller must hold {@code this}.
   */
  private String queueFullReason() {
    LicenseFeatures features = this.licenseFeaturesSupplier.get();
    Integer maxQueueSize = features != null ? features.maxQueueSize() : null;
    if (maxQueueSize != null && songQueueRoot.getSongs().size() >= maxQueueSize) {
      return String.format("the queue is full (the license allows at most %,d songs)",
          maxQueueSize);
    }
    return null;
  }

  private SongQueueEntryDto addSongToQueue(String username, Integer albumId, Integer songId,
      Integer priority) {
    return addSongToQueue(username, albumId, songId, priority, true);
  }

  private SongQueueEntryDto addSongToQueue(String username, Integer albumId, Integer songId,
      Integer priority, boolean persist) {
    return addSongToQueue(username, albumId, songId, priority, persist, null);
  }

  /**
   * @param persist whether to persist the queue immediately after adding this song. Batch callers
   *     (e.g. {@link #addMultipleSongsToQueue}) pass {@code false} and persist once after the
   *     whole batch instead, since {@code storeAggregateRoot} rewrites the entire queue.
   * @param singerName kept for karaoke songs only
   */
  private SongQueueEntryDto addSongToQueue(String username, Integer albumId, Integer songId,
      Integer priority, boolean persist, String singerName) {

    String queueFullReason = queueFullReason();
    if (queueFullReason != null) {
      throw new QueueFullException("The song cannot be queued: " + queueFullReason + ".");
    }

    try {
      AlbumFolderEntity album = songLibraryRoot.getAlbumById(albumId);
      if (album != null) {
        SongFileEntity song = album.getChildSong(songId);
        if (song != null) {
          SongQueueEntryEntity queueEntry = songQueueRoot.addSongToQueue(username, song, priority);
          if (song instanceof KaraokeVideoSongFileEntity) {
            queueEntry.setSingerName(AddSongToQueueRequest.cleanSingerName(singerName));
          }
          if (persist) {
            persistQueue();
          }
          return SongQueueMapper.toDto(queueEntry);
        }
      }
    } catch (EntityDoesNotExistException ednee) {
      throw new ResourceNotFoundException("Could not add song to queue, albumId: " + albumId
          + ", songId: " + songId + ", priority: " + priority, ednee);
    }
    throw new ResourceNotFoundException("Could not add song to queue, albumId: " + albumId
        + ", songId: " + songId + ", priority: " + priority);
  }

  @Override
  public Integer getOwnLocationId() {
    return songLibraryService.getOwnLocationId();
  }

  private record EligibilityCheckPayload(Integer albumId, Integer songId, Integer priority) {}

  @Override
  public SongQueueRootEntity loadAggregateRoot(String naturalIdentity)
      throws EntityDoesNotExistException {
    return this.songQueueRepository.loadAggregateRoot(naturalIdentity);
  }

  @Override
  public SongQueueRootEntity loadAggregateRoot(int persistentIdentity)
      throws EntityDoesNotExistException {
    return this.songQueueRepository.loadAggregateRoot(persistentIdentity);
  }

  @Override
  public void storeAggregateRoot(SongQueueRootEntity root) {
    this.songQueueRepository.storeAggregateRoot(root);
  }

  @Override
  public CommandResponse processCommand(CommandRequest commandRequest) {
    throw new SongLibraryServiceException("Not implemented yet!");
  }

  @Override
  public QueryResponse<QueryRequest, QueryResponseItem> processQuery(QueryRequest queryRequest) {
    throw new SongLibraryServiceException("Not implemented yet!");
  }

  @EventListener
  public void handleScanFileSystemForSongsEvent(ScanFileSystemForSongsEvent event) {

    log.info("""
        Received ScanFileSystemForSongsEvent:
        scanPath={}
        albumCount={}
        songCount={}
        """, event.scanPath(), event.albumCount(), event.songCount());

    // SongLibraryServiceImpl has already re-initialized RootFolderEntity in response
    // to this same event; grab the new shared instance rather than loading from disk again.
    RootFolderEntity newRoot =
        this.songLibraryService.getSongLibraryRoot(this.songLibraryService.getOwnLocationId());
    List<SongQueueEntryDto> queuedSongs;
    synchronized (this) {
      this.songLibraryRoot = newRoot;
      if (songQueueRoot.isQueueEmpty()) {
        return;
      }
      updateQueueAfterScan(newRoot);
      persistQueue();
      queuedSongs = SongQueueMapper.toDto(songQueueRoot.getSongs());
    }
    eventPublisher.publishEvent(new SongQueueChangedEvent(queuedSongs));
  }

  /**
   * A scan gives albums and songs new ids, so every entry is pointed at its song in the new library;
   * otherwise moving or removing it would look up the wrong song. Songs in a folder that is now
   * ignored leave the queue. Songs missing for any other reason stay, e.g. after a stopped scan.
   */
  private void updateQueueAfterScan(RootFolderEntity newRoot) {

    IgnoredFolders ignoredFolders = new IgnoredFolders(newRoot.getRootPath());
    int before = songQueueRoot.getSongs().size();
    songQueueRoot.getSongs().removeIf(entry -> {
      String songPath = entry.getSong().getNaturalIdentity();
      try {
        entry.setSong(newRoot.getSongByPath(songPath));
        return false;
      } catch (EntityDoesNotExistException e) {
        return ignoredFolders.contains(songPath);
      }
    });
    int removed = before - songQueueRoot.getSongs().size();
    if (removed > 0) {
      log.info("Removed {} queued songs that are in an ignored folder", removed);
    }
  }

  /**
   * Reloads the queue rules after the Settings screen saved a change to the {@code song-queue}
   * section (the properties bean already holds the new values). {@code reset-queue-at-startup}
   * only matters at startup, so it is not reloaded.
   */
  @EventListener
  @Override
  public void handleApplicationSettingsChangedEvent(ApplicationSettingsChangedEvent event) {

    if (!event.touchesSection("song-queue")) {
      return;
    }
    this.minimumNumberSongsToKeepInQueue = songQueueProperties.getMinimumNumberSongsToKeepInQueue();
    this.minimumMinutesBetweenSongPlays = songQueueProperties.getMinimumMinutesBetweenSongPlays();
    this.maximumConsecutiveSongPlaysByArtist =
        songQueueProperties.getMaximumConsecutiveSongPlaysByArtist();
    this.allowExplicitSongsAtAllTimes = songQueueProperties.isAllowExplicitSongsAtAllTimes();
    this.allowExplicitSongsBegin = songQueueProperties.getAllowExplicitSongsBegin();
    this.allowExplicitSongsEnd = songQueueProperties.getAllowExplicitSongsEnd();
    this.recentSongPlays.setWindow(Duration.ofMinutes(
        (long) this.minimumMinutesBetweenSongPlays * CREED_MINUTES_BETWEEN_PLAYS_MULTIPLIER));

    log.info("Song queue rules reloaded from settings: minimumNumberSongsToKeepInQueue={}, "
        + "minimumMinutesBetweenSongPlays={}, maximumConsecutiveSongPlaysByArtist={}, "
        + "allowExplicitSongsAtAllTimes={}, allowExplicitSongsBegin={}, allowExplicitSongsEnd={}",
        minimumNumberSongsToKeepInQueue, minimumMinutesBetweenSongPlays,
        maximumConsecutiveSongPlaysByArtist, allowExplicitSongsAtAllTimes, allowExplicitSongsBegin,
        allowExplicitSongsEnd);
  }
}
