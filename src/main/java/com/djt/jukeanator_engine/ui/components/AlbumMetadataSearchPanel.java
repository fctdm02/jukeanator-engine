package com.djt.jukeanator_engine.ui.components;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Desktop;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Image;
import java.awt.Insets;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javax.imageio.ImageIO;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.filechooser.FileNameExtensionFilter;
import com.djt.jukeanator_engine.domain.cdripper.service.utils.LibraryNames;
import com.djt.jukeanator_engine.domain.songlibrary.dto.AlbumMetadataDto;
import com.djt.jukeanator_engine.ui.security.SwingSecurityUtil;

/**
 * Looks up an album's cover art, release year and record label on the internet, and lets the
 * operator correct them. Shared by the Edit Album card and the Rip CD wizard; what happens with
 * the values is up to the owner.
 */
class AlbumMetadataSearchPanel extends JPanel {

  private static final long serialVersionUID = 1L;

  private static final int COVER_ART_SIZE = 500;

  /** The lookup itself; called off the event thread. */
  interface AlbumSearch {
    List<AlbumMetadataDto> search(String artistName, String albumName);
  }

  private final AlbumSearch search;
  private final BiConsumer<String, Color> status;
  private final Supplier<File> browsedCoverArtFile;
  private final Consumer<ImageIcon> onCoverArtSaved;
  private final Runnable onValuesChanged;
  private final boolean clearWhenNothingFound;
  private final int coverSize;

  private final List<AlbumMetadataDto> searchResults = new ArrayList<>();
  private int currentResultIndex = -1;
  /** Counts cover previews, so a slow download cannot replace a newer picture. */
  private int previewNumber;

  private final JTextField tfSearchArtist = new JTextField(10);
  private final JTextField tfSearchAlbum = new JTextField(10);
  private final JLabel lblCoverArtCanvas = new JLabel();
  private final JTextField tfCoverArtUrl = new JTextField();
  private final JTextField tfReleaseDate = new JTextField(15);
  private final JTextField tfRecordLabel = new JTextField(15);
  private final JCheckBox chbHasExplicit = new JCheckBox("Has Explicit Lyrics");
  private final JLabel lblSearchStatus = new JLabel("No search performed", SwingConstants.CENTER);
  private JButton btnPrevResult;
  private JButton btnNextResult;

  /**
   * @param albumFieldName component name of the album search field
   * @param status shows a message in the owner's status line
   * @param browsedCoverArtFile where a picture picked with Browse is saved; null (after reporting
   *        why) if it cannot be saved
   * @param onCoverArtSaved called on the event thread with a preview of the saved picture
   * @param onValuesChanged called whenever a name, the year, record label or cover art URL
   *        changes
   * @param clearWhenNothingFound whether a search without results empties the values
   * @param coverSize width and height of the cover art shown
   */
  AlbumMetadataSearchPanel(String title, String albumFieldName, AlbumSearch search,
      BiConsumer<String, Color> status, Supplier<File> browsedCoverArtFile,
      Consumer<ImageIcon> onCoverArtSaved, Runnable onValuesChanged,
      boolean clearWhenNothingFound, int coverSize) {

    super(new BorderLayout(5, 5));
    this.search = search;
    this.status = status;
    this.browsedCoverArtFile = browsedCoverArtFile;
    this.onCoverArtSaved = onCoverArtSaved;
    this.onValuesChanged = onValuesChanged;
    this.clearWhenNothingFound = clearWhenNothingFound;
    this.coverSize = coverSize;

    tfSearchAlbum.setName(albumFieldName);
    setBackground(ColorTheme.get().editAlbumCardBg);
    setBorder(BorderFactory.createTitledBorder(
        BorderFactory.createLineBorder(ColorTheme.get().editAlbumAccentBlue), title, 0, 0, null,
        ColorTheme.get().editAlbumTextLight));

    add(buildSearchInputs(), BorderLayout.NORTH);
    add(buildResultFields(), BorderLayout.CENTER);
    add(buildPagination(), BorderLayout.SOUTH);
  }

  // ── Values ──────────────────────────────────────────────────────────────

  void setSearchTerms(String artistName, String albumName) {
    tfSearchArtist.setText(artistName);
    tfSearchAlbum.setText(albumName);
  }

  String getArtistName() {
    return tfSearchArtist.getText().trim();
  }

  String getAlbumName() {
    return tfSearchAlbum.getText().trim();
  }

  String getReleaseDate() {
    return tfReleaseDate.getText().trim();
  }

  String getRecordLabel() {
    return tfRecordLabel.getText().trim();
  }

