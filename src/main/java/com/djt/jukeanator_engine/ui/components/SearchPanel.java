package com.djt.jukeanator_engine.ui.components;

import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Frame;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridBagLayout;
import java.awt.RenderingHints;
import java.util.List;
import java.util.Objects;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.border.EmptyBorder;
import com.djt.jukeanator_engine.domain.songlibrary.dto.AlbumDto;
import com.djt.jukeanator_engine.domain.songlibrary.dto.ArtistDto;
import com.djt.jukeanator_engine.domain.songlibrary.dto.SearchTotalsDto;
import com.djt.jukeanator_engine.domain.songlibrary.dto.SearchResultDto;
import com.djt.jukeanator_engine.domain.songlibrary.model.MediaType;
import com.djt.jukeanator_engine.domain.songlibrary.dto.SongDto;
import com.djt.jukeanator_engine.domain.songlibrary.service.SongLibraryService;
import com.djt.jukeanator_engine.domain.songqueue.service.SongQueueService;
import com.djt.jukeanator_engine.domain.useractivity.model.UserActivityType;
import com.djt.jukeanator_engine.domain.useractivity.service.UserActivityService;
import com.djt.jukeanator_engine.ui.model.CreditManager;

public class SearchPanel extends JPanel implements TabNavigator {

  private static final long serialVersionUID = 1L;

  // ── Palette ───────────────────────────────────────────────────────────────
  private static final Color ACCENT_BLUE = new Color(0, 210, 255);
  private static final Color TEXT_PRIMARY = Color.WHITE;

  // ── Layout constants — sourced from LayoutTheme ───────────────────────────
  // All pixel values previously declared here as local static constants are now
  // read from LayoutTheme.get() at use-site so that portrait / small-screen
  // themes override them from one place.

  // ── Card names ────────────────────────────────────────────────────────────
  public static final String CARD_ENTRY = "ENTRY";
  public static final String CARD_RESULTS = "RESULTS";
  public static final String CARD_ARTIST = "ARTIST";
  public static final String CARD_DETAIL = "DETAIL";

  // ── Type-ahead only searches once the (trimmed) query has at least this many characters ──
  private static final int MIN_TYPE_AHEAD_SEARCH_CHARS = 3;

  private final CardLayout cardLayout = new CardLayout();
  private final JPanel rootPanel = new JPanel(cardLayout);

  private final StringBuilder searchBuffer = new StringBuilder();
  private String currentQuery;
  private final PagedCategoryBuffer<ArtistDto> artistBuffer;
  private final PagedCategoryBuffer<AlbumDto> albumBuffer;
  private final PagedCategoryBuffer<SongDto> songBuffer;
  private int artistsOffset = 0;
  private int albumsOffset = 0;
  private int songsOffset = 0;

  // ── True, unpaginated result totals for currentQuery — refetched only when the query changes,
  // so repeated column-navigation rebuilds don't re-hit the service. ───────────────────────────
  private String totalsQuery;
  private boolean totalsVideoKaraokeOnly;
  private int totalArtists = -1;
  private int totalAlbums = -1;
  private int totalSongs = -1;

  // ── "Video/Karaoke Only" ─────────────────────────────────────────────────
  /** Which of videos and karaoke can be searched; the switch is hidden when empty. */
  private List<MediaType> videoKaraokeTypes = List.of();
  /** Search finds either music or videos/karaoke, never both. */
  private boolean videoKaraokeOnly;
  private JPanel entryVideoKaraokeRow;

  private JLabel entrySearchLabel;
  private JLabel resultsSearchLabel;

  private final JPanel resultsCard = new JPanel(new BorderLayout());

  // ── Single shared on-screen keyboard ─────────────────────────────────────
  // Built once and moved between the entry card and the results card so its
  // ABC / NUMERIC mode persists across searches; only explicitly reset to ABC
  // when the Search tab is (re-)entered via resetSearch().
  private KeyboardPanel keyboard;
  private JPanel entryKeyboardSlot;

