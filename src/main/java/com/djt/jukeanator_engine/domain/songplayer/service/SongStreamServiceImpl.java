package com.djt.jukeanator_engine.domain.songplayer.service;

import static java.util.Objects.requireNonNull;
import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.function.Predicate;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import com.djt.jukeanator_engine.config.AppProperties;
import com.djt.jukeanator_engine.domain.common.security.JwtUtil;
import com.djt.jukeanator_engine.domain.common.utils.LocalAddresses;
import com.djt.jukeanator_engine.domain.license.legacy.LicenseTier;
import com.djt.jukeanator_engine.domain.license.model.LicenseFeatures;
import com.djt.jukeanator_engine.domain.license.model.LicenseStatus;
import com.djt.jukeanator_engine.domain.license.service.LicenseService;
import com.djt.jukeanator_engine.domain.songlibrary.dto.SongDto;
import com.djt.jukeanator_engine.domain.songplayer.dto.ServerInfoDto;
import com.djt.jukeanator_engine.domain.songplayer.dto.SongPlaybackStatusDto;
import com.djt.jukeanator_engine.domain.songplayer.dto.SongPlayerStatus;
import com.djt.jukeanator_engine.domain.songplayer.dto.StreamStatusDto;
import com.djt.jukeanator_engine.domain.songplayer.exception.StreamToDeviceDeniedException;

/**
 * See {@link SongStreamService}. The license is read on every call, so installing or losing a
 * Professional license applies at once.
 *
 * @author tmyers
 */
public class SongStreamServiceImpl implements SongStreamService {

  private static final Logger log = LoggerFactory.getLogger(SongStreamServiceImpl.class);

  static final String NOT_AVAILABLE_MESSAGE =
      "Stream to Device requires a JukeANator Professional license.";
  static final String SAME_MACHINE_MESSAGE =
      "Stream to Device is not available on the jukebox computer itself.";
  static final String INVALID_TOKEN_MESSAGE = "The stream token is not valid. Turn Stream to "
      + "Device off and on again.";

  private final SongPlayerService songPlayerService;
  private final AppProperties appProperties;
  private final ObjectProvider<LicenseService> licenseServiceProvider;
  private final JwtUtil jwtUtil;
  private final Predicate<String> isThisMachine;

  public SongStreamServiceImpl(SongPlayerService songPlayerService, AppProperties appProperties,
      ObjectProvider<LicenseService> licenseServiceProvider, JwtUtil jwtUtil) {
    this(songPlayerService, appProperties, licenseServiceProvider, jwtUtil,
        LocalAddresses::isThisMachine);
  }

  /** @param isThisMachine replaces {@link LocalAddresses#isThisMachine} in tests */
  SongStreamServiceImpl(SongPlayerService songPlayerService, AppProperties appProperties,
      ObjectProvider<LicenseService> licenseServiceProvider, JwtUtil jwtUtil,
      Predicate<String> isThisMachine) {
    this.songPlayerService = requireNonNull(songPlayerService, "songPlayerService cannot be null");
    this.appProperties = requireNonNull(appProperties, "appProperties cannot be null");
    this.licenseServiceProvider =
        requireNonNull(licenseServiceProvider, "licenseServiceProvider cannot be null");
    this.jwtUtil = requireNonNull(jwtUtil, "jwtUtil cannot be null");
    this.isThisMachine = requireNonNull(isThisMachine, "isThisMachine cannot be null");
  }

  @Override
  public ServerInfoDto getServerInfo(String remoteAddr) {
    LicenseStatus status = licenseStatus();
    LicenseTier tier = status != null ? status.effectiveTier() : null;
    boolean master = appProperties.isMaster();
    return new ServerInfoDto(
        appProperties.getMode(),
        master ? null : LicenseFeatures.marketingName(tier),
        master || LicenseFeatures.forTier(tier).webInterface(),
        isStreamToDeviceAvailable(),
        isThisMachine.test(remoteAddr));
  }

  @Override
  public boolean isStreamToDeviceAvailable() {
    if (appProperties.isMaster()) {
      return false;
    }
    LicenseStatus status = licenseStatus();
    return status != null && status.effectiveTier() == LicenseTier.NC;
  }

  @Override
  public String createStreamToken(Integer locationId, String remoteAddr) {
    requireAllowed(remoteAddr);
    Authentication auth = SecurityContextHolder.getContext().getAuthentication();
    if (auth == null || auth.getName() == null) {
      throw new StreamToDeviceDeniedException("Sign in to use Stream to Device.");
    }
    return jwtUtil.generateStreamToken(auth.getName(), locationId);
  }

  @Override
  public File getNowPlayingFile(Integer locationId, String streamToken, String remoteAddr) {
    requireAllowed(remoteAddr);
    if (jwtUtil.extractStreamTokenEmail(streamToken, locationId) == null) {
      throw new StreamToDeviceDeniedException(INVALID_TOKEN_MESSAGE);
    }
    String path = songPlayerService.getNowPlayingSongPath(locationId);
    if (path == null || path.isBlank()) {
      return null;
    }
    File file = new File(path);
    return file.isFile() && file.canRead() ? file : null;
  }

