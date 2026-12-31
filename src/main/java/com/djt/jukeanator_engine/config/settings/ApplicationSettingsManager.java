package com.djt.jukeanator_engine.config.settings;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collection;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import com.djt.jukeanator_engine.config.AppProperties;
import com.djt.jukeanator_engine.config.ExternalConfigUpdater;
import com.djt.jukeanator_engine.config.settings.SettingDefinition.ApplyMode;
import com.djt.jukeanator_engine.config.settings.SettingDefinition.Control;
import com.djt.jukeanator_engine.domain.backgroundmusic.config.BackgroundMusicProperties;
import com.djt.jukeanator_engine.domain.songlibrary.config.SongLibraryProperties;
import com.djt.jukeanator_engine.domain.songplayer.config.SongPlayerProperties;
import com.djt.jukeanator_engine.domain.songqueue.config.SongQueueProperties;
import com.djt.jukeanator_engine.ui.config.JukeANatorUserInterfaceProperties;

/**
 * Reads and saves the settings the JFC/Swing Settings screen edits (see
 * {@link ApplicationSettingsCatalog}). Saving writes only the changed settings to the external
 * {@code application.yml}, updates the {@code @ConfigurationProperties} beans, and publishes an
 * {@link ApplicationSettingsChangedEvent} so the services re-apply what they can at runtime.
 *
 * <p>
 * Deliberately not a {@code domain..service.*Service}: it is only driven by the Swing Admin screen
 * (already authenticated), and the services it notifies declare their own
 * {@code @PublicServiceMethod} event handlers.
 */
@Component
public class ApplicationSettingsManager {

  private static final Logger log = LoggerFactory.getLogger(ApplicationSettingsManager.class);

  private record Binding(Supplier<Object> getter, Consumer<Object> setter) {
  }

  private final Environment environment;
  private final ApplicationEventPublisher eventPublisher;
  private final Map<String, Binding> bindings = new HashMap<>();

  /** Spring Boot setting a reverse proxy in front of Stream to Device needs. */
  private static final String FORWARD_HEADERS_STRATEGY = "server.forward-headers-strategy";
  private static final String FORWARD_HEADERS_STRATEGY_VALUE = "native";
  private static final String FORWARD_HEADERS_LABEL = "Stream to Device proxy headers";

  /**
   * The configured {@code server.port}: the running port until a new one is saved, which then
   * takes effect on the next restart.
   */
  private int serverPort;

  /** {@code server.forward-headers-strategy} was written during this run (it applies on restart). */
  private boolean forwardHeadersWritten;

  private static final String STREAM_TO_DEVICE = "song-player.enable-stream-to-device";

  /** {@code server.address} was opened during this run (it applies on restart). */
  private boolean serverAddressWritten;

  /** The firewall and address notes for a port; replaced in unit tests. */
  private Function<Integer, List<String>> networkNotes =
      StreamToDeviceNetworkAccess::notesForThisComputer;