  /**
   * Physical keyboard input (a keyboard attached during PC setup or manual testing), active while
   * the on-screen keyboard is visible (entry or results card) and no card floats above this tab:
   * characters extend the query exactly like the on-screen keys, Backspace deletes, Enter searches,
   * Ctrl+V pastes. The configured payment keys (bill acceptor, card reader) and Escape pass through
   * to the frame, so a bill or card pulse arriving while a patron searches still adds credits and
   * the Escape admin shortcut still works; those characters must be entered on the on-screen keys.
   */
  private final PhysicalKeyboardInput physicalKeyboard = new PhysicalKeyboardInput(this,
      () -> keyboard != null && keyboard.isShowing()
          && !(SwingUtilities.getWindowAncestor(this) instanceof JukeANatorFrame frame
              && frame.floatingOverlayShowing()),
      new PhysicalKeyboardInput.Target() {
        @Override
        public void type(String text) {
          searchBuffer.append(text);
          syncSearchLabel();
          if (enableTypeAheadSearch)
            typeAheadSearch();
        }

        @Override
        public void backspace() {
          if (searchBuffer.length() > 0) {
            searchBuffer.deleteCharAt(searchBuffer.length() - 1);
            syncSearchLabel();
            if (enableTypeAheadSearch)
              typeAheadSearch();
          }
        }

        @Override
        public void enter() {
          // Type-ahead may already be showing results for this exact query.
          if (!searchBuffer.toString().trim().equals(currentQuery))
            executeSearch();
        }
      }, this::isPassThroughKey);

  private AlbumDetailCard currentDetailCard;

  // ── Tracks which card to return to when the detail card's BACK button is
  // pressed — CARD_RESULTS (or CARD_ENTRY if no search has run yet) if the
  // album was opened from the result columns, CARD_ARTIST if it was opened
  // from the artist detail panel. ─────────────────────────────────────────
  private String detailReturnCard = CARD_ENTRY;

  // ── Dependencies ──────────────────────────────────────────────────────────
  private final char incrementCreditsKey;
  private final CreditManager creditManager;
  private final SongLibraryService songLibraryService;
  private final SongQueueService songQueueService;
  private final UserActivityService userActivityService;
  private final ImageLoader imageLoader;
  private final int priorityCostMultiplier;
  private final int popularityT1;
  private final int popularityT2;
  private final int popularityT3;
  private final boolean enableTypeAheadSearch;

  // ── Resolution-aware grid profile for the album sub-grid (artist detail) ──
  private final LayoutTheme.GridProfile albumGridProfile;

