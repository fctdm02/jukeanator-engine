package com.djt.jukeanator_engine.domain.autoupdate;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;

/** Where {@link AutoUpdater} gets the published build and its checksum from. */
public interface UpdateSource {

  /**
   * The SHA-256 of the published build, as 64 lowercase hex digits, or null when the server
   * publishes none.
   */
  String fetchChecksum() throws IOException;

  /**
   * Downloads the published build to {@code target}, replacing it.
   *
   * @return when the server published the build, or null if it does not say
   */
  Instant download(Path target) throws IOException;
}
