package com.djt.jukeanator_engine.ui.components;

import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.event.KeyEvent;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.ImageIcon;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JScrollPane;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.border.EmptyBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.AbstractTableModel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.djt.jukeanator_engine.domain.cdripper.dto.AddRippedAlbumRequest;
import com.djt.jukeanator_engine.domain.cdripper.dto.AddRippedAlbumResult;
import com.djt.jukeanator_engine.domain.cdripper.dto.AlbumLocationDto;
import com.djt.jukeanator_engine.domain.cdripper.dto.RippedTrackDto;
import com.djt.jukeanator_engine.domain.cdripper.exception.CdRipCancelledException;
import com.djt.jukeanator_engine.domain.cdripper.exception.CdRipperException;
import com.djt.jukeanator_engine.domain.cdripper.model.DiscToc;
import com.djt.jukeanator_engine.domain.cdripper.service.CdRipperService;
import com.djt.jukeanator_engine.domain.cdripper.service.RipMonitor;
import com.djt.jukeanator_engine.domain.cdripper.service.utils.LibraryNames;
import com.djt.jukeanator_engine.domain.songlibrary.dto.AlbumMetadataDto;
import com.djt.jukeanator_engine.domain.songlibrary.dto.DiscReleaseDto;
import com.djt.jukeanator_engine.domain.songlibrary.service.ScanProgressMonitor;
import com.djt.jukeanator_engine.domain.songlibrary.service.ScanProgressMonitor.LibraryDelta;
import com.djt.jukeanator_engine.domain.songlibrary.service.SongLibraryService;
import com.djt.jukeanator_engine.domain.songlibrary.service.utils.GenreNormalizer;
import com.djt.jukeanator_engine.ui.security.SwingSecurityUtil;

/**
 * The Rip CD wizard: pick the CD, identify it, rip its tracks, complete the album info and add the
 * album to the library. Shown as an overlay card of the main frame, like {@link EditAlbumCard}.
 *
 * <p>
 * A tab can be opened, by clicking it or with Next, once the tabs before it are complete (see
 * {@link #blockedReason}).
 */
public class RipCdCard extends JPanel {

  private static final long serialVersionUID = 1L;
  private static final Logger log = LoggerFactory.getLogger(RipCdCard.class);

  private static final int TAB_SELECT = 0;
  private static final int TAB_IDENTIFY = 1;
  private static final int TAB_TRACKS = 2;
  private static final int TAB_ADD = 4;

  private static final String FOOTER_NAVIGATE = "navigate";
  private static final String FOOTER_CONFIRM = "confirm";
  private static final String FOOTER_DONE = "done";

  private static final int DESTINATION_DELAY_MILLIS = 250;
  private static final int SCAN_REFRESH_MILLIS = 200;
  private static final int CARD_MARGIN = 8;

  private final CdRipperService ripper;
  private final SongLibraryService songLibraryService;
  private final Runnable onDismiss;
  private final Runnable onLibraryChanged;

  // ── State (EDT only, except session) ─────────────────────────────────────
  /** Changes whenever the disc's work is discarded, so late background results are ignored. */
  private volatile int session;
  private boolean open;
  private DiscToc toc;
  private boolean readingDisc;
  private String drive;
  private String workFolder;
  private boolean lookedUp;
  private boolean identified;
  private DiscReleaseDto release;
  private RipMonitor ripMonitor;
  private boolean adding;
  private boolean added;
  private boolean compilationTouched;
  private boolean coverArtBrowsed;
  private String downloadedCoverArtUrl = "";
  private boolean destinationEdited;
  private boolean destinationValid;
  private int destinationCheck;
  private boolean updating;

  // ── Components ──────────────────────────────────────────────────────────
  private final JTabbedPane tabs = new JTabbedPane();
  private final JLabel lblStatus = new JLabel(" ", SwingConstants.CENTER);
  private final CardLayout footerLayout = new CardLayout();
  private final JPanel footerButtons = new JPanel(footerLayout);
  private JButton btnBack;
  private JButton btnNext;

  private final JComboBox<String> cbDrive = new JComboBox<>();
  private final JLabel lblDisc = CardControls.label(" ");
  private final JCheckBox chbRights =
      new JCheckBox("I have the right to copy this CD for use in this jukebox");
  private JButton btnRefresh;
  private JButton btnEject;

  private final transient ReleaseTableModel releases = new ReleaseTableModel();
  private final JTable releaseTable = new JTable(releases);
  private final JLabel lblLookup = CardControls.label(" ");
  private final JTextField tfArtist = new JTextField(16);
  private final JTextField tfAlbum = new JTextField(16);

  private final RipTrackTableModel tracks = new RipTrackTableModel();
  private final JTable trackTable = new JTable(tracks);
  private final JProgressBar progressBar = new JProgressBar(0, 100);
  private final JLabel lblCompilation = CardControls.label(" ");
  private final JLabel lblFileName = CardControls.label(" ");
  private final JLabel lblProgress = CardControls.label(" ");
  private JButton btnStart;
  private JButton btnStop;

  private AlbumMetadataSearchPanel albumPanel;
  private final JCheckBox chbCompilation =
      new JCheckBox("Compilation (file it under the Compilations folder)");

  private final JLabel lblGenreFolder = CardControls.label("Genre folder:");
  private final JComboBox<GenreChoice> cbGenreFolder = new JComboBox<>();
  private final JLabel lblNewGenre = CardControls.label("New genre:");
  private final JTextField tfNewGenre = new JTextField(30);
  private final JTextField tfArtistFolder = new JTextField(30);
  private final JTextField tfAlbumFolder = new JTextField(30);
  private final JLabel lblDestination = CardControls.label(" ");
  private final JLabel lblIgnored = CardControls.label(" ");
  private final JLabel lblResult = CardControls.label(" ");
  private JButton btnAdd;
  private final Timer destinationTimer =
      new Timer(DESTINATION_DELAY_MILLIS, e -> checkDestination());

  public RipCdCard(CdRipperService ripper, SongLibraryService songLibraryService,
      Runnable onDismiss, Runnable onLibraryChanged) {

    super(new GridBagLayout());
    this.ripper = ripper;
    this.songLibraryService = songLibraryService;
    this.onDismiss = onDismiss;
    this.onLibraryChanged = onLibraryChanged;
    setOpaque(false);
    destinationTimer.setRepeats(false);
    initLayout();
  }

  /** Starts with the CD in the drive, or goes on where a hidden wizard was left. */
  public void open() {
    if (!open) {
      open = true;
      startOver();
    }
  }

