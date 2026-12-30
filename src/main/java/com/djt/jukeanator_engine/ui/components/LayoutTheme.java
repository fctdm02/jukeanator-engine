package com.djt.jukeanator_engine.ui.components;

import java.awt.Dimension;

/**
 * Centralized layout, sizing, and pagination constants for all JukeANator UI components.
 *
 * <p>
 * This class is the single source of truth for every pixel size, grid dimension, page count, and
 * spacing value used across the UI layer. It is designed as a singleton so that it can be populated
 * at startup from a properties file (e.g. {@code application.yml}), enabling full support for
 * multiple screen resolutions and orientations — including the canonical <em>Landscape Mode</em>
 * (1920 × 1080) and the physical <em>Portrait Mode</em> (1080 × 1920).
 *
 * <p>
 * <b>Usage:</b>
 *
 * <pre>
 * int cols = LayoutTheme.get().homeGridCols;
 * Dimension sz = LayoutTheme.get().navBtnSize;
 *
 * // Resolution- and orientation-aware grid dimensions for the Home screen:
 * LayoutTheme.GridProfile gp = LayoutTheme.get().homeGridProfile(screenW, screenH);
 * int cols = gp.cols();
 * int rows = gp.rows();
 * int artW = gp.artW();
 * int artH = gp.artH();
 * </pre>
 *
 * <p>
 * <b>Orientation-aware startup (call once before any UI component is constructed):</b>
 *
 * <pre>
 * LayoutTheme.install(LayoutTheme.forScreen(screenWidth, screenHeight));
 * </pre>
 *
 * {@link #forScreen(int, int)} returns a landscape-tuned instance when {@code screenW >= screenH}
 * and a portrait-tuned instance when {@code screenH > screenW}. The portrait instance carries
 * corrected keyboard, result-column, and screen-padding values so that the three portrait-mode
 * rendering bugs (clipped keyboard rows, too-few result rows, GIF observer bleed) cannot occur.
 *
 * <p>
 * <b>Design notes:</b>
 * <ul>
 * <li>All fields are {@code public final} so they read like named constants at call-sites while
 * still being instance members replaceable at startup.</li>
 * <li>Derived {@link Dimension} fields are computed once from the primitive fields during
 * construction to avoid repeated allocation at every paint cycle.</li>
 * <li>Sections correspond to the original per-class constant declarations; each one notes its
 * source files so the mapping is auditable.</li>
 * <li>When YML support is added, replace the default field initialisers with values injected by
 * Spring (or read from a {@code Properties} object) inside {@link #LayoutTheme()} or a static
 * factory method.</li>
 * </ul>
 *
 * @see ColorTheme
 */
public class LayoutTheme {

  // ── Singleton ──────────────────────────────────────────────────────────────

  private static volatile LayoutTheme instance;

  /** Returns the singleton instance, creating it on first call. */
  public static LayoutTheme get() {
    if (instance == null) {
      synchronized (LayoutTheme.class) {
        if (instance == null) {
          instance = new LayoutTheme();
        }
      }
    }
    return instance;
  }

  /**
   * Replaces the singleton with a pre-built instance.
   *
   * <p>
   * Intended for startup configuration — call this once from {@code main} (or a Spring
   * {@code @PostConstruct} method) before any UI component is constructed.
   *
   * @param theme the fully configured {@link LayoutTheme} to install
   */
  public static void install(LayoutTheme theme) {
    synchronized (LayoutTheme.class) {
      instance = theme;
    }
  }

  // ── Factory ────────────────────────────────────────────────────────────────

  /**
   * Returns the appropriate {@link LayoutTheme} for the given physical screen dimensions.
   *
   * <p>
   * Call this once at startup — before any UI component is constructed — and pass the result to
   * {@link #install(LayoutTheme)}:
   *
   * <pre>
   * LayoutTheme.install(LayoutTheme.forScreen(screenWidth, screenHeight));
   * </pre>
   *
   * <ul>
   * <li>When {@code screenW >= screenH} (landscape), the standard public constructor is used and
   * all fields retain their canonical 1920 × 1080 values.</li>
   * <li>When {@code screenH > screenW} (portrait), the private portrait constructor is used. It
   * overrides only the fields that are provably wrong for a 1080 × 1920 screen — keyboard sizing,
   * result-column preview counts, and screen padding. Every other field is identical to the
   * landscape instance, so there is no landscape regression risk.</li>
   * </ul>
   *
   * @param screenW physical screen width in pixels
   * @param screenH physical screen height in pixels
   * @return a fully configured {@link LayoutTheme} ready for {@link #install(LayoutTheme)}
   */
  public static LayoutTheme forScreen(int screenW, int screenH) {
    if (screenH > screenW) {
      return new LayoutTheme(Orientation.PORTRAIT);
    }
    // 1024×768 (and similarly small landscape screens up to ~1366×1024, e.g. 1280×1024)
    // need their own profile: smaller nav buttons, a tighter grid, no animated GIF in the
    // now-playing panel, and wider side-panel allocation so the song text is not clipped.
    if (screenW <= 1366 && screenH <= 1024) {
      return new LayoutTheme(Orientation.SMALL_LANDSCAPE);
    }
    return new LayoutTheme();
  }

  // ── Constructor ────────────────────────────────────────────────────────────

  /**
   * Creates a {@code LayoutTheme} with the default 1920 × 1080 landscape-mode sizes.
   *
   * <p>
   * For orientation-aware construction prefer the {@link #forScreen(int, int)} factory method,
   * which selects landscape or portrait values automatically.
   */
  public LayoutTheme() {

    // ── Keyboard ──────────────────────────────────────────────────────────────
    keyboardHeight = 260;
    keyboardPaddingHorizontal = 0; // landscape default before edge-to-edge: 60
    keyLetterW = 70;
    keyLetterH = 60;
    keyClearW = 140;
    keyBackspaceW = 100;
    keyModeToggleW = 140;
    keySpaceW = 420;
    keyRowGap = 10;
    keyColGap = 8;
    keyboardInnerPad = 20;

    // ── Result columns ────────────────────────────────────────────────────────
    searchPreviewCount = 5;
    // Hot Here now carries a DetailHeaderPanel + sort-button row identical to the
    // Genre Results screen, so it loses the same amount of vertical space —
    // matching genreDetailPreviewCount keeps the two screens' row counts in sync.
    hotHerePreviewCount = 9; // landscape default before header: 10
    genreDetailPreviewCount = 9;
    screenPaddingHorizontal = 60;

    // ── Navigation / pagination buttons ───────────────────────────────────────
    navBtnW = 140;
    navBtnH = 36;
    genrePaginationBtnW = 140;
    genrePaginationBtnH = 36;

    // ── Tile padding ───────────────────────────────────────────────────────────
    albumTileInnerPad = 1;
    genreTileInnerPad = 16;
    genreTileLabelPadV = 10;

    // ── Genre grid gaps and page padding ──────────────────────────────────────
    genreGridGapH = 20;
    genreGridGapV = 20;
    genrePagePadH = 0; // landscape default before edge-to-edge: 60
    genrePagePadV = 30;
    genreImageSize = 240;

    // ── Album grid gaps ────────────────────────────────────────────────────────
    albumGridGapH = 10;
    albumGridGapV = 10;

    // ── Portrait art/image reduction factors ──────────────────────────────────
    genrePortraitImgReduction = 0.80; // landscape default (not used in landscape path)

    // ── Now-playing panel ─────────────────────────────────────────────────────
    nowPlayingGifW = 96; // matches topPanelIconSize in landscape
    fontSizeNowPlayingSong = 17; // matches fontSizeTrackSong in landscape

    // ── Font sizes (header) ───────────────────────────────────────────────────
    fontSizeDetailTitle = 26;
    fontSizeAlbumLabel = 14;
    fontSizeArtistLabel = 16;

    // ── Tab bar ────────────────────────────────────────────────────────────────
    tabWidth = 200;
    tabHeight = 96;
    tabIconFontSize = 34;
    tabTextFontSize = 20;
    tabComponentBorderV = 8;

    // ── Detail header image ────────────────────────────────────────────────────
    detailHeaderImageW = 72;
    detailHeaderImageH = 72;
    homeHeaderBorderH = 12;

    // ── ResultsColumnPanel nav panel ──────────────────────────────────────────
    resultNavBtnH = 45;
    resultNavBorderV = 20; // 8px top + 12px bottom (original EmptyBorder(8,12,12,12))

    // ── Search panel sizing ───────────────────────────────────────────────────
    searchBarHeight = 90;
    searchHeroHeight = 300;
    searchBtnW = 180;
    searchBtnH = 60;
    columnInternalEdgeGap = 10;
    searchBarWrapperPadV = 12; // top + bottom padding around the search bar wrapper
    resultHeaderPadV = 12; // top + bottom padding of the column header in ResultsColumnPanel
    searchHeroSpacerH = 0; // no spacer in landscape
    searchPanelPaddingHorizontal = 0; // landscape default before edge-to-edge: 60
    searchBarLabelPadV = 8; // internal top+bottom padding of the search text label
    searchResultsTopPad = 10; // top+bottom padding of the results columns container
    tabContentTopInset = 0; // no override — default LAF content border insets apply

    // ── Result row / ResultsColumnPanel ──────────────────────────────────────
    resultRowMaxH = 72;
    resultThumbSize = 56;
    resultNumLabelW = 36;
    resultColumnPadH = 10;
    resultNavBtnW = 75;

    // ── Font sizes assigned in constructor ────────────────────────────────────
    fontSizeSearchBar = 32;
    fontSizeResultHeader = 22;
    fontSizeKeyLabel = 22;
    fontSizeSortBtn = 18;
    fontSizeSortLabel = 26;
    fontSizeGenreTileLabel = 24;
    fontSizeNavBtn = 18;
    fontSizeResultLine1 = 17;
    fontSizeResultLine2 = 13;
    fontSizeResultNum = 16;

    // ── Detail header / sort button sizes ────────────────────────────────────
    detailBackBtnW = 140;
    sortBtnW = 170;
    sortBtnH = 42;
    detailBackBtnH = sortBtnH; // matches the Order By buttons' height
    toggleSwitchW = 56;
    toggleSwitchH = 28;

    // ── SongQueueCard ─────────────────────────────────────────────────────────
    songQueueMaxVisible = 10; // upper limit; QueuePanel shows only the rows that fit
    songTrackCellHeight = resultRowMaxH;
    songQueueActionBtnW = 200;
    songQueueActionBtnH = 80;
    songQueueCardPadTop = 16;
    songQueueSectionPadTop = 15;
    songQueueActionAreaGap = 10;
    fontSizeQueueBtn = 17;
    fontSizeQueueCancelBtn = 20;

    // ── AlbumViewCard track list ───────────────────────────────────────────────
    //
    // On 1920 × 1080 the AlbumViewCard body height available for rows is:
    // 1080 - 110 (top panel) - 96 (tab bar) - 45 (track-list header) - 65 (nav panel:
    // 20px border + 45px btn) = 764 px (trackRowsPanel occupies this as BorderLayout CENTER).
    //
    // Target: 12 fully visible rows.
    // albumViewRowH=56: 12 × 56 + 11 sep (1 px each) + 8 (rowsPanel EmptyBorder 4+4) = 691 px
    // 691 < 764 ✓ — fits with 73 px headroom, no clipping.
    //
    // albumViewTracksPerPage=12 ensures TRACKS_PER_PAGE == lastRenderedCount == 12,
    // so page-down always advances by exactly the number of visible rows.
    albumViewRowH = 56; // was implicitly 72 (=resultRowMaxH); reduced to fit 12 rows
    albumViewTracksPerPage = 12; // was 15 (pre-fix) / 10 (interim fix); now matches 12 visible rows
    albumViewRowPadV = 10; // top+bottom EmptyBorder padding inside each track row
    albumViewTrackRowH = albumViewRowH; // AlbumViewCard-only; unchanged from shared value here
    albumViewTrackRowPadV = albumViewRowPadV; // AlbumViewCard-only; unchanged from shared value here
    albumViewPlaysColW = 64;
    albumViewTrkNumColW = 48;
    albumViewCompilationArtistW = 260;
    albumViewCompilationSongW = 520;
    fontSizeTrackSong = 17;
    fontSizeTrackArtist = 14;
    songQueueHistoryTimeColW = 100;

    // ── Derived Dimension fields ───────────────────────────────────────────────
    // Must be initialised after the primitives they depend on.
    navBtnSize = new Dimension(navBtnW, navBtnH);
    adminBtnH = 42;
    adminBtnSize = new Dimension(adminBtnW, adminBtnH);
    detailHeaderImageSize = new Dimension(detailHeaderImageW, detailHeaderImageH);

    // ── Top-panel side percentage ──────────────────────────────────────────────
    topPanelSidePct = 0.30; // 30 % each side, 40 % centre
  }