  public ApplicationSettingsManager(Environment environment,
      ApplicationEventPublisher eventPublisher, SongLibraryProperties library,
      SongQueueProperties queue, BackgroundMusicProperties background, SongPlayerProperties player,
      JukeANatorUserInterfaceProperties ui, AppProperties app) {

    this.environment = environment;
    this.eventPublisher = eventPublisher;

    // ── song-library ──
    bind("song-library.requires-metadata", library::isRequiresMetadata,
        v -> library.setRequiresMetadata((Boolean) v));
    bind("song-library.disable-internet-search", library::isDisableInternetSearch,
        v -> library.setDisableInternetSearch((Boolean) v));
    bind("song-library.use-genre", library::isUseGenre, v -> library.setUseGenre((Boolean) v));
    bind("song-library.use-top-folder-for-genre", library::isUseTopFolderForGenre,
        v -> library.setUseTopFolderForGenre((Boolean) v));
    bind("song-library.discogs.consumer-key", () -> library.getDiscogs().getConsumerKey(),
        v -> library.getDiscogs().setConsumerKey((String) v));
    bind("song-library.discogs.consumer-secret", () -> library.getDiscogs().getConsumerSecret(),
        v -> library.getDiscogs().setConsumerSecret((String) v));
    bind(ApplicationSettingsCatalog.JWT_SECRET, () -> app.getJwt().getSecret(),
        v -> app.getJwt().setSecret((String) v));
    bind("song-library.accepted-song-file-extensions",
        () -> library.getAcceptedSongFileExtensions() == null ? List.of()
            : List.copyOf(library.getAcceptedSongFileExtensions()),
        v -> library.setAcceptedSongFileExtensions(new LinkedHashSet<>(toStringList(v))));
    bind(ApplicationSettingsCatalog.VIDEO_FILE_EXTENSIONS,
        () -> library.getAcceptedVideoFileExtensions() == null ? List.of()
            : List.copyOf(library.getAcceptedVideoFileExtensions()),
        v -> library.setAcceptedVideoFileExtensions(new LinkedHashSet<>(toStringList(v))));
    bind("song-library.search-result-page-size", library::getSearchResultPageSize,
        v -> library.setSearchResultPageSize((Integer) v));

    // ── song-queue ──
    bind("song-queue.reset-queue-at-startup", queue::isResetQueueAtStartup,
        v -> queue.setResetQueueAtStartup((Boolean) v));
    bind("song-queue.minimum-number-songs-to-keep-in-queue",
        queue::getMinimumNumberSongsToKeepInQueue,
        v -> queue.setMinimumNumberSongsToKeepInQueue((Integer) v));
    bind("song-queue.minimum-minutes-between-song-plays", queue::getMinimumMinutesBetweenSongPlays,
        v -> queue.setMinimumMinutesBetweenSongPlays((Integer) v));
    bind("song-queue.maximum-consecutive-song-plays-by-artist",
        queue::getMaximumConsecutiveSongPlaysByArtist,
        v -> queue.setMaximumConsecutiveSongPlaysByArtist((Integer) v));
    bind("song-queue.allow-explicit-songs-at-all-times", queue::isAllowExplicitSongsAtAllTimes,
        v -> queue.setAllowExplicitSongsAtAllTimes((Boolean) v));
    bind("song-queue.allow-explicit-songs-begin", queue::getAllowExplicitSongsBegin,
        v -> queue.setAllowExplicitSongsBegin((Integer) v));
    bind("song-queue.allow-explicit-songs-end", queue::getAllowExplicitSongsEnd,
        v -> queue.setAllowExplicitSongsEnd((Integer) v));

    // ── background-music ──
    bind("background-music.enable-background-music", background::isEnableBackgroundMusic,
        v -> background.setEnableBackgroundMusic((Boolean) v));
    bind("background-music.enable-smart-background-music-additions",
        background::isEnableSmartBackgroundMusicAdditions,
        v -> background.setEnableSmartBackgroundMusicAdditions((Boolean) v));
    bind("background-music.smart-background-music-additions-factor",
        background::getSmartBackgroundMusicAdditionsFactor,
        v -> background.setSmartBackgroundMusicAdditionsFactor((Integer) v));
    bind("background-music.smart-background-music-additions-begin",
        background::getSmartBackgroundMusicAdditionsBegin,
        v -> background.setSmartBackgroundMusicAdditionsBegin((Integer) v));
    bind("background-music.smart-background-music-additions-end",
        background::getSmartBackgroundMusicAdditionsEnd,
        v -> background.setSmartBackgroundMusicAdditionsEnd((Integer) v));
    bind("background-music.smart-background-music-min-plays",
        background::getSmartBackgroundMusicMinPlays,
        v -> background.setSmartBackgroundMusicMinPlays((Integer) v));
    bind("background-music.smart-background-music-favorite-albums-percentage",
        () -> BigDecimal.valueOf(background.getSmartBackgroundMusicFavoriteAlbumsPercentage()),
        v -> background.setSmartBackgroundMusicFavoriteAlbumsPercentage(
            ((BigDecimal) v).doubleValue()));
    bind("background-music.cycle-boundary-holdback", background::getCycleBoundaryHoldback,
        v -> background.setCycleBoundaryHoldback((Integer) v));

    // ── song-player ──
    bind("song-player.player-type", player::getPlayerType,
        v -> player.setPlayerType((String) v));
    bind("song-player.winamp-exe-path", player::getWinampExePath,
        v -> player.setWinampExePath((String) v));
    bind("song-player.winamp-ipc-timeout-ms", player::getWinampIpcTimeoutMs,
        v -> player.setWinampIpcTimeoutMs((Integer) v));
    bind("song-player.winamp-stall-seconds", player::getWinampStallSeconds,
        v -> player.setWinampStallSeconds((Integer) v));
    bind("song-player.player-volume", player::getPlayerVolume,
        v -> player.setPlayerVolume((Integer) v));
    bind("song-player.master-volume", player::getMasterVolume,
        v -> player.setMasterVolume((Integer) v));
    bind("song-player.enable-line-in-on-silence", player::isEnableLineInOnSilence,
        v -> player.setEnableLineInOnSilence((Boolean) v));
    bind("song-player.preferred-mixer-name", player::getPreferredMixerName,
        v -> player.setPreferredMixerName((String) v));
    bind("song-player.line-in-volume", player::getLineInVolume,
        v -> player.setLineInVolume((Integer) v));
    bind("song-player.equalizer-enabled", player::isEqualizerEnabled,
        v -> player.setEqualizerEnabled((Boolean) v));
    bind(ApplicationSettingsCatalog.EQUALIZER_BANDS,
        () -> equalizerValue(player.getEqualizerPreamp(), player.getEqualizerBands()),
        v -> applyEqualizerValue(v, player::setEqualizerPreamp, player::setEqualizerBands));
    bind("song-player.winamp-equalizer-enabled", player::isWinampEqualizerEnabled,
        v -> player.setWinampEqualizerEnabled((Boolean) v));
    bind(ApplicationSettingsCatalog.WINAMP_EQUALIZER_BANDS,
        () -> equalizerValue(player.getWinampEqualizerPreamp(), player.getWinampEqualizerBands()),
        v -> applyEqualizerValue(v, player::setWinampEqualizerPreamp,
            player::setWinampEqualizerBands));
    bind("song-player.volume-normalization-enabled", player::isVolumeNormalizationEnabled,
        v -> player.setVolumeNormalizationEnabled((Boolean) v));
    bind("song-player.enable-stream-to-device", player::isEnableStreamToDevice,
        v -> player.setEnableStreamToDevice((Boolean) v));
    bind("song-player.max-concurrent-streams", player::getMaxConcurrentStreams,
        v -> player.setMaxConcurrentStreams((Integer) v));

    // ── server ──
    serverPort = environment.getProperty(ApplicationSettingsCatalog.SERVER_PORT, Integer.class,
        ApplicationSettingsCatalog.DEFAULT_SERVER_PORT);
    bind(ApplicationSettingsCatalog.SERVER_PORT, () -> serverPort,
        v -> serverPort = (Integer) v);

    // ── user-interface ──
    bind("user-interface.always-on-top", ui::isAlwaysOnTop, v -> ui.setAlwaysOnTop((Boolean) v));
    bind("user-interface.enable-screen-saver", ui::isEnableScreenSaver,
        v -> ui.setEnableScreenSaver((Boolean) v));
    bind("user-interface.use-second-display-for-video", ui::isUseSecondDisplayForVideo,
        v -> ui.setUseSecondDisplayForVideo((Boolean) v));
    bind("user-interface.enable-hibernation", ui::isEnableHibernation,
        v -> ui.setEnableHibernation((Boolean) v));
    bind("user-interface.hibernate-begin", ui::getHibernateBegin,
        v -> ui.setHibernateBegin((Integer) v));
    bind("user-interface.hibernate-end", ui::getHibernateEnd,
        v -> ui.setHibernateEnd((Integer) v));
    bind("user-interface.increment-credits-key", ui::getIncrementCreditsKey,
        v -> ui.setIncrementCreditsKey((Character) v));
    bind("user-interface.increment-credits-credit-card-reader-key",
        ui::getIncrementCreditsCreditCardReaderKey,
        v -> ui.setIncrementCreditsCreditCardReaderKey((Character) v));
    bind("user-interface.enable-credit-card-processing", ui::isEnableCreditCardProcessing,
        v -> ui.setEnableCreditCardProcessing((Boolean) v));
    bind("user-interface.num-credits", ui::getNumCredits, v -> ui.setNumCredits((Integer) v));
    bind("user-interface.priority-cost-multiplier", ui::getPriorityCostMultiplier,
        v -> ui.setPriorityCostMultiplier((Integer) v));
    bind("user-interface.credits-per-dollar", ui::getCreditsPerDollar,
        v -> ui.setCreditsPerDollar((Integer) v));
    bind("user-interface.five-dollar-bonus-credits", ui::getFiveDollarBonusCredits,
        v -> ui.setFiveDollarBonusCredits((Integer) v));
    bind("user-interface.ten-dollar-bonus-credits", ui::getTenDollarBonusCredits,
        v -> ui.setTenDollarBonusCredits((Integer) v));
    bind("user-interface.web-cost-multiplier", ui::getWebCostMultiplier,
        v -> ui.setWebCostMultiplier((Integer) v));
    bind("user-interface.credit-card-cost-multiplier", ui::getCreditCardCostMultiplier,
        v -> ui.setCreditCardCostMultiplier((BigDecimal) v));
    bind("user-interface.display-currency-for-cost", ui::isDisplayCurrencyForCost,
        v -> ui.setDisplayCurrencyForCost((Boolean) v));
    bind("user-interface.enable-type-ahead-search", ui::isEnableTypeAheadSearch,
        v -> ui.setEnableTypeAheadSearch((Boolean) v));
    bind("user-interface.use-big-scrollbars", ui::isUseBigScrollbars,
        v -> ui.setUseBigScrollbars((Boolean) v));
    bind("user-interface.show-legacy-home-view", ui::isShowLegacyHomeView,
        v -> ui.setShowLegacyHomeView((Boolean) v));
    bind("user-interface.home-grid-override-enabled", ui::isHomeGridOverrideEnabled,
        v -> ui.setHomeGridOverrideEnabled((Boolean) v));
    bind("user-interface.home-grid-columns", ui::getHomeGridColumns,
        v -> ui.setHomeGridColumns((Integer) v));
    bind("user-interface.home-grid-rows", ui::getHomeGridRows,
        v -> ui.setHomeGridRows((Integer) v));
    bind("user-interface.genre-grid-override-enabled", ui::isGenreGridOverrideEnabled,
        v -> ui.setGenreGridOverrideEnabled((Boolean) v));
    bind("user-interface.genre-grid-columns", ui::getGenreGridColumns,
        v -> ui.setGenreGridColumns((Integer) v));
    bind("user-interface.genre-grid-rows", ui::getGenreGridRows,
        v -> ui.setGenreGridRows((Integer) v));
    bind("user-interface.legacy-grid-override-enabled", ui::isLegacyGridOverrideEnabled,
        v -> ui.setLegacyGridOverrideEnabled((Boolean) v));
    bind("user-interface.legacy-grid-columns", ui::getLegacyGridColumns,
        v -> ui.setLegacyGridColumns((Integer) v));
    bind("user-interface.legacy-grid-rows", ui::getLegacyGridRows,
        v -> ui.setLegacyGridRows((Integer) v));
    bind("user-interface.hide-mouse-pointer", ui::isHideMousePointer,
        v -> ui.setHideMousePointer((Boolean) v));
    bind("user-interface.touch-indicator", ui::isTouchIndicator,
        v -> ui.setTouchIndicator((Boolean) v));
    bind("user-interface.touch-indicator-diameter", ui::getTouchIndicatorDiameter,
        v -> ui.setTouchIndicatorDiameter((Integer) v));
    bind("user-interface.touch-indicator-center-opacity", ui::getTouchIndicatorCenterOpacity,
        v -> ui.setTouchIndicatorCenterOpacity((Integer) v));
    bind("user-interface.show-qr-code-banner", ui::isShowQrCodeBanner,
        v -> ui.setShowQrCodeBanner((Boolean) v));
    bind("user-interface.qr-code-banner-interval-seconds", ui::getQrCodeBannerIntervalSeconds,
        v -> ui.setQrCodeBannerIntervalSeconds((Integer) v));

    for (SettingDefinition definition : ApplicationSettingsCatalog.all()) {
      if (!bindings.containsKey(definition.path())) {
        throw new IllegalStateException("No binding for setting " + definition.path());
      }
    }
  }

