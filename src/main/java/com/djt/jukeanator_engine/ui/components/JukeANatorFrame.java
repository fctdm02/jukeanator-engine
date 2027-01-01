package com.djt.jukeanator_engine.ui.components;

import java.awt.AWTEvent;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GraphicsDevice;
import java.awt.GraphicsEnvironment;
import java.awt.GridBagLayout;
import java.awt.Image;
import java.awt.LinearGradientPaint;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.event.ContainerEvent;
import java.awt.event.MouseEvent;
import java.awt.geom.Point2D;
import java.util.List;
import java.util.Map;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.ImageIcon;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JLayeredPane;
import javax.swing.JPanel;
import javax.swing.JTabbedPane;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.border.EmptyBorder;
import com.djt.jukeanator_engine.config.settings.ApplicationSettingsManager;
import com.djt.jukeanator_engine.domain.cdripper.service.CdRipperService;
import com.djt.jukeanator_engine.config.settings.SettingsSaveResult;
import com.djt.jukeanator_engine.domain.license.model.LicenseStatus;
import com.djt.jukeanator_engine.domain.license.service.LicenseService;
import com.djt.jukeanator_engine.ui.security.SwingSecurityUtil;
import com.djt.jukeanator_engine.domain.songlibrary.dto.AlbumDto;
import com.djt.jukeanator_engine.domain.songlibrary.model.RootFolderEntity;
import com.djt.jukeanator_engine.domain.songlibrary.dto.GenreDto;
import com.djt.jukeanator_engine.domain.songlibrary.dto.SongDto;
import com.djt.jukeanator_engine.domain.songlibrary.service.SongLibraryService;
import com.djt.jukeanator_engine.domain.songplayer.service.SongPlayerService;
import com.djt.jukeanator_engine.domain.songqueue.dto.SongQueueEntryDto;
import com.djt.jukeanator_engine.domain.songqueue.service.SongQueueService;
import com.djt.jukeanator_engine.domain.location.service.LocationService;
import com.djt.jukeanator_engine.domain.user.service.KioskCreditMath;
import com.djt.jukeanator_engine.domain.financialledger.service.FinancialLedgerService;
import com.djt.jukeanator_engine.domain.useractivity.model.UserActivityType;
import com.djt.jukeanator_engine.domain.useractivity.service.UserActivityService;
import com.djt.jukeanator_engine.ui.config.JukeANatorUserInterfaceProperties;
import com.djt.jukeanator_engine.domain.videokaraoke.VideoKaraokePlayback;
import com.djt.jukeanator_engine.ui.model.CardPulseBurstTracker;
import com.djt.jukeanator_engine.ui.model.CreditManager;
import com.djt.jukeanator_engine.ui.model.HibernationSchedule;

public class JukeANatorFrame extends JFrame {

  private static final long serialVersionUID = 1L;

  // Not final: changeable at runtime from the Settings screen (see applyAlwaysOnTop). EDT only.
  private boolean alwaysOnTop;

  private final JukeANatorUserInterfaceProperties jukeANatorUserInterfaceProperties;
  private final SongLibraryService songLibraryService;
  private final SongQueueService songQueueService;
  private final SongPlayerService songPlayerService;
  private final LocationService locationService;
  private final FinancialLedgerService financialLedgerService;
  private final UserActivityService userActivityService;
  private final List<String> splitSummaryRecipients; // email.financial-ledger-recipients

  private final ImageLoader imageLoader;
  private final String dataDir; // e.g. C:\kiosk\data (playlists live in its playlists folder)
  public static final int POPULARITY_THRESHOLD_1 = 10;
  public static final int POPULARITY_THRESHOLD_2 = 25;
  public static final int POPULARITY_THRESHOLD_3 = 50;

  // TOP PANEL
  private final CreditManager creditManager;
  private JLabel creditsTitle;
  private JPanel nowPlayingPanel;

  // CENTER BANNER: JukeANator logo, alternating with the QR code banner while
  // user-interface.show-qr-code-banner is true (see applyQrCodeBanner). EDT only.
  private JLabel bannerLabel;
  private ImageIcon jukeANatorLogoIcon;
  private ImageIcon qrBannerIcon; // null if JukeANatorQrCodeBanner.png could not be loaded
  private javax.swing.Timer bannerTimer;
  private boolean qrCodeBannerEnabled;

  // HOME TAB
  /**
   * Grid layout profile for the Home screen, computed once from the actual screen dimensions so
   * that the album grid fills the available space correctly on any resolution or orientation.
   *
   * <p>
   * Initialised in {@link #initialize()} (which runs on the AWT thread via the constructor)
   * <em>before</em> {@link #buildHomePanel()} is called, so the value is always available when the
   * panel is constructed.
   */
  private LayoutTheme.GridProfile albumGridProfile;
  private LayoutTheme.LegacyGridProfile legacyGridProfile;
  private LayoutTheme.TopPanelProfile topPanelProfile;
  private HomePanel homePanel;

  // SEARCH TAB
  private final boolean enableTypeAheadSearch;
  private SearchPanel searchPanel;

  // MOUSE POINTER
  private final boolean hideMousePointer;
  private final boolean touchIndicator;
  private TouchIndicatorOverlay touchIndicatorOverlay; // null when touchIndicator is off

  // HOT HERE TAB
  private HotHerePanel hotHerePanel;

  // GENRE TAB
  /**
   * Genre-tile grid profile for the Genres screen, computed once from the actual screen dimensions.
   * Passed to GenrePanel instead of the raw HOME_GRID_* constants.
   */
  private LayoutTheme.GenreGridProfile genreGridProfile;

  private GenrePanel genrePanel;

  // QUEUE TAB
  private QueuePanel queuePanel;

  // ADMIN TAB
  private int preAdminTabIndex = 1; // Tracks the tab to return to when exiting Admin
  private AdminPanel adminPanel;
  // True while Admin is open through the login card, the Escape bypass or the first-time library
  // scan -- not merely through the open free-play tab -- so a switch to commercial mode leaves it
  // open (e.g. a first-time scan still running or showing its result). Cleared on leaving Admin.
  private boolean adminVisitAuthorized;

  // LICENSE MODE -- free play (non-commercial tiers): no credits panel, a visible ADMIN tab with no
  // login, and plays that cost nothing. Commercial mode keeps credits and the hidden, password-
  // protected Admin tab. See applyLicenseMode().
  private volatile boolean freePlayMode;

  // GENRE MODE -- whether the library has any usable genre grouping at all
  // (song-library.use-genre). When false, the GENRES tab is hidden entirely. See
  // applyGenreVisibility().
  private volatile boolean useGenreMode = true;
  private JPanel creditsPanel;
  // Holds creditsPanel with the top bar's top/bottom padding; hidden with it in free play, unless
  // showVideoAvailable needs the slot. See updateCreditsArea().
  private JPanel creditsWrapper;
  // Whether a video or karaoke song is playing with the video screen currently hidden: Show Video
  // then takes over the credits panel's slot. See VideoScreenHost.setShowVideoAvailable().
  private boolean showVideoAvailable;
  private boolean playLimitShown;
  private javax.swing.JDialog subscriptionReminderDialog;

  // ── OVERLAY CARD SYSTEM (replaces former JDialog popups) ───────────────────
  public static final String CARD_TABS = "TABS";
  public static final String CARD_EDIT_ALBUM = "EDIT_ALBUM";
  public static final String CARD_LOGIN = "LOGIN";
  public static final String CARD_FORCE_PASSWORD_CHANGE = "FORCE_PASSWORD_CHANGE";
  public static final String CARD_NOW_PLAYING_ALBUM = "NOW_PLAYING_ALBUM";
  public static final String CARD_REGISTRATION = "REGISTRATION";
  public static final String CARD_LICENSE_DETAIL = "LICENSE_DETAIL";
  public static final String CARD_LICENSE_AGREEMENT = "LICENSE_AGREEMENT";
  public static final String CARD_SETTINGS = "SETTINGS";
  public static final String CARD_RIP_CD = "RIP_CD";

  // ── SETTINGS SCREEN ────────────────────────────────────────────────────────
  // Null when settings editing is not wired (e.g. GUI tests): the Settings button then says so.
  private ApplicationSettingsManager settingsManager;
  private CdRipperService cdRipperService;
  private RipCdCard ripCdCard;
  private SettingsCard settingsCard;
  // One-shot action run once the startup license prompts (agreement, registration, missing
  // customer/location name) have all closed -- see runAfterLicensePrompts(). EDT only.
  private Runnable afterLicensePrompts;

  // ── LICENSING ──────────────────────────────────────────────────────────────
  // Null when no license service exists (e.g. GUI tests): payment inputs then stay enabled.
  private LicenseService licenseService;
  private RegistrationCard registrationCard;
  private LicenseDetailPromptCard licenseDetailCard;
  private LicenseAgreementCard licenseAgreementCard;
  private long lastUnlicensedPaymentLogMillis;

  private final CardLayout overlayCardLayout = new CardLayout();
  private final JPanel overlayRoot = new JPanel(overlayCardLayout) {
    private static final long serialVersionUID = 1L;

    @Override
    protected void paintComponent(Graphics g) {
      Graphics2D g2 = (Graphics2D) g.create();
      g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

      int w = getWidth();
      int h = getHeight();

      g2.setColor(ColorTheme.get().appBgBase);
      g2.fillRect(0, 0, w, h);

      float[] fractions = ColorTheme.get().appGradFractions();
      Color[] colors = ColorTheme.get().appGradColors();
      g2.setPaint(new LinearGradientPaint(new Point2D.Float(0, 0), new Point2D.Float(w, h),
          fractions, colors));
      g2.fillRect(0, 0, w, h);

      g2.dispose();
      // Do NOT call super — we own the background entirely
    }
  };
  private JTabbedPane contentPanelTabs;

  // ── ADD-SONG GLASS OVERLAY ───────────────────────────────────────────────
  // AddSongToQueueCard is layered above overlayRoot (rather than swapped in via
  // overlayCardLayout) so the JTabbedPane's tab strip — and whichever overlay
  // card happens to be showing underneath — stays visible/clickable while the
  // card is up. The glass pane is sized to stop exactly at the top of the tab
  // strip, so its height is recomputed from the live JTabbedPane geometry and
  // therefore adapts automatically across landscape, portrait, and
  // small-landscape display modes.
  private final JLayeredPane mainLayeredPane = new JLayeredPane();
  private final JPanel addSongGlassPane = new JPanel(new GridBagLayout());

  // Holds the card-purchase "thank you" message. Sits one layer above addSongGlassPane so an open
  // Add-Song card is left untouched underneath and reappears when the message is dismissed.
  private final JPanel cardPaymentGlassPane = new JPanel(new BorderLayout());
  private CardPaymentConfirmationCard cardPaymentConfirmationCard;

  // Set by AdminPanel before it calls setState(ICONIFIED) so the window-state
  // listener knows not to fight the intentional minimize.
  private boolean adminMinimizeRequested = false;

  // Set once the idle-timeout, reset-every-tab-to-default behavior has fired for the
  // current idle episode, so the once-per-second IdleMonitor tick doesn't re-run the
  // reset every tick while the machine stays idle. Cleared on the next real activity.
  private boolean idleResetDone = false;

  private AddSongToQueueCard addSongToQueueCard;

  /** Bumped (on the EDT) by each showAddSongToQueueCard tap; stale eligibility results are dropped. */
  private int addSongCardRequest;
  private EditAlbumCard editAlbumCard;
  private LoginToAdminPanelCard loginToAdminPanelCard;
  private ForcePasswordChangeCard forcePasswordChangeCard;
  private AlbumDetailCard nowPlayingAlbumCard;



  // NOW PLAYING
  private List<SongQueueEntryDto> currentQueue = new java.util.ArrayList<>();
  private SongDto currentNowPlayingSong; // tracked so the panel click knows which album to show
  private final JLabel albumArtLabel = new JLabel();
  private final JLabel songLabel = new JLabel("", SwingConstants.LEFT);
  private final JLabel artistLabel = new JLabel("", SwingConstants.LEFT);
  private final JLabel albumLabel = new JLabel("", SwingConstants.LEFT);
  private final JLabel playStatus = new JLabel();
  private boolean musicPaused = false;


  // SONG CREDITS
  private static final org.slf4j.Logger log =
      org.slf4j.LoggerFactory.getLogger(JukeANatorFrame.class);
  private static final String BILL_ACCEPTOR_ACTION = "billAcceptor";
  private static final String CREDIT_CARD_READER_ACTION = "creditCardReader";

  /**
   * How long after the card reader's last $1 pulse a purchase is treated as finished. The Nayax
   * reader is configured for a 150 ms gap between pulses, so 1.5 s of silence is well clear of it.
   */
  private static final int CARD_PURCHASE_QUIET_PERIOD_MS = 1_500;

  /**
   * The card amounts listed on the credits panel's CARD line -- three of the reader's four, since
   * the fixed-width panel has no room for a fourth.
   */
  private static final int[] CARD_LINE_PRICE_DOLLARS = {5, 10, 20};

  /**
   * Below this many played songs there are too few song statistics for HOT HERE to be worth
   * showing as the default tab (at startup and after inactivity), so HOME is shown instead.
   */
  private static final int MIN_SONGS_WITH_PLAYS_FOR_HOT_HERE = 500;

  private static final int TAB_INDEX_HOME = 1;
  private static final int TAB_INDEX_HOT_HERE = 3;

  private CardPulseBurstTracker cardPulseBurstTracker;
  private final char incrementCreditsKey;
  private final char incrementCreditsCreditCardReaderKey;
  private final boolean enableCreditCardProcessing;
  private int numCredits = 0;
  private final int priorityCostMultiplier;
  private final int creditsPerDollar;
  private final int fiveDollarBonusCredits;
  private final int tenDollarBonusCredits;


  // SCREENSAVER
  private final Dimension screenSize = GraphicsEnvironment.getLocalGraphicsEnvironment()
      .getDefaultScreenDevice().getDefaultConfiguration().getBounds().getSize();

  private final int screenWidth = screenSize.width;
  private final int screenHeight = screenSize.height;
  private final boolean enableScreenSaver;
  private ScreenSaverWindow screenSaverWindow;


  // VIDEOS AND KARAOKE
  // Null where they are not supported, e.g. GUI tests.
  private VideoKaraokePlayback videoKaraokePlayback;
  // Null unless they can be played and the library has some; see updateVideoScreen(). EDT only.
  private VideoScreenController videoScreen;
  // In place of the logo while a video plays behind this window, on a jukebox with one display.
  private javax.swing.JButton showVideoButton;


  // HIBERNATION
  private final boolean enableHibernation;
  private final HibernationSchedule hibernationSchedule;
  private final int hibernateEnd;
  private HibernationWindow hibernationWindow;
  private boolean hibernationActive = false;


