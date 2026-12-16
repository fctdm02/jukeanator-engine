package com.djt.jukeanator_engine.domain.user.service;

import java.time.Instant;
import java.util.List;
import com.djt.jukeanator_engine.domain.common.aop.PublicServiceMethod;
import com.djt.jukeanator_engine.domain.common.exception.EntityAlreadyExistsException;
import com.djt.jukeanator_engine.domain.common.exception.EntityDoesNotExistException;
import com.djt.jukeanator_engine.domain.songlibrary.dto.SongDto;
import com.djt.jukeanator_engine.domain.songlibrary.model.SongFileEntity;
import com.djt.jukeanator_engine.domain.location.event.OwnLocationIdChangedEvent;
import com.djt.jukeanator_engine.domain.songqueue.dto.SongIdentifier;
import com.djt.jukeanator_engine.domain.songqueue.event.SongAddedToQueueEvent;
import com.djt.jukeanator_engine.domain.user.dto.AddFundsRequest;
import com.djt.jukeanator_engine.domain.user.dto.AddFundsResponseDto;
import com.djt.jukeanator_engine.domain.user.dto.AuthResponse;
import com.djt.jukeanator_engine.domain.user.dto.ChangePasswordRequest;
import com.djt.jukeanator_engine.domain.user.dto.CreditPackageDto;
import com.djt.jukeanator_engine.domain.user.dto.HomePageDto;
import com.djt.jukeanator_engine.domain.user.dto.LoginRequest;
import com.djt.jukeanator_engine.domain.user.dto.PasswordResetCheckDto;
import com.djt.jukeanator_engine.domain.user.dto.PasswordResetRequest;
import com.djt.jukeanator_engine.domain.user.exception.InvalidPasswordResetTokenException;
import com.djt.jukeanator_engine.domain.user.dto.RegisterRequest;
import com.djt.jukeanator_engine.domain.user.dto.TransactionHistoryEntryDto;
import com.djt.jukeanator_engine.domain.user.dto.UpdateProfileRequest;
import com.djt.jukeanator_engine.domain.user.dto.PlaylistSummaryDto;
import com.djt.jukeanator_engine.domain.user.dto.PricingConfigDto;
import com.djt.jukeanator_engine.domain.user.dto.UserHomePageDto;
import com.djt.jukeanator_engine.domain.user.dto.UserProfileDto;
import com.djt.jukeanator_engine.domain.user.dto.UserSongCreditUsageDto;
import com.djt.jukeanator_engine.domain.user.exception.InsufficientCreditsException;
import com.djt.jukeanator_engine.domain.user.exception.InvalidCredentialsException;

/**
 * @author tmyers
 */
public interface UserService {

  /**
   * 
   * @param request
   * @return
   */
  @PublicServiceMethod
  AuthResponse register(RegisterRequest request);

  /**
   * Registers a Web/Mobile UI user. When email verification is required, the account is created
   * PENDING, its verification link is emailed, and the returned {@link AuthResponse} has a
   * {@code null} token -- the user signs in once verified. Otherwise the user is logged straight in.
   *
   * @param requestBaseUrl the URL the request arrived on, used for the verification link when
   *        {@code email.verification-base-url} is not set
   */
  @PublicServiceMethod
  AuthResponse register(RegisterRequest request, String requestBaseUrl);

  /**
   * Activates the PENDING account whose emailed link carried {@code token}.
   */
  @PublicServiceMethod
  VerificationResult verifyAccount(String token);

  /**
   * Emails a fresh verification link (invalidating the previous one) if {@code emailAddress}
   * belongs to a PENDING account; silently does nothing otherwise, so callers cannot probe which
   * email addresses are registered.
   */
  @PublicServiceMethod
  void resendVerification(String emailAddress, String requestBaseUrl);

  /**
   * Recover Password: emails a single-use link (valid for {@code email.password-reset-token-ttl})
   * that opens the Web UI's Change Password screen, if {@code emailAddress} belongs to an ACTIVE
   * account. A PENDING account is sent a fresh verification link instead. Silently does nothing
   * otherwise, so callers cannot probe which email addresses are registered.
   */
  @PublicServiceMethod
  void requestPasswordReset(String emailAddress, String requestBaseUrl);

