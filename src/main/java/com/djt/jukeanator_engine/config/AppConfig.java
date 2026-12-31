package com.djt.jukeanator_engine.config;

import java.util.Optional;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.PlatformTransactionManager;
import com.braintreegateway.BraintreeGateway;
import com.braintreegateway.Environment;
import com.djt.jukeanator_engine.domain.backgroundmusic.config.BackgroundMusicProperties;
import com.djt.jukeanator_engine.domain.backgroundmusic.repository.BackgroundMusicRepository;
import com.djt.jukeanator_engine.domain.backgroundmusic.repository.BackgroundMusicRepositoryFileSystemImpl;
import com.djt.jukeanator_engine.domain.backgroundmusic.repository.BackgroundMusicRepositoryJpaImpl;
import com.djt.jukeanator_engine.domain.backgroundmusic.repository.SmartBackgroundMusicRepository;
import com.djt.jukeanator_engine.domain.backgroundmusic.repository.SmartBackgroundMusicRepositoryFileSystemImpl;
import com.djt.jukeanator_engine.domain.backgroundmusic.repository.SmartBackgroundMusicRepositoryJpaImpl;
import com.djt.jukeanator_engine.domain.backgroundmusic.service.BackgroundMusicService;
import com.djt.jukeanator_engine.domain.backgroundmusic.service.BackgroundMusicServiceImpl;
import com.djt.jukeanator_engine.domain.backgroundmusic.service.NoOpBackgroundMusicService;
import com.djt.jukeanator_engine.domain.cdripper.drive.LinuxCdDrives;
import com.djt.jukeanator_engine.domain.cdripper.drive.WindowsCdDrives;
import com.djt.jukeanator_engine.domain.cdripper.service.CdRipperService;
import com.djt.jukeanator_engine.domain.cdripper.service.CdRipperServiceImpl;
import com.djt.jukeanator_engine.config.settings.ApplicationSettingsManager;
import com.djt.jukeanator_engine.domain.common.model.utils.ObjectMappers;
import com.djt.jukeanator_engine.domain.common.security.JwtUtil;
import com.djt.jukeanator_engine.domain.common.utils.OperatingSystemDetector;
import com.djt.jukeanator_engine.domain.common.utils.OperatingSystemDetector.OSType;
import com.djt.jukeanator_engine.domain.email.config.EmailProperties;
import com.djt.jukeanator_engine.domain.location.service.LocationService;
import com.djt.jukeanator_engine.domain.financialledger.service.FinancialLedgerService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import com.djt.jukeanator_engine.domain.license.service.LicenseFeaturesLookup;
import com.djt.jukeanator_engine.domain.license.service.LicenseService;
import com.djt.jukeanator_engine.domain.location.service.SlaveCommandGateway;
import com.djt.jukeanator_engine.domain.songlibrary.config.SongLibraryProperties;
import com.djt.jukeanator_engine.domain.songlibrary.repository.SongLibraryObjectPersistor;
import com.djt.jukeanator_engine.domain.songlibrary.repository.SongLibraryRepository;
import com.djt.jukeanator_engine.domain.songlibrary.repository.SongLibraryRepositoryFileSystemImpl;
import com.djt.jukeanator_engine.domain.songlibrary.repository.SongLibraryRepositoryJpaImpl;
import com.djt.jukeanator_engine.domain.songlibrary.service.SongLibraryService;
import com.djt.jukeanator_engine.domain.songlibrary.service.SongLibraryServiceImpl;
import com.djt.jukeanator_engine.domain.songlibrary.service.utils.CoverArtDownloader;
import com.djt.jukeanator_engine.domain.songlibrary.service.utils.DiscogsClientWrapper;
import com.djt.jukeanator_engine.domain.songlibrary.service.utils.JAudioTaggerClient;
import com.djt.jukeanator_engine.domain.songlibrary.service.utils.MusicBrainzClientWrapper;
import com.djt.jukeanator_engine.domain.songlibrary.service.utils.SongScanner;
import com.djt.jukeanator_engine.domain.songplayer.audio.JukeboxAudioCoordinator;
import com.djt.jukeanator_engine.domain.songplayer.audio.LineInService;
import com.djt.jukeanator_engine.domain.songplayer.audio.MasterVolumeService;
import com.djt.jukeanator_engine.domain.songplayer.audio.lineinput.LineInServiceImpl;
import com.djt.jukeanator_engine.domain.songplayer.audio.linux.LinuxMasterVolumeService;
import com.djt.jukeanator_engine.domain.songplayer.audio.mac.MacMasterVolumeService;
import com.djt.jukeanator_engine.domain.songplayer.audio.windows.WindowsMasterVolumeService;
import com.djt.jukeanator_engine.domain.songplayer.config.SongPlayerProperties;
import com.djt.jukeanator_engine.domain.songplayer.service.SongPlayerService;
import com.djt.jukeanator_engine.domain.songplayer.service.SongPlayerServiceImpl;
import com.djt.jukeanator_engine.domain.songplayer.service.SongPlayerServiceMasterImpl;
import com.djt.jukeanator_engine.domain.songplayer.service.SongStreamService;
import com.djt.jukeanator_engine.domain.songplayer.service.SongStreamServiceImpl;
import com.djt.jukeanator_engine.domain.songqueue.config.SongQueueProperties;
import com.djt.jukeanator_engine.domain.songqueue.repository.SongQueueRepository;
import com.djt.jukeanator_engine.domain.songqueue.repository.SongQueueRepositoryFileSystemImpl;
import com.djt.jukeanator_engine.domain.songqueue.repository.SongQueueRepositoryJpaImpl;
import com.djt.jukeanator_engine.domain.songqueue.service.SongQueueService;
import com.djt.jukeanator_engine.domain.songqueue.service.SongQueueServiceImpl;
import com.djt.jukeanator_engine.domain.videokaraoke.DeviceMedia;
import com.djt.jukeanator_engine.domain.videokaraoke.DeviceMediaPreparer;
import com.djt.jukeanator_engine.domain.videokaraoke.KaraokeFileCache;
import com.djt.jukeanator_engine.domain.videokaraoke.VideoKaraokePlayback;
import com.djt.jukeanator_engine.domain.videokaraoke.VideoKaraokeSupport;
import com.djt.jukeanator_engine.domain.user.config.AddFundsProperties;
import com.djt.jukeanator_engine.domain.user.config.BraintreeProperties;
import com.djt.jukeanator_engine.domain.user.repository.UserRepository;
import com.djt.jukeanator_engine.domain.user.repository.UserRepositoryFileSystemImpl;
import com.djt.jukeanator_engine.domain.user.repository.UserRepositoryJpaImpl;
import com.djt.jukeanator_engine.domain.user.service.BraintreePaymentGateway;
import com.djt.jukeanator_engine.domain.user.service.EmailVerificationPolicy;
import com.djt.jukeanator_engine.domain.user.service.LoginAttemptLimiter;
import com.djt.jukeanator_engine.domain.user.service.NoOpPaymentGateway;
import com.djt.jukeanator_engine.domain.user.service.PaymentGateway;
import com.djt.jukeanator_engine.domain.user.service.PricingService;
import com.djt.jukeanator_engine.domain.user.service.PricingServiceImpl;
import com.djt.jukeanator_engine.domain.user.service.PricingStartupCheck;
import com.djt.jukeanator_engine.ui.config.JukeANatorUserInterfaceProperties;
import com.djt.jukeanator_engine.domain.user.service.UserService;
import com.djt.jukeanator_engine.domain.user.service.UserServiceImpl;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManagerFactory;

