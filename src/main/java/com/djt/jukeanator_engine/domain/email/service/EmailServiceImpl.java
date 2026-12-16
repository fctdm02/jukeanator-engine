package com.djt.jukeanator_engine.domain.email.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import com.djt.jukeanator_engine.domain.financialledger.dto.JukeboxSplitPeriodDto;

public class EmailServiceImpl implements EmailService {

  private static final Logger log = LoggerFactory.getLogger(EmailServiceImpl.class);

  private static final DateTimeFormatter TIMESTAMP_FORMAT =
      DateTimeFormatter.ofPattern("MM/dd/yyyy hh:mm a").withZone(ZoneId.systemDefault());

  private final JavaMailSender mailSender;
  private final String fromAddress;
  private final List<String> financialLedgerRecipients;

  public EmailServiceImpl(JavaMailSender mailSender, String fromAddress,
      List<String> financialLedgerRecipients) {
    this.mailSender = Objects.requireNonNull(mailSender);
    this.fromAddress = Objects.requireNonNull(fromAddress);
    this.financialLedgerRecipients = List.copyOf(financialLedgerRecipients);
  }

  @Override
  public void sendPurchaseReceiptEmail(String toAddress, String firstName, int credits,
      int bonusCredits, BigDecimal amountUsd, String paymentSource, String transactionId,
      Instant timestamp, int newBalance, String locationName) {

    send(new String[] {toAddress}, "Your JukeANator receipt", buildReceiptBody(firstName, credits,
        bonusCredits, amountUsd, paymentSource, transactionId, timestamp, newBalance,
        locationName), "purchase receipt");
  }

  @Override
  public void sendAccountVerificationEmail(String toAddress, String firstName,
      String verificationUrl, Instant expiresAt) {

    StringBuilder body = new StringBuilder();
    body.append("Hi ").append(firstName).append(",\n\n");
    body.append("Thanks for creating a JukeANator account. Please confirm your email address by ")
        .append("opening the link below:\n\n");
    body.append(verificationUrl).append("\n\n");
    body.append("This link expires in ").append(timeUntil(expiresAt)).append(".\n\n");
    body.append("If you did not create this account, you can ignore this email.\n");

    send(new String[] {toAddress}, "Verify your JukeANator account", body.toString(),
        "account verification");
  }

  @Override
  public void sendPasswordResetEmail(String toAddress, String firstName, String resetUrl,
      Instant expiresAt) {

    StringBuilder body = new StringBuilder();
    body.append("Hi ").append(firstName).append(",\n\n");
    body.append("We received a request to reset the password for your JukeANator account. ")
        .append("Open the link below to choose a new password:\n\n");
    body.append(resetUrl).append("\n\n");
    body.append("This link can be used once and expires in ").append(timeUntil(expiresAt))
        .append(".\n\n");
    body.append("After you change your password, you can keep using that page or sign in to the ")
        .append("JukeANator app with your new password.\n\n");
    body.append("If you did not ask to reset your password, you can ignore this email. Your ")
        .append("password will not change.\n");

    send(new String[] {toAddress}, "Reset your JukeANator password", body.toString(),
        "password reset");
  }

  @Override
  public void sendFinancialLedgerSplitSummaryEmail(JukeboxSplitPeriodDto period) {

    if (financialLedgerRecipients.isEmpty()) {
      log.info("No email.financial-ledger-recipients configured; skipping split summary email "
          + "for period {}", period.persistentIdentity());
      return;
    }

    StringBuilder body = new StringBuilder();
    body.append("A jukebox split was finalized.\n\n");
    body.append("Period start: ").append(formatInstant(period.startDate())).append('\n');
    body.append("Period end: ").append(formatInstant(period.endDate())).append("\n\n");
    body.append("Cash: $").append(money(period.cashTotal())).append('\n');
    body.append("Credit card: $").append(money(period.cardTotal())).append('\n');
    body.append("Mobile: $").append(money(period.mobileTotal())).append('\n');
    body.append("Total earned: $").append(money(period.totalEarned())).append("\n\n");
    body.append("Split to owner: ").append(period.splitPercentageToOwner()).append("%\n");
    body.append("Amount due owner: $").append(money(period.amountDueOwner())).append('\n');
    body.append("Amount due operator: $").append(money(period.amountDueOperator())).append('\n');

    send(financialLedgerRecipients.toArray(String[]::new),
        "JukeANator split summary: " + formatInstant(period.startDate()) + " - "
            + formatInstant(period.endDate()),
        body.toString(), "financial ledger split summary");
  }

  @Override
  public void sendContactFeedbackEmail(List<String> toAddresses, String visitorEmail,
      String comments) {

    if (toAddresses == null || toAddresses.isEmpty()) {
      log.warn("Contact feedback received but no recipients are configured; dropping it.");
      return;
    }
    String subject = "Juke-A-Nator Feedback: " + formatInstant(Instant.now());
    String body = "From: " + (visitorEmail == null || visitorEmail.isBlank() ? "(not given)"
        : visitorEmail) + "\n\n" + (comments == null ? "" : comments);
    send(toAddresses.toArray(String[]::new), subject, body, "contact feedback",
        visitorEmail != null && visitorEmail.contains("@") ? visitorEmail.trim() : null);
  }

