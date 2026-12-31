package com.djt.jukeanator_engine.domain.videokaraoke;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.HashSet;
import java.util.Set;

/** Reads which codecs an .mp4 file uses, since the extension does not tell. */
final class Mp4Codecs {

  /** The boxes between the file and the list of codecs of each track. */
  private static final Set<String> CONTAINERS = Set.of("moov", "trak", "mdia", "minf", "stbl");
  private static final long MAX_INDEX_BYTES = 64L * 1024 * 1024;

  private Mp4Codecs() {}

  /** H.264 video with AAC sound, or without sound: what phones and browsers play. */
  static boolean isPlayableEverywhere(Path file) {
    try {
      Set<String> codecs = read(file);
      return (codecs.contains("avc1") || codecs.contains("avc3"))
          && Set.of("avc1", "avc3", "mp4a", "tx3g", "text", "tmcd").containsAll(codecs);
    } catch (IOException | RuntimeException e) {
      return false;
    }
  }

  /** The four-letter codec name of each track; empty if this is not an .mp4 file. */
  static Set<String> read(Path file) throws IOException {

    try (FileChannel channel = FileChannel.open(file, StandardOpenOption.READ)) {
      long position = 0;
      while (position + 8 <= channel.size()) {
        ByteBuffer header = readFully(channel, position, 16);
        long size = Integer.toUnsignedLong(header.getInt(0));
        int headerSize = 8;
        if (size == 1 && header.limit() == 16) {
          size = header.getLong(8);
          headerSize = 16;
        } else if (size == 0) {
          size = channel.size() - position;
        }
        if (size < headerSize) {
          break;
        }
        if ("moov".equals(name(header, 4))) {
          if (size > MAX_INDEX_BYTES) {
            break;
          }
          Set<String> codecs = new HashSet<>();
          ByteBuffer moov = readFully(channel, position + headerSize, (int) size - headerSize);
          collect(moov, 0, moov.limit(), codecs);
          return codecs;
        }
        position += size;
      }
      return Set.of();
    }
  }

  private static void collect(ByteBuffer data, int start, int end, Set<String> codecs) {

    int position = start;
    while (position + 8 <= end) {
      int size = data.getInt(position);
      if (size < 8 || size > end - position) {
        return;
      }
      String name = name(data, position + 4);
      if (CONTAINERS.contains(name)) {
        collect(data, position + 8, position + size, codecs);
      } else if ("stsd".equals(name) && size >= 24) {
        // Version, flags and entry count (8 bytes), then the first entry: its size and its name.
        codecs.add(name(data, position + 20));
      }
      position += size;
    }
  }

  private static ByteBuffer readFully(FileChannel channel, long position, int length)
      throws IOException {

    ByteBuffer buffer = ByteBuffer.allocate(length);
    while (buffer.hasRemaining()
        && channel.read(buffer, position + buffer.position()) >= 0) {
      // Reads on until the buffer is full or the file ends.
    }
    return buffer.flip();
  }

  private static String name(ByteBuffer data, int position) {
    byte[] name = new byte[4];
    data.get(position, name);
    return new String(name, StandardCharsets.ISO_8859_1);
  }
}
