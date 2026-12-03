package com.djt.jukeanator_engine.domain.songqueue.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.util.AopTestUtils;

import com.djt.jukeanator_engine.AbstractServiceIntegrationTest;
import com.djt.jukeanator_engine.domain.license.model.LicenseFeatures;
import com.djt.jukeanator_engine.domain.songlibrary.dto.AlbumDto;
import com.djt.jukeanator_engine.domain.songlibrary.dto.ScanRequest;
import com.djt.jukeanator_engine.domain.songlibrary.dto.SongDto;
import com.djt.jukeanator_engine.domain.songlibrary.service.SongLibraryService;
import com.djt.jukeanator_engine.domain.songqueue.dto.AddMultipleSongsToQueueRequest;
import com.djt.jukeanator_engine.domain.songqueue.dto.AddSongToQueueRequest;
import com.djt.jukeanator_engine.domain.songqueue.dto.SongIdentifier;
import com.djt.jukeanator_engine.domain.songqueue.dto.SongQueueEntryDto;
import com.djt.jukeanator_engine.domain.songqueue.exception.QueueFullException;

/** The license queue capacity ({@link LicenseFeatures#maxQueueSize()}). */
@SpringBootTest
@ActiveProfiles("test") // loads application-test.yml
class SongQueueLicenseCapacityTest extends AbstractServiceIntegrationTest {

  private static final LicenseFeatures QUEUE_OF_TWO =
      new LicenseFeatures(null, null, null, 2, false, false, false, false);

  @Autowired
  private SongQueueService songQueueService;

  @Autowired
  private SongLibraryService songLibraryService;

  @Test
  void songsBeyondTheCapacityAreRefused() {

    songLibraryService.scanFileSystemForSongs(new ScanRequest(
        "src/test/resources/com/djt/jukeanator_engine/domain/songlibrary/service/"
            + "utils/SongScannerTest/RequireMetadataUseGenreTopFolder"));
    Integer locationId = songLibraryService.getOwnLocationId();
    List<SongIdentifier> songs = new ArrayList<>();
    for (AlbumDto album : songLibraryService.getAlbums(locationId)) {
      for (SongDto song : album.songs()) {
        songs.add(new SongIdentifier(locationId, album.albumId(), song.songId()));
      }
    }
    assertTrue(songs.size() >= 3, "the fixture needs at least three songs");

    SongQueueServiceImpl impl = AopTestUtils.getTargetObject(songQueueService);
    songQueueService.lock();
    impl.setLicenseFeaturesSupplier(() -> QUEUE_OF_TWO);
    try {
      songQueueService.flushQueue(locationId);

      // A batch stops at the capacity and reports what fit
      List<SongQueueEntryDto> added = songQueueService.addMultipleSongsToQueue(locationId,
          new AddMultipleSongsToQueueRequest(SongQueueService.LOCAL_USERNAME, songs, 1));
      assertEquals(2, added.size());

      // A single song is refused, and the eligibility check says why
      SongIdentifier third = songs.get(2);
      assertNotNull(songQueueService.isSongEligibleForQueue(locationId, third.getAlbumId(),
          third.getSongId(), 1));
      QueueFullException refused = assertThrows(QueueFullException.class,
          () -> songQueueService.addSongToQueue(locationId,
              new AddSongToQueueRequest(SongQueueService.LOCAL_USERNAME, third.getAlbumId(),
                  third.getSongId(), 1, false)));
      assertTrue(refused.getMessage().contains("at most 2 songs"), refused.getMessage());
      assertEquals(2, songQueueService.getQueuedSongs(locationId).size());
    } finally {
      impl.setLicenseFeaturesSupplier(() -> LicenseFeatures.UNLIMITED);
      songQueueService.flushQueue(locationId);
      songQueueService.unlock();
    }
  }
}
