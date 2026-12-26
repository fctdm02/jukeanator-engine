package com.djt.jukeanator_engine.ui.components;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.awt.Image;
import java.awt.Insets;
import java.io.File;
import java.util.List;
import javax.imageio.ImageIO;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.SwingConstants;
import javax.swing.border.EmptyBorder;
import com.djt.jukeanator_engine.domain.songlibrary.dto.AlbumDto;
import com.djt.jukeanator_engine.domain.songlibrary.dto.AlbumMetadataDto;
import com.djt.jukeanator_engine.domain.songlibrary.dto.DownloadAlbumCoverArtRequest;
import com.djt.jukeanator_engine.domain.songlibrary.service.SongLibraryService;

// ─────────────────────────────────────────────────────────────────────────
// CONSTRUCTOR
// ─────────────────────────────────────────────────────────────────────────
public class EditAlbumCard extends JPanel {

  private static final long serialVersionUID = 1L;

  // ── Palette — sourced from ColorTheme.get() ──────────────────────────────

  private final SongLibraryService songLibraryService;
  private List<AlbumDto> invalidAlbumsList;
  private int currentAlbumIndex = -1;
  private AlbumDto currentAlbum;

  // ── UI Components ────────────────────────────────────────────────────────
  private JLabel lblTopHeader;

  // Left Panel: Current Properties Components
  private JLabel lblCurrentCoverArt;
  private JTextField tfReleaseDate;
  private JTextField tfRecordLabel;
  private JCheckBox chbHasExplicit;

  // Right Panel: Internet Search
  private AlbumMetadataSearchPanel searchPanel;

  // Navigation Buttons (Invalid Metadata Albums)
  private JButton btnPrevAlbum;
  private JButton btnNextAlbum;

  // Global Actions Buttons
  private JButton btnUpdateMeta;
  private JButton btnDownloadArt;

  // Inline status banner (replaces JOptionPane popups)
  private JLabel lblGlobalStatus;

  // Called when the Cancel button is pressed — pops back to the AdminPanel.
  private final Runnable onDismiss;

  // ─────────────────────────────────────────────────────────────────────────
  // CONSTRUCTOR
  // ─────────────────────────────────────────────────────────────────────────
  public EditAlbumCard(SongLibraryService songLibraryService, AlbumDto selectedAlbum,
      List<AlbumDto> invalidAlbumsList, Runnable onDismiss) {
    this.songLibraryService = songLibraryService;
    this.invalidAlbumsList = invalidAlbumsList;
    this.currentAlbum = selectedAlbum;
    this.onDismiss = onDismiss;

    if (invalidAlbumsList != null && selectedAlbum != null) {
      this.currentAlbumIndex = invalidAlbumsList.indexOf(selectedAlbum);
    }

    setOpaque(false);
    setLayout(new java.awt.GridBagLayout());
    initLayout();
    populateAlbumData();
  }

  /**
   * Re-targets this card at a (possibly different) selected album, e.g. when re-shown from the
   * Admin panel. Resets all transient search state and refreshes the displayed fields.
   */
  public void editAlbum(AlbumDto selectedAlbum, List<AlbumDto> invalidAlbumsList) {
    this.invalidAlbumsList = invalidAlbumsList;
    this.currentAlbum = selectedAlbum;
    if (invalidAlbumsList != null && selectedAlbum != null) {
      this.currentAlbumIndex = invalidAlbumsList.indexOf(selectedAlbum);
    } else {
      this.currentAlbumIndex = -1;
    }
    setStatus(null, ColorTheme.get().editAlbumStatusInfo);
    populateAlbumData();
  }

  @Override
  protected void paintComponent(Graphics g) {
    // Dim the underlying tab content so this overlay reads as modal
    g.setColor(ColorTheme.get().editAlbumModalDim);
    g.fillRect(0, 0, getWidth(), getHeight());
    super.paintComponent(g);
  }

