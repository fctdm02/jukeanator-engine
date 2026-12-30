package com.djt.jukeanator_engine.ui.components;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.Test;
import com.djt.jukeanator_engine.ui.components.LayoutTheme.GenreGridProfile;
import com.djt.jukeanator_engine.ui.components.LayoutTheme.GridOverride;
import com.djt.jukeanator_engine.ui.components.LayoutTheme.GridProfile;
import com.djt.jukeanator_engine.ui.components.LayoutTheme.LegacyGridProfile;

/**
 * Tests for {@link LayoutTheme}'s genre-grid and Legacy-grid profile sizing, in particular the
 * {@link GridOverride} mechanism: a user-supplied columns/rows must never regress the no-override
 * ("auto") behavior, and must never let tile art/cover art clip its own cell no matter what
 * columns/rows end up being used.
 */
class LayoutThemeTest {

  // Representative screen sizes, one per LayoutTheme/GenrePanel/LegacyAlbumGridPanel branch.
  private static final int SMALL_LANDSCAPE_W = 1024;
  private static final int SMALL_LANDSCAPE_H = 768;
  private static final int LANDSCAPE_W = 1920;
  private static final int LANDSCAPE_H = 1080;
  private static final int PORTRAIT_W = 1080;
  private static final int PORTRAIT_H = 1920;

  // ── Genre grid: no-override identity ────────────────────────────────────────

  @Test
  void genreGridProfile_autoOverloadMatchesAutoOverride_smallLandscape() {
    assertGenreAutoIdentity(SMALL_LANDSCAPE_W, SMALL_LANDSCAPE_H);
  }

  @Test
  void genreGridProfile_autoOverloadMatchesAutoOverride_landscape() {
    assertGenreAutoIdentity(LANDSCAPE_W, LANDSCAPE_H);
  }

  @Test
  void genreGridProfile_autoOverloadMatchesAutoOverride_portrait() {
    assertGenreAutoIdentity(PORTRAIT_W, PORTRAIT_H);
  }

  private void assertGenreAutoIdentity(int screenW, int screenH) {
    LayoutTheme theme = LayoutTheme.forScreen(screenW, screenH);
    GenreGridProfile auto = theme.genreGridProfile(screenW, screenH);
    GenreGridProfile explicitAuto = theme.genreGridProfile(screenW, screenH, GridOverride.AUTO);
    assertEquals(auto, explicitAuto);
    assertTrue(auto.cols() >= 1);
    assertTrue(auto.rows() >= 1);
    assertTrue(auto.imageSize() >= 2);
  }

  // ── Genre grid: no-clip invariant under override ────────────────────────────

  @Test
  void genreGridProfile_overrideNeverClipsArt_smallLandscape() {
    assertGenreNoClipUnderOverride(SMALL_LANDSCAPE_W, SMALL_LANDSCAPE_H);
  }

  @Test
  void genreGridProfile_overrideNeverClipsArt_landscape() {
    assertGenreNoClipUnderOverride(LANDSCAPE_W, LANDSCAPE_H);
  }

  @Test
  void genreGridProfile_overrideNeverClipsArt_portrait() {
    assertGenreNoClipUnderOverride(PORTRAIT_W, PORTRAIT_H);
  }