  // ─────────────────────────────────────────────────────────────────────────
  // ORIENTATION-SPECIFIC CONSTRUCTOR (portrait and small-landscape)
  //
  // Used exclusively by {@link #forScreen(int, int)}. The {@code orientation}
  // parameter selects between the {@link Orientation#PORTRAIT} (1080 × 1920)
  // path and the {@link Orientation#SMALL_LANDSCAPE} (≤ 1280 × 800, e.g. the
  // canonical 1024 × 768 touch display) path. All fields that are identical
  // to the standard landscape defaults are set explicitly here so the intent is
  // auditable; only fields that differ from 1920 × 1080 need explanatory
  // comments.
  // ─────────────────────────────────────────────────────────────────────────
  private LayoutTheme(Orientation orientation) {

    // Delegate to the existing portrait path when called for portrait.
    // The SMALL_LANDSCAPE block is the only new path; we keep the portrait
    // logic intact by using an if/else inside this shared overload.
    if (orientation == Orientation.PORTRAIT) {
      // ── Issue 1 : Keyboard rows clipped ─────────────────────────────────────
      keyboardHeight = 320;
      keyboardPaddingHorizontal = 0; // portrait default before edge-to-edge: 20
      keyLetterW = 60;
      keyLetterH = 64;
      keyClearW = 110;
      keyBackspaceW = 84;
      keyModeToggleW = 110;
      keySpaceW = 320;
      keyRowGap = 10;
      keyColGap = 5;
      keyboardInnerPad = 16;

      // ── Issue 2 : Result columns show too few rows ───────────────────────────
      searchPreviewCount = 14;
      // Hot Here now has the same DetailHeaderPanel + sort-button header as Genre
      // Results, so it loses the same vertical space — matching genreDetailPreviewCount.
      hotHerePreviewCount = 15; // landscape default before header: 16
      genreDetailPreviewCount = 15;
      screenPaddingHorizontal = 30;

      // ── Item 1.3 / Item 2.2 : Reduce prev/next page buttons by ~40 % ────────
      navBtnW = 84;
      navBtnH = 32;
      genrePaginationBtnW = 84;
      genrePaginationBtnH = 32;

      // ── Item 1.2 : Album cover art tiles — remove excess padding ────────────
      albumTileInnerPad = 1;

      // ── Item 2.1 : Genre tile images — remove excess padding ────────────────
      genreTileInnerPad = 8;
      genreTileLabelPadV = 10;
      genrePortraitImgReduction = 1.20;

      // Genre grid gaps and page padding — same as landscape for portrait
      genreGridGapH = 20;
      genreGridGapV = 20;
      genrePagePadH = 0; // portrait default before edge-to-edge: 60
      genrePagePadV = 30;
      genreImageSize = 240;

      // Album grid gaps — same as landscape for portrait
      albumGridGapH = 10;
      albumGridGapV = 10;

      // ── Item 1.1 : Wider side panels + smaller now-playing text ─────────────
      topPanelSidePct = 0.38;
      nowPlayingGifW = 52;
      fontSizeNowPlayingSong = 14;

      // Detail header font, album label font — larger than landscape for portrait
      // because portrait tiles are ~2× wider (2 cols vs 4 cols), giving much
      // more room for the artist/album text beneath the cover art.
      fontSizeDetailTitle = 26;
      fontSizeAlbumLabel = 18;
      fontSizeArtistLabel = 15;

      // Tab bar — same as landscape for portrait
      tabWidth = 200;
      tabHeight = 96;
      tabIconFontSize = 34;
      tabTextFontSize = 20;
      tabComponentBorderV = 8;

      // Detail header image — same as landscape for portrait
      detailHeaderImageW = 72;
      detailHeaderImageH = 72;
      homeHeaderBorderH = 12;

      // ResultsColumnPanel nav panel — same as landscape for portrait
      resultNavBtnH = 45;
      resultNavBorderV = 20;

      // Search panel sizing — same as landscape for portrait
      searchBarHeight = 90;
      searchHeroHeight = 300;
      searchBtnW = 180;
      searchBtnH = 60;
      columnInternalEdgeGap = 10;
      searchBarWrapperPadV = 12;
      resultHeaderPadV = 12;
      searchHeroSpacerH = 0;
      searchPanelPaddingHorizontal = 0; // portrait default before edge-to-edge: 30
      searchBarLabelPadV = 8; // unchanged from landscape
      searchResultsTopPad = 10; // unchanged from landscape
      tabContentTopInset = 0; // no override in portrait

      // Result row / ResultsColumnPanel — same as landscape for portrait
      resultRowMaxH = 72;
      resultThumbSize = 56;
      resultNumLabelW = 36;
      resultColumnPadH = 10;
      resultNavBtnW = 75;

      // Font sizes assigned in constructor
      fontSizeSearchBar = 32;
      fontSizeResultHeader = 22;
      fontSizeKeyLabel = 22;
      fontSizeSortBtn = 18;
      fontSizeSortLabel = 26;
      fontSizeGenreTileLabel = 24;
      fontSizeNavBtn = 18;
      fontSizeResultLine1 = 17;
      fontSizeResultLine2 = 13;
      fontSizeResultNum = 16;

      // Detail header / sort button sizes — same as landscape for portrait
      detailBackBtnW = 140;
      sortBtnW = 170;
      sortBtnH = 42;
      detailBackBtnH = sortBtnH; // matches the Order By buttons' height
      toggleSwitchW = 56;
      toggleSwitchH = 28;

      // SongQueueCard — same as landscape for portrait
      songQueueMaxVisible = 10; // upper limit; QueuePanel shows only the rows that fit
      songTrackCellHeight = resultRowMaxH;
      songQueueActionBtnW = 200;
      songQueueActionBtnH = 80;
      songQueueCardPadTop = 16;
      songQueueSectionPadTop = 15;
      songQueueActionAreaGap = 10;
      fontSizeQueueBtn = 17;
      fontSizeQueueCancelBtn = 20;

      // AlbumViewCard track list — same row height and page size as original landscape defaults
      albumViewRowH = 72; // portrait: keep full row height (same as resultRowMaxH)
      albumViewTracksPerPage = 15;
      albumViewRowPadV = 10; // portrait: same top+bottom row padding as landscape
      albumViewTrackRowH = albumViewRowH; // AlbumViewCard-only; unchanged from shared value here
      albumViewTrackRowPadV = albumViewRowPadV; // AlbumViewCard-only; unchanged from shared value here
      albumViewPlaysColW = 64;
      albumViewTrkNumColW = 48;
      albumViewCompilationArtistW = 260;
      albumViewCompilationSongW = 520;
      fontSizeTrackSong = 17;
      fontSizeTrackArtist = 14;
      songQueueHistoryTimeColW = 100;

    } else {
      // ── SMALL_LANDSCAPE (1024 × 768 and similar) ────────────────────────────
      //
      // All keyboard, result-column, genre-tile and portrait-reduction fields
      // keep their standard landscape defaults (set by the field initialisers
      // above the constructors) because those screens exist only in landscape.

      // Keyboard fields are set further down in the dedicated keyboard section.
      // searchPreviewCount is set further down alongside resultRowMaxH.

      // ── HotHere row count — reduced to match visible rows on 1024 × 768 ────────
      //
      // The content area height on 1024 × 768 (after top panel and tab bar) is 606px.
      // Hot Here now carries the same DetailHeaderPanel + sort-button row as Genre
      // Results (detailHeaderImageH=48 + 8px border = 56px), so the row math matches
      // genreDetailPreviewCount's derivation exactly. Set alongside the other genre
      // detail fields further down — see genreDetailPreviewCount = 8 below.
      hotHerePreviewCount = 8; // landscape default before header: 10
      // genreDetailPreviewCount is set further down alongside the other genre detail fields.
      screenPaddingHorizontal = 60;

      albumTileInnerPad = 1;
      genreTileInnerPad = 8; // landscape default: 16 (leaves more of the tile for the art)
      genreTileLabelPadV = 3; // landscape default: 10
      genrePortraitImgReduction = 0.80;

      // ── Item 4 : Reduce prev/next navigation buttons by 40 % ────────────────
      //
      // At 1024 px wide the letter-strip has very little room when the nav buttons
      // are full-size (140 px each). Reducing them to 84 px (-40 %) gives back
      // ~112 px for the letter buttons without affecting any other resolution.
      //
      navBtnW = 84; // landscape default: 140
      navBtnH = 36; // height unchanged -- still comfortable to tap
      genrePaginationBtnW = 84; // landscape default: 140
      genrePaginationBtnH = 36;

      // ── Album grid tile gaps ──────────────────────────────────────────────────
      //
      // Reduce inter-tile gaps from 10 px to 4 px. The reclaimed vertical space
      // (2 gaps x 6 px saving = 12 px) is redistributed by the art-size calculation
      // in computeSmallLandscapeProfile(), which re-runs each time with the new gap
      // values, so the art grows slightly to fill the freed space. The tighter gap
      // also means the cover art no longer starts flush against the tile top edge --
      // the tile's EmptyBorder padding (albumTileInnerPad) now has room to breathe.
      //
      albumGridGapH = 4; // landscape default: 10
      albumGridGapV = 4; // landscape default: 10

      // ── Genre grid — maximise tile art on 1024 × 768 ─────────────────────────
      //
      // Item 1.1: Match album tile gaps (4px) so inter-tile spacing is identical.
      //
      genreGridGapH = 4; // landscape default: 20 (Item 1.1: match albumGridGapH)
      genreGridGapV = 4; // landscape default: 20 (Item 1.1: match albumGridGapV)
      //
      // Item 1.2: Genre grid is now edge-to-edge, matching the top panel's credits/
      // now-playing boxes which were also moved flush to the screen edges.
      //
      genrePagePadH = 0; // landscape default: 60; small-landscape before edge-to-edge: 20
      genrePagePadV = 10; // landscape default: 30 (tighter top/bottom)
      //
      // Item 1.3: genreImageSize feeds the scale formula in computeLandscapeGenreProfile.
      // The reduced paddings/gaps already free enough space; keeping the canonical
      // 240px base lets the profile auto-scale to fill all the reclaimed area.
      //
      genreImageSize = 240; // unchanged — profile calculation uses available area

      // ── Item 1 : Now-playing panel -- narrow animated GIF, wider text area ────
      //
      // At 1024 x 768 the now-playing wrapper is ~345 px wide (35 % of 984 usable).
      // A 32 px GIF leaves ~245 px for song/artist text alongside the cover art.
      //
      topPanelSidePct = 0.35; // landscape default: 0.30
      nowPlayingGifW = 32; // narrow GIF; landscape default: 96
      fontSizeNowPlayingSong = 13; // smaller font so long names don't wrap

      // ── "ALL ALBUMS" header font ──────────────────────────────────────────────
      //
      // The DetailHeaderPanel uses fontSizeDetailTitle for its primary label.
      // At 1024 x 768 the header bar is shorter and 26 pt looks oversized;
      // 20 pt keeps the heading readable while reclaiming vertical space.
      //
      fontSizeDetailTitle = 20; // landscape default: 26

      // ── "ALL ALBUMS" header icon size ─────────────────────────────────────────
      //
      // The DetailHeaderPanel positions the icon at detailHeaderImageW x detailHeaderImageH.
      // Reducing it from 72 x 72 to 40 x 40 shrinks the header bar height by ~32 px,
      // handing that space back to the album grid.
      //
      detailHeaderImageW = 48; // landscape default: 72; previous: 40; +20% (Item 2.1)
      detailHeaderImageH = 48; // landscape default: 72; previous: 40; +20% (Item 2.1)

      // ── "ALL ALBUMS" header horizontal padding ────────────────────────────────
      //
      // The header EmptyBorder left/right must align the icon/text content with the
      // visual left/right edges of the tile columns below. On 1920 x 1080 the
      // gridPanel's 12px border is sufficient. On 1024 x 768 the BasicTabbedPaneUI
      // content-area insets and the tile's own 1px border shift the tile edges
      // slightly rightward, so increasing this to 20px brings the header content
      // into visual alignment with the tile left edges.
      //
      homeHeaderBorderH = 20; // landscape default: 12

      // ── Tab bar height and font sizes ─────────────────────────────────────────
      //
      // The JTabbedPane tab bar sits at the SOUTH of the content pane and consumes
      // tabHeight pixels regardless of content. At 1024 x 768 those 96 px are
      // precious; reducing to 64 px saves 32 px for the album grid.
      // Font sizes scale down proportionally so the icon and label still fit
      // comfortably within the shorter tab.
      //
      tabWidth = 130; // landscape default: 200 -- 5x130=650px centred in 1024px
      tabHeight = 52; // landscape default: 96 (saves 44 px vs original)
      tabIconFontSize = 20; // landscape default: 34 (fits in 52px height)
      tabTextFontSize = 12; // landscape default: 20 (fits in 52px height)
      tabComponentBorderV = 2; // landscape default: 8 (icon+label+padding fits in 52px)

      // ── Album tile label font size ────────────────────────────────────────────
      //
      // Reducing the album name label font from 14 pt to 11 pt shrinks the rendered
      // text panel height inside each tile. Combined with the smaller tile text
      // height hint used in computeSmallLandscapeProfile (SMALL_TILE_TEXT_H = 36),
      // the art image is sized ~20 px larger and the art fills more of the tile,
      // leaving just enough padding at the top for a comfortable look.
      //
      fontSizeAlbumLabel = 11; // landscape default: 14
      fontSizeArtistLabel = 12; // landscape default: 16

      // ── ResultsColumnPanel nav panel — compact for 1024 × 768 ────────────────
      //
      // Reducing the nav button height and its surrounding EmptyBorder shrinks the
      // nav panel from 65px (original: 8+12 border + 45px btn) to 36px
      // (2+2 border + 32px btn). This frees the 29px needed so that 7 complete
      // result rows fit in the available content area without clipping.
      //
      resultNavBtnH = 32; // landscape default: 45
      resultNavBorderV = 4; // landscape default: 20 (8px top + 12px bottom)

      // ── Search screen — maximise results area on 1024 × 768 ──────────────────
      //
      // On 1024 × 768 the usable content height (after top panel 110px + tab bar
      // 52px) is 606px. The three panels that stack vertically in CARD_RESULTS are:
      // (1) search bar wrapper: searchBarHeight + 2×searchBarWrapperPadV
      // (2) results columns (CENTER — takes all remaining space)
      // (3) keyboard panel: keyboardHeight
      //
      // Reducing searchBarWrapperPadV from 12px to 4px saves 16px.
      // Reducing searchBarHeight from 90px to 60px saves another 30px.
      // Reducing keyboardHeight from 260px to 220px saves 40px.
      // Total headroom freed for the results area: +86px.
      //
      // The column header padding (resultHeaderPadV) is also reduced from 12px to
      // 4px (saves 16px per column header, giving more room to visible rows).
      //
      searchBarHeight = 45; // landscape default: 90 (Item 1.6: ~50% reduction)
      searchBarWrapperPadV = 4; // landscape default: 12
      resultHeaderPadV = 4; // landscape default: 12
      searchHeroHeight = 300; // unchanged (hero only shown on entry card)
      searchBtnW = 180; // unchanged
      searchBtnH = 60; // unchanged
      columnInternalEdgeGap = 10; // unchanged
      searchHeroSpacerH = 8; // Item 1.3: small spacer below hero area
      searchPanelPaddingHorizontal = 0; // small-landscape before edge-to-edge: 20
      searchBarLabelPadV = 5; // Item 3: 8px × 0.60 = 4.8 → 5px (−40%)
      searchResultsTopPad = 4; // Item 4: reduce top/bottom gap above/below columns
      tabContentTopInset = 2; // Item 1: override JTabbedPane content top inset

      // Font sizes for search screen
      fontSizeSearchBar = 18; // landscape default: 32 (scaled for 45px bar height)
      fontSizeResultHeader = 16; // landscape default: 22 (Item 2.2: smaller header labels)
      fontSizeKeyLabel = 16; // Item 2: smaller key label font (landscape default: 22)

      // ── Genre / sort header — compact for 1024 × 768 ─────────────────────────
      //
      // Genre tile label (Item 1.1): reduce from 24pt to 14pt so "Classic Rock"
      // and similar two-word names display without clipping.
      //
      fontSizeGenreTileLabel = 11; // landscape default: 24 (Item 1.1: reduced further)
      fontSizeSortLabel = 16; // landscape default: 26 (Item 2.3)
      fontSizeSortBtn = 13; // landscape default: 18 (Item 2.4)
      sortBtnW = 120; // landscape default: 170 (Item 2.4)
      sortBtnH = 32; // landscape default: 42 (Item 2.4)
      toggleSwitchW = 44; // landscape default: 56
      toggleSwitchH = 22; // landscape default: 28
      detailBackBtnW = 105; // landscape default: 140 (Item 2.2: −25%)
      detailBackBtnH = sortBtnH; // matches the Order By buttons' height
      fontSizeNavBtn = 14; // landscape default: 18 (Item 2.1: fit "← Back" in btn)
      genreDetailPreviewCount = 8; // landscape default: 9 (Items 3.1 + 3.2)

      // ── Result row font sizes — reduced for small-landscape (Item 2.2) ─────────
      // Smaller fonts allow text to breathe within the 54px resultRowMaxH rows and
      // apply consistently across Search, Hot Here, and Genre Results screens.
      fontSizeResultLine1 = 14; // landscape default: 17
      fontSizeResultLine2 = 11; // landscape default: 13
      fontSizeResultNum = 13; // landscape default: 16

      // ── Keyboard — fit all keys within 1024px wide screen ────────────────────
      //
      // The keyboard wrapper has keyboardPaddingHorizontal (20px) on each side, then
      // keyboardInnerPad inside. Usable width for keys + gaps:
      // 1024 - 2×20 (wrapper padding) - 2×7 (inner pad) = 970 px
      //
      // Key sizes are the previous values (W=54, H=54, etc.) reduced by 15% (×0.85):
      // keyLetterW: 54 × 0.85 = 45.9 → 46 px
      // keyLetterH: 54 × 0.85 = 45.9 → 46 px
      // keyClearW: 94 × 0.85 = 79.9 → 80 px
      // keyBackspaceW: 76 × 0.85 = 64.6 → 65 px
      // keyModeToggleW:94 × 0.85 = 79.9 → 80 px
      // keySpaceW: 300 × 0.85 = 255 → 255 px
      //
      // Row 1 check: 10×46 + 80 + 65 + 12×5 = 460+80+65+60 = 665 px ✓
      // Row 2 check: 10×46 + 2×80 + 12×5 = 460+160+60 = 680 px ✓
      // Row 3 check: 9×46 + 255 + 9×5 = 414+255+45 = 714 px ✓
      //
      // keyboardInnerPad reduced by 30%: 10 × 0.70 = 7 px
      //
      // keyboardHeight: 3 rows × 46 + 2 row-gaps × 8 + 2 × 7 (inner pad) = 138 + 16 + 14 = 168 px
      // Adding a little breathing room → 185 px.
      //
      keyboardHeight = 185; // landscape default: 260 (Items 1.1+1.2)
      keyboardPaddingHorizontal = 0; // landscape default: 60; small-landscape before edge-to-edge: 20
      keyLetterW = 46; // landscape default: 70 (Item 1.1: ×0.85)
      keyLetterH = 46; // landscape default: 60 (Item 1.1: ×0.85)
      keyClearW = 80; // landscape default: 140 (Item 1.1: ×0.85)
      keyBackspaceW = 65; // landscape default: 100 (Item 1.1: ×0.85)
      keyModeToggleW = 80; // landscape default: 140 (Item 1.1: ×0.85)
      keySpaceW = 255; // landscape default: 420 (Item 1.1: ×0.85)
      keyRowGap = 7; // landscape default: 10 (Item 1.2: ×0.70)
      keyColGap = 5; // landscape default: 8 (Item 1.2: ×0.70)
      keyboardInnerPad = 7; // landscape default: 20 (Item 1.2: ×0.70)

      // ── Result row sizing — tuned for 5 visible rows on 1024 × 768 ────────────
      //
      // Available height for the results CENTER area (approx):
      // 606px total - 53px (search bar+wrapper) - 185px (keyboard) = 368px
      // Deduct: 8px rowsPanel border + 8px header pad (4+4) + ~30px header label
      // + 40px navPanel (4+32+4) = ~86px overhead
      // Remaining for 5 rows + 4 separators: 368 - 86 = 282px
      // 5×H + 4 ≤ 282 → H ≤ 55.6 → resultRowMaxH = 54 (with 8px headroom)
      //
      resultRowMaxH = 54; // landscape default: 72 (Item 5)
      searchPreviewCount = 5; // Items 5+6: show exactly 5 rows per page
      resultThumbSize = 40; // landscape default: 56 (scaled with row height)
      resultNumLabelW = 30; // landscape default: 36
      resultColumnPadH = 10; // unchanged
      resultNavBtnW = 75; // unchanged

      // ── AlbumViewCard track list ────────────────────────────────────────────
      //
      // albumViewRowH/albumViewRowPadV below stay at their original 1024×768 values
      // because QueuePanel.buildQueueRow also reads them (to keep queue rows visually
      // matched to album track rows) — see their javadoc. AlbumViewCard itself uses
      // the dedicated albumViewTrackRowH/albumViewTrackRowPadV fields below instead, so
      // it can be re-tuned independently of the queue panel if ever needed.
      //
      // Historical note: an earlier pass here assumed a ~466px ceiling for trackRowsPanel
      // (based on a stale v2-screenshot calibration) and shrank the row height to 27px to
      // fit 16 rows inside it. That assumption was wrong — later layout changes elsewhere
      // (search bar, keyboard, nav border reductions) freed up more room than the old
      // comment accounted for. A subsequent pass set this to 16, but that was confirmed
      // against a screenshot mistakenly taken at 1280×1024 (a taller SMALL_LANDSCAPE
      // screen than the canonical 1024×768 this profile targets), so 16 rows fit there but
      // not on the smaller reference display. Reverted to the original working value of 10;
      // the row height/padding stay identical to the shared albumViewRowH/albumViewRowPadV
      // values — only the page size changes.
      //
      albumViewRowH = 44; // landscape default: 56; empirically derived for 1024×768; shared w/ QueuePanel
      albumViewRowPadV = 4; // landscape default: 10 (EmptyBorder top+bottom); shared w/ QueuePanel

      albumViewTracksPerPage = 10; // AlbumViewCard-only page size; landscape default: 12; was 16 (mis-tuned at 1280×1024)
      albumViewTrackRowH = albumViewRowH; // AlbumViewCard-only; confirmed 10 rows fit at original height
      albumViewTrackRowPadV = albumViewRowPadV; // AlbumViewCard-only; confirmed fit at original padding

      // ── AlbumViewCard column widths ───────────────────────────────────────────
      //
      // Task 1 — "# Plays" column: halved from 64 px to 32 px.
      // The popularity bars are only ~30 px wide (3 bars × 6 px + gaps); the
      // original 64 px column wasted ~34 px of horizontal space. Halving reclaims
      // that space for the song/artist columns.
      //
      albumViewPlaysColW = 32; // landscape default: 64
      songQueueHistoryTimeColW = 72; // landscape default: 100 (fits "12:45PM" at the 13pt font)
      albumViewTrkNumColW = 48; // unchanged
      //
      // Task 2 — Compilation artist column: reduced by 30 % (260 × 0.70 = 182 px).
      // The freed 78 px flows directly into the song column (520 + 78 = 598 px),
      // maximising the visible area for long song titles.
      //
      albumViewCompilationArtistW = 182; // landscape default: 260 (−30%)
      albumViewCompilationSongW = 598; // landscape default: 520 (+78 px, reclaimed from artist)

      // ── AlbumViewCard track-list font sizes ───────────────────────────────────
      //
      // Task 3 — Smaller fonts for all track-list columns on 1024 × 768.
      // At 44 px row height (8 px top+bottom padding → 36 px content), 17/14 pt
      // fonts sit too large relative to the compressed rows. Reducing to 13/11 pt
      // keeps text readable while fitting comfortably within the 36 px content area.
      //
      fontSizeTrackSong = 13; // landscape default: 17
      fontSizeTrackArtist = 11; // landscape default: 14

      // ── SongQueueCard — tuned for 1024 × 768 ─────────────────────────────────
      //
      // Reduce top padding to bring the header section closer to the top of the card.
      //
      songQueueCardPadTop = 8; // landscape default: 16
      // Upper limit only: QueuePanel shows as many rows as fit in the available height
      // (about 8 at 1024 x 768), never more than this.
      songQueueMaxVisible = 10;
      songTrackCellHeight = resultRowMaxH; // matches the 54px small-landscape result row height
      // Inner usable width now spans the full tab width (no left/right card padding).
      // Action buttons: (fullWidth - 2x16 gap) / 3, rounded down to a clean value.
      songQueueActionBtnW = 250;
      songQueueActionBtnH = 52;
      songQueueSectionPadTop = 0; // header row is now its own panel between sections
      songQueueActionAreaGap = 6;
      fontSizeQueueBtn = 13;
      fontSizeQueueCancelBtn = 13;
    }

    // The left-hand Admin column has 15 buttons and about 606px of height on 1024 × 768.
    adminBtnH = orientation == Orientation.SMALL_LANDSCAPE ? 38 : 42;

    // Derived Dimension fields — always computed last from the primitives set above.
    navBtnSize = new Dimension(navBtnW, navBtnH);
    adminBtnSize = new Dimension(adminBtnW, adminBtnH);
    detailHeaderImageSize = new Dimension(detailHeaderImageW, detailHeaderImageH);
  }