  private void bind(String path, Supplier<Object> getter, Consumer<Object> setter) {
    bindings.put(path, new Binding(getter, setter));
  }

  /** {@code [preamp, band0, ..., band9]}, matching {@link SettingDefinition.Control#EQUALIZER}. */
  private static List<BigDecimal> equalizerValue(double preamp, List<Double> bands) {
    List<BigDecimal> value = new ArrayList<>();
    value.add(BigDecimal.valueOf(preamp));
    bands.forEach(band -> value.add(BigDecimal.valueOf(band)));
    return value;
  }

  /** Splits a saved {@code [preamp, band0, ..., band9]} value back onto the properties bean. */
  private static void applyEqualizerValue(Object value, Consumer<Double> preampSetter,
      Consumer<List<Double>> bandsSetter) {
    List<?> list = (List<?>) value;
    preampSetter.accept(((Number) list.get(0)).doubleValue());
    List<Double> bands = new ArrayList<>();
    for (int i = 1; i < list.size(); i++) {
      bands.add(((Number) list.get(i)).doubleValue());
    }
    bandsSetter.accept(bands);
  }

  /**
   * Splits each changed equalizer value into the two settings it is stored as: the bands under its
   * own path ({@code ...-bands}) and the preamp under {@code ...-preamp}.
   */
  private static void splitEqualizerValues(Map<String, Object> toPersist) {
    for (String path : List.copyOf(toPersist.keySet())) {
      if (ApplicationSettingsCatalog.get(path).control() == Control.EQUALIZER) {
        List<?> value = (List<?>) toPersist.get(path);
        toPersist.put(path.replaceFirst("-bands$", "-preamp"), value.get(0));
        toPersist.put(path, List.copyOf(value.subList(1, value.size())));
      }
    }
  }

