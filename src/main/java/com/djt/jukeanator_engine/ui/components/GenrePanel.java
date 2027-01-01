package com.djt.jukeanator_engine.ui.components;

import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Frame;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridLayout;
import java.awt.Image;
import java.awt.RenderingHints;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.swing.DefaultListModel;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.border.EmptyBorder;
import com.djt.jukeanator_engine.domain.songlibrary.dto.AlbumDto;
import com.djt.jukeanator_engine.domain.songlibrary.dto.ArtistDto;
import com.djt.jukeanator_engine.domain.songlibrary.dto.GenreDto;
import com.djt.jukeanator_engine.domain.songlibrary.dto.SearchResultDto;
import com.djt.jukeanator_engine.domain.songlibrary.service.SongLibraryService;
import com.djt.jukeanator_engine.domain.songqueue.service.SongQueueService;
import com.djt.jukeanator_engine.domain.useractivity.model.UserActivityType;
import com.djt.jukeanator_engine.domain.useractivity.service.UserActivityService;
import com.djt.jukeanator_engine.ui.model.CreditManager;

public class GenrePanel extends JPanel implements TabNavigator {

  private static final long serialVersionUID = 1L;

  // ── Card names ────────────────────────────────────────────────────────────
  public static final String CARD_GENRES = "GENRES";
  public static final String CARD_ALBUMS = "ALBUMS";
  public static final String CARD_ARTIST = "ARTIST";
  public static final String CARD_DETAIL = "DETAIL";

  // ── Layout ────────────────────────────────────────────────────────────────
  private final CardLayout cardLayout = new CardLayout();
  private final JPanel rootPanel = new JPanel(cardLayout);
  private final JPanel genresGridPanel; // initialised from genreProfile in constructor
  private final JPanel genreAlbumsSlot = new JPanel(new BorderLayout());

  // ── Pagination ────────────────────────────────────────────────────────────
  private final JPanel genresPaginationPanel = new JPanel(new BorderLayout(8, 0));
  private int currentPage = 0;

  // ── Genre data ────────────────────────────────────────────────────────────
  private List<GenreDto> genres = new ArrayList<>();
  private final DefaultListModel<GenreDto> genresListModel = new DefaultListModel<>();
  private final Map<String, ImageIcon> genreIconCache = new HashMap<>();

  // ── Active detail card ────────────────────────────────────────────────────
  private AlbumDetailCard currentDetailCard;

  // ── Tracks which card to return to when the detail card's BACK button is
  // pressed — CARD_ALBUMS if the album was opened from the genre album list,
  // CARD_ARTIST if it was opened from the artist detail panel. ────────────────
  private String detailReturnCard = CARD_GENRES;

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

  // ── Resolution-aware grid profile for the album sub-grid (artist detail) ──
  private final LayoutTheme.GridProfile albumGridProfile;

  // ── Resolution-aware genre-tile grid profile ───────────────────────────────
  private final LayoutTheme.GenreGridProfile genreProfile;

