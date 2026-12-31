package com.djt.jukeanator_engine.domain.songplayer.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Predicate;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import com.djt.jukeanator_engine.config.AppProperties;
import com.djt.jukeanator_engine.domain.common.security.JwtUtil;
import com.djt.jukeanator_engine.domain.license.legacy.LicenseTier;
import com.djt.jukeanator_engine.domain.license.model.LicenseStatus;
import com.djt.jukeanator_engine.domain.license.service.LicenseService;
import com.djt.jukeanator_engine.domain.songlibrary.dto.SongDto;
import com.djt.jukeanator_engine.domain.songlibrary.model.MediaType;
import com.djt.jukeanator_engine.domain.videokaraoke.DeviceMedia;
import com.djt.jukeanator_engine.domain.videokaraoke.DeviceMedia.DeviceFiles;
import com.djt.jukeanator_engine.domain.videokaraoke.DeviceMedia.Picture;
import com.djt.jukeanator_engine.domain.songplayer.config.SongPlayerProperties;
import com.djt.jukeanator_engine.domain.songplayer.dto.ServerInfoDto;
import com.djt.jukeanator_engine.domain.songplayer.dto.SongPlaybackStatusDto;
import com.djt.jukeanator_engine.domain.songplayer.dto.SongPlayerStatus;
import com.djt.jukeanator_engine.domain.songplayer.dto.StreamStatusDto;
import com.djt.jukeanator_engine.domain.songplayer.exception.StreamToDeviceDeniedException;
import com.djt.jukeanator_engine.domain.songplayer.exception.StreamToDeviceDeniedException.Reason;

/**
 * Stream to Device rules: Professional license only, never master, never the jukebox computer
 * itself, and a stream token that is bound to its location and cannot be used to sign in.
 */
class SongStreamServiceImplTest {

  private static final String JUKEBOX_ADDRESS = "192.168.1.20";
  private static final String PHONE_ADDRESS = "192.168.1.55";
  private static final Integer LOCATION_ID = 7;

  @TempDir
  Path tempDir;

  private final JwtUtil jwtUtil =
      new JwtUtil("test-secret-test-secret-test-secret-0123456789", 86_400_000L);
  private final Predicate<String> isThisMachine = JUKEBOX_ADDRESS::equals;

  private SongPlayerService songPlayerService;
  private SongPlayerProperties songPlayerProperties;
  private LicenseService licenseService;
  private AppProperties appProperties;
  private SongStreamServiceImpl service;
  private final AtomicLong now = new AtomicLong(1_000_000L);

  @BeforeEach
  void setUp() {
    songPlayerService = mock(SongPlayerService.class);
    songPlayerProperties = new SongPlayerProperties();
    songPlayerProperties.setEnableStreamToDevice(true); // the administrator turned it on
    licenseService = mock(LicenseService.class);
    appProperties = new AppProperties();
    appProperties.setMode("standalone");
    @SuppressWarnings("unchecked")
    ObjectProvider<LicenseService> provider = mock(ObjectProvider.class);
    when(provider.getIfAvailable()).thenAnswer(inv -> licenseService);
    service = new SongStreamServiceImpl(songPlayerService, songPlayerProperties, appProperties,
        provider, jwtUtil, isThisMachine);
    service.clock = now::get;
    SecurityContextHolder.getContext()
        .setAuthentication(new UsernamePasswordAuthenticationToken("pat@example.com", null, java.util.List.of()));
  }

  @AfterEach
  void clearSecurityContext() {
    SecurityContextHolder.clearContext();
  }

  private void license(LicenseTier effective) {
    when(licenseService.getStatus()).thenReturn(new LicenseStatus(effective, effective, "M1", null,
        false, null, null, null, null, null, false, false, false, null, null, null));
  }

  @Test
  void professionalStandaloneOffersStreaming() {
    license(LicenseTier.NC);
    assertTrue(service.isStreamToDeviceAvailable());

    ServerInfoDto info = service.getServerInfo(PHONE_ADDRESS);
    assertEquals("standalone", info.appMode());
    assertEquals("Professional", info.licenseType());
    assertTrue(info.webInterface());
    assertTrue(info.streamToDevice());
    assertFalse(info.sameMachine());
  }

