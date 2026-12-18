package com.djt.jukeanator_engine.domain.songqueue.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.after;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.context.ApplicationEventPublisher;
import com.djt.jukeanator_engine.domain.backgroundmusic.service.BackgroundMusicService;
import com.djt.jukeanator_engine.domain.songlibrary.model.AlbumFolderEntity;
import com.djt.jukeanator_engine.domain.songlibrary.model.ArtistFolderEntity;
import com.djt.jukeanator_engine.domain.songlibrary.model.GenreFolderEntity;
import com.djt.jukeanator_engine.domain.songlibrary.model.RootFolderEntity;
import com.djt.jukeanator_engine.domain.songlibrary.model.SongFileEntity;
import com.djt.jukeanator_engine.domain.songlibrary.service.SongLibraryService;
import com.djt.jukeanator_engine.domain.songqueue.config.SongQueueProperties;
import com.djt.jukeanator_engine.domain.songqueue.dto.AddAlbumToQueueRequest;
import com.djt.jukeanator_engine.domain.songqueue.dto.AddMultipleSongsToQueueRequest;
import com.djt.jukeanator_engine.domain.songqueue.dto.SongIdentifier;
import com.djt.jukeanator_engine.domain.songqueue.dto.SongQueueEntryDto;
import com.djt.jukeanator_engine.domain.songqueue.repository.SongQueueRepository;
import com.djt.jukeanator_engine.domain.songqueue.repository.SongQueueRepositoryFileSystemImpl;

/**
 * Pins the fix for the "UI seems stuck while loading a large playlist" freeze: {@link
 * SongQueueServiceImpl#addMultipleSongsToQueue} (the method behind both {@code addAlbumToQueue}
 * and {@code loadPlaylistIntoQueue}) must persist the queue once per batch, not once per song --
 * {@code storeAggregateRoot} rewrites the entire queue on every call, for every {@link
 * SongQueueRepository} implementation, so persisting per-song made a large add O(n^2) while
 * holding the service's monitor.
 *
 * <p>{@code storeAggregateRootCallCount} is verified against a plain mock of the {@link
 * SongQueueRepository} <em>interface</em> first: since the batching happens entirely in the
 * service, above the repository boundary, this proves the call count is the same no matter which
 * concrete repository is wired in -- including {@code SongQueueRepositoryJpaImpl}, whose own
 * {@code storeAggregateRoot} is just as expensive per call (a full delete-all-rows-for-this-
 * location plus a full re-insert, see its class javadoc) but can't be exercised here without a
 * live MySQL instance (see {@code SongQueueRepositoryJpaImplTest}). The second test repeats the
 * same assertion against the real, file-backed {@link SongQueueRepositoryFileSystemImpl} (spied,
 * writing into a {@code @TempDir}) for concrete proof against an actual implementation.
 */
class SongQueueServiceBatchWriteTest {

  /** The service saves the queue on a background thread; wait this long, then count the saves. */
  private static final long BACKGROUND_SAVE_WAIT_MS = 1000;

  private static final Integer LOCATION_ID = 42;
  private static final int ALBUM_ID = 501;
  private static final int SONG_COUNT = 5;

  @TempDir
  Path dataDir;

  /** Every service a test created; see {@link #stopServices()}. */
  private final List<SongQueueServiceImpl> services = new ArrayList<>();

  /**
   * Each queue change is saved on the service's background thread. Finish those saves before JUnit
   * deletes {@link #dataDir}, or a late save writes the queue file into it during the cleanup. Runs
   * after each test's own verification, so its extra final save does not affect the counts.
   */
  @AfterEach
  void stopServices() {
    services.forEach(SongQueueServiceImpl::storeSongQueue);
  }

  private RootFolderEntity library;
  private SongLibraryService songLibraryService;
  private BackgroundMusicService backgroundMusicService;

  @BeforeEach
  void setUp() throws Exception {
    library = buildLibraryWithOneAlbumOf(SONG_COUNT);
    songLibraryService = mock(SongLibraryService.class);
    when(songLibraryService.getOwnLocationId()).thenReturn(LOCATION_ID);
    when(songLibraryService.getSongLibraryRoot(LOCATION_ID)).thenReturn(library);
    // Unstubbed isEnabled() returns false, so autoPopulateQueue() is a no-op at startup.
    backgroundMusicService = mock(BackgroundMusicService.class);
  }

