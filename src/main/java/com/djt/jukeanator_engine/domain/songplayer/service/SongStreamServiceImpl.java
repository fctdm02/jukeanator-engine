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
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.LongSupplier;
import java.util.function.Predicate;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import com.djt.jukeanator_engine.config.AppProperties;
import com.djt.jukeanator_engine.domain.common.security.JwtUtil;
import com.djt.jukeanator_engine.domain.common.security.JwtUtil.StreamTokenClaims;
import com.djt.jukeanator_engine.domain.common.utils.LocalAddresses;
import com.djt.jukeanator_engine.domain.license.legacy.LicenseTier;
import com.djt.jukeanator_engine.domain.license.model.LicenseFeatures;
import com.djt.jukeanator_engine.domain.license.model.LicenseStatus;
import com.djt.jukeanator_engine.domain.license.service.LicenseService;
import com.djt.jukeanator_engine.domain.songlibrary.dto.SongDto;
import com.djt.jukeanator_engine.domain.videokaraoke.DeviceMedia;
import com.djt.jukeanator_engine.domain.videokaraoke.DeviceMedia.DeviceFiles;
import com.djt.jukeanator_engine.domain.songplayer.config.SongPlayerProperties;
import com.djt.jukeanator_engine.domain.songplayer.dto.ServerInfoDto;
import com.djt.jukeanator_engine.domain.songplayer.dto.SongPlaybackStatusDto;
import com.djt.jukeanator_engine.domain.songplayer.dto.SongPlayerStatus;
import com.djt.jukeanator_engine.domain.songplayer.dto.StreamStatusDto;
import com.djt.jukeanator_engine.domain.songplayer.exception.StreamToDeviceDeniedException;
import com.djt.jukeanator_engine.domain.songplayer.exception.StreamToDeviceDeniedException.Reason;

/**
 * See {@link SongStreamService}. The license and the song-player properties are read on every
 * call, so installing or losing a Professional license, or the administrator turning Stream to
 * Device on or off (or changing the limit) in Settings, applies at once.
 *
 * <p><b>Stream sessions.</b> Each device streaming is one session, whose id the stream token
 * carries (and a renewed token keeps). A session counts against
 * {@code song-player.max-concurrent-streams} until it is stopped ({@link #stopStream}) or has not
 * been seen for {@link #SESSION_TIMEOUT_MS}: the phone app's native player polls
 * {@code streamStatus} every 10 seconds or sooner, and the Web UI's browser player does too.
 * Sessions are kept in memory only; after a restart each device re-registers on its next poll.
 *
 * @author tmyers
 */
public class SongStreamServiceImpl implements SongStreamService {

  private static final Logger log = LoggerFactory.getLogger(SongStreamServiceImpl.class);

  static final String NOT_AVAILABLE_MESSAGE =
      "Stream to Device requires a JukeANator Professional license.";
  static final String NOT_ENABLED_MESSAGE = "Stream to Device has not been enabled on this "
      + "jukebox. Contact the jukebox's administrator to turn it on.";
  static final String SAME_MACHINE_MESSAGE =
      "Stream to Device is not available on the jukebox computer itself.";
  static final String INVALID_TOKEN_MESSAGE = "The stream token is not valid. Turn Stream to "
      + "Device off and on again.";
  static final String NOT_SIGNED_IN_MESSAGE = "Sign in to use Stream to Device.";

  static String limitReachedMessage(int max) {
    return "The maximum number of devices (" + max + ") are already streaming from this jukebox. "
        + "Try again later.";
  }

  /** A session not seen for this long no longer counts against the limit. */
  static final long SESSION_TIMEOUT_MS = 2L * 60 * 1000;

  private final SongPlayerService songPlayerService;
  private final SongPlayerProperties songPlayerProperties;
  private final AppProperties appProperties;
  private final ObjectProvider<LicenseService> licenseServiceProvider;
  private final JwtUtil jwtUtil;
  private final Predicate<String> isThisMachine;
  /** Videos and karaoke; null in tests that only stream music. */
  private DeviceMedia deviceMedia;