  private SongDto nowPlaying(MediaType type, String path) {
    SongDto song = mock(SongDto.class);
    when(song.mediaType()).thenReturn(type);
    when(song.albumId()).thenReturn(3);
    when(song.songId()).thenReturn(4);
    when(songPlayerService.getNowPlayingSong(LOCATION_ID)).thenReturn(song);
    when(songPlayerService.getNowPlayingSongPath(LOCATION_ID)).thenReturn(path);
    when(songPlayerService.getPlaybackStatus(LOCATION_ID))
        .thenReturn(new SongPlaybackStatusDto(SongPlayerStatus.PLAYING, 42L, 205L));
    return song;
  }

  @Test
  void karaokeStreamsItsMp3AndItsLyrics() {
    license(LicenseTier.NC);
    DeviceMedia deviceMedia = mock(DeviceMedia.class);
    service.setDeviceMedia(deviceMedia);
    SongDto song = nowPlaying(MediaType.KARAOKE, "crazy.zip");
    when(songPlayerService.getNowPlayingSingerName(LOCATION_ID)).thenReturn("Tom");
    Path mp3 = tempDir.resolve("song.mp3");
    Path cdg = tempDir.resolve("song.cdg");
    when(deviceMedia.files("crazy.zip", song))
        .thenReturn(new DeviceFiles(Picture.LYRICS, mp3, cdg, false));
    String token = service.createStreamToken(LOCATION_ID, PHONE_ADDRESS);

    StreamStatusDto status = service.getStreamStatus(LOCATION_ID, token, PHONE_ADDRESS);
    assertEquals("3_4", status.songKey());
    assertEquals("LYRICS", status.picture());
    assertEquals("Tom", status.singerName());
    assertFalse(status.preparing());
    assertEquals(mp3.toFile(), service.getNowPlayingFile(LOCATION_ID, token, PHONE_ADDRESS));
    assertEquals(cdg.toFile(), service.getNowPlayingPicture(LOCATION_ID, token, PHONE_ADDRESS));
    assertThrows(StreamToDeviceDeniedException.class,
        () -> service.getNowPlayingPicture(LOCATION_ID, "forged", PHONE_ADDRESS));
  }

  @Test
  void aVideoBeingConvertedHasNoSongKeyYet() {
    license(LicenseTier.NC);
    DeviceMedia deviceMedia = mock(DeviceMedia.class);
    service.setDeviceMedia(deviceMedia);
    SongDto song = nowPlaying(MediaType.VIDEO, "a.wmv");
    when(deviceMedia.files("a.wmv", song))
        .thenReturn(new DeviceFiles(Picture.VIDEO, null, null, true));
    String token = service.createStreamToken(LOCATION_ID, PHONE_ADDRESS);

    StreamStatusDto status = service.getStreamStatus(LOCATION_ID, token, PHONE_ADDRESS);
    assertNull(status.songKey());
    assertEquals("VIDEO", status.picture());
    assertTrue(status.preparing());
    assertNull(service.getNowPlayingFile(LOCATION_ID, token, PHONE_ADDRESS));
    assertNull(service.getNowPlayingPicture(LOCATION_ID, token, PHONE_ADDRESS));
  }

  @Test
  void musicHasNoPicture() {
    license(LicenseTier.NC);
    service.setDeviceMedia(mock(DeviceMedia.class));
    nowPlaying(MediaType.AUDIO, "a.mp3");
    String token = service.createStreamToken(LOCATION_ID, PHONE_ADDRESS);

    StreamStatusDto status = service.getStreamStatus(LOCATION_ID, token, PHONE_ADDRESS);
    assertEquals("3_4", status.songKey());
    assertNull(status.picture());
    assertNull(service.getNowPlayingPicture(LOCATION_ID, token, PHONE_ADDRESS));
  }

  @Test
  void commercialAndLiteDoNotOfferStreaming() {
    license(LicenseTier.CR);
    assertFalse(service.isStreamToDeviceAvailable());
    license(LicenseTier.L);
    assertFalse(service.isStreamToDeviceAvailable());
    assertFalse(service.getServerInfo(PHONE_ADDRESS).webInterface());
  }