  // ── Orientation tag — used only by the private portrait constructor ─────────

  private enum Orientation {
    PORTRAIT,
    /** Landscape screens ≤ 1280 × 800 — e.g. the canonical 1024 × 768 touch display. */
    SMALL_LANDSCAPE
  }

  // ═══════════════════════════════════════════════════════════════════════════
  // CANONICAL RESOLUTION
  // The grid-profile calculations below are expressed in terms of this
  // reference resolution so that all derived values stay consistent even as
  // the design evolves.
  // ═══════════════════════════════════════════════════════════════════════════

  /** Canonical screen width on which all base layout constants were designed. */
  public static final int CANONICAL_W = 1920;

  /** Canonical screen height on which all base layout constants were designed. */
  public static final int CANONICAL_H = 1080;

  // ═══════════════════════════════════════════════════════════════════════════
  // GRID PROFILE — resolution- and orientation-aware album grid parameters
  //
  // A GridProfile captures the four values that control the album grid
  // (cols, rows, artW, artH) for a specific (screenW, screenH) combination.
  // Call LayoutTheme.get().homeGridProfile(screenW, screenH) once at startup
  // (or whenever the display configuration changes) and pass the result to
  // HomePanel / AlbumGridPanel instead of the static constants.
  // ═══════════════════════════════════════════════════════════════════════════

  /**
   * Immutable value-object that bundles the four album-grid dimensions.
   *
   * <p>
   * Obtain instances via {@link LayoutTheme#homeGridProfile(int, int)} rather than constructing
   * directly.
   */
  public record GridProfile(int cols, int rows, int artW, int artH) {

    /** Total albums visible on one page ({@code cols × rows}). */
    public int pageSize() {
      return cols * rows;
    }
  }

  /**
   * Computes a {@link GridProfile} for the given screen dimensions, scaling relative to the
   * canonical 1920 × 1080 landscape resolution.
   *
   * <h3>Algorithm</h3>
   * <ol>
   * <li><b>Orientation check</b> — portrait mode is detected when {@code screenH > screenW}.</li>
   * <li><b>Scale factor</b> — {@code scale = min(screenW / 1920.0, screenH / 1080.0)}, clamped to
   * [{@value #GRID_SCALE_MIN}, {@value #GRID_SCALE_MAX}] to prevent comically small or large tiles
   * on extreme displays.</li>
   * <li><b>Art size</b> — the base art dimensions ({@value #homeArtW} × {@value #homeArtH} px) are
   * multiplied by {@code scale} and rounded to the nearest even integer so images scale
   * cleanly.</li>
   * <li><b>Grid dimensions</b> — the available content area (screen minus the fixed top panel, tab
   * bar, letter-nav strip, and album-text area below each tile) is divided by the scaled tile size
   * to derive cols/rows. In portrait mode the tile size is further reduced so that more rows fit
   * vertically.</li>
   * </ol>
   *
   * <h3>Portrait-mode layout strategy</h3> In portrait mode ({@code screenH > screenW}):
   * <ul>
   * <li>The art size is scaled against the portrait "short axis" (the width), so tiles are always
   * smaller than in landscape — this is correct because the short-axis constraint is tighter in
   * portrait.</li>
   * <li>Columns are reduced (default 2) so wide album names still fit horizontally.</li>
   * <li>Rows are increased (default 5) to fill the tall content area.</li>
   * </ul>
   *
   * @param screenW current screen width in pixels
   * @param screenH current screen height in pixels
   * @return a {@link GridProfile} ready to pass to {@link HomePanel} / {@link AlbumGridPanel}
   */
  public GridProfile homeGridProfile(int screenW, int screenH) {
    return homeGridProfile(screenW, screenH, GridOverride.AUTO);
  }

  /**
   * Computes a {@link GridProfile} for the given screen dimensions, optionally overriding the
   * auto-computed columns/rows with a fixed value (see {@link GridOverride}). Cover art always
   * scales to fit whatever columns/rows are in play, overridden or not.
   *
   * @param screenW current screen width in pixels
   * @param screenH current screen height in pixels
   * @param override fixed columns/rows to use instead of the auto algorithm, or
   *        {@link GridOverride#AUTO}
   * @return a {@link GridProfile} ready to pass to {@link HomePanel} / {@link AlbumGridPanel}
   */
  public GridProfile homeGridProfile(int screenW, int screenH, GridOverride override) {

    boolean portrait = screenH > screenW;

    if (portrait) {
      return computePortraitProfile(screenW, screenH, override);
    } else if (screenW <= 1366 && screenH <= 1024) {
      // ── Item 2 : 1024 × 768 (and similar small landscape screens, e.g. 1280 × 1024) ──
      // Fix: derive a tight grid (rows fixed at 2; cols scaled with screen width) so
      // tiles are large enough to be tappable and album names are not clipped.
      return computeSmallLandscapeProfile(screenW, screenH, override);
    } else {
      return computeLandscapeProfile(screenW, screenH, override);
    }
  }

  // ── Landscape ─────────────────────────────────────────────────────────────

