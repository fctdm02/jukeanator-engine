package com.djt.jukeanator_engine.ui.components;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.image.BufferedImage;
import org.junit.jupiter.api.Test;

class VideoWindowTitleTest {

  private final FontMetrics metrics = new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB)
      .createGraphics().getFontMetrics(new Font(Font.SANS_SERIF, Font.BOLD, 16));

  @Test
  void theSingerFollowsTheSong() {
    assertEquals("Crazy", VideoWindow.titleWithSinger(metrics, "Crazy", null, 1000));
    assertEquals("Crazy (Tom)", VideoWindow.titleWithSinger(metrics, "Crazy", "Tom", 1000));
  }

  @Test
  void aLongTitleKeepsItsSinger() {
    String shown = VideoWindow.titleWithSinger(metrics, "Long Song Name ".repeat(9), "Tom", 200);
    assertTrue(shown.startsWith("Long") && shown.endsWith("... (Tom)"), shown);
    assertTrue(metrics.stringWidth(shown) <= 200, shown);
  }

  @Test
  void aLongSingerNameKeepsTheSong() {
    String shown = VideoWindow.titleWithSinger(metrics, "Crazy", "W".repeat(40), 200);
    assertTrue(shown.startsWith("Crazy (W") && shown.endsWith("..."), shown);
    assertTrue(metrics.stringWidth(shown) <= 200, shown);
  }
}
