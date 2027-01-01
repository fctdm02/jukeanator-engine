package com.djt.jukeanator_engine.config;

import java.util.List;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import com.djt.jukeanator_engine.domain.common.security.JwtAuthenticationFilter;
import com.djt.jukeanator_engine.domain.license.service.LicenseFeaturesLookup;
import com.djt.jukeanator_engine.domain.license.service.LicenseService;
import com.djt.jukeanator_engine.domain.licenseserver.controller.LegacyFrontController;
import com.djt.jukeanator_engine.domain.location.security.LocationApiKeyAuthenticationFilter;

@Configuration
@EnableWebSecurity
public class SecurityConfig {

  private static final Logger log = LoggerFactory.getLogger(SecurityConfig.class);

  private final JwtAuthenticationFilter jwtFilter;

  // Only present in master mode (see LocationConfig) — standalone/slave deployments never
  // construct this bean, so this is empty and the sync routes below simply never see traffic.
  private final Optional<LocationApiKeyAuthenticationFilter> locationApiKeyFilter;

  // Refuses the web interface when the license does not include it (Free/Trial, Lite). Master has
  // no LicenseService, so there every request passes.
  private final LicenseWebAccessFilter licenseWebAccessFilter;

  public SecurityConfig(JwtAuthenticationFilter jwtFilter,
      Optional<LocationApiKeyAuthenticationFilter> locationApiKeyFilter,
      ObjectProvider<LicenseService> licenseService) {
    this.jwtFilter = jwtFilter;
    this.locationApiKeyFilter = locationApiKeyFilter;
    this.licenseWebAccessFilter =
        new LicenseWebAccessFilter(new LicenseFeaturesLookup(licenseService));
  }

