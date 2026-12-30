package com.djt.jukeanator_engine.domain.license.legacy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Scanner;

/**
 * Support tool that creates an {@code ExtendCode.CTL} to email to a paid-up subscription customer
 * whose jukebox PC has no internet connection (so it cannot renew itself from the license server).
 * Replaces running {@code EncryptDecrypt.main} in the legacy jukeanator.com project.
 *
 * <p>In Eclipse: Run As, Java Application, then answer the prompts in the Console view. Or pass the
 * answers as arguments: {@code <customerEmail> <serialNumber> <paidThroughQuarter> [outputDir]}.
 *
 * <p>The runtime hours are computed from the quarter, as the application itself does on an online
 * renewal. The file works with both the new engine and the legacy MP3Jukeboxx client.
 *
 * <p>This lives under {@code src/test} on purpose: it must not ship in the WAR customers receive.
 */
public final class ExtendCodeGenerator {

  private static final Path DEFAULT_ROOT = Path.of("C:\\extendcodes");

  /** Same as the {@code license.grace-days} default, so the hours do not cut the grace short. */
  private static final int GRACE_DAYS = 7;

  private ExtendCodeGenerator() {}

  public static void main(String[] args) throws IOException {
    if (args.length != 0 && args.length != 3 && args.length != 4) {
      System.err.println("Arguments: <customerEmail> <serialNumber> <paidThroughQuarter>"
          + " [outputDir]   (or none, to be prompted)");
      System.exit(2);
    }

    ZonedDateTime now = ZonedDateTime.now(ZoneId.systemDefault());
    String email;
    String serialNumber;
    String quarter;
    if (args.length == 0) {
      Scanner in = new Scanner(System.in);
      email = prompt(in, "Registered customer email");
      serialNumber = prompt(in, "Serial number of the jukebox PC");
      quarter = prompt(in, "Paid through quarter, e.g. " + SubscriptionQuarter.of(
          now.toLocalDate()).plus(4));
    } else {
      email = args[0];
      serialNumber = args[1];
      quarter = args[2];
    }

    try {
      ExtendCode code = create(email, serialNumber, quarter, now);
      Path dir = args.length == 4 ? Path.of(args[3])
          : DEFAULT_ROOT.resolve(safeName(code.customerEmail()))
              .resolve(safeName(code.machineId()));
      Path file = write(dir, code);

      System.out.println();
      System.out.println("Created " + file.toAbsolutePath());
      System.out.println("  Customer email:  " + code.customerEmail());
      System.out.println("  Serial number:   " + code.machineId());
      System.out.println("  Paid through:    " + code.expirationQuarter() + " (expires "
          + SubscriptionQuarter.parse(code.expirationQuarter()).lastDay() + ")");
      System.out.println("  Hours remaining: " + code.hoursRemaining());
    } catch (IllegalArgumentException e) {
      System.err.println("No file created: " + e.getMessage());
      System.exit(1);
    }
  }

  /** Validates the input and computes the hours up to the end of the grace period. */
  static ExtendCode create(String customerEmail, String serialNumber, String paidThroughQuarter,
      ZonedDateTime now) {

    // The email's case is kept: the legacy client compares it case-sensitively.
    String email = customerEmail.trim();
    String serial = serialNumber.trim();
    if (!email.matches("[\\x21-\\x7e]+@[\\x21-\\x7e]+")) {
      throw new IllegalArgumentException("Invalid customer email: [" + email + "]");
    }
    if (!serial.matches("[\\x20-\\x7e]+")) {
      throw new IllegalArgumentException("Invalid serial number: [" + serial + "]");
    }
    if (RevocationLists.isRevokedEmail(email) || RevocationLists.isRevokedMachine(serial)) {
      throw new IllegalArgumentException("This customer or computer is on the revocation list");
    }
    SubscriptionQuarter quarter = SubscriptionQuarter.parse(paidThroughQuarter.toUpperCase());
    if (quarter.isExpired(now)) {
      throw new IllegalArgumentException("Quarter " + quarter + " has already expired");
    }
    return new ExtendCode(quarter.toString(), quarter.hoursUntilGraceEnd(now, GRACE_DAYS), serial,
        email);
  }

  /** Writes the file, then reads it back the way the application does. */
  static Path write(Path dir, ExtendCode code) throws IOException {
    Files.createDirectories(dir);
    Path file = dir.resolve(LegacyCtlFiles.EXTEND_CODE_FILENAME);
    Files.write(file, LegacyCtlFiles.serializeExtendCode(code));
    if (!code.equals(LegacyCtlFiles.readExtendCode(file))) {
      throw new IOException("Verification failed, do not send " + file);
    }
    return file;
  }

  private static String prompt(Scanner in, String label) {
    System.out.print(label + ": ");
    System.out.flush();
    return in.nextLine();
  }

  private static String safeName(String text) {
    return text.replaceAll("[^A-Za-z0-9@._{}-]", "_");
  }
}
