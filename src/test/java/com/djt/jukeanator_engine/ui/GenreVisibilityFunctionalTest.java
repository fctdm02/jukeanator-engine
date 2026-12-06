package com.djt.jukeanator_engine.ui;

import static com.djt.jukeanator_engine.ui.SwingTestSupport.await;
import static com.djt.jukeanator_engine.ui.SwingTestSupport.descendants;
import static com.djt.jukeanator_engine.ui.SwingTestSupport.find;
import static com.djt.jukeanator_engine.ui.SwingTestSupport.findWindow;
import static com.djt.jukeanator_engine.ui.SwingTestSupport.onEdt;
import static com.djt.jukeanator_engine.ui.SwingTestSupport.runOnEdt;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.awt.Frame;
import java.awt.GraphicsEnvironment;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.Optional;
import java.util.stream.Stream;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JTabbedPane;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import com.djt.jukeanator_engine.AbstractServiceIntegrationTest;
import com.djt.jukeanator_engine.config.ExternalConfigUpdater;
import com.djt.jukeanator_engine.domain.songlibrary.service.SongLibraryService;
import com.djt.jukeanator_engine.ui.components.JukeANatorFrame;
import com.djt.jukeanator_engine.ui.components.UiComponentNames;

/**
 * Covers "No Genre Mode" (see {@code docs/TopFoldersForGenreAndNonGenreMode.md}) end-to-end
 * against the real, running JFC/Swing UI: a first-time scan of a library with no genre folder
 * anywhere (just {@code Artist/Album}, scanned with {@code use-top-folder-for-genre=false} so
 * there is also no spare folder one level above the artist to fall back to -- see
 * {@code SongScanner}'s new {@code false}-branch algorithm) must auto-disable
 * {@code song-library.use-genre} and hide the GENRES tab.
 *
 * <p>Deliberately a separate, minimal test class rather than a new step in {@link
 * JukeANatorUserInterfaceApplicationFunctionalTest}: that class already has a 13-step ordered flow
 * against a library that *does* have genre folders (so it can exercise the Genres tab's own
 * content), and retrofitting a second scan onto a no-genre fixture mid-flow would be both riskier
 * to get right and harder to reason about than a focused test with its own fixture and its own
 * Spring context. See that class's javadoc for how this harness works in general (headless mode,
 * {@link SwingTestSupport}, the shared test data dir cleaned up by {@link
 * AbstractServiceIntegrationTest}).
 *
 * <p><b>Not run by the normal build</b> ({@code @Tag("gui")} is excluded by default -- see
 * {@code pom.xml}'s {@code excludedGroups}); run with {@code ./mvnw test -Pgui-tests} on a machine
 * with a real, working AWT/X11 stack. This was written and compile-checked but could not be
 * executed in the sandbox it was authored in (a real X server was reachable there, but the JDK's
 * native {@code libawt_xawt.so} failed to load) -- verify it passes before relying on it.
 */
@SpringBootTest(properties = {"app.ui-enabled=true", "user-interface.enable-screen-saver=false",
    "user-interface.enable-hibernation=false", "user-interface.always-on-top=false",
    "song-library.use-top-folder-for-genre=false", "song-library.disable-internet-search=true"})
@ActiveProfiles("test") // loads application-test.yml (song-library.use-genre defaults to true)
@DirtiesContext
@Tag("gui")
class GenreVisibilityFunctionalTest extends AbstractServiceIntegrationTest {

  static {
    // Must run before anything touches AWT; see JukeANatorUserInterfaceApplicationFunctionalTest's
    // class javadoc for why.
    System.setProperty("java.awt.headless", "false");
  }

  private static final String SCAN_PATH =
      "src/test/resources/com/djt/jukeanator_engine/ui/NoGenreFixtureLibrary";
  private static final String SCAN_DIALOG_TITLE = "Select Music Folder to Scan";
  private static final long SCAN_TIMEOUT_MS = 120_000;

  /**
   * Stands in for the kiosk's external config dir, which {@code JukeANatorBackendApplication.main()}
   * normally points {@code spring.config.additional-location} at. {@code @SpringBootTest} never
   * runs main(), so without this there would be no external {@code application.yml} for the
   * auto-disable to persist to, and this test would only cover the in-memory fallback. A throwaway
   * temp dir, so the real kiosk config is never touched.
   */
  private static final Path EXTERNAL_CONFIG_DIR = createExternalConfigDir();

  @Autowired
  private SongLibraryService songLibraryService;

  @Autowired
  private Environment environment;

