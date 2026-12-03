package com.djt.jukeanator_engine.domain.license.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.djt.jukeanator_engine.domain.license.legacy.LicenseTier;

/** The license feature matrix, which must match the website's Order page. */
class LicenseFeaturesTest {

  @Test
  void freeTrial() {
    LicenseFeatures f = LicenseFeatures.forTier(LicenseTier.D);
    assertEquals(500, f.maxAlbums());
    assertEquals(5_000, f.maxSongs());
    assertEquals(200, f.maxPlaysPerRun());
    assertEquals(200, f.maxQueueSize());
    assertFalse(f.webInterface());
    assertFalse(f.adminPassword());
    assertFalse(f.billAcceptor());
    assertFalse(f.cardReader());
    assertEquals("Free/Trial", LicenseFeatures.marketingName(LicenseTier.D));
  }

  @Test
  void lite() {
    LicenseFeatures f = LicenseFeatures.forTier(LicenseTier.L);
    assertNull(f.maxAlbums());
    assertNull(f.maxSongs());
    assertNull(f.maxPlaysPerRun());
    assertEquals(2_000, f.maxQueueSize());
    assertFalse(f.webInterface());
    assertFalse(f.adminPassword());
    assertFalse(f.billAcceptor());
    assertFalse(f.cardReader());
  }

  @Test
  void professional() {
    LicenseFeatures f = LicenseFeatures.forTier(LicenseTier.NC);
    assertNull(f.maxAlbums());
    assertNull(f.maxSongs());
    assertNull(f.maxPlaysPerRun());
    assertNull(f.maxQueueSize());
    assertTrue(f.webInterface());
    assertFalse(f.adminPassword());
    assertFalse(f.billAcceptor());
    assertFalse(f.cardReader());
  }

  @Test
  void commercialPerpetualAndSubscriptionAreTheSame() {
    for (LicenseTier tier : new LicenseTier[] {LicenseTier.C, LicenseTier.CD, LicenseTier.CR}) {
      LicenseFeatures f = LicenseFeatures.forTier(tier);
      assertSame(LicenseFeatures.UNLIMITED, f, tier.name());
      assertNull(f.maxQueueSize());
      assertTrue(f.webInterface() && f.adminPassword() && f.billAcceptor() && f.cardReader());
      assertEquals("Commercial", LicenseFeatures.marketingName(tier));
    }
  }

  @Test
  void noTierIsFreeTrial() {
    assertSame(LicenseFeatures.FREE_TRIAL, LicenseFeatures.forTier(null));
  }
}