  @Override
  protected void paintComponent(Graphics g) {
    // Dim the underlying tab content so this overlay reads as modal
    g.setColor(ColorTheme.get().editAlbumModalDim);
    g.fillRect(0, 0, getWidth(), getHeight());
    super.paintComponent(g);
  }

  // ═════════════════════════════════════════════════════════════════════════
  // LAYOUT
  // ═════════════════════════════════════════════════════════════════════════

  private void initLayout() {

    // Never larger than the space below the frame's header (658px high on 1024 × 768). A panel that
    // did not fit would be shrunk to its minimum size, with its buttons off the screen.
    JPanel main = new JPanel(new BorderLayout(0, 8)) {
      private static final long serialVersionUID = 1L;

      @Override
      public Dimension getPreferredSize() {
        return new Dimension(
            Math.min(LayoutTheme.get().ripCdCardW, RipCdCard.this.getWidth() - CARD_MARGIN),
            Math.min(LayoutTheme.get().ripCdCardH, RipCdCard.this.getHeight() - CARD_MARGIN));
      }

      @Override
      public Dimension getMinimumSize() {
        return getPreferredSize();
      }
    };
    main.setBackground(ColorTheme.get().editAlbumBgDark);
    main.setBorder(BorderFactory.createCompoundBorder(
        BorderFactory.createLineBorder(ColorTheme.get().editAlbumAccentBlue, 1),
        new EmptyBorder(12, 12, 8, 12)));

    tabs.setName(UiComponentNames.RIP_CD_TABBED_PANE);
    tabs.setUI(new FolderTabbedPaneUI(6, 14));
    tabs.setOpaque(false);
    tabs.setFocusable(false);
    tabs.setFont(new Font(Font.SANS_SERIF, Font.BOLD, LayoutTheme.get().fontSizeAdminSection));
    addTab("1. Select CD", buildSelectTab());
    addTab("2. Identify", buildIdentifyTab());
    addTab("3. Tracks", buildTracksTab());
    addTab("4. Album Info", buildAlbumTab());
    addTab("5. Add to Library", buildAddTab());
    tabs.addChangeListener(e -> onTabShown());
    main.add(tabs, BorderLayout.CENTER);
    main.add(buildFooter(), BorderLayout.SOUTH);

    // Physical keyboard: Escape acts as Cancel (see EditAlbumCard).
    registerKeyboardAction(e -> doCancel(), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
        WHEN_IN_FOCUSED_WINDOW);

    add(main);
  }

  private void addTab(String title, JComponent content) {
    content.setOpaque(false);
    content.setBorder(new EmptyBorder(12, 14, 10, 14));
    tabs.addTab(title, content);
    tabs.setForegroundAt(tabs.getTabCount() - 1, ColorTheme.get().textPrimary);
  }

  private JPanel buildFooter() {

    JPanel footer = new JPanel(new BorderLayout(0, 4));
    footer.setOpaque(false);
    lblStatus.setName(UiComponentNames.RIP_CD_STATUS_LABEL);
    lblStatus.setFont(
        new Font(Font.SANS_SERIF, Font.PLAIN, LayoutTheme.get().fontSizeAdminSection - 1));
    footer.add(lblStatus, BorderLayout.NORTH);

    JButton btnCancel = CardControls.button("Cancel", e -> doCancel());
    btnCancel.setName(UiComponentNames.RIP_CD_CANCEL_BUTTON);
    btnBack = CardControls.button("< Back", e -> step(-1));
    btnBack.setName(UiComponentNames.RIP_CD_BACK_BUTTON);
    btnNext = CardControls.button("Next >", e -> step(1));
    btnNext.setName(UiComponentNames.RIP_CD_NEXT_BUTTON);

    footerButtons.setOpaque(false);
    // The last tab has no Next. Its place is taken by whichever of these is the next step.
    btnStart = CardControls.button("Start rip", e -> doStartRip());
    btnStart.setName(UiComponentNames.RIP_CD_START_BUTTON);
    btnStop = CardControls.button("Stop", e -> doStopRip());
    btnAdd = CardControls.button("Add to library", e -> doAdd());
    btnAdd.setName(UiComponentNames.RIP_CD_ADD_BUTTON);
    footerButtons.add(
        row(FlowLayout.CENTER, btnCancel, btnBack, btnNext, btnStart, btnStop, btnAdd),
        FOOTER_NAVIGATE);
    footerButtons.add(row(FlowLayout.CENTER,
        CardControls.button("Discard this CD", e -> discardAndDismiss()),
        CardControls.button("Keep working", e -> {
          setStatus(null, null);
          footerLayout.show(footerButtons, FOOTER_NAVIGATE);
        })), FOOTER_CONFIRM);
    footerButtons.add(row(FlowLayout.CENTER,
        CardControls.button("Rip another CD", e -> doRipAnother()),
        CardControls.button("Close", e -> discardAndDismiss())), FOOTER_DONE);
    footer.add(footerButtons, BorderLayout.CENTER);
    return footer;
  }

  private JPanel buildSelectTab() {

    cbDrive.setName(UiComponentNames.RIP_CD_DRIVE_COMBO);
    cbDrive.setEditable(true);
    styleCombo(cbDrive, 260);
    cbDrive.addActionListener(e -> {
      if (!updating) {
        readDisc();
      }
    });
    btnRefresh = CardControls.button("Refresh", e -> refreshDrives());
    btnEject = CardControls.button("Eject", e -> doEject());

    chbRights.setName(UiComponentNames.RIP_CD_RIGHTS_CHECK_BOX);
    CardControls.styleCheckBox(chbRights);
    chbRights.addActionListener(e -> updateControls());
    lblDisc.setFont(new Font(Font.SANS_SERIF, Font.BOLD, LayoutTheme.get().fontSizeAdminSection));

    JPanel panel = column();
    panel.add(row(FlowLayout.LEFT, CardControls.label("CD drive:"), cbDrive, btnRefresh,
        btnEject));
    panel.add(Box.createVerticalStrut(10));
    panel.add(row(FlowLayout.LEFT, lblDisc));
    panel.add(Box.createVerticalStrut(10));
    panel.add(row(FlowLayout.LEFT, chbRights));
    return pinnedToTop(panel);
  }