  // ─────────────────────────────────────────────────────────────────────────
  // CONSTRUCTOR
  //
  // The four raw grid parameters (gridCols, gridRows, artW, artH) that were
  // previously passed in from JukeANatorFrame have been replaced by two
  // pre-computed profile objects so that all pixel arithmetic stays inside
  // LayoutTheme rather than leaking into the frame.
  // ─────────────────────────────────────────────────────────────────────────
  public GenrePanel(char incrementCreditsKey, CreditManager creditManager,
      SongLibraryService songLibraryService, SongQueueService songQueueService,
      UserActivityService userActivityService, ImageLoader imageLoader,
      int priorityCostMultiplier, int popularityT1, int popularityT2, int popularityT3,
      LayoutTheme.GridProfile albumGridProfile, LayoutTheme.GenreGridProfile genreProfile) {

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
    this.albumGridProfile = albumGridProfile;
    this.genreProfile = genreProfile;

    // Build the genre tile grid with the profile-derived dimensions.
    // Previously: new JPanel(new GridLayout(2, 6, 20, 20)) — hard-coded 2 rows, 6 cols.
    // Now: rows and cols come from LayoutTheme.genreGridProfile(), gaps from LayoutTheme fields.
    genresGridPanel = new JPanel(new GridLayout(genreProfile.rows(), genreProfile.cols(),
        LayoutTheme.get().genreGridGapH, LayoutTheme.get().genreGridGapV));

    setLayout(new BorderLayout());
    setOpaque(false);

    genresGridPanel.setOpaque(false);
    genreAlbumsSlot.setOpaque(false);

    rootPanel.setOpaque(false);
    add(rootPanel, BorderLayout.CENTER);

    JPanel genresCard = buildGenreGridCard();
    genresCard.setName(CARD_GENRES);
    rootPanel.add(genresCard, CARD_GENRES);

    genreAlbumsSlot.setName(CARD_ALBUMS);
    rootPanel.add(genreAlbumsSlot, CARD_ALBUMS);

    JPanel artistPlaceholder = placeholder();
    artistPlaceholder.setName(CARD_ARTIST);
    rootPanel.add(artistPlaceholder, CARD_ARTIST);

    JPanel detailPlaceholder = placeholder();
    detailPlaceholder.setName(CARD_DETAIL);
    rootPanel.add(detailPlaceholder, CARD_DETAIL);

    cardLayout.show(rootPanel, CARD_GENRES);

    refreshGenresUI();
  }

  public void setGenres(List<GenreDto> genres) {

    if (!genres.equals(this.genres)) {

      this.genres = genres;
      genresListModel.clear();
      if (genres != null)
        genres.forEach(genresListModel::addElement);

      int tilesPerPage = genreProfile.tilesPerPage();
      int maxPage =
          Math.max(0, (int) Math.ceil(genresListModel.size() / (double) tilesPerPage) - 1);
      if (currentPage > maxPage)
        currentPage = maxPage;

      refreshGenresUI();
    }
  }

