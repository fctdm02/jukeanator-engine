package com.djt.jukeanator_engine.domain.location.client;

import java.lang.reflect.Type;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.event.EventListener;
import org.springframework.http.MediaType;
import org.springframework.messaging.converter.JacksonJsonMessageConverter;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaders;
import org.springframework.messaging.simp.stomp.StompSession;
import org.springframework.messaging.simp.stomp.StompSessionHandlerAdapter;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.messaging.WebSocketStompClient;
import com.djt.jukeanator_engine.config.AppProperties;
import com.djt.jukeanator_engine.config.settings.ApplicationSettingsChangedEvent;
import com.djt.jukeanator_engine.domain.common.exception.ResourceNotFoundException;
import com.djt.jukeanator_engine.domain.common.security.SystemPrincipal;
import com.djt.jukeanator_engine.domain.financialledger.dto.LocalMobileTransactionDto;
import com.djt.jukeanator_engine.domain.financialledger.dto.MasterSyncOutboxEntry;
import com.djt.jukeanator_engine.domain.financialledger.service.FinancialLedgerService;
import com.djt.jukeanator_engine.domain.location.controller.LocationController;
import com.djt.jukeanator_engine.domain.location.dto.CommandEnvelope;
import com.djt.jukeanator_engine.domain.location.dto.CommandReplyDto;
import com.djt.jukeanator_engine.domain.location.dto.LocationEventMessage;
import com.djt.jukeanator_engine.domain.location.dto.LocationInfoSyncDto;
import com.djt.jukeanator_engine.domain.location.dto.LocationPricingConfigDto;
import com.djt.jukeanator_engine.domain.user.config.AddFundsProperties;
import com.djt.jukeanator_engine.domain.location.event.OwnLocationInfoUpdatedEvent;
import com.djt.jukeanator_engine.domain.location.model.LocationEntity;
import com.djt.jukeanator_engine.domain.license.model.LicenseFeatures;
import com.djt.jukeanator_engine.domain.license.service.LicenseFeaturesLookup;
import com.djt.jukeanator_engine.domain.license.service.LicenseService;
import com.djt.jukeanator_engine.domain.location.service.LocationService;
import com.djt.jukeanator_engine.domain.songlibrary.service.SongLibraryService;
import com.djt.jukeanator_engine.domain.songplayer.event.AllSongsDonePlayingEvent;
import com.djt.jukeanator_engine.domain.songplayer.event.SongPlaybackPausedEvent;
import com.djt.jukeanator_engine.domain.songplayer.event.SongPlaybackStartedEvent;
import com.djt.jukeanator_engine.domain.songplayer.event.SongPlaybackStoppedEvent;
import com.djt.jukeanator_engine.domain.songplayer.service.SongPlayerService;
import com.djt.jukeanator_engine.domain.songqueue.dto.AddAlbumToQueueRequest;
import com.djt.jukeanator_engine.domain.songqueue.dto.AddMultipleSongsToQueueRequest;
import com.djt.jukeanator_engine.domain.songqueue.dto.AddSongToQueueRequest;
import com.djt.jukeanator_engine.domain.songqueue.dto.ChangeSongQueueRequest;
import com.djt.jukeanator_engine.domain.songqueue.dto.CheckSongsEligibilityRequest;
import com.djt.jukeanator_engine.domain.songqueue.dto.LoadPlaylistIntoQueueRequest;
import com.djt.jukeanator_engine.domain.songqueue.event.SongQueueChangedEvent;
import com.djt.jukeanator_engine.domain.songqueue.exception.SongNotEligibleException;
import com.djt.jukeanator_engine.domain.songqueue.service.SongQueueService;
import com.djt.jukeanator_engine.domain.user.dto.UserSongCreditUsageDto;
import com.djt.jukeanator_engine.domain.useractivity.model.PendingUserActivity;
import com.djt.jukeanator_engine.domain.useractivity.service.UserActivityService;
import com.djt.jukeanator_engine.web.event.LocationTopics;
import com.djt.jukeanator_engine.ui.config.JukeANatorUserInterfaceProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PreDestroy;

