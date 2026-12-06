package com.djt.jukeanator_engine.ui.components;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridBagLayout;
import java.awt.RenderingHints;
import java.util.function.Consumer;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.SwingConstants;
import javax.swing.Timer;
import javax.swing.border.EmptyBorder;
import com.djt.jukeanator_engine.domain.songlibrary.dto.AuthenticateForAdminPanelRequest;
import com.djt.jukeanator_engine.domain.songlibrary.service.SongLibraryService;
import com.djt.jukeanator_engine.domain.songlibrary.service.utils.AdminPasswordAuthenticator;

/**
 * Full-screen overlay card that prompts for admin credentials via the shared {@link KeyboardPanel}
 * on-screen keyboard, or a physical keyboard when one is attached (see {@link #physicalKeyboard}).
 *
 * <p>
 * Lifecycle:
 * <ol>
 * <li>Shown via
 * {@link com.djt.jukeanator_engine.ui.components.JukeANatorFrame#showLoginToAdminPanelCard()} when
 * the user clicks the Credits panel.</li>
 * <li>On successful authentication with a real password the {@code onSuccess} runnable is invoked
 * (switches to the Admin tab).</li>
 * <li>On successful authentication with the first-use default password, {@code
 * onMustChangePassword} is invoked instead, so the caller can show a forced password-change
 * screen.</li>
 * <li>On Cancel or timeout the {@code onDismiss} runnable is invoked (returns to the previous
 * card).</li>
 * </ol>
 *
 * <p>
 * The area outside the credential fields and keyboard is painted with the same screen gradient used
 * by {@link AddSongToQueueCard}.
 */
public class LoginToAdminPanelCard extends JPanel {

  private static final long serialVersionUID = 1L;

  // ── Field focus ───────────────────────────────────────────────────────────
  private enum ActiveField {
    USERNAME, PASSWORD
  }

  private ActiveField activeField = ActiveField.USERNAME;

  // ── State ─────────────────────────────────────────────────────────────────
  private final StringBuilder usernameBuffer = new StringBuilder();
  private final StringBuilder passwordBuffer = new StringBuilder();

  private JLabel usernameLabel;
  /** Display-only (keyboard input goes to {@link #passwordBuffer}); masks itself, with a peek. */
  private PeekPasswordField passwordField;
  private JLabel errorLabel;

  private int secondsRemaining = LayoutTheme.get().overlayTimeoutSeconds;
  private Timer countdownTimer;
  private final JLabel timeoutLabel = new JLabel();
  private final JProgressBar timeoutBar =
      new JProgressBar(0, LayoutTheme.get().overlayTimeoutSeconds);

  // ── Dependencies ──────────────────────────────────────────────────────────
  private final SongLibraryService songLibraryService;
  private final Runnable onSuccess;
  private final Runnable onDismiss;
  private final Consumer<String> onMustChangePassword;
  private final KeyboardPanel keyboardPanel;

  /**
   * Physical keyboard input (a keyboard attached during PC setup or manual testing): characters go
   * to the active field, Tab / Shift+Tab and the arrows switch fields, Enter logs in, Ctrl+V pastes.
   * Every other keystroke is consumed so typing the bill-acceptor or card-reader key (e.g. the 'a'
   * in "admin") never adds credits; only Escape passes through to the frame's admin-bypass binding.
   * Unlike the on-screen keyboard, physical typing never auto-advances from the username field, so
   * a habitual Tab after the username does not send focus back to it.
   */
  private final PhysicalKeyboardInput physicalKeyboard = new PhysicalKeyboardInput(this,
      () -> true, new PhysicalKeyboardInput.Target() {
        @Override
        public void type(String text) {
          activeBuffer().append(text);
          syncLabels();
          resetTimeout();
        }

        @Override
        public void backspace() {
          StringBuilder buf = activeBuffer();
          if (buf.length() > 0)
            buf.deleteCharAt(buf.length() - 1);
          syncLabels();
          resetTimeout();
        }

        @Override
        public void enter() {
          attemptLogin();
        }

        @Override
        public void moveField(int delta) {
          activeField =
              activeField == ActiveField.USERNAME ? ActiveField.PASSWORD : ActiveField.USERNAME;
          refreshFieldBorders();
          resetTimeout();
        }
      }, e -> e.getKeyCode() == java.awt.event.KeyEvent.VK_ESCAPE);