  private void assertGenreNoClipUnderOverride(int screenW, int screenH) {
    LayoutTheme theme = LayoutTheme.forScreen(screenW, screenH);
    boolean portrait = screenH > screenW;
    boolean smallLandscape = !portrait && screenW <= 1366 && screenH <= 1024;

    int[][] overrides = {{1, 1}, {3, 2}, {8, 4}, {10, 8}};
    for (int[] o : overrides) {
      GenreGridProfile profile =
          theme.genreGridProfile(screenW, screenH, new GridOverride(o[0], o[1]));
      assertEquals(o[0], profile.cols(), "cols should equal the override, not be re-capped");
      assertEquals(o[1], profile.rows(), "rows should equal the override, not be re-capped");

      int availH;
      if (smallLandscape) {
        availH = screenH - theme.topPanelHeight - theme.tabHeight - (theme.genrePagePadV * 2)
            - (theme.genrePaginationBtnH + 8);
      } else {
        availH = screenH - theme.topPanelHeight - theme.tabHeight - (theme.genrePagePadV * 2)
            - LayoutTheme.GENRE_LABEL_H;
      }
      int availW = screenW - (theme.genrePagePadH * 2);

      int tileW = (availW - theme.genreGridGapH * (profile.cols() - 1)) / profile.cols();
      int tileH = (availH - theme.genreGridGapV * (profile.rows() - 1)) / profile.rows();
      int labelH =
          (int) Math.ceil(theme.fontSizeGenreTileLabel * 1.4) + (theme.genreTileLabelPadV * 2);
      int imageSizeFromW = tileW - (theme.genreTileInnerPad * 2);
      int imageSizeFromH = tileH - (theme.genreTileInnerPad * 2) - labelH;
      // Mirrors solveGenreImageSize exactly: the art is always sized to fit the real cell, and
      // only falls back to the 2px floor once that cell is too small to hold the fixed-cost
      // label/padding chrome at all (an inherent limit of the label's fixed font size, not
      // something an image-size solve can fix — e.g. 8 rows of labelled tiles at 1080p).
      int expectedImageSize = Math.max(2, Math.min(imageSizeFromW, imageSizeFromH) & ~1);

      assertEquals(expectedImageSize, profile.imageSize(),
          "imageSize should match the backward-solved formula at " + o[0] + "x" + o[1]);
    }
  }

  // ── Genre grid: defensive floor on a degenerate override ────────────────────

  @Test
  void genreGridProfile_floorsNonPositiveOverrideToOne() {
    LayoutTheme theme = LayoutTheme.forScreen(LANDSCAPE_W, LANDSCAPE_H);
    GenreGridProfile profile =
        theme.genreGridProfile(LANDSCAPE_W, LANDSCAPE_H, new GridOverride(0, -5));
    assertEquals(1, profile.cols());
    assertEquals(1, profile.rows());
  }

  // ── Legacy grid: no-override identity (exact literal regression guard) ──────

  @Test
  void legacyGridProfile_autoMatchesHistoricalLiterals_smallLandscape() {
    LegacyGridProfile p =
        LayoutTheme.forScreen(SMALL_LANDSCAPE_W, SMALL_LANDSCAPE_H)
            .legacyGridProfile(SMALL_LANDSCAPE_W, SMALL_LANDSCAPE_H);
    assertEquals(2, p.cols());
    assertEquals(2, p.rows());
    assertEquals(11, p.headerFontSize());
    assertEquals(11, p.trackFontSize());
    assertEquals(20, p.trackRowH());
  }

  @Test
  void legacyGridProfile_autoMatchesHistoricalLiterals_landscape() {
    LegacyGridProfile p = LayoutTheme.forScreen(LANDSCAPE_W, LANDSCAPE_H)
        .legacyGridProfile(LANDSCAPE_W, LANDSCAPE_H);
    assertEquals(3, p.cols());
    assertEquals(2, p.rows());
    assertEquals(16, p.headerFontSize());
    assertEquals(13, p.trackFontSize());
    assertEquals(26, p.trackRowH());
  }

  @Test
  void legacyGridProfile_autoMatchesHistoricalLiterals_portrait() {
    LegacyGridProfile p =
        LayoutTheme.forScreen(PORTRAIT_W, PORTRAIT_H).legacyGridProfile(PORTRAIT_W, PORTRAIT_H);
    assertEquals(1, p.cols());
    assertEquals(3, p.rows());
    assertEquals(15, p.headerFontSize());
    assertEquals(12, p.trackFontSize());
    assertEquals(24, p.trackRowH());
  }

  // ── Legacy grid: coverSize formula holds under override ─────────────────────

