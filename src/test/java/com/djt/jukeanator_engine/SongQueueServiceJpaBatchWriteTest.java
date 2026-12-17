package com.djt.jukeanator_engine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.after;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import jakarta.persistence.EntityManagerFactory;
import com.djt.jukeanator_engine.domain.backgroundmusic.service.BackgroundMusicService;
import com.djt.jukeanator_engine.domain.common.exception.EntityDoesNotExistException;
import com.djt.jukeanator_engine.domain.location.model.LocationEntity;
import com.djt.jukeanator_engine.domain.location.model.LocationRootEntity;
import com.djt.jukeanator_engine.domain.location.repository.LocationRepository;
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
import com.djt.jukeanator_engine.domain.songqueue.repository.SongQueueRepositoryJpaImpl;
import com.djt.jukeanator_engine.domain.songqueue.service.SongQueueService;
import com.djt.jukeanator_engine.domain.songqueue.service.SongQueueServiceImpl;

/**
 * The {@link SongQueueRepositoryJpaImplTest}-flavored counterpart to {@code
 * SongQueueServiceBatchWriteTest}'s mock- and file-system-backed proofs: pins the same
 * "persist once per batch, not once per song" fix against a real {@link
 * SongQueueRepositoryJpaImpl}, spied so the number of {@code storeAggregateRoot} calls it
 * receives can be counted directly, rather than inferred from the service/repository contract.
 *
 * <p>{@code storeAggregateRoot} deletes every row for the location and reinserts the whole queue
 * on every call (see its class javadoc) -- exactly as expensive per call as {@code
 * SongQueueRepositoryFileSystemImpl}'s full-file rewrite. Before the fix, {@code
 * addMultipleSongsToQueue} called it once per song in the batch; this test fails against that
 * code the same way {@code SongQueueServiceBatchWriteTest} does, asserting {@code times(1)}
 * where the old code would produce {@code times(SONG_COUNT)}.
 *
 * <p>Requires a real MySQL server with a {@code jukeanator_test} database the {@code jukeanator}
 * user can access -- see {@code src/test/resources/application-test.yml} and {@link
 * SongQueueRepositoryJpaImplTest}'s own class javadoc. Not runnable in a sandbox with no MySQL
 * instance; written so it can be run wherever one is available.
 *
 * @author tmyers
 */
@SpringBootTest
@ActiveProfiles("test")
@TestPropertySource(properties = { "app.repository-type=jpa" })
class SongQueueServiceJpaBatchWriteTest {

  /** The service saves the queue on a background thread; wait this long, then count the saves. */
  private static final long BACKGROUND_SAVE_WAIT_MS = 1000;

  private static final int ALBUM_ID = 501;
  private static final int SONG_COUNT = 5;

  @Autowired
  private LocationRepository locationRepository;

  @Autowired
  private EntityManagerFactory entityManagerFactory;

  @Autowired
  private PlatformTransactionManager transactionManager;

  @Test
  void addMultipleSongsToQueue_persistsOnce_againstTheRealJpaRepository() throws Exception {

    Integer locationId = registerLocation("Batch Write Loc");
    RootFolderEntity libraryRoot = buildLibraryWithOneAlbumOf(SONG_COUNT);
    SongLibraryService songLibraryService = newSongLibraryService(locationId, libraryRoot);
    SongQueueRepository repository =
        spy(new SongQueueRepositoryJpaImpl(entityManagerFactory, transactionManager,
            songLibraryService));

    SongQueueServiceImpl queue = newQueueService(songLibraryService, repository);

    List<SongQueueEntryDto> added = queue.addMultipleSongsToQueue(locationId,
        multipleSongsRequest(locationId, SONG_COUNT));

    assertEquals(SONG_COUNT, added.size(), "every song in the batch was queued");
    verify(repository, after(BACKGROUND_SAVE_WAIT_MS).times(1)).storeAggregateRoot(any());
  }