  private void setStatus(String message, Color color) {
    if (lblGlobalStatus == null)
      return;
    if (message == null || message.isBlank()) {
      lblGlobalStatus.setText(" ");
    } else {
      lblGlobalStatus.setText(message);
    }
    lblGlobalStatus.setForeground(color);
  }

  private void evaluateButtonStates() {
    if (btnUpdateMeta == null || btnDownloadArt == null) {
      return;
    }
    btnUpdateMeta.setEnabled(
        !searchPanel.getReleaseDate().isEmpty() || !searchPanel.getRecordLabel().isEmpty());
    btnDownloadArt.setEnabled(!searchPanel.getCoverArtUrl().isEmpty());
  }

  private void initLayout() {
    JPanel mainPanel = new JPanel(new BorderLayout());
    mainPanel.setBackground(ColorTheme.get().editAlbumBgDark);
    mainPanel.setBorder(new EmptyBorder(15, 15, 15, 15));

    // 1. Header & Album Master Navigation Block
    JPanel topContainer = new JPanel(new BorderLayout());
    topContainer.setOpaque(false);
    topContainer.setBorder(new EmptyBorder(0, 0, 10, 0));

    lblTopHeader = new JLabel("Editing Album Metadata", SwingConstants.CENTER);
    lblTopHeader.setName(UiComponentNames.EDIT_ALBUM_HEADER_LABEL);
    lblTopHeader.setFont(new Font(Font.SANS_SERIF, Font.BOLD, LayoutTheme.get().fontSizeNavBtn));
    lblTopHeader.setForeground(ColorTheme.get().editAlbumTextLight);
    topContainer.add(lblTopHeader, BorderLayout.CENTER);

    JPanel albumNavPanel = new JPanel(new FlowLayout(FlowLayout.CENTER, 10, 0));
    albumNavPanel.setOpaque(false);
    btnPrevAlbum = CardControls.button("< Prev Album", e -> navigateAlbum(-1));
    btnNextAlbum = CardControls.button("Next Album >", e -> navigateAlbum(1));
    btnPrevAlbum.setName(UiComponentNames.EDIT_ALBUM_PREV_ALBUM_BUTTON);
    btnNextAlbum.setName(UiComponentNames.EDIT_ALBUM_NEXT_ALBUM_BUTTON);
    albumNavPanel.add(btnPrevAlbum);
    albumNavPanel.add(btnNextAlbum);
    topContainer.add(albumNavPanel, BorderLayout.SOUTH);

    mainPanel.add(topContainer, BorderLayout.NORTH);

    // 2. Central Content splitting Base Data and Internet Lookup
    JPanel centerSplitPanel = new JPanel(new GridLayout(1, 2, 15, 0));
    centerSplitPanel.setOpaque(false);

    // ==========================================
    // LEFT PANEL: CURRENT PROPERTIES (Read-Only)
    // ==========================================
    JPanel leftPanel = new JPanel();
    leftPanel.setLayout(new BoxLayout(leftPanel, BoxLayout.Y_AXIS));
    leftPanel.setBackground(ColorTheme.get().editAlbumCardBg);
    leftPanel.setBorder(BorderFactory.createTitledBorder(
        BorderFactory.createLineBorder(ColorTheme.get().editAlbumAccentBlue), "Current Properties",
        0, 0, null, ColorTheme.get().editAlbumTextLight));

    // Symmetric alignment offset padding
    leftPanel.add(Box.createVerticalStrut(51));

    // Cover Art Box
    lblCurrentCoverArt = new JLabel();
    lblCurrentCoverArt.setPreferredSize(
        new Dimension(LayoutTheme.get().editAlbumCoverSize, LayoutTheme.get().editAlbumCoverSize));
    lblCurrentCoverArt.setMinimumSize(
        new Dimension(LayoutTheme.get().editAlbumCoverSize, LayoutTheme.get().editAlbumCoverSize));
    lblCurrentCoverArt.setMaximumSize(
        new Dimension(LayoutTheme.get().editAlbumCoverSize, LayoutTheme.get().editAlbumCoverSize));
    lblCurrentCoverArt.setHorizontalAlignment(SwingConstants.CENTER);
    lblCurrentCoverArt
        .setBorder(BorderFactory.createLineBorder(ColorTheme.get().editAlbumBorderGray, 1));
    lblCurrentCoverArt.setBackground(ColorTheme.get().bgFieldDark);
    lblCurrentCoverArt.setOpaque(true);
    lblCurrentCoverArt.setAlignmentX(CENTER_ALIGNMENT);
    leftPanel.add(lblCurrentCoverArt);
    leftPanel.add(Box.createVerticalStrut(15));

    // Form Grid
    JPanel fieldsForm = new JPanel(new GridBagLayout());
    fieldsForm.setOpaque(false);
    GridBagConstraints gbc = new GridBagConstraints();
    gbc.insets = new Insets(6, 8, 6, 8);
    gbc.fill = GridBagConstraints.HORIZONTAL;

    gbc.gridx = 0;
    gbc.gridy = 0;
    fieldsForm.add(CardControls.label("Release Year:"), gbc);
    gbc.gridx = 1;
    tfReleaseDate = new JTextField(15);
    CardControls.styleTextField(tfReleaseDate);
    tfReleaseDate.setEditable(false);
    fieldsForm.add(tfReleaseDate, gbc);

    gbc.gridx = 0;
    gbc.gridy = 1;
    fieldsForm.add(CardControls.label("Record Label:"), gbc);
    gbc.gridx = 1;
    tfRecordLabel = new JTextField(15);
    CardControls.styleTextField(tfRecordLabel);
    tfRecordLabel.setEditable(false);
    fieldsForm.add(tfRecordLabel, gbc);

    gbc.gridx = 0;
    gbc.gridy = 2;
    gbc.gridwidth = 2;
    chbHasExplicit = new JCheckBox("Has Explicit Lyrics");
    CardControls.styleCheckBox(chbHasExplicit);
    // Always editable (unlike the read-only year/label fields): toggling it saves the album's
    // explicit flag immediately, so it can be set without an internet search.
    chbHasExplicit.addActionListener(e -> doExplicitFlagUpdate());
    fieldsForm.add(chbHasExplicit, gbc);

    leftPanel.add(fieldsForm);

    // Item #2: Padding balance buffer tracking against internet panel pagination height
    leftPanel.add(Box.createVerticalStrut(50));
    centerSplitPanel.add(leftPanel);

    // ==========================================
    // RIGHT PANEL: INTERNET SEARCH ENGINE (Editable)
    // ==========================================
    searchPanel = new AlbumMetadataSearchPanel("Internet Search",
        UiComponentNames.EDIT_ALBUM_SEARCH_ALBUM_FIELD,
        (artist, album) -> songLibraryService.searchInternetForAlbumMetadata(artist, album, 5),
        this::setStatus, this::browsedCoverArtFile, this::onCoverArtSaved,
        this::evaluateButtonStates, true, LayoutTheme.get().editAlbumCoverSize);
    centerSplitPanel.add(searchPanel);
    mainPanel.add(centerSplitPanel, BorderLayout.CENTER);

    // 3. Global action footer control panel
    JPanel footerOuter = new JPanel(new BorderLayout(0, 6));
    footerOuter.setOpaque(false);

    JPanel footerPanel = new JPanel(new FlowLayout(FlowLayout.CENTER, 12, 10));
    footerPanel.setOpaque(false);

    btnUpdateMeta = CardControls.button("Update Metadata", e -> doMetadataUpdate());
    btnDownloadArt = CardControls.button("Download Cover Art", e -> doCoverArtDownload());
    JButton btnCancel = CardControls.button("Cancel", e -> {
      if (onDismiss != null)
        onDismiss.run();
    });
    btnCancel.setName(UiComponentNames.EDIT_ALBUM_CANCEL_BUTTON);

    // Physical keyboard: Escape acts as Cancel, like the Admin panel's overlay forms. Registered on
    // this card (newer than the frame's own Escape binding, so it takes precedence while the card
    // is showing); otherwise the frame would switch tabs underneath and leave this card on screen.
    registerKeyboardAction(e -> {
      if (onDismiss != null)
        onDismiss.run();
    }, javax.swing.KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ESCAPE, 0),
        WHEN_IN_FOCUSED_WINDOW);