@Configuration
@EnableAsync
public class AppConfig {

  @Bean
  public ObjectMapper objectMapper() {
    return ObjectMappers.create();
  }

  // Defined here rather than SecurityConfig — SecurityConfig depends (via the optional
  // LocationApiKeyAuthenticationFilter -> LocationService chain) on PasswordEncoder, and a
  // @Configuration class's own @Bean methods can't be invoked until that class itself has been
  // fully constructed, so keeping it there created a circular reference.
  @Bean
  public PasswordEncoder passwordEncoder() {
    return new BCryptPasswordEncoder();
  }
  
  @Bean
  public DiscogsClientWrapper discogsClientWrapper(SongLibraryProperties songLibraryProperties) {
    
    return new DiscogsClientWrapper(
        songLibraryProperties.getDiscogs().getConsumerKey(),
        songLibraryProperties.getDiscogs().getConsumerSecret());
  }

  @Bean
  public MusicBrainzClientWrapper musicBrainzClientWrapper() {
    return new MusicBrainzClientWrapper();
  }

  @Bean
  public JAudioTaggerClient jAudioTaggerClient() {
    return new JAudioTaggerClient();
  }

  @Bean
  public CoverArtDownloader coverArtDownloader() {
    return new CoverArtDownloader();
  }

  @Bean
  public SongLibraryObjectPersistor songLibraryObjectPersistor() {
    return new SongLibraryObjectPersistor();
  }