  // ─────────────────────────────────────────────────────────────────────────
  // CONSTRUCTOR
  // ─────────────────────────────────────────────────────────────────────────

  /**
   * @param songLibraryService used to call {@code authenticateForAdminPanel}
   * @param onSuccess runnable executed when authentication succeeds with a real (non-default)
   *        password
   * @param onDismiss runnable executed on Cancel or timeout
   * @param onMustChangePassword invoked, with the lower-cased account name ("admin" or "owner"),
   *        when authentication succeeded because the default password was used -- the caller must
   *        show a forced password-change screen instead of granting Admin access
   */
  public LoginToAdminPanelCard(SongLibraryService songLibraryService, Runnable onSuccess,
      Runnable onDismiss, Consumer<String> onMustChangePassword) {

    this.songLibraryService = songLibraryService;
    this.onSuccess = onSuccess;
    this.onDismiss = onDismiss;
    this.onMustChangePassword = onMustChangePassword;

    setOpaque(false);
    setLayout(new BorderLayout());

    // ── Content area ──────────────────────────────────────────────────────
    JPanel center = new JPanel(new GridBagLayout());
    center.setOpaque(false);
    center.add(buildCredentialPanel());

    // ── Keyboard ──────────────────────────────────────────────────────────
    keyboardPanel = new KeyboardPanel(new KeyboardPanel.KeyboardListener() {
      @Override
      public void onCharacter(String ch) {
        activeBuffer().append(ch);
        syncLabels();
        checkAndAdvanceFocus();
      }

      @Override
      public void onBackspace() {
        StringBuilder buf = activeBuffer();
        if (buf.length() > 0)
          buf.deleteCharAt(buf.length() - 1);
        syncLabels();
      }

      @Override
      public void onClear() {
        activeBuffer().setLength(0);
        syncLabels();
      }

      @Override
      public void onSpace() {
        activeBuffer().append(' ');
        syncLabels();
        checkAndAdvanceFocus();
      }
    });

    add(center, BorderLayout.CENTER);
    add(keyboardPanel, BorderLayout.SOUTH);

    // ── Countdown timer ───────────────────────────────────────────────────
    countdownTimer = new Timer(1000, e -> {
      secondsRemaining--;
      updateTimeout();
      if (secondsRemaining <= 0) {
        cancel();
      }
    });
    countdownTimer.start();
  }

