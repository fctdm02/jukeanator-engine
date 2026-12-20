package com.djt.jukeanator_engine.ui.components;

import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GradientPaint;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.awt.Insets;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.ParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;
import javax.swing.BorderFactory;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JFormattedTextField;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JScrollPane;
import javax.swing.JSlider;
import javax.swing.JSpinner;
import javax.swing.JTabbedPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.ScrollPaneConstants;
import javax.swing.Scrollable;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.border.EmptyBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.plaf.basic.BasicTabbedPaneUI;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.djt.jukeanator_engine.config.settings.ApplicationSettingsCatalog;
import com.djt.jukeanator_engine.config.settings.ApplicationSettingsManager;
import com.djt.jukeanator_engine.config.settings.SettingDefinition;
import com.djt.jukeanator_engine.config.settings.SettingDefinition.ApplyMode;
import com.djt.jukeanator_engine.config.settings.SettingDefinition.Tab;
import com.djt.jukeanator_engine.config.settings.SettingsSaveResult;
import com.djt.jukeanator_engine.domain.songplayer.config.EqualizerPresets;
import com.djt.jukeanator_engine.ui.security.SwingSecurityUtil;

/**
 * The Admin screen's Settings pseudo-dialog (also shown automatically on a brand-new install):
 * one tab per {@code application.yml} section, an input control per setting, and Save / Cancel.
 * Shown as a frame overlay card, like {@link EditAlbumCard}.
 *
 * <p>
 * Save writes only the changed settings through {@link ApplicationSettingsManager#save}, which
 * applies what it can at runtime; the card then lists what was applied now and what needs a
 * restart.
 */
public class SettingsCard extends JPanel {

  private static final long serialVersionUID = 1L;
  private static final Logger log = LoggerFactory.getLogger(SettingsCard.class);

  private static final String CARD_FORM = "form";
  private static final String CARD_RESULT = "result";
  private static final String FOOTER_EDIT = "edit";
  private static final String FOOTER_DONE = "done";

  private final transient ApplicationSettingsManager settingsManager;
  private final Runnable onDismiss;
  private final transient Consumer<SettingsSaveResult> onSaved;

  private final Map<String, Editor> editors = new LinkedHashMap<>();
  private final Map<String, JLabel> fieldLabels = new LinkedHashMap<>();
  private final Map<String, JLabel> helpLabels = new LinkedHashMap<>();
  private transient Map<String, Object> loadedValues = Map.of();
  private boolean loading;

  private final JTabbedPane tabbedPane = new JTabbedPane(JTabbedPane.TOP);
  private final CardLayout bodyLayout = new CardLayout();
  private final JPanel body = new JPanel(bodyLayout);
  private final CardLayout footerLayout = new CardLayout();
  private final JPanel footerButtons = new JPanel(footerLayout);

  private JLabel lblSubHeader;
  private JLabel lblStatus;
  private JTextArea txtResult;
  private JButton btnSave;
  private JButton btnCancel;

  /**
   * @param settingsManager reads and saves the settings
   * @param onDismiss hides this card (Cancel, Escape, or OK after a save)
   * @param onSaved called on the EDT after a successful save, before the result is shown (e.g. to
   *        apply UI settings such as always-on-top)
   */
  public SettingsCard(ApplicationSettingsManager settingsManager, Runnable onDismiss,
      Consumer<SettingsSaveResult> onSaved) {

    this.settingsManager = settingsManager;
    this.onDismiss = onDismiss;
    this.onSaved = onSaved;

    setOpaque(false);
    setLayout(new GridBagLayout());
    initLayout();
  }

  /**
   * Re-reads the current settings into the controls and returns to the first tab. Call each time
   * the card is shown.
   *
   * @param firstRun shows the first-time-setup welcome text
   */
  public void reload(boolean firstRun) {

    loadedValues = settingsManager.currentValues();
    loading = true;
    try {
      loadedValues.forEach((path, value) -> {
        Editor editor = editors.get(path);
        if (editor != null) {
          editor.setValue(value);
        }
      });
    } finally {
      loading = false;
    }
    refreshEnabledState();

    lblSubHeader.setText(firstRun
        ? "Welcome to JukeANator! Review the settings for this jukebox and press Save. They can be"
            + " changed later from the Admin screen's Settings button."
        : "Changes are saved to application.yml. Most take effect right away; the rest are listed"
            + " after Save.");
    setStatus(" ", ColorTheme.get().editAlbumStatusInfo);
    selectTab(Tab.values()[0]);
    bodyLayout.show(body, CARD_FORM);
    footerLayout.show(footerButtons, FOOTER_EDIT);
    btnSave.setEnabled(true);
    btnCancel.setEnabled(true);
  }

  @Override
  protected void paintComponent(Graphics g) {
    // Dim the underlying tab content so this overlay reads as modal
    g.setColor(ColorTheme.get().editAlbumModalDim);
    g.fillRect(0, 0, getWidth(), getHeight());
    super.paintComponent(g);
  }

  // ─────────────────────────────────────────────────────────────────────────
  // LAYOUT
  // ─────────────────────────────────────────────────────────────────────────