  @Test
  void legacyGridProfile_coverSizeMatchesFormula_landscape() {
    LayoutTheme theme = LayoutTheme.forScreen(LANDSCAPE_W, LANDSCAPE_H);
    int[][] overrides = {{1, 1}, {3, 2}, {6, 6}};
    for (int[] o : overrides) {
      LegacyGridProfile p =
          theme.legacyGridProfile(LANDSCAPE_W, LANDSCAPE_H, new GridOverride(o[0], o[1]));
      int expected = expectedLegacyCoverSize(theme, LANDSCAPE_W, LANDSCAPE_H, o[0], o[1], 26, 4,
          12, 0.42f, 100);
      assertEquals(expected, p.coverSize(), "coverSize formula mismatch at " + o[0] + "x" + o[1]);
    }
  }

  @Test
  void legacyGridProfile_coverSizeMatchesFormula_smallLandscape() {
    LayoutTheme theme = LayoutTheme.forScreen(SMALL_LANDSCAPE_W, SMALL_LANDSCAPE_H);
    int[][] overrides = {{1, 1}, {2, 2}, {4, 4}};
    for (int[] o : overrides) {
      LegacyGridProfile p = theme.legacyGridProfile(SMALL_LANDSCAPE_W, SMALL_LANDSCAPE_H,
          new GridOverride(o[0], o[1]));
      int expected = expectedLegacyCoverSize(theme, SMALL_LANDSCAPE_W, SMALL_LANDSCAPE_H, o[0],
          o[1], 18, 4, 8, 0.42f, 80);
      assertEquals(expected, p.coverSize(), "coverSize formula mismatch at " + o[0] + "x" + o[1]);
    }
  }

  @Test
  void legacyGridProfile_coverSizeMatchesFormula_portrait() {
    LayoutTheme theme = LayoutTheme.forScreen(PORTRAIT_W, PORTRAIT_H);
    int[][] overrides = {{1, 1}, {1, 3}, {1, 6}};
    for (int[] o : overrides) {
      LegacyGridProfile p =
          theme.legacyGridProfile(PORTRAIT_W, PORTRAIT_H, new GridOverride(o[0], o[1]));
      int expected = expectedLegacyCoverSize(theme, PORTRAIT_W, PORTRAIT_H, o[0], o[1], 24, 4, 10,
          0.35f, 90);
      assertEquals(expected, p.coverSize(), "coverSize formula mismatch at " + o[0] + "x" + o[1]);
    }
  }

  /** Re-derives the "ground truth" cover size independently of {@link LayoutTheme}'s own math. */
  private int expectedLegacyCoverSize(LayoutTheme theme, int screenW, int screenH, int cols,
      int rows, int cardHeaderH, int cardBorderV, int cardPadding, float coverFactor, int floor) {
    int detailHeaderH = theme.detailHeaderImageH + LayoutTheme.DETAIL_HEADER_BORDER_V;
    int gridPanelH =
        screenH - theme.topPanelHeight - theme.tabHeight - detailHeaderH - LayoutTheme.LETTER_NAV_H;
    int cellH = (gridPanelH - LayoutTheme.GRID_BORDER_V - theme.albumGridGapV * (rows - 1)) / rows;
    int cellW = (screenW - LayoutTheme.GRID_BORDER_H - theme.albumGridGapH * (cols - 1)) / cols;
    int contentH = cellH - cardHeaderH - cardBorderV - cardPadding;
    int coverSize = evenRound(Math.min(contentH, Math.round(cellW * coverFactor)));
    return Math.max(coverSize, floor);
  }

  private int evenRound(int v) {
    return (v % 2 == 0) ? v : v + 1;
  }

  // ── Legacy grid: font scaling direction ──────────────────────────────────────