  @Test
  void masterNeverOffersStreaming() {
    appProperties.setMode("master");
    licenseService = null;
    assertFalse(service.isStreamToDeviceAvailable());
    ServerInfoDto info = service.getServerInfo(PHONE_ADDRESS);
    assertNull(info.licenseType());
    assertTrue(info.webInterface());
    assertThrows(StreamToDeviceDeniedException.class,
        () -> service.createStreamToken(LOCATION_ID, PHONE_ADDRESS));
  }

  @Test
  void serverInfoReportsTheJukeboxComputerItself() {
    license(LicenseTier.NC);
    assertTrue(service.getServerInfo(JUKEBOX_ADDRESS).sameMachine());
  }

  @Test
  void jukeboxComputerItselfIsRefused() {
    license(LicenseTier.NC);
    assertThrows(StreamToDeviceDeniedException.class,
        () -> service.createStreamToken(LOCATION_ID, JUKEBOX_ADDRESS));
    String token = service.createStreamToken(LOCATION_ID, PHONE_ADDRESS);
    assertThrows(StreamToDeviceDeniedException.class,
        () -> service.getNowPlayingFile(LOCATION_ID, token, JUKEBOX_ADDRESS));
  }

  @Test
  void validTokenGetsTheNowPlayingFile() throws Exception {
    license(LicenseTier.NC);
    File song = Files.writeString(tempDir.resolve("song.mp3"), "audio").toFile();
    when(songPlayerService.getNowPlayingSongPath(LOCATION_ID)).thenReturn(song.getPath());

    String token = service.createStreamToken(LOCATION_ID, PHONE_ADDRESS);
    assertEquals(song, service.getNowPlayingFile(LOCATION_ID, token, PHONE_ADDRESS));
  }

  @Test
  void nothingPlayingOrMissingFileGivesNull() {
    license(LicenseTier.NC);
    String token = service.createStreamToken(LOCATION_ID, PHONE_ADDRESS);
    when(songPlayerService.getNowPlayingSongPath(LOCATION_ID)).thenReturn(null);
    assertNull(service.getNowPlayingFile(LOCATION_ID, token, PHONE_ADDRESS));
    when(songPlayerService.getNowPlayingSongPath(LOCATION_ID))
        .thenReturn(tempDir.resolve("gone.mp3").toString());
    assertNull(service.getNowPlayingFile(LOCATION_ID, token, PHONE_ADDRESS));
  }

  @Test
  void invalidTokensAreRefused() {
    license(LicenseTier.NC);
    String signInToken = jwtUtil.generateToken("pat@example.com", "ROLE_USER");
    String otherLocationToken = jwtUtil.generateStreamToken("pat@example.com", LOCATION_ID + 1);
    for (String token : new String[] {null, "", "garbage", signInToken, otherLocationToken}) {
      assertThrows(StreamToDeviceDeniedException.class,
          () -> service.getNowPlayingFile(LOCATION_ID, token, PHONE_ADDRESS), String.valueOf(token));
    }
  }

  @Test
  void streamTokenCannotBeUsedToSignIn() {
    String streamToken = jwtUtil.generateStreamToken("pat@example.com", LOCATION_ID);
    assertFalse(jwtUtil.isTokenValid(streamToken));
    assertNotNull(jwtUtil.extractStreamTokenEmail(streamToken, LOCATION_ID));
    assertTrue(jwtUtil.isTokenValid(jwtUtil.generateToken("pat@example.com", "ROLE_USER")));
  }

  @Test
  void streamStatusReportsTheSongPlaying() {
    license(LicenseTier.NC);
    when(songPlayerService.getPlaybackStatus(LOCATION_ID))
        .thenReturn(new SongPlaybackStatusDto(SongPlayerStatus.PLAYING, 42L, 205L));
    when(songPlayerService.getNowPlayingSong(LOCATION_ID)).thenReturn(new SongDto(1, "80s", 2,
        "A Flock Of Seagulls", 30, "The Best Of", null, 4, "Wishing", 4, 0));
    String token = service.createStreamToken(LOCATION_ID, PHONE_ADDRESS);

    StreamStatusDto status = service.getStreamStatus(LOCATION_ID, token, PHONE_ADDRESS);
    assertEquals(SongPlayerStatus.PLAYING, status.status());
    assertEquals(42L, status.elapsedSeconds());
    assertEquals(205L, status.totalSeconds());
    assertEquals("30_4", status.songKey());
    assertEquals("Wishing", status.songName());
    assertEquals(30, status.albumId());
    assertNull(status.token(), "a fresh token needs no renewal");
  }