  private JPanel buildIdentifyTab() {

    releaseTable.setName(UiComponentNames.RIP_CD_RELEASE_TABLE);
    styleTable(releaseTable, 170, 250, 50, 150, 60, 50, 90);
    releaseTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
    releaseTable.getSelectionModel().addListSelectionListener(e -> {
      int row = releaseTable.getSelectedRow();
      if (!e.getValueIsAdjusting() && !updating && row >= 0) {
        choose(releases.get(row));
      }
    });

    CardControls.styleTextField(tfArtist);
    CardControls.styleTextField(tfAlbum);
    tfArtist.addActionListener(e -> doSearch());
    tfAlbum.addActionListener(e -> doSearch());

    JPanel panel = new JPanel(new BorderLayout(0, 8));
    panel.add(row(FlowLayout.LEFT, lblLookup), BorderLayout.NORTH);
    panel.add(scroll(releaseTable), BorderLayout.CENTER);
    panel.add(row(FlowLayout.LEFT, CardControls.label("Artist:"), tfArtist,
        CardControls.label("Album:"), tfAlbum, CardControls.button("Search", e -> doSearch()),
        CardControls.button("Enter by hand", e -> doEnterByHand())), BorderLayout.SOUTH);
    return panel;
  }

  private JPanel buildTracksTab() {

    trackTable.setName(UiComponentNames.RIP_CD_TRACK_TABLE);
    styleTable(trackTable, 40, 230, 50, 330, 60, 110);
    // Clicking anything else keeps what was typed, rather than leaving the cell open.
    trackTable.putClientProperty("terminateEditOnFocusLost", Boolean.TRUE);
    trackTable.getSelectionModel().addListSelectionListener(e -> showSelectedTrack());
    tracks.addTableModelListener(e -> onTracksChanged());

    JButton btnArtist = CardControls.button("Set artist on all", e -> doSetArtistOnAll());
    btnArtist.setToolTipText("Copies the selected row's song artist to every track");

    JPanel panel = new JPanel(new BorderLayout(0, 8));
    panel.add(row(FlowLayout.LEFT, btnArtist, lblCompilation), BorderLayout.NORTH);
    panel.add(scroll(trackTable), BorderLayout.CENTER);
    panel.add(lblFileName, BorderLayout.SOUTH);
    return panel;
  }

  private JPanel buildAlbumTab() {

    albumPanel = new AlbumMetadataSearchPanel("Album", UiComponentNames.RIP_CD_SEARCH_ALBUM_FIELD,
        (artist, album) -> songLibraryService.searchInternetForAlbumMetadata(artist, album, 5),
        this::setStatus, this::browsedCoverArtFile, this::onCoverArtBrowsed,
        this::onAlbumInfoChanged, false, LayoutTheme.get().ripCdCoverSize);
    CardControls.styleCheckBox(chbCompilation);
    chbCompilation.addActionListener(e -> {
      compilationTouched = true;
      destinationEdited = false;
    });

    JPanel panel = new JPanel(new BorderLayout(0, 4));
    panel.add(albumPanel, BorderLayout.CENTER);
    panel.add(chbCompilation, BorderLayout.SOUTH);
    return panel;
  }

  private JPanel buildAddTab() {

    styleCombo(cbGenreFolder, 330);
    CardControls.styleTextField(tfNewGenre);
    CardControls.styleTextField(tfArtistFolder);
    lblIgnored.setForeground(ColorTheme.get().editAlbumStatusWarn);
    CardControls.styleTextField(tfAlbumFolder);
    cbGenreFolder.addActionListener(e -> {
      showNewGenreField();
      if (!updating && isNewGenre()) {
        tfNewGenre.requestFocusInWindow();
      }
      onDestinationEdited();
    });
    onEdit(tfNewGenre, this::onDestinationEdited);
    onEdit(tfArtistFolder, this::onDestinationEdited);
    onEdit(tfAlbumFolder, this::onDestinationEdited);

    JPanel form = new JPanel(new GridBagLayout());
    form.setOpaque(false);
    form.setAlignmentX(LEFT_ALIGNMENT);
    addField(form, 0, lblGenreFolder, cbGenreFolder);
    addField(form, 1, lblNewGenre, tfNewGenre);
    addField(form, 2, CardControls.label("Artist folder:"), tfArtistFolder);
    addField(form, 3, CardControls.label("Album folder:"), tfAlbumFolder);

    progressBar.setStringPainted(true);
    progressBar.setForeground(ColorTheme.get().accentViolet);
    progressBar.setBackground(ColorTheme.get().bgFieldDark);
    progressBar.setBorder(BorderFactory.createLineBorder(ColorTheme.get().editAlbumBorderGray));
    progressBar.setPreferredSize(new Dimension(300, 20));
    progressBar.setMaximumSize(new Dimension(Integer.MAX_VALUE, 20));
    progressBar.setAlignmentX(LEFT_ALIGNMENT);
    lblResult.setFont(
        new Font(Font.SANS_SERIF, Font.BOLD, LayoutTheme.get().fontSizeAdminSection + 2));

    JPanel panel = column();
    panel.add(form);
    panel.add(Box.createVerticalStrut(10));
    panel.add(row(FlowLayout.LEFT, lblDestination));
    panel.add(row(FlowLayout.LEFT, lblIgnored));
    panel.add(Box.createVerticalStrut(20));
    panel.add(row(FlowLayout.LEFT, lblProgress));
    panel.add(Box.createVerticalStrut(6));
    panel.add(progressBar);
    panel.add(Box.createVerticalStrut(20));
    panel.add(row(FlowLayout.LEFT, lblResult));
    return pinnedToTop(panel);
  }

  // ═════════════════════════════════════════════════════════════════════════
  // NAVIGATION
  // ═════════════════════════════════════════════════════════════════════════

  /** Why the tab cannot be opened yet, or null if it can. */
  private String blockedReason(int tab) {

    if (adding) {
      return "The album is being added to the library.";
    }
    if (added) {
      return tab == TAB_ADD ? null : "This album has been added to the library.";
    }
    if (tab >= TAB_IDENTIFY) {
      if (toc == null) {
        return "Insert an audio CD first.";
      }
      if (!chbRights.isSelected()) {
        return "Confirm that you have the right to copy this CD.";
      }
    }
    if (tab >= TAB_TRACKS && !identified) {
      return "Choose the album, or press Enter by hand.";
    }
    if (tab >= TAB_ADD) {
      String problem = tracks.problem();
      if (problem != null) {
        return problem;
      }
      if (albumPanel.getArtistName().isEmpty() || albumPanel.getAlbumName().isEmpty()) {
        return "Fill in the artist and the album on the Album Info tab.";
      }
      if (ripper.isRequiresMetadata() && (albumPanel.getReleaseDate().isEmpty()
          || albumPanel.getRecordLabel().isEmpty())) {
        return "Fill in the release year and record label on the Album Info tab.";
      }
    }
    return null;
  }