  // ─────────────────────────────────────────────────────────────────────────
  // CONSTRUCTOR
  // ─────────────────────────────────────────────────────────────────────────
  public SearchPanel(char incrementCreditsKey, CreditManager creditManager,
      SongLibraryService songLibraryService, SongQueueService songQueueService,
      UserActivityService userActivityService, ImageLoader imageLoader,
      int priorityCostMultiplier, int popularityT1, int popularityT2, int popularityT3,
      boolean enableTypeAheadSearch, LayoutTheme.GridProfile albumGridProfile) {

    this.incrementCreditsKey = incrementCreditsKey;
    this.creditManager = creditManager;
    this.songLibraryService = songLibraryService;
    this.songQueueService = songQueueService;
    this.userActivityService = userActivityService;
    this.imageLoader = imageLoader;
    this.priorityCostMultiplier = priorityCostMultiplier;
    this.popularityT1 = popularityT1;
    this.popularityT2 = popularityT2;
    this.popularityT3 = popularityT3;
    this.enableTypeAheadSearch = enableTypeAheadSearch;
    this.albumGridProfile = albumGridProfile;

    int serverPageSize = songLibraryService.getSearchResultPageSize();
    this.artistBuffer = new PagedCategoryBuffer<>(serverPageSize);
    this.albumBuffer = new PagedCategoryBuffer<>(serverPageSize);
    this.songBuffer = new PagedCategoryBuffer<>(serverPageSize);

    setLayout(new BorderLayout());
    setOpaque(false);

    rootPanel.setOpaque(false);
    add(rootPanel, BorderLayout.CENTER);

    resultsCard.setOpaque(false);

    JPanel entryCard = buildEntryCard();
    entryCard.setName(CARD_ENTRY);
    rootPanel.add(entryCard, CARD_ENTRY);

    resultsCard.setName(CARD_RESULTS);
    rootPanel.add(resultsCard, CARD_RESULTS);

    JPanel artistPlaceholder = placeholder();
    artistPlaceholder.setName(CARD_ARTIST);
    rootPanel.add(artistPlaceholder, CARD_ARTIST);

    JPanel detailPlaceholder = placeholder();
    detailPlaceholder.setName(CARD_DETAIL);
    rootPanel.add(detailPlaceholder, CARD_DETAIL);

    cardLayout.show(rootPanel, CARD_ENTRY);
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

  /** Escape and the payment keys are left to the frame's own key bindings. */
  private boolean isPassThroughKey(java.awt.event.KeyEvent e) {
    if (e.getKeyCode() == java.awt.event.KeyEvent.VK_ESCAPE) {
      return true;
    }
    char c = e.getKeyChar();
    return c != java.awt.event.KeyEvent.CHAR_UNDEFINED
        && SwingUtilities.getWindowAncestor(this) instanceof JukeANatorFrame frame
        && frame.isPaymentKey(c);
  }

  @Override
  public void pushAlbumDetail(AlbumDto album) {

    Frame owner = (Frame) SwingUtilities.getWindowAncestor(this);
    AlbumDto full = fetchFull(album);

    userActivityService.recordSwingActivity(songLibraryService.getOwnLocationId(),
        UserActivityType.ALBUM_VIEWED, java.util.Map.of("tab", "SEARCH", "albumId",
            full.albumId(), "albumName", full.albumName()));

    // Remember which card was visible before navigating to the detail card so
    // the BACK button can return the user to the correct screen (the search
    // results or the artist detail panel).
    detailReturnCard = currentVisibleCard();

    // Read from the clicked album, not the refetched one: a search album result reached solely by
    // a song-artist match, or another artist's album (e.g. a compilation) opened from an artist's
    // detail panel, carries these, narrowing its track list to the matching tracks.
    currentDetailCard =
        new AlbumDetailCard(owner, full, imageLoader, songQueueService, priorityCostMultiplier,
            popularityT1, popularityT2, popularityT3, this, creditManager, incrementCreditsKey,
            album.visibleSongIds());

    replaceCard(CARD_DETAIL, currentDetailCard);
    cardLayout.show(rootPanel, CARD_DETAIL);
  }

  @Override
  public void popToRoot() {
    currentDetailCard = null;
    cardLayout.show(rootPanel, detailReturnCard);
  }

  /**
   * Resets the Search tab to its initial entry state (blank query, no results, ABC keyboard).
   * Called each time the Search tab is selected, and after 10 minutes of inactivity as part of
   * resetting every tab to its default state.
   */
  public void resetToDefaultView() {
    videoKaraokeOnly = false;
    videoKaraokeTypes =
        songLibraryService.getVideoKaraokeTypes(songLibraryService.getOwnLocationId());
    fillVideoKaraokeRow(entryVideoKaraokeRow);
    resetSearch();
  }

  /** Shows the switch, named after what the library has, or nothing on a music-only jukebox. */
  private void fillVideoKaraokeRow(JPanel row) {

    row.removeAll();
    row.setVisible(!videoKaraokeTypes.isEmpty());
    if (!videoKaraokeTypes.isEmpty()) {
      JLabel label = new JLabel(videoKaraokeLabel(videoKaraokeTypes));
      label.setForeground(TEXT_PRIMARY);
      label.setFont(new Font(Font.SANS_SERIF, Font.BOLD, LayoutTheme.get().fontSizeSortLabel));
      ToggleSwitch toggle = new ToggleSwitch(videoKaraokeOnly);
      toggle.setName(UiComponentNames.SEARCH_VIDEO_KARAOKE_TOGGLE);
      toggle.setToggleListener(on -> {
        videoKaraokeOnly = on;
        if (currentQuery != null) {
          executeSearch();
        }
      });
      row.add(label);
      row.add(toggle);
    }
    row.revalidate();
    row.repaint();
  }

  static String videoKaraokeLabel(List<MediaType> types) {
    if (types.size() > 1) {
      return "Video/Karaoke Only";
    }
    return types.contains(MediaType.KARAOKE) ? "Karaoke Only" : "Videos Only";
  }

  // ─────────────────────────────────────────────────────────────────────────
  // HERO PANEL WITH ENHANCED LIGHTENING GLASS OVERLAY
  // ─────────────────────────────────────────────────────────────────────────

  private JPanel buildEntryCard() {
    JPanel root = new JPanel(new BorderLayout());
    root.setOpaque(false);

    // Outer alignment container shell ensuring margins allow background gradient to pass through
    JPanel heroWrapper = new JPanel(new BorderLayout());
    heroWrapper.setOpaque(false);
    heroWrapper.setBorder(new EmptyBorder(0, LayoutTheme.get().searchPanelPaddingHorizontal, 0,
        LayoutTheme.get().searchPanelPaddingHorizontal));

    // Enhanced inner panel incorporating the exact same frosted glass lighten execution as the
    // keyboard panel
    JPanel enhancedHeroBody = new JPanel(new GridBagLayout()) {
      private static final long serialVersionUID = 1L;

      @Override
      protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

        // Exact lightened glass alpha layer setup matching keyboard panel style
        g2.setColor(new Color(255, 255, 255, 30));
        g2.fillRect(0, 0, getWidth(), getHeight());

        g2.dispose();
        super.paintComponent(g);
      }
    };
    enhancedHeroBody.setOpaque(false);
    enhancedHeroBody.setPreferredSize(new Dimension(100, LayoutTheme.get().searchHeroHeight));

    JLabel heroLabel = new JLabel("Search for your favorite music.");
    heroLabel.setForeground(TEXT_PRIMARY);
    heroLabel.setFont(new Font(Font.SANS_SERIF, Font.BOLD, LayoutTheme.get().fontSizeSearchHero));
    enhancedHeroBody.add(heroLabel);

    heroWrapper.add(enhancedHeroBody, BorderLayout.CENTER);

    JPanel searchBar = buildSearchBarPanel(false);
    searchBar.setPreferredSize(new Dimension(100, LayoutTheme.get().searchBarHeight));

    if (keyboard == null)
      keyboard = buildSearchKeyboard();

    root.add(searchBar, BorderLayout.NORTH);
    root.add(heroWrapper, BorderLayout.CENTER);

    // Item 1.3: small spacer between hero area and keyboard panel (small-landscape only;
    // zero height on other resolutions so no visual change elsewhere).
    entryKeyboardSlot = new JPanel(new BorderLayout());
    entryKeyboardSlot.setOpaque(false);
    int spacerH = LayoutTheme.get().searchHeroSpacerH;
    if (spacerH > 0) {
      JPanel spacer = new JPanel();
      spacer.setOpaque(false);
      spacer.setPreferredSize(new Dimension(1, spacerH));
      entryKeyboardSlot.add(spacer, BorderLayout.NORTH);
    }
    entryKeyboardSlot.add(keyboard, BorderLayout.CENTER);
    root.add(entryKeyboardSlot, BorderLayout.SOUTH);
    return root;
  }