  // ── Song library repository ───────────────────────────────────────────────

  @Bean
  @ConditionalOnProperty(name = "app.repository-type", havingValue = "filesystem",
      matchIfMissing = true)
  public SongLibraryRepository songLibraryRepositoryFileSystemImpl(AppProperties appProperties) {

    return new SongLibraryRepositoryFileSystemImpl(appProperties.getDataDir());
  }

  @Bean
  @ConditionalOnProperty(name = "app.repository-type", havingValue = "jpa")
  public SongLibraryRepository songLibraryRepositoryJpaImpl(EntityManagerFactory entityManagerFactory,
      PlatformTransactionManager transactionManager) {

    return new SongLibraryRepositoryJpaImpl(entityManagerFactory, transactionManager);
  }

  // ── Song scanner ──────────────────────────────────────────────────────────

  @Bean
  public VideoKaraokeSupport videoKaraokeSupport(AppProperties appProperties,
      SongLibraryProperties songLibraryProperties, ObjectProvider<LicenseService> licenseService) {

    return new VideoKaraokeSupport(appProperties, songLibraryProperties, () -> {
      LicenseService service = licenseService.getIfAvailable();
      return service != null ? service.getStatus() : null;
    });
  }

  @Bean
  @Conditional(NotMasterModeCondition.class)
  public VideoKaraokePlayback videoKaraokePlayback(AppProperties appProperties,
      VideoKaraokeSupport videoKaraokeSupport) {

    return new VideoKaraokePlayback(videoKaraokeSupport,
        new KaraokeFileCache(java.nio.file.Path.of(appProperties.getDataDir(), "karaoke-cache")));
  }

  @Bean
  public SongScanner songScanner(
      VideoKaraokeSupport videoKaraokeSupport,
      SongLibraryProperties songLibraryProperties,
      DiscogsClientWrapper discogsClientWrapper,
      MusicBrainzClientWrapper musicBrainzClientWrapper,
      JAudioTaggerClient jAudioTaggerClient,
      CoverArtDownloader coverArtDownloader) {
    
    SongScanner songScanner = new SongScanner(
        discogsClientWrapper,
        musicBrainzClientWrapper,
        jAudioTaggerClient,
        coverArtDownloader,
        songLibraryProperties.isRequiresMetadata(),
        songLibraryProperties.isDisableInternetSearch(),
        songLibraryProperties.isUseGenre(),
        songLibraryProperties.isUseTopFolderForGenre(),
        songLibraryProperties.getAcceptedSongFileExtensions());
    songScanner.setAcceptedVideoFileExtensions(
        songLibraryProperties.getAcceptedVideoFileExtensions());
    songScanner.setVideoKaraokeEnabled(videoKaraokeSupport::isEnabled);
    return songScanner;
  }

