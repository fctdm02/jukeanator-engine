package com.djt.jukeanator_engine.domain.useractivity.web;

import java.util.Set;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import com.djt.jukeanator_engine.domain.useractivity.model.UserActivitySource;

/**
 * Where a Web/Mobile request came from: browser or native app, the client's IP address and its
 * {@code User-Agent}.
 *
 * <p>
 * The native app is told apart by its {@code Origin} header: the Capacitor wrapper serves the
 * bundled Web/Mobile UI from the device itself, as {@code capacitor://localhost} on iOS and {@code
 * https://localhost} on Android (the same origins {@code SecurityConfig}'s CORS policy allows), so
 * every API call it makes carries one of those. A browser on www.jukeanator.com is same-origin and
 * sends either no {@code Origin} or its own.
 *
 * <p>
 * The address is {@link HttpServletRequest#getRemoteAddr()}: on the production master nginx
 * forwards {@code X-Forwarded-For} and {@code server.forward-headers-strategy: native} makes that
 * the real client address.
 */
public record WebActivityClient(UserActivitySource source, String clientAddress,
    String userAgent) {

  static final Set<String> NATIVE_APP_ORIGINS = Set.of("capacitor://localhost",
      "https://localhost", "http://localhost", "ionic://localhost");

  public static WebActivityClient from(HttpServletRequest request) {
    String origin = request.getHeader("Origin");
    UserActivitySource source = origin != null && NATIVE_APP_ORIGINS.contains(origin.strip())
        ? UserActivitySource.MOBILE_APP
        : UserActivitySource.WEB;
    return new WebActivityClient(source, request.getRemoteAddr(), request.getHeader("User-Agent"));
  }

  /** The client of the HTTP request this thread is serving, or {@code null} if there is none. */
  public static WebActivityClient current() {
    RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
    return attributes instanceof ServletRequestAttributes servletAttributes
        ? from(servletAttributes.getRequest())
        : null;
  }
}
