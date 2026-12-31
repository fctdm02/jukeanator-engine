package com.djt.jukeanator_engine.ui.components;

import com.djt.jukeanator_engine.domain.songlibrary.dto.SongDto;
import com.djt.jukeanator_engine.domain.songqueue.dto.SongQueueEntryDto;
import java.awt.Canvas;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GraphicsConfiguration;
import java.awt.Image;
import java.awt.LinearGradientPaint;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.geom.Point2D;
import java.util.List;
import java.util.Random;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JPanel;
import javax.swing.JWindow;

/**
 * The full-screen window for videos and karaoke, on the second display or over the main screen: the
 * picture, the song playing now, and the queue. During music it shows the cover art in place of the
 * picture. It never takes the keyboard focus, so the bill acceptor and card reader keys still reach
 * the main window.
 */
class VideoWindow extends JWindow {

  private static final long serialVersionUID = 1L;

  enum Mode {
    VIDEO, MUSIC, SCREEN_SAVER, BLANK
  }

  private static final int SCREEN_SAVER_COVER = 350;

  private final transient ImageLoader imageLoader;
  private final Canvas canvas = new Canvas();
  private final CoverPanel coverPanel = new CoverPanel();
  private final QueueList queueList = new QueueList();
  private final NowPlayingBar nowPlayingBar = new NowPlayingBar();
  private final ScreenSaverPanel screenSaverPanel = new ScreenSaverPanel();
  private final JButton showHomeButton;

  private Mode mode = Mode.MUSIC;
  private transient SongDto song;
  private String singerName;
  private transient List<SongQueueEntryDto> queue = List.of();

  VideoWindow(JFrame owner, GraphicsConfiguration display, ImageLoader imageLoader,
      Runnable onShowHome) {

    super(owner, display);
    this.imageLoader = imageLoader;

    setFocusableWindowState(false);
    setAlwaysOnTop(true);

    canvas.setBackground(Color.BLACK);
    canvas.setIgnoreRepaint(true);

    showHomeButton = ButtonFactory.createNavigationButton("Show Home");
    showHomeButton.setName(UiComponentNames.VIDEO_SHOW_HOME_BUTTON);
    showHomeButton.addActionListener(e -> onShowHome.run());

    JPanel content = new JPanel(null) {
      private static final long serialVersionUID = 1L;

      @Override
      public void doLayout() {
        layoutParts(getWidth(), getHeight());
      }

      @Override
      protected void paintComponent(Graphics g) {
        paintBackground(g, getWidth(), getHeight(), mode == Mode.BLANK);
      }
    };
    content.add(canvas);
    content.add(coverPanel);
    content.add(queueList);
    nowPlayingBar.setLayout(null);
    nowPlayingBar.add(showHomeButton);
    content.add(nowPlayingBar);
    content.add(screenSaverPanel);
    setContentPane(content);
    applyMode();
  }

  /** What VLC draws on. The window must be displayable, see {@link #ready}. */
  Canvas canvas() {
    return canvas;
  }

  /** Creates the native window, still hidden, on the given display. */
  void ready(Rectangle bounds) {
    if (!bounds.equals(getBounds())) {
      setBounds(bounds);
    }
    if (!isDisplayable()) {
      addNotify();
    }
    validate();
  }

  void setMode(Mode mode) {
    if (this.mode != mode) {
      this.mode = mode;
      applyMode();
    }
  }

  Mode mode() {
    return mode;
  }

  void setShowHomeVisible(boolean visible) {
    if (showHomeButton.isVisible() != visible) {
      showHomeButton.setVisible(visible);
      nowPlayingBar.repaint();
    }
  }

  /** @param singerName who sings it, or null */
  void setSong(SongDto song, String singerName) {
    this.song = song;
    this.singerName = singerName;
    coverPanel.repaint();
    nowPlayingBar.repaint();
  }

  void setQueue(List<SongQueueEntryDto> queue) {
    this.queue = List.copyOf(queue);
    queueList.repaint();
  }

  /** The cover shown by the main screen's screensaver. */
  void setScreenSaverCover(ImageIcon cover) {
    if (screenSaverPanel.cover != cover) {
      screenSaverPanel.cover = cover;
      screenSaverPanel.move();
    }
  }

  private void applyMode() {
    boolean normal = mode == Mode.VIDEO || mode == Mode.MUSIC;
    canvas.setVisible(mode == Mode.VIDEO);
    coverPanel.setVisible(mode == Mode.MUSIC);
    queueList.setVisible(normal);
    nowPlayingBar.setVisible(normal);
    screenSaverPanel.setVisible(mode == Mode.SCREEN_SAVER);
    if (mode == Mode.SCREEN_SAVER) {
      screenSaverPanel.move();
    }
    getContentPane().revalidate();
    getContentPane().repaint();
  }

