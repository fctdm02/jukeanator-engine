package com.djt.jukeanator_engine.domain.songqueue.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.context.ApplicationEventPublisher;
import com.djt.jukeanator_engine.domain.backgroundmusic.config.BackgroundMusicProperties;
import com.djt.jukeanator_engine.domain.backgroundmusic.exception.BackgroundMusicServiceException;
import com.djt.jukeanator_engine.domain.backgroundmusic.model.BackgroundMusicSongEntity;
import com.djt.jukeanator_engine.domain.backgroundmusic.repository.BackgroundMusicRepository;
import com.djt.jukeanator_engine.domain.backgroundmusic.repository.SmartBackgroundMusicRepository;
import com.djt.jukeanator_engine.domain.backgroundmusic.service.BackgroundMusicService;
import com.djt.jukeanator_engine.domain.backgroundmusic.service.BackgroundMusicServiceImpl;
import com.djt.jukeanator_engine.domain.songlibrary.model.AlbumFolderEntity;
import com.djt.jukeanator_engine.domain.songlibrary.model.ArtistFolderEntity;
import com.djt.jukeanator_engine.domain.songlibrary.model.GenreFolderEntity;
import com.djt.jukeanator_engine.domain.songlibrary.model.RootFolderEntity;
import com.djt.jukeanator_engine.domain.songlibrary.model.SongFileEntity;
import com.djt.jukeanator_engine.domain.songlibrary.service.SongLibraryService;
import com.djt.jukeanator_engine.domain.songqueue.config.SongQueueProperties;
import com.djt.jukeanator_engine.domain.songqueue.dto.SongQueueEntryDto;
import com.djt.jukeanator_engine.domain.songqueue.event.SongQueueChangedEvent;
import com.djt.jukeanator_engine.domain.songqueue.model.SongQueueRootEntity;
import com.djt.jukeanator_engine.domain.songqueue.repository.SongQueueRepositoryFileSystemImpl;

/**
 * Regression tests for the Rock On Third outage of 2026-12-03: background music went silent for
 * hours with nothing in the log.
 *
 * <p>
 * The last song left in the background-music cycle was a compilation copy of a song whose other
 * copy (same name and artist, another album) was waiting in the queue, then had just played. Rule A
 * treats the two copies as one song, so the leftover could not be queued. The old top-up drew that
 * same leftover 50 times, added nothing, and the queue drained to empty; once empty, nothing tried
 * to refill it again. These tests pin the two fixes: the draw starts a new cycle when every song
 * left in it is unqueueable, and an empty queue is refilled when the player next asks for a song.
 */
class SongQueueBackgroundMusicStarvationTest {

  private static final Integer LOCATION_ID = 42;
  private static final String BG_MUSIC = "BG_MUSIC";

  private static final int ALBUM_BEST_OF = 501;
  private static final int SONG_BOOGIE_MAN = 9001;
  private static final int ALBUM_COMPILATION = 601;
  private static final int SONG_BOOGIE_MAN_ON_COMPILATION = 9101;
  private static final int ALBUM_NOT_IN_PLAYLIST = 701;
  private static final int SONG_NOT_IN_PLAYLIST = 9201;
  /** Album of the other background-music songs, one per artist. */
  private static final int FIRST_OTHER_ALBUM = 801;
  private static final int OTHER_SONG_COUNT = 4;

  @TempDir
  Path dataDir;

  /** Every service a test created; see {@link #stopServices()}. */
  private final List<SongQueueServiceImpl> services = new ArrayList<>();

  /**
   * Each queue change is saved on the service's background thread. Finish those saves before JUnit
   * deletes {@link #dataDir}, or a late save writes the queue file into it during the cleanup.
   */
  @AfterEach
  void stopServices() {
    services.forEach(SongQueueServiceImpl::storeSongQueue);
  }

  private RootFolderEntity library;
  private SongLibraryService songLibraryService;

  @BeforeEach
  void setUp() throws Exception {
    library = buildLibrary();
    songLibraryService = mock(SongLibraryService.class);
    when(songLibraryService.getOwnLocationId()).thenReturn(LOCATION_ID);
    when(songLibraryService.getSongLibraryRoot(LOCATION_ID)).thenReturn(library);
  }

