package com.djt.jukeanator_engine.ui.components;

import com.djt.jukeanator_engine.domain.songlibrary.dto.SongDto;
import com.djt.jukeanator_engine.domain.songlibrary.model.MediaType;
import com.djt.jukeanator_engine.domain.songqueue.dto.SongQueueEntryDto;
import com.djt.jukeanator_engine.domain.videokaraoke.VideoScreen;
import java.awt.AWTEvent;
import java.awt.Canvas;
import java.awt.Component;
import java.awt.GraphicsConfiguration;
import java.awt.GraphicsDevice;
import java.awt.GraphicsEnvironment;
import java.awt.Toolkit;
import java.awt.event.AWTEventListener;
import java.awt.event.MouseEvent;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import javax.swing.ImageIcon;
import javax.swing.JFrame;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Shows the {@link VideoWindow} on the right display at the right time. Exists only while videos or
 * karaoke can be played. With a second display the window stays there; with one display it covers
 * the main screen while a video plays, as {@link VideoCoverPolicy} decides. Everything except
 * {@link #prepare} runs on the EDT.
 */
class VideoScreenController implements VideoScreen {

  private static final Logger log = LoggerFactory.getLogger(VideoScreenController.class);

  /** What this class needs to know about, and do to, the main window. */
  interface Host {

    JFrame frame();

    boolean isSecondDisplayWanted();

    /** True while something is on the main screen that a video must not cover. */
    boolean isCoverBlocked();

    boolean isHibernating();

    boolean isScreenSaverShowing();

    ImageIcon screenSaverCover();

    /** The song actually playing now, per the player, or null; reconciled against every tick. */
    SongDto nowPlayingSong();

    void hideScreenSaver();

    /** The "Show Video" button on the main screen. */
    void setShowVideoAvailable(boolean available);
  }

  private static final int TICK_MS = 1_000;
  private static final int DISPLAY_CHECK_TICKS = 5;
  private static final int SCREEN_SAVER_MOVE_TICKS = 30;
  private static final long PREPARE_TIMEOUT_SECONDS = 3;

  /**
   * Between two queued songs the player reports "nothing playing" for a moment. Waiting this long
   * before believing it keeps the main screen from flashing up between two videos.
   */
  private static final int SONG_END_DELAY_MS = 1_500;

  private final Host host;
  private final ImageLoader imageLoader;
  private final VideoCoverPolicy policy = new VideoCoverPolicy(System.currentTimeMillis());
  private final Timer ticker = new Timer(TICK_MS, e -> tick());
  private final Timer songEndTimer = new Timer(SONG_END_DELAY_MS, e -> applySong(null));
  private final AWTEventListener activityListener = this::onInput;

  private VideoWindow window;
  private GraphicsDevice secondDisplay;
  /** The second display was unplugged while a video played on it. */
  private boolean secondDisplayGone;
  private SongDto song;
  private List<SongQueueEntryDto> queue = List.of();
  private static final int MAX_SINGERS = 200;
  /** Who sings each karaoke song seen in the queue lately, since a song leaves it to play. */
  private final Map<String, String> singers = new LinkedHashMap<>() {
    private static final long serialVersionUID = 1L;

    @Override
    protected boolean removeEldestEntry(Map.Entry<String, String> eldest) {
      return size() > MAX_SINGERS;
    }
  };
  private int ticks;
  private boolean closed;

  VideoScreenController(Host host, ImageLoader imageLoader) {

    this.host = host;
    this.imageLoader = imageLoader;
    songEndTimer.setRepeats(false);
    Toolkit.getDefaultToolkit().addAWTEventListener(activityListener, AWTEvent.MOUSE_EVENT_MASK
        | AWTEvent.MOUSE_WHEEL_EVENT_MASK | AWTEvent.KEY_EVENT_MASK);
    secondDisplay = findSecondDisplay();
    log.info("Video screen: {}", describeDisplay());
    ticker.start();
    update();
  }

  /** Removes the window; the controller cannot be used again. */
  void close() {

    closed = true;
    ticker.stop();
    songEndTimer.stop();
    Toolkit.getDefaultToolkit().removeAWTEventListener(activityListener);
    host.setShowVideoAvailable(false);
    if (window != null) {
      window.dispose();
      window = null;
    }
  }

  // ── VideoScreen ───────────────────────────────────────────────────────────

  @Override
  public Canvas prepare(SongDto nextSong) {

    CompletableFuture<Canvas> canvas = new CompletableFuture<>();
    SwingUtilities.invokeLater(() -> {
      try {
        if (closed) {
          canvas.complete(null);
          return;
        }
        // No video is playing at this point, even if two follow each other.
        checkDisplays(true);
        applySong(nextSong);
        ensureWindow();
        canvas.complete(window.canvas());
      } catch (RuntimeException e) {
        canvas.completeExceptionally(e);
      }
    });
    try {
      return canvas.get(PREPARE_TIMEOUT_SECONDS, TimeUnit.SECONDS);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return null;
    } catch (Exception e) {
      log.error("The video screen is not available; playing the sound only", e);
      return null;
    }
  }

  private String singerOf(SongDto song) {
    return song != null ? singers.get(songKey(song)) : null;
  }

  private static String songKey(SongDto song) {
    return song.albumId() + "_" + song.songId();
  }

  // ── What the main window reports ──────────────────────────────────────────

  void setNowPlaying(SongDto nowPlaying) {

    if (nowPlaying != null) {
      applySong(nowPlaying);
    } else if (song != null && !songEndTimer.isRunning()) {
      songEndTimer.restart();
    }
  }

  void setQueue(List<SongQueueEntryDto> queue) {
    this.queue = queue;
    for (SongQueueEntryDto entry : queue) {
      if (entry.song() != null && entry.song().mediaType() == MediaType.KARAOKE) {
        singers.put(songKey(entry.song()), entry.singerName());
      }
    }
    if (window != null) {
      window.setQueue(queue);
    }
  }

  /** The settings, hibernation or screensaver changed. */
  void refresh() {
    checkDisplays(!policy.isVideoPlaying());
    update();
  }

  /** Changing the owner's always-on-top state changes this window's too. */
  void pinOnTop() {
    if (window != null) {
      window.setAlwaysOnTop(true);
    }
  }

  void showVideo() {
    policy.showVideo();
    update();
  }

  void showHome() {
    policy.showHome(System.currentTimeMillis());
    update();
  }

  /** On one display the screensaver must not cover a video, nor start behind it. */
  boolean isScreenSaverBlocked() {
    return secondDisplay == null && policy.isVideoPlaying();
  }

  // ── Internals ─────────────────────────────────────────────────────────────

  private void onInput(AWTEvent event) {

    int id = event.getID();
    // Not mere pointer movement: showing or hiding a window under the pointer reports that too.
    if (id == MouseEvent.MOUSE_ENTERED || id == MouseEvent.MOUSE_EXITED) {
      return;
    }
    if (window != null && event.getSource() instanceof Component component
        && (component == window || SwingUtilities.isDescendingFrom(component, window))) {
      return;
    }
    policy.activity(System.currentTimeMillis());
  }

  private void applySong(SongDto newSong) {

    songEndTimer.stop();
    song = newSong;
    policy.setVideoPlaying(newSong != null && newSong.mediaType().hasPicture());
    if (window != null) {
      window.setSong(newSong, singerOf(newSong));
    }
    update();
  }

  private void tick() {

    ticks++;
    reconcileNowPlaying();
    if (ticks % DISPLAY_CHECK_TICKS == 0) {
      checkDisplays(!policy.isVideoPlaying());
    }
    if (ticks % SCREEN_SAVER_MOVE_TICKS == 0 && window != null) {
      window.moveScreenSaverCover();
    }
    update();
  }

  /**
   * Catches up with the player if a playback-started/stopped event was ever missed or arrived out
   * of order (e.g. a stale {@code songEndTimer} firing after a new song already replaced it): on
   * every tick, compares what this screen shows against what is actually playing, and applies the
   * real song if they disagree instead of waiting for the next event to self-correct.
   */
  private void reconcileNowPlaying() {
    SongDto actual = host.nowPlayingSong();
    if (!java.util.Objects.equals(actual, song)) {
      setNowPlaying(actual);
    }
  }

  /**
   * Changes to another display if one was plugged in or out, or the setting changed. The window is
   * replaced, since Java misplaces one that moves to a display with another scale, and VLC cannot
   * follow it: while a video plays the change waits for the end of the song.
   */
  private void checkDisplays(boolean mayReplaceWindow) {

    GraphicsDevice found = findSecondDisplay();
    secondDisplayGone = secondDisplay != null && found == null && host.isSecondDisplayWanted();
    if (found == secondDisplay || !mayReplaceWindow) {
      return;
    }
    secondDisplay = found;
    secondDisplayGone = false;
    log.info("Video screen: {}", describeDisplay());
    if (window != null) {
      window.dispose();
      window = null;
    }
  }

  private void update() {

    if (closed) {
      return;
    }
    if (secondDisplay != null) {
      updateSecondDisplay();
    } else {
      updateSingleDisplay();
    }
  }

  private void updateSecondDisplay() {

    ensureWindow();
    VideoWindow.Mode mode;
    if (host.isHibernating()) {
      mode = VideoWindow.Mode.BLANK;
    } else if (policy.isVideoPlaying()) {
      mode = VideoWindow.Mode.VIDEO;
    } else if (host.isScreenSaverShowing()) {
      window.setScreenSaverCover(host.screenSaverCover());
      mode = VideoWindow.Mode.SCREEN_SAVER;
    } else {
      mode = VideoWindow.Mode.MUSIC;
    }
    window.setMode(mode);
    window.setShowHomeVisible(false);
    host.setShowVideoAvailable(false);
    // The system moves the window of an unplugged display onto the main one.
    show(!secondDisplayGone);
  }

  private void updateSingleDisplay() {

    boolean video = policy.isVideoPlaying() && !host.isHibernating();
    if (video && host.isScreenSaverShowing()) {
      host.hideScreenSaver();
    }
    boolean cover = policy.update(System.currentTimeMillis(),
        host.isHibernating() || host.isCoverBlocked());
    if (cover) {
      ensureWindow();
      window.setMode(VideoWindow.Mode.VIDEO);
      window.setShowHomeVisible(true);
    }
    show(cover);
    host.setShowVideoAvailable(video && !cover);
  }

  private void show(boolean visible) {
    if (window != null && window.isVisible() != visible) {
      window.setVisible(visible);
    }
  }

  private void ensureWindow() {

    GraphicsConfiguration display = (secondDisplay != null ? secondDisplay
        : GraphicsEnvironment.getLocalGraphicsEnvironment().getDefaultScreenDevice())
            .getDefaultConfiguration();
    if (window == null) {
      window = new VideoWindow(host.frame(), display, imageLoader, this::showHome);
      window.setSong(song, singerOf(song));
      window.setQueue(queue);
      window.setMode(policy.isVideoPlaying() ? VideoWindow.Mode.VIDEO : VideoWindow.Mode.MUSIC);
    }
    if (!secondDisplayGone) {
      window.ready(display.getBounds());
    }
  }

  private GraphicsDevice findSecondDisplay() {

    if (!host.isSecondDisplayWanted()) {
      return null;
    }
    GraphicsEnvironment environment = GraphicsEnvironment.getLocalGraphicsEnvironment();
    GraphicsDevice main = environment.getDefaultScreenDevice();
    for (GraphicsDevice device : environment.getScreenDevices()) {
      // A display that mirrors the main one has the same bounds.
      if (device != main && !device.getDefaultConfiguration().getBounds()
          .intersects(main.getDefaultConfiguration().getBounds())) {
        return device;
      }
    }
    return null;
  }

  private String describeDisplay() {
    return secondDisplay == null ? "the main display, while a video plays"
        : "second display " + secondDisplay.getIDstring() + " "
            + secondDisplay.getDefaultConfiguration().getBounds();
  }
}
