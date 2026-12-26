package com.djt.jukeanator_engine.domain.songlibrary.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.context.ApplicationEventPublisher;
import com.djt.jukeanator_engine.config.AppProperties;
import com.djt.jukeanator_engine.domain.backgroundmusic.service.BackgroundMusicService;
import com.djt.jukeanator_engine.domain.location.model.LocationEntity;
import com.djt.jukeanator_engine.domain.location.service.LocationService;
import com.djt.jukeanator_engine.domain.songlibrary.dto.GenreDto;
import com.djt.jukeanator_engine.domain.songlibrary.dto.ScanRequest;
import com.djt.jukeanator_engine.domain.songlibrary.event.ScanFileSystemForSongsEvent;
import com.djt.jukeanator_engine.domain.songlibrary.exception.SongLibraryServiceException;
import com.djt.jukeanator_engine.domain.songlibrary.exception.SongScanCancelledException;
import com.djt.jukeanator_engine.domain.songlibrary.model.IgnoredFolders;
import com.djt.jukeanator_engine.domain.songlibrary.model.RootFolderEntity;
import com.djt.jukeanator_engine.domain.songlibrary.model.SongFileEntity;
import com.djt.jukeanator_engine.domain.songlibrary.repository.SongLibraryRepositoryFileSystemImpl;
import com.djt.jukeanator_engine.domain.songlibrary.service.utils.CoverArtDownloader;
import com.djt.jukeanator_engine.domain.songlibrary.service.utils.DiscogsClientWrapper;
import com.djt.jukeanator_engine.domain.songlibrary.service.utils.JAudioTaggerClient;
import com.djt.jukeanator_engine.domain.songlibrary.service.utils.MusicBrainzClientWrapper;
import com.djt.jukeanator_engine.domain.songlibrary.service.utils.SongScanner;
import com.djt.jukeanator_engine.domain.songqueue.config.SongQueueProperties;
import com.djt.jukeanator_engine.domain.songqueue.dto.AddSongToQueueRequest;
import com.djt.jukeanator_engine.domain.songqueue.dto.ChangeSongQueueRequest;
import com.djt.jukeanator_engine.domain.songqueue.dto.SongQueueEntryDto;
import com.djt.jukeanator_engine.domain.songqueue.repository.SongQueueRepositoryFileSystemImpl;
import com.djt.jukeanator_engine.domain.songqueue.service.SongQueueService;
import com.djt.jukeanator_engine.domain.songqueue.service.SongQueueServiceImpl;

/**
 * Ignoring and un-ignoring genres, e.g. Christmas music, with real folders and the real scanner:
 * what happens to the library, the play counts and the song queue.
 */
class IgnoredGenresTest {

  @TempDir
  Path tempDir;

  private Path music;
  private String dataDir;
  private SongLibraryServiceImpl library;
  private SongQueueServiceImpl queue;

  @BeforeEach
  void setUp() throws Exception {
    music = Files.createDirectory(tempDir.toRealPath().resolve("music"));
    dataDir = Files.createDirectory(tempDir.resolve("data")).toString();
    addSong("Christmas Music/Elf/Carols", "Sleigh");
    addSong("Rock/Band/Album", "Stone");
    addSong("Zydeco/Trio/Record", "Swamp");
  }

  @AfterEach
  void finishQueueSaves() {
    if (queue != null) {
      queue.storeSongQueue();
    }
  }

  @Test
  void ignoreAndUnignore_restoresTheGenreAndItsPlayCounts() throws Exception {

    startLibrary(true);
    song("Sleigh").setNumPlays(7);
    song("Stone").setNumPlays(3);

    ignore("Christmas Music");
    assertThat(marker("Christmas Music")).exists();
    assertThat(genres()).containsExactlyInAnyOrder("Rock", "Zydeco");
    assertThat(library.getIgnoredGenreFolders()).containsExactly("Christmas Music");

    // Another scan while it is ignored must not lose the counts either.
    library.scanFileSystemForSongs(new ScanProgressMonitor());

    unignore("Christmas Music");
    assertThat(marker("Christmas Music")).doesNotExist();
    assertThat(genres()).containsExactlyInAnyOrder("Christmas Music", "Rock", "Zydeco");
    assertThat(library.getIgnoredGenreFolders()).isEmpty();
    assertThat(song("Sleigh").getNumPlays()).isEqualTo(7);
    assertThat(song("Stone").getNumPlays()).isEqualTo(3);
  }

