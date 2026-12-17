package com.djt.jukeanator_engine.domain.user.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import com.djt.jukeanator_engine.config.AppProperties;
import com.djt.jukeanator_engine.domain.license.service.LicenseService;
import com.djt.jukeanator_engine.domain.location.model.LocationEntity;
import com.djt.jukeanator_engine.domain.location.service.LocationService;
import com.djt.jukeanator_engine.domain.user.config.AddFundsProperties;
import com.djt.jukeanator_engine.domain.user.dto.CreditPackageDto;
import com.djt.jukeanator_engine.ui.config.JukeANatorUserInterfaceProperties;

/**
 * Covers {@link PricingServiceImpl#resolveCreditPackages}: each location sells its own Add Funds
 * packages; and {@link PricingConfig#freePlay()}: free play on a standalone server whose license is
 * not in commercial mode.
 */
class PricingServiceImplTest {

  private static final Integer LOCATION_ID = Integer.valueOf(42);

  private static final CreditPackageDto OWN_PACKAGE =
      new CreditPackageDto("own-5", 10, 0, new BigDecimal("5.00"), null);
  private static final CreditPackageDto LOCATIONS_PACKAGE =
      new CreditPackageDto("bar-10", 20, 4, new BigDecimal("10.00"), "Best Value");

  private final LocationService locationService = mock(LocationService.class);

  private PricingServiceImpl service(boolean master, List<CreditPackageDto> ownPackages) {
    return service(master ? "master" : "standalone", ownPackages, null);
  }

  @SuppressWarnings("unchecked")
  private PricingServiceImpl service(String mode, List<CreditPackageDto> ownPackages,
      LicenseService licenseService) {

    AppProperties appProperties = mock(AppProperties.class);
    when(appProperties.isMaster()).thenReturn("master".equals(mode));
    when(appProperties.isSlave()).thenReturn("slave".equals(mode));
    when(appProperties.isStandalone()).thenReturn("standalone".equals(mode));
    AddFundsProperties addFundsProperties = mock(AddFundsProperties.class);
    when(addFundsProperties.toCreditPackages()).thenReturn(ownPackages);
    ObjectProvider<LicenseService> licenseServiceProvider = mock(ObjectProvider.class);
    when(licenseServiceProvider.getIfAvailable()).thenReturn(licenseService);
    return new PricingServiceImpl(appProperties, new JukeANatorUserInterfaceProperties(),
        locationService, addFundsProperties, licenseServiceProvider);
  }

  private static LicenseService license(boolean commercialMode) {
    LicenseService licenseService = mock(LicenseService.class);
    when(licenseService.isCommercialModeEnabled()).thenReturn(commercialMode);
    return licenseService;
  }

  @Test
  void aStandaloneWithANonCommercialLicense_isFreePlay() {

    PricingConfig config = service("standalone", List.of(OWN_PACKAGE), license(false))
        .resolvePricingConfig(LOCATION_ID);

    assertTrue(config.freePlay());
    assertEquals(0, CreditCostCalculator.webQueueAddCost(config, 1, false));
    assertEquals(0, CreditCostCalculator.webQueueAddCost(config, 5, true));
    assertEquals(0, CreditCostCalculator.webQueueActionCost(config, 3));
  }

  @Test
  void aStandaloneInCommercialMode_charges() {

    PricingConfig config = service("standalone", List.of(OWN_PACKAGE), license(true))
        .resolvePricingConfig(LOCATION_ID);

    assertFalse(config.freePlay());
    assertTrue(CreditCostCalculator.webQueueAddCost(config, 1, false) > 0);
    assertTrue(CreditCostCalculator.webQueueActionCost(config, 1) > 0);
  }

  @Test
  void slaveAndMaster_alwaysCharge_whateverTheLicense() {

    assertFalse(service("slave", List.of(OWN_PACKAGE), license(false))
        .resolvePricingConfig(LOCATION_ID).freePlay());
    assertFalse(service("master", List.of(OWN_PACKAGE), license(false))
        .resolvePricingConfig(LOCATION_ID).freePlay());
  }

  @Test
  void noLicenseService_charges() {

    assertFalse(service("standalone", List.of(OWN_PACKAGE), null)
        .resolvePricingConfig(LOCATION_ID).freePlay());
  }

  @Test
  void onAStandaloneOrSlave_theInstancesOwnPackagesAreSold() {

    PricingServiceImpl service = service(false, List.of(OWN_PACKAGE));

    assertEquals(List.of(OWN_PACKAGE), service.resolveCreditPackages(LOCATION_ID));
    assertEquals(List.of(OWN_PACKAGE), service.resolveCreditPackages(null));
  }

  @Test
  void onMaster_aLocationSellsThePackagesItsSlavePushed() {

    LocationEntity location = new LocationEntity(LOCATION_ID, "The Bar", null, null, "hash");
    location.setCreditPackages(List.of(LOCATIONS_PACKAGE));
    when(locationService.getLocationByIdNullIfNotExists(LOCATION_ID)).thenReturn(location);

    assertEquals(List.of(LOCATIONS_PACKAGE),
        service(true, List.of(OWN_PACKAGE)).resolveCreditPackages(LOCATION_ID));
  }

  @Test
  void onMaster_aLocationWithNoPushedPackagesFallsBackToMastersOwn() {

    when(locationService.getLocationByIdNullIfNotExists(LOCATION_ID))
        .thenReturn(new LocationEntity(LOCATION_ID, "The Bar", null, null, "hash"));
    PricingServiceImpl service = service(true, List.of(OWN_PACKAGE));

    assertEquals(List.of(OWN_PACKAGE), service.resolveCreditPackages(LOCATION_ID));
    assertEquals(List.of(OWN_PACKAGE), service.resolveCreditPackages(Integer.valueOf(999)),
        "an unknown location falls back too");
  }

  @Test
  void anInvalidOwnPackageList_failsStartup() {

    assertThrows(IllegalStateException.class,
        () -> service(false, List.of(OWN_PACKAGE, OWN_PACKAGE)));
  }
}