  /**
   * The values the application is running with, by path, in the Java type of each setting's
   * {@link Control} (see {@link SettingDefinition.Control}).
   */
  public Map<String, Object> currentValues() {

    Map<String, Object> values = new LinkedHashMap<>();
    for (SettingDefinition definition : ApplicationSettingsCatalog.all()) {
      values.put(definition.path(), normalize(definition, bindings.get(definition.path()).getter()
          .get()));
    }
    return values;
  }

  /**
   * Validates and saves the changed settings: writes them to the external {@code application.yml},
   * updates the properties beans, and publishes an {@link ApplicationSettingsChangedEvent}.
   *
   * @param changed the changed settings by path (unchanged ones may be included; they are ignored)
   * @throws IllegalArgumentException with an operator-readable message if a value is invalid
   * @throws IllegalStateException with an operator-readable message if the file cannot be written
   */
  public SettingsSaveResult save(Map<String, Object> changed) {
    return save(changed, false);
  }

  /**
   * Same as {@link #save(Map)}, except that a failure to write the external {@code application.yml}
   * (including there being no external config file at all, as under {@code @SpringBootTest}) is
   * logged and tolerated rather than thrown: the change is still applied in memory and published,
   * so it takes effect for this run only. For changes the application makes on its own (e.g. the
   * library scan auto-disabling {@code song-library.use-genre}), where failing the caller's whole
   * operation over an optional, persisted side effect would be worse than not persisting it.
   *
   * @throws IllegalArgumentException with an operator-readable message if a value is invalid
   */
  public SettingsSaveResult saveOrApplyInMemory(Map<String, Object> changed) {
    return save(changed, true);
  }

