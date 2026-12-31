package com.djt.jukeanator_engine.domain.videokaraoke;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class KaraokeFileCacheTest {

  private static final byte[] SONG = {1, 2, 3};
  private static final byte[] LYRICS = {4, 5};

  @TempDir
  Path temp;
  private Path cacheFolder;
  private KaraokeFileCache cache;

  @BeforeEach
  void setUp() {
    cacheFolder = temp.resolve("cache");
    cache = new KaraokeFileCache(cacheFolder, 1000);
  }

  private Path zip(String name, Object... entries) throws IOException {
    Path zip = temp.resolve(name);
    try (OutputStream out = Files.newOutputStream(zip);
        ZipOutputStream zipOut = new ZipOutputStream(out)) {
      for (int i = 0; i < entries.length; i += 2) {
        zipOut.putNextEntry(new ZipEntry((String) entries[i]));
        zipOut.write((byte[]) entries[i + 1]);
        zipOut.closeEntry();
      }
    }
    return zip;
  }

  private long folders() throws IOException {
    try (Stream<Path> children = Files.list(cacheFolder)) {
      return children.count();
    }
  }

  @Test
  void extractsTheSongAndItsLyrics_whateverElseIsInTheZip() throws IOException {

    Path zip = zip("a.zip", "readme.txt", new byte[] {9}, "__MACOSX/._Crazy.mp3", new byte[] {9},
        "disc/Crazy.MP3", SONG, "disc/Crazy.CDG", LYRICS);

    KaraokeFileCache.KaraokeFiles files = cache.get(zip);

    assertArrayEquals(SONG, Files.readAllBytes(files.song()));
    assertArrayEquals(LYRICS, Files.readAllBytes(files.lyrics()));
  }

  @Test
  void reusesWhatIsAlreadyExtracted() throws IOException {

    Path zip = zip("a.zip", "a.mp3", SONG, "a.cdg", LYRICS);
    Path song = cache.get(zip).song();
    Files.write(song, new byte[] {7});

    assertArrayEquals(new byte[] {7}, Files.readAllBytes(cache.get(zip).song()));
  }

  @Test
  void namesInTheZipCannotLeaveTheCacheFolder() throws IOException {

    Path zip = zip("a.zip", "../../evil.mp3", SONG, "..\\evil.cdg", LYRICS);

    KaraokeFileCache.KaraokeFiles files = cache.get(zip);

    assertTrue(files.song().normalize().startsWith(cacheFolder));
    assertFalse(Files.exists(temp.resolve("evil.mp3")));
    assertFalse(Files.exists(temp.resolve("evil.cdg")));
  }

  @Test
  void refusesAZipThatCannotBePlayed_andLeavesNothingBehind() throws IOException {

    Path noLyrics = zip("a.zip", "a.mp3", SONG);
    Path tooLarge = zip("b.zip", "b.mp3", new byte[1001], "b.cdg", LYRICS);
    Path corrupt = Files.write(temp.resolve("c.zip"), new byte[] {'P', 'K', 3, 4, 0, 0});

    assertThrows(IOException.class, () -> cache.get(noLyrics));
    assertThrows(IOException.class, () -> cache.get(tooLarge));
    assertThrows(IOException.class, () -> cache.get(corrupt));
    assertThrows(IOException.class, () -> cache.get(temp.resolve("missing.zip")));
    assertEquals(0, folders());
  }

  @Test
  void keepsOnlyTheMostRecentSongs() throws IOException {

    for (int i = 0; i < KaraokeFileCache.MAX_SONGS + 4; i++) {
      cache.get(zip(i + ".zip", "a.mp3", SONG, "a.cdg", LYRICS));
    }
    assertEquals(KaraokeFileCache.MAX_SONGS, folders());
  }
}
