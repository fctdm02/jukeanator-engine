package com.djt.jukeanator_engine.domain.songlibrary.service.utils;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.net.http.HttpClient;
import java.time.Duration;
import javax.imageio.ImageIO;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import com.djt.jukeanator_engine.domain.songlibrary.exception.SongLibraryServiceException;

/**
 * @author tmyers
 */
public final class CoverArtDownloader {

  private RestClient restClient;
  private boolean isInitialized = false;

  public CoverArtDownloader() {
    super();

  }

  public void downloadCoverArt(String coverArtPath, String coverArtUrl) {

    if (!isInitialized) {
      initialize();
    }

    String errorMessage = null;
    try {

      errorMessage = "Could not fetch image from: " + coverArtUrl;
      byte[] imageBytes = restClient.get().uri(coverArtUrl).retrieve().body(byte[].class);


      // Decoded before anything is written, so a response that is not an image leaves no file.
      BufferedImage original =
          imageBytes == null ? null : ImageIO.read(new ByteArrayInputStream(imageBytes));
      if (original == null) {
        throw new SongLibraryServiceException("Not an image: " + coverArtUrl);
      }

      // Downloaded art keeps whatever format the source served (often PNG), but coverArtPath
      // is always named "cover.jpg" -- always re-encode to JPEG here (even when no resize is
      // needed) so the file's actual format matches its name/extension, which is what the sync
      // upload and the coverArt REST endpoints rely on for their Content-Type.
      errorMessage = "Could not normalize image to JPEG: " + coverArtPath;
      int targetWidth = Math.min(original.getWidth(), 500);
      int targetHeight = Math.min(original.getHeight(), 500);
      BufferedImage normalized = resizeHighQuality(original, targetWidth, targetHeight);
      ImageIO.write(normalized, "jpg", new File(coverArtPath));

    } catch (IOException ioe) {
      throw new SongLibraryServiceException(errorMessage + ", error: " + ioe.getMessage(), ioe);
    }
  }

  private void initialize() {

    // The Cover Art Archive (MusicBrainz) answers with a redirect to the image, which Java's HTTP
    // client does not follow unless told to.
    HttpClient httpClient = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL)
        .connectTimeout(Duration.ofSeconds(10)).build();
    JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
    requestFactory.setReadTimeout(Duration.ofSeconds(30));
    this.restClient = RestClient.builder().requestFactory(requestFactory).build();

    this.isInitialized = true;
  }

  public static BufferedImage resizeHighQuality(BufferedImage original, int targetWidth,
      int targetHeight) {

    BufferedImage output = new BufferedImage(targetWidth, targetHeight, BufferedImage.TYPE_INT_RGB);

    Graphics2D g2d = output.createGraphics();

    // High-quality rendering hints
    g2d.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
        RenderingHints.VALUE_INTERPOLATION_BICUBIC);
    g2d.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
    g2d.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

    g2d.drawImage(original, 0, 0, targetWidth, targetHeight, null);
    g2d.dispose();

    return output;
  }
}