  @Test
  void streamStatusWhenNothingPlays() {
    license(LicenseTier.NC);
    when(songPlayerService.getPlaybackStatus(LOCATION_ID))
        .thenReturn(new SongPlaybackStatusDto(SongPlayerStatus.STOPPED, null, null));
    String token = service.createStreamToken(LOCATION_ID, PHONE_ADDRESS);

    StreamStatusDto status = service.getStreamStatus(LOCATION_ID, token, PHONE_ADDRESS);
    assertEquals(SongPlayerStatus.STOPPED, status.status());
    assertNull(status.songKey());
  }

  @Test
  void streamStatusRenewsATokenNearExpiry() {
    license(LicenseTier.NC);
    when(songPlayerService.getPlaybackStatus(LOCATION_ID))
        .thenReturn(new SongPlaybackStatusDto(SongPlayerStatus.STOPPED, null, null));
    String token = service.createStreamToken(LOCATION_ID, PHONE_ADDRESS);
    service.tokenRenewalWindowMs = JwtUtil.STREAM_TOKEN_EXPIRATION_MS + 60_000;

    StreamStatusDto status = service.getStreamStatus(LOCATION_ID, token, PHONE_ADDRESS);
    assertNotNull(status.token());
    assertEquals("pat@example.com", jwtUtil.extractStreamTokenEmail(status.token(), LOCATION_ID));
    assertEquals(JwtUtil.STREAM_TOKEN_EXPIRATION_MS / 1000, status.tokenExpiresInSeconds());
    assertEquals(sessionIdOf(token), sessionIdOf(status.token()), "the same stream session");
  }

  @Test
  void streamStatusRefusesBadTokensAndTheJukeboxItself() {
    license(LicenseTier.NC);
    String token = service.createStreamToken(LOCATION_ID, PHONE_ADDRESS);
    assertThrows(StreamToDeviceDeniedException.class,
        () -> service.getStreamStatus(LOCATION_ID, "garbage", PHONE_ADDRESS));
    assertThrows(StreamToDeviceDeniedException.class,
        () -> service.getStreamStatus(LOCATION_ID + 1, token, PHONE_ADDRESS));
    assertThrows(StreamToDeviceDeniedException.class,
        () -> service.getStreamStatus(LOCATION_ID, token, JUKEBOX_ADDRESS));
  }

  @Test
  void streamLogIsSavedUnderTheDataDirectory() throws Exception {
    license(LicenseTier.NC);
    appProperties.setDataDir(tempDir.toString());

    String fileName = service.saveStreamLog("10:00:01 play\n10:00:05 [hidden] page hidden",
        "Mozilla/5.0 (Linux; Android 16)", PHONE_ADDRESS);

    String saved = Files.readString(tempDir.resolve("stream-logs").resolve(fileName));
    assertTrue(saved.contains("User: pat@example.com"), saved);
    assertTrue(saved.contains("From: " + PHONE_ADDRESS), saved);
    assertTrue(saved.contains("Android 16"), saved);
    assertTrue(saved.contains("[hidden] page hidden"), saved);
  }

  @Test
  void longStreamLogKeepsItsEnd() throws Exception {
    license(LicenseTier.NC);
    appProperties.setDataDir(tempDir.toString());
    String text = "x".repeat(SongStreamServiceImpl.MAX_STREAM_LOG_CHARS) + "THE END";

    String saved = Files.readString(tempDir.resolve("stream-logs")
        .resolve(service.saveStreamLog(text, null, PHONE_ADDRESS)));
    assertTrue(saved.trim().endsWith("THE END"));
    assertTrue(saved.length() < text.length() + 500);
  }

  @Test
  void onlyTheNewestStreamLogsAreKept() throws Exception {
    license(LicenseTier.NC);
    appProperties.setDataDir(tempDir.toString());
    for (int i = 0; i < SongStreamServiceImpl.MAX_STREAM_LOG_FILES + 5; i++) {
      service.saveStreamLog("log " + i, null, PHONE_ADDRESS);
      Thread.sleep(2); // distinct, ordered file names
    }
    try (var files = Files.list(tempDir.resolve("stream-logs"))) {
      assertEquals(SongStreamServiceImpl.MAX_STREAM_LOG_FILES, files.count());
    }
  }

