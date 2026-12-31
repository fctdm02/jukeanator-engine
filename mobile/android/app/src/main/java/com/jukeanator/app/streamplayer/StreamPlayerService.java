package com.jukeanator.app.streamplayer;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.session.MediaSession;
import androidx.media3.session.MediaSessionService;
import com.getcapacitor.JSObject;
import com.jukeanator.app.MainActivity;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Plays the jukebox's current song (Stream to Device) through Android's media service: a Media3
 * {@link MediaSessionService} with the standard media notification and lock-screen play/pause,
 * which Android keeps running with the screen off or another app in front.
 *
 * <p>It follows the jukebox by itself, without the Web UI (whose JavaScript Android slows or
 * freezes in the background): it polls {@code GET .../song-player/streamStatus?st=<token>} every
 * {@link #POLL_MS}, and every {@link #POLL_FAST_MS} near a song's end or while waiting for the
 * jukebox's next song; a new song loads {@code GET .../song-player/nowPlayingAudio} at the
 * jukebox's position. streamStatus also hands out a fresh token before the current one expires.
 *
 * <p>Pausing from the notification, the lock screen or headphones (or another app taking the
 * audio, e.g. a call) silences only this phone, and polling stops until play is pressed again,
 * which resyncs with the jukebox. The jukebox pausing or stopping pauses this phone.
 */
@OptIn(markerClass = UnstableApi.class)
public class StreamPlayerService extends MediaSessionService {

  static final String ACTION_START = "com.jukeanator.app.streamplayer.START";

  /** The running service, or null; read by {@link StreamPlayerPlugin}. Main thread only. */
  static volatile StreamPlayerService instance;
  /** Settings for a service being started (see {@link StreamPlayerPlugin#start}). */
  static volatile StreamSettings pendingSettings;

  private static final long POLL_MS = 10_000;
  private static final long POLL_FAST_MS = 1_500;
  private static final long RETRY_MS = 5_000;
  private static final long ERROR_RETRY_MS = 2_000;
  /** Poll fast when the song has at most this many seconds left. */
  private static final long NEAR_END_SECONDS = 5;
  private static final long MAX_DRIFT_MS = 2_000;
  /** After the jukebox stops, poll fast for this long: it is usually between two songs. */
  private static final long BETWEEN_SONGS_MS = 20_000;
  private static final int HTTP_TIMEOUT_MS = 8_000;

  private final Handler main = new Handler(Looper.getMainLooper());
  private final ExecutorService http = Executors.newSingleThreadExecutor();
  private final Runnable pollRunnable = this::poll;

  private ExoPlayer player;
  private MediaSession session;
  private PowerManager.WakeLock wakeLock;

  private StreamSettings settings;
  private String token;
  /** The song the player holds ({@code albumId_songId}), or null. */
  private String currentKey;
  /** The song that just ended here; wait for the jukebox's next one instead of reloading it. */
  private String endedKey;
  /** Paused by the listener (notification, lock screen, headphones, another app's audio). */
  private boolean listenerPaused;
  /**
   * The pause came from another app taking the audio (e.g. a video), not from the listener's own
   * pause button: play again when the app comes back to the front.
   */
  private boolean pausedByAudioFocusLoss;
  /** The playWhenReady this service last set, to tell its own changes from the listener's. */
  private boolean requestedPlayWhenReady;
  private boolean pollInFlight;
  private String lastJukeboxStatus;
  /** The last streamStatus answer, for {@link #position()}. */
  private JSONObject lastStatus;
  /** When the jukebox was first seen with nothing playing (elapsedRealtime), or 0. */
  private long jukeboxIdleSinceMs;

  // ── Lifecycle ──────────────────────────────────────────────────────────

  @Override
  public void onCreate() {
    super.onCreate();
    player = new ExoPlayer.Builder(this)
        .setAudioAttributes(new AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build(), /* handleAudioFocus= */ true)
        .setHandleAudioBecomingNoisy(true)
        .setWakeMode(C.WAKE_MODE_NETWORK)
        .build();
    player.addListener(new PlayerListener());
    // The Web UI shows the picture of a video; this player only needs its sound.
    player.setTrackSelectionParameters(player.getTrackSelectionParameters().buildUpon()
        .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, true).build());

    Intent open = new Intent(this, MainActivity.class)
        .setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
    PendingIntent openApp = PendingIntent.getActivity(this, 0, open,
        PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    session = new MediaSession.Builder(this, player)
        .setSessionActivity(openApp)
        .setCallback(new SessionCallback())
        .build();
    // Media3 shows the media notification and keeps the service in the foreground only for an
    // added session. A session is added when a media controller connects, and this app connects
    // none, so add it here: without this the service runs in the background, where Android
    // freezes the app and stops the service within minutes (the music stops).
    addSession(session);
    setListener(new MediaSessionService.Listener() {
      @Override
      public void onForegroundServiceStartNotAllowedException() {
        StreamPlayerLog.add("Android did not allow the player to run in the foreground");
      }
    });

    PowerManager power = (PowerManager) getSystemService(Context.POWER_SERVICE);
    wakeLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "JukeANator:StreamToDevice");
    wakeLock.setReferenceCounted(false);

    instance = this;
  }

  @Override
  public int onStartCommand(@Nullable Intent intent, int flags, int startId) {
    super.onStartCommand(intent, flags, startId);
    if (intent != null && ACTION_START.equals(intent.getAction())) {
      StreamSettings start = pendingSettings;
      pendingSettings = null;
      if (start != null) {
        startStreaming(start);
      }
    }
    return START_NOT_STICKY;
  }

  @Nullable
  @Override
  public MediaSession onGetSession(@NonNull MediaSession.ControllerInfo controllerInfo) {
    return session;
  }

  /**
   * Stays in the foreground for the moment between two songs too, while the player has ended and
   * waits for the jukebox's next song: Media3 would otherwise leave the foreground there, and
   * Android may then stop the service before the next song starts.
   */
  @Override
  public void onUpdateNotification(@NonNull MediaSession session,
      boolean startInForegroundRequired) {
    super.onUpdateNotification(session,
        startInForegroundRequired || (settings != null && !listenerPaused));
  }

  @Override
  public void onDestroy() {
    if (settings != null) {
      StreamPlayerLog.add("player service ended by Android while streaming");
    }
    instance = null;
    main.removeCallbacksAndMessages(null);
    http.shutdownNow();
    releaseWakeLock();
    if (session != null) {
      session.release();
      session = null;
    }
    if (player != null) {
      player.release();
      player = null;
    }
    super.onDestroy();
  }

  // ── Called by StreamPlayerPlugin (main thread) ─────────────────────────

  void startStreaming(StreamSettings newSettings) {
    main.post(() -> {
      if (player == null) {
        return;
      }
      boolean sameJukebox = newSettings.sameJukebox(settings);
      settings = newSettings;
      token = newSettings.token;
      if (sameJukebox) {
        // The app came back to the front or started again: keep playing, just check now.
        if (listenerPaused && pausedByAudioFocusLoss) {
          StreamPlayerLog.add("back in the app after another app took the audio: resync");
          listenerPaused = false;
          pausedByAudioFocusLoss = false;
          acquireWakeLock();
        }
        pollNow();
        return;
      }
      StreamPlayerLog.add("start: " + newSettings.serverUrl + ", location "
          + newSettings.locationId);
      currentKey = null;
      endedKey = null;
      listenerPaused = false;
      setPlayWhenReady(false);
      player.clearMediaItems();
      acquireWakeLock();
      pollNow();
    });
  }

  /** See StreamPlayerPlugin.getPosition. Main thread. */
  JSObject position() {
    JSObject result = new JSObject();
    if (player == null || settings == null) {
      return result;
    }
    if (currentKey != null && player.getPlaybackState() != Player.STATE_IDLE) {
      result.put("songKey", currentKey);
      result.put("positionMs", player.getCurrentPosition());
      result.put("playing", player.isPlaying());
    }
    if (lastStatus != null) {
      result.put("status", lastStatus);
    }
    return result;
  }

  void stopStreaming(String reason) {
    main.post(() -> {
      if (settings == null) {
        return;
      }
      StreamPlayerLog.add("stop: " + reason);
      settings = null;
      token = null;
      lastStatus = null;
      currentKey = null;
      endedKey = null;
      main.removeCallbacks(pollRunnable);
      releaseWakeLock();
      if (player != null) {
        setPlayWhenReady(false);
        player.stop();
        player.clearMediaItems();
      }
      stopSelf();
    });
  }

  /** A hint from the Web UI (e.g. the jukebox changed songs): check now rather than later. */
  void pollSoon() {
    main.post(() -> {
      if (settings != null && !listenerPaused) {
        pollNow();
      }
    });
  }

  // ── Polling the jukebox ────────────────────────────────────────────────

  private void pollNow() {
    main.removeCallbacks(pollRunnable);
    main.post(pollRunnable);
  }

  private void schedulePoll(long delayMs) {
    main.removeCallbacks(pollRunnable);
    if (settings != null && !listenerPaused) {
      main.postDelayed(pollRunnable, delayMs);
    }
  }

  private void poll() {
    if (settings == null || listenerPaused || pollInFlight) {
      return;
    }
    pollInFlight = true;
    StreamSettings forSettings = settings;
    String url = forSettings.serverUrl + "/api/locations/" + forSettings.locationId
        + "/song-player/streamStatus?st=" + encode(token);
    long sentAt = SystemClock.elapsedRealtime();
    try {
      http.execute(() -> {
        StatusResult result = fetchStatus(url);
        long receivedAt = SystemClock.elapsedRealtime();
        main.post(() -> {
          pollInFlight = false;
          if (settings != forSettings) {
            return; // stopped or restarted meanwhile
          }
          handleStatus(result, (receivedAt - sentAt) / 2);
        });
      });
    } catch (RuntimeException e) { // executor shut down
      pollInFlight = false;
    }
  }

  private void handleStatus(StatusResult result, long oneWayMs) {
    if (result.httpStatus == 403) {
      StreamPlayerLog.add("refused by the server (" + result.error + ")");
      stopStreaming("refused by the server");
      return;
    }
    if (result.json == null) {
      StreamPlayerLog.add("status check failed: " + result.error);
      schedulePoll(RETRY_MS);
      return;
    }
    JSONObject s = result.json;
    lastStatus = s;
    String newToken = optString(s, "token");
    if (newToken != null) {
      token = newToken;
      StreamPlayerLog.add("token renewed");
    }

    String status = optString(s, "status");
    String key = optString(s, "songKey");
    Long elapsed = optLong(s, "elapsedSeconds");
    Long total = optLong(s, "totalSeconds");
    if (status != null && !status.equals(lastJukeboxStatus)) {
      StreamPlayerLog.add("jukebox " + status);
      lastJukeboxStatus = status;
    }
    boolean playing = "PLAYING".equals(status);
    boolean paused = "PAUSED".equals(status);

    if (endedKey != null && (key == null || key.equals(endedKey) || !(playing || paused))) {
      // This phone finished the song a moment before the jukebox moved on.
      schedulePoll(POLL_FAST_MS);
      return;
    }
    if (key == null || !(playing || paused)) {
      if (requestedPlayWhenReady) {
        StreamPlayerLog.add("nothing playing on the jukebox: pausing");
      }
      setPlayWhenReady(false);
      // The jukebox stops for a moment between two songs: check often at first, so the next
      // song is not joined several seconds late.
      long now = SystemClock.elapsedRealtime();
      if (jukeboxIdleSinceMs == 0) {
        jukeboxIdleSinceMs = now;
      }
      schedulePoll(now - jukeboxIdleSinceMs < BETWEEN_SONGS_MS ? POLL_FAST_MS : POLL_MS);
      return;
    }
    jukeboxIdleSinceMs = 0;

    long jukeboxMs = (elapsed != null ? elapsed * 1000 : 0) + (playing ? oneWayMs : 0);
    if (!key.equals(currentKey)) {
      loadSong(s, key, jukeboxMs);
    } else if (player.getPlaybackState() == Player.STATE_READY
        // While another app holds the audio the position stands still: catching up with the
        // jukebox then would only seek again every poll. It catches up when the audio is back.
        && player.getPlaybackSuppressionReason() == Player.PLAYBACK_SUPPRESSION_REASON_NONE
        && Math.abs(player.getCurrentPosition() - jukeboxMs) > MAX_DRIFT_MS) {
      StreamPlayerLog.add("resync " + player.getCurrentPosition() / 1000 + "s to "
          + jukeboxMs / 1000 + "s");
      player.seekTo(jukeboxMs);
    }
    setPlayWhenReady(playing && !listenerPaused);

    boolean nearEnd = total != null && elapsed != null && total - elapsed <= NEAR_END_SECONDS;
    schedulePoll(nearEnd ? POLL_FAST_MS : POLL_MS);
  }

  private void loadSong(JSONObject s, String key, long positionMs) {
    String songName = optString(s, "songName");
    StreamPlayerLog.add("load " + (songName != null ? songName : key) + " at "
        + positionMs / 1000 + "s");
    currentKey = key;
    endedKey = null;

    MediaMetadata.Builder metadata = new MediaMetadata.Builder()
        .setTitle(songName)
        .setArtist(optString(s, "artistName"))
        .setAlbumTitle(optString(s, "albumName"));
    Long albumId = optLong(s, "albumId");
    if (albumId != null && settings.coverArtUrlTemplate != null) {
      metadata.setArtworkUri(
          Uri.parse(settings.coverArtUrlTemplate.replace("{albumId}", albumId.toString())));
    }
    Uri audio = Uri.parse(settings.serverUrl + "/api/locations/" + settings.locationId
        + "/song-player/nowPlayingAudio?st=" + encode(token) + "&k=" + encode(key));
    player.setMediaItem(new MediaItem.Builder()
        .setMediaId(key)
        .setUri(audio)
        .setMediaMetadata(metadata.build())
        .build(), positionMs);
    player.prepare();
  }

  private void setPlayWhenReady(boolean play) {
    requestedPlayWhenReady = play;
    if (player != null && player.getPlayWhenReady() != play) {
      player.setPlayWhenReady(play);
    }
  }

  // ── Player and session events ──────────────────────────────────────────

  private final class PlayerListener implements Player.Listener {

    @Override
    public void onPlayWhenReadyChanged(boolean playWhenReady, int reason) {
      if (playWhenReady == requestedPlayWhenReady || settings == null) {
        return; // this service's own change
      }
      requestedPlayWhenReady = playWhenReady;
      if (!playWhenReady) {
        // The listener paused: notification, lock screen, headphones unplugged, or another app
        // took the audio (e.g. a call). Silence only this phone and stop polling until play.
        listenerPaused = true;
        pausedByAudioFocusLoss =
            reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS;
        StreamPlayerLog.add("paused on the phone (" + pauseReason(reason) + ")");
        main.removeCallbacks(pollRunnable);
        releaseWakeLock();
      } else {
        // Play pressed: catch up with the jukebox.
        listenerPaused = false;
        pausedByAudioFocusLoss = false;
        StreamPlayerLog.add("play pressed on the phone: resync");
        acquireWakeLock();
        pollNow();
      }
    }

    /**
     * Another app holding the audio for a while (a call, a video, navigation directions, the
     * voice assistant) keeps this player silent without pausing it, so
     * onPlayWhenReadyChanged() does not see it.
     */
    @Override
    public void onPlaybackSuppressionReasonChanged(int reason) {
      if (settings == null) {
        return;
      }
      if (reason == Player.PLAYBACK_SUPPRESSION_REASON_NONE) {
        StreamPlayerLog.add("audio is back: resync");
        pollNow();
      } else {
        StreamPlayerLog.add("silent: " + suppressionReason(reason));
      }
    }

    @Override
    public void onPlaybackStateChanged(int playbackState) {
      if (playbackState == Player.STATE_ENDED && settings != null) {
        StreamPlayerLog.add("ended");
        endedKey = currentKey;
        currentKey = null;
        pollNow();
      }
    }

    @Override
    public void onPlayerError(@NonNull PlaybackException error) {
      if (settings == null) {
        return;
      }
      StreamPlayerLog.add("error: " + error.getErrorCodeName());
      // Start the song again where the jukebox is, shortly.
      currentKey = null;
      schedulePoll(ERROR_RETRY_MS);
    }
  }

  /** Only play and pause on the notification and lock screen: the jukebox owns the queue. */
  private static final class SessionCallback implements MediaSession.Callback {

    @NonNull
    @Override
    public MediaSession.ConnectionResult onConnect(@NonNull MediaSession session,
        @NonNull MediaSession.ControllerInfo controller) {
      Player.Commands commands = new Player.Commands.Builder()
          .addAll(Player.COMMAND_PLAY_PAUSE,
              Player.COMMAND_GET_CURRENT_MEDIA_ITEM,
              Player.COMMAND_GET_METADATA,
              Player.COMMAND_GET_TIMELINE)
          .build();
      return new MediaSession.ConnectionResult.AcceptedResultBuilder(session)
          .setAvailablePlayerCommands(commands)
          .build();
    }
  }

  private static String pauseReason(int reason) {
    switch (reason) {
      case Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST:
        return "pause pressed";
      case Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS:
        return "another app took the audio";
      case Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY:
        return "headphones disconnected";
      default:
        return "reason " + reason;
    }
  }

  private static String suppressionReason(int reason) {
    switch (reason) {
      case Player.PLAYBACK_SUPPRESSION_REASON_TRANSIENT_AUDIO_FOCUS_LOSS:
        return "another app is using the audio";
      case Player.PLAYBACK_SUPPRESSION_REASON_UNSUITABLE_AUDIO_OUTPUT:
        return "no suitable audio output";
      default:
        return "reason " + reason;
    }
  }

  // ── Helpers ────────────────────────────────────────────────────────────

  /** Keeps the CPU awake between songs, so polling does not stall with the screen off. */
  private void acquireWakeLock() {
    if (wakeLock != null && !wakeLock.isHeld()) {
      wakeLock.acquire();
    }
  }

  private void releaseWakeLock() {
    if (wakeLock != null && wakeLock.isHeld()) {
      wakeLock.release();
    }
  }

  private static final class StatusResult {
    final int httpStatus;
    final JSONObject json;
    final String error;

    StatusResult(int httpStatus, JSONObject json, String error) {
      this.httpStatus = httpStatus;
      this.json = json;
      this.error = error;
    }
  }

  /** Runs on the http thread. */
  private static StatusResult fetchStatus(String url) {
    HttpURLConnection connection = null;
    try {
      connection = (HttpURLConnection) new URL(url).openConnection();
      connection.setConnectTimeout(HTTP_TIMEOUT_MS);
      connection.setReadTimeout(HTTP_TIMEOUT_MS);
      connection.setRequestProperty("Accept", "application/json");
      int code = connection.getResponseCode();
      if (code != 200) {
        InputStream err = connection.getErrorStream();
        String body = err != null ? readAll(err) : "";
        return new StatusResult(code, null, "HTTP " + code + (body.isEmpty() ? "" : " " + body));
      }
      try (InputStream in = connection.getInputStream()) {
        return new StatusResult(code, new JSONObject(readAll(in)), null);
      }
    } catch (IOException | JSONException e) {
      return new StatusResult(0, null, e.getClass().getSimpleName() + ": " + e.getMessage());
    } finally {
      if (connection != null) {
        connection.disconnect();
      }
    }
  }

  private static String readAll(InputStream in) throws IOException {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    byte[] buffer = new byte[4096];
    int n;
    while ((n = in.read(buffer)) != -1) {
      out.write(buffer, 0, n);
    }
    return out.toString(StandardCharsets.UTF_8.name());
  }

  private static String encode(String value) {
    try {
      return URLEncoder.encode(value == null ? "" : value, StandardCharsets.UTF_8.name());
    } catch (java.io.UnsupportedEncodingException e) {
      throw new IllegalStateException(e); // UTF-8 is always supported
    }
  }

  @Nullable
  private static String optString(JSONObject json, String name) {
    return json.isNull(name) ? null : json.optString(name, null);
  }

  @Nullable
  private static Long optLong(JSONObject json, String name) {
    return json.isNull(name) ? null : json.optLong(name);
  }
}
