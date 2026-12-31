package com.djt.jukeanator_engine.domain.videokaraoke;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DeviceMediaPreparerTest {

  @TempDir
  Path tempDir;

  private DeviceMediaPreparer preparer;

  /** Writes what the test asks for instead of starting VLC. */
  private static class FakeConverter extends VlcConverter {
    final List<String> calls = new CopyOnWriteArrayList<>();
    volatile String pictureWithoutConversion = "avc1";
    volatile String pictureWithConversion = "avc1";
    volatile CountDownLatch block;

    @Override
    boolean convert(Path source, Path target, boolean convertPicture)
        throws IOException, InterruptedException {
      calls.add(source.getFileName() + (convertPicture ? " picture" : " sound"));
      if (block != null) {
        block.await(10, TimeUnit.SECONDS);
      }
      Files.write(target,
          mp4(convertPicture ? pictureWithConversion : pictureWithoutConversion, "mp4a"));
      return true;
    }

    @Override
    void stop() {
      if (block != null) {
        block.countDown();
      }
    }
  }

  private final FakeConverter converter = new FakeConverter();

  @AfterEach
  void close() {
    preparer.close();
  }

  @Test
  void readsTheCodecsOfAnMp4File() throws IOException {
    preparer = preparer(Long.MAX_VALUE);
    assertEquals(Set.of("avc1", "mp4a"), Mp4Codecs.read(file("a.mp4", mp4("avc1", "mp4a"))));
    assertFalse(Mp4Codecs.isPlayableEverywhere(file("b.mp4", mp4("avc1", "Opus"))));
    assertFalse(Mp4Codecs.isPlayableEverywhere(file("c.mp4", mp4("av01", "mp4a"))));
    assertFalse(Mp4Codecs.isPlayableEverywhere(file("d.mp4", mp4("mp4a", "mp4a"))));
    assertFalse(Mp4Codecs.isPlayableEverywhere(file("e.wmv", new byte[100])));
    assertFalse(Mp4Codecs.isPlayableEverywhere(file("f.mp4", new byte[3])));
  }

  @Test
  void aVideoDevicesCanPlayIsSentAsItIs() throws IOException {
    preparer = preparer(Long.MAX_VALUE);
    Path video = file("a.mp4", mp4("avc1", "mp4a"));
    preparer.want(List.of(video));
    assertEquals(video, preparer.ready(video));
    assertTrue(converter.calls.isEmpty());
  }

  @Test
  void convertsOnlyTheSoundWhenThePictureIsFine() throws Exception {
    preparer = preparer(Long.MAX_VALUE);
    Path video = file("a.mkv", new byte[50]);
    assertNull(preparer.ready(video));
    preparer.want(List.of(video));
    await(() -> preparer.ready(video) != null);
    assertNotEquals(video, preparer.ready(video));
    assertEquals(List.of("a.mkv sound"), converter.calls);
  }

  @Test
  void convertsThePictureToo() throws Exception {
    preparer = preparer(Long.MAX_VALUE);
    converter.pictureWithoutConversion = "vp09";
    Path mkv = file("a.mkv", new byte[50]);
    Path wmv = file("b.wmv", new byte[60]);
    preparer.want(List.of(mkv, wmv));
    await(() -> preparer.ready(mkv) != null && preparer.ready(wmv) != null);
    assertEquals(List.of("a.mkv sound", "a.mkv picture", "b.wmv picture"), converter.calls);
  }

  @Test
  void aFileThatCannotBeConvertedIsNotTriedAgain() throws Exception {
    preparer = preparer(Long.MAX_VALUE);
    converter.pictureWithConversion = "WMV2";
    Path video = file("a.wmv", new byte[50]);
    preparer.want(List.of(video));
    await(() -> preparer.isFailed(video));
    preparer.want(List.of(video));
    assertNull(preparer.ready(video));
    assertEquals(1, converter.calls.size());
  }

  @Test
  void stopsAConversionThatIsNoLongerWanted() throws Exception {
    preparer = preparer(Long.MAX_VALUE);
    converter.block = new CountDownLatch(1);
    Path skipped = file("a.wmv", new byte[50]);
    Path next = file("b.wmv", new byte[60]);
    preparer.want(List.of(skipped));
    await(() -> !converter.calls.isEmpty());
    preparer.want(List.of(next));
    await(() -> preparer.ready(next) != null);
    assertNull(preparer.ready(skipped));
    assertFalse(preparer.isFailed(skipped), "it may be wanted again later");
  }

  @Test
  void keepsTheNewestCopiesWithinTheSizeLimit() throws Exception {
    preparer = preparer(mp4("avc1", "mp4a").length + 10L);
    Path first = file("a.wmv", new byte[50]);
    Path second = file("b.wmv", new byte[60]);
    preparer.want(List.of(first));
    await(() -> preparer.ready(first) != null);
    Thread.sleep(50); // a later file time
    preparer.want(List.of(second));
    await(() -> preparer.ready(second) != null && preparer.ready(first) == null);
    assertNotNull(preparer.ready(second));
    try (Stream<Path> files = Files.list(tempDir.resolve("device-media"))) {
      assertEquals(1, files.count());
    }
  }

  private DeviceMediaPreparer preparer(long maxBytes) {
    return new DeviceMediaPreparer(tempDir.resolve("device-media"), converter, maxBytes);
  }

  private Path file(String name, byte[] content) throws IOException {
    return Files.write(tempDir.resolve(name), content);
  }

  private static void await(BooleanSupplier condition) throws InterruptedException {
    long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
    while (!condition.getAsBoolean()) {
      assertTrue(System.nanoTime() < end, "timed out");
      Thread.sleep(10);
    }
  }

  /** The skeleton of an .mp4 file with these codecs. */
  private static byte[] mp4(String... codecs) {
    ByteArrayOutputStream tracks = new ByteArrayOutputStream();
    for (String codec : codecs) {
      byte[] entry = box(codec, new byte[20]);
      byte[] list = ByteBuffer.allocate(8 + entry.length).putInt(0).putInt(1).put(entry).array();
      tracks.writeBytes(box("trak", box("mdia", box("minf", box("stbl", box("stsd", list))))));
    }
    ByteArrayOutputStream file = new ByteArrayOutputStream();
    file.writeBytes(box("ftyp", new byte[8]));
    file.writeBytes(box("mdat", new byte[100]));
    file.writeBytes(box("moov", tracks.toByteArray()));
    return file.toByteArray();
  }

  private static byte[] box(String name, byte[] content) {
    return ByteBuffer.allocate(8 + content.length).putInt(8 + content.length)
        .put(name.getBytes(StandardCharsets.ISO_8859_1)).put(content).array();
  }
}