  @Test
  void streamLogRefusedWithoutProfessionalLicense() {
    license(LicenseTier.CR);
    appProperties.setDataDir(tempDir.toString());
    assertThrows(StreamToDeviceDeniedException.class,
        () -> service.saveStreamLog("log", null, PHONE_ADDRESS));
  }

  @Test
  void signedOutCallerGetsNoToken() {
    license(LicenseTier.NC);
    SecurityContextHolder.clearContext();
    assertThrows(StreamToDeviceDeniedException.class,
        () -> service.createStreamToken(LOCATION_ID, PHONE_ADDRESS));
  }

  // ── Turned on by the administrator ──

  private static Reason reasonOf(Runnable call) {
    return assertThrows(StreamToDeviceDeniedException.class, call::run).getReason();
  }

  private String sessionIdOf(String token) {
    return jwtUtil.parseStreamToken(token, LOCATION_ID, false).sessionId();
  }

  @Test
  void streamingIsOffUntilTheAdministratorTurnsItOn() {
    assertFalse(new SongPlayerProperties().isEnableStreamToDevice(), "off by default");
    assertEquals(1, new SongPlayerProperties().getMaxConcurrentStreams());

    license(LicenseTier.NC);
    String token = service.createStreamToken(LOCATION_ID, PHONE_ADDRESS);
    songPlayerProperties.setEnableStreamToDevice(false);

    assertFalse(service.isStreamToDeviceAvailable());
    assertTrue(service.isStreamToDeviceLicensed());
    ServerInfoDto info = service.getServerInfo(PHONE_ADDRESS);
    assertFalse(info.streamToDevice());
    assertTrue(info.streamToDeviceLicensed());

    assertEquals(Reason.NOT_ENABLED,
        reasonOf(() -> service.createStreamToken(LOCATION_ID, PHONE_ADDRESS)));
    assertEquals(Reason.NOT_ENABLED,
        reasonOf(() -> service.getStreamStatus(LOCATION_ID, token, PHONE_ADDRESS)));
    assertEquals(Reason.NOT_ENABLED,
        reasonOf(() -> service.getNowPlayingFile(LOCATION_ID, token, PHONE_ADDRESS)));
    appProperties.setDataDir(tempDir.toString());
    assertEquals(Reason.NOT_ENABLED,
        reasonOf(() -> service.saveStreamLog("log", null, PHONE_ADDRESS)));
  }

  @Test
  void refusalsSayWhy() {
    license(LicenseTier.CR);
    assertEquals(Reason.NOT_LICENSED,
        reasonOf(() -> service.createStreamToken(LOCATION_ID, PHONE_ADDRESS)));
    assertFalse(service.getServerInfo(PHONE_ADDRESS).streamToDeviceLicensed());
    license(LicenseTier.NC);
    assertEquals(Reason.SAME_MACHINE,
        reasonOf(() -> service.createStreamToken(LOCATION_ID, JUKEBOX_ADDRESS)));
    assertEquals(Reason.INVALID_TOKEN,
        reasonOf(() -> service.getStreamStatus(LOCATION_ID, "garbage", PHONE_ADDRESS)));
    // A token from before stream sessions: no session id.
    String oldToken = jwtUtil.generateStreamToken("pat@example.com", LOCATION_ID);
    assertEquals(Reason.INVALID_TOKEN,
        reasonOf(() -> service.getStreamStatus(LOCATION_ID, oldToken, PHONE_ADDRESS)));
  }

  @Test
  void aSecondDeviceIsRefusedAtTheLimit() {
    license(LicenseTier.NC);
    service.createStreamToken(LOCATION_ID, PHONE_ADDRESS);
    assertEquals(1, service.activeStreamCount());

    StreamToDeviceDeniedException refused = assertThrows(StreamToDeviceDeniedException.class,
        () -> service.createStreamToken(LOCATION_ID, "192.168.1.56"));
    assertEquals(Reason.LIMIT_REACHED, refused.getReason());
    assertEquals(SongStreamServiceImpl.limitReachedMessage(1), refused.getMessage());

    songPlayerProperties.setMaxConcurrentStreams(2);
    service.createStreamToken(LOCATION_ID, "192.168.1.56");
    assertEquals(2, service.activeStreamCount());
  }