  @Test
  void addAlbumToQueue_persistsOnce_forTheWholeAlbum_againstTheRealJpaRepository()
      throws Exception {

    Integer locationId = registerLocation("Batch Write Album Loc");
    RootFolderEntity libraryRoot = buildLibraryWithOneAlbumOf(SONG_COUNT);
    SongLibraryService songLibraryService = newSongLibraryService(locationId, libraryRoot);
    SongQueueRepository repository =
        spy(new SongQueueRepositoryJpaImpl(entityManagerFactory, transactionManager,
            songLibraryService));

    SongQueueServiceImpl queue = newQueueService(songLibraryService, repository);

    List<SongQueueEntryDto> added = queue.addAlbumToQueue(locationId,
        new AddAlbumToQueueRequest(SongQueueService.LOCAL_USERNAME, ALBUM_ID, 0));

    assertEquals(SONG_COUNT, added.size(), "every song on the album was queued");
    verify(repository, after(BACKGROUND_SAVE_WAIT_MS).times(1)).storeAggregateRoot(any());
  }

  // ── Helpers ──────────────────────────────────────────────────────────────────

  private SongQueueServiceImpl newQueueService(SongLibraryService songLibraryService,
      SongQueueRepository repository) {

    SongQueueProperties properties = new SongQueueProperties();
    properties.setResetQueueAtStartup(true);
    properties.setMinimumNumberSongsToKeepInQueue(0);
    properties.setMinimumMinutesBetweenSongPlays(0);
    properties.setMaximumConsecutiveSongPlaysByArtist(99);
    properties.setAllowExplicitSongsAtAllTimes(true);

    // Unstubbed isEnabled() returns false, so autoPopulateQueue() is a no-op at startup.
    BackgroundMusicService backgroundMusicService = mock(BackgroundMusicService.class);

    ApplicationEventPublisher publisher = event -> { /* not needed for these tests */ };
    return new SongQueueServiceImpl(properties, songLibraryService, backgroundMusicService,
        repository, publisher, Optional.empty());
  }

  private static SongLibraryService newSongLibraryService(Integer locationId,
      RootFolderEntity libraryRoot) {
    SongLibraryService songLibraryService = mock(SongLibraryService.class);
    when(songLibraryService.getOwnLocationId()).thenReturn(locationId);
    when(songLibraryService.getSongLibraryRoot(locationId)).thenReturn(libraryRoot);
    return songLibraryService;
  }

  private Integer registerLocation(String name) throws EntityDoesNotExistException {

    LocationRootEntity locationRoot = locationRepository.loadAggregateRoot(0);
    Integer locationId = locationRepository.nextPersistentIdentity();
    // Suffixed with the (guaranteed-unique) locationId -- see SongQueueRepositoryJpaImplTest's
    // identical helper for why: against a live, persistent MySQL instance, a plain fixture name
    // can collide with another test class's own fixture or with SongLibraryServiceImpl's own
    // default-location bootstrap.
    locationRoot.addLocation(new LocationEntity(locationId, name + " " + locationId, null, null,
        "test-api-key-hash-" + locationId));
    locationRepository.storeAggregateRoot(locationRoot);
    return locationId;
  }

  private static AddMultipleSongsToQueueRequest multipleSongsRequest(Integer locationId,
      int songCount) {
    List<SongIdentifier> identifiers = new ArrayList<>();
    for (int i = 0; i < songCount; i++) {
      identifiers.add(new SongIdentifier(locationId, ALBUM_ID, songId(i)));
    }
    return new AddMultipleSongsToQueueRequest(SongQueueService.LOCAL_USERNAME, identifiers, 0);
  }

  private static int songId(int index) {
    return 9001 + index;
  }

  private static RootFolderEntity buildLibraryWithOneAlbumOf(int songCount) throws Exception {

    RootFolderEntity root = new RootFolderEntity("/fixture/jpa-batch-write");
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
