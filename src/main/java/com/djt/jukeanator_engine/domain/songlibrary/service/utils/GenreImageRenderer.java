package com.djt.jukeanator_engine.domain.songlibrary.service.utils;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import javax.imageio.ImageIO;

/**
 * Turns a full-size genre image (the same {@code <genre>.png} artwork the Swing UI's Genres screen
 * shows, typically 1254px and 2-3 MB) into a small PNG suitable for the Web/Mobile UI's genre
 * tiles: trimmed to the artwork itself (dropping its white margin, so the artwork fills a tile the
 * same size as an album cover), scaled down to a {@link #WEB_IMAGE_WIDTH}px square, with near-white
 * pixels made transparent
 * -- the same treatment {@code ImageLoader.createTransparentImage(image, true, 245)} gives these
 * images on the kiosk, so the round artwork's white corners disappear on the dark UI.
 *
 * Uses only {@link BufferedImage}/{@link ImageIO} (no {@code java.awt.Toolkit}), so it also works on
 * a headless master.
 */
public final class GenreImageRenderer {

  /** Width (and, for the square genre artwork, height) of the rendered web image. */
  public static final int WEB_IMAGE_WIDTH = 300;

  /** Pixels whose red, green and blue are all at or above this become transparent. */
  public static final int TRANSPARENCY_THRESHOLD = 245;

  private GenreImageRenderer() {
  }

  /**
   * @param source the full-size image's bytes (PNG, JPEG, ...)
   * @return the rendered web image as PNG bytes, or {@code null} if {@code source} is not a
   *         readable image
   */
  public static byte[] renderWebImage(InputStream source) throws IOException {

    BufferedImage original = ImageIO.read(source);
    if (original == null) {
      return null;
    }

    // Trim the white (or transparent) margin around the artwork, so the artwork itself fills the
    // tile -- the same size as an album cover -- rather than floating inside an invisible border.
    int[] box = artworkBounds(original);
    int srcX = box[0];
    int srcY = box[1];
    int srcW = box[2];
    int srcH = box[3];

    // Centre the trimmed artwork in a square, scaled so its longer side is WEB_IMAGE_WIDTH.
    int side = Math.min(WEB_IMAGE_WIDTH, Math.max(srcW, srcH));
    double scale = side / (double) Math.max(srcW, srcH);
    int drawW = Math.max(1, (int) Math.round(srcW * scale));
    int drawH = Math.max(1, (int) Math.round(srcH * scale));
    int dx = (side - drawW) / 2;
    int dy = (side - drawH) / 2;
    int width = side;
    int height = side;

    BufferedImage scaled = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
    Graphics2D g = scaled.createGraphics();
    try {
      g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
          RenderingHints.VALUE_INTERPOLATION_BILINEAR);
      g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
      g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
      g.drawImage(original, dx, dy, dx + drawW, dy + drawH, srcX, srcY, srcX + srcW, srcY + srcH,
          null);
    } finally {
      g.dispose();
    }

    for (int y = 0; y < height; y++) {
      for (int x = 0; x < width; x++) {
        int argb = scaled.getRGB(x, y);
        int r = (argb >> 16) & 0xFF;
        int gr = (argb >> 8) & 0xFF;
        int b = argb & 0xFF;
        if (r >= TRANSPARENCY_THRESHOLD && gr >= TRANSPARENCY_THRESHOLD
            && b >= TRANSPARENCY_THRESHOLD) {
          scaled.setRGB(x, y, argb & 0x00FFFFFF);
        }
      }
    }

    ByteArrayOutputStream out = new ByteArrayOutputStream();
    ImageIO.write(scaled, "png", out);
    return out.toByteArray();
  }

  /**
   * Finds the smallest rectangle holding every artwork pixel, that is, every pixel that is neither
   * (nearly) transparent nor near-white (the margin the kiosk also treats as background).
   *
   * @return {@code {x, y, width, height}}; the whole image if it has no artwork pixels at all
   */
  static int[] artworkBounds(BufferedImage image) {

    int w = image.getWidth();
    int h = image.getHeight();
    int minX = w;
    int minY = h;
    int maxX = -1;
    int maxY = -1;

    for (int y = 0; y < h; y++) {
      for (int x = 0; x < w; x++) {
        if (isArtworkPixel(image.getRGB(x, y))) {
          if (x < minX) {
            minX = x;
          }
          if (x > maxX) {
            maxX = x;
          }
          if (y < minY) {
            minY = y;
          }
          if (y > maxY) {
            maxY = y;
          }
        }
      }
    }

    if (maxX < 0) {
      return new int[] {0, 0, w, h};
    }
    return new int[] {minX, minY, maxX - minX + 1, maxY - minY + 1};
  }

  private static boolean isArtworkPixel(int argb) {
    int a = (argb >>> 24) & 0xFF;
    if (a < 16) {
      return false;
    }
    int r = (argb >> 16) & 0xFF;
    int g = (argb >> 8) & 0xFF;
    int b = argb & 0xFF;
    return r < TRANSPARENCY_THRESHOLD || g < TRANSPARENCY_THRESHOLD || b < TRANSPARENCY_THRESHOLD;
  }
}
