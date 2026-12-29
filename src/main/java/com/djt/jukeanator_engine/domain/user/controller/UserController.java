package com.djt.jukeanator_engine.domain.user.controller;

import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;
import com.djt.jukeanator_engine.domain.common.exception.EntityAlreadyExistsException;
import com.djt.jukeanator_engine.domain.common.exception.EntityDoesNotExistException;
import com.djt.jukeanator_engine.domain.location.dto.OwnLocationDto;
import com.djt.jukeanator_engine.domain.location.model.LocationEntity;
import com.djt.jukeanator_engine.domain.songlibrary.dto.SongDto;
import com.djt.jukeanator_engine.domain.songlibrary.model.SongFileEntity;
import com.djt.jukeanator_engine.domain.songlibrary.service.SongLibraryService;
import com.djt.jukeanator_engine.domain.songqueue.dto.SongIdentifier;
import com.djt.jukeanator_engine.domain.user.dto.AddFundsRequest;
import com.djt.jukeanator_engine.domain.user.dto.AddFundsResponseDto;
import com.djt.jukeanator_engine.domain.user.dto.AuthResponse;
import com.djt.jukeanator_engine.domain.user.dto.ChangePasswordRequest;
import com.djt.jukeanator_engine.domain.user.dto.CreditPackageDto;
import com.djt.jukeanator_engine.domain.user.dto.HomePageDto;
import com.djt.jukeanator_engine.domain.user.dto.LoginRequest;
import com.djt.jukeanator_engine.domain.user.dto.PasswordResetCheckDto;
import com.djt.jukeanator_engine.domain.user.dto.PasswordResetRequest;
import com.djt.jukeanator_engine.domain.user.dto.PlaylistSummaryDto;
import com.djt.jukeanator_engine.domain.user.dto.PricingConfigDto;
import com.djt.jukeanator_engine.domain.user.dto.RefreshTokenRequest;
import com.djt.jukeanator_engine.domain.user.dto.RegisterRequest;
import com.djt.jukeanator_engine.domain.user.dto.TransactionHistoryEntryDto;
import com.djt.jukeanator_engine.domain.user.dto.UpdateProfileRequest;
import com.djt.jukeanator_engine.domain.user.dto.UserHomePageDto;
import com.djt.jukeanator_engine.domain.user.dto.UserProfileDto;
import com.djt.jukeanator_engine.domain.user.exception.AccountNotVerifiedException;
import com.djt.jukeanator_engine.domain.user.exception.InvalidCredentialsException;
import com.djt.jukeanator_engine.domain.user.model.PlaylistEntity;
import com.djt.jukeanator_engine.domain.user.service.LoginAttemptLimiter;
import com.djt.jukeanator_engine.domain.user.service.UserService;
import com.djt.jukeanator_engine.domain.useractivity.web.WebActivityInterceptor;
import jakarta.servlet.http.HttpServletRequest;

@RestController
@RequestMapping("/api/users")
public class UserController {

  private final UserService userService;
  private final SongLibraryService songLibraryService;
  private final LoginAttemptLimiter loginAttemptLimiter;

  public UserController(UserService userService, SongLibraryService songLibraryService,
      LoginAttemptLimiter loginAttemptLimiter) {

    this.userService = userService;
    this.songLibraryService = songLibraryService;
    this.loginAttemptLimiter = loginAttemptLimiter;
  }

  /**
   * A {@code null} token in the response means the account is PENDING email verification: the
   * user signs in after opening the emailed link.
   */
  @PostMapping("/register")
  public ResponseEntity<AuthResponse> register(@RequestBody RegisterRequest request) {

    AuthResponse response = userService.register(request, requestBaseUrl());
    WebActivityInterceptor.setActingUsername(
        response != null && response.emailAddress() != null ? response.emailAddress()
            : request.emailAddress());
    return ResponseEntity.ok(response);
  }

  /**
   * The link in the verification email. Redirects to the web UI, which reads {@code verify} to
   * tell the user whether they can now sign in.
   */
  @GetMapping("/verify")
  public ResponseEntity<Void> verify(@RequestParam(required = false) String token) {

    String outcome = switch (userService.verifyAccount(token)) {
      case VERIFIED -> "success";
      case EXPIRED -> "expired";
      case INVALID -> "invalid";
    };
    return ResponseEntity.status(HttpStatus.FOUND)
        .location(ServletUriComponentsBuilder.fromCurrentContextPath().path("/app/")
            .queryParam("verify", outcome).build().toUri())
        .build();
  }