  // ── Song queue repository ─────────────────────────────────────────────────

  @Bean
  @ConditionalOnProperty(name = "app.repository-type", havingValue = "filesystem",
      matchIfMissing = true)
  public SongQueueRepository songQueueRepositoryFileSystemImpl(AppProperties appProperties,
      SongLibraryService songLibraryService) {

    return new SongQueueRepositoryFileSystemImpl(appProperties.getDataDir(), songLibraryService);
  }

  @Bean
  @ConditionalOnProperty(name = "app.repository-type", havingValue = "jpa")
  public SongQueueRepository songQueueRepositoryJpaImpl(EntityManagerFactory entityManagerFactory,
      PlatformTransactionManager transactionManager, SongLibraryService songLibraryService) {

    return new SongQueueRepositoryJpaImpl(entityManagerFactory, transactionManager,
        songLibraryService);
  }

  // ── User repository ───────────────────────────────────────────────────────

  @Bean
  @ConditionalOnProperty(name = "app.repository-type", havingValue = "filesystem",
      matchIfMissing = true)
  public UserRepository userRepositoryFileSystemImpl(AppProperties appProperties) {

    return new UserRepositoryFileSystemImpl(appProperties.getDataDir());
  }

  @Bean
  @ConditionalOnProperty(name = "app.repository-type", havingValue = "jpa")
  public UserRepository userRepositoryJpaImpl(EntityManagerFactory entityManagerFactory,
      PlatformTransactionManager transactionManager) {

    return new UserRepositoryJpaImpl(entityManagerFactory, transactionManager);
  }

  // ── Background music repositories ───────────────────────────────────────

  @Bean
  @ConditionalOnProperty(name = "app.repository-type", havingValue = "filesystem",
      matchIfMissing = true)
  public BackgroundMusicRepository backgroundMusicRepositoryFileSystemImpl(
      AppProperties appProperties) {

    return new BackgroundMusicRepositoryFileSystemImpl(appProperties.getDataDir());
  }

  @Bean
  @ConditionalOnProperty(name = "app.repository-type", havingValue = "jpa")
  public BackgroundMusicRepository backgroundMusicRepositoryJpaImpl(
      EntityManagerFactory entityManagerFactory, PlatformTransactionManager transactionManager) {

    return new BackgroundMusicRepositoryJpaImpl(entityManagerFactory, transactionManager);
  }

  @Bean
  @ConditionalOnProperty(name = "app.repository-type", havingValue = "filesystem",
      matchIfMissing = true)
  public SmartBackgroundMusicRepository smartBackgroundMusicRepositoryFileSystemImpl(
      AppProperties appProperties) {

    return new SmartBackgroundMusicRepositoryFileSystemImpl(appProperties.getDataDir());
  }

  @Bean
  @ConditionalOnProperty(name = "app.repository-type", havingValue = "jpa")
  public SmartBackgroundMusicRepository smartBackgroundMusicRepositoryJpaImpl(
      EntityManagerFactory entityManagerFactory, PlatformTransactionManager transactionManager) {

    return new SmartBackgroundMusicRepositoryJpaImpl(entityManagerFactory, transactionManager);
  }

  // ── Services ──────────────────────────────────────────────────────────────
  @Bean
  @Primary
  public SongLibraryService songLibraryService(
      AppProperties appProperties,
      SongLibraryProperties songLibraryProperties,
      SongLibraryRepository repository,
      LocationService locationService,
      SongScanner songScanner,
      ApplicationEventPublisher eventPublisher,
      ObjectProvider<LicenseService> licenseService,
      ApplicationSettingsManager applicationSettingsManager,
      VideoKaraokeSupport videoKaraokeSupport) {

    SongLibraryServiceImpl service = new SongLibraryServiceImpl(
        appProperties,
        repository,
        locationService,
        songScanner,
        songLibraryProperties.getSearchResultPageSize(),
        eventPublisher);
    service.setLicenseFeaturesSupplier(new LicenseFeaturesLookup(licenseService));
    service.setApplicationSettingsManager(applicationSettingsManager);
    service.setVideoKaraokeEnabled(videoKaraokeSupport::isEnabled);
    return service;
  }