  /** A token expiring within this time gets a fresh one in {@link #getStreamStatus}. */
  static final long TOKEN_RENEWAL_WINDOW_MS = 60L * 60 * 1000;
  /** {@link #TOKEN_RENEWAL_WINDOW_MS}; tests widen it to force a renewal. */
  long tokenRenewalWindowMs = TOKEN_RENEWAL_WINDOW_MS;

  @Override
  public StreamStatusDto getStreamStatus(Integer locationId, String streamToken,
      String remoteAddr) {
    requireAllowed(remoteAddr);
    String email = jwtUtil.extractStreamTokenEmail(streamToken, locationId);
    Date expiresAt = jwtUtil.extractStreamTokenExpiration(streamToken, locationId);
    if (email == null || expiresAt == null) {
      throw new StreamToDeviceDeniedException(INVALID_TOKEN_MESSAGE);
    }

    String newToken = null;
    Long newTokenExpiresInSeconds = null;
    if (expiresAt.getTime() - System.currentTimeMillis() < tokenRenewalWindowMs) {
      newToken = jwtUtil.generateStreamToken(email, locationId);
      newTokenExpiresInSeconds = JwtUtil.STREAM_TOKEN_EXPIRATION_MS / 1000;
    }

    SongPlaybackStatusDto playback = songPlayerService.getPlaybackStatus(locationId);
    SongPlayerStatus status = playback != null && playback.status() != null
        ? playback.status() : SongPlayerStatus.STOPPED;
    SongDto song = status == SongPlayerStatus.STOPPED ? null
        : songPlayerService.getNowPlayingSong(locationId);
    if (song == null) {
      return new StreamStatusDto(SongPlayerStatus.STOPPED, null, null, null, null, null, null,
          null, newToken, newTokenExpiresInSeconds);
    }
    return new StreamStatusDto(status, playback.elapsedSeconds(), playback.totalSeconds(),
        song.albumId() + "_" + song.songId(), song.songName(), song.artistName(),
        song.albumName(), song.albumId(), newToken, newTokenExpiresInSeconds);
  }

  /** Larger logs are cut to their last this many characters. */
  static final int MAX_STREAM_LOG_CHARS = 20_000;
  /** Older stream log files are deleted beyond this many. */
  static final int MAX_STREAM_LOG_FILES = 20;
  private static final DateTimeFormatter STREAM_LOG_FILE_TIME =
      DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS");

  @Override
  public String saveStreamLog(String logText, String userAgent, String remoteAddr) {
    if (!isStreamToDeviceAvailable()) {
      throw new StreamToDeviceDeniedException(NOT_AVAILABLE_MESSAGE);
    }
    Authentication auth = SecurityContextHolder.getContext().getAuthentication();
    String user = auth != null ? auth.getName() : "unknown";
    String text = logText == null ? "" : logText;
    if (text.length() > MAX_STREAM_LOG_CHARS) {
      text = text.substring(text.length() - MAX_STREAM_LOG_CHARS);
    }
    String content = "Received: " + LocalDateTime.now() + System.lineSeparator()
        + "User: " + user + System.lineSeparator()
        + "From: " + remoteAddr + System.lineSeparator()
        + "Browser: " + (userAgent == null ? "" : userAgent) + System.lineSeparator()
        + System.lineSeparator() + text + System.lineSeparator();

    Path dir = Path.of(appProperties.getDataDir(), "stream-logs");
    String fileName = "stream-log-" + LocalDateTime.now().format(STREAM_LOG_FILE_TIME) + ".txt";
    try {
      Files.createDirectories(dir);
      Files.writeString(dir.resolve(fileName), content, StandardCharsets.UTF_8);
      deleteOldStreamLogs(dir);
    } catch (IOException e) {
      throw new UncheckedIOException("Unable to save the stream log", e);
    }
    log.info("Saved a Stream to Device log from {} ({}) as {}", user, remoteAddr,
        dir.resolve(fileName));
    return fileName;
  }

  private static void deleteOldStreamLogs(Path dir) throws IOException {
    try (Stream<Path> files = Files.list(dir)) {
      List<Path> logs = files
          .filter(p -> p.getFileName().toString().startsWith("stream-log-"))
          .sorted(Comparator.comparing((Path p) -> p.getFileName().toString()).reversed())
          .toList();
      for (Path old : logs.subList(Math.min(MAX_STREAM_LOG_FILES, logs.size()), logs.size())) {
        Files.deleteIfExists(old);
      }
    }
  }

  private void requireAllowed(String remoteAddr) {
    if (!isStreamToDeviceAvailable()) {
      throw new StreamToDeviceDeniedException(NOT_AVAILABLE_MESSAGE);
    }
    if (isThisMachine.test(remoteAddr)) {
      throw new StreamToDeviceDeniedException(SAME_MACHINE_MESSAGE);
    }
  }

  private LicenseStatus licenseStatus() {
    LicenseService licenseService = licenseServiceProvider.getIfAvailable();
    return licenseService != null ? licenseService.getStatus() : null;
  }
}