  /** Must be called when the card is removed from view so the timer doesn't leak. */
  public void dismiss() {
    countdownTimer.stop();
    hidePassword();
    physicalKeyboard.uninstall();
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

  /**
   * Handles Cancel and timeout: stops the countdown before dismissing, so a timer left running
   * cannot keep calling {@code onDismiss} every second and close whatever overlay is shown later.
   */
  private void cancel() {
    countdownTimer.stop();
    hidePassword();
    physicalKeyboard.uninstall();
    onDismiss.run();
  }

  /** Restarts the countdown after user interaction. */
  private void resetTimeout() {
    secondsRemaining = LayoutTheme.get().overlayTimeoutSeconds;
    updateTimeout();
  }

  /** Called whenever this card is shown — restarts the countdown. */
  public void onShown() {
    secondsRemaining = LayoutTheme.get().overlayTimeoutSeconds;
    updateTimeout();
    if (!countdownTimer.isRunning())
      countdownTimer.start();
  }

  // ─────────────────────────────────────────────────────────────────────────
  // CREDENTIAL PANEL
  // ─────────────────────────────────────────────────────────────────────────

  /**
   * Builds the centred panel containing the title, username / password fields, the Login / Cancel
   * buttons, and the timeout bar.
   */
  private JPanel buildCredentialPanel() {

    JPanel panel = new JPanel(new BorderLayout()) {
      private static final long serialVersionUID = 1L;

      @Override
      protected void paintComponent(Graphics g) {
        super.paintComponent(g);
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        // Accent-blue rounded border — matches AddSongToQueueCard border style
        g2.setColor(ColorTheme.get().accentBlue);
        g2.drawRoundRect(1, 1, getWidth() - 3, getHeight() - 3, 16, 16);
        g2.dispose();
      }
    };
    panel.setPreferredSize(
        new Dimension(LayoutTheme.get().loginPanelW, LayoutTheme.get().loginPanelH));
    panel.setBackground(ColorTheme.get().bgOverlayCard);
    panel.setOpaque(true);
    panel.setBorder(BorderFactory.createEmptyBorder(24, 32, 20, 32));

    // Title
    JLabel title = new JLabel("Admin Panel Login", SwingConstants.CENTER);
    title.setForeground(ColorTheme.get().loginTitleColor);
    title.setFont(new Font(Font.SANS_SERIF, Font.BOLD, LayoutTheme.get().fontSizeLoginTitle));
    title.setBorder(new EmptyBorder(0, 0, 16, 0));
    panel.add(title, BorderLayout.NORTH);

    // Fields + buttons
    JPanel body = new JPanel(new BorderLayout(0, 12));
    body.setOpaque(false);

    body.add(buildFieldsPanel(), BorderLayout.CENTER);
    body.add(buildButtonRow(), BorderLayout.SOUTH);

    panel.add(body, BorderLayout.CENTER);

    // Timeout strip
    panel.add(buildTimeoutStrip(), BorderLayout.SOUTH);

    return panel;
  }

  /** Two labelled text-display fields (Username and Password). */
  private JPanel buildFieldsPanel() {

    JPanel fields = new JPanel(new java.awt.GridLayout(2, 1, 0, 10));
    fields.setOpaque(false);

    // Username
    JPanel userRow = buildFieldRow("USERNAME:", false);
    fields.add(userRow);

    // Password
    JPanel passRow = buildFieldRow("PASSWORD:", true);
    fields.add(passRow);

    return fields;
  }

  /**
   * Builds a single labelled field row.
   *
   * @param labelText caption shown to the left of the field
   * @param isPassword when {@code true} this field receives the password display label and clicking
   *        it switches focus to PASSWORD
   */
  private JPanel buildFieldRow(String labelText, boolean isPassword) {

    JPanel row = new JPanel(new BorderLayout(12, 0));
    row.setOpaque(false);

    JLabel caption = new JLabel(labelText);
    caption.setForeground(ColorTheme.get().textSecondary);
    caption.setFont(new Font(Font.SANS_SERIF, Font.BOLD, LayoutTheme.get().fontSizeLoginCaption));
    caption.setPreferredSize(
        new Dimension(LayoutTheme.get().loginCaptionW, LayoutTheme.get().loginFieldH));
    caption.setHorizontalAlignment(SwingConstants.RIGHT);

    JComponent field = isPassword ? buildPasswordField() : new JLabel();
    field.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, LayoutTheme.get().fontSizeLoginField));
    field.setForeground(ColorTheme.get().textPrimary);
    field.setBackground(ColorTheme.get().bgFieldDark);
    field.setOpaque(true);
    field.setBorder(BorderFactory.createCompoundBorder(
        BorderFactory.createMatteBorder(2, 1, 1, 1, ColorTheme.get().textPrimary),
        BorderFactory.createEmptyBorder(8, 12, 8, 12)));
    field.setPreferredSize(new Dimension(100, LayoutTheme.get().loginFieldH));

    // Tap the field to switch keyboard focus to it
    field.setCursor(KioskCursors.text());
    field.addMouseListener(new java.awt.event.MouseAdapter() {
      @Override
      public void mouseReleased(java.awt.event.MouseEvent e) {
        if (!TouchInput.isTap(e))
          return;
        activeField = isPassword ? ActiveField.PASSWORD : ActiveField.USERNAME;
        refreshFieldBorders();
        // Reset timeout on interaction
        secondsRemaining = LayoutTheme.get().overlayTimeoutSeconds;
        updateTimeout();
      }
    });

    row.add(caption, BorderLayout.WEST);

    if (isPassword) {
      field.setName(UiComponentNames.LOGIN_PASSWORD_FIELD);
    } else {
      usernameLabel = (JLabel) field;
      field.setName(UiComponentNames.LOGIN_USERNAME_FIELD);
      // Username is active by default
      field.setBorder(BorderFactory.createCompoundBorder(
          BorderFactory.createMatteBorder(2, 1, 1, 1, ColorTheme.get().accentBlue),
          BorderFactory.createEmptyBorder(8, 12, 8, 12)));
    }

