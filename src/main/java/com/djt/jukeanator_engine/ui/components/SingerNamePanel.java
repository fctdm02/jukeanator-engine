package com.djt.jukeanator_engine.ui.components;

import com.djt.jukeanator_engine.domain.songqueue.dto.AddSongToQueueRequest;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.awt.RenderingHints;
import java.util.function.Consumer;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingConstants;

/** Asks who will sing a karaoke song, with an on-screen keyboard. The name may be skipped. */
class SingerNamePanel extends JPanel {

  private static final long serialVersionUID = 1L;

  private final StringBuilder name = new StringBuilder();
  private final JLabel nameLabel = new JLabel(" ");
  private final transient Consumer<String> onName;
  private final transient Runnable onActivity;
  private final transient PhysicalKeyboardInput physicalKeyboard;

  /**
   * @param onName receives the name, or null if it was skipped
   * @param onCancel the song is not to be played after all
   * @param onActivity called for every key
   */
  SingerNamePanel(String songName, Consumer<String> onName, Runnable onCancel,
      Runnable onActivity) {

    this.onName = onName;
    this.onActivity = onActivity;
    setOpaque(false);
    setLayout(new BorderLayout());

    JPanel center = new JPanel(new GridBagLayout());
    center.setOpaque(false);
    center.add(buildForm(songName, onCancel));
    add(center, BorderLayout.CENTER);

    add(new KeyboardPanel(new KeyboardPanel.KeyboardListener() {
      @Override
      public void onCharacter(String ch) {
        append(ch);
      }

      @Override
      public void onBackspace() {
        backspace();
      }

      @Override
      public void onClear() {
        name.setLength(0);
        showName();
      }

      @Override
      public void onSpace() {
        append(" ");
      }
    }), BorderLayout.SOUTH);

    physicalKeyboard =
        new PhysicalKeyboardInput(this, () -> true, new PhysicalKeyboardInput.Target() {
          @Override
          public void type(String text) {
            append(text);
          }

          @Override
          public void backspace() {
            SingerNamePanel.this.backspace();
          }

          @Override
          public void enter() {
            finish();
          }
        });
  }

  @Override
  public void addNotify() {
    super.addNotify();
    physicalKeyboard.install();
  }

  @Override
  public void removeNotify() {
    physicalKeyboard.uninstall();
    super.removeNotify();
  }

  private JPanel buildForm(String songName, Runnable onCancel) {

    LayoutTheme lt = LayoutTheme.get();
    ColorTheme ct = ColorTheme.get();
    JPanel panel = new JPanel(new BorderLayout(0, 16)) {
      private static final long serialVersionUID = 1L;

      @Override
      protected void paintComponent(Graphics g) {
        super.paintComponent(g);
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setColor(ColorTheme.get().accentBlue);
        g2.drawRoundRect(1, 1, getWidth() - 3, getHeight() - 3, 16, 16);
        g2.dispose();
      }
    };
    panel.setBackground(ct.bgOverlayCard);
    panel.setBorder(BorderFactory.createEmptyBorder(20, 32, 20, 32));

    JPanel header = new JPanel(new GridLayout(0, 1, 0, 4));
    header.setOpaque(false);
    header.add(label("Who is singing?", Font.BOLD, lt.fontSizeLoginTitle));
    header.add(label(songName, Font.PLAIN, lt.fontSizeLoginCaption));
    panel.add(header, BorderLayout.NORTH);

    nameLabel.setName(UiComponentNames.SINGER_NAME_FIELD);
    nameLabel.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, lt.fontSizeLoginField));
    nameLabel.setForeground(ct.textPrimary);
    nameLabel.setBackground(ct.bgFieldDark);
    nameLabel.setOpaque(true);
    nameLabel.setPreferredSize(
        new Dimension(Math.round(lt.loginPanelW * 0.9f), lt.loginFieldH));
    nameLabel.setBorder(BorderFactory.createCompoundBorder(
        BorderFactory.createMatteBorder(2, 1, 1, 1, ct.accentBlue),
        BorderFactory.createEmptyBorder(8, 12, 8, 12)));
    panel.add(nameLabel, BorderLayout.CENTER);

    JPanel buttons = new JPanel(new FlowLayout(FlowLayout.CENTER, 16, 0));
    buttons.setOpaque(false);
    buttons.add(button("OK", UiComponentNames.SINGER_NAME_OK_BUTTON, this::finish));
    buttons.add(
        button("Skip", UiComponentNames.SINGER_NAME_SKIP_BUTTON, () -> onName.accept(null)));
    buttons.add(button("Cancel", UiComponentNames.SINGER_NAME_CANCEL_BUTTON, onCancel));
    panel.add(buttons, BorderLayout.SOUTH);
    return panel;
  }

  private static JLabel label(String text, int style, int size) {
    JLabel label = new JLabel(text != null ? text : "", SwingConstants.CENTER);
    label.setForeground(ColorTheme.get().textPrimary);
    label.setFont(new Font(Font.SANS_SERIF, style, size));
    return label;
  }

  private static JButton button(String text, String name, Runnable action) {
    JButton button = ButtonFactory.createNavigationButton(text);
    button.setName(name);
    button.addActionListener(e -> action.run());
    return button;
  }

  private void finish() {
    onName.accept(AddSongToQueueRequest.cleanSingerName(name.toString()));
  }

  private void append(String text) {
    int room = AddSongToQueueRequest.MAX_SINGER_NAME_LENGTH - name.length();
    if (room > 0) {
      name.append(text, 0, Math.min(room, text.length()));
    }
    showName();
  }

  private void backspace() {
    if (!name.isEmpty()) {
      name.deleteCharAt(name.length() - 1);
    }
    showName();
  }

  private void showName() {
    nameLabel.setText(name.isEmpty() ? " " : name.toString());
    onActivity.run();
  }
}