/**
 * Slave-only. Opens and maintains the outbound persistent connection to
 * {@code {master-instance-url}/ws-slave} — only the slave can dial out (no public IP), so this is
 * a STOMP <em>client</em> connecting to master's STOMP server. Executes commands master sends
 * against this slave's own real, local {@code SongQueueService}/{@code SongPlayerService} (the
 * exact same beans the JFC/Swing UI and local touchscreen already use), replies with the result,
 * and forwards this slave's own domain events upward for master to rebroadcast to web/mobile
 * clients.
 *
 * <p>
 * <strong>Must never block or degrade local operation.</strong> If the master is unreachable —
 * at startup, or at any later point — the slave's local UI, bill acceptor, queue, and player keep
 * working exactly as they do in standalone mode. Every network operation here is asynchronous and
 * failures are swallowed (logged, not thrown) for that reason.
 *
 * @author tmyers
 */
@Component
@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(name = "app.mode",
    havingValue = "slave")
public class SlaveConnectionManager {

  private static final Logger log = LoggerFactory.getLogger(SlaveConnectionManager.class);

  private static final long RECONNECT_CHECK_INTERVAL_SECONDS = 5;
  // The user-activity outbox is read oldest first, so records left over from before an id change
  // are within the first this-many.
  private static final int STALE_LOCATION_ID_SCAN_LIMIT = 1000;

  private final AppProperties appProperties;
  private final SongQueueService songQueueService;
  private final SongPlayerService songPlayerService;
  private final SongLibraryService songLibraryService;
  private final LocationService locationService;
  private final ObjectMapper objectMapper;
  private final JukeANatorUserInterfaceProperties userInterfaceProperties;
  private final AddFundsProperties addFundsProperties;
  private final FinancialLedgerService financialLedgerService;
  private final UserActivityService userActivityService;

