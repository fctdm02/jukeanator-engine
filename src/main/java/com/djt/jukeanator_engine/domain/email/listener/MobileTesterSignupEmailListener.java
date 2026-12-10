package com.djt.jukeanator_engine.domain.email.listener;

import java.util.Objects;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Async;
import com.djt.jukeanator_engine.domain.common.security.SecurityContextPropagatingRunnable;
import com.djt.jukeanator_engine.domain.common.security.SystemPrincipal;
import com.djt.jukeanator_engine.domain.email.service.EmailService;
import com.djt.jukeanator_engine.domain.licenseserver.event.MobileTesterSignupSubmittedEvent;

/**
 * Emails a mobile app tester sign-up off the request thread ({@code @Async}) so a slow SMTP send
 * never delays the visitor's confirmation. The form is anonymous, so the {@link EmailService} call
 * runs as the system principal ({@code ServiceSecurityAspect} rejects unauthenticated service
 * calls).
 */
public class MobileTesterSignupEmailListener {

  private final EmailService emailService;

  public MobileTesterSignupEmailListener(EmailService emailService) {
    this.emailService = Objects.requireNonNull(emailService);
  }

  @Async
  @EventListener
  public void onMobileTesterSignupSubmitted(MobileTesterSignupSubmittedEvent event) {
    new SecurityContextPropagatingRunnable(() -> emailService.sendMobileTesterSignupEmail(
        event.recipients(), event.firstName(), event.lastName(), event.email(),
        event.phoneType(), event.remoteAddress()),
        SystemPrincipal.SystemAuthenticationToken.INSTANCE).run();
  }
}
