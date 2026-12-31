package com.djt.jukeanator_engine.domain.songplayer.controller;

import static java.util.Objects.requireNonNull;
import java.io.File;
import java.io.IOException;
import java.util.Locale;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.MediaTypeFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import com.djt.jukeanator_engine.domain.common.security.JwtUtil;
import com.djt.jukeanator_engine.domain.songplayer.dto.StreamStatusDto;
import com.djt.jukeanator_engine.domain.songplayer.service.SongStreamService;
import com.djt.jukeanator_engine.domain.songplayer.service.utils.FileTailResource;
import com.djt.jukeanator_engine.domain.songplayer.service.utils.Mp3AudioStart;
import jakarta.servlet.http.HttpServletRequest;

/**
 * Stream to Device (see {@link SongStreamService}): the Web UI gets a stream token, then plays
 * {@code nowPlayingAudio?st=<token>} in an {@code <audio>} element. Range requests are answered
 * by Spring's Resource handling, so the player can seek to the jukebox's position.
 *
 * @author tmyers
 */
@RestController
@RequestMapping("/api/locations/{locationId}/song-player")
public class SongStreamController {

  private static final Logger log = LoggerFactory.getLogger(SongStreamController.class);

  private final SongStreamService songStreamService;

  public SongStreamController(SongStreamService songStreamService) {
    this.songStreamService = requireNonNull(songStreamService, "songStreamService cannot be null");
  }

  /** Signed-in users only (see SecurityConfig). */
  @PostMapping("/streamToken")
  public Map<String, Object> createStreamToken(@PathVariable Integer locationId,
      HttpServletRequest request) {

    String token = songStreamService.createStreamToken(locationId, request.getRemoteAddr());
    return Map.of("token", token,
        "expiresInSeconds", JwtUtil.STREAM_TOKEN_EXPIRATION_MS / 1000);
  }

  /**
   * Ends this device's stream session at once (Stream to Device turned off, sign-out, server
   * change), so another device may stream. Public in SecurityConfig: the stream token in
   * {@code st} is the credential, even when expired.
   */
  @PostMapping("/streamStop")
  public ResponseEntity<Void> stopStream(@PathVariable Integer locationId,
      @RequestParam(name = "st", required = false) String streamToken) {
    songStreamService.stopStream(locationId, streamToken);
    return ResponseEntity.noContent().build();
  }

  /**
   * Settings &gt; Stream log &gt; Send Log to Server. Signed-in users only (see SecurityConfig).
   * Body: {@code {"log": "..."}}.
   */
  @PostMapping("/streamLog")
  public Map<String, Object> saveStreamLog(@PathVariable Integer locationId,
      @RequestBody Map<String, String> body, HttpServletRequest request) {

    String fileName = songStreamService.saveStreamLog(body == null ? null : body.get("log"),
        request.getHeader("User-Agent"), request.getRemoteAddr());
    return Map.of("fileName", fileName);
  }

  /**
   * One poll by the phone app's native Stream to Device player. Public in SecurityConfig: the
   * stream token in {@code st} is the credential.
   */
  @GetMapping("/streamStatus")
  public StreamStatusDto getStreamStatus(@PathVariable Integer locationId,
      @RequestParam(name = "st", required = false) String streamToken,
      HttpServletRequest request) {
    return songStreamService.getStreamStatus(locationId, streamToken, request.getRemoteAddr());
  }

  /**
   * Public in SecurityConfig: the stream token in {@code st} is the credential. 204 when nothing
   * is playing.
   */
  @GetMapping("/nowPlayingAudio")
  public ResponseEntity<Resource> getNowPlayingAudio(@PathVariable Integer locationId,
      @RequestParam(name = "st", required = false) String streamToken,
      HttpServletRequest request) {

    File file =
        songStreamService.getNowPlayingFile(locationId, streamToken, request.getRemoteAddr());
    if (file == null) {
      return ResponseEntity.noContent().build();
    }
    Resource resource = new FileSystemResource(file);
    long audioStart = mp3AudioStart(file);
    if (audioStart > 0) {
      resource = new FileTailResource(file, audioStart);
    }
    MediaType mediaType =
        MediaTypeFactory.getMediaType(resource).orElse(MediaType.APPLICATION_OCTET_STREAM);
    return ResponseEntity.ok().contentType(mediaType).cacheControl(CacheControl.noStore())
        .body(resource);
  }

  /**
   * The picture of the video or karaoke song now playing: an .mp4 file, or the lyrics as a .cdg
   * file. Public in SecurityConfig: the stream token in {@code st} is the credential. 204 when
   * there is none.
   */
  @GetMapping("/nowPlayingPicture")
  public ResponseEntity<Resource> getNowPlayingPicture(@PathVariable Integer locationId,
      @RequestParam(name = "st", required = false) String streamToken,
      HttpServletRequest request) {

    File file =
        songStreamService.getNowPlayingPicture(locationId, streamToken, request.getRemoteAddr());
    if (file == null) {
      return ResponseEntity.noContent().build();
    }
    Resource resource = new FileSystemResource(file);
    return ResponseEntity.ok()
        .contentType(
            MediaTypeFactory.getMediaType(resource).orElse(MediaType.APPLICATION_OCTET_STREAM))
        .cacheControl(CacheControl.noStore()).body(resource);
  }

  /**
   * For an MP3 file whose ID3 tag is followed by left-over tag data instead of audio, the offset
   * of its first audio frame, so the phone's player (which gives up on such files) is sent the
   * audio only; 0 for any other file, which is then sent whole as before. See
   * {@link Mp3AudioStart}.
   */
  private static long mp3AudioStart(File file) {
    if (!file.getName().toLowerCase(Locale.ROOT).endsWith(".mp3")) {
      return 0;
    }
    try {
      long start = Mp3AudioStart.find(file.toPath());
      if (start > 0) {
        log.debug("Streaming {} from byte {}, its first audio frame after the ID3 tag", file,
            start);
      }
      return start;
    } catch (IOException | RuntimeException e) {
      log.warn("Could not find where the audio starts in {}; sending the whole file", file, e);
      return 0;
    }
  }
}
