package com.jukeanator.app.streamplayer;

import android.content.Context;
import android.content.Intent;
import com.getcapacitor.JSArray;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

/**
 * Stream to Device in the phone app: the Web UI (app.js, "Native player") starts and stops
 * {@link StreamPlayerService}, which plays the jukebox's current song through Android's media
 * service, so it keeps playing with the screen off or another app in front. Once started, the
 * service follows the jukebox by itself; the Web UI only hints it to resync and reads its log.
 *
 * <p>Methods: {@code start({serverUrl, locationId, token, tokenExpiresAt, coverArtUrlTemplate})},
 * {@code stop()}, {@code sync()}, {@code getPosition()} returning {@code {songKey, positionMs,
 * playing, status}} ({@code status}: the last streamStatus answer), {@code getLog()} returning {@code {entries}}, {@code clearLog()}.
 */
@CapacitorPlugin(name = "StreamPlayer")
public class StreamPlayerPlugin extends Plugin {

  @PluginMethod
  public void start(PluginCall call) {
    String serverUrl = call.getString("serverUrl");
    Integer locationId = call.getInt("locationId");
    String token = call.getString("token");
    if (serverUrl == null || serverUrl.isEmpty() || locationId == null || token == null
        || token.isEmpty()) {
      call.reject("serverUrl, locationId and token are required");
      return;
    }
    Double expiresAt = call.getDouble("tokenExpiresAt");
    StreamSettings settings = new StreamSettings(serverUrl.replaceAll("/+$", ""), locationId,
        token, expiresAt != null ? expiresAt.longValue() : 0L,
        call.getString("coverArtUrlTemplate"));

    StreamPlayerService running = StreamPlayerService.instance;
    if (running != null) {
      running.startStreaming(settings);
    } else {
      StreamPlayerService.pendingSettings = settings;
      Context context = getContext();
      try {
        context.startService(new Intent(context, StreamPlayerService.class)
            .setAction(StreamPlayerService.ACTION_START));
      } catch (RuntimeException e) {
        // e.g. not allowed while the app is in the background; the Web UI tries again when the
        // app comes back to the front.
        StreamPlayerService.pendingSettings = null;
        StreamPlayerLog.add("could not start the player service: " + e);
        call.reject("Could not start the player: " + e.getMessage());
        return;
      }
    }
    call.resolve();
  }

  @PluginMethod
  public void stop(PluginCall call) {
    StreamPlayerService.pendingSettings = null;
    StreamPlayerService running = StreamPlayerService.instance;
    if (running != null) {
      running.stopStreaming("stopped by the app");
    }
    call.resolve();
  }

  @PluginMethod
  public void sync(PluginCall call) {
    StreamPlayerService running = StreamPlayerService.instance;
    if (running != null) {
      running.pollSoon();
    }
    call.resolve();
  }

  /**
   * What plays and where, so the Web UI can show a video or karaoke lyrics in step with the sound.
   */
  @PluginMethod
  public void getPosition(PluginCall call) {
    getActivity().runOnUiThread(() -> {
      StreamPlayerService running = StreamPlayerService.instance;
      call.resolve(running != null ? running.position() : new JSObject());
    });
  }

  @PluginMethod
  public void getLog(PluginCall call) {
    JSArray entries = new JSArray();
    for (String entry : StreamPlayerLog.entries()) {
      entries.put(entry);
    }
    JSObject result = new JSObject();
    result.put("entries", entries);
    call.resolve(result);
  }

  @PluginMethod
  public void clearLog(PluginCall call) {
    StreamPlayerLog.clear();
    call.resolve();
  }
}