  private final WebSocketStompClient stompClient;
  private final RestClient restClient;
  private final ScheduledExecutorService reconnectExecutor =
      Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "slave-connection-manager");
        t.setDaemon(true);
        return t;
      });

  // Blocking HTTP calls to master that start from the STOMP I/O thread (learning this slave's
  // location id after a connect, uploading the logo) run here instead, because that thread must
  // never block -- see the class javadoc.
  private final ExecutorService masterHttpExecutor = Executors.newSingleThreadExecutor(r -> {
    Thread t = new Thread(r, "slave-master-http-thread");
    t.setDaemon(true);
    return t;
  });

  private final AtomicReference<StompSession> currentSession = new AtomicReference<>();
  private final AtomicBoolean connecting = new AtomicBoolean(false);
  // See logConnectionProblem().
  private final AtomicBoolean connectionProblemLogged = new AtomicBoolean(false);
  private final AtomicBoolean webInterfaceRefusalLogged = new AtomicBoolean(false);
  private volatile Supplier<LicenseFeatures> licenseFeatures = () -> LicenseFeatures.UNLIMITED;

  public SlaveConnectionManager(AppProperties appProperties, SongQueueService songQueueService,
      SongPlayerService songPlayerService, SongLibraryService songLibraryService,
      LocationService locationService, ObjectMapper objectMapper,
      JukeANatorUserInterfaceProperties userInterfaceProperties,
      FinancialLedgerService financialLedgerService, UserActivityService userActivityService,
      AddFundsProperties addFundsProperties) {

    this.appProperties = appProperties;
    this.addFundsProperties = addFundsProperties;
    this.financialLedgerService = financialLedgerService;
    this.userActivityService = userActivityService;
    this.songQueueService = songQueueService;
    this.songPlayerService = songPlayerService;
    this.songLibraryService = songLibraryService;
    this.locationService = locationService;
    this.objectMapper = objectMapper;
    this.userInterfaceProperties = userInterfaceProperties;
    this.restClient = RestClient.builder().baseUrl(appProperties.getMasterInstanceUrl()).build();

    // Sends come from several threads (command replies, player events, heartbeats) -- see
    // SerializedSendWebSocketClient.
    this.stompClient = new WebSocketStompClient(new SerializedSendWebSocketClient());
    // Not MappingJackson2MessageConverter (deprecated since Spring 7, removed in a future
    // release) — its replacement, JacksonJsonMessageConverter, is Jackson 3.x-based
    // (tools.jackson.databind) and can't take this app's Jackson 2.x ObjectMapper. That's fine
    // here: this converter only handles the outer CommandEnvelope/CommandReplyDto/
    // LocationEventMessage envelope (plain fields + a generic Object payload), never anything
    // needing this app's specific Jackson 2 module config — the payload itself is decoded
    // separately via the app's own ObjectMapper in dispatch()/convert() below, regardless of
    // which Jackson generation produced the intermediate LinkedHashMap.
    this.stompClient.setMessageConverter(new JacksonJsonMessageConverter());
    // STOMP-level counterpart of the WebSocket text buffer raised in SerializedSendWebSocketClient
    // (Spring's default is 64 KB).
    this.stompClient
        .setInboundMessageSizeLimit(SerializedSendWebSocketClient.MAX_INBOUND_MESSAGE_SIZE_BYTES);

    // Required by WebSocketStompClient whenever STOMP heartbeats are enabled (see
    // connectHeaders.setHeartbeat below) — it schedules the heartbeat send/expect timers.
    org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler taskScheduler =
        new org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler();
    taskScheduler.setPoolSize(1);
    taskScheduler.setThreadNamePrefix("slave-connection-heartbeat-");
    taskScheduler.setDaemon(true);
    taskScheduler.initialize();
    this.stompClient.setTaskScheduler(taskScheduler);

    // First check after one interval rather than at once: the license service is injected after
    // construction and the startup license check needs a moment (see webInterfaceLicensed()).
    reconnectExecutor.scheduleWithFixedDelay(this::maintainConnection,
        RECONNECT_CHECK_INTERVAL_SECONDS, RECONNECT_CHECK_INTERVAL_SECONDS, TimeUnit.SECONDS);
  }

  @PreDestroy
  public void shutdown() {
    reconnectExecutor.shutdownNow();
    masterHttpExecutor.shutdownNow();
    StompSession session = currentSession.get();
    if (session != null && session.isConnected()) {
      session.disconnect();
    }
  }

  /**
   * Slave mode carries the Web/Mobile interface, so it needs a license that includes it
   * (Professional or Commercial). Read on every connection check, so a new license applies at once.
   */
  @org.springframework.beans.factory.annotation.Autowired
  public void setLicenseService(ObjectProvider<LicenseService> licenseService) {
    this.licenseFeatures = new LicenseFeaturesLookup(licenseService);
  }

  private boolean webInterfaceLicensed() {
    LicenseFeatures features = licenseFeatures.get();
    boolean licensed = features == null || features.webInterface();
    if (!licensed && webInterfaceRefusalLogged.compareAndSet(false, true)) {
      log.warn("Not connecting to master: the web interface (slave mode) requires a Professional "
          + "or Commercial license. The jukebox keeps working on its own.");
    } else if (licensed) {
      webInterfaceRefusalLogged.set(false);
    }
    return licensed;
  }

  private void maintainConnection() {

    StompSession session = currentSession.get();
    if (!webInterfaceLicensed()) {
      if (session != null && session.isConnected()) {
        session.disconnect();
      }
      return;
    }
    if (session != null && session.isConnected()) {
      return;
    }
    if (!connecting.compareAndSet(false, true)) {
      return;
    }

    try {
      String wsUrl = toWebSocketUrl(appProperties.getMasterInstanceUrl()) + "/ws-slave";
      StompHeaders connectHeaders = new StompHeaders();
      // Purely informational: master authenticates by location-api-key alone (see
      // StompLocationApiKeyChannelInterceptor) and hands back the authoritative id, since this
      // slave's own guess (its locally corrected metadata locationId, if known yet) may not match
      // the id an admin assigns by hand when provisioning it on master.
      Integer currentLocationId = currentLocationId();
      connectHeaders.set("location-id",
          String.valueOf(currentLocationId != null ? currentLocationId : appProperties.getLocationId()));
      connectHeaders.set("location-api-key", appProperties.getLocationApiKey());
      connectHeaders.setHeartbeat(new long[] {10_000, 10_000});

      stompClient
          .connectAsync(wsUrl, new WebSocketHttpHeaders(), connectHeaders,
              new SlaveStompSessionHandler())
          .whenComplete((session2, throwable) -> {
            connecting.set(false);
            if (throwable != null) {
              log.debug("Could not connect to master at {}: {}", wsUrl, throwable.getMessage());
            }
          });
    } catch (Exception e) {
      connecting.set(false);
      log.debug("Could not initiate connection to master", e);
    }
  }

  private Integer currentLocationId() {
    try {
      return songLibraryService.getOwnLocationId();
    } catch (Exception e) {
      return null;
    }
  }

  private static String toWebSocketUrl(String httpUrl) {
    if (httpUrl.startsWith("https://")) {
      return "wss://" + httpUrl.substring("https://".length());
    }
    if (httpUrl.startsWith("http://")) {
      return "ws://" + httpUrl.substring("http://".length());
    }
    return httpUrl;
  }

  @EventListener
  public void handleSongQueueChangedEvent(SongQueueChangedEvent event) {
    sendEvent(LocationTopics.QUEUE, event.queuedSongs());
  }

  @EventListener
  public void handlePlaybackStarted(SongPlaybackStartedEvent event) {
    sendEvent(LocationTopics.NOW_PLAYING, event.songQueueEntry().song());
    sendEvent(LocationTopics.PLAYBACK_STATUS, songPlayerService.getPlaybackStatus(songLibraryService.getOwnLocationId()));
  }

  @EventListener
  public void handlePlaybackPaused(SongPlaybackPausedEvent event) {
    sendEvent(LocationTopics.PLAYBACK_STATUS, songPlayerService.getPlaybackStatus(songLibraryService.getOwnLocationId()));
  }

  @EventListener
  public void handleSongPlaybackStoppedEvent(SongPlaybackStoppedEvent event) {
    sendEvent(LocationTopics.NOW_PLAYING, null);
    sendEvent(LocationTopics.PLAYBACK_STATUS, songPlayerService.getPlaybackStatus(songLibraryService.getOwnLocationId()));
  }

  @EventListener
  public void handleAllSongsDonePlayingEvent(AllSongsDonePlayingEvent event) {
    sendEvent(LocationTopics.NOW_PLAYING, null);
    sendEvent(LocationTopics.PLAYBACK_STATUS, songPlayerService.getPlaybackStatus(songLibraryService.getOwnLocationId()));
  }

  /**
   * Pushes this slave's own {@code user-interface.*} credit-config bundle to master so master can
   * price this location's Web/Mobile UI consistently with what this slave's JFC/Swing UI charges
   * — the slave's application.yml remains the single source of truth; master just caches this on
   * the corresponding {@code LocationEntity}. Also carries this location's own Add Funds credit
   * packages ({@code add-funds.packages}), which the Web/Mobile UI sells for this location only.
   * Sent on every (re)connect so config changes and
   * reconnect-after-downtime both stay in sync.
   */
  private void sendPricingConfig(StompSession session) {
    try {
      session.send("/location-pricing-config",
          new LocationPricingConfigDto(userInterfaceProperties.getPriorityCostMultiplier(),
              userInterfaceProperties.getCreditsPerDollar(),
              userInterfaceProperties.getFiveDollarBonusCredits(),
              userInterfaceProperties.getTenDollarBonusCredits(),
              userInterfaceProperties.getWebCostMultiplier(),
              userInterfaceProperties.isDisplayCurrencyForCost(),
              addFundsProperties.toCreditPackages()));
    } catch (Exception e) {
      log.debug("Could not send pricing config to master", e);
    }
  }

  /**
   * Pushes this slave's own location info (as set through the JFC/Swing "Location"
   * dialog) to master, which needs the coordinates and geo-fence flag to geo-fence this location's
   * Web/Mobile UI. Sent on every (re)connect and again whenever the info is edited.
   */
  private void sendLocationInfo(StompSession session) {
    try {
      Integer locationId = currentLocationId();
      LocationEntity location =
          locationId != null ? locationService.getLocationByIdNullIfNotExists(locationId) : null;
      if (location == null) {
        return;
      }
      session.send("/location-info", new LocationInfoSyncDto(location.getName(),
          location.getLatitude(), location.getLongitude(), location.getLogoName(),
          location.isGeoFenced()));
      uploadLocationLogo(locationId, location.getLogoName());
    } catch (Exception e) {
      log.debug("Could not send location info to master", e);
    }
  }

  /**
   * Pushes the logo file itself (not just its name) to master, so an operator-supplied logo
   * override under this slave's own {@code <dataDir>/images/} shows up on master's Web/Mobile UI
   * without being copied there by hand. Runs on {@link #masterHttpExecutor}, off the STOMP I/O
   * thread that calls {@link #sendLocationInfo} -- the blocking HTTP call here must never delay
   * the connect handshake or any other send on that thread.
   */
  private void uploadLocationLogo(Integer locationId, String logoName) {

    if (logoName == null || logoName.isBlank()) {
      return;
    }
    Path logoFile = Path.of(appProperties.getDataDir(), "images", logoName);
    if (!Files.isRegularFile(logoFile)) {
      return;
    }

    masterHttpExecutor.submit(() -> {
      try {
        byte[] imageBytes = Files.readAllBytes(logoFile);
        restClient.post()
            .uri("/api/locations/{locationId}/location-sync/logo", locationId)
            .header("location-id", String.valueOf(locationId))
            .header("location-api-key", appProperties.getLocationApiKey())
            .contentType(MediaType.APPLICATION_OCTET_STREAM)
            .body(imageBytes)
            .retrieve()
            .toBodilessEntity();
      } catch (Exception e) {
        log.debug("Could not sync location logo to master", e);
      }
    });
  }

  @EventListener
  public void handleOwnLocationInfoUpdatedEvent(OwnLocationInfoUpdatedEvent event) {

    StompSession session = currentSession.get();
    if (session != null && session.isConnected()) {
      sendLocationInfo(session);
    }
  }

  /** The {@code user-interface.*} settings carried by {@link #sendPricingConfig}. */
  private static final List<String> PRICING_SETTING_PATHS = List.of(
      "user-interface.priority-cost-multiplier", "user-interface.credits-per-dollar",
      "user-interface.five-dollar-bonus-credits", "user-interface.ten-dollar-bonus-credits",
      "user-interface.web-cost-multiplier", "user-interface.display-currency-for-cost");

  /**
   * Re-sends the pricing config when the Settings screen saved a pricing change, so master prices
   * this location's Web/Mobile UI with the new values right away instead of on the next reconnect.
   */
  @EventListener
  public void handleApplicationSettingsChangedEvent(ApplicationSettingsChangedEvent event) {

    if (PRICING_SETTING_PATHS.stream().noneMatch(event::has)) {
      return;
    }
    StompSession session = currentSession.get();
    if (session != null && session.isConnected()) {
      sendPricingConfig(session);
    }
  }

  private void sendEvent(String eventType, Object payload) {

    StompSession session = currentSession.get();
    if (session == null || !session.isConnected()) {
      return;
    }
    try {
      session.send("/location-events", new LocationEventMessage(eventType, payload));
    } catch (Exception e) {
      // A lost event leaves patrons' live queue / now-playing view stale until the next one.
      log.warn("Could not forward {} event to master", eventType, e);
    }
  }

  /** Handles the connected session: subscribes for commands, executes them locally, replies. */
  private class SlaveStompSessionHandler extends StompSessionHandlerAdapter {

    @Override
    public void afterConnected(StompSession session, StompHeaders connectedHeaders) {

      currentSession.set(session);
      session.subscribe("/user/queue/commands", new CommandFrameHandler());
      // Learning this slave's id from master is a blocking HTTP call, so it runs off this STOMP
      // I/O thread; the pricing config and location info are sent once the id is settled.
      masterHttpExecutor.submit(() -> completeConnection(session));
    }

    @Override
    public void handleTransportError(StompSession session, Throwable exception) {
      // INFO without a stack trace: a drop is routine (maintainConnection reconnects within one
      // check interval), but repeated drops must be visible in the normal log.
      log.info("Lost connection to master ({}), will reconnect", exception.getMessage());
      log.debug("Transport error on master connection", exception);
      currentSession.compareAndSet(session, null);
    }

    @Override
    public void handleException(StompSession session, StompCommand command, StompHeaders headers,
        byte[] payload, Throwable exception) {
      log.warn("Error handling STOMP frame from master: {}", command, exception);
    }
  }

  private class CommandFrameHandler implements org.springframework.messaging.simp.stomp.StompFrameHandler {

    @Override
    public Type getPayloadType(StompHeaders headers) {
      return CommandEnvelope.class;
    }

    @Override
    public void handleFrame(StompHeaders headers, Object payload) {

      CommandEnvelope envelope = (CommandEnvelope) payload;
      CommandReplyDto reply = executeCommand(envelope);
      StompSession session = currentSession.get();
      if (session != null && session.isConnected()) {
        session.send("/location-command-reply", reply);
      }
    }
  }

  /**
   * Finishes a new connection, on {@link #masterHttpExecutor}: asks master which location this
   * slave's {@code app.location-api-key} belongs to, re-keys this slave's own location if master's
   * id differs from the local one, and only then sends the pricing config and location info. This
   * is the "communicate back the actual locationId" step of provisioning: the row an admin inserts
   * on master can carry a different id than this slave's own local one.
   *
   * <p>If master rejects the key, the connection is closed, because master does not know which
   * location this session is, and the reconnect loop tries again.
   */
  private void completeConnection(StompSession session) {

    String masterUrl = appProperties.getMasterInstanceUrl();
    Integer masterLocationId;
    try {
      masterLocationId = restClient.get()
          .uri("/api/locations" + LocationController.LOCATION_ID_FOR_API_KEY_PATH)
          .header(LocationController.LOCATION_API_KEY_HEADER, appProperties.getLocationApiKey())
          .retrieve()
          .body(Integer.class);
    } catch (HttpClientErrorException.Unauthorized e) {
      logConnectionProblem("Connected to master at " + masterUrl + ", but master does not accept "
          + "this slave's app.location-api-key: no location row on master has its "
          + "api_key_lookup (the SHA-256 of the key) or api_key_hash. Disconnecting; will retry.",
          null);
      session.disconnect();
      return;
    } catch (Exception e) {
      logConnectionProblem("Connected to master at " + masterUrl + ", but could not learn this "
          + "slave's location id from it. Disconnecting; will retry.", e);
      session.disconnect();
      return;
    }
    if (masterLocationId == null) {
      session.disconnect();
      return;
    }
    connectionProblemLogged.set(false);

    runAsSystemIfUnauthenticated(() -> {
      Integer localLocationId = null;
      boolean locationIdChanged = false;
      try {
        localLocationId = songLibraryService.getOwnLocationId();
        if (!masterLocationId.equals(localLocationId)) {
          log.info("Master assigned locationId {} (was {} locally) — correcting local location record",
              masterLocationId, localLocationId);
          locationService.reconcileOwnLocationId(masterLocationId);
          // Re-key SongLibraryServiceImpl's own locationId->root cache under the corrected id --
          // it was populated under the old (pre-correction) id at startup.
          songLibraryService.reinitializeOwnLocation();
          locationIdChanged = true;
        }
      } catch (Exception e) {
        log.warn("Could not reconcile master's locationId {} with local location record",
            masterLocationId, e);
      }
      purgeDataFromBeforeProvisioning(masterLocationId, locationIdChanged, localLocationId);
      log.info("Connected to master at {} using location id [{}]", masterUrl, masterLocationId);
      sendPricingConfig(session);
      sendLocationInfo(session);
    });
  }

  /**
   * Purges the local financial ledger and empties the user-activity outbox when they hold data
   * recorded before this slave was provisioned: either master just assigned this slave a different
   * location id, or something queued for master still carries an id other than master's (left over
   * from an id change made outside reconcileOwnLocationId, e.g. a hand-edited locations JSON). A
   * slave is never switched from standalone to slave at a location that is already taking money,
   * so that data is testing, not revenue, and must never reach master's ledger. Everything else on
   * the slave (song library, statistics, queue, settings) is kept.
   */
  private void purgeDataFromBeforeProvisioning(Integer ownLocationId, boolean locationIdChanged,
      Integer previousLocationId) {

    try {
      Integer staleLocationId = locationIdChanged ? previousLocationId
          : findOutboxLocationIdOtherThan(ownLocationId);
      if (!locationIdChanged && staleLocationId == null) {
        return;
      }
      log.warn("Local financial ledger and user activity were recorded under locationId [{}], "
          + "before this slave was provisioned as locationId [{}]; purging them so they are never "
          + "sent to master", staleLocationId, ownLocationId);
      financialLedgerService.purgeLocalLedger();
      userActivityService.discardPendingMasterSync();
    } catch (Exception e) {
      log.warn("Could not purge local data recorded before this slave was provisioned", e);
    }
  }

  // The first id other than ownLocationId on the financial-ledger or user-activity outbox, or
  // null. Untagged (null) entries are attributed to the own location when pushed, so they are not
  // counted.
  private Integer findOutboxLocationIdOtherThan(Integer ownLocationId) {

    for (MasterSyncOutboxEntry entry : financialLedgerService.getPendingMasterSync()) {
      if (entry.locationId() != null && !entry.locationId().equals(ownLocationId)) {
        return entry.locationId();
      }
    }
    for (PendingUserActivity pending : userActivityService
        .getPendingMasterSync(STALE_LOCATION_ID_SCAN_LIMIT)) {
      Integer locationId = pending.record().locationId();
      if (locationId != null && !locationId.equals(ownLocationId)) {
        return locationId;
      }
    }
    return null;
  }

  // Warns once per run of failed connects (they repeat every reconnect interval), then logs the
  // repeats at debug, until a connect succeeds.
  private void logConnectionProblem(String message, Exception e) {
    if (connectionProblemLogged.compareAndSet(false, true)) {
      if (e != null) {
        log.warn(message, e);
      } else {
        log.warn(message);
      }
    } else {
      log.debug(message, e);
    }
  }

  // Background threads have no principal unless the Swing UI's global security context is in
  // effect, and ServiceSecurityAspect rejects service calls without one.
  private static void runAsSystemIfUnauthenticated(Runnable task) {
    if (SecurityContextHolder.getContext().getAuthentication() != null) {
      task.run();
      return;
    }
    SecurityContext ctx = SecurityContextHolder.createEmptyContext();
    ctx.setAuthentication(SystemPrincipal.SystemAuthenticationToken.INSTANCE);
    SecurityContextHolder.setContext(ctx);
    try {
      task.run();
    } finally {
      SecurityContextHolder.clearContext();
    }
  }

  private CommandReplyDto executeCommand(CommandEnvelope envelope) {

    // This runs on the STOMP client's own message-handling thread, which — like any other
    // non-HTTP-request thread in REST/remote mode — starts with an empty SecurityContextHolder.
    // ServiceSecurityAspect requires an authenticated principal for every service call, so this
    // needs the same SystemPrincipal treatment SongPlayerServiceImpl's queue-processing thread
    // already uses (see SecurityContextPropagatingRunnable).
    SecurityContext ctx = SecurityContextHolder.createEmptyContext();
    ctx.setAuthentication(SystemPrincipal.SystemAuthenticationToken.INSTANCE);
    SecurityContextHolder.setContext(ctx);
    try {
      Object result = dispatch(envelope.commandType(), envelope.payload());
      return new CommandReplyDto(envelope.correlationId(), true, result, null);
    } catch (SongNotEligibleException | ResourceNotFoundException e) {
      // A patron's routine refusal (see SlaveCommandGateway, which re-raises it on master).
      log.info("Command {} refused: {}", envelope.commandType(), e.getMessage());
      return new CommandReplyDto(envelope.correlationId(), false, null, e.getMessage(),
          e.getClass().getSimpleName());
    } catch (Exception e) {
      log.warn("Command {} failed locally", envelope.commandType(), e);
      return new CommandReplyDto(envelope.correlationId(), false, null, e.getMessage(),
          e.getClass().getSimpleName());
    } finally {
      SecurityContextHolder.clearContext();
    }
  }

  private Object dispatch(String commandType, Object payload) throws Exception {

    Integer ownLocationId = songLibraryService.getOwnLocationId();

    switch (commandType) {
      case "getHighestPriority":
        return songQueueService.getHighestPriority(ownLocationId);
      case "getQueuedSongs":
        return songQueueService.getQueuedSongs(ownLocationId);
      case "getQueueRules":
        return songQueueService.getQueueRules(ownLocationId);
      case "isSongEligibleForQueue": {
        EligibilityCheckPayload p = convert(payload, EligibilityCheckPayload.class);
        return songQueueService.isSongEligibleForQueue(ownLocationId, p.albumId(), p.songId(),
            p.priority());
      }
      case "checkSongsEligibility": {
        CheckSongsEligibilityRequest p = convert(payload, CheckSongsEligibilityRequest.class);
        return songQueueService.checkSongsEligibility(ownLocationId, p.songIdentifiers(),
            p.priority());
      }
      case "addSongToQueue":
        return songQueueService.addSongToQueue(ownLocationId,
            convert(payload, AddSongToQueueRequest.class));
      case "addAlbumToQueue":
        return songQueueService.addAlbumToQueue(ownLocationId,
            convert(payload, AddAlbumToQueueRequest.class));
      case "addMultipleSongsToQueue":
        return songQueueService.addMultipleSongsToQueue(ownLocationId,
            convert(payload, AddMultipleSongsToQueueRequest.class));
      case "flushQueue":
        return songQueueService.flushQueue(ownLocationId);
      case "randomizeQueue":
        return songQueueService.randomizeQueue(ownLocationId);
      case "moveSongUpInQueue":
        return songQueueService.moveSongUpInQueue(ownLocationId,
            convert(payload, ChangeSongQueueRequest.class));
      case "moveSongToTopOfQueue":
        return songQueueService.moveSongToTopOfQueue(ownLocationId,
            convert(payload, ChangeSongQueueRequest.class));
      case "moveSongDownInQueue":
        return songQueueService.moveSongDownInQueue(ownLocationId,
            convert(payload, ChangeSongQueueRequest.class));
      case "removeSongDownFromQueue":
        return songQueueService.removeSongDownFromQueue(ownLocationId,
            convert(payload, ChangeSongQueueRequest.class));
      case "saveQueueAsPlaylist":
        return songQueueService.saveQueueAsPlaylist(ownLocationId, convert(payload, String.class));
      case "loadPlaylistIntoQueue":
        return songQueueService.loadPlaylistIntoQueue(ownLocationId,
            convert(payload, LoadPlaylistIntoQueueRequest.class));
      case "getNowPlayingSong":
        return songPlayerService.getNowPlayingSong(ownLocationId);
      case "getPlaybackStatus":
        return songPlayerService.getPlaybackStatus(ownLocationId);
      case "playNextTrack":
        songPlayerService.playNextTrack(ownLocationId);
        return null;
      case "pause":
        songPlayerService.pause(ownLocationId);
        return null;
      case "stop":
        songPlayerService.stop(ownLocationId);
        return null;
      case "lockQueue":
        songPlayerService.lockQueue(ownLocationId);
        return null;
      case "unlockQueue":
        songPlayerService.unlockQueue(ownLocationId);
        return null;
      case "recordMobileCreditUsage":
        financialLedgerService.receiveMobileCreditUsage(
            convert(payload, UserSongCreditUsageDto.class));
        return null;
      case "recordMobileTransaction":
        financialLedgerService.receiveMobileTransaction(
            convert(payload, LocalMobileTransactionDto.class));
        return null;
      default:
        throw new IllegalArgumentException("Unknown commandType: " + commandType);
    }
  }

  /**
   * {@code ObjectMapper.convertValue(Object, Class)} does not reliably trigger Jackson's implicit
   * single-constructor binding for classes like {@code AddSongToQueueRequest} (no default
   * constructor, no {@code @JsonCreator}) the way deserializing from a raw JSON token stream does
   * — round-tripping through an actual JSON string reproduces the exact path Spring MVC's
   * {@code @RequestBody} binding already relies on elsewhere in this app.
   */
  private <T> T convert(Object payload, Class<T> targetClass) throws com.fasterxml.jackson.core.JsonProcessingException {
    return objectMapper.readValue(objectMapper.writeValueAsString(payload), targetClass);
  }

  private record EligibilityCheckPayload(Integer albumId, Integer songId, Integer priority) {}
}