  // ─────────────────────────────────────────────────────────────────────────
  // SEARCH BAR LAYOUT AND RE-ALIGNED BORDER
  // ─────────────────────────────────────────────────────────────────────────

  private JPanel buildSearchBarPanel(boolean forResults) {
    JPanel wrapper = new JPanel(new BorderLayout());
    wrapper.setOpaque(false);
    wrapper.setBorder(new EmptyBorder(LayoutTheme.get().searchBarWrapperPadV,
        LayoutTheme.get().searchPanelPaddingHorizontal, LayoutTheme.get().searchBarWrapperPadV,
        LayoutTheme.get().searchPanelPaddingHorizontal));

    JPanel bar = new JPanel(new BorderLayout(10, 0));
    bar.setBackground(Color.BLACK);
    // Asymmetrical clean white border setup: Top=2px, Left/Bottom/Right=1px
    bar.setBorder(BorderFactory.createMatteBorder(2, 1, 1, 1, Color.WHITE));

    JLabel lbl = new JLabel();
    lbl.setName(UiComponentNames.SEARCH_TEXT_LABEL);
    lbl.setFont(new Font(Font.SANS_SERIF, Font.BOLD, LayoutTheme.get().fontSizeSearchBar));
    lbl.setForeground(Color.WHITE);
    lbl.setOpaque(true);
    lbl.setBackground(Color.BLACK);
    lbl.setBorder(new EmptyBorder(LayoutTheme.get().searchBarLabelPadV, 16,
        LayoutTheme.get().searchBarLabelPadV, 16));
    lbl.setHorizontalAlignment(SwingConstants.CENTER);
    lbl.setText(searchBuffer.length() == 0 ? " " : searchBuffer.toString());

    if (forResults)
      resultsSearchLabel = lbl;
    else
      entrySearchLabel = lbl;

    bar.add(lbl, BorderLayout.CENTER);

    if (!enableTypeAheadSearch) {
      JButton btn = new JButton("SEARCH");
      btn.setName(UiComponentNames.SEARCH_BUTTON);
      btn.setPreferredSize(
          new Dimension(LayoutTheme.get().searchBtnW, LayoutTheme.get().searchBtnH));
      btn.setFont(new Font(Font.SANS_SERIF, Font.BOLD, LayoutTheme.get().fontSizeSearchBtn));
      btn.setForeground(Color.BLACK);
      btn.setBackground(ACCENT_BLUE);
      btn.setFocusPainted(false);
      btn.setBorder(BorderFactory.createEmptyBorder(8, 16, 8, 16));
      btn.setCursor(KioskCursors.hand());
      btn.addActionListener(e -> executeSearch());

      JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
      right.setOpaque(false);
      right.add(btn);
      bar.add(right, BorderLayout.EAST);
    }

    // Centred beside the bar; hidden (so the bar keeps its full width) on a music-only jukebox.
    JPanel videoKaraokeRow = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
    videoKaraokeRow.setOpaque(false);
    fillVideoKaraokeRow(videoKaraokeRow);
    if (!forResults) {
      entryVideoKaraokeRow = videoKaraokeRow;
    }
    JPanel rowCenterer = new JPanel(new GridBagLayout());
    rowCenterer.setOpaque(false);
    rowCenterer.add(videoKaraokeRow);
    wrapper.add(rowCenterer, BorderLayout.EAST);

    wrapper.add(bar, BorderLayout.CENTER);
    return wrapper;
  }

