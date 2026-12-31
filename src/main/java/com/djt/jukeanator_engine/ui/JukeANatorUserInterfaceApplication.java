package com.djt.jukeanator_engine.ui;

import java.nio.file.Path;
import java.util.List;

import javax.swing.SwingUtilities;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import com.djt.jukeanator_engine.domain.license.model.LicenseStatus;
import com.djt.jukeanator_engine.domain.license.service.LicenseService;
import com.djt.jukeanator_engine.domain.videokaraoke.VideoKaraokePlayback;
import org.springframework.stereotype.Component;

import com.djt.jukeanator_engine.config.AppProperties;
import com.djt.jukeanator_engine.config.ExternalConfigInitializer;
import com.djt.jukeanator_engine.config.LegacyInstallMigrator;
import com.djt.jukeanator_engine.config.settings.ApplicationSettingsManager;
import com.djt.jukeanator_engine.domain.cdripper.service.CdRipperService;
import com.djt.jukeanator_engine.domain.email.config.EmailProperties;
import com.djt.jukeanator_engine.domain.financialledger.service.FinancialLedgerService;
import com.djt.jukeanator_engine.domain.location.service.LocationService;
import com.djt.jukeanator_engine.domain.songlibrary.dto.AlbumDto;
import com.djt.jukeanator_engine.domain.songlibrary.service.SongLibraryService;
import com.djt.jukeanator_engine.domain.songplayer.service.SongPlayerService;
import com.djt.jukeanator_engine.domain.songqueue.service.SongQueueService;
import com.djt.jukeanator_engine.domain.useractivity.service.UserActivityService;
import com.djt.jukeanator_engine.ui.components.JukeANatorFrame;
import com.djt.jukeanator_engine.ui.components.SubscriptionReminder;
import com.djt.jukeanator_engine.ui.config.JukeANatorUserInterfaceProperties;
import com.djt.jukeanator_engine.ui.event.JukeANatorEventListener;
import com.djt.jukeanator_engine.ui.security.SwingSecurityUtil;

@Component
@ConditionalOnProperty(name = "app.ui-enabled", havingValue = "true")
public class JukeANatorUserInterfaceApplication {

  private static final Logger log = LoggerFactory.getLogger(JukeANatorUserInterfaceApplication.class);

  private final JukeANatorUserInterfaceProperties jukeANatorUserInterfaceProperties;
  private final AppProperties appProperties;
  private final SongLibraryService songLibraryService;
  private final SongQueueService songQueueService;
  private final SongPlayerService songPlayerService;
  private final LocationService locationService;
  private final FinancialLedgerService financialLedgerService;
  private final UserActivityService userActivityService;
  private final JukeANatorEventListener jukeANatorEventListener;
  private final EmailProperties emailProperties;

  private JukeANatorFrame frame;
  private SubscriptionReminder subscriptionReminder;

  // Absent on instances without licensing (master never runs the UI); payment inputs then stay on.
  private LicenseService licenseService;

  @Autowired(required = false)
  public void setLicenseService(LicenseService licenseService) {
    this.licenseService = licenseService;
  }

  // Backs the Admin screen's Settings button and the first-run Settings screen.
  private ApplicationSettingsManager settingsManager;

  @Autowired(required = false)
  public void setSettingsManager(ApplicationSettingsManager settingsManager) {
    this.settingsManager = settingsManager;
  }

  // Backs the Admin screen's Rip CD button.
  private CdRipperService cdRipperService;

  @Autowired(required = false)
  public void setCdRipperService(CdRipperService cdRipperService) {
    this.cdRipperService = cdRipperService;
  }

  // Absent on master, which never runs the UI.
  private VideoKaraokePlayback videoKaraokePlayback;

  @Autowired(required = false)
  public void setVideoKaraokePlayback(VideoKaraokePlayback videoKaraokePlayback) {
    this.videoKaraokePlayback = videoKaraokePlayback;
  }

