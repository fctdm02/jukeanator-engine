package com.djt.jukeanator_engine.domain.useractivity.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.servlet.HandlerMapping;
import com.djt.jukeanator_engine.domain.useractivity.model.UserActivityRecord;
import com.djt.jukeanator_engine.domain.useractivity.model.UserActivitySource;
import com.djt.jukeanator_engine.domain.useractivity.model.UserActivityType;
import com.djt.jukeanator_engine.domain.useractivity.service.UserActivityService;

class WebActivityInterceptorTest {

  private static final String SONG_LIBRARY = "/api/locations/{locationId}/song-library";
  private static final String CHROME_UA =
      "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/131.0 Safari/537.36";

  private UserActivityService userActivityService;
  private WebActivityInterceptor interceptor;
  private MockHttpServletResponse response;

  @BeforeEach
  void setUp() {
    userActivityService = mock(UserActivityService.class);
    interceptor = new WebActivityInterceptor(userActivityService);
    response = new MockHttpServletResponse();
    response.setStatus(200);
  }

  @AfterEach
  void tearDown() {
    SecurityContextHolder.clearContext();
    RequestContextHolder.resetRequestAttributes();
  }

  private static MockHttpServletRequest request(String method, String pattern,
      Map<String, String> uriVariables) {
    MockHttpServletRequest request = new MockHttpServletRequest(method, "/irrelevant");
    request.setAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE, pattern);
    request.setAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE, uriVariables);
    request.setRemoteAddr("203.0.113.7");
    request.addHeader("User-Agent", CHROME_UA);
    return request;
  }

  @Test
  void anonymousBrowserSearch_isRecordedAsWeb_withAddressAndQuery() {
    MockHttpServletRequest request =
        request("GET", SONG_LIBRARY + "/search", Map.of("locationId", "12"));
    request.setParameter("searchFor", " beatles ");
    SecurityContextHolder.getContext().setAuthentication(new AnonymousAuthenticationToken("key",
        "anonymousUser", List.of(new SimpleGrantedAuthority("ROLE_ANONYMOUS"))));

    interceptor.afterCompletion(request, response, null, null);

    verify(userActivityService).recordWebActivity(Integer.valueOf(12), UserActivitySource.WEB,
        UserActivityRecord.ANONYMOUS_USERNAME, UserActivityType.SEARCH_QUERY,
        Map.of("query", "beatles"), "203.0.113.7", CHROME_UA);
  }

  @Test
  void nativeAppOrigin_isRecordedAsMobileApp_underTheSignedInUser() {
    MockHttpServletRequest request =
        request("GET", SONG_LIBRARY + "/albums/{id}", Map.of("locationId", "3", "id", "44"));
    request.addHeader("Origin", "capacitor://localhost");
    SecurityContextHolder.getContext().setAuthentication(
        new UsernamePasswordAuthenticationToken("pat@example.com", null,
            List.of(new SimpleGrantedAuthority("ROLE_USER"))));

    interceptor.afterCompletion(request, response, null, null);

    verify(userActivityService).recordWebActivity(Integer.valueOf(3),
        UserActivitySource.MOBILE_APP, "pat@example.com", UserActivityType.ALBUM_VIEWED,
        Map.of("albumId", "44"), "203.0.113.7", CHROME_UA);
  }

  @Test
  void signIn_isRecordedUnderTheActingUsername_withNoLocation() {
    MockHttpServletRequest request = request("POST", "/api/users/login", Map.of());
    RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    WebActivityInterceptor.setActingUsername("pat@example.com");

    interceptor.afterCompletion(request, response, null, null);

    verify(userActivityService).recordWebActivity(null, UserActivitySource.WEB,
        "pat@example.com", UserActivityType.SIGN_IN, Map.of(), "203.0.113.7", CHROME_UA);
  }

  @Test
  void homeScreen_takesItsLocationFromTheQueryParameter() {
    MockHttpServletRequest request = request("GET", "/api/users/home-public", Map.of());
    request.setParameter("locationId", "9");

    interceptor.afterCompletion(request, response, null, null);

    verify(userActivityService).recordWebActivity(eq(Integer.valueOf(9)),
        eq(UserActivitySource.WEB), eq(UserActivityRecord.ANONYMOUS_USERNAME),
        eq(UserActivityType.HOME_VIEWED), eq(Map.of()), any(), any());
  }

  @Test
  void laterPageOfASearch_isNotRecorded() {
    MockHttpServletRequest request =
        request("GET", SONG_LIBRARY + "/search", Map.of("locationId", "12"));
    request.setParameter("searchFor", "beatles");
    request.setParameter("songPage", "2");

    interceptor.afterCompletion(request, response, null, null);

    verifyNoInteractions(userActivityService);
  }

  @Test
  void failedRequest_isNotRecorded() {
    MockHttpServletRequest request = request("POST", "/api/users/login", Map.of());
    response.setStatus(401);

    interceptor.afterCompletion(request, response, null, null);

    verifyNoInteractions(userActivityService);
  }

  @Test
  void slaveTrafficAuthenticatedWithALocationApiKey_isNotRecorded() {
    MockHttpServletRequest request =
        request("GET", SONG_LIBRARY + "/artists/{id}", Map.of("locationId", "3", "id", "5"));
    SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
        Integer.valueOf(3), null, List.of(new SimpleGrantedAuthority("ROLE_LOCATION"))));

    interceptor.afterCompletion(request, response, null, null);

    verifyNoInteractions(userActivityService);
  }

  @Test
  void untrackedEndpoint_isNotRecorded() {
    interceptor.afterCompletion(request("GET", SONG_LIBRARY + "/genres",
        Map.of("locationId", "3")), response, null, null);

    verify(userActivityService, never()).recordWebActivity(any(), any(), any(), any(), any(),
        any(), any());
  }

  @Test
  void webActivityClient_withoutAnHttpRequest_isNull() {
    assertNull(WebActivityClient.current());
  }

  @Test
  void hostnameResolver_onlyLooksUpIpLiterals() {
    assertTrue(HostnameResolver.isIpLiteral("203.0.113.7"));
    assertTrue(HostnameResolver.isIpLiteral("2001:db8::1"));
    assertFalse(HostnameResolver.isIpLiteral("www.example.com"));
    assertFalse(HostnameResolver.isIpLiteral(""));
    assertFalse(HostnameResolver.isIpLiteral(null));
    assertEquals(Map.of(), new HostnameResolver(java.time.Duration.ofMillis(10))
        .resolve(List.of("not-an-address")));
  }
}