  @Test
  void addMultipleSongsToQueue_persistsOnce_regardlessOfBatchSize() {

    SongQueueRepository repository = mock(SongQueueRepository.class);
    SongQueueServiceImpl queue = newQueueService(repository);

    List<SongQueueEntryDto> added =
        queue.addMultipleSongsToQueue(LOCATION_ID, multipleSongsRequest(SONG_COUNT));

    assertEquals(SONG_COUNT, added.size(), "every song in the batch was queued");
    verify(repository, after(BACKGROUND_SAVE_WAIT_MS).times(1)).storeAggregateRoot(any());
  }

  @Test
  void addAlbumToQueue_persistsOnce_forTheWholeAlbum() {

    SongQueueRepository repository = mock(SongQueueRepository.class);
    SongQueueServiceImpl queue = newQueueService(repository);

    List<SongQueueEntryDto> added = queue.addAlbumToQueue(LOCATION_ID,
        new AddAlbumToQueueRequest(SongQueueService.LOCAL_USERNAME, ALBUM_ID, 0));

    assertEquals(SONG_COUNT, added.size(), "every song on the album was queued");
    verify(repository, after(BACKGROUND_SAVE_WAIT_MS).times(1)).storeAggregateRoot(any());
  }

  @Test
  void addMultipleSongsToQueue_persistsOnce_againstTheRealFileSystemRepository() {

    SongQueueRepository repository =
        spy(new SongQueueRepositoryFileSystemImpl(dataDir.toAbsolutePath().toString(),
            songLibraryService));
    SongQueueServiceImpl queue = newQueueService(repository);

    List<SongQueueEntryDto> added =
        queue.addMultipleSongsToQueue(LOCATION_ID, multipleSongsRequest(SONG_COUNT));

    assertEquals(SONG_COUNT, added.size(), "every song in the batch was queued");
    verify(repository, after(BACKGROUND_SAVE_WAIT_MS).times(1)).storeAggregateRoot(any());
  }

  // ── Helpers ──────────────────────────────────────────────────────────────────

  private SongQueueServiceImpl newQueueService(SongQueueRepository repository) {

    SongQueueProperties properties = new SongQueueProperties();
    properties.setResetQueueAtStartup(true);
    properties.setMinimumNumberSongsToKeepInQueue(0);
    properties.setMinimumMinutesBetweenSongPlays(0);
    properties.setMaximumConsecutiveSongPlaysByArtist(99);
    properties.setAllowExplicitSongsAtAllTimes(true);

    ApplicationEventPublisher publisher = event -> { /* not needed for these tests */ };
    SongQueueServiceImpl service = new SongQueueServiceImpl(properties, songLibraryService,
        backgroundMusicService, repository, publisher, Optional.empty());
    services.add(service);
    return service;
  }

  private static AddMultipleSongsToQueueRequest multipleSongsRequest(int songCount) {
    List<SongIdentifier> identifiers = new ArrayList<>();
    for (int i = 0; i < songCount; i++) {
      identifiers.add(new SongIdentifier(LOCATION_ID, ALBUM_ID, songId(i)));
    }
    return new AddMultipleSongsToQueueRequest(SongQueueService.LOCAL_USERNAME, identifiers, 0);
  }

  private static int songId(int index) {
    return 9001 + index;
  }

  private static RootFolderEntity buildLibraryWithOneAlbumOf(int songCount) throws Exception {

    RootFolderEntity root = new RootFolderEntity("/fixture/batch-write");
    GenreFolderEntity genre = new GenreFolderEntity(root, "Disco");
    genre.setId(1);
    root.addChildFolder(genre);

    ArtistFolderEntity artist = new ArtistFolderEntity(genre, "Test Artist");
    artist.setId(2);
    genre.addChildFolder(artist);

    AlbumFolderEntity album = new AlbumFolderEntity(artist, "Test Album");
    album.setId(ALBUM_ID);
    album.createCoverArtEntity();
    artist.addChildFolder(album);

    for (int i = 0; i < songCount; i++) {
      SongFileEntity song = new SongFileEntity(album, (i + 1) + " - Song " + i + ".mp3");
      song.setId(songId(i));
      song.setArtistName("Test Artist");
      song.setSongName("Song " + i);
      song.setTrackNumber(i + 1);
      song.setNumPlays(0);
      album.addChildSong(song);
    }

    root.initialize();
    return root;
  }
}