  // ─────────────────────────────────────────────────────────────────────────
  // KEYBOARD — delegates to shared KeyboardPanel
  // ─────────────────────────────────────────────────────────────────────────

  /**
   * Builds a {@link KeyboardPanel} wired to the search buffer so that every key press appends to
   * (or modifies) the current query and, when type-ahead is enabled, triggers a search once the
   * query has at least {@link #MIN_TYPE_AHEAD_SEARCH_CHARS} characters.
   */
  private KeyboardPanel buildSearchKeyboard() {
    return new KeyboardPanel(new KeyboardPanel.KeyboardListener() {
      @Override
      public void onCharacter(String ch) {
        searchBuffer.append(ch);
        syncSearchLabel();
        if (enableTypeAheadSearch)
          typeAheadSearch();
      }

      @Override
      public void onBackspace() {
        if (searchBuffer.length() > 0) {
          searchBuffer.deleteCharAt(searchBuffer.length() - 1);
          syncSearchLabel();
          if (enableTypeAheadSearch)
            typeAheadSearch();
        }
      }

      @Override
      public void onClear() {
        resetSearch();
      }

      @Override
      public void onSpace() {
        searchBuffer.append(' ');
        syncSearchLabel();
        if (enableTypeAheadSearch)
          typeAheadSearch();
      }
    });
  }

