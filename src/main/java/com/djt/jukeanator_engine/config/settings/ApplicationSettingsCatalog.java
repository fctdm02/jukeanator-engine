package com.djt.jukeanator_engine.config.settings;

import static com.djt.jukeanator_engine.config.settings.SettingDefinition.ApplyMode.LIVE;
import static com.djt.jukeanator_engine.config.settings.SettingDefinition.ApplyMode.NEXT_SCAN;
import static com.djt.jukeanator_engine.config.settings.SettingDefinition.ApplyMode.NEXT_SMART_POOL_REBUILD;
import static com.djt.jukeanator_engine.config.settings.SettingDefinition.ApplyMode.RESTART;
import static com.djt.jukeanator_engine.config.settings.SettingDefinition.Tab.BACKGROUND_MUSIC;
import static com.djt.jukeanator_engine.config.settings.SettingDefinition.Tab.SONG_LIBRARY;
import static com.djt.jukeanator_engine.config.settings.SettingDefinition.Tab.SONG_PLAYER;
import static com.djt.jukeanator_engine.config.settings.SettingDefinition.Tab.SONG_QUEUE;
import static com.djt.jukeanator_engine.config.settings.SettingDefinition.Tab.USER_INTERFACE;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.function.Predicate;
import com.djt.jukeanator_engine.config.settings.SettingDefinition.ApplyMode;
import com.djt.jukeanator_engine.config.settings.SettingDefinition.Control;
import com.djt.jukeanator_engine.config.settings.SettingDefinition.Tab;
import com.djt.jukeanator_engine.domain.common.utils.OperatingSystemDetector;
import com.djt.jukeanator_engine.domain.common.utils.OperatingSystemDetector.OSType;
import com.djt.jukeanator_engine.domain.songlibrary.config.SongLibraryProperties;

/**
 * Every setting the JFC/Swing Settings screen edits, in display order: {@code application.yml}
 * order, except for a few settings shown on the tab of the feature that uses them.
 */
public final class ApplicationSettingsCatalog {

  /** Player types {@code SongPlayerServiceImpl#createPlayer} understands. */
  public static final List<String> PLAYER_TYPES = List.of("winamp", "vlc", "video-vlc");

  /**
   * Player types selectable on the Settings screen. Winamp is Windows-only -- on Linux,
   * {@code SongPlayerServiceImpl#createPlayer} always uses VLC regardless of the configured
   * {@code player-type}, so it is left off the list rather than offered as a choice that would
   * silently not apply.
   */
  private static final List<String> SELECTABLE_PLAYER_TYPES =
      OperatingSystemDetector.getOperatingSystem() == OSType.LINUX
          ? PLAYER_TYPES.stream().filter(type -> !"winamp".equals(type)).toList()
          : PLAYER_TYPES;

  /**
   * Common audio formats offered as check boxes (VLC plays all of them; Winamp most). Any other
   * extension can be added on the Settings screen.
   */
  public static final List<String> COMMON_SONG_FILE_EXTENSIONS = List.of(".mp3", ".flac", ".wav",
      ".m4a", ".aac", ".ogg", ".opus", ".wma", ".aiff", ".ape", ".mpc", ".wv");

  /** Extensions of video files; the others can be added on the Settings screen. */
  public static final String VIDEO_FILE_EXTENSIONS = "song-library.accepted-video-file-extensions";

  /** The check boxes offered for an extension list setting. */
  public static List<String> commonExtensions(String path) {
    return VIDEO_FILE_EXTENSIONS.equals(path) ? SongLibraryProperties.DEFAULT_VIDEO_FILE_EXTENSIONS
        : COMMON_SONG_FILE_EXTENSIONS;
  }

  /**
   * The center frequency of each of libVLC's 10 fixed equalizer bands, in display order. The
   * equalizer value list is {@code [preamp, band0, ..., band9]}, matching this order.
   */
  public static final List<String> EQUALIZER_BAND_LABELS =
      List.of("60", "170", "310", "600", "1K", "3K", "6K", "12K", "14K", "16K");

  /** The center frequency of each of Winamp's 10 equalizer bands, in display order. */
  public static final List<String> WINAMP_EQUALIZER_BAND_LABELS =
      List.of("70", "180", "320", "600", "1K", "3K", "6K", "12K", "14K", "16K");