  private GridProfile computeLandscapeProfile(int screenW, int screenH, GridOverride override) {

    // Grid dimensions default to the landscape caps (4 cols × 2 rows) unless overridden.
    int cols = Math.max(1, override.cols() != null ? override.cols() : GRID_MAX_COLS_LANDSCAPE);
    int rows = Math.max(1, override.rows() != null ? override.rows() : GRID_MAX_ROWS_LANDSCAPE);

    // ── Height axis ─────────────────────────────────────────────────────────
    // Deduct all fixed chrome to find the height available to the grid panel.
    //   topPanelHeight   — credits / now-playing strip
    //   tabHeight        — bottom JTabbedPane tab bar
    //   detailHeaderH    — DetailHeaderPanel (HomePanel NORTH): icon + 4+4 px border
    //   LETTER_NAV_H     — letter-navigation strip (nav button + 4+4 px padding)
    int detailHeaderH = detailHeaderImageH + DETAIL_HEADER_BORDER_V;
    int gridPanelH = screenH - topPanelHeight - tabHeight - detailHeaderH - LETTER_NAV_H;

    // GridLayout distributes gridPanelH across rows after the grid panel's own
    // top+bottom EmptyBorder (GRID_BORDER_V) and the inter-tile vertical gaps.
    int tileCellH = (gridPanelH - GRID_BORDER_V - albumGridGapV * (rows - 1)) / rows;

    // Art height = tile cell minus the text panel below the art and the tile border,
    // then scaled back by ART_FILL_FACTOR to leave visible padding around the image.
    int artH = (int) Math.round((tileCellH - TILE_TEXT_H - TILE_BORDER_V) * ART_FILL_FACTOR);

    // ── Width axis ──────────────────────────────────────────────────────────
    // The grid panel border is edge-to-edge (left+right = 0), so no horizontal
    // border deduction is needed — only the inter-tile horizontal gaps.
    int tileCellW = (screenW - albumGridGapH * (cols - 1)) / cols;
    int artW = (int) Math.round((tileCellW - TILE_BORDER_H) * ART_FILL_FACTOR);

    // Keep square, round to even pixel, apply safety floor.
    int artSize = roundEven(Math.min(artH, artW));
    artSize = Math.max(artSize, 80);

    return new GridProfile(cols, rows, artSize, artSize);
  }

  /**
   * Fraction of each tile's available art area that the cover image fills. Values below 1.0 leave
   * visible padding around the image so it doesn't press flush against the tile edges.
   */
  static final double ART_FILL_FACTOR = 0.90;

  // ── Portrait ──────────────────────────────────────────────────────────────

  private GridProfile computePortraitProfile(int screenW, int screenH, GridOverride override) {

    // Portrait grid defaults to 2 columns × 4 rows regardless of resolution, unless overridden.
    int cols = Math.max(1, override.cols() != null ? override.cols() : 2);
    int rows = Math.max(1, override.rows() != null ? override.rows() : 4);

    // Derive art size cell-aware (same formula as computeSmallLandscapeProfile)
    // so tiles always fill their cells and art is never over- or under-sized.
    int detailHeaderH = detailHeaderImageH + DETAIL_HEADER_BORDER_V;
    int gridPanelH = screenH - topPanelHeight - tabHeight - detailHeaderH - LETTER_NAV_H;
    int tileCellH = (gridPanelH - GRID_BORDER_V - albumGridGapV * (rows - 1)) / rows;
    int artH = tileCellH - TILE_TEXT_H - TILE_BORDER_V;

    int tileCellW = (screenW - GRID_BORDER_H - albumGridGapH * (cols - 1)) / cols;
    int artW = tileCellW - TILE_BORDER_H;

    int artSize = roundEven(Math.min(artH, artW));
    artSize = Math.max(artSize, 80); // safety floor

    return new GridProfile(cols, rows, artSize, artSize);
  }

  // ── Small landscape (≤ 1366 × 1024, e.g. 1024 × 768 or 1280 × 1024) ───────

  /**
   * Grid profile for small landscape screens (≤ 1366 × 1024).
   *
   * <p>
   * Uses a <em>tile-cell-aware</em> formula that derives the square art size from the actual pixel
   * height and width each tile cell receives from the {@code GridLayout}, rather than from a
   * simplified top-down deduction. This guarantees the art is always square and never overflows its
   * tile.
   *
   * <h3>Column count</h3> Rows are fixed at {@link #GRID_MAX_ROWS_SMALL_LANDSCAPE} (2) — these are
   * compact touch displays where a tall tile beats a tall page. Columns scale linearly with screen
   * width relative to the canonical {@value #SMALL_LANDSCAPE_BASE_W} px reference
   * ({@code cols = round(screenW / 1024 * 3)}), then are floored at
   * {@link #GRID_MIN_COLS_SMALL_LANDSCAPE} (4) and capped at {@link #GRID_MAX_COLS_SMALL_LANDSCAPE_CAP}
   * (5). The floor — not the slope — is what actually governs the whole small-landscape band: it
   * yields 4 cols at both 1024 × 768 ({@code round(3) = 3 → floored to 4}) and 1280 × 1024
   * ({@code round(3.75) = 4}); the slope only overtakes the floor for hypothetically wider "small"
   * screens.
   *
   * <h3>Height calculation</h3>
   * <ol>
   * <li>{@code gridPanelH = screenH - topPanelH - tabHeight - detailHeaderH - navStripH}</li>
   * <li>{@code tileCellH = (gridPanelH - gapV*(rows-1) - GRID_BORDER_V) / rows}</li>
   * <li>{@code artH = tileCellH - SMALL_TILE_TEXT_H - TILE_BORDER_V}</li>
   * </ol>
   *
   * <h3>Width calculation</h3>
   * <ol>
   * <li>{@code tileCellW = (screenW - gapH*(cols-1) - GRID_BORDER_H) / cols}</li>
   * <li>{@code artW = tileCellW - TILE_BORDER_H}</li>
   * </ol>
   *
   * <p>
   * {@code artSize = min(artH, artW)}, rounded down to an even integer.
   */
  private GridProfile computeSmallLandscapeProfile(int screenW, int screenH,
      GridOverride override) {

    int autoCols =
        Math.round(screenW / (float) SMALL_LANDSCAPE_BASE_W * GRID_MAX_COLS_SMALL_LANDSCAPE);
    autoCols = Math.max(GRID_MIN_COLS_SMALL_LANDSCAPE,
        Math.min(autoCols, GRID_MAX_COLS_SMALL_LANDSCAPE_CAP));
    int cols = Math.max(1, override.cols() != null ? override.cols() : autoCols);
    int rows =
        Math.max(1, override.rows() != null ? override.rows() : GRID_MAX_ROWS_SMALL_LANDSCAPE);

    // ── Height axis ────────────────────────────────────────────────────────────
    //
    // The AlbumGridPanel lives inside a card that also contains the DetailHeaderPanel
    // (NORTH) and the nav strip (SOUTH). GridLayout then distributes gridPanelH evenly
    // across the rows, each tile cell receiving tileCellH pixels. The art must fit
    // inside that cell after subtracting the text panel and tile border.
    //
    // detailHeaderH = detailHeaderImageH + DETAIL_HEADER_BORDER_V (4 top + 4 bottom)
    int detailHeaderH = detailHeaderImageH + DETAIL_HEADER_BORDER_V;

    // gridPanelH: screen minus everything that is NOT the grid panel.
    int gridPanelH = screenH - topPanelHeight - tabHeight - detailHeaderH - LETTER_NAV_H;

    // Each tile cell's height from GridLayout: total minus grid's own border and
    // inter-tile vertical gaps, divided by the row count.
    int tileCellH = (gridPanelH - GRID_BORDER_V - albumGridGapV * (rows - 1)) / rows;

    // Art height = tile cell minus the text panel below the art and the tile's own border.
    int artH = tileCellH - SMALL_LANDSCAPE_TILE_TEXT_H - TILE_BORDER_V;

    // ── Width axis ─────────────────────────────────────────────────────────────
    //
    // GridLayout distributes gridPanelW (= screenW) across cols after the grid's own
    // horizontal border and inter-tile horizontal gaps.
    int tileCellW = (screenW - GRID_BORDER_H - albumGridGapH * (cols - 1)) / cols;
    int artW = tileCellW - TILE_BORDER_H;

    // ── Square art size ────────────────────────────────────────────────────────
    //
    // Use the smaller axis so the image is always square and never overflows.
    // Round down to the nearest even integer for clean image scaling.
    int artSize = roundEven(Math.min(artH, artW));
    artSize = Math.max(artSize, 80); // safety floor

    return new GridProfile(cols, rows, artSize, artSize);
  }

  // ── Small-landscape tile geometry constants ────────────────────────────────
  //
  // These mirror the hard-coded values in AlbumGridPanel / HomePanel that
  // determine how the grid panel and individual tiles consume vertical space.
  // They are declared here (not in AlbumGridPanel) so computeSmallLandscapeProfile
  // can read them without introducing a circular dependency.

  /** Top + bottom {@code EmptyBorder} of the DetailHeaderPanel in HomePanel (4 + 4 px). */
  static final int DETAIL_HEADER_BORDER_V = 8;

  /**
   * Top + bottom {@code EmptyBorder} of the {@code gridPanel} ({@code EmptyBorder(8,12,4,12)} →
   * 8+4=12 px).
   */
  static final int GRID_BORDER_V = 12;

  /**
   * Left + right {@code EmptyBorder} of the {@code gridPanel} ({@code EmptyBorder(8,12,4,12)} →
   * 12+12=24 px).
   */
  static final int GRID_BORDER_H = 24;

  /** Top + bottom of the tile's own {@code EmptyBorder(1,1,1,1)} (1+1=2 px). */
  static final int TILE_BORDER_V = 2;

  /** Left + right of the tile's own {@code EmptyBorder(1,1,1,1)} (1+1=2 px). */
  static final int TILE_BORDER_H = 2;


  // Adjust these if the fixed-chrome heights change or the aesthetics need tuning.

  /**
   * Height consumed by the AlbumGridPanel letter-navigation strip (nav buttons + padding). Matches
   * the 36px button height + 4px top + 4px bottom padding in AlbumGridPanel.
   */
  static final int LETTER_NAV_H = 44;

  /**
   * Approximate height of the album-name + artist-name text panel below each tile. Two lines ×
   * ~16px each, plus 6px top/bottom padding = ~44px.
   */
  static final int TILE_TEXT_H = 44;

  /**
   * Tile text panel height for small-landscape mode, where the album label font is reduced to 11 pt
   * and the artist label stays at 12 pt. Two lines × ~14px each, plus ~8px padding = ~36px. Used
   * only by {@link #computeSmallLandscapeProfile}.
   */
  static final int SMALL_LANDSCAPE_TILE_TEXT_H = 36;

  // Maximum grid dimensions for landscape
  static final int GRID_MAX_COLS_LANDSCAPE = 4;
  static final int GRID_MAX_ROWS_LANDSCAPE = 2;
  /**
   * Canonical reference width for the small-landscape column-count formula — 1024 × 768 is the
   * resolution {@link #GRID_MAX_COLS_SMALL_LANDSCAPE} was tuned against.
   */
  static final int SMALL_LANDSCAPE_BASE_W = 1024;

  /**
   * Slope reference for the small-landscape column-scaling formula: columns grow at this rate per
   * {@link #SMALL_LANDSCAPE_BASE_W} px of screen width. Deliberately lower than the actual minimum
   * column count ({@link #GRID_MIN_COLS_SMALL_LANDSCAPE}) so the floor — not this slope — is what
   * determines the column count across the whole small-landscape band (1024–1366 px wide); the
   * slope only takes over for hypothetically wider "small" screens.
   */
  static final int GRID_MAX_COLS_SMALL_LANDSCAPE = 3;

  /**
   * Minimum column count for every small-landscape screen, canonically at 1024 × 768. 4 columns × 2
   * rows keeps tiles tappable while always showing the full, square cover art (art is scaled down,
   * never cropped, to fit).
   */
  static final int GRID_MIN_COLS_SMALL_LANDSCAPE = 4;

  /** Rows are fixed for every small-landscape screen — these are 2-row touch grids. */
  static final int GRID_MAX_ROWS_SMALL_LANDSCAPE = 2;

  /** Upper bound on small-landscape columns so very wide "small" screens don't over-paginate. */
  static final int GRID_MAX_COLS_SMALL_LANDSCAPE_CAP = 5;

  // ── Utility ───────────────────────────────────────────────────────────────

  /** Rounds {@code v} to the nearest even integer (keeps image scaling clean). */
  private static int roundEven(int v) {
    return (v % 2 == 0) ? v : v + 1;
  }

  /**
   * User override for a grid's column/row count, shared by {@link #genreGridProfile} and
   * {@link #legacyGridProfile}. A {@code null} field means "use the resolution/orientation-aware
   * auto algorithm for that axis" — {@link #AUTO} (both fields null) is what every existing call
   * site passes, so behavior is unchanged unless a caller opts into a fixed value.
   *
   * @param cols fixed column count, or {@code null} for auto
   * @param rows fixed row count, or {@code null} for auto
   */
  public record GridOverride(Integer cols, Integer rows) {

    /** No override — every grid dimension is auto-computed, exactly like before this existed. */
    public static final GridOverride AUTO = new GridOverride(null, null);
  }

  // ═══════════════════════════════════════════════════════════════════════════
  // LEGACY GRID PROFILE — resolution-aware "Legacy" Home view (HomePanel)
  //
  // Unlike GridProfile's small cover+label tiles, each Legacy-view cell is a
  // full dual-pane card (cover art + scrollable track listing). Only the
  // small-landscape profile (1024 × 768 and similar, the target kiosk
  // resolution) is tuned against real chrome measurements; the landscape and
  // portrait profiles below are simple proportional approximations pending
  // further tuning against an actual large/portrait display.
  // ═══════════════════════════════════════════════════════════════════════════

  /**
   * Immutable value-object bundling the Legacy-view album-panel grid dimensions.
   *
   * <p>
   * Obtain instances via {@link LayoutTheme#legacyGridProfile(int, int)} rather than constructing
   * directly.
   */
  public record LegacyGridProfile(int cols, int rows, int coverSize, int headerFontSize,
      int trackFontSize, int trackRowH) {

    /** Total albums visible on one page ({@code cols × rows}). */
    public int pageSize() {
      return cols * rows;
    }
  }

  /**
   * Computes a {@link LegacyGridProfile} for the given screen dimensions.
   *
   * @param screenW current screen width in pixels
   * @param screenH current screen height in pixels
   * @return a {@link LegacyGridProfile} ready to pass to {@link HomePanel} / {@code
   *         LegacyAlbumGridPanel}
   */
  public LegacyGridProfile legacyGridProfile(int screenW, int screenH) {
    return legacyGridProfile(screenW, screenH, GridOverride.AUTO);
  }