  String getCoverArtUrl() {
    return tfCoverArtUrl.getText().trim();
  }

  void setCoverArtUrl(String url) {
    tfCoverArtUrl.setText(url);
  }

  boolean isExplicit() {
    return chbHasExplicit.isSelected();
  }

  void clearResults() {
    showResults(List.of());
  }

  /** Shows these results, the first one selected; an empty list empties the values. */
  void showResults(List<AlbumMetadataDto> results) {
    searchResults.clear();
    searchResults.addAll(results);
    currentResultIndex = searchResults.isEmpty() ? -1 : 0;
    updateSearchResultUI();
  }

  void showCoverArt(ImageIcon icon) {
    previewNumber++;
    lblCoverArtCanvas.setText("");
    lblCoverArtCanvas.setIcon(icon);
  }

  // ── Layout ──────────────────────────────────────────────────────────────

  private JPanel buildSearchInputs() {

    JPanel panel = new JPanel(new GridBagLayout());
    panel.setOpaque(false);
    GridBagConstraints gbc = new GridBagConstraints();
    gbc.insets = new Insets(6, 4, 6, 4);
    gbc.fill = GridBagConstraints.HORIZONTAL;
    gbc.gridy = 0;

    CardControls.styleTextField(tfSearchArtist);
    CardControls.styleTextField(tfSearchAlbum);
    // Physical keyboard: Enter in either search field runs the search, like the Search button.
    tfSearchArtist.addActionListener(e -> doInternetSearch());
    tfSearchAlbum.addActionListener(e -> doInternetSearch());

    gbc.gridx = 0;
    panel.add(CardControls.label("Artist:"), gbc);
    gbc.gridx = 1;
    gbc.weightx = 0.5;
    panel.add(tfSearchArtist, gbc);
    gbc.gridx = 2;
    gbc.weightx = 0.0;
    panel.add(CardControls.label(" Album:"), gbc);
    gbc.gridx = 3;
    gbc.weightx = 0.5;
    panel.add(tfSearchAlbum, gbc);
    gbc.gridx = 4;
    gbc.weightx = 0.0;
    panel.add(CardControls.button("Search", e -> doInternetSearch()), gbc);
    return panel;
  }