  public JukeANatorUserInterfaceApplication(
      JukeANatorUserInterfaceProperties jukeANatorUserInterfaceProperties,
      AppProperties appProperties,
      SongLibraryService songLibraryService,
      SongQueueService songQueueService,
      SongPlayerService songPlayerService,
      LocationService locationService,
      FinancialLedgerService financialLedgerService,
      UserActivityService userActivityService,
      JukeANatorEventListener jukeANatorEventListener,
      EmailProperties emailProperties) {

    this.jukeANatorUserInterfaceProperties = jukeANatorUserInterfaceProperties;
    this.appProperties = appProperties;
    this.songLibraryService = songLibraryService;
    this.songQueueService = songQueueService;
    this.songPlayerService = songPlayerService;
    this.locationService = locationService;
    this.financialLedgerService = financialLedgerService;
    this.userActivityService = userActivityService;
    this.jukeANatorEventListener = jukeANatorEventListener;
    this.emailProperties = emailProperties;
  }

  public void launch() {

    this.frame = new JukeANatorFrame(
        jukeANatorUserInterfaceProperties,
        songLibraryService,
        songQueueService,
        songPlayerService,
        locationService,
        financialLedgerService,
        userActivityService,
        appProperties.getDataDir(),
        emailProperties.getFinancialLedgerRecipients());

    this.frame.setLicenseService(licenseService);
    this.frame.setSettingsManager(settingsManager);
    this.frame.setCdRipperService(cdRipperService);
    this.frame.setVideoKaraokePlayback(videoKaraokePlayback);
    this.jukeANatorEventListener.setFrame(frame);
    this.jukeANatorEventListener.setSongLibraryService(songLibraryService);
    this.jukeANatorEventListener.setSongQueueService(songQueueService);
    this.jukeANatorEventListener.setSongPlayerService(songPlayerService);

    // Show the frame immediately with loading placeholders so the UI is responsive
    // at once. All service calls (which may hit the database) are dispatched to a
    // background thread and pushed back to the EDT only when they complete.
    this.frame.showFullscreen();
    this.frame.setVisible(true);

    // Raise the frame before promptForInitialLibraryScan(), whose modal dialog blocks this method.
    // The dialog raises itself when it opens, and bringToFront() is called again below once the
    // data load completes.
    this.frame.bringToFront();

    // Taken (and removed) on every start, so a legacy scan request is only ever acted on once.
    String legacyScanPath =
        LegacyInstallMigrator.takePendingScanPath(Path.of(appProperties.getDataDir()));

    // Not just isLibraryLoadFailedAtStartup(): a library that loads but has no music folder or no
    // albums (e.g. one persisted by an earlier run closed before its first scan) needs a scan too.
    if (Boolean.TRUE.equals(songLibraryService.isInitialLibraryScanNeeded())) {
      if (legacyScanPath != null) {
        log.info("No usable song library at startup — scanning the legacy install's "
            + "music folder {}", legacyScanPath);
        frame.startInitialLibraryScan(legacyScanPath);
      } else {
        log.info("No usable song library at startup — prompting for initial library scan");
        frame.promptForInitialLibraryScan();
      }
    }

    log.info("JukeANator UI launched: fetching library data in background");

    SwingSecurityUtil.runAsync(this::loadInitialData).exceptionally(t -> {
      // CompletableFuture would otherwise swallow this silently -- and with it the bringToFront()
      // calls below, leaving the UI possibly hidden behind the console with nothing in the log.
      log.error("JukeANator UI: initial data load failed", t);
      // Start playback anyway, so a failed data load does not leave the jukebox silent.
      SwingUtilities.invokeLater(() -> {
        songPlayerService.startPlayback();
        showStartupPrompts();
      });
      return null;
    });
  }

  /**
   * The license prompts, then (on the first run on this machine, i.e. the external
   * application.yml was just written) the Settings screen. Called on the EDT. The Settings hook is
   * registered first, as the prompt chain can end before showRegistrationIfNeeded() returns.
   */
  private void showStartupPrompts() {
    if (ExternalConfigInitializer.isFirstRun()) {
      log.info("First run: the Settings screen opens after the license prompts");
      frame.showSettingsCardAfterLicensePrompts();
    }
    showRegistrationIfNeeded();
    startSubscriptionReminder();
  }