  /** Unit tests only: notes that do not depend on this computer's network and operating system. */
  void setNetworkNotes(Function<Integer, List<String>> networkNotes) {
    this.networkNotes = networkNotes;
  }

  private SettingsSaveResult save(Map<String, Object> changed, boolean tolerateWriteFailure) {

    Map<String, Object> current = currentValues();
    Map<String, Object> diff = new LinkedHashMap<>();
    for (SettingDefinition definition : ApplicationSettingsCatalog.all()) {
      if (changed.containsKey(definition.path())) {
        Object value = normalize(definition, changed.get(definition.path()));
        if (!Objects.equals(value, current.get(definition.path()))) {
          diff.put(definition.path(), value);
        }
      }
    }
    if (diff.isEmpty()) {
      return new SettingsSaveResult(Map.of(), null);
    }

    Map<String, Object> merged = new LinkedHashMap<>(current);
    merged.putAll(diff);
    validate(merged, diff);

    // Stream to Device behind a reverse proxy (Caddy/Tailscale) needs the visitor's real address
    // from the forwarded headers, and the home network and the proxy need the jukebox to accept
    // connections at all: a loopback-only server.address (the Network Security step for a bar's
    // jukebox) refuses every other computer. Both are written alongside the settings (they are not
    // settings themselves) and never put back when Stream to Device is turned off.
    Map<String, Object> toPersist = new LinkedHashMap<>(diff);
    splitEqualizerValues(toPersist);
    boolean streamToDeviceOn = Boolean.TRUE.equals(merged.get(STREAM_TO_DEVICE));
    boolean addForwardHeaders = streamToDeviceOn
        && !FORWARD_HEADERS_STRATEGY_VALUE.equalsIgnoreCase(
            environment.getProperty(FORWARD_HEADERS_STRATEGY))
        && !forwardHeadersWritten;
    if (addForwardHeaders) {
      toPersist.put(FORWARD_HEADERS_STRATEGY, FORWARD_HEADERS_STRATEGY_VALUE);
    }
    boolean openServerAddress = streamToDeviceOn
        && StreamToDeviceNetworkAccess.isLoopbackOnly(
            environment.getProperty(StreamToDeviceNetworkAccess.SERVER_ADDRESS))
        && !serverAddressWritten;
    if (openServerAddress) {
      toPersist.put(StreamToDeviceNetworkAccess.SERVER_ADDRESS,
          StreamToDeviceNetworkAccess.ALL_ADDRESSES);
    }

    List<String> restartExtras = new ArrayList<>();
    if (addForwardHeaders) {
      restartExtras.add(FORWARD_HEADERS_LABEL);
    }
    if (openServerAddress) {
      restartExtras.add(StreamToDeviceNetworkAccess.SERVER_ADDRESS_LABEL);
    }
    // Turning Stream to Device on (or opening the address) is when the operator needs to hear
    // about the firewall, which the application cannot open itself.
    List<String> notes = Boolean.TRUE.equals(diff.get(STREAM_TO_DEVICE)) || openServerAddress
        ? networkNotes.apply((Integer) merged.get(ApplicationSettingsCatalog.SERVER_PORT))
        : List.of();

    Path configFile = ExternalConfigUpdater.resolveExternalConfigFile(environment);
    try {
      ExternalConfigUpdater.persistValues(configFile, toPersist);
      if (addForwardHeaders) {
        forwardHeadersWritten = true;
      }
      if (openServerAddress) {
        serverAddressWritten = true;
      }
    } catch (IOException e) {
      if (tolerateWriteFailure) {
        log.warn("Unable to save settings {} to {} ({}); applying them for this run only",
            diff.keySet(), configFile != null ? configFile : "the external application.yml",
            e.getMessage());
        return applyInMemory(diff, false, List.of(), notes);
      }
      log.error("Unable to save settings {} to {}", diff.keySet(), configFile, e);
      throw new IllegalStateException("The settings could not be saved to "
          + (configFile != null ? configFile : "the external application.yml") + ": "
          + e.getMessage(), e);
    }

    log.info("Settings saved to {}: {}", configFile, toPersist.keySet());
    return applyInMemory(diff, true, restartExtras, notes);
  }