  // ─────────────────────────────────────────────────────────────────────────
  // CONSTRUCTOR
  // ─────────────────────────────────────────────────────────────────────────
  public JukeANatorFrame(JukeANatorUserInterfaceProperties jukeANatorUserInterfaceProperties,
      SongLibraryService songLibraryService, SongQueueService songQueueService,
      SongPlayerService songPlayerService, LocationService locationService, FinancialLedgerService financialLedgerService,
      UserActivityService userActivityService, String dataDir,
      List<String> splitSummaryRecipients) {

    this.jukeANatorUserInterfaceProperties = jukeANatorUserInterfaceProperties;
    this.songLibraryService = songLibraryService;
    this.songQueueService = songQueueService;
    this.songPlayerService = songPlayerService;
    this.locationService = locationService;
    this.financialLedgerService = financialLedgerService;
    this.userActivityService = userActivityService;
    this.splitSummaryRecipients = List.copyOf(splitSummaryRecipients);
    this.imageLoader = new ImageLoader(dataDir);
    this.dataDir = dataDir;

    this.alwaysOnTop = jukeANatorUserInterfaceProperties.isAlwaysOnTop();

    this.incrementCreditsKey = jukeANatorUserInterfaceProperties.getIncrementCreditsKey();
    this.incrementCreditsCreditCardReaderKey =
        jukeANatorUserInterfaceProperties.getIncrementCreditsCreditCardReaderKey();
    this.enableCreditCardProcessing =
        jukeANatorUserInterfaceProperties.isEnableCreditCardProcessing();
    this.numCredits = jukeANatorUserInterfaceProperties.getNumCredits();
    this.priorityCostMultiplier = jukeANatorUserInterfaceProperties.getPriorityCostMultiplier();
    this.creditsPerDollar = this.jukeANatorUserInterfaceProperties.getCreditsPerDollar();
    this.fiveDollarBonusCredits =
        this.jukeANatorUserInterfaceProperties.getFiveDollarBonusCredits();
    this.tenDollarBonusCredits = this.jukeANatorUserInterfaceProperties.getTenDollarBonusCredits();

    this.enableTypeAheadSearch = this.jukeANatorUserInterfaceProperties.isEnableTypeAheadSearch();

    this.hideMousePointer = this.jukeANatorUserInterfaceProperties.isHideMousePointer();
    this.touchIndicator = this.jukeANatorUserInterfaceProperties.isTouchIndicator();

    // Must be set before initialize() builds any scroll pane.
    ScrollBars.setUseBigScrollBars(this.jukeANatorUserInterfaceProperties.isUseBigScrollbars());

    this.creditManager = new CreditManager(numCredits, creditsPerDollar, fiveDollarBonusCredits,
        tenDollarBonusCredits, jukeANatorUserInterfaceProperties.getCreditCardCostMultiplier(),
        jukeANatorUserInterfaceProperties.isDisplayCurrencyForCost());

    this.enableScreenSaver = this.jukeANatorUserInterfaceProperties.isEnableScreenSaver();

    this.enableHibernation = this.jukeANatorUserInterfaceProperties.isEnableHibernation();
    this.hibernateEnd = this.jukeANatorUserInterfaceProperties.getHibernateEnd();
    this.hibernationSchedule = new HibernationSchedule(
        this.jukeANatorUserInterfaceProperties.getHibernateBegin(), this.hibernateEnd);

    initialize();
  }

  /**
   * Hides the mouse pointer inside the kiosk window ({@code user-interface.hide-mouse-pointer}).
   *
   * <p>
   * Windows picks the cursor natively from the component under the pointer before Java dispatches
   * any mouse event, so reacting to MOUSE_ENTERED alone is too late: a touch that jumps the pointer
   * onto a button showed its hand cursor. Instead the pointer is hidden at the source:
   * <ul>
   * <li>{@link KioskCursors} returns the blank cursor for every hand/text cursor our components
   * assign;</li>
   * <li>every component added to any container (including Swing's own text fields, whose UI
   * delegates install a text cursor) gets the blank cursor as it is added;</li>
   * <li>as a safety net, any mouse event on a component that still has a visible cursor resets it to
   * blank.</li>
   * </ul>
   *
   * <p>
   * The pointer is shown again while the Admin screen is active; see {@link #updatePointerForTab}.
   */
  private void applyHiddenMousePointer() {
    KioskCursors.setHidden(true);
    KioskCursors.applyTree(this);

    Toolkit.getDefaultToolkit().addAWTEventListener(event -> {
      if (event instanceof ContainerEvent ce && ce.getID() == ContainerEvent.COMPONENT_ADDED) {
        KioskCursors.applyTree(ce.getChild());
      } else if (event instanceof MouseEvent && event.getSource() instanceof Component component) {
        KioskCursors.apply(component);
      }
    }, AWTEvent.MOUSE_EVENT_MASK | AWTEvent.MOUSE_MOTION_EVENT_MASK
        | AWTEvent.CONTAINER_EVENT_MASK);
  }

  /**
   * Shows the mouse pointer and turns off the touch indicator while the Admin screen is active, so
   * the operator can always see the pointer; restores the configured behavior on leaving it.
   */
  private void updatePointerForTab(int tabIndex) {
    boolean admin = tabIndex == 6;
    if (hideMousePointer && KioskCursors.isHidden() == admin) {
      KioskCursors.setHidden(!admin);
      KioskCursors.applyTree(this);
    }
    if (touchIndicatorOverlay != null) {
      touchIndicatorOverlay.setSuppressed(admin);
    }
  }

  // INITIALIZE
  private void initialize() {

    setTitle("JukeANator");
    setUndecorated(true);
    setBackground(ColorTheme.get().bgFieldDark);

    JPanel contentPane = new JPanel(new BorderLayout()) {
      private static final long serialVersionUID = 1L;

      @Override
      protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

        int w = getWidth();
        int h = getHeight();

        // Base dark fill first
        g2.setColor(ColorTheme.get().appBgBase);
        g2.fillRect(0, 0, w, h);

        // Diagonal rainbow overlay — top-left to bottom-right,
        // matching the AMI screenshot's warm-left / cool-right spread
        float[] fractions = ColorTheme.get().appGradFractions();
        Color[] colors = ColorTheme.get().appGradColors();
        g2.setPaint(new LinearGradientPaint(new Point2D.Float(0, 0), new Point2D.Float(w, h), // diagonal:
                                                                                              // top-left
                                                                                              // →
                                                                                              // bottom-right
            fractions, colors));
        g2.fillRect(0, 0, w, h);

        g2.dispose();
      }
    };
    contentPane.setOpaque(false);
    setContentPane(contentPane);

    if (hideMousePointer) {
      applyHiddenMousePointer();
    }
    if (touchIndicator) {
      touchIndicatorOverlay = TouchIndicatorOverlay.install(this,
          jukeANatorUserInterfaceProperties.getTouchIndicatorDiameter(),
          jukeANatorUserInterfaceProperties.getTouchIndicatorCenterOpacity());
    }

    // ── Compute the Home grid profile for the actual screen dimensions ────────
    // screenWidth / screenHeight are already populated from GraphicsEnvironment
    // at field-initialisation time (lines 158-162 in the original).
    LayoutTheme.install(LayoutTheme.forScreen(screenWidth, screenHeight));

    LayoutTheme.GridOverride homeGridOverride =
        jukeANatorUserInterfaceProperties.isHomeGridOverrideEnabled()
            ? new LayoutTheme.GridOverride(jukeANatorUserInterfaceProperties.getHomeGridColumns(),
                jukeANatorUserInterfaceProperties.getHomeGridRows())
            : LayoutTheme.GridOverride.AUTO;
    albumGridProfile =
        LayoutTheme.get().homeGridProfile(screenWidth, screenHeight, homeGridOverride);

    LayoutTheme.GridOverride legacyGridOverride =
        jukeANatorUserInterfaceProperties.isLegacyGridOverrideEnabled()
            ? new LayoutTheme.GridOverride(jukeANatorUserInterfaceProperties.getLegacyGridColumns(),
                jukeANatorUserInterfaceProperties.getLegacyGridRows())
            : LayoutTheme.GridOverride.AUTO;
    legacyGridProfile =
        LayoutTheme.get().legacyGridProfile(screenWidth, screenHeight, legacyGridOverride);

    LayoutTheme.GridOverride genreGridOverride =
        jukeANatorUserInterfaceProperties.isGenreGridOverrideEnabled()
            ? new LayoutTheme.GridOverride(jukeANatorUserInterfaceProperties.getGenreGridColumns(),
                jukeANatorUserInterfaceProperties.getGenreGridRows())
            : LayoutTheme.GridOverride.AUTO;
    genreGridProfile =
        LayoutTheme.get().genreGridProfile(screenWidth, screenHeight, genreGridOverride);

    topPanelProfile = LayoutTheme.get().topPanelProfile(screenWidth, screenHeight);

    //
    // TOP 10%
    //
    JPanel topPanel = buildTopPanel();
    topPanel.setPreferredSize(new Dimension(100, LayoutTheme.get().topPanelHeight));
    getContentPane().add(topPanel, BorderLayout.NORTH);

    //
    // BOTTOM 90%
    //
    contentPanelTabs = buildContentPanelTabs();
    applyGenreVisibility();

    overlayRoot.add(contentPanelTabs, CARD_TABS);
    overlayRoot.add(placeholder(), CARD_EDIT_ALBUM);
    overlayRoot.add(placeholder(), CARD_LOGIN);
    overlayRoot.add(placeholder(), CARD_FORCE_PASSWORD_CHANGE);
    overlayRoot.add(placeholder(), CARD_NOW_PLAYING_ALBUM);
    overlayCardLayout.show(overlayRoot, CARD_TABS);
    overlayRoot.setName(UiComponentNames.FRAME_OVERLAY_ROOT);

    // addSongGlassPane floats above overlayRoot at all times, but stays
    // invisible (and therefore inert) until showAddSongToQueueCard() is called.
    addSongGlassPane.setOpaque(false);
    addSongGlassPane.setVisible(false);
    addSongGlassPane.setName(UiComponentNames.FRAME_ADD_SONG_GLASS_PANE);

    mainLayeredPane.add(overlayRoot, JLayeredPane.DEFAULT_LAYER);
    mainLayeredPane.add(addSongGlassPane, JLayeredPane.PALETTE_LAYER);
    cardPaymentGlassPane.setOpaque(false);
    cardPaymentGlassPane.setVisible(false);
    cardPaymentGlassPane.setName(UiComponentNames.FRAME_CARD_PAYMENT_GLASS_PANE);
    mainLayeredPane.add(cardPaymentGlassPane, JLayeredPane.POPUP_LAYER);
    mainLayeredPane.addComponentListener(new java.awt.event.ComponentAdapter() {
      @Override
      public void componentResized(java.awt.event.ComponentEvent e) {
        syncOverlayLayerBounds();
      }
    });

    getContentPane().add(mainLayeredPane, BorderLayout.CENTER);

    //
    // CREDIT MANAGER AND KEYBOARD LISTENER
    //
    // Register listener to update UI instantly when credit manager updates
    this.creditManager.addListener(() -> {
      creditsTitle.setText(creditsLabelPrefix() + creditManager.formatCredits(creditManager.getCredits()));
    });

    // Hardware Bill Acceptor Key Bindings
    // Use WHEN_IN_FOCUSED_WINDOW so the keystroke is caught regardless of which
    // child component currently holds keyboard focus.
    // A raw KeyListener on JFrame would silently stop working the moment any
    // child panel calls requestFocusInWindow().
    // Bound case-insensitively so an accidental Caps Lock does not disable the bill acceptor.
    bindKeyCaseInsensitive(incrementCreditsKey, BILL_ACCEPTOR_ACTION);
    getRootPane().getActionMap().put(BILL_ACCEPTOR_ACTION, new javax.swing.AbstractAction() {
      private static final long serialVersionUID = 1L;

      @Override
      public void actionPerformed(java.awt.event.ActionEvent e) {
        if (!paymentsLicensed("bill acceptor")) {
          return;
        }
        showHomeForPayment();
        creditManager.addDollar();
        financialLedgerService.recordLocalCashCredit(1);
      }
    });

    // Hardware Credit Card Reader (e.g. Nayax VPOS Touch, pulse integration) Key Binding.
    // Only registered when enable-credit-card-processing is true, so the key is a pure no-op
    // (never falls back to bill-acceptor pricing) on terminals that haven't opted in.
    // Each key press is one $1 pulse; a purchase arrives as a burst of them (e.g. 10 for $10).
    // Credits and the ledger row are recorded per pulse, so nothing paid for is lost if the app
    // stops mid-burst -- the burst tracker only drives the "thank you" message once it ends.
    if (enableCreditCardProcessing) {
      cardPulseBurstTracker = new CardPulseBurstTracker(CARD_PURCHASE_QUIET_PERIOD_MS,
          this::showCardPaymentConfirmation);
      bindKeyCaseInsensitive(incrementCreditsCreditCardReaderKey, CREDIT_CARD_READER_ACTION);
      getRootPane().getActionMap().put(CREDIT_CARD_READER_ACTION,
          new javax.swing.AbstractAction() {
            private static final long serialVersionUID = 1L;

            @Override
            public void actionPerformed(java.awt.event.ActionEvent e) {
              if (!paymentsLicensed("card reader")) {
                return;
              }
              showHomeForPayment();
              int creditsAdded = creditManager.addCreditCardDollar();
              financialLedgerService.recordLocalCreditCardCredit(1);
              cardPulseBurstTracker.recordPulse(creditsAdded);
            }
          });
      log.info("Card reader enabled. Nayax Pulse Title 1-6 for prices {}: {}",
          KioskCreditMath.CARD_READER_PRICE_DOLLARS, buildNayaxPulseTitles());
    }

    // The bindings above only fire while this frame has keyboard focus. The screen-saver and
    // hibernation overlays are separate windows that can take focus, and a bill or card pulse
    // arriving then would charge the patron without crediting them -- so while either overlay is
    // the focused window, the payment keys are routed to the same actions here instead.
    java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager()
        .addKeyEventDispatcher(this::dispatchPaymentKeyFromOverlay);