  /**
   * Computes a {@link LegacyGridProfile} for the given screen dimensions, optionally overriding
   * the auto-computed columns/rows with a fixed value (see {@link GridOverride}). Cover art size
   * and card text always scale to fit whatever columns/rows are in play, overridden or not.
   *
   * @param screenW current screen width in pixels
   * @param screenH current screen height in pixels
   * @param override fixed columns/rows to use instead of the auto algorithm, or
   *        {@link GridOverride#AUTO}
   * @return a {@link LegacyGridProfile} ready to pass to {@link HomePanel} / {@code
   *         LegacyAlbumGridPanel}
   */
  public LegacyGridProfile legacyGridProfile(int screenW, int screenH, GridOverride override) {

    boolean portrait = screenH > screenW;

    if (portrait) {
      return computePortraitLegacyProfile(screenW, screenH, override);
    } else if (screenW <= 1366 && screenH <= 1024) {
      return computeSmallLandscapeLegacyProfile(screenW, screenH, override);
    } else {
      return computeLandscapeLegacyProfile(screenW, screenH, override);
    }
  }

  /**
   * Back-calculates the cover-art size that actually fits a {@code cols × rows} grid of cards at
   * the given screen size, once each card's own header/border/padding chrome is subtracted. This
   * is the Legacy-grid equivalent of {@link #solveGenreImageSize} — every branch below routes its
   * cover size through here (for both its default grid and any override) so the art can never be
   * clipped by its own card regardless of how many columns/rows end up in play.
   */
  private int computeLegacyCoverSize(int gridPanelH, int screenW, int cols, int rows,
      int cardHeaderH, int cardBorderV, int cardPadding, float coverFactor, int floor) {
    int cellH = (gridPanelH - GRID_BORDER_V - albumGridGapV * (rows - 1)) / rows;
    int cellW = (screenW - GRID_BORDER_H - albumGridGapH * (cols - 1)) / cols;
    int contentH = cellH - cardHeaderH - cardBorderV - cardPadding;
    int coverSize = roundEven(Math.min(contentH, Math.round(cellW * coverFactor)));
    return Math.max(coverSize, floor);
  }

  /** Header/track font sizes and track-row height for a Legacy card, scaled to fit. */
  private record LegacyFontScale(int headerFontSize, int trackFontSize, int trackRowH) {}

  /**
   * Scales a branch's reference header/track font sizes and track-row height proportionally to
   * how much larger/smaller {@code coverSize} is than {@code baselineCoverSize} — the cover size
   * that branch's own default (non-overridden) columns/rows would have produced at this screen
   * size. When no override is active {@code coverSize == baselineCoverSize}, so the scale factor
   * is exactly 1.0 and the result is identical to the branch's hardcoded literals.
   */
  private LegacyFontScale solveLegacyFontScale(int coverSize, int baselineCoverSize,
      int baseHeaderFontSize, int baseTrackFontSize, int baseTrackRowH) {
    double scale = (double) coverSize / baselineCoverSize;
    int header = Math.max(9, (int) Math.round(baseHeaderFontSize * scale));
    int track = Math.max(9, (int) Math.round(baseTrackFontSize * scale));
    int rowH = Math.max(14, (int) Math.round(baseTrackRowH * scale));
    return new LegacyFontScale(header, track, rowH);
  }

  /**
   * Legacy grid profile for small-landscape screens (≤ 1366 × 1024, e.g. 1024 × 768) — the
   * canonical kiosk touch display this view was designed for. Defaults to 2 columns × 2 rows so
   * each card has enough width for a side-by-side cover + track list, matching the original
   * legacy screenshot; {@code override} replaces either axis with a fixed value.
   */
  private LegacyGridProfile computeSmallLandscapeLegacyProfile(int screenW, int screenH,
      GridOverride override) {

    final int DEFAULT_COLS = 2;
    final int DEFAULT_ROWS = 2;
    final int BASE_HEADER_FONT = 11;
    final int BASE_TRACK_FONT = 11;
    final int BASE_TRACK_ROW_H = 20;

    int cols = Math.max(1, override.cols() != null ? override.cols() : DEFAULT_COLS);
    int rows = Math.max(1, override.rows() != null ? override.rows() : DEFAULT_ROWS);

    // Same fixed-chrome deductions as computeSmallLandscapeProfile() — the Legacy grid reuses
    // the same DetailHeaderPanel (NORTH) and letter-nav strip (SOUTH) as the normal grid.
    int detailHeaderH = detailHeaderImageH + DETAIL_HEADER_BORDER_V;
    int gridPanelH = screenH - topPanelHeight - tabHeight - detailHeaderH - LETTER_NAV_H;

    // Each card reserves a compact title line above the cover+tracklist split, plus its own
    // 2px border (top+bottom) and a little internal padding. Cover art occupies roughly the
    // left 42% of the card's width; whichever axis is tighter wins so it never overflows.
    int baselineCoverSize =
        computeLegacyCoverSize(gridPanelH, screenW, DEFAULT_COLS, DEFAULT_ROWS, 18, 4, 8, 0.42f, 80);
    int coverSize = computeLegacyCoverSize(gridPanelH, screenW, cols, rows, 18, 4, 8, 0.42f, 80);

    LegacyFontScale fonts = solveLegacyFontScale(coverSize, baselineCoverSize, BASE_HEADER_FONT,
        BASE_TRACK_FONT, BASE_TRACK_ROW_H);

    return new LegacyGridProfile(cols, rows, coverSize, fonts.headerFontSize(),
        fonts.trackFontSize(), fonts.trackRowH());
  }

  /**
   * Legacy grid profile for standard/large landscape screens. Not tuned against a real display —
   * a proportional first pass (defaults to 3 columns × 2 rows, cover art scaled from the
   * canonical 1920 × 1080 reference) that keeps the view usable until a large-screen kiosk is
   * available to tune against; {@code override} replaces either axis with a fixed value.
   */
  private LegacyGridProfile computeLandscapeLegacyProfile(int screenW, int screenH,
      GridOverride override) {

    final int DEFAULT_COLS = 3;
    final int DEFAULT_ROWS = 2;
    final int BASE_HEADER_FONT = 16;
    final int BASE_TRACK_FONT = 13;
    final int BASE_TRACK_ROW_H = 26;

    int cols = Math.max(1, override.cols() != null ? override.cols() : DEFAULT_COLS);
    int rows = Math.max(1, override.rows() != null ? override.rows() : DEFAULT_ROWS);

    int detailHeaderH = detailHeaderImageH + DETAIL_HEADER_BORDER_V;
    int gridPanelH = screenH - topPanelHeight - tabHeight - detailHeaderH - LETTER_NAV_H;

    int baselineCoverSize = computeLegacyCoverSize(gridPanelH, screenW, DEFAULT_COLS, DEFAULT_ROWS,
        26, 4, 12, 0.42f, 100);
    int coverSize = computeLegacyCoverSize(gridPanelH, screenW, cols, rows, 26, 4, 12, 0.42f, 100);

    LegacyFontScale fonts = solveLegacyFontScale(coverSize, baselineCoverSize, BASE_HEADER_FONT,
        BASE_TRACK_FONT, BASE_TRACK_ROW_H);

    return new LegacyGridProfile(cols, rows, coverSize, fonts.headerFontSize(),
        fonts.trackFontSize(), fonts.trackRowH());
  }

  /**
   * Legacy grid profile for portrait screens. Not tuned against a real display — dual-pane cards
   * need horizontal room, so a single column (stacked cards) is the default rather than the
   * 2-column layout the normal portrait album grid uses; {@code override} replaces either axis
   * with a fixed value.
   */
  private LegacyGridProfile computePortraitLegacyProfile(int screenW, int screenH,
      GridOverride override) {

    final int DEFAULT_COLS = 1;
    final int DEFAULT_ROWS = 3;
    final int BASE_HEADER_FONT = 15;
    final int BASE_TRACK_FONT = 12;
    final int BASE_TRACK_ROW_H = 24;

    int cols = Math.max(1, override.cols() != null ? override.cols() : DEFAULT_COLS);
    int rows = Math.max(1, override.rows() != null ? override.rows() : DEFAULT_ROWS);

    int detailHeaderH = detailHeaderImageH + DETAIL_HEADER_BORDER_V;
    int gridPanelH = screenH - topPanelHeight - tabHeight - detailHeaderH - LETTER_NAV_H;

    int baselineCoverSize = computeLegacyCoverSize(gridPanelH, screenW, DEFAULT_COLS, DEFAULT_ROWS,
        24, 4, 10, 0.35f, 90);
    int coverSize = computeLegacyCoverSize(gridPanelH, screenW, cols, rows, 24, 4, 10, 0.35f, 90);

    LegacyFontScale fonts = solveLegacyFontScale(coverSize, baselineCoverSize, BASE_HEADER_FONT,
        BASE_TRACK_FONT, BASE_TRACK_ROW_H);

    return new LegacyGridProfile(cols, rows, coverSize, fonts.headerFontSize(),
        fonts.trackFontSize(), fonts.trackRowH());
  }

  // ═══════════════════════════════════════════════════════════════════════════
  // GENRE GRID PROFILE — resolution- and orientation-aware genre-tile grid
  //
  // Mirrors the homeGridProfile() design. The genre grid is structurally
  // different from the album grid (no letter-nav strip, no per-tile text
  // panel, fixed square image tiles) so it gets its own profile type and
  // its own scaling method.
  // ═══════════════════════════════════════════════════════════════════════════

  /**
   * Immutable value-object that bundles the genre-tile grid dimensions.
   *
   * <p>
   * Obtain instances via {@link LayoutTheme#genreGridProfile(int, int)}.
   *
   * @param cols number of genre tile columns per page
   * @param rows number of genre tile rows per page
   * @param imageSize pixel size (square) of each genre tile image
   */
  public record GenreGridProfile(int cols, int rows, int imageSize) {

    /** Total tiles visible on one page ({@code cols × rows}). */
    public int tilesPerPage() {
      return cols * rows;
    }
  }

  /**
   * Computes a {@link GenreGridProfile} for the given screen dimensions.
   *
   * <h3>Algorithm</h3>
   * <ol>
   * <li><b>Orientation check</b> — portrait when {@code screenH > screenW}.</li>
   * <li><b>Scale factor</b> — {@code min(screenW/1920, screenH/1080)}, clamped to
   * [{@value #GENRE_SCALE_MIN}, {@value #GENRE_SCALE_MAX}].</li>
   * <li><b>Image size</b> — the canonical {@value #genreImageSize}px image is scaled and rounded to
   * an even integer.</li>
   * <li><b>Grid dimensions</b> — available content area (screen minus fixed top-panel, tab bar,
   * genre page padding, and label height below each tile) divided by the scaled tile size.</li>
   * </ol>
   *
   * <h3>Portrait mode</h3> Fewer columns (default cap 2), more rows (default cap 6), with a further
   * {@value #GENRE_PORTRAIT_IMG_REDUCTION}× image reduction to keep tiles comfortable on the
   * narrower short axis.
   *
   * @param screenW current screen width in pixels
   * @param screenH current screen height in pixels
   * @return a {@link GenreGridProfile} ready to pass to {@link GenrePanel}
   */
  public GenreGridProfile genreGridProfile(int screenW, int screenH) {
    return genreGridProfile(screenW, screenH, GridOverride.AUTO);
  }

  /**
   * Computes a {@link GenreGridProfile} for the given screen dimensions, optionally overriding
   * the auto-computed columns/rows with a fixed value (see {@link GridOverride}). The tile image
   * always scales to fit whatever columns/rows are in play, overridden or not.
   *
   * @param screenW current screen width in pixels
   * @param screenH current screen height in pixels
   * @param override fixed columns/rows to use instead of the auto algorithm, or
   *        {@link GridOverride#AUTO}
   * @return a {@link GenreGridProfile} ready to pass to {@link GenrePanel}
   */
  public GenreGridProfile genreGridProfile(int screenW, int screenH, GridOverride override) {

    boolean portrait = screenH > screenW;
    // Small-landscape (≤ 1366 × 1024): fix the grid at exactly 5 columns × 3 rows so all
    // 15 canonical genres fit on one page. imageSize is back-calculated to fill the
    // available tile area; the height constraint is always the binding one on 1024 × 768.
    boolean smallLandscape = !portrait && screenW <= 1366 && screenH <= 1024;
    if (smallLandscape) {
      return computeSmallLandscapeFixedGenreProfile(screenW, screenH, override);
    }
    return portrait ? computePortraitGenreProfile(screenW, screenH, override)
        : computeLandscapeGenreProfile(screenW, screenH, override);
  }

  /**
   * Back-calculates the square genre image size that actually fits inside a grid cell of the
   * given pixel dimensions, once the tile's own border padding and its text label underneath are
   * subtracted. This is the single source of truth for "does the art fit the tile" — every genre
   * grid profile below routes its final image size through here instead of assuming a size up
   * front and hoping the grid has room for it. That guarantees the art can never be clipped by
   * its own tile regardless of how many columns/rows the grid ends up with, which also means a
   * future user-configurable rows × columns grid can reuse this unchanged.
   */
  private int solveGenreImageSize(int tileW, int tileH) {
    int labelH = (int) Math.ceil(fontSizeGenreTileLabel * 1.4) + (genreTileLabelPadV * 2);
    int imageSizeFromW = tileW - (genreTileInnerPad * 2);
    int imageSizeFromH = tileH - (genreTileInnerPad * 2) - labelH;
    return Math.max(2, Math.min(imageSizeFromW, imageSizeFromH) & ~1); // even, never rounds up
  }

  private GenreGridProfile computeSmallLandscapeFixedGenreProfile(int screenW, int screenH,
      GridOverride override) {
    final int DEFAULT_COLS = 5;
    final int DEFAULT_ROWS = 3;

    int cols = Math.max(1, override.cols() != null ? override.cols() : DEFAULT_COLS);
    int rows = Math.max(1, override.rows() != null ? override.rows() : DEFAULT_ROWS);

    // Available area after removing top panel, tab bar, page padding, and pagination row
    // (whose EmptyBorder adds 4px above and below the buttons).
    int availH =
        screenH - topPanelHeight - tabHeight - (genrePagePadV * 2) - (genrePaginationBtnH + 8);
    int availW = screenW - (genrePagePadH * 2);

    // Size of one tile, as GridLayout divides the area up.
    int tileW = (availW - genreGridGapH * (cols - 1)) / cols;
    int tileH = (availH - genreGridGapV * (rows - 1)) / rows;

    int imageSize = solveGenreImageSize(tileW, tileH);

    return new GenreGridProfile(cols, rows, imageSize);
  }

