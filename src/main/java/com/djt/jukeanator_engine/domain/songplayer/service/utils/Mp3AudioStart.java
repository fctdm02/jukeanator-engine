package com.djt.jukeanator_engine.domain.songplayer.service.utils;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Path;

/**
 * Finds where the audio of an MP3 file really starts, for Stream to Device.
 *
 * <p>
 * Some MP3 files carry an ID3v2 tag whose declared size is smaller than the tag really is,
 * typically because embedded cover art runs past it (seen in files tagged by older tools). The
 * bytes between the tag's declared end and the first audio frame are then left-over tag data.
 * Desktop players (Winamp, VLC) search far enough to find the audio, but Android's player (Media3
 * / ExoPlayer) only looks 32 KB past the tag and rejects the file as an unsupported container,
 * so the phone stays silent for the whole song.
 *
 * <p>
 * {@link #find(Path)} returns 0 when the audio follows the tag(s) directly, which is the normal
 * case, so such files are streamed exactly as before. Only when it does not, and a run of valid
 * MPEG audio frames is found further on, does it return that frame's offset, so the stream can
 * start there and leave out the tag and the left-over data.
 */
public final class Mp3AudioStart {

  /** How far past the tag(s) to look for the first audio frame. */
  static final int SEARCH_WINDOW_BYTES = 1024 * 1024;

  /** Bytes read right after the tag(s) to check the usual case: room for several frames. */
  static final int QUICK_CHECK_BYTES = 8 * 1024;

  /** Consecutive frames that must line up before an offset is accepted as the audio start. */
  static final int FRAMES_TO_CONFIRM = 3;

  private static final int ID3_HEADER_BYTES = 10;

  // Bitrates in kbps, by [version row][layer row][bitrate index]; see bitrateKbps().
  private static final int[] V1_L1 =
      {0, 32, 64, 96, 128, 160, 192, 224, 256, 288, 320, 352, 384, 416, 448};
  private static final int[] V1_L2 =
      {0, 32, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320, 384};
  private static final int[] V1_L3 =
      {0, 32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320};
  private static final int[] V2_L1 =
      {0, 32, 48, 56, 64, 80, 96, 112, 128, 144, 160, 176, 192, 224, 256};
  private static final int[] V2_L23 =
      {0, 8, 16, 24, 32, 40, 48, 56, 64, 80, 96, 112, 128, 144, 160};

  private static final int[] SAMPLE_RATES_V1 = {44100, 48000, 32000};
  private static final int[] SAMPLE_RATES_V2 = {22050, 24000, 16000};
  private static final int[] SAMPLE_RATES_V25 = {11025, 12000, 8000};

  private Mp3AudioStart() {
  }

  /**
   * @return the offset to stream {@code file} from: 0 for a normal file (or one that cannot be
   *         analysed), otherwise the offset of the first audio frame found past the ID3 tag(s)
   */
  public static long find(Path file) throws IOException {
    try (RandomAccessFile in = new RandomAccessFile(file.toFile(), "r")) {
      long length = in.length();
      long tagEnd = endOfId3Tags(in, length);
      if (tagEnd >= length) {
        return 0;
      }
      // The usual case, audio right after the tag(s), needs only a few frames' worth of bytes.
      if (isConfirmedFrame(read(in, tagEnd, (int) Math.min(length - tagEnd, QUICK_CHECK_BYTES)),
          0)) {
        return 0;
      }
      byte[] window =
          read(in, tagEnd, (int) Math.min(length - tagEnd, SEARCH_WINDOW_BYTES + 64 * 1024L));
      int searchEnd = Math.min(window.length, SEARCH_WINDOW_BYTES);
      for (int i = 1; i < searchEnd; i++) {
        if ((window[i] & 0xFF) == 0xFF && isConfirmedFrame(window, i)) {
          return tagEnd + i;
        }
      }
      return 0; // no audio found: leave the file as it is
    }
  }

  private static byte[] read(RandomAccessFile in, long offset, int count) throws IOException {
    byte[] bytes = new byte[count];
    in.seek(offset);
    in.readFully(bytes);
    return bytes;
  }