  @Bean
  @Primary
  @Conditional(NotMasterModeCondition.class)
  public BackgroundMusicService backgroundMusicService(
      AppProperties appProperties,
      BackgroundMusicProperties backgroundMusicProperties,
      SongLibraryService songLibraryService,
      BackgroundMusicRepository backgroundMusicRepository,
      SmartBackgroundMusicRepository smartBackgroundMusicRepository) {

    return new BackgroundMusicServiceImpl(
        appProperties.getDataDir(),
        backgroundMusicProperties,
        songLibraryService,
        backgroundMusicRepository,
        smartBackgroundMusicRepository);
  }

  // CD drives belong to the computer the jukebox runs on, so master has no use for this.
  @Bean
  @Conditional(NotMasterModeCondition.class)
  public CdRipperService cdRipperService(
      AppProperties appProperties,
      SongLibraryService songLibraryService,
      SongLibraryProperties songLibraryProperties,
      MusicBrainzClientWrapper musicBrainzClientWrapper,
      CoverArtDownloader coverArtDownloader,
      JAudioTaggerClient jAudioTaggerClient) {

    return new CdRipperServiceImpl(
        appProperties.getDataDir(),
        OperatingSystemDetector.getOperatingSystem() == OSType.WINDOWS
            ? new WindowsCdDrives() : new LinuxCdDrives(),
        songLibraryService,
        songLibraryProperties,
        musicBrainzClientWrapper,
        coverArtDownloader,
        jAudioTaggerClient);
  }

  // Master-only stand-in for BackgroundMusicService, mutually exclusive with the real
  // NotMasterModeCondition-gated bean above -- exactly one BackgroundMusicService bean always
  // exists, so songQueueService below has no ambiguity to resolve.
  @Bean
  @ConditionalOnProperty(name = "app.mode", havingValue = "master")
  public BackgroundMusicService noOpBackgroundMusicService() {
    return new NoOpBackgroundMusicService();
  }

  // Unconditional: master now also constructs this bean, so its locationId-aware methods can
  // branch to forward a request over SlaveCommandGateway (present only on master; absent
  // elsewhere, hence Optional) instead of the NotMasterModeCondition-gated split this used to be.
  @Bean
  public SongQueueService songQueueService(
      SongQueueProperties songQueueProperties,
      SongLibraryService songLibraryService,
      BackgroundMusicService backgroundMusicService,
      SongQueueRepository songQueueRepository,
      ApplicationEventPublisher eventPublisher,
      Optional<SlaveCommandGateway> slaveCommandGateway,
      ObjectProvider<LicenseService> licenseService,
      VideoKaraokeSupport videoKaraokeSupport) {

    // The play restrictions are enforced against this running instance's plays only, so the
    // song queue keeps its play history in memory.
    SongQueueServiceImpl service = new SongQueueServiceImpl(
        songQueueProperties,
        songLibraryService,
        backgroundMusicService,
        songQueueRepository,
        eventPublisher,
        slaveCommandGateway);
    service.setLicenseFeaturesSupplier(new LicenseFeaturesLookup(licenseService));
    service.setVideoKaraokeEnabled(videoKaraokeSupport::isEnabled);
    return service;
  }