  private static Path createExternalConfigDir() {
    try {
      return Files.createTempDirectory("jukeanator-genre-visibility-config");
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  @DynamicPropertySource
  static void externalConfigLocation(DynamicPropertyRegistry registry) {
    // Same format main() uses, so ExternalConfigUpdater.resolveExternalConfigFile() resolves it.
    registry.add("spring.config.additional-location",
        () -> "file:" + EXTERNAL_CONFIG_DIR.toAbsolutePath() + "/");
  }

  @BeforeAll
  static void checkDisplayAvailable() throws Exception {
    assumeFalse(GraphicsEnvironment.isHeadless(),
        "AWT is already headless in this JVM (another test started it first); run this class on "
            + "its own, from the IDE or with ./mvnw test -Pgui-tests");

    // Runs before this class's Spring context (and so its UI) starts: close anything an earlier
    // GUI test class left open, so findFrame() can only ever find this class's own frame.
    SwingTestSupport.disposeAllWindows();
  }

  /**
   * Closing the Spring context (@DirtiesContext) does not close the Swing UI: dispose it here,
   * pass or fail, so the next GUI test class cannot pick up this class's frame by mistake.
   */
  @AfterAll
  static void disposeUiAndExternalConfigDir() throws Exception {
    SwingTestSupport.disposeAllWindows();
    try (Stream<Path> paths = Files.walk(EXTERNAL_CONFIG_DIR)) {
      paths.sorted(Comparator.reverseOrder()).forEach(path -> path.toFile().delete());
    }
  }

  @Test
  void firstTimeScanWithNoGenreFolderAnywhere_autoDisablesUseGenreAndHidesTheGenresTab()
      throws Exception {

    await(() -> findFrame().isPresent(), "the JukeANator frame to be shown");
    JukeANatorFrame frame = frame();

    // With no persisted library, launch() opens the first-time-use folder chooser (modal)
    await(() -> findWindow(this::isScanDialog).isPresent(), "the first-time-use scan dialog");
    JDialog dialog = (JDialog) findWindow(this::isScanDialog).orElseThrow();
    JFileChooser chooser = onEdt(() -> descendants(dialog.getContentPane(), JFileChooser.class))
        .getFirst();
    runOnEdt(() -> {
      chooser.setSelectedFile(Path.of(SCAN_PATH).toAbsolutePath().toFile());
      chooser.approveSelection();
    });

    // The scan runs regardless of licensing state (see the other functional test's class
    // javadoc) -- wait for it to finish by polling the service directly rather than the Admin
    // overlay, so this test needs no registration/licensing flow at all.
    await(() -> !songLibraryService.getAlbums(songLibraryService.getOwnLocationId()).isEmpty(),
        "the first-time scan to finish", SCAN_TIMEOUT_MS);

    // The scan found no genre folder anywhere (NoGenreFixtureLibrary/Billy Idol/Vital Idol, with
    // use-top-folder-for-genre=false leaving no spare folder above the artist either) -- useGenre
    // must have been auto-disabled, durably (songLibraryService.isUseGenre() reflects the saved
    // setting, not just the scanner's own in-memory field).
    await(() -> !songLibraryService.isUseGenre(), "song-library.use-genre to auto-disable");

    // ...and persisted to the external application.yml, the same way the Settings screen saves a
    // change, so it sticks across restarts.
    Path externalConfigFile = ExternalConfigUpdater.resolveExternalConfigFile(environment);
    assertNotNull(externalConfigFile, "the test's external config dir should be resolvable");
    assertEquals(EXTERNAL_CONFIG_DIR.resolve("application.yml").toAbsolutePath(),
        externalConfigFile.toAbsolutePath(), "the auto-disable should target the test's config dir");
    String externalYaml = Files.readString(externalConfigFile, StandardCharsets.UTF_8);
    assertTrue(externalYaml.matches("(?s).*\\buse-genre:\\s*false\\b.*"),
        "song-library.use-genre: false should be persisted to the external application.yml, got:\n"
            + externalYaml);

    // JukeANatorEventListener.initializeUi() calls frame.applyGenreVisibility() right alongside
    // the setGenres(...) refresh that follows the scan -- give that a moment to run on the EDT.
    await(() -> !onEdt(frame::isUseGenreMode), "the frame's own genre-visibility state to update");

    JTabbedPane tabs = onEdt(
        () -> find(frame, UiComponentNames.FRAME_TABS, JTabbedPane.class).orElseThrow());
    int genresTabIndex = onEdt(() -> tabs.indexOfTab("GENRES"));
    assertTrue(genresTabIndex >= 0, "the GENRES tab should still occupy its slot, just hidden");
    assertFalse(onEdt(() -> tabs.isEnabledAt(genresTabIndex)),
        "the GENRES tab should be disabled once useGenre is auto-disabled");
  }

  private static Optional<JukeANatorFrame> findFrame() {
    for (Frame frame : Frame.getFrames()) {
      if (frame instanceof JukeANatorFrame jukeANatorFrame && frame.isShowing()) {
        return Optional.of(jukeANatorFrame);
      }
    }
    return Optional.empty();
  }

  private static JukeANatorFrame frame() {
    return findFrame().orElseThrow(() -> new AssertionError("the JukeANator frame is not showing"));
  }

  private boolean isScanDialog(java.awt.Window window) {
    return window instanceof JDialog dialog && SCAN_DIALOG_TITLE.equals(dialog.getTitle());
  }
}