  @Override
  public void sendMobileTesterSignupEmail(List<String> toAddresses, String firstName,
      String lastName, String email, String phoneType, String remoteAddress) {

    if (toAddresses == null || toAddresses.isEmpty()) {
      log.warn("Mobile tester sign-up received but no recipients are configured; dropping it.");
      return;
    }
    boolean iphone = "IPHONE".equals(phoneType);
    String phone = iphone ? "iPhone" : "Android";
    String subject = "JukeANator mobile tester sign-up: " + firstName + " " + lastName + " ("
        + phone + ")";

    StringBuilder body = new StringBuilder();
    body.append("A new mobile app tester signed up on mobile_app_testing.html.\n\n");
    body.append("Name: ").append(firstName).append(' ').append(lastName).append('\n');
    body.append("Email: ").append(email).append('\n');
    body.append("Phone type: ").append(phone).append('\n');
    body.append("Signed up: ").append(formatInstant(Instant.now())).append('\n');
    body.append("From address: ").append(remoteAddress == null ? "-" : remoteAddress)
        .append("\n\n");
    body.append("Next step: ");
    if (iphone) {
      body.append("invite this email in App Store Connect, Users and Access, then add the ")
          .append("tester to the TestFlight group once they confirm they have accepted.\n");
    } else {
      body.append("add this email to the Play Console Internal testing tester list, then ")
          .append("email the tester the opt-in link (Testers tab, Copy link).\n");
    }
    body.append("Reply to this email to write to the tester.\n");

    send(toAddresses.toArray(String[]::new), subject, body.toString(),
        "mobile tester sign-up", email);
  }

  // A bad SMTP config or transient network failure must never fail or roll back the operation
  // that triggered the email -- log and move on.
  private void send(String[] toAddresses, String subject, String text, String description) {
    send(toAddresses, subject, text, description, null);
  }

  private void send(String[] toAddresses, String subject, String text, String description,
      String replyTo) {
    try {
      SimpleMailMessage message = new SimpleMailMessage();
      message.setFrom(fromAddress);
      if (replyTo != null) {
        message.setReplyTo(replyTo);
      }
      message.setTo(toAddresses);
      message.setSubject(subject);
      message.setText(text);
      mailSender.send(message);
    } catch (Exception e) {
      log.warn("Failed to send {} email to {}: {}", description, String.join(", ", toAddresses),
          e.getMessage());
    }
  }

  private String buildReceiptBody(String firstName, int credits, int bonusCredits,
      BigDecimal amountUsd, String paymentSource, String transactionId, Instant timestamp,
      int newBalance, String locationName) {

    StringBuilder body = new StringBuilder();
    body.append("Hi ").append(firstName).append(",\n\n");
    body.append("Thanks for your purchase! Here's your receipt:\n\n");
    body.append("Credits added: ").append(credits);
    if (bonusCredits > 0) {
      body.append(" (+").append(bonusCredits).append(" bonus)");
    }
    body.append('\n');
    if (locationName != null) {
      // Credits are bought for one location and can be used only there.
      body.append("Location: ").append(locationName)
          .append(" (these credits can be used only at this location)\n");
    }
    body.append("Amount charged: $").append(money(amountUsd)).append('\n');
    body.append("Payment method: ").append(paymentSource).append('\n');
    body.append("Transaction ID: ").append(transactionId).append('\n');
    body.append("Date: ").append(TIMESTAMP_FORMAT.format(timestamp)).append('\n');
    body.append("New balance").append(locationName != null ? " at " + locationName : "")
        .append(": ").append(newBalance).append(" credits\n\n");
    body.append("Enjoy playing music!\n");
    return body.toString();
  }

  /**
   * How long until {@code expiresAt}, e.g. "1 hour" or "24 hours". A link's expiry is given as a
   * length of time, never a clock time: the server's clock (UTC in production) is not the reader's
   * time zone. Rounded to the nearest minute, so the moments between issuing the link and sending
   * the email do not turn "1 hour" into "59 minutes".
   */
  static String timeUntil(Instant expiresAt) {

    long minutes = Math.max(0, Math.round(
        java.time.Duration.between(Instant.now(), expiresAt).toSeconds() / 60.0));
    if (minutes >= 60 && (minutes % 60 == 0 || minutes >= 120)) {
      long hours = Math.round(minutes / 60.0);
      return hours + (hours == 1 ? " hour" : " hours");
    }
    if (minutes <= 1) {
      return "1 minute";
    }
    return minutes + " minutes";
  }

  private static String money(BigDecimal amount) {
    return amount == null ? "0.00" : amount.setScale(2, RoundingMode.HALF_UP).toPlainString();
  }

  private static String formatInstant(Instant instant) {
    return instant == null ? "-" : TIMESTAMP_FORMAT.format(instant);
  }
}
