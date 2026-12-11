package com.djt.jukeanator_engine.domain.useractivity.web;

import java.util.HashMap;
import java.util.Map;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;
import com.djt.jukeanator_engine.domain.common.security.SystemPrincipal;
import com.djt.jukeanator_engine.domain.useractivity.model.UserActivityRecord;
import com.djt.jukeanator_engine.domain.useractivity.model.UserActivityType;
import com.djt.jukeanator_engine.domain.useractivity.service.UserActivityService;

/**
 * Records Web/Mobile UI activity that has no service-level hook of its own -- opening the home
 * screen, signing in, registering, searching, and viewing an artist or album -- for signed-in users
 * and anonymous visitors alike, with the client's IP address, {@code User-Agent} and whether it was
 * a browser or the native app (see {@link WebActivityClient}). Queue actions are recorded by {@code
 * SongQueueActivityTrackingAspect} instead.
 *
 * <p>
 * Runs in {@code afterCompletion}, so only successful (2xx) requests are recorded, and the actual
 * write is asynchronous (see {@code UserActivityService}): nothing here can slow down or fail the
 * request. Requests authenticated with a location API key (slave-to-master traffic) are never
 * recorded.
 */
public class WebActivityInterceptor implements HandlerInterceptor {

  private static final Logger log = LoggerFactory.getLogger(WebActivityInterceptor.class);

  /**
   * Request attribute a controller sets to name the acting user when the request itself is not yet
   * authenticated (sign-in, registration). See {@link #setActingUsername}.
   */
  static final String ACTING_USERNAME_ATTRIBUTE =
      WebActivityInterceptor.class.getName() + ".actingUsername";

  private static final String LOCATION_PREFIX = "/api/locations/{locationId}/song-library";

  private final UserActivityService userActivityService;

  public WebActivityInterceptor(UserActivityService userActivityService) {
    this.userActivityService = userActivityService;
  }

  /**
   * Names the user a not-yet-authenticated request acts for (the email address that just signed in
   * or registered). A no-op outside an HTTP request.
   */
  public static void setActingUsername(String username) {
    RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
    if (attributes != null && username != null) {
      attributes.setAttribute(ACTING_USERNAME_ATTRIBUTE, username.strip(),
          RequestAttributes.SCOPE_REQUEST);
    }
  }

  @Override
  public void afterCompletion(HttpServletRequest request, HttpServletResponse response,
      Object handler, Exception ex) {

    if (ex != null || response.getStatus() < 200 || response.getStatus() >= 300) {
      return;
    }
    try {
      recordActivity(request);
    } catch (RuntimeException e) {
      // Activity tracking must never affect the request it observes.
      log.warn("Could not record web activity for {} {}", request.getMethod(),
          request.getRequestURI(), e);
    }
  }

  private void recordActivity(HttpServletRequest request) {

    Object patternAttribute =
        request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
    if (patternAttribute == null) {
      return;
    }
    String pattern = patternAttribute.toString();
    String method = request.getMethod();
    Map<String, Object> details = new HashMap<>();
    UserActivityType type;

    if ("POST".equals(method) && pattern.equals("/api/users/login")) {
      type = UserActivityType.SIGN_IN;
    } else if ("POST".equals(method) && pattern.equals("/api/users/register")) {
      type = UserActivityType.ACCOUNT_REGISTERED;
    } else if (!"GET".equals(method)) {
      return;
    } else if (pattern.equals("/api/users/home") || pattern.equals("/api/users/home-public")) {
      type = UserActivityType.HOME_VIEWED;
    } else if (pattern.equals(LOCATION_PREFIX + "/search")) {
      // Paging through the results of a search is not another search.
      if (isLaterPage(request, "artistPage") || isLaterPage(request, "albumPage")
          || isLaterPage(request, "songPage")) {
        return;
      }
      type = UserActivityType.SEARCH_QUERY;
      putIfPresent(details, "query", request.getParameter("searchFor"));
    } else if (pattern.equals(LOCATION_PREFIX + "/artists/{id}")) {
      type = UserActivityType.ARTIST_VIEWED;
      putIfPresent(details, "artistId", uriVariable(request, "id"));
    } else if (pattern.equals(LOCATION_PREFIX + "/artist")) {
      type = UserActivityType.ARTIST_VIEWED;
      putIfPresent(details, "artistName", request.getParameter("artistName"));
    } else if (pattern.equals(LOCATION_PREFIX + "/albums/{id}")) {
      type = UserActivityType.ALBUM_VIEWED;
      putIfPresent(details, "albumId", uriVariable(request, "id"));
    } else if (pattern.equals(LOCATION_PREFIX + "/albums/browse")
        && request.getParameter("genreId") != null && !request.getParameter("genreId").isBlank()) {
      // The Genre detail screen pages through /albums/browse?genreId=; only its first page (or a
      // change of sort, which reloads page 0) is a genre view.
      if (isLaterPage(request, "page")) {
        return;
      }
      type = UserActivityType.GENRE_VIEWED;
      putIfPresent(details, "genreId", request.getParameter("genreId"));
    } else {
      return;
    }

    Authentication auth = SecurityContextHolder.getContext().getAuthentication();
    if (auth != null && auth.getAuthorities().stream()
        .anyMatch(a -> "ROLE_LOCATION".equals(a.getAuthority()))) {
      return; // a slave calling master, not a person
    }
    String username = resolveUsername(request, auth);
    if (SystemPrincipal.SYSTEM_USERNAME.equals(username)) {
      return;
    }

    WebActivityClient client = WebActivityClient.from(request);
    userActivityService.recordWebActivity(resolveLocationId(request), client.source(), username,
        type, details, client.clientAddress(), client.userAgent());
  }

  private static String resolveUsername(HttpServletRequest request, Authentication auth) {
    Object acting = request.getAttribute(ACTING_USERNAME_ATTRIBUTE);
    if (acting instanceof String actingUsername && !actingUsername.isBlank()) {
      return actingUsername;
    }
    if (auth == null || !auth.isAuthenticated() || auth instanceof AnonymousAuthenticationToken) {
      return UserActivityRecord.ANONYMOUS_USERNAME;
    }
    return auth.getName();
  }

  private static Integer resolveLocationId(HttpServletRequest request) {
    String value = uriVariable(request, "locationId");
    if (value == null) {
      value = request.getParameter("locationId");
    }
    if (value == null || value.isBlank()) {
      return null;
    }
    try {
      return Integer.valueOf(value.strip());
    } catch (NumberFormatException e) {
      return null;
    }
  }

  @SuppressWarnings("unchecked")
  private static String uriVariable(HttpServletRequest request, String name) {
    Object variables = request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE);
    return variables instanceof Map<?, ?> map ? ((Map<String, String>) map).get(name) : null;
  }

  private static boolean isLaterPage(HttpServletRequest request, String parameter) {
    String value = request.getParameter(parameter);
    return value != null && !value.isBlank() && !"0".equals(value.strip());
  }

  private static void putIfPresent(Map<String, Object> details, String key, String value) {
    if (value != null && !value.isBlank()) {
      details.put(key, value.strip());
    }
  }
}