  // ── Landscape ─────────────────────────────────────────────────────────────

  private GenreGridProfile computeLandscapeGenreProfile(int screenW, int screenH,
      GridOverride override) {

    double scaleX = (double) screenW / CANONICAL_W;
    double scaleY = (double) screenH / CANONICAL_H;
    double scale = Math.min(scaleX, scaleY);
    scale = Math.max(GENRE_SCALE_MIN, Math.min(scale, GENRE_SCALE_MAX));

    int targetImageSize = roundEven((int) Math.round(genreImageSize * scale));

    // Available height: subtract top panel, tab bar, vertical page padding (top+bottom),
    // and the genre label height below each tile (~40px incl. EmptyBorder(10,0,10,0)).
    int availH = screenH - topPanelHeight - tabHeight - (genrePagePadV * 2) - GENRE_LABEL_H;

    // Available width: subtract horizontal page padding (left+right).
    int availW = screenW - (genrePagePadH * 2);

    // Approximate tile footprint (art + its own border padding + inter-tile gap), used only to
    // pick how many columns/rows fit at the target image size. The final image size is always
    // solved from the real cell below, so an imprecise estimate here can never cause clipping.
    int approxTileW = targetImageSize + (genreTileInnerPad * 2) + genreGridGapH;
    int approxTileH = targetImageSize + (genreTileInnerPad * 2) + GENRE_LABEL_H + genreGridGapV;

    int autoCols = Math.min(Math.max(1, availW / approxTileW), GENRE_MAX_COLS_LANDSCAPE);
    int autoRows = Math.min(Math.max(1, availH / approxTileH), GENRE_MAX_ROWS_LANDSCAPE);

    int cols = Math.max(1, override.cols() != null ? override.cols() : autoCols);
    int rows = Math.max(1, override.rows() != null ? override.rows() : autoRows);

    // Solve the image size backward from exactly how GridLayout will divide availW/availH among
    // this many columns/rows. Previously the image size was assumed from scale alone (without
    // ever accounting for genreTileInnerPad), so at resolutions where that let more columns fit
    // than the tile's own left/right padding actually left room for, the art got clipped.
    int tileW = (availW - genreGridGapH * (cols - 1)) / cols;
    int tileH = (availH - genreGridGapV * (rows - 1)) / rows;
    int imageSize = solveGenreImageSize(tileW, tileH);

    return new GenreGridProfile(cols, rows, imageSize);
  }

  // ── Portrait ──────────────────────────────────────────────────────────────

  private GenreGridProfile computePortraitGenreProfile(int screenW, int screenH,
      GridOverride override) {

    double scale = (double) screenW / CANONICAL_W;
    scale = Math.max(GENRE_SCALE_MIN, Math.min(scale, GENRE_SCALE_MAX));

    int targetImageSize =
        roundEven((int) Math.round(genreImageSize * scale * genrePortraitImgReduction));

    int availH = screenH - topPanelHeight - tabHeight - (genrePagePadV * 2) - GENRE_LABEL_H;
    int availW = screenW - (genrePagePadH * 2);

    int approxTileW = targetImageSize + (genreTileInnerPad * 2) + genreGridGapH;
    int approxTileH = targetImageSize + (genreTileInnerPad * 2) + GENRE_LABEL_H + genreGridGapV;

    int autoCols = Math.min(Math.max(1, availW / approxTileW), GENRE_MAX_COLS_PORTRAIT);
    int autoRows = Math.min(Math.max(1, availH / approxTileH), GENRE_MAX_ROWS_PORTRAIT);

    int cols = Math.max(1, override.cols() != null ? override.cols() : autoCols);
    int rows = Math.max(1, override.rows() != null ? override.rows() : autoRows);

    int tileW = (availW - genreGridGapH * (cols - 1)) / cols;
    int tileH = (availH - genreGridGapV * (rows - 1)) / rows;
    int imageSize = solveGenreImageSize(tileW, tileH);

    return new GenreGridProfile(cols, rows, imageSize);
  }

  // ── Genre grid-profile tuning constants ───────────────────────────────────

  /** Minimum allowed scale factor for the genre grid. */
  private static final double GENRE_SCALE_MIN = 0.40;

  /** Maximum allowed scale factor for the genre grid. */
  private static final double GENRE_SCALE_MAX = 1.50;

  /**
   * Approximate height of the genre text label below each tile image (font 24px +
   * EmptyBorder(10,0,10,0) top+bottom = ~44px).
   */
  static final int GENRE_LABEL_H = 44;

  /** Extra art reduction applied in portrait mode for genre tiles. Portrait: 1.0 (no reduction). */
  private final double genrePortraitImgReduction;

  // Maximum genre grid dimensions
  private static final int GENRE_MAX_COLS_LANDSCAPE = 8;
  private static final int GENRE_MAX_ROWS_LANDSCAPE = 4;
  private static final int GENRE_MAX_COLS_PORTRAIT = 2;
  private static final int GENRE_MAX_ROWS_PORTRAIT = 6;

  // ═══════════════════════════════════════════════════════════════════════════
  // TOP-PANEL PROFILE — percentage-based, resolution-aware top-bar sizing
  //
  // Strategy: allocate a fixed percentage of the usable panel width to each
  // side panel (WEST = credits, EAST = now-playing wrapper). The centre
  // banner takes the remainder. This keeps both panels full-size and readable
  // at every orientation without leaving wasteful empty space.
  //
  // Usable width = screenW minus the top panel's left+right EmptyBorder (40 px).
  //
  // Default percentages (override in a subclass for custom layouts):
  // WEST / EAST : TOP_PANEL_SIDE_PCT (30 %)
  // The border height is 90 px (topPanelHeight 110 - 10 top - 10 bottom padding).
  //
  // Icon size is computed so it fits within the panel height with a small margin,
  // clamped to a sensible range so it never becomes illegibly tiny or oversized.
  // ═══════════════════════════════════════════════════════════════════════════

  /**
   * Immutable value-object that bundles the widths and heights needed to lay out the top panel.
   *
   * <p>
   * Obtain instances via {@link LayoutTheme#topPanelProfile(int, int)}.
   *
   * @param creditsPanelW width of the credits panel (WEST)
   * @param creditsPanelH height of the credits panel
   * @param nowPlayingPanelW width of the now-playing panel (inner, fits inside wrapper)
   * @param nowPlayingPanelH height of the now-playing panel
   * @param nowPlayingWrapperW width of the now-playing wrapper (EAST, equals creditsPanelW for
   *        symmetry)
   * @param nowPlayingWrapperH height of the now-playing wrapper
   * @param iconSize square pixel size for the location-logo and cover-art icons
   * @param logoH height of the centre JukeANator logo image; logo width is {@code logoH * 3}. Kept
   *        separate from {@code iconSize} so the logo can be enlarged independently of the
   *        side-panel icons. On canonical 1920 × 1080 this is larger than {@code iconSize}; on all
   *        other orientations it equals {@code iconSize}.
   */
  public record TopPanelProfile(int creditsPanelW, int creditsPanelH, int nowPlayingPanelW,
      int nowPlayingPanelH, int nowPlayingWrapperW, int nowPlayingWrapperH, int iconSize,
      int logoH) {
  }

  /**
   * Computes a {@link TopPanelProfile} for the given screen dimensions using a
   * <em>percentage-of-usable-width</em> strategy.
   *
   * <h3>Algorithm</h3>
   * <ol>
   * <li><b>Usable width</b> — {@code screenW} minus the top panel's fixed left+right
   * {@code EmptyBorder} padding ({@value #TOP_PANEL_H_PADDING} px total).</li>
   * <li><b>Side-panel width</b> — {@code usableW × TOP_PANEL_SIDE_PCT}
   * ({@value #TOP_PANEL_SIDE_PCT} of usable width), the same value for both WEST (credits) and EAST
   * (now-playing wrapper) so the layout is symmetric.</li>
   * <li><b>Panel height</b> — {@code topPanelHeight} minus top+bottom {@code EmptyBorder} padding
   * ({@value #TOP_PANEL_V_PADDING} px total).</li>
   * <li><b>Icon size</b> — panel height minus a small vertical margin
   * ({@value #TOP_PANEL_ICON_V_MARGIN} px), clamped to [{@value #TOP_PANEL_ICON_MIN},
   * {@value #TOP_PANEL_ICON_MAX}].</li>
   * <li>The inner {@code nowPlayingPanelW} is set equal to {@code nowPlayingWrapperW} so it fills
   * the wrapper exactly.</li>
   * </ol>
   *
   * <p>
   * Because the widths are derived from the actual {@code screenW}, this method produces correct
   * results for both landscape (1920 × 1080) and portrait (1080 × 1920) screens without any
   * orientation-specific branches.
   *
   * @param screenW current screen width in pixels
   * @param screenH current screen height in pixels (used for future orientation-specific overrides)
   * @return a {@link TopPanelProfile} ready to pass to {@link JukeANatorFrame#buildTopPanel}
   */
  public TopPanelProfile topPanelProfile(int screenW, int screenH) {

    // Usable width after the panel's own left+right EmptyBorder is removed.
    int usableW = screenW - TOP_PANEL_H_PADDING;

    // Each side panel occupies the configured percentage of the usable width.
    int sideW = (int) Math.round(usableW * topPanelSidePct);

    // Panel height = topPanelHeight minus top+bottom border padding.
    int panelH = topPanelHeight - TOP_PANEL_V_PADDING;

    // Icon fills the panel height minus a small top+bottom margin.
    int icon = panelH - TOP_PANEL_ICON_V_MARGIN;
    icon = Math.max(TOP_PANEL_ICON_MIN, Math.min(icon, TOP_PANEL_ICON_MAX));

    // Logo height — on canonical 1920 × 1080 landscape the logo is bumped up slightly
    // so it has more visual presence in the centre of the wide top panel.
    // On portrait (1080 × 1920) and small-landscape (≤ 1280 × 800) it equals iconSize
    // so those orientations are completely unaffected.
    boolean canonicalLandscape = screenW >= 1920 && screenH >= 1080 && screenW >= screenH;
    int logoH = canonicalLandscape ? Math.min(panelH, (int) Math.round(icon * 1.25)) : icon;

    // The inner now-playing panel fills its wrapper exactly.
    return new TopPanelProfile(sideW, panelH, // credits panel (WEST)
        sideW, panelH, // now-playing panel (inner) — same dims as wrapper
        sideW, panelH, // now-playing wrapper (EAST)
        icon, logoH);
  }

  /**
   * Fraction of the usable top-panel width allocated to each side panel (WEST credits and EAST
   * now-playing wrapper). The centre banner receives the remainder ({@code 1 - 2 × side_pct}).
   * Default 0.30 → 30 % each side, 40 % centre. Portrait: 0.38 → wider panels so the now-playing
   * song name is not clipped.
   */
  private final double topPanelSidePct;

  /**
   * Total left+right {@code EmptyBorder} padding on the top panel (px). Matches
   * {@code new EmptyBorder(10, 0, 10, 0)} → left 0 + right 0 = 0 (edge-to-edge).
   */
  private static final int TOP_PANEL_H_PADDING = 0;

  /**
   * Total top+bottom {@code EmptyBorder} padding around the top panel's credits and Now Playing
   * boxes (px): top 10 + bottom 10 = 20. Matches {@code JukeANatorFrame.TOP_PANEL_SIDE_PADDING}
   * (the centre column has no padding, so the QR code banner can use the full height).
   */
  private static final int TOP_PANEL_V_PADDING = 20;

  /** Top+bottom margin subtracted from panel height to derive the icon size. */
  private static final int TOP_PANEL_ICON_V_MARGIN = 10;

  /** Minimum icon size — prevents icons becoming illegibly tiny on very small screens. */
  private static final int TOP_PANEL_ICON_MIN = 40;

  /** Maximum icon size — prevents icons overflowing the panel on very large screens. */
  private static final int TOP_PANEL_ICON_MAX = 120;

  // ═══════════════════════════════════════════════════════════════════════════
  // FRAME / TOP-PANEL
  // Origin: JukeANatorFrame#buildTopPanel
  // ═══════════════════════════════════════════════════════════════════════════

  /** Preferred height of the top panel (credits + banner + now-playing). */
  public final int topPanelHeight = 110;

  /** Fixed width of the credits panel (left side of the top panel). Canonical 1920 px value. */
  public final int creditsPanelW = 485;

  /** Fixed height of the credits panel (left side of the top panel). Canonical 1920 px value. */
  public final int creditsPanelH = 100;

  /**
   * Fixed width of the now-playing panel (right side of the top panel). Canonical 1920 px value.
   */
  public final int nowPlayingPanelW = 450;

  /** Fixed height of the now-playing panel. Canonical 1920 px value. */
  public final int nowPlayingPanelH = 100;

  /**
   * Width reserved for the now-playing wrapper (matches credits panel for symmetric layout).
   * Canonical 1920 px value. Origin: JukeANatorFrame — {@code nowPlayingWrapper}
   */
  public final int nowPlayingWrapperW = 485;

  /** Height of the now-playing wrapper. Canonical 1920 px value. */
  public final int nowPlayingWrapperH = 100;

  /**
   * Size of the location logo / cover-art icon in the top panel (square). Canonical 1920 px value.
   */
  public final int topPanelIconSize = 96;

  /**
   * Width of the animated GIF (music_playing.gif) label in the now-playing panel. In portrait mode
   * this is narrower than {@link #topPanelIconSize} so the text area has more room and the song
   * name is not clipped. Landscape: equals {@code topPanelIconSize} (96 px). Portrait: 52 px.
   */
  public final int nowPlayingGifW;

  // ═══════════════════════════════════════════════════════════════════════════
  // TAB BAR (JukeANatorFrame — custom BasicTabbedPaneUI)
  // ═══════════════════════════════════════════════════════════════════════════

  /**
   * Width of each tab header button. Landscape default: 200px. Reduced for small-landscape so the
   * five tabs cluster together in the centre rather than filling the full bar width.
   */
  public final int tabWidth;

  /** Height of each tab header. */
  public final int tabHeight;

  /** Height of the painted separator line between the tab bar and content area. */
  public final int tabSeparatorHeight = 2;

  /** Icon font size inside each JukeboxTabComponent. */
  public final int tabIconFontSize;

  /** Text font size inside each JukeboxTabComponent. */
  public final int tabTextFontSize;

  /**
   * Top and bottom padding (px) inside each {@code JukeboxTabComponent} border. Default: 8px.
   * Reduced to 4px for small-landscape (1024x768) so the icon and label fit within the shorter
   * {@link #tabHeight}.
   */
  public final int tabComponentBorderV;

