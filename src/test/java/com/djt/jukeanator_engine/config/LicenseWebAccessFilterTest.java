package com.djt.jukeanator_engine.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import com.djt.jukeanator_engine.domain.license.model.LicenseFeatures;

class LicenseWebAccessFilterTest {

  private static MockHttpServletResponse request(LicenseFeatures features, String uri,
      String remoteAddr, MockFilterChain chain) throws Exception {
    MockHttpServletRequest request = new MockHttpServletRequest("GET", uri);
    request.setRemoteAddr(remoteAddr);
    MockHttpServletResponse response = new MockHttpServletResponse();
    new LicenseWebAccessFilter(() -> features).doFilter(request, response, chain);
    return response;
  }

  @Test
  void freeTrialAndLite_refuseRemoteWebRequests() throws Exception {
    for (LicenseFeatures features : new LicenseFeatures[] {LicenseFeatures.FREE_TRIAL,
        LicenseFeatures.LITE}) {
      for (String uri : new String[] {"/app/index.html", "/api/locations/1/song-library/albums",
          "/api/users/login", "/ws/info"}) {
        MockFilterChain chain = new MockFilterChain();
        MockHttpServletResponse response = request(features, uri, "192.168.1.50", chain);
        assertEquals(403, response.getStatus(), uri);
        assertEquals(LicenseWebAccessFilter.MESSAGE, response.getErrorMessage());
        assertNull(chain.getRequest(), uri + " should not reach the rest of the chain");
      }
    }
  }

  @Test
  void professionalAndCommercial_allowWebRequests() throws Exception {
    for (LicenseFeatures features : new LicenseFeatures[] {LicenseFeatures.PROFESSIONAL,
        LicenseFeatures.UNLIMITED}) {
      MockFilterChain chain = new MockFilterChain();
      MockHttpServletResponse response =
          request(features, "/api/locations/1/song-library/albums", "192.168.1.50", chain);
      assertEquals(200, response.getStatus());
      assertNotNull(chain.getRequest());
    }
  }

  @Test
  void loopbackRequestsAreAlwaysAllowed() throws Exception {
    MockFilterChain chain = new MockFilterChain();
    request(LicenseFeatures.FREE_TRIAL, "/app/index.html", "127.0.0.1", chain);
    assertNotNull(chain.getRequest());
    assertTrue(LicenseWebAccessFilter.isLoopback("::1"));
    assertFalse(LicenseWebAccessFilter.isLoopback("10.0.0.5"));
  }

  @Test
  void otherPathsAreNotAffected() throws Exception {
    MockFilterChain chain = new MockFilterChain();
    request(LicenseFeatures.FREE_TRIAL, "/order.html", "192.168.1.50", chain);
    assertNotNull(chain.getRequest(), "marketing pages are not part of the web interface");
  }
}