  @Test
  void theSameDeviceAskingAgainKeepsItsSession() {
    license(LicenseTier.NC);
    String first = service.createStreamToken(LOCATION_ID, PHONE_ADDRESS);
    String second = service.createStreamToken(LOCATION_ID, PHONE_ADDRESS);
    assertEquals(sessionIdOf(first), sessionIdOf(second));
    assertEquals(1, service.activeStreamCount());
  }

  @Test
  void anIdleSessionFreesItsPlace() {
    license(LicenseTier.NC);
    when(songPlayerService.getPlaybackStatus(LOCATION_ID))
        .thenReturn(new SongPlaybackStatusDto(SongPlayerStatus.STOPPED, null, null));
    String token = service.createStreamToken(LOCATION_ID, PHONE_ADDRESS);

    now.addAndGet(SongStreamServiceImpl.SESSION_TIMEOUT_MS - 1_000);
    service.getStreamStatus(LOCATION_ID, token, PHONE_ADDRESS); // still streaming: seen again
    now.addAndGet(SongStreamServiceImpl.SESSION_TIMEOUT_MS - 1_000);
    assertEquals(1, service.activeStreamCount());

    now.addAndGet(2_000);
    assertEquals(0, service.activeStreamCount());
    service.createStreamToken(LOCATION_ID, "192.168.1.56"); // the place is free
  }

  @Test
  void aTimedOutSessionResumesWhenThereIsRoom() {
    license(LicenseTier.NC);
    when(songPlayerService.getPlaybackStatus(LOCATION_ID))
        .thenReturn(new SongPlaybackStatusDto(SongPlayerStatus.STOPPED, null, null));
    String phone = service.createStreamToken(LOCATION_ID, PHONE_ADDRESS);
    now.addAndGet(SongStreamServiceImpl.SESSION_TIMEOUT_MS + 1_000);

    // Another device took the place: the phone is refused.
    String other = service.createStreamToken(LOCATION_ID, "192.168.1.56");
    assertEquals(Reason.LIMIT_REACHED,
        reasonOf(() -> service.getStreamStatus(LOCATION_ID, phone, PHONE_ADDRESS)));

    // The other device stops: the phone resumes, from a new address (Wi-Fi to cellular).
    service.stopStream(LOCATION_ID, other);
    service.getStreamStatus(LOCATION_ID, phone, "10.20.30.40");
    assertEquals(1, service.activeStreamCount());
  }

  @Test
  void stoppingFreesThePlaceAtOnce() {
    license(LicenseTier.NC);
    String token = service.createStreamToken(LOCATION_ID, PHONE_ADDRESS);
    service.stopStream(LOCATION_ID, token);
    assertEquals(0, service.activeStreamCount());
    service.createStreamToken(LOCATION_ID, "192.168.1.56");

    // Not valid, or already stopped: nothing happens.
    service.stopStream(LOCATION_ID, "garbage");
    service.stopStream(LOCATION_ID, null);
    service.stopStream(LOCATION_ID, token);
    assertEquals(1, service.activeStreamCount());
  }

  @Test
  void anExpiredTokenCanStillEndItsSession() {
    JwtUtil util = new JwtUtil("test-secret-test-secret-test-secret-0123456789", 86_400_000L);
    String expired = io.jsonwebtoken.Jwts.builder().subject("pat@example.com")
        .claim("purpose", "stream").claim("locationId", LOCATION_ID).claim("sid", "s1")
        .expiration(new java.util.Date(System.currentTimeMillis() - 60_000))
        .signWith(io.jsonwebtoken.security.Keys.hmacShaKeyFor(
            "test-secret-test-secret-test-secret-0123456789".getBytes(
                java.nio.charset.StandardCharsets.UTF_8)))
        .compact();
    assertNull(util.parseStreamToken(expired, LOCATION_ID, false));
    assertEquals("s1", util.parseStreamToken(expired, LOCATION_ID, true).sessionId());
  }
}