  @Override
  public void pushAlbumDetail(AlbumDto album) {
    Frame owner = (Frame) SwingUtilities.getWindowAncestor(this);
    AlbumDto full = fetchFull(album);

    userActivityService.recordSwingActivity(songLibraryService.getOwnLocationId(),
        UserActivityType.ALBUM_VIEWED,
        Map.of("tab", "GENRES", "albumId", full.albumId(), "albumName", full.albumName()));

    // Remember which card was visible before navigating to the detail card so
    // the BACK button can return the user to the correct screen (the genre
    // album list or the artist detail panel).
    detailReturnCard = currentVisibleCard();

    // visibleSongIds comes from the clicked album (not the refetched one): another artist's album
    // (e.g. a compilation) opened from an artist's detail panel lists just that artist's tracks.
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
   * Resets the Genres tab to the top-level genre grid. Called after 10 minutes of inactivity, as
   * part of resetting every tab to its default state.
   */
  public void resetToDefaultView() {
    currentDetailCard = null;
    detailReturnCard = CARD_GENRES;
    currentPage = 0;
    refreshGenresUI();
    cardLayout.show(rootPanel, CARD_GENRES);
  }

  private JPanel buildGenreGridCard() {

    JPanel pageWrapper = new JPanel(new BorderLayout());
    pageWrapper.setOpaque(false);
    // Previously: new EmptyBorder(30, 60, 20, 60) — hard-coded pixels.
    // Now sourced from LayoutTheme so portrait / small-screen themes can override them.
    pageWrapper.setBorder(new EmptyBorder(LayoutTheme.get().genrePagePadV,
        LayoutTheme.get().genrePagePadH, LayoutTheme.get().genrePagePadV / 2, // tighter bottom
                                                                              // matches original
                                                                              // 20px vs 30px ratio
        LayoutTheme.get().genrePagePadH));
    pageWrapper.add(genresGridPanel, BorderLayout.CENTER);

    genresPaginationPanel.setBorder(new EmptyBorder(4, 0, 4, 0)); // edge-to-edge: was (4, 16, 4, 16)
    genresPaginationPanel.setOpaque(false);

    JPanel card = new JPanel(new BorderLayout());
    card.setOpaque(false);
    card.add(pageWrapper, BorderLayout.CENTER);
    card.add(genresPaginationPanel, BorderLayout.SOUTH);
    return card;
  }

  private void refreshGenresUI() {
    rebuildPagination();
    refreshGenresPage();
  }

  private void refreshGenresPage() {

    genresGridPanel.removeAll();

    int tilesPerPage = genreProfile.tilesPerPage();
    int start = currentPage * tilesPerPage;
    int end = Math.min(start + tilesPerPage, genresListModel.size());

    for (int i = start; i < end; i++) {
      genresGridPanel.add(buildGenreTile(genresListModel.get(i)));
    }

    // Fill remaining slots with invisible placeholders to keep the grid uniform
    for (int i = end; i < start + tilesPerPage; i++) {
      JPanel emptyPlaceholder = new JPanel();
      emptyPlaceholder.setOpaque(false);
      genresGridPanel.add(emptyPlaceholder);
    }

    genresGridPanel.revalidate();
    genresGridPanel.repaint();
  }

  private void rebuildPagination() {

    genresPaginationPanel.removeAll();

    int tilesPerPage = genreProfile.tilesPerPage();
    int totalPages = Math.max(1, (int) Math.ceil(genresListModel.size() / (double) tilesPerPage));

    JButton prevBtn = ButtonFactory.createNavigationButton("❮");
    prevBtn.setName(UiComponentNames.GENRE_PREV_BUTTON);
    prevBtn.addActionListener(e -> {
      if (currentPage > 0) {
        trackGenreTilePageNavigation("prev");
        currentPage--;
        refreshGenresUI();
      }
    });
    prevBtn.setVisible(currentPage > 0);

    JButton nextBtn = ButtonFactory.createNavigationButton("❯");
    nextBtn.setName(UiComponentNames.GENRE_NEXT_BUTTON);
    nextBtn.addActionListener(e -> {
      if (currentPage < totalPages - 1) {
        trackGenreTilePageNavigation("next");
        currentPage++;
        refreshGenresUI();
      }
    });
    nextBtn.setVisible(currentPage < totalPages - 1);

    JLabel pageLabel = new JLabel((currentPage + 1) + " / " + totalPages, SwingConstants.CENTER);
    pageLabel.setForeground(ColorTheme.get().textSecondary);
    pageLabel.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, LayoutTheme.get().fontSizePageLabel));

    // Use a wrapper with a phantom button on each side so the label stays
    // centred even when only one navigation button is visible.
    int btnW = LayoutTheme.get().genrePaginationBtnW;
    int btnH = LayoutTheme.get().genrePaginationBtnH;

    JPanel prevWrapper = new JPanel(new BorderLayout());
    prevWrapper.setOpaque(false);
    prevWrapper.setPreferredSize(new Dimension(btnW, btnH));
    prevWrapper.add(prevBtn, BorderLayout.CENTER);

    JPanel nextWrapper = new JPanel(new BorderLayout());
    nextWrapper.setOpaque(false);
    nextWrapper.setPreferredSize(new Dimension(btnW, btnH));
    nextWrapper.add(nextBtn, BorderLayout.CENTER);

    genresPaginationPanel.add(prevWrapper, BorderLayout.WEST);
    genresPaginationPanel.add(pageLabel, BorderLayout.CENTER);
    genresPaginationPanel.add(nextWrapper, BorderLayout.EAST);

    // Only show nav bar when there is more than one page
    genresPaginationPanel.setVisible(totalPages > 1);