  /** {@link #SESSION_TIMEOUT_MS}; tests shorten it. */
  long sessionTimeoutMs = SESSION_TIMEOUT_MS;
  /** The clock for session times; tests replace it. */
  LongSupplier clock = System::currentTimeMillis;

  /** One device streaming. */
  private static final class StreamSession {
    final String email;
    String remoteAddr;
    long lastSeenMs;

    StreamSession(String email, String remoteAddr, long lastSeenMs) {
      this.email = email;
      this.remoteAddr = remoteAddr;
      this.lastSeenMs = lastSeenMs;
    }
  }

  /** Live stream sessions by session id. Guarded by {@code this}. */
  private final Map<String, StreamSession> sessions = new HashMap<>();

  public SongStreamServiceImpl(SongPlayerService songPlayerService,
      SongPlayerProperties songPlayerProperties, AppProperties appProperties,
      ObjectProvider<LicenseService> licenseServiceProvider, JwtUtil jwtUtil) {
    this(songPlayerService, songPlayerProperties, appProperties, licenseServiceProvider, jwtUtil,
        LocalAddresses::isThisMachine);
  }

  /** @param isThisMachine replaces {@link LocalAddresses#isThisMachine} in tests */
  SongStreamServiceImpl(SongPlayerService songPlayerService,
      SongPlayerProperties songPlayerProperties, AppProperties appProperties,
      ObjectProvider<LicenseService> licenseServiceProvider, JwtUtil jwtUtil,
      Predicate<String> isThisMachine) {
    this.songPlayerService = requireNonNull(songPlayerService, "songPlayerService cannot be null");
    this.songPlayerProperties =
        requireNonNull(songPlayerProperties, "songPlayerProperties cannot be null");
    this.appProperties = requireNonNull(appProperties, "appProperties cannot be null");
    this.licenseServiceProvider =
        requireNonNull(licenseServiceProvider, "licenseServiceProvider cannot be null");
    this.jwtUtil = requireNonNull(jwtUtil, "jwtUtil cannot be null");
    this.isThisMachine = requireNonNull(isThisMachine, "isThisMachine cannot be null");
  }