  // Real, hardware-backed implementation -- never constructed on master (its constructor spins up
  // a VLC/Winamp process and a continuously-running watchdog thread, which must never happen on a
  // headless host with no audio hardware/software installed). Bean name pinned to "songPlayerService"
  // on both this and the master-only bean below so SongPlayerController's @Qualifier resolves
  // either one; the mutually-exclusive conditionals guarantee only one is ever actually registered.
  @Bean(name = "songPlayerService")
  @Primary
  @Conditional(NotMasterModeCondition.class)
  public SongPlayerService songPlayerServiceImpl(
      SongPlayerProperties songPlayerProperties,
      SongQueueService songQueueService,
      MasterVolumeService masterVolumeService,
      LineInService lineInService,
      ApplicationEventPublisher eventPublisher,
      org.springframework.core.env.Environment environment,
      VideoKaraokeSupport videoKaraokeSupport,
      VideoKaraokePlayback videoKaraokePlayback) {

    SongPlayerServiceImpl service = new SongPlayerServiceImpl(
        songPlayerProperties,
        songQueueService,
        masterVolumeService,
        lineInService,
        eventPublisher,
        ExternalConfigUpdater.resolveExternalConfigFile(environment),
        environment.getProperty("app.ui-enabled", Boolean.class, false));
    videoKaraokeSupport.setVideoPlayerRunning(service.isVideoPlayer());
    service.setVideoKaraokePlayback(videoKaraokePlayback);
    return service;
  }

  @Bean(name = "songPlayerService")
  @ConditionalOnProperty(name = "app.mode", havingValue = "master")
  public SongPlayerService songPlayerServiceMasterImpl(SlaveCommandGateway slaveCommandGateway) {
    return new SongPlayerServiceMasterImpl(slaveCommandGateway);
  }

  // Every mode: master answers GET /api/server-info too, but never offers Stream to Device.
  @Bean
  public SongStreamService songStreamService(
      @Qualifier("songPlayerService") SongPlayerService songPlayerService,
      SongPlayerProperties songPlayerProperties, AppProperties appProperties,
      ObjectProvider<LicenseService> licenseService, JwtUtil jwtUtil,
      ObjectProvider<DeviceMedia> deviceMedia) {

    SongStreamServiceImpl service = new SongStreamServiceImpl(songPlayerService,
        songPlayerProperties, appProperties, licenseService, jwtUtil);
    service.setDeviceMedia(deviceMedia.getIfAvailable());
    return service;
  }

  @Bean
  @Conditional(NotMasterModeCondition.class)
  public DeviceMedia deviceMedia(AppProperties appProperties,
      VideoKaraokePlayback videoKaraokePlayback) {

    return new DeviceMedia(videoKaraokePlayback, new DeviceMediaPreparer(
        java.nio.file.Path.of(appProperties.getDataDir(), "device-media")));
  }

  @Bean
  public PricingService pricingService(AppProperties appProperties,
      JukeANatorUserInterfaceProperties userInterfaceProperties, LocationService locationService,
      AddFundsProperties addFundsProperties, ObjectProvider<LicenseService> licenseService) {

    return new PricingServiceImpl(appProperties, userInterfaceProperties, locationService,
        addFundsProperties, licenseService);
  }

  @Bean
  @Primary
  public UserService userService(
      AppProperties appProperties,
      UserRepository userRepository,
      PasswordEncoder passwordEncoder,
      JwtUtil jwtUtil,
      org.springframework.context.ApplicationEventPublisher eventPublisher,
      SongLibraryService songLibraryService,
      PricingService pricingService,
      PaymentGateway paymentGateway,
      EmailProperties emailProperties,
      LocationService locationService,
      ObjectProvider<FinancialLedgerService> financialLedgerServiceProvider) {

    UserServiceImpl userService = new UserServiceImpl(
        userRepository,
        passwordEncoder,
        jwtUtil,
        eventPublisher,
        songLibraryService,
        pricingService,
        appProperties.isSlave(),
        paymentGateway,
        appProperties.isAllowSlaveUrlQueueOperations(),
        new EmailVerificationPolicy(
            emailProperties.isVerificationRequired(),
            emailProperties.getVerificationBaseUrl(),
            emailProperties.getVerificationTokenTtl(),
            emailProperties.getPasswordResetTokenTtl()));
    userService.setLocationService(locationService);
    if (appProperties.getJwt().getRefreshTokenTtl() != null) {
      userService.setRefreshTokenTtl(appProperties.getJwt().getRefreshTokenTtl());
    }
    // Resolved lazily, at purchase time: FinancialLedgerService itself depends on UserService.
    userService.setFinancialLedgerServiceSupplier(financialLedgerServiceProvider::getIfAvailable);
    return userService;
  }

