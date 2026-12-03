package com.djt.jukeanator_engine.domain.license.model;

import com.djt.jukeanator_engine.domain.license.legacy.LicenseTier;

/**
 * The features and limits a license tier allows. This is the single source of the numbers shown in
 * the website's Order &gt; Software matrix ({@code static/order.html}); keep the two in step.
 *
 * <p>Tier mapping: {@link LicenseTier#D} is Free/Trial, {@link LicenseTier#L} is Lite,
 * {@link LicenseTier#NC} is Professional, and {@link LicenseTier#C} (perpetual, not advertised),
 * {@link LicenseTier#CD} and {@link LicenseTier#CR} (yearly subscription) are Commercial.
 *
 * <p>Limits are applied to the <em>effective</em> tier: a subscription without a valid
 * {@code ExtendCode.CTL} falls back to Professional, a revoked key falls back to Free/Trial, and
 * the {@code license.demote-to-*} testing flags can lower it further.
 *
 * @param maxAlbums most albums a library scan imports, or null for no limit
 * @param maxSongs most songs a library scan imports, or null for no limit
 * @param maxPlaysPerRun songs played before the application exits, or null for no limit; the count
 *        restarts each time the application starts
 * @param maxQueueSize most songs the queue may hold, or null for no limit
 * @param webInterface true when the web/mobile interface and slave mode are available
 * @param adminPassword true when the jukebox runs in commercial mode: credits, a hidden Admin tab
 *        reached through the password-protected login card. False means a free-play kiosk with an
 *        open Admin tab.
 * @param billAcceptor true when the bill acceptor may operate
 * @param cardReader true when the credit card reader may operate
 */
public record LicenseFeatures(
    Integer maxAlbums,
    Integer maxSongs,
    Integer maxPlaysPerRun,
    Integer maxQueueSize,
    boolean webInterface,
    boolean adminPassword,
    boolean billAcceptor,
    boolean cardReader) {

  /** Free/Trial. */
  public static final LicenseFeatures FREE_TRIAL =
      new LicenseFeatures(500, 5_000, 200, 200, false, false, false, false);

  /** Lite. */
  public static final LicenseFeatures LITE =
      new LicenseFeatures(null, null, null, 2_000, false, false, false, false);

  /** Professional (non-commercial). */
  public static final LicenseFeatures PROFESSIONAL =
      new LicenseFeatures(null, null, null, null, true, false, false, false);

  /** Commercial, perpetual or subscription. Also used where no license applies (master mode). */
  public static final LicenseFeatures UNLIMITED =
      new LicenseFeatures(null, null, null, null, true, true, true, true);

  public static LicenseFeatures forTier(LicenseTier tier) {
    if (tier == null) {
      return FREE_TRIAL;
    }
    return switch (tier) {
      case CR, CD, C -> UNLIMITED;
      case NC -> PROFESSIONAL;
      case L -> LITE;
      case D -> FREE_TRIAL;
    };
  }

  /** Display name used on the website and in operator messages. */
  public static String marketingName(LicenseTier tier) {
    if (tier == null) {
      return "Free/Trial";
    }
    return switch (tier) {
      case CR, CD, C -> "Commercial";
      case NC -> "Professional";
      case L -> "Lite";
      case D -> "Free/Trial";
    };
  }
}
