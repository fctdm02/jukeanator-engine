package com.djt.jukeanator_engine.domain.songlibrary.dto;

import com.djt.jukeanator_engine.domain.songlibrary.model.MediaType;

/**
 * Leaves the media type of music out of JSON (see {@code JsonInclude.valueFilter}): a master and
 * its jukeboxes are not updated at the same time, and an older version rejects a message with a
 * field it does not know.
 */
public final class MusicFilter {

  @Override
  public boolean equals(Object value) {
    return value == null || value == MediaType.AUDIO;
  }

  @Override
  public int hashCode() {
    return 0;
  }
}
