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
import com.djt.jukeanator_engine.domain.songplayer.dto.ServerInfoDto;
import com.djt.jukeanator_engine.domain.songplayer.dto.SongPlaybackStatusDto;
import com.djt.jukeanator_engine.domain.songplayer.dto.SongPlayerStatus;
import com.djt.jukeanator_engine.domain.songplayer.dto.StreamStatusDto;
import com.djt.jukeanator_engine.domain.songplayer.exception.StreamToDeviceDeniedException;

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
  private LicenseService licenseService;
  private AppProperties appProperties;
  private SongStreamServiceImpl service;

  @BeforeEach
  void setUp() {
    songPlayerService = mock(SongPlayerService.class);
    licenseService = mock(LicenseService.class);
    appProperties = new AppProperties();
    appProperties.setMode("standalone");
    @SuppressWarnings("unchecked")
    ObjectProvider<LicenseService> provider = mock(ObjectProvider.class);
    when(provider.getIfAvailable()).thenAnswer(inv -> licenseService);
    service = new SongStreamServiceImpl(songPlayerService, appProperties, provider, jwtUtil,
        isThisMachine);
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
}