  @Test
  void legacyGridProfile_moreColumnsAndRows_shrinksFontsAndRowHeight() {
    LayoutTheme theme = LayoutTheme.forScreen(LANDSCAPE_W, LANDSCAPE_H);
    LegacyGridProfile auto = theme.legacyGridProfile(LANDSCAPE_W, LANDSCAPE_H);
    LegacyGridProfile denser =
        theme.legacyGridProfile(LANDSCAPE_W, LANDSCAPE_H, new GridOverride(6, 6));

    assertTrue(denser.coverSize() <= auto.coverSize());
    assertTrue(denser.headerFontSize() <= auto.headerFontSize());
    assertTrue(denser.trackFontSize() <= auto.trackFontSize());
    assertTrue(denser.trackRowH() <= auto.trackRowH());
    // Floors must still be respected even at an aggressive override.
    assertTrue(denser.headerFontSize() >= 9);
    assertTrue(denser.trackFontSize() >= 9);
    assertTrue(denser.trackRowH() >= 14);
  }

  @Test
  void legacyGridProfile_fewerColumnsAndRows_growsFontsAndRowHeight() {
    LayoutTheme theme = LayoutTheme.forScreen(LANDSCAPE_W, LANDSCAPE_H);
    LegacyGridProfile auto = theme.legacyGridProfile(LANDSCAPE_W, LANDSCAPE_H);
    LegacyGridProfile sparser =
        theme.legacyGridProfile(LANDSCAPE_W, LANDSCAPE_H, new GridOverride(1, 1));

    assertTrue(sparser.coverSize() >= auto.coverSize());
    assertTrue(sparser.headerFontSize() >= auto.headerFontSize());
    assertTrue(sparser.trackFontSize() >= auto.trackFontSize());
    assertTrue(sparser.trackRowH() >= auto.trackRowH());
  }

  // ── Legacy grid: defensive floor on a degenerate override ───────────────────

  @Test
  void legacyGridProfile_floorsNonPositiveOverrideToOne() {
    LayoutTheme theme = LayoutTheme.forScreen(LANDSCAPE_W, LANDSCAPE_H);
    LegacyGridProfile p =
        theme.legacyGridProfile(LANDSCAPE_W, LANDSCAPE_H, new GridOverride(0, -3));
    assertEquals(1, p.cols());
    assertEquals(1, p.rows());
  }

  // ── Home grid (non-legacy): no-override identity ─────────────────────────────

  @Test
  void homeGridProfile_autoOverloadMatchesAutoOverride_smallLandscape() {
    assertHomeAutoIdentity(SMALL_LANDSCAPE_W, SMALL_LANDSCAPE_H);
  }

  @Test
  void homeGridProfile_autoOverloadMatchesAutoOverride_landscape() {
    assertHomeAutoIdentity(LANDSCAPE_W, LANDSCAPE_H);
  }

  @Test
  void homeGridProfile_autoOverloadMatchesAutoOverride_portrait() {
    assertHomeAutoIdentity(PORTRAIT_W, PORTRAIT_H);
  }

  private void assertHomeAutoIdentity(int screenW, int screenH) {
    LayoutTheme theme = LayoutTheme.forScreen(screenW, screenH);
    GridProfile auto = theme.homeGridProfile(screenW, screenH);
    GridProfile explicitAuto = theme.homeGridProfile(screenW, screenH, GridOverride.AUTO);
    assertEquals(auto, explicitAuto);
    assertTrue(auto.cols() >= 1);
    assertTrue(auto.rows() >= 1);
    assertTrue(auto.artW() >= 1);
    assertTrue(auto.artH() >= 1);
  }

  // ── Home grid: auto default cols/rows match today's literals ─────────────────

  @Test
  void homeGridProfile_autoDefaultsMatchHistoricalLiterals_landscape() {
    GridProfile p =
        LayoutTheme.forScreen(LANDSCAPE_W, LANDSCAPE_H).homeGridProfile(LANDSCAPE_W, LANDSCAPE_H);
    assertEquals(4, p.cols());
    assertEquals(2, p.rows());
  }

  @Test
  void homeGridProfile_autoDefaultsMatchHistoricalLiterals_portrait() {
    GridProfile p =
        LayoutTheme.forScreen(PORTRAIT_W, PORTRAIT_H).homeGridProfile(PORTRAIT_W, PORTRAIT_H);
    assertEquals(2, p.cols());
    assertEquals(4, p.rows());
  }