  private void step(int offset) {

    stopEditing();
    int target = tabs.getSelectedIndex() + offset;
    if (target < 0 || target >= tabs.getTabCount()) {
      return;
    }
    String reason = offset > 0 ? blockedReason(target) : null;
    if (reason != null) {
      setStatus(reason, ColorTheme.get().editAlbumStatusWarn);
      return;
    }
    setStatus(null, null);
    tabs.setSelectedIndex(target);
  }

  private void onTabShown() {

    stopEditing();
    switch (tabs.getSelectedIndex()) {
      case TAB_IDENTIFY -> {
        if (!lookedUp) {
          lookUpDisc();
        }
      }
      case TAB_ADD -> prefillDestination();
      default -> {
        // Nothing to prepare
      }
    }
    updateControls();
  }

  /** Brings tabs and buttons in line with the current state. */
  private void updateControls() {

    boolean ripping = ripMonitor != null;
    boolean busy = ripping || adding;
    for (int i = 0; i < tabs.getTabCount(); i++) {
      tabs.setEnabledAt(i, blockedReason(i) == null);
    }
    // Reading another disc would throw away the tracks ripped from this one.
    boolean discInUse = busy || tracks.hasRippedTracks();
    cbDrive.setEnabled(!discInUse);
    btnRefresh.setEnabled(!discInUse && !readingDisc);
    btnEject.setEnabled(!busy);
    chbRights.setEnabled(toc != null && !busy);
    boolean lastTab = tabs.getSelectedIndex() == TAB_ADD;
    boolean allRipped = tracks.allRipped();
    btnNext.setVisible(!lastTab);
    btnStart.setVisible(lastTab && !ripping && !allRipped);
    btnStop.setVisible(lastTab && ripping);
    btnAdd.setVisible(lastTab && !ripping && allRipped);
    btnStop.setEnabled(ripping && !ripMonitor.isCancelRequested());
    btnBack.setEnabled(!adding && tabs.getSelectedIndex() > 0);
    btnNext.setEnabled(!adding);
    btnAdd.setEnabled(!adding && !added && destinationValid && blockedReason(TAB_ADD) == null);
    cbGenreFolder.setEnabled(!adding && !added);
    tfNewGenre.setEnabled(!adding && !added);
    tfArtistFolder.setEnabled(!adding && !added && !isSoundtracks());
    tfAlbumFolder.setEnabled(!adding && !added);
  }

  private void doCancel() {

    stopEditing();
    if (adding) {
      setStatus("The album is being added to the library. Please wait.",
          ColorTheme.get().editAlbumStatusWarn);
    } else if (!added && (ripMonitor != null || tracks.hasRippedTracks())) {
      setStatus("Discard the tracks ripped from this CD?", ColorTheme.get().editAlbumStatusWarn);
      footerLayout.show(footerButtons, FOOTER_CONFIRM);
    } else {
      discardAndDismiss();
    }
  }

  private void discardAndDismiss() {
    discard();
    open = false;
    onDismiss.run();
  }

  private void doRipAnother() {
    String ejectDrive = drive;
    startOver(() -> ripper.eject(ejectDrive));
  }

  private void startOver() {
    startOver(null);
  }

  /** @param first run in the background before the drives are listed; its failure is ignored */
  private void startOver(Runnable first) {

    discard();
    footerLayout.show(footerButtons, FOOTER_NAVIGATE);
    setStatus(null, null);
    tabs.setSelectedIndex(TAB_SELECT);
    updateControls();
    if (first == null) {
      refreshDrives();
      return;
    }
    lblDisc.setText("Insert the next CD and press Refresh.");
    inBackground(() -> {
      first.run();
      return null;
    }, done -> {
      // Nothing to show
    }, error -> log.info("Could not eject the CD: {}", error));
  }

  /** Stops a rip in progress, deletes its files and empties the wizard. */
  private void discard() {

    session++;
    String folder = workFolder;
    if (ripMonitor != null) {
      // The ripping thread deletes the folder itself, once it has closed its file.
      ripMonitor.requestCancel();
      ripMonitor = null;
    } else if (folder != null) {
      SwingSecurityUtil.runAsync(() -> deleteWorkFolder(folder));
    }
    destinationTimer.stop();
    readingDisc = false;
    workFolder = null;
    added = false;
    resetDisc(null);
  }

  private void deleteWorkFolder(String folder) {
    try {
      ripper.deleteWorkFolder(folder);
    } catch (RuntimeException e) {
      log.warn("Could not delete [{}]: {}", folder, e.toString());
    }
  }

  private void resetDisc(DiscToc newToc) {

    stopEditing();
    toc = newToc;
    lookedUp = false;
    identified = false;
    release = null;
    compilationTouched = false;
    coverArtBrowsed = false;
    downloadedCoverArtUrl = "";
    destinationEdited = false;
    destinationValid = false;
    updating = true;
    try {
      chbRights.setSelected(false);
      releases.set(List.of());
      lblLookup.setText(" ");
      tfArtist.setText("");
      tfAlbum.setText("");
      tracks.setDisc(newToc);
      albumPanel.setSearchTerms("", "");
      albumPanel.clearResults();
      progressBar.setValue(0);
      lblDestination.setText(" ");
      lblResult.setText(" ");
    } finally {
      updating = false;
    }
  }

  // ═════════════════════════════════════════════════════════════════════════
  // TAB 1 - SELECT CD
  // ═════════════════════════════════════════════════════════════════════════

  private void refreshDrives() {

    lblDisc.setText("Looking for a CD drive...");
    inBackground(ripper::listDrives, drives -> {
      Object selected = cbDrive.getEditor().getItem();
      updating = true;
      try {
        cbDrive.removeAllItems();
        drives.forEach(cbDrive::addItem);
        // Keeps a drive the operator typed or picked earlier.
        if (selected != null && !selected.toString().isBlank()) {
          cbDrive.setSelectedItem(selected);
        }
      } finally {
        updating = false;
      }
      readDisc();
    }, lblDisc::setText);
  }

  private void readDisc() {

    if (readingDisc || ripMonitor != null || adding || tracks.hasRippedTracks()) {
      return;
    }
    Object item = cbDrive.getSelectedItem();
    String name = item == null ? "" : item.toString().strip();
    if (name.isEmpty()) {
      onDiscRead(null, null, "No CD drive was found. Connect one and press Refresh.");
      return;
    }

    readingDisc = true;
    updateControls();
    lblDisc.setText("Reading the disc in " + name + "...");
    DiscToc current = toc;
    String currentFolder = workFolder;
    inBackground(() -> {
      DiscToc read = ripper.readToc(name);
      // A different disc gets an empty folder, so nothing of the last one can be mixed in.
      boolean sameDisc = read.equals(current) && currentFolder != null;
      return new DiscRead(read, sameDisc ? currentFolder : ripper.createWorkFolder());
    }, result -> {
      drive = name;
      onDiscRead(result.toc(), result.workFolder(), null);
    }, error -> onDiscRead(null, workFolder, error));
  }

