package com.djt.jukeanator_engine.domain.license.service;

import java.util.function.Supplier;

import org.springframework.beans.factory.ObjectProvider;

import com.djt.jukeanator_engine.domain.license.model.LicenseFeatures;

/**
 * Looks up the current {@link LicenseFeatures} lazily, so beans constructed before (or without)
 * the {@link LicenseService} can still apply license limits. Master mode has no license service;
 * there every feature is available.
 */
public final class LicenseFeaturesLookup implements Supplier<LicenseFeatures> {

  private final ObjectProvider<LicenseService> licenseServiceProvider;
  private volatile LicenseService licenseService;

  public LicenseFeaturesLookup(ObjectProvider<LicenseService> licenseServiceProvider) {
    this.licenseServiceProvider = licenseServiceProvider;
  }

  @Override
  public LicenseFeatures get() {
    LicenseService service = this.licenseService;
    if (service == null && this.licenseServiceProvider != null) {
      service = this.licenseServiceProvider.getIfAvailable();
      this.licenseService = service;
    }
    return service != null ? service.getFeatures() : LicenseFeatures.UNLIMITED;
  }
}