  /**
   * Runs a type-ahead search once the query is long enough. Below the minimum, any results from a
   * longer query are dropped and the entry card is shown again, keeping the typed text.
   */
  private void typeAheadSearch() {
    if (searchBuffer.toString().trim().length() >= MIN_TYPE_AHEAD_SEARCH_CHARS)
      executeSearch();
    else if (currentQuery != null)
      showEntryCard();
  }

  private void executeSearch() {
    String query = searchBuffer.toString().trim();
    if (query.isEmpty())
      return;

    try {
      currentQuery = query;
      artistBuffer.reset();
      albumBuffer.reset();
      songBuffer.reset();
      artistsOffset = 0;
      albumsOffset = 0;
      songsOffset = 0;
      rebuildResultsCard();
      cardLayout.show(rootPanel, CARD_RESULTS);

      userActivityService.recordSwingActivity(songLibraryService.getOwnLocationId(),
          UserActivityType.SEARCH_QUERY, java.util.Map.of("tab", "SEARCH", "query", query,
              "artistResults", totalArtists, "albumResults", totalAlbums, "songResults",
              totalSongs));
    } catch (Exception ignored) {
    }
  }

  private void resetSearch() {
    searchBuffer.setLength(0);
    syncSearchLabel();
    if (keyboard != null)
      keyboard.resetMode();
    showEntryCard();
  }

  /** Discards any search results and returns to the entry card, leaving the search text as is. */
  private void showEntryCard() {
    currentQuery = null;
    artistBuffer.reset();
    albumBuffer.reset();
    songBuffer.reset();
    artistsOffset = 0;
    albumsOffset = 0;
    songsOffset = 0;
    resultsCard.removeAll();
    resultsCard.revalidate();
    resultsCard.repaint();
    if (keyboard != null) {
      entryKeyboardSlot.add(keyboard, BorderLayout.CENTER);
      entryKeyboardSlot.revalidate();
      entryKeyboardSlot.repaint();
    }
    cardLayout.show(rootPanel, CARD_ENTRY);
  }

  private void syncSearchLabel() {
    String display = searchBuffer.toString().isEmpty() ? " " : searchBuffer.toString();
    if (entrySearchLabel != null)
      entrySearchLabel.setText(display);
    if (resultsSearchLabel != null)
      resultsSearchLabel.setText(display);
  }

  // ─────────────────────────────────────────────────────────────────────────
  // EXACT SCREEN BOUNDARY MARGIN COLUMN ALIGNMENT
  // ─────────────────────────────────────────────────────────────────────────

