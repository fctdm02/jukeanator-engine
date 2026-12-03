package com.djt.jukeanator_engine.domain.songlibrary.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.util.List;

import org.junit.jupiter.api.Test;

/**
 * Tests for {@link RootFolderEntity#truncateToCapacity(Integer, Integer)}, which applies the
 * license's album and song capacity to a scanned library. The fixture has four albums of two songs,
 * in this order: Like a Virgin, Classic Rock Mix, Led Zeppelin IV, Physical Graffiti.
 */
class RootFolderEntityCapacityTest extends AbstractSongLibraryEntityTest {

  private List<String> albumNames() {
    return root.getAllAlbums().stream().map(AlbumFolderEntity::getName).toList();
  }

  @Test
  void noLimit_keepsEverything() {
    assertEquals(0, root.truncateToCapacity(null, null));
    assertEquals(4, root.getAllAlbums().size());
  }

  @Test
  void albumLimit_keepsTheFirstAlbumsAndPrunesEmptyFolders() {
    assertEquals(2, root.truncateToCapacity(2, null));

    assertEquals(List.of("Like a Virgin", "Classic Rock Mix"), albumNames());
    // Both Led Zeppelin albums went, so their artist folder went too
    assertFalse(root.getAllAlbums().stream()
        .anyMatch(album -> album.getParentFolder().getName().equals("Led Zeppelin")));

    root.initialize();
    assertEquals(2, root.getAlbums().size());
    assertEquals(4, root.getSongs().size());
  }

  @Test
  void songLimit_stopsBeforeTheAlbumThatWouldExceedIt() {
    // 2 + 2 songs fit in 5; the third album would make 6
    assertEquals(2, root.truncateToCapacity(null, 5));
    assertEquals(List.of("Like a Virgin", "Classic Rock Mix"), albumNames());
  }

  @Test
  void limitAboveLibrarySize_removesNothing() {
    assertEquals(0, root.truncateToCapacity(500, 5_000));
    assertEquals(4, root.getAllAlbums().size());
  }
}
