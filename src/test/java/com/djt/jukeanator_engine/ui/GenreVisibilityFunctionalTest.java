package com.djt.jukeanator_engine.ui;

import static com.djt.jukeanator_engine.ui.SwingTestSupport.await;
import static com.djt.jukeanator_engine.ui.SwingTestSupport.descendants;
import static com.djt.jukeanator_engine.ui.SwingTestSupport.find;
import static com.djt.jukeanator_engine.ui.SwingTestSupport.findWindow;
import static com.djt.jukeanator_engine.ui.SwingTestSupport.onEdt;
import static com.djt.jukeanator_engine.ui.SwingTestSupport.runOnEdt;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.awt.Frame;
import java.awt.GraphicsEnvironment;
import java.nio.file.Path;
import java.util.Optional;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JTabbedPane;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import com.djt.jukeanator_engine.AbstractServiceIntegrationTest;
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

  @Autowired
  private SongLibraryService songLibraryService;

  @BeforeAll
  static void checkDisplayAvailable() {
    assumeFalse(GraphicsEnvironment.isHeadless(),
        "AWT is already headless in this JVM (another test started it first); run this class on "
            + "its own, from the IDE or with ./mvnw test -Pgui-tests");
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
