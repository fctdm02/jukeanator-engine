package com.djt.jukeanator_engine.web.getapp;

import java.net.URI;
import java.util.Locale;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/**
 * {@code /get-app}: the one permanent address encoded in the jukebox QR codes. It sends an iPhone
 * or iPad to the App Store and an Android phone to Google Play, using the listing links in
 * {@link MobileAppProperties}. Until an app is published (its store URL left blank), those phones
 * go to the store's own home page, so printed QR codes never need to change. Everyone else
 * (desktop browsers, other phones, crawlers) goes to the website's home page, never to the
 * Web/Mobile UI at /app/, so that bots following the link do not open web UI sessions.
 *
 * <p>The redirect is temporary (302) and never cached, so changing a store URL takes effect on the
 * next scan.
 */
@RestController
public class GetAppController {

  // TODO: once the apps are publicly available, set mobile-app.ios-store-url and
  // mobile-app.android-store-url in the production application.yml to the JukeANator listings;
  // these store home pages are only the fallback until then.
  static final String APP_STORE_HOME_URL = "https://apps.apple.com/";
  static final String GOOGLE_PLAY_HOME_URL = "https://play.google.com/store/apps";

  /** Desktop browsers, other phones and crawlers: the website's home page. */
  static final String OTHER_URL = "/";

  private final MobileAppProperties properties;

  public GetAppController(MobileAppProperties properties) {
    this.properties = properties;
  }

  @GetMapping("/get-app")
  public ResponseEntity<Void> getApp(
      @RequestHeader(value = HttpHeaders.USER_AGENT, required = false) String userAgent) {
    return ResponseEntity.status(HttpStatus.FOUND)
        .location(URI.create(destinationFor(userAgent)))
        .cacheControl(CacheControl.noStore())
        .header(HttpHeaders.VARY, HttpHeaders.USER_AGENT)
        .build();
  }

  /** The store or page a browser with this User-Agent should go to. */
  String destinationFor(String userAgent) {
    String agent = userAgent == null ? "" : userAgent.toLowerCase(Locale.ROOT);
    // iPadOS 13+ Safari reports itself as a Mac by default, so such iPads get the home page.
    if (agent.contains("iphone") || agent.contains("ipad") || agent.contains("ipod")) {
      return urlOrDefault(properties.getIosStoreUrl(), APP_STORE_HOME_URL);
    }
    if (agent.contains("android")) {
      return urlOrDefault(properties.getAndroidStoreUrl(), GOOGLE_PLAY_HOME_URL);
    }
    return OTHER_URL;
  }

  private static String urlOrDefault(String url, String defaultUrl) {
    return StringUtils.hasText(url) ? url.trim() : defaultUrl;
  }
}
