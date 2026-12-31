package com.djt.jukeanator_engine.domain.songplayer.service;

import java.io.File;
import com.djt.jukeanator_engine.domain.common.aop.PublicServiceMethod;
import com.djt.jukeanator_engine.domain.songplayer.dto.ServerInfoDto;
import com.djt.jukeanator_engine.domain.songplayer.dto.StreamStatusDto;

/**
 * Stream to Device: a Professional (non-commercial) customer listening, on their phone or another
 * computer, to the song their own jukebox is playing. Offered only by a Professional license, never
 * by master, and never to the jukebox computer itself (it is already playing the song). Off until
 * the administrator turns it on ({@code song-player.enable-stream-to-device}), and limited to
 * {@code song-player.max-concurrent-streams} devices streaming at once.
 *
 * <p>The Web UI's {@code <audio>} element cannot send an Authorization header, so a signed-in user
 * first gets a stream token ({@link #createStreamToken}) and the audio URL carries it.
 *
 * @author tmyers
 */
public interface SongStreamService {

  /**
   * @param remoteAddr the caller's address, for {@link ServerInfoDto#sameMachine()}
   */
  @PublicServiceMethod
  ServerInfoDto getServerInfo(String remoteAddr);

  /**
   * True when this instance's license allows Stream to Device: a Professional license, not
   * master. The administrator must still turn it on (see {@link #isStreamToDeviceAvailable()}).
   */
  @PublicServiceMethod
  boolean isStreamToDeviceLicensed();

  /**
   * True when Stream to Device can be used now: {@link #isStreamToDeviceLicensed() licensed}, and
   * turned on by the administrator ({@code song-player.enable-stream-to-device}).
   */
  @PublicServiceMethod
  boolean isStreamToDeviceAvailable();

  /**
   * A stream token for the signed-in user at {@code locationId}. Starts a stream session for this
   * device (or continues the one it already has), counted against
   * {@code song-player.max-concurrent-streams}.
   *
   * @throws StreamToDeviceDeniedException when Stream to Device is not available, the caller is
   *         the jukebox computer itself, or the limit of devices streaming has been reached
   */
  String createStreamToken(Integer locationId, String remoteAddr);

  /**
   * Ends the stream session of {@code streamToken} at once, freeing its place for another device.
   * Public: the stream token is the credential; an expired one is accepted. Does nothing for a
   * token that is not valid or whose session already ended.
   */
  @PublicServiceMethod
  void stopStream(Integer locationId, String streamToken);

  /**
   * The file of the song now playing, for a caller holding a valid stream token.
   *
   * @return the file, or null when nothing is playing (or the file is gone)
   * @throws StreamToDeviceDeniedException when Stream to Device is not available, the token is not
   *         valid for {@code locationId}, or the caller is the jukebox computer itself
   */
  @PublicServiceMethod
  File getNowPlayingFile(Integer locationId, String streamToken, String remoteAddr);

  /**
   * What to show for the video or karaoke song now playing: an .mp4 file, or the lyrics as a .cdg
   * file, for a caller holding a valid stream token.
   *
   * @return the file, or null when there is none (music, nothing playing, or still being prepared)
   * @throws StreamToDeviceDeniedException as {@link #getNowPlayingFile}
   */
  @PublicServiceMethod
  File getNowPlayingPicture(Integer locationId, String streamToken, String remoteAddr);

  /**
   * One poll by the phone app's native Stream to Device player: the jukebox's status and song,
   * and a fresh stream token when the one given expires soon. Public: the stream token is the
   * credential (the native player has no sign-in token).
   *
   * @throws StreamToDeviceDeniedException when Stream to Device is not available, the caller is
   *         the jukebox computer itself, or the token is not valid
   */
  @PublicServiceMethod
  StreamStatusDto getStreamStatus(Integer locationId, String streamToken, String remoteAddr);

  /**
   * Saves a device's Stream to Device log (Settings &gt; Stream log &gt; Send Log to Server) as a
   * text file under {@code <app.data-dir>/stream-logs}, for troubleshooting playback on phones.
   * Signed-in users only, only where Stream to Device is offered; the text is capped in size and
   * only the newest files are kept.
   *
   * @return the saved file's name
   * @throws StreamToDeviceDeniedException when Stream to Device is not available
   */
  String saveStreamLog(String logText, String userAgent, String remoteAddr);
}
