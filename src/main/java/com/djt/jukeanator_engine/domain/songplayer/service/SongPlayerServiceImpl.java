package com.djt.jukeanator_engine.domain.songplayer.service;

import static java.util.Objects.requireNonNull;
import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import com.djt.jukeanator_engine.domain.videokaraoke.VideoKaraokePlayback;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import com.djt.jukeanator_engine.config.ExternalConfigUpdater;
import com.djt.jukeanator_engine.config.settings.ApplicationSettingsCatalog;
import com.djt.jukeanator_engine.config.settings.ApplicationSettingsChangedEvent;
import com.djt.jukeanator_engine.domain.common.security.SecurityContextPropagatingRunnable;
import com.djt.jukeanator_engine.domain.common.security.SystemPrincipal;
import com.djt.jukeanator_engine.domain.common.utils.OperatingSystemDetector;
import com.djt.jukeanator_engine.domain.common.utils.OperatingSystemDetector.OSType;
import com.djt.jukeanator_engine.domain.songlibrary.dto.SongDto;
import com.djt.jukeanator_engine.domain.songplayer.audio.LineInService;
import com.djt.jukeanator_engine.domain.songplayer.audio.MasterVolumeService;
import com.djt.jukeanator_engine.domain.songplayer.config.EqualizerSettings;
import com.djt.jukeanator_engine.domain.songplayer.config.SongPlayerProperties;
import com.djt.jukeanator_engine.domain.songplayer.dto.SongPlaybackStatusDto;
import com.djt.jukeanator_engine.domain.songplayer.dto.SongPlayerStatus;
import com.djt.jukeanator_engine.domain.songplayer.event.AllSongsDonePlayingEvent;
import com.djt.jukeanator_engine.domain.songplayer.event.SongPlaybackFinishedEvent;
import com.djt.jukeanator_engine.domain.songplayer.event.SongPlaybackNextTrackRequestedEvent;
import com.djt.jukeanator_engine.domain.songplayer.event.SongPlaybackPausedEvent;
import com.djt.jukeanator_engine.domain.songplayer.event.SongPlaybackShutdownEvent;
import com.djt.jukeanator_engine.domain.songplayer.event.SongPlaybackStartedEvent;
import com.djt.jukeanator_engine.domain.songplayer.event.SongPlaybackStoppedEvent;
import com.djt.jukeanator_engine.domain.songplayer.exception.PlayerUnavailableException;
import com.djt.jukeanator_engine.domain.songplayer.service.utils.Player;
import com.djt.jukeanator_engine.domain.songplayer.service.utils.VideoVlcMediaPlayer;
import com.djt.jukeanator_engine.domain.songplayer.service.utils.VlcMediaPlayer;
import com.djt.jukeanator_engine.domain.songplayer.service.utils.WinampMediaPlayer;
import com.djt.jukeanator_engine.domain.songqueue.dto.SongQueueEntryDto;
import com.djt.jukeanator_engine.domain.songqueue.event.MultipleSongsAddedToQueueEvent;
import com.djt.jukeanator_engine.domain.songqueue.event.SongAddedToQueueEvent;
import com.djt.jukeanator_engine.domain.songqueue.service.SongQueueService;
import jakarta.annotation.PreDestroy;

/**
 * @author tmyers
 */
public class SongPlayerServiceImpl implements SongPlayerService {

  private static final Logger log = LoggerFactory.getLogger(SongPlayerServiceImpl.class);

  /**
   * ONE AND ONLY ONE queue-processing thread.
   */
  private final ExecutorService queueExecutor = Executors.newSingleThreadExecutor(r -> {
    Thread t = Thread.ofPlatform().name("song-queue-thread").unstarted(r);
    t.setPriority(Thread.MAX_PRIORITY);
    return t;
  });