  // ═══════════════════════════════════════════════════════════════════════════
  // COUNTDOWN TIMEOUT (AlbumDetailCard, AddSongToQueueCard, SongQueueCard,
  // LoginToAdminPanelCard)
  // ═══════════════════════════════════════════════════════════════════════════

  /** Seconds before an overlay card or detail card auto-dismisses. */
  public final int overlayTimeoutSeconds = 120;

  // ═══════════════════════════════════════════════════════════════════════════
  // HOME / ALBUM GRID (JukeANatorFrame → HomePanel → AlbumGridPanel)
  //
  // NOTE: These are the CANONICAL (1920 × 1080 landscape) base values.
  // Use homeGridProfile(screenW, screenH) to get the actual values for
  // the current display; do NOT pass these directly to HomePanel any more.
  // ═══════════════════════════════════════════════════════════════════════════

  /** Canonical number of columns in the main album grid (1920 × 1080 landscape). */
  public final int homeGridCols = 4;

  /** Canonical number of rows in the main album grid (1920 × 1080 landscape). */
  public final int homeGridRows = 2;

  /** Canonical width of each album cover-art thumbnail in the main grid. */
  public final int homeArtW = 190;

  /** Canonical height of each album cover-art thumbnail in the main grid. */
  public final int homeArtH = 190;

  // ═══════════════════════════════════════════════════════════════════════════
  // ALBUM GRID PANEL (AlbumGridPanel)
  // ═══════════════════════════════════════════════════════════════════════════

  /** Horizontal gap between tiles in AlbumGridPanel. */
  public final int albumGridGapH;

  /** Vertical gap between tiles in AlbumGridPanel. */
  public final int albumGridGapV;

  /** Inner padding (all sides) inside each album tile border. */
  public final int albumTileInnerPad;

  // ═══════════════════════════════════════════════════════════════════════════
  // ALBUM VIEW CARD — left sidebar and track list
  // Origin: AlbumViewCard
  // ═══════════════════════════════════════════════════════════════════════════

  /** Width of the left sidebar (cover art + metadata) in AlbumViewCard. */
  public final int albumViewSidebarW = 320;

  /** Pixel size (square) of the cover-art image displayed in the sidebar. */
  public final int albumViewCoverSize = 320;

  /** Number of track rows shown per page in the paginated track listing. */
  public final int albumViewTracksPerPage;

  /**
   * Fixed row height (px) shared by {@link AlbumViewCard}'s track list AND
   * {@code QueuePanel.buildQueueRow} (which reads this field so queue rows stay visually matched to
   * album track rows). BoxLayout is given this value as both preferred, minimum, and maximum so rows
   * never compress.
   *
   * <p>
   * Because it is shared with the queue panel, this field is <em>not</em> shrunk to fit more
   * AlbumViewCard rows — see {@link #albumViewTrackRowH} for the AlbumViewCard-only equivalent used
   * for that purpose.
   *
   * <p>
   * Landscape (1920 × 1080): 56 px — fits 12 rows in the ~764px body. Small-landscape (1024 × 768):
   * 44 px; empirically derived: 9 rows of 50px were confirmed visible, so trackRowsPanel height ∈
   * [466, 516] px; 10×44+9+8=457px ✓. Portrait (1080 × 1920): 72 px — matches the original
   * resultRowMaxH.
   */
  public final int albumViewRowH;

  /**
   * Top and bottom {@code EmptyBorder} padding (px) applied to each track row inside
   * {@link AlbumViewCard}. Reducing this on small-landscape screens allows more rows to fit without
   * sacrificing the row height contract enforced by {@link #albumViewRowH}.
   *
   * <p>
   * Landscape default: 10 px (gives 20px total vertical padding, matching the original
   * {@code EmptyBorder(10,16,10,16)}). Small-landscape: 6 px (gives 12px total, leaving 38px of
   * content height inside the 50px row).
   */
  public final int albumViewRowPadV;

  /**
   * Fixed height of each track row in {@link AlbumViewCard}'s track listing (px), specifically.
   *
   * <p>
   * Deliberately separate from {@link #albumViewRowH} — that field is also read by
   * {@code QueuePanel.buildQueueRow} to keep queue rows visually matched to album track rows, so it
   * cannot be shrunk to fit more AlbumViewCard rows without also shrinking the queue. This field lets
   * AlbumViewCard's row height (and therefore {@link #albumViewTracksPerPage}) be tuned independently.
   *
   * <p>
   * Currently equal to {@link #albumViewRowH} in every orientation, including small-landscape (1024
   * × 768) — confirmed by screenshot that 10 rows fit fully visible at the original 44px row height,
   * so only {@link #albumViewTracksPerPage} changes there (originally 10). Kept as a separate field so row
   * height can still be tuned for AlbumViewCard alone in the future without touching the queue panel.
   */
  public final int albumViewTrackRowH;

  /**
   * Top and bottom {@code EmptyBorder} padding (px) applied to each track row inside
   * {@link AlbumViewCard} only — see {@link #albumViewTrackRowH} for why this is separate from
   * {@link #albumViewRowPadV} (shared with {@code QueuePanel}).
   */
  public final int albumViewTrackRowPadV;

  /** Width allocated for the "# Plays" (popularity bars) column header and cells. */
  public final int albumViewPlaysColW;

  /**
   * Width of the "Time" column (e.g. "9:30PM") that the Song Queue tab's "Show History" view
   * adds to the left of "Plays".
   */
  public final int songQueueHistoryTimeColW;

  /** Width allocated for the track-number column. */
  public final int albumViewTrkNumColW;

  /**
   * Width of the artist column when displaying a compilation album (column is split: artist |
   * song). On small-landscape (1024 × 768) this is reduced by ~30 % to give more horizontal room to
   * the song column.
   */
  public final int albumViewCompilationArtistW;

  /**
   * Width of the song column when displaying a compilation album. On small-landscape (1024 × 768)
   * this grows to absorb the space saved from the narrower artist column.
   */
  public final int albumViewCompilationSongW;

  // ═══════════════════════════════════════════════════════════════════════════
  // NAVIGATION / PAGE BUTTONS (AlbumGridPanel, GenrePanel, ButtonFactory)
  // ═══════════════════════════════════════════════════════════════════════════

  /** Preferred width of the standard navigation button (❮ / ❯). */
  public final int navBtnW;

  /** Preferred height of the standard navigation button. */
  public final int navBtnH;

  /** Preferred {@link Dimension} for the standard navigation button (derived). */
  public final Dimension navBtnSize;

  // ═══════════════════════════════════════════════════════════════════════════
  // DETAIL HEADER PANEL (DetailHeaderPanel)
  // ═══════════════════════════════════════════════════════════════════════════

  /** Width of the cover-art / icon image in the detail header. */
  public final int detailHeaderImageW;

  /** Height of the cover-art / icon image in the detail header. */
  public final int detailHeaderImageH;

  /**
   * Left and right padding (px) of the "ALL ALBUMS" header {@code EmptyBorder} in
   * {@code HomePanel}. Must visually align the header content with the left/right edges of the
   * album tile columns below it. Default: 12px (matches {@code gridPanel}'s own left/right border).
   * Increased to 20px for small-landscape where the header background visibly extends wider than
   * the tile area.
   */
  public final int homeHeaderBorderH;

  /** Preferred size of the detail header image label (derived). */
  public final Dimension detailHeaderImageSize;

  /**
   * Preferred width of the back button inside DetailHeaderPanel (and AlbumDetailCard footer,
   * LoginToAdminPanelCard).
   */
  public final int detailBackBtnW;

  /** Preferred height of the back button inside DetailHeaderPanel / AlbumDetailCard footer. */
  public final int detailBackBtnH;

  // ═══════════════════════════════════════════════════════════════════════════
  // GENRE PANEL (GenrePanel)
  // Origin: GenrePanel
  // ═══════════════════════════════════════════════════════════════════════════

  /**
   * Number of genre tiles per page in the genre grid. Default: 12 (2 rows × 6 columns).
   */
  public final int genresPerPage = 12;

  /** Number of columns in the genre grid. */
  public final int genreGridCols = 6;

  /** Number of rows in the genre grid. */
  public final int genreGridRows = 2;

  /** Horizontal gap between genre tiles. */
  public final int genreGridGapH;

  /** Vertical gap between genre tiles. */
  public final int genreGridGapV;

  /** Outer horizontal padding for the genre grid page wrapper. */
  public final int genrePagePadH;

  /** Outer vertical (top) padding for the genre grid page wrapper. */
  public final int genrePagePadV;

  /** Inner padding (all sides) inside each genre tile. */
  public final int genreTileInnerPad;

  /** Padding above and below the text label at the bottom of each genre tile. */
  public final int genreTileLabelPadV;

  /** Pixel size (square) of the genre image loaded and displayed in each tile. */
  public final int genreImageSize;

  /**
   * Width and height for the prev/next wrapper panels in the genre pagination row. Matches
   * {@link #navBtnW} × {@link #navBtnH}.
   */
  public final int genrePaginationBtnW;

  /** Height of the genre pagination nav wrapper. */
  public final int genrePaginationBtnH;

  // ═══════════════════════════════════════════════════════════════════════════
  // GENRE DETAIL PANEL (GenreDetailPanel)
  // Origin: GenreDetailPanel
  // ═══════════════════════════════════════════════════════════════════════════

  /**
   * Number of result rows visible per column page in the genre detail (artists / albums / songs).
   * Tune this value if the screen resolution changes the visible row count. Landscape: 9. Portrait:
   * 15 (content area is ~1642 px tall after chrome deductions).
   */
  public final int genreDetailPreviewCount;

  /** Preferred width of each sort button in the genre detail header. */
  public final int sortBtnW;

  /** Preferred height of each sort button in the genre detail header. */
  public final int sortBtnH;

  /**
   * Font size for the "Sort By:" label in the genre detail header. Landscape: 26 pt.
   * Small-landscape: reduced to fit alongside the sort buttons.
   */
  public final int fontSizeSortLabel;

  /** Preferred width of the Home tab's "Legacy" view {@link ToggleSwitch}. */
  public final int toggleSwitchW;

  /** Preferred height of the Home tab's "Legacy" view {@link ToggleSwitch}. */
  public final int toggleSwitchH;

  // ═══════════════════════════════════════════════════════════════════════════
  // HOT HERE PANEL (HotHerePanel)
  // Origin: HotHerePanel
  // ═══════════════════════════════════════════════════════════════════════════

  /**
   * Number of result rows visible per column page in the Hot Here tab. Tune this value if the
   * screen resolution changes the visible row count. Landscape: 10. Portrait: 16 (content area is
   * ~1714 px tall after chrome deductions).
   */
  public final int hotHerePreviewCount;

  // ═══════════════════════════════════════════════════════════════════════════
  // SEARCH PANEL (SearchPanel)
  // Origin: SearchPanel
  // ═══════════════════════════════════════════════════════════════════════════

  /** Preferred height of the search bar panel (query display + optional search button). */
  public final int searchBarHeight;

  /**
   * Number of result rows visible per column page in search results. Tune this value if the screen
   * resolution changes the visible row count. Landscape: 5. Portrait: 14 (content area is ~1304 px
   * tall after chrome deductions).
   */
  public final int searchPreviewCount;

  /**
   * Outer horizontal screen margin padding (left + right) applied to the search bar wrapper,
   * keyboard wrapper, and hero panel. Exposing background gradient on both sides. Landscape: 60 px.
   * Portrait: 30 px (consistent with the narrower keyboard padding).
   */
  public final int screenPaddingHorizontal;

  /**
   * Internal edge gap inside each result column (left + right, each side). Must match the value
   * used in {@code ResultsColumnPanel}. Used in SearchPanel to compute the unified column padding:
   * {@code screenPaddingHorizontal - columnInternalEdgeGap}.
   */
  public final int columnInternalEdgeGap;

  /** Preferred height of the hero / entry-state panel in the Search tab. */
  public final int searchHeroHeight;

  /** Preferred width of the search button (manual search mode). */
  public final int searchBtnW;

  /** Preferred height of the search button. */
  public final int searchBtnH;

  /**
   * Top + bottom padding (px each) of the search bar wrapper panel in {@code SearchPanel}. Controls
   * how much vertical space the search bar consumes above and below itself. Landscape: 12 px.
   * Small-landscape (1024×768): 4 px to reclaim space for the results area.
   */
  public final int searchBarWrapperPadV;

  /**
   * Top + bottom padding (px each) of the column header panel in {@code ResultsColumnPanel}.
   * Landscape: 12 px. Small-landscape (1024×768): 4 px to keep the header tight.
   */
  public final int resultHeaderPadV;

  /**
   * Height of the small vertical spacer injected between the hero body and the keyboard panel on
   * the Search entry card. Landscape / portrait: 0 (no spacer). Small-landscape (1024×768): a small
   * value (e.g. 8 px) to visually separate the frosted-glass hero area from the keyboard.
   */
  public final int searchHeroSpacerH;

  /**
   * Horizontal left/right padding applied to the search bar wrapper and hero wrapper panels. On
   * landscape and portrait this matches {@link #screenPaddingHorizontal}. On small-landscape
   * (1024×768) it is set equal to {@link #keyboardPaddingHorizontal} so all three panels (search
   * bar, hero/results, keyboard) share the same left/right indent.
   */
  public final int searchPanelPaddingHorizontal;

  /**
   * Top and bottom internal padding (px each) of the search bar text label inside the black bar.
   * Hardcoded as 8px in all orientations previously. Small-landscape reduces this by 40% to 5px to
   * shrink the overall bar height without changing the font.
   */
  public final int searchBarLabelPadV;

  /**
   * Top and bottom padding (px) of the results columns container in CARD_RESULTS. Landscape /
   * portrait: 10 px. Small-landscape: 4 px to give more vertical room to rows.
   */
  public final int searchResultsTopPad;

  /**
   * Top inset (px) applied to the JTabbedPane content area via a {@code getContentBorderInsets}
   * override. Landscape / portrait: 0 (no override — default LAF insets apply). Small-landscape:
   * set to a small value to push the content flush against the top panel.
   */
  public final int tabContentTopInset;

  // ═══════════════════════════════════════════════════════════════════════════
  // KEYBOARD PANEL (KeyboardPanel)
  // Origin: KeyboardPanel
  // ═══════════════════════════════════════════════════════════════════════════

  /**
   * Preferred height of the keyboard wrapper panel. Landscape: 260 px. Portrait: 320 px (three rows
   * need more vertical room at the taller touch-target key height used in portrait).
   */
  public final int keyboardHeight;