  private record DiscRead(DiscToc toc, String workFolder) {
  }

  private void onDiscRead(DiscToc read, String folder, String error) {

    readingDisc = false;
    workFolder = folder;
    if (read == null || !read.equals(toc)) {
      resetDisc(read);
    }
    lblDisc.setText(error != null ? error
        : String.format("Audio CD found: %d tracks, %s", read.audioTracks().size(),
            RipTrackTableModel.formatLength(read.audioSeconds())));
    updateControls();
  }

  private void doEject() {
    Object item = cbDrive.getSelectedItem();
    if (item != null && !item.toString().isBlank()) {
      inBackground(() -> {
        ripper.eject(item.toString().strip());
        return null;
      }, done -> setStatus(null, null), this::showError);
    }
  }

  // ═════════════════════════════════════════════════════════════════════════
  // TAB 2 - IDENTIFY
  // ═════════════════════════════════════════════════════════════════════════

  private void lookUpDisc() {
    lookedUp = true;
    DiscToc disc = toc;
    lookUp("Looking up the CD at MusicBrainz...", () -> ripper.lookupDisc(disc));
  }

  private void doSearch() {

    String artist = LibraryNames.searchArtist(tfArtist.getText().strip());
    String album = tfAlbum.getText().strip();
    if (artist.isEmpty() && album.isEmpty()) {
      setStatus("Enter an artist or an album to search for.",
          ColorTheme.get().editAlbumStatusWarn);
      return;
    }
    DiscToc disc = toc;
    lookUp("Searching MusicBrainz...", () -> ripper.searchReleases(artist, album, disc));
  }

  private void lookUp(String message, Supplier<List<DiscReleaseDto>> lookup) {

    setStatus(null, null);
    lblLookup.setText(message);
    inBackground(lookup, found -> {
      updating = true;
      try {
        releases.set(found);
      } finally {
        updating = false;
      }
      if (found.isEmpty()) {
        lblLookup.setText("No match. Search by artist and album, or press Enter by hand.");
      } else if (found.getFirst().exactMatch()) {
        lblLookup.setText("This CD was recognized. Choose the release that matches best.");
        if (!identified) {
          releaseTable.setRowSelectionInterval(0, 0);
        }
      } else {
        lblLookup.setText("Choose the release that matches this CD.");
      }
    }, error -> {
      lblLookup.setText("The lookup failed.");
      showError(error);
    });
  }

  private void choose(DiscReleaseDto chosen) {

    stopEditing();
    release = chosen;
    identified = true;
    compilationTouched = false;
    destinationEdited = false;
    String albumArtist = LibraryNames.albumArtist(chosen.artistName());
    tfArtist.setText(albumArtist);
    tfAlbum.setText(chosen.albumName());
    tracks.setNames(chosen);
    albumPanel.setSearchTerms(albumArtist, chosen.albumName());
    albumPanel.showResults(List.of(new AlbumMetadataDto(albumArtist, chosen.albumName(),
        chosen.recordLabel(), chosen.releaseDate(), chosen.genre(), chosen.coverArtUrl(), false,
        chosen.releaseDate().isEmpty())));
    updateControls();
  }

  private void doEnterByHand() {

    updating = true;
    try {
      releaseTable.clearSelection();
    } finally {
      updating = false;
    }
    release = null;
    identified = true;
    compilationTouched = false;
    destinationEdited = false;
    String albumArtist = LibraryNames.albumArtist(tfArtist.getText().strip());
    // The songs of a compilation each have their own artist.
    tracks.clearNames(LibraryNames.COMPILATIONS.equalsIgnoreCase(albumArtist) ? "" : albumArtist);
    albumPanel.setSearchTerms(albumArtist, tfAlbum.getText().strip());
    albumPanel.clearResults();
    updateControls();
    step(1);
  }

  // ═════════════════════════════════════════════════════════════════════════
  // TAB 3 - TRACKS
  // ═════════════════════════════════════════════════════════════════════════

  private void doStartRip() {

    stopEditing();
    tracks.retryFailed();
    if (tracks.nextToRip() == null) {
      setStatus("All selected tracks have already been ripped.",
          ColorTheme.get().editAlbumStatusInfo);
      return;
    }
    setStatus(null, null);
    ripNext();
  }

  private void doStopRip() {
    if (ripMonitor != null) {
      ripMonitor.requestCancel();
      updateControls();
    }
  }

  private void ripNext() {

    RipTrackTableModel.Row row = tracks.nextToRip();
    if (row == null) {
      onRipFinished();
      return;
    }

    RipMonitor monitor = new RipMonitor(percent -> SwingUtilities.invokeLater(() -> {
      if (tracks.isRipping(row)) {
        tracks.setPercent(row, percent);
      }
    }));
    ripMonitor = monitor;
    tracks.setState(row, RipTrackTableModel.State.RIPPING, "");
    updateControls();

    int mine = session;
    String fromDrive = drive;
    String folder = workFolder;
    DiscToc disc = toc;
    SwingSecurityUtil.runAsync(() -> {
      RipTrackTableModel.State state = RipTrackTableModel.State.DONE;
      String error = "";
      try {
        ripper.ripTrack(fromDrive, disc, row.discTrackNumber(), folder, monitor);
      } catch (CdRipCancelledException e) {
        state = RipTrackTableModel.State.WAITING;
      } catch (Throwable e) {
        state = RipTrackTableModel.State.FAILED;
        error = messageOf(e);
      }
      if (mine != session) {
        deleteWorkFolder(folder);
        return;
      }
      RipTrackTableModel.State finalState = state;
      String finalError = error;
      SwingUtilities.invokeLater(() -> {
        if (mine != session) {
          return;
        }
        tracks.setState(row, finalState, finalError);
        if (!finalError.isEmpty()) {
          showError(finalError);
        }
        if (monitor.isCancelRequested()) {
          ripMonitor = null;
          setStatus("Stopped. Start rip continues with the remaining tracks.",
              ColorTheme.get().editAlbumStatusInfo);
          updateControls();
        } else {
          ripNext();
        }
      });
    });
  }

  private void onRipFinished() {

    ripMonitor = null;
    long failed = tracks.failedCount();
    if (failed > 0) {
      setStatus(failed + (failed == 1 ? " track" : " tracks") + " could not be ripped. Clean the "
          + "disc and press Start rip, or clear the Rip box on the Tracks tab to leave it out.",
          ColorTheme.get().editAlbumStatusError);
    } else {
      setStatus("All tracks have been ripped. Press Add to library to finish.",
          ColorTheme.get().editAlbumStatusSuccess);
    }
    updateControls();
  }