    row.add(field, BorderLayout.CENTER);
    return row;
  }

  // ─────────────────────────────────────────────────────────────────────────
  // PASSWORD PEEK
  // ─────────────────────────────────────────────────────────────────────────

  /**
   * Builds the password display: a non-editable, non-focusable {@link PeekPasswordField} (the
   * on-screen keyboard fills {@link #passwordBuffer}) with the peek eye inside its right edge.
   */
  private PeekPasswordField buildPasswordField() {
    passwordField = new PeekPasswordField();
    passwordField.setEditable(false);
    passwordField.setFocusable(false);
    passwordField.setOnPeekPressed(() -> {
      // Reset timeout on interaction
      secondsRemaining = LayoutTheme.get().overlayTimeoutSeconds;
      updateTimeout();
    });
    return passwordField;
  }

  /** Masks the password again if the peek icon is currently revealing it. */
  private void hidePassword() {
    if (passwordField != null)
      passwordField.conceal();
  }

  /** Login / Cancel buttons and error label row. */
  private JPanel buildButtonRow() {

    // Error / feedback label
    errorLabel = new JLabel(" ", SwingConstants.CENTER);
    errorLabel.setName(UiComponentNames.LOGIN_ERROR_LABEL);
    errorLabel.setForeground(ColorTheme.get().loginError);
    errorLabel
        .setFont(new Font(Font.SANS_SERIF, Font.BOLD, LayoutTheme.get().fontSizeAdminSection));

    JButton loginBtn = createActionButton("Login", () -> attemptLogin());
    loginBtn.setName(UiComponentNames.LOGIN_LOGIN_BUTTON);
    JButton cancelBtn = createActionButton("Cancel", this::cancel);
    cancelBtn.setName(UiComponentNames.LOGIN_CANCEL_BUTTON);

    JPanel buttons = new JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.CENTER, 20, 0));
    buttons.setOpaque(false);
    buttons.add(loginBtn);
    buttons.add(cancelBtn);

    JPanel row = new JPanel(new BorderLayout(0, 6));
    row.setOpaque(false);
    row.add(errorLabel, BorderLayout.NORTH);
    row.add(buttons, BorderLayout.CENTER);
    return row;
  }

  /** Timeout progress bar + label strip along the bottom of the credential panel. */
  private JPanel buildTimeoutStrip() {

    JPanel strip = new JPanel(new BorderLayout(8, 0));
    strip.setOpaque(false);
    strip.setBorder(new EmptyBorder(10, 0, 0, 0));

    timeoutBar.setValue(LayoutTheme.get().overlayTimeoutSeconds);
    timeoutBar.setForeground(ColorTheme.get().accentBlue);
    timeoutBar.setOpaque(false);
    timeoutBar.setBorderPainted(false);
    timeoutBar.setStringPainted(false);

    timeoutLabel.setName(UiComponentNames.LOGIN_TIMEOUT_LABEL);
    timeoutLabel.setForeground(ColorTheme.get().textSecondary);
    timeoutLabel
        .setFont(new Font(Font.SANS_SERIF, Font.PLAIN, LayoutTheme.get().fontSizeTimeoutLabel));

    updateTimeout();

    strip.add(timeoutBar, BorderLayout.CENTER);
    strip.add(timeoutLabel, BorderLayout.EAST);
    return strip;
  }

  // ─────────────────────────────────────────────────────────────────────────
  // ACTION BUTTON (shared gradient style)
  // ─────────────────────────────────────────────────────────────────────────

  private JButton createActionButton(String text, Runnable action) {

    JButton button = new JButton(text) {
      private static final long serialVersionUID = 1L;
      private boolean hovered = false;

      {
        addMouseListener(new java.awt.event.MouseAdapter() {
          @Override
          public void mouseEntered(java.awt.event.MouseEvent e) {
            hovered = true;
            repaint();
          }

          @Override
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
        ButtonFactory.paintNavButtonBackground(g2, this, hovered);
        g2.dispose();
        ButtonFactory.paintLabelShifted(g, this, super::paintComponent);
      }
    };

    button.setFont(new Font(Font.SANS_SERIF, Font.BOLD, LayoutTheme.get().fontSizeLoginBtn));
    button.setForeground(ColorTheme.get().textPrimary);
    button.setContentAreaFilled(false);
    button.setBorderPainted(false);
    button.setFocusPainted(false);
    // Not focusable, so a physical Space / Enter never "clicks" whichever button was clicked last.
    button.setFocusable(false);
    button.setOpaque(false);
    button.setPreferredSize(
        new Dimension(LayoutTheme.get().loginActionBtnW, LayoutTheme.get().loginActionBtnH));
    button.setCursor(KioskCursors.hand());
    button.addActionListener(e -> action.run());
    return button;
  }

  // ─────────────────────────────────────────────────────────────────────────
  // AUTHENTICATION
  // ─────────────────────────────────────────────────────────────────────────

  private void attemptLogin() {
    // Reset timeout on explicit login attempt
    secondsRemaining = LayoutTheme.get().overlayTimeoutSeconds;
    updateTimeout();

    String username = usernameBuffer.toString();
    String password = passwordBuffer.toString();

    try {
      Boolean result = songLibraryService
          .authenticateForAdminPanel(new AuthenticateForAdminPanelRequest(username, password));
      if (Boolean.TRUE.equals(result)) {
        countdownTimer.stop();
        hidePassword();
        physicalKeyboard.uninstall();
        if (AdminPasswordAuthenticator.DEFAULT_PASSWORD.equals(password)) {
          // Logged in with the first-use default -- force a change before granting Admin access.
          onMustChangePassword.accept(username.toLowerCase());
        } else {
          onSuccess.run();
        }
      } else {
        errorLabel.setText("Invalid credentials. Please try again.");
        // Bad userid, bad password, or both — clear both fields, reset the
        // keyboard to its default state, and send focus back to username.
        usernameBuffer.setLength(0);
        passwordBuffer.setLength(0);
        hidePassword();
        syncLabels();
        keyboardPanel.resetMode();
        activeField = ActiveField.USERNAME;
        refreshFieldBorders();
      }
    } catch (Exception ex) {
      errorLabel.setText("Authentication error. Please try again.");
    }
  }

  // ─────────────────────────────────────────────────────────────────────────
  // HELPERS
  // ─────────────────────────────────────────────────────────────────────────

  /** Returns the buffer that currently has keyboard focus. */
  private StringBuilder activeBuffer() {
    return activeField == ActiveField.USERNAME ? usernameBuffer : passwordBuffer;
  }

  /**
   * Checks if the username has reached 5 characters and auto-advances focus to the password field.
   */
  private void checkAndAdvanceFocus() {
    if (activeField == ActiveField.USERNAME && usernameBuffer.length() == 5) {
      activeField = ActiveField.PASSWORD;
      refreshFieldBorders();
    }
  }

  /** Syncs display labels from the internal buffers. */
  private void syncLabels() {
    if (usernameLabel != null) {
      String u = usernameBuffer.toString();
      usernameLabel.setText(u.isEmpty() ? " " : u);
    }
    if (passwordField != null) {
      // The field masks the text itself unless its peek icon is revealing it
      passwordField.setText(passwordBuffer.toString());
    }
  }

  /** Highlights the active field's border with the accent colour. */
  private void refreshFieldBorders() {
    if (usernameLabel != null) {
      Color borderColor = (activeField == ActiveField.USERNAME) ? ColorTheme.get().accentBlue
          : ColorTheme.get().textPrimary;
      usernameLabel.setBorder(BorderFactory.createCompoundBorder(
          BorderFactory.createMatteBorder(2, 1, 1, 1, borderColor),
          BorderFactory.createEmptyBorder(8, 12, 8, 12)));
    }
    if (passwordField != null) {
      Color borderColor = (activeField == ActiveField.PASSWORD) ? ColorTheme.get().accentBlue
          : ColorTheme.get().textPrimary;
      passwordField.setBorder(BorderFactory.createCompoundBorder(
          BorderFactory.createMatteBorder(2, 1, 1, 1, borderColor),
          BorderFactory.createEmptyBorder(8, 12, 8, 12)));
    }
  }

  private void updateTimeout() {
    timeoutBar.setValue(secondsRemaining);
    timeoutLabel.setText("Closes in " + secondsRemaining + "s");
  }
}