    // Physical Escape Key Binding to Toggle/Bypass Admin Panel
    javax.swing.KeyStroke escapeStroke =
        javax.swing.KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ESCAPE, 0);
    final String ESCAPE_ACTION = "escapeAction";
    getRootPane().getInputMap(javax.swing.JComponent.WHEN_IN_FOCUSED_WINDOW).put(escapeStroke,
        ESCAPE_ACTION);
    getRootPane().getActionMap().put(ESCAPE_ACTION, new javax.swing.AbstractAction() {
      private static final long serialVersionUID = 1L;

      @Override
      public void actionPerformed(java.awt.event.ActionEvent e) {
        // The registration screen closes only through its own buttons.
        if (registrationCardShowing()) {
          return;
        }

        // CASE 1: If AdminPanel is currently showing, return to the previous screen
        if (contentPanelTabs.getSelectedIndex() == 6) {
          contentPanelTabs.setSelectedIndex(preAdminTabIndex);
          return;
        }

        // CASE 2: If we are not in AdminPanel, perform the bypass login workflow
        if (loginToAdminPanelCard != null) {
          loginToAdminPanelCard.dismiss();
        }

        hideOverlay();

        // Save the current tab index before jumping to AdminPanel (index 6)
        preAdminTabIndex = contentPanelTabs.getSelectedIndex();

        openAuthorizedAdminVisit();
      }
    });

    if (this.enableScreenSaver) {

      this.screenSaverWindow = new ScreenSaverWindow(this, this.imageLoader, this.screenWidth,
          this.screenHeight, this.songPlayerService, this.songLibraryService);

      new IdleMonitor(

          () -> SwingUtilities.invokeLater(() -> {

            // Hibernation and the screen-saver are mutually exclusive — the
            // hibernation overlay already owns the screen during the
            // hibernate window, so an idle timeout firing during (or right as
            // we enter) hibernation must not pop the screensaver on top of it.
            if (hibernationActive) {
              return;
            }

            // Don't cover the Admin panel (tab index 6) — a technician reading
            // or working the screen with no mouse/keyboard activity shouldn't
            // get interrupted by the screensaver.
            if (contentPanelTabs.getSelectedIndex() == 6) {
              return;
            }

            // Nor the registration screen, which an operator is filling in during setup.
            if (registrationCardShowing()) {
              return;
            }

            // Nor a video, which on one display is on this screen.
            if (videoScreen != null && videoScreen.isScreenSaverBlocked()) {
              return;
            }

            if (!this.screenSaverWindow.isVisible()) {

              this.screenSaverWindow.updateContent();

              this.screenSaverWindow.setVisible(true);
              refreshVideoScreen();
            }
          }),

          () -> SwingUtilities.invokeLater(this::hideScreenSaver));
    }

    // After 10 minutes of no mouse/keyboard activity, reset every tab to its default
    // view and bring the jukebox to rest on the default tab (HOT HERE once the library has
    // enough played songs, otherwise HOME — see defaultTabIndex()), so an idle machine
    // settles back exactly as it looks after a fresh start — regardless of which tab was
    // active, or how far the user had
    // navigated into any of them. Don't yank the Admin panel (tab index 6) out from
    // under a technician who is reading the screen with no input. idleResetDone
    // holds the reset to once per idle episode — the IdleMonitor timer ticks every
    // second once idle, and onActive re-arms it on the next real activity.
    new IdleMonitor(10 * 60_000L,

        () -> SwingUtilities.invokeLater(() -> {

          if (contentPanelTabs.getSelectedIndex() == 6) {
            return;
          }

          if (idleResetDone) {
            return;
          }
          idleResetDone = true;

          homePanel.resetToDefaultView();
          searchPanel.resetToDefaultView();
          hotHerePanel.resetToDefaultView();
          genrePanel.resetToDefaultView();
          queuePanel.resetToDefaultView();

          contentPanelTabs.setSelectedIndex(defaultTabIndex());
        }),

        () -> idleResetDone = false);

    // ── HIBERNATION ────────────────────────────────────────────────────
    if (this.enableHibernation) {

      this.hibernationWindow =
          new HibernationWindow(this, this.screenWidth, this.screenHeight, this.hibernateEnd,
              // onDismiss: Esc key pressed by service technician —
              // force-exit hibernation immediately regardless of the clock.
              () -> SwingUtilities.invokeLater(() -> {
                if (hibernationActive) {
                  hibernationActive = false;
                  hibernationWindow.setVisible(false);
                  returnActivationToFrame();
                  refreshVideoScreen();
                  songPlayerService.unlockQueue(songLibraryService.getOwnLocationId());
                }
              }));

      // Poll once per minute to enter / exit hibernation.
      // Initial delay of 5 s gives SongPlayerServiceImpl.initialize() time to
      // submit its first processQueue() task before the hibernation check can
      // set queueLocked=true — preventing the startup race that caused the
      // queue to never auto-populate when the app started inside a hibernate window.
      javax.swing.Timer hibernationTimer = new javax.swing.Timer(60_000,
          e -> SwingUtilities.invokeLater(this::updateHibernationState));
      hibernationTimer.setInitialDelay(5_000);
      hibernationTimer.start();
    }

    // requestFocusInWindow() here is a no-op — the frame isn't displayable yet
    // (setVisible(true) hasn't been called by the caller). On Windows this
    // left the incrementCreditsKey listener (WHEN_IN_FOCUSED_WINDOW) without
    // focus at startup, so the first bill-acceptor pulses were silently
    // dropped. windowOpened() fires once the frame is actually shown, so the
    // request lands reliably there instead.
    addWindowListener(new java.awt.event.WindowAdapter() {
      @Override
      public void windowOpened(java.awt.event.WindowEvent e) {
        requestFocusInWindow();
      }

      // AdminPanel.doMinimize() calls GraphicsDevice#setFullScreenWindow(null)
      // before iconifying, because Windows won't iconify a window that owns the
      // screen in full-screen exclusive mode. Nothing else re-claims the screen
      // afterward, so an Alt+Tab restore came back as a plain windowed frame at
      // whatever bounds AWT happened to leave it — independent of alwaysOnTop,
      // which only guards the separate un-minimize listener below. Re-entering
      // full-screen exclusive mode here makes every restore path (Alt+Tab, taskbar,
      // dock) come back correctly.
      @Override
      public void windowDeiconified(java.awt.event.WindowEvent e) {
        SwingUtilities.invokeLater(JukeANatorFrame.this::showFullscreen);
      }
    });

    // Keep the jukebox visible on the primary display when the operator works on
    // a second display. The only legitimate minimize path is AdminPanel.doMinimize(),
    // which sets adminMinimizeRequested before calling setState(ICONIFIED).
    // The listener is always installed but only acts while alwaysOnTop is true, so the setting can
    // be turned on or off at runtime from the Settings screen (see applyAlwaysOnTop).
    if (this.alwaysOnTop) {
      setAlwaysOnTop(true);
    }
    addWindowStateListener(e -> {
      if (!this.alwaysOnTop) {
        return;
      }
      boolean nowIconified = (e.getNewState() & java.awt.Frame.ICONIFIED) != 0;
      if (nowIconified) {
        if (adminMinimizeRequested) {
          adminMinimizeRequested = false;
        } else {
          SwingUtilities.invokeLater(() -> setState(java.awt.Frame.NORMAL));
        }
      }
    });
  }

  /**
   * Applies a changed {@code user-interface.always-on-top} setting (from the Settings screen)
   * without a restart. Must be called on the EDT.
   */
  public void applyAlwaysOnTop(boolean onTop) {

    if (this.alwaysOnTop == onTop) {
      return;
    }
    this.alwaysOnTop = onTop;
    setAlwaysOnTop(onTop);
    if (!onTop) {
      // Window#setAlwaysOnTop propagates to owned windows; keep the screensaver and hibernation
      // overlays pinned (see bringToFront).
      repinOverlayWindows();
    }
    log.info("Always-on-top set to {} from settings", onTop);
  }

  /**
   * Binds both the lowercase and uppercase forms of {@code key} (as KEY_TYPED strokes) to
   * {@code actionName} in the root pane's WHEN_IN_FOCUSED_WINDOW input map, so hardware key
   * emulators keep working when Caps Lock (or Shift) is active on an attached keyboard.
   */
  private void bindKeyCaseInsensitive(char key, String actionName) {
    javax.swing.InputMap inputMap =
        getRootPane().getInputMap(javax.swing.JComponent.WHEN_IN_FOCUSED_WINDOW);
    inputMap.put(javax.swing.KeyStroke.getKeyStroke(Character.toLowerCase(key)), actionName);
    inputMap.put(javax.swing.KeyStroke.getKeyStroke(Character.toUpperCase(key)), actionName);
  }

  /**
   * {@link java.awt.KeyEventDispatcher} that runs the bill-acceptor or card-reader action for a
   * payment keystroke that arrives while the screen-saver or hibernation window has focus (where the
   * frame's own key bindings never see it). Returns {@code true} to consume the keystroke when it
   * was handled. Any other focused window -- the frame itself, or an admin dialog with a text field
   * -- is left to normal key handling.
   */
  private boolean dispatchPaymentKeyFromOverlay(java.awt.event.KeyEvent e) {

    if (e.getID() != java.awt.event.KeyEvent.KEY_TYPED) {
      return false;
    }

    Window focused =
        java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusedWindow();
    boolean screenSaverFocused = focused != null && focused == screenSaverWindow;
    boolean hibernationFocused = focused != null && focused == hibernationWindow;
    if (!screenSaverFocused && !hibernationFocused) {
      return false;
    }

    char typed = Character.toLowerCase(e.getKeyChar());
    String actionName;
    if (typed == Character.toLowerCase(incrementCreditsKey)) {
      actionName = BILL_ACCEPTOR_ACTION;
    } else if (enableCreditCardProcessing
        && typed == Character.toLowerCase(incrementCreditsCreditCardReaderKey)) {
      actionName = CREDIT_CARD_READER_ACTION;
    } else {
      return false;
    }

    javax.swing.Action action = getRootPane().getActionMap().get(actionName);
    if (action == null) {
      return false;
    }

    // A patron is paying, so get the screen saver out of the way. Hibernation is left alone: it
    // runs on the clock, and the credits simply wait on the balance until it ends.
    if (screenSaverFocused) {
      hideScreenSaver();
    }

    action.actionPerformed(new java.awt.event.ActionEvent(this,
        java.awt.event.ActionEvent.ACTION_PERFORMED, actionName));
    return true;
  }

  /**
   * Shows the card-purchase "thank you" message once the card reader's pulse burst has ended.
   * Floats above everything else in the frame, including an open Add-Song card.
   */
  private void showCardPaymentConfirmation(int dollars, int creditsAdded) {

    log.info("Card purchase complete: ${} charged, {} credits added", dollars, creditsAdded);

    hideScreenSaver();

    if (cardPaymentConfirmationCard != null) {
      cardPaymentConfirmationCard.dismiss();
    }

    cardPaymentConfirmationCard = new CardPaymentConfirmationCard(dollars, creditsAdded, () -> {
      cardPaymentGlassPane.setVisible(false);
      cardPaymentGlassPane.removeAll();
      requestFocusInWindow();
    });

    cardPaymentGlassPane.removeAll();
    cardPaymentGlassPane.add(cardPaymentConfirmationCard, BorderLayout.CENTER);
    syncOverlayLayerBounds();
    cardPaymentGlassPane.setVisible(true);
    cardPaymentGlassPane.revalidate();
    cardPaymentGlassPane.repaint();
    cardPaymentConfirmationCard.onShown();
  }

  /**
   * The text to paste into the Nayax reader's {@code Pulse Title 1-6} attribute, so each price
   * button on the reader shows the credits it buys -- e.g.
   * {@code 9 CREDITS;20 CREDITS;29 CREDITS;40 CREDITS}. Credits, not songs: a priority play
   * costs more than one credit.
   */
  private String buildNayaxPulseTitles() {
    StringBuilder titles = new StringBuilder();
    for (int dollars : KioskCreditMath.CARD_READER_PRICE_DOLLARS) {
      if (titles.length() > 0) {
        titles.append(';');
      }
      titles.append(creditManager.creditCardCreditsFor(dollars)).append(" CREDITS");
    }
    return titles.toString();
  }

  /**
   * Shows or hides the hibernation overlay depending on whether the current wall-clock time is
   * within the configured hours (see {@link HibernationSchedule}, which also keeps the jukebox awake
   * on New Year's Eve).
   *
   * <p>
   * On entry: locks the song queue and stops playback so music does not run unattended overnight.
   * <p>
   * On exit: unlocks the queue so normal operation resumes.
   * <p>
   * The screen-saver is also hidden on entry so the two overlays never compete for the same screen
   * real-estate.
   */
  private void updateHibernationState() {

    boolean inWindow = hibernationSchedule.isHibernationTime(java.time.LocalDateTime.now());

    if (inWindow && !hibernationActive) {
      // ── ENTERING hibernation ──────────────────────────────────────
      hibernationActive = true;

      // Stop the screen-saver so only the hibernation overlay is shown.
      if (screenSaverWindow != null && screenSaverWindow.isVisible()) {
        screenSaverWindow.setVisible(false);
      }

      // lockQueue() stops the current song AND prevents the next one from
      // being dequeued — a single call replaces the previous two-step pattern.
      songPlayerService.lockQueue(songLibraryService.getOwnLocationId());

      hibernationWindow.setVisible(true);
      refreshVideoScreen();

    } else if (!inWindow && hibernationActive) {
      // ── EXITING hibernation ───────────────────────────────────────
      hibernationActive = false;

      hibernationWindow.setVisible(false);
      returnActivationToFrame();
      refreshVideoScreen();

      // Re-enable the queue so patrons can queue songs again.
      songPlayerService.unlockQueue(songLibraryService.getOwnLocationId());
    }
  }

  // ============================================================
  // TABS PANEL
  // ============================================================
  private JTabbedPane buildContentPanelTabs() {

    // Make the JTabbedPane content area and tab backgrounds non-opaque globally or locally
    UIManager.put("TabbedPane.tabsOpaque", Boolean.FALSE);
    UIManager.put("TabbedPane.opaque", Boolean.FALSE);
    UIManager.put("TabbedPane.contentOpaque", Boolean.FALSE);

    // Some Swing Look and Feels require setting transparent colors explicitly
    UIManager.put("TabbedPane.unselectedBackground", ColorTheme.get().frameTabsTransparent);
    UIManager.put("TabbedPane.background", ColorTheme.get().frameTabsTransparent);

    JTabbedPane tabs = new JTabbedPane(JTabbedPane.BOTTOM) {
      private static final long serialVersionUID = 1L;

      @Override
      protected void paintComponent(Graphics g) {
        // Do not fill background — let JFrame gradient show through
      }
    };
    // WRAP_TAB_LAYOUT (not SCROLL) — SCROLL_TAB_LAYOUT adds a scroll-arrow widget
    // at the right edge of the tab bar that looks like a scroll pane control.
    // With all invisible tabs at zero width the five visible tabs fill the bar
    // completely, so wrapping never actually triggers.
    tabs.setTabLayoutPolicy(JTabbedPane.WRAP_TAB_LAYOUT);

    tabs.setUI(new javax.swing.plaf.basic.BasicTabbedPaneUI() {

      // Index 0 (left dummy) and index 6 (admin) are invisible — give them zero width
      // so they neither consume space nor disrupt the centering calculation.
      // The five visible tabs (1-5) are sized to fill the full screen width evenly.
      final int SEPARATOR_HEIGHT = LayoutTheme.get().tabSeparatorHeight;

      /**
       * Number of visible (non-hidden) tabs: five, plus ADMIN on a free-play (non-commercial)
       * jukebox, where the Admin screen is not password protected, minus GENRES when the library
       * has no usable genre grouping.
       */
      private int visibleTabCount() {
        return (freePlayMode ? 6 : 5) - (useGenreMode ? 0 : 1);
      }

      /**
       * Returns the width for a single visible tab.
       *
       * <p>
       * In portrait mode (pane width ≤ screen height) the five tabs share the full pane width
       * evenly, exactly as before. In landscape mode the tab width is capped at
       * {@link LayoutTheme#tabWidth} so the tabs stay compact and centred rather than stretching
       * across the wide screen.
       */
      private int visibleTabWidth() {
        int paneW = tabPane.getWidth();
        if (paneW <= 0) {
          // Fallback before the pane has been laid out the first time.
          return LayoutTheme.get().tabWidth;
        }
        // Portrait: fill the full bar width (paneW ≈ 1080 px → 216 px/tab — fine).
        // Landscape: paneW ≈ 1920 px → 384 px/tab — too wide; cap at tabWidth (200 px).
        int natural = paneW / visibleTabCount();
        return Math.min(natural, LayoutTheme.get().tabWidth);
      }

      //
      // PER-TAB WIDTH — invisible tabs (0 = left dummy, 6 = admin, 4 = genres when hidden) get
      // 0 px; the remaining visible tabs are sized by visibleTabWidth().
      //
      @Override
      protected int calculateTabWidth(int tabPlacement, int tabIndex, FontMetrics metrics) {
        if (tabIndex == 0 || (tabIndex == 6 && !freePlayMode)
            || (tabIndex == 4 && !useGenreMode)) {
          return 0;
        }
        return visibleTabWidth();
      }

      @Override
      protected int calculateTabHeight(int tabPlacement, int tabIndex, int fontHeight) {
        return LayoutTheme.get().tabHeight;
      }

      @Override
      protected java.awt.Insets getTabInsets(int tabPlacement, int tabIndex) {
        // Zero horizontal insets so paintTabBackground fills the full tab width
        // and the highlight never clips the leftmost/rightmost label characters.
        java.awt.Insets base = super.getTabInsets(tabPlacement, tabIndex);
        return new java.awt.Insets(base.top, 0, base.bottom, 0);
      }

      //
      // CENTER the tab group horizontally.
      //
      // In portrait the tabs fill the full bar width, so leftInset == 0 and
      // behaviour is unchanged. In landscape the tabs are narrower than the
      // bar, so we compute a left inset that centres the group.
      //
      @Override
      protected java.awt.Insets getTabAreaInsets(int tabPlacement) {
        java.awt.Insets base = super.getTabAreaInsets(tabPlacement);
        int paneW = tabPane.getWidth();
        int groupW = visibleTabWidth() * visibleTabCount();
        // left inset = half of the remaining space; clamp to zero in portrait
        // where groupW == paneW (or very close).
        int leftInset = Math.max(0, (paneW - groupW) / 2);
        return new java.awt.Insets(base.top, leftInset, base.bottom, 0);
      }

      @Override
      protected void paintTabBackground(Graphics g, int tabPlacement, int tabIndex, int x, int y,
          int w, int h, boolean isSelected) {
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setComposite(java.awt.AlphaComposite.SrcOver);
        if (isSelected) {
          g2.setColor(ColorTheme.get().bgFrostedGlassRing);
        } else {
          g2.setColor(ColorTheme.get().frameTabBgUnselected);
        }
        g2.fillRect(x, y, w, h);
        g2.dispose();
      }

      @Override
      protected void paintTabBorder(Graphics g, int tabPlacement, int tabIndex, int x, int y, int w,
          int h, boolean isSelected) {
        // DO NOTHING
      }

      @Override
      protected void paintFocusIndicator(Graphics g, int tabPlacement, Rectangle[] rects,
          int tabIndex, Rectangle iconRect, Rectangle textRect, boolean isSelected) {
        // DO NOTHING
      }

      @Override
      protected java.awt.Insets getContentBorderInsets(int tabPlacement) {
        int topInset = LayoutTheme.get().tabContentTopInset;
        if (topInset > 0) {
          // Small-landscape: collapse the top content border to the configured value;
          // leave left/bottom/right at 0 so nothing else is affected.
          return new java.awt.Insets(topInset, 0, 0, 0);
        }
        // All other resolutions: let the default LAF supply its own insets.
        return super.getContentBorderInsets(tabPlacement);
      }

      @Override
      protected void paintContentBorder(Graphics g, int tabPlacement, int selectedIndex) {
        // Paint the same screen gradient into the content border area so that
        // both the tabs view and the overlay cards share a consistent background.
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        int tabAreaHeight = calculateTabAreaHeight(tabPlacement, runCount, maxTabHeight);
        int contentH = tabPane.getHeight() - tabAreaHeight;
        int w = tabPane.getWidth();

        g2.setColor(ColorTheme.get().appBgBase);
        g2.fillRect(0, 0, w, contentH);

        float[] fractions = ColorTheme.get().appGradFractions();
        Color[] colors = ColorTheme.get().appGradColors();
        // Use the full pane dimensions for the gradient so it matches the
        // frame-level gradient exactly (same diagonal, same colour stops).
        g2.setPaint(new LinearGradientPaint(new Point2D.Float(0, 0),
            new Point2D.Float(w, tabPane.getHeight()), fractions, colors));
        g2.fillRect(0, 0, w, contentH);

        g2.dispose();
      }

      //
      // PAINT THE FULL-WIDTH SEPARATOR OVER THE ENTIRE PANE WIDTH
      // This runs after all other painting so it always appears on top
      //
      @Override
      public void paint(Graphics g, javax.swing.JComponent c) {
        super.paint(g, c);
        int tabAreaHeight = calculateTabAreaHeight(JTabbedPane.BOTTOM, runCount, maxTabHeight);
        int separatorY = tabPane.getHeight() - tabAreaHeight - SEPARATOR_HEIGHT;
        g.setColor(ColorTheme.get().textSecondary);
        g.fillRect(0, separatorY, tabPane.getWidth(), SEPARATOR_HEIGHT);
      }
    });

    tabs.setForeground(ColorTheme.get().textPrimary);
    tabs.setBorder(null);
    tabs.setOpaque(false);
    tabs.setBackground(ColorTheme.get().frameTabsTransparent);

    // ── Tab index layout ──────────────────────────────────────────────────────
    // Index 0 : DUMMY (zero-width — not rendered; no longer needs to balance ADMIN)
    // Index 1 : HOME
    // Index 2 : SEARCH
    // Index 3 : HOT HERE
    // Index 4 : GENRES
    // Index 5 : QUEUE
    // Index 6 : ADMIN (zero-width, disabled — reached only via LoginToAdminPanelCard)
    //
    // calculateTabWidth() returns 0 for indices 0 and 6, and
    // min(paneWidth / 5, tabWidth) for the five visible tabs (indices 1–5).
    // In portrait the natural width fills the bar; in landscape the width is
    // capped at tabWidth and getTabAreaInsets() centres the group horizontally.

    tabs.setName(UiComponentNames.FRAME_TABS);

    // Index 0 — invisible dummy (left balancer)
    tabs.addTab("", new JPanel());

    homePanel = buildHomePanel();
    tabs.addTab("HOME", homePanel); // index 1

    searchPanel = buildSearchPanel();
    tabs.addTab("SEARCH", searchPanel); // index 2

    hotHerePanel = buildHotHerePanel();
    tabs.addTab("HOT HERE", hotHerePanel); // index 3

    genrePanel = buildGenresPanel();
    tabs.addTab("GENRES", genrePanel); // index 4

    queuePanel = buildQueuePanel();
    tabs.addTab("QUEUE", queuePanel); // index 5

    // AdminPanel is built eagerly at startup. Its album list no longer renders cover
    // art (single-line text renderer), so constructing it here is cheap and avoids
    // the pause that used to occur the first time an operator toggled into Admin.
    adminPanel = buildAdminPanel();
    tabs.addTab("ADMIN", adminPanel); // index 6

    // Invisible zero-size header for the left dummy tab (index 0)
    JPanel dummyTabHeader = new JPanel();
    dummyTabHeader.setOpaque(false);
    dummyTabHeader.setPreferredSize(new Dimension(0, 0));
    tabs.setEnabledAt(0, false);
    tabs.setTabComponentAt(0, dummyTabHeader);

    tabs.setTabComponentAt(1,
        new JukeboxTabComponent("HOME", "⌂", ColorTheme.get().frameTabAccentHome));
    tabs.setTabComponentAt(2,
        new JukeboxTabComponent("SEARCH", "🔍", ColorTheme.get().frameTabAccentSearch));
    tabs.setTabComponentAt(3,
        new JukeboxTabComponent("HOT HERE", "🔥", ColorTheme.get().frameTabAccentHotHere));
    // The guitar is painted rather than drawn from the U+1F3B8 emoji glyph, which some Linux
    // installs (e.g. Linux Mint with the distribution OpenJDK) have no font for.
    tabs.setTabComponentAt(4, new JukeboxTabComponent("GENRES",
        new GuitarIcon(LayoutTheme.get().tabIconFontSize), ColorTheme.get().textPrimary));
    tabs.setTabComponentAt(5,
        new JukeboxTabComponent("QUEUE", "♫", ColorTheme.get().frameTabAccentQueue));

    // Admin tab is invisible by default — access is gated by LoginToAdminPanelCard.
    // A zero-size transparent component keeps the tab structure intact while hiding it visually.
    tabs.setEnabledAt(6, false);
    JPanel invisibleTabHeader = new JPanel();
    invisibleTabHeader.setOpaque(false);
    invisibleTabHeader.setPreferredSize(new Dimension(0, 0));
    tabs.setTabComponentAt(6, invisibleTabHeader);

    // Start on HOME: the library has not loaded yet, so whether there are enough song statistics
    // for HOT HERE is not known. selectDefaultTab() switches to HOT HERE, if warranted, once the
    // initial data load completes.
    tabs.setSelectedIndex(TAB_INDEX_HOME);

    // Fires on both a user click and a programmatic setSelectedIndex(...) (e.g. the ESC-key
    // handler, the idle-reset handler), so this one listener catches every tab switch regardless
    // of trigger.
    tabs.addChangeListener(e -> {
      int index = tabs.getSelectedIndex();

      if (index != 6) {
        adminVisitAuthorized = false;
      }

      updatePointerForTab(index);

      // Always open the Search tab in its default state (blank query, no results), so a previous
      // search is never shown when the user comes back to it. This runs before the tab is painted,
      // so the old search is never briefly visible.
      if (index == 2 && searchPanel != null) {
        searchPanel.resetToDefaultView();
      }

      String tabName = tabNameForIndex(index);
      if (tabName != null) {
        userActivityService.recordSwingActivity(songLibraryService.getOwnLocationId(),
            UserActivityType.TAB_NAVIGATION, java.util.Map.of("tabIndex", index, "tabName", tabName));
      }
    });

    return tabs;
  }

  /** Returns {@code null} for the invisible dummy (0) and admin (6) tabs. */
  private static String tabNameForIndex(int index) {
    return switch (index) {
      case 1 -> "HOME";
      case 2 -> "SEARCH";
      case 3 -> "HOT HERE";
      case 4 -> "GENRES";
      case 5 -> "QUEUE";
      default -> null;
    };
  }

  private class JukeboxTabComponent extends JPanel {

    private static final long serialVersionUID = 1L;

    private final Color accentColor;

    public JukeboxTabComponent(String title, String iconText, Color accentColor) {
      this(title, iconText, null, accentColor);
    }

    // For tabs whose symbol is painted rather than taken from a font glyph (see GuitarIcon).
    public JukeboxTabComponent(String title, javax.swing.Icon icon, Color accentColor) {
      this(title, null, icon, accentColor);
    }

    private JukeboxTabComponent(String title, String iconText, javax.swing.Icon icon,
        Color accentColor) {

      this.accentColor = accentColor;
      setOpaque(false);
      setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));
      // Vertical padding scales with tabHeight so the icon+label fit without clipping.
      int bv = LayoutTheme.get().tabComponentBorderV;
      setBorder(new EmptyBorder(bv, 0, bv, 0));

      //
      // ICON
      //
      JLabel iconLabel = icon != null ? new JLabel(icon) : new JLabel(iconText);
      iconLabel.setAlignmentX(CENTER_ALIGNMENT);
      iconLabel.setForeground(accentColor);
      iconLabel.setFont(new Font(Font.SANS_SERIF, Font.BOLD, LayoutTheme.get().tabIconFontSize));

      //
      // TEXT
      //
      JLabel textLabel = new JLabel(title);
      textLabel.setAlignmentX(CENTER_ALIGNMENT);
      textLabel.setForeground(accentColor);
      textLabel.setFont(new Font(Font.SANS_SERIF, Font.BOLD, LayoutTheme.get().tabTextFontSize));

      add(iconLabel);
      add(Box.createVerticalStrut(4));
      add(textLabel);
    }

    @Override
    protected void paintComponent(Graphics g) {

      Graphics2D g2 = (Graphics2D) g.create();
      g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

      JTabbedPane pane = (JTabbedPane) SwingUtilities.getAncestorOfClass(JTabbedPane.class, this);
      if (pane != null) {

        int index = pane.indexOfTabComponent(this);
        boolean selected = pane.getSelectedIndex() == index;
        if (selected) {

          //
          // GLOW EFFECT
          //
          g2.setColor(
              new Color(accentColor.getRed(), accentColor.getGreen(), accentColor.getBlue(), 60));

          g2.fillRoundRect(0, 0, getWidth(), getHeight(), 18, 18);
        }
      }

      g2.dispose();

      super.paintComponent(g);
    }
  }



  // ============================================================
  // HOME PANEL
  // ============================================================
  private HomePanel buildHomePanel() {

    return new HomePanel(incrementCreditsKey, creditManager, songLibraryService, songQueueService,
        userActivityService, imageLoader, priorityCostMultiplier, POPULARITY_THRESHOLD_1,
        POPULARITY_THRESHOLD_2, POPULARITY_THRESHOLD_3, albumGridProfile, legacyGridProfile,
        jukeANatorUserInterfaceProperties.isShowLegacyHomeView(),
        song -> showAddSongToQueueCard(song));
  }

  // ============================================================
  // SEARCH PANEL
  // ============================================================
  private SearchPanel buildSearchPanel() {

    return new SearchPanel(incrementCreditsKey, creditManager, songLibraryService, songQueueService,
        userActivityService, imageLoader, priorityCostMultiplier, POPULARITY_THRESHOLD_1,
        POPULARITY_THRESHOLD_2, POPULARITY_THRESHOLD_3, enableTypeAheadSearch, albumGridProfile);
  }

  // ============================================================
  // HOT HERE PANEL
  // ============================================================
  private HotHerePanel buildHotHerePanel() {

    return new HotHerePanel(incrementCreditsKey, creditManager, songLibraryService,
        songQueueService, userActivityService, imageLoader, priorityCostMultiplier,
        POPULARITY_THRESHOLD_1, POPULARITY_THRESHOLD_2, POPULARITY_THRESHOLD_3, albumGridProfile);
  }

  // ============================================================
  // GENRE PANEL
  // ============================================================
  private GenrePanel buildGenresPanel() {

    return new GenrePanel(incrementCreditsKey, creditManager, songLibraryService, songQueueService,
        userActivityService, imageLoader, priorityCostMultiplier, POPULARITY_THRESHOLD_1,
        POPULARITY_THRESHOLD_2, POPULARITY_THRESHOLD_3, albumGridProfile, // album sub-grid (artist
                                                                          // detail within Genres
                                                                          // tab)
        genreGridProfile); // genre-tile grid (top-level genre picker)
  }

  // ============================================================
  // ADMIN PANEL
  // ============================================================
  private AdminPanel buildAdminPanel() {

    return new AdminPanel(this, songLibraryService, songQueueService, songPlayerService,
        locationService, financialLedgerService, userActivityService, creditManager,
        imageLoader, splitSummaryRecipients, dataDir);
  }

  // ============================================================
  // QUEUE PANEL
  // ============================================================
  /**
   * Builds the QUEUE tab. Calling {@link QueuePanel#onShown()} refreshes the list and restarts the
   * countdown.
   */
  private QueuePanel buildQueuePanel() {

    boolean useGenre = songLibraryService != null && songLibraryService.isUseGenre();
    return new QueuePanel(currentQueue, songQueueService, creditManager, imageLoader,
        POPULARITY_THRESHOLD_1, POPULARITY_THRESHOLD_2, POPULARITY_THRESHOLD_3, useGenre);
  }

  // ============================================================
  // TOP PANEL
  // ============================================================
  private JPanel buildTopPanel() {

    JPanel panel = new JPanel(new BorderLayout());
    panel.setOpaque(false);
    // No border of its own: the 10 px top/bottom padding is on the two side boxes (see
    // TOP_PANEL_SIDE_PADDING), so the centre column gets the top bar's full height for the QR code
    // banner. Edge-to-edge: was (10, 20, 10, 20) on this panel.

    //
    // LEFT : CREDITS
    //
    creditsPanel = new JPanel(new BorderLayout(8, 0)); // hgap between logo and credit text
    creditsPanel.setOpaque(true);
    creditsPanel.setBackground(ColorTheme.get().bgFieldDark);
    creditsPanel
        .setBorder(BorderFactory.createMatteBorder(2, 1, 1, 1, ColorTheme.get().textPrimary));
    Dimension sidePanelSize =
        new Dimension(topPanelProfile.creditsPanelW(), topPanelProfile.creditsPanelH());
    creditsPanel.setPreferredSize(sidePanelSize);
    creditsPanel.setName(UiComponentNames.FRAME_CREDITS_PANEL);

    //
    // LOCATION LOGO (same size as Now Playing cover art)
    //
    JLabel locationLogo = new JLabel();
    locationLogo.setHorizontalAlignment(SwingConstants.CENTER);
    locationLogo.setVerticalAlignment(SwingConstants.CENTER);
    locationLogo.setOpaque(true);
    locationLogo.setBackground(ColorTheme.get().frameLocationLogoBg);
    locationLogo
        .setPreferredSize(new Dimension(topPanelProfile.iconSize(), topPanelProfile.iconSize()));
    locationLogo.setBorder(BorderFactory.createLineBorder(ColorTheme.get().coverArtBorder, 1));

    // Operator-configured logo override, e.g. dataDir/images/RockOnThirdLogo.jpg
    ImageIcon logoIcon = null;
    RootFolderEntity ownLibraryRoot = songLibraryService != null
        ? songLibraryService.getSongLibraryRoot(songLibraryService.getOwnLocationId())
        : null;
    if (ownLibraryRoot != null && ownLibraryRoot.getParentLocation() != null) {
      String logoName = ownLibraryRoot.getParentLocation().getLogoName();
      if (logoName != null && !logoName.isBlank()) {
        logoIcon = imageLoader.loadImageFromDataDir(logoName, topPanelProfile.iconSize(),
            topPanelProfile.iconSize());
      }
    }

    // Try JPG first
    if (logoIcon == null) {
      logoIcon = imageLoader.loadImage("locationLogo.jpg", topPanelProfile.iconSize(),
          topPanelProfile.iconSize());
    }

    // Fallback PNG
    if (logoIcon == null) {
      logoIcon = imageLoader.loadImage("locationLogo.png", topPanelProfile.iconSize(),
          topPanelProfile.iconSize());
    }

    if (logoIcon != null) {
      locationLogo.setIcon(logoIcon);
    } else {
      // Fallback text
      locationLogo.setText("★");
      locationLogo.setForeground(ColorTheme.get().textPrimary);
      locationLogo.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 28));
    }

    //
    // CREDITS TEXT (stacked labels, same as before)
    //
    JPanel creditsTextPanel = new JPanel();
    creditsTextPanel.setBackground(ColorTheme.get().bgFieldDark);
    creditsTextPanel.setOpaque(true);
    creditsTextPanel.setLayout(new BoxLayout(creditsTextPanel, BoxLayout.Y_AXIS));

    creditsTitle = new JLabel(creditsLabelPrefix() + creditManager.formatCredits(numCredits));
    creditsTitle.setName(UiComponentNames.FRAME_CREDITS_TITLE);
    creditsTitle.setForeground(ColorTheme.get().frameCreditsTitleColor);
    creditsTitle
        .setFont(new Font(Font.SANS_SERIF, Font.BOLD, LayoutTheme.get().fontSizeCreditTitle));

    JLabel creditDescription = new JLabel(buildCreditsDescription());
    creditDescription.setForeground(ColorTheme.get().textPrimary);
    // Shrunk when the CARD: line is also present -- at the normal size, both lines together
    // clip past the fixed-width credits panel.
    int creditDescFontSize = enableCreditCardProcessing ? LayoutTheme.get().fontSizeCreditDescCard
        : LayoutTheme.get().fontSizeCreditDesc;
    creditDescription.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, creditDescFontSize));

    // Only meaningful when costs are shown in currency; in credit mode each operation's credit cost
    // is already displayed directly, so the disclaimer is omitted.
    boolean showCreditDisclaimer = jukeANatorUserInterfaceProperties.isDisplayCurrencyForCost();

    // Vertical glue above and below the label stack centers it within creditsTextPanel's full
    // height (it stretches to fill creditsPanel's BorderLayout.CENTER slot) instead of leaving it
    // pinned to the top with empty space below.
    creditsTextPanel.add(Box.createVerticalGlue());
    creditsTextPanel.add(creditsTitle);
    creditsTextPanel.add(Box.createVerticalStrut(5));
    creditsTextPanel.add(creditDescription);
    if (enableCreditCardProcessing) {
      JLabel creditCardDescription = new JLabel(buildCreditCardCreditsDescription());
      creditCardDescription.setForeground(ColorTheme.get().textPrimary);
      creditCardDescription.setFont(
          new Font(Font.SANS_SERIF, Font.PLAIN, LayoutTheme.get().fontSizeCreditDescCard));
      creditsTextPanel.add(Box.createVerticalStrut(2));
      creditsTextPanel.add(creditCardDescription);
    }
    if (showCreditDisclaimer) {
      JLabel creditDisclaimer = new JLabel("(Priority plays & queue operations may cost more)");
      creditDisclaimer.setForeground(ColorTheme.get().textSecondary);
      creditDisclaimer.setFont(
          new Font(Font.SANS_SERIF, Font.PLAIN, LayoutTheme.get().fontSizeCreditDisclaimer));
      creditsTextPanel.add(Box.createVerticalStrut(3));
      creditsTextPanel.add(creditDisclaimer);
    }
    creditsTextPanel.add(Box.createVerticalGlue());

    creditsPanel.add(locationLogo, BorderLayout.WEST);
    creditsPanel.add(creditsTextPanel, BorderLayout.CENTER);

    // Clicking the credits panel opens the admin login card.
    creditsPanel.setCursor(KioskCursors.hand());
    creditsPanel.addMouseListener(new java.awt.event.MouseAdapter() {
      @Override
      public void mouseReleased(java.awt.event.MouseEvent e) {
        if (TouchInput.isTap(e))
          showLoginToAdminPanelCard();
      }
    });

    //
    // CENTER : BANNER WITH LOGO
    //
    JPanel bannerPanel = new JPanel(new GridBagLayout());
    bannerPanel.setOpaque(false);

    bannerLabel = new JLabel();
    bannerLabel.setOpaque(false);
    bannerLabel.setHorizontalAlignment(SwingConstants.CENTER);
    bannerLabel.setVerticalAlignment(SwingConstants.CENTER);

    // Loaded at scaled dimensions to fit perfectly within the 100px banner row height constraints
    ImageIcon icon = imageLoader.loadImage("JukeANatorLogo.png", topPanelProfile.logoH() * 3,
        topPanelProfile.logoH());
    Image transparentStrippedImage = ImageLoader.createTransparentImage(icon.getImage(), false, 15);
    jukeANatorLogoIcon = new ImageIcon(transparentStrippedImage);
    bannerLabel.setIcon(jukeANatorLogoIcon);
    bannerPanel.add(bannerLabel);

    // QR code banner: drawn at the top bar's full height (taller than the logo and the credits /
    // Now Playing boxes), its width following the image's own aspect ratio, and scaled down only
    // if that is wider than the centre column. No transparency filter -- the banner's own dark
    // background would be punched out.
    qrBannerIcon = loadQrCodeBanner();
    if (qrBannerIcon == null) {
      log.warn("JukeANatorQrCodeBanner.png could not be loaded; the QR code banner is not shown");
    } else {
      // Sized for the larger of the two images, so swapping them never shifts the layout.
      bannerLabel.setPreferredSize(new Dimension(
          Math.max(jukeANatorLogoIcon.getIconWidth(), qrBannerIcon.getIconWidth()),
          Math.max(jukeANatorLogoIcon.getIconHeight(), qrBannerIcon.getIconHeight())));
    }

    // Tapping the logo shows the QR code banner at once and restarts the interval, so it stays up
    // a full interval before the alternation resumes. Tapping the banner does nothing.
    bannerLabel.addMouseListener(new java.awt.event.MouseAdapter() {
      @Override
      public void mouseReleased(java.awt.event.MouseEvent e) {
        if (TouchInput.isTap(e) && qrCodeBannerEnabled
            && bannerLabel.getIcon() == jukeANatorLogoIcon) {
          bannerLabel.setIcon(qrBannerIcon);
          bannerTimer.restart();
        }
      }
    });
    applyQrCodeBanner(jukeANatorUserInterfaceProperties.isShowQrCodeBanner(),
        jukeANatorUserInterfaceProperties.getQrCodeBannerIntervalSeconds());

    //
    // RIGHT : NOW PLAYING
    //
    nowPlayingPanel = buildNowPlayingPanel();
    JPanel nowPlayingWrapper = new JPanel(new BorderLayout());
    nowPlayingWrapper.setOpaque(false);
    nowPlayingWrapper.setBorder(new EmptyBorder(TOP_PANEL_SIDE_PADDING, 0,
        TOP_PANEL_SIDE_PADDING, 0));
    Dimension wrapperSize =
        new Dimension(topPanelProfile.nowPlayingWrapperW(), topPanelProfile.nowPlayingWrapperH());
    nowPlayingWrapper.setPreferredSize(wrapperSize);
    nowPlayingWrapper.add(nowPlayingPanel, BorderLayout.CENTER);

    // Show Video shares the credits panel's slot (upper-left): whenever a video or karaoke song
    // plays with the video screen currently hidden, this is the way back to it, so it takes
    // priority there over the credits panel in every license mode -- including free play, which
    // otherwise hides this slot entirely, so it still offers a way back to the video.
    showVideoButton = ButtonFactory.createNavigationButton("Show Video");
    showVideoButton.setName(UiComponentNames.FRAME_SHOW_VIDEO_BUTTON);
    showVideoButton.setPreferredSize(new Dimension(topPanelProfile.creditsPanelW(),
        Math.max(44, topPanelProfile.creditsPanelH() * 6 / 10)));
    showVideoButton.setVisible(false);
    showVideoButton.addActionListener(e -> {
      if (videoScreen != null) {
        videoScreen.showVideo();
      }
    });

    JPanel creditsSlot = new JPanel(new GridBagLayout());
    creditsSlot.setOpaque(false);
    creditsSlot.add(creditsPanel);
    creditsSlot.add(showVideoButton);

    creditsWrapper = new JPanel(new BorderLayout());
    creditsWrapper.setOpaque(false);
    creditsWrapper.setBorder(new EmptyBorder(TOP_PANEL_SIDE_PADDING, 0,
        TOP_PANEL_SIDE_PADDING, 0));
    creditsWrapper.add(creditsSlot, BorderLayout.CENTER);

    panel.add(creditsWrapper, BorderLayout.WEST);
    panel.add(bannerPanel, BorderLayout.CENTER);
    panel.add(nowPlayingWrapper, BorderLayout.EAST);

    return panel;
  }

  /**
   * Top and bottom padding, in pixels, around the credits and Now Playing boxes (formerly the whole
   * top panel's border). Must match LayoutTheme's TOP_PANEL_V_PADDING / 2, which sizes the boxes.
   */
  private static final int TOP_PANEL_SIDE_PADDING = 10;

  /** Margin, in pixels, kept on each side of the QR code banner inside the centre column. */
  private static final int QR_BANNER_SIDE_MARGIN = 8;

  /**
   * Loads {@code JukeANatorQrCodeBanner.png} at the top bar's full height ({@code topPanelHeight},
   * 110 px), with the width that keeps the image's own aspect ratio; if that is wider than the top
   * panel's centre column, both are scaled down to fit it. On 1920 x 1080 the centre column is 768
   * px wide and the banner is drawn at 595 x 110, the PNG's own size, so it is not resampled.
   *
   * @return the scaled banner, or null if the image could not be read
   */
  private ImageIcon loadQrCodeBanner() {

    java.net.URL url = getClass().getResource("JukeANatorQrCodeBanner.png");
    if (url == null) {
      return null;
    }
    ImageIcon nativeIcon = new ImageIcon(url);
    int nativeW = nativeIcon.getIconWidth();
    int nativeH = nativeIcon.getIconHeight();
    if (nativeW <= 0 || nativeH <= 0) {
      return null;
    }
    int centerW = screenWidth - 2 * topPanelProfile.creditsPanelW() - 2 * QR_BANNER_SIDE_MARGIN;
    int height = LayoutTheme.get().topPanelHeight;
    int width = (int) Math.round((double) height * nativeW / nativeH);
    if (centerW > 0 && width > centerW) {
      width = centerW;
      height = (int) Math.round((double) width * nativeH / nativeW);
    }
    log.info("QR code banner sized {} x {} (centre column {} px)", width, height, centerW);
    return imageLoader.loadImage("JukeANatorQrCodeBanner.png", width, height);
  }

  private String creditsLabelPrefix() {
    return jukeANatorUserInterfaceProperties.isDisplayCurrencyForCost() ? "BALANCE: " : "CREDITS: ";
  }

  private String buildCreditsDescription() {

    int oneDollarCredits = creditsPerDollar;
    int fiveDollarCredits = (5 * creditsPerDollar) + fiveDollarBonusCredits;
    int tenDollarCredits = (10 * creditsPerDollar) + tenDollarBonusCredits;

    // "plays" reads as "song plays" when the panel is otherwise showing a dollar balance instead
    // of a raw credit count -- "cr" alongside a $ balance would be a confusing mixed unit.
    String unit = jukeANatorUserInterfaceProperties.isDisplayCurrencyForCost() ? " plays" : "cr";
    // Only labeled "CASH:" once a CARD: line is also shown alongside it -- a cash-only kiosk keeps
    // today's unprefixed single line.
    String prefix = enableCreditCardProcessing ? "CASH: " : "";
    return String.format("%s1$=%d%s | 5$=%d%s | 10$=%d%s", prefix, oneDollarCredits, unit,
        fiveDollarCredits, unit, tenDollarCredits, unit);
  }

  /**
   * The card pricing line, listing amounts offered on the card reader's price-list screen
   * ({@link #CARD_LINE_PRICE_DOLLARS}) at the reduced credit-card rate, as awarded by
   * {@link CreditManager#addCreditCardDollar()}.
   */
  private String buildCreditCardCreditsDescription() {

    String unit = jukeANatorUserInterfaceProperties.isDisplayCurrencyForCost() ? " plays" : "cr";
    StringBuilder description = new StringBuilder("CARD: ");
    for (int i = 0; i < CARD_LINE_PRICE_DOLLARS.length; i++) {
      if (i > 0) {
        description.append(" | ");
      }
      int dollars = CARD_LINE_PRICE_DOLLARS[i];
      description.append(dollars).append("$=").append(creditManager.creditCardCreditsFor(dollars))
          .append(unit);
    }
    return description.toString();
  }

  // NOW PLAYING PANEL
  private JPanel buildNowPlayingPanel() {

    JPanel panel = new JPanel(new BorderLayout(10, 0));
    panel.setOpaque(true);
    panel.setBackground(ColorTheme.get().bgFieldDark);
    panel.setBorder(BorderFactory.createMatteBorder(2, 1, 1, 1, ColorTheme.get().textPrimary));

    // Fixed size — always the same whether a song is playing or not.
    // Sized to match the "song playing" state so the center logo never shifts.
    Dimension fixedSize =
        new Dimension(topPanelProfile.nowPlayingPanelW(), topPanelProfile.nowPlayingPanelH());
    panel.setPreferredSize(fixedSize);

    //
    // LEFT : PLAY STATUS (animated GIF / paused icon)
    // When nowPlayingGifW == 0 (e.g. 1024 × 768) the label is hidden so the
    // full panel width is available for the song/artist/album text area.
    //
    boolean showGif = LayoutTheme.get().nowPlayingGifW > 0;
    playStatus.setPreferredSize(
        new Dimension(LayoutTheme.get().nowPlayingGifW, topPanelProfile.iconSize()));
    playStatus.setHorizontalAlignment(SwingConstants.CENTER);
    playStatus.setBorder(null);
    playStatus.setVisible(showGif);

    //
    // CENTER : TEXT PANEL
    // "NOW PLAYING:" label removed — gives the three song info lines room to breathe.
    //
    JPanel textPanel = new JPanel();
    textPanel.setOpaque(false);
    textPanel.setLayout(new BoxLayout(textPanel, BoxLayout.Y_AXIS));

    // Add a little top padding so the text sits centred vertically
    textPanel.setBorder(new EmptyBorder(8, 0, 8, 0));

    songLabel.setForeground(ColorTheme.get().textPrimary);
    songLabel
        .setFont(new Font(Font.SANS_SERIF, Font.PLAIN, LayoutTheme.get().fontSizeNowPlayingSong));

    artistLabel.setForeground(ColorTheme.get().textPrimary);
    artistLabel
        .setFont(new Font(Font.SANS_SERIF, Font.PLAIN, LayoutTheme.get().fontSizeNowPlayingSong));

    albumLabel.setForeground(ColorTheme.get().textSecondary);
    albumLabel
        .setFont(new Font(Font.SANS_SERIF, Font.PLAIN, LayoutTheme.get().fontSizeTrackArtist));

    textPanel.add(Box.createVerticalGlue());
    textPanel.add(songLabel);
    textPanel.add(Box.createVerticalStrut(4));
    textPanel.add(artistLabel);
    textPanel.add(Box.createVerticalStrut(4));
    textPanel.add(albumLabel);
    textPanel.add(Box.createVerticalGlue());

    //
    // RIGHT : COVER ART
    //
    albumArtLabel
        .setPreferredSize(new Dimension(topPanelProfile.iconSize(), topPanelProfile.iconSize()));
    albumArtLabel.setHorizontalAlignment(SwingConstants.CENTER);
    albumArtLabel.setBorder(null);

    panel.add(playStatus, BorderLayout.WEST);
    panel.add(textPanel, BorderLayout.CENTER);
    panel.add(albumArtLabel, BorderLayout.EAST);

    panel.setVisible(false); // hidden until a song starts
    panel.setName(UiComponentNames.FRAME_NOW_PLAYING_PANEL);
    songLabel.setName(UiComponentNames.FRAME_NOW_PLAYING_SONG_LABEL);

    // Clicking anywhere on the Now Playing panel opens the album detail card
    // for the currently-playing song, showing the full track listing.
    panel.setCursor(KioskCursors.hand());
    panel.addMouseListener(new java.awt.event.MouseAdapter() {
      @Override
      public void mouseReleased(java.awt.event.MouseEvent e) {
        if (TouchInput.isTap(e))
          showNowPlayingAlbumCard();
      }
    });

    return panel;
  }



  // FULLSCREEN
  public void showFullscreen() {

    GraphicsDevice gd = GraphicsEnvironment.getLocalGraphicsEnvironment().getDefaultScreenDevice();

    gd.setFullScreenWindow(this);
  }

  /**
   * Raises the frame above every other window and gives it OS keyboard focus, or, if a modal dialog
   * owned by the frame is showing (e.g. the initial "scan file system" dialog), raises that dialog
   * instead. Called at startup, both right after the frame is first made visible and again once the
   * initial data load has completed, independent of the {@code always-on-top} property.
   *
   * <p>
   * On Windows, the foreground-lock rules stop a newly started process from taking the foreground
   * away from the window the user last interacted with — typically the command prompt that
   * launched the application — so a plain {@link #toFront()} often leaves the frame (and the scan
   * dialog) hidden behind that console. Briefly making the frame always-on-top forces it to the top
   * of the z-order, and {@link ForegroundWindowUtil} then works around the foreground lock to
   * activate it. The frame is restored to the configured {@code always-on-top} value afterwards,
   * which leaves it on top without pinning it there.
   *
   * <p>
   * On Linux and macOS this simply calls {@link #toFront()} and {@link #requestFocus()}.
   */
  public void bringToFront() {

    if (!ForegroundWindowUtil.isApplicable()) {
      // Linux/macOS: no foreground lock to work around, and toggling always-on-top on macOS would
      // drop this full-screen window below the display-capture shield. Keep the plain behavior.
      toFront();
      requestFocus();
      return;
    }

    Window modalDialog = findShowingOwnedModalDialog();
    if (modalDialog != null) {
      // Do not toggle the frame's always-on-top state here: un-pinning the frame would also
      // un-pin the dialog it owns (Window#setAlwaysOnTop propagates to owned windows).
      modalDialog.toFront();
      ForegroundWindowUtil.forceToForeground(modalDialog);
      modalDialog.requestFocus();
      return;
    }

    setAlwaysOnTop(true);
    toFront();

    if (!this.alwaysOnTop) {
      setAlwaysOnTop(false);
      // Window#setAlwaysOnTop propagates to owned windows, so un-pinning the frame also un-pinned
      // the screensaver and hibernation overlays. Without this, when always-on-top is false they
      // could appear below another window (e.g. the console) instead of covering the screen.
      repinOverlayWindows();
    }

    ForegroundWindowUtil.forceToForeground(this);
    requestFocus();
  }

  private void repinOverlayWindows() {
    if (screenSaverWindow != null) {
      screenSaverWindow.setAlwaysOnTop(true);
    }
    if (hibernationWindow != null) {
      hibernationWindow.setAlwaysOnTop(true);
    }
    if (videoScreen != null) {
      videoScreen.pinOnTop();
    }
  }

  /**
   * Hides the screensaver, if showing, and hands window activation back to the frame. While idle the
   * screensaver is the active window; hiding it without this lets Windows activate the next window
   * in the z-order, which with always-on-top false can be the console that launched the app.
   */
  private void hideScreenSaver() {
    if (screenSaverWindow == null || !screenSaverWindow.isVisible()) {
      return;
    }
    screenSaverWindow.setVisible(false);
    returnActivationToFrame();
    refreshVideoScreen();
  }

  // ============================================================
  // VIDEOS AND KARAOKE
  // ============================================================

  public void setVideoKaraokePlayback(VideoKaraokePlayback videoKaraokePlayback) {
    this.videoKaraokePlayback = videoKaraokePlayback;
    updateVideoScreen();
  }

  /**
   * Creates or removes the video screen to match the license, the player and the library. Nothing
   * exists for it on a jukebox that plays only music. Called when any of them changes; EDT only.
   */
  private void updateVideoScreen() {

    boolean wanted = videoKaraokePlayback != null && videoKaraokePlayback.isEnabled()
        && !songLibraryService.getVideoKaraokeTypes(songLibraryService.getOwnLocationId())
            .isEmpty();
    if (wanted && videoScreen == null) {
      videoScreen = new VideoScreenController(new VideoScreenHost(), imageLoader);
      videoScreen.setNowPlaying(currentNowPlayingSong);
      videoScreen.setQueue(currentQueue);
      videoKaraokePlayback.setVideoScreen(videoScreen);
    } else if (!wanted && videoScreen != null) {
      videoKaraokePlayback.setVideoScreen(null);
      videoScreen.close();
      videoScreen = null;
    }
  }

  private void refreshVideoScreen() {
    if (videoScreen != null) {
      videoScreen.refresh();
    }
  }

  /** A patron is paying and wants to choose songs, so a video makes way for the main screen. */
  private void showHomeForPayment() {
    if (videoScreen != null) {
      videoScreen.showHome();
    }
  }

  private class VideoScreenHost implements VideoScreenController.Host {

    @Override
    public JFrame frame() {
      return JukeANatorFrame.this;
    }

    @Override
    public boolean isSecondDisplayWanted() {
      return jukeANatorUserInterfaceProperties.isUseSecondDisplayForVideo();
    }

    @Override
    public boolean isCoverBlocked() {
      return contentPanelTabs.getSelectedIndex() == 6 || registrationCardShowing()
          || findShowingOwnedModalDialog() != null
          || (getExtendedState() & java.awt.Frame.ICONIFIED) != 0;
    }

    @Override
    public boolean isHibernating() {
      return hibernationActive;
    }

    @Override
    public boolean isScreenSaverShowing() {
      return screenSaverWindow != null && screenSaverWindow.isVisible();
    }

    @Override
    public ImageIcon screenSaverCover() {
      return screenSaverWindow.getCoverArt();
    }

    @Override
    public void hideScreenSaver() {
      JukeANatorFrame.this.hideScreenSaver();
    }

    @Override
    public SongDto nowPlayingSong() {
      return currentNowPlayingSong;
    }

    @Override
    public void setShowVideoAvailable(boolean available) {
      if (showVideoButton.isVisible() != available) {
        showVideoAvailable = available;
        updateCreditsArea();
      }
    }
  }

  /**
   * Re-activates the frame after a full-screen overlay (screensaver or hibernation) is hidden. A
   * plain toFront() suffices: the hide is triggered either by user input or while this process
   * already owns the foreground, so the Windows foreground lock does not apply.
   */
  private void returnActivationToFrame() {
    toFront();
    requestFocusInWindow();
  }

  private Window findShowingOwnedModalDialog() {
    for (Window owned : getOwnedWindows()) {
      if (owned instanceof java.awt.Dialog dialog && dialog.isModal() && dialog.isShowing()) {
        return dialog;
      }
    }
    return null;
  }

  /** Called by AdminPanel immediately before it iconifies the window. */
  public void setAdminMinimizeRequested(boolean requested) {
    adminMinimizeRequested = requested;
  }

  /**
   * Called once the initial library data has loaded: switches from the startup tab (HOME) to the
   * default tab, unless the user has already moved to another tab.
   */
  public void selectDefaultTab() {

    if (contentPanelTabs.getSelectedIndex() == TAB_INDEX_HOME) {
      contentPanelTabs.setSelectedIndex(defaultTabIndex());
    }
  }

  /**
   * HOT HERE when the library has at least {@link #MIN_SONGS_WITH_PLAYS_FOR_HOT_HERE} played songs,
   * otherwise HOME. Re-evaluated on every call, since play counts grow over time.
   */
  private int defaultTabIndex() {

    try {
      Integer songsWithPlays =
          songLibraryService.getSongsWithPlaysCount(songLibraryService.getOwnLocationId());
      if (songsWithPlays != null && songsWithPlays.intValue() >= MIN_SONGS_WITH_PLAYS_FOR_HOT_HERE) {
        return TAB_INDEX_HOT_HERE;
      }
    } catch (RuntimeException e) {
      log.debug("Could not count songs with plays; defaulting to the HOME tab", e);
    }
    return TAB_INDEX_HOME;
  }

  // HOT HERE
  public void refreshMusicByPopularityResults() {

    hotHerePanel.refreshMusicByPopularityResults();
  }

  // ALBUM LIST (populates HomePanel once data arrives from the background loader)
  public void setAlbums(List<AlbumDto> albums, int artistCount) {

    // JukeANatorEventListener.handleScanFileSystemForSongsEvent calls this synchronously from
    // whatever thread published ScanFileSystemForSongsEvent (the song-scan thread, not the EDT).
    // HomePanel.setAlbums() rebuilds and repaints Swing components -- doing that off the EDT while
    // the EDT is concurrently painting/laying out the same component tree is what produced the
    // garbled/overlapping album-tile text seen right after a first-run scan completes.
    SwingUtilities.invokeLater(() -> {
      homePanel.setAlbums(albums, artistCount);
      adminPanel.setAlbumCount(albums.size());
    });
  }

  // GENRE LIST
  public void setGenres(List<GenreDto> genres) {

    // Same off-EDT hazard as setAlbums() above -- also reached from
    // JukeANatorEventListener.handleScanFileSystemForSongsEvent on the song-scan thread.
    SwingUtilities.invokeLater(() -> {
      genrePanel.setGenres(genres);
      updateVideoScreen();
    });
  }

  // SONG QUEUE LIST
  public void setQueue(List<SongQueueEntryDto> queue) {

    SwingUtilities.invokeLater(() -> {
      currentQueue = queue != null ? queue : new java.util.ArrayList<>();
      adminPanel.setQueue(queue);
      queuePanel.setQueue(currentQueue);
      if (videoScreen != null) {
        videoScreen.setQueue(currentQueue);
      }
    });
  }

  // NOW PLAYING
  public void setNowPlaying(SongDto songDto) {

    SwingUtilities.invokeLater(() -> {
      if (songDto == null) {
        clearNowPlaying();
        return;
      }

      // initializeUi() re-pushes the current song after a library scan; only a real song change
      // should swap the screensaver's cover art.
      boolean songChanged = !songDto.equals(currentNowPlayingSong);

      songLabel.setText(songDto.songName());
      artistLabel.setText(songDto.artistName());
      albumLabel.setText(songDto.albumName());
      albumArtLabel.setIcon(imageLoader.loadFilesystemImage(songDto.coverArtPath(),
          topPanelProfile.iconSize(), topPanelProfile.iconSize()));
      currentNowPlayingSong = songDto;
      homePanel.setNowPlaying(songDto);
      if (videoScreen != null) {
        videoScreen.setNowPlaying(songDto);
      }

      musicPaused = false;

      // ── Make the panel visible BEFORE attaching the animated icon ─────────
      // ImageIcon fires repaint callbacks on the image observer — which is the
      // JLabel (playStatus) itself. If the icon is set while the panel is still
      // hidden, the AWT animation thread may fire imageUpdate() against a
      // component with no valid on-screen bounds. In portrait mode this caused
      // the GIF to paint at stale coordinates that overlapped the AlbumViewCard
      // track listing. Reversing the order ensures the observer always paints
      // into the correct, visible component bounds.
      nowPlayingPanel.setVisible(true);

      // Skip the animated GIF when nowPlayingGifW == 0 (e.g. 1024 × 768) —
      // the label is hidden in that case and loading the GIF would waste memory
      // and risk stale-observer paint artifacts.
      if (LayoutTheme.get().nowPlayingGifW > 0) {
        playStatus.setIcon(imageLoader.loadAnimatedGif("music_playing.gif",
            LayoutTheme.get().nowPlayingGifW, topPanelProfile.iconSize()));
      }

      if (songChanged) {
        refreshScreenSaverIfVisible();
      }
    });
  }

  private void clearNowPlaying() {

    // With an empty queue, SongPlayerServiceImpl publishes AllSongsDonePlayingEvent on every
    // watchdog tick, so this runs repeatedly while nothing is playing. Refreshing the screensaver
    // each time picked a new random cover every few seconds; it should only change when playback
    // actually stops (or when the screensaver's own 30-second move timer fires).
    boolean wasPlaying = currentNowPlayingSong != null;

    songLabel.setText("");
    artistLabel.setText("");
    albumLabel.setText("");
    albumArtLabel.setIcon(null);

    // Null the icon BEFORE hiding the panel so the ImageIcon animation observer
    // stops firing imageUpdate() callbacks. If the panel is hidden first, the
    // observer can still fire and attempt to repaint the label at its last
    // on-screen position, which in portrait mode overlapped the track listing.
    playStatus.setIcon(null);
    musicPaused = false;
    currentNowPlayingSong = null;
    homePanel.setNowPlaying(null);
    if (videoScreen != null) {
      videoScreen.setNowPlaying(null);
    }

    nowPlayingPanel.setVisible(false);

    if (wasPlaying) {
      refreshScreenSaverIfVisible();
    }
  }

  // The screensaver only redraws its cover art when it (re)appears or, if idle,
  // once every MOVE_INTERVAL_MS. Without this hook, starting a new song (or
  // playback stopping) while the screensaver is already up left the old
  // album's cover art on screen instead of following the now-playing song.
  private void refreshScreenSaverIfVisible() {

    if (screenSaverWindow != null && screenSaverWindow.isVisible()) {
      screenSaverWindow.updateContent();
    }
  }

  // ============================================================
  // OVERLAY CARD SYSTEM (replaces former JDialog popups)
  // ============================================================

  private JPanel placeholder() {
    JPanel p = new JPanel();
    p.setOpaque(false);
    return p;
  }

  /**
   * Keeps {@code overlayRoot} and {@code addSongGlassPane} sized to fill
   * {@code mainLayeredPane}, with the glass pane stopping just above the
   * JTabbedPane's tab strip so the tabs always remain visible/clickable while
   * the Add-Song card is showing.
   */
  private void syncOverlayLayerBounds() {
    int w = mainLayeredPane.getWidth();
    int h = mainLayeredPane.getHeight();
    if (w <= 0 || h <= 0) {
      return;
    }
    overlayRoot.setBounds(0, 0, w, h);
    overlayRoot.validate();
    int tabStripHeight = computeTabStripHeight();
    addSongGlassPane.setBounds(0, 0, w, Math.max(0, h - tabStripHeight));
    cardPaymentGlassPane.setBounds(0, 0, w, h);
    cardPaymentGlassPane.validate();
  }

  /**
   * Measures the height of the JTabbedPane's bottom tab strip from its live,
   * already-laid-out geometry, so the Add-Song glass overlay can stop exactly
   * above it on any display mode (landscape, portrait, small-landscape)
   * without hard-coding per-mode pixel values.
   */
  private int computeTabStripHeight() {
    java.awt.Component content = contentPanelTabs.getSelectedComponent();
    int paneHeight = contentPanelTabs.getHeight();
    if (content == null || paneHeight <= 0) {
      // Layout hasn't happened yet — fall back to the theme's nominal tab
      // height so the first paint isn't grossly wrong.
      return LayoutTheme.get().tabHeight;
    }
    int contentBottom = content.getY() + content.getHeight();
    return Math.max(0, paneHeight - contentBottom);
  }

  /** Returns to the TABS card — the previously-active tab/state is preserved as-is. */
  private void hideOverlay() {
    overlayCardLayout.show(overlayRoot, CARD_TABS);
    requestFocusInWindow();
  }

  private void replaceOverlayCard(String name, JPanel newPanel) {
    for (int i = overlayRoot.getComponentCount() - 1; i >= 0; i--) {
      if (name.equals(overlayRoot.getComponent(i).getName())) {
        overlayRoot.remove(i);
        break;
      }
    }
    newPanel.setName(name);
    overlayRoot.add(newPanel, name);
    overlayRoot.revalidate();
  }

  /**
   * Shows the "Add Song to Queue" overlay for the given song. Available from Home, Search, Hot
   * Here, and Genres.
   */
  /**
   * Shows the "Add Song to Queue" overlay for the given song. Available from Home, Search, Hot
   * Here, and Genres.
   *
   * <p>
   * Before displaying the card the service is consulted via
   * {@link SongQueueService#isSongEligibleForQueue}. If the song is currently ineligible the card
   * is still shown, but it opens on its built-in "Song Constraint" panel rather than the normal
   * play-selection panel.
   *
   * <p>
   * The eligibility check runs off the EDT: it waits on the song-queue monitor, which is held
   * across a DB write whenever a song is being added or dequeued. The card is then built and shown
   * back on the EDT. A tap superseded by a newer one before its check returns is dropped.
   */
  public void showAddSongToQueueCard(SongDto song) {

    final int request = ++addSongCardRequest;
    final Integer locationId = songQueueService.getOwnLocationId();

    // ── Eligibility check (normal play = priority 1) ──────────────────────
    // getHighestPriority() returns the next available priority; normal plays
    // always use priority 1, so we pass 1 here as a representative value.
    SwingSecurityUtil.runAsync(() -> {
      String reason;
      try {
        reason = songQueueService.isSongEligibleForQueue(locationId, song.albumId(),
            song.songId(), 1);
      } catch (Exception e) {
        log.error("Unable to check queue eligibility for {}", song.songName(), e);
        reason = "its eligibility could not be checked";
      }
      final String ineligibleReason = reason;
      SwingUtilities.invokeLater(() -> {
        if (request == addSongCardRequest) {
          displayAddSongToQueueCard(song, ineligibleReason);
        }
      });
    });
  }

  /** EDT half of {@link #showAddSongToQueueCard}: builds and shows the card. */
  private void displayAddSongToQueueCard(SongDto song, String reason) {

    if (addSongToQueueCard != null) {
      addSongToQueueCard.teardown();
    }

    // ── Dismiss just hides the glass pane ──────────────────────────────────
    // The card floats above overlayRoot rather than replacing its content, so
    // whatever was visible underneath (the tabs, or a nested overlay such as
    // the now-playing album detail card) is untouched and simply reappears.
    Runnable onDismiss = () -> {
      addSongGlassPane.setVisible(false);
      requestFocusInWindow();
    };

    addSongToQueueCard = new AddSongToQueueCard(song, imageLoader, priorityCostMultiplier,
        songQueueService, () -> currentQueue, creditManager, onDismiss);

    addSongToQueueCard.setOpaque(false);

    // ── Show constraint panel immediately when the song is ineligible ─────
    if (reason != null) {
      addSongToQueueCard.showConstraintPanel(reason);
    }

    addSongGlassPane.removeAll();
    addSongGlassPane.add(addSongToQueueCard);
    syncOverlayLayerBounds();
    addSongGlassPane.setVisible(true);
    addSongGlassPane.revalidate();
    addSongGlassPane.repaint();
    addSongToQueueCard.onShown();
  }

  /**
   * Shows the album detail card (track listing) for the currently-playing song's album. Triggered
   * when the user clicks the Now Playing panel in the top-right corner.
   *
   * <p>
   * The tab index that was active at the moment of the click is captured so that dismissing or
   * timing out the card restores the exact tab the user was on, rather than jumping to a fixed tab.
   */
  private void showNowPlayingAlbumCard() {

    if (currentNowPlayingSong == null || registrationCardShowing())
      return;

    // Fetch the full album (with track listing) for the now-playing song
    AlbumDto full;
    try {
      full = songLibraryService.getAlbumById(songLibraryService.getOwnLocationId(),
          currentNowPlayingSong.albumId());
    } catch (Exception e) {
      return; // cannot show detail without album data
    }

    // Capture the tab index to restore when the card is dismissed
    final int returnTabIndex = contentPanelTabs.getSelectedIndex();

    // TabNavigator whose popToRoot restores the previously-active tab
    TabNavigator navigator = new TabNavigator() {
      @Override
      public void popToRoot() {
        nowPlayingAlbumCard = null;
        hideOverlay();
        contentPanelTabs.setSelectedIndex(returnTabIndex);
      }

      @Override
      public void pushAlbumDetail(AlbumDto album) {
        // Not reachable from this card — songs within the album open the
        // AddSongToQueue card directly via JukeANatorFrame#showAddSongToQueueCard.
      }
    };

    nowPlayingAlbumCard = new AlbumDetailCard(JukeANatorFrame.this, full, imageLoader,
        songQueueService, priorityCostMultiplier, POPULARITY_THRESHOLD_1, POPULARITY_THRESHOLD_2,
        POPULARITY_THRESHOLD_3, navigator, creditManager, incrementCreditsKey);
    nowPlayingAlbumCard.setOpaque(false);

    replaceOverlayCard(CARD_NOW_PLAYING_ALBUM, nowPlayingAlbumCard);
    overlayCardLayout.show(overlayRoot, CARD_NOW_PLAYING_ALBUM);
  }

  /**
   * Shows the Edit Album overlay. Used only by AdminPanel.
   * 
   * @param selectedAlbum
   * @param invalidAlbumsList
   */
  public void showEditAlbumCard(AlbumDto selectedAlbum, List<AlbumDto> invalidAlbumsList) {

    if (editAlbumCard == null) {
      editAlbumCard = new EditAlbumCard(songLibraryService, selectedAlbum, invalidAlbumsList,
          this::hideOverlay);
      replaceOverlayCard(CARD_EDIT_ALBUM, editAlbumCard);
    } else {
      editAlbumCard.editAlbum(selectedAlbum, invalidAlbumsList);
    }

    overlayCardLayout.show(overlayRoot, CARD_EDIT_ALBUM);
  }

  /** Enables the Admin screen's Rip CD button. */
  public void setCdRipperService(CdRipperService cdRipperService) {
    this.cdRipperService = cdRipperService;
  }

  /**
   * Shows the Rip CD wizard. A rip still in progress is shown as it was left.
   *
   * @param onLibraryChanged called on the event thread after an album has been added
   * @return false if ripping is not available on this instance
   */
  public boolean showRipCdCard(Runnable onLibraryChanged) {

    if (cdRipperService == null) {
      return false;
    }
    if (ripCdCard == null) {
      ripCdCard = new RipCdCard(cdRipperService, songLibraryService, this::hideOverlay,
          onLibraryChanged);
      replaceOverlayCard(CARD_RIP_CD, ripCdCard);
    }
    ripCdCard.open();
    overlayCardLayout.show(overlayRoot, CARD_RIP_CD);
    overlayRoot.revalidate();
    overlayRoot.repaint();
    return true;
  }

  /** Enables the Admin screen's Settings button (and the first-run settings screen). */
  public void setSettingsManager(ApplicationSettingsManager settingsManager) {
    this.settingsManager = settingsManager;
  }

  /**
   * Shows the Settings overlay (application.yml settings, one tab per section), refreshed with the
   * current values.
   *
   * @param firstRun shows the first-time-setup welcome text
   * @return false if settings editing is not available on this instance
   */
  public boolean showSettingsCard(boolean firstRun) {

    if (settingsManager == null) {
      return false;
    }
    if (settingsCard == null) {
      settingsCard = new SettingsCard(settingsManager, this::hideOverlay,
          this::applySavedUiSettings);
      replaceOverlayCard(CARD_SETTINGS, settingsCard);
    }
    settingsCard.reload(firstRun);
    overlayCardLayout.show(overlayRoot, CARD_SETTINGS);
    syncOverlayLayerBounds();
    overlayRoot.revalidate();
    overlayRoot.repaint();
    log.info("Settings screen shown{}", firstRun ? " (first run)" : "");
    return true;
  }

  /** Applies the saved settings that the frame itself can change without a restart. */
  private void applySavedUiSettings(SettingsSaveResult result) {
    if (settingsManager != null) {
      Map<String, Object> values = settingsManager.currentValues();
      Object onTop = values.get("user-interface.always-on-top");
      applyAlwaysOnTop(Boolean.TRUE.equals(onTop));
      refreshVideoScreen();
      Object interval = values.get("user-interface.qr-code-banner-interval-seconds");
      applyQrCodeBanner(Boolean.TRUE.equals(values.get("user-interface.show-qr-code-banner")),
          interval instanceof Number n ? n.intValue()
              : jukeANatorUserInterfaceProperties.getQrCodeBannerIntervalSeconds());
    }
  }

  /**
   * Starts or stops the alternation of the centre JukeANator logo with the QR code banner
   * ({@code user-interface.show-qr-code-banner} and {@code qr-code-banner-interval-seconds}). Always
   * shows the logo first; while enabled, the logo and the banner each stay up for one interval.
   * Called when the top panel is built and when the Settings screen is saved. EDT only.
   */
  private void applyQrCodeBanner(boolean enabled, int intervalSeconds) {

    if (bannerLabel == null) {
      return;
    }
    if (bannerTimer != null) {
      bannerTimer.stop();
    }
    qrCodeBannerEnabled = enabled && qrBannerIcon != null;
    bannerLabel.setIcon(jukeANatorLogoIcon);
    bannerLabel.setCursor(qrCodeBannerEnabled ? KioskCursors.hand() : null);
    if (!qrCodeBannerEnabled) {
      return;
    }
    int delayMs = Math.max(1, intervalSeconds) * 1000;
    if (bannerTimer == null) {
      bannerTimer = new javax.swing.Timer(delayMs,
          e -> bannerLabel.setIcon(
              bannerLabel.getIcon() == jukeANatorLogoIcon ? qrBannerIcon : jukeANatorLogoIcon));
      bannerTimer.setRepeats(true);
    }
    bannerTimer.setDelay(delayMs);
    bannerTimer.setInitialDelay(delayMs);
    bannerTimer.start();
    log.info("QR code banner alternating with the logo every {} seconds", intervalSeconds);
  }

  /**
   * Shows the Settings screen once the startup license prompts (agreement, registration, missing
   * customer/location name) have all been closed -- used on a brand-new install. Called right
   * after those prompts were started.
   */
  public void showSettingsCardAfterLicensePrompts() {

    afterLicensePrompts = () -> showSettingsCard(true);
    if (licenseService == null) {
      runAfterLicensePrompts();
    }
  }

  /**
   * Runs (once) the action registered by {@link #showSettingsCardAfterLicensePrompts}, if any.
   * Called wherever the startup license prompt chain ends, and only when no prompt is showing.
   */
  private void runAfterLicensePrompts() {

    if (afterLicensePrompts == null || registrationCardShowing()) {
      return;
    }
    Runnable action = afterLicensePrompts;
    afterLicensePrompts = null;
    SwingUtilities.invokeLater(action);
  }

  /**
   * Shows the Admin Login overlay when the user clicks the Credits panel.
   *
   * <p>
   * On successful authentication, the Admin panel is selected directly — the Admin tab remains
   * invisible at all times so it cannot be reached without logging in. On Cancel or timeout the
   * overlay is dismissed and the previously active tab / state is preserved.
   */
  /**
   * Enables license enforcement of the payment inputs and the License admin screen. Without a
   * license service (GUI tests) payment inputs stay enabled.
   */
  public void setLicenseService(LicenseService licenseService) {
    this.licenseService = licenseService;
    if (adminPanel != null) {
      adminPanel.setLicenseService(licenseService, this::showRegistrationCard);
    }
    applyLicenseMode();
  }

  /**
   * Switches between commercial mode and free-play mode to match the current license. Commercial
   * mode (a Commercial license with the Commercial Use section accepted, or no license service at
   * all, as in GUI tests and on master) shows the credits panel and keeps the ADMIN tab hidden
   * behind the login card. Free-play mode (Free/Trial, Lite, Professional) hides the credits panel,
   * shows ADMIN as an ordinary tab and makes every play free. Safe to call from any thread, and
   * again whenever the license changes.
   */
  public void applyLicenseMode() {
    if (!SwingUtilities.isEventDispatchThread()) {
      SwingUtilities.invokeLater(this::applyLicenseMode);
      return;
    }
    updateVideoScreen();
    boolean freePlay = licenseService != null && !licenseService.isCommercialModeEnabled();
    if (freePlay == freePlayMode && creditManager.isFreePlay() == freePlay) {
      return;
    }
    freePlayMode = freePlay;
    creditManager.setFreePlay(freePlay);
    log.info("Jukebox mode: {}", freePlay ? "free play (non-commercial license)" : "commercial");

    updateCreditsArea();

    if (contentPanelTabs != null && contentPanelTabs.getTabCount() > 6) {
      if (freePlay) {
        contentPanelTabs.setEnabledAt(6, true);
        contentPanelTabs.setTabComponentAt(6,
            new JukeboxTabComponent("ADMIN", "⚙", ColorTheme.get().accentViolet));
      } else {
        // Leaving free play: the Admin screen is password protected again. An Admin visit that did
        // not rely on free play (login, Escape bypass, first-time scan) stays open until the
        // operator leaves it.
        if (contentPanelTabs.getSelectedIndex() == 6 && !adminVisitAuthorized) {
          contentPanelTabs.setSelectedIndex(TAB_INDEX_HOME);
        }
        contentPanelTabs.setEnabledAt(6, false);
        JPanel invisibleTabHeader = new JPanel();
        invisibleTabHeader.setOpaque(false);
        invisibleTabHeader.setPreferredSize(new Dimension(0, 0));
        contentPanelTabs.setTabComponentAt(6, invisibleTabHeader);
      }
      contentPanelTabs.revalidate();
      contentPanelTabs.repaint();
    }
    getContentPane().revalidate();
    getContentPane().repaint();
  }

  /** True on a free-play (non-commercial) jukebox; see {@link #applyLicenseMode()}. */
  public boolean isFreePlayMode() {
    return freePlayMode;
  }

  /**
   * Decides what the credits panel's slot (upper-left) shows: the credits panel in commercial
   * mode, the Show Video button while a video or karaoke song plays off-screen, or, in free play
   * with no video playing, nothing at all. Show Video wins over credits whenever both would
   * otherwise want the slot, and -- unlike credits, which free play always hides -- it also opens
   * up the slot during free play, since that is still a jukebox that may be playing a video.
   * Called whenever either input changes: {@link #applyLicenseMode()} and
   * {@code VideoScreenHost.setShowVideoAvailable}.
   */
  private void updateCreditsArea() {
    if (creditsWrapper == null) {
      return;
    }
    showVideoButton.setVisible(showVideoAvailable);
    creditsPanel.setVisible(!freePlayMode && !showVideoAvailable);
    creditsWrapper.setVisible(!freePlayMode || showVideoAvailable);
  }

  /**
   * Shows or hides the GENRES tab (index 4) to match whether the library currently has any usable
   * genre grouping ({@code songLibraryService.isUseGenre()}). Safe to call from any thread, and
   * again whenever the library is (re)loaded -- see {@code JukeANatorEventListener.initializeUi()}
   * and {@code JukeANatorUserInterfaceApplication.loadInitialData()}, which call this alongside
   * their own {@code setGenres(...)} refresh.
   */
  public void applyGenreVisibility() {
    if (!SwingUtilities.isEventDispatchThread()) {
      SwingUtilities.invokeLater(this::applyGenreVisibility);
      return;
    }
    boolean useGenre = songLibraryService == null || songLibraryService.isUseGenre();
    if (useGenre == useGenreMode) {
      return;
    }
    useGenreMode = useGenre;

    if (contentPanelTabs != null && contentPanelTabs.getTabCount() > 4) {
      if (useGenre) {
        contentPanelTabs.setEnabledAt(4, true);
        contentPanelTabs.setTabComponentAt(4, new JukeboxTabComponent("GENRES",
            new GuitarIcon(LayoutTheme.get().tabIconFontSize), ColorTheme.get().textPrimary));
      } else {
        if (contentPanelTabs.getSelectedIndex() == 4) {
          contentPanelTabs.setSelectedIndex(TAB_INDEX_HOME);
        }
        contentPanelTabs.setEnabledAt(4, false);
        JPanel invisibleTabHeader = new JPanel();
        invisibleTabHeader.setOpaque(false);
        invisibleTabHeader.setPreferredSize(new Dimension(0, 0));
        contentPanelTabs.setTabComponentAt(4, invisibleTabHeader);
      }
      contentPanelTabs.revalidate();
      contentPanelTabs.repaint();
    }
    getContentPane().revalidate();
    getContentPane().repaint();
  }

  /** True when the library currently has any usable genre grouping; see {@link #applyGenreVisibility()}. */
  public boolean isUseGenreMode() {
    return useGenreMode;
  }

  /** True when the ADMIN tab can be selected directly (free play); call on the EDT. */
  public boolean isAdminTabSelectable() {
    return contentPanelTabs != null && contentPanelTabs.getTabCount() > 6
        && contentPanelTabs.isEnabledAt(6);
  }

  /**
   * Tells the operator that the Free/Trial play limit for this run has been reached, stops the
   * music and exits once the message is acknowledged (or after 30 seconds).
   */
  public void showPlayLimitReachedAndExit(int maxPlaysPerRun) {
    if (!SwingUtilities.isEventDispatchThread()) {
      SwingUtilities.invokeLater(() -> showPlayLimitReachedAndExit(maxPlaysPerRun));
      return;
    }
    if (playLimitShown) {
      return;
    }
    playLimitShown = true;

    SwingSecurityUtil.runAsync(() -> {
      try {
        songPlayerService.lockQueue(songLibraryService.getOwnLocationId());
      } catch (Exception e) {
        log.warn("Could not stop playback at the play limit", e);
      }
    });

    hideScreenSaver();
    String message = String.format("The Free/Trial license allows %,d song plays each time "
        + "JukeANator is started, and that limit has been reached.%n%nJukeANator will now close. "
        + "You may start it again, or purchase a license at jukeanator.com to remove this limit.",
        maxPlaysPerRun);
    javax.swing.JOptionPane pane = new javax.swing.JOptionPane(message,
        javax.swing.JOptionPane.INFORMATION_MESSAGE);
    javax.swing.JDialog dialog = pane.createDialog(this, "Free/Trial Play Limit Reached");
    dialog.setModal(true);
    javax.swing.Timer autoClose = new javax.swing.Timer(30_000, e -> dialog.dispose());
    autoClose.setRepeats(false);
    autoClose.start();
    dialog.setVisible(true);
    autoClose.stop();
    log.info("Exiting: Free/Trial play limit of {} reached", maxPlaysPerRun);
    System.exit(0);
  }

  /**
   * Shows a subscription reminder (see {@link SubscriptionReminder}) that does not block the
   * jukebox and closes by itself after {@link SubscriptionReminder#AUTO_DISMISS}. Returns false,
   * so the reminder retries, while a licensing screen is up. Writes nothing.
   */
  public boolean showSubscriptionReminder(LicenseStatus status) {
    if (registrationCardShowing()) {
      return false;
    }
    if (subscriptionReminderDialog != null && subscriptionReminderDialog.isShowing()) {
      return true;
    }
    hideScreenSaver();
    boolean expired = !status.warning();
    String title = status.gracePeriod() ? "Subscription Expired - Action Required"
        : expired ? "Subscription Expired" : "Subscription Notice";
    int type = status.gracePeriod() || expired ? javax.swing.JOptionPane.ERROR_MESSAGE
        : javax.swing.JOptionPane.WARNING_MESSAGE;
    String text = status.message().replace("&", "&amp;").replace("<", "&lt;")
        .replace(">", "&gt;");
    javax.swing.JOptionPane pane = new javax.swing.JOptionPane(
        "<html><body style='width: 420px'>" + text + "</body></html>", type);
    javax.swing.JDialog dialog = pane.createDialog(this, title);
    dialog.setModal(false);
    javax.swing.Timer autoClose = new javax.swing.Timer(
        (int) SubscriptionReminder.AUTO_DISMISS.toMillis(), e -> dialog.dispose());
    autoClose.setRepeats(false);
    pane.addPropertyChangeListener(javax.swing.JOptionPane.VALUE_PROPERTY, e -> dialog.dispose());
    dialog.addWindowListener(new java.awt.event.WindowAdapter() {
      @Override
      public void windowClosed(java.awt.event.WindowEvent e) {
        autoClose.stop();
      }
    });
    subscriptionReminderDialog = dialog;
    autoClose.start();
    dialog.setVisible(true);
    log.info("Subscription reminder shown ({}): {}", status.messageCode(), status.message());
    return true;
  }

  /**
   * Payment inputs (bill acceptor, card reader) only operate in commercial mode. A pulse arriving
   * otherwise is ignored (logged at most once a minute), as in the legacy application.
   */
  private boolean paymentsLicensed(String source) {
    if (licenseService == null) {
      return true;
    }
    boolean commercial = licenseService.isCommercialEnabled();
    if (licenseService.isCommercialModeEnabled()) {
      return true;
    }
    long now = System.currentTimeMillis();
    if (now - lastUnlicensedPaymentLogMillis > 60_000L) {
      lastUnlicensedPaymentLogMillis = now;
      if (!commercial) {
        log.warn("Ignoring {} pulse: no commercial license is active ({})", source,
            licenseService.getStatus().describe());
      } else {
        log.warn("Ignoring {} pulse: the Commercial Use section of the license agreement has not"
            + " been accepted", source);
      }
    }
    return false;
  }

  /**
   * True while the registration card or a license-detail prompt is on screen. They close only
   * through their own buttons, so nothing else may replace or hide them meanwhile.
   */
  private boolean registrationCardShowing() {
    return (registrationCard != null && registrationCard.isShowing())
        || (licenseDetailCard != null && licenseDetailCard.isShowing())
        || (licenseAgreementCard != null && licenseAgreementCard.isShowing());
  }

  /**
   * Shows the license agreement when it still needs accepting, then runs {@code then} (on the
   * EDT). The whole agreement is shown when the current version was never accepted; only the
   * Commercial Use acknowledgement when it was, but a commercial tier is now licensed and that
   * section was not. Declining the whole agreement exits; declining the commercial section
   * continues with payment inputs disabled. Without a license service (GUI tests, master) it just
   * runs {@code then}.
   */
  public void showLicenseAgreementIfNeeded(Runnable then) {
    if (licenseService == null) {
      then.run();
      return;
    }
    LicenseAgreementCard.Mode mode = null;
    if (!licenseService.isAgreementAccepted()) {
      mode = LicenseAgreementCard.Mode.GENERAL;
    } else if (licenseService.getStatus().licensedTier().isCommercial()
        && !licenseService.isCommercialAgreementAccepted()) {
      mode = LicenseAgreementCard.Mode.COMMERCIAL;
    }
    if (mode == null) {
      then.run();
      return;
    }
    LicenseAgreementCard.Mode shown = mode;
    licenseAgreementCard = new LicenseAgreementCard(licenseService, shown,
        /* onAccepted */ () -> {
          hideOverlay();
          // Accepting the Commercial Use section switches a Commercial license to commercial mode
          applyLicenseMode();
          then.run();
        },
        /* onDeclined */ () -> {
          if (shown == LicenseAgreementCard.Mode.GENERAL) {
            log.info("License agreement declined: exiting");
            System.exit(0);
          }
          hideOverlay();
          applyLicenseMode();
          then.run();
        });
    replaceOverlayCard(CARD_LICENSE_AGREEMENT, licenseAgreementCard);
    overlayCardLayout.show(overlayRoot, CARD_LICENSE_AGREEMENT);
    syncOverlayLayerBounds();
    overlayRoot.revalidate();
    overlayRoot.repaint();
    requestFocusInWindow();
    log.info("License agreement shown ({} mode)", shown);
  }

  /**
   * Licensed instances need {@code license.customer-name} and {@code license.location-name}. The
   * customer name is first requested from the license server ({@code getcustomername}, the only
   * legacy command that returns customer details; no command returns a location). Whatever is
   * still missing is then asked for, one prompt at a time, and saved to the external config.
   * Unlicensed (trial) instances have no customer, so nothing is asked.
   */
  public void showMissingLicenseDetails() {
    if (licenseService == null || licenseService.getStatus().isTrial()) {
      runAfterLicensePrompts();
      return;
    }
    SwingSecurityUtil.runAsync(licenseService::refreshCustomerName)
        .thenRun(() -> SwingUtilities.invokeLater(this::promptNextMissingLicenseDetail))
        .exceptionally(t -> {
          log.warn("Could not check the license details", t);
          SwingUtilities.invokeLater(this::promptNextMissingLicenseDetail);
          return null;
        });
  }

  private void promptNextMissingLicenseDetail() {
    LicenseDetailPromptCard.Detail next = null;
    if (licenseService.getCustomerName() == null) {
      next = LicenseDetailPromptCard.Detail.CUSTOMER_NAME;
    } else if (licenseService.getLocationName() == null) {
      next = LicenseDetailPromptCard.Detail.LOCATION_NAME;
    }
    if (next != null && !registrationCardShowing()) {
      showLicenseDetailCard(next);
    } else if (next == null) {
      runAfterLicensePrompts();
    }
  }

  private void showLicenseDetailCard(LicenseDetailPromptCard.Detail asked) {
    if (licenseDetailCard != null) {
      licenseDetailCard.dismiss();
    }
    licenseDetailCard = new LicenseDetailPromptCard(licenseService, asked,
        () -> SwingUtilities.invokeLater(() -> {
          licenseDetailCard.dismiss();
          hideOverlay();
          // Skipping the customer name still asks for the location; skipping ends the round.
          if (asked == LicenseDetailPromptCard.Detail.CUSTOMER_NAME
              && licenseService.getLocationName() == null) {
            showLicenseDetailCard(LicenseDetailPromptCard.Detail.LOCATION_NAME);
          } else {
            runAfterLicensePrompts();
          }
        }));
    replaceOverlayCard(CARD_LICENSE_DETAIL, licenseDetailCard);
    overlayCardLayout.show(overlayRoot, CARD_LICENSE_DETAIL);
    syncOverlayLayerBounds();
    overlayRoot.revalidate();
    overlayRoot.repaint();
    requestFocusInWindow();
    log.info("License detail prompt shown: {}", asked);
  }

  /** Shows the licensing card (register, import a license file, or try unlicensed). */
  public void showRegistrationCard() {
    if (licenseService == null) {
      return;
    }
    if (registrationCard != null) {
      registrationCard.dismiss();
    }
    registrationCard = new RegistrationCard(licenseService, licenseService.getCustomerEmail(),
        licenseService.getLocationName(), () -> SwingUtilities.invokeLater(() -> {
          if (registrationCard != null) {
            registrationCard.dismiss();
          }
          hideOverlay();
          // A newly installed commercial license needs the Commercial Use acknowledgement; then
          // ask for any customer / location name the license server could not supply.
          showLicenseAgreementIfNeeded(this::showMissingLicenseDetails);
        }));
    replaceOverlayCard(CARD_REGISTRATION, registrationCard);
    overlayCardLayout.show(overlayRoot, CARD_REGISTRATION);
    syncOverlayLayerBounds();
    overlayRoot.revalidate();
    overlayRoot.repaint();
    // The card reads the physical keyboard through a KeyEventDispatcher, which needs this window
    // to hold keyboard focus.
    requestFocusInWindow();
    log.info("Registration screen shown (overlay {}x{}, card visible={})", overlayRoot.getWidth(),
        overlayRoot.getHeight(), registrationCard.isVisible());
  }

  public void showLoginToAdminPanelCard() {

    if (registrationCardShowing()) {
      return;
    }

    if (loginToAdminPanelCard != null) {
      loginToAdminPanelCard.dismiss();
    }

    loginToAdminPanelCard = new LoginToAdminPanelCard(songLibraryService,
        /* onSuccess */ this::enterAdminPanelFromOverlay, /* onDismiss */ this::hideOverlay,
        /* onMustChangePassword */ this::showForcePasswordChangeCard);

    loginToAdminPanelCard.setOpaque(false);

    replaceOverlayCard(CARD_LOGIN, loginToAdminPanelCard);
    overlayCardLayout.show(overlayRoot, CARD_LOGIN);
    loginToAdminPanelCard.onShown();
    // The card reads the physical keyboard through a KeyEventDispatcher, which needs this window
    // to hold keyboard focus.
    requestFocusInWindow();
  }

  /**
   * Shown instead of the Admin panel when {@link LoginToAdminPanelCard} reports that the account
   * logged in with the first-use default password -- the operator must choose a new one before
   * Admin access is granted.
   */
  public void showForcePasswordChangeCard(String accountName) {

    if (registrationCardShowing()) {
      return;
    }

    if (forcePasswordChangeCard != null) {
      forcePasswordChangeCard.dismiss();
    }

    forcePasswordChangeCard = new ForcePasswordChangeCard(songLibraryService, accountName,
        /* onSuccess */ this::enterAdminPanelFromOverlay, /* onDismiss */ this::hideOverlay);

    forcePasswordChangeCard.setOpaque(false);

    replaceOverlayCard(CARD_FORCE_PASSWORD_CHANGE, forcePasswordChangeCard);
    overlayCardLayout.show(overlayRoot, CARD_FORCE_PASSWORD_CHANGE);
    forcePasswordChangeCard.onShown();
    // The card reads the physical keyboard through a KeyEventDispatcher, which needs this window
    // to hold keyboard focus.
    requestFocusInWindow();
  }

  /** Hides whichever overlay is showing and switches to the Admin panel, as a successful login does. */
  private void enterAdminPanelFromOverlay() {
    SwingUtilities.invokeLater(() -> {
      hideOverlay();

      // Capture the screen they were looking at before the login overlay took over
      preAdminTabIndex = contentPanelTabs.getSelectedIndex();

      // Switch to the Admin panel without making the tab visible or enabled —
      // the tab header stays permanently hidden so it cannot be clicked directly.
      openAuthorizedAdminVisit();
    });
  }

  /**
   * True if {@code c} is a configured payment key: the bill-acceptor key, or the card-reader key
   * when card processing is enabled (either case, matching {@link #bindKeyCaseInsensitive}).
   * Screens that read the physical keyboard while patrons use the jukebox let these through so a
   * bill or card pulse is never swallowed as typed text.
   */
  boolean isPaymentKey(char c) {
    char typed = Character.toLowerCase(c);
    return typed == Character.toLowerCase(incrementCreditsKey) || (enableCreditCardProcessing
        && typed == Character.toLowerCase(incrementCreditsCreditCardReaderKey));
  }

  /**
   * True while a card floats above the tabs (Add Song to Queue, or the card-payment confirmation),
   * covering whatever tab is underneath.
   */
  boolean floatingOverlayShowing() {
    return addSongGlassPane.isVisible() || cardPaymentGlassPane.isVisible();
  }

  /**
   * Switches directly to the Admin panel and opens its "scan file system" directory picker,
   * bypassing the normal Admin login. Called once at startup by
   * {@link com.djt.jukeanator_engine.ui.JukeANatorUserInterfaceApplication#launch()} when
   * {@code SongLibraryService#isInitialLibraryScanNeeded()} reports that there is no usable song
   * library (e.g. a fresh install, or a library with no albums) — this is the app itself asking for
   * a music folder, not
   * an operator-initiated Admin visit, so no credentials are required. Cancelling the directory
   * picker, or the resulting scan from its progress overlay, exits the application, as there is no
   * library to fall back on.
   */
  public void promptForInitialLibraryScan() {

    preAdminTabIndex = contentPanelTabs.getSelectedIndex();
    openAuthorizedAdminVisit();
    adminPanel.showScanFileSystemDialog(true);
  }

  /**
   * Selects the Admin panel for a visit that does not depend on free play (login, Escape bypass,
   * first-time scan), so {@link #applyLicenseMode()} leaves it open when commercial mode starts.
   */
  private void openAuthorizedAdminVisit() {
    contentPanelTabs.setSelectedIndex(6);
    adminVisitAuthorized = true;
  }

  /**
   * Like {@link #promptForInitialLibraryScan()}, but scans a known music folder without asking:
   * used at startup when a legacy install was migrated and its {@code ScanPaths} folder exists.
   * Cancelling the scan exits the application, as there is no library to fall back on.
   */
  public void startInitialLibraryScan(String scanPath) {

    preAdminTabIndex = contentPanelTabs.getSelectedIndex();
    openAuthorizedAdminVisit();
    adminPanel.startScan(scanPath, true);
  }

  // TOGGLE MUSIC PLAY STATE ICON
  public void toggleMusicPlayStateIcon() {

    SwingUtilities.invokeLater(() -> {

      //
      // If nothing is playing, remain blank
      //
      if (songLabel.getText() == null || songLabel.getText().isBlank()) {

        playStatus.setIcon(null);
        return;
      }

      musicPaused = !musicPaused;

      if (LayoutTheme.get().nowPlayingGifW <= 0) {
        // GIF label is hidden on this display size — nothing to update.
        return;
      }

      if (musicPaused) {
        // Static PNG — loadClasspathImage is fine here; getScaledInstance works
        // correctly for single-frame images and the result is safely cacheable.
        playStatus.setIcon(imageLoader.loadClasspathImage("music_paused.png",
            topPanelProfile.iconSize(), topPanelProfile.iconSize(), Image.SCALE_DEFAULT));
      } else {
        // Animated GIF — must use loadAnimatedGif to preserve all frames and
        // to obtain a fresh ImageIcon instance whose observer is bound to the
        // currently-visible playStatus label (see setNowPlaying for details).
        // Dimensions must match the label's preferredSize to avoid clipping.
        playStatus.setIcon(imageLoader.loadAnimatedGif("music_playing.gif",
            LayoutTheme.get().nowPlayingGifW, topPanelProfile.iconSize()));
      }
    });
  }
}