  /**
   * Updates the properties beans and publishes the change; {@code diff} is already validated.
   *
   * @param restartExtras labels of what was written alongside the settings (e.g.
   *        {@code server.forward-headers-strategy}); each needs a restart
   * @param notes steps the operator must take outside the jukebox; see {@link SettingsSaveResult}
   */
  private SettingsSaveResult applyInMemory(Map<String, Object> diff, boolean persisted,
      List<String> restartExtras, List<String> notes) {

    diff.forEach((path, value) -> bindings.get(path).setter().accept(value));

    String applyWarning = persisted ? null
        : "The settings were applied, but could not be saved, so they will be lost on restart.";
    try {
      eventPublisher.publishEvent(new ApplicationSettingsChangedEvent(diff));
    } catch (RuntimeException e) {
      log.error("Applying the saved settings {} at runtime failed", diff.keySet(), e);
      applyWarning = "The settings were " + (persisted ? "saved" : "changed")
          + ", but some could not be applied right away ("
          + e.getMessage() + "). Restart JukeANator to use them.";
    }

    Map<ApplyMode, List<String>> labelsByMode = new EnumMap<>(ApplyMode.class);
    for (String path : diff.keySet()) {
      SettingDefinition definition = ApplicationSettingsCatalog.get(path);
      labelsByMode.computeIfAbsent(definition.applyMode(), mode -> new ArrayList<>())
          .add(definition.label());
    }
    if (!restartExtras.isEmpty()) {
      labelsByMode.computeIfAbsent(ApplyMode.RESTART, mode -> new ArrayList<>())
          .addAll(restartExtras);
    }
    return new SettingsSaveResult(labelsByMode, applyWarning, notes);
  }