  /**
   * Horizontal margin (left + right) applied to the keyboard wrapper. Exposes the background
   * gradient on both sides. Landscape: 60 px. Portrait: 20 px (wider usable area on the narrower
   * 1080 px screen).
   */
  public final int keyboardPaddingHorizontal;

  /**
   * Standard letter key preferred size — width. Landscape: 70 px. Portrait: 60 px (tighter so row 1
   * fits within 1040 px usable width).
   */
  public final int keyLetterW;

  /**
   * Standard letter key preferred size — height. Landscape: 60 px. Portrait: 64 px (taller touch
   * target on a portrait touchscreen).
   */
  public final int keyLetterH;

  /**
   * CLEAR key width. Landscape: 140 px. Portrait: 110 px.
   */
  public final int keyClearW;

  /**
   * Backspace key width. Landscape: 100 px. Portrait: 84 px.
   */
  public final int keyBackspaceW;

  /**
   * Mode toggle button (ABC / 123) width. Landscape: 140 px. Portrait: 110 px.
   */
  public final int keyModeToggleW;

  /**
   * SPACE key width. Landscape: 420 px. Portrait: 320 px.
   */
  public final int keySpaceW;

  /**
   * Key grid row gap. Same in both orientations: 10 px.
   */
  public final int keyRowGap;

  /**
   * Key grid column gap. Landscape: 8 px. Portrait: 5 px (reclaims horizontal space without
   * crowding).
   */
  public final int keyColGap;

  /**
   * Inner padding around the full keyboard layout. Landscape: 20 px. Portrait: 16 px (reclaims a
   * little vertical space inside the taller wrapper).
   */
  public final int keyboardInnerPad;

  // ═══════════════════════════════════════════════════════════════════════════
  // RESULT ROW / RESULTS COLUMN PANEL (ResultsColumnPanel)
  // Origin: ResultsColumnPanel
  // ═══════════════════════════════════════════════════════════════════════════

  /** Maximum row height for items in a results column (ResultsColumnPanel). */
  public final int resultRowMaxH;

  /** Thumbnail image size (square) displayed in each result row. */
  public final int resultThumbSize;

  /** Width reserved for the row number label. */
  public final int resultNumLabelW;

  /** Result column outer left/right padding. */
  public final int resultColumnPadH;

  /** Fixed-width gap rendered between adjacent result columns (Artists|Albums|Songs). */
  public final int resultColumnGapW = 1;

  /**
   * Relative width weight for the Artists column. Narrower than an equal third so the freed
   * width can go to the Songs column, since the fixed thumbnail/index/popularity-bar chrome
   * leaves less room needed for artist names than for the longer song titles.
   */
  public final double resultColumnWeightArtists = 0.82;

  /** Relative width weight for the Albums column — matches the Artists column exactly. */
  public final double resultColumnWeightAlbums = 0.82;

  /**
   * Relative width weight for the Songs column — takes all width freed from Artists and Albums,
   * since song titles are the longest text and most need the extra room.
   */
  public final double resultColumnWeightSongs = 1.36;

  /** Nav button preferred size — width (up/down arrows in result columns). */
  public final int resultNavBtnW;

  /** Nav button preferred size — height. */
  public final int resultNavBtnH;

  /**
   * Total vertical padding (px) of the nav panel's {@code EmptyBorder} inside
   * {@code ResultsColumnPanel}. Represents the sum of top + bottom insets.
   *
   * <p>
   * The default is 20px (8px top + 12px bottom) matching the original
   * {@code EmptyBorder(8, 12, 12, 12)}. For small-landscape (1024x768) this is reduced to 4px (2px
   * top + 2px bottom) so that the nav panel is compact enough to leave room for 7 fully-visible
   * result rows within the available content height.
   */
  public final int resultNavBorderV;

  // ═══════════════════════════════════════════════════════════════════════════
  // SONG TRACK CELL RENDERER (SongTrackCellRenderer)
  // Origin: SongTrackCellRenderer
  // ═══════════════════════════════════════════════════════════════════════════

  /** Width of each popularity bar in pixels. */
  public final int popularityBarWidth = 5;

  /** Gap between adjacent popularity bars in pixels. */
  public final int popularityBarGap = 3;

  /** Maximum height of the tallest (3rd) popularity bar. */
  public final int popularityBarMaxH = 18;

  /**
   * Smaller popularity-bar geometry used on the Search / Hot Here / Genre results Songs rows,
   * where screen real estate is tighter than on the Album Details Screen.
   */
  public final int popularityBarWidthSmall = 3;

  /** Gap between adjacent small popularity bars. */
  public final int popularityBarGapSmall = 2;

  /** Maximum height of the tallest (3rd) small popularity bar. */
  public final int popularityBarMaxHSmall = 12;

  /** Fixed cell height for the queue/song-track list renderer — matches {@link #resultRowMaxH}. */
  public final int songTrackCellHeight;

  // ═══════════════════════════════════════════════════════════════════════════
  // ADD SONG TO QUEUE CARD (AddSongToQueueCard)
  // ═══════════════════════════════════════════════════════════════════════════

  /** Preferred width of the AddSongToQueueCard panel. */
  public final int addSongCardW = 900;

  /** Preferred height of the AddSongToQueueCard panel. */
  public final int addSongCardH = 420;

  /** Size (square) of the song cover-art image in the info row. */
  public final int addSongCoverSize = 160;

  /** Preferred width of each queue action button (Play / Priority Play). */
  public final int addSongQueueBtnW = 200;

  /** Preferred height of each queue action button. */
  public final int addSongQueueBtnH = 88;

  /** Preferred width of the Cancel button in AddSongToQueueCard. */
  public final int addSongCancelBtnW = 200;

  /** Preferred height of the Cancel button. */
  public final int addSongCancelBtnH = 62;

  // ═══════════════════════════════════════════════════════════════════════════
  // SONG QUEUE CARD (SongQueueCard)
  // Origin: SongQueueCard
  // ═══════════════════════════════════════════════════════════════════════════

  /**
   * Maximum number of queued song entries visible at once in the Queue tab list. The panel shows
   * as many rows as fit in the available height (no scroll bar), never more than this.
   */
  public final int songQueueMaxVisible;

  /** Preferred width of the move-up/move-down/remove action buttons in SongQueueCard. */
  public final int songQueueActionBtnW;

  /** Preferred height of the action buttons. */
  public final int songQueueActionBtnH;

  /**
   * Top padding (px) of the SongQueueCard main panel ({@code buildMainPanel}). Landscape /
   * portrait: 16 px. Small-landscape: reduced to bring the now-playing section closer to the top of
   * the card (Item 1).
   */
  public final int songQueueCardPadTop;

  /**
   * Top border (px) of the queue section — creates visible separation between the now-playing panel
   * above and the "QUEUED SONGS" header below. Landscape / portrait: 15 px. Small-landscape:
   * increased to push the queue section down toward the bottom of the card.
   */
  public final int songQueueSectionPadTop;

  /**
   * Vertical gap (px) between elements inside the action area (action buttons → cancel button →
   * timeout row) and the top border of the action area itself. Landscape / portrait: 10 px.
   * Small-landscape: reduced to tighten internal spacing.
   */
  public final int songQueueActionAreaGap;

  // ═══════════════════════════════════════════════════════════════════════════
  // ADMIN PANEL (AdminPanel)
  // Origin: AdminPanel
  // ═══════════════════════════════════════════════════════════════════════════

  /** Fixed width of every sidebar button in AdminPanel. */
  public final int adminBtnW = 84;

  /** Fixed height of every sidebar button in AdminPanel. */
  public final int adminBtnH;

  /** Fixed preferred and maximum {@link Dimension} for AdminPanel sidebar buttons (derived). */
  public final Dimension adminBtnSize;

  /** Fixed cell height for the album list in AdminPanel. */
  public final int adminAlbumCellH = 36;

  /** Preferred width of the filter text field in AdminPanel. */
  public final int adminFilterFieldW = 160;

  /** Preferred height of the filter text field. */
  public final int adminFilterFieldH = 24;

  /** Thumbnail size (square) for album cover-art in the AdminPanel album list. */
  public final int adminThumbSize = 30;

  // ═══════════════════════════════════════════════════════════════════════════
  // LOGIN TO ADMIN PANEL CARD (LoginToAdminPanelCard)
  // Origin: LoginToAdminPanelCard
  // ═══════════════════════════════════════════════════════════════════════════

  /** Preferred width of the credential panel. */
  public final int loginPanelW = 700;

  /** Preferred height of the credential panel. */
  public final int loginPanelH = 340;

  /** Preferred width of each action button (LOGIN / CANCEL) in the login card. */
  public final int loginActionBtnW = 160;

  /** Preferred height of each action button. */
  public final int loginActionBtnH = 52;

  /** Width of the field-label caption in the login card. */
  public final int loginCaptionW = 140;

  /** Height of each field row (Username / Password) in the login card. */
  public final int loginFieldH = 48;

  // ═══════════════════════════════════════════════════════════════════════════
  // EDIT ALBUM CARD (EditAlbumCard)
  // Origin: EditAlbumCard
  // ═══════════════════════════════════════════════════════════════════════════

  /** Preferred width of the EditAlbumCard main panel. */
  public final int editAlbumCardW = 860;

  /** Preferred height of the EditAlbumCard main panel. */
  public final int editAlbumCardH = 660;

  /** Preferred width of the Rip CD wizard; less when the screen is too small for it. */
  public final int ripCdCardW = 1000;

  /** Preferred height of the Rip CD wizard; less when the screen is too small for it. */
  public final int ripCdCardH = 700;

  /** Square size of the cover art on the Rip CD wizard's Album Info tab. */
  public final int ripCdCoverSize = 180;

  /** Square size of the current cover-art and search-result cover-art labels. */
  public final int editAlbumCoverSize = 250;

  // ═══════════════════════════════════════════════════════════════════════════
  // POPULARITY THRESHOLDS (JukeANatorFrame → all panels)
  // These drive the SongTrackCellRenderer bar count.
  // Origin: JukeANatorFrame constants, propagated through constructors
  // ═══════════════════════════════════════════════════════════════════════════

  /**
   * Minimum play count to display 1 popularity bar. Origin: JukeANatorFrame#POPULARITY_THRESHOLD_1
   */
  public final int popularityThreshold1 = 10;

  /**
   * Minimum play count to display 2 popularity bars. Origin: JukeANatorFrame#POPULARITY_THRESHOLD_2
   */
  public final int popularityThreshold2 = 25;

  /**
   * Minimum play count to display 3 popularity bars (fully popular). Origin:
   * JukeANatorFrame#POPULARITY_THRESHOLD_3
   */
  public final int popularityThreshold3 = 50;

  // ═══════════════════════════════════════════════════════════════════════════
  // FONT SIZES
  // Consolidated here so a portrait or small-screen theme can scale all text
  // from a single place rather than hunting through paintComponent overrides.
  // ═══════════════════════════════════════════════════════════════════════════

  // Navigation & header
  public final int fontSizeNavBtn; // ButtonFactory, AlbumDetailCard back button
  public final int fontSizeDetailTitle; // DetailHeaderPanel title label
  public final int fontSizeDetailSubtitle = 14; // DetailHeaderPanel subtitle label
  public final int fontSizeAdminHeader = 22; // AdminPanel header title
  public final int fontSizeAdminSection = 14; // AdminPanel section header labels
  public final int fontSizeAlbumLabel; // AlbumGridPanel tile album name
  public final int fontSizeArtistLabel; // AlbumGridPanel tile artist name
  public final int fontSizePageLabel = 15; // Pagination page labels
  public final int fontSizeSortBtn; // GenreDetailPanel sort buttons

  // Search
  public final int fontSizeSearchHero = 42; // SearchPanel hero label
  public final int fontSizeSearchBar; // Search bar query display
  public final int fontSizeSearchBtn = 22; // Manual search button

  // Track list / result rows
  public final int fontSizeTrackSong; // AlbumViewCard song label
  public final int fontSizeTrackArtist; // AlbumViewCard artist/header label

  /**
   * Font size for the song name and artist name labels in the now-playing top panel. In landscape
   * these match {@link #fontSizeTrackSong} (17 px). In portrait they are reduced to match the album
   * label size ({@link #fontSizeAlbumLabel}) so the text fits without clipping.
   */
  public final int fontSizeNowPlayingSong; // now-playing panel song / artist label
  public final int fontSizeResultLine1; // ResultsColumnPanel primary line
  public final int fontSizeResultLine2; // ResultsColumnPanel secondary line
  public final int fontSizeResultNum; // ResultsColumnPanel row number label
  public final int fontSizeResultHeader; // ResultsColumnPanel column header

  // Queue / overlay cards
  public final int fontSizeAddSongTitle = 32; // AddSongToQueueCard song title
  public final int fontSizeAddSongTitleMin = 22; // floor when shrinking a long title to fit
  public final int fontSizeAddSongArtist = 22; // AddSongToQueueCard artist / album
  public final int fontSizeQueueBtn; // SongQueueCard action buttons
  public final int fontSizeQueueCancelBtn; // SongQueueCard cancel button
  public final int fontSizeTimeoutLabel = 13; // Countdown "Closes in Xs" label

  // Keyboard
  public final int fontSizeKeyLabel; // KeyboardPanel key labels

  // Admin
  public final int fontSizeAdminAlbum = 12; // AdminPanel album list cell
  public final int fontSizeAdminArtist = 12; // AdminPanel album list sub-label
  public final int fontSizeAdminSideBtn1 = 13; // AdminPanel side button line 1 (symbol)
  public final int fontSizeAdminSideBtn2 = 10; // AdminPanel side button line 2 (text)
  public final int fontSizeCreditTitle = 18; // JukeANatorFrame credits title
  public final int fontSizeCreditDesc = 15; // JukeANatorFrame credits description
  public final int fontSizeCreditDescCard = 11; // JukeANatorFrame CASH/CARD lines when credit card
                                                 // processing is enabled -- smaller so both lines
                                                 // fit without clipping
  public final int fontSizeCreditDisclaimer = 10; // JukeANatorFrame credits panel disclaimer line

  // Login
  public final int fontSizeLoginTitle = 26; // LoginToAdminPanelCard title
  public final int fontSizeLoginCaption = 16; // LoginToAdminPanelCard field captions
  public final int fontSizeLoginField = 22; // LoginToAdminPanelCard field text
  public final int fontSizeLoginBtn = 18; // LoginToAdminPanelCard buttons

  // Genre
  public final int fontSizeGenreTileLabel; // GenrePanel tile text label
}