  private void doSetArtistOnAll() {

    stopEditing();
    int row = trackTable.getSelectedRow();
    String artist = row >= 0
        ? String.valueOf(tracks.getValueAt(row, RipTrackTableModel.COLUMN_ARTIST))
        : albumPanel.getArtistName();
    if (artist.isBlank() || LibraryNames.COMPILATIONS.equalsIgnoreCase(artist)) {
      setStatus("Select the row whose song artist all tracks should get.",
          ColorTheme.get().editAlbumStatusWarn);
      return;
    }
    tracks.setArtistOnAll(artist);
  }

  private void onTracksChanged() {

    boolean compilation = LibraryNames.isCompilation(tracks.selectedArtists());
    lblCompilation.setText(compilation ? "Compilation: song artists differ" : " ");
    if (!compilationTouched) {
      chbCompilation.setSelected(compilation);
    }
    progressBar.setValue(tracks.overallPercent());
    lblProgress.setText(tracks.progressText());
    showSelectedTrack();
    if (!updating) {
      updateControls();
    }
  }

  private void showSelectedTrack() {

    int row = trackTable.getSelectedRow();
    if (row < 0 || row >= tracks.getRowCount()) {
      lblFileName.setText(" ");
      return;
    }
    String error = tracks.row(row).error();
    lblFileName.setText(error.isEmpty() ? "File: " + tracks.fileName(row) : error);
  }

  private void stopEditing() {
    if (trackTable.isEditing()) {
      trackTable.getCellEditor().stopCellEditing();
    }
  }

  // ═════════════════════════════════════════════════════════════════════════
  // TAB 4 - ALBUM INFO
  // ═════════════════════════════════════════════════════════════════════════

  private File browsedCoverArtFile() {
    return new File(ripper.coverArtPath(workFolder));
  }

  private void onCoverArtBrowsed(ImageIcon icon) {
    albumPanel.setCoverArtUrl("");
    coverArtBrowsed = true;
    downloadedCoverArtUrl = "";
    albumPanel.showCoverArt(icon);
  }

  private void onAlbumInfoChanged() {
    if (albumPanel == null || updating) {
      return;
    }
    if (!albumPanel.getCoverArtUrl().isEmpty()) {
      coverArtBrowsed = false;
    }
    updateControls();
  }

  // ═════════════════════════════════════════════════════════════════════════
  // TAB 5 - ADD TO LIBRARY
  // ═════════════════════════════════════════════════════════════════════════

  private void prefillDestination() {

    if (added || adding) {
      return;
    }
    boolean useGenre = ripper.isUseGenre();
    lblGenreFolder.setVisible(useGenre);
    cbGenreFolder.setVisible(useGenre);
    showNewGenreField();

    if (destinationEdited) {
      checkDestination();
      return;
    }

    String album = albumPanel.getAlbumName();
    boolean releaseAlbum = release != null && release.albumName().equals(album);
    updating = true;
    try {
      tfArtistFolder.setText(
          chbCompilation.isSelected() ? LibraryNames.COMPILATIONS
              : LibraryNames.albumArtist(albumPanel.getArtistName()));
      tfAlbumFolder.setText(releaseAlbum ? release.albumFolderName() : album);
    } finally {
      updating = false;
    }
    if (useGenre) {
      inBackground(() -> {
        List<GenreChoice> choices = new ArrayList<>();
        ripper.getGenreFolders().forEach(folder -> choices.add(new GenreChoice(folder, false)));
        ripper.getIgnoredGenreFolders()
            .forEach(folder -> choices.add(new GenreChoice(folder, true)));
        return choices;
      }, this::showGenreFolders, this::showError);
    } else {
      checkDestination();
    }
  }

  /** An entry of the genre list; {@link #NEW} stands for a genre typed below it. */
  private record GenreChoice(String folder, boolean ignored) {

    private static final GenreChoice NEW = new GenreChoice("", false);

    @Override
    public String toString() {
      return this == NEW ? "New genre..." : ignored ? folder + " (ignored)" : folder;
    }
  }

  private boolean isNewGenre() {
    return cbGenreFolder.getSelectedItem() == GenreChoice.NEW;
  }

  private void showNewGenreField() {
    boolean visible = cbGenreFolder.isVisible() && isNewGenre();
    lblNewGenre.setVisible(visible);
    tfNewGenre.setVisible(visible);
  }

  private void showGenreFolders(List<GenreChoice> choices) {

    String genre = release == null || release.genre().isBlank() ? ""
        : GenreNormalizer.normalize(release.genre());
    // "Soundtrack" is the genre; the library's folder for it is called Soundtracks.
    String wanted = genre.equals("Soundtrack") ? LibraryNames.SOUNDTRACKS : genre;
    GenreChoice suggestion = choices.stream()
        .filter(choice -> lastLevel(choice.folder()).equalsIgnoreCase(wanted)).findFirst()
        .orElse(null);
    updating = true;
    try {
      cbGenreFolder.removeAllItems();
      choices.forEach(cbGenreFolder::addItem);
      cbGenreFolder.addItem(GenreChoice.NEW);
      cbGenreFolder.setSelectedItem(suggestion);
      tfNewGenre.setText("");
    } finally {
      updating = false;
    }
    checkDestination();
  }

  private static String lastLevel(String folder) {
    return folder.substring(folder.lastIndexOf('/') + 1).strip();
  }

  private String genreFolder() {
    if (isNewGenre()) {
      return tfNewGenre.getText().strip();
    }
    return cbGenreFolder.getSelectedItem() instanceof GenreChoice choice ? choice.folder() : "";
  }

  /** The genre in the list that the operator typed as a new one, or null. */
  private GenreChoice typedExistingGenre() {

    if (isNewGenre()) {
      String typed = genreFolder().replaceAll("\\s*/\\s*", "/").replaceAll("^/+|/+$", "");
      for (int i = 0; i < cbGenreFolder.getItemCount(); i++) {
        GenreChoice choice = cbGenreFolder.getItemAt(i);
        if (choice != GenreChoice.NEW && choice.folder().equalsIgnoreCase(typed)) {
          return choice;
        }
      }
    }
    return null;
  }

  private boolean isSoundtracks() {
    return cbGenreFolder.isVisible()
        && LibraryNames.SOUNDTRACKS.equalsIgnoreCase(lastLevel(genreFolder()));
  }

  private AlbumLocationDto albumLocation() {
    return new AlbumLocationDto(cbGenreFolder.isVisible() ? genreFolder() : "",
        tfArtistFolder.getText().strip(), tfAlbumFolder.getText().strip());
  }