  @Test
  void resetStats_alsoClearsIgnoredGenres() throws Exception {

    startLibrary(true);
    song("Sleigh").setNumPlays(7);
    ignore("Christmas Music");

    library.resetSongStatistics();

    unignore("Christmas Music");
    assertThat(song("Sleigh").getNumPlays()).isZero();
  }

  @Test
  void cancelledScan_putsTheMarkerFilesBack() throws Exception {

    addSong("Irish Music/Fiddler/Jigs", "Reel");
    Files.writeString(marker("Irish Music"), "note");
    startLibrary(true);
    ScanProgressMonitor monitor = new ScanProgressMonitor();
    monitor.requestCancel();

    assertThatThrownBy(() -> library.changeIgnoredGenres(List.of(genreId("Christmas Music")),
        List.of("Irish Music"), monitor)).isInstanceOf(SongScanCancelledException.class);

    assertThat(marker("Christmas Music")).doesNotExist();
    assertThat(marker("Irish Music")).hasContent("note");
    assertThat(genres()).containsExactlyInAnyOrder("Christmas Music", "Rock", "Zydeco");
  }

  @Test
  void failureToWriteAMarker_changesNothing() throws Exception {

    addSong("Irish Music/Fiddler/Jigs", "Reel");
    Files.createFile(marker("Irish Music"));
    startLibrary(true);
    Files.createDirectory(marker("Rock")); // so that the file cannot be created

    assertThatThrownBy(() -> library.changeIgnoredGenres(
        List.of(genreId("Christmas Music"), genreId("Rock")), List.of("Irish Music"),
        new ScanProgressMonitor())).isInstanceOf(SongLibraryServiceException.class);

    assertThat(marker("Christmas Music")).doesNotExist();
    assertThat(marker("Irish Music")).exists();
  }

  @Test
  void lastGenre_andUnknownFolders_areRefused() throws Exception {

    startLibrary(true);
    List<Integer> all = List.of(genreId("Christmas Music"), genreId("Rock"), genreId("Zydeco"));

    assertThatThrownBy(() -> library.changeIgnoredGenres(all, List.of(), new ScanProgressMonitor()))
        .isInstanceOf(SongLibraryServiceException.class);
    assertThatThrownBy(() -> library.changeIgnoredGenres(List.of(), List.of("../other"),
        new ScanProgressMonitor())).isInstanceOf(SongLibraryServiceException.class);
    assertThat(marker("Rock")).doesNotExist();
  }

  @Test
  void ignoredArtistsAndAlbums_areNotListedAsGenres() throws Exception {

    addSong("Billboard/60s/Singer/Hits", "Oldie");
    addSong("Rock/Band/Second", "Pebble");
    addSong("Rock/Other/Third", "Sand");
    Files.createFile(marker("Billboard/60s"));
    Files.createFile(marker("Rock/Band/Second"));
    Files.createFile(marker("Rock/Other"));
    Files.createFile(marker("Zydeco"));

    startLibrary(false);
    assertThat(library.getIgnoredGenreFolders()).containsExactly("Billboard/60s", "Zydeco");

    startLibrary(true);
    assertThat(library.getIgnoredGenreFolders()).containsExactly("Zydeco");
  }