    genresPaginationPanel.revalidate();
    genresPaginationPanel.repaint();
  }

  private void trackGenreTilePageNavigation(String direction) {
    userActivityService.recordSwingActivity(songLibraryService.getOwnLocationId(),
        UserActivityType.PAGE_NAVIGATION,
        Map.of("tab", "GENRES", "category", "GENRE_TILES", "direction", direction));
  }

  // ── FIXED ENHANCEMENT: CHROME GLASS POP-OUT DESIGN ────────────────────────
  private JPanel buildGenreTile(GenreDto genre) {
    // Structural layout wrapper featuring internal interaction tracking state variables
    JPanel panel = new JPanel(new BorderLayout()) {
      private static final long serialVersionUID = 1L;
      private boolean isHovered = false;

      {
        addMouseListener(new java.awt.event.MouseAdapter() {
          @Override
          public void mouseEntered(java.awt.event.MouseEvent e) {
            isHovered = true;
            repaint();
          }

          @Override
          public void mouseExited(java.awt.event.MouseEvent e) {
            isHovered = false;
            repaint();
          }

          @Override
          public void mouseReleased(java.awt.event.MouseEvent e) {
            if (TouchInput.isTap(e))
              showGenreAlbums(genre);
          }
        });
      }

      @Override
      protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

        int w = getWidth();
        int h = getHeight();

        if (isHovered) {
          g2.setColor(ColorTheme.get().bgFrostedGlassHover);
        } else {
          g2.setColor(ColorTheme.get().bgFrostedGlassRest);
        }
        g2.fillRoundRect(0, 0, w, h, 16, 16);

        if (isHovered) {
          g2.setColor(ColorTheme.get().accentBlue);
          g2.setStroke(new java.awt.BasicStroke(2.0f));
          g2.drawRoundRect(1, 1, w - 2, h - 2, 16, 16);
        } else {
          g2.setColor(ColorTheme.get().bgFrostedGlassRing);
          g2.setStroke(new java.awt.BasicStroke(1.0f));
          g2.drawRoundRect(0, 0, w - 1, h - 1, 16, 16);
        }

        g2.dispose();
        super.paintComponent(g);
      }
    };

    panel.setName(UiComponentNames.GENRE_TILE);
    panel.setOpaque(false);
    // Previously: new EmptyBorder(16, 16, 16, 16) — hard-coded.
    // Now sourced from LayoutTheme so all-sides padding scales with the theme.
    int tilePad = LayoutTheme.get().genreTileInnerPad;
    panel.setBorder(new EmptyBorder(tilePad, tilePad, tilePad, tilePad));
    panel.setCursor(KioskCursors.hand());

    JLabel imageLabel = new JLabel();
    imageLabel.setOpaque(false);
    imageLabel.setHorizontalAlignment(SwingConstants.CENTER);

    // Previously: imageLoader.loadImage(resource, 240, 240) — hard-coded 240px.
    // Now: genreProfile.imageSize() supplies the resolution-scaled pixel size.
    int imgSize = genreProfile.imageSize();
    String name = genre.genreName();
    try {
      ImageIcon cached = genreIconCache.get(name);
      if (cached != null) {
        imageLabel.setIcon(cached);
      } else {
        String resource = name + ".png";
        ImageIcon icon = imageLoader.loadImageFromDataDir(resource, imgSize, imgSize);
        if (icon == null && getClass().getResource(resource) != null) {
          icon = imageLoader.loadImage(resource, imgSize, imgSize);
        }
        if (icon != null) {
          Image transparentStrippedImage =
              ImageLoader.createTransparentImage(icon.getImage(), true, 245);
          icon = new ImageIcon(transparentStrippedImage);
          genreIconCache.put(name, icon);
          imageLabel.setIcon(icon);
        } else {
          imageLabel.setText(name);
        }
      }
    } catch (Exception e) {
      imageLabel.setText(name);
    }

    JLabel textLabel = new JLabel(name, SwingConstants.CENTER);
    textLabel.setForeground(ColorTheme.get().textPrimary);
    textLabel
        .setFont(new Font(Font.SANS_SERIF, Font.BOLD, LayoutTheme.get().fontSizeGenreTileLabel));
    int labelPadV = LayoutTheme.get().genreTileLabelPadV;
    textLabel.setBorder(new EmptyBorder(labelPadV, 0, labelPadV, 0));
    textLabel.setOpaque(false);

    panel.add(imageLabel, BorderLayout.CENTER);
    panel.add(textLabel, BorderLayout.SOUTH);

    return panel;
  }

  private void showGenreAlbums(GenreDto genre) {

    Map<String, Object> genreDetails = new java.util.HashMap<>();
    genreDetails.put("tab", "GENRES");
    if (genre.genreId() != null) {
      genreDetails.put("genreId", genre.genreId());
    }
    if (genre.genreName() != null) {
      genreDetails.put("genreName", genre.genreName());
    }
    userActivityService.recordSwingActivity(songLibraryService.getOwnLocationId(),
        UserActivityType.GENRE_VIEWED, genreDetails);

    SearchResultDto results;
    try {
      results = songLibraryService.getGenreMusicByPopularity(songLibraryService.getOwnLocationId(),
          genre.genreName());
    } catch (Exception e) {
      results = new SearchResultDto(List.of(), List.of(), List.of());
    }

    GenreDetailPanel detailPanel = new GenreDetailPanel(genre, results, imageLoader, popularityT1,
        popularityT2, popularityT3, "← Back", () -> cardLayout.show(rootPanel, CARD_GENRES),
        album -> pushAlbumDetail(album), artist -> pushArtistFromGenre(artist, genre), songLibraryService,
        userActivityService);

    genreAlbumsSlot.removeAll();
    genreAlbumsSlot.add(detailPanel, BorderLayout.CENTER);
    genreAlbumsSlot.revalidate();
    genreAlbumsSlot.repaint();

    detailReturnCard = CARD_ALBUMS;
    cardLayout.show(rootPanel, CARD_ALBUMS);
  }

  /**
   * Navigates to an artist detail view launched from within the genre detail page. Reuses the
   * CARD_ARTIST slot so the AlbumDetailCard's BACK button (via popToRoot → detailReturnCard) can
   * return here correctly.
   */
  private void pushArtistFromGenre(ArtistDto artist, GenreDto genre) {

    ArtistDto full = null;
    String artistName = artist.artistName();
    try {
      // By name finds the music artist, who may exist beside the video or karaoke artist. The
      // genre is passed through either way: a video/karaoke artist is one entity shared across
      // both those genres, so without it, opening one genre's artist would show the other's
      // albums and cover art too.
      Integer ownLocationId = songLibraryService.getOwnLocationId();
      full = genre.mediaType().hasPicture()
          ? songLibraryService.getArtistById(ownLocationId, artist.artistId(), genre.genreName())
          : songLibraryService.getArtistByName(ownLocationId, artistName, genre.genreName());
    } catch (Exception e) {
      e.printStackTrace();
      throw new IllegalStateException("Could not get artist: [" + artistName + "]", e);
    }

    Integer locationId = songLibraryService.getOwnLocationId();
    userActivityService.recordSwingActivity(locationId, UserActivityType.ARTIST_VIEWED,
        Map.of("tab", "GENRES", "artistName", artistName));

    // Pass the albumGridProfile directly — ArtistDetailPanel now accepts a GridProfile
    // instead of four raw ints, keeping the call-site clean.
    ArtistDetailPanel panel = new ArtistDetailPanel(full, imageLoader, albumGridProfile, "← Back",
        () -> cardLayout.show(rootPanel, CARD_ALBUMS), album -> pushAlbumDetail(album),
        userActivityService, locationId);

    replaceCard(CARD_ARTIST, panel);
    cardLayout.show(rootPanel, CARD_ARTIST);
  }

  /**
   * Returns the name of the card currently visible in {@code rootPanel}, falling back to
   * {@code CARD_GENRES} if none is marked visible (e.g. before the first layout pass).
   */
  private String currentVisibleCard() {
    for (java.awt.Component c : rootPanel.getComponents()) {
      if (c.isVisible()) {
        return c.getName();
      }
    }
    return CARD_GENRES;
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

  private JPanel placeholder() {
    JPanel p = new JPanel();
    p.setOpaque(false);
    return p;
  }
}