  private static void validate(Map<String, Object> merged, Map<String, Object> diff) {

    if (Boolean.TRUE.equals(merged.get("background-music.enable-background-music"))
        && Boolean.TRUE.equals(merged.get("song-player.enable-line-in-on-silence"))) {
      throw new IllegalArgumentException("Background music and line-in on silence cannot both be"
          + " enabled. Turn one of them off.");
    }
    if (Objects.equals(merged.get("user-interface.increment-credits-key"),
        merged.get("user-interface.increment-credits-credit-card-reader-key"))) {
      throw new IllegalArgumentException(
          "The bill acceptor key and the card reader key must be different.");
    }

    for (Map.Entry<String, Object> entry : diff.entrySet()) {
      SettingDefinition definition = ApplicationSettingsCatalog.get(entry.getKey());
      Object value = entry.getValue();
      switch (definition.control()) {
        case INT, HOUR -> {
          int number = (Integer) value;
          if (number < definition.min().intValue() || number > definition.max().intValue()) {
            throw new IllegalArgumentException(definition.label() + " must be between "
                + definition.min() + " and " + definition.max() + ".");
          }
        }
        case DECIMAL -> {
          BigDecimal number = (BigDecimal) value;
          if (number.compareTo((BigDecimal) definition.min()) < 0
              || number.compareTo((BigDecimal) definition.max()) > 0) {
            throw new IllegalArgumentException(definition.label() + " must be between "
                + ((BigDecimal) definition.min()).stripTrailingZeros().toPlainString() + " and "
                + ((BigDecimal) definition.max()).stripTrailingZeros().toPlainString() + ".");
          }
        }
        case EXTENSIONS -> {
          if (((List<?>) value).isEmpty()) {
            throw new IllegalArgumentException(definition.label() + ": at least one is needed.");
          }
        }
        case EQUALIZER -> {
          @SuppressWarnings("unchecked")
          List<BigDecimal> bands = (List<BigDecimal>) value;
          if (bands.size() != 11) {
            throw new IllegalArgumentException(definition.label() + " must have a preamp plus 10"
                + " band values.");
          }
          for (BigDecimal band : bands) {
            if (band.compareTo((BigDecimal) definition.min()) < 0
                || band.compareTo((BigDecimal) definition.max()) > 0) {
              throw new IllegalArgumentException(definition.label() + " values must be between "
                  + ((BigDecimal) definition.min()).stripTrailingZeros().toPlainString() + " and "
                  + ((BigDecimal) definition.max()).stripTrailingZeros().toPlainString() + " dB.");
            }
          }
        }
        case TEXT -> {
          if (definition.path().equals("song-player.winamp-exe-path")
              || definition.path().equals("song-player.preferred-mixer-name")) {
            if (value == null || value.toString().isBlank()) {
              throw new IllegalArgumentException(definition.label() + " cannot be empty.");
            }
          }
        }
        case GENERATED_SECRET -> {
          // A short key would make JwtUtil (Keys.hmacShaKeyFor) refuse to start the application.
          String text = value == null ? "" : value.toString();
          if (!text.isEmpty()
              && text.length() < ApplicationSettingsCatalog.JWT_SECRET_MIN_LENGTH) {
            throw new IllegalArgumentException(definition.label() + " must be blank or at least "
                + ApplicationSettingsCatalog.JWT_SECRET_MIN_LENGTH
                + " characters. Press Generate to create one.");
          }
        }
        default -> {
          // BOOLEAN, CHOICE, CHAR, SECRET: any value the control offers is valid
        }
      }
    }
  }