  /** dB range of the equalizer preamp and each band (libVLC's own range). */
  public static final double EQUALIZER_MIN_DB = -20.0;
  public static final double EQUALIZER_MAX_DB = 20.0;

  /** dB range of Winamp's equalizer preamp and each band. */
  public static final double WINAMP_EQUALIZER_MIN_DB = -12.0;
  public static final double WINAMP_EQUALIZER_MAX_DB = 12.0;

  public static final String EQUALIZER_BANDS = "song-player.equalizer-bands";
  public static final String WINAMP_EQUALIZER_BANDS = "song-player.winamp-equalizer-bands";

  /** Spring Boot's own {@code server.port}; edited here only while Stream to Device is on. */
  public static final String SERVER_PORT = "server.port";

  /** Signing key for login tokens ({@code JwtUtil}); read once, at startup. */
  public static final String JWT_SECRET = "app.jwt.secret";

  /** Shortest JWT secret {@code JwtUtil} accepts (HS256 needs at least 256 bits). */
  public static final int JWT_SECRET_MIN_LENGTH = 32;

  /** Port Spring Boot listens on when {@code server.port} is not set. */
  public static final int DEFAULT_SERVER_PORT = 8080;

  private static final List<SettingDefinition> ALL = build();

  private ApplicationSettingsCatalog() {
  }

  public static List<SettingDefinition> all() {
    return ALL;
  }

  public static List<SettingDefinition> forTab(Tab tab) {
    return ALL.stream().filter(definition -> definition.tab() == tab).toList();
  }

  public static SettingDefinition get(String path) {
    return ALL.stream().filter(definition -> definition.path().equals(path)).findFirst()
        .orElseThrow(() -> new IllegalArgumentException("Unknown setting: " + path));
  }

  private static final String VIDEO_NOTE =
      "Only video-vlc plays the 'Videos' and 'Karaoke' folders (Professional license): after"
          + " changing to or from it and restarting, use Rescan Library";