    btnUpdateMeta.setEnabled(false);
    btnDownloadArt.setEnabled(false);

    footerPanel.add(btnUpdateMeta);
    footerPanel.add(btnDownloadArt);
    footerPanel.add(btnCancel);

    lblGlobalStatus = new JLabel(" ", SwingConstants.CENTER);
    lblGlobalStatus
        .setFont(new Font(Font.SANS_SERIF, Font.PLAIN, LayoutTheme.get().fontSizeAdminSection - 1));
    lblGlobalStatus.setForeground(ColorTheme.get().editAlbumStatusInfo);

    footerOuter.add(footerPanel, BorderLayout.CENTER);
    footerOuter.add(lblGlobalStatus, BorderLayout.SOUTH);
    mainPanel.add(footerOuter, BorderLayout.SOUTH);

    mainPanel.setPreferredSize(
        new Dimension(LayoutTheme.get().editAlbumCardW, LayoutTheme.get().editAlbumCardH));
    add(mainPanel);
  }

  private void populateAlbumData() {
    if (currentAlbum == null)
      return;

    lblTopHeader.setText(
        "Editing: " + currentAlbum.albumName() + " (" + currentAlbum.artistName() + ")");
    tfReleaseDate
        .setText(currentAlbum.releaseDate() == null ? "" : currentAlbum.releaseDate());
    tfRecordLabel
        .setText(currentAlbum.recordLabel() == null ? "" : currentAlbum.recordLabel());
    chbHasExplicit
        .setSelected(currentAlbum.hasExplicit() != null && currentAlbum.hasExplicit());

    searchPanel.setSearchTerms(currentAlbum.artistName(), currentAlbum.albumName());

    // Local file system cover art asset rendering
    lblCurrentCoverArt.setIcon(null);
    lblCurrentCoverArt.setText("");
    String coverArtPath = currentAlbum.coverArtPath();
    if (coverArtPath != null && !coverArtPath.isBlank()) {
      File file = new File(coverArtPath);
      if (file.exists()) {
        try {
          Image img = ImageIO.read(file);
          if (img != null) {
            Image scaled = img.getScaledInstance(250, 250, Image.SCALE_SMOOTH);
            lblCurrentCoverArt.setIcon(new ImageIcon(scaled));
          }
        } catch (Exception e) {
          lblCurrentCoverArt.setText("Error loading artwork asset file.");
        }
      } else {
        lblCurrentCoverArt.setText("Cover art path file not found.");
      }
    } else {
      lblCurrentCoverArt.setText("No local artwork path specified.");
    }

    if (currentAlbumIndex == -1 || invalidAlbumsList == null) {
      btnPrevAlbum.setEnabled(false);
      btnNextAlbum.setEnabled(false);
    } else {
      btnPrevAlbum.setEnabled(currentAlbumIndex > 0);
      btnNextAlbum.setEnabled(currentAlbumIndex < invalidAlbumsList.size() - 1);
    }

    searchPanel.clearResults();
  }

  private void navigateAlbum(int offset) {
    if (invalidAlbumsList == null || currentAlbumIndex == -1)
      return;
    int target = currentAlbumIndex + offset;
    if (target >= 0 && target < invalidAlbumsList.size()) {
      currentAlbumIndex = target;
      currentAlbum = invalidAlbumsList.get(currentAlbumIndex);
      populateAlbumData();
    }
  }

  /**
   * Saves the left panel's "Has Explicit Lyrics" checkbox, keeping the album's current release
   * year and record label.
   */
  private void doExplicitFlagUpdate() {

    if (currentAlbum == null)
      return;

    String year = tfReleaseDate.getText().trim();
    String label = tfRecordLabel.getText().trim();
    boolean explicit = chbHasExplicit.isSelected();

    try {
      AlbumMetadataDto metadata =
          new AlbumMetadataDto("", "", label, year, "", "", explicit, year.isBlank());

      songLibraryService.updateAlbumMetadata(currentAlbum.albumId(), metadata);

      setStatus("Updated — Explicit: " + explicit, ColorTheme.get().editAlbumStatusSuccess);

    } catch (Exception e) {
      chbHasExplicit.setSelected(!explicit);
      setStatus("Failed updating explicit flag: " + e.getMessage(),
          ColorTheme.get().editAlbumStatusError);
    }
  }

  private void doMetadataUpdate() {

    if (currentAlbum == null)
      return;

    String updatedYear = searchPanel.getReleaseDate();
    String updatedLabel = searchPanel.getRecordLabel();
    boolean updatedExplicit = searchPanel.isExplicit();

    try {

      boolean isEmpty = false;
      if (updatedYear == null || updatedYear.isBlank()) {
        isEmpty = true;
      }
      
      AlbumMetadataDto metadata =
          new AlbumMetadataDto("", "", updatedLabel, updatedYear, "", "", updatedExplicit, isEmpty);

      songLibraryService.updateAlbumMetadata(currentAlbum.albumId(), metadata);

      String messageDetails = String.format("Updated — Year: %s | Label: %s | Explicit: %b",
          updatedYear, updatedLabel, updatedExplicit);

      setStatus(messageDetails, ColorTheme.get().editAlbumStatusSuccess);

    } catch (Exception e) {
      setStatus("Failed updating record metadata: " + e.getMessage(),
          ColorTheme.get().editAlbumStatusError);
    }
  }

  private void doCoverArtDownload() {

    if (currentAlbum == null)
      return;

    // Use the (possibly user-edited) Cover Art URL field rather than the raw search result (Item
    // #2)
    String liveArtUrlStr = searchPanel.getCoverArtUrl();
    if (liveArtUrlStr.isEmpty()) {
      setStatus("No Cover Art URL specified. Enter or paste a URL in the Cover Art URL field.",
          ColorTheme.get().editAlbumStatusWarn);
      return;
    }

    try {

      // Constructs operational scan paths safely linked to the active track record context
      DownloadAlbumCoverArtRequest downloadAlbumCoverArtRequest =
          new DownloadAlbumCoverArtRequest(currentAlbum.albumId(), liveArtUrlStr);

      songLibraryService.downloadAlbumCoverArt(downloadAlbumCoverArtRequest);

      setStatus("Cover art download requested via: " + liveArtUrlStr,
          ColorTheme.get().editAlbumStatusSuccess);

    } catch (Exception e) {
      setStatus("Failed downloading art asset payload: " + e.getMessage(),
          ColorTheme.get().editAlbumStatusError);
    }
  }

  /** Where Browse saves the picture: the album folder's cover.jpg; null if that is not known. */
  private File browsedCoverArtFile() {

    if (currentAlbum == null) {
      setStatus("No album selected.", ColorTheme.get().editAlbumStatusWarn);
      return null;
    }

    String coverArtPath = currentAlbum.coverArtPath();
    if (coverArtPath == null || coverArtPath.isBlank()) {
      setStatus("Current album has no cover art path defined — cannot write cover.jpg.",
          ColorTheme.get().editAlbumStatusWarn);
      return null;
    }
    return new File(new File(coverArtPath).getParentFile(), "cover.jpg");
  }

  /** Refreshes the left panel's preview with the newly written image. */
  private void onCoverArtSaved(ImageIcon icon) {
    lblCurrentCoverArt.setIcon(icon);
    lblCurrentCoverArt.setText("");
  }
}