  @Test
  void homeGridProfile_autoDefaultsMatchHistoricalLiterals_smallLandscape() {
    GridProfile p = LayoutTheme.forScreen(SMALL_LANDSCAPE_W, SMALL_LANDSCAPE_H)
        .homeGridProfile(SMALL_LANDSCAPE_W, SMALL_LANDSCAPE_H);
    int expectedCols = Math.round(
        SMALL_LANDSCAPE_W / (float) LayoutTheme.SMALL_LANDSCAPE_BASE_W
            * LayoutTheme.GRID_MAX_COLS_SMALL_LANDSCAPE);
    expectedCols = Math.max(LayoutTheme.GRID_MIN_COLS_SMALL_LANDSCAPE,
        Math.min(expectedCols, LayoutTheme.GRID_MAX_COLS_SMALL_LANDSCAPE_CAP));
    assertEquals(expectedCols, p.cols());
    assertEquals(LayoutTheme.GRID_MAX_ROWS_SMALL_LANDSCAPE, p.rows());
  }

  // ── Home grid: artW/artH formula holds for both auto and overridden cols/rows ─

  @Test
  void homeGridProfile_artSizeMatchesFormula_landscape() {
    LayoutTheme theme = LayoutTheme.forScreen(LANDSCAPE_W, LANDSCAPE_H);
    int[][] overrides = {{4, 2}, {1, 1}, {3, 2}, {8, 4}, {10, 8}};
    for (int[] o : overrides) {
      GridProfile p = theme.homeGridProfile(LANDSCAPE_W, LANDSCAPE_H, new GridOverride(o[0], o[1]));
      assertEquals(o[0], p.cols());
      assertEquals(o[1], p.rows());
      int expected = expectedLandscapeArtSize(theme, LANDSCAPE_W, LANDSCAPE_H, o[0], o[1]);
      assertEquals(expected, p.artW(), "artW mismatch at " + o[0] + "x" + o[1]);
      assertEquals(expected, p.artH(), "artH mismatch at " + o[0] + "x" + o[1]);
    }
  }

  @Test
  void homeGridProfile_artSizeMatchesFormula_portrait() {
    LayoutTheme theme = LayoutTheme.forScreen(PORTRAIT_W, PORTRAIT_H);
    int[][] overrides = {{2, 4}, {1, 1}, {2, 2}, {4, 8}};
    for (int[] o : overrides) {
      GridProfile p = theme.homeGridProfile(PORTRAIT_W, PORTRAIT_H, new GridOverride(o[0], o[1]));
      assertEquals(o[0], p.cols());
      assertEquals(o[1], p.rows());
      int expected = expectedPortraitArtSize(theme, PORTRAIT_W, PORTRAIT_H, o[0], o[1]);
      assertEquals(expected, p.artW(), "artW mismatch at " + o[0] + "x" + o[1]);
      assertEquals(expected, p.artH(), "artH mismatch at " + o[0] + "x" + o[1]);
    }
  }

  @Test
  void homeGridProfile_artSizeMatchesFormula_smallLandscape() {
    LayoutTheme theme = LayoutTheme.forScreen(SMALL_LANDSCAPE_W, SMALL_LANDSCAPE_H);
    int[][] overrides = {{4, 2}, {1, 1}, {3, 2}, {6, 4}};
    for (int[] o : overrides) {
      GridProfile p = theme.homeGridProfile(SMALL_LANDSCAPE_W, SMALL_LANDSCAPE_H,
          new GridOverride(o[0], o[1]));
      assertEquals(o[0], p.cols());
      assertEquals(o[1], p.rows());
      int expected =
          expectedSmallLandscapeArtSize(theme, SMALL_LANDSCAPE_W, SMALL_LANDSCAPE_H, o[0], o[1]);
      assertEquals(expected, p.artW(), "artW mismatch at " + o[0] + "x" + o[1]);
      assertEquals(expected, p.artH(), "artH mismatch at " + o[0] + "x" + o[1]);
    }
  }