  public void setDeviceMedia(DeviceMedia deviceMedia) {
    this.deviceMedia = deviceMedia;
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
        isStreamToDeviceLicensed(),
        isThisMachine.test(remoteAddr));
  }

  @Override
  public boolean isStreamToDeviceLicensed() {
    if (appProperties.isMaster()) {
      return false;
    }
    LicenseStatus status = licenseStatus();
    return status != null && status.effectiveTier() == LicenseTier.NC;
  }

  @Override
  public boolean isStreamToDeviceAvailable() {
    return isStreamToDeviceLicensed() && songPlayerProperties.isEnableStreamToDevice();
  }

  @Override
  public String createStreamToken(Integer locationId, String remoteAddr) {
    requireAllowed(remoteAddr);
    Authentication auth = SecurityContextHolder.getContext().getAuthentication();
    if (auth == null || auth.getName() == null) {
      throw new StreamToDeviceDeniedException(Reason.NOT_SIGNED_IN, NOT_SIGNED_IN_MESSAGE);
    }
    String sessionId = startOrContinueSession(auth.getName(), remoteAddr);
    return jwtUtil.generateStreamToken(auth.getName(), locationId, sessionId);
  }

  @Override
  public void stopStream(Integer locationId, String streamToken) {
    StreamTokenClaims claims = jwtUtil.parseStreamToken(streamToken, locationId, true);
    if (claims == null || claims.sessionId() == null) {
      return;
    }
    synchronized (this) {
      if (sessions.remove(claims.sessionId()) != null) {
        log.info("Stream to Device stopped for {} ({} still streaming)", claims.email(),
            sessions.size());
      }
    }
  }

  @Override
  public File getNowPlayingFile(Integer locationId, String streamToken, String remoteAddr) {
    requireAllowed(remoteAddr);
    requireSession(locationId, streamToken, remoteAddr);
    String path = songPlayerService.getNowPlayingSongPath(locationId);
    if (path == null || path.isBlank()) {
      return null;
    }
    SongDto song = songPlayerService.getNowPlayingSong(locationId);
    if (isVideoOrKaraoke(song)) {
      DeviceFiles files = deviceMedia.files(path, song);
      return files != null && files.isReady() ? files.soundFile().toFile() : null;
    }
    File file = new File(path);
    return file.isFile() && file.canRead() ? file : null;
  }

  @Override
  public File getNowPlayingPicture(Integer locationId, String streamToken, String remoteAddr) {
    requireAllowed(remoteAddr);
    requireSession(locationId, streamToken, remoteAddr);
    String path = songPlayerService.getNowPlayingSongPath(locationId);
    SongDto song = songPlayerService.getNowPlayingSong(locationId);
    if (path == null || !isVideoOrKaraoke(song)) {
      return null;
    }
    DeviceFiles files = deviceMedia.files(path, song);
    return files != null && files.isReady() ? files.pictureFile().toFile() : null;
  }

  private boolean isVideoOrKaraoke(SongDto song) {
    return deviceMedia != null && song != null && song.mediaType().hasPicture();
  }

  /** A token expiring within this time gets a fresh one in {@link #getStreamStatus}. */
  static final long TOKEN_RENEWAL_WINDOW_MS = 60L * 60 * 1000;
  /** {@link #TOKEN_RENEWAL_WINDOW_MS}; tests widen it to force a renewal. */
  long tokenRenewalWindowMs = TOKEN_RENEWAL_WINDOW_MS;

  @Override
  public StreamStatusDto getStreamStatus(Integer locationId, String streamToken,
      String remoteAddr) {
    requireAllowed(remoteAddr);
    StreamTokenClaims claims = requireSession(locationId, streamToken, remoteAddr);

    String newToken = null;
    Long newTokenExpiresInSeconds = null;
    if (claims.expiresAt().getTime() - System.currentTimeMillis() < tokenRenewalWindowMs) {
      newToken = jwtUtil.generateStreamToken(claims.email(), locationId, claims.sessionId());
      newTokenExpiresInSeconds = JwtUtil.STREAM_TOKEN_EXPIRATION_MS / 1000;
    }

    SongPlaybackStatusDto playback = songPlayerService.getPlaybackStatus(locationId);
    SongPlayerStatus status = playback != null && playback.status() != null
        ? playback.status() : SongPlayerStatus.STOPPED;
    SongDto song = status == SongPlayerStatus.STOPPED ? null
        : songPlayerService.getNowPlayingSong(locationId);
    if (song == null) {
      return new StreamStatusDto(SongPlayerStatus.STOPPED, null, null, null, null, null, null,
          null, newToken, newTokenExpiresInSeconds, null, false, null);
    }
    String songKey = song.albumId() + "_" + song.songId();
    String picture = null;
    boolean preparing = false;
    if (deviceMedia != null) {
      String path = songPlayerService.getNowPlayingSongPath(locationId);
      deviceMedia.prepare(path, song);
      if (path != null && isVideoOrKaraoke(song)) {
        DeviceFiles files = deviceMedia.files(path, song);
        picture = files != null ? files.picture().name() : null;
        preparing = files != null && files.preparing();
        if (files == null || !files.isReady()) {
          songKey = null;
        }
      }
    }
    return new StreamStatusDto(status, playback.elapsedSeconds(), playback.totalSeconds(), songKey,
        song.songName(), song.artistName(), song.albumName(), song.albumId(), newToken,
        newTokenExpiresInSeconds, picture, preparing,
        songPlayerService.getNowPlayingSingerName(locationId));
  }

  /** The number of stream sessions counting against the limit now (for tests and logging). */
  synchronized int activeStreamCount() {
    removeIdleSessions();
    return sessions.size();
  }

  /**
   * The session of the device {@code email} uses at {@code remoteAddr}, when it already has one
   * (e.g. it asks for a new token after an error, or the phone app's player and its page share
   * one), else a new session if the limit allows.
   */
  private synchronized String startOrContinueSession(String email, String remoteAddr) {
    removeIdleSessions();
    long now = clock.getAsLong();
    for (Map.Entry<String, StreamSession> entry : sessions.entrySet()) {
      StreamSession session = entry.getValue();
      if (session.email.equals(email) && session.remoteAddr.equals(remoteAddr)) {
        session.lastSeenMs = now;
        return entry.getKey();
      }
    }
    requireRoomForAnotherSession();
    String sessionId = UUID.randomUUID().toString();
    sessions.put(sessionId, new StreamSession(email, remoteAddr, now));
    log.info("Stream to Device started for {} at {} ({} streaming)", email, remoteAddr,
        sessions.size());
    return sessionId;
  }

  /**
   * The claims of a valid stream token whose session is live, after marking the session as seen.
   * A session that timed out (or was lost to a restart) is started again when the limit allows.
   */
  private StreamTokenClaims requireSession(Integer locationId, String streamToken,
      String remoteAddr) {
    StreamTokenClaims claims = jwtUtil.parseStreamToken(streamToken, locationId, false);
    if (claims == null || claims.email() == null || claims.sessionId() == null) {
      throw new StreamToDeviceDeniedException(Reason.INVALID_TOKEN, INVALID_TOKEN_MESSAGE);
    }
    synchronized (this) {
      removeIdleSessions();
      long now = clock.getAsLong();
      StreamSession session = sessions.get(claims.sessionId());
      if (session == null) {
        requireRoomForAnotherSession();
        sessions.put(claims.sessionId(), new StreamSession(claims.email(), remoteAddr, now));
        log.info("Stream to Device resumed for {} at {} ({} streaming)", claims.email(),
            remoteAddr, sessions.size());
      } else {
        session.lastSeenMs = now;
        session.remoteAddr = remoteAddr; // e.g. a phone moving from Wi-Fi to cellular
      }
    }
    return claims;
  }

  /** Call holding the lock, after {@link #removeIdleSessions()}. */
  private void requireRoomForAnotherSession() {
    int max = Math.max(1, songPlayerProperties.getMaxConcurrentStreams());
    if (sessions.size() >= max) {
      throw new StreamToDeviceDeniedException(Reason.LIMIT_REACHED, limitReachedMessage(max));
    }
  }

  /** Call holding the lock. */
  private void removeIdleSessions() {
    long cutoff = clock.getAsLong() - sessionTimeoutMs;
    sessions.values().removeIf(session -> session.lastSeenMs < cutoff);
  }

  /** Larger logs are cut to their last this many characters. */
  static final int MAX_STREAM_LOG_CHARS = 20_000;
  /** Older stream log files are deleted beyond this many. */
  static final int MAX_STREAM_LOG_FILES = 20;
  private static final DateTimeFormatter STREAM_LOG_FILE_TIME =
      DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS");

  @Override
  public String saveStreamLog(String logText, String userAgent, String remoteAddr) {
    requireAvailable();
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

  /** Licensed, and turned on by the administrator. */
  private void requireAvailable() {
    if (!isStreamToDeviceLicensed()) {
      throw new StreamToDeviceDeniedException(Reason.NOT_LICENSED, NOT_AVAILABLE_MESSAGE);
    }
    if (!songPlayerProperties.isEnableStreamToDevice()) {
      throw new StreamToDeviceDeniedException(Reason.NOT_ENABLED, NOT_ENABLED_MESSAGE);
    }
  }

  private void requireAllowed(String remoteAddr) {
    requireAvailable();
    if (isThisMachine.test(remoteAddr)) {
      throw new StreamToDeviceDeniedException(Reason.SAME_MACHINE, SAME_MACHINE_MESSAGE);
    }
  }

  private LicenseStatus licenseStatus() {
    LicenseService licenseService = licenseServiceProvider.getIfAvailable();
    return licenseService != null ? licenseService.getStatus() : null;
  }
}