  /** Recurring popups for an expiring, grace-period or expired subscription. */
  private void startSubscriptionReminder() {
    if (licenseService == null || subscriptionReminder != null) {
      return;
    }
    subscriptionReminder = new SubscriptionReminder(licenseService::getStatus,
        frame::showSubscriptionReminder, java.time.Clock.systemUTC());
    subscriptionReminder.start();
  }

  /**
   * Legacy RegistrationDialog: shown at startup when unlicensed, when the subscription needs
   * registration details, or when it has a renewal warning / has expired. Called on the EDT once
   * the initial data load has finished, so the full-screen frame is laid out and raised before the
   * card is shown. The card stays up until the operator clicks Try (or Later).
   */
  private void showRegistrationIfNeeded() {
    if (licenseService == null) {
      return;
    }
    // The license agreement comes first (first start, a new agreement version, or a commercial
    // license whose Commercial Use section was not yet acknowledged).
    frame.showLicenseAgreementIfNeeded(this::showRegistrationOrMissingDetails);
  }

  private void showRegistrationOrMissingDetails() {
    LicenseStatus status = licenseService.getStatus();
    if (status.registrationNeeded()
        || (status.licensedTier().isSubscription() && status.message() != null)) {
      log.info("License: {} -- showing the registration screen", status.describe());
      // Closing it goes on to ask for any missing customer / location name.
      frame.showRegistrationCard();
    } else {
      frame.showMissingLicenseDetails();
    }
  }

  private void loadInitialData() {

    // A first-time scan runs concurrently with this load. If it completes after the fetch below
    // starts, its ScanFileSystemForSongsEvent reload has already pushed the scanned library, and
    // this (pre-scan, empty) data must not be pushed after it -- frame.setAlbums() hops to the EDT
    // again, so it could otherwise land last and leave Home showing "No albums found."
    int scanReloadsBeforeFetch = jukeANatorEventListener.getScanReloadCount();

    Integer          locationId  = songLibraryService.getOwnLocationId();
    List<AlbumDto>   albums      = songLibraryService.getAlbums(locationId);
    int              artistCount = songLibraryService.getArtists(locationId).size();
    var              genres      = songLibraryService.getGenres(locationId);
    var              playing     = songPlayerService.getNowPlayingSong(locationId);
    var              queue       = songQueueService.getQueuedSongs(locationId);

    SwingUtilities.invokeLater(() -> {
      if (jukeANatorEventListener.getScanReloadCount() == scanReloadsBeforeFetch) {
        frame.setAlbums(albums, artistCount);
        frame.setGenres(genres);
        frame.applyGenreVisibility();
        frame.setNowPlaying(playing);
        frame.setQueue(queue);
      } else {
        log.info("JukeANator UI: a library scan reloaded the UI during the initial data load; "
            + "keeping the scanned data");
      }

      // HOT HERE replaces the startup HOME tab only when there are enough song statistics.
      frame.selectDefaultTab();

      // Grab native OS foreground and keyboard focus now that the UI is fully initialized
      // with real data, so the UI (or, on first use, the scan dialog) is not left behind the
      // command prompt or Winamp, and hardware inputs (e.g. the bill acceptor's 'a'
      // keystroke) work immediately without the operator having to click the screen first.
      frame.bringToFront();

      // Once more after a short delay, in case another window (e.g. Winamp, or the console
      // finishing its startup output) took the foreground after the data load completed.
      javax.swing.Timer reRaiseTimer = new javax.swing.Timer(3_000, e -> frame.bringToFront());
      reRaiseTimer.setRepeats(false);
      reRaiseTimer.start();

      log.info("JukeANator UI: data load complete");

      // Only now start playing songs, so the media player (e.g. Winamp) is not competing with UI
      // startup for CPU on underpowered machines, where it could stop responding to IPC.
      songPlayerService.startPlayback();

      showStartupPrompts();
    });
  }
}