  private void rebuildResultsCard() {
    resultsCard.removeAll();

    Integer locationId = songLibraryService.getOwnLocationId();
    int previewCount = LayoutTheme.get().searchPreviewCount;

    // A transient service failure here should not corrupt the buffer's exhausted/next-page
    // bookkeeping -- just leave it as whatever was already fetched and let the next page-down
    // attempt retry.
    try {
      artistBuffer.ensureWindowAvailable(artistsOffset, previewCount,
          pageIdx -> search(locationId, pageIdx, 0, 0).artists());
      albumBuffer.ensureWindowAvailable(albumsOffset, previewCount,
          pageIdx -> search(locationId, 0, pageIdx, 0).albums());
      songBuffer.ensureWindowAvailable(songsOffset, previewCount,
          pageIdx -> search(locationId, 0, 0, pageIdx).songs());
    } catch (Exception ignored) {
    }

    // Totals reflect the true, unpaginated match count for currentQuery -- fetched once per
    // query (not on every column-navigation rebuild) since it doesn't change as the user pages
    // through results, only when the search term itself changes.
    if (!Objects.equals(totalsQuery, currentQuery) || totalsVideoKaraokeOnly != videoKaraokeOnly) {
      try {
        SearchTotalsDto totals = videoKaraokeOnly
            ? songLibraryService.getVideoKaraokeSearchTotals(locationId, currentQuery)
            : songLibraryService.getSearchTotals(locationId, currentQuery);
        totalArtists = totals.numArtists();
        totalAlbums = totals.numAlbums();
        totalSongs = totals.numSongs();
        totalsQuery = currentQuery;
        totalsVideoKaraokeOnly = videoKaraokeOnly;
      } catch (Exception ignored) {
      }
    }

    List<ArtistDto> artists = artistBuffer.items();
    List<AlbumDto> albums = albumBuffer.items();
    List<SongDto> songs = songBuffer.items();

    JPanel columnsLayoutContainer = new JPanel();
    columnsLayoutContainer.setOpaque(false);

    // MATHEMATICAL FIX: By subtracting columnInternalEdgeGap (10px) from the panel's
    // horizontal padding, the outer column edges expand to line up with the screen edges
    // at the same indent as the keyboard and search bar panels.
    // Uses searchPanelPaddingHorizontal so all three panels share the same left/right indent.
    int unifiedPaddingCalculation =
        LayoutTheme.get().searchPanelPaddingHorizontal - LayoutTheme.get().columnInternalEdgeGap;
    columnsLayoutContainer
        .setBorder(new EmptyBorder(LayoutTheme.get().searchResultsTopPad, unifiedPaddingCalculation,
            LayoutTheme.get().searchResultsTopPad, unifiedPaddingCalculation));

    boolean useGenre = songLibraryService.isUseGenre();

    JPanel artistsColumn = ResultsColumnPanel.build("ARTISTS", artists, artistsOffset,
        previewCount, imageLoader, newOffset -> {
          trackPageNavigation("ARTISTS", artistsOffset, newOffset);
          artistsOffset = newOffset;
          rebuildResultsCard();
        }, item -> handleRowClick("ARTISTS", item), ResultsColumnPanel.ColumnPosition.FIRST,
        popularityT1, popularityT2, popularityT3, totalArtists, useGenre);

    JPanel albumsColumn = ResultsColumnPanel.build("ALBUMS", albums, albumsOffset,
        previewCount, imageLoader, newOffset -> {
          trackPageNavigation("ALBUMS", albumsOffset, newOffset);
          albumsOffset = newOffset;
          rebuildResultsCard();
        }, item -> handleRowClick("ALBUMS", item), ResultsColumnPanel.ColumnPosition.MIDDLE,
        popularityT1, popularityT2, popularityT3, totalAlbums, useGenre);

    JPanel songsColumn = ResultsColumnPanel.build("SONGS", songs, songsOffset, previewCount,
        imageLoader, newOffset -> {
          trackPageNavigation("SONGS", songsOffset, newOffset);
          songsOffset = newOffset;
          rebuildResultsCard();
        }, item -> handleRowClick("SONGS", item), ResultsColumnPanel.ColumnPosition.LAST,
        popularityT1, popularityT2, popularityT3, totalSongs, useGenre);

    ResultsColumnPanel.layoutThreeColumns(columnsLayoutContainer, artistsColumn, albumsColumn,
        songsColumn);

    resultsCard.add(buildSearchBarPanel(true), BorderLayout.NORTH);
    resultsCard.add(columnsLayoutContainer, BorderLayout.CENTER);
    // Reparents the same KeyboardPanel instance used on the entry card so its
    // ABC / NUMERIC mode carries over into the results view.
    resultsCard.add(keyboard, BorderLayout.SOUTH);
    resultsCard.revalidate();
    resultsCard.repaint();
  }