  @Test
  void queueIsStillFilled_whenTheOnlySongLeftInTheCycleDuplicatesAQueuedSong() throws Exception {

    // The background-music playlist: the compilation copy of "I'm Your Boogie Man", never played
    // this cycle, and other songs all played earlier in the cycle (yesterday, so before this run).
    String compilationCopy = path(ALBUM_COMPILATION, SONG_BOOGIE_MAN_ON_COMPILATION);
    List<String> otherPaths = new ArrayList<>();
    for (int i = 0; i < OTHER_SONG_COUNT; i++) {
      otherPaths.add(path(FIRST_OTHER_ALBUM + i, otherSongId(i)));
    }
    List<String> playlist = new ArrayList<>();
    playlist.add(compilationCopy);
    playlist.addAll(otherPaths);
    Files.write(dataDir.resolve("BackgroundMusic.TXT"), playlist);

    Instant yesterday = Instant.now().minus(Duration.ofDays(1));
    List<BackgroundMusicSongEntity> stored = new ArrayList<>();
    stored.add(new BackgroundMusicSongEntity(1, compilationCopy));
    for (int i = 0; i < otherPaths.size(); i++) {
      stored.add(new BackgroundMusicSongEntity(i + 2, otherPaths.get(i), yesterday, 1));
    }
    BackgroundMusicRepository backgroundMusicRepository = mock(BackgroundMusicRepository.class);
    when(backgroundMusicRepository.loadAll()).thenReturn(stored);

    // The queue restored at startup: another song playing next, then the Best Of copy waiting.
    SongQueueRootEntity persisted =
        new SongQueueRootEntity(SongQueueRootEntity.SONG_QUEUE_FILENAME);
    persisted.addSongToQueue(BG_MUSIC,
        library.getSongById(ALBUM_NOT_IN_PLAYLIST, SONG_NOT_IN_PLAYLIST), 0);
    persisted.addSongToQueue(BG_MUSIC, library.getSongById(ALBUM_BEST_OF, SONG_BOOGIE_MAN), 0);
    queueRepository().storeAggregateRoot(persisted);

    BackgroundMusicServiceImpl backgroundMusic = newBackgroundMusicService(backgroundMusicRepository);
    SongQueueServiceImpl queue = newQueueService(backgroundMusic, 3);

    // Startup top-up: the compilation copy is refused ("is already in the queue"), so a new cycle
    // starts and one of the other songs fills the third slot. Previously the queue stayed at 2.
    List<String> queued = queuedPaths(queue);
    assertEquals(3, queued.size(), "the queue is topped up to the minimum: " + queued);
    assertFalse(queued.contains(compilationCopy),
        "the copy of a song already in the queue is never queued");
    assertTrue(otherPaths.contains(queued.get(2)));
    verify(backgroundMusicRepository, times(1)).resetAllPlayedTimestamps(anyList());

    // The songs play in turn, and the queue stays at the minimum after each one. While the Best Of
    // copy is queued, and for an hour after it plays, the compilation copy is still refused.
    for (int i = 0; i < 3; i++) {
      assertNotNull(queue.dequeueNextSong(), "a song is available to play");
      queued = queuedPaths(queue);
      assertEquals(3, queued.size(), "the queue is topped up after each play: " + queued);
      assertFalse(queued.contains(compilationCopy));
    }
  }

  @Test
  void anEmptyQueue_isRefilled_whenThePlayerNextAsksForASong() throws Exception {

    SongFileEntity song = library.getSongById(ALBUM_NOT_IN_PLAYLIST, SONG_NOT_IN_PLAYLIST);
    BackgroundMusicService backgroundMusic = mock(BackgroundMusicService.class);
    when(backgroundMusic.isEnabled()).thenReturn(true);
    when(backgroundMusic.getNextSong(any()))
        // Startup: nothing can be queued right now, so the queue starts empty.
        .thenThrow(new BackgroundMusicServiceException("No background music songs available"))
        // The player's next request for a song: a song can be queued again.
        .thenReturn(song)
        // The top-up after that song is dequeued: nothing again.
        .thenThrow(new BackgroundMusicServiceException("No background music songs available"));

    SongQueueServiceImpl queue = newQueueService(backgroundMusic, 1);
    assertTrue(queue.getQueuedSongs(LOCATION_ID).isEmpty());

    // Previously an empty queue returned null here without ever asking for a song again, so
    // background music stayed silent until the application was restarted.
    SongQueueEntryDto next = queue.dequeueNextSong();
    assertNotNull(next, "the empty queue is refilled when the player asks for a song");
    assertEquals(song.getNaturalIdentity(), next.songPath());

    // The queue is empty again, but the refill was just tried: it is not retried until the retry
    // interval has passed, since each try runs the rules against the whole playlist.
    assertNull(queue.dequeueNextSong());
    verify(backgroundMusic, times(3)).getNextSong(any());
  }

  // ── Helpers ──────────────────────────────────────────────────────────────────

