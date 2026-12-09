package com.djt.jukeanator_engine.domain.autoupdate;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Properties bound to the {@code auto-update:} YAML prefix: the nightly check of standalone and
 * slave instances for a newer build of the application (see {@link AutoUpdater}). Master instances
 * ignore these.
 */
@ConfigurationProperties(prefix = "auto-update")
public class AutoUpdateProperties {

  /** File name the server publishes the application under, in its {@code /temp/} folder. */
  public static final String DEFAULT_WAR_NAME = "jukeanator-engine-0.0.1-SNAPSHOT.war";

  /**
   * If false, no check is made and nothing is downloaded. Set to false after rolling back a bad
   * build, so it is not downloaded and installed again.
   */
  private boolean enabled = true;

  /** Local hour (0-23) of the nightly check. */
  private int checkHour = 3;

  /** Zone for {@link #checkHour}; blank = system default. */
  private String timeZone;

  /**
   * Full URL of the published WAR; its SHA-256 is read from the same URL plus {@code .sha256}.
   * Blank = {@code app.master-instance-url} + {@code /temp/} + {@link #DEFAULT_WAR_NAME}.
   */
  private String downloadUrl;

  public boolean isEnabled() {
    return enabled;
  }

  public void setEnabled(boolean enabled) {
    this.enabled = enabled;
  }

  public int getCheckHour() {
    return checkHour;
  }

  public void setCheckHour(int checkHour) {
    this.checkHour = checkHour;
  }

  public String getTimeZone() {
    return timeZone;
  }

  public void setTimeZone(String timeZone) {
    this.timeZone = timeZone;
  }

  public String getDownloadUrl() {
    return downloadUrl;
  }

  public void setDownloadUrl(String downloadUrl) {
    this.downloadUrl = downloadUrl;
  }

  /**
   * {@link #downloadUrl}, or the default derived from {@code masterInstanceUrl}; null when both are
   * blank.
   */
  public String resolveDownloadUrl(String masterInstanceUrl) {
    if (downloadUrl != null && !downloadUrl.isBlank()) {
      return downloadUrl.trim();
    }
    if (masterInstanceUrl == null || masterInstanceUrl.isBlank()) {
      return null;
    }
    String base = masterInstanceUrl.trim();
    while (base.endsWith("/")) {
      base = base.substring(0, base.length() - 1);
    }
    return base + "/temp/" + DEFAULT_WAR_NAME;
  }
}