  private static List<SettingDefinition> build() {

    List<SettingDefinition> list = new ArrayList<>();

    // ── song-library ──────────────────────────────────────────────────────
    list.add(bool(SONG_LIBRARY, "song-library.requires-metadata", "Requires metadata",
        "Look up release year / record label for every album while scanning", NEXT_SCAN));
    list.add(bool(SONG_LIBRARY, "song-library.disable-internet-search", "Disable internet search",
        "Never look up album metadata or cover art on the internet while scanning", NEXT_SCAN));
    list.add(bool(SONG_LIBRARY, "song-library.use-genre", "Use genre",
        "Organize and show the library by genre (automatically turned off if a scan finds no"
            + " genre folder anywhere)",
        NEXT_SCAN));
    list.add(bool(SONG_LIBRARY, "song-library.use-top-folder-for-genre",
        "Use top folder for genre",
        "Take each album's genre from its top-level music folder name; when off, genre is the"
            + " folder one level above the artist instead, wherever that happens to be nested",
        NEXT_SCAN, isTrue("song-library.use-genre")));
    list.add(def(SONG_LIBRARY, "song-library.discogs.consumer-key", "Discogs consumer key",
        "Discogs API key for album metadata lookups ('dummy' = not set)", Control.TEXT, LIVE));
    list.add(def(SONG_LIBRARY, "song-library.discogs.consumer-secret", "Discogs consumer secret",
        "Discogs API secret ('dummy' = not set)", Control.SECRET, LIVE));
    list.add(def(SONG_LIBRARY, JWT_SECRET, "JWT secret",
        "Signs web and mobile app logins. Press Generate to create one, or enter 32 or more random"
            + " characters. Blank = a new random key at each start, which signs everyone out on"
            + " restart. Master and slave jukeboxes must use the same value. A value saved here"
            + " overrides the JWT_SECRET environment variable; changing it takes effect after a"
            + " restart and invalidates current login tokens",
        Control.GENERATED_SECRET, RESTART));
    list.add(def(SONG_LIBRARY, "song-library.accepted-song-file-extensions",
        "Accepted song file extensions",
        "Files with these extensions are added to the library (album tags are read where the format"
            + " supports them)",
        Control.EXTENSIONS, NEXT_SCAN));
    list.add(def(SONG_LIBRARY, VIDEO_FILE_EXTENSIONS, "Accepted video file extensions",
        "Files with these extensions are added from the top-level 'Videos' and 'Karaoke' folders"
            + " (karaoke .zip files are always added). Needs a Professional license",
        Control.EXTENSIONS, NEXT_SCAN, null,
        values -> "video-vlc".equals(values.apply("song-player.player-type"))));
    list.add(integer(SONG_LIBRARY, "song-library.search-result-page-size",
        "Search result page size", "Number of songs/artists/albums per search results page", 10,
        1000, LIVE));

    // ── song-queue ────────────────────────────────────────────────────────
    list.add(bool(SONG_QUEUE, "song-queue.reset-queue-at-startup", "Reset queue at startup",
        "Start with an empty song queue", RESTART));
    list.add(integer(SONG_QUEUE, "song-queue.minimum-minutes-between-song-plays",
        "Minimum minutes between song plays", "How long before the same song may play again", 0,
        1440, LIVE));
    list.add(integer(SONG_QUEUE, "song-queue.maximum-consecutive-song-plays-by-artist",
        "Maximum consecutive plays by artist",
        "Most songs in a row by the same artist", 1, 50, LIVE));
    list.add(bool(SONG_QUEUE, "song-queue.allow-explicit-songs-at-all-times",
        "Allow explicit songs at all times",
        "If false, explicit songs may only be queued between the begin and end hours below",
        LIVE));
    list.add(hour(SONG_QUEUE, "song-queue.allow-explicit-songs-begin",
        "Allow explicit songs from", "Start of the explicit-songs window", LIVE,
        isFalse("song-queue.allow-explicit-songs-at-all-times")));
    list.add(hour(SONG_QUEUE, "song-queue.allow-explicit-songs-end", "Allow explicit songs until",
        "End of the explicit-songs window", LIVE,
        isFalse("song-queue.allow-explicit-songs-at-all-times")));

    // ── background-music ──────────────────────────────────────────────────
    Predicate<Function<String, Object>> backgroundOn =
        isTrue("background-music.enable-background-music");
    Predicate<Function<String, Object>> smartOn = backgroundOn
        .and(isTrue("background-music.enable-smart-background-music-additions"));
    list.add(bool(BACKGROUND_MUSIC, "background-music.enable-background-music",
        "Enable background music",
        "Keeps the queue filled from BackgroundMusic.TXT in the data folder (not with line-in)",
        RESTART));
    // Shown here because only background music uses it; it stays under song-queue in the file.
    list.add(integer(BACKGROUND_MUSIC, "song-queue.minimum-number-songs-to-keep-in-queue",
        "Minimum songs to keep in queue",
        "Background music keeps at least this many songs queued", 0, 50, LIVE, backgroundOn));
    list.add(bool(BACKGROUND_MUSIC, "background-music.enable-smart-background-music-additions",
        "Enable smart additions",
        "Also play songs from the same artists/albums as the background music", RESTART,
        backgroundOn));
    list.add(integer(BACKGROUND_MUSIC, "background-music.smart-background-music-additions-factor",
        "Smart additions factor",
        "For every background music song, add this many songs by the same album/artist", 1, 10,
        NEXT_SMART_POOL_REBUILD, smartOn));
    list.add(hour(BACKGROUND_MUSIC, "background-music.smart-background-music-additions-begin",
        "Smart additions from", "Start of the smart-additions window", LIVE, smartOn));
    list.add(hour(BACKGROUND_MUSIC, "background-music.smart-background-music-additions-end",
        "Smart additions until", "End of the smart-additions window", LIVE, smartOn));
    list.add(integer(BACKGROUND_MUSIC, "background-music.smart-background-music-min-plays",
        "Smart additions minimum plays",
        "Candidate songs need at least this many plays", 0, 100000, NEXT_SMART_POOL_REBUILD,
        smartOn));
    list.add(decimal(BACKGROUND_MUSIC,
        "background-music.smart-background-music-favorite-albums-percentage",
        "Favorite albums percentage",
        "Target % of smart additions taken from SmartBackgroundMusicAlbumInclusions.TXT albums",
        0, 95, 1, NEXT_SMART_POOL_REBUILD, smartOn));
    list.add(integer(BACKGROUND_MUSIC, "background-music.cycle-boundary-holdback",
        "Cycle boundary holdback",
        "Most recently played songs held back from the start of the next cycle", 0, 1000, LIVE,
        backgroundOn));

    // ── song-player ───────────────────────────────────────────────────────
    Predicate<Function<String, Object>> winamp =
        values -> "winamp".equals(values.apply("song-player.player-type"));
    Predicate<Function<String, Object>> vlcActive = values -> {
      Object type = values.apply("song-player.player-type");
      return "vlc".equals(type) || "video-vlc".equals(type);
    };
    Predicate<Function<String, Object>> equalizerOn =
        vlcActive.and(isTrue("song-player.equalizer-enabled"));
    Predicate<Function<String, Object>> lineIn = isTrue("song-player.enable-line-in-on-silence");
    list.add(new SettingDefinition("song-player.player-type", SONG_PLAYER, "Player type",
        OperatingSystemDetector.getOperatingSystem() == OSType.LINUX
            ? "vlc or video-vlc (winamp is Windows-only; VLC is required on Linux). " + VIDEO_NOTE
            : "winamp (Windows only), vlc, or video-vlc. " + VIDEO_NOTE,
        Control.CHOICE, null, null, null, SELECTABLE_PLAYER_TYPES, RESTART, null, null));
    list.add(def(SONG_PLAYER, "song-player.winamp-exe-path", "Winamp program path",
        "Full path of winamp.exe", Control.TEXT, RESTART, winamp));
    list.add(integer(SONG_PLAYER, "song-player.winamp-ipc-timeout-ms", "Winamp hang timeout (ms)",
        "A Winamp call not answered this quickly means Winamp is hung; it is restarted"
            + " (loading and starting a song always get at least 8000 ms)", 500,
        60000, RESTART, winamp));
    list.add(integer(SONG_PLAYER, "song-player.winamp-stall-seconds", "Winamp stall seconds",
        "A song that has not advanced for this many seconds is skipped; a song paused outside "
            + "the application is resumed after this many seconds", 5, 600, RESTART, winamp));
    list.add(bool(SONG_PLAYER, "song-player.enable-line-in-on-silence",
        "Enable line-in on silence",
        "Play the line-in audio input while the queue is empty (not with background music)",
        RESTART));
    list.add(def(SONG_PLAYER, "song-player.preferred-mixer-name", "Preferred line-in input",
        "The first audio input whose name contains this text is used", Control.TEXT, RESTART,
        lineIn));
    // The next 3 have no row of their own: the Volume/Equalizer row below renders them as sliders.
    list.add(integer(SONG_PLAYER, "song-player.player-volume", "Player volume",
        "0 = muted, 100 = normal, 200 = double (software amplification)", 0, 200, LIVE));
    list.add(integer(SONG_PLAYER, "song-player.master-volume", "Master volume",
        "Windows master volume, 0-100", 0, 100, LIVE));
    list.add(integer(SONG_PLAYER, "song-player.line-in-volume", "Line-in volume", "0-100", 0, 100,
        LIVE, lineIn));
    list.add(bool(SONG_PLAYER, "song-player.volume-normalization-enabled",
        "Volume normalization",
        "Evens out loud and quiet songs using VLC's normvol filter; only affects the next song "
            + "played, not the one already playing",
        LIVE, vlcActive, vlcActive));
    list.add(bool(SONG_PLAYER, "song-player.equalizer-enabled", "Enable equalizer",
        "Shapes VLC's audio output with the 10-band equalizer below "
            + "(useful for boosting the highs on old, low-bitrate MP3s)",
        LIVE, vlcActive, vlcActive));
    list.add(bool(SONG_PLAYER, "song-player.winamp-equalizer-enabled", "Enable Winamp equalizer",
        "Shapes Winamp's audio output with the 10-band equalizer below. This screen is in control:"
            + " a change made in Winamp's own equalizer window is replaced the next time it starts",
        LIVE, winamp, winamp));
    // No row of its own either: shown in the row below in place of VLC's equalizer. It must come
    // before that row, which embeds it.
    list.add(equalizer(SONG_PLAYER, WINAMP_EQUALIZER_BANDS, "Winamp equalizer", "",
        WINAMP_EQUALIZER_MIN_DB, WINAMP_EQUALIZER_MAX_DB, LIVE,
        winamp.and(isTrue("song-player.winamp-equalizer-enabled")), winamp));
    list.add(equalizer(SONG_PLAYER, EQUALIZER_BANDS, "Volume / Equalizer",
        "Master, player and line-in volume, plus the preamp and 10 equalizer bands of the selected "
            + "player, in dB; pick a preset or drag a slider up to boost, down to cut",
        EQUALIZER_MIN_DB, EQUALIZER_MAX_DB, LIVE, equalizerOn, vlcActive));
    list.add(bool(SONG_PLAYER, "song-player.enable-stream-to-device", "Enable Stream to Device",
        "Professional license only: signed-in phones and browsers may play the song the jukebox "
            + "is playing. Every stream uses this computer's upload bandwidth",
        LIVE));
    list.add(integer(SONG_PLAYER, "song-player.max-concurrent-streams",
        "Maximum concurrent streams",
        "How many devices (not users) may use Stream to Device at the same time", 1, 20, LIVE,
        isTrue("song-player.enable-stream-to-device")));
    // Saving with Stream to Device on also writes server.forward-headers-strategy: native, which a
    // reverse proxy (Caddy/Tailscale) needs, and replaces a loopback-only server.address with
    // 0.0.0.0 so the home network and the proxy can connect (see ApplicationSettingsManager#save).
    list.add(integer(SONG_PLAYER, SERVER_PORT, "Server port",
        "Port that browsers, the mobile app and a reverse proxy (Caddy/Tailscale) connect to; "
            + "changing it changes the LAN address to http://<this computer>:<port>",
        1024, 65535, RESTART, isTrue("song-player.enable-stream-to-device"),
        isTrue("song-player.enable-stream-to-device")));

    // ── user-interface ────────────────────────────────────────────────────
    Predicate<Function<String, Object>> touch = isTrue("user-interface.touch-indicator");
    list.add(bool(USER_INTERFACE, "user-interface.always-on-top", "Always on top",
        "Keep the kiosk window above all other windows", LIVE));
    list.add(bool(USER_INTERFACE, "user-interface.enable-screen-saver", "Enable screen saver",
        "", RESTART));
    list.add(bool(USER_INTERFACE, "user-interface.use-second-display-for-video",
        "Use second display for video",
        "Show videos and karaoke on the second display, if there is one; it shows the cover art and"
            + " the queue during music. Off: videos cover this screen",
        LIVE, null, values -> "video-vlc".equals(values.apply("song-player.player-type"))));
    list.add(bool(USER_INTERFACE, "user-interface.enable-hibernation", "Enable hibernation",
        "Blank the screen and stop playing between the hours below (never from noon on December 31"
            + " until 4:30 AM on January 1)",
        RESTART));
    list.add(hour(USER_INTERFACE, "user-interface.hibernate-begin", "Hibernate from", "", RESTART,
        isTrue("user-interface.enable-hibernation")));
    list.add(hour(USER_INTERFACE, "user-interface.hibernate-end", "Hibernate until", "", RESTART,
        isTrue("user-interface.enable-hibernation")));
    list.add(def(USER_INTERFACE, "user-interface.increment-credits-key", "Bill acceptor key",
        "Keystroke sent by the bill acceptor for each $1", Control.CHAR, RESTART));
    list.add(def(USER_INTERFACE, "user-interface.increment-credits-credit-card-reader-key",
        "Card reader key", "Keystroke sent by the card reader (Nayax) for each $1", Control.CHAR,
        RESTART));
    list.add(bool(USER_INTERFACE, "user-interface.enable-credit-card-processing",
        "Enable credit card processing", "The card reader key only awards credits when true",
        RESTART));
    list.add(integer(USER_INTERFACE, "user-interface.num-credits", "Starting credits",
        "Credits on the kiosk when it starts", 0, 1000, RESTART));
    list.add(integer(USER_INTERFACE, "user-interface.priority-cost-multiplier",
        "Priority cost multiplier", "A priority play costs this many times a normal play", 1, 10,
        RESTART));
    list.add(integer(USER_INTERFACE, "user-interface.credits-per-dollar", "Credits per dollar", "",
        1, 100, RESTART));
    list.add(integer(USER_INTERFACE, "user-interface.five-dollar-bonus-credits",
        "$5 bonus credits", "", 0, 100, RESTART));
    list.add(integer(USER_INTERFACE, "user-interface.ten-dollar-bonus-credits",
        "$10 bonus credits", "", 0, 100, RESTART));
    list.add(integer(USER_INTERFACE, "user-interface.web-cost-multiplier",
        "Web/Mobile cost multiplier",
        "Web/Mobile UI cost = kiosk cost x this value (1 = same cost)", 1, 10, LIVE));
    list.add(decimal(USER_INTERFACE, "user-interface.credit-card-cost-multiplier",
        "Card reader cost multiplier",
        "Card-reader credits = cash credits / this value, rounded up", 1, 10, 0.1, RESTART));
    list.add(bool(USER_INTERFACE, "user-interface.display-currency-for-cost",
        "Show cost in currency", "Show the dollar cost instead of the credit count on the kiosk",
        RESTART));
    list.add(bool(USER_INTERFACE, "user-interface.enable-type-ahead-search",
        "Enable type-ahead search", "", RESTART));
    list.add(bool(USER_INTERFACE, "user-interface.use-big-scrollbars", "Use big scroll bars",
        "Wide, touch-friendly scroll bars", RESTART));
    list.add(bool(USER_INTERFACE, "user-interface.show-legacy-home-view",
        "Show legacy home view", "The Home tab starts in the Legacy view", RESTART));

    Predicate<Function<String, Object>> homeGridOverride =
        isTrue("user-interface.home-grid-override-enabled");
    list.add(bool(USER_INTERFACE, "user-interface.home-grid-override-enabled",
        "Override home grid size",
        "Use a fixed columns x rows for the Home tab's normal album grid instead of auto-sizing "
            + "to the screen",
        RESTART));
    list.add(integer(USER_INTERFACE, "user-interface.home-grid-columns", "Home grid columns",
        "Number of album columns per page on the Home tab", 1, 10, RESTART, homeGridOverride));
    list.add(integer(USER_INTERFACE, "user-interface.home-grid-rows", "Home grid rows",
        "Number of album rows per page on the Home tab", 1, 8, RESTART, homeGridOverride));

    Predicate<Function<String, Object>> genreGridOverride =
        isTrue("user-interface.genre-grid-override-enabled");
    list.add(bool(USER_INTERFACE, "user-interface.genre-grid-override-enabled",
        "Override genre grid size",
        "Use a fixed columns x rows for the genre grid instead of auto-sizing to the screen",
        RESTART));
    list.add(integer(USER_INTERFACE, "user-interface.genre-grid-columns", "Genre grid columns",
        "Number of genre tile columns per page", 1, 10, RESTART, genreGridOverride));
    list.add(integer(USER_INTERFACE, "user-interface.genre-grid-rows", "Genre grid rows",
        "Number of genre tile rows per page", 1, 8, RESTART, genreGridOverride));

    Predicate<Function<String, Object>> legacyGridOverride =
        isTrue("user-interface.legacy-grid-override-enabled");
    list.add(bool(USER_INTERFACE, "user-interface.legacy-grid-override-enabled",
        "Override legacy grid size",
        "Use a fixed columns x rows for the Home tab's Legacy view grid instead of auto-sizing "
            + "to the screen",
        RESTART));
    list.add(integer(USER_INTERFACE, "user-interface.legacy-grid-columns", "Legacy grid columns",
        "Number of album columns per page in the Legacy view", 1, 6, RESTART, legacyGridOverride));
    list.add(integer(USER_INTERFACE, "user-interface.legacy-grid-rows", "Legacy grid rows",
        "Number of album rows per page in the Legacy view", 1, 6, RESTART, legacyGridOverride));

    list.add(bool(USER_INTERFACE, "user-interface.hide-mouse-pointer", "Hide mouse pointer",
        "Hide the pointer in the kiosk window (except on the Admin screen)", RESTART));
    list.add(bool(USER_INTERFACE, "user-interface.touch-indicator", "Touch indicator",
        "Show a circle where the screen is touched (legacy serial touch screens)", RESTART));
    list.add(integer(USER_INTERFACE, "user-interface.touch-indicator-diameter",
        "Touch indicator diameter", "In pixels", 10, 300, RESTART, touch));
    list.add(integer(USER_INTERFACE, "user-interface.touch-indicator-center-opacity",
        "Touch indicator opacity", "Opacity at the center, as a percentage", 0, 100, RESTART,
        touch));
    list.add(bool(USER_INTERFACE, "user-interface.show-qr-code-banner", "Show QR code banner",
        "Alternate the JukeANator logo with the phone-app QR code banner; tap the logo to show "
            + "the banner",
        LIVE));
    list.add(integer(USER_INTERFACE, "user-interface.qr-code-banner-interval-seconds",
        "QR code banner interval", "Seconds each of the logo and the banner is shown", 5, 600,
        LIVE, isTrue("user-interface.show-qr-code-banner")));

    return List.copyOf(list);
  }