  /** Always 200, whether or not the address belongs to a PENDING account. */
  @PostMapping("/resend-verification")
  public ResponseEntity<Void> resendVerification(@RequestBody Map<String, String> body) {

    userService.resendVerification(body.get("emailAddress"), requestBaseUrl());
    return ResponseEntity.ok().build();
  }

  /** Recover Password. Always 200, whether or not the address belongs to an account. */
  @PostMapping("/recover-password")
  public ResponseEntity<Void> recoverPassword(@RequestBody Map<String, String> body) {

    String emailAddress = body == null ? null : body.get("emailAddress");
    WebActivityInterceptor.setActingUsername(emailAddress);
    userService.requestPasswordReset(emailAddress, requestBaseUrl());
    return ResponseEntity.ok().build();
  }

  /**
   * Whether the Recover Password link's token can still be used. A POST (not a GET) so the token
   * stays out of access logs; it does not use the token up.
   */
  @PostMapping("/password-reset/check")
  public ResponseEntity<PasswordResetCheckDto> checkPasswordReset(
      @RequestBody Map<String, String> body) {

    return ResponseEntity.ok(userService.checkPasswordReset(body == null ? null : body.get("token")));
  }

  /** Sets the new password from a Recover Password link and signs the caller in. */
  @PostMapping("/password-reset")
  public ResponseEntity<AuthResponse> resetPassword(@RequestBody PasswordResetRequest request) {

    AuthResponse response = userService.resetPassword(request);
    loginAttemptLimiter.clear(response.emailAddress());
    WebActivityInterceptor.setActingUsername(response.emailAddress());
    return ResponseEntity.ok(response);
  }

  private static String requestBaseUrl() {
    return ServletUriComponentsBuilder.fromCurrentContextPath().toUriString();
  }

  /** 429 while sign-in is blocked after repeated failures (see {@link LoginAttemptLimiter}). */
  @PostMapping("/login")
  public ResponseEntity<AuthResponse> login(@RequestBody LoginRequest request,
      HttpServletRequest httpRequest) throws InvalidCredentialsException {

    AuthResponse response;
    try (LoginAttemptLimiter.Attempt attempt =
        loginAttemptLimiter.begin(request.emailAddress(), httpRequest.getRemoteAddr())) {
      try {
        response = userService.login(request);
        attempt.succeeded();
      } catch (AccountNotVerifiedException e) {
        attempt.succeeded(); // the password was right
        throw e;
      } catch (InvalidCredentialsException e) {
        attempt.failed();
        throw e;
      }
    }
    WebActivityInterceptor.setActingUsername(response != null ? response.emailAddress() : null);
    return ResponseEntity.ok(response);
  }

  /**
   * Persistent sign-in: a new JWT and a new refresh token for a still-valid refresh token. 401 when
   * the token is unknown, already used or expired (the client then shows the login screen).
   */
  @PostMapping("/refresh")
  public ResponseEntity<AuthResponse> refresh(@RequestBody RefreshTokenRequest request)
      throws InvalidCredentialsException {

    return ResponseEntity.ok(userService.refresh(request == null ? null : request.refreshToken()));
  }

  /** Signs this device out (revokes its refresh token). Always 204, known token or not. */
  @PostMapping("/logout")
  public ResponseEntity<Void> logout(@RequestBody(required = false) RefreshTokenRequest request) {

    userService.logout(request == null ? null : request.refreshToken());
    return ResponseEntity.noContent().build();
  }

  /**
   * Returns trending artists and songs at {@code locationId} for unauthenticated users (defaults to
   * this instance's own location on standalone/slave; master has none, so it needs the location
   * the patron picked).
   */
  @GetMapping("/home-public")
  public ResponseEntity<HomePageDto> getPublicHomePage(
      @RequestParam(required = false) Integer locationId) {

    return ResponseEntity.ok(userService.getPublicHomePage(resolveLocationId(locationId)));
  }

  /**
   * The location this instance itself serves (standalone/slave). The web UI has no other way to
   * learn its own {@code locationId}, which every {@code /api/locations/{locationId}/...}
   * endpoint (song-library, song-player, song-queue) requires.
   */
  @GetMapping("/own-location-id")
  public ResponseEntity<Integer> getOwnLocationId() {

    return ResponseEntity.ok(songLibraryService.getOwnLocationId());
  }