  /**
   * Landscape: picture on the left, queue on the right, now playing below. Portrait: picture on top,
   * queue below it, now playing at the bottom. VLC keeps the video's own shape inside the canvas.
   */
  private void layoutParts(int w, int h) {

    int barHeight = Math.max(70, Math.min(w, h) / 7);
    int gap = Math.max(6, Math.min(w, h) / 100);
    Rectangle picture;
    if (w >= h) {
      int queueWidth = Math.max(200, w / 4);
      picture = new Rectangle(0, 0, w - queueWidth - gap, h - barHeight - gap);
      queueList.setBounds(w - queueWidth, 0, queueWidth, h - barHeight - gap);
    } else {
      picture = new Rectangle(0, 0, w, w * 3 / 4);
      queueList.setBounds(0, picture.height + gap, w, h - picture.height - barHeight - 2 * gap);
    }
    canvas.setBounds(picture);
    coverPanel.setBounds(picture);
    nowPlayingBar.setBounds(0, h - barHeight, w, barHeight);
    screenSaverPanel.setBounds(0, 0, w, h);

    int buttonHeight = barHeight * 6 / 10;
    int buttonWidth = Math.max(150, buttonHeight * 3);
    showHomeButton.setFont(showHomeButton.getFont().deriveFont((float) buttonHeight * 0.36f));
    showHomeButton.setBounds(w - buttonWidth - barHeight / 5, (barHeight - buttonHeight) / 2,
        buttonWidth, buttonHeight);
  }

  private static void paintBackground(Graphics g, int w, int h, boolean blank) {

    Graphics2D g2 = (Graphics2D) g.create();
    g2.setColor(blank ? Color.BLACK : ColorTheme.get().appBgBase);
    g2.fillRect(0, 0, w, h);
    if (!blank && w > 0 && h > 0) {
      g2.setPaint(new LinearGradientPaint(new Point2D.Float(0, 0), new Point2D.Float(w, h),
          ColorTheme.get().appGradFractions(), ColorTheme.get().appGradColors()));
      g2.fillRect(0, 0, w, h);
    }
    g2.dispose();
  }

  private static Graphics2D smooth(Graphics g) {
    Graphics2D g2 = (Graphics2D) g.create();
    g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
    g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,
        RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
    return g2;
  }

  /** Draws {@code text} at the baseline {@code y}, shortened with "..." to {@code width}. */
  private static void drawText(Graphics2D g2, String text, int x, int y, int width) {

    if (text != null) {
      g2.drawString(fit(g2.getFontMetrics(), text, "", width), x, y);
    }
  }

  /** The song's name with its singer's after it, as on the phone's video screen: "Crazy (Tom)". */
  private static void drawTitle(Graphics2D g2, SongDto song, String singerName, int x, int y,
      int width) {

    if (song.songName() != null) {
      g2.drawString(titleWithSinger(g2.getFontMetrics(), song.songName(), singerName, width), x, y);
    }
  }

  /** A title too long for the width loses the end of the song's name, not the singer's. */
  static String titleWithSinger(FontMetrics metrics, String songName, String singerName,
      int width) {

    if (singerName == null) {
      return fit(metrics, songName, "", width);
    }
    String singer = " (" + singerName + ")";
    // A very long singer name is cut instead, so that it cannot push out the name of the song.
    return metrics.stringWidth(singer) <= width / 2 ? fit(metrics, songName, singer, width)
        : fit(metrics, songName + singer, "", width);
  }

  /** {@code text} and then {@code end}, with {@code text} shortened to fit the width. */
  private static String fit(FontMetrics metrics, String text, String end, int width) {

    String shown = text;
    while (!shown.isEmpty()
        && metrics.stringWidth((shown.equals(text) ? shown : shown + "...") + end) > width) {
      shown = shown.substring(0, shown.length() - 1).stripTrailing();
    }
    return (shown.equals(text) ? shown : shown + "...") + end;
  }

  private static Font font(int style, int size) {
    return new Font(Font.SANS_SERIF, style, Math.max(10, size));
  }

  private Image cover(SongDto of, int size) {
    ImageIcon icon =
        of != null ? imageLoader.loadFilesystemImage(of.coverArtPath(), size, size) : null;
    return icon != null ? icon.getImage() : null;
  }

  /** The cover art of the song playing now, or the logo between songs. */
  private class CoverPanel extends JPanel {