  private void initLayout() {

    JPanel mainPanel = new JPanel(new BorderLayout(0, 10));
    mainPanel.setBackground(ColorTheme.get().editAlbumBgDark);
    mainPanel.setBorder(BorderFactory.createCompoundBorder(
        BorderFactory.createLineBorder(ColorTheme.get().editAlbumAccentBlue, 1),
        new EmptyBorder(15, 15, 15, 15)));

    // Info line (shown in the footer, above Save/Cancel, so the tabs sit at the very top)
    lblSubHeader = new JLabel(" ", SwingConstants.CENTER);
    lblSubHeader.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, LayoutTheme.get().fontSizeAdminArtist));
    lblSubHeader.setForeground(ColorTheme.get().editAlbumSearchStatusFg);

    // Body: a tabbed pane (tabs on top, one scrollable form per section), or the save result
    tabbedPane.setName(UiComponentNames.SETTINGS_TABBED_PANE);
    tabbedPane.setUI(new SettingsTabbedPaneUI());
    tabbedPane.setOpaque(false);
    tabbedPane.setFont(new Font(Font.SANS_SERIF, Font.BOLD, LayoutTheme.get().fontSizeAdminSection));
    tabbedPane.setFocusable(false);
    for (Tab tab : Tab.values()) {
      tabbedPane.addTab(tab.title(), buildTabForm(tab));
      tabbedPane.setForegroundAt(tabbedPane.getTabCount() - 1, ColorTheme.get().textPrimary);
    }
    body.setOpaque(false);
    body.add(tabbedPane, CARD_FORM);
    body.add(buildResultPanel(), CARD_RESULT);
    mainPanel.add(body, BorderLayout.CENTER);

    // Footer: status + Save/Cancel (or OK after a save)
    JPanel footer = new JPanel(new BorderLayout(0, 6));
    footer.setOpaque(false);
    lblStatus = new JLabel(" ", SwingConstants.CENTER);
    lblStatus.setName(UiComponentNames.SETTINGS_STATUS_LABEL);
    lblStatus.setFont(
        new Font(Font.SANS_SERIF, Font.BOLD, LayoutTheme.get().fontSizeAdminSection - 1));
    JPanel messages = new JPanel(new GridLayout(2, 1, 0, 2));
    messages.setOpaque(false);
    messages.add(lblSubHeader);
    messages.add(lblStatus);
    footer.add(messages, BorderLayout.NORTH);

    JPanel editButtons = new JPanel(new FlowLayout(FlowLayout.CENTER, 16, 4));
    editButtons.setOpaque(false);
    btnSave = createStyledButton("Save", e -> doSave());
    btnSave.setName(UiComponentNames.SETTINGS_SAVE_BUTTON);
    btnCancel = createStyledButton("Cancel", e -> dismiss());
    btnCancel.setName(UiComponentNames.SETTINGS_CANCEL_BUTTON);
    sizeFooterButton(btnSave);
    sizeFooterButton(btnCancel);
    editButtons.add(btnSave);
    editButtons.add(btnCancel);

    JPanel doneButtons = new JPanel(new FlowLayout(FlowLayout.CENTER, 16, 4));
    doneButtons.setOpaque(false);
    JButton btnOk = createStyledButton("OK", e -> dismiss());
    btnOk.setName(UiComponentNames.SETTINGS_OK_BUTTON);
    sizeFooterButton(btnOk);
    doneButtons.add(btnOk);

    footerButtons.setOpaque(false);
    footerButtons.add(editButtons, FOOTER_EDIT);
    footerButtons.add(doneButtons, FOOTER_DONE);
    footer.add(footerButtons, BorderLayout.CENTER);
    mainPanel.add(footer, BorderLayout.SOUTH);

    // Physical keyboard: Escape acts as Cancel (see EditAlbumCard).
    registerKeyboardAction(e -> {
      if (btnCancel.isEnabled() || bodyIsResult()) {
        dismiss();
      }
    }, KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ESCAPE, 0), WHEN_IN_FOCUSED_WINDOW);

    // Fill the whole overlay area (a fixed preferred size larger than the area would make
    // GridBagLayout fall back to the minimum size, collapsing the tab content to nothing).
    GridBagConstraints fill = new GridBagConstraints();
    fill.fill = GridBagConstraints.BOTH;
    fill.weightx = 1;
    fill.weighty = 1;
    fill.insets = new Insets(12, 12, 12, 12);
    add(mainPanel, fill);
  }

  private boolean bodyIsResult() {
    return txtResult.isShowing();
  }

  private static void sizeFooterButton(JButton button) {
    Dimension size = button.getPreferredSize();
    button.setPreferredSize(new Dimension(Math.max(140, size.width + 40), Math.max(44,
        size.height + 16)));
  }

  /** A panel that always fits the scroll pane's width (scrolling only vertically). */
  private static final class WidthTrackingPanel extends JPanel implements Scrollable {
    private static final long serialVersionUID = 1L;

    WidthTrackingPanel() {
      super(new GridBagLayout());
    }

    @Override
    public Dimension getPreferredScrollableViewportSize() {
      return getPreferredSize();
    }

    @Override
    public int getScrollableUnitIncrement(Rectangle visibleRect, int orientation, int direction) {
      return 24;
    }

    @Override
    public int getScrollableBlockIncrement(Rectangle visibleRect, int orientation,
        int direction) {
      return Math.max(24, visibleRect.height - 24);
    }

    @Override
    public boolean getScrollableTracksViewportWidth() {
      return true;
    }

    @Override
    public boolean getScrollableTracksViewportHeight() {
      return false;
    }
  }

  /** Wraps help text at a fixed width, so a long explanation never widens the form. */
  private static String wrapHelp(String text) {
    String escaped = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    return "<html><body style='width: 430px'>" + escaped + "</body></html>";
  }

  /**
   * These have no row of their own: {@link EqualizerEditor} renders them as sliders inside the
   * Volume/Equalizer row instead, so they stay available regardless of {@code player-type}.
   */
  private static final Set<String> MIXER_VOLUME_PATHS = Set.of("song-player.player-volume",
      "song-player.master-volume", "song-player.line-in-volume");

  private JComponent buildTabForm(Tab tab) {

    JPanel form = new WidthTrackingPanel();
    form.setOpaque(false);
    form.setBorder(new EmptyBorder(8, 8, 8, 8));

    GridBagConstraints gbc = new GridBagConstraints();
    gbc.anchor = GridBagConstraints.WEST;
    int row = 0;
    for (SettingDefinition definition : ApplicationSettingsCatalog.forTab(tab)) {
      Editor editor = createEditor(definition);
      editor.component().setName(UiComponentNames.SETTINGS_FIELD_PREFIX + definition.path());
      editors.put(definition.path(), editor);
      editor.onChange(() -> {
        if (!loading) {
          refreshEnabledState();
          setStatus(" ", ColorTheme.get().editAlbumStatusInfo);
        }
      });

      if (MIXER_VOLUME_PATHS.contains(definition.path())) {
        continue;
      }

      JLabel label = new JLabel(definition.label() + ":");
      label.setForeground(ColorTheme.get().editAlbumTextLight);
      label.setFont(new Font(Font.SANS_SERIF, Font.BOLD, LayoutTheme.get().fontSizeAdminSection));
      fieldLabels.put(definition.path(), label);

      gbc.gridx = 0;
      gbc.gridy = row;
      gbc.gridwidth = 1;
      gbc.weightx = 0;
      gbc.fill = GridBagConstraints.NONE;
      gbc.anchor = definition.control() == SettingDefinition.Control.EXTENSIONS
          ? GridBagConstraints.NORTHWEST
          : GridBagConstraints.WEST;
      gbc.insets = new Insets(10, 4, 0, 16);
      form.add(label, gbc);

      gbc.gridx = 1;
      gbc.weightx = 1;
      gbc.fill = editor.fillsWidth() ? GridBagConstraints.HORIZONTAL : GridBagConstraints.NONE;
      gbc.anchor = GridBagConstraints.WEST;
      gbc.insets = new Insets(10, 0, 0, 4);
      form.add(editor.component(), gbc);
      row++;

      if (definition.help() != null && !definition.help().isBlank()) {
        JLabel help = new JLabel(wrapHelp(definition.help()));
        help.setForeground(ColorTheme.get().editAlbumSearchStatusFg);
        help.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, LayoutTheme.get().fontSizeAdminArtist));
        gbc.gridx = 1;
        gbc.gridy = row;
        gbc.fill = GridBagConstraints.HORIZONTAL;
        gbc.insets = new Insets(2, 0, 0, 4);
        form.add(help, gbc);
        helpLabels.put(definition.path(), help);
        row++;
      }
    }

    // Keep the rows at the top of the scroll pane
    gbc.gridx = 0;
    gbc.gridy = row;
    gbc.weighty = 1;
    gbc.gridwidth = 2;
    gbc.fill = GridBagConstraints.BOTH;
    JPanel filler = new JPanel();
    filler.setOpaque(false);
    form.add(filler, gbc);

    JScrollPane scroll = new JScrollPane(form,
        ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED,
        ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
    scroll.setOpaque(false);
    scroll.getViewport().setOpaque(false);
    scroll.setBorder(BorderFactory.createLineBorder(ColorTheme.get().editAlbumBorderGray, 1));
    scroll.getVerticalScrollBar().setUnitIncrement(24);
    ScrollBars.apply(scroll, ColorTheme.get().editAlbumBorderGray);
    return scroll;
  }

  private JComponent buildResultPanel() {

    txtResult = new JTextArea();
    txtResult.setName(UiComponentNames.SETTINGS_RESULT_TEXT);
    txtResult.setEditable(false);
    txtResult.setLineWrap(true);
    txtResult.setWrapStyleWord(true);
    txtResult.setBackground(ColorTheme.get().editAlbumCardBg);
    txtResult.setForeground(ColorTheme.get().editAlbumTextLight);
    txtResult.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, LayoutTheme.get().fontSizeAdminSection));
    txtResult.setBorder(new EmptyBorder(12, 12, 12, 12));

    JScrollPane scroll = new JScrollPane(txtResult,
        ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED,
        ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
    scroll.setBorder(BorderFactory.createLineBorder(ColorTheme.get().editAlbumAccentBlue, 1));
    ScrollBars.apply(scroll, ColorTheme.get().editAlbumBorderGray);
    return scroll;
  }

  private void selectTab(Tab tab) {
    tabbedPane.setSelectedIndex(tab.ordinal());
  }

  /**
   * Greys out every setting whose "enabled-when" condition is not met by the edited values, and
   * hides (collapsing its row) every setting whose "visible-when" condition is not met.
   */
  private void refreshEnabledState() {

    Function<String, Object> values = path -> {
      Editor editor = editors.get(path);
      return editor != null ? editor.getValue() : loadedValues.get(path);
    };
    for (SettingDefinition definition : ApplicationSettingsCatalog.all()) {
      boolean enabled = definition.isEnabled(values);
      Editor editor = editors.get(definition.path());
      if (editor != null) {
        editor.setEnabled(enabled);
      }
      JLabel label = fieldLabels.get(definition.path());
      JLabel help = helpLabels.get(definition.path());
      boolean visible = definition.isVisible(values);

      if (editor instanceof EqualizerEditor equalizerEditor) {
        // The row holds the always-on volume sliders alongside the VLC-only EQ bands: only the EQ
        // portion hides/greys for a non-VLC player type, never the whole row (see setEnabled and
        // setEqSectionVisible on EqualizerEditor).
        equalizerEditor.setEqSectionVisible(visible);
        continue;
      }

      if (label != null) {
        label.setForeground(enabled ? ColorTheme.get().editAlbumTextLight
            : ColorTheme.get().editAlbumBtnDisabledText);
        label.setVisible(visible);
      }
      if (editor != null) {
        editor.component().setVisible(visible);
      }
      if (help != null) {
        help.setVisible(visible);
      }
    }
    revalidate();
    repaint();
  }

  // ─────────────────────────────────────────────────────────────────────────
  // ACTIONS
  // ─────────────────────────────────────────────────────────────────────────

  private void dismiss() {
    if (onDismiss != null) {
      onDismiss.run();
    }
  }

  private void doSave() {

    Map<String, Object> changed = new LinkedHashMap<>();
    editors.forEach((path, editor) -> {
      Object value = editor.getValue();
      if (!sameValue(value, loadedValues.get(path))) {
        changed.put(path, value);
      }
    });
    if (changed.isEmpty()) {
      dismiss();
      return;
    }

    btnSave.setEnabled(false);
    btnCancel.setEnabled(false);
    setStatus("Saving...", ColorTheme.get().editAlbumStatusInfo);

    SwingSecurityUtil.runAsync(() -> {
      try {
        SettingsSaveResult result = settingsManager.save(changed);
        SwingUtilities.invokeLater(() -> showSaveResult(result));
      } catch (IllegalArgumentException | IllegalStateException e) {
        SwingUtilities.invokeLater(() -> showSaveError(e.getMessage()));
      } catch (RuntimeException e) {
        log.error("Saving settings failed", e);
        SwingUtilities.invokeLater(() -> showSaveError("Saving failed: " + e.getMessage()));
      }
    });
  }

  /** Equality that treats 2 and 2.00 as the same decimal. */
  private static boolean sameValue(Object a, Object b) {
    if (a instanceof BigDecimal x && b instanceof BigDecimal y) {
      return x.compareTo(y) == 0;
    }
    return Objects.equals(a, b);
  }

  private void showSaveError(String message) {
    btnSave.setEnabled(true);
    btnCancel.setEnabled(true);
    setStatus(message, ColorTheme.get().editAlbumStatusError);
  }

  private void showSaveResult(SettingsSaveResult result) {

    if (onSaved != null) {
      try {
        onSaved.accept(result);
      } catch (RuntimeException e) {
        log.warn("Applying saved settings to the UI failed", e);
      }
    }

    if (result.labelsByMode().isEmpty()) {
      dismiss();
      return;
    }

    StringBuilder text = new StringBuilder();
    for (Map.Entry<ApplyMode, List<String>> group : result.labelsByMode().entrySet()) {
      text.append(group.getKey().heading()).append(':').append('\n');
      for (String label : group.getValue()) {
        text.append("    • ").append(label).append('\n');
      }
      text.append('\n');
    }
    if (result.applyWarning() != null) {
      text.append(result.applyWarning()).append('\n');
    }
    if (!result.notes().isEmpty()) {
      text.append('\n').append("Also needed:").append('\n');
      for (String note : result.notes()) {
        text.append("    • ").append(note).append('\n');
      }
    }
    txtResult.setText(text.toString().strip());
    txtResult.setCaretPosition(0);

    bodyLayout.show(body, CARD_RESULT);
    footerLayout.show(footerButtons, FOOTER_DONE);
    if (result.restartRequired()) {
      setStatus("Settings saved. Some changes need a restart of JukeANator.",
          ColorTheme.get().editAlbumStatusWarn);
    } else {
      setStatus("Settings saved and applied.", ColorTheme.get().editAlbumStatusSuccess);
    }
  }

  private void setStatus(String message, Color color) {
    lblStatus.setText(message == null || message.isBlank() ? " " : message);
    lblStatus.setForeground(color);
  }

  // ─────────────────────────────────────────────────────────────────────────
  // EDITORS
  // ─────────────────────────────────────────────────────────────────────────

  /** One setting's input control, holding a value of its control's Java type. */
  private interface Editor {
    JComponent component();

    Object getValue();

    void setValue(Object value);

    void setEnabled(boolean enabled);

    void onChange(Runnable listener);

    default boolean fillsWidth() {
      return false;
    }
  }

  /** Short column label for one of the {@link #MIXER_VOLUME_PATHS} embedded in the EQ row. */
  private static String mixerVolumeLabel(String path) {
    return switch (path) {
      case "song-player.master-volume" -> "Master";
      case "song-player.player-volume" -> "Player";
      case "song-player.line-in-volume" -> "Line-In";
      default -> throw new IllegalArgumentException("Not a mixer volume setting: " + path);
    };
  }

  private Editor createEditor(SettingDefinition definition) {
    return switch (definition.control()) {
      case BOOLEAN -> new BooleanEditor();
      case HOUR -> new HourEditor();
      case INT -> MIXER_VOLUME_PATHS.contains(definition.path())
          ? new IntSliderEditor(definition.min().intValue(), definition.max().intValue(),
              mixerVolumeLabel(definition.path()))
          : new IntEditor(definition.min().intValue(), definition.max().intValue());
      case DECIMAL -> new DecimalEditor((BigDecimal) definition.min(),
          (BigDecimal) definition.max(), (BigDecimal) definition.step());
      case CHOICE -> new ChoiceEditor(definition.choices());
      case CHAR -> new CharEditor();
      case TEXT -> new TextEditor(new JTextField(28));
      case SECRET -> new TextEditor(new JPasswordField(28));
      case GENERATED_SECRET -> new GeneratedSecretEditor();
      case EXTENSIONS -> new ExtensionsEditor();
      case EQUALIZER -> new EqualizerEditor(definition.min().doubleValue(),
          definition.max().doubleValue(), ApplicationSettingsCatalog.EQUALIZER_BAND_LABELS,
          (IntSliderEditor) editors.get("song-player.master-volume"),
          (IntSliderEditor) editors.get("song-player.player-volume"),
          (IntSliderEditor) editors.get("song-player.line-in-volume"));
    };
  }

  private static Font fieldFont() {
    return new Font(Font.SANS_SERIF, Font.PLAIN, LayoutTheme.get().fontSizeAdminSection);
  }

  private static void styleField(JComponent field) {
    field.setFont(fieldFont());
    field.setBackground(ColorTheme.get().editAlbumCardBg);
    field.setForeground(ColorTheme.get().textPrimary);
  }

  private static <T> JComboBox<T> comboBox(List<T> items) {
    JComboBox<T> combo = new JComboBox<>(new java.util.Vector<>(items));
    styleField(combo);
    combo.setMaximumRowCount(12);
    Dimension size = combo.getPreferredSize();
    combo.setPreferredSize(new Dimension(Math.max(160, size.width + 12), Math.max(36,
        size.height + 8)));
    return combo;
  }

  private static final class BooleanEditor implements Editor {
    private final JComboBox<String> combo = comboBox(List.of("true", "false"));

    public JComponent component() {
      return combo;
    }

    public Object getValue() {
      return Boolean.valueOf("true".equals(combo.getSelectedItem()));
    }

    public void setValue(Object value) {
      combo.setSelectedItem(Boolean.TRUE.equals(value) ? "true" : "false");
    }

    public void setEnabled(boolean enabled) {
      combo.setEnabled(enabled);
    }

    public void onChange(Runnable listener) {
      combo.addActionListener(e -> listener.run());
    }
  }

  private static final class HourEditor implements Editor {
    private final JComboBox<Integer> combo;

    HourEditor() {
      List<Integer> hours = new ArrayList<>();
      for (int hour = 0; hour < 24; hour++) {
        hours.add(hour);
      }
      combo = comboBox(hours);
      combo.setRenderer(new DefaultListCellRenderer() {
        private static final long serialVersionUID = 1L;

        @Override
        public Component getListCellRendererComponent(JList<?> list, Object value, int index,
            boolean isSelected, boolean cellHasFocus) {
          return super.getListCellRendererComponent(list,
              value instanceof Integer hour ? formatHour(hour) : value, index, isSelected,
              cellHasFocus);
        }
      });
      combo.setPreferredSize(new Dimension(200, combo.getPreferredSize().height));
    }

    static String formatHour(int hour) {
      int twelve = hour % 12 == 0 ? 12 : hour % 12;
      return String.format("%02d:00  (%d:00 %s)", hour, twelve, hour < 12 ? "AM" : "PM");
    }

    public JComponent component() {
      return combo;
    }

    public Object getValue() {
      return combo.getSelectedItem();
    }

    public void setValue(Object value) {
      int hour = value instanceof Integer i ? Math.floorMod(i, 24) : 0;
      combo.setSelectedItem(hour);
    }

    public void setEnabled(boolean enabled) {
      combo.setEnabled(enabled);
    }

    public void onChange(Runnable listener) {
      combo.addActionListener(e -> listener.run());
    }
  }

  private static JSpinner spinner(SpinnerNumberModel model, String pattern) {
    JSpinner spinner = new JSpinner(model);
    spinner.setEditor(new JSpinner.NumberEditor(spinner, pattern));
    spinner.setFont(fieldFont());
    JFormattedTextField text = ((JSpinner.DefaultEditor) spinner.getEditor()).getTextField();
    text.setColumns(7);
    styleField(text);
    text.setCaretColor(ColorTheme.get().textPrimary);
    text.setHorizontalAlignment(SwingConstants.RIGHT);
    Dimension size = spinner.getPreferredSize();
    spinner.setPreferredSize(new Dimension(Math.max(160, size.width + 30), Math.max(36,
        size.height + 8)));
    return spinner;
  }

  /** Commits typed text (an unparseable entry is reverted to the last valid value). */
  private static void commit(JSpinner spinner) {
    try {
      spinner.commitEdit();
    } catch (ParseException e) {
      ((JSpinner.DefaultEditor) spinner.getEditor()).getTextField().setValue(spinner.getValue());
    }
  }

  private static final class IntEditor implements Editor {
    private final int min;
    private final int max;
    private final JSpinner spinner;

    IntEditor(int min, int max) {
      this.min = min;
      this.max = max;
      spinner = spinner(new SpinnerNumberModel(min, min, max, 1), "#0");
    }

    public JComponent component() {
      return spinner;
    }

    public Object getValue() {
      commit(spinner);
      return ((Number) spinner.getValue()).intValue();
    }

    public void setValue(Object value) {
      int number = value instanceof Number n ? n.intValue() : min;
      spinner.setValue(Math.max(min, Math.min(max, number)));
    }

    public void setEnabled(boolean enabled) {
      spinner.setEnabled(enabled);
    }

    public void onChange(Runnable listener) {
      spinner.addChangeListener(e -> listener.run());
    }
  }

  private static final class DecimalEditor implements Editor {
    private final double min;
    private final double max;
    private final JSpinner spinner;

    DecimalEditor(BigDecimal min, BigDecimal max, BigDecimal step) {
      this.min = min.doubleValue();
      this.max = max.doubleValue();
      spinner = spinner(new SpinnerNumberModel(this.min, this.min, this.max, step.doubleValue()),
          "0.##");
    }

    public JComponent component() {
      return spinner;
    }

    public Object getValue() {
      commit(spinner);
      return BigDecimal.valueOf(((Number) spinner.getValue()).doubleValue())
          .setScale(2, RoundingMode.HALF_UP);
    }

    public void setValue(Object value) {
      double number = value instanceof Number n ? n.doubleValue() : min;
      spinner.setValue(Math.max(min, Math.min(max, number)));
    }

    public void setEnabled(boolean enabled) {
      spinner.setEnabled(enabled);
    }

    public void onChange(Runnable listener) {
      spinner.addChangeListener(e -> listener.run());
    }
  }

  private static final class ChoiceEditor implements Editor {
    private final JComboBox<String> combo;

    ChoiceEditor(List<String> choices) {
      combo = comboBox(choices);
    }

    public JComponent component() {
      return combo;
    }

    public Object getValue() {
      return combo.getSelectedItem();
    }

    public void setValue(Object value) {
      String text = value == null ? "" : value.toString();
      // An unlisted current value (e.g. a legacy "detached-vlc") is kept selectable as-is.
      if (((javax.swing.DefaultComboBoxModel<String>) combo.getModel()).getIndexOf(text) < 0
          && !text.isEmpty()) {
        combo.addItem(text);
      }
      combo.setSelectedItem(text);
    }

    public void setEnabled(boolean enabled) {
      combo.setEnabled(enabled);
    }

    public void onChange(Runnable listener) {
      combo.addActionListener(e -> listener.run());
    }
  }

  private static final class CharEditor implements Editor {
    private final JComboBox<Character> combo;

    CharEditor() {
      List<Character> keys = new ArrayList<>();
      for (char c = 'a'; c <= 'z'; c++) {
        keys.add(c);
      }
      for (char c = '0'; c <= '9'; c++) {
        keys.add(c);
      }
      combo = comboBox(keys);
    }

    public JComponent component() {
      return combo;
    }

    public Object getValue() {
      return combo.getSelectedItem();
    }

    public void setValue(Object value) {
      Character key = value instanceof Character c ? Character.toLowerCase(c) : 'a';
      if (((javax.swing.DefaultComboBoxModel<Character>) combo.getModel()).getIndexOf(key) < 0) {
        combo.addItem(key);
      }
      combo.setSelectedItem(key);
    }

    public void setEnabled(boolean enabled) {
      combo.setEnabled(enabled);
    }

    public void onChange(Runnable listener) {
      combo.addActionListener(e -> listener.run());
    }
  }

  private static final class TextEditor implements Editor {
    private final JTextField field;

    TextEditor(JTextField field) {
      this.field = field;
      styleField(field);
      field.setCaretColor(ColorTheme.get().textPrimary);
      field.setBorder(BorderFactory.createCompoundBorder(
          BorderFactory.createLineBorder(ColorTheme.get().editAlbumBorderGray, 1),
          BorderFactory.createEmptyBorder(6, 6, 6, 6)));
    }

    public JComponent component() {
      return field;
    }

    public Object getValue() {
      String text = field instanceof JPasswordField password
          ? new String(password.getPassword())
          : field.getText();
      return text.trim();
    }

    public void setValue(Object value) {
      field.setText(value == null ? "" : value.toString());
      field.setCaretPosition(0);
    }

    public void setEnabled(boolean enabled) {
      field.setEnabled(enabled);
      field.setBackground(enabled ? ColorTheme.get().editAlbumCardBg
          : ColorTheme.get().editAlbumBgDark);
    }

    public void onChange(Runnable listener) {
      field.getDocument().addDocumentListener(new DocumentListener() {
        public void insertUpdate(DocumentEvent e) {
          listener.run();
        }

        public void removeUpdate(DocumentEvent e) {
          listener.run();
        }

        public void changedUpdate(DocumentEvent e) {
          listener.run();
        }
      });
    }

    public boolean fillsWidth() {
      return true;
    }
  }

  /**
   * A text field plus a "Generate" button that fills it with a new random secret (see
   * {@link ApplicationSettingsManager#generateJwtSecret}). Not masked, so the value can be copied
   * to the other jukeboxes of a master/slave setup.
   */
  private final class GeneratedSecretEditor implements Editor {
    private final JPanel panel = new JPanel(new BorderLayout(8, 0));
    private final TextEditor text = new TextEditor(new JTextField(28));
    private final JButton generateButton;

    GeneratedSecretEditor() {
      panel.setOpaque(false);
      generateButton = createStyledButton("Generate", e -> {
        text.setValue(ApplicationSettingsManager.generateJwtSecret());
        setStatus("New JWT secret generated. Press Save to keep it; it takes effect after a"
            + " restart.", ColorTheme.get().editAlbumStatusInfo);
      });
      generateButton.setName(UiComponentNames.SETTINGS_JWT_GENERATE_BUTTON);
      generateButton.setPreferredSize(new Dimension(120, 34));
      panel.add(text.component(), BorderLayout.CENTER);
      panel.add(generateButton, BorderLayout.EAST);
    }

    public JComponent component() {
      return panel;
    }

    public Object getValue() {
      return text.getValue();
    }

    public void setValue(Object value) {
      text.setValue(value);
    }

    public void setEnabled(boolean enabled) {
      text.setEnabled(enabled);
      generateButton.setEnabled(enabled);
    }

    public void onChange(Runnable listener) {
      text.onChange(listener);
    }

    public boolean fillsWidth() {
      return true;
    }
  }

  /**
   * Check boxes for the common audio formats plus any other configured extension, and a field to
   * add any other extension the media player can play.
   */
  private final class ExtensionsEditor implements Editor {
    private final JPanel panel = new JPanel(new BorderLayout(0, 6));
    private final JPanel boxes = new JPanel(new GridLayout(0, 6, 8, 4));
    private final Map<String, JCheckBox> checkBoxes = new LinkedHashMap<>();
    private final JTextField addField = new JTextField(8);
    private final JButton addButton;
    private final List<Runnable> listeners = new ArrayList<>();

    ExtensionsEditor() {
      panel.setOpaque(false);
      boxes.setOpaque(false);
      for (String extension : ApplicationSettingsCatalog.COMMON_SONG_FILE_EXTENSIONS) {
        addCheckBox(extension, false);
      }

      JPanel addRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
      addRow.setOpaque(false);
      JLabel addLabel = new JLabel("Other extension:");
      addLabel.setForeground(ColorTheme.get().editAlbumTextLight);
      addLabel.setFont(fieldFont());
      styleField(addField);
      addField.setCaretColor(ColorTheme.get().textPrimary);
      addField.setBorder(BorderFactory.createCompoundBorder(
          BorderFactory.createLineBorder(ColorTheme.get().editAlbumBorderGray, 1),
          BorderFactory.createEmptyBorder(6, 6, 6, 6)));
      addField.addActionListener(e -> addTypedExtension());
      addButton = createStyledButton("Add", e -> addTypedExtension());
      addButton.setPreferredSize(new Dimension(80, 34));
      addRow.add(addLabel);
      addRow.add(addField);
      addRow.add(addButton);

      panel.add(boxes, BorderLayout.CENTER);
      panel.add(addRow, BorderLayout.SOUTH);
    }

    private JCheckBox addCheckBox(String extension, boolean selected) {
      JCheckBox box = new JCheckBox(extension, selected);
      box.setOpaque(false);
      box.setForeground(ColorTheme.get().editAlbumTextLight);
      box.setFont(fieldFont());
      box.setFocusPainted(false);
      box.addActionListener(e -> listeners.forEach(Runnable::run));
      checkBoxes.put(extension, box);
      boxes.add(box);
      return box;
    }

    private void addTypedExtension() {
      String extension = ApplicationSettingsManager.normalizeExtension(addField.getText());
      if (extension.isEmpty()) {
        return;
      }
      if (!extension.substring(1).matches("[a-z0-9]{1,10}")) {
        setStatus("An extension is 1-10 letters or digits, e.g. .mka",
            ColorTheme.get().editAlbumStatusError);
        return;
      }
      JCheckBox box = checkBoxes.get(extension);
      if (box == null) {
        addCheckBox(extension, true);
        boxes.revalidate();
        boxes.repaint();
      } else {
        box.setSelected(true);
      }
      addField.setText("");
      listeners.forEach(Runnable::run);
    }

    public JComponent component() {
      return panel;
    }

    public Object getValue() {
      List<String> selected = new ArrayList<>();
      checkBoxes.forEach((extension, box) -> {
        if (box.isSelected()) {
          selected.add(extension);
        }
      });
      return selected;
    }

    @SuppressWarnings("unchecked")
    public void setValue(Object value) {
      List<String> current = value instanceof List<?> list ? (List<String>) list : List.of();
      checkBoxes.values().forEach(box -> box.setSelected(false));
      for (String extension : current) {
        String normalized = ApplicationSettingsManager.normalizeExtension(extension);
        JCheckBox box = checkBoxes.get(normalized);
        if (box == null) {
          addCheckBox(normalized, true);
        } else {
          box.setSelected(true);
        }
      }
      boxes.revalidate();
    }

    public void setEnabled(boolean enabled) {
      checkBoxes.values().forEach(box -> box.setEnabled(enabled));
      addField.setEnabled(enabled);
      addButton.setEnabled(enabled);
    }

    public void onChange(Runnable listener) {
      listeners.add(listener);
    }

    public boolean fillsWidth() {
      return true;
    }
  }

  /**
   * One vertical slider with a live value readout above and a name label below: a single mixer
   * channel. Shared by the volume columns embedded in {@link EqualizerEditor} and, via
   * {@link #createEditor}, by the plain {@code song-player.*-volume} settings themselves.
   */
  private static final class IntSliderEditor implements Editor {

    private final JSlider slider;
    private final JLabel valueLabel;
    private final JPanel column = new JPanel(new BorderLayout(0, 2));
    private final List<Runnable> listeners = new ArrayList<>();

    IntSliderEditor(int min, int max, String name) {

      column.setOpaque(false);

      slider = new JSlider(JSlider.VERTICAL, min, max, min);
      slider.setOpaque(false);
      slider.setPreferredSize(new Dimension(36, 140));
      slider.setMajorTickSpacing(Math.max(1, (max - min) / 2));
      slider.setPaintTicks(true);

      valueLabel = new JLabel(String.valueOf(min), SwingConstants.CENTER);
      valueLabel.setFont(new Font(Font.SANS_SERIF, Font.PLAIN,
          LayoutTheme.get().fontSizeAdminArtist));
      valueLabel.setForeground(ColorTheme.get().editAlbumSearchStatusFg);
      slider.addChangeListener(e -> {
        valueLabel.setText(String.valueOf(slider.getValue()));
        listeners.forEach(Runnable::run);
      });

      JLabel nameLabel = new JLabel(name, SwingConstants.CENTER);
      nameLabel.setFont(new Font(Font.SANS_SERIF, Font.BOLD,
          LayoutTheme.get().fontSizeAdminArtist));
      nameLabel.setForeground(ColorTheme.get().editAlbumTextLight);

      column.add(valueLabel, BorderLayout.NORTH);
      JPanel sliderWrap = new JPanel(new FlowLayout(FlowLayout.CENTER, 0, 0));
      sliderWrap.setOpaque(false);
      sliderWrap.add(slider);
      column.add(sliderWrap, BorderLayout.CENTER);
      column.add(nameLabel, BorderLayout.SOUTH);
    }

    public JComponent component() {
      return column;
    }

    public Object getValue() {
      return slider.getValue();
    }

    public void setValue(Object value) {
      int v = value instanceof Number n ? n.intValue() : slider.getMinimum();
      slider.setValue(v);
      valueLabel.setText(String.valueOf(v));
    }

    public void setEnabled(boolean enabled) {
      slider.setEnabled(enabled);
    }

    public void onChange(Runnable listener) {
      listeners.add(listener);
    }
  }

  /**
   * One "Volume / Equalizer" row: always-visible Master/Player/Line-in volume sliders, plus,
   * right of a divider, a VLC-only preamp + 10 equalizer bands and a "Flat" button. The divider
   * and the EQ sliders hide together (see {@link #setEqSectionVisible}) when the player type is
   * not VLC; {@link #setEnabled} only greys the EQ side (the volume sliders have their own
   * {@link IntSliderEditor}, enabled independently). Value is {@code [preamp, band0, ..., band9]}.
   */
  private static final class EqualizerEditor implements Editor {

    /** Slider units per dB (sliders are integer-valued; this gives 0.5 dB steps). */
    private static final int STEPS_PER_DB = 2;

    private final JPanel panel = new JPanel(new GridBagLayout());
    private final JPanel divider = new JPanel();
    private final JPanel eqWrapper = new JPanel(new BorderLayout(0, 4));
    private final JSlider[] sliders;
    private final JLabel[] valueLabels;
    private final List<Runnable> listeners = new ArrayList<>();

    /** Shown when the sliders match no built-in preset; selecting it changes nothing. */
    private static final String CUSTOM_PRESET = "Custom";

    private final JComboBox<String> presetCombo;
    /** True while a preset sets the sliders, so each slider change does not re-sync the combo. */
    private boolean applyingPreset;
    /** True while the combo selection is set from the sliders, so it does not apply a preset. */
    private boolean syncingPresetSelection;

    EqualizerEditor(double minDb, double maxDb, List<String> bandLabels,
        IntSliderEditor masterVolume, IntSliderEditor playerVolume, IntSliderEditor lineInVolume) {

      panel.setOpaque(false);

      JPanel volumeColumns = new JPanel(new GridLayout(1, 3, 4, 0));
      volumeColumns.setOpaque(false);
      volumeColumns.add(masterVolume.component());
      volumeColumns.add(playerVolume.component());
      volumeColumns.add(lineInVolume.component());

      divider.setOpaque(true);
      divider.setBackground(ColorTheme.get().editAlbumBorderGray);
      divider.setPreferredSize(new Dimension(1, 140));

      int sliderMin = (int) Math.round(minDb * STEPS_PER_DB);
      int sliderMax = (int) Math.round(maxDb * STEPS_PER_DB);

      List<String> columnLabels = new ArrayList<>();
      columnLabels.add("Preamp");
      columnLabels.addAll(bandLabels);

      sliders = new JSlider[columnLabels.size()];
      valueLabels = new JLabel[columnLabels.size()];

      JPanel columns = new JPanel(new GridLayout(1, columnLabels.size(), 4, 0));
      columns.setOpaque(false);
      for (int i = 0; i < columnLabels.size(); i++) {

        JSlider slider = new JSlider(JSlider.VERTICAL, sliderMin, sliderMax, 0);
        slider.setOpaque(false);
        slider.setPreferredSize(new Dimension(36, 140));
        slider.setMajorTickSpacing((sliderMax - sliderMin) / 2);
        slider.setPaintTicks(true);
        int index = i;
        JLabel valueLabel = new JLabel("0.0", SwingConstants.CENTER);
        valueLabel.setFont(new Font(Font.SANS_SERIF, Font.PLAIN,
            LayoutTheme.get().fontSizeAdminArtist));
        valueLabel.setForeground(ColorTheme.get().editAlbumSearchStatusFg);
        slider.addChangeListener(e -> {
          valueLabel.setText(formatDb(slider.getValue()));
          if (!applyingPreset) {
            syncPresetSelection();
          }
          listeners.forEach(Runnable::run);
        });
        sliders[index] = slider;
        valueLabels[index] = valueLabel;

        JLabel freqLabel = new JLabel(columnLabels.get(i), SwingConstants.CENTER);
        freqLabel.setFont(new Font(Font.SANS_SERIF, Font.BOLD,
            LayoutTheme.get().fontSizeAdminArtist));
        freqLabel.setForeground(ColorTheme.get().editAlbumTextLight);

        JPanel column = new JPanel(new BorderLayout(0, 2));
        column.setOpaque(false);
        column.add(valueLabel, BorderLayout.NORTH);
        JPanel sliderWrap = new JPanel(new FlowLayout(FlowLayout.CENTER, 0, 0));
        sliderWrap.setOpaque(false);
        sliderWrap.add(slider);
        column.add(sliderWrap, BorderLayout.CENTER);
        column.add(freqLabel, BorderLayout.SOUTH);
        columns.add(column);
      }

      List<String> presetNames = new ArrayList<>();
      EqualizerPresets.ALL.forEach(preset -> presetNames.add(preset.name()));
      presetNames.add(CUSTOM_PRESET);
      presetCombo = comboBox(presetNames);
      presetCombo.setMaximumRowCount(presetNames.size());
      presetCombo.addActionListener(e -> {
        if (!syncingPresetSelection) {
          EqualizerPresets.byName((String) presetCombo.getSelectedItem())
              .ifPresent(this::applyPreset);
        }
      });
      JLabel presetLabel = new JLabel("Preset:");
      presetLabel.setFont(fieldFont());
      presetLabel.setForeground(ColorTheme.get().editAlbumTextLight);
      JPanel south = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 6));
      south.setOpaque(false);
      south.add(presetLabel);
      south.add(presetCombo);
      syncPresetSelection();

      eqWrapper.setOpaque(false);
      eqWrapper.add(columns, BorderLayout.CENTER);
      eqWrapper.add(south, BorderLayout.SOUTH);

      GridBagConstraints gbc = new GridBagConstraints();
      gbc.anchor = GridBagConstraints.NORTHWEST;
      gbc.gridy = 0;
      gbc.gridx = 0;
      gbc.insets = new Insets(0, 0, 0, 10);
      panel.add(volumeColumns, gbc);
      gbc.gridx = 1;
      gbc.insets = new Insets(0, 0, 0, 10);
      panel.add(divider, gbc);
      gbc.gridx = 2;
      gbc.insets = new Insets(0, 0, 0, 0);
      panel.add(eqWrapper, gbc);
    }

    /** Shows/hides the divider and the VLC-only EQ sliders; the volume sliders are unaffected. */
    void setEqSectionVisible(boolean visible) {
      divider.setVisible(visible);
      eqWrapper.setVisible(visible);
    }

    /** Moves the preamp and band sliders to {@code preset}; the row's listeners fire as usual. */
    private void applyPreset(EqualizerPresets.EqualizerPreset preset) {
      applyingPreset = true;
      try {
        sliders[0].setValue((int) Math.round(preset.preamp() * STEPS_PER_DB));
        for (int i = 1; i < sliders.length && i - 1 < preset.bands().size(); i++) {
          sliders[i].setValue((int) Math.round(preset.bands().get(i - 1) * STEPS_PER_DB));
        }
      } finally {
        applyingPreset = false;
      }
      syncPresetSelection();
    }

    /** Selects the preset matching the sliders, or "Custom" if none does. */
    private void syncPresetSelection() {
      if (presetCombo == null) {
        return; // still being constructed
      }
      List<Double> bands = new ArrayList<>();
      for (int i = 1; i < sliders.length; i++) {
        bands.add(sliders[i].getValue() / (double) STEPS_PER_DB);
      }
      String name = EqualizerPresets.match(sliders[0].getValue() / (double) STEPS_PER_DB, bands)
          .map(EqualizerPresets.EqualizerPreset::name).orElse(CUSTOM_PRESET);
      if (!name.equals(presetCombo.getSelectedItem())) {
        syncingPresetSelection = true;
        try {
          presetCombo.setSelectedItem(name);
        } finally {
          syncingPresetSelection = false;
        }
      }
    }

    private static String formatDb(int sliderValue) {
      double db = sliderValue / (double) STEPS_PER_DB;
      return (db > 0 ? "+" : "") + BigDecimal.valueOf(db).setScale(1, RoundingMode.HALF_UP)
          .stripTrailingZeros().toPlainString();
    }

    public JComponent component() {
      return panel;
    }

    public Object getValue() {
      List<BigDecimal> value = new ArrayList<>();
      for (JSlider slider : sliders) {
        value.add(BigDecimal.valueOf(slider.getValue() / (double) STEPS_PER_DB)
            .setScale(1, RoundingMode.HALF_UP));
      }
      return value;
    }

    public void setValue(Object value) {
      List<?> list = value instanceof List<?> l ? l : List.of();
      for (int i = 0; i < sliders.length; i++) {
        double db = i < list.size() && list.get(i) instanceof Number n ? n.doubleValue() : 0.0;
        int sliderValue = (int) Math.round(db * STEPS_PER_DB);
        sliders[i].setValue(sliderValue);
        valueLabels[i].setText(formatDb(sliderValue));
      }
    }

    /** Only the EQ-side sliders; the embedded volume sliders are enabled by their own editor. */
    public void setEnabled(boolean enabled) {
      for (JSlider slider : sliders) {
        slider.setEnabled(enabled);
      }
      presetCombo.setEnabled(enabled);
    }

    public void onChange(Runnable listener) {
      listeners.add(listener);
    }

    public boolean fillsWidth() {
      return true;
    }
  }

  // ─────────────────────────────────────────────────────────────────────────
  // BUTTONS (same look as EditAlbumCard's)
  // ─────────────────────────────────────────────────────────────────────────

  /**
   * Draws the Settings tabs as dark folder tabs (selected one in accent blue) over a filled content
   * area. Needed because the frame sets the look-and-feel's tab backgrounds to transparent
   * globally (see JukeANatorFrame#buildContentPanelTabs), which would leave the tab text
   * unreadable on this dark card.
   */
  private static final class SettingsTabbedPaneUI extends BasicTabbedPaneUI {

    @Override
    protected void installDefaults() {
      super.installDefaults();
      tabInsets = new Insets(10, 22, 10, 22);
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
  }

  private static JButton createStyledButton(String text, java.awt.event.ActionListener action) {
    JButton btn = new JButton(text) {
      private static final long serialVersionUID = 1L;

      @Override
      protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        int w = getWidth();
        int h = getHeight();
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
        boolean pressed = PressedEffect.isPressed(this);
        Color top = pressed ? PressedEffect.darken(ColorTheme.get().editAlbumGradTop)
            : ColorTheme.get().editAlbumGradTop;
        Color bottom = pressed ? PressedEffect.darken(ColorTheme.get().editAlbumGradBottom)
            : ColorTheme.get().editAlbumGradBottom;
        g2.setPaint(new GradientPaint(0, 0, top, 0, h, bottom));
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
    btn.setFont(new Font(Font.SANS_SERIF, Font.BOLD, LayoutTheme.get().fontSizeAdminSection));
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
