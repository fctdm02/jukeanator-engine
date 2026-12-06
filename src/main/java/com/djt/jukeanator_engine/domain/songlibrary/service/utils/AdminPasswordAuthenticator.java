package com.djt.jukeanator_engine.domain.songlibrary.service.utils;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Checks a JFC/Swing Admin panel password against the account's hash file in the data dir.
 *
 * <ul>
 * <li>{@code <account>.sha}: SHA-256 of the password (UTF-8), lowercase hex. The normal format.</li>
 * <li>{@code <account>.md5}: written by the legacy install migration from {@code AdminPwd.CTL} /
 * {@code OwnerPwd.CTL}. The legacy app hashed the upper-cased password with MD5, so the match is
 * case-insensitive. On the first successful login it is replaced by a {@code .sha} file of the
 * password exactly as typed, and from then on the password is case-sensitive.</li>
 * <li>Neither file present: first-time use. The only password that logs in is the literal
 * {@link #DEFAULT_PASSWORD}, matched case-sensitively. Callers must force a password change
 * whenever a login succeeded because the password typed was the default.</li>
 * </ul>
 */
public final class AdminPasswordAuthenticator {

  private static final Logger LOG = LoggerFactory.getLogger(AdminPasswordAuthenticator.class);

  public static final String SHA_SUFFIX = ".sha";
  public static final String LEGACY_MD5_SUFFIX = ".md5";

  /**
   * The first-use default password: when an account has no hash file yet, this is the only
   * password that logs in. Callers must force a password change on a login that used it.
   */
  public static final String DEFAULT_PASSWORD = "PASSWORD";

  private static final HexFormat HEX = HexFormat.of();

  private AdminPasswordAuthenticator() {}

  /**
   * @param dataDir the data dir holding the hash files
   * @param accountName the account's file base name, e.g. {@code admin} or {@code owner}
   * @param password the password as typed
   * @return true if the password matches, or the account has no hash file yet and the password
   *         typed was {@link #DEFAULT_PASSWORD}; false otherwise
   */
  public static boolean authenticate(Path dataDir, String accountName, String password)
      throws IOException {

    Path shaFile = dataDir.resolve(accountName + SHA_SUFFIX);
    if (Files.exists(shaFile)) {
      String storedHash = Files.readString(shaFile, StandardCharsets.UTF_8).trim();
      return sha256Hex(password).equalsIgnoreCase(storedHash);
    }

    Path md5File = dataDir.resolve(accountName + LEGACY_MD5_SUFFIX);
    if (Files.exists(md5File)) {
      String storedHash = Files.readString(md5File, StandardCharsets.UTF_8).trim();
      if (!legacyMd5Hex(password).equalsIgnoreCase(storedHash)) {
        return false;
      }
      setPassword(dataDir, accountName, password);
      LOG.info("Upgraded the migrated legacy {} password to {}", accountName, shaFile);
      return true;
    }

    // No hash file yet for this account: the only password that works is the first-use default,
    // and the caller is expected to force a password change whenever this branch succeeds.
    return DEFAULT_PASSWORD.equals(password);
  }

  /**
   * Writes {@code <accountName>.sha} with the SHA-256 hash of {@code newPassword}, and removes any
   * legacy {@code <accountName>.md5} file so a later login doesn't fall back to it.
   */
  public static void setPassword(Path dataDir, String accountName, String newPassword)
      throws IOException {
    Files.writeString(dataDir.resolve(accountName + SHA_SUFFIX), sha256Hex(newPassword),
        StandardCharsets.UTF_8);
    Files.deleteIfExists(dataDir.resolve(accountName + LEGACY_MD5_SUFFIX));
  }

  public static String sha256Hex(String password) {
    return HEX.formatHex(digest("SHA-256", password.getBytes(StandardCharsets.UTF_8)));
  }

  // Matches the legacy LogonDialog: MD5 of the upper-cased password.
  static String legacyMd5Hex(String password) {
    return HEX.formatHex(
        digest("MD5", password.toUpperCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8)));
  }

  private static byte[] digest(String algorithm, byte[] bytes) {
    try {
      return MessageDigest.getInstance(algorithm).digest(bytes);
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(algorithm + " unavailable", e);
    }
  }
}