  private JPanel buildResultFields() {

    JPanel panel = new JPanel();
    panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));
    panel.setOpaque(false);

    Dimension canvasSize = new Dimension(coverSize, coverSize);
    lblCoverArtCanvas.setPreferredSize(canvasSize);
    lblCoverArtCanvas.setMinimumSize(canvasSize);
    lblCoverArtCanvas.setMaximumSize(canvasSize);
    lblCoverArtCanvas.setHorizontalAlignment(SwingConstants.CENTER);
    lblCoverArtCanvas
        .setBorder(BorderFactory.createLineBorder(ColorTheme.get().editAlbumBorderGray, 1));
    lblCoverArtCanvas.setBackground(ColorTheme.get().bgFieldDark);
    lblCoverArtCanvas.setOpaque(true);
    lblCoverArtCanvas.setAlignmentX(CENTER_ALIGNMENT);
    panel.add(lblCoverArtCanvas);
    panel.add(Box.createVerticalStrut(8));
    panel.add(buildCoverArtUrlStrip());
    panel.add(Box.createVerticalStrut(8));

    JPanel form = new JPanel(new GridBagLayout());
    form.setOpaque(false);
    GridBagConstraints gbc = new GridBagConstraints();
    gbc.insets = new Insets(6, 8, 6, 8);
    gbc.fill = GridBagConstraints.HORIZONTAL;

    CardControls.styleTextField(tfReleaseDate);
    CardControls.styleTextField(tfRecordLabel);
    CardControls.styleCheckBox(chbHasExplicit);

    gbc.gridx = 0;
    gbc.gridy = 0;
    form.add(CardControls.label("Release Year:"), gbc);
    gbc.gridx = 1;
    form.add(tfReleaseDate, gbc);
    gbc.gridx = 0;
    gbc.gridy = 1;
    form.add(CardControls.label("Record Label:"), gbc);
    gbc.gridx = 1;
    form.add(tfRecordLabel, gbc);
    gbc.gridx = 0;
    gbc.gridy = 2;
    gbc.gridwidth = 2;
    form.add(chbHasExplicit, gbc);
    panel.add(form);

    DocumentListener changes = new DocumentListener() {
      @Override
      public void insertUpdate(DocumentEvent e) {
        onValuesChanged.run();
      }

      @Override
      public void removeUpdate(DocumentEvent e) {
        onValuesChanged.run();
      }

      @Override
      public void changedUpdate(DocumentEvent e) {
        onValuesChanged.run();
      }
    };
    tfSearchArtist.getDocument().addDocumentListener(changes);
    tfSearchAlbum.getDocument().addDocumentListener(changes);
    tfReleaseDate.getDocument().addDocumentListener(changes);
    tfRecordLabel.getDocument().addDocumentListener(changes);
    tfCoverArtUrl.getDocument().addDocumentListener(changes);
    return panel;
  }

  /** The text field stretches; the two buttons keep their width. */
  private JPanel buildCoverArtUrlStrip() {

    JPanel strip = new JPanel(new GridBagLayout());
    strip.setOpaque(false);
    strip.setAlignmentX(CENTER_ALIGNMENT);
    strip.setMaximumSize(new Dimension(Integer.MAX_VALUE, 36));
    GridBagConstraints gbc = new GridBagConstraints();
    gbc.insets = new Insets(0, 3, 0, 3);
    gbc.fill = GridBagConstraints.HORIZONTAL;
    gbc.gridy = 0;

    CardControls.styleTextField(tfCoverArtUrl);
    tfCoverArtUrl.setToolTipText(
        "Auto-populated from search results — or paste / type any image URL and press Enter");
    tfCoverArtUrl.addActionListener(e -> loadPreview(getCoverArtUrl()));

    gbc.gridx = 0;
    strip.add(CardControls.label("Cover Art URL:"), gbc);
    gbc.gridx = 1;
    gbc.weightx = 1.0;
    strip.add(tfCoverArtUrl, gbc);
    gbc.gridx = 2;
    gbc.weightx = 0.0;
    strip.add(CardControls.button("Browse...", e -> doBrowseCoverArt()), gbc);
    gbc.gridx = 3;
    strip.add(CardControls.button("Google", e -> doGoogleSearch()), gbc);
    return strip;
  }

  private JPanel buildPagination() {

    JPanel panel = new JPanel(new FlowLayout(FlowLayout.CENTER, 15, 5));
    panel.setOpaque(false);

    btnPrevResult = CardControls.button("< Prev Result", e -> navigateSearchResult(-1));
    btnNextResult = CardControls.button("Next Result >", e -> navigateSearchResult(1));
    lblSearchStatus.setForeground(ColorTheme.get().editAlbumSearchStatusFg);
    lblSearchStatus
        .setFont(new Font(Font.SANS_SERIF, Font.PLAIN, LayoutTheme.get().fontSizeAdminArtist));

    panel.add(btnPrevResult);
    panel.add(lblSearchStatus);
    panel.add(btnNextResult);
    return panel;
  }

  // ── Actions ─────────────────────────────────────────────────────────────

  private void navigateSearchResult(int offset) {
    int target = currentResultIndex + offset;
    if (target >= 0 && target < searchResults.size()) {
      currentResultIndex = target;
      updateSearchResultUI();
    }
  }

  private void updateSearchResultUI() {

    btnPrevResult.setEnabled(currentResultIndex > 0);
    btnNextResult.setEnabled(currentResultIndex < searchResults.size() - 1);

    if (currentResultIndex == -1) {
      lblSearchStatus.setText("No results loaded.");
      showCoverArt(null);
      tfReleaseDate.setText("");
      tfRecordLabel.setText("");
      chbHasExplicit.setSelected(false);
      tfCoverArtUrl.setText("");
      return;
    }

    lblSearchStatus
        .setText(String.format("Result %d of %d", currentResultIndex + 1, searchResults.size()));
    AlbumMetadataDto result = searchResults.get(currentResultIndex);
    tfReleaseDate.setText(result.releaseDate() == null ? "" : result.releaseDate());
    tfRecordLabel.setText(result.recordLabel() == null ? "" : result.recordLabel());
    chbHasExplicit.setSelected(result.hasExplicit());
    tfCoverArtUrl.setText(result.coverArtUrl() == null ? "" : result.coverArtUrl());
    loadPreview(getCoverArtUrl());
  }

  private void loadPreview(String url) {

    showCoverArt(null);
    if (url.isBlank()) {
      lblCoverArtCanvas.setText("No cover URL defined.");
      return;
    }
    int number = previewNumber;
    new Thread(() -> {
      ImageIcon icon = null;
      try {
        BufferedImage image = ImageIO.read(URI.create(url).toURL());
        icon = image == null ? null : preview(image);
      } catch (Exception e) {
        // Shown as a failed preview below.
      }
      ImageIcon loaded = icon;
      SwingUtilities.invokeLater(() -> {
        if (number != previewNumber) {
          return;
        }
        lblCoverArtCanvas.setIcon(loaded);
        lblCoverArtCanvas.setText(loaded == null ? "Failed to render art asset." : "");
      });
    }, "cover-art-preview").start();
  }

  private ImageIcon preview(Image image) {
    return new ImageIcon(
        image.getScaledInstance(coverSize, coverSize, Image.SCALE_SMOOTH));
  }

  private void doInternetSearch() {

    String artistQuery = LibraryNames.searchArtist(getArtistName());
    String albumQuery = getAlbumName();
    if (artistQuery.isEmpty() || albumQuery.isEmpty()) {
      status.accept("Artist and Album text fields are required fields to query.",
          ColorTheme.get().editAlbumStatusWarn);
      return;
    }

    status.accept(null, ColorTheme.get().editAlbumStatusInfo);
    lblSearchStatus.setText("Searching...");

    // Propagate the EDT's security context so ServiceSecurityAspect accepts the service call.
    SwingSecurityUtil.runAsync(() -> {
      try {
        List<AlbumMetadataDto> found = search.search(artistQuery, albumQuery);
        List<AlbumMetadataDto> results = found == null ? List.of() : found;
        SwingUtilities.invokeLater(() -> {
          if (results.isEmpty()) {
            status.accept("No matches found on the web.", ColorTheme.get().editAlbumStatusInfo);
          }
          if (results.isEmpty() && !clearWhenNothingFound) {
            lblSearchStatus.setText("No results found.");
          } else {
            showResults(results);
          }
        });
      } catch (Exception ex) {
        SwingUtilities.invokeLater(() -> {
          lblSearchStatus.setText("Search failed.");
          status.accept("Error executing lookup: " + ex.getMessage(),
              ColorTheme.get().editAlbumStatusError);
        });
      }
    });
  }

  private void doGoogleSearch() {

    String searchTerms =
        (LibraryNames.searchArtist(getArtistName()) + " " + getAlbumName()).trim();
    if (searchTerms.isEmpty()) {
      status.accept("Enter an Artist and/or Album name before opening Google.",
          ColorTheme.get().editAlbumStatusWarn);
      return;
    }

    try {
      URI googleUri = URI.create("https://www.google.com/search?q="
          + URLEncoder.encode(searchTerms, StandardCharsets.UTF_8));
      if (Desktop.isDesktopSupported()
          && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
        Desktop.getDesktop().browse(googleUri);
        status.accept("Opened Google search for: " + searchTerms,
            ColorTheme.get().editAlbumStatusInfo);
      } else {
        status.accept("System browser launch is not supported on this platform.",
            ColorTheme.get().editAlbumStatusWarn);
      }
    } catch (Exception ex) {
      status.accept("Failed to open browser: " + ex.getMessage(),
          ColorTheme.get().editAlbumStatusError);
    }
  }

  private void doBrowseCoverArt() {

    File target = browsedCoverArtFile.get();
    if (target == null) {
      return;
    }

    JFileChooser chooser = new JFileChooser();
    chooser.setDialogTitle("Select Cover Art Image");
    chooser
        .setFileFilter(new FileNameExtensionFilter("Image files (JPG, PNG)", "jpg", "jpeg", "png"));
    chooser.setAcceptAllFileFilterUsed(false);
    if (chooser.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) {
      return;
    }
    File selectedFile = chooser.getSelectedFile();

    new Thread(() -> {
      try {
        BufferedImage source = ImageIO.read(selectedFile);
        if (source == null) {
          SwingUtilities.invokeLater(() -> status.accept("Could not read selected image file.",
              ColorTheme.get().editAlbumStatusError));
          return;
        }

        BufferedImage resized =
            new BufferedImage(COVER_ART_SIZE, COVER_ART_SIZE, BufferedImage.TYPE_INT_RGB);
        Graphics2D g2d = resized.createGraphics();
        g2d.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
            RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g2d.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g2d.drawImage(source, 0, 0, COVER_ART_SIZE, COVER_ART_SIZE, null);
        g2d.dispose();
        ImageIO.write(resized, "jpg", target);

        ImageIcon icon = preview(resized);
        SwingUtilities.invokeLater(() -> {
          onCoverArtSaved.accept(icon);
          status.accept("Cover art saved to: " + target.getAbsolutePath(),
              ColorTheme.get().editAlbumStatusSuccess);
        });
      } catch (Exception ex) {
        SwingUtilities.invokeLater(() -> status.accept(
            "Failed writing cover art: " + ex.getMessage(),
            ColorTheme.get().editAlbumStatusError));
      }
    }, "cover-art-browse").start();
  }
}
