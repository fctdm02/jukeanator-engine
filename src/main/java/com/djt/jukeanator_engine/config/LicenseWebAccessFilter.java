package com.djt.jukeanator_engine.config;

import java.io.IOException;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.List;
import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.util.AntPathMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

import com.djt.jukeanator_engine.domain.license.model.LicenseFeatures;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Refuses the Web/Mobile interface when the license does not include it
 * ({@link LicenseFeatures#webInterface()} is false: Free/Trial and Lite). Blocks the web UI under
 * {@code /app}, the patron REST API and the WebSocket endpoint with 403. Requests from this
 * computer itself (loopback) are let through, so local tools keep working; the kiosk's own Swing
 * UI calls the services directly and is not affected. The license is read on every request, so a
 * newly installed license applies at once. Not registered on master, which has no license.
 */
public class LicenseWebAccessFilter extends OncePerRequestFilter {

  private static final Logger log = LoggerFactory.getLogger(LicenseWebAccessFilter.class);

  static final String MESSAGE =
      "The web interface requires a Professional or Commercial JukeANator license.";

  private static final List<String> BLOCKED_PATTERNS = List.of("/", "/index.html", "/app",
      "/app/**", "/api/locations/**", "/api/users/**", "/ws/**", "/get-app");

  private final Supplier<LicenseFeatures> licenseFeatures;
  private final AntPathMatcher matcher = new AntPathMatcher();
  private volatile long lastLogMillis;

  public LicenseWebAccessFilter(Supplier<LicenseFeatures> licenseFeatures) {
    this.licenseFeatures = licenseFeatures;
  }

  @Override
  protected boolean shouldNotFilter(HttpServletRequest request) {
    String path = request.getRequestURI().substring(request.getContextPath().length());
    return BLOCKED_PATTERNS.stream().noneMatch(pattern -> matcher.match(pattern, path));
  }

  @Override
  protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
      FilterChain filterChain) throws ServletException, IOException {

    LicenseFeatures features = licenseFeatures.get();
    if (features == null || features.webInterface() || isLoopback(request.getRemoteAddr())) {
      filterChain.doFilter(request, response);
      return;
    }

    long now = System.currentTimeMillis();
    if (now - lastLogMillis > 60_000L) {
      lastLogMillis = now;
      log.warn("[LICENSE] Refused web request {} {} from {}: {}", request.getMethod(),
          request.getRequestURI(), request.getRemoteAddr(), MESSAGE);
    }
    response.sendError(HttpStatus.FORBIDDEN.value(), MESSAGE);
  }

  static boolean isLoopback(String remoteAddr) {
    if (remoteAddr == null || remoteAddr.isBlank()) {
      return false;
    }
    try {
      // getByName on a literal IP address does no DNS lookup.
      return InetAddress.getByName(remoteAddr).isLoopbackAddress();
    } catch (UnknownHostException e) {
      return false;
    }
  }
}