  private SearchResultDto search(Integer locationId, int artistPage, int albumPage,
      int songPage) {
    return videoKaraokeOnly
        ? songLibraryService.getVideoKaraokeBySearch(locationId, currentQuery, artistPage,
            albumPage, songPage)
        : songLibraryService.getMusicBySearch(locationId, currentQuery, artistPage, albumPage,
            songPage);
  }

  private void trackPageNavigation(String category, int currentOffset, int newOffset) {

    userActivityService.recordSwingActivity(songLibraryService.getOwnLocationId(),
        UserActivityType.PAGE_NAVIGATION, java.util.Map.of("tab", "SEARCH", "category", category,
            "direction", newOffset > currentOffset ? "next" : "prev"));
  }

  private <T> void handleRowClick(String category, T item) {

    userActivityService.recordSwingActivity(songLibraryService.getOwnLocationId(),
        UserActivityType.SEARCH_RESULT_CLICK, java.util.Map.of("tab", "SEARCH", "category", category));

    switch (category) {
      case "ARTISTS" -> {
        if (item instanceof ArtistDto a)
          pushArtist(a);
      }
      case "ALBUMS" -> {
        if (item instanceof AlbumDto a)
          pushAlbumDetail(a);
      }
      case "SONGS" -> {
        if (item instanceof SongDto song) {
          Frame owner = (Frame) SwingUtilities.getWindowAncestor(this);
          if (owner instanceof JukeANatorFrame frame) {
            frame.showAddSongToQueueCard(song);
          }
        }
      }
    }
  }

  private void pushArtist(ArtistDto artist) {

    ArtistDto full = null;
    String artistName = artist.artistName();
    try {
      // By name finds the music artist, who may exist beside the video or karaoke artist.
      Integer locationId = songLibraryService.getOwnLocationId();
      full = videoKaraokeOnly ? songLibraryService.getArtistById(locationId, artist.artistId())
          : songLibraryService.getArtistByName(locationId, artistName);
    } catch (Exception e) {
      e.printStackTrace();
      throw new IllegalStateException("Could not get artist: [" + artistName + "]", e);
    }

    userActivityService.recordSwingActivity(songLibraryService.getOwnLocationId(),
        UserActivityType.ARTIST_VIEWED, java.util.Map.of("tab", "SEARCH", "artistName", artistName));

    ArtistDetailPanel panel = new ArtistDetailPanel(full, imageLoader, albumGridProfile, "← Back",
        () -> cardLayout.show(rootPanel, CARD_RESULTS), album -> pushAlbumDetail(album),
        userActivityService, songLibraryService.getOwnLocationId());

    replaceCard(CARD_ARTIST, panel);
    cardLayout.show(rootPanel, CARD_ARTIST);
  }

  private AlbumDto fetchFull(AlbumDto album) {
    try {
      return songLibraryService.getAlbumById(songLibraryService.getOwnLocationId(), album.albumId());
    } catch (Exception e) {
      return album;
    }
  }

  private void replaceCard(String name, JPanel newPanel) {
    for (int i = rootPanel.getComponentCount() - 1; i >= 0; i--) {
      if (name.equals(rootPanel.getComponent(i).getName())) {
        rootPanel.remove(i);
        break;
      }
    }
    newPanel.setName(name);
    rootPanel.add(newPanel, name);
    rootPanel.revalidate();
    rootPanel.repaint();
  }

  /**
   * Returns the name of the card currently visible in {@code rootPanel}, falling back to
   * {@code CARD_ENTRY} if none is marked visible (e.g. before the first layout pass).
   */
  private String currentVisibleCard() {
    for (java.awt.Component c : rootPanel.getComponents()) {
      if (c.isVisible()) {
        return c.getName();
      }
    }
    return CARD_ENTRY;
  }

  private JPanel placeholder() {
    JPanel p = new JPanel();
    p.setOpaque(false);
    return p;
  }
}
