package com.djt.jukeanator_engine.ui.config;

import java.math.BigDecimal;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties(prefix = "user-interface")
public class JukeANatorUserInterfaceProperties {

  private boolean alwaysOnTop = false;
  
  //
  // SCREEN SAVER
  // 
  private boolean enableScreenSaver = true;

  // Videos and karaoke are shown on the second display, if there is one
  private boolean useSecondDisplayForVideo = true;
  
  //
  // HIBERNATION
  //  
  private boolean enableHibernation = false;
  private int hibernateBegin = 3; // In 24 hour/military time (e.g. 3:00 hours is 3:00AM) Only used when enableHibernation is true
  private int hibernateEnd = 10; // In 24 hour/military time (e.g. 10:00 hours is 10:00AM) Only used when enableHibernation is true  

  //
  // CREDIT CONFIGURATION
  //
  private char incrementCreditsKey = 'a';
  private char incrementCreditsCreditCardReaderKey = 'b';
  // Local hardware toggle (not synced via PricingConfig/LocationEntity) -- the credit-card-reader
  // key stays inert until an operator opts a given terminal in.
  private boolean enableCreditCardProcessing = false;
  private int numCredits = 6;
  private int priorityCostMultiplier = 2;
  private int creditsPerDollar = 3;
  private int fiveDollarBonusCredits = 3;
  private int tenDollarBonusCredits = 10;
  // Every Web/Mobile UI cost is the equivalent JFC/Swing cost multiplied by this value -- the
  // "convenience surcharge" for not walking up to the physical kiosk. At 1, Web/Mobile costs
  // exactly match JFC/Swing.
  private int webCostMultiplier = 2;
  // Card-reader credits = bill-acceptor (cash) credits / this value, rounded up -- the card
  // reader's surcharge over cash, offsetting its service and processing fees. Kiosk-only (never
  // synced to master) and independent of webCostMultiplier. Decimals allowed (e.g. 1.5). See
  // docs/pricing.md.
  private BigDecimal creditCardCostMultiplier = new BigDecimal("2");
  // If true, the JFC/Swing kiosk shows the actual dollar cost of a credit (e.g. "$0.33") instead
  // of the raw credit count (e.g. "1cr"). The Web/Mobile UI always shows credits.
  private boolean displayCurrencyForCost = false;

  //
  // SEARCH CONFIGURATION
  //
  private boolean enableTypeAheadSearch = true;

  //
  // SCROLL BARS
  //
  // If true, every JFC/Swing scroll pane uses the wide, touch-friendly scroll bar; if false, the
  // look and feel's normal (mouse-sized) scroll bar.
  private boolean useBigScrollbars = true;

  //
  // HOME VIEW
  //
  // If true, the JFC/Swing Home tab starts in (and returns to after inactivity) the Legacy view,
  // with its Legacy toggle on; if false, the album-tile view with the toggle off.
  private boolean showLegacyHomeView = true;

  //
  // HOME GRID
  //
  // If true, the Home tab's normal (non-Legacy) album-tile grid uses the fixed columns/rows
  // below instead of the resolution/orientation-aware auto layout. Cover art always scales to
  // fit either way.
  private boolean homeGridOverrideEnabled = false;
  private int homeGridColumns = 4;
  private int homeGridRows = 2;

  //
  // GENRE GRID
  //
  // If true, the genre-landing-page grid uses the fixed columns/rows below instead of the
  // resolution/orientation-aware auto layout. Tile art always scales to fit either way.
  private boolean genreGridOverrideEnabled = false;
  private int genreGridColumns = 5;
  private int genreGridRows = 3;

  //
  // LEGACY GRID
  //
  // If true, the Home tab's Legacy view grid (LegacyAlbumGridPanel) uses the fixed columns/rows
  // below instead of the resolution/orientation-aware auto layout. Cover art and card text
  // always scale to fit either way.
  private boolean legacyGridOverrideEnabled = false;
  private int legacyGridColumns = 3;
  private int legacyGridRows = 2;

  //
  // MOUSE POINTER
  //
  // If true, the mouse pointer is hidden inside the JFC/Swing kiosk window (for touch screens),
  // except on the Admin screen.
  private boolean hideMousePointer = false;
  // If true, a small translucent circle appears where the screen is touched (pressed), like the
  // touch feedback Windows shows for USB touch screens. Meant for legacy serial touch screens
  // whose driver only emulates a mouse. Not shown on the Admin screen.
  private boolean touchIndicator = false;
  // Diameter of the touch indicator circle, in pixels.
  private int touchIndicatorDiameter = 60;
  // Opacity at the center of the touch indicator circle, as a percentage (0-100). The glow fades
  // from this value to fully transparent at the edge.
  private int touchIndicatorCenterOpacity = 35;