  /** Whether a Recover Password link's token can still be used. Does not use it up. */
  @PublicServiceMethod
  PasswordResetCheckDto checkPasswordReset(String token);

  /**
   * Sets the new password from a Recover Password link, uses the link up, signs out every device,
   * and signs the caller in.
   *
   * @throws InvalidPasswordResetTokenException if the token is unknown, already used or expired
   */
  @PublicServiceMethod
  AuthResponse resetPassword(PasswordResetRequest request);

  /**
   * Admin-only: registers a new user with {@code ROLE_ADMIN} instead of the default
   * {@code ROLE_USER}. Unlike {@link #register(RegisterRequest)}, this is not a
   * {@link PublicServiceMethod} — the caller must already be authenticated. No UI calls it at
   * present: mobile/web users sign up through {@link #register(RegisterRequest)} and verify by
   * email.
   *
   * @param request
   * @return
   */
  AuthResponse addAdminUser(RegisterRequest request);

  /**
   *
   * @param request
   * @return
   * @throws InvalidCredentialsException if the email address is not registered, or the password
   *         does not match
   */
  @PublicServiceMethod
  AuthResponse login(LoginRequest request) throws InvalidCredentialsException;

  /**
   * Persistent sign-in: exchanges a refresh token (from a remembered login) for a new JWT and a
   * new refresh token. The presented token is consumed, and the new one's lifetime starts afresh.
   *
   * @throws InvalidCredentialsException if the token is unknown, already used, or expired, or its
   *         account is closed or no longer verified
   */
  @PublicServiceMethod
  AuthResponse refresh(String refreshToken) throws InvalidCredentialsException;

  /**
   * Signs out the device holding {@code refreshToken}; silently does nothing for an unknown token.
   */
  @PublicServiceMethod
  void logout(String refreshToken);

  /**
   *
   * @param emailAddress
   * @return
   */
  UserProfileDto getProfile(String emailAddress);

  /**
   * The patron's Transaction History across every location they have used, newest first: each Add
   * Funds purchase and each spend of credits. Song and location names are resolved for the
   * returned page only.
   *
   * @param page zero-based page number
   * @param size rows per page
   */
  List<TransactionHistoryEntryDto> getTransactionHistory(String emailAddress, int page, int size);

  /**
   * What's hot at {@code locationId} -- on master, the location the patron picked; a null
   * {@code locationId} there (master has no library of its own) yields empty lists.
   */
  HomePageDto getPublicHomePage(Integer locationId);

  /**
   * The signed-in patron's home page, with what's hot at {@code locationId} (see
   * {@link #getPublicHomePage(Integer)}).
   */
  UserHomePageDto getHomePage(String emailAddress, Integer locationId);

  /**
   * The patron's credit balance at {@code locationId} (this instance's own location if null);
   * 0 where they have never used that location.
   */
  int getNumCredits(String emailAddress, Integer locationId);

  /**
   * The Add Funds credit packages sold for {@code locationId} (this instance's own location if
   * null) -- see {@code PricingService.resolveCreditPackages}.
   */
  List<CreditPackageDto> getCreditPackages(Integer locationId);

  /**
   * The Web/Mobile UI's effective credit-pricing config for {@code locationId} (standalone/slave
   * ignore it and return their own instance's config).
   */
  PricingConfigDto getPricingConfig(Integer locationId);

  /**
   * Also signs out every other device: every refresh token except
   * {@code request.currentRefreshToken()} is revoked.
   *
   * @param emailAddress
   * @param request
   */
  void changePassword(String emailAddress, ChangePasswordRequest request);

  /**
   * Closes the account: the user can no longer log in, and the email address is free to register
   * again. The user's Add Funds transactions and song-credit usages are financial records, so they
   * are retained -- the account is anonymized (name, email, password, search/play history and
   * playlists cleared) rather than deleted, which keeps every location's mobile revenue and every
   * Braintree charge reconcilable.
   *
   * @param emailAddress
   */
  void deleteAccount(String emailAddress);