  private static final SecureRandom SECURE_RANDOM = new SecureRandom();

  /**
   * A new random JWT signing secret: 48 random bytes, Base64-encoded (64 characters), the same as
   * the PowerShell/openssl commands in WindowsConfig.md and LinuxConfig.md produce.
   */
  public static String generateJwtSecret() {
    byte[] bytes = new byte[48];
    SECURE_RANDOM.nextBytes(bytes);
    return Base64.getEncoder().encodeToString(bytes);
  }

  /** Converts a value to the Java type of the setting's control. */
  private static Object normalize(SettingDefinition definition, Object value) {

    if (value == null) {
      return switch (definition.control()) {
        case TEXT, SECRET, GENERATED_SECRET -> "";
        case EXTENSIONS -> List.of();
        default -> null;
      };
    }
    return switch (definition.control()) {
      case BOOLEAN -> value instanceof Boolean b ? b : Boolean.valueOf(value.toString());
      case INT, HOUR -> value instanceof Number n ? Integer.valueOf(n.intValue())
          : Integer.valueOf(value.toString().trim());
      case DECIMAL -> canonicalDecimal(value instanceof BigDecimal d ? d
          : new BigDecimal(value.toString().trim()));
      case CHAR -> value instanceof Character c ? c : Character.valueOf(value.toString().charAt(0));
      case EXTENSIONS -> toStringList(value).stream().map(ApplicationSettingsManager::normalizeExtension)
          .filter(extension -> !extension.isEmpty()).distinct().toList();
      case EQUALIZER -> ((List<?>) value).stream()
          .map(v -> canonicalDecimal(v instanceof BigDecimal d ? d
              : new BigDecimal(v.toString().trim())))
          .toList();
      default -> value.toString();
    };
  }

  /** Without trailing zeros (so 2.0 equals 2), but never in exponent form (20, not 2E+1). */
  private static BigDecimal canonicalDecimal(BigDecimal value) {
    BigDecimal stripped = value.stripTrailingZeros();
    return stripped.scale() < 0 ? stripped.setScale(0) : stripped;
  }

  private static List<String> toStringList(Object value) {
    List<String> list = new ArrayList<>();
    if (value instanceof Collection<?> collection) {
      collection.forEach(item -> list.add(String.valueOf(item)));
    }
    return list;
  }

  /**
   * Lower case with a leading dot (e.g. {@code "MP3"} becomes {@code ".mp3"}), matching how the
   * song scanner compares extensions; blank becomes empty.
   */
  public static String normalizeExtension(String extension) {
    String trimmed = extension == null ? "" : extension.trim().toLowerCase();
    while (trimmed.startsWith(".")) {
      trimmed = trimmed.substring(1);
    }
    return trimmed.isEmpty() ? "" : "." + trimmed;
  }
}