  /** Temporarily blocks sign-in after repeated failures (see {@code UserController.login}). */
  @Bean
  public LoginAttemptLimiter loginAttemptLimiter() {
    return new LoginAttemptLimiter();
  }

  /** Logs per-song pricing at startup and warns about pricing mistakes -- see docs/pricing.md. */
  @Bean
  public PricingStartupCheck pricingStartupCheck(
      JukeANatorUserInterfaceProperties userInterfaceProperties,
      AddFundsProperties addFundsProperties) {

    return new PricingStartupCheck(userInterfaceProperties, addFundsProperties.toCreditPackages());
  }

  // ── Payments ─────────────────────────────────────────────────────────────
  // Payment processing is centralized to one master-mode Braintree merchant account for the
  // whole multi-location business -- a standalone/slave instance never holds Braintree
  // credentials and never even constructs a com.braintreegateway.BraintreeGateway. These two
  // @PaymentGateway beans are mutually exclusive by app.mode, mirroring the existing
  // BackgroundMusicService/NoOpBackgroundMusicService master-vs-not-master split above.

  @Bean
  @ConditionalOnProperty(name = "app.mode", havingValue = "master")
  public BraintreeGateway braintreeGateway(BraintreeProperties braintreeProperties) {

    Environment environment = "production".equalsIgnoreCase(braintreeProperties.getEnvironment())
        ? Environment.PRODUCTION
        : Environment.SANDBOX;

    return new BraintreeGateway(environment, braintreeProperties.getMerchantId(),
        braintreeProperties.getPublicKey(), braintreeProperties.getPrivateKey());
  }

  @Bean
  @ConditionalOnProperty(name = "app.mode", havingValue = "master")
  public PaymentGateway braintreePaymentGateway(BraintreeGateway braintreeGateway,
      BraintreeProperties braintreeProperties) {
    return new BraintreePaymentGateway(braintreeGateway,
        braintreeProperties.getCustomerIdPrefix());
  }

  @Bean
  @Conditional(NotMasterModeCondition.class)
  public PaymentGateway noOpPaymentGateway() {
    return new NoOpPaymentGateway();
  }

  @Bean
  @Primary
  @Conditional(NotMasterModeCondition.class)
  public MasterVolumeService masterVolumeService() {
    
    OSType osType = OperatingSystemDetector.getOperatingSystem();
    if (osType == OSType.WINDOWS) {
      return new WindowsMasterVolumeService();
    }
    
    if (osType == OSType.MACOS) {
      return new MacMasterVolumeService();
    } 
    
    return new LinuxMasterVolumeService();
  }

  @Bean
  @Primary
  @Conditional(NotMasterModeCondition.class)
  public LineInService lineInService(SongPlayerProperties songPlayerProperties) {
    
    return new LineInServiceImpl(
        songPlayerProperties.isEnableLineInOnSilence(),
        songPlayerProperties.getPreferredMixerName(), 
        songPlayerProperties.getLineInVolume());
  }
  
  @Bean
  @Primary
  @Conditional(NotMasterModeCondition.class)
  public JukeboxAudioCoordinator jukeboxAudioCoordinator(
      LineInService lineInService,
      SongQueueService songQueueService,
      SongPlayerService songPlayerService) {

    return new JukeboxAudioCoordinator(lineInService, songQueueService, songPlayerService);
  }
}