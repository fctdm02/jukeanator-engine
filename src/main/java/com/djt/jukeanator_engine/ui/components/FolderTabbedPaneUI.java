package com.djt.jukeanator_engine.ui.components;

import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.GradientPaint;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import javax.swing.plaf.basic.BasicTabbedPaneUI;

/**
 * Draws the tabs of the Settings and Rip CD cards as dark folder tabs (selected one in accent blue) over a filled content
 * area. Needed because the frame sets the look-and-feel's tab backgrounds to transparent
 * globally (see JukeANatorFrame#buildContentPanelTabs), which would leave the tab text
 * unreadable on this dark card.
 */
final class FolderTabbedPaneUI extends BasicTabbedPaneUI {

  private final int paddingVertical;
  private final int paddingHorizontal;

  FolderTabbedPaneUI() {
    this(10, 22);
  }

  /** @param paddingVertical space above and below a tab's title; likewise left and right of it */
  FolderTabbedPaneUI(int paddingVertical, int paddingHorizontal) {
    this.paddingVertical = paddingVertical;
    this.paddingHorizontal = paddingHorizontal;
  }

  @Override
  protected void installDefaults() {
    super.installDefaults();
    tabInsets = new Insets(paddingVertical, paddingHorizontal, paddingVertical, paddingHorizontal);
    selectedTabPadInsets = new Insets(0, 0, 0, 0);
    tabAreaInsets = new Insets(0, 0, 0, 0);
    contentBorderInsets = new Insets(1, 1, 1, 1);
  }

  @Override
  protected void paintTabBackground(Graphics g, int tabPlacement, int tabIndex, int x, int y,
      int w, int h, boolean isSelected) {
    Graphics2D g2 = (Graphics2D) g.create();
    g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
    Color top = isSelected ? ColorTheme.get().editAlbumAccentBlue
        : ColorTheme.get().editAlbumGradTop;
    Color bottom = isSelected ? ColorTheme.get().editAlbumAccentBlue.darker()
        : ColorTheme.get().editAlbumGradBottom;
    g2.setPaint(new GradientPaint(x, y, top, x, y + h, bottom));
    // Rounded top corners only: extend the rounded rect below the tab and clip it.
    g2.clipRect(x, y, w, h);
    g2.fillRoundRect(x, y, w - 2, h + 10, 10, 10);
    g2.dispose();
  }

  @Override
  protected void paintTabBorder(Graphics g, int tabPlacement, int tabIndex, int x, int y, int w,
      int h, boolean isSelected) {
    Graphics2D g2 = (Graphics2D) g.create();
    g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
    g2.setColor(ColorTheme.get().editAlbumAccentBlue);
    g2.clipRect(x, y, w, h);
    g2.drawRoundRect(x, y, w - 2, h + 10, 10, 10);
    g2.dispose();
  }

  @Override
  protected void paintFocusIndicator(Graphics g, int tabPlacement, Rectangle[] rects,
      int tabIndex, Rectangle iconRect, Rectangle textRect, boolean isSelected) {
    // No dotted focus rectangle
  }

  @Override
  protected void paintContentBorder(Graphics g, int tabPlacement, int selectedIndex) {
    Insets insets = tabPane.getInsets();
    int x = insets.left;
    int y = insets.top + calculateTabAreaHeight(tabPlacement, runCount, maxTabHeight);
    int w = tabPane.getWidth() - insets.left - insets.right;
    int h = tabPane.getHeight() - insets.bottom - y;
    g.setColor(ColorTheme.get().editAlbumCardBg);
    g.fillRect(x, y, w, h);
    g.setColor(ColorTheme.get().editAlbumAccentBlue);
    g.drawRect(x, y, w - 1, h - 1);
  }

  /** The default draws a disabled tab's text from the (transparent) tab background. */
  @Override
  protected void paintText(Graphics g, int tabPlacement, Font font, FontMetrics metrics,
      int tabIndex, String title, Rectangle textRect, boolean isSelected) {
    if (tabPane.isEnabledAt(tabIndex)) {
      super.paintText(g, tabPlacement, font, metrics, tabIndex, title, textRect, isSelected);
      return;
    }
    g.setFont(font);
    g.setColor(ColorTheme.get().editAlbumBorderGray);
    g.drawString(title, textRect.x, textRect.y + metrics.getAscent());
  }
}