  /**
   * Charges the package's price via Braintree using {@code request.paymentMethodNonce()} and, on
   * success, mints the package's credits (+ bonus) to the user's balance. Never grants credits for
   * a declined/failed charge.
   *
   * @param emailAddress
   * @param request
   * @param idempotencyKey the client's {@code Idempotency-Key} header, or null if it sent none; a
   *     retry carrying a key already recorded for this patron and location replays the original
   *     response instead of charging again
   * @throws PaymentException if the package is unknown, the nonce is missing, or the charge fails
   */
  AddFundsResponseDto addFunds(String emailAddress, AddFundsRequest request, String idempotencyKey);

  /** Equivalent to {@link #addFunds(String, AddFundsRequest, String)} with no idempotency key. */
  default AddFundsResponseDto addFunds(String emailAddress, AddFundsRequest request) {
    return addFunds(emailAddress, request, null);
  }

  /** A payment gateway client token for the web UI's payment-method sheet to initialize its SDK with. */
  String generatePaymentClientToken();

  /**
   * A client token for {@code emailAddress}'s own payment-method sheet, which can also list, pay
   * with and remove the cards that patron stored.
   */
  String generatePaymentClientToken(String emailAddress);

  /**
   * 
   * @param emailAddress
   * @param request
   * @return
   */
  UserProfileDto updateProfile(String emailAddress, UpdateProfileRequest request);

  /**
   * 
   * @param emailAddress
   * @return
   */
  List<String> getSearchHistory(String emailAddress);

  /**
   * 
   * @param emailAddress
   * @param query
   */
  void addSearchHistory(String emailAddress, String query);

  /**
   * 
   * @param emailAddress
   * @param index
   */
  void removeSearchHistory(String emailAddress, int index);

  /**
   * 
   * @param emailAddress
   * @param playlistName
   * @return
   * @throws EntityAlreadyExistsException
   */
  boolean createPlaylist(String emailAddress, Integer locationId, String playlistName)
      throws EntityAlreadyExistsException;

  /**
   * 
   * @param emailAddress
   * @param playlistName
   * @param song
   * @return
   * @throws EntityDoesNotExistException
   */
  boolean addSongToPlaylist(String emailAddress, String playlistName, Integer locationId,
      SongFileEntity song) throws EntityDoesNotExistException;

  /**
   *
   * @param emailAddress
   * @param playlistName
   * @param song
   * @return
   * @throws EntityDoesNotExistException
   */
  boolean removeSongFromPlaylist(String emailAddress, String playlistName, Integer locationId,
      SongFileEntity song) throws EntityDoesNotExistException;

  /**
   *
   * @param emailAddress
   * @param playlistName
   * @return
   * @throws EntityDoesNotExistException
   */
  boolean deletePlaylist(String emailAddress, Integer locationId, String playlistName)
      throws EntityDoesNotExistException;

  /**
   *
   * @param emailAddress
   * @param playlistName
   * @param newPlaylistName
   * @return false if the name is unchanged
   * @throws EntityDoesNotExistException
   * @throws EntityAlreadyExistsException if another playlist already has the new name
   */
  boolean renamePlaylist(String emailAddress, Integer locationId, String playlistName,
      String newPlaylistName) throws EntityDoesNotExistException, EntityAlreadyExistsException;

  /**
   * 
   * @param emailAddress
   * @param song
   * @return
   * @throws EntityDoesNotExistException
   */
  boolean addSongToMyFavoritesPlaylist(String emailAddress, Integer locationId,
      SongFileEntity song) throws EntityDoesNotExistException;

  /**
   *
   * @param emailAddress
   * @param song
   * @return
   * @throws EntityDoesNotExistException
   */
  boolean removeSongFromMyFavoritesPlaylist(String emailAddress, Integer locationId,
      SongFileEntity song) throws EntityDoesNotExistException;

  // Playlists (My Favorites included) belong to the patron's account at one location; every
  // method below takes that locationId (this instance's own location if null).

  List<PlaylistSummaryDto> getPlaylists(String emailAddress, Integer locationId);

  List<SongDto> getPlaylistSongs(String emailAddress, Integer locationId, String playlistName)
      throws EntityDoesNotExistException;

  void reorderPlaylistSongs(String emailAddress, Integer locationId, String playlistName,
      List<SongIdentifier> songs) throws EntityDoesNotExistException;

  List<SongIdentifier> getFavoriteSongIdentifiers(String emailAddress, Integer locationId);