  private void onDestinationEdited() {
    if (updating || added) {
      return;
    }
    destinationEdited = true;
    destinationValid = false;
    updateControls();
    destinationTimer.restart();
  }

  /** Shows where the album will go, and whether that folder is free. */
  private void checkDestination() {

    destinationTimer.stop();
    destinationValid = false;
    lblIgnored.setText(" ");
    updateControls();
    AlbumLocationDto location = albumLocation();
    int check = ++destinationCheck;
    GenreChoice existing = typedExistingGenre();
    if (existing != null) {
      lblDestination.setText(existing.folder() + " is already in the list. Choose it there.");
      return;
    }
    inBackground(() -> {
      String folder = ripper.resolveAlbumFolder(location);
      return new Destination(folder, Files.exists(Path.of(folder)), ripper.isIgnored(folder));
    }, destination -> {
      if (check == destinationCheck && !adding && !added) {
        destinationValid = !destination.exists();
        lblDestination.setText(destination.folder() + (destination.exists()
            ? "  already exists. Enter another album folder name." : "  (will be created)"));
        lblIgnored.setText(destination.ignored() ? "This genre is ignored. The album will be saved, "
            + "but not shown until you un-ignore it in Edit Genres." : " ");
        updateControls();
      }
    }, error -> {
      if (check == destinationCheck) {
        lblDestination.setText(error);
      }
    });
  }

  private record Destination(String folder, boolean exists, boolean ignored) {
  }

  private void doAdd() {

    stopEditing();
    AlbumLocationDto location = albumLocation();
    String url = albumPanel.getCoverArtUrl();
    boolean download = !url.isEmpty() && !url.equals(downloadedCoverArtUrl);
    boolean noCoverArt = url.isEmpty() && !coverArtBrowsed;
    String genre = cbGenreFolder.isVisible() ? lastLevel(location.genreFolder())
        : release == null || release.genre().isBlank() ? ""
            : GenreNormalizer.normalize(release.genre());
    List<RippedTrackDto> ripped = tracks.rippedTracks();
    String folder = workFolder;
    AddRippedAlbumRequest request = new AddRippedAlbumRequest(folder, location,
        albumPanel.getAlbumName(), genre, albumPanel.getReleaseDate(),
        albumPanel.getRecordLabel(), url, albumPanel.isExplicit(), ripped);

    adding = true;
    updateControls();
    setStatus(null, null);
    progressBar.setStringPainted(false);
    progressBar.setIndeterminate(true);
    showAddProgress(download ? "Downloading the cover art..." : "Adding the album...");

    // The scan reports far more often than is worth painting; show the latest a few times a second.
    AtomicReference<ScanProgressMonitor.Progress> latest = new AtomicReference<>();
    ScanProgressMonitor monitor = new ScanProgressMonitor(latest::set);
    Timer scanTimer = new Timer(SCAN_REFRESH_MILLIS, e -> showScanProgress(latest.get()));
    scanTimer.start();

    inBackground(() -> {
      if (download) {
        ripper.downloadCoverArt(folder, url);
        SwingUtilities.invokeLater(() -> {
          downloadedCoverArtUrl = url;
          showAddProgress("Adding the album...");
        });
      } else if (noCoverArt) {
        deleteCoverArt(folder);
      }
      return ripper.addAlbumToLibrary(request, monitor);
    }, result -> {
      scanTimer.stop();
      endAddProgress();
      added = true;
      onAdded(result, ripped.size());
    }, error -> {
      scanTimer.stop();
      endAddProgress();
      showError(error);
      // The album may be in place already, with only the scan having failed.
      checkDestination();
    });
  }

  /** Shown under the progress bar, where the result will appear. */
  private void showAddProgress(String message) {
    if (adding) {
      lblResult.setForeground(ColorTheme.get().editAlbumStatusInfo);
      lblResult.setText(message);
    }
  }

  private void endAddProgress() {
    adding = false;
    progressBar.setIndeterminate(false);
    progressBar.setStringPainted(true);
    lblResult.setText(" ");
  }

  private void deleteCoverArt(String folder) {
    try {
      Files.deleteIfExists(Path.of(ripper.coverArtPath(folder)));
    } catch (java.io.IOException e) {
      throw new CdRipperException("The old cover art could not be deleted: " + e.getMessage(), e);
    }
  }

  private void showScanProgress(ScanProgressMonitor.Progress progress) {
    if (progress != null) {
      showAddProgress(switch (progress.phase()) {
        case DISCOVERING -> String.format("Scanning the library: %,d albums, %,d songs found",
            progress.albumsFound(), progress.songsFound());
        case PROCESSING -> String.format("Scanning the library: %,d of %,d albums",
            progress.albumsProcessed(), progress.albumsFound());
        case SAVING -> "Saving the song library...";
      });
    }
  }

  private void onAdded(AddRippedAlbumResult result, int songCount) {

    lblDestination.setText(result.albumFolder());
    lblIgnored.setText(" ");
    setStatus(null, null);
    if (result.ignored()) {
      lblResult.setForeground(ColorTheme.get().editAlbumStatusSuccess);
      lblResult.setText("1 album and " + count(songCount, "song") + " saved.");
      setStatus(genreFolder() + " is ignored. Un-ignore it in Edit Genres to show the album.",
          ColorTheme.get().editAlbumStatusWarn);
    } else if (result.inLibrary()) {
      lblResult.setForeground(ColorTheme.get().editAlbumStatusSuccess);
      lblResult.setText("1 album and " + count(songCount, "song") + " added.");
      setStatus(otherChanges(result.delta(), songCount), ColorTheme.get().editAlbumStatusInfo);
    } else {
      lblResult.setForeground(ColorTheme.get().editAlbumStatusWarn);
      lblResult.setText("The files were saved, but the album is not in the library.");
      setStatus(result.licenseLimitNotice() != null ? result.licenseLimitNotice()
          : "Use Rescan Library to add it.", ColorTheme.get().editAlbumStatusWarn);
    }
    footerLayout.show(footerButtons, FOOTER_DONE);
    updateControls();
    onLibraryChanged.run();
  }

  /** Changes to the music folder made outside the wizard, which the same scan picked up. */
  private static String otherChanges(LibraryDelta delta, int songCount) {

    if (delta == null || (delta.albumsAdded() == 1 && delta.albumsRemoved() == 0
        && delta.songsAdded() == songCount && delta.songsRemoved() == 0)) {
      return null;
    }
    return String.format("The scan also found other changes. In total: albums %,d added, %,d "
        + "removed; songs %,d added, %,d removed.", delta.albumsAdded(), delta.albumsRemoved(),
        delta.songsAdded(), delta.songsRemoved());
  }

