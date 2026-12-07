package com.djt.jukeanator_engine.config;

import jakarta.annotation.PostConstruct;
import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Top-level application properties bound to the {@code app:} YAML prefix.
 */
@Validated
@ConfigurationProperties(prefix = "app")
public class AppProperties {

  private boolean uiEnabled = false; // if true, a JFC UI is launched, otherwise, headless backend

  // Where the engine reads/writes its own state: song library, song queue, users, credit ledger,
  // background-music playlists, CD stats, admin/owner password hashes. Every aggregate root is
  // discovered directly from this directory (see e.g. SongLibraryServiceImpl.initialize()) --
  // there is no separate app-level "root path" config to keep in sync with it.
  private String dataDir = System.getProperty("user.home") + File.separator + ".jukeanator";

  // Shared by every domain's repository bean selection (song-library, song-queue,
  // background-music, user, location) -- see the @ConditionalOnProperty pairs in AppConfig and
  // LocationConfig. "filesystem": JSON files under dataDir. "jpa": Hibernate against the MySQL
  // datasource configured under spring.datasource.*.
  private String repositoryType = "filesystem";

  // standalone: today's single-tenant behavior (default). master: headless, location-agnostic,
  // hosts the location registry and proxies to slaves. slave: a physical location that syncs its
  // library to the master and accepts remote commands over a persistent connection.
  private String mode = "standalone";
  private String masterInstanceUrl; // slave-only: e.g. https://jukeanator.com
  // Optional. Only seeds the own location's id the first time it is created; master assigns a
  // slave its real id (by API key) on connection, overriding this.
  private Integer locationId;
  private String locationApiKey; // slave-only: secret issued at provisioning

  // slave-only, local/testing only -- never true in production. A slave never charges web users
  // (credits are master's), so it refuses a non-admin web user's queue operations on its own
  // /api/locations/{id}/song-queue endpoints; true lets them through, uncharged.
  private boolean allowSlaveUrlQueueOperations = false;

  private Jwt jwt = new Jwt();
  private Logging logging = new Logging();

  public boolean isUiEnabled() {
    return uiEnabled;
  }

  public void setUiEnabled(boolean uiEnabled) {
    this.uiEnabled = uiEnabled;
  }

  public String getMode() {
    return mode;
  }

  public void setMode(String mode) {
    this.mode = mode;
  }

  public boolean isStandalone() {
    return "standalone".equalsIgnoreCase(mode);
  }

  public boolean isMaster() {
    return "master".equalsIgnoreCase(mode);
  }

  public boolean isSlave() {
    return "slave".equalsIgnoreCase(mode);
  }

  public String getMasterInstanceUrl() {
    return masterInstanceUrl;
  }

  public void setMasterInstanceUrl(String masterInstanceUrl) {
    this.masterInstanceUrl = masterInstanceUrl;
  }

  public Integer getLocationId() {
    return locationId;
  }

  public void setLocationId(Integer locationId) {
    this.locationId = locationId;
  }

  public String getLocationApiKey() {
    return locationApiKey;
  }

  public void setLocationApiKey(String locationApiKey) {
    this.locationApiKey = locationApiKey;
  }

  public String getDataDir() {
    return dataDir;
  }

  public void setDataDir(String dataDir) {
    this.dataDir = dataDir;
  }

  public boolean isAllowSlaveUrlQueueOperations() {
    return allowSlaveUrlQueueOperations;
  }

  public void setAllowSlaveUrlQueueOperations(boolean allowSlaveUrlQueueOperations) {
    this.allowSlaveUrlQueueOperations = allowSlaveUrlQueueOperations;
  }

  public String getRepositoryType() {
    return repositoryType;
  }

  public void setRepositoryType(String repositoryType) {
    this.repositoryType = repositoryType;
  }

  @PostConstruct
  public void ensureDataDirExists() {
    try {
      // Also creates dataDir itself, since createDirectories creates missing parents.
      // The "images" subdirectory is where operators drop per-install image overrides
      // (see ImageLoader.loadImageFromDataDir) -- created eagerly so it's ready to drop
      // files into without the user having to make it themselves.
      Files.createDirectories(Path.of(dataDir, "images"));
    } catch (IOException e) {
      throw new UncheckedIOException("Could not create data-dir: " + dataDir, e);
    }
  }

  public Jwt getJwt() {
    return jwt;
  }

  public void setJwt(Jwt jwt) {
    this.jwt = jwt;
  }

  public Logging getLogging() {
    return logging;
  }

  public void setLogging(Logging logging) {
    this.logging = logging;
  }

  // ── Nested types ──────────────────────────────────────────────────────────

  public static class Jwt {

    private String secret;
    private long expirationMs;

    public String getSecret() {
      return secret;
    }

    public void setSecret(String secret) {
      this.secret = secret;
    }

    public long getExpirationMs() {
      return expirationMs;
    }

    public void setExpirationMs(long expirationMs) {
      this.expirationMs = expirationMs;
    }

    // How long a persistent sign-in (mobile app, or 'Keep me signed in') survives without use.
    private java.time.Duration refreshTokenTtl = java.time.Duration.ofDays(365);

    public java.time.Duration getRefreshTokenTtl() {
      return refreshTokenTtl;
    }

    public void setRefreshTokenTtl(java.time.Duration refreshTokenTtl) {
      this.refreshTokenTtl = refreshTokenTtl;
    }
  }

  public static class Logging {

    private String filePath;
    private String maxFileSize;

    public String getFilePath() {
      return filePath;
    }

    public void setFilePath(String filePath) {
      this.filePath = filePath;
    }

    public String getMaxFileSize() {
      return maxFileSize;
    }

    public void setMaxFileSize(String maxFileSize) {
      this.maxFileSize = maxFileSize;
    }
  }
}