  /**
   * Safety net for missed end-of-track detection: some {@link Player} implementations (notably
   * {@link WinampMediaPlayer}, which has no native "song finished" event and must poll for it)
   * can fail to notice a PLAYING → STOPPED transition and never invoke {@code onFinished}. This
   * periodically re-submits queue processing so a stalled queue self-heals within a few seconds
   * of the player actually stopping. {@link #processQueue()} is a no-op whenever a song is still
   * genuinely playing, so this is safe to run continuously alongside the event-driven triggers.
   */
  private final ScheduledExecutorService watchdogExecutor =
      Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = Thread.ofPlatform().name("song-queue-watchdog").unstarted(r);
        t.setDaemon(true);
        return t;
      });

  private static final long WATCHDOG_INTERVAL_SECONDS = 3L;

  private final String playerType;
  // Volatile: changeable from the Settings screen, see handleApplicationSettingsChangedEvent().
  private volatile int playerVolume;
  private volatile int masterVolume;

  // Re-read for its current equalizer-* values in handleApplicationSettingsChangedEvent(), since
  // ApplicationSettingsManager has already updated this same bean by the time the event fires.
  private final SongPlayerProperties songPlayerProperties;

  private final SongQueueService songQueueService;
  private final MasterVolumeService masterVolumeService;
  private final LineInService lineInService;
  private final ApplicationEventPublisher eventPublisher;

  /** Plays videos and karaoke; null where they are not supported. */
  private volatile VideoKaraokePlayback videoKaraokePlayback;

  private final Deque<SongQueueEntryDto> playbackHistory = new ArrayDeque<>();
  private final Player player;

  /**
   * Paths of songs that failed to play or broke playback (crashed, hung, or stalled the player)
   * during this run; they are skipped when dequeued. Written from player threads.
   */
  private final Set<String> badSongPaths = ConcurrentHashMap.newKeySet();

  /**
   * Everything below is confined to the queueExecutor thread, with the exception of
   * {@code queueLocked}, which is written from external callers (e.g. the hibernation timer on the
   * Swing EDT) and read on the queue executor thread, so it must be volatile.
   */
  private SongQueueEntryDto nowPlayingSong;
  private SongPlayerStatus songPlayerStatus;

  /**
   * A dequeued song that could not be started because the player was unavailable (e.g. Winamp
   * could not be relaunched). It is retried before anything else is dequeued, so a player outage
   * does not drain the queue.
   */
  private SongQueueEntryDto pendingRetrySong;
  private int pendingRetryAttempts;

  /**
   * When {@code true}, {@link #processQueue()} will not dequeue or start any new song. Set via
   * {@link #lockQueue()} / {@link #unlockQueue()}.
   */
  private volatile boolean queueLocked = false;

  /**
   * {@code false} until {@link #startPlayback()} is called; until then
   * {@link #submitQueueProcessing()} is a no-op, so no song is played.
   */
  private final AtomicBoolean playbackStarted = new AtomicBoolean(false);

  /**
   * @param externalConfigFile the external {@code application.yml} the app was started with (see
   *        {@link ExternalConfigUpdater#resolveExternalConfigFile}), updated if VLC fails to
   *        initialize on Windows and Winamp is used instead; may be {@code null}
   * @param deferPlaybackUntilUiReady if {@code true} (Swing UI enabled), no song is played until
   *        {@link #startPlayback()} is called once the UI has finished initializing; otherwise
   *        playback starts immediately
   */
  public SongPlayerServiceImpl(SongPlayerProperties songPlayerProperties,
      SongQueueService songQueueService, MasterVolumeService masterVolumeService,
      LineInService lineInService, ApplicationEventPublisher eventPublisher,
      Path externalConfigFile, boolean deferPlaybackUntilUiReady) {

    requireNonNull(songPlayerProperties, "songPlayerProperties cannot be null");
    requireNonNull(songQueueService, "songQueueService cannot be null");
    requireNonNull(masterVolumeService, "masterVolumeService cannot be null");
    requireNonNull(lineInService, "lineInService cannot be null");
    requireNonNull(eventPublisher, "eventPublisher cannot be null");

    this.playerVolume = songPlayerProperties.getPlayerVolume();
    this.masterVolume = songPlayerProperties.getMasterVolume();
    this.songPlayerProperties = songPlayerProperties;

    this.songQueueService = songQueueService;
    this.masterVolumeService = masterVolumeService;
    this.lineInService = lineInService;
    this.eventPublisher = eventPublisher;

    this.player = createPlayer(songPlayerProperties, externalConfigFile, deferPlaybackUntilUiReady);
    // Read back after createPlayer(), which may have switched it to "winamp".
    this.playerType = songPlayerProperties.getPlayerType();

    try {
      EqualizerSettings equalizer = songPlayerProperties.equalizerFor(this.playerType);
      this.player.setEqualizer(equalizer.enabled(), equalizer.preamp(), equalizer.bands());
    } catch (Exception e) {
      log.warn("Unable to apply the equalizer at startup", e);
    }
    try {
      this.player.setVolumeNormalization(songPlayerProperties.isVolumeNormalizationEnabled());
    } catch (Exception e) {
      log.warn("Unable to apply volume normalization at startup", e);
    }

    log.info("masterVolumeService : " + this.masterVolumeService);
    log.info("lineInService : " + this.lineInService);
    log.info("playerType : " + this.playerType);
    log.info("playerVolume : " + this.playerVolume);
    log.info("masterVolume : " + this.masterVolume);

    // Apply the configured operating-system master volume (song-player.master-volume) at startup;
    // the Settings screen re-applies it when changed (see handleApplicationSettingsChangedEvent).
    try {
      this.masterVolumeService.setMasterVolume(this.masterVolume);
    } catch (Exception e) {
      log.warn("Unable to set the master volume to {} at startup", this.masterVolume, e);
    }

    /*
     * Whenever playback finishes, queue processing is re-submitted onto the SAME single executor
     * thread.
     */
    this.player.setOnFinished(this::submitQueueProcessing);
    this.player.setOnPlaybackFailed(this::markSongBad);

    if (deferPlaybackUntilUiReady) {
      log.info("Song playback deferred until the UI has finished initializing");
    } else {
      startPlayback();
    }
  }

  /**
   * Remembers a song that broke playback so it is skipped for the rest of this run, instead of
   * being able to repeatedly crash or hang the player (e.g. a corrupt background music file).
   */
  private void markSongBad(String songPath) {

    if (songPath != null && badSongPaths.add(songPath)) {
      log.error("Song broke playback and will be skipped until the application restarts: {}",
          songPath);
    }
  }

  /**
   * Creates the configured {@link Player}. On Windows, if a VLC-based player cannot be initialized
   * (e.g. VLC is not installed) but winamp.exe can be found, falls back to
   * {@link WinampMediaPlayer} and persists {@code player-type: winamp} and the located
   * {@code winamp-exe-path} to the external config so subsequent startups use Winamp directly.
   *
   * <p>
   * Winamp is Windows-only, so on Linux {@code player-type: winamp} is switched to VLC and saved
   * (see {@link #switchWinampToVlcOffWindows}); if VLC itself then fails to load, that is a fatal
   * error -- see {@link #reportFatalVlcMissingAndExit}.
   */
  private Player createPlayer(SongPlayerProperties songPlayerProperties, Path externalConfigFile,
      boolean uiEnabled) {

    OSType osType = OperatingSystemDetector.getOperatingSystem();
    switchWinampToVlcOffWindows(songPlayerProperties, externalConfigFile, osType);
    String configuredPlayerType = songPlayerProperties.getPlayerType();
    if (configuredPlayerType.equals("winamp") && osType == OSType.WINDOWS) {

      String winampPath = songPlayerProperties.getWinampExePath();
      return new WinampMediaPlayer(winampPath, this.playerVolume,
          songPlayerProperties.getWinampIpcTimeoutMs(),
          songPlayerProperties.getWinampStallSeconds(), songPlayerProperties.winampEqualizer());
    }

    try {

      if (configuredPlayerType.equals("video-vlc")) {
        return new VideoVlcMediaPlayer(this.playerVolume);
      }
      return new VlcMediaPlayer(this.playerVolume);

    } catch (RuntimeException | LinkageError vlcError) {

      if (osType == OSType.LINUX) {
        reportFatalVlcMissingAndExit(vlcError, uiEnabled);
      }

      if (osType != OSType.WINDOWS) {
        throw vlcError;
      }
      File winampExe = WinampMediaPlayer.findWinampExe(songPlayerProperties.getWinampExePath());
      if (winampExe == null) {
        throw vlcError;
      }

      String winampPath = winampExe.getAbsolutePath();
      log.warn("Unable to initialize VLC (player-type: {}); falling back to Winamp at {}",
          configuredPlayerType, winampPath, vlcError);

      Player winampPlayer = new WinampMediaPlayer(winampPath, this.playerVolume,
          songPlayerProperties.getWinampIpcTimeoutMs(),
          songPlayerProperties.getWinampStallSeconds(), songPlayerProperties.winampEqualizer());

      songPlayerProperties.setPlayerType("winamp");
      songPlayerProperties.setWinampExePath(winampPath);
      ExternalConfigUpdater.persistWinampFallback(externalConfigFile, winampPath);

      return winampPlayer;
    }
  }

  /** Whether the running player can show videos and karaoke (player type {@code video-vlc}). */
  public boolean isVideoPlayer() {
    return this.player instanceof VideoVlcMediaPlayer;
  }

  /**
   * Winamp is Windows-only, so off Windows {@code player-type: winamp} (the bundled default) is
   * switched to {@code vlc}, in memory and in the external config. The Settings screen, which
   * reads the same properties, then shows VLC from the first start, and the file says what is
   * actually used. A file that cannot be written is logged; VLC is still used for this run.
   */
  static void switchWinampToVlcOffWindows(SongPlayerProperties songPlayerProperties,
      Path externalConfigFile, OSType osType) {

    if (osType == OSType.WINDOWS || !"winamp".equals(songPlayerProperties.getPlayerType())) {
      return;
    }
    log.info("player-type: winamp is Windows-only; switching to vlc on {}", osType);
    songPlayerProperties.setPlayerType("vlc");
    try {
      ExternalConfigUpdater.persistValues(externalConfigFile,
          Map.of("song-player.player-type", "vlc"));
    } catch (IOException e) {
      log.warn("Unable to save song-player.player-type: vlc to {}; VLC is used for this run",
          externalConfigFile != null ? externalConfigFile : "the external application.yml",
          e.getMessage());
    }
  }

  /**
   * VLC is the only player Linux supports (Winamp is Windows-only), so a Linux host that cannot
   * load VLC cannot play anything -- rather than limp along or crash with a raw stack trace, this
   * tells the operator what to do and exits. Shown as a dialog when the Swing UI is enabled
   * ({@code app.ui-enabled}); otherwise it is just logged, since there is no UI thread to show it
   * on.
   */
  private void reportFatalVlcMissingAndExit(Throwable vlcError, boolean uiEnabled) {

    String message = "VLC must be installed for JukeANator to play music on Linux.\n"
        + "Install VLC (e.g. \"sudo apt install vlc\") and restart JukeANator.";
    log.error(message, vlcError);

    if (uiEnabled) {
      try {
        SwingUtilities.invokeAndWait(() -> JOptionPane.showMessageDialog(null, message,
            "VLC Not Found", JOptionPane.ERROR_MESSAGE));
      } catch (Exception dialogError) {
        log.error("Unable to show the VLC-missing dialog", dialogError);
      }
    }
    System.exit(1);
  }

  @Override
  public void startPlayback() {

    if (!playbackStarted.compareAndSet(false, true)) {
      return;
    }
    log.info("Starting song playback");

    submitQueueProcessing();

    watchdogExecutor.scheduleAtFixedRate(this::submitQueueProcessing, WATCHDOG_INTERVAL_SECONDS,
        WATCHDOG_INTERVAL_SECONDS, TimeUnit.SECONDS);
  }

  public void setVideoKaraokePlayback(VideoKaraokePlayback videoKaraokePlayback) {
    this.videoKaraokePlayback = videoKaraokePlayback;
  }

  @Override
  public SongDto getNowPlayingSong(Integer locationId) {

    SongQueueEntryDto current = this.nowPlayingSong;
    if (current != null) {

      return current.song();
    }
    return null;
  }

  @Override
  public String getNowPlayingSongPath(Integer locationId) {

    SongQueueEntryDto current = this.nowPlayingSong;
    if (current == null || player.getStatus() == SongPlayerStatus.STOPPED) {
      return null;
    }
    return current.songPath();
  }

  @Override
  public String getNowPlayingSingerName(Integer locationId) {

    SongQueueEntryDto current = this.nowPlayingSong;
    return current != null ? current.singerName() : null;
  }

  @Override
  public SongPlaybackStatusDto getPlaybackStatus(Integer locationId) {

    Long elapsedSeconds = 0L;
    Long totalSeconds = 0L;
    songPlayerStatus = player.getStatus();

    if (songPlayerStatus != SongPlayerStatus.STOPPED) {

      elapsedSeconds = player.getElapsedSeconds();
      totalSeconds = player.getTotalLengthSeconds();
    }

    return new SongPlaybackStatusDto(songPlayerStatus, elapsedSeconds, totalSeconds);
  }

  @Override
  public void playNextTrack(Integer locationId) {

    songPlayerStatus = player.getStatus();
    if (songPlayerStatus != SongPlayerStatus.STOPPED) {

      player.stop();
    }

    eventPublisher.publishEvent(new SongPlaybackNextTrackRequestedEvent());

    submitQueueProcessing();
  }

  @Override
  public void pause(Integer locationId) {

    songPlayerStatus = player.getStatus();
    if (songPlayerStatus == SongPlayerStatus.PLAYING
        || songPlayerStatus == SongPlayerStatus.PAUSED) {

      player.pause();

      eventPublisher.publishEvent(new SongPlaybackPausedEvent(nowPlayingSong));
    }
  }

  @Override
  public void stop(Integer locationId) {

    songPlayerStatus = player.getStatus();
    if (songPlayerStatus == SongPlayerStatus.PLAYING
        || songPlayerStatus == SongPlayerStatus.PAUSED) {

      player.stop();
      songPlayerStatus = SongPlayerStatus.STOPPED;
      eventPublisher.publishEvent(new SongPlaybackStoppedEvent(nowPlayingSong));

      submitQueueProcessing();
    }
  }

  @Override
  public void lockQueue(Integer locationId) {

    queueLocked = true;
    log.info("Queue locked — no further songs will be dequeued until unlocked");

    // Stop whatever is currently playing so music does not continue
    // unattended while the lock is held.
    songPlayerStatus = player.getStatus();
    if (songPlayerStatus == SongPlayerStatus.PLAYING
        || songPlayerStatus == SongPlayerStatus.PAUSED) {

      player.stop();
      songPlayerStatus = SongPlayerStatus.STOPPED;
      eventPublisher.publishEvent(new SongPlaybackStoppedEvent(nowPlayingSong));
    }

    // Clear nowPlayingSong so that when unlockQueue() re-kicks processQueue(),
    // it does not mistake the hibernation-interrupted song for one that finished
    // naturally — which would push it into songPlayHistory and incorrectly trip
    // the "played in last N minutes" rule on the very next auto-populate cycle.
    nowPlayingSong = null;
  }

  @Override
  public void unlockQueue(Integer locationId) {

    queueLocked = false;
    log.info("Queue unlocked — resuming normal queue processing");

    // Re-kick queue processing so the next song starts automatically if the
    // queue is non-empty and nothing else is playing.
    submitQueueProcessing();
  }

  @PreDestroy
  public void shutdown() {

    log.info("Shutting down SongPlayerService");
    eventPublisher.publishEvent(new SongPlaybackShutdownEvent());
    watchdogExecutor.shutdownNow();
    queueExecutor.shutdownNow();
    player.stop();
    player.release();
  }

  @EventListener
  public void handleSongAddedToQueueEvent(SongAddedToQueueEvent event) {

    log.info("""
        Received SongAddedToQueueEvent:{}
        """, event.queueEntry());

    submitQueueProcessing();
  }

  @EventListener
  public void handleMultipleSongsAddedToQueueEvent(MultipleSongsAddedToQueueEvent event) {

    log.info("""
        Received MultipleSongsAddedToQueueEvent:{}
        """, event.queueEntries());

    submitQueueProcessing();
  }

  @EventListener
  @Override
  public void handleApplicationSettingsChangedEvent(ApplicationSettingsChangedEvent event) {

    if (event.has("song-player.player-volume")) {
      int volume = event.get("song-player.player-volume", Integer.class);
      this.playerVolume = volume;
      // On the queue thread, so it is serialized with the player commands issued there.
      queueExecutor.submit(() -> {
        try {
          player.setVolume(volume);
          log.info("Player volume set to {} from settings", volume);
        } catch (Exception e) {
          log.warn("Unable to set the player volume to {}", volume, e);
        }
      });
    }
    if (event.has("song-player.master-volume")) {
      int volume = event.get("song-player.master-volume", Integer.class);
      this.masterVolume = volume;
      try {
        masterVolumeService.setMasterVolume(volume);
        log.info("Master volume set to {} from settings", volume);
      } catch (Exception e) {
        log.warn("Unable to set the master volume to {}", volume, e);
      }
    }
    if (event.has("song-player.line-in-volume")) {
      int volume = event.get("song-player.line-in-volume", Integer.class);
      lineInService.setLineInVolume(volume);
      log.info("Line-in volume set to {} from settings", volume);
    }
    boolean winampRunning = "winamp".equals(playerType);
    if (event.has(winampRunning ? "song-player.winamp-equalizer-enabled"
        : "song-player.equalizer-enabled")
        || event.has(winampRunning ? ApplicationSettingsCatalog.WINAMP_EQUALIZER_BANDS
            : ApplicationSettingsCatalog.EQUALIZER_BANDS)) {
      // Both the enabled flag and the preamp/bands are needed together; re-read whichever of the
      // two did not change from the bean, which ApplicationSettingsManager already updated. Goes
      // by the running player: a player-type changed in the same save applies after a restart.
      EqualizerSettings equalizer = songPlayerProperties.equalizerFor(playerType);
      // On the queue thread, so it is serialized with the player commands issued there.
      queueExecutor.submit(() -> {
        try {
          player.setEqualizer(equalizer.enabled(), equalizer.preamp(), equalizer.bands());
          log.info("Equalizer {} from settings",
              equalizer.enabled() ? "updated: " + equalizer.bands() : "disabled");
        } catch (Exception e) {
          log.warn("Unable to apply the equalizer", e);
        }
      });
    }
    if (event.has("song-player.volume-normalization-enabled")) {
      boolean enabled = songPlayerProperties.isVolumeNormalizationEnabled();
      // On the queue thread, so it is serialized with the player commands issued there; only
      // affects the next song played (see Player#setVolumeNormalization).
      queueExecutor.submit(() -> {
        try {
          player.setVolumeNormalization(enabled);
          log.info("Volume normalization {} from settings", enabled ? "enabled" : "disabled");
        } catch (Exception e) {
          log.warn("Unable to apply volume normalization", e);
        }
      });
    }
  }

  /**
   * THE ONLY PLACE processQueue() IS EVER INVOKED.
   */
  private void submitQueueProcessing() {

    // Songs queued before startPlayback() stay in the queue; the first pass after it picks them up.
    if (!playbackStarted.get()) {
      return;
    }

    // Capture whatever authentication the calling thread currently holds.
    // If there is none (background callback, timer, etc.) fall back to the
    // internal SYSTEM principal so the security aspect is satisfied.
    Authentication callerAuth = SecurityContextHolder.getContext().getAuthentication();
    Authentication effectiveAuth = (callerAuth != null && callerAuth.isAuthenticated()) ? callerAuth
        : SystemPrincipal.SystemAuthenticationToken.INSTANCE;

    queueExecutor.submit(new SecurityContextPropagatingRunnable(() -> {
      try {
        processQueue();
      } catch (Exception e) {
        log.error("Queue processing failed", e);
      }
    }, effectiveAuth));
  }

  /**
   * Runs ONLY on the single queueExecutor thread.
   */
  private void processQueue() {

    try {

      /*
       * If something is already playing or paused, do nothing.
       */
      SongPlayerStatus previousSongPlayerStatus = songPlayerStatus;
      songPlayerStatus = player.getStatus();
      if (previousSongPlayerStatus != songPlayerStatus
          && songPlayerStatus == SongPlayerStatus.STOPPED) {
        eventPublisher.publishEvent(new AllSongsDonePlayingEvent());
      }
      if (songPlayerStatus != SongPlayerStatus.STOPPED) {
        return;
      }

      /*
       * If a previous song had been playing, move it into playback history and publish playback
       * finished event before advancing to the next song.
       */
      if (nowPlayingSong != null) {

        playbackHistory.push(nowPlayingSong);
        eventPublisher.publishEvent(new SongPlaybackFinishedEvent(nowPlayingSong));
      }

      /*
       * If the queue has been locked (e.g. during hibernation), do not dequeue or start any new
       * song. The player has already been stopped by lockQueue(), so we simply return and wait for
       * unlockQueue() to re-submit processing.
       */
      if (queueLocked) {
        log.debug("Queue is locked — skipping dequeue");
        return;
      }

      /*
       * Ask the queue service for the next song. The queue service owns: - queue mutation - queue
       * persistence - queue events
       */
      SongQueueEntryDto nextSong = pendingRetrySong;
      pendingRetrySong = null;
      if (nextSong == null) {
        nextSong = dequeueNextPlayableSong();
      }
      if (nextSong == null) {

        nowPlayingSong = null;
        log.debug("No songs remaining in queue");
        eventPublisher.publishEvent(new AllSongsDonePlayingEvent());
        return;
      }

      String songPath = nextSong.songPath();
      log.info("Playing song: {}", songPath);
      boolean started;
      try {
        started = isVideoOrKaraoke(nextSong)
            ? videoKaraokePlayback.play(player, songPath, nextSong.song())
            : player.playSongMedia(songPath);
      } catch (PlayerUnavailableException e) {

        // Not the song's fault: keep it and retry it on the next pass (the watchdog re-runs this
        // every few seconds). Logged sparingly, since an outage can last a long time.
        nowPlayingSong = null;
        pendingRetrySong = nextSong;
        pendingRetryAttempts++;
        if (pendingRetryAttempts == 1 || pendingRetryAttempts % 100 == 0) {
          log.error("Player unavailable (attempt {}); will retry {}", pendingRetryAttempts,
              songPath, e);
        }
        return;
      } catch (RuntimeException e) {

        log.error("Unable to play song; skipping it: {}", songPath, e);
        started = false;
      }
      pendingRetryAttempts = 0;

      if (!started) {
        // Leave nowPlayingSong null so the failed song is not recorded in playback history; the
        // watchdog moves on to the next song.
        markSongBad(songPath);
        nowPlayingSong = null;
        return;
      }

      nowPlayingSong = nextSong;
      eventPublisher.publishEvent(new SongPlaybackStartedEvent(nextSong));

    } catch (Exception e) {
      log.error("Queue processing failed", e);
    }
  }

  private static boolean isVideoOrKaraoke(SongQueueEntryDto entry) {
    return entry.song() != null && entry.song().mediaType().hasPicture();
  }

  /** False for a video or karaoke song left in the queue when the license or player changed. */
  private boolean isPlayable(SongQueueEntryDto entry) {
    VideoKaraokePlayback playback = videoKaraokePlayback;
    return !isVideoOrKaraoke(entry) || (playback != null && playback.isEnabled());
  }

  /**
   * Dequeues the next song, discarding any that previously broke playback during this run, and
   * videos and karaoke while they are not available.
   */
  private SongQueueEntryDto dequeueNextPlayableSong() {

    SongQueueEntryDto nextSong = songQueueService.dequeueNextSong();
    while (nextSong != null
        && (badSongPaths.contains(nextSong.songPath()) || !isPlayable(nextSong))) {
      log.warn("Skipping song that {}: {}", isPlayable(nextSong) ? "previously broke playback"
          : "needs player type video-vlc and a Professional license", nextSong.songPath());
      nextSong = songQueueService.dequeueNextSong();
    }
    return nextSong;
  }
}