  /** The playlist's songs, in order. */
  List<SongIdentifier> getPlaylistSongIdentifiers(String emailAddress, Integer locationId,
      String playlistName) throws EntityDoesNotExistException;

  /**
   * Charges a web user for a song this instance added to its own queue, tagging the ledger entry
   * with this instance's own location id.
   *
   * @param event
   */
  void handleSongAddedToQueueEvent(SongAddedToQueueEvent event);

  /**
   * NOTE: System method, not to be invoked on behalf of a user. Re-tags every user's in-memory
   * location-tagged state after this instance's own location id is corrected post-handshake.
   *
   * @param event
   */
  @PublicServiceMethod
  void handleOwnLocationIdChangedEvent(OwnLocationIdChangedEvent event);

  /**
   * Same as {@link #handleSongAddedToQueueEvent(SongAddedToQueueEvent)}, but tags the resulting
   * ledger entry with {@code locationId} — used by the location-scoped queue controller, since a
   * location-scoped add executes on a remote slave, so the event never reaches this process's own
   * event bus the way a standalone/slave instance's local add does.
   *
   * @param event
   * @param locationId the location this queue action was performed at
   */
  void handleSongAddedToQueueEvent(SongAddedToQueueEvent event, Integer locationId);

  /**
   * Charges Web UI credits for a patron reordering or removing a song in the shared queue,
   * mirroring the priority-based cost charged when a song is first added to the queue.
   *
   * @param emailAddress
   * @param priority the queue entry's priority level at the time of the action (1 = normal)
   */
  void chargeCreditsForQueueAction(String emailAddress, Integer priority);

  /**
   * Same as {@link #chargeCreditsForQueueAction(String, Integer)}, but tags the resulting ledger
   * entry with {@code locationId}.
   *
   * @param emailAddress
   * @param priority
   * @param locationId the location this queue action was performed at
   */
  void chargeCreditsForQueueAction(String emailAddress, Integer priority, Integer locationId);

  /**
   * Refuses a queue add the web user cannot afford at {@code locationId}'s pricing -- the same cost
   * {@link #handleSongAddedToQueueEvent(SongAddedToQueueEvent, Integer)} would charge. Must be
   * called before the song is queued (or forwarded to a slave), so an unaffordable add never
   * reaches the queue. In slave mode, where web users are never charged, it instead refuses every
   * web user but an admin with {@code QueueAccessDeniedException} -- patrons queue through master.
   *
   * @throws InsufficientCreditsException if the balance does not cover the cost
   */
  void requireAffordableQueueAdd(String emailAddress, Integer locationId, int priority,
      boolean priorityPlay) throws InsufficientCreditsException;

  /**
   * Refuses a reorder/remove the web user cannot afford -- the same cost
   * {@link #chargeCreditsForQueueAction(String, Integer, Integer)} would charge. Must be called
   * before the queue is changed. In slave mode it refuses every web user but an admin, as
   * {@link #requireAffordableQueueAdd} does.
   *
   * @throws InsufficientCreditsException if the balance does not cover the cost
   */
  void requireAffordableQueueAction(String emailAddress, Integer priority, Integer locationId)
      throws InsufficientCreditsException;

  /**
   * How many queue adds the web user's current balance covers at {@code locationId}'s pricing --
   * each costing what {@link #handleSongAddedToQueueEvent(SongAddedToQueueEvent, Integer)} would
   * charge. {@link Integer#MAX_VALUE} when a queue add is free, or for an admin in slave mode
   * (where web users are never charged) -- any other web user in slave mode is refused with
   * {@code QueueAccessDeniedException}, as in {@link #requireAffordableQueueAdd}.
   */
  int getAffordableQueueAddCount(String emailAddress, Integer locationId, int priority,
      boolean priorityPlay);

  /**
   * Bar-owner accounting: every credit transaction tagged with {@code locationId} in
   * {@code [from, to]}. Master-only in practice (only master ever tags transactions with a
   * locationId), but this method itself has no mode restriction.
   *
   * @param locationId
   * @param from
   * @param to
   */
  List<UserSongCreditUsageDto> getCreditLedgerForLocation(Integer locationId, Instant from,
      Instant to);
}