  private static String count(int number, String noun) {
    return String.format("%,d %s", number, number == 1 ? noun : noun + "s");
  }

  // ═════════════════════════════════════════════════════════════════════════
  // HELPERS
  // ═════════════════════════════════════════════════════════════════════════

  /** Runs service work off the EDT; the callbacks run on it, unless the CD was discarded. */
  private <T> void inBackground(Supplier<T> work, Consumer<T> onDone, Consumer<String> onError) {

    int mine = session;
    SwingSecurityUtil.runAsync(() -> {
      T result = null;
      String error = null;
      try {
        result = work.get();
      } catch (Throwable e) {
        error = messageOf(e);
      }
      T finalResult = result;
      String finalError = error;
      SwingUtilities.invokeLater(() -> {
        if (mine != session) {
          return;
        }
        if (finalError == null) {
          onDone.accept(finalResult);
        } else {
          onError.accept(finalError);
        }
      });
    });
  }

  private static String messageOf(Throwable e) {
    if (e instanceof CdRipperException) {
      return e.getMessage();
    }
    log.error("Rip CD failed", e);
    return "Unexpected error: " + (e.getMessage() == null ? e.toString() : e.getMessage());
  }

  private void showError(String message) {
    setStatus(message, ColorTheme.get().editAlbumStatusError);
  }

  private void setStatus(String message, Color color) {
    lblStatus.setText(message == null || message.isBlank() ? " " : message);
    lblStatus.setToolTipText(message);
    lblStatus.setForeground(color == null ? ColorTheme.get().editAlbumStatusInfo : color);
  }

  private static JPanel column() {
    JPanel panel = new JPanel();
    panel.setOpaque(false);
    panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));
    return panel;
  }

  private static JPanel pinnedToTop(JPanel content) {
    JPanel panel = new JPanel(new BorderLayout());
    panel.add(content, BorderLayout.NORTH);
    return panel;
  }

  private static JPanel row(int alignment, Component... components) {
    JPanel panel = new JPanel(new FlowLayout(alignment, 10, 4));
    panel.setOpaque(false);
    panel.setAlignmentX(LEFT_ALIGNMENT);
    for (Component component : components) {
      panel.add(component);
    }
    return panel;
  }

  private static void addField(JPanel form, int gridy, JLabel label, JComponent field) {
    GridBagConstraints gbc = new GridBagConstraints();
    gbc.gridy = gridy;
    gbc.insets = new Insets(6, 10, 6, 10);
    gbc.anchor = GridBagConstraints.WEST;
    form.add(label, gbc);
    gbc.fill = GridBagConstraints.HORIZONTAL;
    gbc.weightx = 1.0;
    form.add(field, gbc);
  }

  private static void styleCombo(JComboBox<?> combo, int width) {
    combo.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, LayoutTheme.get().fontSizeAdminArtist));
    combo.setBackground(ColorTheme.get().editAlbumCardBg);
    combo.setForeground(ColorTheme.get().textPrimary);
    combo.setMaximumRowCount(12);
    // The look and feel shows a disabled combo box in pale grey on white.
    combo.setRenderer(new DefaultListCellRenderer() {
      @Override
      public void setBackground(Color color) {
        super.setBackground(combo.isEnabled() ? color : combo.getBackground());
      }

      @Override
      public void setForeground(Color color) {
        super.setForeground(combo.isEnabled() ? color : ColorTheme.get().textMuted);
      }
    });
    combo.setPreferredSize(new Dimension(width, 32));
    if (combo.getEditor().getEditorComponent() instanceof JTextField field) {
      CardControls.styleTextField(field);
    }
  }

  private static void styleTable(JTable table, int... columnWidths) {
    table.setBackground(ColorTheme.get().bgList);
    table.setForeground(ColorTheme.get().textPrimary);
    table.setGridColor(ColorTheme.get().colorAdminSeparator);
    table.setSelectionBackground(ColorTheme.get().bgListSelected);
    table.setSelectionForeground(ColorTheme.get().textPrimary);
    table.setRowHeight(28);
    table.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, LayoutTheme.get().fontSizeAdminAlbum));
    table.getTableHeader()
        .setFont(new Font(Font.SANS_SERIF, Font.BOLD, LayoutTheme.get().fontSizeAdminArtist));
    table.getTableHeader().setReorderingAllowed(false);
    table.setFillsViewportHeight(true);
    for (int i = 0; i < columnWidths.length; i++) {
      table.getColumnModel().getColumn(i).setPreferredWidth(columnWidths[i]);
    }
  }

  private static JScrollPane scroll(JTable table) {
    JScrollPane pane = new JScrollPane(table);
    pane.setBorder(BorderFactory.createLineBorder(ColorTheme.get().editAlbumBorderGray));
    pane.getViewport().setBackground(ColorTheme.get().bgList);
    return pane;
  }

  private static void onEdit(JTextField field, Runnable action) {
    field.getDocument().addDocumentListener(new DocumentListener() {
      @Override
      public void insertUpdate(DocumentEvent e) {
        action.run();
      }

      @Override
      public void removeUpdate(DocumentEvent e) {
        action.run();
      }

      @Override
      public void changedUpdate(DocumentEvent e) {
        action.run();
      }
    });
  }

  /** The releases found for the CD. */
  private static final class ReleaseTableModel extends AbstractTableModel {

    private static final long serialVersionUID = 1L;
    private static final String[] COLUMN_NAMES =
        {"Artist", "Album", "Year", "Label", "Country", "Tracks", "Match"};

    private final transient List<DiscReleaseDto> releases = new ArrayList<>();

    void set(List<DiscReleaseDto> found) {
      releases.clear();
      releases.addAll(found);
      fireTableDataChanged();
    }

    DiscReleaseDto get(int row) {
      return releases.get(row);
    }

    @Override
    public int getRowCount() {
      return releases.size();
    }

    @Override
    public int getColumnCount() {
      return COLUMN_NAMES.length;
    }

    @Override
    public String getColumnName(int column) {
      return COLUMN_NAMES[column];
    }

    @Override
    public Object getValueAt(int row, int column) {
      DiscReleaseDto release = releases.get(row);
      return switch (column) {
        case 0 -> LibraryNames.albumArtist(release.artistName());
        case 1 -> release.albumFolderName();
        case 2 -> release.releaseDate();
        case 3 -> release.recordLabel();
        case 4 -> release.country();
        case 5 -> release.tracks().size();
        default -> release.exactMatch() ? "Exact disc" : "Similar";
      };
    }
  }
}