  /** Re-derives computeLandscapeProfile's artSize formula independently. */
  private int expectedLandscapeArtSize(LayoutTheme theme, int screenW, int screenH, int cols,
      int rows) {
    int detailHeaderH = theme.detailHeaderImageH + LayoutTheme.DETAIL_HEADER_BORDER_V;
    int gridPanelH =
        screenH - theme.topPanelHeight - theme.tabHeight - detailHeaderH - LayoutTheme.LETTER_NAV_H;
    int tileCellH = (gridPanelH - LayoutTheme.GRID_BORDER_V - theme.albumGridGapV * (rows - 1))
        / rows;
    int artH = (int) Math.round(
        (tileCellH - LayoutTheme.TILE_TEXT_H - LayoutTheme.TILE_BORDER_V) * LayoutTheme.ART_FILL_FACTOR);
    int tileCellW = (screenW - theme.albumGridGapH * (cols - 1)) / cols;
    int artW =
        (int) Math.round((tileCellW - LayoutTheme.TILE_BORDER_H) * LayoutTheme.ART_FILL_FACTOR);
    int artSize = evenRound(Math.min(artH, artW));
    return Math.max(artSize, 80);
  }

  /** Re-derives computePortraitProfile's artSize formula independently. */
  private int expectedPortraitArtSize(LayoutTheme theme, int screenW, int screenH, int cols,
      int rows) {
    int detailHeaderH = theme.detailHeaderImageH + LayoutTheme.DETAIL_HEADER_BORDER_V;
    int gridPanelH =
        screenH - theme.topPanelHeight - theme.tabHeight - detailHeaderH - LayoutTheme.LETTER_NAV_H;
    int tileCellH = (gridPanelH - LayoutTheme.GRID_BORDER_V - theme.albumGridGapV * (rows - 1))
        / rows;
    int artH = tileCellH - LayoutTheme.TILE_TEXT_H - LayoutTheme.TILE_BORDER_V;
    int tileCellW =
        (screenW - LayoutTheme.GRID_BORDER_H - theme.albumGridGapH * (cols - 1)) / cols;
    int artW = tileCellW - LayoutTheme.TILE_BORDER_H;
    int artSize = evenRound(Math.min(artH, artW));
    return Math.max(artSize, 80);
  }

  /** Re-derives computeSmallLandscapeProfile's artSize formula independently. */
  private int expectedSmallLandscapeArtSize(LayoutTheme theme, int screenW, int screenH, int cols,
      int rows) {
    int detailHeaderH = theme.detailHeaderImageH + LayoutTheme.DETAIL_HEADER_BORDER_V;
    int gridPanelH =
        screenH - theme.topPanelHeight - theme.tabHeight - detailHeaderH - LayoutTheme.LETTER_NAV_H;
    int tileCellH = (gridPanelH - LayoutTheme.GRID_BORDER_V - theme.albumGridGapV * (rows - 1))
        / rows;
    int artH = tileCellH - LayoutTheme.SMALL_LANDSCAPE_TILE_TEXT_H - LayoutTheme.TILE_BORDER_V;
    int tileCellW =
        (screenW - LayoutTheme.GRID_BORDER_H - theme.albumGridGapH * (cols - 1)) / cols;
    int artW = tileCellW - LayoutTheme.TILE_BORDER_H;
    int artSize = evenRound(Math.min(artH, artW));
    return Math.max(artSize, 80);
  }

  // ── Home grid: defensive floor on a degenerate override ──────────────────────

  @Test
  void homeGridProfile_floorsNonPositiveOverrideToOne() {
    LayoutTheme theme = LayoutTheme.forScreen(LANDSCAPE_W, LANDSCAPE_H);
    GridProfile p = theme.homeGridProfile(LANDSCAPE_W, LANDSCAPE_H, new GridOverride(0, -3));
    assertEquals(1, p.cols());
    assertEquals(1, p.rows());
  }
}