  //
  // QR CODE BANNER
  //
  // If true, the centre of the JFC/Swing top panel alternates the JukeANator logo with the
  // phone-app QR code banner (logo first, each shown for qrCodeBannerIntervalSeconds). Tapping the
  // logo shows the banner at once and restarts the interval.
  private boolean showQrCodeBanner = false;
  // How long each of the logo and the QR code banner is shown, in seconds.
  private int qrCodeBannerIntervalSeconds = 15;

  
  public boolean isAlwaysOnTop() {
    return alwaysOnTop;
  }

  public void setAlwaysOnTop(boolean alwaysOnTop) {
    this.alwaysOnTop = alwaysOnTop;
  }

  public boolean isEnableScreenSaver() {
    return enableScreenSaver;
  }

  public void setEnableScreenSaver(boolean enableScreenSaver) {
    this.enableScreenSaver = enableScreenSaver;
  }

  public boolean isUseSecondDisplayForVideo() {
    return useSecondDisplayForVideo;
  }

  public void setUseSecondDisplayForVideo(boolean useSecondDisplayForVideo) {
    this.useSecondDisplayForVideo = useSecondDisplayForVideo;
  }

  public boolean isEnableHibernation() {
    return enableHibernation;
  }

  public void setEnableHibernation(boolean enableHibernation) {
    this.enableHibernation = enableHibernation;
  }

  public int getHibernateBegin() {
    return hibernateBegin;
  }

  public void setHibernateBegin(int hibernateBegin) {
    this.hibernateBegin = hibernateBegin;
  }

  public int getHibernateEnd() {
    return hibernateEnd;
  }

  public void setHibernateEnd(int hibernateEnd) {
    this.hibernateEnd = hibernateEnd;
  }

  public char getIncrementCreditsKey() {
    return incrementCreditsKey;
  }

  public void setIncrementCreditsKey(char incrementCreditsKey) {
    this.incrementCreditsKey = incrementCreditsKey;
  }

  public char getIncrementCreditsCreditCardReaderKey() {
    return incrementCreditsCreditCardReaderKey;
  }

  public void setIncrementCreditsCreditCardReaderKey(char incrementCreditsCreditCardReaderKey) {
    this.incrementCreditsCreditCardReaderKey = incrementCreditsCreditCardReaderKey;
  }

  public boolean isEnableCreditCardProcessing() {
    return enableCreditCardProcessing;
  }

  public void setEnableCreditCardProcessing(boolean enableCreditCardProcessing) {
    this.enableCreditCardProcessing = enableCreditCardProcessing;
  }

  public int getNumCredits() {
    return numCredits;
  }

  public void setNumCredits(int numCredits) {
    this.numCredits = numCredits;
  }

  public int getPriorityCostMultiplier() {
    return priorityCostMultiplier;
  }

  public void setPriorityCostMultiplier(int priorityCostMultiplier) {
    this.priorityCostMultiplier = priorityCostMultiplier;
  }

  public int getCreditsPerDollar() {
    return creditsPerDollar;
  }

  public void setCreditsPerDollar(int creditsPerDollar) {
    this.creditsPerDollar = creditsPerDollar;
  }

  public int getFiveDollarBonusCredits() {
    return fiveDollarBonusCredits;
  }

  public void setFiveDollarBonusCredits(int fiveDollarBonusCredits) {
    this.fiveDollarBonusCredits = fiveDollarBonusCredits;
  }

  public int getTenDollarBonusCredits() {
    return tenDollarBonusCredits;
  }

  public void setTenDollarBonusCredits(int tenDollarBonusCredits) {
    this.tenDollarBonusCredits = tenDollarBonusCredits;
  }

  public int getWebCostMultiplier() {
    return webCostMultiplier;
  }

  public void setWebCostMultiplier(int webCostMultiplier) {
    this.webCostMultiplier = webCostMultiplier;
  }

  public BigDecimal getCreditCardCostMultiplier() {
    return creditCardCostMultiplier;
  }

  public void setCreditCardCostMultiplier(BigDecimal creditCardCostMultiplier) {
    this.creditCardCostMultiplier = creditCardCostMultiplier;
  }

