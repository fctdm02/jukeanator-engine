package com.djt.jukeanator_engine.domain.songplayer.service.utils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Random;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Where Stream to Device starts an MP3 file: at 0 for a normal file, past the left-over data for
 * a file whose ID3 tag declares a smaller size than it really has.
 */
class Mp3AudioStartTest {

  /** MPEG 1 Layer III, 128 kbps, 44.1 kHz, no padding: 417-byte frames. */
  private static final byte[] FRAME_HEADER = {(byte) 0xFF, (byte) 0xFB, (byte) 0x90, 0x00};
  private static final int FRAME_LENGTH = 417;

  @TempDir
  Path dir;

  @Test
  void frameLengthOfCommonHeaders() {
    assertEquals(417, Mp3AudioStart.frameLength(0xFFFB9000)); // MPEG 1 L3 128 kbps 44.1 kHz
    assertEquals(418, Mp3AudioStart.frameLength(0xFFFB9200)); // same, padded
    assertEquals(626, Mp3AudioStart.frameLength(0xFFFBB000)); // MPEG 1 L3 192 kbps 44.1 kHz
    assertEquals(192, Mp3AudioStart.frameLength(0xFFF38400)); // MPEG 2 L3 64 kbps 24 kHz
  }

  @Test
  void normalFileIsStreamedWhole() throws IOException {
    Path file = write(concat(id3Tag(5000), frames(20)));
    assertEquals(0, Mp3AudioStart.find(file));
  }

  @Test
  void fileWithoutTagIsStreamedWhole() throws IOException {
    Path file = write(frames(20));
    assertEquals(0, Mp3AudioStart.find(file));
  }

  @Test
  void twoTagsInARowAreBothSkippedWithoutChangingTheStart() throws IOException {
    Path file = write(concat(id3Tag(3000), id3Tag(4000), frames(20)));
    assertEquals(0, Mp3AudioStart.find(file));
  }

  @Test
  void leftOverTagDataIsSkipped() throws IOException {
    byte[] tag = id3Tag(57043);
    byte[] leftOver = jpegLikeData(55_454);
    Path file = write(concat(tag, leftOver, frames(20)));

    assertEquals(tag.length + leftOver.length, Mp3AudioStart.find(file));
  }

  @Test
  void fileWithNoAudioFramesIsStreamedWhole() throws IOException {
    Path file = write(concat(id3Tag(1000), jpegLikeData(100_000)));
    assertEquals(0, Mp3AudioStart.find(file));
  }

  @Test
  void loneFrameSyncInLeftOverDataIsNotTakenForAudio() throws IOException {
    byte[] tag = id3Tag(1000);
    // A single valid-looking header with no frame after it, then the real audio.
    byte[] decoy = concat(FRAME_HEADER, new byte[600]);
    byte[] leftOver = concat(jpegLikeData(40_000), decoy, jpegLikeData(2000));
    Path file = write(concat(tag, leftOver, frames(20)));

    assertEquals(tag.length + leftOver.length, Mp3AudioStart.find(file));
  }

  // ── Helpers ────────────────────────────────────────────────────────────

  private Path write(byte[] content) throws IOException {
    Path file = Files.createTempFile(dir, "song", ".mp3");
    Files.write(file, content);
    return file;
  }

  /** An ID3v2.4 tag declaring {@code size} bytes of content (all zero). */
  private static byte[] id3Tag(int size) {
    byte[] tag = new byte[10 + size];
    tag[0] = 'I';
    tag[1] = 'D';
    tag[2] = '3';
    tag[3] = 4;
    tag[6] = (byte) ((size >> 21) & 0x7F);
    tag[7] = (byte) ((size >> 14) & 0x7F);
    tag[8] = (byte) ((size >> 7) & 0x7F);
    tag[9] = (byte) (size & 0x7F);
    return tag;
  }

  private static byte[] frames(int count) {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    for (int i = 0; i < count; i++) {
      out.writeBytes(FRAME_HEADER);
      out.writeBytes(new byte[FRAME_LENGTH - FRAME_HEADER.length]);
    }
    return out.toByteArray();
  }

  /** Random bytes with JPEG markers (FF E0, FF DB), which look like frame syncs. */
  private static byte[] jpegLikeData(int length) {
    byte[] data = new byte[length];
    new Random(42).nextBytes(data);
    for (int i = 0; i + 4 < length; i += 997) {
      data[i] = (byte) 0xFF;
      data[i + 1] = (byte) ((i / 997) % 2 == 0 ? 0xE0 : 0xDB);
      data[i + 2] = 0x00;
      data[i + 3] = 0x43;
    }
    return data;
  }

  private static byte[] concat(byte[]... parts) {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    for (byte[] part : parts) {
      out.writeBytes(part);
    }
    return out.toByteArray();
  }
}