  /** Offset just past the ID3v2 tag(s) at the start of the file; 0 when there is none. */
  private static long endOfId3Tags(RandomAccessFile in, long length) throws IOException {
    long offset = 0;
    byte[] header = new byte[ID3_HEADER_BYTES];
    while (offset + ID3_HEADER_BYTES <= length) {
      in.seek(offset);
      in.readFully(header);
      if (header[0] != 'I' || header[1] != 'D' || header[2] != '3') {
        break;
      }
      long size = ((header[6] & 0x7F) << 21) | ((header[7] & 0x7F) << 14)
          | ((header[8] & 0x7F) << 7) | (header[9] & 0x7F);
      boolean footer = (header[5] & 0x10) != 0;
      offset += ID3_HEADER_BYTES + size + (footer ? ID3_HEADER_BYTES : 0);
    }
    return offset;
  }

  /**
   * Whether a valid MPEG audio frame header is at {@code pos}, followed by
   * {@link #FRAMES_TO_CONFIRM} - 1 more frames of the same version, layer and sample rate (as far
   * as the buffer reaches, but at least two frames).
   */
  static boolean isConfirmedFrame(byte[] buf, int pos) {
    int first = headerAt(buf, pos);
    if (first == -1) {
      return false;
    }
    int frames = 1;
    int at = pos;
    int header = first;
    while (frames < FRAMES_TO_CONFIRM) {
      at += frameLength(header);
      if (at + 4 > buf.length) {
        return frames >= 2;
      }
      int next = headerAt(buf, at);
      if (next == -1 || (next & 0xFFFE0C00) != (first & 0xFFFE0C00)) {
        return false; // not a frame, or a different version / layer / sample rate
      }
      header = next;
      frames++;
    }
    return true;
  }

  /** The 4-byte frame header at {@code pos} as an int, or -1 when it is not a valid one. */
  private static int headerAt(byte[] buf, int pos) {
    if (pos < 0 || pos + 4 > buf.length) {
      return -1;
    }
    int header = ((buf[pos] & 0xFF) << 24) | ((buf[pos + 1] & 0xFF) << 16)
        | ((buf[pos + 2] & 0xFF) << 8) | (buf[pos + 3] & 0xFF);
    if ((header & 0xFFE00000) != 0xFFE00000) {
      return -1; // no frame sync
    }
    int version = (header >>> 19) & 3; // 0 = MPEG 2.5, 1 = reserved, 2 = MPEG 2, 3 = MPEG 1
    int layer = (header >>> 17) & 3; // 0 = reserved, 1 = III, 2 = II, 3 = I
    int bitrateIndex = (header >>> 12) & 0xF;
    int sampleRateIndex = (header >>> 10) & 3;
    int emphasis = header & 3;
    if (version == 1 || layer == 0 || bitrateIndex == 0 || bitrateIndex == 15
        || sampleRateIndex == 3 || emphasis == 2) {
      return -1;
    }
    return header;
  }

  /** Length in bytes of the frame with this (valid) header. */
  static int frameLength(int header) {
    int version = (header >>> 19) & 3;
    int layer = (header >>> 17) & 3;
    int bitrate = bitrateKbps(version, layer, (header >>> 12) & 0xF) * 1000;
    int sampleRate = sampleRate(version, (header >>> 10) & 3);
    int padding = (header >>> 9) & 1;
    if (layer == 3) { // Layer I
      return (12 * bitrate / sampleRate + padding) * 4;
    }
    boolean mpeg1 = version == 3;
    int samplesFactor = (layer == 1 && !mpeg1) ? 72 : 144; // Layer III in MPEG 2 / 2.5
    return samplesFactor * bitrate / sampleRate + padding;
  }

  private static int bitrateKbps(int version, int layer, int index) {
    boolean mpeg1 = version == 3;
    int[] table;
    if (mpeg1) {
      table = layer == 3 ? V1_L1 : layer == 2 ? V1_L2 : V1_L3;
    } else {
      table = layer == 3 ? V2_L1 : V2_L23;
    }
    return table[index];
  }

  private static int sampleRate(int version, int index) {
    int[] rates =
        version == 3 ? SAMPLE_RATES_V1 : version == 2 ? SAMPLE_RATES_V2 : SAMPLE_RATES_V25;
    return rates[index];
  }
}