  public boolean isDisplayCurrencyForCost() {
    return displayCurrencyForCost;
  }

  public void setDisplayCurrencyForCost(boolean displayCurrencyForCost) {
    this.displayCurrencyForCost = displayCurrencyForCost;
  }

  public boolean isEnableTypeAheadSearch() {
    return enableTypeAheadSearch;
  }

  public void setEnableTypeAheadSearch(boolean enableTypeAheadSearch) {
    this.enableTypeAheadSearch = enableTypeAheadSearch;
  }

  public boolean isUseBigScrollbars() {
    return useBigScrollbars;
  }

  public void setUseBigScrollbars(boolean useBigScrollbars) {
    this.useBigScrollbars = useBigScrollbars;
  }

  public boolean isShowLegacyHomeView() {
    return showLegacyHomeView;
  }

  public void setShowLegacyHomeView(boolean showLegacyHomeView) {
    this.showLegacyHomeView = showLegacyHomeView;
  }

  public boolean isHomeGridOverrideEnabled() {
    return homeGridOverrideEnabled;
  }

  public void setHomeGridOverrideEnabled(boolean homeGridOverrideEnabled) {
    this.homeGridOverrideEnabled = homeGridOverrideEnabled;
  }

  public int getHomeGridColumns() {
    return homeGridColumns;
  }

  public void setHomeGridColumns(int homeGridColumns) {
    this.homeGridColumns = homeGridColumns;
  }

  public int getHomeGridRows() {
    return homeGridRows;
  }

  public void setHomeGridRows(int homeGridRows) {
    this.homeGridRows = homeGridRows;
  }

  public boolean isGenreGridOverrideEnabled() {
    return genreGridOverrideEnabled;
  }

  public void setGenreGridOverrideEnabled(boolean genreGridOverrideEnabled) {
    this.genreGridOverrideEnabled = genreGridOverrideEnabled;
  }

  public int getGenreGridColumns() {
    return genreGridColumns;
  }

  public void setGenreGridColumns(int genreGridColumns) {
    this.genreGridColumns = genreGridColumns;
  }

  public int getGenreGridRows() {
    return genreGridRows;
  }

  public void setGenreGridRows(int genreGridRows) {
    this.genreGridRows = genreGridRows;
  }

  public boolean isLegacyGridOverrideEnabled() {
    return legacyGridOverrideEnabled;
  }

  public void setLegacyGridOverrideEnabled(boolean legacyGridOverrideEnabled) {
    this.legacyGridOverrideEnabled = legacyGridOverrideEnabled;
  }

  public int getLegacyGridColumns() {
    return legacyGridColumns;
  }

  public void setLegacyGridColumns(int legacyGridColumns) {
    this.legacyGridColumns = legacyGridColumns;
  }

  public int getLegacyGridRows() {
    return legacyGridRows;
  }

  public void setLegacyGridRows(int legacyGridRows) {
    this.legacyGridRows = legacyGridRows;
  }

  public boolean isHideMousePointer() {
    return hideMousePointer;
  }

  public void setHideMousePointer(boolean hideMousePointer) {
    this.hideMousePointer = hideMousePointer;
  }

  public boolean isTouchIndicator() {
    return touchIndicator;
  }

  public void setTouchIndicator(boolean touchIndicator) {
    this.touchIndicator = touchIndicator;
  }

  public int getTouchIndicatorDiameter() {
    return touchIndicatorDiameter;
  }

  public void setTouchIndicatorDiameter(int touchIndicatorDiameter) {
    this.touchIndicatorDiameter = touchIndicatorDiameter;
  }

  public int getTouchIndicatorCenterOpacity() {
    return touchIndicatorCenterOpacity;
  }

  public void setTouchIndicatorCenterOpacity(int touchIndicatorCenterOpacity) {
    this.touchIndicatorCenterOpacity = touchIndicatorCenterOpacity;
  }

  public boolean isShowQrCodeBanner() {
    return showQrCodeBanner;
  }

  public void setShowQrCodeBanner(boolean showQrCodeBanner) {
    this.showQrCodeBanner = showQrCodeBanner;
  }

  public int getQrCodeBannerIntervalSeconds() {
    return qrCodeBannerIntervalSeconds;
  }

  public void setQrCodeBannerIntervalSeconds(int qrCodeBannerIntervalSeconds) {
    this.qrCodeBannerIntervalSeconds = qrCodeBannerIntervalSeconds;
  }
}
