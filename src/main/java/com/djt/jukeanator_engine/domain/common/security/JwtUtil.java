package com.djt.jukeanator_engine.domain.common.security;

import java.util.Date;
import javax.crypto.SecretKey;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;

@Component
public class JwtUtil {

  private static final Logger LOGGER = LoggerFactory.getLogger(JwtUtil.class);

  private final SecretKey secretKey;
  private final long expirationMs;

  public JwtUtil(@Value("${app.jwt.secret:}") String secret,
      @Value("${app.jwt.expiration-ms:86400000}") long expirationMs) {

    if (secret == null || secret.isBlank()) {
      // No JWT_SECRET configured: sign with a random per-run key. Logins still work, but every
      // token becomes invalid when the application restarts, and no other instance (or
      // GeneratePostmanJwtToken) can produce tokens this one accepts. Fine for a standalone kiosk;
      // a master must set JWT_SECRET.
      LOGGER.warn("app.jwt.secret is not set (JWT_SECRET environment variable). Using a random "
          + "signing key for this run: web logins will be invalidated on restart.");
      this.secretKey = Jwts.SIG.HS256.key().build();
    } else {
      // Secret must be ≥ 256 bits for HS256
      this.secretKey = Keys.hmacShaKeyFor(secret.getBytes());
    }
    this.expirationMs = expirationMs;
  }

  public String generateToken(String emailAddress, String role) {
    return Jwts.builder().subject(emailAddress).claim("role", role).issuedAt(new Date())
        .expiration(new Date(System.currentTimeMillis() + expirationMs)).signWith(secretKey)
        .compact();
  }

  public String extractEmail(String token) {
    return parseClaims(token).getSubject();
  }

  public String extractRole(String token) {
    return (String) parseClaims(token).get("role");
  }

  /**
   * True for a sign-in token. A stream token (see {@link #generateStreamToken}) is not one, so it
   * can never be used as a bearer token or to open the websocket.
   */
  public boolean isTokenValid(String token) {
    try {
      return parseClaims(token).get(PURPOSE_CLAIM) == null;
    } catch (JwtException | IllegalArgumentException e) {
      return false;
    }
  }

  private static final String PURPOSE_CLAIM = "purpose";
  private static final String STREAM_PURPOSE = "stream";
  private static final String LOCATION_CLAIM = "locationId";

  /** How long a stream token lasts; the Web UI asks for a new one before then. */
  public static final long STREAM_TOKEN_EXPIRATION_MS = 6L * 60 * 60 * 1000;

  /**
   * A token for Stream to Device: an {@code <audio>} element cannot send an Authorization header,
   * so the audio URL carries this instead. It allows only streaming at {@code locationId} and
   * cannot be used to sign in (see {@link #isTokenValid}).
   */
  public String generateStreamToken(String emailAddress, Integer locationId) {
    return generateStreamToken(emailAddress, locationId, null);
  }

  /**
   * As {@link #generateStreamToken(String, Integer)}, for the stream session {@code sessionId}
   * (one device streaming; see SongStreamServiceImpl), which a renewed token keeps.
   */
  public String generateStreamToken(String emailAddress, Integer locationId, String sessionId) {
    var builder = Jwts.builder().subject(emailAddress).claim(PURPOSE_CLAIM, STREAM_PURPOSE)
        .claim(LOCATION_CLAIM, locationId);
    if (sessionId != null) {
      builder.claim(SESSION_CLAIM, sessionId);
    }
    return builder.issuedAt(new Date())
        .expiration(new Date(System.currentTimeMillis() + STREAM_TOKEN_EXPIRATION_MS))
        .signWith(secretKey).compact();
  }

  private static final String SESSION_CLAIM = "sid";

  /**
   * What a stream token says.
   *
   * @param email the signed-in user it was issued to
   * @param sessionId its stream session, or null for a token issued without one
   * @param expiresAt when it expires
   */
  public record StreamTokenClaims(String email, String sessionId, Date expiresAt) {
  }

  /**
   * @param allowExpired true to accept a correctly signed token that has expired (e.g. to end its
   *        stream session)
   * @return the claims of a correctly signed stream token for {@code locationId}, or null
   */
  public StreamTokenClaims parseStreamToken(String token, Integer locationId,
      boolean allowExpired) {
    if (token == null || token.isBlank() || locationId == null) {
      return null;
    }
    Claims claims;
    try {
      claims = parseClaims(token);
    } catch (ExpiredJwtException e) {
      if (!allowExpired) {
        return null;
      }
      claims = e.getClaims();
    } catch (JwtException | IllegalArgumentException e) {
      return null;
    }
    if (claims == null || !STREAM_PURPOSE.equals(claims.get(PURPOSE_CLAIM))) {
      return null;
    }
    Object tokenLocation = claims.get(LOCATION_CLAIM);
    if (!(tokenLocation instanceof Number n) || n.intValue() != locationId) {
      return null;
    }
    Object sessionId = claims.get(SESSION_CLAIM);
    return new StreamTokenClaims(claims.getSubject(),
        sessionId instanceof String s ? s : null, claims.getExpiration());
  }

  /**
   * @return the email address of a valid, unexpired stream token for {@code locationId}, or null
   */
  public String extractStreamTokenEmail(String token, Integer locationId) {
    StreamTokenClaims claims = parseStreamToken(token, locationId, false);
    return claims != null ? claims.email() : null;
  }

  /**
   * @return when a stream token expires, or null when it is not a valid, unexpired stream token
   *         for {@code locationId}
   */
  public Date extractStreamTokenExpiration(String token, Integer locationId) {
    StreamTokenClaims claims = parseStreamToken(token, locationId, false);
    return claims != null ? claims.expiresAt() : null;
  }

  private Claims parseClaims(String token) {
    return Jwts.parser().verifyWith(secretKey).build().parseSignedClaims(token).getPayload();
  }
}
