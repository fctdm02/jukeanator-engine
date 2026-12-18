package com.djt.jukeanator_engine.domain.songplayer.service.utils;

import static java.util.Objects.requireNonNull;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import org.springframework.core.io.AbstractResource;

/**
 * A file served from {@code offset} to its end, for example an MP3 file without the bytes before
 * its first audio frame (see {@link Mp3AudioStart}). Spring answers range requests on it the same
 * way as on a whole file, counting from {@code offset}.
 */
public final class FileTailResource extends AbstractResource {

  private final File file;
  private final long offset;

  public FileTailResource(File file, long offset) {
    this.file = requireNonNull(file, "file cannot be null");
    if (offset < 0) {
      throw new IllegalArgumentException("offset cannot be negative: " + offset);
    }
    this.offset = offset;
  }

  @Override
  public InputStream getInputStream() throws IOException {
    FileInputStream in = new FileInputStream(file);
    try {
      in.getChannel().position(offset);
      return in;
    } catch (IOException | RuntimeException e) {
      in.close();
      throw e;
    }
  }

  @Override
  public long contentLength() {
    return Math.max(0, file.length() - offset);
  }

  @Override
  public long lastModified() {
    return file.lastModified();
  }

  @Override
  public boolean exists() {
    return file.isFile();
  }

  @Override
  public boolean isReadable() {
    return file.canRead();
  }

  /** The file's own name, so its media type is found from its extension. */
  @Override
  public String getFilename() {
    return file.getName();
  }

  @Override
  public String getDescription() {
    return "file [" + file.getAbsolutePath() + "] from byte " + offset;
  }

  @Override
  public boolean equals(Object other) {
    return this == other || (other instanceof FileTailResource that && file.equals(that.file)
        && offset == that.offset);
  }

  @Override
  public int hashCode() {
    return file.hashCode() * 31 + Long.hashCode(offset);
  }
}