  @Test
  void queue_losesOnlyIgnoredSongs_andTheRestCanStillBeRemoved() throws Exception {

    startLibrary(true);
    startQueue();
    enqueue("Sleigh");
    enqueue("Stone");
    enqueue("Swamp");

    ignore("Christmas Music");
    queue.handleScanFileSystemForSongsEvent(new ScanFileSystemForSongsEvent(music.toString(), 2, 2));

    assertThat(queuedSongNames()).containsExactlyInAnyOrder("Stone", "Swamp");
    SongQueueEntryDto stone = queue.getQueuedSongs(1).stream()
        .filter(entry -> entry.song().songName().equals("Stone")).findFirst().orElseThrow();
    assertThat(queue.removeSongDownFromQueue(1,
        new ChangeSongQueueRequest(stone.song().albumId(), stone.song().songId(), null))).isEqualTo(1);
    assertThat(queuedSongNames()).containsExactly("Swamp");
  }

  @Test
  void queue_keepsSongsMissingForAnotherReason() throws Exception {

    startLibrary(true);
    startQueue();
    enqueue("Swamp");

    Files.move(music.resolve("Zydeco"), tempDir.resolve("moved"));
    library.scanFileSystemForSongs(new ScanProgressMonitor());
    queue.handleScanFileSystemForSongsEvent(new ScanFileSystemForSongsEvent(music.toString(), 2, 2));

    assertThat(queuedSongNames()).containsExactly("Swamp");
  }

  // ── Fixtures ────────────────────────────────────────────────────────────

  private void addSong(String albumFolder, String name) throws IOException {
    Path album = Files.createDirectories(music.resolve(albumFolder));
    Files.createFile(album.resolve("Artist - 01 - " + name + ".mp3"));
  }

  private Path marker(String folder) {
    return music.resolve(folder).resolve(IgnoredFolders.MARKER_FILENAME);
  }

  private void startLibrary(boolean topFolderIsGenre) throws Exception {

    AppProperties appProperties = new AppProperties();
    appProperties.setDataDir(dataDir);
    appProperties.setMode("standalone");
    LocationService locationService = mock(LocationService.class);
    when(locationService.getOrCreateOwnLocation(any()))
        .thenReturn(new LocationEntity(1, "Test Location", null, null, "hash"));
    SongScanner scanner = new SongScanner(mock(DiscogsClientWrapper.class),
        mock(MusicBrainzClientWrapper.class), new JAudioTaggerClient(),
        mock(CoverArtDownloader.class), false, false, true, topFolderIsGenre, Set.of(".mp3"));
    library = new SongLibraryServiceImpl(appProperties,
        new SongLibraryRepositoryFileSystemImpl(dataDir), locationService, scanner, 100,
        mock(ApplicationEventPublisher.class));
    library.scanFileSystemForSongs(new ScanRequest(music.toString()), new ScanProgressMonitor());
  }

  private void startQueue() {
    SongQueueProperties properties = new SongQueueProperties();
    properties.setResetQueueAtStartup(true);
    queue = new SongQueueServiceImpl(properties, library, mock(BackgroundMusicService.class),
        new SongQueueRepositoryFileSystemImpl(dataDir, library),
        mock(ApplicationEventPublisher.class), Optional.empty());
  }

  private void enqueue(String name) {
    SongFileEntity song = song(name);
    queue.addSongToQueue(1, new AddSongToQueueRequest(SongQueueService.LOCAL_USERNAME,
        song.getAlbum().getId(), song.getId(), 1, false));
  }

  private List<String> queuedSongNames() {
    return queue.getQueuedSongs(1).stream().map(entry -> entry.song().songName()).toList();
  }

  private void ignore(String genre) throws Exception {
    library.changeIgnoredGenres(List.of(genreId(genre)), List.of(), new ScanProgressMonitor());
  }

  private void unignore(String folder) throws Exception {
    library.changeIgnoredGenres(List.of(), List.of(folder), new ScanProgressMonitor());
  }

  private List<String> genres() {
    return library.getGenres(1).stream().map(GenreDto::genreName).toList();
  }

  private Integer genreId(String name) {
    return library.getGenres(1).stream().filter(genre -> genre.genreName().equals(name)).findFirst()
        .orElseThrow().genreId();
  }

  private SongFileEntity song(String name) {
    RootFolderEntity root = library.getSongLibraryRoot(1);
    return root.getSongs().stream().filter(song -> song.getName().contains(name)).findFirst()
        .orElseThrow();
  }
}
