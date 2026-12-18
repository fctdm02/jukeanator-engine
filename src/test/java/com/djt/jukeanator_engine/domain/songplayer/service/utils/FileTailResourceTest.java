package com.djt.jukeanator_engine.domain.songplayer.service.utils;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.support.ResourceRegion;
import org.springframework.http.HttpRange;
import org.springframework.http.MediaType;
import org.springframework.http.MediaTypeFactory;

/** A file served from an offset: its length, content and range requests count from there. */
class FileTailResourceTest {

  @TempDir
  Path dir;

  @Test
  void contentStartsAtTheOffset() throws IOException {
    Path file = dir.resolve("song.mp3");
    Files.write(file, new byte[] {0, 1, 2, 3, 4, 5, 6, 7, 8, 9});
    FileTailResource resource = new FileTailResource(file.toFile(), 4);

    assertEquals(6, resource.contentLength());
    try (InputStream in = resource.getInputStream()) {
      assertArrayEquals(new byte[] {4, 5, 6, 7, 8, 9}, in.readAllBytes());
    }
  }

  @Test
  void keepsTheFileNameForTheMediaType() throws IOException {
    Path file = dir.resolve("song.mp3");
    Files.write(file, new byte[10]);
    FileTailResource resource = new FileTailResource(file.toFile(), 2);

    assertEquals("song.mp3", resource.getFilename());
    assertEquals(MediaType.parseMediaType("audio/mpeg"),
        MediaTypeFactory.getMediaType(resource).orElseThrow());
  }

  @Test
  void rangeRequestsCountFromTheOffset() throws IOException {
    Path file = dir.resolve("song.mp3");
    Files.write(file, new byte[100]);
    FileTailResource resource = new FileTailResource(file.toFile(), 40);

    List<ResourceRegion> regions =
        HttpRange.toResourceRegions(HttpRange.parseRanges("bytes=50-"), resource);

    assertEquals(1, regions.size());
    assertEquals(50, regions.get(0).getPosition());
    assertEquals(10, regions.get(0).getCount());
  }

  @Test
  void rejectsANegativeOffset() {
    assertThrows(IllegalArgumentException.class,
        () -> new FileTailResource(dir.resolve("song.mp3").toFile(), -1));
  }
}