  /**
   * This instance's own location's display name + logo, for the web UI's location header —
   * {@code null} on master, which owns no location of its own.
   */
  @GetMapping("/own-location")
  public ResponseEntity<OwnLocationDto> getOwnLocation() {

    LocationEntity location = songLibraryService.getOwnLocation();
    return ResponseEntity.ok(location == null ? null
        : new OwnLocationDto(location.getPersistentIdentity(), location.getName(),
            location.getLogoName()));
  }

  /**
   * Returns home-page content and search history for the currently authenticated user, with
   * what's hot at {@code locationId} (see {@link #getPublicHomePage(Integer)}).
   */
  @GetMapping("/home")
  public ResponseEntity<UserHomePageDto> getHomePage(@AuthenticationPrincipal String emailAddress,
      @RequestParam(required = false) Integer locationId) {

    return ResponseEntity.ok(userService.getHomePage(emailAddress, resolveLocationId(locationId)));
  }

  /** Returns the profile for the currently authenticated user */
  @GetMapping("/me")
  public ResponseEntity<UserProfileDto> me(@AuthenticationPrincipal String emailAddress) {

    return ResponseEntity.ok(userService.getProfile(emailAddress));
  }

  /**
   * The authenticated patron's Transaction History (funds added and credits spent, at every
   * location), newest first, one page at a time.
   */
  @GetMapping("/transaction-history")
  public ResponseEntity<List<TransactionHistoryEntryDto>> getTransactionHistory(
      @AuthenticationPrincipal String emailAddress,
      @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "50") int size) {

    return ResponseEntity.ok(userService.getTransactionHistory(emailAddress, page, size));
  }

  /**
   * The Add Funds packages sold for {@code locationId} -- the location the credits would be bought
   * for and usable at (defaults to this instance's own location on standalone/slave).
   */
  @GetMapping("/credit-packages")
  public ResponseEntity<java.util.List<CreditPackageDto>> getCreditPackages(
      @RequestParam(required = false) Integer locationId) {
    return ResponseEntity.ok(userService.getCreditPackages(resolveLocationId(locationId)));
  }

  /**
   * The effective pricing config for {@code locationId} (defaults to this instance's own location
   * on standalone/slave, where the web UI has no other location to price for) -- lets the client
   * price and afford-check actions consistently with what the server will actually charge, and
   * honor {@code displayCurrencyForCost}.
   */
  @GetMapping("/pricing-config")
  public ResponseEntity<PricingConfigDto> getPricingConfig(
      @RequestParam(required = false) Integer locationId) {

    return ResponseEntity.ok(userService.getPricingConfig(resolveLocationId(locationId)));
  }

  @PostMapping("/change-password")
  public ResponseEntity<Void> changePassword(@AuthenticationPrincipal String emailAddress,
      @RequestBody ChangePasswordRequest request) {
    userService.changePassword(emailAddress, request);
    return ResponseEntity.noContent().build();
  }

  @org.springframework.web.bind.annotation.DeleteMapping("/me")
  public ResponseEntity<Void> deleteAccount(@AuthenticationPrincipal String emailAddress) {
    userService.deleteAccount(emailAddress);
    return ResponseEntity.noContent().build();
  }

  @PostMapping("/add-funds")
  public ResponseEntity<AddFundsResponseDto> addFunds(@AuthenticationPrincipal String emailAddress,
      @RequestBody AddFundsRequest request,
      @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey) {
    return ResponseEntity.ok(userService.addFunds(emailAddress, request, idempotencyKey));
  }

  /** A payment gateway client token for the web UI's payment-method sheet to initialize its SDK with. */
  @GetMapping("/payment/client-token")
  public ResponseEntity<Map<String, String>> getPaymentClientToken(
      @AuthenticationPrincipal String emailAddress) {
    // For this patron, so the sheet can list, pay with and remove their stored cards.
    return ResponseEntity.ok(
        Map.of("clientToken", userService.generatePaymentClientToken(emailAddress)));
  }

  @org.springframework.web.bind.annotation.PutMapping("/me")
  public ResponseEntity<UserProfileDto> updateProfile(@AuthenticationPrincipal String emailAddress,
      @RequestBody UpdateProfileRequest request) {
    return ResponseEntity.ok(userService.updateProfile(emailAddress, request));
  }

  @GetMapping("/search-history")
  public ResponseEntity<List<String>> getSearchHistory(@AuthenticationPrincipal String emailAddress) {
    return ResponseEntity.ok(userService.getSearchHistory(emailAddress));
  }

  @PostMapping("/search-history")
  public ResponseEntity<Void> addSearchHistory(@AuthenticationPrincipal String emailAddress,
      @RequestBody Map<String, String> body) {
    String query = body.get("query");
    if (query != null && !query.isBlank()) {
      userService.addSearchHistory(emailAddress, query.strip());
    }
    return ResponseEntity.noContent().build();
  }

  @DeleteMapping("/search-history/{index}")
  public ResponseEntity<Void> removeSearchHistory(@AuthenticationPrincipal String emailAddress,
      @PathVariable int index) {
    userService.removeSearchHistory(emailAddress, index);
    return ResponseEntity.noContent().build();
  }

  @PostMapping("/playlists")
  public ResponseEntity<Void> createPlaylist(@AuthenticationPrincipal String emailAddress,
      @RequestParam(required = false) Integer locationId, @RequestBody Map<String, String> body)
      throws EntityAlreadyExistsException {
    String playlistName = body.get("playlistName");
    if (playlistName != null && !playlistName.isBlank()) {
      userService.createPlaylist(emailAddress, resolveLocationId(locationId),
          playlistName.strip());
    }
    return ResponseEntity.noContent().build();
  }

  @DeleteMapping("/playlists/{playlistName}")
  public ResponseEntity<Void> deletePlaylist(@AuthenticationPrincipal String emailAddress,
      @PathVariable String playlistName, @RequestParam(required = false) Integer locationId)
      throws EntityDoesNotExistException {
    userService.deletePlaylist(emailAddress, resolveLocationId(locationId), playlistName);
    return ResponseEntity.noContent().build();
  }

  @PutMapping("/playlists/{playlistName}")
  public ResponseEntity<Void> renamePlaylist(@AuthenticationPrincipal String emailAddress,
      @PathVariable String playlistName, @RequestParam(required = false) Integer locationId,
      @RequestBody Map<String, String> body)
      throws EntityDoesNotExistException, EntityAlreadyExistsException {
    String newPlaylistName = body.get("playlistName");
    if (newPlaylistName == null || newPlaylistName.isBlank()) {
      return ResponseEntity.badRequest().build();
    }
    userService.renamePlaylist(emailAddress, resolveLocationId(locationId), playlistName,
        newPlaylistName.strip());
    return ResponseEntity.noContent().build();
  }

  @PostMapping("/playlists/{playlistName}/songs")
  public ResponseEntity<Void> addSongToPlaylist(@AuthenticationPrincipal String emailAddress,
      @PathVariable String playlistName, @RequestBody SongIdentifier songIdentifier)
      throws EntityDoesNotExistException {
    Integer locationId = resolveLocationId(songIdentifier);
    SongFileEntity song = getSong(locationId, songIdentifier);
    userService.addSongToPlaylist(emailAddress, playlistName, locationId, song);
    return ResponseEntity.noContent().build();
  }

  @DeleteMapping("/playlists/{playlistName}/songs")
  public ResponseEntity<Void> removeSongFromPlaylist(@AuthenticationPrincipal String emailAddress,
      @PathVariable String playlistName, @RequestBody SongIdentifier songIdentifier)
      throws EntityDoesNotExistException {
    Integer locationId = resolveLocationId(songIdentifier);
    SongFileEntity song = getSong(locationId, songIdentifier);
    userService.removeSongFromPlaylist(emailAddress, playlistName, locationId, song);
    return ResponseEntity.noContent().build();
  }

  @PostMapping("/playlists/favorites/songs")
  public ResponseEntity<Void> addSongToMyFavoritesPlaylist(
      @AuthenticationPrincipal String emailAddress, @RequestBody SongIdentifier songIdentifier)
      throws EntityDoesNotExistException {
    Integer locationId = resolveLocationId(songIdentifier);
    SongFileEntity song = getSong(locationId, songIdentifier);
    userService.addSongToMyFavoritesPlaylist(emailAddress, locationId, song);
    return ResponseEntity.noContent().build();
  }

  @DeleteMapping("/playlists/favorites/songs")
  public ResponseEntity<Void> removeSongFromMyFavoritesPlaylist(
      @AuthenticationPrincipal String emailAddress, @RequestBody SongIdentifier songIdentifier)
      throws EntityDoesNotExistException {
    Integer locationId = resolveLocationId(songIdentifier);
    SongFileEntity song = getSong(locationId, songIdentifier);
    userService.removeSongFromMyFavoritesPlaylist(emailAddress, locationId, song);
    return ResponseEntity.noContent().build();
  }

  /**
   * The request's {@code locationId}, or this instance's own location id when the client omitted
   * it -- every playlist entry must be tagged with the location whose song library it came from.
   */
  private Integer resolveLocationId(SongIdentifier songIdentifier) {
    return resolveLocationId(songIdentifier.getLocationId());
  }

  /** {@code locationId}, or this instance's own location id (null on master) when omitted. */
  private Integer resolveLocationId(Integer locationId) {
    return locationId != null ? locationId : songLibraryService.getOwnLocationId();
  }

  private SongFileEntity getSong(Integer locationId, SongIdentifier songIdentifier)
      throws EntityDoesNotExistException {
    return songLibraryService.getSongLibraryRoot(locationId)
        .getSongById(songIdentifier.getAlbumId(), songIdentifier.getSongId());
  }

  @GetMapping("/playlists")
  public ResponseEntity<List<PlaylistSummaryDto>> getPlaylists(
      @AuthenticationPrincipal String emailAddress, @RequestParam(required = false) Integer locationId) {
    return ResponseEntity.ok(userService.getPlaylists(emailAddress, resolveLocationId(locationId)));
  }

  @GetMapping("/playlists/favorites/songs")
  public ResponseEntity<List<SongIdentifier>> getFavoriteSongIdentifiers(
      @AuthenticationPrincipal String emailAddress, @RequestParam(required = false) Integer locationId) {
    return ResponseEntity.ok(
        userService.getFavoriteSongIdentifiers(emailAddress, resolveLocationId(locationId)));
  }

  @GetMapping("/playlists/{playlistName}/songs")
  public ResponseEntity<List<SongDto>> getPlaylistSongs(
      @AuthenticationPrincipal String emailAddress,
      @PathVariable String playlistName, @RequestParam(required = false) Integer locationId)
      throws EntityDoesNotExistException {
    return ResponseEntity.ok(
        userService.getPlaylistSongs(emailAddress, resolveLocationId(locationId), playlistName));
  }

  /** The playlist's song identifiers (with locationId) -- used to play the playlist. */
  @GetMapping("/playlists/{playlistName}/songIdentifiers")
  public ResponseEntity<List<SongIdentifier>> getPlaylistSongIdentifiers(
      @AuthenticationPrincipal String emailAddress,
      @PathVariable String playlistName, @RequestParam(required = false) Integer locationId)
      throws EntityDoesNotExistException {
    return ResponseEntity.ok(userService.getPlaylistSongIdentifiers(emailAddress,
        resolveLocationId(locationId), playlistName));
  }

  @PutMapping("/playlists/{playlistName}/songs")
  public ResponseEntity<Void> reorderPlaylistSongs(
      @AuthenticationPrincipal String emailAddress,
      @PathVariable String playlistName, @RequestParam(required = false) Integer locationId,
      @RequestBody List<SongIdentifier> songs) throws EntityDoesNotExistException {
    userService.reorderPlaylistSongs(emailAddress, resolveLocationId(locationId), playlistName,
        songs);
    return ResponseEntity.noContent().build();
  }

  /**
   * One image URL per playlist: a redirect to My Favorites' own image, to the cover art of the
   * playlist's first song (at {@code locationId}, the playlist's location), or to the generic
   * playlist image.
   */
  @GetMapping("/playlists/{playlistName}/coverArt")
  public ResponseEntity<Void> getPlaylistCoverArt(
      @AuthenticationPrincipal String emailAddress,
      @PathVariable String playlistName, @RequestParam(required = false) Integer locationId) {
    if (PlaylistEntity.MY_FAVORITES_PLAYLIST_NAME.equals(playlistName)) {
      return redirect("/images/MyFavorites_Playlist.png");
    }
    try {
      Integer playlistLocationId = resolveLocationId(locationId);
      if (playlistLocationId != null) {
        List<SongIdentifier> songs = userService.getPlaylistSongIdentifiers(emailAddress,
            playlistLocationId, playlistName);
        if (!songs.isEmpty()) {
          return redirect("/api/locations/" + playlistLocationId + "/song-library/albums/"
              + songs.get(0).getAlbumId() + "/coverArt");
        }
      }
    } catch (EntityDoesNotExistException e) {
      // fall through to the generic image
    }
    return redirect("/images/Generic_Playlist.png");
  }

  private static ResponseEntity<Void> redirect(String location) {
    return ResponseEntity.status(HttpStatus.FOUND).header("Location", location).build();
  }
}