  // ── builders ─────────────────────────────────────────────────────────────

  private static SettingDefinition def(Tab tab, String path, String label, String help,
      Control control, ApplyMode mode) {
    return def(tab, path, label, help, control, mode, null);
  }

  private static SettingDefinition def(Tab tab, String path, String label, String help,
      Control control, ApplyMode mode, Predicate<Function<String, Object>> enabledWhen) {
    return def(tab, path, label, help, control, mode, enabledWhen, null);
  }

  private static SettingDefinition def(Tab tab, String path, String label, String help,
      Control control, ApplyMode mode, Predicate<Function<String, Object>> enabledWhen,
      Predicate<Function<String, Object>> visibleWhen) {
    return new SettingDefinition(path, tab, label, help, control, null, null, null, List.of(),
        mode, enabledWhen, visibleWhen);
  }

  private static SettingDefinition bool(Tab tab, String path, String label, String help,
      ApplyMode mode) {
    return bool(tab, path, label, help, mode, null);
  }

  private static SettingDefinition bool(Tab tab, String path, String label, String help,
      ApplyMode mode, Predicate<Function<String, Object>> enabledWhen) {
    return def(tab, path, label, help, Control.BOOLEAN, mode, enabledWhen);
  }

  private static SettingDefinition bool(Tab tab, String path, String label, String help,
      ApplyMode mode, Predicate<Function<String, Object>> enabledWhen,
      Predicate<Function<String, Object>> visibleWhen) {
    return def(tab, path, label, help, Control.BOOLEAN, mode, enabledWhen, visibleWhen);
  }

