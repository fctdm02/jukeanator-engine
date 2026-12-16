package com.djt.jukeanator_engine.domain.email.listener;

import java.util.Objects;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Async;
import com.djt.jukeanator_engine.domain.common.security.SecurityContextPropagatingRunnable;
import com.djt.jukeanator_engine.domain.common.security.SystemPrincipal;
import com.djt.jukeanator_engine.domain.email.service.EmailService;
import com.djt.jukeanator_engine.domain.user.event.PasswordResetEmailRequestedEvent;

/**
 * Runs off the request thread ({@code @Async}) so a slow SMTP send never delays the HTTP response.
 * Recover Password is unauthenticated and that thread has no security context anyway, so the
 * {@link EmailService} call runs as the system principal ({@code ServiceSecurityAspect} rejects
 * unauthenticated service calls).
 */
public class PasswordResetEmailListener {

  private final EmailService emailService;

  public PasswordResetEmailListener(EmailService emailService) {
    this.emailService = Objects.requireNonNull(emailService);
  }

  @Async
  @EventListener
  public void onPasswordResetEmailRequested(PasswordResetEmailRequestedEvent event) {
    new SecurityContextPropagatingRunnable(() -> emailService.sendPasswordResetEmail(
        event.emailAddress(), event.firstName(), event.resetUrl(), event.expiresAt()),
        SystemPrincipal.SystemAuthenticationToken.INSTANCE).run();
  }
}
