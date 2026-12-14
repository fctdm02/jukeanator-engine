package com.djt.jukeanator_engine.domain.licenseserver.config;

import java.util.ArrayList;
import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Properties bound to the {@code license-server:} YAML prefix. Only used in master mode, where
 * this instance is the public www.jukeanator.com site and license server.
 */
@Validated
@ConfigurationProperties(prefix = "license-server")
public class LicenseServerProperties {

  /**
   * Time zone for subscription quarter math (the paid-through quarter stamped at provisioning).
   * The legacy server used the host's default zone.
   */
  private String timeZone = "America/Detroit";

  /**
   * External directory whose {@code temp} subfolder is served at {@code /temp/**}: the legacy
   * {@code MP3Jukeboxx.jar} auto-update jar and {@code kiosk.zip}. Blank disables that path.
   */
  private String downloadsDir = "";

  /**
   * The frozen legacy auto-update jar whose date/size the legacy {@code getJukeANatorBuildDate} /
   * {@code getJukeANatorBuildSize} commands report. Legacy clients re-download on any date
   * mismatch, so this must keep pointing at the last legacy build. Blank = {@code
   * <downloads-dir>/temp/MP3Jukeboxx.jar}.
   */
  private String legacyJarPath = "";

  /** Latest jukeanator-engine version reported to engine clients ({@code getengineversion}). */
  private String latestEngineVersion = "";

  /** Where engine clients can download {@link #latestEngineVersion}. */
  private String engineDownloadUrl = "";

  /** Recipients of the public contact form ({@code command=feedback}). */
  private List<String> feedbackRecipients = new ArrayList<>(List.of("tmyers1@yahoo.com"));

  /**
   * Canonical origin of the public website, used for absolute legacy-page 301 Locations so old
   * http or bare-domain URLs reach the final page in one hop. Blank = relative Locations.
   */
  private String siteBaseUrl = "https://www.jukeanator.com";

  /**
   * Days of grace after a subscription quarter expires. During grace, legacy clients are told the
   * next quarter is paid (they have no grace logic of their own and cannot be updated), so they
   * keep commercial operation until the grace ends; nothing is stored. Engine clients get the
   * true quarter and apply the same grace themselves ({@code license.grace-days}).
   */
  private int graceDays = 7;

  public int getGraceDays() {
    return graceDays;
  }

  public void setGraceDays(int graceDays) {
    this.graceDays = graceDays;
  }

  public String getSiteBaseUrl() {
    return siteBaseUrl;
  }

  public void setSiteBaseUrl(String siteBaseUrl) {
    this.siteBaseUrl = siteBaseUrl;
  }

  public String getTimeZone() {
    return timeZone;
  }

  public void setTimeZone(String timeZone) {
    this.timeZone = timeZone;
  }

  public String getDownloadsDir() {
    return downloadsDir;
  }

  public void setDownloadsDir(String downloadsDir) {
    this.downloadsDir = downloadsDir;
  }

  public String getLegacyJarPath() {
    return legacyJarPath;
  }

  public void setLegacyJarPath(String legacyJarPath) {
    this.legacyJarPath = legacyJarPath;
  }

  public String getLatestEngineVersion() {
    return latestEngineVersion;
  }

  public void setLatestEngineVersion(String latestEngineVersion) {
    this.latestEngineVersion = latestEngineVersion;
  }

  public String getEngineDownloadUrl() {
    return engineDownloadUrl;
  }

  public void setEngineDownloadUrl(String engineDownloadUrl) {
    this.engineDownloadUrl = engineDownloadUrl;
  }

  public List<String> getFeedbackRecipients() {
    return feedbackRecipients;
  }

  public void setFeedbackRecipients(List<String> feedbackRecipients) {
    this.feedbackRecipients = feedbackRecipients;
  }
}