    private static final long serialVersionUID = 1L;

    CoverPanel() {
      setOpaque(false);
    }

    @Override
    protected void paintComponent(Graphics g) {

      Graphics2D g2 = smooth(g);
      int size = Math.min(getWidth(), getHeight()) * 8 / 10;
      if (size > 0) {
        Image image = cover(song, size);
        if (image == null) {
          int width = getWidth() / 2;
          image = imageLoader.loadImage("JukeANatorLogo.png", width, width / 3).getImage();
        }
        g2.drawImage(image, (getWidth() - image.getWidth(null)) / 2,
            (getHeight() - image.getHeight(null)) / 2, null);
      }
      g2.dispose();
    }
  }

  private class NowPlayingBar extends JPanel {

    private static final long serialVersionUID = 1L;

    NowPlayingBar() {
      setOpaque(false);
    }

    @Override
    protected void paintComponent(Graphics g) {

      Graphics2D g2 = smooth(g);
      int h = getHeight();
      g2.setColor(ColorTheme.get().bgFieldDark);
      g2.fillRect(0, 0, getWidth(), h);
      if (song != null) {
        int pad = h / 10;
        int art = h - 2 * pad;
        Image image = cover(song, art);
        int x = 2 * pad;
        if (image != null) {
          g2.drawImage(image, x, pad, null);
          x += art + 2 * pad;
        }
        int width = (showHomeButton.isVisible() ? showHomeButton.getX() : getWidth()) - x - 2 * pad;
        g2.setFont(font(Font.BOLD, h * 16 / 100));
        g2.setColor(ColorTheme.get().accentBlue);
        drawText(g2, "NOW PLAYING", x, h * 26 / 100, width);
        g2.setFont(font(Font.BOLD, h * 26 / 100));
        g2.setColor(ColorTheme.get().textPrimary);
        drawTitle(g2, song, singerName, x, h * 57 / 100, width);
        g2.setFont(font(Font.PLAIN, h * 20 / 100));
        g2.setColor(ColorTheme.get().textSecondary);
        drawText(g2, song.artistName(), x, h * 84 / 100, width);
      }
      g2.dispose();
    }
  }

  private class QueueList extends JPanel {

    private static final long serialVersionUID = 1L;

    QueueList() {
      setOpaque(false);
    }

    @Override
    protected void paintComponent(Graphics g) {

      Graphics2D g2 = smooth(g);
      int row = Math.max(44, Math.min(VideoWindow.this.getWidth(),
          VideoWindow.this.getHeight()) / 13);
      int pad = row / 5;
      int width = getWidth() - 2 * pad;
      g2.setFont(font(Font.BOLD, row * 34 / 100));
      g2.setColor(ColorTheme.get().accentBlue);
      drawText(g2, queue.isEmpty() ? "QUEUE IS EMPTY" : "UP NEXT", pad, row * 60 / 100, width);
      int y = row;
      for (SongQueueEntryDto entry : queue) {
        if (y + row > getHeight()) {
          break;
        }
        g2.setColor(ColorTheme.get().bgFrostedGlassRest);
        g2.fillRoundRect(pad / 2, y + 2, getWidth() - pad, row - 4, 8, 8);
        g2.setFont(font(Font.BOLD, row * 34 / 100));
        g2.setColor(ColorTheme.get().textPrimary);
        drawTitle(g2, entry.song(), entry.singerName(), pad, y + row * 44 / 100, width);
        g2.setFont(font(Font.PLAIN, row * 28 / 100));
        g2.setColor(ColorTheme.get().textSecondary);
        drawText(g2, entry.song().artistName(), pad, y + row * 80 / 100, width);
        y += row;
      }
      g2.dispose();
    }
  }

  /** The main screensaver's cover art, in a place that changes with each cover and each move. */
  private static class ScreenSaverPanel extends JPanel {

    private static final long serialVersionUID = 1L;
    private final Random random = new Random();
    private transient ImageIcon cover;
    private double x;
    private double y;

    ScreenSaverPanel() {
      setOpaque(false);
    }

    void move() {
      x = random.nextDouble();
      y = random.nextDouble();
      repaint();
    }

    @Override
    protected void paintComponent(Graphics g) {
      if (cover != null) {
        g.drawImage(cover.getImage(), (int) (x * Math.max(0, getWidth() - SCREEN_SAVER_COVER)),
            (int) (y * Math.max(0, getHeight() - SCREEN_SAVER_COVER)), null);
      }
    }
  }

  void moveScreenSaverCover() {
    screenSaverPanel.move();
  }
}
