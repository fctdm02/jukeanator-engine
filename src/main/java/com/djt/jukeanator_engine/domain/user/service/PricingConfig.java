package com.djt.jukeanator_engine.domain.user.service;

/**
 * A location's effective credit-pricing config — either read directly from
 * {@code JukeANatorUserInterfaceProperties} (standalone/slave, same JVM as the JFC/Swing UI) or
 * resolved from that location's synced {@code LocationEntity} columns (master). See
 * {@link PricingService}.
 *
 * @param freePlay true when Web/Mobile queue operations cost nothing: a standalone server whose
 *        license is not in commercial mode (e.g. Professional), the same rule that puts the
 *        JFC/Swing kiosk in free play. See {@link CreditCostCalculator}.
 */
public record PricingConfig(int priorityCostMultiplier, int creditsPerDollar,
    int fiveDollarBonusCredits, int tenDollarBonusCredits, int webCostMultiplier,
    boolean displayCurrencyForCost, boolean freePlay) {

  /** A paid (not free play) config. */
  public PricingConfig(int priorityCostMultiplier, int creditsPerDollar,
      int fiveDollarBonusCredits, int tenDollarBonusCredits, int webCostMultiplier,
      boolean displayCurrencyForCost) {
    this(priorityCostMultiplier, creditsPerDollar, fiveDollarBonusCredits, tenDollarBonusCredits,
        webCostMultiplier, displayCurrencyForCost, false);
  }
}