  @Bean
  public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
    http.csrf(csrf -> csrf.disable())
        // CORS preflights are answered by corsConfigurationSource() before authorization runs.
        .cors(Customizer.withDefaults())
        .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .exceptionHandling(ex -> ex
            // No/invalid/expired JWT on a protected endpoint → 401, not the default 403, so the
            // web UI can tell "you need to log in" apart from "you're logged in but not allowed".
            .authenticationEntryPoint((request, response, authException) -> {
              log.warn("[SECURITY] 401 Unauthorized: {} {} from {} — {}", request.getMethod(),
                  request.getRequestURI(), request.getRemoteAddr(), authException.getMessage());
              response.sendError(HttpStatus.UNAUTHORIZED.value(), authException.getMessage());
            })
            // Authenticated but lacking the required role (e.g. non-admin hitting an admin route).
            .accessDeniedHandler((request, response, accessDeniedException) -> {
              log.warn("[SECURITY] 403 Forbidden: {} {} from {} — {}", request.getMethod(),
                  request.getRequestURI(), request.getRemoteAddr(), accessDeniedException.getMessage());
              response.sendError(HttpStatus.FORBIDDEN.value(), accessDeniedException.getMessage());
            }))
        .authorizeHttpRequests(auth -> auth

            // ── Public: auth endpoints ────────────────────────────────────────
            .requestMatchers("/api/users/register", "/api/users/login",
                "/api/users/resend-verification").permitAll()
            // Recover Password: the emailed token in the body is the credential.
            .requestMatchers(HttpMethod.POST, "/api/users/recover-password",
                "/api/users/password-reset/check", "/api/users/password-reset").permitAll()
            // The refresh token in the body is the credential (the JWT may have expired).
            .requestMatchers(HttpMethod.POST, "/api/users/refresh", "/api/users/logout").permitAll()
            .requestMatchers(HttpMethod.GET, "/api/users/verify").permitAll()
            .requestMatchers(HttpMethod.GET, "/api/users/credit-packages", "/api/users/home-public",
                "/api/users/own-location-id", "/api/users/own-location",
                "/api/users/pricing-config").permitAll()

            // ── Public: static web UI assets and the websocket handshake ─────
            // /ws-slave/** (master-mode only) is the same story as /ws/**: the HTTP handshake
            // itself can't carry STOMP headers, so real auth happens one layer up, at the STOMP
            // CONNECT frame (StompJwtChannelInterceptor / StompLocationApiKeyChannelInterceptor).
            // The Web/Mobile UI lives under /app/ (see StaticSiteConfig); "/" is the public
            // marketing home page on master and a redirect to /app/ elsewhere.
            .requestMatchers("/", "/index.html", "/app", "/app/**", "/get-app", "/images/**",
                "/favicon.ico", "/favicon-16x16.png", "/favicon-32x32.png",
                "/apple-touch-icon.png", "/android-chrome-192x192.png",
                "/android-chrome-512x512.png", "/ws/**", "/ws-slave/**")
            .permitAll()

            // ── Public: container error-page forward ──────────────────────────
            // response.sendError() triggers an internal forward to /error, which re-enters this
            // filter chain as a new request. Without this, that forward gets blocked too and
            // silently overwrites the real 401/403 status set by the handlers below.
            .requestMatchers("/error").permitAll()

            // ── Master-mode only: legacy jukeanator.com license server + public website ──
            // Legacy MP3Jukeboxx installs call /FrontController anonymously over plain HTTP and
            // download auto-updates from /temp/** -- never require auth or HTTPS on these.
            .requestMatchers("/FrontController", "/servlet/FrontController", "/temp/**",
                "/*.jsp")
            .permitAll()
            // Extensionless legacy page names (/order, /faq, ...) that LegacyFrontController 301s
            // to the .html pages; only those exact names, so nothing else is opened.
            .requestMatchers(LegacyFrontController.PAGE_COMMANDS.stream()
                .map(page -> "/" + page).toArray(String[]::new))
            .permitAll()
            // Mobile app tester sign-up form on /mobile_app_testing.html (honeypot + rate limit
            // in MobileTesterSignupController).
            .requestMatchers(HttpMethod.POST, "/api/mobile-testers/signup").permitAll()
            // Static marketing pages and assets at the site root, the web UI under /app/, the
            // license and activity admin page shells (their APIs below are admin-only), and
            // well-known files.
            .requestMatchers("/*.html", "/*.htm", "/*.pdf", "/*.xml", "/*.txt", "/*.jpg",
                "/*.png", "/*.ico", "/*.gif", "/assets/**",
                "/admin/**", "/.well-known/**")
            .permitAll()
            .requestMatchers("/api/admin/licenses/**").hasRole("ADMIN")
            .requestMatchers("/api/admin/activity", "/api/admin/activity/**").hasRole("ADMIN")

            // Every song-library/song-player/song-queue route is location-scoped
            // (/api/locations/{locationId}/...) in every app.mode -- on standalone/slave the
            // locationId is the instance's own location.

            // ── Public: read-only music browsing ─────────────────────────────
            .requestMatchers(HttpMethod.GET, "/api/locations/*/song-library/popular",
                "/api/locations/*/song-library/popular/*",
                "/api/locations/*/song-library/search",
                "/api/locations/*/song-library/video-karaoke-types",
                "/api/locations/*/song-library/genres",
                "/api/locations/*/song-library/genres/**", "/api/locations/*/song-library/artists",
                "/api/locations/*/song-library/artists/**",
                "/api/locations/*/song-library/artistByAlbum/**",
                "/api/locations/*/song-library/albums",
                "/api/locations/*/song-library/albums/**",
                "/api/locations/*/song-library/songs/**", "/api/locations/*/song-library/artist")
            .permitAll()

            // ── Public: playback status and the queue (read-only) ────────────
            .requestMatchers(HttpMethod.GET, "/api/locations/*/song-player/nowPlayingSong",
                "/api/locations/*/song-player/playbackStatus")
            .permitAll()

            // ── Stream to Device: the stream token in the query string is the credential
            // (an <audio> element cannot send a JWT); SongStreamService checks it. Getting a
            // token (POST .../streamToken) and sending the stream log (POST .../streamLog) fall
            // under the catch-all: signed-in users only.
            // The phone app's native player polls streamStatus with the same token.
            .requestMatchers(HttpMethod.GET, "/api/locations/*/song-player/nowPlayingAudio",
                "/api/locations/*/song-player/nowPlayingPicture",
                "/api/locations/*/song-player/streamStatus")
            .permitAll()
            // Ending a stream session (an expired token is accepted, so the place is freed).
            .requestMatchers(HttpMethod.POST, "/api/locations/*/song-player/streamStop")
            .permitAll()

            // ── Public: license type and Stream to Device availability (Settings screen) ──
            .requestMatchers(HttpMethod.GET, "/api/server-info").permitAll()

            // ── Public: the running server's build date (Admin screen) ──
            .requestMatchers(HttpMethod.GET, "/api/build-info").permitAll()

            .requestMatchers(HttpMethod.GET, "/api/locations/*/song-queue/queuedSongs",
                "/api/locations/*/song-queue/highestPriority",
                "/api/locations/*/song-queue/queueRules")
            .permitAll()

            // ── Public: whether queue operations at a location require the device position ─
            .requestMatchers(HttpMethod.GET, "/api/locations/*/geo-fence").permitAll()

            // ── Public location picker (always empty outside master), admin-only provisioning ─
            .requestMatchers(HttpMethod.GET, "/api/locations").permitAll()
            // A slave learning its master-assigned id right after connecting; the controller
            // itself checks the location-api-key header (401 if it matches no location).
            .requestMatchers(HttpMethod.GET, "/api/locations/id-for-api-key").permitAll()
            .requestMatchers(HttpMethod.POST, "/api/locations").hasRole("ADMIN")

            // ── Master-mode only: bar-owner accounting, admin-only ─────────────
            .requestMatchers(HttpMethod.GET, "/api/locations/*/credit-ledger").hasRole("ADMIN")

            // ── Master-mode only: slave library sync + financial-ledger and user-activity
            // mirror sync, authenticated via the location-id/location-api-key headers
            // (LocationApiKeyAuthenticationFilter) ─
            .requestMatchers(HttpMethod.POST, "/api/locations/*/library-sync/**",
                "/api/locations/*/financial-ledger/**", "/api/locations/*/user-activity/**")
            .hasRole("LOCATION")
            // The slave's catch-up pull of the mobile/web spends master recorded against it.
            .requestMatchers(HttpMethod.GET, "/api/locations/*/financial-ledger/**")
            .hasRole("LOCATION")

            // ── Admin only: queue a whole album ───────────────────────────────
            // Patrons queue songs individually (or a playlist via addMultipleSongs).
            .requestMatchers(HttpMethod.POST, "/api/locations/*/song-queue/addAlbum")
            .hasRole("ADMIN")

            // ── Authenticated users: add, reorder and remove songs in the queue ──
            // Charged per action (see SongQueueController); move-up/move-down/remove mirror the
            // JFC/Swing Queue tab's actions.
            .requestMatchers(HttpMethod.POST, "/api/locations/*/song-queue/addSong",
                "/api/locations/*/song-queue/addMultipleSongs",
                "/api/locations/*/song-queue/checkSongsEligibility",
                "/api/locations/*/song-queue/moveSongUpInQueue",
                "/api/locations/*/song-queue/moveSongDownInQueue",
                "/api/locations/*/song-queue/removeSongDownFromQueue")
            .authenticated()

            // ── Admin only: song library mutations -- without these, any logged-in patron
            // could rescan the library or reset its statistics ─
            .requestMatchers(HttpMethod.POST, "/api/locations/*/song-library/scan",
                "/api/locations/*/song-library/scanNoPath",
                "/api/locations/*/song-library/resetSongStatistics",
                "/api/locations/*/song-library/restoreSongStatistics",
                "/api/locations/*/song-library/storeSongLibraryAndStatistics",
                "/api/locations/*/song-library/downloadAlbumCoverArt",
                "/api/locations/*/song-library/authenticateForAdminPanel",
                "/api/locations/*/song-library/changeAdminPassword",
                "/api/locations/*/song-library/albums/*/updateAlbumMetadata")
            .hasRole("ADMIN")

            // ── Admin only: queue management and player controls ──────────────
            .requestMatchers(HttpMethod.POST, "/api/locations/*/song-queue/flushQueue",
                "/api/locations/*/song-queue/randomizeQueue",
                "/api/locations/*/song-queue/saveQueueAsPlaylist",
                "/api/locations/*/song-queue/loadPlaylistIntoQueue")
            .hasRole("ADMIN")
            // Uncharged add/reorder/remove for the queue admin page (/queue_admin.html).
            .requestMatchers(HttpMethod.POST, "/api/locations/*/song-queue/admin/**")
            .hasRole("ADMIN")

            .requestMatchers(HttpMethod.POST, "/api/locations/*/song-player/next",
                "/api/locations/*/song-player/pause", "/api/locations/*/song-player/stop",
                "/api/locations/*/song-player/lockQueue", "/api/locations/*/song-player/unlockQueue")
            .hasRole("ADMIN")

            // ── Catch-all: anything not listed above requires authentication ──
            .anyRequest().authenticated())
        .addFilterBefore(jwtFilter, UsernamePasswordAuthenticationFilter.class)
        .addFilterBefore(licenseWebAccessFilter, JwtAuthenticationFilter.class);