  private BackgroundMusicServiceImpl newBackgroundMusicService(
      BackgroundMusicRepository backgroundMusicRepository) {

    BackgroundMusicProperties properties = new BackgroundMusicProperties();
    properties.setEnableBackgroundMusic(true);
    properties.setEnableSmartBackgroundMusicAdditions(false);
    SmartBackgroundMusicRepository smartRepository = mock(SmartBackgroundMusicRepository.class);
    when(smartRepository.exists()).thenReturn(true);
    when(smartRepository.loadAll()).thenReturn(List.of());

    return new BackgroundMusicServiceImpl(dataDir.toString(), properties, songLibraryService,
        backgroundMusicRepository, smartRepository);
  }

  /**
   * A queue service whose queue-changed events reach {@code backgroundMusic}, as the Spring event
   * bus does in the application, so it knows which songs are waiting in the queue.
   */
  private SongQueueServiceImpl newQueueService(BackgroundMusicService backgroundMusic,
      int minimumNumberSongsToKeepInQueue) {

    SongQueueProperties properties = new SongQueueProperties();
    properties.setResetQueueAtStartup(false);
    properties.setMinimumNumberSongsToKeepInQueue(minimumNumberSongsToKeepInQueue);
    properties.setMinimumMinutesBetweenSongPlays(60);
    properties.setMaximumConsecutiveSongPlaysByArtist(3);
    properties.setAllowExplicitSongsAtAllTimes(true);

    ApplicationEventPublisher publisher = event -> {
      if (event instanceof SongQueueChangedEvent changed) {
        backgroundMusic.handleSongQueueChangedEvent(changed);
      }
    };
    SongQueueServiceImpl service = new SongQueueServiceImpl(properties, songLibraryService,
        backgroundMusic, queueRepository(), publisher, Optional.empty());
    services.add(service);
    return service;
  }

  private SongQueueRepositoryFileSystemImpl queueRepository() {
    return new SongQueueRepositoryFileSystemImpl(dataDir.toAbsolutePath().toString(),
        songLibraryService);
  }

  private static List<String> queuedPaths(SongQueueServiceImpl queue) {
    return queue.getQueuedSongs(LOCATION_ID).stream().map(SongQueueEntryDto::songPath).toList();
  }

  private String path(int albumId, int songId) throws Exception {
    return library.getSongById(albumId, songId).getNaturalIdentity();
  }

  private static int otherSongId(int index) {
    return 9301 + index;
  }

  private static RootFolderEntity buildLibrary() throws Exception {

    RootFolderEntity root = new RootFolderEntity("/fixture/background-music-starvation");
    GenreFolderEntity genre = new GenreFolderEntity(root, "Disco");
    genre.setId(1);
    root.addChildFolder(genre);

    ArtistFolderEntity kc = artist(genre, 2, "KC & The Sunshine Band");
    song(album(kc, ALBUM_BEST_OF, "The Best Of"), SONG_BOOGIE_MAN, "I'm Your Boogie Man",
        "KC & The Sunshine Band", 3);

    ArtistFolderEntity compilations = artist(genre, 3, "Compilations");
    song(album(compilations, ALBUM_COMPILATION, "Disco Fever - Disc 2"),
        SONG_BOOGIE_MAN_ON_COMPILATION, "I'm Your Boogie Man", "KC & The Sunshine Band", 3);

    ArtistFolderEntity someoneElse = artist(genre, 4, "Someone Else");
    song(album(someoneElse, ALBUM_NOT_IN_PLAYLIST, "Not In The Playlist"), SONG_NOT_IN_PLAYLIST,
        "Requested Song", "Someone Else", 1);

    for (int i = 0; i < OTHER_SONG_COUNT; i++) {
      String artistName = "Artist " + i;
      ArtistFolderEntity artist = artist(genre, 10 + i, artistName);
      song(album(artist, FIRST_OTHER_ALBUM + i, "Album " + i), otherSongId(i), "Song " + i,
          artistName, 1);
    }

    root.initialize();
    return root;
  }

  private static ArtistFolderEntity artist(GenreFolderEntity genre, int id, String name)
      throws Exception {
    ArtistFolderEntity artist = new ArtistFolderEntity(genre, name);
    artist.setId(id);
    genre.addChildFolder(artist);
    return artist;
  }

  private static AlbumFolderEntity album(ArtistFolderEntity artist, int id, String name)
      throws Exception {
    AlbumFolderEntity album = new AlbumFolderEntity(artist, name);
    album.setId(id);
    album.createCoverArtEntity();
    artist.addChildFolder(album);
    return album;
  }

  private static void song(AlbumFolderEntity album, int id, String name, String artistName,
      int trackNumber) throws Exception {
    SongFileEntity song = new SongFileEntity(album, trackNumber + " - " + name + ".mp3");
    song.setId(id);
    song.setArtistName(artistName);
    song.setSongName(name);
    song.setTrackNumber(trackNumber);
    song.setNumPlays(0);
    album.addChildSong(song);
  }
}
