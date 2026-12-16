package com.djt.jukeanator_engine.domain.email.service;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import com.djt.jukeanator_engine.domain.financialledger.dto.JukeboxSplitPeriodDto;

/**
 * Sends every email this app produces. Implementations log and swallow send failures, so a bad
 * SMTP config never fails the operation that triggered the email.
 *
 * <p>A plain interface (not just a concrete class) so {@code @Async} can proxy it via the JDK
 * interface-proxy mode this app runs under (see {@code spring.aop.proxy-target-class: false} in
 * application.yml) — a concrete class there would silently fail to proxy.
 */
public interface EmailService {

  /** The Add Funds receipt (Web/Mobile UI). */
  void sendPurchaseReceiptEmail(String toAddress, String firstName, int credits, int bonusCredits,
      BigDecimal amountUsd, String paymentSource, String transactionId, Instant timestamp,
      int newBalance, String locationName);

  /** The Create Account verification link (Web/Mobile UI). */
  void sendAccountVerificationEmail(String toAddress, String firstName, String verificationUrl,
      Instant expiresAt);

  /** The Recover Password link (Web/Mobile UI). */
  void sendPasswordResetEmail(String toAddress, String firstName, String resetUrl,
      Instant expiresAt);

  /**
   * The Financial Ledger split summary (JFC/Swing UI), sent to {@code
   * email.financial-ledger-recipients}; a no-op when that list is empty.
   */
  void sendFinancialLedgerSplitSummaryEmail(JukeboxSplitPeriodDto period);

  /**
   * The public website's contact/feedback form (master mode, legacy {@code command=feedback}).
   * Sent to {@code toAddresses} with the visitor's address, when present, as the Reply-To.
   */
  void sendContactFeedbackEmail(List<String> toAddresses, String visitorEmail, String comments);

  /**
   * A mobile app tester sign-up from {@code /mobile_app_testing.html} (master mode). Sent only to
   * {@code toAddresses}, never to the tester, with the tester's address as the Reply-To.
   */
  void sendMobileTesterSignupEmail(List<String> toAddresses, String firstName, String lastName,
      String email, String phoneType, String remoteAddress);
}