    locationApiKeyFilter.ifPresent(
        filter -> http.addFilterAfter(filter, JwtAuthenticationFilter.class));

    return http.build();
  }

  /**
   * Cross-origin access to the REST API and /images/** for the native mobile app. The Capacitor
   * wrapper loads a bundled copy of the Web/Mobile UI from the device itself -- origin
   * capacitor://localhost on iOS, https://localhost on Android -- so its calls to /api/** are
   * cross-origin. The Web UI on
   * jukeanator.com is allowed too, for a user whose Settings &gt; Private Server URL points it at
   * their own jukebox (e.g. a Professional license at home). Auth is a bearer JWT in the
   * Authorization header (never a cookie), so credentials are not allowed. The /ws SockJS endpoint
   * does its own CORS handling (see WebSocketConfig) and is not registered here. Override the
   * origin list with app.cors.allowed-origins.
   */
  @Bean
  public CorsConfigurationSource corsConfigurationSource(
      @Value("${app.cors.allowed-origins:capacitor://localhost,https://localhost,"
          + "https://www.jukeanator.com,https://jukeanator.com}") List<String> allowedOrigins) {
    CorsConfiguration config = new CorsConfiguration();
    config.setAllowedOrigins(allowedOrigins);
    config.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
    config.setAllowedHeaders(List.of("*"));
    config.setAllowCredentials(false);
    config.setMaxAge(3600L);
    UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
    source.registerCorsConfiguration("/api/**", config);
    // Server images (location logos, playlist icons): the app fetches them itself when the server
    // has no HTTPS, because its WebView does not show http:// images (see the Web UI's app.js).
    source.registerCorsConfiguration("/images/**", config);
    return source;
  }
}
