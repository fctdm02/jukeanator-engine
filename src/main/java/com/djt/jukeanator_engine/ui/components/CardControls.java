package com.djt.jukeanator_engine.ui.components;

import java.awt.Color;
import java.awt.Font;
import java.awt.GradientPaint;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JLabel;
import javax.swing.JTextField;

/** Labels, fields and buttons in the look shared by the Edit Album and Rip CD cards. */
final class CardControls {

  private CardControls() {}

  static JLabel label(String text) {
    JLabel lbl = new JLabel(text);
    lbl.setForeground(ColorTheme.get().editAlbumTextLight);
    lbl.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, LayoutTheme.get().fontSizeAdminArtist));
    return lbl;
  }

  static void styleTextField(JTextField tf) {
    tf.setBackground(ColorTheme.get().editAlbumBgDark);
    tf.setForeground(ColorTheme.get().textPrimary);
    tf.setCaretColor(ColorTheme.get().textPrimary);
    tf.setBorder(BorderFactory.createCompoundBorder(
        BorderFactory.createLineBorder(ColorTheme.get().editAlbumBorderGray, 1),
        BorderFactory.createEmptyBorder(4, 4, 4, 4)));
  }

  static void styleCheckBox(JCheckBox cb) {
    cb.setOpaque(false);
    cb.setForeground(ColorTheme.get().editAlbumTextLight);
    cb.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, LayoutTheme.get().fontSizeAdminArtist));
  }

  static JButton button(String text, java.awt.event.ActionListener action) {
    JButton btn = new JButton(text) {
      private static final long serialVersionUID = 1L;
      private boolean hovered = false;
      {
        addMouseListener(new java.awt.event.MouseAdapter() {
          public void mouseEntered(java.awt.event.MouseEvent e) {
            hovered = true;
            repaint();
          }

          public void mouseExited(java.awt.event.MouseEvent e) {
            hovered = false;
            repaint();
          }
        });
      }

      @Override
      protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        int w = getWidth(), h = getHeight();

        if (!isEnabled()) {
          g2.setColor(ColorTheme.get().editAlbumCardBg.brighter());
          g2.fillRoundRect(0, 0, w, h, 8, 8);
          g2.setColor(ColorTheme.get().editAlbumBtnDisabledBorder);
          g2.drawRoundRect(1, 1, w - 3, h - 3, 8, 8);
          g2.setFont(getFont());
          g2.setColor(ColorTheme.get().editAlbumBorderGray);
          java.awt.FontMetrics fm = g2.getFontMetrics();
          g2.drawString(getText(), (w - fm.stringWidth(getText())) / 2,
              (h - fm.getHeight()) / 2 + fm.getAscent());
          g2.dispose();
          return;
        }

        // Shared pressed motif (see PressedEffect): face and border darken, an inset shadow
        // appears and the label moves down a pixel.
        boolean pressed = PressedEffect.isPressed(this);
        Color top;
        Color bot;
        if (pressed) {
          top = PressedEffect.darken(ColorTheme.get().editAlbumGradTop);
          bot = PressedEffect.darken(ColorTheme.get().editAlbumGradBottom);
        } else if (hovered) {
          top = ColorTheme.get().editAlbumGradTop.brighter();
          bot = ColorTheme.get().editAlbumGradBottom.brighter();
        } else {
          top = ColorTheme.get().editAlbumGradTop;
          bot = ColorTheme.get().editAlbumGradBottom;
        }
        g2.setPaint(new GradientPaint(0, 0, top, 0, h, bot));
        g2.fillRoundRect(0, 0, w, h, 8, 8);
        if (pressed) {
          PressedEffect.paintInsetShadow(g2, 0, 0, w, h, 8);
        }
        g2.setColor(pressed ? PressedEffect.darken(ColorTheme.get().editAlbumAccentBlue)
            : ColorTheme.get().editAlbumAccentBlue);
        g2.setStroke(new java.awt.BasicStroke(1.2f));
        g2.drawRoundRect(1, 1, w - 3, h - 3, 8, 8);
        g2.setFont(getFont());
        g2.setColor(ColorTheme.get().textPrimary);
        java.awt.FontMetrics fm = g2.getFontMetrics();
        g2.drawString(getText(), (w - fm.stringWidth(getText())) / 2,
            (h - fm.getHeight()) / 2 + fm.getAscent() + (pressed ? 1 : 0));
        g2.dispose();
      }
    };
    btn.setFont(new Font(Font.SANS_SERIF, Font.BOLD, LayoutTheme.get().fontSizeAdminArtist));
    btn.setForeground(ColorTheme.get().textPrimary);
    btn.setContentAreaFilled(false);
    btn.setBorderPainted(false);
    btn.setFocusPainted(false);
    btn.setOpaque(false);
    btn.setCursor(KioskCursors.hand());
    btn.addActionListener(action);
    return btn;
  }
}
