package com.djt.jukeanator_engine.domain.user.model;

import java.io.Serializable;
import java.time.Instant;
import java.util.Objects;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

/**
 * One signed-in device's long-lived refresh token (persistent sign-in for the mobile app and the
 * website's 'Keep me signed in' option). Only the SHA-256 (hex) of the raw token is held; the raw
 * token exists only on the device. Equality is by {@link #getTokenHash()}, which is unique.
 */
@Embeddable
public class RefreshToken implements Serializable {

  private static final long serialVersionUID = 1L;

  /** The kind of client a token was issued to; informational only. */
  public static final String CLIENT_TYPE_APP = "APP";
  public static final String CLIENT_TYPE_WEB = "WEB";

  @Column(name = "token_hash", length = 64, nullable = false)
  private String tokenHash;

  @Column(name = "client_type", length = 16, nullable = false)
  private String clientType;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  @Column(name = "last_used_at", nullable = false)
  private Instant lastUsedAt;

  @Column(name = "expires_at", nullable = false)
  private Instant expiresAt;

  protected RefreshToken() {} // for JPA

  public RefreshToken(String tokenHash, String clientType, Instant createdAt, Instant lastUsedAt,
      Instant expiresAt) {
    this.tokenHash = Objects.requireNonNull(tokenHash, "tokenHash cannot be null");
    this.clientType = normalizeClientType(clientType);
    this.createdAt = Objects.requireNonNull(createdAt, "createdAt cannot be null");
    this.lastUsedAt = Objects.requireNonNull(lastUsedAt, "lastUsedAt cannot be null");
    this.expiresAt = Objects.requireNonNull(expiresAt, "expiresAt cannot be null");
  }

  /** {@link #CLIENT_TYPE_APP} for "APP" (any case), otherwise {@link #CLIENT_TYPE_WEB}. */
  public static String normalizeClientType(String clientType) {
    return CLIENT_TYPE_APP.equalsIgnoreCase(clientType) ? CLIENT_TYPE_APP : CLIENT_TYPE_WEB;
  }

  public String getTokenHash() {
    return tokenHash;
  }

  public String getClientType() {
    return clientType;
  }

  public Instant getCreatedAt() {
    return createdAt;
  }

  public Instant getLastUsedAt() {
    return lastUsedAt;
  }

  public Instant getExpiresAt() {
    return expiresAt;
  }

  public boolean isExpired(Instant now) {
    return !now.isBefore(expiresAt);
  }

  @Override
  public boolean equals(Object obj) {
    if (this == obj)
      return true;
    if (!(obj instanceof RefreshToken other))
      return false;
    return Objects.equals(tokenHash, other.tokenHash);
  }

  @Override
  public int hashCode() {
    return Objects.hashCode(tokenHash);
  }

  @Override
  public String toString() {
    // Never the hash itself.
    return "RefreshToken [clientType=" + clientType + ", createdAt=" + createdAt
        + ", lastUsedAt=" + lastUsedAt + ", expiresAt=" + expiresAt + "]";
  }
}