  private static SettingDefinition hour(Tab tab, String path, String label, String help,
      ApplyMode mode, Predicate<Function<String, Object>> enabledWhen) {
    return new SettingDefinition(path, tab, label, help, Control.HOUR, 0, 23, 1, List.of(), mode,
        enabledWhen, null);
  }

  private static SettingDefinition integer(Tab tab, String path, String label, String help,
      int min, int max, ApplyMode mode) {
    return integer(tab, path, label, help, min, max, mode, null);
  }

  private static SettingDefinition integer(Tab tab, String path, String label, String help,
      int min, int max, ApplyMode mode, Predicate<Function<String, Object>> enabledWhen) {
    return integer(tab, path, label, help, min, max, mode, enabledWhen, null);
  }

  private static SettingDefinition integer(Tab tab, String path, String label, String help,
      int min, int max, ApplyMode mode, Predicate<Function<String, Object>> enabledWhen,
      Predicate<Function<String, Object>> visibleWhen) {
    return new SettingDefinition(path, tab, label, help, Control.INT, min, max, 1, List.of(), mode,
        enabledWhen, visibleWhen);
  }

  private static SettingDefinition decimal(Tab tab, String path, String label, String help,
      double min, double max, double step, ApplyMode mode) {
    return decimal(tab, path, label, help, min, max, step, mode, null);
  }

  private static SettingDefinition decimal(Tab tab, String path, String label, String help,
      double min, double max, double step, ApplyMode mode,
      Predicate<Function<String, Object>> enabledWhen) {
    return new SettingDefinition(path, tab, label, help, Control.DECIMAL, BigDecimal.valueOf(min),
        BigDecimal.valueOf(max), BigDecimal.valueOf(step), List.of(), mode, enabledWhen, null);
  }

  private static SettingDefinition equalizer(Tab tab, String path, String label, String help,
      double min, double max, ApplyMode mode, Predicate<Function<String, Object>> enabledWhen,
      Predicate<Function<String, Object>> visibleWhen) {
    return new SettingDefinition(path, tab, label, help, Control.EQUALIZER,
        BigDecimal.valueOf(min), BigDecimal.valueOf(max), null, List.of(), mode, enabledWhen,
        visibleWhen);
  }

  private static Predicate<Function<String, Object>> isTrue(String path) {
    return values -> Boolean.TRUE.equals(values.apply(path));
  }

  private static Predicate<Function<String, Object>> isFalse(String path) {
    return values -> Boolean.FALSE.equals(values.apply(path));
  }
}
